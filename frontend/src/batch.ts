import { GAME_ORDER } from './games'
import type { FetchProgress, GameSlug, JobView } from './types'

/** 한 번에 불러올 수 있는 호요버스 세 게임 */
export const HOYO_GAMES: GameSlug[] = ['genshin', 'starrail', 'zzz']

const BETA_KEY = 'warpluck.beta'

/**
 * 베타 기능(세 게임 한 번에 불러오기)을 켤지. 주소에 ?beta를 붙여 열면 켜지고 이 브라우저에 기억한다. ?beta=off면 끈다.
 * 꺼져 있으면 체크 상자도 보이지 않고, URL을 여러 개 붙여넣어도 예전처럼 지금 게임 URL 하나만 불러온다
 */
function readBeta(): boolean {
  const param = new URLSearchParams(window.location.search).get('beta')
  try {
    if (param !== null) localStorage.setItem(BETA_KEY, param === 'off' ? '0' : '1')
    return localStorage.getItem(BETA_KEY) === '1'
  } catch {
    // 저장소를 못 쓰면 이번 주소로만 판단한다
    return param !== null && param !== 'off'
  }
}

export const BETA = readBeta()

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

/** 한 번에 불러오기에서 게임 하나의 상태 */
export interface BatchEntry {
  game: GameSlug
  status: 'running' | 'done' | 'failed'
  progress: FetchProgress | null
  job: JobView | null
  error: string | null
  /** 모두 저장하기에서 이 게임만 실패했을 때 */
  saveError: string | null
}
