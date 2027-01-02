/**
 * 계정에 같이 두는 화면 자료. 일퀘 체크, 버전 재화에서 고른 것, 직접 적는 계획·기록처럼 이 브라우저에 저장하던 값을
 * 디스코드로 로그인해 있으면 계정에도 둬서 다른 기기에서 같이 본다. 값은 화면이 저장소에 쓰는 글 그대로 통째로 오간다
 * (받은 값은 화면마다 읽을 때 다시 거르니 여기서는 모양을 보지 않는다).
 *
 * 규칙: 값마다 계정에 번호(rev)가 있고 고칠 때마다 1씩 는다. 이 브라우저는 마지막으로 맞춘 번호를 적어 둔다.
 * - 계정에 값이 없으면 이 브라우저의 값을 올린다.
 * - 계정에 값이 있고 이 브라우저가 그 뒤로 고친 것이 없으면 계정의 값을 받는다.
 * - 이 브라우저가 고쳤고 계정의 번호가 그대로면 올린다. 그 사이 다른 기기가 고쳤으면 계정의 값을 받는다 (나중에 맞춘 쪽이 진다).
 * 로그인하지 않았거나 서버가 이 기능을 모르면(예전 서버) 아무것도 하지 않고 전처럼 이 브라우저에만 둔다
 */

import { useSyncExternalStore } from 'react'
import { ApiError, fetchAccountSettings, saveAccountSetting } from './api'

const PREFIX = 'warpluck.'
/** 계정에 같이 두는 값의 저장소 이름. 계정에는 앞의 "warpluck."을 뗀 이름으로 둔다 */
export const ACCOUNT_KEYS: readonly string[] = [
  'warpluck.checklist.v1',
  'warpluck.income.v1',
  'warpluck.income.genshin.v1',
  'warpluck.income.zzz.v1',
  'warpluck.income.wuwa.v1',
  'warpluck.income.silverpalace.v1',
  'warpluck.bluearchive.v1',
  'warpluck.bluearchive.plan.v1',
  'warpluck.silverpalace.v1',
  'warpluck.maplestory.starforce.v1',
  'warpluck.maplestory.meso.v1',
  'warpluck.trickcal.plan.v1',
  'warpluck.today.v1',
]
/** 이 브라우저가 값마다 적어 두는 것 (계정과 마지막으로 맞춘 번호 등). 파일로 내보내지 않는다 */
export const META_PREFIX = 'warpluck.account.data.'
/** 서버가 받는 가장 긴 값 */
const MAX_LENGTH = 60_000
/** 고친 뒤 이만큼 기다렸다가 올린다 (체크를 여러 개 누를 때마다 올리지 않게) */
const PUSH_MS = 1500
/** 화면으로 돌아왔을 때 이만큼 지났으면 계정의 값을 다시 본다 */
const RESYNC_MS = 60_000

interface Meta {
  /** 마지막으로 맞춘 계정의 번호 (올린 적이 없으면 0) */
  rev: number
  /** 그 뒤로 이 브라우저에서 고쳤는지 */
  dirty: boolean
  /** 맞춘 계정의 표시 (같은 브라우저에서 다른 사람이 로그인했는지 안다) */
  owner: string
  /** 계정의 번호가 달라도 올린다 (파일에서 가져온 값) */
  force?: boolean
  /** 마지막으로 올려 보낸 값의 지문. 답을 못 받은 채 끊겼을 때, 계정에 있는 값이 내가 올린 것인지 알아본다 */
  sent?: string
}

/** 값의 짧은 지문 (같은 값인지 견주는 데만 쓴다) */
function mark(text: string): string {
  let a = 5381
  let b = 52711
  for (let i = 0; i < text.length; i++) {
    const code = text.charCodeAt(i)
    a = (a * 33) ^ code
    b = (b * 33) ^ code
  }
  return `${text.length}.${(a >>> 0).toString(36)}${(b >>> 0).toString(36)}`
}

/**
 * 아무것도 적지 않은 값인지 (화면을 열기만 해도 저장되던 기본값). 이런 값은 처음 맞출 때 계정에 올리지 않고,
 * 계정에 있는 것이 이런 값이면 이 브라우저의 진짜 자료가 이긴다. 모양을 모르는 값은 적은 것으로 본다
 */
