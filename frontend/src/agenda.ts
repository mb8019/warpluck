import { writeStored } from './accountData'
import { cycle, GAME_DEFS, type ChecklistGame, type ChecklistState, type Period } from './checklist'
import type { SiteGame } from './types'

/**
 * "오늘 한눈에"(#게임/today): 여러 게임의 다가오는 마감·시작을 날짜순으로 모아 본다.
 * 서버가 받아 둔 목록(/api/agenda)에, 공식 일정이 없는 고난이도 초기화(원신·젠레스·명조)를 일퀘 체크와 같은 규칙으로 더한다
 */

export type AgendaKind =
  | 'code-end'
  | 'reward-end'
  | 'broadcast'
  | 'pickup-start'
  | 'pickup-end'
  | 'raid-start'
  | 'raid-end'
  | 'endgame-end'
  | 'schedule'
  | 'event-end'
  | 'maintenance'

export interface AgendaItem {
  id: string
  game: SiteGame
  kind: AgendaKind
  title: string
  detail: string | null
  /** 일어나는 때 (ISO) */
  at: string
  /** 날짜만 아는 일정 */
  dateOnly: boolean
  /** 확정되지 않은 예상 일정 */
  tentative: boolean
  /** 사이트에서 이 일정을 보는 화면 */
  page: 'codes' | 'broadcasts' | 'futures' | 'luck' | 'checklist' | 'news'
  url: string | null
}

export interface Agenda {
  items: AgendaItem[]
  generatedAt: string
}

/** 이 화면에 나오는 게임 (길티기어는 날짜가 있는 일정이 없다) */
export const AGENDA_GAMES: SiteGame[] = ['genshin', 'starrail', 'zzz', 'wuwa', 'bluearchive', 'limbus', 'eternalreturn', 'silverpalace', 'trickcal', 'lostark']

const HOUR = 60 * 60 * 1000
const DAY = 24 * HOUR
const KST = 9 * HOUR
/** 시작하고 이 시간 동안은 방송 중으로 본다 (특별방송 화면과 같다) */
export const LIVE_MS = 2 * HOUR

/** 종류 이름. 호요버스·명조는 "리딤코드", 블루 아카이브·이터널 리턴·트릭컬은 "쿠폰"이라 부른다 */
export function kindLabel(item: AgendaItem): string {
  switch (item.kind) {
    case 'code-end':
      return item.game === 'bluearchive' || item.game === 'eternalreturn' || item.game === 'trickcal' ? '쿠폰 마감' : '리딤코드 마감'
    case 'reward-end':
      // 실버 팰리스는 우편 보상과 이벤트 보상이 섞여 있다
      return item.game === 'silverpalace' ? '보상 마감' : '우편 보상 마감'
    case 'broadcast':
      return '특별방송'
    case 'pickup-start':
      return '모집 시작'
    case 'pickup-end':
      return '모집 마감'
    case 'raid-start':
      return '시작'
    case 'raid-end':
      return '종료'
    case 'endgame-end':
      return '고난이도 초기화'
    case 'schedule':
      return '일정'
    case 'event-end':
      return '이벤트 마감'
    case 'maintenance':
      return '점검 시작'
  }
}

/** 한국 시간 날짜 (YYYY-MM-DD) */
export const kstDate = (time: number) => new Date(time + KST).toISOString().slice(0, 10)

/** "그때까지"인 일정 (마감). 자정에 끝나면 전날 일정으로 본다: 11월 28일 0시 마감 = 11월 27일 자정까지 */
const DEADLINES: ReadonlySet<AgendaKind> = new Set(['code-end', 'reward-end', 'pickup-end', 'raid-end', 'event-end'])

export const isDeadline = (item: AgendaItem) => DEADLINES.has(item.kind) && !item.dateOnly

/** 이 일정을 놓는 날짜 (한국 시간) */
export const dayOfItem = (item: AgendaItem) => kstDate(Date.parse(item.at) - (isDeadline(item) ? 1 : 0))

/** 한국 시간으로 자정(0시 0분)인지 */
export const atMidnight = (iso: string) => (Date.parse(iso) + KST) % DAY === 0

/** 오늘부터 며칠 뒤인지 (한국 시간 날짜끼리) */
export const daysFrom = (date: string, now: number) => Math.round((Date.parse(`${date}T00:00:00Z`) - Date.parse(`${kstDate(now)}T00:00:00Z`)) / DAY)

