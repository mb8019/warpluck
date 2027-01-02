import type { Agenda } from './agenda'
import { isSiteGame, SITE_GAME_ORDER } from './games'
import type {
  AccountPlayer,
  AccountView,
  AnalysisReport,
  BroadcastList,
  CompareResult,
  EndgameSchedule,
  FutureSchedule,
  GgstNews,
  IncomeReport,
  GameInfo,
  GgstProfile,
  GgstSearch,
  GameSlug,
  GeneratedComment,
  JobView,
  LimbusNews,
  LostArkNews,
  MapleNews,
  LimbusRewardList,
  ListedPlayer,
  Me,
  Listing,
  LuckScore,
  LuckSummary,
  NewsSummary,
  PlayerView,
  PullPlan,
  RecruitmentLuck,
  RedeemCodes,
  SilverPalaceLuck,
  SilverPalaceRewardList,
  SiteGame,
  StackKind,
  StarforceHistory,
} from './types'

/** 서버(nginx 포함)가 받는 파일 크기 상한 */
const MAX_UPLOAD_BYTES = 10 * 1024 * 1024
const TOO_LARGE = '파일이 너무 커요. 10MB 이하로 올려 주세요.'

/**
 * 서버 오류는 ProblemDetail(detail에 사용자용 문장)로 온다. 다만 백엔드에 닿기 전에 nginx가 거절하거나(파일 크기)
 * 백엔드가 꺼져 있으면(502·504) HTML 오류 페이지가 와서 detail이 없으므로, 상태 코드로 문장을 정한다
 */
async function failureMessage(response: Response): Promise<string> {
  const problem = await response.json().catch(() => null)
  if (typeof problem?.detail === 'string') return problem.detail
  if (response.status === 413) return TOO_LARGE
  if (response.status === 429) return '요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.'
  if (response.status >= 502 && response.status <= 504) return '서버가 응답하지 않아요. 잠시 후 다시 시도해 주세요.'
  return `요청에 실패했어요 (${response.status})`
}

/** 응답이 약속한 모양이 아닐 때 (중간 장비가 다른 내용을 주거나, 응답이 잘린 경우) */
const BAD_RESPONSE = '서버 응답을 읽지 못했어요. 잠시 후 다시 시도해 주세요.'

/**
 * 응답 본문을 읽는다. 서버의 답은 모두 객체나 배열이다: JSON이 아니거나 다른 모양(null, 글자)이면 화면이 그리다 깨지지 않게
 * 여기서 오류로 바꾼다 (브라우저의 영어 오류 문장 대신 안내 문장을 보여 준다)
 */
async function readJson<T>(response: Response): Promise<T> {
  let data: unknown
  try {
    data = await response.json()
  } catch {
    throw new Error(BAD_RESPONSE)
  }
  if (data === null || typeof data !== 'object') throw new Error(BAD_RESPONSE)
  return data as T
}

/** 화면이 그리는 목록 칸이 정말 배열인지 본다. 빠져 있으면 화면이 깨지는 대신 그 화면의 오류 안내가 나온다 */
const withLists =
  <T>(...keys: (keyof T)[]) =>
  (data: T): T => {
    if (keys.some((key) => !Array.isArray(data[key]))) throw new Error(BAD_RESPONSE)
    return data
  }

/** 서버가 거절한 요청. 상태 코드를 같이 둔다 (401이면 로그인이 풀린 것) */
export class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.status = status
  }
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, init)
  } catch {
    throw new Error('서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.')
  }
  if (!response.ok) {
    throw new ApiError(await failureMessage(response), response.status)
  }
  return readJson<T>(response)
}

export const json = (body: unknown, method = 'POST'): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
})

export const fetchGames = () =>
  request<GameInfo[]>('/api/games').then((games) => {
    if (!Array.isArray(games)) throw new Error(BAD_RESPONSE)
    return games
  })

export const startAnalysis = (game: GameSlug, url: string, fullHistory: boolean) =>
  request<JobView>(`/api/games/${game}/analyze`, json({ url, fullHistory }))

