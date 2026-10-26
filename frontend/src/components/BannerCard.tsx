import { useState, type CSSProperties } from 'react'
import { grade, josa, OUTCOME_LABEL, percent, toneOfPity } from '../format'
import { iconUrl, isBangboo, type IconIndex } from '../icons'
import type { BannerInfo, FiveStarPull, GameInfo, PoolReport } from '../types'
import { ItemIcon } from './ItemIcon'

const VISIBLE_PULLS = 8

interface Props {
  game: GameInfo
  info: BannerInfo | undefined
  report: PoolReport
  icons: IconIndex | null
}

function PityBar({ pity, hardPity, softPityStart }: { pity: number; hardPity: number; softPityStart: number }) {
  return (
    // 10회(10연차)마다 마디를 끊어 그린다
    <span className="pity-bar" aria-hidden="true" style={{ '--seg': `${(10 / hardPity) * 100}%` } as CSSProperties}>
      <span className={`pity-fill ${toneOfPity(pity, softPityStart)}`} style={{ width: `${(pity / hardPity) * 100}%` }} />
      {softPityStart < hardPity && <span className="soft-tick" style={{ left: `${(softPityStart / hardPity) * 100}%` }} />}
    </span>
  )
}

interface PullRowProps {
  pull: FiveStarPull
  hardPity: number
  softPityStart: number
  icon: string | null
  bangboo: boolean
}

function PullRow({ pull, hardPity, softPityStart, icon, bangboo }: PullRowProps) {
  // 계산에서 뺀 기록은 거의 항상 판정도 할 수 없어서 '계산 제외' 하나만 붙인다 (태그가 이름을 가리지 않게)
  const outcome = !pull.counted && pull.outcome === 'UNKNOWN' ? null : OUTCOME_LABEL[pull.outcome]
  return (
    <li className={pull.counted ? 'pull' : 'pull excluded'}>
      <span className="pull-name">
        <ItemIcon src={icon} name={pull.name} rarity="top" size="small" fallback={bangboo ? 'bangboo' : 'initial'} />
        <span className="pull-label" title={pull.name ?? undefined}>
          {pull.name ?? '이름 없음'}
        </span>
        {outcome && <span className={`tag ${pull.outcome.toLowerCase()}`}>{outcome}</span>}
        {!pull.counted && <span className="tag excluded-tag">계산 제외</span>}
      </span>
      <PityBar pity={pull.pity} hardPity={hardPity} softPityStart={softPityStart} />
      <span className="pull-pity">
        {pull.pity}
        <span className="unit">회</span>
      </span>
      {pull.time && <span className="pull-time">{pull.time.slice(0, 10)}</span>}
    </li>
  )
}

