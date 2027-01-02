import { writeStored } from './accountData'

/**
 * 트릭컬 리바이브 엘다인 픽업 모집의 계산. 규칙은 공식 라운지 공지(8638594 등)의 숫자다:
 * 한 번에 0.6%로 픽업 엘다인이 나오고(확률이 오르는 구간 이야기는 없다), 모집할 때마다 신앙심이 1개 쌓여 300개로 그 사도와 바꾼다.
 *
 * 다른 게임의 천장과 달리 신앙심은 사도가 나와도 0으로 돌아가지 않고 그대로 쌓인다. 그래서 서버의 뽑기 계획(PullPlanner)과 같은 식을 쓰지 않는다:
 * n번 뽑아 얻는 수 = 나온 수(이항 분포) + 바꿀 수 있는 수(⌊(가진 신앙심 + n) / 300⌋)
 */
export const ELDAIN_RATE = 0.006
export const FAITH_COST = 300
/** 모집 한 번에 드는 엘리프 */
export const ELIF_PER_PULL = 100
export const MAX_COPIES = 5
export const MAX_FAITH = FAITH_COST * MAX_COPIES
export const MAX_PLAN_PULLS = 2000
export const MAX_LUCK_PULLS = 5000

const THRESHOLDS = [0.5, 0.75, 0.9, 0.99]
const CURVE_POINTS = 36

export interface EldainPlan {
  pulls: number
  /** pulls번 안에 copies명을 얻을 확률 */
  chance: number
  /** 얻을 때까지 평균 횟수 (신앙심으로 바꾸는 것까지) */
  expectedPulls: number
  /** 아무리 운이 나빠도 이 횟수면 신앙심으로 모두 바꾼다 (이미 바꿀 수 있으면 0) */
  worstPulls: number
  /** 확률마다 필요한 횟수. 신앙심으로 바꾸는 횟수와 같아지는 줄은 마지막(100%) 하나로 둔다 */
  needed: { chance: number; pulls: number }[]
  curve: { pulls: number; chance: number }[]
}

/** cdf[n] = n번 뽑아 copies명 이상을 얻을 확률 (n = 0..가장 나쁜 경우, 마지막은 1) */
export function cumulative(faith: number, copies: number): number[] {
  const worst = Math.max(0, FAITH_COST * copies - faith)
  // hits[h] = 지금까지 정확히 h명 나왔을 확률 (copies명 이상은 셀 필요가 없다)
  let hits: number[] = Array.from({ length: copies }, (_, h) => (h === 0 ? 1 : 0))
  const cdf: number[] = []
  for (let n = 0; n <= worst; n++) {
    if (n > 0) hits = hits.map((chance, h) => chance * (1 - ELDAIN_RATE) + (h > 0 ? hits[h - 1] * ELDAIN_RATE : 0))
    const missing = copies - Math.floor((faith + n) / FAITH_COST)
    let short = 0
    for (let h = 0; h < missing; h++) short += hits[h]
    cdf.push(missing <= 0 ? 1 : 1 - short)
  }
  return cdf
}

export function planEldain(faith: number, copies: number, pulls: number): EldainPlan {
  const cdf = cumulative(faith, copies)
  const worst = cdf.length - 1
  const step = Math.max(1, Math.ceil(worst / CURVE_POINTS / 5) * 5)
  const at = new Set<number>([worst])
  for (let n = step; n < worst; n += step) at.add(n)
  // 신앙심이 300개가 되는 순간에는 확률이 뛴다: 그 앞뒤를 모두 찍어야 선이 비스듬히 이어지지 않는다
  for (let n = FAITH_COST - (faith % FAITH_COST); n <= worst; n += FAITH_COST) {
    if (n > 1) at.add(n - 1)
    at.add(n)
  }
  const needed = THRESHOLDS.map((chance) => ({ chance, pulls: cdf.findIndex((value) => value >= chance) })).filter((row) => row.pulls < worst)
  return {
    pulls,
    chance: cdf[Math.min(pulls, worst)],
    expectedPulls: cdf.slice(0, worst).reduce((sum, value) => sum + 1 - value, 0),
    worstPulls: worst,
    needed: [...needed, { chance: 1, pulls: worst }],
    curve: [...at].sort((a, b) => a - b).map((n) => ({ pulls: n, chance: cdf[n] })),
  }
}

export interface EldainLuck {
  /** 같은 만큼 뽑은 사람 가운데 나보다 많이·똑같이·적게 나오는 몫 (0~1, 더하면 1) */
  more: number
  same: number
  fewer: number
  /** 평균으로 나오는 수 */
  expected: number
}

/** pulls번 뽑아 hits명이 나온 운 (신앙심으로 바꾼 것은 세지 않는다) */
export function luckOf(pulls: number, hits: number): EldainLuck {
  let chance = Math.pow(1 - ELDAIN_RATE, pulls)
  let fewer = 0
  const next = (h: number) => (chance * (pulls - h) * ELDAIN_RATE) / ((h + 1) * (1 - ELDAIN_RATE))
  for (let h = 0; h < hits; h++) {
    fewer += chance
    chance = next(h)
  }
  const same = chance
  // 1에서 빼지 않고 꼬리를 그대로 더한다 (아주 드문 운에서도 숫자가 뭉개지지 않게)
  let more = 0
  for (let h = hits; h < pulls; h++) {
    chance = next(h)
    more += chance
    if (h > pulls * ELDAIN_RATE && chance < 1e-15) break
  }
  return { more, same, fewer, expected: pulls * ELDAIN_RATE }
}

/** 이 화면에 적어 둔 값 */
export interface TrickcalInput {
  faith: number
  copies: number
  pulls: number
  luckPulls: number
  luckHits: number
}

const STORAGE_KEY = 'warpluck.trickcal.plan.v1'
export const DEFAULT_INPUT: TrickcalInput = { faith: 0, copies: 1, pulls: 100, luckPulls: 0, luckHits: 0 }

const clamp = (value: unknown, min: number, max: number, fallback: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(max, Math.max(min, Math.round(value))) : fallback

/** 저장해 둔 값. 없거나 망가진 칸은 기본값 */
export function loadTrickcal(): TrickcalInput {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as Partial<Record<keyof TrickcalInput, unknown>> | null
    const saved = raw !== null && typeof raw === 'object' ? raw : {}
    const luckPulls = clamp(saved.luckPulls, 0, MAX_LUCK_PULLS, 0)
    return {
      faith: clamp(saved.faith, 0, MAX_FAITH, DEFAULT_INPUT.faith),
      copies: clamp(saved.copies, 1, MAX_COPIES, DEFAULT_INPUT.copies),
      pulls: clamp(saved.pulls, 0, MAX_PLAN_PULLS, DEFAULT_INPUT.pulls),
      luckPulls,
      luckHits: clamp(saved.luckHits, 0, luckPulls, 0),
    }
  } catch {
    return DEFAULT_INPUT
  }
}

export function saveTrickcal(input: TrickcalInput) {
  try {
    writeStored(STORAGE_KEY, JSON.stringify(input), JSON.stringify(DEFAULT_INPUT))
  } catch {
    // 저장소를 못 쓰는 환경이면 이번 화면에서만 쓴다
  }
}
