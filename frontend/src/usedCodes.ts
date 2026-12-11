/**
 * 쓴 리딤코드·쿠폰 표시. 코드가 여러 개 떠 있어도 어떤 것을 이미 썼는지 알 수 있게, 코드마다 "사용완료"를 체크해 둔다.
 * 이 브라우저에 저장하고, 디스코드로 로그인해 있으면 계정에도 저장한다(account.ts가 맞춘다: 다른 기기에서도 같은 체크가 보인다).
 * 게임마다 따로 적는다
 */

import { useSyncExternalStore } from 'react'

const STORAGE_KEY = 'warpluck.codes.used.v1'
/** 게임마다 기억하는 코드 수 (오래된 것부터 버린다). 코드는 목록에서 빠져도 한동안 기억한다: 목록을 잠깐 못 받았다가 다시 받을 수 있다 */
const MAX_PER_GAME = 200
/** 코드로 볼 수 있는 글: 빈칸 없는 1~60자 (명조 코드는 소문자가 섞이기도 한다) */
const CODE = /^\S{1,60}$/

/** 게임 → 쓴 코드 (체크한 순서) */
export type UsedCodes = Record<string, string[]>

/** 모양이 맞는 것만 남긴다 (저장값도 서버의 답도 그대로 믿지 않는다) */
export function cleanUsed(raw: unknown): UsedCodes {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {}
  const used: UsedCodes = {}
  for (const [game, codes] of Object.entries(raw as Record<string, unknown>)) {
    if (!/^[a-z]{2,20}$/.test(game) || !Array.isArray(codes)) continue
    const kept = codes.filter((code): code is string => typeof code === 'string' && CODE.test(code))
    if (kept.length > 0) used[game] = [...new Set(kept)].slice(-MAX_PER_GAME)
  }
  return used
}

/** 저장해 둔 표시. 없거나 망가졌으면 빈 값 */
export function loadUsed(): UsedCodes {
  try {
    return cleanUsed(JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as unknown)
  } catch {
    return {}
  }
}

function save(used: UsedCodes) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(used))
  } catch {
    // 저장소를 쓸 수 없는 브라우저면 이번 화면에서만 기억한다
  }
}

export const isUsed = (used: UsedCodes, game: string, code: string) => used[game]?.includes(code) ?? false

/** a에는 있고 b에는 없는 표시 */
export function usedOnlyIn(a: UsedCodes, b: UsedCodes): UsedCodes {
  const only: UsedCodes = {}
  for (const [game, codes] of Object.entries(a)) {
    const kept = codes.filter((code) => !isUsed(b, game, code))
    if (kept.length > 0) only[game] = kept
  }
  return only
}

/** 코드의 표시를 켜거나 끈 새 값 */
export function withUsed(used: UsedCodes, game: string, code: string, on: boolean): UsedCodes {
  const others = (used[game] ?? []).filter((other) => other !== code)
  const next: UsedCodes = { ...used, [game]: on ? [...others, code].slice(-MAX_PER_GAME) : others }
  if (next[game].length === 0) delete next[game]
  return next
}

// ---- 화면들이 같이 보는 지금 표시 (리딤코드 화면과 오늘 한눈에)

let current: UsedCodes | null = null
const listeners = new Set<() => void>()

const snapshot = (): UsedCodes => (current ??= loadUsed())

function change(next: UsedCodes) {
  current = next
  for (const listener of listeners) listener()
}

// 다른 탭에서 체크하면 이 탭도 따라간다. 보고 있는 화면이 없을 때도 듣는다:
// 안 들으면 리딤코드 화면으로 돌아왔을 때 예전 표시가 보이고, 그 상태로 체크하면 다른 탭의 체크를 덮어쓴다
if (typeof window !== 'undefined') {
  window.addEventListener('storage', (event) => {
    if (event.key === STORAGE_KEY || event.key === null) change(loadUsed())
  })
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

const NONE: UsedCodes = {}

/** 지금 표시. 바뀌면 화면을 다시 그린다 */
export const useUsedCodes = (): UsedCodes => useSyncExternalStore(subscribe, snapshot, () => NONE)

export const currentUsed = (): UsedCodes => snapshot()

/** 표시를 통째로 바꾼다 (로그인한 계정의 표시를 받았을 때) */
export function replaceUsed(used: unknown) {
  const next = cleanUsed(used)
  save(next)
  change(next)
}

/** 저장소가 밖에서 바뀌었을 때 다시 읽는다 (자료 가져오기·지우기) */
export function reloadUsed() {
  change(loadUsed())
}

/** 로그인해 있을 때 표시 하나를 계정에 저장하는 길 (account.ts가 넣고 뺀다). 없으면 이 브라우저에만 둔다 */
let remote: ((game: string, code: string, on: boolean) => Promise<void>) | null = null

export function setRemote(next: typeof remote) {
  remote = next
}

/**
 * 코드의 표시를 켜거나 끈다. 화면은 바로 바뀌고, 로그인해 있으면 계정에도 저장한다.
 * 계정에 저장하지 못하면 표시를 되돌리고 까닭을 던진다 (다른 기기와 어긋난 채 두지 않는다)
 */
export async function toggleUsed(game: string, code: string, on: boolean): Promise<void> {
  const before = isUsed(snapshot(), game, code)
  const next = withUsed(snapshot(), game, code, on)
  save(next)
  change(next)
  if (!remote) return
  try {
    await remote(game, code, on)
  } catch (error) {
    // 그 사이 다시 바꾸지 않았을 때만 되돌린다
    // (로그인이 풀려서 실패했으면 account.ts가 remote를 비웠다: 그때는 이 브라우저의 표시로 남긴다)
    if (remote !== null && isUsed(snapshot(), game, code) === on && before !== on) {
      const reverted = withUsed(snapshot(), game, code, before)
      save(reverted)
      change(reverted)
    }
    throw error
  }
}
