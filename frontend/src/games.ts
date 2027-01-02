import type { GameSlug, SiteGame } from './types'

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

/** 뽑기 한 번에 드는 재화 */
export const WALLET: Record<GameSlug, { currency: string; perPull: number }> = {
  genshin: { currency: '원석', perPull: 160 },
  starrail: { currency: '성옥', perPull: 160 },
  zzz: { currency: '폴리크롬', perPull: 160 },
  wuwa: { currency: '별의 소리', perPull: 160 },
}

/**
 * 뽑기 계획을 계산하는 게임과 그 화면의 말. 기록을 불러오는 네 게임과 실버 팰리스.
 * 실버 팰리스의 개막 1회 값(리액터 결정 160개)은 공식 공지에 글로 없어서 알려진 값을 썼다
 */
export type PlanSlug = GameSlug | 'silverpalace'
/** 뽑기 계획 화면의 말: 재화·뽑기권·무기 이름과, 확정까지 쌓인 횟수를 부르는 말 (실버 팰리스는 게임과 운 분석 화면의 말대로 "지금 횟수") */
export const PLAN_WORDS: Record<PlanSlug, { currency: string; perPull: number; ticket: string; weapon: string; pity: string; pulled: string }> = {
  genshin: { ...WALLET.genshin, ticket: '뽑기권', weapon: '무기', pity: '지금 스택', pulled: '뽑은' },
  starrail: { ...WALLET.starrail, ticket: '뽑기권', weapon: '무기', pity: '지금 스택', pulled: '뽑은' },
  zzz: { ...WALLET.zzz, ticket: '뽑기권', weapon: '무기', pity: '지금 스택', pulled: '뽑은' },
  wuwa: { ...WALLET.wuwa, ticket: '뽑기권', weapon: '무기', pity: '지금 스택', pulled: '뽑은' },
  silverpalace: { currency: '리액터 결정', perPull: 160, ticket: '탄환', weapon: '동기', pity: '지금 횟수', pulled: '개막한' },
}

/** 뽑기 계획 화면이 게임에서 쓰는 것 (서버의 게임 정보 GameInfo도 이 모양이다) */
export interface PlanGame {
  slug: PlanSlug
  /** 최고 등급 이름 ("5성", "S급") */
  topRarityLabel: string
  /** 뽑기를 부르는 말 ("워프", "개막") */
  pullTerm: string
}

/** 실버 팰리스는 서버의 게임 목록에 없어서 뽑기 계획에 쓰는 말을 여기서 정한다. 확정 획득 카운트가 세는 것은 한정 5성이다 */
export const SILVER_PALACE_PLAN: PlanGame = { slug: 'silverpalace', topRarityLabel: '한정 5성', pullTerm: '개막' }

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
 * PowerShell에 붙여넣을 명령. 이 사이트에서 최신 스크립트를 받아 지금 창 안에서 바로 실행한다(파일로 저장하지 않는다).
 * 내려받은 옛 파일이 남아 있어도 늘 최신판이 돈다. 스크립트는 exit 하지 않아서 창이 닫히지 않는다.
 * 새 PowerShell을 띄우지 않는다: "powershell -ExecutionPolicy Bypass -Command (내려받아 실행)" 모양은 백신이 막는다.
 * 명령으로 만든 스크립트 블록은 실행 정책의 적용을 받지 않아서 Bypass도 필요 없다.
 * 'hoyo'는 원신·스타레일·젠레스 URL을 한 번에 찾아 한 줄에 하나씩 복사하는 별도 스크립트(베타)를 돌린다.
 * 한 게임용 스크립트와 파일을 나눠서, 베타에 문제가 있어도 기존 명령은 영향을 받지 않는다.
 */
