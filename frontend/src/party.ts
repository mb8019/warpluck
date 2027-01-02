/** 보스 파티의 자료와 서버에 묻는 것. 바꾸는 요청도 모두 지금 내 파티 전부를 돌려준다 */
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
  invite: string
  /** 주간·월간 체크가 비워지는 때 (주간은 게임마다 다르다) */
  weekEnds: string
  monthEnds: string
  /** 들어온 순서. 첫 사람이 파티장이다 */
  members: PartyMember[]
  bosses: PartyBoss[]
}

export interface Parties {
  parties: Party[]
}

export interface Invited {
  game: string
  name: string
  members: number
  joined: boolean
}

const text = (value: unknown) => typeof value === 'string'
const time = (value: unknown) => typeof value === 'string' && !Number.isNaN(Date.parse(value))
const maybe = (value: unknown) => value === undefined || value === null || text(value)
const isMember = (member: PartyMember) => text(member.id) && text(member.name) && maybe(member.username) && maybe(member.avatar) && typeof member.me === 'boolean'
const isBoss = (boss: PartyBoss) =>
  text(boss.id) && text(boss.name) && (boss.period === 'week' || boss.period === 'month') && Array.isArray(boss.going) && boss.going.every(text) && typeof boss.cleared === 'boolean'
const isParty = (party: Party) => text(party.id) && text(party.game) && text(party.name) && text(party.invite) && time(party.weekEnds) && time(party.monthEnds) && Array.isArray(party.members) && party.members.every(isMember) && Array.isArray(party.bosses) && party.bosses.every(isBoss)
const partiesShape = shaped<Parties>((data) => Array.isArray(data.parties) && data.parties.every(isParty))

const ask = (path: string, init?: RequestInit) => request<Parties>(`/api/party${path}`, { cache: 'no-store', ...init }).then(partiesShape)
const at = (...parts: string[]) => parts.map((part) => `/${encodeURIComponent(part)}`).join('')

export const fetchParties = () => ask('')
export const createParty = (game: string, name: string) => ask('', json({ game, name }))
export const joinParty = (invite: string) => ask('/join', json({ invite }))
export const fetchInvited = (invite: string) =>
  request<Invited>('/api/party/invited', json({ invite })).then(shaped<Invited>((data) => text(data.game) && text(data.name) && typeof data.members === 'number' && typeof data.joined === 'boolean'))
export const renameParty = (party: string, name: string) => ask(at(party), json({ name }, 'PUT'))
export const deleteParty = (party: string) => ask(at(party), { method: 'DELETE' })
export const renewInvite = (party: string) => ask(at(party, 'invite'), { method: 'POST' })
export const removeMember = (party: string, member: string) => ask(at(party, 'members', member), { method: 'DELETE' })
export const addBoss = (party: string, name: string, period: BossPeriod) => ask(at(party, 'bosses'), json({ name, period }))
export const removeBoss = (party: string, boss: string) => ask(at(party, 'bosses', boss), { method: 'DELETE' })
export const setGoing = (party: string, boss: string, on: boolean) => ask(at(party, 'bosses', boss, 'going'), json({ on }, 'PUT'))
export const setCleared = (party: string, boss: string, on: boolean) => ask(at(party, 'bosses', boss, 'cleared'), json({ on }, 'PUT'))

/** 파티를 만들 수 있는 게임: 사이트의 게임과, 아직 사이트에 다른 화면이 없는 로스트아크 */
const LOST_ARK = 'lostark'
export const PARTY_GAMES: readonly string[] = [...SITE_GAME_ORDER, LOST_ARK]
export const partyGameName = (game: string) => (game === LOST_ARK ? '로스트아크' : gameName(game as SiteGame))

/** 주마다 비워지는 때 (서버의 PartyCycle과 같다. 안내 글에만 쓴다: 진짜 시각은 서버가 준다) */
export const resetText = (game: string) => (game === 'maplestory' ? '목요일 0시' : game === LOST_ARK ? '수요일 오전 5시' : '금요일 0시')

/** 파티 화면은 어느 게임에서 열어도 같다: 사이트에 화면이 없는 게임의 파티는 메이플스토리 화면으로 연다 */
export const inviteLink = ({ game, invite }: Party) => `${window.location.origin}/#${SITE_GAME_ORDER.includes(game as SiteGame) ? game : 'maplestory'}/party/${invite}`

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
