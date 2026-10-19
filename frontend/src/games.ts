import type { GameSlug } from './types'

/** 서버의 게임 정보에 없는, 화면 안내용 게임별 문구 */
export interface GameGuide {
  slug: GameSlug
  /** 탭에 보이는 짧은 이름 */
  short: string
  /** 게임 안에서 기록을 여는 곳 */
  historyPlace: string
  /** 서버가 기록을 보관하는 기간 */
  retention: string
  /** 붙여넣기 칸 예시 */
  urlExample: string
  /** 기록의 rank_type에서 최고 등급 값 (원신·스타레일 5성 = 5, 젠레스 S급 = 4) */
  topRank: number
  /** 최고 등급 아래 두 등급 (기록 화면 문구) */
  secondRarity: string
  thirdRarity: string
}

export const GUIDES: Record<GameSlug, GameGuide> = {
  genshin: {
    slug: 'genshin',
    short: '원신',
    historyPlace: '기원 화면의 기록',
    retention: '약 1년',
    urlExample: 'https://public-operation-hk4e-sg.hoyoverse.com/gacha_info/api/getGachaLog?authkey=…',
    topRank: 5,
    secondRarity: '4성',
    thirdRarity: '3성',
  },
  starrail: {
    slug: 'starrail',
    short: '스타레일',
    historyPlace: '워프 화면의 기록',
    retention: '6개월',
    urlExample: 'https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=…',
    topRank: 5,
    secondRarity: '4성',
    thirdRarity: '3성',
  },
  zzz: {
    slug: 'zzz',
    short: '젠레스',
    historyPlace: '변조 화면의 변조 기록',
    retention: '6개월',
    urlExample: 'https://public-operation-nap-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=…',
    topRank: 4,
    secondRarity: 'A급',
    thirdRarity: 'B급',
  },
}

export const GAME_ORDER: GameSlug[] = ['genshin', 'starrail', 'zzz']

export const scriptCommand = (slug: GameSlug) =>
  `powershell -ExecutionPolicy Bypass -File "$HOME\\Downloads\\get-gacha-url.ps1" ${slug}`

export function isGameSlug(value: string): value is GameSlug {
  return (GAME_ORDER as string[]).includes(value)
}
