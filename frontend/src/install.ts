import { useSyncExternalStore } from 'react'

/**
 * 홈 화면에 추가 (앱처럼 열기). 브라우저가 "설치할 수 있다"고 알려 주면(크롬·엣지·삼성 인터넷) 그 신호를 잡아 뒀다가
 * 사이트의 버튼으로 설치 창을 띄운다. 아이폰·아이패드는 그런 신호가 없어서 공유 메뉴로 넣는 방법만 알려 준다.
 * 앱 이름·아이콘은 public/manifest.webmanifest에 있다. 오프라인 저장(서비스 워커)은 쓰지 않는다: 늘 최신 화면을 받는다
 */

/** 설치할 수 있을 때 브라우저가 주는 신호 (표준 타입에 아직 없다) */
interface InstallPromptEvent extends Event {
  prompt(): Promise<unknown>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>
}

export type InstallState =
  /** 버튼으로 설치 창을 띄울 수 있다 */
  | 'ready'
  /** 아이폰·아이패드: 공유 메뉴의 "홈 화면에 추가"로 넣는다 */
  | 'ios'
  /** 이미 홈 화면에서 연 화면이다 */
  | 'installed'
  /** 이 화면을 연 뒤에 홈 화면에 넣었다 */
  | 'added'
  /** 브라우저가 알려 주지 않았다 (이미 넣었거나, 브라우저 메뉴로만 넣을 수 있다) */
  | 'unknown'

let pending: InstallPromptEvent | null = null
let added = false
const listeners = new Set<() => void>()
const changed = () => listeners.forEach((listener) => listener())

if (typeof window !== 'undefined') {
  // 화면을 그리기 전에 올 수 있어서 모듈을 읽을 때부터 듣는다
  window.addEventListener('beforeinstallprompt', (event) => {
    // 브라우저가 알아서 띄우는 안내 대신, 방문자가 버튼을 눌렀을 때만 묻는다
    event.preventDefault()
    pending = event as InstallPromptEvent
    changed()
  })
  window.addEventListener('appinstalled', () => {
    pending = null
    added = true
    changed()
  })
}

/** 홈 화면에서 연 화면인지 (주소창 없이 열렸다) */
function standalone(): boolean {
  if (typeof window === 'undefined') return false
  const ios = (navigator as Navigator & { standalone?: boolean }).standalone === true
  return ios || (window.matchMedia?.('(display-mode: standalone)').matches ?? false)
}

/** 아이폰·아이패드 (아이패드는 맥으로 자기를 소개해서 터치 화면인지로 가린다) */
function isIos(): boolean {
  if (typeof navigator === 'undefined') return false
  return /iPad|iPhone|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1)
}

function current(): InstallState {
  if (standalone()) return 'installed'
  if (added) return 'added'
  if (pending) return 'ready'
  return isIos() ? 'ios' : 'unknown'
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

/** 지금 홈 화면에 넣을 수 있는지. 브라우저의 신호가 오면 바뀐다 */
export const useInstall = (): InstallState => useSyncExternalStore(subscribe, current, () => 'unknown' as InstallState)

/** 브라우저의 설치 창을 띄운다 (버튼을 누른 손길 안에서만 불러야 한다). 넣었으면 true */
export async function askInstall(): Promise<boolean> {
  const event = pending
  if (!event) return false
  // 같은 신호는 한 번만 쓸 수 있다. 취소했으면 브라우저가 나중에 새 신호를 준다
  pending = null
  changed()
  try {
    await event.prompt()
    added = (await event.userChoice).outcome === 'accepted'
  } catch {
    added = false
  }
  changed()
  return added
}

// ---- 홈 화면 아이콘을 길게 눌렀을 때 나오는 바로 가기 (/?open=today 등)

export type OpenTarget = 'today' | 'codes' | 'checklist'

/** 주소의 ?open= 값. 모르는 값이면 null */
export function openTarget(search: string = typeof window === 'undefined' ? '' : window.location.search): OpenTarget | null {
  const value = new URLSearchParams(search).get('open')
  return value === 'today' || value === 'codes' || value === 'checklist' ? value : null
}
