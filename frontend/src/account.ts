/**
 * 디스코드로 로그인한 계정. 로그인하면 리딤코드·쿠폰 사용완료 표시와 UID로 저장한 계정, 일퀘 체크 같은 화면 자료(accountData.ts)를
 * 서버의 내 계정에 두어 다른 기기에서도 같이 본다. 로그인 쿠키는 스크립트가 읽지 못해서(HttpOnly), 로그인했는지는 서버에 물어야 안다.
 * 서버에 로그인 설정이 없으면(enabled가 false) 로고 옆 로그인 단추는 준비 중이라는 내 계정 화면으로 가고, 다른 로그인 링크는 보이지 않고, 사이트는 전처럼 돈다
 */

import { useSyncExternalStore } from 'react'
import { accountDataImported, forgetAccountData, syncAccountData, unlinkAccountData } from './accountData'
import { ApiError, deleteAccount, fetchAccount, fetchMe, logout, mergeAccountUsed, removeAccountPlayer, setAccountUsed } from './api'
import type { AccountPlayer } from './types'
import { cleanUsed, currentUsed, reloadUsed, replaceUsed, setRemote, usedOnlyIn, withUsed } from './usedCodes'
import type { UsedCodes } from './usedCodes'

export interface Auth {
  /** 서버에 물어봤는지 (묻기 전에는 로그인하지 않은 것으로 그린다) */
  ready: boolean
  /** 로그인 기능이 켜져 있는지 */
  enabled: boolean
  user: { name: string } | null
  /** 계정의 표시를 받아 이 브라우저와 맞췄는지: 맞춘 뒤의 체크는 계정에 바로 저장된다 (아직이면 이 브라우저에 두었다가 맞출 때 더한다) */
  linked: boolean
  /** 내 계정에 넣어 둔 UID */
  players: AccountPlayer[]
  /** 계정의 자료를 받지 못한 까닭 (받았으면 null) */
  error: string | null
}

/** 지난번에 로그인 기능이 켜져 있었는지: 묻는 동안 로그인 링크 자리가 생겼다 없어지지 않게 한다 */
const ENABLED_KEY = 'warpluck.account.enabled'
/** 이 브라우저가 계정에 이어져 있는지. 다른 탭이 로그인하거나 로그아웃한 것을 이 값이 바뀌는 것으로 안다 */
const SYNCED_KEY = 'warpluck.account.synced'
/**
 * 마지막으로 계정과 맞췄을 때 계정에 있던 표시. 다음에 맞출 때는 이 브라우저의 표시 가운데 여기에 없는 것만 계정에 더한다:
 * 로그인하기 전이나 계정에 닿지 못한 동안 체크한 것은 더해지고, 계정에서 받아 온 것은 다시 올리지 않는다
 * (다른 기기에서 푼 체크가 되살아나거나, 같은 브라우저에서 다른 사람이 로그인했을 때 앞사람의 체크가 섞이지 않게).
 * 로그아웃해도 남긴다
 */
const BASE_KEY = 'warpluck.account.base.v1'

function loadBase(): UsedCodes {
  try {
    return cleanUsed(JSON.parse(localStorage.getItem(BASE_KEY) ?? 'null') as unknown)
  } catch {
    return {}
  }
}

function saveBase(base: UsedCodes | null) {
  try {
    if (base) localStorage.setItem(BASE_KEY, JSON.stringify(base))
    else localStorage.removeItem(BASE_KEY)
  } catch {
    // 저장소를 못 쓰면 다음에 맞출 때 이 브라우저의 표시를 모두 더한다 (계정에 이미 있는 것은 그대로다)
  }
}

function stored(key: string): boolean {
  try {
    return localStorage.getItem(key) === '1'
  } catch {
    return false
  }
}

function store(key: string, on: boolean) {
  try {
    if (on) localStorage.setItem(key, '1')
    else localStorage.removeItem(key)
  } catch {
    // 저장소를 못 쓰면 이번 화면에서만
  }
}

let auth: Auth = { ready: false, enabled: stored(ENABLED_KEY), user: null, linked: false, players: [], error: null }
const listeners = new Set<() => void>()

