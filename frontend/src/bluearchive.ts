import { iconUrl, type IconIndex } from './icons'
import type { FutureRecruitment, FutureSchedule, StackKind } from './types'

/** 블루 아카이브 모집 스택(한국 서버 11/10 개편 뒤): 100번째는 ★3 확정(픽업 50%), 200번째는 픽업 확정 */
export const HALF_PITY = 100
export const HARD_PITY = 200
/** 모집 1회에 픽업 학생이 나올 확률 (학생당 0.7%. 서버의 RecruitmentLuck와 같은 값) */
export const PICKUP_RATE = 0.007
/** 100번째 모집(★3 확정)에서 그것이 픽업 학생일 확률 */
export const HALF_PITY_RATE = 0.5
/** 모집 1회에 드는 청휘석 */
export const PYROXENE_PER_PULL = 120
/** 모집 마일리지 초회 보상 중 10회 모집 티켓을 주는 마일리지 (반복 보상에는 티켓이 없다). 공지 기준 */
export const TICKET_MILEAGE = [70, 130, 150, 170, 270, 330, 350, 370]

/**
 * 공지(11/10 모집 시스템 개편)의 두 스택. "모집 스택"은 픽업 모집(상시 학생 픽업)에, "특별 스택"은 특별 픽업 모집(한정 학생)과
 * 페스 모집에 쌓이고 서로 공유되지 않는다. 화면에서는 특별 스택을 "한정 픽업"이라 부르고 맨 앞에 둔다
 */
export const STACK_LABEL: Record<StackKind, string> = {
  SPECIAL: '한정 픽업',
  NORMAL: '일반 모집 스택',
}

/** 탭 아래 설명: 어느 모집에서 쌓이는지 */
export const STACK_NOTE: Record<StackKind, string> = {
  SPECIAL:
    '한정 학생 픽업(게임 안 이름: 특별 픽업 모집)과 페스 모집에서 같이 쌓이는 스택이에요(공지의 "특별 스택"). 일반 모집 스택과 따로 세고, 모집 기간이 끝나도 다음 한정 픽업·페스 모집으로 이어져요.',
  NORMAL:
    '상시 학생 픽업 모집에서 쌓이는 스택이에요(공지의 "모집 스택"). 한정 픽업과 따로 세고, 모집 기간이 끝나도 다음 픽업 모집으로 이어져요.',
}

/** 그 스택에 쌓이는 모집 (미래시의 모집 종류). 배포(given)·리콜렉트는 픽업 모집이 아니라 넣지 않는다 */
export const STACK_TYPES: Record<StackKind, string[]> = {
  SPECIAL: ['limited', 'fes'],
  NORMAL: ['usual'],
}

/** 지금 진행 중인 픽업 학생 하나 */
export interface CurrentPickup {
  student: string
  /** 픽업이 끝나는 때 (모르면 null) */
  until: string | null
}

/**
 * 지금 진행 중인 그 스택의 픽업 학생 (미래시 일정 기준, 한국 공지로 확정된 것만). 같은 학생이 둘이면 하나만.
 * 픽업 기간은 모집마다 따로 있다 (이벤트는 2주인데 픽업은 1주씩 바뀌기도 한다)
 */
export function currentPickups(schedule: FutureSchedule, kind: StackKind, now: number): CurrentPickup[] {
  const out: CurrentPickup[] = []
  for (const content of schedule.contents) {
    if (!content.confirmed) continue
    for (const recruitment of content.recruitments) {
      if (!recruitment.pickup || !STACK_TYPES[kind].includes(recruitment.type) || !recruitment.student) continue
      const since = Date.parse(recruitment.since ?? content.startAt)
      const untilText = recruitment.until ?? content.endAt
      const until = untilText ? Date.parse(untilText) : Number.POSITIVE_INFINITY
      if (!(since <= now && now < until)) continue
      if (!out.some((pickup) => pickup.student === recruitment.student)) out.push({ student: recruitment.student, until: untilText })
    }
  }
  return out
}

/** 픽업 학생 하나를 얻은 기록. 학생 이름은 비워도 된다 */
export interface PickupEntry {
  id: string
  student: string
  /** 그 학생이 나온 모집이 스택 몇 번째였는지 (1~200) */
  stack: number
}

export interface StackRecord {
  pickups: PickupEntry[]
  /** 마지막 픽업 이후 지금 쌓인 스택 (0~199) */
  current: number
}

