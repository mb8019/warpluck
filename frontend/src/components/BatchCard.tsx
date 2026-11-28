import { useState } from 'react'
import { allLinked, type BatchEntry } from '../batch'
import { GUIDES } from '../games'
import type { GameSlug } from '../types'
import { pageHash, type Page } from './Navigation'

interface Props {
  entries: BatchEntry[]
  /** 지금 보고 있는 게임 */
  current: GameSlug
  page: Page
  busy: boolean
  /** link: 저장하면서 저장된 게임들을 서로 이을지 */
  onSaveAll: (link: boolean) => void
  onLink: () => void
  onUnlink: () => void
}

function statusText(entry: BatchEntry): string {
  if (entry.status === 'running') {
    if (entry.uid) return '불러오는 중'
    const progress = entry.progress
    if (!progress) return '연결 중'
    return `${progress.bannerLabel} (${progress.bannerIndex}/${progress.bannerCount}) · ${progress.totalRecords.toLocaleString()}개 받음`
  }
  if (entry.status === 'failed') return entry.error ?? '불러오지 못했어요.'
  if (entry.player) return `UID ${entry.uid} · 저장된 기록 ${entry.player.recordCount.toLocaleString()}개`
  const job = entry.job
  const count = job?.report?.recordCount ?? 0
  if (job?.saved) return `기록 ${job.saved.storedRecords.toLocaleString()}개 · UID로 저장됨`
  return `기록 ${count.toLocaleString()}개 불러옴${job && !job.savable ? ' · 저장할 수 없음' : ''}`
}

const LINK_NOTE = '연결하면 한 게임 UID만 넣어도 나머지 게임 결과를 같이 불러와요. 연결된 UID 중 하나만 알아도 다른 게임 결과까지 볼 수 있어요.'

/**
 * 여러 게임을 한 번에 본 결과. URL로 한 번에 불러왔거나, 이어 둔 UID로 봤을 때 나온다.
 * 게임 이름을 누르면 그 게임 결과로, 저장과 연결은 한꺼번에
 */
export function BatchCard({ entries, current, page, busy, onSaveAll, onLink, onUnlink }: Props) {
  const [linkOnSave, setLinkOnSave] = useState(true)
  const byUid = entries.some((entry) => entry.uid)
  const done = entries.filter((entry) => entry.status === 'done').length
  const running = entries.some((entry) => entry.status === 'running')
  const unsaved = entries.filter((entry) => entry.status === 'done' && entry.job?.savable && !entry.job.saved)
  const saved = entries.filter((entry) => entry.job?.saved)
  const linked = allLinked(entries)

  return (
    <section className="card batch-card" aria-labelledby="batch-title" aria-live="polite">
      <div className="card-head">
        <h2 id="batch-title">{byUid ? `연결된 ${entries.length}개 게임` : `${entries.length}개 게임 한 번에 불러오기`}</h2>
        <span className="badge subtle">{running ? `${done}/${entries.length} 완료` : `${done}개 완료`}</span>
      </div>
      <ul className="batch-list">
        {entries.map((entry) => {
          const name = GUIDES[entry.game].short
          // 불러오는 중에 게임을 바꾸면 진행 중인 작업을 버리게 되므로, 다 끝난 뒤에만 링크로 둔다
          const linkable = !running && entry.status === 'done' && entry.game !== current
          return (
            <li key={entry.game} className={`batch-row ${entry.status}`}>
              <span className="batch-name">
                {linkable ? <a href={pageHash(entry.game, page)}>{name}</a> : name}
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
          {saved.length + unsaved.length >= 2 && (
            <label className="checkbox" htmlFor="link-on-save">
              <input id="link-on-save" type="checkbox" checked={linkOnSave} onChange={(event) => setLinkOnSave(event.target.checked)} />
              <span>
                저장하면서 UID 서로 연결하기
                <span className="checkbox-note">{LINK_NOTE}</span>
              </span>
            </label>
          )}
          <button type="button" className="primary" disabled={busy} onClick={() => onSaveAll(linkOnSave && saved.length + unsaved.length >= 2)}>
            {/* 하나만 남으면 아래 저장 칸의 "UID로 저장하기"와 헷갈리지 않게 게임 이름을 붙인다 */}
            {unsaved.length === 1 ? `${GUIDES[unsaved[0].game].short} UID로 저장하기` : `${unsaved.length}개 게임 모두 UID로 저장하기`}
          </button>
          <p className="hint">게임마다 그 게임 UID로 저장해요. UID를 아는 사람은 누구나 분석 결과를 볼 수 있고, 언제든 지울 수 있어요. 저장한 계정은 운 비교 목록에 가린
            UID로 올라가요. 메모를 붙이거나 목록에서 내리려면 게임마다 결과의 저장 칸에서 해 주세요.</p>
        </div>
      )}
      {!running && unsaved.length === 0 && saved.length >= 2 && !linked && (
        <div className="batch-save">
          <button type="button" className="primary" disabled={busy} onClick={onLink}>
            {saved.length}개 게임 UID 연결하기
          </button>
          <p className="hint">{LINK_NOTE}</p>
        </div>
      )}
      {!running && linked && (
        <div className="batch-save">
          <p className="hint">UID가 서로 연결돼 있어요. 한 게임 UID만 넣어도 나머지 게임 결과를 같이 불러와요.</p>
          <button type="button" className="ghost" disabled={busy} onClick={onUnlink}>
            연결 풀기
          </button>
        </div>
      )}
      {byUid && !running && (
        <p className="hint">세 게임을 한 번에 불러와 연결해 둔 UID라 같이 불러왔어요. 연결을 풀려면 기록 URL로 한 번에 다시 불러와서 풀어 주세요.</p>
      )}
      {!running && done > 1 && <p className="hint">게임 이름을 누르면 그 게임 결과를 볼 수 있어요.</p>}
    </section>
  )
}
