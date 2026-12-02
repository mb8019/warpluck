/**
 * 스타포스 계산의 수학 부분: 별마다 "한 번 강화했을 때 어떻게 되는지"(Step)를 받아서 목표 별까지의 평균을 푼다.
 * 게임 규칙(확률표·비용·이벤트)은 starforce.ts에 있고, 여기는 규칙을 모른다: 규칙이 바뀌어도 이 파일은 그대로다.
 *
 * 강화는 별을 상태로 하는 마르코프 연쇄다. 한 번 강화하면 성공(별이 오른다), 유지, 파괴(정해진 별로 돌아가고 복구 비용이 든다)
 * 가운데 하나가 된다. "어느 별에서 평균 몇 번 강화하게 되는지"는 (I - Q)의 역행렬이라 소거법으로 정확히 구한다
 * (모의 실험이 아니라서 같은 입력이면 늘 같은 값이 나온다). 범위(운이 좋을 때·나쁠 때)만 정해진 씨앗의 모의 실험으로 어림한다
 */

/** 지금 별에서 한 번 강화할 때 */
export interface Step {
  /** 성공 확률 */
  success: number
  /** 성공하면 오르는 별 (보통 1, 1+1 이벤트면 2) */
  gain: number
  /** 파괴 확률. 성공도 파괴도 아니면 별이 그대로다 */
  destroy: number
  /** 한 번에 드는 메소 */
  cost: number
  /** 파괴되면 돌아가는 별 (지금 별보다 높지 않다) */
  destroyTo: number
  /** 파괴됐을 때 복구에 드는 메소 (새 장비 값 등) */
  destroyCost: number
}

export interface Solved {
  /** 평균 메소 (강화 비용 + 복구 비용) */
  cost: number
  /** 그 가운데 복구에 드는 평균 메소 */
  recovery: number
  /** 평균 강화 횟수 */
  attempts: number
  /** 평균 파괴 횟수 */
  destroys: number
  /** 한 번도 파괴되지 않고 목표에 닿을 확률 */
  safe: number
  /** 파괴 횟수의 분포: [0번, 1번, 2번, …] 확률. 마지막 칸 뒤는 싣지 않는다 */
  destroyCounts: number[]
  /** 별마다: 그 별에서 평균 몇 번 강화하는지 (0성부터 목표 바로 아래까지) */
  visits: number[]
}

/** 파괴 횟수 분포를 몇 번까지 셀지 */
const COUNTS = 6

/** 정사각 행렬의 역행렬 (가우스-조르당, 부분 피벗). 크기는 많아야 30이다 */
function invert(matrix: number[][]): number[][] {
  const n = matrix.length
  const a = matrix.map((row, i) => [...row, ...row.map((_, j) => (i === j ? 1 : 0))])
  for (let col = 0; col < n; col += 1) {
    let pivot = col
    for (let row = col + 1; row < n; row += 1) if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) pivot = row
    ;[a[col], a[pivot]] = [a[pivot], a[col]]
    const head = a[col][col]
    for (let k = 0; k < 2 * n; k += 1) a[col][k] /= head
    for (let row = 0; row < n; row += 1) {
      if (row === col) continue
      const factor = a[row][col]
      if (factor === 0) continue
      for (let k = 0; k < 2 * n; k += 1) a[row][k] -= factor * a[col][k]
    }
  }
  return a.map((row) => row.slice(n))
}

/**
 * from 별에서 target 별까지. steps[s]는 s성에서 한 번 강화할 때의 값이고 0성부터 target-1성까지 있어야 한다.
 * 성공해서 목표를 넘어가도(1+1) 목표에 닿은 것으로 본다
 */
