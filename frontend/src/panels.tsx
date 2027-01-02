import { useStoredVersion } from './accountData'
import { lazy, Suspense, useState, type ComponentType } from 'react'
import { GAME_ORDER } from './games'
import type { SiteGame } from './types'

/**
 * 첫 화면(운 분석)에 없는 화면들은 따로 떼어 둔다: 처음 받는 스크립트가 작아져서 첫 화면이 빨리 뜬다.
 * 떼어 둔 조각 가운데 지금 게임의 메뉴에 있는 것과 모든 게임에 있는 것(오늘 한눈에·일퀘 체크)은 첫 화면이 뜬 뒤 쉬는 틈에
 * 미리 받아 두므로(preloadPanels), 메뉴를 눌렀을 때는 기다리지 않는다. 다른 게임의 조각은 그 게임으로 바꿀 때 받는다.
 * 쓸지 모르는 조각은 쉬는 틈에 받지 않는다 (받아 놓고 안 쓰는 것이 방문마다 40KB쯤이었다):
 * 결과가 있어야 보이는 조각은 분석을 시작할 때, 잘 열지 않는 화면은 그 링크에 손을 댈 때 받는다
 */

/** 조각을 쓰는 게임 (null이면 모든 게임) */
type Games = readonly SiteGame[] | null
const ALL: Games = null
/** 운 분석·가챠 기록이 있는 게임 (원신·스타레일·젠레스·명조) */
const GACHA: Games = GAME_ORDER

/**
 * 조각을 언제 미리 받는지
 * - idle: 첫 화면이 뜬 뒤 쉬는 틈에 (메뉴에 있는 화면)
 * - result: 분석을 시작했거나 결과가 있을 때 (결과가 있어야 보이는 조각: 공유 카드·기록 통계·기록 목록)
 * - intent: 그 화면으로 가는 링크에 손을 댈 때 (잘 열지 않는 화면: 업데이트 기록·개인정보 안내·내 계정)
 */
type When = 'idle' | 'result' | 'intent'

const loaders: { games: Games; first: readonly SiteGame[]; when: When; load: () => Promise<unknown> }[] = []

/** 링크에 붙이는 손잡이 (onIntent) */
interface Intent {
  onPointerEnter: () => void
  onPointerLeave: () => void
  onFocus: () => void
  onBlur: () => void
}

/** 떼어 둔 화면. intent는 그 화면으로 가는 링크에 붙인다 (손을 대면 조각을 받기 시작한다) */
type Piece<P> = ComponentType<P> & { intent: Intent }

/** 링크에 이만큼 머물러야 받기 시작한다: 지나가다 스친 것으로는 받지 않는다 (누르려고 올린 손은 보통 이보다 오래 머문다) */
const INTENT_MS = 120

/**
 * 조각을 받지 못했을 때 그 자리에 보여 주는 안내. 연결이 끊겼거나, 새 버전이 올라가 예전 조각이 서버에서 없어진 경우다.
 * 스스로 새로 고치지는 않는다: 적던 주소나 화면에 있던 분석 결과가 사라지기 때문이다. 나머지 화면은 그대로 두고 누를지 맡긴다.
 * 브라우저는 한 번 못 받은 스크립트를 같은 화면에서 다시 받아 주지 않아서(크롬), 다시 받으려면 새로 고쳐야 한다.
 * 그 화면의 CSS도 마찬가지다: 빌드 도구는 한 번 넣은 CSS 링크를 기억해서, 다시 받아 보면 CSS는 받은 것으로 치고 스크립트만 받는다
 * (모양 없이 화면이 나온다). 그래서 한 번 못 받은 조각은 이 페이지에서는 계속 이 안내를 보여 준다
 */
function PieceFailed() {
  return (
    <div className="card piece-failed" role="alert">
      <p>
        <b>이 부분을 불러오지 못했어요.</b> 연결이 잠깐 끊겼거나 사이트가 새 버전으로 바뀌었을 수 있어요.
      </p>
      <p className="hint">새로 고치면 다시 받아요. 적던 내용과 화면에 있던 분석 결과는 지워지니 필요하면 먼저 챙겨 두세요.</p>
      <button type="button" className="ghost" onClick={() => window.location.reload()}>
        새로 고침
      </button>
    </div>
  )
}

/**
 * 떼어 둔 화면: 조각을 받는 동안에는 그 자리에 한 줄 안내를 보여 준다 (제목과 메뉴는 그대로 둔다).
 * games: 이 조각을 메뉴에 둔 게임 (그 게임을 볼 때 미리 받는다). first: 이 조각이 첫 화면인 게임 (게임을 고르려 할 때 미리 받는다).
 * when: 언제 미리 받는지 (위 When). stored: 이 화면이 읽는 저장값의 이름 앞부분 (로그인한 계정에서 그 값을 받아 바뀌면 화면을 새로 놓는다:
 * 화면은 놓일 때 저장값을 한 번 읽는다)
 */
