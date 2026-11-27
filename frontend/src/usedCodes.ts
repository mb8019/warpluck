/**
 * 쓴 리딤코드·쿠폰 표시. 코드가 여러 개 떠 있어도 어떤 것을 이미 썼는지 알 수 있게, 코드마다 "사용완료"를 체크해 둔다.
 * 이 브라우저에만 저장한다 (계정을 모르니 서버에 둘 수 없다). 게임마다 따로 적는다
 */

const STORAGE_KEY = 'warpluck.codes.used.v1'
/** 게임마다 기억하는 코드 수 (오래된 것부터 버린다). 코드는 목록에서 빠져도 한동안 기억한다: 목록을 잠깐 못 받았다가 다시 받을 수 있다 */
const MAX_PER_GAME = 200
/** 코드로 볼 수 있는 글: 빈칸 없는 1~60자 (명조 코드는 소문자가 섞이기도 한다) */
const CODE = /^\S{1,60}$/

/** 게임 → 쓴 코드 (체크한 순서) */
export type UsedCodes = Record<string, string[]>

/** 저장해 둔 표시. 없거나 망가졌으면 빈 값 */
export function loadUsed(): UsedCodes {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as unknown
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {}
    const used: UsedCodes = {}
    for (const [game, codes] of Object.entries(raw as Record<string, unknown>)) {
      if (!/^[a-z]{2,20}$/.test(game) || !Array.isArray(codes)) continue
      const clean = codes.filter((code): code is string => typeof code === 'string' && CODE.test(code))
      if (clean.length > 0) used[game] = [...new Set(clean)].slice(-MAX_PER_GAME)
    }
    return used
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

/** 코드의 표시를 켜거나 끄고 저장한다. 바뀐 표시를 돌려준다 */
export function setUsed(used: UsedCodes, game: string, code: string, on: boolean): UsedCodes {
  const others = (used[game] ?? []).filter((other) => other !== code)
  const next: UsedCodes = { ...used, [game]: on ? [...others, code].slice(-MAX_PER_GAME) : others }
  if (next[game].length === 0) delete next[game]
  save(next)
  return next
}
