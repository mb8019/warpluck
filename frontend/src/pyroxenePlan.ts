import { writeStored } from './accountData'
import { HALF_PITY, HALF_PITY_RATE, HARD_PITY, PICKUP_RATE, PYROXENE_PER_PULL, STACK_TYPES, TICKET_MILEAGE, type RecruitmentRecord } from './bluearchive'
import type { FutureSchedule, StackKind } from './types'

/**
 * 블루 아카이브 청휘석 계획: 지금 가진 청휘석과 앞으로 모으는 청휘석으로, 다가오는 픽업 모집마다 천장(200스택)까지 갈 수 있는지 본다.
 * 모으는 양은 항목별로 센다: 일일·주간 임무, 출석, 전술 대회는 날수만큼, 총력전·대결전·이벤트·점검 보상은 미래시 일정의 날짜에 맞춰.
 * 메인 스토리와 임무처럼 한 번만 받는 것은 넣지 않는다. 순위에 따라 달라지는 값은 고쳐 쓸 수 있게 한다.
 * 꼭 뽑을 모집(목표)을 정하면, 그 전 모집에 얼마나 써도 되는지도 알려 준다.
 * 계산은 브라우저 안에서만 하고 서버로 보내지 않는다
 */

export const MAX_PYROXENE = 9_999_999
export const MAX_TICKETS = 9_999
export const MAX_INCOME = 99_999
const DAYS = 30
const DAY_MS = 86_400_000

/** 모으는 청휘석 (항목별) */
export interface Income {
  /** 일일 임무: 하루에 */
  daily: number
  /** 주간 임무: 한 주에 */
  weekly: number
  /** 출석 보상: 10일에 (5일째 50개 + 10일째 100개) */
  attendance: number
  /** 전술 대회 일일 보상: 하루에 (순위에 따라 다르다) */
  arena: number
  /** 총력전 한 시즌: 순위 보상 + 누적 점수 보상 */
  raid: number
  /** 대결전 한 시즌의 청휘석: 누적 점수 보상 */
  elim: number
  /** 대결전 순위 보상의 10회 모집 티켓을 받는지 (등급과 상관없이 1장) */
  elimTicket: boolean
  /** 참가 임무: 총력전·종합전술시험이 열린 날 한 번 참가하면 하루에 */
  join: number
  /** 이벤트 하나: 스토리·퀘스트·챌린지 첫 클리어와 이벤트 임무 */
  event: number
  /** 점검 보상: 정기 점검 한 번에 (점검 시간에 따라 다르다) */
  maintenance: number
  /** 그 밖에 한 달(30일)에: 쿠폰, 웹 이벤트처럼 위에 없는 것 */
  extra: number
}

/** 총력전·대결전의 누적 점수 보상 (게임 자료: 400만·1,000만·2,600만 점에 150개씩, 4,700만 점에 200개) */
export const RAID_SCORE = 650
/** 총력전 순위 보상의 청휘석 (등급별) */
export const RAID_TIERS = [
  { key: 'platinum', label: '플래티넘', rank: 1200 },
  { key: 'gold', label: '골드', rank: 1000 },
  { key: 'silver', label: '실버', rank: 800 },
  { key: 'bronze', label: '브론즈', rank: 600 },
] as const
/** 등급 하나의 총력전 한 시즌 청휘석 */
export const raidTotal = (rank: number) => rank + RAID_SCORE
/** 전술 대회 일일 보상의 청휘석 (순위별). 100위까지는 위키, 그 아래는 커뮤니티 정리 기준 */
export const ARENA_RANKS = [
  { label: '1위', daily: 45 },
  { label: '2위', daily: 40 },
  { label: '3~10위', daily: 35 },
  { label: '11~100위', daily: 30 },
  { label: '101~200위', daily: 25 },
  { label: '201~500위', daily: 20 },
  { label: '501~1,000위', daily: 18 },
] as const
/** 10회 모집 티켓 한 장으로 하는 모집 횟수 */
export const TICKET_PULLS = 10

/**
 * 기본값.
 * - 게임 자료·공지로 확인한 것: 일일 20, 주간 120, 출석 10일에 150, 누적 점수 650, 참가 임무 하루 10
 * - 순위에 따라 달라서 가운데쯤으로 잡은 것: 전술 대회(하루 20 = 201~500위), 총력전 등급(골드)
 * - 그때그때 달라서 어림으로 잡은 것: 이벤트 900(퀘스트·챌린지 540은 게임 자료, 나머지는 스토리와 이벤트 임무.
 *   커뮤니티 정리는 이벤트 하나에 800~1,000개쯤으로 본다), 점검 보상 440(최근 공지 여섯 번이 360~600, 평균 440)
 */
export const DEFAULT_INCOME: Income = {
  daily: 20,
  weekly: 120,
  attendance: 150,
  arena: 20,
  raid: raidTotal(1000),
  elim: RAID_SCORE,
  elimTicket: true,
  join: 10,
  event: 900,
  maintenance: 440,
  extra: 0,
}
/** 출석 보상의 한 바퀴 (날) */
const ATTENDANCE_DAYS = 10

/** 일정에서 간격을 알 수 없을 때 쓰는 주기 (날): 총력전·대결전·종합전술시험은 한 달에 한 번쯤, 이벤트는 두 주에 한 번쯤 */
const RAID_CYCLE_DAYS = 30
const EVENT_CYCLE_DAYS = 14
/** 총력전·종합전술시험 한 시즌의 날수 (참가 임무를 할 수 있는 날) */
const SEASON_DAYS = 7
/** 게임의 하루는 한국 시간 오전 4시(UTC 19시)에 바뀐다: UTC로 5시간을 당기면 날짜가 바뀌는 때와 맞는다 */
const GAME_DAY_SHIFT_MS = 5 * 3_600_000
const gameDay = (time: number) => Math.floor((time + GAME_DAY_SHIFT_MS) / DAY_MS)
/** 총력전·대결전 보상은 시즌이 끝나고 정산한 뒤에 받는다 */
const SETTLE_MS = DAY_MS
/** 대결전의 10회 모집 티켓은 기한이 있다 (공지마다 다르고 받은 뒤 50~55일쯤). 그 안에 있는 모집에만 쓴다 */
const TICKET_VALID_MS = 50 * DAY_MS
/** 이보다 먼 뒤의 일정은 이어 세지 않는다 (엉뚱하게 먼 날짜가 와도 계산이 길어지지 않게) */
const MAX_AHEAD_MS = 2 * 365 * DAY_MS

/** 월간 패키지: 사면 바로 받는 청휘석과 30일 동안 매일 받는 청휘석 */
export const PACKS = {
  monthly: { label: '월간 청휘석 패키지', instant: 392, daily: 40 },
  half: { label: '하프 월간 청휘석 패키지', instant: 176, daily: 20 },
} as const
export type PackKind = keyof typeof PACKS