/** UID로 저장한다. listing을 주면 운 비교 목록에 올릴지와 메모도 같이 정한다 */
export const saveJob = (id: string, listing?: Listing) =>
  request<JobView>(`/api/jobs/${encodeURIComponent(id)}/save`, listing ? json(listing) : { method: 'POST' })

/** 저장한 계정을 운 비교 목록에 올리거나 내리고 메모를 바꾼다 (기록 URL로 불러온 사람만 할 수 있다) */
export const setListing = (id: string, listing: Listing) =>
  request<JobView>(`/api/jobs/${encodeURIComponent(id)}/listing`, json(listing, 'PUT'))

const isText = (value: unknown): value is string => typeof value === 'string'
const isCount = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value)
const isOptional = <T>(value: unknown, check: (value: unknown) => value is T) => value === null || value === undefined || check(value)

/** 화면이 그리는 칸이 약속한 모양인지 본다. 아니면 그리다 깨지는 대신 그 화면의 오류 안내가 나온다 */
export const shaped =
  <T>(ok: (data: T) => boolean) =>
  (data: T): T => {
    let fine = false
    try {
      fine = ok(data)
    } catch {
      // 빠진 칸을 읽다 난 오류도 모양이 틀린 것이다
    }
    if (!fine) throw new Error(BAD_RESPONSE)
    return data
  }

const listedShape = (player: ListedPlayer) =>
  !!player && isText(player.key) && isText(player.uid) && isOptional(player.memo, isText) && isText(player.updatedAt) && isOptional(player.createdAt, isText)

/** 운 비교 목록 (UID는 가려져 있다) */
export const fetchListedPlayers = (game: GameSlug, signal?: AbortSignal) =>
  request<{ players: ListedPlayer[] }>(`/api/games/${game}/players`, { signal })
    .then(withLists('players'))
    .then(shaped((data) => data.players.every(listedShape)))

/** 목록에서 고른 계정(keys)의 운을 나란히 본다 */
export const comparePlayers = (game: GameSlug, keys: string[]) =>
  request<CompareResult>(`/api/games/${game}/compare`, json({ keys }))
    .then(withLists('players'))
    .then(
      shaped((data) =>
        data.players.every(
          (player) =>
            listedShape(player) &&
            isCount(player.recordCount) &&
            (player.overall == null ||
              (isCount(player.overall.topPercent) && isCount(player.overall.fiveStarCount) && isOptional(player.overall.averagePity, isCount))) &&
            (player.duels == null || (isCount(player.duels.played) && isCount(player.duels.won))) &&
            Array.isArray(player.pools) &&
            player.pools.every(
              (pool) => !!pool && isText(pool.banner) && isCount(pool.totalPulls) && isCount(pool.topCount) && isOptional(pool.topPercent, isCount),
            ),
        ),
      ),
    )

export const deleteSaved = (id: string) =>
  request<JobView>(`/api/jobs/${encodeURIComponent(id)}/saved`, { method: 'DELETE' })

/** 같이 불러와 저장한 게임 계정들을 잇는다 (작업 id가 있어야 해서 남의 UID는 엮을 수 없다) */
export const linkJobs = (ids: string[]) => request<JobView[]>('/api/jobs/link', json({ ids }))

export const unlinkJob = (id: string) => request<JobView>(`/api/jobs/${encodeURIComponent(id)}/link`, { method: 'DELETE' })

export const lookupUid = (game: GameSlug, uid: string) =>
  request<PlayerView>(`/api/games/${game}/players/${encodeURIComponent(uid.trim())}`)

export function importFile(game: GameSlug, file: File, fullHistory: boolean) {
  // 올리기 전에 막는다: 큰 파일을 다 보낸 뒤에야 거절당하지 않게
  if (file.size > MAX_UPLOAD_BYTES) return Promise.reject(new Error(TOO_LARGE))
  const form = new FormData()
  form.append('file', file)
  return request<AnalysisReport>(`/api/games/${game}/import?fullHistory=${fullHistory}`, { method: 'POST', body: form })
}

