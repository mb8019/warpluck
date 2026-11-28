import { HARD_PITY, PYROXENE_PER_PULL, STACK_TYPES, TICKET_MILEAGE, type RecruitmentRecord } from './bluearchive'
import type { FutureSchedule, StackKind } from './types'

/**
 * 블루 아카이브 청휘석 계획: 지금 가진 청휘석과 한 달 수입으로, 다가오는 픽업 모집마다 천장(200스택)까지 갈 수 있는지 본다.
 * 계산은 브라우저 안에서만 하고 서버로 보내지 않는다. 수입 숫자는 공식 값이 아니라서 모두 고칠 수 있게 한다
 */

/** 패키지 없이 한 달(30일)에 모으는 청휘석의 기본값. 커뮤니티에서 말하는 8,000~15,000 사이에서 낮게 잡았다 */
export const DEFAULT_MONTHLY = 10_000
export const MAX_PYROXENE = 9_999_999
export const MAX_TICKETS = 9_999
export const MAX_MONTHLY = 99_999
const DAYS = 30
const DAY_MS = 86_400_000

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
  /** 패키지 없이 한 달(30일)에 모으는 청휘석 */
  monthly: number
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
  monthly: DEFAULT_MONTHLY,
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
    return {
      pyroxene: clampInt(parsed.pyroxene, MAX_PYROXENE, base.pyroxene),
      tickets: clampInt(parsed.tickets, MAX_TICKETS, base.tickets),
      monthly: clampInt(parsed.monthly, MAX_MONTHLY, base.monthly),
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

/** 한 달(30일) 수입: 내가 적은 수입에 산 패키지를 더한다 (패키지는 끊기지 않게 계속 산다고 본다) */
export function monthlyIncome(settings: PlanSettings): number {
  return settings.monthly + (Object.keys(PACKS) as PackKind[]).reduce((sum, kind) => sum + (settings.packs[kind] ? packTotal(kind) : 0), 0)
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
  /** 천장(200스택)까지 남은 모집 횟수 */
  pulls: number
  /** 그중 모집 마일리지 보상 티켓으로 하는 횟수 */
  mileagePulls: number
  /** 그중 가지고 있던 티켓으로 하는 횟수 */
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

/**
 * 모집마다 천장까지 갈 수 있는지. 고른 모집은 천장까지 뽑는다고 보고(가장 나쁜 경우) 그만큼을 뒤의 모집에서 뺀다.
 * 스택은 같은 종류끼리 이어지므로, 고른 모집 뒤의 같은 종류 모집은 0스택에서 다시 시작한다.
 * 모집 마일리지는 같은 날 시작하는 모집끼리 이어 세고(받고 남은 보상 티켓도 넘긴다), 이미 진행 중인 모집은 적어 둔 마일리지에서 시작한다
 */
export function planRows(targets: PlanTarget[], settings: PlanSettings, record: RecruitmentRecord, now: number): PlanRow[] {
  const perDay = monthlyIncome(settings) / DAYS
  const stack: Record<StackKind, number> = { SPECIAL: record.SPECIAL.current, NORMAL: record.NORMAL.current }
  /** 기간(시작하는 때)마다 지금까지 쌓인 마일리지와 남은 보상 티켓 */
  const periods = new Map<string, { mileage: number; banked: number }>()
  const picked = chosenTargets(targets, settings.chosen)
  let spent = 0
  let owned = settings.tickets
  return targets.map((target) => {
    const chosen = picked.has(target.key)
    const end = Date.parse(target.until ?? target.since)
    const days = Math.max(0, Math.floor((end - now) / DAY_MS))
    const available = Math.max(0, settings.pyroxene + Math.floor(perDay * days) - spent)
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
      const usedOwned = Math.min(owned, used.paid)
      spent += (used.paid - usedOwned) * PYROXENE_PER_PULL
      owned -= usedOwned
      periods.set(target.since, { mileage: period.mileage + done, banked: used.left })
      stack[target.kind] = short > 0 ? stack[target.kind] + done : 0
    }
    return { target, chosen, days, available, pulls, mileagePulls: free, ticketPulls, cost, short, after: Math.max(0, available - cost) }
  })
}