/** 패키지 하나가 30일 동안 주는 청휘석 */
export const packTotal = (kind: PackKind) => PACKS[kind].instant + PACKS[kind].daily * DAYS

export interface PlanSettings {
  /** 지금 가진 청휘석 */
  pyroxene: number
  /** 가진 모집 티켓으로 할 수 있는 모집 횟수 (10회 모집 티켓 1장 = 10) */
  tickets: number
  /** 모으는 청휘석 (항목별, 패키지는 따로) */
  income: Income
  /** 월간 패키지를 샀는지 (기본은 안 산 것) */
  packs: Record<PackKind, boolean>
  /** 뽑기로 고른 모집 (PlanTarget.key) */
  chosen: string[]
  /** 목표마다 뽑을 횟수 (PlanTarget.key → 평균만큼 또는 정한 횟수). 없으면 천장까지 */
  plans: Record<string, GoalPlan>
}

/** 목표에서 뽑을 횟수: 평균만큼(픽업이 나올 때까지 평균 횟수) 또는 직접 정한 횟수. 천장까지는 적지 않는다 */
export type GoalPlan = 'average' | number

const STORAGE_KEY = 'warpluck.bluearchive.plan.v1'
/** 저장값의 판. 2: 출석·참가 임무·점검 보상 칸이 생기고 이벤트 기본값이 900이 된 뒤 */
const SAVED_VERSION = 2
/** 기억해 두는 고른 모집 수 (넘치면 오래된 것부터 버린다) */
export const MAX_CHOSEN = 100

export const defaultSettings = (): PlanSettings => ({
  pyroxene: 0,
  tickets: 0,
  income: { ...DEFAULT_INCOME },
  packs: { monthly: false, half: false },
  chosen: [],
  plans: {},
})

const clampInt = (value: unknown, max: number, fallback: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(max, Math.max(0, Math.round(value))) : fallback

/** 저장해 둔 "목표마다 뽑을 횟수": 모양이 맞는 것만 남긴다 */
function readPlans(value: unknown): Record<string, GoalPlan> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return {}
  const plans: Record<string, GoalPlan> = {}
  for (const [key, plan] of Object.entries(value as Record<string, unknown>).slice(-MAX_CHOSEN)) {
    if (key.length > 80) continue
    if (plan === 'average') plans[key] = plan
    else if (typeof plan === 'number' && Number.isFinite(plan)) plans[key] = Math.min(HARD_PITY, Math.max(1, Math.round(plan)))
  }
  return plans
}

/** 이 브라우저에 저장해 둔 계획. 없거나 망가졌으면 기본값 */
export function loadSettings(): PlanSettings {
  const base = defaultSettings()
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return base
    const parsed = (JSON.parse(raw) ?? {}) as Partial<Record<keyof PlanSettings, unknown>>
    const packs = (parsed.packs ?? {}) as Partial<Record<PackKind, unknown>>
    // 예전에는 한 달 수입 한 칸(monthly)이었다: 항목별로 바뀌면서 그 값은 쓰지 않는다
    const income = (parsed.income && typeof parsed.income === 'object' ? { ...parsed.income } : {}) as Partial<Record<keyof Income, unknown>>
    if ((parsed as { v?: unknown }).v !== SAVED_VERSION) {
      // 바로 전 판의 값: 이벤트 기본값이던 540은 새 기본값으로 올리고, "그 밖에"는 비운다
      // (그때는 출석·점검 보상을 거기에 적으라고 했는데 이제 칸이 따로 있어서 두 번 세게 된다)
      if (income.event === 540) delete income.event
      delete income.extra
    }
    const amount = (key: Exclude<keyof Income, 'elimTicket'>) => clampInt(income[key], MAX_INCOME, base.income[key])
    return {
      pyroxene: clampInt(parsed.pyroxene, MAX_PYROXENE, base.pyroxene),
      tickets: clampInt(parsed.tickets, MAX_TICKETS, base.tickets),
      income: {
        daily: amount('daily'),
        weekly: amount('weekly'),
        attendance: amount('attendance'),
        arena: amount('arena'),
        raid: amount('raid'),
        elim: amount('elim'),
        elimTicket: income.elimTicket !== false,
        join: amount('join'),
        event: amount('event'),
        maintenance: amount('maintenance'),
        extra: amount('extra'),
      },
      packs: { monthly: packs.monthly === true, half: packs.half === true },
      chosen: Array.isArray(parsed.chosen)
        ? parsed.chosen.filter((key): key is string => typeof key === 'string' && key.length <= 80).slice(-MAX_CHOSEN)
        : [],
      plans: readPlans(parsed.plans),
    }
  } catch {
    return base
  }
}

export function saveSettings(settings: PlanSettings) {
  try {
    writeStored(STORAGE_KEY, JSON.stringify({ ...settings, v: SAVED_VERSION }))
  } catch {
    // 저장소를 못 쓰는 환경이면 이번 화면에서만 쓴다
  }
}

const PACK_KINDS = Object.keys(PACKS) as PackKind[]

/** 산 패키지가 한 달(30일)에 주는 청휘석 (끊기지 않게 계속 산다고 본다) */
const packIncome = (settings: PlanSettings) => PACK_KINDS.reduce((sum, kind) => sum + (settings.packs[kind] ? packTotal(kind) : 0), 0)

/**
 * 패키지를 오늘 사서 30일마다 다시 살 때 days일 동안 받는 청휘석: 매일 받는 것은 날수만큼, 바로 받는 것은 다시 살 때마다.
 * 처음 살 때 바로 받는 것(first)은, 이미 산 패키지라면 지금 가진 청휘석에 들어 있으니 세지 않는다
 */
const packGain = (kinds: PackKind[], days: number, first: boolean) =>
  kinds.reduce((sum, kind) => sum + PACKS[kind].daily * days + PACKS[kind].instant * (Math.floor(days / DAYS) + (first ? 1 : 0)), 0)

/** 총력전·대결전 한 시즌: 시작하는 때와 보상을 받는 때(끝난 뒤 정산) */
export interface Season {
  start: number
  at: number
}

/** 참가 임무를 할 수 있는 기간 (총력전·종합전술시험이 열려 있는 동안) */
export interface OpenPeriod {
  start: number
  end: number
}

/** 수입이 생기는 때 (밀리초). 이벤트는 시작하는 때 (정기 점검도 그날 있다고 본다) */
export interface IncomeTimes {
  raids: Season[]
  elims: Season[]
  events: number[]
  /** 종합전술시험 기간 */
  drills: OpenPeriod[]
}