export interface RecruitmentRecord {
  NORMAL: StackRecord
  SPECIAL: StackRecord
  /** 이번 모집 기간에 쌓인 모집 마일리지 (기간이 끝나면 0으로 돌아간다) */
  mileage: number
}

const STORAGE_KEY = 'warpluck.bluearchive.v1'
const MAX_PICKUPS = 100

export const emptyRecord = (): RecruitmentRecord => ({
  NORMAL: { pickups: [], current: 0 },
  SPECIAL: { pickups: [], current: 0 },
  mileage: 0,
})

const clampInt = (value: unknown, min: number, max: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(max, Math.max(min, Math.round(value))) : min

function readStack(raw: unknown): StackRecord {
  const value = (raw ?? {}) as { pickups?: unknown; current?: unknown }
  const pickups = Array.isArray(value.pickups) ? value.pickups : []
  return {
    pickups: pickups.slice(0, MAX_PICKUPS).flatMap((item, index) => {
      const entry = (item ?? {}) as { id?: unknown; student?: unknown; stack?: unknown }
      const stack = clampInt(entry.stack, 0, HARD_PITY)
      if (stack < 1) return []
      return [
        {
          id: typeof entry.id === 'string' && entry.id ? entry.id : `saved-${index}`,
          student: typeof entry.student === 'string' ? entry.student.slice(0, 40) : '',
          stack,
        },
      ]
    }),
    current: clampInt(value.current, 0, HARD_PITY - 1),
  }
}

/** 이 브라우저에 저장해 둔 기록. 없거나 망가졌으면 빈 기록 */
export function loadRecord(): RecruitmentRecord {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return emptyRecord()
    const parsed = JSON.parse(raw) as Partial<Record<keyof RecruitmentRecord, unknown>>
    return {
      NORMAL: readStack(parsed.NORMAL),
      SPECIAL: readStack(parsed.SPECIAL),
      mileage: clampInt(parsed.mileage, 0, 9999),
    }
  } catch {
    return emptyRecord()
  }
}

export function saveRecord(record: RecruitmentRecord) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(record))
  } catch {
    // 저장소를 못 쓰는 환경이면 이번 화면에서만 쓴다
  }
}

export const MAX_STACK_PICKUPS = MAX_PICKUPS

/**
 * 지금부터 pulls회를 더 모집할 때 청휘석으로 해야 하는 횟수. 모집할 때마다 마일리지가 1 쌓이고(티켓 모집 포함),
 * 초회 보상의 10회 모집 티켓이 나오면 그 티켓부터 쓴다고 본다
 */
export function paidPulls(pulls: number, mileage: number): { paid: number; free: number } {
  let paid = 0
  let free = 0
  let tickets = 0
  let current = mileage
  for (let i = 0; i < pulls; i++) {
    if (tickets > 0) {
      tickets--
      free++
    } else {
      paid++
    }
    current++
    if (TICKET_MILEAGE.includes(current)) tickets += 10
  }
  return { paid, free }
}

/** 기록 줄마다 붙일 id (화면 목록의 key) */
export const newEntryId = () => `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`

/** 모집 종류 이름 (몰루로그와 같은 말) */
export function recruitmentLabel({ type, rerun }: Pick<FutureRecruitment, 'type' | 'rerun'>): string {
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

const KST = 'Asia/Seoul'

/** "11월 17일 (화)" (한국 시간) */
export const dayLabel = (iso: string) =>
  new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** 한국 시간 날짜 열쇠 (같은 날 시작하는 일정을 묶는다) */
export const dayKey = (iso: string) => new Date(iso).toLocaleDateString('sv-SE', { timeZone: KST })

/** 오늘부터 며칠 뒤인지 (한국 시간 날짜 기준) */
export function daysFromToday(iso: string, now: number): number {
  const day = (value: number | string) => Date.parse(`${new Date(value).toLocaleDateString('sv-SE', { timeZone: KST })}T00:00:00Z`)
  return Math.round((day(iso) - day(now)) / 86_400_000)
}

/**
 * 학생 그림: 함께 배포하는 아이콘에 있으면 그것, 없는 새 학생이면 서버가 몰루로그에서 받아 둔 그림.
 * 아이콘 목록을 받기 전에는 아무것도 묻지 않는다 (받고 나서 두 번 그리지 않게)
 */
export function studentIcon(icons: IconIndex | null, studentId: string | null, student: string): string | null {
  const bundled = iconUrl(icons, 'bluearchive', studentId, student)
  if (bundled || !icons || !studentId || !/^\d{4,6}$/.test(studentId)) return bundled
  return `/api/bluearchive/students/${studentId}.webp`
}
