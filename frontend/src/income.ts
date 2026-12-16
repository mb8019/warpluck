import { writeStored } from './accountData'
import type { IncomeItem, IncomeReport, IncomeVersion } from './types'

/**
 * 버전 재화(#starrail/income)의 셈과 저장. 서버는 항목(얼마를, 언제마다)만 주고 더하는 것은 여기서 한다:
 * 월정액을 샀는지, 고난이도를 얼마나 깨는지, 세지 않기로 한 줄, 오늘부터 남은 것만 셀지에 따라 달라져서다.
 * 날마다·주마다 받는 것은 버전 기간 [시작, 끝) 안의 초기화 횟수만큼 센다: 버전이 열린 날의 일일 훈련은 그날 새벽에 열린 것이라
 * 앞 버전의 것으로 치고, 그 대신 마지막 날 새벽에 열린 것까지 센다 (버전끼리 겹치거나 빠지는 날이 없다)
 */

const HOUR = 3_600_000
const DAY = 86_400_000
const WEEK = 7 * DAY

type Reset = IncomeReport['reset']
type Kind = IncomeItem['kind']

/** 날마다·주마다 초기화의 기준 시각 (UTC, 1970-01-01부터의 밀리초를 주기로 나눈 나머지 자리) */
function cycle(kind: 'daily' | 'weekly', reset: Reset): { base: number; period: number } {
  const hour = (reset.hour - reset.offsetHours) * HOUR
  // 1970-01-01은 목요일(4)이다: 그 주의 weekday 요일까지의 날 수
  return kind === 'daily' ? { base: hour, period: DAY } : { base: ((reset.weekday + 3) % 7) * DAY + hour, period: WEEK }
}

/** 서버 시간으로 그 달 1일의 초기화 시각 */
const monthStart = (year: number, month: number, reset: Reset) => Date.UTC(year, month, 1, reset.hour) - reset.offsetHours * HOUR

/** time이 든 달 (서버 시간) */
function serverMonth(time: number, reset: Reset): [year: number, month: number] {
  const local = new Date(time + reset.offsetHours * HOUR)
  return [local.getUTCFullYear(), local.getUTCMonth()]
}

/** [from, to) 안에 초기화가 몇 번 있는지 */
export function resetsBetween(kind: Exclude<Kind, 'once'>, reset: Reset, from: number, to: number): number {
  if (!(to > from)) return 0
  if (kind === 'monthly') {
    let [year, month] = serverMonth(from, reset)
    let count = 0
    // 버전 하나는 길어야 몇 달이다: 이상한 날짜가 와도 오래 돌지 않게 60달까지만 본다
    for (let i = 0; i < 60; i += 1) {
      const at = monthStart(year, month, reset)
      if (at >= to) break
      if (at >= from) count += 1
      month += 1
      if (month > 11) {
        month = 0
        year += 1
      }
    }
    return count
  }
  const { base, period } = cycle(kind, reset)
  return Math.ceil((to - base) / period) - Math.ceil((from - base) / period)
}

/** time이거나 그 전의 마지막 초기화 (지금 받을 수 있는 것이 열린 때) */
export function lastReset(kind: Exclude<Kind, 'once'>, reset: Reset, time: number): number {
  if (kind === 'monthly') {
    const [year, month] = serverMonth(time, reset)
    const at = monthStart(year, month, reset)
    return at <= time ? at : monthStart(year, month - 1, reset)
  }
  const { base, period } = cycle(kind, reset)
  return base + Math.floor((time - base) / period) * period
}

export type Phase = 'past' | 'current' | 'future'

export const phaseOf = (version: IncomeVersion, now: number): Phase =>
  now >= Date.parse(version.endsAt) ? 'past' : now >= Date.parse(version.startsAt) ? 'current' : 'future'

/** 버전의 날 수 */
export const daysOf = (version: IncomeVersion) => Math.max(0, Math.round((Date.parse(version.endsAt) - Date.parse(version.startsAt)) / DAY))

/**
 * 그 버전에서 몇 번 받는지. from이 null이면 버전 전체, 시각이면 그때부터 남은 것 (그때 열려 있는 것부터 센다).
 * 한 번 받는 것은 1
 */
function timesOf(kind: Kind, version: IncomeVersion, reset: Reset, from: number | null): number {
  if (kind === 'once') return 1
  const start = Date.parse(version.startsAt)
  const end = Date.parse(version.endsAt)
  if (from !== null && from >= end) return 0
  return Math.max(0, resetsBetween(kind, reset, from === null ? start : Math.max(start, lastReset(kind, reset, from)), end))
}

