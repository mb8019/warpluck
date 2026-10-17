import { useState } from 'react'
import { analyzeDemo, analyzeFile, analyzeUrl, fetchComment } from './api'
import { AiComment } from './components/AiComment'
import { InputPanel } from './components/InputPanel'
import { OverallCard } from './components/OverallCard'
import { PoolCard } from './components/PoolCard'
import type { AnalysisReport, GeneratedComment } from './types'

export default function App() {
  const [report, setReport] = useState<AnalysisReport | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [comment, setComment] = useState<GeneratedComment | null>(null)
  const [commentLoading, setCommentLoading] = useState(false)
  const [commentError, setCommentError] = useState<string | null>(null)

  // 통계는 바로 보여주고, AI 코멘트는 뒤이어 따로 받는다
  const run = async (load: () => Promise<AnalysisReport>) => {
    setLoading(true)
    setError(null)
    setComment(null)
    setCommentError(null)
    try {
      const result = await load()
      setReport(result)
      setLoading(false)
      setCommentLoading(true)
      try {
        setComment(await fetchComment(result.summary))
      } catch (e) {
        setCommentError((e as Error).message)
      } finally {
        setCommentLoading(false)
      }
    } catch (e) {
      setError((e as Error).message)
      setLoading(false)
    }
  }

  const pools = report?.pools.filter((pool) => pool.totalPulls > 0) ?? []

  return (
    <div className="page">
      <header className="hero">
        <p className="eyebrow">붕괴: 스타레일 워프 운 분석기</p>
        <h1>워프럭</h1>
        <p className="muted">
          내 워프 기록으로 5성 운이 전체 유저 중 상위 몇 %인지 확률 모델로 정확히 계산하고, AI가 결과를 해설해 줘요.
        </p>
      </header>

      <InputPanel
        loading={loading}
        onUrl={(url, fullHistory) => run(() => analyzeUrl(url, fullHistory))}
        onFile={(file, fullHistory) => run(() => analyzeFile(file, fullHistory))}
        onDemo={() => run(analyzeDemo)}
      />

      {error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}

      {report && (
        <main className="results">
          <OverallCard report={report} />
          <AiComment comment={comment} loading={commentLoading} error={commentError} />
          <div className="pool-grid">
            {pools.map((pool) => (
              <PoolCard key={pool.pool} report={pool} />
            ))}
          </div>
        </main>
      )}

      <footer className="footer">
        <p>
          상위 %는 나와 같은 횟수를 뽑은 유저 중 5성을 더 많이, 또는 같은 개수를 더 빨리 얻은 사람의 비율이에요. 종합은
          배너별 결과를 뽑은 횟수만큼 가중해 합쳤어요. 기본 확률·천장은 게임 공지, 소프트 천장 구간은 커뮤니티 추정치를 썼어요.
        </p>
        <p>비공식 팬 사이트이며 HoYoverse와 관련이 없어요. 워프 기록 URL은 저장하지 않아요.</p>
      </footer>
    </div>
  )
}
