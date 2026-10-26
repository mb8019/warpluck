import type { StackKind } from './types'

/** 블루 아카이브 모집 스택(한국 서버 11/10 개편 뒤): 100번째는 ★3 확정(픽업 50%), 200번째는 픽업 확정 */
export const HALF_PITY = 100
export const HARD_PITY = 200
/** 모집 1회에 드는 청휘석 */
export const PYROXENE_PER_PULL = 120
/** 모집 마일리지 초회 보상 중 10회 모집 티켓을 주는 마일리지 (반복 보상에는 티켓이 없다). 공지 기준 */
export const TICKET_MILEAGE = [70, 130, 150, 170, 270, 330, 350, 370]

export const STACK_LABEL: Record<StackKind, string> = {
  NORMAL: '일반 모집 스택',
  SPECIAL: '특별 스택',
}

export const STACK_NOTE: Record<StackKind, string> = {
  NORMAL: '픽업 모집',
  SPECIAL: '특별 픽업·페스 모집',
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
