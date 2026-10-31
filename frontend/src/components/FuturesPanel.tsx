import { useEffect, useState } from 'react'
import { fetchFutures } from '../api'
import { iconUrl, useIconIndex, type IconIndex } from '../icons'
import type { FutureContent, FutureRecruitment, FutureSchedule } from '../types'
import { ItemIcon } from './ItemIcon'

/** 몰루로그의 일정 종류 이름 (몰루로그 화면과 같은 말) */
const TYPE_LABEL: Record<string, string> = {
  live: '공식 방송',
  event: '이벤트',
  mini_event: '미니 이벤트',
  pickup: '픽업 모집',
  main_story: '메인 스토리',
  mini_story: '미니 스토리',
  campaign: '캠페인',
  joint_firing_drill: '종합전술시험',
  raid: '레이드',
  total_assault: '총력전',
  elimination: '대결전',
  unlimit: '제약해제결전',
  allied: '연합작전',
}

const RUN_LABEL: Record<string, string> = {
  rerun: '복각',
  permanent: '상설화',
}

/** 모집 종류 이름 (몰루로그와 같은 말) */
function recruitmentLabel({ type, rerun }: FutureRecruitment): string {
  switch (type) {
    case 'usual':
      return rerun ? '복각' : '신규'
    case 'limited':
      return rerun ? '한정 복각' : '한정 신규'
    case 'fes':
      return rerun ? '페스 복각' : '페스 신규'
    case 'recollect':
      return '리콜렉트'
    case 'archive':
      return '아카이브'
    case 'encore':
      return '앙코르'
    case 'given':
      return '배포'
    case 'premium_dash':
      return '프리미엄'
    default:
      return rerun ? '복각' : '모집'
  }
}

const TAG_LABEL: Record<string, string> = {
  recruit_free_100: '무료 100회 모집',
}

const KST = 'Asia/Seoul'

/** "11월 17일 (화)" (한국 시간) */
const dayLabel = (iso: string) =>
  new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** 한국 시간 날짜 열쇠 (같은 날 시작하는 일정을 묶는다) */
const dayKey = (iso: string) => new Date(iso).toLocaleDateString('sv-SE', { timeZone: KST })

/** 오늘부터 며칠 뒤인지 (한국 시간 날짜 기준) */
function daysFromToday(iso: string, now: number): number {
  const day = (value: number | string) => Date.parse(`${new Date(value).toLocaleDateString('sv-SE', { timeZone: KST })}T00:00:00Z`)
  return Math.round((day(iso) - day(now)) / 86_400_000)
}

/** "3시간 전 확인" */
function checkedLabel(checkedAt: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(checkedAt).getTime()) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

type Scope = 'recruit' | 'all'

