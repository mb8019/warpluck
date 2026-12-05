import { useEffect, useRef, useState } from 'react'
import { CARD_HEIGHT, CARD_WIDTH } from '../cardCanvas'
import { saveUrl } from '../download'
import './CardMaker.css'

interface Props {
  /** 제목의 id (한 화면에 카드가 둘 있을 수 있다) */
  id: string
  title: string
  className?: string
  /** 만들기 전 안내 */
  hint: string
  /** 만든 뒤 안내 */
  readyHint: string
  fileName: string
  /** 그림 설명 (그림을 못 보는 사람에게 읽어 준다) */
  alt: string
  shareTitle: string
  shareText: string
  render: () => Promise<Blob | null>
}

type State = { kind: 'idle' } | { kind: 'working' } | { kind: 'ready'; blob: Blob; url: string } | { kind: 'error'; message: string }

/** 그림을 클립보드에 넣을 수 있는 브라우저인지 */
const canCopy = () => typeof ClipboardItem !== 'undefined' && !!navigator.clipboard?.write

/**
 * 그림 카드를 만들어 저장·복사·공유하는 칸. 그림은 브라우저 안에서 만들고 서버로 보내지 않는다.
 * 지금 보는 밝기(밝게·어둡게)와 게임 색으로 그린다
 */
export function CardMaker({ id, title, className, hint, readyHint, fileName, alt, shareTitle, shareText, render }: Props) {
  const [state, setState] = useState<State>({ kind: 'idle' })
  const [note, setNote] = useState<string | null>(null)
  const made = useRef<string | null>(null)

  // 만든 그림 주소는 다 쓰면 치운다
  useEffect(
    () => () => {
      if (made.current) URL.revokeObjectURL(made.current)
    },
    [],
  )

  const make = async () => {
    setState({ kind: 'working' })
    setNote(null)
    try {
      const blob = await render()
      if (!blob) throw new Error('이 브라우저에서는 그림을 만들 수 없어요.')
      if (made.current) URL.revokeObjectURL(made.current)
      const url = URL.createObjectURL(blob)
      made.current = url
      setState({ kind: 'ready', blob, url })
    } catch (e) {
      setState({ kind: 'error', message: (e as Error).message || '그림을 만들지 못했어요.' })
    }
  }

  const save = (url: string) => {
    saveUrl(url, fileName)
    setNote(`${fileName} 파일로 저장했어요.`)
  }

  const copy = async (blob: Blob) => {
    try {
      await navigator.clipboard.write([new ClipboardItem({ 'image/png': blob })])
      setNote('그림을 복사했어요. 디스코드 같은 곳에 붙여넣으면 돼요.')
    } catch {
      setNote('복사하지 못했어요. 그림 저장을 써 주세요.')
    }
  }

  const file = state.kind === 'ready' ? new File([state.blob], fileName, { type: 'image/png' }) : null
  const canShare = !!file && typeof navigator.share === 'function' && !!navigator.canShare?.({ files: [file] })
  const share = async () => {
    if (!file) return
    try {
      await navigator.share({ files: [file], title: shareTitle, text: shareText })
    } catch {
      // 공유 창을 닫은 것은 오류가 아니다
    }
  }

  return (
    <section className={`card share-card${className ? ` ${className}` : ''}`} aria-labelledby={id}>
      <div className="card-head">
        <h2 id={id}>{title}</h2>
        {state.kind !== 'ready' && (
          <button type="button" className="ghost" onClick={() => void make()} disabled={state.kind === 'working'}>
            {state.kind === 'working' ? '만드는 중…' : '카드 만들기'}
          </button>
        )}
      </div>
      {state.kind === 'idle' && <p className="hint">{hint}</p>}
      {state.kind === 'error' && (
        <p className="error" role="alert">
          {state.message}
        </p>
      )}
      {state.kind === 'ready' && (
        <>
          <img className="share-preview" src={state.url} alt={alt} width={CARD_WIDTH} height={CARD_HEIGHT} />
          <div className="privacy-actions">
            <button type="button" className="ghost" onClick={() => save(state.url)}>
              그림 저장
            </button>
            {canCopy() && (
              <button type="button" className="ghost" onClick={() => void copy(state.blob)}>
                그림 복사
              </button>
            )}
            {canShare && (
              <button type="button" className="ghost" onClick={() => void share()}>
                공유
              </button>
            )}
            <button type="button" className="ghost" onClick={() => void make()}>
              다시 만들기
            </button>
          </div>
          <p className="hint" aria-live="polite">
            {note ?? readyHint}
          </p>
        </>
      )}
    </section>
  )
}
