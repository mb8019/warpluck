// 백엔드 응답 타입 (io.github.mb8019.warpluck 의 record와 같은 모양)

export type GameSlug = 'genshin' | 'starrail' | 'zzz' | 'wuwa'

/** 사이트의 게임 탭. 블루 아카이브는 기록 API가 없어서 기록을 불러오는 게임(GameSlug)과 따로 다룬다 */
export type SiteGame = GameSlug | 'bluearchive' | 'ggst' | 'limbus' | 'eternalreturn' | 'maplestory' | 'silverpalace' | 'trickcal' | 'lostark'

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

/** 한 달 동안의 뽑기 수 (모든 등급을 센다). 달은 게임 서버 시간 기준 "2026-11" */
export interface MonthStat {
  month: string
  pulls: number
  topCount: number
  secondCount: number
  /** 배너 키 → 그 달에 그 배너에서 뽑은 수 */
  byBanner: Record<string, number>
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
  /** 달별 뽑기 수 (오래된 달부터, 뽑은 달만). 예전 서버 응답에는 없을 수 있다 */
  months?: MonthStat[]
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
  /** 운 비교 목록에 올렸는지 (예전 서버 응답에는 없을 수 있다) */
  listed?: boolean
  /** 운 비교 목록에서 UID 아래에 보이는 메모 */
  memo?: string | null
}

/** 운 비교 목록에 올릴지와 메모 (저장하거나 고칠 때 보낸다) */
export interface Listing {
  listed: boolean
  memo: string
}

/** 운 비교 목록의 계정 하나. UID는 가려져 있고(81****678), 비교를 청할 때는 key를 쓴다 */
export interface ListedPlayer {
  key: string
  uid: string
  memo: string | null
  /** 마지막으로 기록을 저장한 때 */
  updatedAt: string
  /** 처음 저장한(등록한) 때. 그것을 적기 전에 저장한 계정이면 null (예전 서버는 이 칸을 보내지 않는다) */
  createdAt?: string | null
}

export interface ComparedPool {
  banner: string
  label: string
  totalPulls: number
  topCount: number
  /** 그 배너의 운 (계산할 기록이 없으면 null) */
  topPercent: number | null
}

/** 운 비교에 나온 계정 하나 */
export interface ComparedPlayer {
  /** 목록에서 그 계정을 가리키는 이름 */
  key: string
  /** 가린 UID */
  uid: string
  memo: string | null
  updatedAt: string
  recordCount: number
  fullHistory: boolean
  overall: LuckScore | null
  /** 픽업 승부 전적 (한 번도 없으면 null) */
  duels: { played: number; won: number } | null
  pools: ComparedPool[]
}

export interface CompareResult {
  /** 그사이 목록에서 내렸거나 지운 계정은 빠져 있다 */
  players: ComparedPlayer[]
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
  /** 저장된 결과이고 로그인해 있을 때만: 이 UID가 내 계정에 들어 있는지 (그 밖에는 없다) */
  mine?: boolean | null
}

/** 디스코드로 로그인: 기능이 켜져 있는지와 로그인한 사람 (로그인하지 않았으면 user가 null) */
export interface Me {
  enabled: boolean
  user: { name: string } | null
}

/** 내 계정에 넣어 둔 UID (계정 주인에게만 보이는 값이라 UID를 가리지 않는다) */
export interface AccountPlayer {
  game: GameSlug
  uid: string
  memo: string | null
  updatedAt: string
  records: number
}

/** 내 계정: 디스코드에서 보이는 이름, 게임마다 사용완료로 표시한 코드, 넣어 둔 UID */
export interface AccountView {
  name: string
  codes: Record<string, string[]>
  players: AccountPlayer[]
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
  game: SiteGame
  supported: boolean
  /**
   * redeemUrl: 공식 교환 페이지 (명조는 게임 안에서만 교환해서 null), expiresAt: 목록이 만료일을 알려 줄 때만,
   * noticeUrl: 코드를 알린 공식 공지 (블루 아카이브만)
   */
  codes: { code: string; rewards: string[]; redeemUrl: string | null; expiresAt: string | null; noticeUrl: string | null }[]
  checkedAt: string | null
  stale: boolean
}

