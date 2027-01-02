import { useCallback, useEffect, useRef, useState, type MouseEvent } from 'react'
import {
  claimJob,
  deleteSaved,
  fetchComment,
  fetchDemo,
  fetchGames,
  importFile,
  linkJobs,
  lookupUid,
  saveJob,
  setListing,
  startAnalysis,
  unclaimJob,
  unlinkJob,
  waitForJob,
} from './api'
import { BLUE_ARCHIVE, ETERNAL_RETURN, SILVER_PALACE, SILVER_PALACE_PLAN, TRICKCAL, GAME_ORDER, gameName, isExtraGame, isGameSlug, isSiteGame, SITE_GAME_ORDER, WALLET, type ExtraGame } from './games'
import { emptyEntry, HOYO_GAMES, hoyoLinksIn, type BatchEntry } from './batch'
import { AiComment } from './components/AiComment'
import { BannerCard } from './components/BannerCard'
import { BatchCard } from './components/BatchCard'
import { PageMain } from './components/ErrorBoundary'
import {
  AccountPanel,
  BroadcastsPanel,
  ChangelogPanel,
  ChecklistPanel,
  CodesPanel,
  ComparePanel,
  FuturesPanel,
  GgstNewsPanel,
  GgstPanel,
  HistoryPanel,
  LimbusPanel,
  LostArkNewsPanel,
  MapleNewsPanel,
  IncomePanel,
  MesoPlanPanel,
  PartyPanel,
  PlanPanel,
  PrivacyPanel,
  PyroxenePlan,
  RecruitmentCalculator,
  ShareCard,
  SilverPalaceLuck,
  SilverPalaceRewards,
  TrickcalPlan,
  StarforceLuckPanel,
  StarforcePanel,
  StatsPanel,
  TodayPanel,
  onIntent,
  preloadPanels,
  preloadResults,
} from './panels'
import { InstallLine } from './components/InstallHint'
import { GameSelect } from './components/GameSelect'
import { GameSwitcher } from './components/GameSwitcher'
import { hasPage, homePage, isGeneralPage, PageNav, pageHash, pageTitle, type Page } from './components/Navigation'
import { InputPanel } from './components/InputPanel'
import { LoginButton, LoginFootLink } from './components/LoginButton'
import { LoginNotice } from './components/LoginNotice'
import { ProfileCard } from './components/ProfileCard'
import { ProgressCard } from './components/ProgressCard'
import { SavePanel } from './components/SavePanel'
import { SummaryCard } from './components/SummaryCard'
import { ThemeToggle } from './components/ThemeToggle'
import { grade, josa, percent } from './format'
import { useIconIndex } from './icons'
import { openTarget } from './install'
import { rememberInvite } from './partyInvite'
import { loginResult, refreshAccount, startAuth, useAuth } from './account'
import { useTheme } from './theme'
import { newsByPage, totalNews } from './news'
import { useNews } from './useNews'
import type {
  AnalysisReport,
  FetchProgress,
  GameInfo,
  GameSlug,
  GeneratedComment,
  JobView,
  PlayerView,
  ResultSource,
  SiteGame,
} from './types'

/** 마지막으로 본 게임 탭 (블루 아카이브·길티기어 포함) */
const STORAGE_KEY = 'warpluck.game'
/** 마지막으로 본 기록을 불러오는 게임 (블루 아카이브·길티기어에서 다른 게임으로 돌아갈 때 쓴다) */
const RECORD_GAME_KEY = 'warpluck.recordGame'

/** 주소의 #게임, #게임/records, #게임/codes, #게임/broadcasts, #게임/checklist, #게임/updates, #게임/privacy, #bluearchive/futures 를 읽는다. 모르는 값이면 null */
function parseHash(): { game: SiteGame; page: Page } | null {
  const [game, page, ...rest] = window.location.hash.slice(1).split('/')
  // 보스 파티의 초대 링크: 초대값은 따로 기억하고 보스 파티 화면을 연다
  if (isSiteGame(game) && page === 'party' && rest.length === 1 && rememberInvite(rest[0])) return { game, page }
  if (!isSiteGame(game) || rest.length > 0) return null
  if (page === undefined) return { game, page: homePage(game) }
  return (page === 'records' || page === 'compare' || page === 'plan' || page === 'income' || page === 'starforce' || page === 'starluck' || page === 'meso' || page === 'party' || page === 'codes' || page === 'futures' || page === 'broadcasts' || page === 'today' || page === 'checklist' || page === 'updates' || page === 'privacy' || page === 'account' || page === 'news') &&
    hasPage(game, page)
    ? { game, page }
    : null
}

/** 홈 화면 아이콘의 바로 가기(/?open=today 등)로 열었을 때의 화면. 그 게임에 없는 화면(길티기어의 리딤코드 등)이면 null */
function openedPage(game: SiteGame): Page | null {
  const target = openTarget()
  return target && hasPage(game, target) ? target : null
}

function stored(key: string): string | null {
  try {
    return localStorage.getItem(key)
  } catch {
    // 저장소를 못 쓰는 환경이면 기본값
    return null
  }
}

function initialSite(): SiteGame {
  const parsed = parseHash()
  if (parsed) return parsed.game
  const saved = stored(STORAGE_KEY)
  return saved && isSiteGame(saved) ? saved : 'genshin'
}

/** 기록을 불러오는 게임: 블루 아카이브·길티기어로 시작하면 마지막으로 본 기록 게임 */
function initialRecordGame(site: SiteGame): GameSlug {
  if (!isExtraGame(site)) return site
  const saved = stored(RECORD_GAME_KEY)
  return saved && isGameSlug(saved) ? saved : 'genshin'
}