/** 블루 아카이브 한국 서버 미래시. 몰루로그가 일본 서버 일정으로 정리한 예상과 한국 공지로 확정된 일정 */
export function FuturesPanel() {
  const [data, setData] = useState<FutureSchedule | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [scope, setScope] = useState<Scope>('recruit')
  const [revealed, setRevealed] = useState<string[]>([])
  const icons = useIconIndex('bluearchive', true)

  useEffect(() => {
    let current = true
    fetchFutures()
      .then((result) => current && setData(result))
      .catch((e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [])

  const now = Date.now()
  const contents = data?.contents ?? []
  const recruitCount = contents.filter((content) => content.recruitments.length > 0).length
  const shown = scope === 'all' ? contents : contents.filter((content) => content.recruitments.length > 0)
  // 이미 시작한 일정은 "진행 중" 한 묶음으로, 나머지는 시작하는 날로 묶는다
  const groups: { key: string; label: string; items: FutureContent[] }[] = []
  for (const content of shown) {
    const started = Date.parse(content.startAt) <= now
    const key = started ? 'now' : dayKey(content.startAt)
    let group = groups.find((candidate) => candidate.key === key)
    if (!group) {
      const days = daysFromToday(content.startAt, now)
      const when = days === 0 ? ' · 오늘' : days === 1 ? ' · 내일' : days > 1 ? ` · ${days}일 뒤` : ''
      const label = started ? '진행 중' : `${dayLabel(content.startAt)}${when}`
      group = { key, label, items: [] }
      groups.push(group)
    }
    group.items.push(content)
  }

  return (
    <section className="card futures" aria-labelledby="futures-title">
      <div className="card-head">
        <h2 id="futures-title">한국 서버 미래시</h2>
        {data?.checkedAt && <span className="badge subtle">{checkedLabel(data.checkedAt)}</span>}
      </div>

      {!data && !error && <p className="muted">일정을 불러오는 중이에요…</p>}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {data && !data.checkedAt && <p className="muted">지금은 일정을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && (
        <p className="hint">최근 확인에 실패해서 예전에 받아 둔 일정을 보여 주고 있어요.</p>
      )}

      {data?.checkedAt && (
        <div className="chip-row" role="group" aria-label="보여 줄 일정">
          <button type="button" className="chip" aria-pressed={scope === 'recruit'} onClick={() => setScope('recruit')}>
            모집 있는 일정<span className="chip-count">{recruitCount}</span>
          </button>
          <button type="button" className="chip" aria-pressed={scope === 'all'} onClick={() => setScope('all')}>
            전체 일정<span className="chip-count">{contents.length}</span>
          </button>
        </div>
      )}

      {data?.checkedAt && shown.length === 0 && <p className="muted">앞으로 예정된 일정이 없어요.</p>}

      {groups.map((group) => (
        <section key={group.key} className="future-group" aria-label={group.label}>
          <h3 className="future-day">{group.label}</h3>
          <ul className="future-list">
            {group.items.map((content) => (
              <FutureItem
                key={content.id || `${content.name}-${content.startAt}`}
                content={content}
                started={Date.parse(content.startAt) <= now}
                hidden={content.spoiler && !revealed.includes(content.id)}
                onReveal={() => setRevealed((ids) => [...ids, content.id])}
                icons={icons}
              />
            ))}
          </ul>
        </section>
      ))}

      <p className="hint">
        일본 서버 일정을 바탕으로{' '}
        <a href="https://mollulog.net/futures" target="_blank" rel="noreferrer">
          몰루로그
        </a>
        가 정리한 한국 서버 일정이에요. <b>예상</b>은 아직 한국 공지가 없는 일정이라 날짜와 구성이 바뀔 수 있고, 공지가 나오면{' '}
        <b>확정</b>으로 바뀌어요. 1시간마다 새로 받아요.
      </p>
    </section>
  )
}

interface ItemProps {
  content: FutureContent
  started: boolean
  hidden: boolean
  onReveal: () => void
  icons: IconIndex | null
}

/**
 * 학생 그림: 함께 배포하는 아이콘에 있으면 그것, 없는 새 학생이면 서버가 몰루로그에서 받아 둔 그림.
 * 아이콘 목록을 받기 전에는 아무것도 묻지 않는다 (받고 나서 두 번 그리지 않게)
 */
function studentIcon(icons: IconIndex | null, studentId: string | null, student: string): string | null {
  const bundled = iconUrl(icons, 'bluearchive', studentId, student)
  if (bundled || !icons || !studentId || !/^\d{4,6}$/.test(studentId)) return bundled
  return `/api/bluearchive/students/${studentId}.webp`
}

function FutureItem({ content, started, hidden, onReveal, icons }: ItemProps) {
  const type = (content.raidType && TYPE_LABEL[content.raidType]) || TYPE_LABEL[content.type] || '일정'
  const run = RUN_LABEL[content.runType]
  const pickups = content.recruitments.filter((r) => r.pickup)
  const others = content.recruitments.filter((r) => !r.pickup)
  const tags = content.tags.flatMap((tag) => (TAG_LABEL[tag] ? [TAG_LABEL[tag]] : []))
  const status = started ? null : content.confirmed ? '확정' : '예상'
  return (
    <li className="future-item">
      <p className="future-meta">
        <span className="future-type">{type}</span>
        {run && <span>{run}</span>}
        {status && <span className={content.confirmed ? 'future-status confirmed' : 'future-status'}>{status}</span>}
      </p>
      {hidden ? (
        <p className="future-name spoiler">
          <span className="muted">스토리 스포일러라 이름을 가렸어요.</span>{' '}
          <button type="button" className="ghost small" onClick={onReveal}>
            보기
          </button>
        </p>
      ) : (
        <p className="future-name">{content.name}</p>
      )}
      <p className="future-dates">
        {dayLabel(content.startAt)}
        {content.endAt ? ` ~ ${dayLabel(content.endAt)}` : ' ~'}
      </p>
      {pickups.length > 0 && (
        <ul className="future-students" aria-label="픽업 학생">
          {pickups.map((r) => (
            <li key={`${r.type}-${r.student}`}>
              <ItemIcon src={studentIcon(icons, r.studentId, r.student)} name={r.student} rarity="top" />
              <span className="student-text">
                <span className="student-name">{r.student}</span>
                <span className={`recruit-type ${r.type}`}>{recruitmentLabel(r)}</span>
              </span>
            </li>
          ))}
        </ul>
      )}
      {others.length > 0 && (
        <p className="future-others">
          함께 나오는 학생: {others.map((r) => r.student).join(', ')}
        </p>
      )}
      {tags.length > 0 && <p className="future-tags">{tags.join(' · ')}</p>}
    </li>
  )
}