export function solveStarforce(steps: Step[], from: number, target: number): Solved {
  const n = target
  if (from >= target) return { cost: 0, recovery: 0, attempts: 0, destroys: 0, safe: 1, destroyCounts: [1], visits: new Array<number>(Math.max(0, n)).fill(0) }
  // (I - Q): 파괴되어 돌아가는 길까지 넣은 것(평균용)과 뺀 것(파괴 없이 닿을 확률용)
  const full: number[][] = []
  const calm: number[][] = []
  for (let s = 0; s < n; s += 1) {
    const step = steps[s]
    const keep = Math.max(0, 1 - step.success - step.destroy)
    const row = new Array<number>(n).fill(0)
    row[s] = 1 - keep
    const up = s + step.gain
    if (up < n) row[up] -= step.success
    const calmRow = [...row]
    row[Math.min(step.destroyTo, s)] -= step.destroy
    full.push(row)
    calm.push(calmRow)
  }
  const visits = invert(full)[from]
  const calmVisits = invert(calm)
  let cost = 0
  let recovery = 0
  let attempts = 0
  let destroys = 0
  for (let s = 0; s < n; s += 1) {
    const step = steps[s]
    attempts += visits[s]
    destroys += visits[s] * step.destroy
    recovery += visits[s] * step.destroy * step.destroyCost
    cost += visits[s] * step.cost
  }
  cost += recovery
  /** s성에서 시작해 파괴 없이 목표에 닿을 확률 */
  const safeFrom = calmVisits.map((row) => Math.min(1, Math.max(0, row.reduce((sum, count, j) => sum + (j + steps[j].gain >= n ? count * steps[j].success : 0), 0))))
  // 파괴 횟수의 분포: 파괴될 때마다 돌아간 별에서 다시 시작한다
  const destroyCounts: number[] = []
  let at = new Array<number>(n).fill(0)
  at[from] = 1
  for (let k = 0; k < COUNTS; k += 1) {
    destroyCounts.push(at.reduce((sum, weight, s) => sum + weight * safeFrom[s], 0))
    const next = new Array<number>(n).fill(0)
    for (let s = 0; s < n; s += 1) {
      if (at[s] === 0) continue
      for (let j = 0; j < n; j += 1) {
        const broke = at[s] * calmVisits[s][j] * steps[j].destroy
        if (broke > 0) next[Math.min(steps[j].destroyTo, j)] += broke
      }
    }
    at = next
  }
  return { cost, recovery, attempts, destroys, safe: safeFrom[from], destroyCounts, visits }
}

/** 씨앗이 정해진 난수 (mulberry32): 같은 입력이면 같은 범위가 나오게 한다 */
function random(seed: number) {
  let state = seed >>> 0
  return () => {
    state = (state + 0x6d2b79f5) >>> 0
    let t = state
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

export interface Spread {
  /** 모의 실험을 몇 번 돌렸는지 */
  runs: number
  /** 열 번 중 한 번은 이 값 아래로 끝난다 (운이 좋을 때) */
  lucky: number
  /** 절반은 이 값 아래로 끝난다 */
  median: number
  /** 열 번 중 한 번은 이 값을 넘는다 (운이 나쁠 때) */
  unlucky: number
}

/** 모의 실험에 쓰는 강화 횟수의 한도 (모두 합쳐서) */
const BUDGET = 3_000_000
const MAX_RUNS = 20_000
/** 이보다 적게 돌릴 수밖에 없으면 범위를 내지 않는다 (어림이 너무 거칠다) */
const MIN_RUNS = 2_000

/**
 * 드는 메소의 범위를 모의 실험으로 어림한다. 평균 강화 횟수가 너무 많아 충분히 돌릴 수 없으면 null
 * (그때는 평균만 보여 준다)
 */
export function spreadOf(steps: Step[], from: number, target: number, attempts: number): Spread | null {
  if (from >= target || !Number.isFinite(attempts)) return null
  const runs = Math.min(MAX_RUNS, Math.floor(BUDGET / Math.max(1, attempts)))
  if (runs < MIN_RUNS) return null
  const next = random(0x5f3759df ^ (from * 31 + target))
  const totals = new Float64Array(runs)
  for (let run = 0; run < runs; run += 1) {
    let star = from
    let total = 0
    while (star < target) {
      const step = steps[star]
      total += step.cost
      const roll = next()
      if (roll < step.success) star += step.gain
      else if (roll < step.success + step.destroy) {
        total += step.destroyCost
        star = Math.min(step.destroyTo, star)
      }
    }
    totals[run] = total
  }
  totals.sort()
  const at = (share: number) => totals[Math.min(runs - 1, Math.floor(share * runs))]
  return { runs, lucky: at(0.1), median: at(0.5), unlucky: at(0.9) }
}
