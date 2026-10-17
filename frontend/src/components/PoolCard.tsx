import type { FiveStarPull, Outcome, PoolReport } from '../types'
import { grade, percent } from '../format'

const OUTCOME_LABEL: Record<Outcome, string | null> = {
  WON: '승리',
  LOST: '픽뚫',
  GUARANTEED: '확정',
  UNKNOWN: '판정 불가',
  NONE: null,
}

/** 소프트 천장 전이면 빠름, 소프트 천장 구간이면 늦음 */
function pityTone(pity: number, hardPity: number) {
  const softStart = hardPity === 80 ? 66 : 74
  if (pity <= softStart * 0.6) return 'great'
  if (pity < softStart) return 'fair'
  return 'bad'
}

function PullRow({ pull, hardPity }: { pull: FiveStarPull; hardPity: number }) {
  const outcome = OUTCOME_LABEL[pull.outcome]
  return (
    <li className={pull.counted ? 'pull' : 'pull excluded'}>
      <span className="pull-name" title={pull.time ?? undefined}>
        {/* 이름만 말줄임하고 판정 태그는 항상 보이게 */}
        <span className="pull-label">{pull.name ?? '이름 없음'}</span>
        {outcome && <span className={`tag ${pull.outcome.toLowerCase()}`}>{outcome}</span>}
      </span>
      <span className="pull-bar" aria-hidden="true">
        <span className={`pull-fill ${pityTone(pull.pity, hardPity)}`} style={{ width: `${(pull.pity / hardPity) * 100}%` }} />
      </span>
      <span className="pull-pity">{pull.pity}</span>
    </li>
  )
}

export function PoolCard({ report }: { report: PoolReport }) {
  const { luck, fiftyFifty } = report
  // 최신 5성이 위로 오게
  const pulls = [...report.fiveStars].reverse()

  return (
    <section className="card pool">
      <header className="pool-head">
        <h3>{report.label}</h3>
        {luck && <span className={`badge ${grade(luck.topPercent).tone}`}>{percent(luck.topPercent)}</span>}
      </header>

      <dl className="stats">
        <div>
          <dt>총 워프</dt>
          <dd>{report.totalPulls.toLocaleString()}회</dd>
        </div>
        <div>
          <dt>5성</dt>
          <dd>{report.fiveStars.length}개</dd>
        </div>
        <div>
          <dt>평균 5성</dt>
          <dd>{luck?.averagePity != null ? `${luck.averagePity}회` : '–'}</dd>
        </div>
        <div>
          <dt>현재 진행</dt>
          <dd>
            {report.currentPity}
            {report.currentPityExact ? '' : '+'} / {report.hardPity}
          </dd>
        </div>
        {fiftyFifty && (
          <div>
            <dt>{fiftyFifty.winRate === 0.5 ? '50/50' : '75/25'}</dt>
            <dd>
              {fiftyFifty.played}전 {fiftyFifty.won}승 <span className="muted">({percent(fiftyFifty.topPercent)})</span>
            </dd>
          </div>
        )}
        {report.guaranteed !== null && (
          <div>
            <dt>다음 5성</dt>
            <dd>{report.guaranteed ? '픽업 확정' : '50/50'}</dd>
          </div>
        )}
      </dl>

      {pulls.length > 0 && (
        <ul className="pulls">
          {pulls.map((pull, index) => (
            <PullRow key={`${pull.itemId}-${pull.time}-${index}`} pull={pull} hardPity={report.hardPity} />
          ))}
        </ul>
      )}
      {report.excludedPulls > 0 && (
        <p className="hint">
          흐리게 표시된 첫 5성({report.excludedPulls}회)은 기록 시작 전 진행 횟수를 몰라서 운 계산에서 뺐어요.
        </p>
      )}
    </section>
  )
}
