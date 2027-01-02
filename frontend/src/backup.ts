/**
 * 이 브라우저에만 있는 자료(블루 아카이브 모집 기록, 일퀘 체크, 화면 설정 등)를 파일로 내보내고 가져온다.
 * 서버로 보내지 않는다: 파일은 브라우저가 직접 만들고, 가져올 때도 브라우저 안에서만 읽는다.
 * 가져온 값은 화면마다 읽을 때 다시 걸러서(망가진 값은 버린다) 쓰므로, 여기서는 이름·크기·모양만 확인한다
 */

import { KST, kstDate } from './time'

/** 이 브라우저에 남기는 값은 모두 이 이름으로 시작한다 (고른 게임, 테마, 블루 아카이브 모집 기록, 길티기어 검색어 등) */
export const LOCAL_PREFIX = 'warpluck.'

/** 계정에 같이 두는 값마다 적어 두는, 계정과 마지막으로 맞춘 번호 (accountData.ts) */
const SYNC_PREFIX = 'warpluck.account.data.'

const APP = 'warpluck'
const VERSION = 1
/** 가져올 수 있는 이름: warpluck.으로 시작하고 글자·숫자·점·밑줄·붙임표만 */
const KEY = /^warpluck\.[A-Za-z0-9._-]{1,60}$/
/** 파일 크기 한도. 실제 자료는 몇 KB다 */
export const MAX_BACKUP_BYTES = 1024 * 1024
const MAX_KEYS = 50

export interface BackupFile {
  app: typeof APP
  version: typeof VERSION
  /** 내보낸 때 (ISO) */
  exportedAt: string
  /** 저장소 이름 → 저장된 글 그대로 */
  data: Record<string, string>
}

/** 화면에 보여 줄 이름 (무엇이 들어 있는지) */
const LABELS: [prefix: string, label: string][] = [
  ['warpluck.bluearchive.plan', '블루 아카이브 청휘석 계획'],
  ['warpluck.maplestory.starforce', '메이플스토리 스타포스 계산'],
  ['warpluck.maplestory.meso', '메이플스토리 메소 계획'],
  ['warpluck.bluearchive', '블루 아카이브 모집 기록'],
  ['warpluck.silverpalace', '실버 팰리스 개막 기록'],
  ['warpluck.trickcal', '트릭컬 리바이브 뽑기 계획'],
  ['warpluck.income', '버전 재화에서 고른 것'],
  ['warpluck.checklist', '일퀘 체크'],
  ['warpluck.codes', '리딤코드 사용완료 표시'],
  ['warpluck.compare', '운 비교에서 고른 계정'],
  ['warpluck.seen', '새 소식 본 기록'],
]
const SETTINGS = '화면 설정'

/** 이 브라우저에 남아 있는 워프럭 자료 */
function readLocal(): Record<string, string> {
  const data: Record<string, string> = {}
  for (const key of Object.keys(localStorage)) {
    // 계정과 맞춘 번호(이 브라우저만의 것)는 내보내지 않는다: 다른 브라우저에 넣으면 틀린 번호가 된다
    const value = key.startsWith(LOCAL_PREFIX) && !key.startsWith(SYNC_PREFIX) ? localStorage.getItem(key) : null
    if (value !== null) data[key] = value
  }
  return data
}

/** 내보낼 파일 내용. 저장소를 쓸 수 없는 브라우저면 null */
export function makeBackup(now: Date = new Date()): BackupFile | null {
  try {
    return { app: APP, version: VERSION, exportedAt: now.toISOString(), data: readLocal() }
  } catch {
    return null
  }
}

/** "warpluck-backup-2026-11-27.json" (한국 시간 날짜) */
export const backupFileName = (now: Date = new Date()) => `warpluck-backup-${kstDate(now.getTime())}.json`

/** 파일에 무엇이 들어 있는지 ("블루 아카이브 모집 기록", "일퀘 체크", "화면 설정") */
export function describeBackup(data: Record<string, string>): string[] {
  const found = new Set<string>()
  for (const key of Object.keys(data)) {
    found.add(LABELS.find(([prefix]) => key.startsWith(prefix))?.[1] ?? SETTINGS)
  }
  // 정해 둔 순서대로, 화면 설정은 맨 뒤
  return [...LABELS.map(([, label]) => label), SETTINGS].filter((label) => found.has(label))
}

export type ReadBackup = { ok: true; backup: BackupFile } | { ok: false; message: string }

/** 고른 파일의 글을 읽는다. 워프럭 백업이 아니거나 모양이 이상하면 이유를 알려 준다 */
export function readBackup(text: string): ReadBackup {
  const wrong = (message: string): ReadBackup => ({ ok: false, message })
  if (text.length > MAX_BACKUP_BYTES) return wrong('파일이 너무 커요. 워프럭에서 내보낸 파일인지 확인해 주세요.')
  let raw: unknown
  try {
    raw = JSON.parse(text)
  } catch {
    return wrong('파일을 읽지 못했어요. 워프럭에서 내보낸 파일(.json)인지 확인해 주세요.')
  }
  const file = (raw ?? {}) as { app?: unknown; version?: unknown; exportedAt?: unknown; data?: unknown }
  if (file.app !== APP || !file.data || typeof file.data !== 'object' || Array.isArray(file.data)) {
    return wrong('워프럭에서 내보낸 파일이 아니에요.')
  }
  if (file.version !== VERSION) return wrong('이 사이트보다 새 버전에서 내보낸 파일이라 가져올 수 없어요. 새로 고친 뒤 다시 해 보세요.')
  const data: Record<string, string> = {}
  for (const [key, value] of Object.entries(file.data as Record<string, unknown>).slice(0, MAX_KEYS)) {
    // 이름이 다르거나 글이 아닌 값은 건너뛴다 (다른 사이트의 값을 덮어쓰지 않는다)
    if (KEY.test(key) && !key.startsWith(SYNC_PREFIX) && typeof value === 'string') data[key] = value
  }
  if (Object.keys(data).length === 0) return wrong('파일에 가져올 자료가 없어요.')
  const exportedAt = typeof file.exportedAt === 'string' && !Number.isNaN(Date.parse(file.exportedAt)) ? file.exportedAt : new Date(0).toISOString()
  return { ok: true, backup: { app: APP, version: VERSION, exportedAt, data } }
}

/** 이 브라우저의 워프럭 자료를 파일 내용으로 바꾼다 (파일에 없는 자료는 지운다). 저장하지 못하면 false */
export function applyBackup(backup: BackupFile): boolean {
  let before: Record<string, string>
  try {
    before = readLocal()
  } catch {
    return false
  }
  try {
    clearLocal()
    for (const [key, value] of Object.entries(backup.data)) localStorage.setItem(key, value)
    return true
  } catch {
    // 쓰다가 막히면(용량 등) 원래대로 돌려놓는다
    try {
      clearLocal()
      for (const [key, value] of Object.entries(before)) localStorage.setItem(key, value)
    } catch {
      // 돌려놓지도 못하면 할 수 있는 것이 없다
    }
    return false
  }
}

/** 이 브라우저에 남은 워프럭 자료를 모두 지운다 */
export function clearLocal() {
  for (const key of Object.keys(localStorage)) {
    if (key.startsWith(LOCAL_PREFIX)) localStorage.removeItem(key)
  }
}

/** "11월 27일 오후 3:10" (한국 시간) */
export const backupDateLabel = (iso: string) =>
  new Date(iso).toLocaleString('ko-KR', { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone: KST })
