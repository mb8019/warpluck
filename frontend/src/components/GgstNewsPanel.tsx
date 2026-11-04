import { useEffect, useState } from 'react'
import { fetchGgstNews } from '../api'
import type { GgstNews, GgstNewsKind } from '../types'

const KST = 'Asia/Seoul'

const KIND_LABEL: Record<GgstNewsKind, string> = {
  patch: '패치',
  character: '새 캐릭터',
  event: '이벤트',
  issue: '점검·문제',
  video: '영상',
  column: '개발 칼럼',
  notice: '공지',
}

/** 바깥 링크는 https만 (서버가 만든 주소지만 한 번 더 막는다) */
const safe = (url: string | null | undefined) => (url && /^https:\/\/[^\s]+$/.test(url) ? url : null)

/** "10월 29일 (목)" */
const dayLabel = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "3분 전 확인" */
function checkedLabel(checkedAt: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

/**
 * 길티기어 -Strive- 새소식: 아크 시스템 웍스가 스팀에 올린 공식 공지. 서버가 30분마다 받아 두어서 새 공지는 저절로 들어온다
 */
export function GgstNewsPanel() {
  const [data, setData] = useState<GgstNews | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    fetchGgstNews(controller.signal)
      .then(setData)
      .catch((e: Error) => {
        if (!controller.signal.aborted) setError(e.message)
      })
    return () => controller.abort()
  }, [])

  return (
    <section className="card ggst-news" aria-labelledby="ggst-news-title">
      <div className="card-head">
        <h2 id="ggst-news-title">공식 공지</h2>
        {data?.checkedAt && <span className="badge subtle">{checkedLabel(data.checkedAt)}</span>}
      </div>
      {!data && !error && <p className="muted">새소식을 불러오는 중이에요…</p>}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {data && !data.checkedAt && <p className="muted">지금은 새소식을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && <p className="hint">최근 확인에 실패해서 예전에 받아 둔 공지를 보여 주고 있어요.</p>}
      {data?.checkedAt && data.announcements.length === 0 && <p className="muted">받아 온 공지가 없어요.</p>}
      {data && data.announcements.length > 0 && (
        <ul className="limbus-list">
          {data.announcements.map((item) => (
            <li key={item.id} className="limbus-item">
              <p className="limbus-meta">
                <span className={`limbus-tag ${item.kind}`}>{KIND_LABEL[item.kind] ?? '공지'}</span>
                <time dateTime={item.publishedAt}>{dayLabel(item.publishedAt)}</time>
              </p>
              {safe(item.url) ? (
                <a className="limbus-title" href={safe(item.url)!} target="_blank" rel="noreferrer" lang="en">
                  {item.title}
                </a>
              ) : (
                <p className="limbus-title" lang="en">
                  {item.title}
                </p>
              )}
              {item.summary && (
                <p className="ggst-news-summary" lang="en">
                  {item.summary}
                </p>
              )}
            </li>
          ))}
        </ul>
      )}
      <p className="hint">
        아크 시스템 웍스가 스팀에 올린 공식 공지예요(영어). 새 공지는 30분 안에 저절로 들어오고, 누르면 스팀에서 전체 글이 열려요.
      </p>
    </section>
  )
}
