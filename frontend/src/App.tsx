import { useCallback, useEffect, useRef, useState } from 'react'
import {
  deleteSaved,
  fetchComment,
  fetchDemo,
  fetchGames,
  importFile,
  lookupUid,
  saveJob,
  startAnalysis,
  waitForJob,
} from './api'
import { AiComment } from './components/AiComment'
import { BannerCard } from './components/BannerCard'
import { GameSwitcher } from './components/GameSwitcher'
import { HistoryPanel } from './components/HistoryPanel'
import { InputPanel } from './components/InputPanel'
import { ProfileCard } from './components/ProfileCard'
import { ProgressCard } from './components/ProgressCard'
import { SavePanel } from './components/SavePanel'
import { SummaryCard } from './components/SummaryCard'
import { grade, percent } from './format'
import { isGameSlug } from './games'
import { useIconIndex } from './icons'
import type {
  AnalysisReport,
  FetchProgress,
  GameInfo,
  GameSlug,
  GeneratedComment,
  JobView,
  PlayerView,
  ResultSource,
} from './types'

const STORAGE_KEY = 'warpluck.game'

function initialGame(): GameSlug {
  const hash = window.location.hash.slice(1)
  if (isGameSlug(hash)) return hash
  try {
    const stored = localStorage.getItem(STORAGE_KEY)
    if (stored && isGameSlug(stored)) return stored
  } catch {
    // 저장소를 못 쓰는 환경이면 기본값
  }
  return 'genshin'
}

