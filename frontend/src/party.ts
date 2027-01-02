/** 보스 파티의 자료와 서버에 묻는 것. 바꾸는 요청도 모두 지금 내 파티와 참가할 수 있는 파티 전부를 돌려준다 */
import { json, request, shaped } from './api'
import { CLEARS } from './mapleBosses'
import { gameName } from './games'
import type { SiteGame } from './types'

export type BossPeriod = 'week' | 'month'

export interface PartyMember {
  id: string
  name: string
  /** 디스코드 아이디 (사람마다 하나뿐이다) */
  username?: string | null
  /** 디스코드 프로필 사진 주소 */
  avatar?: string | null
  me: boolean
}

export interface PartyBoss {
  id: string
  name: string
  period: BossPeriod
  /** 이번 주(달)에 가겠다고 체크한 사람의 id */
  going: string[]
  cleared: boolean
}

export interface Party {
  id: string
  /** 무슨 게임의 파티인지 (이 화면이 모르는 게임일 수도 있다) */
  game: string
  /** 파티 이름. 종합게임이면 하려는 게임의 이름 */
  name: string
  /** 종합게임 파티에 적은 시간과 메모 (예전 서버는 주지 않는다) */
  time?: string | null
  memo?: string | null
  /** 주간·월간 체크가 비워지는 때 (주간은 게임마다 다르다) */
  weekEnds: string
  monthEnds: string
  /** 들어온 순서. 첫 사람이 파티장이다 */
  members: PartyMember[]
  bosses: PartyBoss[]
}

/** 내가 들어가 있지 않은 파티: 누가 있고 무엇을 잡는지 보고 참가한다 */
export interface OpenParty {
  id: string
  game: string
  name: string
  time?: string | null
  memo?: string | null
  members: PartyMember[]
  /** 넣은 보스의 이름 */
  bosses: string[]
  /** 자리가 없다 */
  full: boolean
}

export interface Parties {
  parties: Party[]
  /** 새로 만든 것부터. 예전 서버는 주지 않는다 */
  open?: OpenParty[]
}

const text = (value: unknown) => typeof value === 'string'
const time = (value: unknown) => typeof value === 'string' && !Number.isNaN(Date.parse(value))
const maybe = (value: unknown) => value === undefined || value === null || text(value)
const isMember = (member: PartyMember) => text(member.id) && text(member.name) && maybe(member.username) && maybe(member.avatar) && typeof member.me === 'boolean'
const isBoss = (boss: PartyBoss) =>
  text(boss.id) && text(boss.name) && (boss.period === 'week' || boss.period === 'month') && Array.isArray(boss.going) && boss.going.every(text) && typeof boss.cleared === 'boolean'
const isParty = (party: Party) => text(party.id) && text(party.game) && text(party.name) && maybe(party.time) && maybe(party.memo) && time(party.weekEnds) && time(party.monthEnds) && Array.isArray(party.members) && party.members.every(isMember) && Array.isArray(party.bosses) && party.bosses.every(isBoss)
const isOpen = (party: OpenParty) =>
  text(party.id) && text(party.game) && text(party.name) && maybe(party.time) && maybe(party.memo) && Array.isArray(party.members) && party.members.every(isMember) && Array.isArray(party.bosses) && party.bosses.every(text) && typeof party.full === 'boolean'
const partiesShape = shaped<Parties>((data) => Array.isArray(data.parties) && data.parties.every(isParty) && (data.open === undefined || (Array.isArray(data.open) && data.open.every(isOpen))))

const ask = (path: string, init?: RequestInit) => request<Parties>(`/api/party${path}`, { cache: 'no-store', ...init }).then(partiesShape)
const at = (...parts: string[]) => parts.map((part) => `/${encodeURIComponent(part)}`).join('')

export const fetchParties = () => ask('')
/** 종합게임 파티에 적는 것. name은 게임 이름 */
export interface EtcNote {
  name: string
  time: string
  memo: string
}
/** boss: 만들면서 같이 넣을 보스 */
export const createParty = (game: string, name: string, boss?: { name: string; period: BossPeriod }) => ask('', json({ game, name, ...(boss && { boss: boss.name, period: boss.period }) }))
export const createEtcParty = (note: EtcNote) => ask('', json({ game: ETC, ...note }))
export const joinParty = (party: string) => ask(at(party, 'join'), { method: 'POST' })
export const renameParty = (party: string, name: string) => ask(at(party), json({ name }, 'PUT'))
export const editEtcParty = (party: string, note: EtcNote) => ask(at(party), json(note, 'PUT'))
export const deleteParty = (party: string) => ask(at(party), { method: 'DELETE' })
export const removeMember = (party: string, member: string) => ask(at(party, 'members', member), { method: 'DELETE' })
export const addBoss = (party: string, name: string, period: BossPeriod) => ask(at(party, 'bosses'), json({ name, period }))
export const removeBoss = (party: string, boss: string) => ask(at(party, 'bosses', boss), { method: 'DELETE' })
export const setGoing = (party: string, boss: string, on: boolean) => ask(at(party, 'bosses', boss, 'going'), json({ on }, 'PUT'))
export const setCleared = (party: string, boss: string, on: boolean) => ask(at(party, 'bosses', boss, 'cleared'), json({ on }, 'PUT'))

