import { useEffect, useState } from 'react'
import { fetchLimbusNews, fetchLimbusRewards } from '../api'
import type { Page } from './Navigation'
import type { LimbusAnnouncementKind, LimbusNews, LimbusReward, LimbusSchedule, LimbusScheduleKind, LimbusWalpurgis } from '../types'

const KST = 'Asia/Seoul'
/** 발푸르기스의 밤은 보통 2주쯤 열린다: 시작한 지 이보다 오래되면 지난 회차로 본다 (끝나는 날은 공지 이미지에만 있다) */
const PAST_AFTER_DAYS = 21

const ANNOUNCEMENT_LABEL: Record<LimbusAnnouncementKind, string> = {
  walpurgis: '발푸밤',
  extraction: '신규 추출',
  update: '업데이트',
  fix: '수정',
  event: '이벤트',
  video: '영상',
  notice: '공지',
}

const SCHEDULE_LABEL: Record<LimbusScheduleKind, string> = {
  walpurgis: '발푸르기스의 밤',
  season: '시즌',
  identity: '신규 인격',
  ego: '신규 E.G.O',
  extraction: '신규 추출',
  update: '업데이트',
  event: '이벤트',
}

/** 바깥 링크는 https만 (서버가 만든 주소지만 한 번 더 막는다) */
const safe = (url: string | null | undefined) => (url && /^https:\/\/[^\s]+$/.test(url) ? url : null)

/** 한국 시간 오늘 (YYYY-MM-DD) */
const todayKey = (now: number) => new Date(now).toLocaleDateString('sv-SE', { timeZone: KST })

/** "10월 29일 (목)": 한국 시간 날짜(YYYY-MM-DD) */
const dateLabel = (date: string) =>
  new Date(`${date}T12:00:00+09:00`).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "10월 26일": 시각(ISO) */
const shortDay = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', timeZone: KST })

/** "9월 17일 오전 6:00까지" */
const untilLabel = (iso: string) =>
  `${new Date(iso).toLocaleString('ko-KR', { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone: KST })}까지`

/** 받기 시작하는 때. 공지에 시각 없이 날짜만 있으면("11월 19일 정기 업데이트 이후") 서버가 그날 0시로 주므로 날짜만 */
const fromLabel = (iso: string) => {
  const date = new Date(iso)
  const midnight = date.toLocaleString('en-GB', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: KST }) === '00:00'
  return date.toLocaleString('ko-KR', midnight ? { month: 'long', day: 'numeric', timeZone: KST } : { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone: KST })
}

/** 오늘부터 며칠 뒤인지 (한국 시간 날짜끼리) */
const daysUntil = (date: string, now: number) => Math.round((Date.parse(`${date}T00:00:00Z`) - Date.parse(`${todayKey(now)}T00:00:00Z`)) / 86_400_000)

const dayWord = (days: number) => (days === 0 ? '오늘' : days === 1 ? '내일' : days > 1 ? `${days}일 뒤` : '')