export const fetchDemo = (game: GameSlug) =>
  request<AnalysisReport>(`/api/games/${game}/demo?seed=${Math.floor(Math.random() * 1e9)}`)

export const fetchComment = (summary: LuckSummary) => request<GeneratedComment>('/api/comment', json(summary))

export const fetchCodes = (game: SiteGame) =>
  request<RedeemCodes>(
    game === 'bluearchive' || game === 'eternalreturn' || game === 'silverpalace' || game === 'trickcal' ? `/api/${game}/codes` : `/api/games/${game}/codes`,
  ).then(withLists('codes'))

export const fetchFutures = () => request<FutureSchedule>('/api/bluearchive/futures').then(withLists('contents'))

/** 스타레일 고난이도 콘텐츠 일정 (서버가 6시간마다 공식 버전 업데이트 안내에서 읽어 둔 것) */
export const fetchEndgame = (game: string) =>
  request<EndgameSchedule>(`/api/games/${encodeURIComponent(game)}/endgame`).then(withLists('seasons'))

const INCOME_KINDS = new Set(['daily', 'weekly', 'monthly', 'once'])
const isAmount = (value: unknown): value is number => isCount(value) && value >= 0 && value <= 1_000_000
const isTime = (value: unknown): value is string => isText(value) && Number.isFinite(Date.parse(value))
const whole = (value: unknown, low: number, high: number) => Number.isInteger(value) && (value as number) >= low && (value as number) <= high

/**
 * 버전마다 모이는 뽑기 재화의 항목 (스타레일). 화면이 이 숫자로 바로 셈을 하니 줄 하나하나의 모양까지 본다
 * (틀린 숫자가 섞이면 합계에 NaN이 나온다)
 */
export const fetchIncome = (game: string, signal?: AbortSignal) =>
  request<IncomeReport>(`/api/games/${encodeURIComponent(game)}/income`, { signal })
    .then(withLists('versions'))
    .then(
      shaped(
        (report) =>
          isText(report.currency) &&
          isText(report.ticket) &&
          whole(report.pullCost, 1, 100_000) &&
          whole(report.reset.offsetHours, -12, 14) &&
          whole(report.reset.hour, 0, 23) &&
          whole(report.reset.weekday, 1, 7) &&
          isOptional(report.checkedAt, isText) &&
          report.versions.every(
            (version) =>
              !!version &&
              isText(version.version) &&
              isOptional(version.name, isText) &&
              isTime(version.startsAt) &&
              isTime(version.endsAt) &&
              isOptional(version.asOf, isText) &&
              Array.isArray(version.items) &&
              version.items.every(
                (item) =>
                  !!item &&
                  isText(item.id) &&
                  isText(item.group) &&
                  isText(item.label) &&
                  INCOME_KINDS.has(item.kind) &&
                  isAmount(item.jade) &&
                  isAmount(item.tickets) &&
                  isOptional(item.paid, isText) &&
                  isOptional(item.basis, isText) &&
                  isOptional(item.startsAt, isTime) &&
                  isOptional(item.endsAt, isTime) &&
                  isOptional(item.note, isText) &&
                  Array.isArray(item.levels) &&
                  item.levels.every((level) => !!level && isText(level.label) && isAmount(level.jade)),
              ),
          ),
      ),
    )

/** 게임별 특별방송 (서버가 30분마다 공식 공지에서 받아 둔 것) */
export const fetchBroadcasts = (game: SiteGame, signal?: AbortSignal) =>
  request<BroadcastList>(`/api/broadcasts/${encodeURIComponent(game)}`, { signal }).then(withLists('broadcasts'))

/** 길티기어 새소식 (서버가 30분마다 스팀 공식 공지를 받아 둔 것) */
export const fetchGgstNews = (signal?: AbortSignal) => request<GgstNews>('/api/ggst/news', { signal }).then(withLists('announcements'))

