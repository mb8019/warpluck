import { useState } from 'react'
import { grade, josa, percent, plainLuck } from '../format'
import type { AnalysisReport, GameInfo, LuckScore } from '../types'

interface Props {
  game: GameInfo
  report: AnalysisReport
}

type Scope = 'all' | 'withoutStandard'

/** 결과의 첫 화면: 큰 숫자 하나와 그것을 풀어 쓴 문장. 상시 배너를 뽑았으면 상시를 뺀 종합도 골라 볼 수 있다 */
export function SummaryCard({ game, report }: Props) {
  const [scope, setScope] = useState<Scope>('all')
  if (!report.overall) {
    return (
      <section className="card summary">
        <p className="eyebrow">{game.label} 종합 운</p>
        <p className="summary-empty">
          아직 운을 계산할 기록이 없어요. {game.topRarityLabel} 기록이 쌓이면 다시 분석해 보세요.
        </p>
      </section>
    )
  }
  // 상시 배너는 보통 하나지만 명조는 캐릭터·무기 상시 튜닝 둘이다 (키가 STANDARD로 시작)
  const standardInfos = game.banners.filter((banner) => banner.key.startsWith('STANDARD'))
  const standardPools = report.pools.filter((pool) => pool.banner.startsWith('STANDARD'))
  // 상시 배너가 운 계산에 들어갔을 때만 두 결과가 다르다
  const split = standardPools.some((pool) => !!pool.luck)
  const standardLabel =
    standardInfos.length === 1 ? standardInfos[0].label : standardInfos.length > 1 ? `상시 ${game.pullTerm}` : '상시 배너'
  const selected: LuckScore | null = split && scope === 'withoutStandard' ? report.overallWithoutStandard : report.overall
  const standardPulls = standardPools.reduce((sum, pool) => sum + pool.totalPulls, 0)
  const recordCount = split && scope === 'withoutStandard' ? report.recordCount - standardPulls : report.recordCount

  return (
    <section className="card summary" aria-labelledby="summary-title">
      <div className="summary-head">
        <p className="eyebrow">
          {game.label} 종합 운{report.uid ? ` · UID ${report.uid}` : ''}
        </p>
        {selected && <span className={`badge ${grade(selected.topPercent).tone}`}>{grade(selected.topPercent).label}</span>}
      </div>

      {split && (
        <div className="chip-row summary-scope" role="group" aria-label="종합 운 범위">
          <button type="button" className="chip" aria-pressed={scope === 'all'} onClick={() => setScope('all')}>
            전체
            <span className="chip-count">{percent(report.overall.topPercent)}</span>
          </button>
          <button
            type="button"
            className="chip"
            aria-pressed={scope === 'withoutStandard'}
            onClick={() => setScope('withoutStandard')}
          >
            상시 제외
            <span className="chip-count">
              {report.overallWithoutStandard ? percent(report.overallWithoutStandard.topPercent) : '기록 없음'}
            </span>
          </button>
        </div>
      )}

      {selected ? (
        <Detail game={game} score={selected} recordCount={recordCount} />
      ) : (
        <p className="summary-empty">
          {josa(standardLabel, '을', '를')} 빼면 운을 계산할 기록이 없어요. 다른 배너 기록이 쌓이면 다시 분석해 보세요.
        </p>
      )}
      {split && scope === 'withoutStandard' && selected && (
        <p className="summary-note muted">{josa(standardLabel, '을', '를')} 뺀 결과예요.</p>
      )}
    </section>
  )
}

function Detail({ game, score, recordCount }: { game: GameInfo; score: LuckScore; recordCount: number }) {
  const { tone } = grade(score.topPercent)
  const diff = score.averagePity === null ? null : score.expectedAveragePity - score.averagePity
  return (
    <>
      <p id="summary-title" className={`summary-percent ${tone}`}>
        {percent(score.topPercent)}
      </p>
      <p className="summary-sentence">{plainLuck(score.topPercent)}</p>

      <div className="scale" aria-hidden="true">
        <div className="scale-track">
          <span className={`scale-marker ${tone}`} style={{ left: `${Math.min(98, Math.max(2, score.topPercent))}%` }} />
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
          <dd>{recordCount.toLocaleString()}개</dd>
        </div>
        <div>
          <dt>{game.topRarityLabel}</dt>
          <dd>{score.fiveStarCount}개</dd>
        </div>
        <div>
          <dt>평균 {game.topRarityLabel} 간격</dt>
          <dd>
            {score.averagePity === null ? '–' : `${score.averagePity}회`}
            <span className="sub">기대 {score.expectedAveragePity}회</span>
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
    </>
  )
}