// ---- 저장 (이 브라우저에만)

export const INCOME_KEY = 'warpluck.income.v1'
/** 게임마다 따로 기억한다 (버전 번호와 줄 이름표가 게임끼리 겹친다). 스타레일은 처음부터 쓰던 이름표 그대로 */
export const incomeKey = (game: string) => (game === 'starrail' ? INCOME_KEY : `warpluck.income.${game}.v1`)

export interface IncomePrefs {
  /** 고난이도를 얼마나 깨는지: 서버가 준 단계(levels)의 몇 번째 */
  level: number
  /** 버전과 상관없는 줄(날마다·주마다, 고르면 더하는 것)을 셀지 */
  always: Record<string, boolean>
  /** 버전마다의 줄을 셀지: 버전 → 줄 → 셀지 */
  picked: Record<string, Record<string, boolean>>
  /** 지금 버전을 오늘부터 남은 것만 셀지 */
  fromNow: boolean
}

/** 처음에는 "별 전부"(추가 보상 빼고)로 둔다 */
export const DEFAULT_LEVEL = 1
export const DEFAULT_PREFS: IncomePrefs = { level: DEFAULT_LEVEL, always: {}, picked: {}, fromNow: false }

const ID = /^[a-z0-9-]{1,80}$/
const VERSION = /^\d{1,2}\.\d{1,2}$/
const MAX_VERSIONS = 12
const MAX_IDS = 80

function tidyPicks(input: unknown): Record<string, boolean> {
  const out: Record<string, boolean> = {}
  if (typeof input !== 'object' || input === null || Array.isArray(input)) return out
  for (const [id, value] of Object.entries(input).slice(0, MAX_IDS)) {
    if (ID.test(id) && typeof value === 'boolean') out[id] = value
  }
  return out
}

/** "4.10"이 "4.9"보다 뒤로 가게 */
const versionOrder = (a: string, b: string) => {
  const [a1, a2] = a.split('.').map(Number)
  const [b1, b2] = b.split('.').map(Number)
  return a1 - b1 || a2 - b2
}

/** 저장값(또는 가져온 값)을 약속한 모양으로 맞춘다. 틀린 것은 버린다 */
export function tidyPrefs(input: unknown): IncomePrefs {
  if (typeof input !== 'object' || input === null || Array.isArray(input)) return DEFAULT_PREFS
  const raw = input as Record<string, unknown>
  const picked: Record<string, Record<string, boolean>> = {}
  if (typeof raw.picked === 'object' && raw.picked !== null && !Array.isArray(raw.picked)) {
    const versions = Object.keys(raw.picked).filter((version) => VERSION.test(version))
    // 오래된 버전부터 버린다
    for (const version of versions.sort(versionOrder).slice(-MAX_VERSIONS)) {
      const picks = tidyPicks((raw.picked as Record<string, unknown>)[version])
      if (Object.keys(picks).length > 0) picked[version] = picks
    }
  }
  return {
    level: typeof raw.level === 'number' && Number.isInteger(raw.level) && raw.level >= 0 && raw.level <= 9 ? raw.level : DEFAULT_LEVEL,
    always: tidyPicks(raw.always),
    picked,
    fromNow: raw.fromNow === true,
  }
}

export function loadPrefs(game: string): IncomePrefs {
  try {
    const raw = localStorage.getItem(incomeKey(game))
    return raw ? tidyPrefs(JSON.parse(raw)) : DEFAULT_PREFS
  } catch {
    // 저장소를 못 쓰거나 값이 망가졌으면 처음 값
    return DEFAULT_PREFS
  }
}

export function savePrefs(game: string, prefs: IncomePrefs) {
  try {
    // 모양이 바뀌면 이름표(v1)를 바꾼다. 다시 걸러서 넣는다 (버전이 쌓여도 열두 개까지만 남는다)
    writeStored(incomeKey(game), JSON.stringify(tidyPrefs(prefs)))
  } catch {
    // 저장소를 못 쓰는 환경이면 저장하지 않는다
  }
}

/** 버전과 상관없이 기억하는 줄인지 (날마다·주마다, 고르면 더하는 것) */
const isAlways = (item: IncomeItem) => item.group === 'routine' || item.group === 'extra'

/** 돈을 써야 받는 줄: 세고 말고를 고르지 않는다 (합계에서 무과금·월정액·패스로 나눠 보여 준다) */
export const isPaid = (item: IncomeItem) => item.paid !== null && item.paid !== undefined

