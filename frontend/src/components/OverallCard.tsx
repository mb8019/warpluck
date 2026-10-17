import type { AnalysisReport } from '../types'
import { grade, percent } from '../format'

export function OverallCard({ report }: { report: AnalysisReport }) {
  const overall = report.overall
  if (!overall) {
    return (
      <section className="card overall">
        <p className="muted">아직 운을 계산할 5성 기록이 없어요. 첫 5성이 나오면 다시 분석해 보세요.</p>
      </section>
    )
  }
  const { label, tone } = grade(overall.topPercent)
  // 막대는 "운이 좋을수록 길게": 상위 5%면 95% 길이
  const fill = Math.max(2, 100 - overall.topPercent)

  return (
    <section className="card overall">
      <div className="overall-head">
        <span className="eyebrow">종합 5성 운{report.uid ? ` · UID ${report.uid}` : ''}</span>
        <span className={`badge ${tone}`}>{label}</span>
      </div>
      <p className="overall-percent">{percent(overall.topPercent)}</p>
      <div className="meter" aria-hidden="true">
        <div className={`meter-fill ${tone}`} style={{ width: `${fill}%` }} />
      </div>
      <p className="muted">
        {overall.averagePity === null ? (
          <>아직 5성 없이 {overall.pulls}회째예요.</>
        ) : (
          <>
            5성 {overall.fiveStarCount}개를 평균 <b>{overall.averagePity}회</b>마다 얻었어요.
          </>
        )}{' '}
        확률상 기대값은 {overall.expectedAveragePity}회예요.
      </p>
    </section>
  )
}
