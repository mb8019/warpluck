import { useEffect, useState } from 'react'
import { fetchCodes } from '../api'
import type { GameInfo, RedeemCodes } from '../types'

interface Props {
  game: GameInfo
}

/** "3분 전" 같은 확인 시각 */
function checkedLabel(checkedAt: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

function CodeRow({ code, rewards, redeemUrl }: RedeemCodes['codes'][number]) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(code)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      setCopied(false)
    }
  }
  return (
    <li className="code-row">
      <div className="code-main">
        <code className="code-value">{code}</code>
        {rewards.length > 0 && <span className="code-rewards">{rewards.join(' · ')}</span>}
      </div>
      <div className="code-actions">
        <button type="button" className="ghost" onClick={copy} aria-label={`${code} 복사`}>
          {copied ? '복사됨' : '복사'}
        </button>
        <a className="code-redeem" href={redeemUrl} target="_blank" rel="noreferrer" aria-label={`${code} 공식 페이지에서 교환 (새 창)`}>
          교환하기
        </a>
      </div>
    </li>
  )
}

/** 리딤코드 목록. 서버가 커뮤니티 목록을 30분마다 다시 받아서, 새 코드는 들어오고 만료된 코드는 빠진다 */
export function CodesPanel({ game }: Props) {
  const [data, setData] = useState<RedeemCodes | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let current = true
    setData(null)
    setError(null)
    fetchCodes(game.slug)
      .then((result) => current && setData(result))
      .catch((e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [game.slug])

  return (
    <section className="card codes" aria-labelledby="codes-title">
      <div className="card-head">
        <h2 id="codes-title">{game.label} 리딤코드</h2>
        {data?.checkedAt && <span className="badge subtle">{checkedLabel(data.checkedAt)}</span>}
      </div>
      {!data && !error && <p className="muted">코드 목록을 불러오는 중이에요…</p>}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {data && !data.checkedAt && <p className="muted">지금은 코드 목록을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && (
        <p className="hint">최근 확인에 실패해서 예전에 받아 둔 목록을 보여 주고 있어요. 그 사이 만료된 코드가 있을 수 있어요.</p>
      )}
      {data?.checkedAt && data.codes.length === 0 && <p className="muted">지금 쓸 수 있는 코드가 없어요.</p>}
      {data && data.codes.length > 0 && (
        <ul className="code-list">
          {data.codes.map((item) => (
            <CodeRow key={item.code} {...item} />
          ))}
        </ul>
      )}
      <p className="hint">
        <b>교환하기</b>를 누르면 호요버스 공식 교환 페이지가 코드가 채워진 채로 열려요. 로그인하고 서버를 고른 뒤 교환하면 돼요.
        일부 코드는 특정 서버(예: 아시아)에서만 쓸 수 있어요. 목록은{' '}
        <a href="https://github.com/seriaati/hoyo-codes" target="_blank" rel="noreferrer">
          hoyo-codes
        </a>
        와{' '}
        <a href="https://github.com/torikushiii/hoyoverse-api" target="_blank" rel="noreferrer">
          hoyoverse-api
        </a>
        에서 모아요.
      </p>
    </section>
  )
}
