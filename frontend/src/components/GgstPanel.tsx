import { useEffect, useRef, useState, type FormEvent } from 'react'
import { fetchGgstPlayer, searchGgst } from '../api'
import type { GgstCharacterStats, GgstMatch, GgstMatchup, GgstProfile, GgstRank, GgstSearch } from '../types'
import './GgstPanel.css'
import { KST } from '../time'

/** 마지막으로 찾은 닉네임 (다시 열면 칸에 채워 둔다) */
const LAST_QUERY = 'warpluck.ggst.query'
const MAX_QUERY = 40
/** 강한·약한 상대로 꼽을 최소 경기 수 */
const MIN_MATCHUP_GAMES = 5
const PLATFORM: Record<string, string> = { PC: 'PC', PS: 'PlayStation', XB: 'Xbox' }

const count = new Intl.NumberFormat('ko-KR')

function stored(): string {
  try {
    return localStorage.getItem(LAST_QUERY) ?? ''
  } catch {
    return ''
  }
}

function remember(query: string) {
  try {
    localStorage.setItem(LAST_QUERY, query)
  } catch {
    // 저장소를 못 쓰는 환경이면 기억하지 않는다
  }
}

const winRate = (wins: number, games: number) => (games > 0 ? `${((wins / games) * 100).toFixed(1)}%` : '–')

/** 승률 색: 55% 이상 좋음, 45% 미만 나쁨 (사이트의 운 등급 색을 빌려 쓴다) */
function rateTone(wins: number, games: number): string {
  if (games === 0) return 'muted'
  const rate = wins / games
  if (rate >= 0.6) return 'great'
  if (rate >= 0.55) return 'good'
  if (rate >= 0.45) return 'fair'
  if (rate >= 0.4) return 'poor'
  return 'bad'
}

const points = (rank: GgstRank) => (rank.family === 'unranked' ? '' : `${count.format(rank.points)} ${rank.unit}`)

/** "10월 27일 00:15" (한국 시간, 휴대폰 한 줄에 들어가게 24시간제) */
const matchTime = (iso: string | null) =>
  iso
    ? new Date(iso).toLocaleString('ko-KR', {
        month: 'long',
        day: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
        hourCycle: 'h23',
        timeZone: KST,
      })
    : '시각 모름'

/** "3분 전에 받은 전적" */
function checkedLabel(checkedAt: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(checkedAt).getTime()) / 60000))
  return minutes < 1 ? '방금 받은 전적' : `${minutes}분 전에 받은 전적`
}

function RankBadge({ rank, legend = false }: { rank: GgstRank; legend?: boolean }) {
  return (
    <span className="ggst-rank-group">
      <span className={`ggst-rank rank-${rank.family}`}>{rank.family === 'unranked' ? '랭크 없음' : rank.name}</span>
      {legend && <span className="ggst-legend">Legend</span>}
    </span>
  )
}

/** 길티기어 -Strive- 닉네임 검색과 전적 (puddle.farm 자료) */
export function GgstPanel() {
  const [query, setQuery] = useState(stored)
  const [search, setSearch] = useState<GgstSearch | null>(null)
  const [profile, setProfile] = useState<GgstProfile | null>(null)
  const [loading, setLoading] = useState<'search' | 'player' | null>(null)
  const [error, setError] = useState<string | null>(null)
  // 새 요청을 시작하면 이전 요청은 취소한다 (늦게 온 응답이 화면을 덮지 않게)
  const pending = useRef<AbortController | null>(null)
  const top = useRef<HTMLDivElement>(null)

  useEffect(() => () => pending.current?.abort(), [])

  const begin = () => {
    pending.current?.abort()
    const controller = new AbortController()
    pending.current = controller
    setError(null)
    return controller
  }

  const openPlayer = async (id: string) => {
    const controller = begin()
    setLoading('player')
    setProfile(null)
    try {
      const result = await fetchGgstPlayer(id, controller.signal)
      if (controller.signal.aborted) return
      setProfile(result)
      top.current?.scrollIntoView({ block: 'start' })
    } catch (e) {
      if (!controller.signal.aborted) setError((e as Error).message)
    } finally {
      if (!controller.signal.aborted) setLoading(null)
    }
  }

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    const name = query.trim()
    if (!name) {
      setError('닉네임을 입력해 주세요.')
      return
    }
    const controller = begin()
    setLoading('search')
    setProfile(null)
    setSearch(null)
    try {
      const result = await searchGgst(name, controller.signal)
      if (controller.signal.aborted) return
      setSearch(result)
      remember(name)
      setLoading(null)
      // 한 명만 나오면 바로 전적을 연다
      if (result.players.length === 1) void openPlayer(result.players[0].id)
    } catch (e) {
      if (!controller.signal.aborted) {
        setError((e as Error).message)
        setLoading(null)
      }
    }
  }

  return (
    <div className="ggst" ref={top}>
      <section className="card ggst-search">
        <form className="ggst-search-form" onSubmit={submit}>
          <label className="field-label" htmlFor="ggst-name">
            닉네임
          </label>
          <div className="ggst-search-row">
            <input
              id="ggst-name"
              className="text-input"
              autoComplete="off"
              placeholder="예: Daru"
              value={query}
              maxLength={MAX_QUERY}
              onChange={(event) => setQuery(event.target.value)}
            />
            <button type="submit" className="primary" disabled={loading !== null}>
              검색
            </button>
          </div>
        </form>
        <p className="hint">게임 안 닉네임의 일부만 넣어도 돼요. 랭크 매치 기록이 있는 PC·PlayStation·Xbox 플레이어가 나와요.</p>
      </section>

      {error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}
      {loading === 'search' && <p className="card muted">플레이어를 찾는 중이에요…</p>}

      {search && !profile && loading !== 'player' && <SearchResults search={search} onOpen={openPlayer} />}

      {loading === 'player' && <p className="card muted">전적을 불러오는 중이에요…</p>}
      {profile && (
        <ProfileView profile={profile} onBack={search && search.players.length > 1 ? () => setProfile(null) : null} onOpen={openPlayer} />
      )}
    </div>
  )
}

