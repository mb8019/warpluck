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
  /** 기록 URL을 쓸 수 있는 시간 */
  linkLifetime: string
  /** 기록을 주는 회사 (UID 안내 문구) */
  company: string
  /** 다른 기록 사이트 파일(UIGF 등)을 가져올 수 있는지 */
  fileImport: boolean
  /** URL 칸 아래에 덧붙이는 안내 */
  linkTip?: string
  /** 기록을 페이지 단위로 받는지 (불러오는 중 화면에 몇 페이지째인지 보여준다) */
  paged: boolean
  /** 불러오는 중 화면의 안내 */
  fetchNote: string
  /** UID로 공개 프로필(Enka)을 볼 수 있는지 */
  publicProfile: boolean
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
    linkLifetime: '약 24시간',
    company: '호요버스',
    fileImport: true,
    paged: true,
    publicProfile: true,
    fetchNote: '호요버스 서버가 요청을 막지 않도록 한 페이지씩 천천히 읽어요. 기록이 많으면 1분 가까이 걸릴 수 있어요.',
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
    linkLifetime: '약 24시간',
    company: '호요버스',
    fileImport: true,
    paged: true,
    publicProfile: true,
    fetchNote: '호요버스 서버가 요청을 막지 않도록 한 페이지씩 천천히 읽어요. 기록이 많으면 1분 가까이 걸릴 수 있어요.',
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
    linkLifetime: '약 24시간',
    company: '호요버스',
    fileImport: true,
    paged: true,
    publicProfile: true,
    fetchNote: '호요버스 서버가 요청을 막지 않도록 한 페이지씩 천천히 읽어요. 기록이 많으면 1분 가까이 걸릴 수 있어요.',
    topRank: 4,
    secondRarity: 'A급',
    thirdRarity: 'B급',
  },
  wuwa: {
    slug: 'wuwa',
    short: '명조',
    historyPlace: '튜닝 화면의 튜닝 기록',
    retention: '6개월',
    urlExample: 'https://aki-gm-resources-oversea.aki-game.net/aki/gacha/index.html#/record?svr_id=…&player_id=…',
    // 커뮤니티 도구마다 몇 분~몇 시간으로 말이 달라서, 기록을 연 직후에 쓰도록 안내한다
    linkLifetime: '짧은 시간(몇 분~몇 시간)',
    company: '쿠로 게임즈',
    fileImport: false,
    linkTip: '게임에서 튜닝 기록을 연 직후에 스크립트를 실행해 주세요.',
    paged: false,
    publicProfile: false,
    fetchNote: '배너마다 한 번씩 받아요. 보통 몇 초면 끝나요.',
    topRank: 5,
    secondRarity: '4성',
    thirdRarity: '3성',
  },
}

export const GAME_ORDER: GameSlug[] = ['genshin', 'starrail', 'zzz', 'wuwa']

/**
 * PowerShell에 붙여넣을 명령. 이 사이트에서 최신 스크립트를 받아 새 PowerShell에서 바로 실행한다(파일로 저장하지 않는다).
 * 내려받은 옛 파일이 남아 있어도 늘 최신판이 돌고, 스크립트가 끝나며 exit 해도 사용자 창은 닫히지 않는다.
 * 바깥 따옴표는 작은따옴표 하나로만 쓴다: Windows PowerShell 5.1은 다른 프로그램에 넘기는 인자 속 큰따옴표를 지운다.
 * 스크립트는 UTF-8(BOM)이라 WebClient가 한글을 그대로 읽는다.
 */
export const scriptCommand = (slug: GameSlug, origin = window.location.origin) =>
  `powershell -NoProfile -ExecutionPolicy Bypass -Command '[Net.ServicePointManager]::SecurityProtocol=3072; ` +
  `$s=(New-Object Net.WebClient).DownloadString(''${origin}/get-gacha-url.ps1''); & ([scriptblock]::Create($s)) ${slug}'`

export function isGameSlug(value: string): value is GameSlug {
  return (GAME_ORDER as string[]).includes(value)
}
