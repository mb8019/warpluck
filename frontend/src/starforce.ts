import { writeStored } from './accountData'
import { solveStarforce, spreadOf, type Solved, type Spread, type Step } from './starforceMath'

/**
 * 메이플스토리 스타포스 계산기의 규칙 (한국 서버, 일반 장비). 계산은 브라우저 안에서만 하고 서버로 보내지 않는다.
 *
 * 어디서 온 숫자인지:
 * - 확률: 2025년 3월 20일 개편 공지의 15~29성 표에, 2026년 3월 19일 공지("스타캐치가 삭제되며 … 성공 확률은 항상 적용")의 규칙을 입힌 값.
 *   0~19성은 2026년 9월 17일 공지의 표에 찍힌 값과 끝자리까지 같다 (성공 ×1.05, 파괴는 남은 확률에 비례해 줄어든다).
 *   20~29성은 같은 규칙으로 계산한 값이다 (공지에 표로 찍힌 적은 없다)
 * - 최대 별·파괴 방지(15~17성, 비용 3배)·할인(MVP·PC방, 17성까지)·흔적 복구에 드는 장비 수: 공식 가이드와 공지
 * - 메소 비용: 공식 글에는 식이 없다. 커뮤니티에 알려진 식을 쓴다 (화면에도 그렇게 적는다)
 * - 할인이 겹치는 방식(MVP와 PC방은 더하고 썬데이는 곱한다)도 커뮤니티에 알려진 대로다
 * 슈페리얼 장비는 규칙이 달라서(하락·찬스 타임) 다루지 않는다
 */

export const MIN_LEVEL = 20
export const MAX_LEVEL = 300
export const TOP_STAR = 30
export const MAX_MESO = 999_999_999_999

/** 장비 레벨별 최대 별 (공식 가이드 "스타포스 강화") */
export function maxStar(level: number): number {
  if (level < 95) return 5
  if (level < 108) return 8
  if (level < 118) return 10
  if (level < 128) return 15
  if (level < 138) return 20
  return TOP_STAR
}

/** 스타캐치가 있던 때의 기본 성공 확률 (%). 지금은 늘 1.05배가 적용된다 */
const BASE_SUCCESS = [95, 90, 85, 85, 80, 75, 70, 65, 60, 55, 50, 45, 40, 35, 30, 30, 30, 15, 15, 15, 30, 15, 15, 10, 10, 10, 7, 5, 3, 1]
/** 15성부터의 기본 파괴 확률 (%) */
const BASE_DESTROY = [2.1, 2.1, 6.8, 6.8, 8.5, 10.5, 12.75, 17, 18, 18, 18, 18.6, 19, 19.4, 19.8]
const CATCH = 1.05
/** 파괴가 시작되는 별 */
export const DESTROY_FROM = 15
/** 파괴 방지를 걸 수 있는 별 (15·16·17성에서 강화할 때) */
export const GUARD_STARS = [15, 16, 17] as const
/** 온전히 복구해도 흔적에 남는 별의 한도 */
const TRACE_CAP = 22
/** 장비 하나만 내고 복구할 때의 별 */
const PLAIN_RESTORE = 12

/** 별마다의 지금 확률 (이벤트·파괴 방지 없이). 0과 1 사이 */
export function odds(star: number, caught = true): { success: number; destroy: number } {
  const before = BASE_SUCCESS[star] / 100
  // 스타캐치가 있던 때(2026-03-19 전)에 스타캐치 없이 한 시도는 표의 확률 그대로다 (운 분석이 지난 기록을 견줄 때 쓴다)
  const success = before * (caught ? CATCH : 1)
  const destroyBefore = star >= DESTROY_FROM ? BASE_DESTROY[star - DESTROY_FROM] / 100 : 0
  // 성공 확률이 오른 만큼, 남은 확률(유지·파괴)이 같은 비율로 줄어든다
  return { success, destroy: (destroyBefore * (1 - success)) / (1 - before) }
}

/** 비용 식의 나눗수 (별마다). 10성부터는 (별+1)의 2.7제곱을 쓴다 */
const DIVISOR: Record<number, number> = { 10: 571, 11: 314, 12: 214, 13: 157, 14: 107, 17: 150, 18: 70, 19: 45, 21: 125 }