function blank(key: string, body: string): boolean {
  try {
    const value = JSON.parse(body) as Record<string, unknown> | null
    if (!value || typeof value !== 'object') return false
    const stackEmpty = (stack: unknown) => {
      const record = stack as { pickups?: unknown; current?: unknown } | undefined
      return !!record && Array.isArray(record.pickups) && record.pickups.length === 0 && (record.current ?? 0) === 0
    }
    if (key === 'warpluck.checklist.v1') {
      // 감춘 게임이 없고(게임을 감췄으면 visible이 known보다 짧다) 체크·고친 항목이 없다
      const { games, visible, known } = value as { games?: unknown; visible?: unknown; known?: unknown }
      const all = Array.isArray(visible) && Array.isArray(known) ? visible.length >= known.length : false
      return all && !!games && typeof games === 'object' && Object.keys(games).length === 0
    }
    if (key === 'warpluck.bluearchive.v1') return stackEmpty(value.NORMAL) && stackEmpty(value.SPECIAL) && (value.mileage ?? 0) === 0
    if (key === 'warpluck.silverpalace.v1') {
      return ['LIMITED_CHARACTER', 'LIMITED_WEAPON', 'STANDARD_CHARACTER', 'STANDARD_WEAPON'].every((kind) => stackEmpty(value[kind]))
    }
    return false
  } catch {
    return false
  }
}

const nameOf = (key: string) => key.slice(PREFIX.length)