/** 특별방송 하나 (startsAt: 공지에서 읽지 못했거나 연기돼서 모르면 null, region: 블루 아카이브 서버) */
export interface Broadcast {
  id: string
  game: SiteGame
  region: 'kr' | 'jp' | null
  title: string
  startsAt: string | null
  watchUrl: string | null
  noticeUrl: string | null
  postedAt: string
}

/** 한 게임의 특별방송 (서버가 30분마다 공식 공지에서 받아 둔 것) */
export interface BroadcastList {
  game: SiteGame
  broadcasts: Broadcast[]
  checkedAt: string | null
  stale: boolean
}

/** 블루 아카이브 미래시의 모집 하나 */
export interface FutureRecruitment {
  /** usual(상시 학생 픽업), limited(한정), fes(페스), given(배포), recollect(리콜렉트) 등 */
  type: string
  pickup: boolean
  rerun: boolean
  student: string
  /** 게임 안 학생 번호 (아이콘을 찾는다). 한국 서버에 아직 없는 학생은 null일 수 있다 */
  studentId: string | null
  since: string | null
  until: string | null
}

/** 블루 아카이브 미래시의 일정 하나 (이벤트·모집·총력전 등) */
export interface FutureContent {
  id: string
  name: string
  type: string
  raidType: string | null
  runType: string
  startAt: string
  endAt: string | null
  /** 한국 서버 공지로 확정됐는지 (아니면 일본 서버 일정으로 본 예상) */
  confirmed: boolean
  spoiler: boolean
  tags: string[]
  recruitments: FutureRecruitment[]
}

/** 고난이도 콘텐츠 기수 하나 (스타레일: 공식 버전 업데이트 안내에서 읽은 것) */
export interface EndgameSeason {
  /** moc(혼돈의 기억), pf(허구 이야기), as(종말의 환영), aa(이상 중재, 버전마다) */
  mode: string
  title: string
  name: string
  startsAt: string
  /** 이상 중재는 다음 버전 날짜를 아직 모르면 null */
  endsAt: string | null
}

export interface EndgameSchedule {
  game: string
  seasons: EndgameSeason[]
  checkedAt: string | null
  stale: boolean
}

export interface FutureSchedule {
  contents: FutureContent[]
  checkedAt: string | null
  stale: boolean
}

export type StackKind = 'NORMAL' | 'SPECIAL'

/** 블루 아카이브 모집 스택 하나의 운 */
export interface RecruitmentStack {
  kind: StackKind
  label: string
  pickups: number
  current: number
  luck: LuckScore | null
  /** 100번째 모집의 50% 결과 (닿은 적이 없으면 null) */
  halfPity: FiftyFifty | null
}

export interface RecruitmentLuck {
  pickupRate: number
  halfPity: number
  hardPity: number
  stacks: RecruitmentStack[]
  overall: LuckScore | null
}

/** 실버 팰리스: 확정 획득 카운트를 따로 세는 배너 묶음 하나의 결과 */
export interface SilverPalaceStack {
  kind: string
  /** 게임 안 이름 ("기간 한정 공연") */
  label: string
  /** 이 카운트가 세는 것 ("한정 5성 캐릭터") */
  target: string
  weapon: boolean
  /** 최대 이 횟수 안에 확정 (공지) */
  hardPity: number
  /** 기본 확률 (공지, 0~1) */
  baseRate: number
  /** 종합 확률 (공지, 0~1) */
  officialRate: number
  /** 확률이 오르기 시작하는 순번 (공지) */
  rampStart: number
  pickups: number
  current: number
  luck: LuckScore | null
}

export interface SilverPalaceLuck {
  stacks: SilverPalaceStack[]
  overall: LuckScore | null
}