/** 할인 없이 한 번 강화하는 데 드는 메소 (커뮤니티에 알려진 식). 장비 레벨은 10 단위로 내려서 쓴다 */
export function baseCost(level: number, star: number): number {
  const tens = Math.floor(level / 10) * 10
  const raw = star < 10 ? (tens ** 3 * (star + 1)) / 36 : (tens ** 3 * (star + 1) ** 2.7) / (DIVISOR[star] ?? 200)
  return Math.round((1000 + raw) / 100) * 100
}

/** MVP 등급별 할인 (17성까지) */
export const MVP_GRADES = [
  { key: 'none', label: '없음·브론즈', rate: 0 },
  { key: 'silver', label: '실버 (3%)', rate: 0.03 },
  { key: 'gold', label: '골드 (5%)', rate: 0.05 },
  { key: 'diamond', label: '다이아 이상 (10%)', rate: 0.1 },
] as const
export type Mvp = (typeof MVP_GRADES)[number]['key']
const PC_ROOM = 0.05
/** MVP·PC방 할인은 목표가 17성 이하인 강화까지 */
const DISCOUNT_UNTIL = 17

/** 파괴됐을 때 어떻게 복구하는지 */
export type Restore = 'plain' | 'full'

export interface Plan {
  level: number
  from: number
  to: number
  /** 파괴 방지 (15~17성에서 강화할 때 켠다) */
  guard: boolean
  mvp: Mvp
  pcRoom: boolean
  /** 썬데이 메이플: 강화 비용 30% 할인 */
  sale: boolean
  /** 썬데이 메이플: 5·10·15성에서 강화하면 100% 성공 */
  sure: boolean
  /** 썬데이 메이플: 10성 이하에서 성공하면 두 단계 */
  twice: boolean
  /** 썬데이 메이플: 21성 이하에서 파괴 확률 30% 감소 */
  gentle: boolean
  /** plain = 장비 하나를 내고 12성부터 다시, full = 장비 여러 개와 메소를 내고 파괴 직전 별(22성까지)로 */
  restore: Restore
  /** 같은 장비 한 개의 값 (메소) */
  spare: number
  /** 온전히 복구할 때 한 번에 드는 메소 (게임에서 보이는 값을 직접 적는다) */
  fee: number
}

export const DEFAULT_PLAN: Plan = {
  level: 200,
  from: 0,
  to: 17,
  guard: false,
  mvp: 'none',
  pcRoom: false,
  sale: false,
  sure: false,
  twice: false,
  gentle: false,
  restore: 'plain',
  spare: 0,
  fee: 0,
}

const SURE_STARS = [5, 10, 15]
const TWICE_UNTIL = 10
const GENTLE_UNTIL = 21

/** 온전히 복구할 때 내는 같은 장비의 수 (흔적의 별에 따라) */
export function sparesFor(traceStar: number): number {
  if (traceStar <= 18) return 1
  if (traceStar <= 20) return 2
  if (traceStar === 21) return 3
  return 4
}

/** 칸의 값을 규칙 안으로 맞춘다 (저장값이나 손으로 적은 값이 범위를 벗어났을 때) */
export function tidy(plan: Plan): Plan {
  const whole = (value: number, low: number, high: number) => (Number.isFinite(value) ? Math.min(high, Math.max(low, Math.round(value))) : low)
  const level = whole(plan.level, MIN_LEVEL, MAX_LEVEL)
  const top = maxStar(level)
  const from = whole(plan.from, 0, top - 1)
  const to = whole(plan.to, from + 1, top)
  return { ...plan, level, from, to, spare: whole(plan.spare, 0, MAX_MESO), fee: whole(plan.fee, 0, MAX_MESO) }
}

/** 한 줄: s성에서 한 번 강화할 때의 값 (화면의 표에도 쓴다) */
export interface StarRow extends Step {
  star: number
  /** 파괴 방지가 걸리는 별인지 */
  guarded: boolean
}