/** 종합게임: 아무 게임이나. 보스 체크 대신 게임 이름·시간·메모를 적는다 */
export const ETC = 'etc'
/** 파티를 만들 수 있는 게임. 전에 만든 다른 게임의 파티는 그대로 보인다 */
export const PARTY_GAMES: readonly string[] = ['maplestory', 'lostark', ETC]
export const partyGameName = (game: string) => (game === ETC ? '종합게임' : gameName(game as SiteGame))

/** 주마다 비워지는 때 (서버의 PartyCycle과 같다. 안내 글에만 쓴다: 진짜 시각은 서버가 준다) */
export const resetText = (game: string) => (game === 'maplestory' ? '목요일 0시' : game === 'lostark' ? '수요일 오전 6시' : '금요일 0시')

/** 고를 수 있는 보스 하나. 파티에는 난이도를 붙인 이름("하드 루시드")으로 들어간다 */
export interface BossChoice {
  boss: string
  /** 아이콘을 묶어 보이는 제목 (없으면 묶지 않는다) */
  group?: string
  period: BossPeriod
  tiers: { label: string; name: string }[]
}
const choice = (boss: string, period: BossPeriod, tiers: string[], group?: string): BossChoice => ({ boss, period, group, tiers: tiers.map((label) => ({ label, name: `${label} ${boss}` })) })

/** 메이플스토리: 주간·월간 보스 (일일 보스는 초기화가 매일이라 뺀다) */
const MAPLE = CLEARS.filter((clear) => clear.period !== 'day').map((clear) => choice(clear.boss, clear.period as BossPeriod, clear.tiers.map((tier) => tier.name)))

/** 로스트아크: 2026-12-23 업데이트 공지(13623)의 엔드 콘텐츠와 파티 모드 난이도, 그 아래의 레이드. 새 레이드가 나오면 맨 앞에 더한다 */
const BOTH = ['노말', '하드']
const raids = (group: string, list: [string, string[]][]) => list.map(([boss, tiers]) => choice(boss, 'week', tiers, group))
const LOSTARK = [
  ...raids('엔드 콘텐츠', [['벨가르딘', ['하드', '마스터', '나이트메어']], ['세르카', ['하드', '마스터', '나이트메어']], ['지평의 성당', ['하드', '마스터']]]),
  ...raids('카제로스·에픽 레이드', [['종막 카제로스', BOTH], ['4막 아르모체', BOTH], ['3막 모르둠', BOTH], ['2막 아브렐슈드', BOTH], ['1막 에기르', BOTH], ['서막 에키드나', BOTH], ['베히모스', ['노말']]]),
  ...raids('군단장 레이드', [['군단장 카멘', BOTH], ['군단장 일리아칸', BOTH], ['군단장 아브렐슈드', BOTH], ['군단장 쿠크세이튼', ['노말']], ['군단장 비아키스', BOTH], ['군단장 발탄', BOTH]]),
]

const CHOICES: Record<string, BossChoice[]> = { maplestory: MAPLE, lostark: LOSTARK }
/** 이 게임의 보스 표. 없으면 이름을 직접 적는다 */
export const bossChoices = (game: string): BossChoice[] => CHOICES[game] ?? []

/** 난이도가 붙은 이름이 어느 보스인지 (표에 없는 이름이면 null) */
const BOSS_OF = new Map([...MAPLE, ...LOSTARK].flatMap((c) => [[c.boss, c.boss] as const, ...c.tiers.map((tier) => [tier.name, c.boss] as const)]))
export const bossOf = (name: string) => BOSS_OF.get(name) ?? null

const ORDER = new Map([...MAPLE, ...LOSTARK].flatMap((choice) => choice.tiers.map((tier) => tier.name)).map((name, index) => [name, index]))

/** 직접 적은 이름이 표에 있으면 그 보스의 초기화, 없으면 주간 */
export const periodOf = (name: string): BossPeriod =>
  MAPLE.find((choice) => choice.tiers.some((tier) => tier.name === name.trim().replace(/\s+/g, ' ')))?.period ?? 'week'

/** 표의 순서대로, 직접 적은 것은 더한 순서로 뒤에 */
export const inOrder = (bosses: PartyBoss[]) => [...bosses].sort((a, b) => (ORDER.get(a.name) ?? ORDER.size) - (ORDER.get(b.name) ?? ORDER.size))
