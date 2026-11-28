import { OUTCOME_LABEL } from './format'
import type { GameGuide } from './games'
import type { GameInfo, MonthStat, Outcome, PoolReport } from './types'

/**
 * 기록 통계: 불러온 기록에서 달별 뽑기 수와 눈에 띄는 기록을 뽑아낸다. 서버로 다시 묻지 않고 받은 결과만 쓴다.
 * 달과 시간은 게임 서버 시간 그대로다
 */

/** 보는 범위: 전체 또는 한 해("2026") */
export const ALL = 'all'
export type Range = string

const MONTH = /^\d{4}-(0[1-9]|1[0-2])$/
/** 이보다 앞선 달은 잘못된 기록으로 본다 (가장 오래된 게임인 원신이 2020년 9월에 나왔다) */
const EARLIEST = '2020-01'
/** 빈 달을 채워도 이보다 길어지지 않게 (이상한 날짜가 섞인 파일 대비) */
const MAX_MONTHS = 240

export interface MonthRow {
  /** "2026-11" */
  month: string
  pulls: number
  top: number
  second: number
  byBanner: Record<string, number>
}

const inRange = (value: string | null, range: Range) => range === ALL || (value !== null && value.startsWith(`${range}-`))

/** "2026-11" → "2026년 11월" */
export const monthLabel = (month: string) => `${month.slice(0, 4)}년 ${Number(month.slice(5, 7))}월`

const nextMonth = (month: string) => {
  const year = Number(month.slice(0, 4))
  const index = Number(month.slice(5, 7))
  return index === 12 ? `${year + 1}-01` : `${year}-${String(index + 1).padStart(2, '0')}`
}

const count = (value: unknown) => (typeof value === 'number' && Number.isFinite(value) && value > 0 ? Math.floor(value) : 0)

/** 믿을 수 있는 달만 오래된 순으로 */
function cleanMonths(months: MonthStat[] | undefined): MonthRow[] {
  if (!Array.isArray(months)) return []
  const byMonth = new Map<string, MonthRow>()
  for (const stat of months) {
    if (!stat || typeof stat.month !== 'string' || !MONTH.test(stat.month) || stat.month < EARLIEST) continue
    const byBanner: Record<string, number> = {}
    if (stat.byBanner && typeof stat.byBanner === 'object') {
      for (const [banner, pulls] of Object.entries(stat.byBanner)) byBanner[banner] = count(pulls)
    }
    byMonth.set(stat.month, { month: stat.month, pulls: count(stat.pulls), top: count(stat.topCount), second: count(stat.secondCount), byBanner })
  }
  return [...byMonth.values()].sort((a, b) => a.month.localeCompare(b.month)).slice(-MAX_MONTHS)
}

/** 기록이 있는 해 (최근 해부터) */
export function yearsOf(months: MonthStat[] | undefined): string[] {
  return [...new Set(cleanMonths(months).map((row) => row.month.slice(0, 4)))].sort().reverse()
}

/** 범위 안의 첫 달부터 마지막 달까지. 사이에 안 뽑은 달은 0으로 채운다 */
export function monthRows(months: MonthStat[] | undefined, range: Range): MonthRow[] {
  const known = cleanMonths(months).filter((row) => inRange(row.month, range))
  if (known.length === 0) return []
  const byMonth = new Map(known.map((row) => [row.month, row]))
  const last = known[known.length - 1].month
  const rows: MonthRow[] = []
  for (let month = known[0].month; month <= last && rows.length < MAX_MONTHS; month = nextMonth(month)) {
    rows.push(byMonth.get(month) ?? { month, pulls: 0, top: 0, second: 0, byBanner: {} })
  }
  return rows
}

/** 최고 등급 기록 한 건 (어느 배너에서 나왔는지와 함께) */
export interface TopPull {
  name: string
  itemId: string | null
  time: string | null
  pity: number
  pityExact: boolean
  outcome: Outcome | null
  banner: string
  bannerLabel: string
}

