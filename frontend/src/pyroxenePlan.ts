import { HARD_PITY, PYROXENE_PER_PULL, STACK_TYPES, TICKET_MILEAGE, type RecruitmentRecord } from './bluearchive'
import type { FutureSchedule, StackKind } from './types'

/**
 * 블루 아카이브 청휘석 계획: 지금 가진 청휘석과 앞으로 모으는 청휘석으로, 다가오는 픽업 모집마다 천장(200스택)까지 갈 수 있는지 본다.
 * 모으는 양은 항목별로 센다: 일일·주간 임무와 전술 대회는 날수만큼, 총력전·대결전·이벤트는 미래시 일정의 날짜에 맞춰.
 * 메인 스토리와 임무처럼 한 번만 받는 것은 넣지 않는다. 순위에 따라 달라지는 값은 고쳐 쓸 수 있게 한다.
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
  /** 전술 대회 일일 보상: 하루에 (순위에 따라 다르다) */
  arena: number
  /** 총력전 한 시즌: 순위 보상 + 누적 점수 보상 */
  raid: number
  /** 대결전 한 시즌의 청휘석: 누적 점수 보상 */
  elim: number
  /** 대결전 순위 보상의 10회 모집 티켓을 받는지 (등급과 상관없이 1장) */
  elimTicket: boolean
  /** 이벤트 하나: 스테이지 첫 클리어·3성 보상 */
  event: number
  /** 그 밖에 한 달(30일)에: 출석, 점검 보상, 쿠폰처럼 위에 없는 것 */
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
/** 10회 모집 티켓 한 장으로 하는 모집 횟수 */
export const TICKET_PULLS = 10

/**
 * 기본값. 일일 20·주간 120·누적 점수 650·이벤트 540(퀘스트 360 + 챌린지 180)은 게임 자료와 같고,
 * 전술 대회(하루 20)와 총력전 등급(골드)은 순위에 따라 달라서 가운데쯤으로 잡았다
 */
export const DEFAULT_INCOME: Income = {
  daily: 20,
  weekly: 120,
  arena: 20,
  raid: raidTotal(1000),
  elim: RAID_SCORE,
  elimTicket: true,
  event: 540,
  extra: 0,
}

/** 일정에서 간격을 알 수 없을 때 쓰는 주기 (날): 총력전·대결전은 한 달에 한 번쯤, 이벤트는 두 주에 한 번쯤 */
const RAID_CYCLE_DAYS = 30
const EVENT_CYCLE_DAYS = 14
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
}

const STORAGE_KEY = 'warpluck.bluearchive.plan.v1'
/** 기억해 두는 고른 모집 수 (넘치면 오래된 것부터 버린다) */
export const MAX_CHOSEN = 100

export const defaultSettings = (): PlanSettings => ({
  pyroxene: 0,
  tickets: 0,
  income: { ...DEFAULT_INCOME },
  packs: { monthly: false, half: false },
  chosen: [],
})

const clampInt = (value: unknown, max: number, fallback: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(max, Math.max(0, Math.round(value))) : fallback

/** 이 브라우저에 저장해 둔 계획. 없거나 망가졌으면 기본값 */
export function loadSettings(): PlanSettings {
  const base = defaultSettings()
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return base
    const parsed = (JSON.parse(raw) ?? {}) as Partial<Record<keyof PlanSettings, unknown>>
    const packs = (parsed.packs ?? {}) as Partial<Record<PackKind, unknown>>
    // 예전에는 한 달 수입 한 칸(monthly)이었다: 항목별로 바뀌면서 그 값은 쓰지 않는다
    const income = (parsed.income && typeof parsed.income === 'object' ? parsed.income : {}) as Partial<Record<keyof Income, unknown>>
    const amount = (key: Exclude<keyof Income, 'elimTicket'>) => clampInt(income[key], MAX_INCOME, base.income[key])
    return {
      pyroxene: clampInt(parsed.pyroxene, MAX_PYROXENE, base.pyroxene),
      tickets: clampInt(parsed.tickets, MAX_TICKETS, base.tickets),
      income: {
        daily: amount('daily'),
        weekly: amount('weekly'),
        arena: amount('arena'),
        raid: amount('raid'),
        elim: amount('elim'),
        elimTicket: income.elimTicket !== false,
        event: amount('event'),
        extra: amount('extra'),
      },
      packs: { monthly: packs.monthly === true, half: packs.half === true },
      chosen: Array.isArray(parsed.chosen)
        ? parsed.chosen.filter((key): key is string => typeof key === 'string' && key.length <= 80).slice(-MAX_CHOSEN)
        : [],
    }
  } catch {
    return base
  }
}