function set(change: Partial<Auth>) {
  auth = { ...auth, ...change }
  for (const listener of listeners) listener()
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

const OFF: Auth = { ready: false, enabled: false, user: null, linked: false, players: [], error: null }

export const useAuth = (): Auth => useSyncExternalStore(subscribe, () => auth, () => OFF)

/** 디스코드 로그인을 시작하는 주소. 끝나면 지금 보던 화면(주소의 # 뒤)으로 돌아온다 */
export function loginHref(hash: string = typeof window === 'undefined' ? '' : window.location.hash): string {
  const page = hash.replace(/^#/, '')
  return /^[a-z0-9/_-]{1,40}$/.test(page) ? `/api/auth/discord/login?page=${encodeURIComponent(page)}` : '/api/auth/discord/login'
}

export type LoginResult = 'ok' | 'cancelled' | 'expired' | 'failed' | 'busy' | 'off'

/** 디스코드에서 로그인하고 돌아왔을 때 서버가 주소에 붙인 결과(?login=). 없거나 모르는 값이면 null */
export function loginResult(search: string = typeof window === 'undefined' ? '' : window.location.search): LoginResult | null {
  const value = new URLSearchParams(search).get('login')
  return value === 'ok' || value === 'cancelled' || value === 'expired' || value === 'failed' || value === 'busy' || value === 'off' ? value : null
}

/** 로그인이 풀렸다 (쿠키가 지워졌거나 기한이 지났다, 다른 기기에서 계정을 지웠다) */
function signedOut() {
  unlinkAccountData()
  setRemote(null)
  store(SYNCED_KEY, false)
  set({ user: null, linked: false, players: [], error: null })
}

const lost = (error: unknown) => error instanceof ApiError && error.status === 401

/** 표시 하나를 계정에 저장한다. 로그인이 풀렸으면 이 브라우저에만 남기고 그렇게 알린다 */
async function saveUsed(game: string, code: string, on: boolean) {
  try {
    await setAccountUsed(game, code, on)
    // 계정에 들어간 것은 다음에 맞출 때 다시 올리지 않는다
    saveBase(withUsed(loadBase(), game, code, on))
  } catch (error) {
    if (lost(error)) {
      signedOut()
      throw new Error('로그인이 풀려서 이 브라우저에만 저장했어요. 다시 로그인하면 계정에 합쳐져요.')
    }
    throw error
  }
}

const some = (used: UsedCodes) => Object.keys(used).length > 0

let syncing: Promise<void> | null = null

/**
 * 계정의 자료를 받아 이 브라우저를 맞춘다. 이 브라우저에만 있는 사용완료 표시(로그인하기 전이나 계정에 닿지 못한 동안 체크한 것)를
 * 계정에 먼저 더하고, 그 뒤로는 계정의 표시가 기준이다: 다른 기기에서 푼 체크가 여기서도 풀린다
 */
export function syncAccount(): Promise<void> {
  return (syncing ??= (async () => {
    try {
      let seen = currentUsed()
      const mine = usedOnlyIn(seen, loadBase())
      if (some(mine)) await mergeAccountUsed(mine)
      const account = await fetchAccount()
      let codes: unknown = account.codes
      // 받는 동안 한 체크도 잃지 않게 더한다 (아직 계정에 바로 저장되지 않는 때다)
      for (let round = 0; round < 3 && !auth.linked; round++) {
        const late = usedOnlyIn(currentUsed(), seen)
        if (!some(late)) break
        seen = currentUsed()
        codes = (await mergeAccountUsed(late)).codes
      }
      store(SYNCED_KEY, true)
      setRemote(saveUsed)
      replaceUsed(codes)
      saveBase(currentUsed())
      set({ user: { name: account.name }, linked: true, players: account.players, error: null })
      // 일퀘 체크 같은 화면 자료도 맞춘다 (못 맞춰도 위의 것은 그대로다)
      void syncAccountData(signedOut)
    } catch (error) {
      if (lost(error)) signedOut()
      // 못 받았으면 이 브라우저의 표시를 그대로 두고(계정에 저장하지 않는다) 까닭을 내 계정 화면에 보인다
      else set({ error: (error as Error).message })
    } finally {
      syncing = null
    }
  })())
}

let started = false

/** 사이트를 열 때 한 번: 로그인했는지 묻고, 했으면 계정의 자료를 받는다 */
export function startAuth() {
  if (started) return
  started = true
  fetchMe()
    .then((me) => {
      store(ENABLED_KEY, me.enabled)
      if (!me.user) store(SYNCED_KEY, false)
      set({ ready: true, enabled: me.enabled, user: me.enabled ? me.user : null })
      if (me.enabled && me.user) void syncAccount()
    })
    .catch((error) => {
      // 서버가 이 주소를 모르면(로그인 기능이 없는 예전 서버) 꺼진 것으로 본다: 로그인을 시작할 주소가 없다
      if (error instanceof ApiError && error.status === 404) {
        store(ENABLED_KEY, false)
        set({ ready: true, enabled: false, user: null })
      }
      // 닿지 않거나 답이 이상하면 로그인 없이 그대로 쓴다. 다음에 열 때 다시 묻는다
      else set({ ready: true, user: null })
    })
}

/** 이 브라우저만 로그아웃한다. 이 브라우저의 사용완료 체크는 그대로 남는다 */
export async function signOut(): Promise<void> {
  await logout()
  signedOut()
}

/** 계정을 지운다 (서버의 사용완료 표시·넣어 둔 UID 목록·모든 기기의 로그인) */
export async function removeAccount(): Promise<void> {
  try {
    await deleteAccount()
  } catch (error) {
    if (!lost(error)) throw error
  }
  // 계정이 없어졌으니 이 브라우저에 남은 표시는 이 브라우저만의 것이다 (다시 로그인하면 새 계정에 더한다)
  saveBase(null)
  signedOut()
  forgetAccountData()
}

/** 넣어 둔 UID를 계정에서 뺀다 */
export async function dropPlayer(game: string, uid: string): Promise<void> {
  try {
    set({ players: (await removeAccountPlayer(game, uid)).players })
  } catch (error) {
    if (lost(error)) signedOut()
    throw error
  }
}

/** UID를 저장하거나 계정에 넣고 뺀 뒤, 넣어 둔 UID 목록을 다시 받는다 */
export function refreshAccount() {
  if (auth.user) void syncAccount()
}

/** 로그인해 있는데 계정과 아직 맞추지 못했으면 (계정의 자료를 못 받았다) 다시 해 본다. 그동안의 체크가 이때 계정에 더해진다 */
export function relink() {
  if (auth.user && !auth.linked) void syncAccount()
}

/** 이 브라우저의 자료를 가져오거나 지운 뒤: 표시를 다시 읽고, 로그인해 있으면 계정과 다시 맞춘다 (가져온 표시는 계정에 더한다) */
export function localDataChanged() {
  store(SYNCED_KEY, false)
  saveBase(null)
  reloadUsed()
  accountDataImported()
  if (auth.user) void syncAccount()
}

// ---- 내 계정 화면에서 UID의 "보기"를 눌렀을 때: 그 게임의 운 분석 화면이 열리면서 이 UID를 바로 불러온다

let pendingUid: { game: string; uid: string } | null = null

export function viewLater(game: string, uid: string) {
  pendingUid = { game, uid }
}

/** 이 게임에서 불러오기로 해 둔 UID가 있으면 한 번만 꺼낸다 */
export function takePendingUid(game: string): string | null {
  if (pendingUid?.game !== game) return null
  const { uid } = pendingUid
  pendingUid = null
  return uid
}

// 다른 탭에서 로그인하거나 로그아웃하면 이 탭도 다시 묻는다 (로그아웃한 탭에서 한 체크가 계정에 안 가는 일이 없게)
if (typeof window !== 'undefined') {
  window.addEventListener('storage', (event) => {
    if (event.key !== SYNCED_KEY || !started) return
    fetchMe()
      .then((me) => {
        if (me.enabled && me.user) {
          set({ enabled: true, user: me.user })
          void syncAccount()
        } else if (auth.user) {
          unlinkAccountData()
          setRemote(null)
          set({ user: null, linked: false, players: [], error: null })
        }
      })
      .catch(() => undefined)
  })
}
