import { useState } from 'react'
import { josa, OUTCOME_LABEL, toneOfPity } from '../format'
import { GUIDES } from '../games'
import { displayName, iconUrl, isBangboo, type IconIndex } from '../icons'
import type { GameInfo, HistoryPull, PoolReport } from '../types'
import { ItemIcon } from './ItemIcon'
import './HistoryPanel.css'

const PAGE = 30

type Filter = 'all' | 'top' | 'second'

interface Props {
  game: GameInfo
  pools: PoolReport[]
  icons: IconIndex | null
}

/** "2026-06-01 12:03:00" → "2026-06-01 12:03" (게임 서버 시간 그대로) */
const shortTime = (time: string | null) => (time ? time.slice(0, 16) : '')

const pityText = (pull: HistoryPull) => `${pull.pity}${pull.pityExact ? '' : '+'}회`

/** 게임 안 기록 화면처럼 배너별로 최고 등급·그 아래 등급을 최신순으로 보여준다 */
export function HistoryPanel({ game, pools, icons }: Props) {
  const guide = GUIDES[game.slug]
  const withHistory = pools.filter((pool) => pool.totalPulls > 0)
  const [selected, setSelected] = useState(() => (withHistory.find((pool) => pool.history.length > 0) ?? withHistory[0])?.banner)
  const [filter, setFilter] = useState<Filter>('all')
  const [shown, setShown] = useState(PAGE)

  const pool = withHistory.find((candidate) => candidate.banner === selected) ?? withHistory[0]
  if (!pool) return null
  const info = game.banners.find((banner) => banner.key === pool.banner)
  const softPityStart = info?.softPityStart ?? Math.round(pool.hardPity * 0.82)
  const isTop = (pull: HistoryPull) => pull.rank === guide.topRank
  const tops = pool.history.filter(isTop).reverse()
  const seconds = pool.history.length - tops.length
  const thirds = Math.max(0, pool.totalPulls - pool.history.length)
  const latestFirst = [...pool.history].reverse()
  const filtered = latestFirst.filter((pull) => (filter === 'all' ? true : filter === 'top' ? isTop(pull) : !isTop(pull)))
  const visible = filtered.slice(0, shown)

  const choose = (banner: string) => {
    setSelected(banner)
    setShown(PAGE)
  }
  const chooseFilter = (next: Filter) => {
    setFilter(next)
    setShown(PAGE)
  }
  const src = (pull: HistoryPull) => iconUrl(icons, game.slug, pull.itemId, pull.name)
  const fallback = (pull: HistoryPull) => (isBangboo(game.slug, pull.itemId) ? 'bangboo' : 'initial')

  return (
    <section className="card history" aria-labelledby="history-title">
      <header className="history-head">
        <h2 id="history-title">{game.pullTerm} 기록</h2>
        <p className="muted">
          {game.topRarityLabel}·{guide.secondRarity}만 최신순으로 모았어요. {josa(guide.thirdRarity, '은', '는')} 개수만 셌어요.
        </p>
      </header>

      {withHistory.length > 1 && (
        <div className="chip-row" role="group" aria-label="배너 고르기">
          {withHistory.map((candidate) => (
            <button
              key={candidate.banner}
              type="button"
              className="chip"
              aria-pressed={candidate.banner === pool.banner}
              onClick={() => choose(candidate.banner)}
            >
              {candidate.label}
              <span className="chip-count">{candidate.totalPulls.toLocaleString()}</span>
            </button>
          ))}
        </div>
      )}

      <dl className="history-counts">
        <div>
          <dt>총 {game.pullTerm}</dt>
          <dd>{pool.totalPulls.toLocaleString()}회</dd>
        </div>
        <div>
          <dt className="rarity-top">{game.topRarityLabel}</dt>
          <dd>{tops.length}개</dd>
        </div>
        <div>
          <dt className="rarity-second">{guide.secondRarity}</dt>
          <dd>{seconds}개</dd>
        </div>
        <div>
          <dt>{guide.thirdRarity}</dt>
          <dd>{thirds.toLocaleString()}개</dd>
        </div>
      </dl>

      {tops.length > 0 && (
        <div className="top-gallery">
          <h3>{game.topRarityLabel} 모음</h3>
          <ol>
            {tops.map((pull, index) => (
              <li key={`${pull.time}-${index}`} title={`${pull.name ?? '이름 없음'} · ${pityText(pull)}째`}>
                <ItemIcon src={src(pull)} name={pull.name} rarity="top" size="large" fallback={fallback(pull)} />
                <span className={`gallery-pity ${toneOfPity(pull.pity, softPityStart)}`}>{pityText(pull)}</span>
                <span className="gallery-name">{displayName(pull.name ?? '이름 없음')}</span>
              </li>
            ))}
          </ol>
        </div>
      )}

      <div className="chip-row filters" role="group" aria-label="등급 고르기">
        {(
          [
            ['all', '전체'],
            ['top', `${game.topRarityLabel}만`],
            ['second', `${guide.secondRarity}만`],
          ] as const
        ).map(([value, label]) => (
          <button key={value} type="button" className="chip" aria-pressed={filter === value} onClick={() => chooseFilter(value)}>
            {label}
          </button>
        ))}
      </div>

      {visible.length > 0 ? (
        <ol className="history-list">
          {visible.map((pull, index) => {
            const top = isTop(pull)
            const outcome = top && pull.outcome ? OUTCOME_LABEL[pull.outcome] : null
            return (
              <li key={`${pull.time}-${pull.itemId}-${index}`} className={top ? 'history-row top' : 'history-row'}>
                <ItemIcon src={src(pull)} name={pull.name} rarity={top ? 'top' : 'second'} fallback={fallback(pull)} />
                <span className="history-main">
                  <span className="history-name">
                    <span className="history-label">{pull.name ?? '이름 없음'}</span>
                    {outcome && <span className={`tag ${pull.outcome?.toLowerCase()}`}>{outcome}</span>}
                  </span>
                  <span className="history-sub">
                    <span className={top ? 'rarity-top' : 'rarity-second'}>{top ? game.topRarityLabel : guide.secondRarity}</span>
                    {pull.itemType && <span>{pull.itemType}</span>}
                    <time>{shortTime(pull.time)}</time>
                  </span>
                </span>
                <span className={`history-pity ${top ? toneOfPity(pull.pity, softPityStart) : ''}`}>
                  {pull.pity}
                  {pull.pityExact ? '' : '+'}
                  <span className="unit">회째</span>
                </span>
              </li>
            )
          })}
        </ol>
      ) : (
        <p className="muted empty">
          {pool.history.length === 0
            ? `이 배너에서는 ${game.topRarityLabel}·${josa(guide.secondRarity, '이', '가')} 아직 안 나왔어요.`
            : '고른 등급의 기록이 없어요.'}
        </p>
      )}

      {filtered.length > visible.length && (
        <button type="button" className="ghost more" onClick={() => setShown(shown + PAGE)}>
          더 보기 ({(filtered.length - visible.length).toLocaleString()}개 남음)
        </button>
      )}

      <p className="hint">
        횟수는 {josa(game.topRarityLabel, '은', '는')} 직전 {game.topRarityLabel} 이후, {josa(guide.secondRarity, '은', '는')} 직전{' '}
        {guide.secondRarity} 이후 몇 번째 {game.pullTerm}였는지예요 ({guide.secondRarity} 횟수에는 사이에 나온{' '}
        {game.topRarityLabel}도 들어가요). ‘+’는 기록 시작 전 횟수를 모르거나 사이에 빠진 기록이 있어서 정확한 횟수가
        아니라는 뜻이에요. 시간은 게임 서버 시간이에요.
      </p>
    </section>
  )
}
