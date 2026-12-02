import { odds, TOP_STAR } from './starforce'

/**
 * 메이플스토리 스타포스 운 분석: 넥슨이 준 강화 기록(시도마다 몇 성에서 했고 어떻게 됐는지)을 그때의 확률과 견준다.
 * 확률은 스타포스 계산과 같은 표(starforce.ts)를 쓴다. 견주는 것은 2025-03-20 개편(하락 없음, 30성) 뒤의 시도뿐이고,
 * 서버가 뜻을 읽지 못한 값(unknown)이 있거나 확률표로 설명되지 않는 시도는 세지 않고 따로 적는다 (틀린 기댓값으로 운을 말하지 않게)
 */

export type Tri = 'yes' | 'no' | 'unknown'

/** 서버(/api/maplestory/starforce/history)가 정리해 준 강화 시도 하나 */
export interface Attempt {
  at: string
  before: number
  after: number
  result: 'success' | 'keep' | 'drop' | 'destroy'
  starCatch: Tri
  guard: Tri
  sure: Tri
  cut: number | null
  skip: string | null
  item: string
}

/** 받을 수 있는 첫날 (한국 날짜): 개편 다음 날 */
export const FIRST_DAY = '2025-03-21'
const REFORMED = Date.parse(`${FIRST_DAY}T00:00:00+09:00`)
/** 스타캐치가 사라진 날(2026-03-19 점검). 그날의 시도는 점검 앞인지 뒤인지 몰라, 스타캐치에 성공했다고 적힌 것만 견준다 */
const CATCH_GONE = Date.parse('2026-03-19T00:00:00+09:00')
const CATCH_GONE_END = Date.parse('2026-03-20T00:00:00+09:00')

/** 견주지 않는 까닭: sure(성공이 확정이던 시도), special(슈페리얼·강화권·프로텍트 실드), old(개편 전), unknown(읽지 못함) */
export type Left = 'sure' | 'special' | 'old' | 'unknown'

/** 이 시도에서 성공할 확률과 파괴될 확률. 견줄 수 없으면 그 까닭 */
export function expected(attempt: Attempt): { success: number; destroy: number } | Left {
  if (attempt.skip === 'unknown') return 'unknown'
  if (attempt.skip) return 'special'
  const star = attempt.before
  // 30성에서는 더 강화할 수 없다
  if (!Number.isInteger(star) || star < 0 || star >= TOP_STAR) return 'unknown'
  const at = Date.parse(attempt.at)
  if (!Number.isFinite(at)) return 'unknown'
  if (at < REFORMED) return 'old'
  // 개편 뒤에는 별이 떨어지지 않는다
  if (attempt.result === 'drop') return 'unknown'
  if (attempt.sure === 'unknown') return 'unknown'
  if (attempt.sure === 'yes') return attempt.result === 'success' ? 'sure' : 'unknown'
  if (attempt.starCatch === 'unknown' || attempt.guard === 'unknown') return 'unknown'
  const caught = attempt.starCatch === 'yes'
  if (!caught && at >= CATCH_GONE && at < CATCH_GONE_END) return 'unknown'
  const { success, destroy: plain } = odds(star, caught || at >= CATCH_GONE_END)
  let destroy = plain
  if (attempt.guard === 'yes') destroy = 0
  if (destroy > 0) {
    if (attempt.cut === null || !(attempt.cut >= 0 && attempt.cut <= 100)) return 'unknown'
    destroy *= 1 - attempt.cut / 100
  }
  // 터질 수 없는 시도가 터졌다고 적혀 있으면 읽은 것이 틀린 것이다
  if (attempt.result === 'destroy' && destroy === 0) return 'unknown'
  return { success, destroy }
}

export interface StarRow {
  star: number
  tries: number
  successes: number
  /** 성공 횟수의 기댓값 */
  expectedSuccess: number
  destroys: number
  expectedDestroy: number
}

