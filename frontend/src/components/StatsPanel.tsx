import { useState } from 'react'
import { fileDate } from '../cardCanvas'
import { saveBlob } from '../download'
import { josa, percent } from '../format'
import { GUIDES } from '../games'
import { displayName, type IconIndex } from '../icons'
import { recapData, renderRecapCard } from '../recapCard'
import { ALL, bannerLuck, highlights, historyTable, monthLabel, monthRows, monthsTable, toCsv, yearsOf, type TopPull } from '../recordStats'
import type { AnalysisReport, GameInfo, PoolReport } from '../types'
import { CardMaker } from './CardMaker'
import { MonthChart } from './MonthChart'
import './StatsPanel.css'

interface Props {
  game: GameInfo
  report: AnalysisReport
  /** 기록이 있는 배너 */
  pools: PoolReport[]
  icons: IconIndex | null
  /** 샘플 체험 결과인지 */
  demo: boolean
}

const pityOf = (pull: TopPull) => `${pull.pity}회째 · ${pull.bannerLabel}`

/**
 * 기록 통계: 달별 뽑기 수와 눈에 띄는 기록, 그리고 한 해 결산 카드. 통계는 CSV 파일로, 카드는 그림으로 따로 내려받을 수 있다.
 * 받은 분석 결과만으로 브라우저 안에서 만든다 (서버로 다시 보내지 않는다)
 */
