import { writeStored } from './accountData'
import { CLEARS, clearKey } from './mapleBosses'
import { MAX_CHARACTERS, MAX_MESO, MAX_NAME, MAX_PARTY, type Character, type MesoPlan, type Pick } from './mesoPlan'

/** 주간 메소 계획의 저장: 이 브라우저에만 남긴다 */
export const MESO_KEY = 'warpluck.maplestory.meso.v1'

export const EMPTY_PLAN: MesoPlan = { characters: [], prices: {}, have: 0, goal: 0 }

let serial = 0
/** 캐릭터의 이름표 (화면 안에서만 쓴다. 겹치지 않으면 된다) */
export const newId = () => `c${Date.now().toString(36)}${(serial += 1).toString(36)}`

/** 이름: 눈에 안 보이는 글자를 빼고 앞뒤 빈칸을 지운 뒤 글자 수로 자른다 (이모지가 반으로 잘리지 않게 코드 포인트로 센다) */
export const tidyName = (name: string) =>
  Array.from(name.replace(/[\u0000-\u001f\u007f-\u009f\u200b-\u200f\u202a-\u202e\u2066-\u2069\ufeff]/g, ''))
    .slice(0, MAX_NAME)
    .join('')

const whole = (value: unknown, low: number, high: number, fallback: number) =>
  typeof value === 'number' && Number.isFinite(value) ? Math.min(high, Math.max(low, Math.round(value))) : fallback

/** 저장값(또는 가져온 값)을 규칙 안의 모양으로 맞춘다. 모르는 보스·난이도, 틀린 숫자는 버린다 */
export function tidyPlan(input: unknown): MesoPlan {
  if (typeof input !== 'object' || input === null || Array.isArray(input)) return EMPTY_PLAN
  const raw = input as Record<string, unknown>
  const characters: Character[] = []
  const seen = new Set<string>()
  for (const item of Array.isArray(raw.characters) ? raw.characters.slice(0, MAX_CHARACTERS) : []) {
    if (typeof item !== 'object' || item === null || Array.isArray(item)) continue
    const value = item as Record<string, unknown>
    const picks: Record<string, Pick> = {}
    const rawPicks = typeof value.picks === 'object' && value.picks !== null && !Array.isArray(value.picks) ? (value.picks as Record<string, unknown>) : {}
    for (const clear of CLEARS) {
      const pick = rawPicks[clearKey(clear)]
      if (typeof pick !== 'object' || pick === null) continue
      const chosen = pick as Record<string, unknown>
      if (!clear.tiers.some((tier) => tier.name === chosen.tier)) continue
      picks[clearKey(clear)] = { tier: chosen.tier as string, party: whole(chosen.party, 1, MAX_PARTY, 1), days: whole(chosen.days, 1, 7, 7) }
    }
    let id = typeof value.id === 'string' && /^[a-z0-9]{1,24}$/.test(value.id) ? value.id : newId()
    if (seen.has(id)) id = newId()
    seen.add(id)
    characters.push({ id, name: typeof value.name === 'string' ? tidyName(value.name).trim() : '', picks })
  }
  const prices: Record<string, number> = {}
  const rawPrices = typeof raw.prices === 'object' && raw.prices !== null && !Array.isArray(raw.prices) ? (raw.prices as Record<string, unknown>) : {}
  for (const clear of CLEARS) {
    for (const tier of clear.tiers) {
      // 공식 값이 있는 칸은 직접 적은 값을 받지 않는다
      if (tier.price !== null) continue
      const key = `${clearKey(clear)}/${tier.name}`
      const price = whole(rawPrices[key], 0, MAX_MESO, 0)
      if (price > 0) prices[key] = price
    }
  }
  return { characters, prices, have: whole(raw.have, 0, MAX_MESO, 0), goal: whole(raw.goal, 0, MAX_MESO, 0) }
}

export function loadMesoPlan(): MesoPlan {
  try {
    const raw = localStorage.getItem(MESO_KEY)
    return raw ? tidyPlan(JSON.parse(raw)) : EMPTY_PLAN
  } catch {
    // 저장소를 못 쓰거나 값이 망가졌으면 빈 계획
    return EMPTY_PLAN
  }
}

export function saveMesoPlan(plan: MesoPlan) {
  try {
    // 모양이 바뀌면 이름표(v1)를 바꾼다
    writeStored(MESO_KEY, JSON.stringify(plan))
  } catch {
    // 저장소를 못 쓰는 환경이면 저장하지 않는다
  }
}