/** 길티기어 -Strive- 공식 랭크 (레이팅 1,000만 이상은 뱅퀴셔, 그 위 값이 DR) */
export interface GgstRank {
  /** 게임과 같은 영어 이름 (예: "Platinum 3", "Vanquisher II Virtus") */
  name: string
  family: 'unranked' | 'iron' | 'bronze' | 'silver' | 'gold' | 'platinum' | 'diamond' | 'vanquisher'
  points: number
  unit: 'RP' | 'DR'
}

export interface GgstSearchCharacter {
  code: string
  name: string
  rank: GgstRank
}

export interface GgstSearch {
  query: string
  players: { id: string; name: string; characters: GgstSearchCharacter[] }[]
}

export interface GgstMatchup {
  code: string
  name: string
  wins: number
  games: number
}

export interface GgstMatch {
  at: string | null
  win: boolean
  opponentId: string | null
  opponentName: string
  opponentPlatform: string | null
  opponentCode: string | null
  opponentCharacter: string
  opponentRank: GgstRank
  opponentLegend: boolean
}

export interface GgstCharacterStats {
  code: string
  name: string
  rank: GgstRank
  legend: boolean
  characterRank: number | null
  /** 레이팅 높은 몇 캐릭터만 받는다 (나머지는 null) */
  detail: { wins: number; games: number; matchups: GgstMatchup[]; recent: GgstMatch[] } | null
  detailFailed: boolean
}

export interface GgstProfile {
  id: string
  name: string
  platform: string | null
  status: string | null
  globalRank: number | null
  tags: string[]
  weeks: number
  wins: number
  games: number
  characters: GgstCharacterStats[]
  checkedAt: string
}

/** 림버스 컴퍼니 소식 (스팀 공지 제목·날짜와 공식 유튜브 영상 설명에서 모은 것) */
export type LimbusAnnouncementKind = 'walpurgis' | 'extraction' | 'update' | 'fix' | 'event' | 'video' | 'notice'

export interface LimbusAnnouncement {
  id: string
  title: string
  kind: LimbusAnnouncementKind
  publishedAt: string
  url: string
  image: string | null
}

export interface LimbusVideo {
  id: string
  title: string
  url: string
  publishedAt: string | null
  thumbnail: string
}

export type LimbusScheduleKind = 'walpurgis' | 'season' | 'identity' | 'ego' | 'extraction' | 'update' | 'event'

export interface LimbusSchedule {
  /** 한국 시간 날짜 (YYYY-MM-DD) */
  date: string
  /** 끝나는 때를 아는 경우 */
  until: string | null
  kind: LimbusScheduleKind
  title: string
  names: string[]
  url: string
}

export interface LimbusWalpurgis {
  number: number | null
  /** 한국 시간 시작일 (YYYY-MM-DD). 끝나는 날은 공지 이미지에만 있어서 모른다 */
  startDate: string | null
  title: string
  announcedAt: string | null
  url: string | null
  image: string | null
  pv: string | null
  names: string[]
}

/** 길티기어 새소식 종류 (서버가 제목으로 나눈다) */
export type GgstNewsKind = 'patch' | 'character' | 'event' | 'issue' | 'video' | 'column' | 'notice'

/** 길티기어 새소식 (아크 시스템 웍스 스팀 공지, 최신 먼저). summary는 본문 앞부분(영어) */
export interface GgstNews {
  announcements: {
    id: string
    title: string
    kind: GgstNewsKind
    publishedAt: string
    url: string | null
    summary: string | null
    image: string | null
  }[]
  checkedAt: string | null
  stale: boolean
}

/** 림버스 컴퍼니 게임 내 우편 보상 (스팀 공지 한국어판에서 읽은 것, 아직 받을 수 있는 것만) */
export interface LimbusReward {
  id: string
  /** 보상 이름 ("… 사과 보상", 없으면 null) */
  name: string | null
  /** "광기 ×1,300" */
  items: string
  target: string | null
  /** 받을 수 있게 되는 때 (없으면 null) */
  from: string | null
  /** 우편으로 받을 수 있는 마지막 때 */
  until: string
  notice: string
  url: string
}

export interface LimbusRewardList {
  rewards: LimbusReward[]
  checkedAt: string | null
  stale: boolean
}