/** 범위 안의 최고 등급 기록 (오래된 것부터) */
export function topPulls(pools: PoolReport[], topRank: number, range: Range): TopPull[] {
  return pools
    .flatMap((pool) =>
      pool.history
        .filter((pull) => pull.rank === topRank && inRange(pull.time, range))
        .map((pull) => ({
          name: pull.name ?? '이름 없음',
          itemId: pull.itemId,
          time: pull.time,
          pity: pull.pity,
          pityExact: pull.pityExact,
          outcome: pull.outcome,
          banner: pool.banner,
          bannerLabel: pool.label,
        })),
    )
    .sort((a, b) => (a.time ?? '').localeCompare(b.time ?? ''))
}

export interface Duel {
  played: number
  won: number
  /** 가장 길게 이어진 승리·패배 */
  winStreak: number
  loseStreak: number
}

export interface Highlights {
  pulls: number
  top: number
  second: number
  /** 횟수를 정확히 아는 최고 등급들의 평균 간격 (없으면 null) */
  averagePity: number | null
  /** 가장 많이 뽑은 달 */
  busiest: MonthRow | null
  /** 가장 적은·많은 횟수로 나온 최고 등급 (횟수를 정확히 아는 것만) */
  fastest: TopPull | null
  slowest: TopPull | null
  /** 픽업 승부 전적 (승부가 없었으면 null) */
  duel: Duel | null
}

/** 한 배너 안에서 시간순으로 이어진 승부만 연승·연패로 센다 (확정 픽업은 승부가 아니다) */
function duelOf(pools: PoolReport[], topRank: number, range: Range): Duel | null {
  const duel: Duel = { played: 0, won: 0, winStreak: 0, loseStreak: 0 }
  for (const pool of pools) {
    let wins = 0
    let losses = 0
    for (const pull of pool.history) {
      if (pull.rank !== topRank || !inRange(pull.time, range)) continue
      if (pull.outcome === 'WON') {
        duel.played++
        duel.won++
        wins++
        losses = 0
      } else if (pull.outcome === 'LOST') {
        duel.played++
        losses++
        wins = 0
      }
      duel.winStreak = Math.max(duel.winStreak, wins)
      duel.loseStreak = Math.max(duel.loseStreak, losses)
    }
  }
  return duel.played > 0 ? duel : null
}

/**
 * 범위 안의 눈에 띄는 기록. 달별 수(rows)가 없으면(예전 서버 응답) 전체 범위에 한해 배너별 합계로 대신 센다
 */
export function highlights(pools: PoolReport[], rows: MonthRow[], topRank: number, range: Range): Highlights {
  const tops = topPulls(pools, topRank, range)
  const exact = tops.filter((pull) => pull.pityExact)
  // 같은 횟수면 최근 것을 고른다
  const fastest = exact.reduce<TopPull | null>((best, pull) => (!best || pull.pity <= best.pity ? pull : best), null)
  const slowest = exact.reduce<TopPull | null>((best, pull) => (!best || pull.pity >= best.pity ? pull : best), null)
  const seconds = pools.reduce((sum, pool) => sum + pool.history.filter((pull) => pull.rank !== topRank && inRange(pull.time, range)).length, 0)
  const counted = rows.length > 0
  const busiest = rows.reduce<MonthRow | null>((best, row) => (row.pulls > 0 && (!best || row.pulls > best.pulls) ? row : best), null)
  return {
    pulls: counted ? rows.reduce((sum, row) => sum + row.pulls, 0) : pools.reduce((sum, pool) => sum + pool.totalPulls, 0),
    top: tops.length,
    second: seconds,
    averagePity: exact.length > 0 ? Math.round((exact.reduce((sum, pull) => sum + pull.pity, 0) / exact.length) * 10) / 10 : null,
    busiest,
    fastest,
    slowest: slowest && fastest && slowest !== fastest && slowest.pity > fastest.pity ? slowest : null,
    duel: duelOf(pools, topRank, range),
  }
}

