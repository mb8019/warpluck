import { lazy, Suspense, useState, type ComponentType } from 'react'

/**
 * 첫 화면(운 분석)에 없는 화면들은 따로 떼어 둔다: 처음 받는 스크립트가 작아져서 첫 화면이 빨리 뜬다.
 * 떼어 둔 조각은 첫 화면이 뜬 뒤 쉬는 틈에 미리 받아 두므로(preloadPanels), 메뉴를 눌렀을 때는 기다리지 않는다
 */

const loaders: (() => Promise<unknown>)[] = []

/**
 * 조각을 받지 못했을 때 그 자리에 보여 주는 안내. 연결이 끊겼거나, 새 버전이 올라가 예전 조각이 서버에서 없어진 경우다.
 * 스스로 새로 고치지는 않는다: 적던 주소나 화면에 있던 분석 결과가 사라지기 때문이다. 나머지 화면은 그대로 두고 누를지 맡긴다.
 * 브라우저는 한 번 못 받은 스크립트를 같은 화면에서 다시 받아 주지 않아서(크롬), 다시 받으려면 새로 고쳐야 한다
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

/** 떼어 둔 화면: 조각을 받는 동안에는 그 자리에 한 줄 안내를 보여 준다 (제목과 메뉴는 그대로 둔다) */
function panel<P extends object>(load: () => Promise<ComponentType<P>>): ComponentType<P> {
  /** 이미 받아 둔 화면 */
  let ready: ComponentType<P> | null = null
  let pending: Promise<ComponentType<P>> | null = null
  /** 조각은 한 번만 받는다. 못 받았으면 다음에 다시 받아 본다 */
  const fetchOnce = () =>
    (pending ??= load().then(
      (component) => (ready = component),
      (error: unknown) => {
        pending = null
        throw error
      },
    ))
  loaders.push(fetchOnce)
  return function Panel(props: P) {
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
    return (
      <Suspense
        fallback={
          <p className="card muted" role="status">
            화면을 불러오는 중이에요…
          </p>
        }
      >
        <View {...props} />
      </Suspense>
    )
  }
}

export const BroadcastsPanel = panel(() => import('./components/BroadcastsPanel').then((m) => m.BroadcastsPanel))
export const ChangelogPanel = panel(() => import('./components/ChangelogPanel').then((m) => m.ChangelogPanel))
export const ChecklistPanel = panel(() => import('./components/ChecklistPanel').then((m) => m.ChecklistPanel))
export const CodesPanel = panel(() => import('./components/CodesPanel').then((m) => m.CodesPanel))
export const ComparePanel = panel(() => import('./components/ComparePanel').then((m) => m.ComparePanel))
export const FuturesPanel = panel(() => import('./components/FuturesPanel').then((m) => m.FuturesPanel))
export const GgstNewsPanel = panel(() => import('./components/GgstNewsPanel').then((m) => m.GgstNewsPanel))
export const GgstPanel = panel(() => import('./components/GgstPanel').then((m) => m.GgstPanel))
export const HistoryPanel = panel(() => import('./components/HistoryPanel').then((m) => m.HistoryPanel))
export const LimbusPanel = panel(() => import('./components/LimbusPanel').then((m) => m.LimbusPanel))
export const MapleNewsPanel = panel(() => import('./components/MapleNewsPanel').then((m) => m.MapleNewsPanel))
export const MesoPlanPanel = panel(() => import('./components/MesoPlanPanel').then((m) => m.MesoPlanPanel))
export const PlanPanel = panel(() => import('./components/PlanPanel').then((m) => m.PlanPanel))
export const PrivacyPanel = panel(() => import('./components/PrivacyPanel').then((m) => m.PrivacyPanel))
export const PyroxenePlan = panel(() => import('./components/PyroxenePlan').then((m) => m.PyroxenePlan))
export const RecruitmentCalculator = panel(() => import('./components/RecruitmentCalculator').then((m) => m.RecruitmentCalculator))
export const ShareCard = panel(() => import('./components/ShareCard').then((m) => m.ShareCard))
export const StarforceLuckPanel = panel(() => import('./components/StarforceLuckPanel').then((m) => m.StarforceLuckPanel))
export const StarforcePanel = panel(() => import('./components/StarforcePanel').then((m) => m.StarforcePanel))
export const StatsPanel = panel(() => import('./components/StatsPanel').then((m) => m.StatsPanel))
export const TodayPanel = panel(() => import('./components/TodayPanel').then((m) => m.TodayPanel))

/**
 * 첫 화면이 뜬 뒤 브라우저가 쉬는 틈에 나머지 화면 조각을 미리 받는다. 데이터 절약을 켠 기기나 연결이 끊긴 때에는 받지 않는다
 * (그때는 화면을 열 때 받는다)
 */
export function preloadPanels() {
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection
  if (connection?.saveData || navigator.onLine === false) return
  const run = () => {
    // 못 받은 조각이 있어도 지금 화면은 건드리지 않는다: 그 화면을 열 때 안내가 나온다
    for (const load of loaders) void load().catch(() => undefined)
  }
  if (typeof window.requestIdleCallback === 'function') window.requestIdleCallback(run, { timeout: 2000 })
  else window.setTimeout(run, 1000)
}