const NO_STORED: readonly string[] = []

function panel<P extends object>(games: Games, load: () => Promise<ComponentType<P>>, first: readonly SiteGame[] = [], when: When = 'idle', stored: readonly string[] = NO_STORED): Piece<P> {
  /** 이미 받아 둔 화면 */
  let ready: ComponentType<P> | null = null
  /** 조각은 한 번만 받는다. 못 받았으면 그 실패를 그대로 둔다 (위 PieceFailed의 설명) */
  let pending: Promise<ComponentType<P>> | null = null
  const fetchOnce = () => (pending ??= load().then((component) => (ready = component)))
  loaders.push({ games, first, when, load: fetchOnce })
  function Panel(props: P) {
    // 화면이 놓일 때 한 번 정한다: 이미 받아 둔 조각이면 바로 그리고(안내가 한 번 깜빡이지 않게),
    // 아니면 받는 동안 안내를 보여 준다. 못 받으면 오류를 던지지 않고 그 자리에 안내를 그린다:
    // 던지면 본문 전체가 오류 안내로 바뀌어서 같은 화면의 입력 칸과 결과까지 사라진다
    const [View] = useState<ComponentType<P>>(
      () =>
        ready ??
        lazy(async () => {
          try {
            return { default: await fetchOnce() }
          } catch {
            return { default: PieceFailed }
          }
        }),
    )
    const version = useStoredVersion(stored)
    return (
      <Suspense
        fallback={
          <p className="card muted" role="status">
            화면을 불러오는 중이에요…
          </p>
        }
      >
        <View key={version} {...props} />
      </Suspense>
    )
  }
  // 조각마다 하나씩 만들어 둔다 (그릴 때마다 새로 만들면 기다리던 것을 취소할 수 없다)
  let timer: number | undefined
  const cancel = () => window.clearTimeout(timer)
  const start = () => {
    cancel()
    timer = window.setTimeout(() => {
      // 못 받아도 지금 화면은 건드리지 않는다: 그 화면을 열 때 안내가 나온다
      if (!sparing()) void fetchOnce().catch(() => undefined)
    }, INTENT_MS)
  }
  return Object.assign(Panel, { intent: { onPointerEnter: start, onPointerLeave: cancel, onFocus: start, onBlur: cancel } })
}

export const AccountPanel = panel(ALL, () => import('./components/AccountPanel').then((m) => m.AccountPanel), [], 'intent')
export const BroadcastsPanel = panel([...GAME_ORDER, 'bluearchive', 'eternalreturn', 'maplestory', 'silverpalace', 'lostark'], () => import('./components/BroadcastsPanel').then((m) => m.BroadcastsPanel))
export const ChangelogPanel = panel(ALL, () => import('./components/ChangelogPanel').then((m) => m.ChangelogPanel), [], 'intent')
export const ChecklistPanel = panel(ALL, () => import('./components/ChecklistPanel').then((m) => m.ChecklistPanel), [], 'idle', ['warpluck.checklist.'])
export const CodesPanel = panel([...GAME_ORDER, 'bluearchive', 'eternalreturn', 'silverpalace', 'trickcal'], () => import('./components/CodesPanel').then((m) => m.CodesPanel), ['eternalreturn', 'trickcal'])
export const ComparePanel = panel(GACHA, () => import('./components/ComparePanel').then((m) => m.ComparePanel))
export const FuturesPanel = panel(['bluearchive'], () => import('./components/FuturesPanel').then((m) => m.FuturesPanel))
export const GgstNewsPanel = panel(['ggst'], () => import('./components/GgstNewsPanel').then((m) => m.GgstNewsPanel))
export const GgstPanel = panel(['ggst'], () => import('./components/GgstPanel').then((m) => m.GgstPanel), ['ggst'])
export const HistoryPanel = panel(GACHA, () => import('./components/HistoryPanel').then((m) => m.HistoryPanel), [], 'result')
export const IncomePanel = panel(['starrail', 'wuwa', 'genshin', 'zzz', 'silverpalace'], () => import('./components/IncomePanel').then((m) => m.IncomePanel), [], 'idle', ['warpluck.income.'])
export const LimbusPanel = panel(['limbus'], () => import('./components/LimbusPanel').then((m) => m.LimbusPanel), ['limbus'])
export const LostArkNewsPanel = panel(['lostark'], () => import('./components/LostArkNewsPanel').then((m) => m.LostArkNewsPanel), ['lostark'])
export const MapleNewsPanel = panel(['maplestory'], () => import('./components/MapleNewsPanel').then((m) => m.MapleNewsPanel))
export const MesoPlanPanel = panel(['maplestory'], () => import('./components/MesoPlanPanel').then((m) => m.MesoPlanPanel), [], 'idle', ['warpluck.maplestory.meso.'])
export const PartyPanel = panel(ALL, () => import('./components/PartyPanel').then((m) => m.PartyPanel), [], 'intent')
export const PlanPanel = panel([...GAME_ORDER, 'silverpalace'], () => import('./components/PlanPanel').then((m) => m.PlanPanel), [], 'idle', ['warpluck.income.', 'warpluck.silverpalace.'])
export const PrivacyPanel = panel(ALL, () => import('./components/PrivacyPanel').then((m) => m.PrivacyPanel), [], 'intent')
export const PyroxenePlan = panel(['bluearchive'], () => import('./components/PyroxenePlan').then((m) => m.PyroxenePlan), [], 'idle', ['warpluck.bluearchive.'])
export const RecruitmentCalculator = panel(['bluearchive'], () => import('./components/RecruitmentCalculator').then((m) => m.RecruitmentCalculator), ['bluearchive'], 'idle', ['warpluck.bluearchive.v1'])
export const ShareCard = panel(GACHA, () => import('./components/ShareCard').then((m) => m.ShareCard), [], 'result')
export const SilverPalaceLuck = panel(['silverpalace'], () => import('./components/SilverPalaceLuck').then((m) => m.SilverPalaceLuck), ['silverpalace'], 'idle', ['warpluck.silverpalace.'])
export const SilverPalaceRewards = panel(['silverpalace'], () => import('./components/SilverPalaceRewards').then((m) => m.SilverPalaceRewards))
export const StarforceLuckPanel = panel(['maplestory'], () => import('./components/StarforceLuckPanel').then((m) => m.StarforceLuckPanel))
export const StarforcePanel = panel(['maplestory'], () => import('./components/StarforcePanel').then((m) => m.StarforcePanel), ['maplestory'], 'idle', ['warpluck.maplestory.starforce.'])
export const StatsPanel = panel(GACHA, () => import('./components/StatsPanel').then((m) => m.StatsPanel), [], 'result')
export const TodayPanel = panel(ALL, () => import('./components/TodayPanel').then((m) => m.TodayPanel), [], 'idle', ['warpluck.checklist.', 'warpluck.today.'])
export const TrickcalPlan = panel(['trickcal'], () => import('./components/TrickcalPlan').then((m) => m.TrickcalPlan), [], 'idle', ['warpluck.trickcal.'])