/** 실버 팰리스 공식 유튜브 게시물의 보상 글 */
export interface SilverPalaceReward {
  id: string
  kind: 'mail' | 'event' | 'code' | 'giveaway'
  /** 글의 첫 줄 (영어 그대로) */
  title: string
  /** "리액터 결정 ×300" (개수가 글에 없으면 이름만) */
  items: string[]
  codes: string[]
  /** 올라온 때 (어림. 모르면 null) */
  postedAt: string | null
  from: string | null
  until: string | null
  url: string
}

export interface SilverPalaceRewardList {
  rewards: SilverPalaceReward[]
  checkedAt: string | null
  stale: boolean
}

export interface LimbusNews {
  announcements: LimbusAnnouncement[]
  videos: LimbusVideo[]
  schedule: LimbusSchedule[]
  walpurgis: LimbusWalpurgis | null
  checkedAt: string | null
  stale: boolean
}

/** 메이플스토리 진행 중 이벤트 */
export interface MapleEvent {
  id: number
  title: string
  url: string
  startsAt: string | null
  endsAt: string | null
}

/** 메이플스토리 공지 (점검·패치·업데이트) */
export interface MapleNotice {
  id: number
  title: string
  url: string
  postedAt: string
  kind: 'maintenance' | 'patch' | 'update'
  done: boolean
}

/** 썬데이 메이플. 혜택 줄은 공지에 글로 적힌 것만 있어서 비어 있을 때가 많다 */
export interface MapleSunday {
  id: number
  title: string
  special: boolean
  /** 그 일요일 (한국 날짜 YYYY-MM-DD) */
  date: string | null
  url: string
  benefits: string[]
  /** 공지 본문을 읽었는지. false면 혜택이 비어 있어도 "그림뿐"이라고 할 수 없다 (예전 서버는 이 값을 주지 않는다) */
  benefitsRead?: boolean
  topic: string | null
}

/** 메이플스토리 소식 (/api/maplestory/news). available이 false면 서버에 넥슨 API 키가 없는 것 */
export interface MapleNews {
  available: boolean
  sunday: MapleSunday | null
  events: MapleEvent[]
  maintenance: MapleNotice[]
  updates: MapleNotice[]
  checkedAt: string | null
  stale: boolean
}

/** 로스트아크 소식 (/api/lostark/news): 공식 홈페이지의 목록에서 */
export interface LostArkNews {
  /** 끝나는 때가 가까운 것 먼저, 모르는 것은 뒤 */
  events: LostArkEvent[]
  /** 상점 판매 */
  shop: LostArkEvent[]
  maintenance: LostArkMaintenance[]
  notices: LostArkNotice[]
  checkedAt: string | null
  stale: boolean
}

export interface LostArkEvent {
  id: string
  title: string
  url: string
  startsAt: string | null
  /** "별도 안내 시까지"이거나 적혀 있지 않으면 null */
  endsAt: string | null
  /** 기간과 따로 적힌 것 (보상 수령 기간, 쿠폰 확인 기간 등) */
  extra: { label: string; endsAt: string }[]
}

export interface LostArkNotice {
  id: string
  title: string
  url: string
  postedAt: string
}

/** 점검 시간은 공지 본문에서 읽은 것 (못 읽었으면 null) */
export interface LostArkMaintenance extends LostArkNotice {
  startsAt: string | null
  endsAt: string | null
}

/** 메이플스토리 스타포스 강화 기록 (/api/maplestory/starforce/history). 방문자의 넥슨 키로 그때 받은 것 */
export interface StarforceHistory {
  from: string
  to: string
  attempts: import('./starforceLuck').Attempt[]
  /** 하루의 시도가 너무 많아 다 받지 못했으면 true */
  truncated?: boolean
  /** 별 수를 읽지 못해 뺀 시도 수 */
  unread?: number
}