/**
 * 미래시 일정에서 수입이 생기는 때를 고른다. 총력전(total_assault)과 대결전(elimination)만 세고 제약해제결전은 뺀다.
 * 이벤트는 새 이벤트와 복각만 센다 (복각도 스테이지 보상을 다시 받는다). 상설화된 이벤트, 메인·미니 스토리는 한 번만 받는 것이라 뺀다.
 * 같은 일정이 두 번 와도 한 번만 센다 (같은 종류의 시즌은 겹치지 않으니 같은 때는 하나로 본다)
 */
export function incomeTimes(schedule: FutureSchedule): IncomeTimes {
  const raids = new Map<number, Season>()
  const elims = new Map<number, Season>()
  const events = new Map<string, number>()
  const drills = new Map<number, OpenPeriod>()
  for (const content of schedule.contents) {
    if (content.type === 'joint_firing_drill' && content.endAt) {
      const start = Date.parse(content.startAt)
      const end = Date.parse(content.endAt)
      if (Number.isFinite(start) && Number.isFinite(end) && end > start && !drills.has(end)) drills.set(end, { start, end })
    } else if (content.type === 'raid' && content.endAt) {
      const seasons = content.raidType === 'total_assault' ? raids : content.raidType === 'elimination' ? elims : null
      const at = Date.parse(content.endAt) + SETTLE_MS
      const start = Date.parse(content.startAt)
      if (seasons && Number.isFinite(at) && !seasons.has(at)) seasons.set(at, { start: Number.isFinite(start) ? start : at, at })
    } else if (content.type === 'event' && content.runType !== 'permanent') {
      const start = Date.parse(content.startAt)
      if (Number.isFinite(start) && !events.has(content.id)) events.set(content.id, start)
    }
  }
  const byTime = (seasons: Map<number, Season>) => [...seasons.values()].sort((a, b) => a.at - b.at)
  return {
    raids: byTime(raids),
    elims: byTime(elims),
    events: [...events.values()].sort((a, b) => a - b),
    drills: [...drills.values()].sort((a, b) => a.end - b.end),
  }
}

/** 일정에 적힌 때들의 평균 간격 (날). 둘보다 적으면 fallback. 간격이 엉뚱해지지 않게 least~90일 안으로 */
function cycleDays(times: number[], fallback: number, least: number): number {
  if (times.length < 2) return fallback
  const days = (times[times.length - 1] - times[0]) / (times.length - 1) / DAY_MS
  return Math.min(90, Math.max(least, days))
}

/** 간격의 아래쪽 끝 (날): 같은 종류의 시즌은 두 주보다 촘촘하지 않고, 이벤트는 한 주보다 촘촘하지 않다 */
const RAID_LEAST_DAYS = 14
const EVENT_LEAST_DAYS = 7

/**
 * now 뒤부터 until까지 수입이 생기는 때. 일정에 적힌 것을 쓰고, 일정이 끝난 뒤로는 평균 간격으로 이어진다고 본다
 * (일정을 받지 못했거나 먼 뒤까지 나와 있지 않을 때)
 */
function comingTimes(listed: number[], now: number, until: number, fallbackDays: number, leastDays: number): number[] {
  const times = listed.filter((time) => time > now && time <= until)
  const step = cycleDays(listed, fallbackDays, leastDays) * DAY_MS
  for (let next = (listed.length > 0 ? Math.max(now, listed[listed.length - 1]) : now) + step; next <= until; next += step) times.push(next)
  return times
}

/**
 * 한 달(30일)에 모으는 양의 어림: 청휘석과, 대결전 티켓으로 하는 모집 횟수.
 * 총력전·대결전·이벤트는 일정에서 본 평균 간격으로 나눈다 (일정이 없으면 한 달에 한 번, 두 주에 한 번)
 */
export function monthlyEstimate(settings: PlanSettings, times: IncomeTimes | null): { pyroxene: number; ticketPulls: number } {
  const { income } = settings
  const perMonth = (listed: number[] | undefined, fallback: number, least: number) => DAYS / cycleDays(listed ?? [], fallback, least)
  const paidAt = (seasons: Season[] | undefined) => seasons?.map((season) => season.at)
  const elims = perMonth(paidAt(times?.elims), RAID_CYCLE_DAYS, RAID_LEAST_DAYS)
  const raids = perMonth(paidAt(times?.raids), RAID_CYCLE_DAYS, RAID_LEAST_DAYS)
  const drills = perMonth(
    times?.drills.map((drill) => drill.end),
    RAID_CYCLE_DAYS,
    RAID_LEAST_DAYS,
  )
  const pyroxene =
    (income.daily + income.arena) * DAYS +
    (income.weekly * DAYS) / 7 +
    (income.attendance * DAYS) / ATTENDANCE_DAYS +
    income.extra +
    packIncome(settings) +
    income.raid * raids +
    income.elim * elims +
    income.join * SEASON_DAYS * (raids + drills) +
    (income.event + income.maintenance) * perMonth(times?.events, EVENT_CYCLE_DAYS, EVENT_LEAST_DAYS)
  return {
    // 어림이라 십의 자리까지만
    pyroxene: Math.round(pyroxene / 10) * 10,
    // 티켓은 장 단위로 받는다
    ticketPulls: income.elimTicket ? TICKET_PULLS * Math.round(elims) : 0,
  }
}

/** 다가오는(또는 진행 중인) 픽업 모집의 학생 한 명 */
export interface PlanTarget {
  key: string
  student: string
  studentId: string | null
  /** 어느 스택에 쌓이는 모집인지 */
  kind: StackKind
  /** limited, fes, usual */
  type: string
  rerun: boolean
  since: string
  /** 픽업이 끝나는 때 (모르면 null) */
  until: string | null
  /** 한국 공지로 확정됐는지 (아니면 예상) */
  confirmed: boolean
  started: boolean
  /** 그 기간에 무료 100회 모집이 있는지 */
  free100: boolean
}

const kindOf = (type: string): StackKind | null =>
  STACK_TYPES.SPECIAL.includes(type) ? 'SPECIAL' : STACK_TYPES.NORMAL.includes(type) ? 'NORMAL' : null

