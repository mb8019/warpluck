// 백엔드 응답 타입 (io.github.mb8019.warpluck 의 record와 같은 모양)

export type GameSlug = 'genshin' | 'starrail' | 'zzz' | 'wuwa'

export type Outcome = 'WON' | 'LOST' | 'GUARANTEED' | 'UNKNOWN' | 'NONE'

export interface BannerInfo {
  key: string
  label: string
  hardPity: number
  softPityStart: number
  scored: boolean
  hasFeatured: boolean
  featuredRate: number
}

export interface GameInfo {
  slug: GameSlug
  label: string
  pullTerm: string
  topRarityLabel: string
  banners: BannerInfo[]
}

export interface FiveStarPull {
  name: string | null
  itemId: string | null
  time: string | null
  pity: number
  outcome: Outcome
  counted: boolean
}

/** 워프 기록 화면의 최고 등급·그 아래 등급 기록 한 건 */
export interface HistoryPull {
  name: string | null
  itemId: string | null
  itemType: string | null
  rank: number
  time: string | null
  /** 최고 등급은 직전 최고 등급 이후, 그 아래 등급은 직전 같은 등급 이후 몇 번째 뽑기인지 (4성은 사이의 5성도 센다) */
  pity: number
  /** false면 기록 시작 전 횟수를 모르거나 사이에 빠진 기록이 있어서 정확한 횟수가 아님 */
  pityExact: boolean
  /** 최고 등급의 픽업 판정 (그 아래 등급은 null) */
  outcome: Outcome | null
}

export interface LuckScore {
  fiveStarCount: number
  /** 최고 등급들을 얻는 데 쓴 횟수 */
  completedPulls: number
  /** 계산에 쓴 전체 횟수 (진행 중인 횟수 포함) */
  pulls: number
  /** 최고 등급이 없으면 null */
  averagePity: number | null
  expectedAveragePity: number
  topPercent: number
}

export interface FiftyFifty {
  played: number
  won: number
  winRate: number
  topPercent: number
}

export interface PoolReport {
  banner: string
  label: string
  totalPulls: number
  fourStarCount: number
  fiveStars: FiveStarPull[]
  hardPity: number
  currentPity: number
  currentPityExact: boolean
  guaranteed: boolean | null
  excludedPulls: number
  /** 저장된 기록과 새 기록 사이가 끊겨 기록이 빠졌을 수 있는 곳의 수 */
  gaps: number
  /** 최고 등급과 그 아래 등급 기록 (시간순) */
  history: HistoryPull[]
  luck: LuckScore | null
  fiftyFifty: FiftyFifty | null
}

// AI 코멘트 요청에 그대로 돌려보내므로 내용은 신경 쓰지 않는다
export type LuckSummary = Record<string, unknown>

export interface AnalysisReport {
  game: GameSlug
  uid: string | null
  fullHistory: boolean
  recordCount: number
  pools: PoolReport[]
  overall: LuckScore | null
  /** 상시 배너를 뺀 종합 (남는 배너에 계산할 기록이 없으면 null) */
  overallWithoutStandard: LuckScore | null
  summary: LuckSummary
}

export interface FetchProgress {
  bannerLabel: string
  bannerIndex: number
  bannerCount: number
  page: number
  totalRecords: number
}

export interface SavedInfo {
  updatedAt: string
  storedRecords: number
  addedRecords: number
}

/** 같은 묶음으로 이어진 다른 게임 계정 (세 게임 한 번에 불러와 연결했을 때) */
export interface LinkedPlayer {
  game: GameSlug
  uid: string
}

export interface JobView {
  id: string
  game: GameSlug
  status: 'RUNNING' | 'DONE' | 'FAILED'
  progress: FetchProgress | null
  report: AnalysisReport | null
  error: { status: number; detail: string } | null
  saved: SavedInfo | null
  savable: boolean
  linked: LinkedPlayer[]
}

export interface PlayerProfile {
  nickname: string
  level: number | null
  levelLabel: string
  signature: string | null
}

/** UID로 본 결과. 저장한 적이 없는 UID는 report가 없고 공개 프로필만 있을 수 있다 */
export interface PlayerView {
  profile: PlayerProfile | null
  report: AnalysisReport | null
  updatedAt: string | null
  recordCount: number
  /** 이어진 다른 게임 계정. 화면이 이 계정들도 같이 불러온다 */
  linked: LinkedPlayer[]
}

export interface GeneratedComment {
  text: string
  source: 'claude' | 'template' | 'fallback'
}

/** 화면에 띄운 결과가 어디서 왔는지 (저장 버튼 등 표시가 달라진다) */
export type ResultSource =
  | { kind: 'url'; job: JobView }
  | { kind: 'uid'; player: PlayerView; uid: string }
  | { kind: 'file' }
  | { kind: 'demo' }

/** 리딤코드 목록. checkedAt이 null이면 아직 받아 오지 못한 것 */
export interface RedeemCodes {
  game: GameSlug
  supported: boolean
  /** redeemUrl: 공식 교환 페이지 (명조는 게임 안에서만 교환해서 null), expiresAt: 목록이 만료일을 알려 줄 때만 */
  codes: { code: string; rewards: string[]; redeemUrl: string | null; expiresAt: string | null }[]
  checkedAt: string | null
  stale: boolean
}