/** 림버스 컴퍼니 소식 (서버가 30분마다 받아 둔 것) */
export const fetchLimbusNews = (signal?: AbortSignal) =>
  request<LimbusNews>('/api/limbus/news', { signal }).then(withLists('announcements', 'videos', 'schedule'))

/** 로스트아크 소식 (서버가 공식 홈페이지에서 30분마다 받아 둔 것) */
export const fetchLostArkNews = (signal?: AbortSignal) =>
  request<LostArkNews>('/api/lostark/news', { signal })
    .then(withLists('events', 'shop', 'maintenance', 'notices'))
    .then(
      shaped(
        (news) =>
          isOptional(news.checkedAt, isText) &&
          [...news.events, ...news.shop, ...news.maintenance, ...news.notices].every((row) => !!row && isText(row.id) && isText(row.title) && isText(row.url)) &&
          [...news.events, ...news.shop].every((event) => Array.isArray(event.extra) && event.extra.every((extra) => !!extra && isText(extra.label))),
      ),
    )

/** 메이플스토리 소식 (서버가 넥슨 Open API에서 30분마다 받아 둔 것). 줄 하나하나의 모양까지 본다: 화면이 날짜와 제목을 바로 쓴다 */
export const fetchMapleNews = (signal?: AbortSignal) =>
  request<MapleNews>('/api/maplestory/news', { signal })
    .then(withLists('events', 'maintenance', 'updates'))
    .then(
      shaped(
        (news) =>
          typeof news.available === 'boolean' &&
          isOptional(news.checkedAt, isText) &&
          news.events.every((event) => !!event && typeof event.id === 'number' && isText(event.title) && isText(event.url) && isOptional(event.endsAt, isText)) &&
          [...news.maintenance, ...news.updates].every(
            (notice) => !!notice && typeof notice.id === 'number' && isText(notice.title) && isText(notice.url) && isText(notice.postedAt) && isText(notice.kind),
          ) &&
          (news.sunday === null ||
            news.sunday === undefined ||
            (isText(news.sunday.url) &&
              isOptional(news.sunday.date, isText) &&
              isOptional(news.sunday.topic, isText) &&
              Array.isArray(news.sunday.benefits) &&
              news.sunday.benefits.every(isText))),
      ),
    )

const TRI = new Set(['yes', 'no', 'unknown'])
const RESULTS = new Set(['success', 'keep', 'drop', 'destroy'])

/**
 * 메이플스토리 스타포스 강화 기록: 방문자의 넥슨 키로 from~to(한국 날짜, 한 번에 16일까지)를 받는다.
 * 키는 이 요청의 본문으로만 보낸다 (주소에 넣지 않고, 브라우저에 저장하지 않는다)
 */
export const fetchStarforceHistory = (key: string, from: string, to: string, signal?: AbortSignal) =>
  request<StarforceHistory>('/api/maplestory/starforce/history', { ...json({ key, from, to }), signal })
    .then(withLists('attempts'))
    .then(
      shaped((history) =>
        history.attempts.every(
          (attempt) =>
            !!attempt &&
            isText(attempt.at) &&
            Number.isInteger(attempt.before) &&
            Number.isInteger(attempt.after) &&
            RESULTS.has(attempt.result) &&
            TRI.has(attempt.starCatch) &&
            TRI.has(attempt.guard) &&
            TRI.has(attempt.sure) &&
            isOptional(attempt.cut, isCount) &&
            isOptional(attempt.skip, isText) &&
            isText(attempt.item),
        ),
      ),
    )

/** 림버스 컴퍼니 게임 내 우편 보상 (서버가 30분마다 스팀 공지에서 읽어 둔 것) */
export const fetchLimbusRewards = (signal?: AbortSignal) =>
  request<LimbusRewardList>('/api/limbus/rewards', { signal }).then(withLists('rewards'))

