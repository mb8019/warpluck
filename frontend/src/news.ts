import type { Page } from './components/Navigation'
import type { NewsGame, NewsSummary, SiteGame } from './types'

/**
 * "새 소식" 꼬리표: 방문자가 마지막으로 본 뒤 새로 생긴 리딤코드·쿠폰, 특별방송 일정, 림버스 우편 보상.
 * 본 번호는 이 브라우저에만 적어 둔다 (서버는 누가 무엇을 봤는지 모른다).
 * <ul>
 * <li>처음 보는 목록은 지금 것을 본 것으로 시작한다 (첫 방문에 전부 새 소식으로 뜨지 않게)
 * <li>그 화면(리딤코드·쿠폰, 특별방송, 림버스 최신 소식)을 열면 본 것으로 친다
 * <li>목록에서 빠진 것(기한이 지난 코드, 끝난 방송)은 저절로 세지 않는다
 * </ul>
 */
export type NewsKind = 'codes' | 'broadcasts' | 'rewards'

const KINDS: NewsKind[] = ['codes', 'broadcasts', 'rewards']
const STORAGE_KEY = 'warpluck.seen.v1'
/** 종류마다 기억하는 번호 수 (지난 번호가 끝없이 쌓이지 않게) */
const MAX_SEEN = 300

/** 게임·종류("genshin:codes")마다 본 번호 */
export type Seen = Record<string, string[]>

/** 게임마다 종류별 안 본 수 */
export type NewsCounts = Partial<Record<SiteGame, Partial<Record<NewsKind, number>>>>

const keyOf = (game: SiteGame, kind: NewsKind) => `${game}:${kind}`

/** 이 화면을 열면 본 것으로 치는 종류 (없으면 null) */
export function kindOfPage(game: SiteGame, page: Page): NewsKind | null {
  if (game === 'limbus') return page === 'luck' ? 'rewards' : null
  if (page === 'codes') return 'codes'
  if (page === 'broadcasts') return 'broadcasts'
  return null
}

/** 그 종류를 보여 주는 메뉴 */
export function pageOfKind(kind: NewsKind): Page {
  return kind === 'rewards' ? 'luck' : kind
}

function list(summary: NewsSummary, game: SiteGame, kind: NewsKind): string[] | null {
  const news: NewsGame | undefined = summary.games[game]
  const ids = news?.[kind]
  return Array.isArray(ids) ? ids.filter((id): id is string => typeof id === 'string') : null
}

export function loadSeen(): Seen {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as unknown
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {}
    const seen: Seen = {}
    for (const [key, ids] of Object.entries(raw as Record<string, unknown>)) {
      if (Array.isArray(ids)) seen[key] = ids.filter((id): id is string => typeof id === 'string').slice(0, MAX_SEEN)
    }
    return seen
  } catch {
    return {}
  }
}

export function saveSeen(seen: Seen) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(seen))
  } catch {
    // 저장할 수 없으면(사생활 보호 모드 등) 이번 방문 동안만 기억한다
  }
}

/** 처음 보는 목록은 지금 것을 본 것으로 둔다 */
export function withDefaults(summary: NewsSummary, seen: Seen): Seen {
  let next = seen
  for (const game of Object.keys(summary.games) as SiteGame[]) {
    for (const kind of KINDS) {
      const ids = list(summary, game, kind)
      const key = keyOf(game, kind)
      if (ids && !(key in next)) next = { ...next, [key]: ids.slice(0, MAX_SEEN) }
    }
  }
  return next
}

/** 그 게임·종류의 지금 번호를 본 것으로 (예전에 본 번호도 얼마간 남겨 둔다: 잠깐 빠졌다 돌아와도 새 소식이 아니게) */
export function markSeen(summary: NewsSummary, seen: Seen, game: SiteGame, kind: NewsKind): Seen {
  const ids = list(summary, game, kind)
  if (!ids) return seen
  const key = keyOf(game, kind)
  const before = seen[key] ?? []
  if (ids.every((id) => before.includes(id))) return seen
  const merged = [...ids, ...before.filter((id) => !ids.includes(id))].slice(0, MAX_SEEN)
  return { ...seen, [key]: merged }
}

/** 게임마다 종류별 안 본 수. 목록을 모르거나 처음 보는 목록이면 세지 않는다 */
export function countNews(summary: NewsSummary, seen: Seen): NewsCounts {
  const counts: NewsCounts = {}
  for (const game of Object.keys(summary.games) as SiteGame[]) {
    for (const kind of KINDS) {
      const ids = list(summary, game, kind)
      const before = seen[keyOf(game, kind)]
      if (!ids || !before) continue
      const fresh = ids.filter((id) => !before.includes(id)).length
      if (fresh > 0) counts[game] = { ...counts[game], [kind]: fresh }
    }
  }
  return counts
}

/** 그 게임의 안 본 수 (모든 종류) */
export function totalNews(counts: NewsCounts, game: SiteGame): number {
  const mine = counts[game]
  return mine ? Object.values(mine).reduce((sum, n) => sum + (n ?? 0), 0) : 0
}

/** 메뉴마다 안 본 수 (리딤코드·쿠폰, 특별방송, 림버스 최신 소식) */
export function newsByPage(counts: NewsCounts, game: SiteGame): Partial<Record<Page, number>> {
  const out: Partial<Record<Page, number>> = {}
  for (const [kind, n] of Object.entries(counts[game] ?? {}) as [NewsKind, number][]) {
    if (n > 0) out[pageOfKind(kind)] = n
  }
  return out
}