export const scriptCommand = (slug: GameSlug | 'hoyo', origin = window.location.origin) =>
  `[Net.ServicePointManager]::SecurityProtocol=[Net.ServicePointManager]::SecurityProtocol -bor 3072; ` +
  (slug === 'hoyo'
    ? `& ([scriptblock]::Create((New-Object Net.WebClient).DownloadString('${origin}/get-gacha-url-hoyo.ps1')))`
    : `& ([scriptblock]::Create((New-Object Net.WebClient).DownloadString('${origin}/get-gacha-url.ps1'))) ${slug}`)

export function isGameSlug(value: string): value is GameSlug {
  return (GAME_ORDER as string[]).includes(value)
}

/** 블루 아카이브: 기록 API가 없어서 서버의 게임 목록(/api/games)에 없고 이름도 여기서 정한다 */
export const BLUE_ARCHIVE = { slug: 'bluearchive', label: '블루 아카이브', short: '블아' } as const

/** 길티기어 -Strive-: 뽑기가 없는 대전 게임이라 전적 검색만 있다 */
export const GUILTY_GEAR = { slug: 'ggst', label: '길티기어 -Strive-', short: '길티기어' } as const

/** 림버스 컴퍼니: 기록 API가 없어서 소식(스팀 공지·공식 유튜브)과 발푸르기스의 밤·일정만 있다 */
export const LIMBUS = { slug: 'limbus', label: '림버스 컴퍼니', short: '림버스' } as const

/** 이터널 리턴: 뽑기 기록이 없어서 쿠폰(공식 공지)과 특별방송만 있다 */
export const ETERNAL_RETURN = { slug: 'eternalreturn', label: '이터널 리턴', short: '이리' } as const

/** 메이플스토리: 뽑기 기록 대신 스타포스 강화가 있다. 스타포스 계산과 보스 결정으로 버는 메소 계획이 있다 */
export const MAPLESTORY = { slug: 'maplestory', label: '메이플스토리', short: '메이플' } as const

/** 실버 팰리스: 뽑기 기록을 불러올 길이 없어서 운 분석은 직접 적는다. 뽑기 계획, 리딤코드(공식 공지로 확인한 것), 특별방송이 있다 */
export const SILVER_PALACE = { slug: 'silverpalace', label: '실버 팰리스', short: '실팰' } as const

/** 트릭컬 리바이브: 쿠폰(공식 유튜브 게시물)만 있다 */
export const TRICKCAL = { slug: 'trickcal', label: '트릭컬 리바이브', short: '트릭컬' } as const

/** 로스트아크: 뽑기 기록이 없어서 소식(공식 홈페이지의 이벤트·점검·공지)과 특별방송만 있다 */
export const LOST_ARK = { slug: 'lostark', label: '로스트아크', short: '로아' } as const

/** 기록을 불러오는 게임이 아닌 게임 (서버의 게임 목록에 없고, 화면을 따로 그린다) */
export const EXTRA_GAMES = [BLUE_ARCHIVE, GUILTY_GEAR, LIMBUS, ETERNAL_RETURN, MAPLESTORY, SILVER_PALACE, TRICKCAL, LOST_ARK] as const
export type ExtraGame = (typeof EXTRA_GAMES)[number]['slug']

export const extraGame = (slug: SiteGame) => EXTRA_GAMES.find((game) => game.slug === slug) ?? null

/** 게임의 짧은 이름 ("스타레일", "블루 아카이브"). 탭 제목과 오늘 한눈에에서 쓴다 */
export const gameName = (game: SiteGame) => extraGame(game)?.short ?? GUIDES[game as GameSlug]?.short ?? String(game)

export function isExtraGame(value: string): value is ExtraGame {
  return EXTRA_GAMES.some((game) => game.slug === value)
}

/** 게임 탭 순서: 기록을 불러오는 게임 다음에 블루 아카이브, 길티기어, 림버스, 이터널 리턴, 메이플스토리, 실버 팰리스, 트릭컬, 로스트아크 */
export const SITE_GAME_ORDER: SiteGame[] = [...GAME_ORDER, ...EXTRA_GAMES.map((game) => game.slug)]

export function isSiteGame(value: string): value is SiteGame {
  return isExtraGame(value) || isGameSlug(value)
}
