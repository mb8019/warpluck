/** 보스 파티의 자료와 서버에 묻는 것. 바꾸는 요청도 모두 지금 내 파티와 참가할 수 있는 파티 전부를 돌려준다 */
import { json, request, shaped } from './api'
import { CLEARS } from './mapleBosses'
import { gameName, SITE_GAME_ORDER } from './games'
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
  name: string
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
const isParty = (party: Party) => text(party.id) && text(party.game) && text(party.name) && time(party.weekEnds) && time(party.monthEnds) && Array.isArray(party.members) && party.members.every(isMember) && Array.isArray(party.bosses) && party.bosses.every(isBoss)
const isOpen = (party: OpenParty) =>
  text(party.id) && text(party.game) && text(party.name) && Array.isArray(party.members) && party.members.every(isMember) && Array.isArray(party.bosses) && party.bosses.every(text) && typeof party.full === 'boolean'
const partiesShape = shaped<Parties>((data) => Array.isArray(data.parties) && data.parties.every(isParty) && (data.open === undefined || (Array.isArray(data.open) && data.open.every(isOpen))))

const ask = (path: string, init?: RequestInit) => request<Parties>(`/api/party${path}`, { cache: 'no-store', ...init }).then(partiesShape)
const at = (...parts: string[]) => parts.map((part) => `/${encodeURIComponent(part)}`).join('')

export const fetchParties = () => ask('')
export const createParty = (game: string, name: string) => ask('', json({ game, name }))
export const joinParty = (party: string) => ask(at(party, 'join'), { method: 'POST' })
export const renameParty = (party: string, name: string) => ask(at(party), json({ name }, 'PUT'))
export const deleteParty = (party: string) => ask(at(party), { method: 'DELETE' })
export const removeMember = (party: string, member: string) => ask(at(party, 'members', member), { method: 'DELETE' })
export const addBoss = (party: string, name: string, period: BossPeriod) => ask(at(party, 'bosses'), json({ name, period }))
export const removeBoss = (party: string, boss: string) => ask(at(party, 'bosses', boss), { method: 'DELETE' })
export const setGoing = (party: string, boss: string, on: boolean) => ask(at(party, 'bosses', boss, 'going'), json({ on }, 'PUT'))
export const setCleared = (party: string, boss: string, on: boolean) => ask(at(party, 'bosses', boss, 'cleared'), json({ on }, 'PUT'))

/** 파티를 만들 수 있는 게임: 사이트의 게임 모두 */
export const PARTY_GAMES: readonly string[] = SITE_GAME_ORDER
export const partyGameName = (game: string) => gameName(game as SiteGame)

/** 주마다 비워지는 때 (서버의 PartyCycle과 같다. 안내 글에만 쓴다: 진짜 시각은 서버가 준다) */
export const resetText = (game: string) => (game === 'maplestory' ? '목요일 0시' : game === 'lostark' ? '수요일 오전 6시' : '금요일 0시')

/** 메이플스토리에서 고를 수 있는 보스 (다른 게임은 이름을 직접 적는다): 주간·월간 보스와 난이도 (일일 보스는 초기화가 매일이라 뺀다) */
export const BOSS_CHOICES = CLEARS.filter((clear) => clear.period !== 'day').map((clear) => ({
  boss: clear.boss,
  period: clear.period as BossPeriod,
  tiers: clear.tiers.map((tier) => ({ label: tier.name, name: `${tier.name} ${clear.boss}` })),
}))

const ORDER = new Map(BOSS_CHOICES.flatMap((choice) => choice.tiers.map((tier) => tier.name)).map((name, index) => [name, index]))

/** 직접 적은 이름이 표에 있으면 그 보스의 초기화, 없으면 주간 */
export const periodOf = (name: string): BossPeriod =>
  BOSS_CHOICES.find((choice) => choice.tiers.some((tier) => tier.name === name.trim().replace(/\s+/g, ' ')))?.period ?? 'week'

/** 표의 순서대로, 직접 적은 것은 더한 순서로 뒤에 */
export const inOrder = (bosses: PartyBoss[]) => [...bosses].sort((a, b) => (ORDER.get(a.name) ?? ORDER.size) - (ORDER.get(b.name) ?? ORDER.size))