/** 미래시에서 아직 끝나지 않은 픽업 모집을 시작하는 순서로 고른다 (배포·리콜렉트처럼 스택이 없는 모집은 뺀다). 같은 학생·같은 기간은 하나만 */
export function planTargets(schedule: FutureSchedule, now: number): PlanTarget[] {
  const targets = new Map<string, PlanTarget>()
  for (const content of schedule.contents) {
    for (const recruitment of content.recruitments ?? []) {
      const kind = kindOf(recruitment.type)
      if (!recruitment.pickup || !kind || !recruitment.student) continue
      const since = recruitment.since ?? content.startAt
      const listed = recruitment.until ?? content.endAt
      // 끝나는 날이 2년 넘게 먼 것(늘 열려 있는 모집을 먼 날짜로 적은 자료)은 끝나는 날을 모르는 것으로 본다:
      // 그날까지 모인다고 치면 숫자가 터무니없고, 그 뒤에 시작하는 모집의 숫자까지 그래프와 어긋난다
      const until = listed && Date.parse(listed) > now + MAX_AHEAD_MS ? null : listed
      const start = Date.parse(since)
      if (Number.isNaN(start) || (until && !(Date.parse(until) > now))) continue
      // 학생 번호는 나중에 붙기도 해서(한국 서버에 아직 없는 학생) 이름으로 부른다
      const key = `${recruitment.student}@${since}`.slice(0, 80)
      if (targets.has(key)) continue
      targets.set(key, {
        key,
        student: recruitment.student,
        studentId: recruitment.studentId,
        kind,
        type: recruitment.type,
        rerun: recruitment.rerun,
        since,
        until,
        confirmed: content.confirmed,
        started: start <= now,
        free100: (content.tags ?? []).includes('recruit_free_100'),
      })
    }
  }
  const end = (target: PlanTarget) => (target.until ? Date.parse(target.until) : Number.POSITIVE_INFINITY)
  return [...targets.values()].sort(
    (a, b) => Date.parse(a.since) - Date.parse(b.since) || end(a) - end(b) || (a.kind === b.kind ? 0 : a.kind === 'SPECIAL' ? -1 : 1),
  )
}

/** 예상 일정은 공지가 나오면서 며칠 당겨지거나 밀린다: 고른 모집은 같은 학생의 가장 가까운 시작일(이 안에서)로 다시 찾는다 */
const SHIFT_MS = 7 * DAY_MS

/**
 * 기억해 둔 "뽑을게요"가 지금 일정의 어느 모집인지. 기억은 "학생@시작하는 때"이고(예전에는 학생 번호로 적었다),
 * 날짜가 조금 바뀌었어도 같은 학생의 가장 가까운 모집으로 본다. 일정에서 사라진 모집은 빠진다
 */
export function chosenTargets(targets: PlanTarget[], chosen: string[]): Set<string> {
  const found = new Set<string>()
  for (const entry of chosen) {
    const at = entry.lastIndexOf('@')
    if (at < 1) continue
    const who = entry.slice(0, at)
    const when = Date.parse(entry.slice(at + 1))
    let best: PlanTarget | null = null
    let bestGap = Number.POSITIVE_INFINITY
    for (const target of targets) {
      if (target.student !== who && target.studentId !== who) continue
      const gap = Math.abs(Date.parse(target.since) - when)
      if (gap <= SHIFT_MS && gap < bestGap) {
        best = target
        bestGap = gap
      }
    }
    if (best) found.add(best.key)
  }
  return found
}

/**
 * 모집마다 정해 둔 뽑을 횟수 (PlanTarget.key → 횟수). 기억은 "학생@시작하는 때"다.
 * 지금 일정에 그대로 있는 것은 그 모집 것이고, 예상 일정이 며칠 바뀌어 이름이 안 맞는 것은 같은 학생의 가장 가까운 모집
 * (아직 정해 둔 것이 없는 모집)으로 본다. 고른 모집을 찾는 방식과 같다
 */
export function plansByTarget(targets: PlanTarget[], plans: Record<string, GoalPlan>): Map<string, GoalPlan> {
  const found = new Map<string, GoalPlan>()
  const keys = new Set(targets.map((target) => target.key))
  for (const [entry, plan] of Object.entries(plans)) if (keys.has(entry)) found.set(entry, plan)
  for (const [entry, plan] of Object.entries(plans)) {
    if (keys.has(entry)) continue
    const at = entry.lastIndexOf('@')
    if (at < 1) continue
    const who = entry.slice(0, at)
    const when = Date.parse(entry.slice(at + 1))
    let best: PlanTarget | null = null
    let bestGap = Number.POSITIVE_INFINITY
    for (const target of targets) {
      if (target.student !== who || found.has(target.key)) continue
      const gap = Math.abs(Date.parse(target.since) - when)
      if (gap <= SHIFT_MS && gap < bestGap) {
        best = target
        bestGap = gap
      }
    }
    if (best) found.set(best.key, plan)
  }
  return found
}

export interface PlanRow {
  target: PlanTarget
  chosen: boolean
  /** 오늘부터 그 모집이 끝나는 날까지의 날수 (끝나는 날을 모르면 시작하는 날까지) */
  days: number
  /** 그날까지 모이는 청휘석 (앞의 모집에 쓴 것을 뺀 뒤) */
  available: number
  /** 그날까지 끝나는 총력전·대결전, 시작하는 이벤트 수 (모이는 청휘석에 들어간 것) */
  counted: { raids: number; elims: number; events: number }
  /**
   * 뒤에 있는 목표(뽑기로 한 모집)를 모두 지키면서 이 모집 하나에서 뽑을 수 있는 횟수 (천장까지 다 되면 pulls와 같다).
   * 뒤에 목표가 없거나, 목표가 아니라 이 모집에 쓸 것이 모자라서 못 뽑는 것이면 null. 목표로 고른 모집 자신에게도 null
   */
  spare: number | null
  /** spare를 정한 목표 (가장 빠듯한 뒤쪽 목표의 학생 이름) */
  guard: string | null
  /** 그 목표가 이미 모자라는지 (그러면 spare는 0) */
  guardShort: boolean
  /** 그 목표와 같은 종류의 스택인지 (여기서 픽업이 나오면 스택이 0으로 돌아가서 목표까지 더 든다) */
  guardSameStack: boolean
  /** 천장(200스택)까지 남은 모집 횟수 */
  pulls: number
  /** 여기서 뽑으려는 횟수: 목표는 정해 둔 횟수(천장·평균·직접), 다른 모집은 천장까지. cost·short·after는 이 횟수 기준이다 */
  want: number
  /** 그날까지 모이는 것으로 뽑을 수 있는 횟수 (want를 넘지 않는다) */
  can: number
  /** 그만큼 뽑는 동안 픽업 학생이 나올 확률 (0~1). 목표 앞의 모집은 목표를 지키면서 뽑을 수 있는 횟수(spare) 기준 */
  chance: number
  /** 그중 모집 마일리지 보상 티켓으로 하는 횟수 */
  mileagePulls: number
  /** 그중 모집 티켓으로 하는 횟수 (가지고 있던 것과 대결전에서 받는 것) */
  ticketPulls: number
  /** 청휘석으로 내야 하는 양 */
  cost: number
  /** 모자라는 청휘석 (0이면 천장까지 갈 수 있다) */
  short: number
  /** 고른 모집이면, 천장까지 뽑은 뒤 남는 청휘석 */
  after: number
  /** 여기서 실제로 쓰는 청휘석: 목표는 뽑는 만큼(모자라면 뽑을 수 있는 만큼), 다른 모집은 0 */
  spent: number
}