/**
 * 공식 일정이 없는 고난이도 콘텐츠의 다음 초기화 (원신 환상극장·나선 비경, 젠레스 시유 방어전·위험한 강습전, 명조 역경의 탑).
 * 일퀘 체크의 주기 그대로 계산하고, 그 화면에서 기준일을 고쳤으면 고친 날을 따른다.
 * 젠레스·명조는 2주 주기의 정확한 주를 확인하지 못해서 "예상"으로 표시한다 (일퀘 체크에서 맞출 수 있다)
 */
export function localResets(now: number, horizon: number, checklist: ChecklistState): AgendaItem[] {
  const out: AgendaItem[] = []
  for (const game of ['genshin', 'zzz', 'wuwa'] as ChecklistGame[]) {
    const def = GAME_DEFS[game]
    const section = def.sections.find((candidate) => candidate.id === 'endgame')
    if (!section) continue
    const anchor = checklist.games[game]?.anchor
    const period: Period = section.period.kind === 'biweekly' && anchor ? { kind: 'biweekly', anchor } : section.period
    let from = now
    for (let count = 0; count < 4; count++) {
      const next = cycle(period, from, def.resetHour).next
      if (next - now > horizon) break
      out.push({
        id: `reset:${game}:${next}`,
        game,
        kind: 'endgame-end',
        title: resetTitle(game, next, section.items.map((item) => item.label)),
        detail: period.kind === 'biweekly' ? '일퀘 체크의 기준일로 계산한 날이에요' : null,
        at: new Date(next).toISOString(),
        dateOnly: false,
        tentative: period.kind === 'biweekly',
        page: 'checklist',
        url: null,
      })
      from = next + 1000
    }
  }
  return out
}

/** 원신은 1일에 환상극장, 16일에 나선 비경이 바뀐다. 나머지는 구역의 항목 이름을 이어 쓴다 */
function resetTitle(game: ChecklistGame, next: number, labels: string[]): string {
  if (game === 'genshin') return new Date(next + KST).getUTCDate() === 1 ? '환상극장' : '나선 비경'
  return labels.join(' · ')
}

/** 지금 보여 줄 일정: 지난 것은 빼고(방송은 시작 후 2시간, 날짜만 아는 일정은 그날까지) 시각 순으로 */
export function upcoming(items: AgendaItem[], now: number, horizon: number): AgendaItem[] {
  return items
    .filter((item) => {
      const at = Date.parse(item.at)
      if (Number.isNaN(at) || at - now > horizon) return false
      if (item.dateOnly) return kstDate(at) >= kstDate(now)
      return item.kind === 'broadcast' ? now < at + LIVE_MS : at > now
    })
    // 날짜순, 같은 날에는 시각이 있는 일정 먼저(자정 마감 포함), 날짜만 아는 일정은 맨 뒤
    .sort(
      (a, b) =>
        dayOfItem(a).localeCompare(dayOfItem(b)) ||
        Number(a.dateOnly) - Number(b.dateOnly) ||
        Date.parse(a.at) - Date.parse(b.at) ||
        a.game.localeCompare(b.game) ||
        a.id.localeCompare(b.id),
    )
}

export interface AgendaDay {
  /** 한국 시간 날짜 */
  date: string
  items: AgendaItem[]
}

/** 한국 시간 날짜마다 묶는다. 이미 시작한 방송은 오늘에 둔다 */
export function byDay(items: AgendaItem[], now: number): AgendaDay[] {
  const days: AgendaDay[] = []
  const today = kstDate(now)
  for (const item of items) {
    const date = dayOfItem(item)
    const key = date < today ? today : date
    let day = days.find((candidate) => candidate.date === key)
    if (!day) {
      day = { date: key, items: [] }
      days.push(day)
    }
    day.items.push(item)
  }
  return days.sort((a, b) => a.date.localeCompare(b.date))
}

// ---- 감춘 게임 (이 브라우저에만)

const STORAGE_KEY = 'warpluck.today.v1'

/** 감춘 게임. 없거나 망가졌으면 모두 보인다 */
export function loadHidden(): SiteGame[] {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as { hidden?: unknown } | null
    const hidden = raw && Array.isArray(raw.hidden) ? raw.hidden : []
    return AGENDA_GAMES.filter((game) => hidden.includes(game))
  } catch {
    return []
  }
}

export function saveHidden(hidden: SiteGame[]) {
  try {
    writeStored(STORAGE_KEY, JSON.stringify({ hidden }))
  } catch {
    // 저장소를 쓸 수 없는 브라우저면 이번 화면에서만 기억한다
  }
}
