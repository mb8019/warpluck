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
}

export const GUIDES: Record<GameSlug, GameGuide> = {
  genshin: {
    slug: 'genshin',
    short: '원신',
    historyPlace: '기원 화면의 기록',
    retention: '약 1년',
    urlExample: 'https://public-operation-hk4e-sg.hoyoverse.com/gacha_info/api/getGachaLog?authkey=…',
  },
  starrail: {
    slug: 'starrail',
    short: '스타레일',
    historyPlace: '워프 화면의 기록',
    retention: '6개월',
    urlExample: 'https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=…',
  },
  zzz: {
    slug: 'zzz',
    short: '젠레스',
    historyPlace: '변조 화면의 변조 기록',
    retention: '6개월',
    urlExample: 'https://public-operation-nap-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=…',
  },
}

export const GAME_ORDER: GameSlug[] = ['genshin', 'starrail', 'zzz']

export const scriptCommand = (slug: GameSlug) =>
  `powershell -ExecutionPolicy Bypass -File "$HOME\\Downloads\\get-gacha-url.ps1" ${slug}`

export function isGameSlug(value: string): value is GameSlug {
  return (GAME_ORDER as string[]).includes(value)
}