/**
 * 모집 pulls회를 마일리지 mileage에서 시작해 할 때: 청휘석(이나 가진 티켓)으로 하는 횟수, 마일리지 보상 티켓으로 하는 횟수,
 * 다 하고 남는 마일리지 보상 티켓. banked는 같은 기간의 앞 모집에서 받고 남은 마일리지 보상 티켓
 */
function recruit(pulls: number, mileage: number, banked: number): { paid: number; free: number; left: number } {
  let paid = 0
  let free = 0
  let tickets = banked
  let current = mileage
  for (let i = 0; i < pulls; i++) {
    if (tickets > 0) {
      tickets--
      free++
    } else {
      paid++
    }
    current++
    if (TICKET_MILEAGE.includes(current)) tickets += 10
  }
  return { paid, free, left: tickets }
}

/**
 * 청휘석 budget과 가진 티켓 owned로 할 수 있는 모집 횟수 (최대 limit). 한 번씩 뽑아 본다:
 * 마일리지 보상 티켓이 있으면 그것부터, 없으면 가진 티켓, 그것도 없으면 청휘석
 */
function reachable(limit: number, mileage: number, banked: number, owned: number, budget: number): number {
  let tickets = banked
  let held = owned
  let pyroxene = budget
  let current = mileage
  let pulls = 0
  while (pulls < limit) {
    if (tickets > 0) tickets--
    else if (held > 0) held--
    else if (pyroxene >= PYROXENE_PER_PULL) pyroxene -= PYROXENE_PER_PULL
    else break
    pulls++
    current++
    if (TICKET_MILEAGE.includes(current)) tickets += 10
  }
  return pulls
}

/** stack번째까지 쌓인 스택에서 다음 모집(position번째)에 픽업 학생이 나올 확률: 200번째는 확정, 100번째는 ★3 확정에 그 반 */
const rateAt = (position: number) => (position >= HARD_PITY ? 1 : position === HALF_PITY ? HALF_PITY_RATE : PICKUP_RATE)

/** 지금 스택 stack에서 pulls회를 뽑는 동안 픽업 학생이 나올 확률 (0~1) */
export function pickupChance(stack: number, pulls: number): number {
  let miss = 1
  for (let position = stack + 1; position <= stack + pulls && miss > 0; position++) miss *= 1 - rateAt(position)
  return 1 - miss
}

/** 지금 스택 stack에서 픽업 학생이 나올 때까지 뽑는 횟수의 평균 (올림) */
export function averagePulls(stack: number): number {
  // 평균 = k회까지 안 나왔을 확률을 k = 0부터 모두 더한 값
  let miss = 1
  let mean = 0
  for (let position = stack + 1; position <= HARD_PITY && miss > 0; position++) {
    mean += miss
    miss *= 1 - rateAt(position)
  }
  return Math.max(1, Math.ceil(mean))
}

/** 목표에서 뽑을 횟수: 천장까지(기본), 평균만큼, 직접 정한 횟수. 천장까지 남은 횟수를 넘지 않는다 */
export function plannedPulls(plan: GoalPlan | undefined, stack: number): number {
  const toCeiling = HARD_PITY - stack
  if (plan === undefined) return toCeiling
  return Math.min(toCeiling, plan === 'average' ? averagePulls(stack) : Math.max(1, plan))
}

/** 모집 티켓 한 묶음: 쓸 수 있는 기간과 남은 횟수 */
interface TicketBatch {
  left: number
  from: number
  until: number
}

/** 모집 하나에 대해 미리 계산해 둔 것: 언제까지 얼마나 모이는지 (어디에 쓰는지와 상관없다) */
interface Slot {
  target: PlanTarget
  chosen: boolean
  /** 목표에서 뽑기로 정해 둔 횟수 (없으면 천장까지) */
  plan: GoalPlan | undefined
  start: number
  end: number
  days: number
  gathered: number
  counted: PlanRow['counted']
}

interface Prepared {
  slots: Slot[]
  /** 모집 티켓 묶음 (쓸 때마다 복사해서 쓴다) */
  batches: TicketBatch[]
  /** 그때까지 모이는 청휘석 (모집이 끝나는 때가 아닌 날에도 물어볼 수 있다: 잔고 그래프). 총력전·이벤트는 2년 뒤까지만 센다 */
  gatheredAt: (time: number) => number
}

/** 날수에 따라 더 모이는 청휘석 (목표가 모자랄 때 "이만큼 더 모으면"을 계산해 보려고 넣는다) */
type Bonus = (days: number) => number
const NO_BONUS: Bonus = () => 0

/**
 * 모집마다 끝나는 날까지 모이는 청휘석을 계산한다: 일일 임무·출석·전술 대회·그 밖에·패키지는 날수만큼, 주간 임무는 꽉 찬 주만큼,
 * 총력전·대결전은 그날까지 보상을 받는 시즌 수만큼, 이벤트는 그날 전에 시작하는 수만큼, 점검 보상은 이벤트가 시작하는 날수만큼,
 * 참가 임무는 총력전·종합전술시험이 열려 있는 날수만큼 (오늘은 한 것으로 보고 내일부터).
 * 이미 시작한 것은 받은 것으로 본다 (지금 가진 청휘석에 들어 있다): 시작한 이벤트, 그리고 진행 중인 시즌의 누적 점수 보상.
 * 순위 보상(총력전의 청휘석, 대결전의 티켓)은 시즌이 끝나야 받으니 진행 중인 시즌도 센다
 */