export function saveSettings(settings: PlanSettings) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(settings))
  } catch {
    // 저장소를 못 쓰는 환경이면 이번 화면에서만 쓴다
  }
}

/** 산 패키지가 한 달(30일)에 주는 청휘석 (끊기지 않게 계속 산다고 본다) */
const packIncome = (settings: PlanSettings) =>
  (Object.keys(PACKS) as PackKind[]).reduce((sum, kind) => sum + (settings.packs[kind] ? packTotal(kind) : 0), 0)

/** 총력전·대결전 한 시즌: 시작하는 때와 보상을 받는 때(끝난 뒤 정산) */
export interface Season {
  start: number
  at: number
}

/** 수입이 생기는 때 (밀리초). 이벤트는 시작하는 때 */
export interface IncomeTimes {
  raids: Season[]
  elims: Season[]
  events: number[]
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
  for (const content of schedule.contents) {
    if (content.type === 'raid' && content.endAt) {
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
  return { raids: byTime(raids), elims: byTime(elims), events: [...events.values()].sort((a, b) => a - b) }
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
  const pyroxene =
    (income.daily + income.arena) * DAYS +
    (income.weekly * DAYS) / 7 +
    income.extra +
    packIncome(settings) +
    income.raid * perMonth(paidAt(times?.raids), RAID_CYCLE_DAYS, RAID_LEAST_DAYS) +
    income.elim * elims +
    income.event * perMonth(times?.events, EVENT_CYCLE_DAYS, EVENT_LEAST_DAYS)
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
      const until = recruitment.until ?? content.endAt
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

export interface PlanRow {
  target: PlanTarget
  chosen: boolean
  /** 오늘부터 그 모집이 끝나는 날까지의 날수 (끝나는 날을 모르면 시작하는 날까지) */
  days: number
  /** 그날까지 모이는 청휘석 (앞의 모집에 쓴 것을 뺀 뒤) */
  available: number
  /** 그날까지 끝나는 총력전·대결전, 시작하는 이벤트 수 (모이는 청휘석에 들어간 것) */
  counted: { raids: number; elims: number; events: number }
  /** 천장(200스택)까지 남은 모집 횟수 */
  pulls: number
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

/** 청휘석 budget과 가진 티켓 owned로 할 수 있는 모집 횟수 (최대 limit) */
function reachable(limit: number, mileage: number, banked: number, owned: number, budget: number): number {
  let pulls = 0
  for (let next = 1; next <= limit; next++) {
    const paid = Math.max(0, recruit(next, mileage, banked).paid - owned)
    if (paid * PYROXENE_PER_PULL > budget) break
    pulls = next
  }
  return pulls
}

/** 모집 티켓 한 묶음: 쓸 수 있는 기간과 남은 횟수 */
interface TicketBatch {
  left: number
  from: number
  until: number
}

/**
 * 모집마다 천장까지 갈 수 있는지. 고른 모집은 천장까지 뽑는다고 보고(가장 나쁜 경우) 그만큼을 뒤의 모집에서 뺀다.
 * 스택은 같은 종류끼리 이어지므로, 고른 모집 뒤의 같은 종류 모집은 0스택에서 다시 시작한다.
 * 모집 마일리지는 같은 날 시작하는 모집끼리 이어 세고(받고 남은 보상 티켓도 넘긴다), 이미 진행 중인 모집은 적어 둔 마일리지에서 시작한다.
 * 모이는 청휘석은 그 모집이 끝나는 날까지: 일일 임무·전술 대회·그 밖에·패키지는 날수만큼, 주간 임무는 꽉 찬 주만큼,
 * 총력전·대결전은 그날까지 보상을 받는 시즌 수만큼, 이벤트는 그날 전에 시작하는 수만큼.
 * 이미 시작한 것은 받은 것으로 본다 (지금 가진 청휘석에 들어 있다): 시작한 이벤트, 그리고 진행 중인 시즌의 누적 점수 보상.
 * 순위 보상(총력전의 청휘석, 대결전의 티켓)은 시즌이 끝나야 받으니 진행 중인 시즌도 센다
 */
export function planRows(targets: PlanTarget[], settings: PlanSettings, record: RecruitmentRecord, now: number, times: IncomeTimes | null = null): PlanRow[] {
  const { income } = settings
  const perDay = income.daily + income.arena + (income.extra + packIncome(settings)) / DAYS
  const horizon = Math.min(
    now + MAX_AHEAD_MS,
    targets.reduce((last, target) => Math.max(last, Date.parse(target.until ?? target.since) || 0), now),
  )
  const coming = (seasons: Season[], fallbackDays: number) =>
    comingTimes(
      seasons.map((season) => season.at),
      now,
      horizon,
      fallbackDays,
      RAID_LEAST_DAYS,
    )
  /** 지금 진행 중인 시즌의 보상 받는 때 */
  const running = (seasons: Season[]) => new Set(seasons.filter((season) => season.start <= now).map((season) => season.at))
  const raids = coming(times?.raids ?? [], RAID_CYCLE_DAYS)
  const elims = coming(times?.elims ?? [], RAID_CYCLE_DAYS)
  const events = comingTimes(times?.events ?? [], now, horizon, EVENT_CYCLE_DAYS, EVENT_LEAST_DAYS)
  const runningRaids = running(times?.raids ?? [])
  const runningElims = running(times?.elims ?? [])
  // 진행 중인 시즌은 누적 점수 보상을 뺀 만큼만 (총력전은 순위 보상, 대결전은 티켓만 남는다)
  const raidGain = (at: number) => (runningRaids.has(at) ? Math.max(0, income.raid - RAID_SCORE) : income.raid)
  const elimGain = (at: number) => (runningElims.has(at) ? 0 : income.elim)
  const total = (values: number[]) => values.reduce((sum, value) => sum + value, 0)
  const stack: Record<StackKind, number> = { SPECIAL: record.SPECIAL.current, NORMAL: record.NORMAL.current }
  /** 기간(시작하는 때)마다 지금까지 쌓인 마일리지와 남은 보상 티켓 */
  const periods = new Map<string, { mileage: number; banked: number }>()
  const picked = chosenTargets(targets, settings.chosen)
  let spent = 0
  // 가지고 있던 티켓은 기한을 모르니 언제든 쓴다고 보고, 대결전에서 받는 티켓은 기한 안의 모집에만 쓴다
  const batches: TicketBatch[] = [
    { left: settings.tickets, from: Number.NEGATIVE_INFINITY, until: Number.POSITIVE_INFINITY },
    ...(income.elimTicket ? elims.map((at) => ({ left: TICKET_PULLS, from: at, until: at + TICKET_VALID_MS })) : []),
  ]
  return targets.map((target) => {
    const chosen = picked.has(target.key)
    const end = Date.parse(target.until ?? target.since)
    const start = Math.max(now, Date.parse(target.since))
    const days = Math.max(0, Math.floor((end - now) / DAY_MS))
    const paidRaids = raids.filter((at) => at <= end)
    const paidElims = elims.filter((at) => at <= end)
    const counted = { raids: paidRaids.length, elims: paidElims.length, events: events.filter((at) => at < end).length }
    const gathered =
      Math.floor(perDay * days) +
      income.weekly * Math.floor(days / 7) +
      total(paidRaids.map(raidGain)) +
      total(paidElims.map(elimGain)) +
      income.event * counted.events
    const available = Math.max(0, settings.pyroxene + gathered - spent)
    // 이 모집 기간에 쓸 수 있는 티켓: 기한이 먼저 끝나는 것부터 쓴다
    const usable = batches.filter((batch) => batch.left > 0 && batch.from <= end && batch.until >= start).sort((a, b) => a.until - b.until)
    const owned = usable.reduce((sum, batch) => sum + batch.left, 0)
    const pulls = HARD_PITY - stack[target.kind]
    const period = periods.get(target.since) ?? { mileage: target.started ? record.mileage : 0, banked: 0 }
    const { paid, free } = recruit(pulls, period.mileage, period.banked)
    const ticketPulls = Math.min(owned, paid)
    const cost = (paid - ticketPulls) * PYROXENE_PER_PULL
    const short = Math.max(0, cost - available)
    if (chosen) {
      // 모자라면 가진 만큼만 뽑고 스택을 그만큼 올린다
      const done = short > 0 ? reachable(pulls, period.mileage, period.banked, owned, available) : pulls
      const used = recruit(done, period.mileage, period.banked)
      let usedOwned = Math.min(owned, used.paid)
      spent += (used.paid - usedOwned) * PYROXENE_PER_PULL
      for (const batch of usable) {
        const take = Math.min(batch.left, usedOwned)
        batch.left -= take
        usedOwned -= take
      }
      periods.set(target.since, { mileage: period.mileage + done, banked: used.left })
      stack[target.kind] = short > 0 ? stack[target.kind] + done : 0
    }
    return { target, chosen, days, available, counted, pulls, mileagePulls: free, ticketPulls, cost, short, after: Math.max(0, available - cost) }
  })
}
