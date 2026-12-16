import { writeStored } from './accountData'

/**
 * 실버 팰리스 개막(뽑기) 기록: 뽑기 기록을 받아 올 길이 없어서 방문자가 직접 적는다. 이 브라우저에만 저장하고,
 * 운을 계산할 때는 이름 없이 숫자만 보낸다. 운 분석 화면과 뽑기 계획(지금 횟수 채우기)이 같이 쓴다
 */

export type SilverPalaceKind = 'LIMITED_CHARACTER' | 'LIMITED_WEAPON' | 'STANDARD_CHARACTER' | 'STANDARD_WEAPON'

/** 화면 순서: 기간 한정 공연·독백을 먼저 */
export const SP_KINDS: SilverPalaceKind[] = ['LIMITED_CHARACTER', 'LIMITED_WEAPON', 'STANDARD_CHARACTER', 'STANDARD_WEAPON']

export interface SilverPalaceBanner {
  /** 게임 안 이름 */
  label: string
  /** 확정 획득 카운트가 세는 것 */
  target: string
  /** 최대 이 횟수 안에 확정 (공식 공지) */
  hardPity: number
  /** 탭 아래 설명: 무엇을 적는지 */
  note: string
}

/** 공식 「개막 규칙 설명」 공지의 숫자 (서버의 SilverPalaceGacha와 같은 값) */
export const SP_BANNERS: Record<SilverPalaceKind, SilverPalaceBanner> = {
  LIMITED_CHARACTER: {
    label: '기간 한정 공연',
    target: '한정 5성 캐릭터',
    hardPity: 100,
    note: '「판별 탄환」으로 여는 캐릭터 개막이에요. 한정 5성 캐릭터가 나온 것만 적어요. 확정 획득 카운트는 모든 기간 한정 공연이 같이 쓰고, 한정 5성 캐릭터가 나오면 0으로 돌아가요. 한정이 아닌 5성 캐릭터가 나와도 카운트는 그대로 쌓여서 적지 않아요.',
  },
  LIMITED_WEAPON: {
    label: '기간 한정 독백',
    target: '한정 5성 동기',
    hardPity: 80,
    note: '「추리 탄환」으로 여는 동기 개막이에요. 한정 5성 동기가 나온 것만 적어요. 확정 획득 카운트는 모든 기간 한정 독백이 같이 쓰고, 한정 5성 동기가 나오면 0으로 돌아가요. 한정이 아닌 5성 동기가 나와도 카운트는 그대로 쌓여서 적지 않아요.',
  },
  STANDARD_CHARACTER: {
    label: '상설 공연',
    target: '5성 캐릭터',
    hardPity: 80,
    note: '「재연의 탄환」으로 여는 캐릭터 개막이에요. 5성 캐릭터가 나온 것을 적어요. 200회 누적으로 「개막 출사표」에서 골라 받은 캐릭터는 뽑은 것이 아니라서 적지 않아요.',
  },
  STANDARD_WEAPON: {
    label: '상설 독백',
    target: '5성 동기',
    hardPity: 80,
    note: '「재연의 탄환」으로 여는 동기 개막이에요. 5성 동기가 나온 것을 적어요.',
  },
}

/** 5성 하나를 얻은 기록. 이름은 비워도 된다 (서버에 보내지 않는다) */
export interface SilverPalaceEntry {
  id: string
  name: string
  /** 그 5성이 나온 개막이 카운트 몇 번째였는지 (1~확정 횟수) */
  count: number
}

export interface SilverPalaceStackRecord {
  pickups: SilverPalaceEntry[]
  /** 마지막으로 나온 뒤 지금까지 쌓인 횟수 (0~확정 횟수-1) */
  current: number
}

export type SilverPalaceRecord = Record<SilverPalaceKind, SilverPalaceStackRecord>

const STORAGE_KEY = 'warpluck.silverpalace.v1'
/** 배너 묶음마다 적을 수 있는 기록 수 (서버의 한도와 같다) */
export const SP_MAX_PICKUPS = 100
export const SP_MAX_NAME = 40

export const emptySilverPalace = (): SilverPalaceRecord => ({
  LIMITED_CHARACTER: { pickups: [], current: 0 },
  LIMITED_WEAPON: { pickups: [], current: 0 },
  STANDARD_CHARACTER: { pickups: [], current: 0 },
  STANDARD_WEAPON: { pickups: [], current: 0 },
})

const clampInt = (value: unknown, min: number, max: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(max, Math.max(min, Math.round(value))) : min

function readStack(raw: unknown, hardPity: number): SilverPalaceStackRecord {
  const value = (raw !== null && typeof raw === 'object' ? raw : {}) as { pickups?: unknown; current?: unknown }
  const pickups = Array.isArray(value.pickups) ? value.pickups : []
  // 줄마다 id가 달라야 한다 (화면 목록의 key이고 지울 때 그 줄만 고른다): 없거나 겹치면 새로 붙인다
  const ids = new Set<string>()
  const idOf = (raw: unknown, index: number) => {
    let id = typeof raw === 'string' && raw ? raw.slice(0, 40) : `saved-${index}`
    for (let n = 0; ids.has(id); n++) id = `saved-${index}-${n}`
    ids.add(id)
    return id
  }
  return {
    pickups: pickups.slice(0, SP_MAX_PICKUPS).flatMap((item, index) => {
      const entry = (item !== null && typeof item === 'object' ? item : {}) as { id?: unknown; name?: unknown; count?: unknown }
      const count = clampInt(entry.count, 0, hardPity)
      if (count < 1) return []
      return [
        {
          id: idOf(entry.id, index),
          name: typeof entry.name === 'string' ? entry.name.slice(0, SP_MAX_NAME) : '',
          count,
        },
      ]
    }),
    current: clampInt(value.current, 0, hardPity - 1),
  }
}

/** 이 브라우저에 저장해 둔 기록. 없거나 망가졌으면 빈 기록 (망가진 칸만 비운다) */
export function loadSilverPalace(): SilverPalaceRecord {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return emptySilverPalace()
    const parsed = JSON.parse(raw) as unknown
    const saved = (parsed !== null && typeof parsed === 'object' ? parsed : {}) as Partial<Record<SilverPalaceKind, unknown>>
    const record = emptySilverPalace()
    for (const kind of SP_KINDS) record[kind] = readStack(saved[kind], SP_BANNERS[kind].hardPity)
    return record
  } catch {
    return emptySilverPalace()
  }
}

export function saveSilverPalace(record: SilverPalaceRecord) {
  try {
    writeStored(STORAGE_KEY, JSON.stringify(record), JSON.stringify(emptySilverPalace()))
  } catch {
    // 저장소를 못 쓰는 환경이면 이번 화면에서만 쓴다
  }
}

/** 기록 줄마다 붙일 id (화면 목록의 key) */
export const newSilverPalaceId = () => `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`

/** 서버에 보내는 모양: 이름을 빼고 숫자만 */
export const silverPalaceRequest = (record: SilverPalaceRecord) =>
  SP_KINDS.map((kind) => ({ kind, pickups: record[kind].pickups.map((entry) => entry.count), current: record[kind].current }))
