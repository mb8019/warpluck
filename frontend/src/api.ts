import type { Agenda } from './agenda'
import type {
  AnalysisReport,
  BroadcastList,
  EndgameSchedule,
  FutureSchedule,
  GgstNews,
  GameInfo,
  GgstProfile,
  GgstSearch,
  GameSlug,
  GeneratedComment,
  JobView,
  LimbusNews,
  LimbusRewardList,
  LuckSummary,
  NewsSummary,
  PlayerView,
  PullPlan,
  RecruitmentLuck,
  RedeemCodes,
  SiteGame,
  StackKind,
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

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, init)
  } catch {
    throw new Error('서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.')
  }
  if (!response.ok) {
    throw new Error(await failureMessage(response))
  }
  return response.json() as Promise<T>
}

const json = (body: unknown, method = 'POST'): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
})

export const fetchGames = () => request<GameInfo[]>('/api/games')

export const startAnalysis = (game: GameSlug, url: string, fullHistory: boolean) =>
  request<JobView>(`/api/games/${game}/analyze`, json({ url, fullHistory }))

export const saveJob = (id: string) => request<JobView>(`/api/jobs/${encodeURIComponent(id)}/save`, { method: 'POST' })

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
    game === 'bluearchive' ? '/api/bluearchive/codes' : game === 'eternalreturn' ? '/api/eternalreturn/codes' : `/api/games/${game}/codes`,
  )

export const fetchFutures = () => request<FutureSchedule>('/api/bluearchive/futures')

/** 스타레일 고난이도 콘텐츠 일정 (서버가 6시간마다 공식 버전 업데이트 안내에서 읽어 둔 것) */
export const fetchEndgame = (game: string) => request<EndgameSchedule>(`/api/games/${encodeURIComponent(game)}/endgame`)

/** 게임별 특별방송 (서버가 30분마다 공식 공지에서 받아 둔 것) */
export const fetchBroadcasts = (game: SiteGame, signal?: AbortSignal) =>
  request<BroadcastList>(`/api/broadcasts/${encodeURIComponent(game)}`, { signal })

/** 길티기어 새소식 (서버가 30분마다 스팀 공식 공지를 받아 둔 것) */
export const fetchGgstNews = (signal?: AbortSignal) => request<GgstNews>('/api/ggst/news', { signal })

/** 림버스 컴퍼니 소식 (서버가 30분마다 받아 둔 것) */
export const fetchLimbusNews = (signal?: AbortSignal) => request<LimbusNews>('/api/limbus/news', { signal })

/** 림버스 컴퍼니 게임 내 우편 보상 (서버가 30분마다 스팀 공지에서 읽어 둔 것) */
export const fetchLimbusRewards = (signal?: AbortSignal) => request<LimbusRewardList>('/api/limbus/rewards', { signal })

/** 게임별 새 소식 번호 (리딤코드·쿠폰, 다가오는 특별방송, 림버스 우편 보상) */
export const fetchNews = (signal?: AbortSignal) => request<NewsSummary>('/api/news', { signal })

/** 오늘 한눈에: 여러 게임의 다가오는 마감·시작 (서버가 받아 둔 목록에서 고른 것) */
export const fetchAgenda = (signal?: AbortSignal) => request<Agenda>('/api/agenda', { signal })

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
  return request<PullPlan>(`/api/games/${encodeURIComponent(game)}/plan${text ? `?${text}` : ''}`, { signal })
}

/** 길티기어 닉네임 검색 (puddle.farm 자료) */
export const searchGgst = (name: string, signal?: AbortSignal) =>
  request<GgstSearch>(`/api/ggst/search?name=${encodeURIComponent(name)}`, { signal })

/** 길티기어 플레이어 전적 */
export const fetchGgstPlayer = (id: string, signal?: AbortSignal) =>
  request<GgstProfile>(`/api/ggst/players/${encodeURIComponent(id)}`, { signal })

/** 블루 아카이브 모집 스택 기록의 운. 학생 이름은 보내지 않는다 */
export const calculateRecruitmentLuck = (stacks: { kind: StackKind; pickups: number[]; current: number }[], signal?: AbortSignal) =>
  request<RecruitmentLuck>('/api/bluearchive/luck', { ...json({ stacks }), signal })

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
  return response.json() as Promise<JobView>
}