/** "3시간 전 확인" */
function checkedLabel(checkedAt: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

interface Props {
  page: Page
}

/** 림버스 컴퍼니: 최신 소식(#limbus)과 발푸르기스의 밤·일정(#limbus/futures). 두 화면이 같은 소식을 쓴다 */
export function LimbusPanel({ page }: Props) {
  const [data, setData] = useState<LimbusNews | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [rewards, setRewards] = useState<LimbusReward[]>([])

  useEffect(() => {
    const controller = new AbortController()
    fetchLimbusNews(controller.signal)
      .then(setData)
      .catch((e: Error) => {
        if (!controller.signal.aborted) setError(e.message)
      })
    return () => controller.abort()
  }, [])

  // 우편 보상은 따로 받는다 (못 받으면 그 칸만 없이)
  useEffect(() => {
    const controller = new AbortController()
    fetchLimbusRewards(controller.signal)
      .then((list) => setRewards(list.rewards))
      .catch(() => undefined)
    return () => controller.abort()
  }, [])

  const now = Date.now()
  const status = (
    <>
      {!data && !error && <p className="card muted">소식을 불러오는 중이에요…</p>}
      {error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}
      {data && !data.checkedAt && <p className="card muted">아직 소식을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && <p className="hint">최근 확인에 일부 실패해서 예전에 받아 둔 소식도 함께 보여 주고 있어요.</p>}
    </>
  )
  if (!data?.checkedAt) return <div className="limbus">{status}</div>

  return (
    <div className="limbus">
      {status}
      {page === 'futures' ? <Schedule data={data} now={now} /> : <Latest data={data} now={now} rewards={rewards} />}
    </div>
  )
}

/** 받을 수 있는 게임 내 우편 보상 (마감이 가까운 것부터, 기한이 지난 것은 화면에서도 뺀다) */
function Rewards({ rewards, now }: { rewards: LimbusReward[]; now: number }) {
  const open = rewards.filter((reward) => Date.parse(reward.until) > now)
  if (open.length === 0) return null
  return (
    <section className="card" aria-labelledby="limbus-rewards">
      <h2 id="limbus-rewards">받을 수 있는 우편 보상</h2>
      <ul className="limbus-list">
        {open.map((reward) => {
          const days = daysUntil(todayKey(Date.parse(reward.until)), now)
          const later = reward.from && Date.parse(reward.from) > now
          return (
            <li key={reward.id} className="limbus-item">
              <p className="limbus-meta">
                <span className="limbus-tag walpurgis">우편</span>
                <span>
                  {untilLabel(reward.until)}
                  {dayWord(days) && ` · ${dayWord(days)} 마감`}
                </span>
              </p>
              <p className="limbus-title">
                <b>{reward.items}</b>
                {reward.name && ` · ${reward.name}`}
              </p>
              {later && <p className="limbus-reward-note">{fromLabel(reward.from!)}부터 받을 수 있어요.</p>}
              {reward.target && <p className="limbus-reward-note">대상: {reward.target}</p>}
              {safe(reward.url) && (
                <p className="limbus-reward-note">
                  <a href={safe(reward.url)!} target="_blank" rel="noreferrer">
                    공지 보기
                  </a>
                </p>
              )}
            </li>
          )
        })}
      </ul>
      <p className="hint">게임 안 우편함에서 받아요. 프로젝트문이 스팀에 올린 공지(한국어)에서 보상과 기한을 읽어 오고, 새 보상과 마감 전날은 디스코드로도 알려요.</p>
    </section>
  )
}

function Latest({ data, now, rewards }: { data: LimbusNews; now: number; rewards: LimbusReward[] }) {
  const walpurgis = data.walpurgis
  const upcoming = walpurgis?.startDate ? daysUntil(walpurgis.startDate, now) >= 0 : false
  return (
    <>
      {walpurgis && upcoming && walpurgis.startDate && (
        <a className="card walpurgis-banner" href="#limbus/futures">
          <span className="limbus-tag walpurgis">발푸르기스의 밤</span>
          <span className="walpurgis-banner-text">
            {walpurgisName(walpurgis)} · {dateLabel(walpurgis.startDate)} 시작 · {dayWord(daysUntil(walpurgis.startDate, now))}
          </span>
        </a>
      )}

      <Rewards rewards={rewards} now={now} />

      <section className="card" aria-labelledby="limbus-notices">
        <div className="card-head">
          <h2 id="limbus-notices">공식 공지</h2>
          {data.checkedAt && <span className="badge subtle">{checkedLabel(data.checkedAt)}</span>}
        </div>
        {data.announcements.length === 0 ? (
          <p className="muted">받아 온 공지가 없어요.</p>
        ) : (
          <ul className="limbus-list">
            {data.announcements.map((item) => (
              <li key={item.id} className="limbus-item">
                <p className="limbus-meta">
                  <span className={`limbus-tag ${item.kind}`}>{ANNOUNCEMENT_LABEL[item.kind] ?? '공지'}</span>
                  <span>{shortDay(item.publishedAt)}</span>
                </p>
                {safe(item.url) ? (
                  <a className="limbus-title" href={safe(item.url)!} target="_blank" rel="noreferrer">
                    {item.title}
                  </a>
                ) : (
                  <p className="limbus-title">{item.title}</p>
                )}
              </li>
            ))}
          </ul>
        )}
        <p className="hint">프로젝트문이 스팀에 올린 공지예요. 공지 내용은 대부분 이미지라 제목만 모았고, 누르면 스팀에서 열려요.</p>
      </section>

      <section className="card" aria-labelledby="limbus-videos">
        <h2 id="limbus-videos">공식 유튜브</h2>
        {data.videos.length === 0 ? (
          <p className="muted">받아 온 영상이 없어요.</p>
        ) : (
          <ul className="limbus-videos">
            {data.videos.map((video) => (
              <li key={video.id}>
                <a className="limbus-video" href={safe(video.url) ?? undefined} target="_blank" rel="noreferrer">
                  {safe(video.thumbnail) && (
                    <img
                      src={safe(video.thumbnail)!}
                      alt=""
                      loading="lazy"
                      width={480}
                      height={360}
                      onError={(e) => (e.currentTarget.style.display = 'none')}
                    />
                  )}
                  <span className="limbus-video-title">{video.title}</span>
                  {video.publishedAt && <span className="limbus-video-date">{shortDay(video.publishedAt)}</span>}
                </a>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  )
}

const walpurgisName = (walpurgis: LimbusWalpurgis) => (walpurgis.number ? `제${walpurgis.number}회 발푸르기스의 밤` : '발푸르기스의 밤')

function Schedule({ data, now }: { data: LimbusNews; now: number }) {
  const today = todayKey(now)
  // 이미 시작했고 끝나는 때를 아는 일정은 "진행 중"으로, 나머지는 날짜로 묶는다
  const groups: { key: string; label: string; items: LimbusSchedule[] }[] = []
  for (const item of data.schedule) {
    const ongoing = item.date < today
    const key = ongoing ? 'now' : item.date
    let group = groups.find((candidate) => candidate.key === key)
    if (!group) {
      const days = daysUntil(item.date, now)
      group = { key, label: ongoing ? '진행 중' : `${dateLabel(item.date)}${days >= 0 && dayWord(days) ? ` · ${dayWord(days)}` : ''}`, items: [] }
      groups.push(group)
    }
    group.items.push(item)
  }
  return (
    <>
      <Walpurgis walpurgis={data.walpurgis} now={now} checkedAt={data.checkedAt} />

      <section className="card" aria-labelledby="limbus-schedule">
        <h2 id="limbus-schedule">다가오는 일정</h2>
        {groups.length === 0 && <p className="muted">앞으로 공지된 일정이 없어요.</p>}
        {groups.map((group) => (
          <section key={group.key} className="future-group" aria-label={group.label}>
            <h3 className="future-day">{group.label}</h3>
            <ul className="limbus-list">
              {group.items.map((item) => (
                <li key={`${item.date}-${item.kind}-${item.title}`} className="limbus-item">
                  <p className="limbus-meta">
                    <span className={`limbus-tag ${item.kind}`}>{SCHEDULE_LABEL[item.kind] ?? '일정'}</span>
                    {item.until && <span>{untilLabel(item.until)}</span>}
                  </p>
                  {safe(item.url) ? (
                    <a className="limbus-title" href={safe(item.url)!} target="_blank" rel="noreferrer">
                      {item.title}
                    </a>
                  ) : (
                    <p className="limbus-title">{item.title}</p>
                  )}
                  {item.names.length > 0 && (
                    <ul className="limbus-names" aria-label="이름">
                      {item.names.map((name) => (
                        <li key={name}>{name}</li>
                      ))}
                    </ul>
                  )}
                </li>
              ))}
            </ul>
          </section>
        ))}
        <p className="hint">
          신규 인격·E.G.O 날짜와 이름은 공식 유튜브 영상 설명에서, 업데이트 날짜는 스팀 공지 제목에서 모았어요. 30분마다 새로 받아요.
        </p>
      </section>
    </>
  )
}

function Walpurgis({ walpurgis, now, checkedAt }: { walpurgis: LimbusWalpurgis | null; now: number; checkedAt: string | null }) {
  const [imageFailed, setImageFailed] = useState(false)
  if (!walpurgis) {
    return (
      <section className="card walpurgis-card" aria-labelledby="walpurgis-title">
        <div className="card-head">
          <h2 id="walpurgis-title">발푸르기스의 밤</h2>
          {checkedAt && <span className="badge subtle">{checkedLabel(checkedAt)}</span>}
        </div>
        <p className="muted">최근 공지에 발푸르기스의 밤 소식이 없어요. 공지가 올라오면 여기에 시작일과 신규 인격이 보여요.</p>
      </section>
    )
  }
  const days = walpurgis.startDate ? daysUntil(walpurgis.startDate, now) : null
  const image = safe(walpurgis.image)
  const url = safe(walpurgis.url)
  const pv = safe(walpurgis.pv)
  const links = (
    <p className="walpurgis-links">
      {url && (
        <a href={url} target="_blank" rel="noreferrer">
          공지 보기 (기간·픽업)
        </a>
      )}
      {pv && (
        <a href={pv} target="_blank" rel="noreferrer">
          PV 보기
        </a>
      )}
    </p>
  )
  // 시작한 지 오래된 회차(보통 2주쯤 열린다)는 끝난 것으로 보고, 다음 회차를 기다린다고 알린다
  if (days !== null && days < -PAST_AFTER_DAYS) {
    return (
      <section className="card walpurgis-card" aria-labelledby="walpurgis-title">
        <div className="card-head">
          <h2 id="walpurgis-title">발푸르기스의 밤</h2>
          {checkedAt && <span className="badge subtle">{checkedLabel(checkedAt)}</span>}
        </div>
        <p className="muted">다음 발푸르기스의 밤은 아직 공지 전이에요. 공지가 올라오면 여기에 시작일과 신규 인격이 보여요.</p>
        <p className="walpurgis-last">
          지난 회차: {walpurgisName(walpurgis)} · {walpurgis.startDate && dateLabel(walpurgis.startDate)} 시작
        </p>
        {links}
      </section>
    )
  }
  return (
    <section className="card walpurgis-card" aria-labelledby="walpurgis-title">
      <div className="card-head">
        <h2 id="walpurgis-title">{walpurgisName(walpurgis)}</h2>
        {days !== null && days >= 0 && <span className="badge">{days === 0 ? '오늘 시작' : `D-${days}`}</span>}
      </div>
      {walpurgis.startDate ? (
        <p className="walpurgis-when">
          {dateLabel(walpurgis.startDate)} {days !== null && days >= 0 ? '시작' : '시작했어요'}
          <span className="muted"> · 끝나는 날은 공지에서 확인해 주세요</span>
        </p>
      ) : (
        <p className="walpurgis-when muted">시작일은 아직 모르거나 공지 이미지에만 있어요.</p>
      )}
      {walpurgis.names.length > 0 && (
        <>
          <h3 className="limbus-subhead">신규 인격·E.G.O</h3>
          <ul className="limbus-names">
            {walpurgis.names.map((name) => (
              <li key={name}>{name}</li>
            ))}
          </ul>
        </>
      )}
      {image && !imageFailed && url && (
        <a className="walpurgis-image" href={url} target="_blank" rel="noreferrer">
          <img src={image} alt={`${walpurgisName(walpurgis)} 공지 이미지`} loading="lazy" onError={() => setImageFailed(true)} />
        </a>
      )}
      {links}
    </section>
  )
}
