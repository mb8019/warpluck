import { GAME_ORDER } from './games'
import type { FetchProgress, GameSlug, JobView, PlayerView } from './types'

/** 한 번에 불러올 수 있는 호요버스 세 게임 */
export const HOYO_GAMES: GameSlug[] = ['genshin', 'starrail', 'zzz']

/** 서버(GachaUrl)와 같은 규칙: URL에 쓸 수 있는 글자만 이어 붙인다 */
const URL_IN_TEXT = /https:\/\/[A-Za-z0-9\-._~:/?#[\]@!$&()*+,;=%]+/gi

/** 게임마다 URL에 들어가는 이름 (game_biz=hk4e_global, public-operation-hkrpg-sg…, /nap/…) */
const KEYWORDS: [GameSlug, string][] = [
  ['genshin', 'hk4e'],
  ['starrail', 'hkrpg'],
  ['zzz', 'nap'],
]

/** URL 하나가 어느 게임 기록 URL인지. 서버와 같은 순서(game_biz, 호스트, 경로)로 본다. authkey가 없으면 기록 URL이 아니다 */
function hoyoGameOf(text: string): GameSlug | null {
  let url: URL
  try {
    url = new URL(text)
  } catch {
    return null
  }
  if (!url.searchParams.get('authkey')) return null
  const biz = (url.searchParams.get('game_biz') ?? '').toLowerCase()
  const byBiz = KEYWORDS.find(([, keyword]) => biz.startsWith(`${keyword}_`))
  if (byBiz) return byBiz[0]
  const host = url.hostname.toLowerCase()
  const byHost = KEYWORDS.find(([, keyword]) => host.includes(keyword))
  if (byHost) return byHost[0]
  const path = url.pathname.toLowerCase()
  // 원신 글로벌 웹페이지는 /hk4e/ 대신 /genshin/ 경로를 쓴다
  if (path.includes('/genshin/')) return 'genshin'
  return KEYWORDS.find(([, keyword]) => path.includes(`/${keyword}/`))?.[0] ?? null
}

/**
 * 붙여넣은 글에서 게임별 기록 URL을 고른다 (게임 순서대로). 두 게임 이상이면 한 번에 불러온다.
 * 서버에는 게임마다 그 게임 URL만 보낸다: 세 URL을 다 보내면 길이 제한에 걸릴 수 있다
 */
export function hoyoLinksIn(text: string): { game: GameSlug; url: string }[] {
  const found = new Map<GameSlug, string[]>()
  for (const match of text.matchAll(URL_IN_TEXT)) {
    const game = hoyoGameOf(match[0])
    if (game) found.set(game, [...(found.get(game) ?? []), match[0]])
  }
  return GAME_ORDER.filter((game) => found.has(game)).map((game) => ({ game, url: found.get(game)!.join('\n') }))
}

/**
 * 여러 게임을 한 번에 본 결과에서 게임 하나의 상태. URL로 불러왔으면 job, 이어진 UID로 봤으면 player와 uid가 있다
 */
export interface BatchEntry {
  game: GameSlug
  status: 'running' | 'done' | 'failed'
  progress: FetchProgress | null
  job: JobView | null
  player: PlayerView | null
  uid: string | null
  error: string | null
  /** 모두 저장하기에서 이 게임만 실패했을 때 */
  saveError: string | null
}

export const emptyEntry = (game: GameSlug): BatchEntry => ({
  game,
  status: 'running',
  progress: null,
  job: null,
  player: null,
  uid: null,
  error: null,
  saveError: null,
})

/** 저장된 URL 결과들이 서로 다 이어져 있는지 (한 묶음에는 게임마다 계정 하나라서 게임으로 본다) */
export function allLinked(entries: BatchEntry[]): boolean {
  const saved = entries.filter((entry) => entry.job?.saved)
  return (
    saved.length >= 2 &&
    saved.every((entry) => saved.every((other) => other === entry || entry.job!.linked.some((linked) => linked.game === other.game)))
  )
}