function read(key: string): string | null {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function readMeta(key: string): Meta | null {
  try {
    const raw = JSON.parse(localStorage.getItem(META_PREFIX + nameOf(key)) ?? 'null') as Partial<Meta> | null
    if (!raw || typeof raw !== 'object' || typeof raw.owner !== 'string') return null
    const rev = typeof raw.rev === 'number' && Number.isSafeInteger(raw.rev) && raw.rev >= 0 ? raw.rev : 0
    return { rev, dirty: raw.dirty === true, owner: raw.owner, ...(raw.force === true ? { force: true } : {}), ...(typeof raw.sent === 'string' ? { sent: raw.sent } : {}) }
  } catch {
    return null
  }
}

function writeMeta(key: string, meta: Meta | null) {
  try {
    if (meta) localStorage.setItem(META_PREFIX + nameOf(key), JSON.stringify(meta))
    else localStorage.removeItem(META_PREFIX + nameOf(key))
  } catch {
    // 저장소를 못 쓰면 다음에 맞출 때 처음 맞추는 것처럼 한다
  }
}

// ---- 계정에서 받은 값으로 바뀌었음을 화면에 알린다 (그 값을 쓰는 화면을 새로 놓는다)

const versions = new Map<string, number>()
const listeners = new Set<() => void>()

function bump(key: string) {
  versions.set(key, (versions.get(key) ?? 0) + 1)
  for (const listener of listeners) listener()
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

/** 이 이름들로 시작하는 값이 계정에서 받은 것으로 바뀔 때마다 느는 수. 화면의 key로 쓰면 바뀐 값으로 새로 놓인다 */
export function useStoredVersion(prefixes: readonly string[]): number {
  return useSyncExternalStore(
    subscribe,
    () => {
      let sum = 0
      for (const [key, version] of versions) if (prefixes.some((prefix) => key.startsWith(prefix))) sum += version
      return sum
    },
    () => 0,
  )
}

// ---- 계정과 맞추기

/** 지금 이어져 있는 계정의 표시 (로그인하지 않았거나 아직 맞추지 않았으면 null) */
let owner: string | null = null
/** 로그인이 풀린 것을 알았을 때 부른다 (account.ts가 넣는다) */
let onLost: () => void = () => undefined
let lastSync = 0
/** 한 번에 하나씩 한다 (맞추는 중에 올리거나, 두 번 올리지 않게) */
let queue: Promise<void> = Promise.resolve()
const timers = new Map<string, number>()

const enqueue = (work: () => Promise<void>): Promise<void> => (queue = queue.then(work, work).catch(() => undefined))

function stop() {
  owner = null
  for (const timer of timers.values()) window.clearTimeout(timer)
  timers.clear()
}

/** 서버가 답한 까닭에 따라: 로그인이 풀렸으면 알리고, 이 기능을 모르는 서버면 그만둔다. 그 밖(끊김·거절)은 고친 표시를 둔 채 다음에 다시 한다 */
function failed(error: unknown) {
  if (!(error instanceof ApiError)) return
  if (error.status === 401) {
    stop()
    onLost()
  } else if (error.status === 404) stop()
}

/** 계정의 값을 이 브라우저에 넣는다 */
function take(key: string, rev: number, body: string, account: string) {
  if (read(key) !== body) {
    try {
      localStorage.setItem(key, body)
    } catch {
      return
    }
    bump(key)
  }
  writeMeta(key, { rev, dirty: false, owner: account })
}

/** 이 브라우저의 값을 계정에 올린다. 다른 기기가 먼저 고쳤으면 그 값을 받는다 */
async function push(key: string, expected: number, account: string) {
  const body = read(key)
  // 서버가 받지 않을 값(너무 긴 것)은 보내지 않는다: 이 브라우저에만 둔다
  if (body === null || body.length > MAX_LENGTH) return
  // 보내기 전에 무엇을 보내는지 적어 둔다: 답을 못 받고 끊겨도(저장은 됐을 수 있다) 다음에 내 것인 줄 안다
  const before = readMeta(key)
  if (before) writeMeta(key, { ...before, sent: mark(body) })
  let result = await saveAccountSetting(nameOf(key), expected, body)
  if (owner !== account) return
  if (!result.saved && typeof result.body === 'string' && result.body !== body && before?.sent === mark(result.body) && before.owner === account) {
    // 계정에 있는 것은 전에 내가 올리고 답을 못 받은 값이다: 다른 기기가 고친 것이 아니니 그 번호로 다시 올린다
    result = await saveAccountSetting(nameOf(key), result.rev, body)
    if (owner !== account) return
  }
  if (!result.saved) {
    if (typeof result.body !== 'string') return
    if (result.body === body) {
      // 같은 값이 이미 계정에 있다 (내가 올린 것): 번호만 맞춘다
      const changed = read(key) !== body
      writeMeta(key, { rev: result.rev, dirty: changed, owner: account })
      if (changed) schedule(key)
    } else take(key, result.rev, result.body, account)
    return
  }
  // 올리는 동안 또 고쳤으면 고친 표시를 남기고 다시 올린다
  const changed = read(key) !== body
  writeMeta(key, { rev: result.rev, dirty: changed, owner: account })
  if (changed) schedule(key)
}

function schedule(key: string) {
  window.clearTimeout(timers.get(key))
  timers.set(
    key,
    window.setTimeout(() => flush(key), PUSH_MS),
  )
}

function flush(key: string) {
  window.clearTimeout(timers.get(key))
  timers.delete(key)
  void enqueue(async () => {
    const account = owner
    const meta = readMeta(key)
    if (!account || !meta?.dirty) return
    // 파일에서 가져온 값이거나 다른 계정과 맞춰 둔 값: 번호를 모르니 계정의 것을 먼저 보고 정한다
    if (meta.force || meta.owner !== account) {
      void syncAccountData(onLost)
      return
    }
    try {
      await push(key, meta.rev, account)
    } catch (error) {
      failed(error)
    }
  })
}

/**
 * 계정의 값을 받아 이 브라우저와 맞춘다 (로그인한 뒤, 사이트를 열 때, 화면으로 돌아왔을 때).
 * 서버가 이 기능을 모르거나 닿지 않으면 조용히 그만둔다: 이 브라우저의 값은 그대로다
 */
export function syncAccountData(lost: () => void): Promise<void> {
  onLost = lost
  return enqueue(async () => {
    try {
      const remote = await fetchAccountSettings()
      const account = remote.owner
      owner = account
      lastSync = Date.now()
      for (const key of ACCOUNT_KEYS) {
        if (owner !== account) return
        // 값 하나가 거절돼도(망가진 값 등) 나머지는 맞춘다
        try {
          const local = read(key)
          const meta = readMeta(key)
          const theirs = remote.settings[nameOf(key)]
          const mine = meta?.owner === account
          if (theirs) {
            const same = mine && meta.rev === theirs.rev
            // 답을 못 받은 채 끊겼던 내 저장: 계정의 값이 내가 올린 것이면 다른 기기가 고친 것이 아니다
            const own = mine && meta.sent !== undefined && meta.sent === mark(theirs.body)
            // 처음 맞추는 브라우저: 계정의 것이 아무것도 안 적은 기본값이고 여기에는 적은 것이 있으면 여기 것을 올린다
            const first = !meta && local !== null && blank(key, theirs.body) && !blank(key, local)
            if (local !== null && ((meta?.dirty && (same || own || meta.force)) || first)) await push(key, theirs.rev, account)
            else if (!same || meta.dirty) take(key, theirs.rev, theirs.body, account)
          } else if (local !== null && (meta ? mine || meta.dirty : !blank(key, local))) {
            // 다른 계정과 맞춰 둔 채 고치지 않은 값(앞사람의 것)과, 한 번도 맞춘 적 없는 빈 기본값은 올리지 않는다. 여기서 고치면 그때 올린다
            await push(key, 0, account)
          }
        } catch (error) {
          failed(error)
          if (error instanceof ApiError && (error.status === 401 || error.status === 404)) return
        }
      }
    } catch (error) {
      failed(error)
    }
  })
}

/** 로그아웃했거나 로그인이 풀렸다: 더는 올리지 않는다. 이 브라우저의 값과 고친 표시는 남는다 (다시 로그인하면 이어서 맞춘다) */
export function unlinkAccountData() {
  stop()
}

/** 이 브라우저에서 계정을 지웠다: 남은 값은 이 브라우저만의 것이다 (다시 로그인하면 새 계정에 올린다) */
export function forgetAccountData() {
  stop()
  for (const key of ACCOUNT_KEYS) writeMeta(key, null)
}

/** 파일에서 가져왔거나 이 브라우저의 자료를 지운 뒤: 지금 있는 값은 계정의 번호와 상관없이 올린다 (가져온 것이 이긴다) */
export function accountDataImported() {
  for (const key of ACCOUNT_KEYS) {
    if (read(key) === null) continue
    const meta = readMeta(key)
    writeMeta(key, { rev: meta?.rev ?? 0, owner: meta?.owner ?? '', dirty: true, force: true })
  }
}

/**
 * 화면이 값을 저장할 때 localStorage.setItem 대신 부른다. 값이 바뀌었고 계정에 이어져 있으면 잠깐 뒤에 계정에도 올린다.
 * untouched는 아무것도 고치지 않았을 때의 값이다 (저장된 것이 없고 값이 이것이면 쓰지 않는다).
 * 저장소를 못 쓰면 던진다 (부르는 쪽이 전처럼 잡는다)
 */
export function writeStored(key: string, value: string, untouched?: string) {
  const before = localStorage.getItem(key)
  // 화면을 열기만 해서 생긴 기본값은 저장하지 않는다: 계정에 올라가면 다른 기기에 있는 진짜 자료를 빈 값이 바꿔 버린다
  if (before === null && value === untouched) return
  localStorage.setItem(key, value)
  if (before === value || !ACCOUNT_KEYS.includes(key)) return
  const meta = readMeta(key)
  // 계정과 맞춘 적이 있는 값은 로그아웃한 동안 고친 것도 적어 둔다 (다시 로그인하면 올린다)
  if (meta) writeMeta(key, { ...meta, dirty: true })
  else if (owner) writeMeta(key, { rev: 0, dirty: true, owner })
  if (owner) schedule(key)
}

if (typeof window !== 'undefined') {
  // 다른 탭이 값을 바꿨다(거기서 고쳤거나 계정에서 받았다): 이 탭의 화면도 그 값으로 새로 놓는다.
  // 안 그러면 이 탭이 옛 값을 통째로 다시 저장해 다른 기기의 것까지 지운다
  window.addEventListener('storage', (event) => {
    if (event.key && event.newValue !== null && ACCOUNT_KEYS.includes(event.key)) bump(event.key)
  })
}

if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (!owner) return
    if (document.visibilityState === 'hidden') {
      // 화면을 떠날 때: 기다리던 것을 바로 올린다
      for (const key of [...timers.keys()]) flush(key)
    } else if (Date.now() - lastSync > RESYNC_MS) {
      // 돌아왔을 때: 다른 기기에서 고친 것을 받는다
      void syncAccountData(onLost)
    }
  })
}