export function BannerCard({ game, info, report, icons }: Props) {
  const [expanded, setExpanded] = useState(false)
  const { luck, fiftyFifty } = report
  const softPityStart = info?.softPityStart ?? Math.round(report.hardPity * 0.82)
  // 초심자 워프처럼 확률이 오르지 않고 천장만 있는 배너
  const hasSoftPity = softPityStart < report.hardPity
  // 최신 기록이 위로 오게
  const pulls = [...report.fiveStars].reverse()
  // 접어 둘 때도 운 계산에서 뺀(흐린) 기록은 보여준다: 아래 안내 문구가 그 기록을 가리킨다
  const shown = expanded
    ? pulls
    : pulls.filter((pull, index) => index < VISIBLE_PULLS || !pull.counted)
  const tone = luck ? grade(luck.topPercent).tone : null
  const featuredRate = info?.featuredRate ?? fiftyFifty?.winRate ?? 0.5
  const fiftyFiftyLabel =
    featuredRate === 0.5 ? '50/50' : `${Math.round(featuredRate * 100)}/${Math.round((1 - featuredRate) * 100)}`
  // 픽뚫·판정 불가 중 50/50 집계에 들어가지 않은 것 (직전 상태를 모르면 이겼는지 확정이었는지 구분이 안 돼서 뺀다)
  const judged = report.fiveStars.filter((pull) => pull.outcome === 'LOST' || pull.outcome === 'WON').length
  const uncountedJudgements = Math.max(0, judged - (fiftyFifty?.played ?? 0))
  const verdict = (() => {
    if (!luck) return null
    if (luck.averagePity === null) {
      // 앞 구간(운 계산에서 뺀 구간)에 최고 등급이 있었을 수 있다
      return report.fiveStars.length > 0
        ? `마지막 ${game.topRarityLabel} 이후 ${luck.pulls}회째예요.`
        : `아직 ${game.topRarityLabel} 없이 ${luck.pulls}회째예요.`
    }
    const diff = luck.expectedAveragePity - luck.averagePity
    return `${game.topRarityLabel} 평균 ${luck.averagePity}회 · 기대 ${luck.expectedAveragePity}회보다 ${Math.abs(diff).toFixed(1)}회 ${diff >= 0 ? '빨랐어요' : '늦었어요'}`
  })()

  return (
    <section className="card banner" id={`banner-${report.banner}`} aria-labelledby={`banner-title-${report.banner}`}>
      <header className="banner-head">
        <div>
          <h3 id={`banner-title-${report.banner}`}>{report.label}</h3>
          {verdict && <p className="banner-verdict">{verdict}</p>}
          {!luck && info && !info.scored && <p className="banner-verdict muted">확정 보상이 있는 배너라 운 계산에서 뺐어요.</p>}
        </div>
        {luck && tone && <span className={`badge large ${tone}`}>{percent(luck.topPercent)}</span>}
      </header>

      <dl className="stats">
        <div>
          <dt>총 {game.pullTerm}</dt>
          <dd>{report.totalPulls.toLocaleString()}회</dd>
        </div>
        <div>
          <dt>{game.topRarityLabel}</dt>
          <dd>{report.fiveStars.length}개</dd>
        </div>
        {fiftyFifty && (
          <div>
            <dt>{fiftyFiftyLabel}</dt>
            <dd>
              {fiftyFifty.played}전 {fiftyFifty.won}승<span className="sub">승률 {percent(fiftyFifty.topPercent)}</span>
            </dd>
          </div>
        )}
        {report.guaranteed !== null && (
          <div>
            <dt>다음 {game.topRarityLabel}</dt>
            <dd className={report.guaranteed ? 'good' : undefined}>
              {report.guaranteed ? '픽업 확정' : `픽업 ${Math.round(featuredRate * 100)}%`}
            </dd>
          </div>
        )}
      </dl>

      <div className="current-pity">
        <div className="current-pity-text">
          <span className="current-pity-now">
            지금 진행 중{' '}
            <b>
              {report.currentPity}
              {report.currentPityExact ? '' : '+'}회
            </b>
          </span>
          <span className="current-pity-limits">
            천장 {report.hardPity}회{hasSoftPity && ` · 소프트 천장 ${softPityStart}회부터`}
          </span>
        </div>
        <PityBar pity={Math.min(report.currentPity, report.hardPity)} hardPity={report.hardPity} softPityStart={softPityStart} />
      </div>

      {pulls.length > 0 && (
        <>
          <div className="legend" aria-label="막대 색 설명">
            <span>
              <i className="swatch great" />
              빨리
            </span>
            <span>
              <i className="swatch fair" />
              보통
            </span>
            <span title={hasSoftPity ? '소프트 천장 이후' : '천장 근처'}>
              <i className="swatch bad" />
              늦음
            </span>
            {hasSoftPity && (
              <span>
                <i className="swatch tick" />
                소프트 천장
              </span>
            )}
          </div>
          <ul className="pulls">
            {shown.map((pull, index) => (
              <PullRow
                key={`${pull.itemId}-${pull.time}-${index}`}
                pull={pull}
                hardPity={report.hardPity}
                softPityStart={softPityStart}
                icon={iconUrl(icons, game.slug, pull.itemId, pull.name)}
                bangboo={isBangboo(game.slug, pull.itemId)}
              />
            ))}
          </ul>
          {(expanded || shown.length < pulls.length) && (
            <button type="button" className="ghost more" onClick={() => setExpanded(!expanded)}>
              {expanded ? '접기' : `전체 ${pulls.length}개 보기`}
            </button>
          )}
        </>
      )}
      {report.gaps > 0 && (
        <p className="hint">
          저장해 둔 기록과 새로 불러온 기록 사이에 게임 서버 보관 기간이 지나 빠진 {josa(game.pullTerm, '이', '가')} 있을 수 있어요. 그
          구간에 걸친 {josa(game.topRarityLabel, '과', '와')} 픽업 판정은 계산에서 뺐어요.
        </p>
      )}
      {report.excludedPulls > 0 && (
        <p className="hint">
          ‘계산 제외’로 표시한 {game.topRarityLabel}({report.excludedPulls}회)은 {report.gaps > 0 ? '시작' : '기록 시작'} 전 진행
          횟수를 몰라서 운 계산에서 뺐어요.
        </p>
      )}
      {uncountedJudgements > 0 && (
        <p className="hint">
          직전에 픽업 확정이었는지 모르는 {uncountedJudgements === 1 ? '판정' : `판정 ${uncountedJudgements}번`}은{' '}
          {fiftyFiftyLabel} 집계에서 뺐어요.
        </p>
      )}
    </section>
  )
}
