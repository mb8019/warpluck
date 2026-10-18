import { grade, percent, plainLuck } from '../format'
import type { AnalysisReport, GameInfo } from '../types'

interface Props {
  game: GameInfo
  report: AnalysisReport
}

/** 결과의 첫 화면: 큰 숫자 하나와 그것을 풀어 쓴 문장 */
export function SummaryCard({ game, report }: Props) {
  const overall = report.overall
  if (!overall) {
    return (
      <section className="card summary">
        <p className="eyebrow">{game.label} 종합 운</p>
        <p className="summary-empty">
          아직 운을 계산할 기록이 없어요. {game.topRarityLabel} 기록이 쌓이면 다시 분석해 보세요.
        </p>
      </section>
    )
  }
  const { label, tone } = grade(overall.topPercent)
  const diff = overall.averagePity === null ? null : overall.expectedAveragePity - overall.averagePity

  return (
    <section className="card summary" aria-labelledby="summary-title">
      <div className="summary-head">
        <p className="eyebrow">
          {game.label} 종합 운{report.uid ? ` · UID ${report.uid}` : ''}
        </p>
        <span className={`badge ${tone}`}>{label}</span>
      </div>
      <p id="summary-title" className={`summary-percent ${tone}`}>
        {percent(overall.topPercent)}
      </p>
      <p className="summary-sentence">{plainLuck(overall.topPercent)}</p>

      <div className="scale" aria-hidden="true">
        <div className="scale-track">
          <span className={`scale-marker ${tone}`} style={{ left: `${Math.min(98, Math.max(2, overall.topPercent))}%` }} />
        </div>
        <div className="scale-labels">
          <span>운 좋음</span>
          <span>평균</span>
          <span>운 나쁨</span>
        </div>
      </div>

      <dl className="summary-stats">
        <div>
          <dt>분석한 기록</dt>
          <dd>{report.recordCount.toLocaleString()}개</dd>
        </div>
        <div>
          <dt>{game.topRarityLabel}</dt>
          <dd>{overall.fiveStarCount}개</dd>
        </div>
        <div>
          <dt>평균 {game.topRarityLabel} 간격</dt>
          <dd>
            {overall.averagePity === null ? '–' : `${overall.averagePity}회`}
            <span className="muted"> / 기대 {overall.expectedAveragePity}회</span>
          </dd>
        </div>
        {diff !== null && (
          <div>
            <dt>기대보다</dt>
            <dd className={diff >= 0 ? 'good' : 'bad'}>
              {Math.abs(diff).toFixed(1)}회 {diff >= 0 ? '빨리' : '늦게'}
            </dd>
          </div>
        )}
      </dl>
    </section>
  )
}
