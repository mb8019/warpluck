import { useEffect, useState } from 'react'
import { fetchMapleNews } from '../api'
import type { MapleEvent, MapleNews, MapleNotice } from '../types'

const KST = 'Asia/Seoul'
const DAY_MS = 86_400_000
const NOTICE_LABEL = new Map<string, string>([
  ['maintenance', '점검'],
  ['patch', '패치'],
  ['update', '업데이트'],
])

/** 바깥 링크는 메이플스토리 공식 사이트의 것만 (서버가 거른 주소지만 한 번 더 막는다) */
const safe = (url: string | null | undefined) => (url && /^https:\/\/maplestory\.nexon\.com\/[^\s]*$/.test(url) ? url : 'https://maplestory.nexon.com/News/Notice')

/** 읽을 수 있는 시각인지 (서버가 이상한 값을 줘도 "Invalid Date"가 화면에 나오지 않게) */
const valid = (iso: string | null | undefined): iso is string => typeof iso === 'string' && Number.isFinite(Date.parse(iso))

/** 한국 날짜(YYYY-MM-DD) 모양인지 */
const validDay = (date: string | null | undefined): date is string => typeof date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(date) && Number.isFinite(Date.parse(`${date}T00:00:00Z`))

/** 한국 시간 오늘 (YYYY-MM-DD) */
const todayKey = (now: number) => new Date(now).toLocaleDateString('sv-SE', { timeZone: KST })

/** "11월 29일 (일)": 한국 시간 날짜(YYYY-MM-DD) */
const dateLabel = (date: string) =>
  new Date(`${date}T12:00:00+09:00`).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "11월 26일": 시각(ISO) */
const shortDay = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', timeZone: KST })

/** "12월 16일 오후 11:59까지" */
const untilLabel = (iso: string) =>
  `${new Date(iso).toLocaleString('ko-KR', { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone: KST })}까지`

/** 오늘부터 며칠 뒤인지 (한국 시간 날짜끼리) */
const daysUntil = (date: string, now: number) => Math.round((Date.parse(`${date}T00:00:00Z`) - Date.parse(`${todayKey(now)}T00:00:00Z`)) / DAY_MS)

/** 이벤트가 끝나기까지: "오늘 끝나요", "내일 끝나요", "5일 남았어요" */
function leftLabel(event: MapleEvent, now: number): string | null {
  if (!valid(event.endsAt)) return null
  const days = daysUntil(new Date(event.endsAt).toLocaleDateString('sv-SE', { timeZone: KST }), now)
  return days < 0 ? null : days === 0 ? '오늘 끝나요' : days === 1 ? '내일 끝나요' : `${days}일 남았어요`
}

