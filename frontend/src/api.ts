import type { AnalysisReport, GeneratedComment, LuckSummary } from './types'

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

const json = (body: unknown): RequestInit => ({
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
})

export const analyzeUrl = (url: string, fullHistory: boolean) =>
  request<AnalysisReport>('/api/analyze', json({ url, fullHistory }))

export function analyzeFile(file: File, fullHistory: boolean) {
  const form = new FormData()
  form.append('file', file)
  return request<AnalysisReport>(`/api/analyze/import?fullHistory=${fullHistory}`, { method: 'POST', body: form })
}

export const analyzeDemo = () => request<AnalysisReport>(`/api/demo?seed=${Math.floor(Math.random() * 1e9)}`)

export const fetchComment = (summary: LuckSummary) => request<GeneratedComment>('/api/comment', json(summary))