/** 실버 팰리스 보상 소식. 보상과 코드가 목록이 아닌 줄은 뺀다 (서버가 이상한 값을 줘도 화면이 멈추지 않게) */
export const fetchSilverPalaceRewards = (signal?: AbortSignal) =>
  request<SilverPalaceRewardList>('/api/silverpalace/rewards', { signal })
    .then(withLists('rewards'))
    .then((list) => ({
      ...list,
      rewards: list.rewards.filter((r) => r && typeof r.id === 'string' && typeof r.title === 'string' && Array.isArray(r.items) && Array.isArray(r.codes)),
    }))

/** 게임별 새 소식 번호 (리딤코드·쿠폰, 다가오는 특별방송, 림버스 우편 보상) */
export const fetchNews = (signal?: AbortSignal) =>
  request<NewsSummary>('/api/news', { signal }).then((news) => {
    if (!news.games || typeof news.games !== 'object') throw new Error(BAD_RESPONSE)
    return news
  })

/** 오늘 한눈에: 여러 게임의 다가오는 마감·시작 (서버가 받아 둔 목록에서 고른 것) */
export const fetchAgenda = (signal?: AbortSignal) =>
  // 아는 게임을 알려 준다: 서버는 그 게임의 일정만 준다 (나중에 게임이 더해져도 예전에 받아 둔 화면이 모르는 게임을 받지 않는다)
  request<Agenda>(`/api/agenda?games=${SITE_GAME_ORDER.join(',')}`, { signal })
    .then(withLists('items'))
    .then((agenda) => ({ ...agenda, items: agenda.items.filter((item) => item && isSiteGame(String(item.game))) }))

/** 뽑기 계획: 지금 스택에서 pulls번 더 뽑으면 원하는 픽업을 얻을 확률. 값을 비우면 그 게임의 첫 배너 기본값으로 계산한다 */
export const fetchPlan = (
  game: string,
  params: { banner?: string; pity?: number; guaranteed?: boolean; copies?: number; pulls?: number },
  signal?: AbortSignal,
) => {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined) query.set(key, String(value))
  }
  const text = query.toString()
  // 실버 팰리스는 기록을 불러오는 게임 목록에 없어서 주소가 따로 있다 (응답 모양은 같다)
  const path = game === 'silverpalace' ? '/api/silverpalace/plan' : `/api/games/${encodeURIComponent(game)}/plan`
  return request<PullPlan>(`${path}${text ? `?${text}` : ''}`, { signal })
    .then(withLists('needed', 'curve', 'banners'))
    .then(
      shaped(
        (plan) =>
          isText(plan.banner) &&
          isCount(plan.chance) &&
          isCount(plan.expectedPulls) &&
          isCount(plan.worstPulls) &&
          plan.worstPulls > 0 &&
          isCount(plan.pulls) &&
          plan.needed.every((row) => row !== null && typeof row === 'object' && isCount(row.chance) && isCount(row.pulls)) &&
          plan.curve.every((point) => point !== null && typeof point === 'object' && isCount(point.pulls) && isCount(point.chance)) &&
          plan.banners.every((option) => option !== null && typeof option === 'object' && isText(option.key) && isText(option.label) && isCount(option.maxPity) && isCount(option.maxCopies)) &&
          plan.banners.some((option) => option.key === plan.banner),
      ),
    )
}

/** 길티기어 닉네임 검색 (puddle.farm 자료) */
export const searchGgst = (name: string, signal?: AbortSignal) =>
  request<GgstSearch>(`/api/ggst/search?name=${encodeURIComponent(name)}`, { signal }).then(withLists('players'))

/** 길티기어 플레이어 전적 */
export const fetchGgstPlayer = (id: string, signal?: AbortSignal) =>
  request<GgstProfile>(`/api/ggst/players/${encodeURIComponent(id)}`, { signal }).then(withLists('tags', 'characters'))

/** 블루 아카이브 모집 스택 기록의 운. 학생 이름은 보내지 않는다 */
export const calculateRecruitmentLuck = (stacks: { kind: StackKind; pickups: number[]; current: number }[], signal?: AbortSignal) =>
  request<RecruitmentLuck>('/api/bluearchive/luck', { ...json({ stacks }), signal })