function prepare(targets: PlanTarget[], settings: PlanSettings, now: number, times: IncomeTimes | null): Prepared {
  const { income } = settings
  const perDay = income.daily + income.arena + income.attendance / ATTENDANCE_DAYS + income.extra / DAYS
  const bought = PACK_KINDS.filter((kind) => settings.packs[kind])
  const horizon = Math.min(
    now + MAX_AHEAD_MS,
    targets.reduce((last, target) => Math.max(last, Date.parse(target.until ?? target.since) || 0), now),
  )
  // 보상은 시즌이 끝나고 받지만 참가 임무는 열려 있는 동안 하므로, 마지막 모집 때 아직 열려 있는 시즌까지 본다
  const reach = horizon + SETTLE_MS + SEASON_DAYS * DAY_MS
  const coming = (seasons: Season[]) =>
    comingTimes(
      seasons.map((season) => season.at),
      now,
      reach,
      RAID_CYCLE_DAYS,
      RAID_LEAST_DAYS,
    )
  /** 지금 진행 중인 시즌의 보상 받는 때 */
  const running = (seasons: Season[]) => new Set(seasons.filter((season) => season.start <= now).map((season) => season.at))
  const raids = coming(times?.raids ?? [])
  const elims = coming(times?.elims ?? [])
  const events = comingTimes(times?.events ?? [], now, horizon, EVENT_CYCLE_DAYS, EVENT_LEAST_DAYS)
  const runningRaids = running(times?.raids ?? [])
  const runningElims = running(times?.elims ?? [])
  // 진행 중인 시즌은 누적 점수 보상을 뺀 만큼만 (총력전은 순위 보상, 대결전은 티켓만 남는다)
  const raidGain = (at: number) => (runningRaids.has(at) ? Math.max(0, income.raid - RAID_SCORE) : income.raid)
  const elimGain = (at: number) => (runningElims.has(at) ? 0 : income.elim)
  const total = (values: number[]) => values.reduce((sum, value) => sum + value, 0)

  // 참가 임무를 할 수 있는 날: 총력전·종합전술시험이 열려 있는 게임의 하루들 (한 시즌에 7일까지, 겹치는 날은 한 번만).
  // 일정에 적힌 기간을 쓰고, 그 뒤로는 평균 간격으로 이은 것. 일정에 종합전술시험이 하나도 없으면 총력전과 겹치지 않게 반 주기 어긋나게 잇는다
  const raidStart = new Map((times?.raids ?? []).map((season) => [season.at, season.start]))
  const drills = times?.drills ?? []
  const drillStart = new Map(drills.map((drill) => [drill.end, drill.start]))
  const drillEnds = comingTimes(
    drills.map((drill) => drill.end),
    drills.length > 0 ? now : now - (RAID_CYCLE_DAYS / 2) * DAY_MS,
    reach,
    RAID_CYCLE_DAYS,
    RAID_LEAST_DAYS,
  ).filter((end) => end > now)
  const today = gameDay(now)
  /** 참가 임무를 할 수 있는 게임의 하루 → 그날 임무를 할 수 있게 되는 때 (그날이 시작하는 때, 첫날은 시즌이 열리는 때) */
  const openDays = new Map<number, number>()
  for (const period of [
    ...raids.map((at) => ({ start: raidStart.get(at) ?? at - SETTLE_MS - SEASON_DAYS * DAY_MS, end: at - SETTLE_MS })),
    ...drillEnds.map((end) => ({ start: drillStart.get(end) ?? end - SEASON_DAYS * DAY_MS, end })),
  ]) {
    if (!(period.end > period.start)) continue
    const first = gameDay(period.start)
    const last = Math.min(gameDay(period.end - 1), first + SEASON_DAYS - 1)
    for (let day = Math.max(first, today + 1); day <= last; day++) {
      const from = Math.max(period.start, day * DAY_MS - GAME_DAY_SHIFT_MS)
      openDays.set(day, Math.min(from, openDays.get(day) ?? Number.POSITIVE_INFINITY))
    }
  }
  const joinable = [...openDays.values()]
  /** until 전에 참가 임무를 할 수 있는 날수 */
  const joinDays = (until: number) => joinable.filter((from) => from < until).length

  /** end까지 모이는 청휘석과 그 안에 든 것 */
  const gatherBy = (end: number): Pick<Slot, 'days' | 'gathered' | 'counted'> => {
    const days = Math.max(0, Math.floor((end - now) / DAY_MS))
    const paidRaids = raids.filter((at) => at <= end)
    const paidElims = elims.filter((at) => at <= end)
    const started = events.filter((at) => at < end)
    const gathered =
      Math.floor(perDay * days) +
      packGain(bought, days, false) +
      income.weekly * Math.floor(days / 7) +
      total(paidRaids.map(raidGain)) +
      total(paidElims.map(elimGain)) +
      income.join * joinDays(end) +
      income.event * started.length +
      // 같은 날 시작하는 이벤트가 둘이어도 점검은 한 번이다
      income.maintenance * new Set(started.map(gameDay)).size
    return { days, gathered, counted: { raids: paidRaids.length, elims: paidElims.length, events: started.length } }
  }

  const picked = chosenTargets(targets, settings.chosen)
  const planned = plansByTarget(targets, settings.plans)
  const slots = targets.map((target): Slot => {
    const end = Date.parse(target.until ?? target.since)
    return {
      target,
      chosen: picked.has(target.key),
      plan: planned.get(target.key),
      start: Math.max(now, Date.parse(target.since)),
      end,
      ...gatherBy(end),
    }
  })
  // 가지고 있던 티켓은 기한을 모르니 언제든 쓴다고 보고, 대결전에서 받는 티켓은 기한 안의 모집에만 쓴다
  const batches: TicketBatch[] = [
    { left: settings.tickets, from: Number.NEGATIVE_INFINITY, until: Number.POSITIVE_INFINITY },
    ...(income.elimTicket ? elims.map((at) => ({ left: TICKET_PULLS, from: at, until: at + TICKET_VALID_MS })) : []),
  ]
  return { slots, batches, gatheredAt: (time) => gatherBy(time).gathered }
}

/** 고르지 않은 모집 하나에서 pulls회를 뽑아 보는 경우 */
interface Probe {
  index: number
  pulls: number
}

/**
 * 모집을 시작하는 순서대로 훑으며 쓴다. 고른 모집(목표)은 천장까지 뽑는다고 보고(가장 나쁜 경우) 그만큼을 뒤의 모집에서 뺀다.
 * 스택은 같은 종류끼리 이어지므로, 고른 모집 뒤의 같은 종류 모집은 0스택에서 다시 시작한다.
 * 모집 마일리지는 같은 날 시작하는 모집끼리 이어 세고(받고 남은 보상 티켓도 넘긴다), 이미 진행 중인 모집은 적어 둔 마일리지에서 시작한다.
 *
 * probe를 주면 그 모집에서 그만큼 뽑았다고 치고, 그 뒤의 목표가 모자라지는지만 본다 (이때 rows는 쓰지 않는다). 가장 나쁜 경우로 친다:
 * 마지막 한 번에 픽업이 나와서 그 종류의 스택이 0으로 돌아간다 (안 나오면 스택이 이어져서 목표에는 오히려 덜 든다).
 * 돌려주는 failed: 그 모집 자신이 그만큼 뽑을 것이 없으면 'self', 뒤의 목표가 모자라면 그 학생 이름, 괜찮으면 null.
 * bonus는 날수에 따라 더 모이는 청휘석이다 (목표를 채우는 방법을 알아볼 때)
 */
