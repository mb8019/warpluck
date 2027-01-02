/**
 * 보스 파티 초대 링크(#게임/party/초대값). 주소의 # 뒤라서 서버 기록에 남지 않는다.
 * 사이트는 주소를 지금 화면의 것으로 바로 바꾸므로, 읽은 값을 이 탭에 적어 둔다: 디스코드로 로그인하고 돌아와도 들어갈 파티를 기억한다
 */
import { useSyncExternalStore } from 'react'

const KEY = 'warpluck.party.invite'
const INVITE = /^[a-z2-9]{20}$/

let invite: string | null = null
try {
  const saved = sessionStorage.getItem(KEY)
  if (saved && INVITE.test(saved)) invite = saved
} catch {
  // 저장소를 못 쓰면 이번 화면에서만 기억한다
}
const listeners = new Set<() => void>()

/** 초대값이면 기억하고 true */
export function rememberInvite(value: string): boolean {
  if (!INVITE.test(value)) return false
  keep(value)
  return true
}

export const forgetInvite = () => keep(null)

function keep(value: string | null) {
  if (invite === value) return
  invite = value
  try {
    if (value) sessionStorage.setItem(KEY, value)
    else sessionStorage.removeItem(KEY)
  } catch {
    // 위와 같다
  }
  for (const listener of listeners) listener()
}

const subscribe = (listener: () => void) => {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

export const useInvite = () => useSyncExternalStore(subscribe, () => invite, () => null)
