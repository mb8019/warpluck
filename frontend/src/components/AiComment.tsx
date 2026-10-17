import type { GeneratedComment } from '../types'

interface Props {
  comment: GeneratedComment | null
  loading: boolean
  error: string | null
}

const SOURCE_LABEL: Record<GeneratedComment['source'], string> = {
  claude: 'Claude 해설',
  template: '기본 해설',
  fallback: '기본 해설 (AI 일시 오류)',
}

export function AiComment({ comment, loading, error }: Props) {
  return (
    <section className="card ai-comment" aria-live="polite">
      <div className="overall-head">
        <span className="eyebrow">AI 코멘트</span>
        {comment && <span className="badge subtle">{SOURCE_LABEL[comment.source]}</span>}
      </div>
      {loading && <p className="muted typing">해설을 쓰는 중…</p>}
      {error && <p className="error">{error}</p>}
      {comment && !loading && <p className="comment-text">{comment.text}</p>}
    </section>
  )
}
