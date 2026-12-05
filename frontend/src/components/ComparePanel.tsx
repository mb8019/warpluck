import { useEffect, useId, useRef, useState } from 'react'
import { comparePlayers, fetchListedPlayers } from '../api'
import { bestOf, byLuck, loadPicked, MAX_COMPARED, savePicked, winRate } from '../compare'
import { formatDate, formatDay, grade, monthsSince, percent } from '../format'
import { pageHash } from './Navigation'
import type { ComparedPlayer, CompareResult, GameInfo, ListedPlayer } from '../types'
import './ComparePanel.css'

interface Props {
  game: GameInfo
}

/** 마지막으로 저장한 지 이만큼(달)이 지나면 오래된 계정으로 알린다: 그 뒤에 뽑은 것이 운에 들어 있지 않다 */
const STALE_MONTHS = 3

/** 계정을 부르는 이름: 메모가 있으면 메모, 없으면 가린 UID */
const nameOf = (player: { memo: string | null; uid: string }) => player.memo ?? player.uid

/** 운 비교: UID로 저장한 계정들을 목록에서 골라 운을 나란히 본다. 저장한 계정이 모두 나오고(주인이 내린 것은 빼고) UID는 가려서 보여 준다 */
export function ComparePanel({ game }: Props) {
  const id = useId()
  const [listed, setListed] = useState<ListedPlayer[] | null>(null)
  const [listError, setListError] = useState<string | null>(null)
  const [picked, setPicked] = useState<string[]>(() => loadPicked(game.slug))
  const [result, setResult] = useState<CompareResult | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  /** 가장 최근에 청한 비교. 그 뒤에 고른 계정이 바뀌면 늦게 온 답은 버린다 */
  const asked = useRef(0)

  useEffect(() => {
    const controller = new AbortController()
    fetchListedPlayers(game.slug, controller.signal)
      .then((data) => {
        setListed(data.players)
        // 그사이 목록에서 내린 계정은 고른 것에서 뺀다
        setPicked((current) => current.filter((key) => data.players.some((player) => player.key === key)))
      })
      .catch((e: Error) => {
        if (!controller.signal.aborted) setListError(e.message)
      })
    return () => controller.abort()
  }, [game.slug])

  const count = picked.length
  const full = count >= MAX_COMPARED
  const toggle = (key: string) => {
    const next = picked.includes(key) ? picked.filter((item) => item !== key) : [...picked, key]
    setPicked(next)
    savePicked(game.slug, next)
    // 고른 계정이 바뀌면 앞의 결과는 지금 고른 것과 다르므로 치운다 (아직 오지 않은 답도 버린다)
    asked.current++
    setBusy(false)
    setResult(null)
    setError(null)
  }

  const compare = async () => {
    const mine = ++asked.current
    setBusy(true)
    setError(null)
    try {
      const compared = await comparePlayers(game.slug, picked)
      if (asked.current === mine) setResult(compared)
    } catch (e) {
      if (asked.current !== mine) return
      setResult(null)
      setError((e as Error).message)
    } finally {
      if (asked.current === mine) setBusy(false)
    }
  }

  return (
    <>
      <section className="card compare-pick" aria-labelledby={`${id}-pick`}>
        <div className="card-head">
          <h2 id={`${id}-pick`}>비교할 계정 고르기</h2>
          <span className="badge subtle">
            {count} / {MAX_COMPARED}
          </span>
        </div>

        {!listed && !listError && <p className="muted">목록을 불러오는 중이에요…</p>}
        {listError && (
          <p className="error" role="alert">
            {listError}
          </p>
        )}
        {listed && listed.length === 0 && (
          <p className="muted">
            아직 저장한 계정이 없어요. <a href={pageHash(game.slug, 'luck')}>운 분석</a>에서 기록 URL로 불러와 UID로 저장하면 여기에 나와요.
          </p>
        )}
        {listed && listed.length > 0 && (
          <ul className="compare-list" aria-label="저장된 계정">
            {listed.map((player) => {
              const checked = picked.includes(player.key)
              const months = monthsSince(player.updatedAt, Date.now())
              return (
                <li key={player.key}>
                  <label className="compare-option">
                    <input type="checkbox" checked={checked} disabled={!checked && full} onChange={() => toggle(player.key)} />
                    <span className="compare-who">
                      <span className="compare-uid">UID {player.uid}</span>
                      <span className={player.memo ? 'compare-memo' : 'compare-memo none'}>{player.memo ?? '메모 없음'}</span>
                      {months >= STALE_MONTHS && (
                        <span className="compare-stale">
                          <span aria-hidden="true">△</span> 오랫동안 최신화가 안 된 UID예요 ({months}개월 전에 저장)
                        </span>
                      )}
                    </span>
                    <span className="compare-when">
                      <span className="compare-registered">{player.createdAt ? `등록 ${formatDay(player.createdAt)}` : '등록한 날 모름'}</span>
                      <span className="compare-saved">마지막 저장 {formatDate(player.updatedAt)}</span>
                    </span>
                  </label>
                </li>
              )
            })}
          </ul>
        )}

        <div className="privacy-actions">
          <button type="button" className="primary" disabled={busy || count < 2} onClick={() => void compare()}>
            {busy ? '비교하는 중…' : '비교하기'}
          </button>
        </div>
        <p className="hint">
          {count < 2 ? '두 계정 이상 고르면 비교할 수 있어요. ' : ''}
          UID로 저장한 계정이 모두 나와요. UID는 가려서 보여 주고, 메모는 저장한 사람이 적은 글이에요. 기록은 마지막으로 저장한 때의 것이라, 최신으로
          보려면 <a href={pageHash(game.slug, 'luck')}>운 분석</a>에서 기록 URL로 다시 불러오면 돼요(같은 계정이 두 줄이 되지는 않아요).
        </p>
      </section>

      {error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}
      {result && <CompareResultCard game={game} result={result} />}
    </>
  )
}

