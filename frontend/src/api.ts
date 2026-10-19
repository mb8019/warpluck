import type { AnalysisReport, GameInfo, GameSlug, GeneratedComment, JobView, LuckSummary, PlayerView } from './types'

/** 서버 오류는 ProblemDetail(detail에 사용자용 문장)로 온다 */
async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, init)
  } catch {
    throw new Error('서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.')
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new Error(problem?.detail ?? `요청에 실패했어요 (${response.status})`)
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

export const lookupUid = (game: GameSlug, uid: string) =>
  request<PlayerView>(`/api/games/${game}/players/${encodeURIComponent(uid.trim())}`)

export function importFile(game: GameSlug, file: File, fullHistory: boolean) {
  const form = new FormData()
  form.append('file', file)
  return request<AnalysisReport>(`/api/games/${game}/import?fullHistory=${fullHistory}`, { method: 'POST', body: form })
}

export const fetchDemo = (game: GameSlug) =>
  request<AnalysisReport>(`/api/games/${game}/demo?seed=${Math.floor(Math.random() * 1e9)}`)

export const fetchComment = (summary: LuckSummary) => request<GeneratedComment>('/api/comment', json(summary))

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
    const problem = await response.json().catch(() => null)
    const message = problem?.detail ?? `요청에 실패했어요 (${response.status})`
    throw response.status >= 500 ? new TransientError(message) : new Error(message)
  }
  return response.json() as Promise<JobView>
}