/** 운이 가장 좋았던·나빴던 배너 (운을 계산한 배너가 둘 이상일 때만) */
export function bannerLuck(pools: PoolReport[]): { best: PoolReport; worst: PoolReport } | null {
  const scored = pools.filter((pool) => pool.luck && pool.luck.fiveStarCount > 0)
  if (scored.length < 2) return null
  const sorted = [...scored].sort((a, b) => a.luck!.topPercent - b.luck!.topPercent)
  const best = sorted[0]
  const worst = sorted[sorted.length - 1]
  return best.luck!.topPercent < worst.luck!.topPercent ? { best, worst } : null
}

/** 세로 눈금의 맨 위 값: 가장 큰 값보다 크거나 같은 딱 떨어지는 수 (반으로 나눠도 정수) */
export function niceMax(value: number): number {
  if (!(value > 4)) return 4
  for (const small of [6, 8]) if (value <= small) return small
  for (let power = 1; power < 1e9; power *= 10) {
    // 한 자리 올림(10~99)에서는 15·25의 절반이 정수가 아니라서 뺀다
    const steps = power === 1 ? [10, 12, 16, 20, 30, 40, 50, 60, 80] : [10, 12, 15, 20, 25, 30, 40, 50, 60, 80]
    for (const step of steps) if (value <= step * power) return step * power
  }
  return value
}

type Cell = string | number

/** 엑셀이 수식으로 읽지 않게 하고(= + - @ 로 시작하는 글), 쉼표·따옴표·줄바꿈이 든 칸은 따옴표로 감싼다 */
function cell(value: Cell): string {
  let text = String(value)
  if (typeof value === 'string' && /^[=+\-@\t\r]/.test(text)) text = `'${text}`
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

/** 엑셀에서 한글이 깨지지 않게 맨 앞에 BOM을 붙인 CSV */
export const toCsv = (rows: Cell[][]) => `﻿${rows.map((row) => row.map(cell).join(',')).join('\r\n')}\r\n`

/** 달별 통계 표: 달, 전체, 최고 등급, 그 아래 등급, 배너별 뽑기 수 */
export function monthsTable(game: GameInfo, guide: GameGuide, pools: PoolReport[], rows: MonthRow[]): Cell[][] {
  const banners = pools.filter((pool) => rows.some((row) => (row.byBanner[pool.banner] ?? 0) > 0))
  return [
    ['달', `${game.pullTerm} 수`, game.topRarityLabel, guide.secondRarity, ...banners.map((pool) => pool.label)],
    ...rows.map((row) => [row.month, row.pulls, row.top, row.second, ...banners.map((pool) => row.byBanner[pool.banner] ?? 0)]),
  ]
}

/** 최고 등급·그 아래 등급 기록 표 (오래된 것부터) */
export function historyTable(game: GameInfo, guide: GameGuide, pools: PoolReport[], range: Range): Cell[][] {
  const pulls = pools
    .flatMap((pool) => pool.history.filter((pull) => inRange(pull.time, range)).map((pull) => ({ pull, label: pool.label })))
    .sort((a, b) => (a.pull.time ?? '').localeCompare(b.pull.time ?? ''))
  return [
    ['시간 (게임 서버 시간)', '배너', '등급', '이름', '종류', `몇 번째 ${game.pullTerm}`, '횟수가 정확한지', '픽업'],
    ...pulls.map(({ pull, label }) => [
      pull.time ?? '',
      label,
      pull.rank === guide.topRank ? game.topRarityLabel : guide.secondRarity,
      pull.name ?? '',
      pull.itemType ?? '',
      pull.pity,
      pull.pityExact ? '예' : '아니요',
      (pull.outcome && OUTCOME_LABEL[pull.outcome]) ?? '',
    ]),
  ]
}
