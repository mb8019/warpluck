import { useId, useState } from 'react'
import { useAuth } from '../account'
import { formatDate } from '../format'
import { pageHash } from './Navigation'
import type { GameInfo, ResultSource } from '../types'

interface Props {
  game: GameInfo
  source: ResultSource
  busy: boolean
  /** UID로 저장한다. 운 비교 목록에 올리고, 적은 메모를 같이 저장한다 */
  onSave: (memo: string) => void
  /** 저장한 계정을 운 비교 목록에 올리거나 내리고 메모를 바꾼다 */
  onListing: (listed: boolean, memo: string) => void
  onDelete: () => void
  /** 저장돼 있는 UID를 로그인한 계정에 넣거나 뺀다 */
  onMine: (mine: boolean) => void
}

/** 메모 글자 수 상한 (서버와 같다) */
const MEMO_MAX = 30

/** UID로 저장하기 / 저장 상태 / 운 비교 목록과 메모 / 저장 삭제. 기록 URL로 받아온 결과만 저장할 수 있다 */
export function SavePanel({ game, source, busy, onSave, onListing, onDelete, onMine }: Props) {
  const id = useId()
  const auth = useAuth()
  const [confirming, setConfirming] = useState(false)
  const saved = source.kind === 'url' ? source.job.saved : null
  /** 서버에 저장된 메모 (다듬어진 값) */
  const stored = saved?.memo ?? ''
  const [memo, setMemo] = useState(stored)
  const [seen, setSeen] = useState(stored)
  // 저장하거나 고쳐서 서버의 메모가 바뀌면 칸을 그 값으로 다시 채운다 (칸을 새로 만들지 않아 초점이 그대로 있다)
  if (seen !== stored) {
    setSeen(stored)
    setMemo(stored)
  }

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
  /** 목록에 보이는 가린 UID (81****678) */
  const masked = source.job.report?.uid
  const memoField = (
    <div className="save-memo">
      <label className="field-label" htmlFor={`${id}-memo`}>
        메모 <span className="muted">(선택)</span>
      </label>
      <input
        id={`${id}-memo`}
        className="text-input name-input"
        type="text"
        maxLength={MEMO_MAX}
        placeholder="예: 민수 본계"
        autoComplete="off"
        value={memo}
        onChange={(event) => setMemo(event.target.value)}
        aria-describedby={`${id}-memo-note`}
      />
      <span className="plan-note" id={`${id}-memo-note`}>
        <a href={pageHash(game.slug, 'compare')}>운 비교</a>에서 계정을 고를 때 UID 아래에 보여요. 누구나 볼 수 있으니 실명이나 연락처는 적지 마세요.
      </span>
    </div>
  )

  if (!saved) {
    return (
      <section className="card save-panel">
        <div className="save-text">
          <h2>이 결과를 UID로 저장할까요?</h2>
          <p>
            저장하면 다음부터 UID만 입력해도 결과를 볼 수 있어요. 불러올 때마다 새 기록이 쌓여서, 서버가 주는 기간보다 긴
            {` ${game.pullTerm}`} 기록으로 분석해요.
          </p>
          <p className="hint">
            UID를 아는 사람은 누구나 이 분석 결과를 볼 수 있어요. 저장하면 운 비교 목록에 가린 UID{masked ? `(${masked})` : ''}와 메모가 올라가요.
            목록에서 내리거나 언제든 지울 수 있어요.
          </p>
          {memoField}
          {auth.user && (
            <p className="hint save-account">
              디스코드 <b>{auth.user.name}</b> 님으로 로그인해 있어서, 저장하면 이 UID가 <a href={pageHash(game.slug, 'account')}>내 계정</a>에도 들어가요.
            </p>
          )}
        </div>
        <button type="button" className="primary" disabled={busy} onClick={() => onSave(memo)}>
          UID로 저장하기
        </button>
      </section>
    )
  }
  const listed = saved.listed === true
  const changed = memo.trim() !== stored
  return (
    <section className="card save-panel saved">
      <div className="save-text">
        <p>
          <b>UID로 저장돼 있어요.</b> 저장된 기록 {saved.storedRecords.toLocaleString()}개
          {saved.addedRecords > 0 ? ` (이번에 ${saved.addedRecords.toLocaleString()}개 추가)` : ''}
        </p>
        <p className="hint">다음부터 "UID로 보기"에서 바로 볼 수 있어요. 마지막 업데이트 {formatDate(saved.updatedAt)}</p>
        <p className="save-listing">
          {listed ? (
            <>
              <b>운 비교 목록에 올라 있어요.</b> 목록에는 가린 UID{masked ? `(${masked})` : ''}
              {saved.memo ? `와 메모 "${saved.memo}"` : '만'} 보여요.
            </>
          ) : (
            <>운 비교 목록에서 내려 둔 계정이에요. 올리면 가린 UID{masked ? `(${masked})` : ''}와 메모가 목록에 보여요.</>
          )}
        </p>
        {/* 로그인해 있을 때만: 이 UID가 내 계정에 들어 있는지 (서버가 알려 줄 때만 보인다) */}
        {auth.user && source.job.mine === true && (
          <p className="save-account">
            <b>내 계정에 들어 있어요.</b> "UID로 보기"와 <a href={pageHash(game.slug, 'account')}>내 계정</a>에서 바로 고를 수 있어요.{' '}
            <button type="button" className="ghost" disabled={busy} onClick={() => onMine(false)}>
              내 계정에서 빼기
            </button>
          </p>
        )}
        {auth.user && source.job.mine === false && (
          <p className="save-account">
            이 UID는 아직 내 계정에 없어요.{' '}
            <button type="button" className="ghost" disabled={busy} onClick={() => onMine(true)}>
              내 계정에 넣기
            </button>
          </p>
        )}
        {memoField}
        <div className="confirm">
          {listed ? (
            <>
              <button type="button" className="ghost" disabled={busy || !changed} onClick={() => onListing(true, memo)}>
                메모 저장
              </button>
              <button type="button" className="ghost" disabled={busy} onClick={() => onListing(false, memo)}>
                목록에서 내리기
              </button>
            </>
          ) : (
            <button type="button" className="ghost" disabled={busy} onClick={() => onListing(true, memo)}>
              운 비교 목록에 올리기
            </button>
          )}
        </div>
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
