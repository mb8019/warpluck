// 백엔드 응답 타입 (io.github.mb8019.warpluck.analysis 패키지의 record와 같은 모양)

export type GachaPool = 'CHARACTER_EVENT' | 'LIGHT_CONE_EVENT' | 'STANDARD' | 'DEPARTURE'

export type Outcome = 'WON' | 'LOST' | 'GUARANTEED' | 'UNKNOWN' | 'NONE'

export interface FiveStarPull {
  name: string | null
  itemId: string | null
  time: string | null
  pity: number
  outcome: Outcome
  counted: boolean
}

export interface LuckScore {
  fiveStarCount: number
  /** 5성들을 얻는 데 쓴 횟수 */
  completedPulls: number
  /** 계산에 쓴 전체 횟수 (진행 중인 횟수 포함) */
  pulls: number
  /** 5성이 없으면 null */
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
  pool: GachaPool
  label: string
  totalPulls: number
  fourStarCount: number
  fiveStars: FiveStarPull[]
  hardPity: number
  currentPity: number
  currentPityExact: boolean
  guaranteed: boolean | null
  excludedPulls: number
  luck: LuckScore | null
  fiftyFifty: FiftyFifty | null
}

// AI 코멘트 요청에 그대로 돌려보내므로 내용은 신경 쓰지 않는다
export type LuckSummary = Record<string, unknown>

export interface AnalysisReport {
  uid: string | null
  fullHistory: boolean
  pools: PoolReport[]
  overall: LuckScore | null
  summary: LuckSummary
}

export interface GeneratedComment {
  text: string
  source: 'claude' | 'template' | 'fallback'
}