export function StatsPanel({ game, report, pools, icons, demo }: Props) {
  const guide = GUIDES[game.slug]
  const years = yearsOf(report.months)
  const [chosen, setChosen] = useState(ALL)
  const [note, setNote] = useState<string | null>(null)
  // 다른 기록으로 바뀌어 고른 해가 없어졌으면 전체로
  const range = chosen === ALL || years.includes(chosen) ? chosen : ALL
  const rows = monthRows(report.months, range)
  const found = highlights(pools, rows, guide.topRank, range)
  if (pools.length === 0 || found.pulls === 0) return null

  const luck = range === ALL ? bannerLuck(pools) : null
  const rangeLabel = range === ALL ? '전체' : `${range}년`
  const period =
    rows.length === 0
      ? null
      : rows.length === 1
        ? `${monthLabel(rows[0].month)} 한 달`
        : `${monthLabel(rows[0].month)}부터 ${monthLabel(rows[rows.length - 1].month)}까지 ${rows.length}개월`
  // 결산 카드는 고른 해, 전체를 보고 있으면 가장 최근 해
  const cardYear = range === ALL ? years[0] : range
  const recap = cardYear ? recapData(game, guide, report, pools, icons, cardYear, demo) : null
  const banners = pools.filter((pool) => rows.some((row) => (row.byBanner[pool.banner] ?? 0) > 0))

  const choose = (next: string) => {
    setChosen(next)
    setNote(null)
  }
  const save = (kind: 'months' | 'history') => {
    const table = kind === 'months' ? monthsTable(game, guide, pools, rows) : historyTable(game, guide, pools, range)
    const name = `warpluck-${game.slug}-${kind === 'months' ? 'months' : 'records'}-${range === ALL ? 'all' : range}-${fileDate()}.csv`
    saveBlob(new Blob([toCsv(table)], { type: 'text/csv;charset=utf-8' }), name)
    setNote(`${name} 파일로 저장했어요. 엑셀이나 구글 시트에서 열 수 있어요.`)
  }

  return (
    <>
      <section className="card record-stats" aria-labelledby="stats-title">
        <header className="history-head">
          <h2 id="stats-title">기록 통계</h2>
          <p className="muted">
            {period ? `${period} 동안의 기록이에요.` : `불러온 기록 전체예요.`} 달과 시간은 게임 서버 시간이에요.
          </p>
        </header>

        {years.length > 1 && (
          <div className="chip-row" role="group" aria-label="볼 기간 고르기">
            {[ALL, ...years].map((value) => (
              <button key={value} type="button" className="chip" aria-pressed={value === range} onClick={() => choose(value)}>
                {value === ALL ? '전체' : `${value}년`}
              </button>
            ))}
          </div>
        )}

        <dl className="stats stat-tiles">
          <div>
            <dt>총 {game.pullTerm}</dt>
            <dd>{found.pulls.toLocaleString()}회</dd>
          </div>
          <div>
            <dt className="rarity-top">{game.topRarityLabel}</dt>
            <dd>{found.top}개</dd>
          </div>
          <div>
            <dt className="rarity-second">{guide.secondRarity}</dt>
            <dd>{found.second.toLocaleString()}개</dd>
          </div>
          {found.averagePity !== null && (
            <div>
              <dt>평균 {game.topRarityLabel} 간격</dt>
              <dd>{found.averagePity}회</dd>
            </div>
          )}
          {found.busiest && rows.length > 1 && (
            <div>
              <dt>가장 많이 뽑은 달</dt>
              <dd className="text">
                {monthLabel(found.busiest.month)}
                <span className="sub">{found.busiest.pulls.toLocaleString()}회</span>
              </dd>
            </div>
          )}
          {found.fastest && (
            <div>
              <dt>가장 빨리 나온 {game.topRarityLabel}</dt>
              <dd className="text">
                {displayName(found.fastest.name)}
                <span className="sub">{pityOf(found.fastest)}</span>
              </dd>
            </div>
          )}
          {found.slowest && (
            <div>
              <dt>가장 늦게 나온 {game.topRarityLabel}</dt>
              <dd className="text">
                {displayName(found.slowest.name)}
                <span className="sub">{pityOf(found.slowest)}</span>
              </dd>
            </div>
          )}
          {found.duel && (
            <div>
              <dt>픽업 승부</dt>
              <dd>
                {found.duel.played}전 {found.duel.won}승
                <span className="sub">
                  최다 {found.duel.winStreak}연승 · {found.duel.loseStreak}연패
                </span>
              </dd>
            </div>
          )}
          {luck && (
            <>
              <div>
                <dt>운이 가장 좋았던 배너</dt>
                <dd className="text">
                  {luck.best.label}
                  <span className="sub">{percent(luck.best.luck!.topPercent)}</span>
                </dd>
              </div>
              <div>
                <dt>운이 가장 나빴던 배너</dt>
                <dd className="text">
                  {luck.worst.label}
                  <span className="sub">{percent(luck.worst.luck!.topPercent)}</span>
                </dd>
              </div>
            </>
          )}
        </dl>

        {rows.length > 0 && (
          <>
            <MonthChart rows={rows} pullTerm={game.pullTerm} topLabel={game.topRarityLabel} secondLabel={guide.secondRarity} />
            <details className="stats-table">
              <summary>표로 보기</summary>
              {/* 표가 길거나 넓으면 이 안에서 밀어 본다 (키보드로도 밀 수 있게 초점을 받는다) */}
              <div className="table-scroll" tabIndex={0} role="region" aria-label={`${rangeLabel} 달별 ${game.pullTerm} 수 표`}>
                <table>
                  <caption className="visually-hidden">
                    {rangeLabel} 달별 {game.pullTerm} 수
                  </caption>
                  <thead>
                    <tr>
                      <th scope="col">달</th>
                      <th scope="col">{game.pullTerm} 수</th>
                      <th scope="col">{game.topRarityLabel}</th>
                      <th scope="col">{guide.secondRarity}</th>
                      {banners.map((pool) => (
                        <th key={pool.banner} scope="col">
                          {pool.label}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {[...rows].reverse().map((row) => (
                      <tr key={row.month}>
                        <th scope="row">{monthLabel(row.month)}</th>
                        <td>{row.pulls.toLocaleString()}</td>
                        <td>{row.top}</td>
                        <td>{row.second}</td>
                        {banners.map((pool) => (
                          <td key={pool.banner}>{(row.byBanner[pool.banner] ?? 0).toLocaleString()}</td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          </>
        )}

        <div className="privacy-actions">
          {rows.length > 0 && (
            <button type="button" className="ghost" onClick={() => save('months')}>
              달별 통계 내려받기 (CSV)
            </button>
          )}
          <button type="button" className="ghost" onClick={() => save('history')}>
            {game.topRarityLabel}·{guide.secondRarity} 기록 내려받기 (CSV)
          </button>
        </div>
        <p className="hint" aria-live="polite">
          {note ??
            `${rangeLabel === '전체' ? '' : `${rangeLabel} `}통계를 파일로 따로 빼 둘 수 있어요. 파일에는 UID 같은 계정 정보가 들어가지 않아요. ${josa(guide.thirdRarity, '은', '는')} 개수만 세기 때문에 기록 파일에는 빠져요.`}
        </p>
      </section>

      {recap && (
        <CardMaker
          // 해나 기록이 바뀌면 만들어 둔 카드는 버린다
          key={`${game.slug}-${recap.year}-${recap.totalText}`}
          id="recap-title"
          title={`${recap.year}년 결산 카드`}
          className="recap-card"
          hint={`${recap.year}년의 ${game.pullTerm} 기록을 그림 한 장으로 만들어요. 불러온 기록에 있는 달(${recap.period.replace(' 기록', '')})만 세고, UID 같은 계정 정보는 들어가지 않아요.`}
          readyHint="지금 보는 밝기와 게임 색으로 만들었어요. UID 같은 계정 정보는 들어가지 않아요."
          fileName={`warpluck-${game.slug}-${recap.year}-recap.png`}
          alt={`${recap.gameLabel} ${recap.title} 카드: ${recap.totalText}, ${recap.period}. ${recap.stats.map((stat) => `${stat.label} ${stat.value}`).join(', ')}`}
          shareTitle={`${recap.gameLabel} ${recap.title}`}
          shareText={`${recap.gameLabel} ${recap.year}년 ${recap.totalText}`}
          render={() => renderRecapCard(recap)}
        />
      )}
    </>
  )
}