/** 그 줄을 세는지. 고른 적이 없으면 기본(고르면 더하는 것만 빼고 다 센다) */
export function isCounted(item: IncomeItem, version: string, prefs: IncomePrefs): boolean {
  if (isPaid(item)) return true
  const chosen = isAlways(item) ? prefs.always[item.id] : prefs.picked[version]?.[item.id]
  return chosen ?? !item.optional
}

/** 그 줄을 셀지 고른 뒤의 저장값 (기본과 같아지면 지운다: 저장값이 쌓이지 않게) */
export function withPick(prefs: IncomePrefs, item: IncomeItem, version: string, counted: boolean): IncomePrefs {
  const put = (picks: Record<string, boolean>) => {
    const next = { ...picks }
    if (counted === !item.optional) delete next[item.id]
    else next[item.id] = counted
    return next
  }
  if (isAlways(item)) return { ...prefs, always: put(prefs.always) }
  const picked = { ...prefs.picked }
  const next = put(picked[version] ?? {})
  if (Object.keys(next).length > 0) picked[version] = next
  else delete picked[version]
  return { ...prefs, picked }
}

// ---- 셈

export interface IncomeLine {
  item: IncomeItem
  /** 한 번에 받는 재화 (고난이도는 고른 단계의 양) */
  each: number
  /** 몇 번 받는지 */
  times: number
  jade: number
  tickets: number
  /** 세는 줄인지 (돈을 써야 받는 줄은 늘 true: 합계에서 따로 나눈다) */
  counted: boolean
  /** 오늘부터 셀 때, 이미 끝나서 못 받는 줄 */
  ended: boolean
}

/**
 * 버전의 줄마다 받는 양. now가 null이면 버전 전체, 시각이면 그때부터 남은 것
 * (끝난 이벤트는 0, 날마다·주마다는 그때 열려 있는 것부터)
 */
export function linesOf(version: IncomeVersion, reset: Reset, prefs: IncomePrefs, now: number | null): IncomeLine[] {
  return version.items.map((item) => {
    const each = item.levels.length > 0 ? item.levels[Math.min(prefs.level, item.levels.length - 1)].jade : item.jade
    const ended = now !== null && item.kind === 'once' && item.endsAt !== null && item.endsAt !== undefined && Date.parse(item.endsAt) <= now
    const times = ended ? 0 : timesOf(item.kind, version, reset, now)
    return { item, each, times, jade: each * times, tickets: item.tickets * times, counted: isCounted(item, version.version, prefs), ended }
  })
}

export interface IncomeTotal {
  jade: number
  tickets: number
  /** 뽑기 횟수: 재화 ÷ 한 번 값(버림) + 티켓 */
  pulls: number
}

export type Scenario = 'free' | 'monthly' | 'pass'
export const SCENARIOS: Scenario[] = ['free', 'monthly', 'pass']

const total = (lines: IncomeLine[], pullCost: number): IncomeTotal => {
  const jade = lines.reduce((sum, line) => sum + line.jade, 0)
  const tickets = lines.reduce((sum, line) => sum + line.tickets, 0)
  return { jade, tickets, pulls: Math.floor(jade / pullCost) + tickets }
}

/** 돈을 안 쓸 때, 월정액을 살 때, 월정액과 패스를 다 살 때의 합계 */
export function totalsOf(lines: IncomeLine[], pullCost: number): Record<Scenario, IncomeTotal> {
  const counted = lines.filter((line) => line.counted)
  const free = counted.filter((line) => !isPaid(line.item))
  const monthly = counted.filter((line) => line.item.paid === 'monthly')
  return { free: total(free, pullCost), monthly: total([...free, ...monthly], pullCost), pass: total(counted, pullCost) }
}

export interface IncomeGroup {
  group: string
  lines: IncomeLine[]
  /** 세는 줄만 더한 것 */
  jade: number
  tickets: number
}

/** 묶음마다 (서버가 준 순서 그대로) */
export function groupsOf(lines: IncomeLine[]): IncomeGroup[] {
  const groups: IncomeGroup[] = []
  for (const line of lines) {
    let group = groups.find((candidate) => candidate.group === line.item.group)
    if (!group) {
      group = { group: line.item.group, lines: [], jade: 0, tickets: 0 }
      groups.push(group)
    }
    group.lines.push(line)
    if (line.counted) {
      group.jade += line.jade
      group.tickets += line.tickets
    }
  }
  return groups
}