/** 한 게임의 새 소식 번호 (/api/news). 아직 받지 못했거나 꺼져 있으면 null (빈 목록과 다르다) */
export interface NewsGame {
  /** 리딤코드·쿠폰 */
  codes: string[] | null
  /** 끝나지 않은 특별방송 */
  broadcasts: string[] | null
  /** 받을 수 있는 림버스 우편 보상 */
  rewards: string[] | null
}

/** 게임별 새 소식 번호. 방문자가 이미 본 번호는 브라우저에만 적어 둔다 */
export interface NewsSummary {
  games: Partial<Record<SiteGame, NewsGame>>
}

/** 뽑기 계획에서 고를 수 있는 배너 (한정 캐릭터·무기) */
export interface PlanOption {
  key: string
  label: string
  weapon: boolean
  /** 목표로 고를 수 있는 최대 개수 */
  maxCopies: number
  /** 넣을 수 있는 지금 스택의 최댓값 (천장 - 1) */
  maxPity: number
  /** 확정이 아닐 때 최고 등급이 원하는 픽업일 확률 */
  wantedRate: number
  /** 한 번 놓치면 다음은 확정인지 (늘 픽업인 배너는 false) */
  guaranteeAfterMiss: boolean
}

/** 뽑기 계획 계산 결과 (/api/games/{game}/plan) */
export interface PullPlan {
  /** 기록을 불러오는 게임이거나 실버 팰리스 */
  game: GameSlug | 'silverpalace'
  banner: string
  label: string
  pity: number
  guaranteed: boolean
  copies: number
  pulls: number
  /** pulls번 안에 원하는 픽업을 copies개 얻을 확률 (0~1) */
  chance: number
  expectedPulls: number
  /** 아무리 운이 나빠도 이 횟수 안에는 얻는다 */
  worstPulls: number
  needed: { chance: number; pulls: number }[]
  /** 그래프용: 횟수별 누적 확률 */
  curve: { pulls: number; chance: number }[]
  hardPity: number
  softPityStart: number
  wantedRate: number
  guaranteeAfterMiss: boolean
  banners: PlanOption[]
}

/** 수입 한 줄 (/api/games/{game}/income의 항목) */
export interface IncomeItem {
  id: string
  /** routine(날마다·주마다), endgame(고난이도), event(버전 이벤트), story(스토리), explore(탐사·업적), gift(보상·선물), paid(돈을 쓰면), extra(고르면 더하는 것) */
  group: string
  label: string
  kind: 'daily' | 'weekly' | 'monthly' | 'once'
  /** 한 번에 받는 재화와 티켓 */
  jade: number
  tickets: number
  /** monthly(월정액), pass(패스), 아니면 null */
  paid: string | null
  /** fixed(게임 규칙·공지의 글), wiki(위키에 적힌 합계), estimate(어림) */
  basis: string
  /** 고르면 더하는 것 (기본은 빼고 센다) */
  optional: boolean
  startsAt: string | null
  endsAt: string | null
  note: string | null
  /** 얼마나 깨는지에 따라 달라지는 양 (고난이도. 없으면 빈 목록) */
  levels: { label: string; jade: number }[]
}

export interface IncomeVersion {
  version: string
  name: string
  startsAt: string
  endsAt: string
  /** 아직 공지가 없는 다음 버전 (항목이 모두 어림) */
  upcoming: boolean
  /** 끝나는 때를 6주로 어림했는지 */
  estimatedEnd: boolean
  /** 이벤트·스토리 재화를 따로 조사해 넣은 버전인지 (아니면 지난 버전 평균) */
  detailed: boolean
  /** 조사한 날 (YYYY-MM-DD) */
  asOf: string | null
  items: IncomeItem[]
}

/** 버전마다 모이는 뽑기 재화 (/api/games/{game}/income). 더하는 것은 화면이 한다 */
export interface IncomeReport {
  game: string
  currency: string
  ticket: string
  pullCost: number
  /** 날마다·주마다 받는 것이 새로 열리는 때: 서버 시간(UTC+offsetHours)의 hour시, 주는 weekday(1 = 월요일) */
  reset: { offsetHours: number; hour: number; weekday: number }
  versions: IncomeVersion[]
  checkedAt: string | null
  stale: boolean
}