function spend(
  prepared: Prepared,
  settings: PlanSettings,
  record: RecruitmentRecord,
  probe?: Probe,
  bonus: Bonus = NO_BONUS,
): { rows: PlanRow[]; failed: string | null } {
  const stack: Record<StackKind, number> = { SPECIAL: record.SPECIAL.current, NORMAL: record.NORMAL.current }
  /** 기간(시작하는 때)마다 지금까지 쌓인 마일리지와 남은 보상 티켓 */
  const periods = new Map<string, { mileage: number; banked: number }>()
  const batches = prepared.batches.map((batch) => ({ ...batch }))
  let spent = 0
  const rows: PlanRow[] = []
  for (const [index, slot] of prepared.slots.entries()) {
    const { target, chosen } = slot
    // 뽑아 보는 중에는 목표와 그 모집만 본다: 고르지 않은 다른 모집은 아무것도 쓰지 않는다
    if (probe && !chosen && index !== probe.index) continue
    const available = Math.max(0, settings.pyroxene + slot.gathered + Math.max(0, Math.floor(bonus(slot.days))) - spent)
    // 이 모집 기간에 쓸 수 있는 티켓: 기한이 먼저 끝나는 것부터 쓴다
    const usable = batches.filter((batch) => batch.left > 0 && batch.from <= slot.end && batch.until >= slot.start).sort((a, b) => a.until - b.until)
    const owned = usable.reduce((sum, batch) => sum + batch.left, 0)
    const before = stack[target.kind]
    const pulls = HARD_PITY - before
    // 목표는 정해 둔 횟수만큼(기본은 천장까지), 다른 모집은 천장까지 뽑는다고 보고 견준다
    const want = chosen ? plannedPulls(slot.plan, before) : pulls
    const period = periods.get(target.since) ?? { mileage: target.started ? record.mileage : 0, banked: 0 }
    const { paid, free } = recruit(want, period.mileage, period.banked)
    const ticketPulls = Math.min(owned, paid)
    const cost = (paid - ticketPulls) * PYROXENE_PER_PULL
    const short = Math.max(0, cost - available)
    // 뽑아 보는 중에는 목표가 모자라는지만 보면 된다 (몇 번까지 되는지는 화면에 보여 줄 때만 센다)
    const can = short === 0 ? want : probe && !chosen ? 0 : reachable(want, period.mileage, period.banked, owned, available)
    /** 이 모집에서 쓴 청휘석 */
    let here = 0
    /** done회를 뽑는다: 티켓을 먼저 쓰고 나머지는 청휘석으로. 청휘석이 모자라면 false */
    const pull = (done: number): boolean => {
      const used = recruit(done, period.mileage, period.banked)
      let usedOwned = Math.min(owned, used.paid)
      const pyroxene = (used.paid - usedOwned) * PYROXENE_PER_PULL
      if (pyroxene > available) return false
      spent += pyroxene
      here = pyroxene
      for (const batch of usable) {
        const take = Math.min(batch.left, usedOwned)
        batch.left -= take
        usedOwned -= take
      }
      periods.set(target.since, { mileage: period.mileage + done, banked: used.left })
      return true
    }
    if (chosen) {
      if (probe && index > probe.index && short > 0) return { rows, failed: target.student }
      // 모자라면 가진 만큼만 뽑고 스택을 그만큼 올린다. 뽑으려던 만큼 다 뽑았으면 픽업이 나온 것으로 보고 스택을 0으로 돌린다:
      // 천장까지 뽑았으면 확정이고, 그보다 적게 뽑기로 한 목표도 뒤의 모집에는 그쪽이 가장 나쁜 경우다 (안 나오면 스택이 이어져 덜 든다)
      pull(can)
      stack[target.kind] = short > 0 ? before + can : 0
    } else if (probe && index === probe.index && probe.pulls > 0) {
      if (!pull(probe.pulls)) return { rows, failed: 'self' }
      stack[target.kind] = 0
    }
    rows.push({
      target,
      chosen,
      days: slot.days,
      available,
      counted: slot.counted,
      spare: null,
      guard: null,
      guardShort: false,
      guardSameStack: false,
      pulls,
      want,
      can,
      chance: pickupChance(before, can),
      mileagePulls: free,
      ticketPulls,
      cost,
      short,
      after: Math.max(0, available - cost),
      spent: here,
    })
  }
  return { rows, failed: null }
}

/**
 * 모집마다 천장까지 갈 수 있는지 (모이는 양은 prepare, 쓰는 순서는 spend의 설명대로).
 * 목표(뽑기로 한 모집) 앞의 모집에는, 뒤의 목표를 모두 지키면서 그 모집 하나에서 뽑을 수 있는 횟수(spare)를 붙인다:
 * 그만큼 뽑았다고 치고 다시 계산해 보는 것이라 티켓, 같은 기간의 마일리지 보상, 같은 종류의 스택이 모두 들어간다
 */
export function planRows(targets: PlanTarget[], settings: PlanSettings, record: RecruitmentRecord, now: number, times: IncomeTimes | null = null): PlanRow[] {
  const prepared = prepare(targets, settings, now, times)
  const { rows } = spend(prepared, settings, record)
  const lastGoal = rows.reduce((last, row, index) => (row.chosen ? index : last), -1)
  for (const [index, row] of rows.entries()) {
    if (row.chosen || index > lastGoal) continue
    const probe = (pulls: number) => spend(prepared, settings, record, { index, pulls }).failed
    // 아무것도 안 뽑아도 모자라는 목표가 있으면 여유가 없다
    const already = probe(0)
    if (already !== null) {
      row.spare = 0
      row.chance = 0
      row.guard = already
      row.guardShort = true
      continue
    }
    // 뽑을 수 있는 가장 많은 횟수를 찾는다 (천장까지 다 되면 그대로)
    let most = 0
    let stopped = probe(row.pulls)
    if (stopped === null) most = row.pulls
    else {
      let over = row.pulls
      while (over - most > 1) {
        const middle = Math.floor((most + over) / 2)
        const failed = probe(middle)
        if (failed === null) most = middle
        else {
          over = middle
          stopped = failed
        }
      }
    }
    // 목표 때문이 아니라 그 모집에 쓸 것이 모자라서 멈춘 것이면, 목표 이야기를 하지 않는다 (보통 줄처럼 보여 준다)
    if (stopped === 'self') continue
    const goal = rows.find((other, at) => at > index && other.chosen && (stopped === null || other.target.student === stopped))
    row.spare = most
    row.chance = pickupChance(HARD_PITY - row.pulls, most)
    row.guard = goal?.target.student ?? stopped
    row.guardSameStack = goal?.target.kind === row.target.kind
  }
  return rows
}

/** 날짜별 잔고의 한 점 */
export interface BalancePoint {
  time: number
  /** 그때 가진 청휘석: 지금 가진 것 + 그때까지 모이는 것 − 그때까지 끝난 목표에 쓴 것 */
  balance: number
  /** 목표에 쓴 바로 뒤의 점이면 그 목표 (BalanceSeries.drops의 번호) */
  drop: number | null
}

