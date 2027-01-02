import { useEffect, useState } from 'react'
import { fetchLostArkNews } from '../api'
import type { LostArkEvent, LostArkMaintenance, LostArkNews } from '../types'
import { dayLabel, KST, kstDate, untilLabel } from '../time'
import './LostArkNewsPanel.css'
import { CheckedBadge } from './CheckedBadge'

const DAY_MS = 86_400_000
const SITE = 'https://lostark.game.onstove.com'

/** 바깥 링크는 로스트아크 공식 홈페이지의 것만 (서버가 거른 주소지만 한 번 더 막는다) */
const safe = (url: string) => (/^https:\/\/lostark\.game\.onstove\.com\/[^\s]*$/.test(url) ? url : `${SITE}/News/Notice/List`)

/** 읽을 수 있는 시각인지 (서버가 이상한 값을 줘도 "Invalid Date"가 화면에 나오지 않게) */
const valid = (iso: string | null | undefined): iso is string => typeof iso === 'string' && Number.isFinite(Date.parse(iso))

/** 끝나기까지: "오늘 끝나요", "내일 끝나요", "5일 남았어요" (한국 시간 날짜끼리). 지났으면 null */
function leftLabel(endsAt: string, now: number): string | null {
  const end = Date.parse(endsAt)
  if (end <= now) return null
  const days = Math.round((Date.parse(kstDate(end)) - Date.parse(kstDate(now))) / DAY_MS)
  return days === 0 ? '오늘 끝나요' : days === 1 ? '내일 끝나요' : `${days}일 남았어요`
}

const clock = (iso: string) => new Date(iso).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit', timeZone: KST })

/** "12월 30일 (수) 오전 6:00 ~ 오전 10:00" (날이 바뀌면 끝나는 날도) */
const maintenanceTime = (startsAt: string, endsAt: string) =>
  `${dayLabel(startsAt)} ${clock(startsAt)} ~ ${kstDate(Date.parse(startsAt)) === kstDate(Date.parse(endsAt)) ? '' : `${dayLabel(endsAt)} `}${clock(endsAt)}`

/**
 * 로스트아크 소식(#lostark/news, 첫 화면): 진행 중 이벤트, 점검 시간, 상점 판매, 공지.
 * 서버가 공식 홈페이지의 목록을 30분마다 받아 둔 것을 보여 준다
 */