const isLuckScore = (value: unknown): value is LuckScore => {
  if (value === null || typeof value !== 'object') return false
  const luck = value as LuckScore
  return isCount(luck.fiveStarCount) && isCount(luck.pulls) && isOptional(luck.averagePity, isCount) && isCount(luck.expectedAveragePity) && isCount(luck.topPercent)
}

/** 실버 팰리스 개막 기록의 운. 캐릭터·동기 이름은 보내지 않는다 */
export const calculateSilverPalaceLuck = (stacks: { kind: string; pickups: number[]; current: number }[], signal?: AbortSignal) =>
  request<SilverPalaceLuck>('/api/silverpalace/luck', { ...json({ stacks }), signal })
    .then(withLists('stacks'))
    .then(
      shaped(
        (luck) =>
          isOptional(luck.overall, isLuckScore) &&
          luck.stacks.every(
            (stack) =>
              stack !== null &&
              typeof stack === 'object' &&
              isText(stack.kind) &&
              isText(stack.label) &&
              isText(stack.target) &&
              isCount(stack.hardPity) &&
              stack.hardPity > 0 &&
              isCount(stack.baseRate) &&
              isCount(stack.officialRate) &&
              isCount(stack.rampStart) &&
              isCount(stack.pickups) &&
              isCount(stack.current) &&
              isOptional(stack.luck, isLuckScore),
          ),
      ),
    )

/** 서버가 잠깐 응답하지 못한 경우 (연결 끊김, 5xx) */
class TransientError extends Error {}

/**
 * 작업이 끝날 때까지 진행 상황을 받아 온다. 기록이 많으면 수십 초 걸리므로, 한두 번 연결이 끊겨도 작업을 버리지 않고
 * 잠깐 쉬었다가 다시 묻는다. keepGoing이 false가 되면 (다른 게임으로 바꿨을 때 등) 묻기를 그만둔다.
 */
export async function waitForJob(
  id: string,
  onProgress: (job: JobView) => void,
  keepGoing: () => boolean = () => true,
  intervalMs = 700,
): Promise<JobView> {
  let failures = 0
  for (;;) {
    let job: JobView
    try {
      job = await pollJob(id)
      failures = 0
    } catch (e) {
      if (!(e instanceof TransientError) || ++failures > 4) throw e
      await new Promise((resolve) => setTimeout(resolve, intervalMs * 2 ** failures))
      if (!keepGoing()) throw new Error('취소됐어요.')
      continue
    }
    onProgress(job)
    if (job.status !== 'RUNNING' || !keepGoing()) return job
    await new Promise((resolve) => setTimeout(resolve, intervalMs))
  }
}

async function pollJob(id: string): Promise<JobView> {
  let response: Response
  try {
    response = await fetch(`/api/jobs/${encodeURIComponent(id)}`)
  } catch {
    throw new TransientError('서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.')
  }
  if (!response.ok) {
    const message = await failureMessage(response)
    throw response.status >= 500 ? new TransientError(message) : new Error(message)
  }
  return readJson<JobView>(response)
}

// ---- 디스코드로 로그인한 계정

const isUsedMap = (value: unknown): value is Record<string, string[]> =>
  !!value && typeof value === 'object' && !Array.isArray(value) && Object.values(value).every((codes) => Array.isArray(codes) && codes.every(isText))

const isAccountPlayer = (player: AccountPlayer) =>
  !!player && isText(player.game) && isText(player.uid) && isOptional(player.memo, isText) && isText(player.updatedAt) && isCount(player.records)

const isMe = (me: Me) => typeof me.enabled === 'boolean' && (me.user === null || (!!me.user && isText(me.user.name)))

/**
 * 로그인이 켜져 있는지와 로그인한 사람. 로그인 쿠키는 스크립트가 읽지 못해서(HttpOnly) 서버에 물어야 안다.
 * 서버가 이 주소를 모르면(새 화면 + 예전 서버) 꺼진 것으로 본다
 */
