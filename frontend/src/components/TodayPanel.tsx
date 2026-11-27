import { useEffect, useMemo, useState } from 'react'
import {
  AGENDA_GAMES,
  atMidnight,
  byDay,
  daysFrom,
  gameName,
  isDeadline,
  kindLabel,
  LIVE_MS,
  loadHidden,
  localResets,
  saveHidden,
  upcoming,
  type Agenda,
  type AgendaItem,
} from '../agenda'
import { fetchAgenda } from '../api'
import { loadChecklist } from '../checklist'
import { isUsed, loadUsed } from '../usedCodes'
import { pageHash } from './Navigation'
import type { SiteGame } from '../types'

const KST = 'Asia/Seoul'
const DAY = 24 * 60 * 60 * 1000
/** 처음에는 2주 뒤까지만 보여 준다 */
const NEAR = 14 * DAY
const FAR = 30 * DAY
/** 받아 둔 일정을 이만큼마다 새로 받는다 */
const REFRESH_MS = 10 * 60 * 1000

/** 바깥 링크는 https만 */
const safe = (url: string | null) => (url && /^https:\/\/[^\s]+$/.test(url) ? url : null)

/** "11월 30일 (월)" */
const dateLabel = (date: string) =>
  new Date(`${date}T12:00:00+09:00`).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "오전 10:00" */
const timeLabel = (iso: string) => new Date(iso).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit', timeZone: KST })

const dayWord = (days: number) => (days <= 0 ? '오늘' : days === 1 ? '내일' : `${days}일 뒤`)