export default function App() {
  const [games, setGames] = useState<GameInfo[]>([])
  const [gamesError, setGamesError] = useState<string | null>(null)
  const [startSite] = useState(initialSite)
  /** 기록을 불러오는 게임. 블루 아카이브·길티기어를 보는 동안에도 마지막 게임을 기억해 둔다 */
  const [slug, setSlug] = useState<GameSlug>(() => initialRecordGame(startSite))
  /** 블루 아카이브·길티기어는 기록 API가 없어서 기록 화면과 따로 그린다. 기록을 불러오는 게임을 보는 중이면 null */
  const [extra, setExtra] = useState<ExtraGame | null>(isExtraGame(startSite) ? startSite : null)
  const blueArchive = extra === BLUE_ARCHIVE.slug
  const shown: SiteGame = extra ?? slug
  const [busy, setBusy] = useState(false)
  const [progress, setProgress] = useState<FetchProgress | null>(null)
  const [fetching, setFetching] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [report, setReport] = useState<AnalysisReport | null>(null)
  const [source, setSource] = useState<ResultSource | null>(null)
  const [comment, setComment] = useState<GeneratedComment | null>(null)
  const [commentLoading, setCommentLoading] = useState(false)
  const [commentError, setCommentError] = useState<string | null>(null)
  /** 운 분석(메인) 또는 가챠 기록. 불러온 결과는 두 화면이 같이 쓴다 */
  const [page, setPage] = useState<Page>(() => parseHash()?.page ?? openedPage(startSite) ?? homePage(startSite))
  // 리딤코드·쿠폰, 특별방송, 림버스 우편 보상 중 이 브라우저에서 아직 안 본 것
  const news = useNews(shown, page)
  const [theme, toggleTheme] = useTheme()
  // 디스코드로 로그인했는지 (사이트를 열 때 한 번 서버에 묻는다)
  const auth = useAuth()
  useEffect(() => {
    startAuth()
  }, [])
  /** 디스코드에서 로그인하고 돌아왔을 때의 결과 안내 (닫으면 없어진다) */
  const [loginNotice, setLoginNotice] = useState(loginResult)
  /** UID로 본 공개 프로필 (기록이 없는 UID도 프로필은 보여준다) */
  const [lookup, setLookup] = useState<{ uid: string; player: PlayerView } | null>(null)
  /** 호요버스 게임 여러 개를 한 번에 불러온 결과. 게임을 바꿔도 남아서, 그 게임 결과를 다시 받지 않고 보여 준다 */
  const [batch, setBatch] = useState<BatchEntry[] | null>(null)
  // 게임을 바꾸면 이전 요청의 결과가 늦게 와도 무시한다
  const generation = useRef(0)

  // 첫 화면이 뜬 뒤 쉬는 틈에 이 게임의 다른 화면 조각을 미리 받아 둔다 (게임을 바꾸면 그 게임 것을)
  useEffect(() => {
    preloadPanels(shown)
  }, [shown])

  // 결과가 있어야 보이는 조각(공유 카드·기록 통계·기록 목록)은 분석을 시작했을 때 받는다 (아이콘 목록을 받는 때와 같다)
  const wantResults = busy || report !== null
  useEffect(() => {
    if (wantResults) preloadResults(shown)
  }, [shown, wantResults])

  useEffect(() => {
    fetchGames()
      .then(setGames)
      .catch((e: Error) => setGamesError(e.message))
  }, [])

  useEffect(() => {
    document.documentElement.dataset.game = shown
    try {
      localStorage.setItem(STORAGE_KEY, shown)
      localStorage.setItem(RECORD_GAME_KEY, slug)
    } catch {
      // 무시
    }
  }, [shown, slug])

  useEffect(() => {
    document.title = pageTitle(shown, gameName(shown), page)
  }, [shown, page])

  useEffect(() => {
    const hash = pageHash(shown, page)
    // 바로 가기로 열었으면 물음표 뒤(?open=)는 지운다: 새로 고치거나 주소를 복사해도 지금 화면 그대로
    // 로그인하고 돌아온 표시(?login=)도 같이 지운다
    if (openTarget() || loginResult()) history.replaceState(null, '', window.location.pathname + hash)
    else if (window.location.hash !== hash) history.replaceState(null, '', hash)
  }, [shown, page])

  // 메뉴로 화면을 바꾸면, 불러온 결과가 있으면 결과로, 없으면 맨 위로 간다 (처음 열 때는 그대로)
  const pageShown = useRef(false)
  useEffect(() => {
    if (!pageShown.current) {
      pageShown.current = true
      return
    }
    const results = document.querySelector('.results')
    if (results) results.scrollIntoView({ block: 'start' })
    else window.scrollTo({ top: 0 })
  }, [page])

  const game = games.find((candidate) => candidate.slug === slug)
  // 아이콘 목록은 분석을 시작하거나 결과가 있을 때만 받는다 (결과를 기다리는 동안 미리 받아 둔다)
  const icons = useIconIndex(slug, extra === null && (busy || report !== null))

  // 주소가 바뀌면 (메뉴 링크, 뒤로 가기) 그 게임·화면으로 바꾼다
  const selectSiteRef = useRef<(next: SiteGame) => void>(() => {})
  const locationRef = useRef({ slug: shown, page })
  locationRef.current = { slug: shown, page }
  useEffect(() => {
    const onHashChange = () => {
      const next = parseHash()
      if (next) {
        selectSiteRef.current(next.game)
        setPage(next.page)
        // 이미 보고 있는 화면으로 온 초대 링크도 주소에서 초대값을 뗀다
        if (window.location.hash !== pageHash(next.game, next.page)) history.replaceState(null, '', pageHash(next.game, next.page))
      } else {
        // 모르는 값(#nope 등)은 지금 화면으로 바꿔 둔다: 뒤로 가기가 엉뚱한 주소에 멈추지 않게
        history.replaceState(null, '', pageHash(locationRef.current.slug, locationRef.current.page))
      }
    }
    window.addEventListener('hashchange', onHashChange)
    return () => window.removeEventListener('hashchange', onHashChange)
  }, [])

  /** 진행 중이던 요청의 결과는 버리고 처음 화면으로 */
  const clearResults = () => {
    generation.current++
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

  /** force: 블루 아카이브·길티기어에서 돌아올 때는 같은 게임이어도 받아 둔 결과를 다시 보여 준다 */
  const selectGame = (next: GameSlug, force = false) => {
    if (next === slug && !force) return
    // 주소의 #게임 이 바뀌면 불러오는 중에도 여기로 온다
    clearResults()
    setSlug(next)
    // 한 번에 불러온 게임이면 받아 둔 결과를 바로 보여 준다 (URL로 불러왔으면 그 작업, 이어진 UID로 봤으면 그 UID 결과)
    const loaded = batch?.find((entry) => entry.game === next && entry.status === 'done')
    if (loaded?.job?.report) void showReport(loaded.job.report, { kind: 'url', job: loaded.job }, generation.current)
    if (loaded?.player?.report && loaded.uid) {
      setLookup({ uid: loaded.uid, player: loaded.player })
      void showReport(loaded.player.report, { kind: 'uid', player: loaded.player, uid: loaded.uid }, generation.current)
    }
  }

  /** 게임 탭: 블루 아카이브·길티기어와 기록을 불러오는 게임 사이를 오간다. 그 게임에 없는 화면이면 첫 화면으로 */
  const selectSite = (next: SiteGame) => {
    const keepPage = (current: Page) => (hasPage(next, current) ? current : homePage(next))
    if (isExtraGame(next)) {
      if (extra === next) return
      clearResults()
      setExtra(next)
      setPage(keepPage)
      return
    }
    setPage(keepPage)
    if (extra) {
      setExtra(null)
      selectGame(next, true)
      return
    }
    selectGame(next)
  }

  selectSiteRef.current = selectSite

  /**
   * 로고: 지금 게임의 운 분석 첫 화면으로. 주소는 직접 새 항목으로 쌓는다: 링크 이동에 맡기면 화면을 먼저 바꾸는 사이
   * 주소가 replaceState로 바뀌어서, 링크 이동이 같은 주소로 끝나 뒤로 가기가 가챠 기록으로 돌아가지 못한다
   */
  const goHome = (event: MouseEvent<HTMLAnchorElement>) => {
    // 새 탭·새 창으로 열기는 브라우저에 맡긴다
    if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    const hash = pageHash(shown, homePage(shown))
    if (window.location.hash !== hash) history.pushState(null, '', hash)
    clearResults()
    setBatch(null)
    setPage(homePage(shown))
    window.scrollTo({ top: 0 })
  }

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
    setBatch(null)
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

  const analyzeUrl = (url: string, fullHistory: boolean) => {
    const links = HOYO_GAMES.includes(slug) ? hoyoLinksIn(url) : []
    return links.length > 1 ? analyzeBatch(links, fullHistory) : analyzeOne(url, fullHistory)
  }

  const analyzeOne = (url: string, fullHistory: boolean) =>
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

  /**
   * 게임마다 그 게임 URL로 작업을 동시에 돌린다 (게임마다 기록 서버가 달라서 서로 막지 않는다). 한 게임이 실패해도
   * 나머지는 계속한다. 다 끝나면 지금 게임 결과를, 지금 게임이 없거나 실패했으면 처음 끝난 게임 결과를 보여 준다
   */
  const analyzeBatch = (links: { game: GameSlug; url: string }[], fullHistory: boolean) =>
    run(async (token) => {
      const current = () => generation.current === token
      const update = (game: GameSlug, change: Partial<BatchEntry>) => {
        if (current()) setBatch((entries) => entries?.map((entry) => (entry.game === game ? { ...entry, ...change } : entry)) ?? null)
      }
      setBatch(links.map(({ game }) => emptyEntry(game)))
      const jobs = await Promise.all(
        links.map(async ({ game, url }): Promise<JobView | null> => {
          try {
            // "첫 뽑기부터 기록이 다 있어요"는 지금 게임 문구라 그 게임에만 쓴다 (보관 기간이 게임마다 다르다)
            const started = await startAnalysis(game, url, game === slug && fullHistory)
            update(game, { progress: started.progress })
            const job = await waitForJob(started.id, (latest) => update(game, { progress: latest.progress }), current)
            if (job.status === 'FAILED' || !job.report) {
              update(game, { status: 'failed', error: job.error?.detail ?? '분석에 실패했어요.' })
              return null
            }
            update(game, { status: 'done', job })
            return job
          } catch (e) {
            update(game, { status: 'failed', error: (e as Error).message })
            return null
          }
        }),
      )
      if (!current()) return null
      const shown = jobs.find((job) => job?.game === slug) ?? jobs.find((job) => job !== null)
      if (!shown?.report) return null
      // 결과는 비어 있으니 clearResults 없이 게임만 바꾼다 (이 작업의 token이 그대로 살아 있어야 결과를 보여 준다)
      if (shown.game !== slug) setSlug(shown.game)
      return [shown.report, { kind: 'url', job: shown }]
    })

  /** 작업의 새 상태를 목록과(보고 있으면) 저장 칸에 반영한다 */
  const applyJob = (job: JobView, token: number) => {
    setBatch((entries) => entries?.map((entry) => (entry.job?.id === job.id ? { ...entry, job, saveError: null } : entry)) ?? null)
    if (generation.current === token) {
      setSource((shown) => (shown?.kind === 'url' && shown.job.id === job.id ? { kind: 'url', job } : shown))
    }
  }

  /**
   * 한 번에 불러온 게임 중 아직 저장하지 않은 게임을 차례로 UID로 저장한다.
   * link면 저장된 게임들(이번에 저장한 것과 이미 저장돼 있던 것)을 서로 잇는다
   */
  const saveAll = async (link: boolean) => {
    const entries = batch ?? []
    const targets = entries.flatMap((entry) => (entry.status === 'done' && entry.job?.savable && !entry.job.saved ? [entry.job] : []))
    const savedIds = entries.flatMap((entry) => (entry.job?.saved ? [entry.job.id] : []))
    const token = generation.current
    setBusy(true)
    setError(null)
    for (const target of targets) {
      try {
        const job = await saveJob(target.id)
        applyJob(job, token)
        savedIds.push(job.id)
      } catch (e) {
        const message = (e as Error).message
        setBatch((all) => all?.map((entry) => (entry.job?.id === target.id ? { ...entry, saveError: message } : entry)) ?? null)
      }
    }
    if (link && savedIds.length >= 2) await linkSaved(savedIds, token)
    // 로그인해 있으면 저장한 UID가 내 계정에 들어갔다: 목록을 다시 받는다
    refreshAccount()
    if (generation.current === token) setBusy(false)
  }

  /** 저장된 게임들을 잇는다. 이후에는 한 게임 UID만 넣어도 나머지 게임 결과를 같이 불러온다 */
  const linkSaved = async (ids: string[], token: number) => {
    try {
      for (const job of await linkJobs(ids)) applyJob(job, token)
    } catch (e) {
      if (generation.current === token) setError((e as Error).message)
    }
  }

  const linkAll = async () => {
    const token = generation.current
    setBusy(true)
    setError(null)
    await linkSaved((batch ?? []).flatMap((entry) => (entry.job?.saved ? [entry.job.id] : [])), token)
    if (generation.current === token) setBusy(false)
  }

  /** 이어 둔 게임들을 모두 푼다. 저장한 기록은 그대로다 */
  const unlinkAll = async () => {
    const token = generation.current
    setBusy(true)
    setError(null)
    try {
      for (const entry of batch ?? []) {
        if (entry.job?.saved) applyJob(await unlinkJob(entry.job.id), token)
      }
    } catch (e) {
      if (generation.current === token) setError((e as Error).message)
    } finally {
      if (generation.current === token) setBusy(false)
    }
  }

  /**
   * UID로 본다. 세 게임을 한 번에 불러와 이어 둔 계정이면, 이어진 다른 게임 UID도 같이 불러와서
   * 한 번에 불러왔을 때처럼 게임 이름으로 오갈 수 있게 한다 (게임마다 UID가 달라서 이어 둔 것만 알 수 있다)
   */
  const viewUid = (uid: string) =>
    run(async (token) => {
      const current = () => generation.current === token
      const player = await lookupUid(slug, uid)
      if (!current()) return null
      setLookup({ uid, player })
      const linked = player.report ? player.linked.filter((other) => other.game !== slug) : []
      if (linked.length > 0) {
        const update = (game: GameSlug, change: Partial<BatchEntry>) => {
          if (current()) setBatch((entries) => entries?.map((entry) => (entry.game === game ? { ...entry, ...change } : entry)) ?? null)
        }
        const games = [{ game: slug, uid }, ...linked]
        const order = (game: GameSlug) => GAME_ORDER.indexOf(game)
        setBatch(
          [...games]
            .sort((a, b) => order(a.game) - order(b.game))
            .map(({ game, uid: id }) => ({ ...emptyEntry(game), uid: id, ...(game === slug ? { status: 'done' as const, player } : {}) })),
        )
        await Promise.all(
          linked.map(async ({ game, uid: id }) => {
            try {
              const other = await lookupUid(game, id)
              if (other.report) update(game, { status: 'done', player: other })
              else update(game, { status: 'failed', error: '저장된 기록이 없어요.' })
            } catch (e) {
              update(game, { status: 'failed', error: (e as Error).message })
            }
          }),
        )
        if (!current()) return null
      }
      return player.report ? [player.report, { kind: 'uid', player, uid }] : null
    })

  const analyzeFile = (file: File, fullHistory: boolean) =>
    run(async () => [await importFile(slug, file, fullHistory), { kind: 'file' }])

  const analyzeDemo = () => run(async () => [await fetchDemo(slug), { kind: 'demo' }])

  const updateSaved = async (action: (id: string) => Promise<JobView>) => {
    if (source?.kind !== 'url') return
    // 저장 응답이 오기 전에 로고·게임 전환·새 분석으로 결과가 바뀌었으면 그 응답은 버린다
    const token = generation.current
    setBusy(true)
    setError(null)
    try {
      const job = await action(source.job.id)
      // 저장·삭제·넣기·빼기로 내 계정의 UID 목록이 바뀌었을 수 있다
      refreshAccount()
      // 한 번에 불러온 게임이면 그 목록의 저장 상태도 맞춘다
      setBatch((entries) => entries?.map((entry) => (entry.job?.id === job.id ? { ...entry, job, saveError: null } : entry)) ?? null)
      if (generation.current === token) setSource({ kind: 'url', job })
    } catch (e) {
      if (generation.current === token) setError((e as Error).message)
    } finally {
      if (generation.current === token) setBusy(false)
    }
  }

  const scoredPools = report?.pools.filter((pool) => pool.totalPulls > 0) ?? []
  const saveKey = source?.kind === 'url' ? source.job.id : 'uid'
  // 리딤코드·쿠폰, 가챠 기록, 특별방송 화면의 게임 탭에는 그 화면이 있는 게임만 둔다 (리딤코드에서는 길티기어, 가챠 기록에서는 블아·길티기어,
  // 특별방송에서는 길티기어·림버스가 빠진다). 사이드바 드롭다운은 늘 모든 게임
  const tabGames =
    page === 'codes' || page === 'records' || page === 'compare' || page === 'plan' || page === 'income' || page === 'broadcasts'
      ? SITE_GAME_ORDER.filter((game) => hasPage(game, page))
      : SITE_GAME_ORDER
  // 리딤코드·특별방송은 불러오는 중에도 다른 게임으로 바꿀 수 있다 (분석 결과와 상관없는 화면)
  const lockGames = busy && page !== 'codes' && page !== 'plan' && page !== 'income' && page !== 'broadcasts' && !isGeneralPage(page)
  const broadcasts = page === 'broadcasts'
  /** 업데이트 기록·개인정보 안내: 게임과 상관없는 화면이라 게임 탭을 감춘다 */
  const updates = page === 'updates'
  const privacy = page === 'privacy'
  const account = page === 'account'
  const checklist = page === 'checklist'
  const party = page === 'party'
  const today = page === 'today'
  const general = isGeneralPage(page)
  // 운 계산 방법·아이콘 출처는 운 분석·가챠 기록 화면에서만 (리딤코드·특별방송 화면 맨 아래까지 길어지지 않게)
  const luckPage = page === 'luck' || page === 'records'
  // 새 소식 꼬리표: 게임 고르기에는 게임마다 모두 합친 수, 메뉴에는 메뉴마다, 리딤코드·특별방송 화면의 게임 탭에는 그 화면 것만
  const gameNews = Object.fromEntries(SITE_GAME_ORDER.map((game) => [game, totalNews(news, game)])) as Partial<Record<SiteGame, number>>
  const tabKind = page === 'codes' ? 'codes' : page === 'broadcasts' ? 'broadcasts' : null
  const tabNews = tabKind
    ? (Object.fromEntries(SITE_GAME_ORDER.map((game) => [game, news[game]?.[tabKind] ?? 0])) as Partial<Record<SiteGame, number>>)
    : {}

  return (
    <div className="shell">
      {/* 넓은 화면에서는 왼쪽 사이드바, 좁은 화면에서는 같은 내용이 위쪽 머리글 한두 줄로 바뀐다 */}
      <aside className="sidebar">
        {/* 로고와 디스코드 로그인 단추를 한 줄에 */}
        <div className="sidebar-top">
          <a className="brand" href={pageHash(shown, homePage(shown))} onClick={goHome} aria-label="워프럭 처음 화면으로">
            워프럭
            <span className="brand-sub" aria-hidden="true">
              뽑기 운 기록부
            </span>
          </a>
          <LoginButton auth={auth} accountHash={pageHash(shown, 'account')} currentHash={pageHash(shown, page)} current={account} />
        </div>
        <GameSelect games={games} order={SITE_GAME_ORDER} selected={shown} disabled={lockGames} onSelect={selectSite} news={gameNews} />
        <PageNav game={shown} current={page} className="site-nav" news={newsByPage(news, shown)} />
        <ThemeToggle theme={theme} onToggle={toggleTheme} />
        <a className="sidebar-today" href={pageHash(shown, 'today')} aria-current={today ? 'page' : undefined}>
          오늘 한눈에
        </a>
        <a className="sidebar-checklist" href={pageHash(shown, 'checklist')} aria-current={checklist ? 'page' : undefined}>
          일퀘 체크
        </a>
        <a className="sidebar-party" href={pageHash(shown, 'party')} aria-current={party ? 'page' : undefined} {...onIntent(PartyPanel)}>
          보스 파티
        </a>
        {/* 잘 열지 않는 화면이라 조각을 미리 받지 않는다: 링크에 손을 대면 받기 시작한다 */}
        <a className="sidebar-updates" href={pageHash(shown, 'updates')} aria-current={updates ? 'page' : undefined} {...onIntent(ChangelogPanel)}>
          업데이트 기록
        </a>
        <a className="sidebar-privacy" href={pageHash(shown, 'privacy')} aria-current={privacy ? 'page' : undefined} {...onIntent(PrivacyPanel)}>
          개인정보·안내
        </a>
        <p className="sidebar-foot">원신·스타레일·젠레스·명조·블루 아카이브·길티기어·림버스·이터널 리턴·메이플스토리·실버 팰리스·트릭컬·로스트아크</p>
      </aside>

      <div className="main-col">

        <PageMain resetKey={`${shown}/${page}`}>
          {loginNotice && (auth.ready || loginNotice !== 'ok') && (
            <LoginNotice result={loginNotice} signedIn={auth.user !== null} name={auth.user?.name ?? null} onClose={() => setLoginNotice(null)} />
          )}
          {extra === null && page === 'luck' && (
            <div className="intro">
              <h1>뽑기 운 분석</h1>
              <p className="lead">같은 횟수를 뽑은 사람들 사이에서 내 최고 등급 운이 상위 몇 %인지 계산해요.</p>
            </div>
          )}
          {extra === null && page === 'records' && (
            <div className="intro">
              <h1>가챠 기록</h1>
              <p className="lead">배너마다 최고 등급과 그 아래 등급을 최신순으로 보여 줘요.</p>
            </div>
          )}
          {extra === null && page === 'compare' && (
            <div className="intro">
              <h1>운 비교</h1>
              <p className="lead">UID로 저장한 계정들을 골라, 누가 더 운이 좋았는지 나란히 봐요.</p>
            </div>
          )}
          {extra === null && page === 'plan' && (
            <div className="intro">
              <h1>뽑기 계획</h1>
              <p className="lead">지금 스택에서 몇 번 더 뽑으면 원하는 픽업을 얻을 수 있는지 확률로 봐요.</p>
            </div>
          )}
          {extra === null && page === 'income' && (
            <div className="intro">
              <h1>버전 재화</h1>
              <p className="lead">한 버전 동안 새로 얻을 수 있는 {josa(game ? WALLET[game.slug].currency : '재화', '과', '와')} 뽑기 횟수를, 월정액을 샀을 때와 안 샀을 때로 나눠 계산해요.</p>
            </div>
          )}
          {extra === null && page === 'codes' && (
            <div className="intro">
              <h1>리딤코드</h1>
              <p className="lead">지금 쓸 수 있는 코드예요. 만료된 코드는 알아서 빠져요.</p>
            </div>
          )}

          {blueArchive && page === 'luck' && (
            <div className="intro">
              <h1>모집 운 분석</h1>
              <p className="lead">모집 스택으로 내 모집 운을 계산해요. 한국 서버 11월 10일 모집 개편 기준이에요.</p>
            </div>
          )}
          {blueArchive && page === 'futures' && (
            <div className="intro">
              <h1>미래시</h1>
              <p className="lead">한국 서버에 열릴 모집과 이벤트 일정이에요.</p>
            </div>
          )}
          {blueArchive && page === 'plan' && (
            <div className="intro">
              <h1>청휘석 계획</h1>
              <p className="lead">가진 청휘석과 앞으로 모으는 청휘석으로, 다가오는 픽업 모집에서 천장(200스택)까지 갈 수 있는지 봐요.</p>
            </div>
          )}
          {blueArchive && page === 'codes' && (
            <div className="intro">
              <h1>쿠폰</h1>
              <p className="lead">공식 공지에 올라온 쿠폰 중 아직 쓸 수 있는 것들이에요. 기한이 지나면 빠져요.</p>
            </div>
          )}
          {updates && (
            <div className="intro">
              <h1>업데이트 기록</h1>
              <p className="lead">그동안 바뀐 것들이에요. 최근 것이 위에 있어요.</p>
            </div>
          )}
          {today && (
            <div className="intro">
              <h1>오늘 한눈에</h1>
              <p className="lead">여러 게임의 다가오는 마감과 시작을 날짜순으로 모았어요.</p>
            </div>
          )}
          {checklist && (
            <div className="intro">
              <h1>일퀘 체크</h1>
              <p className="lead">게임별 일일·주간·고난이도 콘텐츠 체크리스트예요. 초기화 시각이 지나면 비워져요.</p>
            </div>
          )}
          {party && (
            <div className="intro">
              <h1>보스 파티</h1>
              <p className="lead">같이 잡을 보스나 레이드를 친구와 정하고, 이번 주에 갈 것에 체크해요. 체크는 매주 저절로 비워져요.</p>
            </div>
          )}
          {account && (
            <div className="intro">
              <h1>내 계정</h1>
              <p className="lead">디스코드로 로그인하면 사용완료 체크와 저장한 UID를 계정에 두고 다른 기기에서도 볼 수 있어요.</p>
            </div>
          )}
          {privacy && (
            <div className="intro">
              <h1>개인정보·안내</h1>
              <p className="lead">무엇을 저장하고 어떻게 지우는지 적어 뒀어요.</p>
            </div>
          )}
          {broadcasts && (
            <div className="intro">
              <h1>특별방송</h1>
              <p className="lead">버전 특별방송 일정이에요. 방송이 시작되면 디스코드로도 알려요.</p>
            </div>
          )}
          {extra === 'ggst' && page === 'news' && (
            <div className="intro">
              <h1>새소식</h1>
              <p className="lead">아크 시스템 웍스가 스팀에 올린 공식 공지예요. 패치, 새 캐릭터, 이벤트, 점검 소식이 올라와요.</p>
            </div>
          )}
          {extra === 'ggst' && page === 'luck' && (
            <div className="intro">
              <h1>전적 검색</h1>
              <p className="lead">닉네임으로 찾아서 캐릭터별 랭크, 최근 승률과 상성, 최근 경기를 봐요.</p>
            </div>
          )}
          {extra === 'eternalreturn' && page === 'codes' && (
            <div className="intro">
              <h1>쿠폰</h1>
              <p className="lead">님블뉴런 공식 공지에 올라온 쿠폰 중 아직 쓸 수 있는 것들이에요. 기한이 지나면 빠져요.</p>
            </div>
          )}
          {extra === 'trickcal' && page === 'codes' && (
            <div className="intro">
              <h1>쿠폰</h1>
              <p className="lead">트릭컬 리바이브 공식 유튜브 게시물에 올라온 쿠폰 중 아직 쓸 수 있는 것들이에요. 기한이 지나면 빠져요.</p>
            </div>
          )}
          {extra === 'trickcal' && page === 'plan' && (
            <div className="intro">
              <h1>뽑기 계획</h1>
              <p className="lead">엘다인 픽업 모집을 몇 번 하면 픽업 사도를 얻을 수 있는지, 지금까지 뽑은 운은 좋은 편인지 확률로 봐요.</p>
            </div>
          )}
          {extra === 'lostark' && page === 'news' && (
            <div className="intro">
              <h1>소식</h1>
              <p className="lead">로스트아크에서 지금 진행 중인 이벤트와 점검 시간, 새 공지예요. 공식 홈페이지에서 가져와요.</p>
            </div>
          )}
          {extra === 'silverpalace' && page === 'luck' && (
            <div className="intro">
              <h1>개막 운 분석</h1>
              <p className="lead">5성이 나온 횟수를 적으면 내 개막 운이 상위 몇 %인지 계산해요. 뽑기 기록을 불러올 방법이 아직 없어서 직접 적어요.</p>
            </div>
          )}
          {extra === 'silverpalace' && page === 'plan' && (
            <div className="intro">
              <h1>뽑기 계획</h1>
              <p className="lead">지금 횟수에서 몇 번 더 개막하면 한정 5성을 얻을 수 있는지 확률로 봐요.</p>
            </div>
          )}
          {extra === 'silverpalace' && page === 'income' && (
            <div className="intro">
              <h1>버전 재화</h1>
              <p className="lead">한 버전 동안 새로 얻을 수 있는 리액터 결정과 개막 횟수를, 지금까지 공식 공지에 적힌 숫자만으로 계산해요.</p>
            </div>
          )}
          {extra === 'silverpalace' && page === 'codes' && (
            <div className="intro">
              <h1>리딤코드</h1>
              <p className="lead">실버 팰리스 공식 공지로 확인한 리딤코드와, 공식 유튜브 게시물에 올라온 보상 소식이에요. 기한이 지나면 빠져요.</p>
            </div>
          )}
          {extra === 'maplestory' && page === 'starforce' && (
            <div className="intro">
              <h1>스타포스 계산</h1>
              <p className="lead">장비 레벨과 지금 별, 목표 별을 고르면 평균으로 드는 메소와 터질 확률을 보여 줘요.</p>
            </div>
          )}
          {extra === 'maplestory' && page === 'starluck' && (
            <div className="intro">
              <h1>스타포스 운 분석</h1>
              <p className="lead">내 넥슨 API 키로 스타포스 강화 기록을 받아서, 성공과 파괴가 확률보다 많았는지 적었는지 보여 줘요.</p>
            </div>
          )}
          {extra === 'maplestory' && page === 'news' && (
            <div className="intro">
              <h1>소식</h1>
              <p className="lead">이번 썬데이 메이플, 진행 중인 이벤트, 게임 점검과 패치 공지예요.</p>
            </div>
          )}
          {extra === 'maplestory' && page === 'meso' && (
            <div className="intro">
              <h1>메소 계획</h1>
              <p className="lead">캐릭터마다 잡는 보스를 고르면 결정을 팔아 일주일에 버는 메소와 목표까지 걸리는 주를 보여 줘요.</p>
            </div>
          )}
          {extra === 'limbus' && page === 'luck' && (
            <div className="intro">
              <h1>최신 소식</h1>
              <p className="lead">림버스 컴퍼니 공식 공지와 공식 유튜브 새 영상이에요.</p>
            </div>
          )}
          {extra === 'limbus' && page === 'futures' && (
            <div className="intro">
              <h1>발푸밤·일정</h1>
              <p className="lead">발푸르기스의 밤 소식, 다가오는 신규 인격·E.G.O와 업데이트 날짜예요.</p>
            </div>
          )}

          {!general && (
            <GameSwitcher games={games} order={tabGames} selected={shown} disabled={lockGames} onSelect={selectSite} news={tabNews} />
          )}

          {updates ? (
            <ChangelogPanel />
          ) : today ? (
            <TodayPanel />
          ) : checklist ? (
            <ChecklistPanel />
          ) : party ? (
            <PartyPanel game={shown} />
          ) : privacy ? (
            <PrivacyPanel game={shown} />
          ) : account ? (
            <AccountPanel game={shown} />
          ) : broadcasts ? (
            <BroadcastsPanel game={shown} />
          ) : extra === 'ggst' ? (
            page === 'news' ? <GgstNewsPanel /> : <GgstPanel />
          ) : extra === 'limbus' ? (
            <LimbusPanel page={page} />
          ) : extra === 'eternalreturn' ? (
            <CodesPanel game={ETERNAL_RETURN.slug} label={ETERNAL_RETURN.label} />
          ) : extra === 'trickcal' ? (
            page === 'plan' ? <TrickcalPlan /> : <CodesPanel game={TRICKCAL.slug} label={TRICKCAL.label} />
          ) : extra === 'lostark' ? (
            <LostArkNewsPanel />
          ) : extra === 'silverpalace' ? (
            page === 'luck' ? (
              <SilverPalaceLuck />
            ) : page === 'plan' ? (
              <PlanPanel key={SILVER_PALACE.slug} game={SILVER_PALACE_PLAN} report={null} />
            ) : page === 'income' ? (
              <IncomePanel key={SILVER_PALACE.slug} game={SILVER_PALACE.slug} />
            ) : (
              <>
                <CodesPanel game={SILVER_PALACE.slug} label={SILVER_PALACE.label} />
                <SilverPalaceRewards />
              </>
            )
          ) : extra === 'maplestory' ? (
            page === 'meso' ? <MesoPlanPanel /> : page === 'news' ? <MapleNewsPanel /> : page === 'starluck' ? <StarforceLuckPanel /> : <StarforcePanel />
          ) : blueArchive ? (
            <>
              {page === 'luck' && <RecruitmentCalculator />}
              {page === 'futures' && <FuturesPanel />}
              {page === 'plan' && <PyroxenePlan />}
              {page === 'codes' && <CodesPanel game={BLUE_ARCHIVE.slug} label={BLUE_ARCHIVE.label} />}
            </>
          ) : (
            <>
              {!game && !gamesError && <p className="card muted">게임 목록을 불러오는 중이에요…</p>}

              {gamesError && (
                <p className="card error" role="alert">
                  {gamesError}
                </p>
              )}

              {page === 'codes' && game && <CodesPanel game={game.slug} label={game.label} />}

              {page === 'plan' && game && <PlanPanel key={slug} game={game} report={report} />}

              {page === 'income' && game && <IncomePanel key={slug} game={game.slug} />}

              {page === 'compare' && game && <ComparePanel key={slug} game={game} />}

              {game && luckPage && (
                <InputPanel
                  key={slug}
                  game={game}
                  busy={busy}
                  submitLabel={page === 'records' ? '기록 불러오기' : '분석하기'}
                  onUrl={analyzeUrl}
                  onUid={viewUid}
                  onFile={analyzeFile}
                  onDemo={analyzeDemo}
                />
              )}

              {error && luckPage && (
                <p className="card error" role="alert">
                  {error}
                </p>
              )}

              {batch && luckPage && (
                <BatchCard
                  entries={batch}
                  current={slug}
                  page={page}
                  busy={busy}
                  onSaveAll={saveAll}
                  onLink={linkAll}
                  onUnlink={unlinkAll}
                />
              )}

              {fetching && game && luckPage && <ProgressCard game={game.slug} banners={game.banners} progress={progress} />}

              {lookup && game && luckPage && (
                <ProfileCard game={game} uid={lookup.uid} profile={lookup.player.profile} hasRecords={lookup.player.report !== null} />
              )}

              {report && game && source && page === 'luck' && (
                <section className="results" aria-label="결과">
                  <SummaryCard game={game} report={report} />
                  <SavePanel
                    // 다른 결과로 바뀌면 적다 만 메모와 "지울까요?"를 그 결과로 가져가지 않는다
                    key={saveKey}
                    game={game}
                    source={source}
                    busy={busy}
                    onSave={(memo) => updateSaved((id) => saveJob(id, { listed: true, memo }))}
                    onListing={(listed, memo) => updateSaved((id) => setListing(id, { listed, memo }))}
                    onDelete={() => updateSaved(deleteSaved)}
                    onMine={(mine) => updateSaved(mine ? claimJob : unclaimJob)}
                  />
                  <AiComment comment={comment} loading={commentLoading} error={commentError} />
                  {/* 결과가 바뀌면 만들어 둔 카드는 버린다 */}
                  <ShareCard
                    key={`${slug}-${report.recordCount}-${report.overall?.topPercent ?? 'none'}`}
                    game={game}
                    report={report}
                    icons={icons}
                    demo={source.kind === 'demo'}
                  />

                  {scoredPools.length > 0 && (
                    <a className="cross-link" href={pageHash(slug, 'records')}>
                      이 기록을 {game.pullTerm} 기록 화면으로 보기
                    </a>
                  )}

                  {scoredPools.length > 1 && (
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
                  {scoredPools.length === 0 && <p className="card muted">불러온 {game.pullTerm} 기록이 없어요.</p>}
                </section>
              )}

              {report && game && source && page === 'records' && (
                <section className="results" aria-label="결과">
                  <SavePanel
                    // 다른 결과로 바뀌면 적다 만 메모와 "지울까요?"를 그 결과로 가져가지 않는다
                    key={saveKey}
                    game={game}
                    source={source}
                    busy={busy}
                    onSave={(memo) => updateSaved((id) => saveJob(id, { listed: true, memo }))}
                    onListing={(listed, memo) => updateSaved((id) => setListing(id, { listed, memo }))}
                    onDelete={() => updateSaved(deleteSaved)}
                    onMine={(mine) => updateSaved(mine ? claimJob : unclaimJob)}
                  />
                  {scoredPools.length > 0 ? (
                    <>
                      <a className="cross-link" href={pageHash(slug, 'luck')}>
                        이 기록의 운 분석 보기
                      </a>
                      {/* 다른 기록을 불러오면 고른 해와 안내는 처음으로 */}
                      <StatsPanel
                        key={`stats-${slug}-${report.recordCount}-${report.pools.length}`}
                        game={game}
                        report={report}
                        pools={scoredPools}
                        icons={icons}
                        demo={source.kind === 'demo'}
                      />
                      <HistoryPanel key={`${slug}-${report.recordCount}-${report.pools.length}`} game={game} pools={scoredPools} icons={icons} />
                    </>
                  ) : (
                    <p className="card muted">불러온 {game.pullTerm} 기록이 없어요.</p>
                  )}
                </section>
              )}
            </>
          )}

          <footer className="footer">
            {/* 업데이트 기록·개인정보 안내에서는 게임별 설명 대신 아래 공통 줄만 */}
            {general ? null : extra === 'ggst' && page === 'news' ? (
              <p>
                비공식 팬 사이트이며 Arc System Works와 관련이 없어요. 공지는 아크 시스템 웍스가 스팀에 올린 공식 공지를 가져와요. 공지
                내용과 이미지의 저작권은 Arc System Works에 있어요.
              </p>
            ) : extra === 'ggst' ? (
              <>
                <p>
                  랭크는 게임의 공식 랭크(RP, 뱅퀴셔는 DR) 기준이에요. 승률과 상성은 최근 기간의 랭크 매치만 세고, 레이팅이 높은 캐릭터 몇
                  개만 자세히 보여 줘요.
                </p>
                <p>
                  비공식 팬 사이트이며 Arc System Works와 관련이 없어요. 전적은 커뮤니티 프로젝트{' '}
                  <a href="https://puddle.farm/ggst/" target="_blank" rel="noreferrer">
                    puddle.farm
                  </a>
                  이 공개 리플레이로 모은 자료를 받아서 보여 줘요. puddle.farm에서 프로필을 숨긴 플레이어는 새 기록이 모이지 않아요.
                </p>
              </>
            ) : extra === 'eternalreturn' ? (
              <p>
                비공식 팬 사이트이며 Nimble Neuron과 관련이 없어요. 쿠폰과 방송 일정은 님블뉴런이 스팀에 올린 공식 공지(한국어)와
                공식 유튜브에서 가져와요.
              </p>
            ) : extra === 'trickcal' ? (
              <p>
                비공식 팬 사이트이며 EPID Games와 관련이 없어요. 쿠폰은 에피드게임즈 공식 유튜브 채널의 게시물에서 가져와요. 뽑기 계획의 확률과 교환에 드는
                신앙심은 공식 라운지 공지의 숫자이고, 이 브라우저 안에서만 계산해요.
              </p>
            ) : extra === 'lostark' ? (
              <p>
                비공식 팬 사이트이며 Smilegate RPG와 관련이 없어요. 이벤트·점검·공지는 로스트아크 공식 홈페이지에서, 방송 일정은 공식 유튜브에서 가져와요.
              </p>
            ) : extra === 'silverpalace' ? (
              <p>
                비공식 팬 사이트이며 Elementa와 관련이 없어요. 운 분석은 직접 적은 횟수로 계산하고, 적은 기록은 이 브라우저에만 남아요(계산할 때는
                이름 없이 숫자만 보내요). 확률과 확률이 오르는 구간(66번째부터)은 공식 공지의 숫자예요.
                리딤코드는 실버 팰리스 공식 사이트의 공지에서 확인한 것만 올려요. 공지에 코드가 그림으로만 실려서 자동으로 모으지 못하고 직접 확인해
                넣어요. 방송 일정과 보상 소식은 공식 유튜브에서 가져와요.
              </p>
            ) : extra === 'maplestory' ? (
              <p>
                비공식 팬 사이트이며 NEXON과 관련이 없어요. 스타포스 계산과 메소 계획은 이 브라우저 안에서만 계산하고, 적은 값은 이 브라우저에만
                남아요. 확률과 규칙, 결정 값은 메이플스토리 공식 공지와 가이드에서 가져왔어요. 소식과 스타포스 운 분석의 강화 기록은 넥슨 Open API에서
                받아요 (Data based on NEXON Open API). 운 분석에 넣은 API 키와 받은 기록은 저장하지 않아요.
              </p>
            ) : extra === 'limbus' ? (
              <p>
                비공식 팬 사이트이며 Project Moon과 관련이 없어요. 공지는 스팀 뉴스에서, 영상과 신규 인격 일정은 공식 유튜브 채널에서
                가져와요. 공지 이미지와 영상 썸네일의 저작권은 Project Moon에 있어요.
              </p>
            ) : blueArchive ? (
              <>
                {luckPage && (
                  <p>
                    블루 아카이브 운은 모집 1회에 픽업 학생이 나올 확률을 0.7%로 보고, 한국 서버 11월 10일 모집 개편 공지의 구조(100스택 ★3
                    확정·픽업 50%, 200스택 픽업 확정, 픽업 학생이 나오면 스택 초기화)로 계산해요. 픽업 학생이 둘인 모집도 원하는 학생 하나를
                    기준으로 봐요.
                  </p>
                )}
                <p>
                  비공식 팬 사이트이며 NEXON Games와 관련이 없어요. 모집 기록은 이 브라우저에만 저장하고, 계산할 때는 학생 이름 없이 스택
                  숫자만 보내요. 쿠폰은 공식 커뮤니티 공지에서, 미래시는{' '}
                  <a href="https://mollulog.net" target="_blank" rel="noreferrer">
                    몰루로그
                  </a>
                  에서 가져와요.
                </p>
              </>
            ) : (
              <>
                {luckPage && (
                  <p>
                    상위 %는 나와 같은 횟수를 뽑은 유저 중 최고 등급을 더 많이, 또는 같은 개수를 더 빨리 얻은 사람의 비율이에요. 종합은
                    배너별 결과를 뽑은 횟수만큼 가중해 합쳤어요. 기본 확률·천장은 게임 공지, 소프트 천장 구간은 커뮤니티 추정치를 썼어요(명조는
                    소프트 천장 없이 계산해요).
                  </p>
                )}
                <p>
                  비공식 팬 사이트이며 HoYoverse, Kuro Games와 관련이 없어요. 기록 URL은 저장하지 않고, UID 저장은 직접 고른 경우에만
                  해요.
                </p>
                {luckPage && (
                  <p>
                    캐릭터·아이템 이미지의 저작권은 HoYoverse와 Kuro Games에 있어요. 아이콘은{' '}
                    <a href="https://github.com/frzyc/genshin-optimizer" target="_blank" rel="noreferrer">
                      genshin-optimizer
                    </a>
                    와{' '}
                    <a href="https://github.com/Mar-7th/StarRailRes" target="_blank" rel="noreferrer">
                      StarRailRes
                    </a>
                    ,{' '}
                    <a href="https://github.com/ryanbenson/wuthering-waves-assets" target="_blank" rel="noreferrer">
                      wuthering-waves-assets
                    </a>{' '}
                    프로젝트의 자료를 줄여서 썼어요.
                  </p>
                )}
              </>
            )}
            {/* 사이드바가 머리글로 접히는 폭에서는 사이드바 아래 링크가 없어서 맨 아래에 둔다 */}
            <p className="footer-updates">
              {!checklist && <a href={pageHash(shown, 'checklist')}>일퀘 체크</a>}
              {!checklist && (!party || !updates) && ' · '}
              {!party && (
                <a href={pageHash(shown, 'party')} {...onIntent(PartyPanel)}>
                  보스 파티
                </a>
              )}
              {!party && !updates && ' · '}
              {!updates && (
                <a href={pageHash(shown, 'updates')} {...onIntent(ChangelogPanel)}>
                  업데이트 기록
                </a>
              )}
              <LoginFootLink auth={auth} accountHash={pageHash(shown, 'account')} currentHash={pageHash(shown, page)} current={account} />
            </p>
            <InstallLine />
            {!privacy && (
              <p className="footer-privacy">
                {general && '비공식 팬 사이트예요. '}저장하는 정보와 지우는 방법은{' '}
                <a href={pageHash(shown, 'privacy')} {...onIntent(PrivacyPanel)}>
                  개인정보·안내
                </a>
                에 있어요.
              </p>
            )}
          </footer>
        </PageMain>
      </div>
    </div>
  )
}