export default function App() {
  const [games, setGames] = useState<GameInfo[]>([])
  const [gamesError, setGamesError] = useState<string | null>(null)
  const [slug, setSlug] = useState<GameSlug>(initialGame)
  const [busy, setBusy] = useState(false)
  const [progress, setProgress] = useState<FetchProgress | null>(null)
  const [fetching, setFetching] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [report, setReport] = useState<AnalysisReport | null>(null)
  const [source, setSource] = useState<ResultSource | null>(null)
  const [comment, setComment] = useState<GeneratedComment | null>(null)
  const [commentLoading, setCommentLoading] = useState(false)
  const [commentError, setCommentError] = useState<string | null>(null)
  /** 결과 화면: 운 분석 또는 기록 목록 */
  const [view, setView] = useState<'luck' | 'history'>('luck')
  /** UID로 본 공개 프로필 (기록이 없는 UID도 프로필은 보여준다) */
  const [lookup, setLookup] = useState<{ uid: string; player: PlayerView } | null>(null)
  // 게임을 바꾸면 이전 요청의 결과가 늦게 와도 무시한다
  const generation = useRef(0)

  useEffect(() => {
    fetchGames()
      .then(setGames)
      .catch((e: Error) => setGamesError(e.message))
  }, [])

  useEffect(() => {
    document.documentElement.dataset.game = slug
    if (window.location.hash.slice(1) !== slug) history.replaceState(null, '', `#${slug}`)
    try {
      localStorage.setItem(STORAGE_KEY, slug)
    } catch {
      // 무시
    }
  }, [slug])

  const game = games.find((candidate) => candidate.slug === slug)
  const icons = useIconIndex(slug)

  // 주소의 #게임 이 바뀌면 (링크, 뒤로 가기) 그 게임으로 바꾼다
  const selectGameRef = useRef<(next: GameSlug) => void>(() => {})
  const slugRef = useRef(slug)
  slugRef.current = slug
  useEffect(() => {
    const onHashChange = () => {
      const next = window.location.hash.slice(1)
      if (isGameSlug(next)) {
        selectGameRef.current(next)
      } else {
        // 모르는 값(#nope 등)은 지금 게임으로 바꿔 둔다: 뒤로 가기가 엉뚱한 주소에 멈추지 않게
        history.replaceState(null, '', `#${slugRef.current}`)
      }
    }
    window.addEventListener('hashchange', onHashChange)
    return () => window.removeEventListener('hashchange', onHashChange)
  }, [])

  const selectGame = (next: GameSlug) => {
    if (next === slug) return
    // 진행 중이던 요청의 결과는 버린다 (주소의 #게임 이 바뀌면 불러오는 중에도 여기로 온다)
    generation.current++
    setSlug(next)
    setBusy(false)
    setFetching(false)
    setProgress(null)
    setReport(null)
    setSource(null)
    setLookup(null)
    setError(null)
    setComment(null)
    setCommentError(null)
    setCommentLoading(false)
  }

  selectGameRef.current = selectGame

  const showReport = useCallback(async (result: AnalysisReport, resultSource: ResultSource, token: number) => {
    setReport(result)
    setSource(resultSource)
    setCommentLoading(true)
    try {
      const generated = await fetchComment(result.summary)
      if (generation.current === token) setComment(generated)
    } catch (e) {
      if (generation.current === token) setCommentError((e as Error).message)
    } finally {
      if (generation.current === token) setCommentLoading(false)
    }
  }, [])

  /** 새 분석을 시작할 때 화면을 비우고, 끝나면 결과와 AI 코멘트를 차례로 보여준다 */
  const run = async (load: (token: number) => Promise<[AnalysisReport, ResultSource] | null>) => {
    const token = ++generation.current
    setBusy(true)
    setError(null)
    setComment(null)
    setCommentError(null)
    setReport(null)
    setSource(null)
    setLookup(null)
    try {
      const result = await load(token)
      if (generation.current !== token || !result) return
      setBusy(false)
      await showReport(result[0], result[1], token)
    } catch (e) {
      if (generation.current === token) setError((e as Error).message)
    } finally {
      if (generation.current === token) {
        setBusy(false)
        setFetching(false)
      }
    }
  }

  const analyzeUrl = (url: string, fullHistory: boolean) =>
    run(async (token) => {
      const current = () => generation.current === token
      const started = await startAnalysis(slug, url, fullHistory)
      if (!current()) return null
      setFetching(true)
      setProgress(started.progress)
      const job = await waitForJob(
        started.id,
        (latest) => {
          if (current()) setProgress(latest.progress)
        },
        current,
      )
      if (!current()) return null
      setFetching(false)
      if (job.status === 'FAILED' || !job.report) throw new Error(job.error?.detail ?? '분석에 실패했어요.')
      return [job.report, { kind: 'url', job }]
    })

  const viewUid = (uid: string) =>
    run(async (token) => {
      const player = await lookupUid(slug, uid)
      if (generation.current !== token) return null
      setLookup({ uid, player })
      return player.report ? [player.report, { kind: 'uid', player, uid }] : null
    })

  const analyzeFile = (file: File, fullHistory: boolean) =>
    run(async () => [await importFile(slug, file, fullHistory), { kind: 'file' }])

  const analyzeDemo = () => run(async () => [await fetchDemo(slug), { kind: 'demo' }])

  const updateSaved = async (action: (id: string) => Promise<JobView>) => {
    if (source?.kind !== 'url') return
    setBusy(true)
    setError(null)
    try {
      const job = await action(source.job.id)
      setSource({ kind: 'url', job })
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const scoredPools = report?.pools.filter((pool) => pool.totalPulls > 0) ?? []

  return (
    <div className="page">
      <header className="hero">
        <p className="eyebrow">호요버스 게임 뽑기 운 분석기</p>
        <h1>워프럭</h1>
        <p className="lead">
          내 뽑기 기록으로 최고 등급 운이 같은 만큼 뽑은 유저 중 상위 몇 %인지 확률 모델로 계산하고, AI가 결과를 해설해 줘요.
        </p>
      </header>

      <GameSwitcher games={games} selected={slug} disabled={busy} onSelect={selectGame} />

      {gamesError && (
        <p className="card error" role="alert">
          {gamesError}
        </p>
      )}

      {game && (
        <InputPanel
          key={slug}
          game={game}
          busy={busy}
          onUrl={analyzeUrl}
          onUid={viewUid}
          onFile={analyzeFile}
          onDemo={analyzeDemo}
        />
      )}

      {error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}

      {fetching && game && <ProgressCard banners={game.banners} progress={progress} />}

      {lookup && game && (
        <ProfileCard game={game} uid={lookup.uid} profile={lookup.player.profile} hasRecords={lookup.player.report !== null} />
      )}

      {report && game && source && (
        <main className="results">
          <SummaryCard game={game} report={report} />
          <SavePanel
            game={game}
            source={source}
            busy={busy}
            onSave={() => updateSaved(saveJob)}
            onDelete={() => updateSaved(deleteSaved)}
          />
          <AiComment comment={comment} loading={commentLoading} error={commentError} />

          {scoredPools.length > 0 && (
            <div className="view-switch" role="group" aria-label="결과 보기 방식">
              <button type="button" aria-pressed={view === 'luck'} onClick={() => setView('luck')}>
                운 분석
              </button>
              <button type="button" aria-pressed={view === 'history'} onClick={() => setView('history')}>
                {game.pullTerm} 기록
              </button>
            </div>
          )}

          {view === 'history' && scoredPools.length > 0 && (
            <HistoryPanel key={`${slug}-${report.recordCount}-${report.pools.length}`} game={game} pools={scoredPools} icons={icons} />
          )}

          {view === 'luck' && scoredPools.length > 1 && (
            <nav className="banner-index" aria-label="배너별 결과로 이동">
              {scoredPools.map((pool) => (
                <a key={pool.banner} href={`#banner-${pool.banner}`} onClick={(event) => {
                  event.preventDefault()
                  document.getElementById(`banner-${pool.banner}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
                }}>
                  <span>{pool.label}</span>
                  {pool.luck ? (
                    <b className={grade(pool.luck.topPercent).tone}>{percent(pool.luck.topPercent)}</b>
                  ) : (
                    <b className="muted">–</b>
                  )}
                </a>
              ))}
            </nav>
          )}

          {view === 'luck' && (
            <div className="banner-grid">
              {scoredPools.map((pool) => (
                <BannerCard
                  key={pool.banner}
                  game={game}
                  info={game.banners.find((b) => b.key === pool.banner)}
                  report={pool}
                  icons={icons}
                />
              ))}
            </div>
          )}
          {scoredPools.length === 0 && <p className="card muted">불러온 {game.pullTerm} 기록이 없어요.</p>}
        </main>
      )}

      <footer className="footer">
        <p>
          상위 %는 나와 같은 횟수를 뽑은 유저 중 최고 등급을 더 많이, 또는 같은 개수를 더 빨리 얻은 사람의 비율이에요. 종합은
          배너별 결과를 뽑은 횟수만큼 가중해 합쳤어요. 기본 확률·천장은 게임 공지, 소프트 천장 구간은 커뮤니티 추정치를 썼어요.
        </p>
        <p>비공식 팬 사이트이며 HoYoverse와 관련이 없어요. 기록 URL은 저장하지 않고, UID 저장은 직접 고른 경우에만 해요.</p>
        <p>
          캐릭터·아이템 이미지의 저작권은 HoYoverse에 있어요. 아이콘은{' '}
          <a href="https://github.com/frzyc/genshin-optimizer" target="_blank" rel="noreferrer">
            genshin-optimizer
          </a>{' '}
          프로젝트의 자료를 줄여서 썼어요.
        </p>
      </footer>
    </div>
  )
}