export const fetchMe = () => request<Me>('/api/auth/me', { cache: 'no-store' }).then(shaped<Me>(isMe))

/** 이 브라우저만 로그아웃한다 */
export const logout = () => request<Me>('/api/auth/logout', { method: 'POST' }).then(shaped<Me>(isMe))

const accountShape = shaped<AccountView>((account) => isText(account.name) && isUsedMap(account.codes) && Array.isArray(account.players) && account.players.every(isAccountPlayer))
const codesShape = shaped<{ codes: Record<string, string[]> }>((body) => isUsedMap(body.codes))

export const fetchAccount = () => request<AccountView>('/api/account', { cache: 'no-store' }).then(accountShape)

/** 코드 하나의 사용완료 표시를 계정에 켜거나 끈다 */
export const setAccountUsed = (game: string, code: string, used: boolean) =>
  request<{ codes: Record<string, string[]> }>('/api/account/codes', json({ game, code, used }, 'PUT')).then(codesShape)

/** 이 브라우저에 있던 표시를 계정의 표시에 더한다 */
export const mergeAccountUsed = (codes: Record<string, string[]>) =>
  request<{ codes: Record<string, string[]> }>('/api/account/codes/merge', json({ codes })).then(codesShape)

export interface AccountSettings {
  /** 이 계정을 가리키는 표시 */
  owner: string
  /** 이름 → 계정에 둔 값과 그 번호 */
  settings: Record<string, { rev: number; body: string }>
}

const isRev = (value: unknown) => whole(value, 1, Number.MAX_SAFE_INTEGER)

/** 계정에 둔 화면 자료 전부 (일퀘 체크, 버전 재화에서 고른 것 등). 서버가 이 주소를 모르면(예전 서버) 404 */
export const fetchAccountSettings = () =>
  request<AccountSettings>('/api/account/settings', { cache: 'no-store' }).then(
    shaped<AccountSettings>(
      (data) =>
        isText(data.owner) &&
        data.owner.length > 0 &&
        !!data.settings &&
        typeof data.settings === 'object' &&
        !Array.isArray(data.settings) &&
        Object.values(data.settings).every((entry) => !!entry && isRev(entry.rev) && isText(entry.body)),
    ),
  )

export interface AccountSettingSaved {
  /** 저장했는지. false면 다른 기기가 먼저 고쳤다 */
  saved: boolean
  /** 지금 계정의 번호 */
  rev: number
  /** 저장하지 않았을 때, 지금 계정에 있는 값 */
  body?: string | null
}

/** 화면 자료 하나를 계정에 저장한다. rev는 이 브라우저가 마지막으로 본 번호 (처음이면 0) */
export const saveAccountSetting = (name: string, rev: number, body: string) =>
  request<AccountSettingSaved>('/api/account/settings', json({ name, rev, body }, 'PUT')).then(
    shaped<AccountSettingSaved>((data) => typeof data.saved === 'boolean' && isRev(data.rev) && isOptional(data.body, isText)),
  )

/** 넣어 둔 UID를 계정에서 뺀다 (UID로 저장한 기록은 남는다) */
export const removeAccountPlayer = (game: string, uid: string) =>
  request<AccountView>(`/api/account/players/${encodeURIComponent(game)}/${encodeURIComponent(uid)}`, { method: 'DELETE' }).then(accountShape)

/** 계정을 지운다 (사용완료 표시·넣어 둔 UID 목록·모든 기기의 로그인) */
export const deleteAccount = () => request<Me>('/api/account', { method: 'DELETE' }).then(shaped<Me>(isMe))

/** 저장돼 있는 결과의 UID를 내 계정에 넣거나 뺀다 */
export const claimJob = (id: string) => request<JobView>(`/api/jobs/${encodeURIComponent(id)}/mine`, { method: 'POST' })
export const unclaimJob = (id: string) => request<JobView>(`/api/jobs/${encodeURIComponent(id)}/mine`, { method: 'DELETE' })
