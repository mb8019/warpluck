import { useEffect, useRef, useState } from 'react'
import type { IconIndex } from '../icons'
import { CARD_HEIGHT, CARD_WIDTH, renderShareCard, shareData } from '../shareCard'
import type { AnalysisReport, GameInfo } from '../types'

interface Props {
  game: GameInfo
  report: AnalysisReport
  icons: IconIndex | null
  /** 샘플 체험 결과인지 */
  demo: boolean
}

type State = { kind: 'idle' } | { kind: 'working' } | { kind: 'ready'; blob: Blob; url: string; alt: string } | { kind: 'error'; message: string }

/** 그림을 클립보드에 넣을 수 있는 브라우저인지 */
const canCopy = () => typeof ClipboardItem !== 'undefined' && !!navigator.clipboard?.write

/**
 * 결과 공유 카드: 운 분석 결과를 그림 한 장으로 만들어 저장·복사·공유한다. 그림은 브라우저 안에서 만들고 서버로 보내지 않는다.
 * UID 같은 계정 정보는 넣지 않는다. 지금 보는 밝기(밝게·어둡게)와 게임 색으로 그린다
 */
export function ShareCard({ game, report, icons, demo }: Props) {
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

  const data = shareData(game, report, icons, demo)
  if (!data) return null
  const fileName = `warpluck-${game.slug}-${new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })}.png`

  const make = async () => {
    setState({ kind: 'working' })
    setNote(null)
    try {
      const blob = await renderShareCard(data)
      if (!blob) throw new Error('이 브라우저에서는 그림을 만들 수 없어요.')
      if (made.current) URL.revokeObjectURL(made.current)
      const url = URL.createObjectURL(blob)
      made.current = url
      setState({
        kind: 'ready',
        blob,
        url,
        alt: `${data.gameLabel} 운 분석 결과 카드: ${data.percentText}, ${data.gradeLabel}. ${data.stats.map((stat) => `${stat.label} ${stat.value}`).join(', ')}`,
      })
    } catch (e) {
      setState({ kind: 'error', message: (e as Error).message || '그림을 만들지 못했어요.' })
    }
  }

  const save = (url: string) => {
    const link = document.createElement('a')
    link.href = url
    link.download = fileName
    document.body.appendChild(link)
    link.click()
    link.remove()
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
      await navigator.share({ files: [file], title: `${data.gameLabel} 운 분석`, text: `${data.gameLabel} ${data.percentText}` })
    } catch {
      // 공유 창을 닫은 것은 오류가 아니다
    }
  }

  return (
    <section className="card share-card" aria-labelledby="share-title">
      <div className="card-head">
        <h2 id="share-title">결과 공유 카드</h2>
        {state.kind !== 'ready' && (
          <button type="button" className="ghost" onClick={() => void make()} disabled={state.kind === 'working'}>
            {state.kind === 'working' ? '만드는 중…' : '카드 만들기'}
          </button>
        )}
      </div>
      {state.kind === 'idle' && <p className="hint">이 결과를 그림 한 장으로 만들어 저장하거나 복사해요. UID 같은 계정 정보는 들어가지 않아요.</p>}
      {state.kind === 'error' && (
        <p className="error" role="alert">
          {state.message}
        </p>
      )}
      {state.kind === 'ready' && (
        <>
          <img className="share-preview" src={state.url} alt={state.alt} width={CARD_WIDTH} height={CARD_HEIGHT} />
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
            {note ?? '지금 보는 밝기와 게임 색으로 만들었어요. UID 같은 계정 정보는 들어가지 않아요.'}
          </p>
        </>
      )}
    </section>
  )
}