function CompareResultCard({ game, result }: { game: GameInfo; result: CompareResult }) {
  const id = useId()
  const players = byLuck(result.players)
  const luck = bestOf(players.map((player) => player.overall?.topPercent ?? null), 'low')
  const pity = bestOf(players.map((player) => player.overall?.averagePity ?? null), 'low')
  const wins = bestOf(players.map(winRate), 'high')
  // 누구에게든 기록이 있는 배너만, 게임이 정한 순서로
  const banners = game.banners.filter((banner) => players.some((player) => player.pools.some((pool) => pool.banner === banner.key)))
  const best = (set: Set<number>, index: number) => set.has(index) && <span className="compare-best">1위</span>

  return (
    <section className="card compare-result" aria-labelledby={`${id}-result`}>
      <div className="card-head">
        <h2 id={`${id}-result`}>운 비교 결과</h2>
      </div>
      {players.length === 0 ? (
        <p className="muted">비교할 수 있는 계정이 없어요. 목록에서 내렸거나 저장을 지운 계정일 수 있어요.</p>
      ) : (
        <>
          <ol className="compare-rank">
            {players.map((player, index) => (
              <RankRow key={player.key} player={player} rank={index + 1} />
            ))}
          </ol>
          <p className="hint">막대가 길수록 운이 좋아요 (같은 만큼 뽑은 사람들 가운데 상위 몇 %인지). 뽑은 횟수가 적으면 운이 크게 흔들려요.</p>

          <div className="table-scroll compare-scroll" tabIndex={0} role="region" aria-label="계정별 숫자">
            <table className="compare-table">
              <caption className="visually-hidden">계정별 숫자</caption>
              <thead>
                <tr>
                  <th scope="col">계정</th>
                  <th scope="col">종합 운</th>
                  <th scope="col">분석한 {game.pullTerm}</th>
                  <th scope="col">{game.topRarityLabel}</th>
                  <th scope="col">평균 간격</th>
                  <th scope="col">픽업 승부</th>
                  <th scope="col">마지막 저장</th>
                </tr>
              </thead>
              <tbody>
                {players.map((player, index) => (
                  <tr key={player.key}>
                    <th scope="row">
                      {nameOf(player)}
                      {player.memo && <span className="sub">UID {player.uid}</span>}
                    </th>
                    <td>
                      {player.overall ? percent(player.overall.topPercent) : '–'}
                      {best(luck, index)}
                    </td>
                    <td>
                      {player.recordCount.toLocaleString()}회{!player.fullHistory && <span className="sub">일부 기록</span>}
                    </td>
                    <td>{player.overall ? `${player.overall.fiveStarCount}개` : '–'}</td>
                    <td>
                      {player.overall?.averagePity != null ? `${player.overall.averagePity}회` : '–'}
                      {best(pity, index)}
                    </td>
                    <td>
                      {player.duels ? `${player.duels.played}전 ${player.duels.won}승` : '–'}
                      {best(wins, index)}
                    </td>
                    <td>{formatDate(player.updatedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {banners.length > 0 && (
            <div className="table-scroll compare-scroll" tabIndex={0} role="region" aria-label="배너별 운">
              <table className="compare-table">
                <caption>배너별 운</caption>
                <thead>
                  <tr>
                    <th scope="col">배너</th>
                    {players.map((player) => (
                      <th key={player.key} scope="col">
                        {nameOf(player)}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {banners.map((banner) => (
                    <tr key={banner.key}>
                      <th scope="row">{banner.label}</th>
                      {players.map((player) => {
                        const pool = player.pools.find((candidate) => candidate.banner === banner.key)
                        return (
                          <td key={player.key}>
                            {pool?.topPercent != null ? percent(pool.topPercent) : '–'}
                            {pool && (
                              <span className="sub">
                                {pool.totalPulls.toLocaleString()}회 · {game.topRarityLabel} {pool.topCount}개
                              </span>
                            )}
                          </td>
                        )
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  )
}

/** 운 순위 한 줄: 순위, 이름, 막대(운이 좋을수록 길다), 상위 %와 등급 */
function RankRow({ player, rank }: { player: ComparedPlayer; rank: number }) {
  const overall = player.overall
  const tone = overall ? grade(overall.topPercent) : null
  return (
    <li className="compare-row">
      <span className="compare-place" aria-label={`${rank}위`}>
        {rank}
      </span>
      <span className="compare-who">
        <span className="compare-name">{nameOf(player)}</span>
        {player.memo && <span className="compare-uid">UID {player.uid}</span>}
      </span>
      {overall && tone ? (
        <span className="compare-score">
          <span className={`meter ${tone.tone}`} aria-hidden="true">
            <span className="meter-fill" style={{ width: `${Math.max(2, 100 - overall.topPercent)}%` }} />
          </span>
          <span className="compare-value">
            <b>{percent(overall.topPercent)}</b> {tone.label}
          </span>
        </span>
      ) : (
        <span className="compare-score muted">운을 계산할 기록이 아직 없어요.</span>
      )}
    </li>
  )
}
