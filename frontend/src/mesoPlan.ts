import { CLEARS, clearKey, type Clear, type Period } from './mapleBosses'

/**
 * 메이플스토리 주간 메소 계획: 캐릭터마다 잡는 보스를 고르면 강렬한 힘의 결정을 팔아 버는 메소를 더한다.
 * 계산은 브라우저 안에서만 하고 서버로 보내지 않는다.
 *
 * 규칙 (넥슨 공지·가이드 기준):
 * - 캐릭터 하나는 일주일에 주간 보스를 12마리까지만 잡을 수 있다 (2025-08-21부터)
 * - 결정은 메이플ID(계정) 하나에 일주일 90개까지만 팔 수 있다 (2026-11-19부터 월드가 아니라 계정 기준). 목요일 0시에 초기화
 * - 결정 값은 보스와 난이도, 입장한 파티원 수에 따라 다르다
 * 공식 글에 없어서 정한 것 (화면에도 적는다):
 * - 파티로 잡으면 값을 파티원 수로 나눈다 (소수점 아래는 버린다)
 * - 일일 보스의 결정도 90개에 들어간다고 본다 (값이 큰 것부터 판다)
 * - 월간 보스(검은 마법사)는 12마리·90개와 따로 세고, 한 달에 한 번 버는 것으로 따로 보여 준다
 */

export const WEEKLY_KILLS = 12
export const WEEKLY_SALES = 90
export const MAX_PARTY = 6
export const MAX_CHARACTERS = 40
export const MAX_NAME = 12
export const MAX_MESO = 999_999_999_999
/** 월간 보스를 주 단위로 나눌 때: 한 해 12번을 52주로 나눈다 */
const MONTHS = 12
const WEEKS = 52

/** 보스 하나를 어떻게 잡는지 */
export interface Pick {
  /** 난이도 이름 */
  tier: string
  /** 파티원 수 (나 포함, 1~6) */
  party: number
  /** 일일 보스: 일주일에 며칠 잡는지 (1~7) */
  days: number
}

export interface Character {
  id: string
  name: string
  /** 줄의 이름표(clearKey) → 고른 것 */
  picks: Record<string, Pick>
}

export interface MesoPlan {
  characters: Character[]
  /** 공식 글에 값이 없는 칸에 직접 적은 값: "보스:주기/난이도" → 메소 */
  prices: Record<string, number>
  /** 지금 가진 메소 */
  have: number
  /** 모으려는 메소 */
  goal: number
}

export const priceKey = (clear: Clear, tier: string) => `${clearKey(clear)}/${tier}`

/** 난이도의 값: 공식 값이 있으면 그것, 없으면 직접 적은 값 (없으면 0) */
export function priceOf(clear: Clear, tier: string, prices: Record<string, number>): number {
  const found = clear.tiers.find((candidate) => candidate.name === tier)
  if (!found) return 0
  return found.price ?? prices[priceKey(clear, tier)] ?? 0
}

/** 결정 하나 */
export interface Crystal {
  character: string
  boss: string
  tier: string
  period: Period
  /** 내 몫 (값 ÷ 파티원 수) */
  value: number
  /** 팔 수 있는지. 아니면 왜인지: kills = 그 캐릭터가 주간 보스 12마리를 넘겨 못 잡는다, sales = 계정의 90개를 넘겨 못 판다 */
  left: null | 'kills' | 'sales'
}

export interface CharacterIncome {
  id: string
  name: string
  /** 일주일에 파는 결정의 메소 (주간 + 일일) */
  weekly: number
  /** 월간 보스: 한 달에 한 번 */
  monthly: number
  /** 고른 주간 보스 수 */
  weeklyBosses: number
  /** 12마리를 넘겨 세지 않은 주간 보스 수 */
  overKills: number
  /** 계정의 90개에 밀려 못 파는 결정 수 */
  unsold: number
}

export interface Income {
  characters: CharacterIncome[]
  /** 일주일에 버는 메소 (계정 전체, 월간 보스 빼고) */
  weekly: number
  /** 한 달에 한 번 버는 월간 보스 메소 */
  monthly: number
  /** 일주일에 생기는 결정 수 (주간 + 일일. 12마리를 넘긴 것과 값을 몰라 0인 것은 빼고) */
  crystals: number
  /** 그 가운데 90개에 밀려 못 파는 수 */
  unsold: number
  /** 한 주 평균 (월간 보스를 주 단위로 나눠 넣은 값) */
  average: number
  /** 목표까지 걸리는 주. 이미 모았으면 0, 버는 것이 없으면 null */
  weeks: number | null
  crystalList: Crystal[]
}

export function income(plan: MesoPlan): Income {
  const pool: Crystal[] = []
  const rows: CharacterIncome[] = []
  for (const character of plan.characters) {
    const weekly: Crystal[] = []
    const daily: Crystal[] = []
    let monthly = 0
    for (const clear of CLEARS) {
      const pick = character.picks[clearKey(clear)]
      if (!pick || !clear.tiers.some((tier) => tier.name === pick.tier)) continue
      const value = Math.floor(priceOf(clear, pick.tier, plan.prices) / pick.party)
      const crystal: Crystal = { character: character.id, boss: clear.boss, tier: pick.tier, period: clear.period, value, left: null }
      if (clear.period === 'month') monthly += value
      else if (clear.period === 'week') weekly.push(crystal)
      else for (let day = 0; day < pick.days; day += 1) daily.push({ ...crystal })
    }
    // 주간 보스는 12마리까지: 값이 큰 것부터 잡는다고 본다
    weekly.sort((a, b) => b.value - a.value)
    weekly.slice(WEEKLY_KILLS).forEach((crystal) => (crystal.left = 'kills'))
    pool.push(...weekly, ...daily)
    rows.push({ id: character.id, name: character.name, weekly: 0, monthly, weeklyBosses: weekly.length, overKills: Math.max(0, weekly.length - WEEKLY_KILLS), unsold: 0 })
  }
  // 계정에서 90개까지: 값이 큰 것부터 판다 (값이 같으면 앞 캐릭터부터. sort는 순서를 지킨다).
  // 값을 몰라 0인 결정은 세지 않는다: 팔아도 버는 것이 없는데 90개를 채운 것처럼 보이면 안 된다
  const sellable = pool.filter((crystal) => crystal.left === null && crystal.value > 0).sort((a, b) => b.value - a.value)
  sellable.slice(WEEKLY_SALES).forEach((crystal) => (crystal.left = 'sales'))
  const byId = new Map(rows.map((row) => [row.id, row]))
  let weekly = 0
  for (const crystal of pool) {
    const row = byId.get(crystal.character)
    if (!row) continue
    if (crystal.left === null) {
      row.weekly += crystal.value
      weekly += crystal.value
    } else if (crystal.left === 'sales') row.unsold += 1
  }
  const monthly = rows.reduce((sum, row) => sum + row.monthly, 0)
  const average = weekly + (monthly * MONTHS) / WEEKS
  const need = plan.goal - plan.have
  // 나눗셈을 정수끼리 한다: 소수로 나누면 딱 떨어지는 목표에서 한 주가 더 나올 수 있다
  const perYear = weekly * WEEKS + monthly * MONTHS
  return {
    characters: rows,
    weekly,
    monthly,
    crystals: sellable.length,
    unsold: Math.max(0, sellable.length - WEEKLY_SALES),
    average,
    weeks: need <= 0 ? 0 : perYear > 0 ? Math.ceil((need * WEEKS) / perYear) : null,
    crystalList: pool,
  }
}