export interface ItemRow {
  item: string
  tries: number
  successes: number
  destroys: number
  /** 가장 높이 올린 별 */
  top: number
}

export interface Luck {
  /** 받은 시도 전부 */
  total: number
  /** 기댓값과 견준 시도 */
  compared: number
  successes: number
  expectedSuccess: number
  /** 같은 시도를 했을 때 이만큼 또는 더 많이 성공할 확률 (작을수록 운이 좋다). 견준 시도가 없으면 null */
  successTop: number | null
  /** 터질 수 있던 시도 */
  risky: number
  destroys: number
  expectedDestroy: number
  /** 같은 시도를 했을 때 이만큼 또는 더 적게 터질 확률 (작을수록 운이 좋다). 터질 수 있던 시도가 없으면 null */
  destroyTop: number | null
  /** 가장 길게 이어진 실패 (견준 시도 가운데, 시간 순서로) */
  streak: number
  rows: StarRow[]
  items: ItemRow[]
  left: Record<Left, number>
  first: string | null
  last: string | null
}

/** 이 수까지는 정확하게 세고, 넘으면 정규분포로 어림한다 */
const EXACT_UNTIL = 3000

/** 표준정규분포의 누적 확률 (Abramowitz–Stegun 7.1.26, 오차 1.5e-7) */
function phi(z: number): number {
  const x = Math.abs(z) / Math.SQRT2
  const t = 1 / (1 + 0.3275911 * x)
  const erf = 1 - ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x)
  return z >= 0 ? (1 + erf) / 2 : (1 - erf) / 2
}

/**
 * 확률이 제각각인 시도들(ps)에서 k번보다 많이 일어날 확률(above)과 꼭 k번 일어날 확률(equal).
 * 시도가 적으면 하나씩 곱해서 정확하게, 많으면 정규분포로 어림한다
 */
export function tail(ps: number[], k: number): { above: number; equal: number } {
  const open = ps.filter((p) => p > 0 && p < 1)
  const fixed = ps.filter((p) => p >= 1).length
  const want = k - fixed
  if (want < 0) return { above: 1, equal: 0 }
  if (want > open.length) return { above: 0, equal: 0 }
  if (open.length <= EXACT_UNTIL) {
    const dist = new Float64Array(open.length + 1)
    dist[0] = 1
    open.forEach((p, n) => {
      for (let i = n + 1; i >= 1; i -= 1) dist[i] = dist[i] * (1 - p) + dist[i - 1] * p
      dist[0] *= 1 - p
    })
    let above = 0
    for (let i = want + 1; i <= open.length; i += 1) above += dist[i]
    return { above: Math.min(1, above), equal: dist[want] }
  }
  const mean = open.reduce((sum, p) => sum + p, 0)
  const spread = Math.sqrt(open.reduce((sum, p) => sum + p * (1 - p), 0))
  const upper = phi((want + 0.5 - mean) / spread)
  const lower = phi((want - 0.5 - mean) / spread)
  return { above: 1 - upper, equal: Math.max(0, upper - lower) }
}