/** "3시간 전 확인" */
function checkedLabel(checkedAt: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

/**
 * 메이플스토리 소식(#maplestory/news): 썬데이 메이플, 진행 중 이벤트, 게임 점검·패치, 업데이트 안내.
 * 서버가 넥슨 Open API의 공지 목록을 30분마다 받아 둔 것을 보여 준다. 서버에 API 키가 없으면 "준비 중"으로 보인다
 */
export function MapleNewsPanel() {
  const [data, setData] = useState<MapleNews | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    fetchMapleNews(controller.signal)
      .then(setData)
      .catch((e: Error) => {
        if (!controller.signal.aborted) setError(e.message)
      })
    return () => controller.abort()
  }, [])

  const now = Date.now()
  if (!data) {
    return (
      <div className="limbus maple-news">
        {!error && <p className="card muted">소식을 불러오는 중이에요…</p>}
        {error && (
          <p className="card error" role="alert">
            {error}
          </p>
        )}
      </div>
    )
  }
  if (!data.available) {
    return (
      <div className="limbus maple-news">
        <p className="card muted">
          메이플스토리 소식은 준비 중이에요. 그동안은{' '}
          <a href="https://maplestory.nexon.com/News/Event" target="_blank" rel="noreferrer">
            공식 홈페이지의 이벤트·공지
          </a>
          에서 확인해 주세요.
        </p>
      </div>
    )
  }
  if (!data.checkedAt) {
    return (
      <div className="limbus maple-news">
        <p className="card muted">아직 소식을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>
      </div>
    )
  }

  const sunday = data.sunday
  const sundayDay = sunday && validDay(sunday.date) ? sunday.date : null
  const sundayDays = sundayDay ? daysUntil(sundayDay, now) : null

  return (
    <div className="limbus maple-news">
      {data.stale && <p className="hint">최근 확인에 일부 실패해서 예전에 받아 둔 소식도 함께 보여 주고 있어요.</p>}

      <section className="card" aria-labelledby="maple-sunday">
        <div className="card-head">
          <h2 id="maple-sunday">썬데이 메이플</h2>
          {valid(data.checkedAt) && <span className="badge subtle">{checkedLabel(data.checkedAt)}</span>}
        </div>
        {sunday ? (
          <div className="maple-sunday">
            <p className="maple-sunday-when">
              <b>{sundayDay ? dateLabel(sundayDay) : '이번 일요일'}</b>
              {sunday.special && <span className="limbus-tag walpurgis">스페셜</span>}
              {sundayDays !== null && sundayDays >= 0 && <span className="maple-left">{sundayDays === 0 ? '오늘이에요' : sundayDays === 1 ? '내일이에요' : `${sundayDays}일 뒤예요`}</span>}
            </p>
            {sunday.benefits.length > 0 ? (
              <>
                <ul className="maple-benefits">
                  {sunday.benefits.map((line) => (
                    <li key={line}>{line}</li>
                  ))}
                </ul>
                <p className="hint">공지에 글로 적힌 것만 옮겼어요. 조건과 나머지 혜택은 공지의 그림에 있어요.</p>
              </>
            ) : sunday.benefitsRead === false ? (
              <p className="hint">혜택을 아직 읽어 오지 못했어요. 공지에서 확인해 주세요.</p>
            ) : (
              <p className="hint">
                혜택은 공지에 그림으로만 올라와서 여기에 옮기지 못했어요{sunday.topic ? ` (공지가 이어 둔 가이드: ${sunday.topic})` : ''}. 공지에서 확인해 주세요.
              </p>
            )}
            <a className="limbus-title" href={safe(sunday.url)} target="_blank" rel="noreferrer">
              공식 공지에서 보기
            </a>
          </div>
        ) : (
          <p className="muted">
            지금은 올라온 썬데이 메이플 공지가 없어요. 보통 금요일에 올라오고 그 일요일 하루만 진행해요.
          </p>
        )}
      </section>

      <section className="card" aria-labelledby="maple-events">
        <div className="card-head">
          <h2 id="maple-events">진행 중 이벤트</h2>
          <span className="badge subtle">{data.events.length}개</span>
        </div>
        {data.events.length === 0 ? (
          <p className="muted">지금 받아 둔 진행 중 이벤트가 없어요.</p>
        ) : (
          <ul className="limbus-list">
            {data.events.map((event) => {
              const left = leftLabel(event, now)
              return (
                <li key={event.id} className="limbus-item">
                  <a className="limbus-title" href={safe(event.url)} target="_blank" rel="noreferrer">
                    {event.title}
                  </a>
                  <div className="limbus-meta">
                    {valid(event.endsAt) ? <span>{untilLabel(event.endsAt)}</span> : <span>끝나는 날 모름</span>}
                    {left && <span className="maple-left">{left}</span>}
                  </div>
                </li>
              )
            })}
          </ul>
        )}
      </section>

      <section className="card" aria-labelledby="maple-maintenance">
        <div className="card-head">
          <h2 id="maple-maintenance">점검·패치</h2>
        </div>
        {data.maintenance.length === 0 ? (
          <p className="muted">최근 공지에 게임 점검·패치 안내가 없어요.</p>
        ) : (
          <ul className="limbus-list">
            {data.maintenance.map((notice) => (
              <NoticeRow key={notice.id} notice={notice} />
            ))}
          </ul>
        )}
        <p className="hint">게임 점검과 패치만 골랐어요. 결제·홈페이지 점검("넥슨 정기점검" 등)은 뺐어요.</p>
      </section>

      {data.updates.length > 0 && (
        <section className="card" aria-labelledby="maple-updates">
          <div className="card-head">
            <h2 id="maple-updates">업데이트 안내</h2>
          </div>
          <ul className="limbus-list">
            {data.updates.map((notice) => (
              <NoticeRow key={notice.id} notice={notice} />
            ))}
          </ul>
        </section>
      )}

      <p className="hint maple-source">
        Data based on NEXON Open API. 서버가 30분마다 받아 둔 목록이라 방금 올라오거나 고쳐진 공지는 늦게 보일 수 있어요. 정확한 내용은{' '}
        <a href="https://maplestory.nexon.com/News/Notice" target="_blank" rel="noreferrer">
          메이플스토리 공식 홈페이지의 공지
        </a>
        에서 확인해 주세요.
      </p>
    </div>
  )
}

function NoticeRow({ notice }: { notice: MapleNotice }) {
  return (
    <li className="limbus-item">
      <div className="limbus-meta">
        <span className="limbus-tag">{NOTICE_LABEL.get(notice.kind) ?? '공지'}</span>
        {valid(notice.postedAt) && <span>{shortDay(notice.postedAt)}에 올라옴</span>}
        {notice.done && <span>끝났어요</span>}
      </div>
      <a className="limbus-title" href={safe(notice.url)} target="_blank" rel="noreferrer">
        {notice.title}
      </a>
    </li>
  )
}