function SearchResults({ search, onOpen }: { search: GgstSearch; onOpen: (id: string) => void }) {
  return (
    <section className="card ggst-results" aria-labelledby="ggst-results-title">
      <div className="card-head">
        <h2 id="ggst-results-title">“{search.query}” 검색 결과</h2>
        <span className="badge subtle">{search.players.length}명</span>
      </div>
      {search.players.length === 0 ? (
        <p className="muted">찾는 플레이어가 없어요. 닉네임을 다시 확인해 주세요.</p>
      ) : (
        <ul className="ggst-player-list">
          {search.players.map((player) => (
            <li key={player.id}>
              <button type="button" className="ggst-player" onClick={() => onOpen(player.id)}>
                <span className="ggst-player-name">{player.name}</span>
                <span className="ggst-player-chars">
                  {player.characters.slice(0, 3).map((character) => (
                    <span key={character.code} className="ggst-player-char">
                      {character.name} <RankBadge rank={character.rank} />
                    </span>
                  ))}
                  {player.characters.length > 3 && <span className="muted">외 {player.characters.length - 3}캐릭터</span>}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {search.players.length >= 20 && <p className="hint">결과가 많아서 20명까지만 보여 줘요. 닉네임을 더 길게 넣어 보세요.</p>}
    </section>
  )
}

interface ProfileProps {
  profile: GgstProfile
  onBack: (() => void) | null
  onOpen: (id: string) => void
}

function ProfileView({ profile, onBack, onOpen }: ProfileProps) {
  const detailed = profile.characters.filter((character) => character.detail || character.detailFailed)
  const others = profile.characters.filter((character) => !character.detail && !character.detailFailed)
  const main = profile.characters[0]
  return (
    <section className="results ggst-profile" aria-label={`${profile.name} 전적`}>
      {onBack && (
        <button type="button" className="ghost small ggst-back" onClick={onBack}>
          ← 검색 결과로
        </button>
      )}
      <section className="card ggst-head">
        <div className="card-head">
          <h2>{profile.name}</h2>
          {profile.platform && <span className="badge subtle">{PLATFORM[profile.platform] ?? profile.platform}</span>}
        </div>
        <dl className="stats ggst-head-stats">
          {profile.globalRank && (
            <div>
              <dt>전체 순위</dt>
              <dd>{count.format(profile.globalRank)}위</dd>
            </div>
          )}
          {main && (
            <div>
              <dt>최고 캐릭터</dt>
              <dd>
                {main.name} <RankBadge rank={main.rank} legend={main.legend} />
              </dd>
            </div>
          )}
          <div>
            <dt>최근 {profile.weeks}주</dt>
            <dd>
              {profile.games > 0 ? (
                <>
                  <b className={rateTone(profile.wins, profile.games)}>{winRate(profile.wins, profile.games)}</b>{' '}
                  <span className="sub">
                    {count.format(profile.wins)}승 {count.format(profile.games - profile.wins)}패
                  </span>
                </>
              ) : (
                <span className="muted">랭크 매치 기록 없음</span>
              )}
            </dd>
          </div>
        </dl>
        {profile.tags.length > 0 && (
          <p className="ggst-tags">
            {profile.tags.map((tag) => (
              <span key={tag} className="ggst-tag">
                {tag}
              </span>
            ))}
          </p>
        )}
        {profile.status && profile.status !== 'Public' && <p className="hint">puddle.farm 표시: {profile.status}</p>}
        <p className="hint">
          {checkedLabel(profile.checkedAt)} ·{' '}
          <a href={`https://puddle.farm/ggst/player/${profile.id}`} target="_blank" rel="noreferrer">
            puddle.farm에서 더 보기
          </a>
        </p>
      </section>

      {profile.characters.length === 0 && <p className="card muted">랭크 기록이 있는 캐릭터가 없어요.</p>}

      <div className="ggst-characters">
        {detailed.map((character) => (
          <CharacterCard key={character.code} character={character} weeks={profile.weeks} onOpen={onOpen} />
        ))}
      </div>

      {others.length > 0 && (
        <section className="card ggst-others" aria-labelledby="ggst-others-title">
          <h2 id="ggst-others-title">다른 캐릭터</h2>
          <ul>
            {others.map((character) => (
              <li key={character.code}>
                <span>{character.name}</span> <RankBadge rank={character.rank} legend={character.legend} />{' '}
                <span className="muted">{points(character.rank)}</span>
              </li>
            ))}
          </ul>
          <p className="hint">레이팅이 높은 캐릭터 {detailed.length}개만 승률과 전적을 자세히 보여 줘요.</p>
        </section>
      )}
    </section>
  )
}

function CharacterCard({ character, weeks, onOpen }: { character: GgstCharacterStats; weeks: number; onOpen: (id: string) => void }) {
  const detail = character.detail
  return (
    <article className="card ggst-character" aria-labelledby={`ggst-char-${character.code}`}>
      <div className="card-head">
        <h3 id={`ggst-char-${character.code}`}>{character.name}</h3>
        <RankBadge rank={character.rank} legend={character.legend} />
      </div>
      <p className="ggst-points">
        {points(character.rank)}
        {character.characterRank && <> · 캐릭터 {count.format(character.characterRank)}위</>}
      </p>
      {character.detailFailed && <p className="muted">이 캐릭터 전적은 지금 받지 못했어요. 잠시 후 다시 시도해 주세요.</p>}
      {detail && detail.games === 0 && <p className="muted">최근 {weeks}주 동안 랭크 매치 기록이 없어요.</p>}
      {detail && detail.games > 0 && (
        <>
          <div className="ggst-winrate">
            <b className={rateTone(detail.wins, detail.games)}>{winRate(detail.wins, detail.games)}</b>
            <span className="muted">
              최근 {weeks}주 {count.format(detail.wins)}승 {count.format(detail.games - detail.wins)}패
            </span>
          </div>
          <div className="ggst-bar" aria-hidden="true">
            <span style={{ width: `${(detail.wins / detail.games) * 100}%` }} />
          </div>
          <Matchups matchups={detail.matchups} />
        </>
      )}
      {detail && detail.recent.length > 0 && <RecentMatches matches={detail.recent} onOpen={onOpen} />}
    </article>
  )
}

function Matchups({ matchups }: { matchups: GgstMatchup[] }) {
  const counted = matchups.filter((matchup) => matchup.games >= MIN_MATCHUP_GAMES)
  const byRate = [...counted].sort((a, b) => b.wins / b.games - a.wins / a.games || b.games - a.games)
  const best = byRate[0]
  const worst = byRate.length > 1 ? byRate[byRate.length - 1] : undefined
  return (
    <>
      {best && (
        <p className="ggst-highlights">
          <span>
            강한 상대 <b>{best.name}</b> <span className={rateTone(best.wins, best.games)}>{winRate(best.wins, best.games)}</span>
          </span>
          {worst && worst !== best && (
            <span>
              약한 상대 <b>{worst.name}</b> <span className={rateTone(worst.wins, worst.games)}>{winRate(worst.wins, worst.games)}</span>
            </span>
          )}
        </p>
      )}
      <details className="ggst-details">
        <summary>상대 캐릭터별 전적 ({matchups.length})</summary>
        <table className="ggst-table">
          <thead>
            <tr>
              <th scope="col">상대</th>
              <th scope="col">경기</th>
              <th scope="col">승률</th>
            </tr>
          </thead>
          <tbody>
            {matchups.map((matchup) => (
              <tr key={matchup.code}>
                <th scope="row">{matchup.name}</th>
                <td>{count.format(matchup.games)}</td>
                <td className={rateTone(matchup.wins, matchup.games)}>{winRate(matchup.wins, matchup.games)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </>
  )
}

function RecentMatches({ matches, onOpen }: { matches: GgstMatch[]; onOpen: (id: string) => void }) {
  return (
    <details className="ggst-details" open>
      <summary>최근 경기 ({matches.length})</summary>
      <ol className="ggst-recent">
        {matches.map((match, index) => (
          <li key={`${match.at}-${match.opponentId}-${index}`}>
            <span className={match.win ? 'ggst-result win' : 'ggst-result loss'}>{match.win ? '승' : '패'}</span>
            <span className="ggst-opponent">
              {match.opponentId ? (
                <button type="button" className="ggst-link" onClick={() => onOpen(match.opponentId!)}>
                  {match.opponentName || '이름 없음'}
                </button>
              ) : (
                <span>{match.opponentName || '이름 없음'}</span>
              )}
              <span className="muted"> · {match.opponentCharacter}</span>
            </span>
            <RankBadge rank={match.opponentRank} legend={match.opponentLegend} />
            <time className="ggst-time muted" dateTime={match.at ?? undefined}>
              {matchTime(match.at)}
            </time>
          </li>
        ))}
      </ol>
    </details>
  )
}