/** 받은 시도들을 기댓값과 견준다 */
export function analyze(attempts: Attempt[]): Luck {
  // 때가 같은 시도(초까지 같거나, 때를 읽지 못해 그날 낮으로 적힌 것)는 받은 순서의 거꾸로 둔다: 넥슨은 최근 것부터 준다고 보고 맞춘 것이다
  const sorted = attempts
    .map((attempt, index) => ({ attempt, index }))
    .sort((a, b) => (Date.parse(a.attempt.at) || 0) - (Date.parse(b.attempt.at) || 0) || b.index - a.index)
    .map((entry) => entry.attempt)
  const rows = new Map<number, StarRow>()
  const items = new Map<string, ItemRow>()
  const left: Record<Left, number> = { sure: 0, special: 0, old: 0, unknown: 0 }
  const successOdds: number[] = []
  const destroyOdds: number[] = []
  let successes = 0
  let destroys = 0
  let streak = 0
  let run = 0
  for (const attempt of sorted) {
    const chance = expected(attempt)
    if (typeof chance === 'string') {
      left[chance] += 1
      continue
    }
    const won = attempt.result === 'success'
    const broke = attempt.result === 'destroy'
    successOdds.push(chance.success)
    if (chance.destroy > 0) destroyOdds.push(chance.destroy)
    if (won) successes += 1
    if (broke) destroys += 1
    run = won ? 0 : run + 1
    streak = Math.max(streak, run)
    const row = rows.get(attempt.before) ?? { star: attempt.before, tries: 0, successes: 0, expectedSuccess: 0, destroys: 0, expectedDestroy: 0 }
    row.tries += 1
    row.successes += won ? 1 : 0
    row.expectedSuccess += chance.success
    row.destroys += broke ? 1 : 0
    row.expectedDestroy += chance.destroy
    rows.set(attempt.before, row)
    const name = attempt.item || '이름 없는 장비'
    const item = items.get(name) ?? { item: name, tries: 0, successes: 0, destroys: 0, top: 0 }
    item.tries += 1
    item.successes += won ? 1 : 0
    item.destroys += broke ? 1 : 0
    item.top = Math.max(item.top, won ? attempt.after : attempt.before)
    items.set(name, item)
  }
  const sum = (list: number[]) => list.reduce((total, p) => total + p, 0)
  const won = tail(successOdds, successes)
  const broke = tail(destroyOdds, destroys)
  const times = sorted.map((attempt) => attempt.at).filter((at) => Number.isFinite(Date.parse(at)))
  return {
    total: attempts.length,
    compared: successOdds.length,
    successes,
    expectedSuccess: sum(successOdds),
    successTop: successOdds.length ? won.above + won.equal / 2 : null,
    risky: destroyOdds.length,
    destroys,
    expectedDestroy: sum(destroyOdds),
    // 이보다 적게 터질 확률 + 꼭 이만큼 터질 확률의 절반
    destroyTop: destroyOdds.length ? Math.max(0, 1 - broke.above - broke.equal) + broke.equal / 2 : null,
    streak,
    rows: [...rows.values()].sort((a, b) => a.star - b.star),
    items: [...items.values()].sort((a, b) => b.tries - a.tries || a.item.localeCompare(b.item, 'ko')),
    left,
    first: times[0] ?? null,
    last: times[times.length - 1] ?? null,
  }
}

/** 운을 말로: 같은 시도를 한 사람 100명 가운데 몇 번째쯤인지(top)로 정한다 */
export function verdict(top: number): string {
  if (top <= 0.1) return '아주 좋은 편'
  if (top <= 0.35) return '좋은 편'
  if (top < 0.65) return '보통'
  if (top < 0.9) return '나쁜 편'
  return '아주 나쁜 편'
}

/** "상위 12%" (1%보다 작으면 "상위 1% 안", 99%보다 크면 "하위 1% 안") */
export function topLabel(top: number): string {
  const percent = Math.round(top * 100)
  if (percent < 1) return '상위 1% 안'
  if (percent > 99) return '하위 1% 안'
  return percent <= 50 ? `상위 ${percent}%` : `하위 ${100 - percent}%`
}

/** 한국 날짜(YYYY-MM-DD)에 days일을 더한다 */
export function addDays(day: string, days: number): string {
  return new Date(Date.parse(`${day}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10)
}

/** from부터 to까지(둘 다 포함)를 size일씩 나눈다. 최근 것부터 받게 뒤에서부터 자른다 */
export function chunks(from: string, to: string, size: number): { from: string; to: string }[] {
  const out: { from: string; to: string }[] = []
  let end = to
  while (end >= from && out.length < 1000) {
    const start = addDays(end, -(size - 1))
    out.push({ from: start < from ? from : start, to: end })
    end = addDays(start, -1)
  }
  return out
}
