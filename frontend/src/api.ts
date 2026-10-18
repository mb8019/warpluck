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

export const fetchJob = (id: string) => request<JobView>(`/api/jobs/${encodeURIComponent(id)}`)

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

/** 작업이 끝날 때까지 진행 상황을 받아 온다 */
export async function waitForJob(id: string, onProgress: (job: JobView) => void, intervalMs = 700): Promise<JobView> {
  for (;;) {
    const job = await fetchJob(id)
    onProgress(job)
    if (job.status !== 'RUNNING') return job
    await new Promise((resolve) => setTimeout(resolve, intervalMs))
  }
}