/** "3분 전 확인" */
function checkedLabel(checkedAt: string, now: number): string {
  const minutes = Math.max(0, Math.round((now - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

/**
 * 오늘 한눈에: 리딤코드·쿠폰 마감, 림버스 우편 보상, 블루 아카이브 모집·총력전, 고난이도 초기화, 특별방송을
 * 게임 구분 없이 날짜순으로 보여 준다. 줄을 누르면 그 게임의 화면으로 간다. 감춘 게임은 이 브라우저에만 기억한다
 */
export function TodayPanel() {
  const [agenda, setAgenda] = useState<Agenda | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [now, setNow] = useState(() => Date.now())
  const [hidden, setHidden] = useState<SiteGame[]>(loadHidden)
  const [far, setFar] = useState(false)

  useEffect(() => {
    let alive = true
    const load = () =>
      fetchAgenda()
        .then((next) => {
          if (!alive) return
          setAgenda(next)
          setError(null)
        })
        .catch((e: Error) => {
          if (alive) setError(e.message)
        })
    void load()
    const refresh = window.setInterval(() => void load(), REFRESH_MS)
    // 남은 날·방송 중 표시는 1분마다 다시 그린다
    const tick = window.setInterval(() => setNow(Date.now()), 60_000)
    return () => {
      alive = false
      window.clearInterval(refresh)
      window.clearInterval(tick)
    }
  }, [])

  const horizon = far ? FAR : NEAR
  const all = useMemo(() => {
    if (!agenda) return []
    // 이미 썼다고 체크해 둔 코드·쿠폰의 마감은 알릴 필요가 없다
    const used = loadUsed()
    const items = agenda.items.filter((item) => !(item.kind === 'code-end' && isUsed(used, item.game, item.title)))
    // 고난이도 초기화 중 공식 일정이 없는 것은 일퀘 체크의 규칙으로 더한다
    return upcoming([...items, ...localResets(now, FAR, loadChecklist())], now, FAR)
  }, [agenda, now])
  const games = AGENDA_GAMES.filter((game) => all.some((item) => item.game === game))
  const shown = all.filter((item) => !hidden.includes(item.game) && Date.parse(item.at) - now <= horizon)
  const days = byDay(shown, now)
  const later = all.filter((item) => !hidden.includes(item.game) && Date.parse(item.at) - now > NEAR).length

  const toggle = (game: SiteGame) => {
    const next = hidden.includes(game) ? hidden.filter((other) => other !== game) : [...hidden, game]
    setHidden(next)
    saveHidden(next)
  }

  return (
    <div className="today">
      {error && !agenda && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}
      {!agenda && !error && <p className="card muted">일정을 불러오는 중이에요…</p>}
      {agenda && (
        <section className="card" aria-labelledby="today-title">
          <div className="card-head">
            <h2 id="today-title">다가오는 일정</h2>
            <span className="badge subtle">{checkedLabel(agenda.generatedAt, now)}</span>
          </div>
          {games.length > 0 && (
            <div className="chip-row" role="group" aria-label="보는 게임">
              {games.map((game) => (
                <button key={game} type="button" className="chip" aria-pressed={!hidden.includes(game)} onClick={() => toggle(game)}>
                  {gameName(game)}
                  <span className="chip-count">{all.filter((item) => item.game === game && Date.parse(item.at) - now <= horizon).length}</span>
                </button>
              ))}
            </div>
          )}
          {days.length === 0 && <p className="muted">{far ? '앞으로 한 달 동안' : '앞으로 2주 동안'} 잡힌 일정이 없어요.</p>}
          {days.map((day) => {
            const left = daysFrom(day.date, now)
            return (
              <section key={day.date} className="future-group" aria-label={`${dateLabel(day.date)} ${dayWord(left)}`}>
                <h3 className="future-day">
                  {dayWord(left)} <span className="today-date">· {dateLabel(day.date)}</span>
                </h3>
                <ul className="today-list">
                  {day.items.map((item) => (
                    <Row key={item.id} item={item} now={now} />
                  ))}
                </ul>
              </section>
            )
          })}
          {!far && later > 0 && (
            <button type="button" className="ghost more" onClick={() => setFar(true)}>
              한 달 뒤까지 보기 ({later}개 더)
            </button>
          )}
          <p className="hint">
            리딤코드·쿠폰은 기한을 아는 것만 나오고 (호요버스 코드는 대부분 기한이 공개되지 않아요), 리딤코드 화면에서 <b>사용완료</b>에 체크한 것은
            빠져요. 블루 아카이브의 <b>예상</b>은 아직 한국
            공지가 없는 일정이에요. 원신·젠레스·명조의 고난이도 초기화는 <a href={pageHash('genshin', 'checklist')}>일퀘 체크</a>와 같은 규칙으로
            계산하고, 젠레스·명조는 그 화면에서 기준일을 맞출 수 있어요. 시각은 한국 시간이에요.
          </p>
        </section>
      )}
    </div>
  )
}

/** 줄 앞의 시각: 날짜만 아는 일정은 "하루 중", 자정에 끝나는 마감은 "자정까지". 그 밖의 마감은 시각 아래에 "까지"를 붙인다 */
function whenLabel(item: AgendaItem): string {
  if (item.dateOnly) return '하루 중'
  return isDeadline(item) && atMidnight(item.at) ? '자정까지' : timeLabel(item.at)
}

function Row({ item, now }: { item: AgendaItem; now: number }) {
  const at = Date.parse(item.at)
  const live = item.kind === 'broadcast' && at <= now && now < at + LIVE_MS
  const watch = live ? safe(item.url) : null
  return (
    <li className="today-item" data-game={item.game}>
      <span className="today-time">
        {live ? '방송 중' : whenLabel(item)}
        {!live && isDeadline(item) && !atMidnight(item.at) && <span className="today-until">까지</span>}
      </span>
      <div className="today-body">
        <p className="limbus-meta">
          <span className="today-game">{gameName(item.game)}</span>
          <span className="limbus-tag">{kindLabel(item)}</span>
          {item.tentative && <span className="today-tentative">예상</span>}
        </p>
        <a className="limbus-title" href={pageHash(item.game, item.page)}>
          {item.title}
        </a>
        {item.detail && <p className="today-detail">{item.detail}</p>}
        {watch && (
          <p className="today-detail">
            <a href={watch} target="_blank" rel="noreferrer">
              지금 보기
            </a>
          </p>
        )}
      </div>
    </li>
  )
}
