import { GUIDES } from '../games'
import type { BannerInfo, FetchProgress, GameSlug } from '../types'

interface Props {
  game: GameSlug
  banners: BannerInfo[]
  progress: FetchProgress | null
}

/** 기록이 많으면 수십 초 걸리므로 어느 배너를 몇 페이지째 읽는지 보여준다 */
export function ProgressCard({ game, banners, progress }: Props) {
  const guide = GUIDES[game]
  const current = progress?.bannerIndex ?? 0
  const count = progress?.bannerCount ?? banners.length
  // 배너 안에서는 페이지 수를 미리 모르므로 페이지가 늘수록 천천히 차오르게 한다
  const within = progress ? 1 - 1 / (1 + progress.page / 4) : 0
  const ratio = count ? Math.min(0.99, (Math.max(current, 1) - 1 + within) / count) : 0

  return (
    <section className="card progress-card" aria-live="polite">
      <div className="progress-head">
        <h2>기록을 불러오는 중이에요</h2>
        <span className="progress-count">{progress ? `${progress.totalRecords.toLocaleString()}개 받음` : '연결 중'}</span>
      </div>
      <div className="meter" role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(ratio * 100)}>
        <div className="meter-fill accent" style={{ width: `${Math.max(3, ratio * 100)}%` }} />
      </div>
      <ol className="progress-steps">
        {banners.map((banner, index) => {
          const step = index + 1
          const state = step < current ? 'done' : step === current ? 'active' : 'pending'
          return (
            <li key={banner.key} className={state}>
              <span className="step-mark" aria-hidden="true">
                {state === 'done' ? '✓' : step}
              </span>
              <span>{banner.label}</span>
              {state === 'active' && progress && guide.paged && <span className="step-note">{progress.page}페이지째</span>}
            </li>
          )
        })}
      </ol>
      <p className="hint">{guide.fetchNote}</p>
    </section>
  )
}
