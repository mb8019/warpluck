import type { BatchEntry } from '../batch'
import { GUIDES } from '../games'
import type { GameSlug } from '../types'
import { pageHash, type Page } from './Navigation'

interface Props {
  entries: BatchEntry[]
  /** 지금 보고 있는 게임 */
  current: GameSlug
  page: Page
  busy: boolean
  onSaveAll: () => void
}

function statusText(entry: BatchEntry): string {
  if (entry.status === 'running') {
    const progress = entry.progress
    if (!progress) return '연결 중'
    return `${progress.bannerLabel} (${progress.bannerIndex}/${progress.bannerCount}) · ${progress.totalRecords.toLocaleString()}개 받음`
  }
  if (entry.status === 'failed') return entry.error ?? '불러오지 못했어요.'
  const job = entry.job
  const count = job?.report?.recordCount ?? 0
  if (job?.saved) return `기록 ${job.saved.storedRecords.toLocaleString()}개 · UID로 저장됨`
  return `기록 ${count.toLocaleString()}개 불러옴${job && !job.savable ? ' · 저장할 수 없음' : ''}`
}

/** 호요버스 게임 여러 개를 한 번에 불러온 결과. 게임 이름을 누르면 그 게임 결과로, 저장은 한꺼번에 */
export function BatchCard({ entries, current, page, busy, onSaveAll }: Props) {
  const done = entries.filter((entry) => entry.status === 'done').length
  const running = entries.some((entry) => entry.status === 'running')
  const unsaved = entries.filter((entry) => entry.status === 'done' && entry.job?.savable && !entry.job.saved)

  return (
    <section className="card batch-card" aria-labelledby="batch-title" aria-live="polite">
      <div className="card-head">
        <h2 id="batch-title">{entries.length}개 게임 한 번에 불러오기</h2>
        <span className="badge subtle">{running ? `${done}/${entries.length} 완료` : `${done}개 완료`}</span>
      </div>
      <ul className="batch-list">
        {entries.map((entry) => {
          const name = GUIDES[entry.game].short
          // 불러오는 중에 게임을 바꾸면 진행 중인 작업을 버리게 되므로, 다 끝난 뒤에만 링크로 둔다
          const linked = !running && entry.status === 'done' && entry.game !== current
          return (
            <li key={entry.game} className={`batch-row ${entry.status}`}>
              <span className="batch-name">
                {linked ? <a href={pageHash(entry.game, page)}>{name}</a> : name}
                {entry.game === current && !running && entry.status === 'done' && <span className="muted"> · 보는 중</span>}
              </span>
              <span className={entry.status === 'failed' ? 'batch-status error' : 'batch-status'}>{statusText(entry)}</span>
              {entry.saveError && <span className="batch-status error">{entry.saveError}</span>}
            </li>
          )
        })}
      </ul>
      {!running && unsaved.length > 0 && (
        <div className="batch-save">
          <button type="button" className="primary" disabled={busy} onClick={onSaveAll}>
            {/* 하나만 남으면 아래 저장 칸의 "UID로 저장하기"와 헷갈리지 않게 게임 이름을 붙인다 */}
            {unsaved.length === 1 ? `${GUIDES[unsaved[0].game].short} UID로 저장하기` : `${unsaved.length}개 게임 모두 UID로 저장하기`}
          </button>
          <p className="hint">게임마다 그 게임 UID로 저장해요. UID를 아는 사람은 누구나 분석 결과를 볼 수 있고, 언제든 지울 수 있어요.</p>
        </div>
      )}
      {!running && done > 1 && <p className="hint">게임 이름을 누르면 그 게임 결과를 볼 수 있어요.</p>}
    </section>
  )
}
