import type { ComparedPlayer, GameSlug } from './types'

/**
 * 운 비교: 저장한 계정들의 운을 나란히 본다. 목록에서 고른 계정은 이 브라우저에만 기억해 둔다
 * (서버가 붙인 무작위 이름으로 기억한다. UID는 브라우저에 오지 않는다)
 */

/** 한 번에 비교하는 계정 수 (서버와 같다) */
export const MAX_COMPARED = 8

const STORAGE_KEY = 'warpluck.compare.v1'
/** 서버가 붙이는 이름의 모양 (다른 모양은 서버가 거절한다) */
const KEY_PATTERN = /^[A-Za-z0-9_-]{22}$/

function readAll(): Record<string, unknown> {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '{}')
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

/** 그 게임에서 지난번에 고른 계정의 이름. 없거나 망가졌으면 빈 것 */
export function loadPicked(game: GameSlug): string[] {
  const keys = ((readAll()[game] ?? {}) as { keys?: unknown }).keys
  return Array.isArray(keys) ? [...new Set(keys.filter((key): key is string => typeof key === 'string' && KEY_PATTERN.test(key)))].slice(0, MAX_COMPARED) : []
}

export function savePicked(game: GameSlug, keys: string[]) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ ...readAll(), [game]: { keys } }))
  } catch {
    // 저장소를 못 쓰는 환경이면 이번 화면에서만 쓴다
  }
}

/** 운이 좋은 순서 (상위 %가 작을수록 앞). 계산할 기록이 없는 계정은 맨 뒤 */
export function byLuck(players: ComparedPlayer[]): ComparedPlayer[] {
  return [...players].sort((a, b) => (a.overall?.topPercent ?? Number.POSITIVE_INFINITY) - (b.overall?.topPercent ?? Number.POSITIVE_INFINITY))
}

/** 픽업 승률 (승부가 없었으면 null) */
export const winRate = (player: ComparedPlayer) => (player.duels && player.duels.played > 0 ? player.duels.won / player.duels.played : null)

/** 값이 가장 좋은 계정들의 자리 (값이 있는 계정이 둘 이상일 때만). better가 'low'면 작을수록 좋다 */
export function bestOf(values: (number | null)[], better: 'low' | 'high'): Set<number> {
  const known = values.filter((value): value is number => value !== null)
  if (known.length < 2) return new Set()
  const best = better === 'low' ? Math.min(...known) : Math.max(...known)
  return new Set(values.flatMap((value, index) => (value === best ? [index] : [])))
}
