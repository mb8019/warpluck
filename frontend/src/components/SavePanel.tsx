import { useState } from 'react'
import { formatDate } from '../format'
import type { GameInfo, ResultSource } from '../types'

interface Props {
  game: GameInfo
  source: ResultSource
  busy: boolean
  onSave: () => void
  onDelete: () => void
}

/** UID로 저장하기 / 저장 상태 / 저장 삭제. 기록 URL로 받아온 결과만 저장할 수 있다 */
export function SavePanel({ game, source, busy, onSave, onDelete }: Props) {
  const [confirming, setConfirming] = useState(false)

  if (source.kind === 'uid') {
    return (
      <section className="card save-panel saved">
        <p>
          <b>UID {source.uid}</b>로 저장된 기록 {source.player.recordCount.toLocaleString()}개를 분석했어요.
          {source.player.updatedAt && <span className="muted"> 마지막 업데이트 {formatDate(source.player.updatedAt)}</span>}
        </p>
        <p className="hint">새 기록을 더하려면 기록 URL로 다시 불러오세요. 저장된 기록과 합쳐서 분석해요.</p>
        <p className="hint">
          저장한 기록은 계정 주인만 가진 기록 URL로 확인해야 지울 수 있어요: <a href={`#${game.slug}/privacy`}>개인정보·안내</a>
        </p>
      </section>
    )
  }
  if (source.kind !== 'url' || !source.job.savable) {
    return null
  }
  const saved = source.job.saved
  if (!saved) {
    return (
      <section className="card save-panel">
        <div className="save-text">
          <h2>이 결과를 UID로 저장할까요?</h2>
          <p>
            저장하면 다음부터 UID만 입력해도 결과를 볼 수 있어요. 불러올 때마다 새 기록이 쌓여서, 서버가 주는 기간보다 긴
            {` ${game.pullTerm}`} 기록으로 분석해요.
          </p>
          <p className="hint">UID를 아는 사람은 누구나 이 분석 결과를 볼 수 있어요. 언제든 지울 수 있어요.</p>
        </div>
        <button type="button" className="primary" disabled={busy} onClick={onSave}>
          UID로 저장하기
        </button>
      </section>
    )
  }
  return (
    <section className="card save-panel saved">
      <div className="save-text">
        <p>
          <b>UID로 저장돼 있어요.</b> 저장된 기록 {saved.storedRecords.toLocaleString()}개
          {saved.addedRecords > 0 ? ` (이번에 ${saved.addedRecords.toLocaleString()}개 추가)` : ''}
        </p>
        <p className="hint">다음부터 "UID로 보기"에서 바로 볼 수 있어요. 마지막 업데이트 {formatDate(saved.updatedAt)}</p>
      </div>
      {confirming ? (
        <div className="confirm">
          <span>저장한 기록을 모두 지울까요?</span>
          <button
            type="button"
            className="danger"
            disabled={busy}
            onClick={() => {
              setConfirming(false)
              onDelete()
            }}
          >
            지우기
          </button>
          <button type="button" className="ghost" onClick={() => setConfirming(false)}>
            취소
          </button>
        </div>
      ) : (
        <button type="button" className="ghost" disabled={busy} onClick={() => setConfirming(true)}>
          저장 삭제
        </button>
      )}
    </section>
  )
}