/** 계획대로 강화할 때 별마다의 확률과 비용 (0성부터 목표 바로 아래까지) */
export function stepsOf(input: Plan): StarRow[] {
  const plan = tidy(input)
  const mvp = MVP_GRADES.find((grade) => grade.key === plan.mvp)?.rate ?? 0
  const rows: StarRow[] = []
  for (let star = 0; star < plan.to; star += 1) {
    let { success, destroy } = odds(star)
    if (plan.sure && SURE_STARS.includes(star)) {
      success = 1
      destroy = 0
    }
    if (plan.gentle && star <= GENTLE_UNTIL) destroy *= 0.7
    // 100% 성공이면 파괴 방지를 걸 이유가 없다 (메소만 더 든다)
    const guarded = plan.guard && (GUARD_STARS as readonly number[]).includes(star) && success < 1
    if (guarded) destroy = 0
    const base = baseCost(plan.level, star)
    const discount = star + 1 <= DISCOUNT_UNTIL ? mvp + (plan.pcRoom ? PC_ROOM : 0) : 0
    // 썬데이 할인은 파괴 방지로 더 내는 메소(기본 비용의 200%)에는 걸리지 않는다
    const cost = base * (1 - discount) * (plan.sale ? 0.7 : 1) + (guarded ? base * 2 : 0)
    const full = plan.restore === 'full'
    const trace = Math.min(star, TRACE_CAP)
    rows.push({
      star,
      success,
      gain: plan.twice && star <= TWICE_UNTIL ? 2 : 1,
      destroy,
      cost,
      destroyTo: full ? trace : Math.min(star, PLAIN_RESTORE),
      destroyCost: full ? sparesFor(trace) * plan.spare + plan.fee : plan.spare,
      guarded,
    })
  }
  return rows
}

export interface Result extends Solved {
  plan: Plan
  rows: StarRow[]
  /** 드는 메소의 범위. 너무 오래 걸리는 목표면 null */
  spread: Spread | null
}

export function calculate(input: Plan): Result {
  const plan = tidy(input)
  const rows = stepsOf(plan)
  const solved = solveStarforce(rows, plan.from, plan.to)
  return { ...solved, plan, rows, spread: spreadOf(rows, plan.from, plan.to, solved.attempts) }
}

/** 메소를 "12억 3,456만" 꼴로. 1억 아래는 끝자리까지("22만 3,759"), 그 위는 만 단위로, 1조부터는 억 단위로 반올림한다 */
export function meso(value: number): string {
  if (!Number.isFinite(value)) return '아주 많음'
  const whole = Math.round(value)
  const group = (count: number) => count.toLocaleString('ko-KR')
  if (whole < 10_000) return group(whole)
  if (whole < 100_000_000) {
    const rest = whole % 10_000
    return `${group(Math.floor(whole / 10_000))}만${rest > 0 ? ` ${group(rest)}` : ''}`
  }
  if (whole >= 1_000_000_000_000) {
    // 조 단위에서는 만 자리를 적지 않는다 (너무 길다): 억에서 반올림한다
    const eok = Math.round(whole / 100_000_000)
    const rest = eok % 10_000
    return `${group(Math.floor(eok / 10_000))}조${rest > 0 ? ` ${group(rest)}억` : ''}`
  }
  const man = Math.round(whole / 10_000)
  // 반올림해서 1조가 되는 값 (9,999억 9,999만 5,000부터)
  if (man >= 100_000_000) return '1조'
  const rest = man % 10_000
  return `${group(Math.floor(man / 10_000))}억${rest > 0 ? ` ${group(rest)}만` : ''}`
}

/** 저장: 마지막으로 적은 칸을 이 브라우저에 남긴다 */
export const STARFORCE_KEY = 'warpluck.maplestory.starforce.v1'

export function loadPlan(): Plan {
  try {
    const raw = localStorage.getItem(STARFORCE_KEY)
    if (!raw) return DEFAULT_PLAN
    const saved: unknown = JSON.parse(raw)
    if (typeof saved !== 'object' || saved === null || Array.isArray(saved)) return DEFAULT_PLAN
    const value = saved as Record<string, unknown>
    const number = (key: keyof Plan) => (typeof value[key] === 'number' && Number.isFinite(value[key]) ? (value[key] as number) : (DEFAULT_PLAN[key] as number))
    const flag = (key: keyof Plan) => value[key] === true
    return tidy({
      level: number('level'),
      from: number('from'),
      to: number('to'),
      guard: flag('guard'),
      mvp: MVP_GRADES.some((grade) => grade.key === value.mvp) ? (value.mvp as Mvp) : 'none',
      pcRoom: flag('pcRoom'),
      sale: flag('sale'),
      sure: flag('sure'),
      twice: flag('twice'),
      gentle: flag('gentle'),
      restore: value.restore === 'full' ? 'full' : 'plain',
      spare: number('spare'),
      fee: number('fee'),
    })
  } catch {
    // 저장소를 못 쓰거나 값이 망가졌으면 기본값
    return DEFAULT_PLAN
  }
}

export function savePlan(plan: Plan) {
  try {
    writeStored(STARFORCE_KEY, JSON.stringify(plan))
  } catch {
    // 저장소를 못 쓰는 환경이면 저장하지 않는다
  }
}