/** 데이터 절약을 켠 기기나 연결이 끊긴 때에는 미리 받지 않는다 (그때는 화면을 열 때 받는다) */
const sparing = () => {
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection
  return connection?.saveData === true || navigator.onLine === false
}

/**
 * 브라우저가 쉬는 틈에 이 게임의 메뉴에 있는 화면 조각과 모든 게임에 있는 조각을 미리 받는다 (게임을 바꾸면 그 게임 것을 다시 부른다.
 * 이미 받은 조각은 다시 받지 않는다)
 */
export function preloadPanels(game: SiteGame) {
  if (sparing()) return
  const run = () => {
    // 못 받은 조각이 있어도 지금 화면은 건드리지 않는다: 그 화면을 열 때 안내가 나온다
    for (const { games, when, load } of loaders) if (when === 'idle' && (games === null || games.includes(game))) void load().catch(() => undefined)
  }
  if (typeof window.requestIdleCallback === 'function') window.requestIdleCallback(run, { timeout: 2000 })
  else window.setTimeout(run, 1000)
}

/**
 * 링크에 붙인다: 가리키거나(마우스) 손을 대거나(터치) 초점을 준 채(키보드) 잠깐 머물면 그 화면의 조각을 받기 시작한다.
 * 스치고 지나가면 받지 않는다: 안 열 화면을 받지 않고, 연결이 잠깐 끊긴 때 스친 것만으로 그 조각이 못 받은 것으로 남지 않는다
 */
export const onIntent = (piece: { intent: Intent }): Intent => piece.intent

/**
 * 분석을 시작했거나 결과가 있을 때: 결과가 있어야 보이는 조각(공유 카드·기록 통계·기록 목록)을 받는다.
 * 분석은 몇 초가 걸려서 결과가 나올 때는 이미 받아 둔 뒤다. 리딤코드만 보고 가는 방문에서는 받지 않는다
 */
export function preloadResults(game: SiteGame) {
  if (sparing()) return
  for (const { games, when, load } of loaders) if (when === 'result' && (games === null || games.includes(game))) void load().catch(() => undefined)
}

/**
 * 게임을 고르려 할 때(게임 목록을 열거나 탭에 손을 댈 때) 각 게임의 첫 화면 조각을 미리 받는다:
 * 게임을 바꾸자마자 "불러오는 중"이 깜빡이지 않게. 나머지 화면은 그 게임으로 바꾼 뒤에 받는다
 */
export function preloadFirstScreens() {
  if (sparing()) return
  for (const { first, load } of loaders) if (first.length > 0) void load().catch(() => undefined)
}
