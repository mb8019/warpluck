import { useEffect, useState } from 'react'
import { fetchBroadcasts } from '../api'
import type { Broadcast, BroadcastList, SiteGame } from '../types'

const KST = 'Asia/Seoul'
/** 시작하고 이 시간 동안은 "방송 중"으로 본다 (버전 방송은 보통 1~2시간) */
const LIVE_MS = 2 * 60 * 60 * 1000
/** 지난 방송은 최근 몇 개만 */
const PAST_SHOWN = 3

/** 공식 유튜브 채널 (명조 일정 출처, 일섭 안내) */
const CHANNELS = {
  genshin: 'https://www.youtube.com/@GenshinImpact_KR',
  starrail: 'https://www.youtube.com/@HonkaiStarRail_KR',
  zzz: 'https://www.youtube.com/@ZZZ_KO',
  wuwa: 'https://www.youtube.com/@WW_KR_Official',
  bluearchiveKr: 'https://www.youtube.com/@bluearchive_kr',
  bluearchiveJp: 'https://www.youtube.com/@bluearchive_jp',
  eternalreturn: 'https://www.youtube.com/@EternalReturnKR',
  maplestory: 'https://www.youtube.com/@MapleStoryKR',
} as const

/** 카드 제목의 게임 이름 (서버 게임 목록을 기다리지 않아서 처음 열 때 이름이 바뀌어 보이지 않는다) */
const NAMES: Partial<Record<SiteGame, string>> = {
  genshin: '원신',
  starrail: '붕괴: 스타레일',
  zzz: '젠레스 존 제로',
  wuwa: '명조',
  bluearchive: '블루 아카이브',
  eternalreturn: '이터널 리턴',
  maplestory: '메이플스토리',
}

/** 일정을 읽어 오는 곳 (화면 아래 안내) */
const SOURCES: Partial<Record<SiteGame, { label: string; url: string; youtube?: string }>> = {
  genshin: { label: 'HoYoLAB 원신 공식 소식', url: 'https://www.hoyolab.com/', youtube: CHANNELS.genshin },
  starrail: { label: 'HoYoLAB 붕괴: 스타레일 공식 소식', url: 'https://www.hoyolab.com/', youtube: CHANNELS.starrail },
  zzz: { label: 'HoYoLAB 젠레스 존 제로 공식 소식', url: 'https://www.hoyolab.com/', youtube: CHANNELS.zzz },
  wuwa: { label: '명조 공식 유튜브', url: CHANNELS.wuwa },
  bluearchive: { label: '블루 아카이브 공식 커뮤니티(한섭)와 공식 사이트(일섭)', url: 'https://forum.nexon.com/bluearchive', youtube: CHANNELS.bluearchiveKr },
  eternalreturn: { label: '님블뉴런 스팀 공식 공지', url: 'https://store.steampowered.com/news/app/1049590', youtube: CHANNELS.eternalreturn },
  maplestory: { label: '메이플스토리 공식 유튜브', url: CHANNELS.maplestory },
}

/** 바깥 링크는 https만 (서버가 고른 주소지만 한 번 더 막는다) */
const safe = (url: string | null | undefined) => (url && /^https:\/\/[^\s]+$/.test(url) ? url : null)

/** "11월 7일 (토)" */
const dayLabel = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "오후 9:00" */
const timeLabel = (iso: string) => new Date(iso).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit', timeZone: KST })

/** 한국 시간 날짜 (YYYY-MM-DD) */
const dateKey = (time: number) => new Date(time).toLocaleDateString('sv-SE', { timeZone: KST })