export function LostArkNewsPanel() {
  const [data, setData] = useState<LostArkNews | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    fetchLostArkNews(controller.signal)
      .then(setData)
      .catch((e: Error) => {
        if (!controller.signal.aborted) setError(e.message)
      })
    return () => controller.abort()
  }, [])

  const now = Date.now()
  if (!data || !data.checkedAt) {
    return (
      <div className="limbus lostark-news">
        {error ? (
          <p className="card error" role="alert">
            {error}
          </p>
        ) : (
          <p className="card muted">{data ? '아직 소식을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.' : '소식을 불러오는 중이에요…'}</p>
        )}
      </div>
    )
  }

  return (
    <div className="limbus lostark-news">
      {data.stale && <p className="hint">최근 확인에 일부 실패해서 예전에 받아 둔 소식을 보여 주고 있어요. 점검 중에는 공식 홈페이지도 닫혀요.</p>}

      <section className="card" aria-labelledby="lostark-events">
        <div className="card-head">
          <h2 id="lostark-events">진행 중 이벤트</h2>
          <CheckedBadge at={data.checkedAt} />
        </div>
        {data.events.length === 0 ? (
          <p className="muted">{data.stale ? '이벤트 목록을 받지 못했어요. 잠시 후 다시 확인해 주세요.' : '지금 진행 중인 이벤트가 없어요.'}</p>
        ) : (
          <ul className="limbus-list">
            {data.events.map((event) => (
              <EventRow key={event.id} event={event} now={now} />
            ))}
          </ul>
        )}
      </section>

      <section className="card" aria-labelledby="lostark-maintenance">
        <div className="card-head">
          <h2 id="lostark-maintenance">점검</h2>
        </div>
        {data.maintenance.length === 0 ? (
          <p className="muted">{data.stale ? '점검 안내를 받지 못했어요. 잠시 후 다시 확인해 주세요.' : '최근 점검 안내가 없어요.'}</p>
        ) : (
          <ul className="limbus-list">
            {data.maintenance.map((one) => (
              <MaintenanceRow key={one.id} one={one} now={now} />
            ))}
          </ul>
        )}
      </section>

      {data.shop.length > 0 && (
        <section className="card" aria-labelledby="lostark-shop">
          <div className="card-head">
            <h2 id="lostark-shop">상점 판매</h2>
          </div>
          <ul className="limbus-list">
            {data.shop.map((event) => (
              <EventRow key={event.id} event={event} now={now} />
            ))}
          </ul>
        </section>
      )}

      {data.notices.length > 0 && (
        <section className="card" aria-labelledby="lostark-notices">
          <div className="card-head">
            <h2 id="lostark-notices">새 공지</h2>
          </div>
          <ul className="limbus-list">
            {data.notices.map((notice) => (
              <li key={notice.id} className="limbus-item">
                <a className="limbus-title" href={safe(notice.url)} target="_blank" rel="noreferrer">
                  {notice.title}
                </a>
                {valid(notice.postedAt) && <div className="limbus-meta">{dayLabel(notice.postedAt)}에 올라옴</div>}
              </li>
            ))}
          </ul>
        </section>
      )}

      <p className="hint lostark-source">
        서버가 30분마다 받아 둔 목록이라 방금 올라오거나 고쳐진 공지는 늦게 보일 수 있어요. 정확한 내용은{' '}
        <a href={`${SITE}/News/Notice/List`} target="_blank" rel="noreferrer">
          로스트아크 공식 홈페이지의 공지
        </a>
        에서 확인해 주세요.
      </p>
    </div>
  )
}

function EventRow({ event, now }: { event: LostArkEvent; now: number }) {
  const ended = valid(event.endsAt) && Date.parse(event.endsAt) <= now
  const left = valid(event.endsAt) ? leftLabel(event.endsAt, now) : null
  return (
    <li className="limbus-item">
      <a className="limbus-title" href={safe(event.url)} target="_blank" rel="noreferrer">
        {event.title}
      </a>
      <div className="limbus-meta">
        <span>{ended ? '기간은 끝났어요' : valid(event.endsAt) ? untilLabel(event.endsAt) : '끝나는 날은 공지에서 확인해 주세요'}</span>
        {left && <span className="lostark-left">{left}</span>}
      </div>
      {event.extra
        .filter((extra) => valid(extra.endsAt) && Date.parse(extra.endsAt) > now)
        .map((extra) => (
          <div key={extra.label} className="limbus-meta">
            <span>
              {extra.label}: {untilLabel(extra.endsAt)}
            </span>
            <span className="lostark-left">{leftLabel(extra.endsAt, now)}</span>
          </div>
        ))}
    </li>
  )
}

function MaintenanceRow({ one, now }: { one: LostArkMaintenance; now: number }) {
  const known = valid(one.startsAt) && valid(one.endsAt)
  const state = !known ? null : now < Date.parse(one.startsAt!) ? '예정' : now < Date.parse(one.endsAt!) ? '점검 중' : '끝났어요'
  return (
    <li className="limbus-item">
      <a className="limbus-title" href={safe(one.url)} target="_blank" rel="noreferrer">
        {one.title}
      </a>
      <div className="limbus-meta">
        <span>{known ? maintenanceTime(one.startsAt!, one.endsAt!) : '시간은 공지에서 확인해 주세요'}</span>
        {state && (state === '끝났어요' ? <span>{state}</span> : <span className="lostark-left">{state}</span>)}
      </div>
    </li>
  )
}