/** 목표 하나에 쓰는 것 (그 모집이 끝나는 때에 쓴다고 본다: 그때까지 모은 것으로 뽑는다는 계산과 같다) */
export interface BalanceDrop {
  key: string
  student: string
  time: number
  /** 쓰기 바로 전과 쓴 뒤의 잔고 */
  before: number
  after: number
  spent: number
  /** 뽑는 횟수(모자라면 뽑을 수 있는 만큼)와 뽑으려던 횟수 */
  pulls: number
  want: number
  /** 뽑으려던 만큼 뽑기에 모자라는 청휘석 (0이면 다 뽑는다) */
  short: number
}

/** 모집이 끝나는 때마다의 잔고 (같은 숫자를 표로 보여 줄 때). 끝나는 때를 모르는 모집은 시작하는 때 */
export interface BalanceMoment {
  time: number
  /** 그때 끝나는 목표 (drops의 번호) */
  drops: number[]
  before: number
  spent: number
  after: number
}

export interface BalanceSeries {
  start: number
  end: number
  /** 오늘부터 마지막 모집이 끝나는 때까지 하루 간격의 점. 목표에 쓰는 때에는 쓰기 전과 쓴 뒤 두 점이 같은 때에 있다 */
  points: BalancePoint[]
  drops: BalanceDrop[]
  moments: BalanceMoment[]
  /** 가장 많을 때의 잔고 */
  peak: number
}

/**
 * 날짜별 잔고: 오늘 가진 청휘석에서 시작해 모이는 대로 늘고, 목표(뽑기로 한 모집)가 끝나는 때에 그 목표에 쓰는 만큼 줄어든다.
 * 숫자는 planRows와 같은 계산에서 나온다: 목표에 쓰기 바로 전의 잔고는 그 줄의 "모이는 청휘석", 쓰는 양은 그 줄이 청휘석으로 내는 양
 * (모집이 시작한 순서대로 끝나는 보통의 일정에서)
 */
export function balanceSeries(targets: PlanTarget[], settings: PlanSettings, record: RecruitmentRecord, now: number, times: IncomeTimes | null = null): BalanceSeries {
  const prepared = prepare(targets, settings, now, times)
  const { rows } = spend(prepared, settings, record)
  // 끝나는 때가 2년 안인 모집만 그린다. 그보다 먼 날짜는 일정이 잘못 온 것으로 보고 뺀다
  // (모이는 양을 그 앞까지만 세므로, 그 뒤에 쓰는 것을 넣으면 숫자가 줄의 숫자와 어긋난다)
  const within = rows.map((row, index) => ({ row, time: Math.max(now, prepared.slots[index].end) })).filter(({ time }) => time <= now + MAX_AHEAD_MS)
  const end = within.reduce((last, { time }) => Math.max(last, time), now)
  const goals = within
    .filter(({ row }) => row.chosen)
    // 같은 때에 끝나는 목표는 쓰는 순서(시작한 순서)대로
    .sort((a, b) => a.time - b.time)
  const stops = new Set<number>([end])
  for (let time = now; time < end; time += DAY_MS) stops.add(time)
  for (const { time } of within) stops.add(time)
  const have = (time: number) => settings.pyroxene + prepared.gatheredAt(time)

  const points: BalancePoint[] = []
  const drops: BalanceDrop[] = []
  let used = 0
  let next = 0
  for (const time of [...stops].sort((a, b) => a - b)) {
    const total = have(time)
    points.push({ time, balance: total - used, drop: null })
    for (; next < goals.length && goals[next].time === time; next++) {
      const { row } = goals[next]
      drops.push({
        key: row.target.key,
        student: row.target.student,
        time,
        before: total - used,
        after: total - used - row.spent,
        spent: row.spent,
        pulls: row.can,
        want: row.want,
        short: row.short,
      })
      used += row.spent
      points.push({ time, balance: total - used, drop: drops.length - 1 })
    }
  }

  const byEnd = new Map<number, BalanceMoment>()
  for (const { time } of within) {
    if (byEnd.has(time)) continue
    const at = points.filter((point) => point.time === time)
    byEnd.set(time, { time, drops: [], before: at[0].balance, spent: 0, after: at[at.length - 1].balance })
  }
  for (const [index, drop] of drops.entries()) {
    const moment = byEnd.get(drop.time)
    if (!moment) continue
    moment.drops.push(index)
    moment.spent += drop.spent
  }
  return {
    start: now,
    end,
    points,
    drops,
    moments: [...byEnd.values()].sort((a, b) => a.time - b.time),
    peak: points.reduce((most, point) => Math.max(most, point.balance), 0),
  }
}

/** 목표가 모자랄 때 채우는 방법 */
export interface GoalAdvice {
  /** 하루에 이만큼 더 모으면 갈 수 있다. 더 모을 날이 없으면 null */
  perDay: number | null
  /** 아직 안 산 패키지를 지금 사면: 갈 수 있게 되는 가장 작은 묶음, 다 사도 안 되면 다 샀을 때 모자라는 양. 살 패키지가 없으면 null */
  packs: { kinds: PackKind[]; short: number } | null
}

/** 패키지를 지금 사서 30일마다 계속 살 때 days일 동안 받는 청휘석 (지금 바로 받는 것까지) */
const packBonus =
  (kinds: PackKind[]): Bonus =>
  (days) =>
    packGain(kinds, days, true)

/**
 * 모자라는 목표를 채우는 방법. 더 모으는 양을 넣고 처음부터 다시 계산해 보는 것이라, 앞의 목표가 먼저 가져가는 것까지 들어간다
 */
export function goalAdvice(targets: PlanTarget[], settings: PlanSettings, record: RecruitmentRecord, now: number, times: IncomeTimes | null, key: string): GoalAdvice {
  const prepared = prepare(targets, settings, now, times)
  const shortWith = (bonus: Bonus) => spend(prepared, settings, record, undefined, bonus).rows.find((row) => row.target.key === key)?.short ?? 0
  // 하루에 더 모아야 하는 가장 작은 양
  let perDay: number | null = null
  if (shortWith((days) => MAX_INCOME * days) === 0) {
    let low = 0
    let high = MAX_INCOME
    while (high - low > 1) {
      const middle = Math.floor((low + high) / 2)
      if (shortWith((days) => middle * days) === 0) high = middle
      else low = middle
    }
    perDay = high
  }
  // 안 산 패키지: 작은 것부터 사 본다
  const unbought = PACK_KINDS.filter((kind) => !settings.packs[kind]).sort((a, b) => packTotal(a) - packTotal(b))
  let packs: GoalAdvice['packs'] = null
  const choices = unbought.length > 1 ? [...unbought.map((kind) => [kind]), unbought] : unbought.map((kind) => [kind])
  for (const kinds of choices) {
    packs = { kinds, short: shortWith(packBonus(kinds)) }
    if (packs.short === 0) break
  }
  return { perDay, packs }
}