/** "3시간 전 확인" */
function checkedLabel(checkedAt: string, now: number): string {
  const minutes = Math.max(0, Math.round((now - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

type Status = 'live' | 'soon' | 'upcoming' | 'unknown' | 'past'

function statusOf(broadcast: Broadcast, now: number): Status {
  if (!broadcast.startsAt) return 'unknown'
  const start = new Date(broadcast.startsAt).getTime()
  if (now >= start + LIVE_MS) return 'past'
  if (now >= start) return 'live'
  return start - now < 24 * 60 * 60 * 1000 ? 'soon' : 'upcoming'
}

/** "방송 중", "2시간 10분 뒤", "내일", "3일 뒤", "시간 미정", "지난 방송" */
function statusLabel(broadcast: Broadcast, status: Status, now: number): string {
  if (status === 'live') return '방송 중'
  if (status === 'past') return '지난 방송'
  if (status === 'unknown' || !broadcast.startsAt) return '시간 미정'
  const start = new Date(broadcast.startsAt).getTime()
  const minutes = Math.ceil((start - now) / 60000)
  if (status === 'soon') {
    if (minutes <= 1) return '곧 시작'
    if (minutes < 60) return `${minutes}분 뒤`
    const hours = Math.floor(minutes / 60)
    const rest = minutes % 60
    return rest === 0 ? `${hours}시간 뒤` : `${hours}시간 ${rest}분 뒤`
  }
  const days = Math.round((Date.parse(`${dateKey(start)}T00:00:00Z`) - Date.parse(`${dateKey(now)}T00:00:00Z`)) / 86_400_000)
  return days <= 1 ? '내일' : `${days}일 뒤`
}

/** 방송 중 → 다가오는 순 → 시간 미정 → 지난 방송(최근 것부터 몇 개) */
function arrange(broadcasts: Broadcast[], now: number) {
  const time = (broadcast: Broadcast) => (broadcast.startsAt ? new Date(broadcast.startsAt).getTime() : 0)
  const withStatus = broadcasts.map((broadcast) => ({ broadcast, status: statusOf(broadcast, now) }))
  const live = withStatus.filter((item) => item.status === 'live').sort((a, b) => time(a.broadcast) - time(b.broadcast))
  const next = withStatus
    .filter((item) => item.status === 'soon' || item.status === 'upcoming')
    .sort((a, b) => time(a.broadcast) - time(b.broadcast))
  const unknown = withStatus.filter((item) => item.status === 'unknown')
  const past = withStatus
    .filter((item) => item.status === 'past')
    .sort((a, b) => time(b.broadcast) - time(a.broadcast))
    .slice(0, PAST_SHOWN)
  return { current: [...live, ...next, ...unknown], past }
}

function BroadcastRow({ broadcast, status, now }: { broadcast: Broadcast; status: Status; now: number }) {
  const watch = safe(broadcast.watchUrl)
  const notice = safe(broadcast.noticeUrl)
  const label = statusLabel(broadcast, status, now)
  return (
    <li className={`broadcast-row ${status}`}>
      <div className="broadcast-when">
        {broadcast.startsAt ? (
          <>
            <time dateTime={broadcast.startsAt}>{dayLabel(broadcast.startsAt)}</time>
            <span>{timeLabel(broadcast.startsAt)}</span>
          </>
        ) : (
          <span>일정 확인 중</span>
        )}
      </div>
      <div className="broadcast-main">
        <span className={`broadcast-status ${status}`}>{label}</span>
        <span className="broadcast-title">{broadcast.title}</span>
      </div>
      <div className="broadcast-actions">
        {watch && status !== 'past' && (
          <a className="broadcast-watch" href={watch} target="_blank" rel="noreferrer" aria-label={`${broadcast.title} 보러 가기 (새 창)`}>
            {status === 'live' ? '지금 보기' : '보러 가기'}
          </a>
        )}
        {watch && status === 'past' && (
          <a className="code-notice" href={watch} target="_blank" rel="noreferrer" aria-label={`${broadcast.title} 다시 보기 (새 창)`}>
            다시 보기
          </a>
        )}
        {notice && (
          <a className="code-notice" href={notice} target="_blank" rel="noreferrer" aria-label={`${broadcast.title} 공지 보기 (새 창)`}>
            공지
          </a>
        )}
      </div>
    </li>
  )
}

function BroadcastSection({ title, broadcasts, now, empty }: { title?: string; broadcasts: Broadcast[]; now: number; empty: string }) {
  const { current, past } = arrange(broadcasts, now)
  return (
    <>
      {title && <h3 className="broadcast-subhead">{title}</h3>}
      {current.length === 0 && <p className="muted">{empty}</p>}
      {current.length > 0 && (
        <ul className="broadcast-list">
          {current.map(({ broadcast, status }) => (
            <BroadcastRow key={broadcast.id} broadcast={broadcast} status={status} now={now} />
          ))}
        </ul>
      )}
      {past.length > 0 && (
        <details className="broadcast-past">
          <summary>지난 방송 {past.length}개</summary>
          <ul className="broadcast-list">
            {past.map(({ broadcast, status }) => (
              <BroadcastRow key={broadcast.id} broadcast={broadcast} status={status} now={now} />
            ))}
          </ul>
        </details>
      )}
    </>
  )
}

interface Props {
  game: SiteGame
}

/**
 * 게임별 특별방송. 원신·스타레일·젠레스는 HoYoLAB 공식 소식, 블루 아카이브 한섭은 공식 커뮤니티 공지,
 * 일섭은 공식 사이트 공지의 페스·주년 방송만, 명조는 공식 유튜브에 예약된 버전 특별방송을 서버가 30분마다 모은다.
 * 다른 게임도 공식 유튜브에 예약된 방송 라이브로 보러 가는 곳을 채우고, 공지가 아직 없는 방송을 더한다
 */
export function BroadcastsPanel({ game }: Props) {
  const label = NAMES[game] ?? game
  const blueArchive = game === 'bluearchive'
  const [data, setData] = useState<BroadcastList | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [now, setNow] = useState(() => Date.now())

  useEffect(() => {
    const controller = new AbortController()
    setData(null)
    setError(null)
    fetchBroadcasts(game, controller.signal)
      .then(setData)
      .catch((e: Error) => {
        if (!controller.signal.aborted) setError(e.message)
      })
    return () => controller.abort()
  }, [game])

  // 남은 시간·방송 중 표시를 30초마다 다시 그린다
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 30_000)
    return () => window.clearInterval(timer)
  }, [])

  const source = SOURCES[game]
  const broadcasts = data?.broadcasts ?? []

  return (
    <section className="card broadcasts" aria-labelledby="broadcasts-title">
      <div className="card-head">
        <h2 id="broadcasts-title">{label} 특별방송</h2>
        {data?.checkedAt && <span className="badge subtle">{checkedLabel(data.checkedAt, now)}</span>}
      </div>

      {!data && !error && <p className="muted">특별방송 일정을 불러오는 중이에요…</p>}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {data && !data.checkedAt && <p className="muted">지금은 특별방송 일정을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && <p className="hint">최근 확인에 실패해서 예전에 받아 둔 일정을 보여 주고 있어요.</p>}
      {data?.checkedAt &&
        (blueArchive ? (
          <>
            <BroadcastSection
              title="한섭"
              broadcasts={broadcasts.filter((broadcast) => broadcast.region !== 'jp')}
              now={now}
              empty="공지된 한섭 방송이 없어요."
            />
            <BroadcastSection
              title="일섭 페스 방송"
              broadcasts={broadcasts.filter((broadcast) => broadcast.region === 'jp')}
              now={now}
              empty="공지된 일섭 페스 방송이 없어요. 페스·주년 방송은 보통 1월과 7월에 있어요."
            />
            <p className="hint broadcast-note">
              일섭은 방송이 많아서 페스 학생이 공개되는 페스·주년 방송만 모아요 (분기 방송·미니 방송은 빼요).{' '}
              <a href={CHANNELS.bluearchiveJp} target="_blank" rel="noreferrer">
                일섭 공식 유튜브
              </a>
            </p>
          </>
        ) : (
          <BroadcastSection
            broadcasts={broadcasts}
            now={now}
            empty={
              game === 'wuwa'
                ? '예약된 다음 버전 방송이 아직 없어요. 보통 방송 열흘쯤 전에 공식 유튜브에 예약돼요.'
                : game === 'maplestory'
                  ? '예약된 다음 방송이 아직 없어요. Maple Now는 보통 방송 당일에, 쇼케이스는 여름·겨울 업데이트 전에 공식 유튜브에 올라와요.'
                  : game === 'eternalreturn'
                    ? '공지된 다음 방송이 아직 없어요. 개발팀과의 만남 방송은 보통 새 시즌 전에 공지돼요.'
                    : '공지된 다음 버전 방송이 아직 없어요. 보통 새 버전 열흘쯤 전에 공지돼요.'
            }
          />
        ))}

      <p className="hint">
        {source && (
          <>
            일정은{' '}
            <a href={source.url} target="_blank" rel="noreferrer">
              {source.label}
            </a>
            {source.youtube && (
              <>
                {', '}
                <a href={source.youtube} target="_blank" rel="noreferrer">
                  공식 유튜브
                </a>
                에 예약된 방송
              </>
            )}
            에서 자동으로 모아요. 시각은 한국 시간이에요.{' '}
          </>
        )}
        방송이 시작되면 디스코드에서 게임 역할을 불러 알려 드려요.
      </p>
    </section>
  )
}
