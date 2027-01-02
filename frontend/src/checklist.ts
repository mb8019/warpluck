import { writeStored } from './accountData'
import type { EndgameSeason, FutureSchedule, LimbusReward } from './types'

/**
 * 일퀘 체크리스트 (#게임/checklist). 게임마다 일일·주간·고난이도 콘텐츠 할 일을 체크하고, 초기화 시각이 되면 저절로 비워진다.
 * 체크는 이 브라우저에만 저장한다 (서버에 보내지 않는다). 초기화는 모두 한국 시간 기준:
 * 호요버스 게임·명조·실버 팰리스는 아시아 서버 04:00(UTC+8) = 05:00, 블루 아카이브(한국 서버)와 트릭컬 리바이브는 04:00, 림버스 컴퍼니와 로스트아크는 06:00, 메이플스토리는 자정
 */

export type ChecklistGame = 'genshin' | 'starrail' | 'zzz' | 'wuwa' | 'bluearchive' | 'limbus' | 'silverpalace' | 'maplestory' | 'trickcal' | 'lostark'

export const CHECKLIST_GAMES: ChecklistGame[] = ['genshin', 'starrail', 'zzz', 'wuwa', 'bluearchive', 'limbus', 'silverpalace', 'maplestory', 'trickcal', 'lostark']

/** 보는 게임을 고르는 칸이 생기기 전부터 있던 게임. 저장값에 없는 새 게임은 처음 열 때 보이게 더한다 */
const FIRST_GAMES: ChecklistGame[] = ['genshin', 'starrail', 'zzz', 'wuwa', 'bluearchive']

export const CHECKLIST_NAMES: Record<ChecklistGame, string> = {
  genshin: '원신',
  starrail: '붕괴: 스타레일',
  zzz: '젠레스 존 제로',
  wuwa: '명조',
  bluearchive: '블루 아카이브',
  limbus: '림버스 컴퍼니',
  silverpalace: '실버 팰리스',
  maplestory: '메이플스토리',
  trickcal: '트릭컬 리바이브',
  lostark: '로스트아크',
}

/**
 * 초기화 주기.
 * - daily: 매일, weekly: 매주 월요일 (weekday를 주면 그 요일: 0 월요일 … 3 목요일 … 6 일요일)
 * - biweekly: 2주마다 (anchor 날짜의 초기화 시각부터 14일씩. 화면에서 다음 초기화 날짜를 바꿀 수 있다)
 * - semimonthly: 매달 정한 날 (원신: 1일 환상극장, 16일 나선 비경)
 */
export type Period =
  | { kind: 'daily' }
  | { kind: 'weekly'; weekday?: number }
  | { kind: 'biweekly'; anchor: string }
  | { kind: 'semimonthly'; days: number[] }

export type SectionId = 'daily' | 'weekly' | 'endgame'

export interface ChecklistItem {
  id: string
  label: string
}

export interface SectionDef {
  id: SectionId
  title: string
  period: Period
  items: ChecklistItem[]
}

export interface GameDef {
  game: ChecklistGame
  /** 하루가 바뀌는 시각 (한국 시간, 시) */
  resetHour: number
  sections: SectionDef[]
  /**
   * 서버에서 받는 기간 한정 항목 구역. 항목마다 새 id라 기간이 끝나면 항목째 사라진다.
   * 블루 아카이브는 미래시의 총력전·대결전(시즌), 림버스 컴퍼니는 받을 수 있는 게임 내 우편 보상
   */
  extra?: ExtraSection
}

export interface ExtraSection {
  title: string
  /** 머리글 오른쪽 안내 */
  note: string
  /** 항목이 없을 때 */
  empty: string
  /** 항목 id 앞부분 (끝난 항목의 체크를 지울 때 쓴다) */
  prefix: string
}

const item = (id: string, label: string): ChecklistItem => ({ id, label })

/**
 * 기본 항목. 이름이 다르거나 할 일이 다르면 화면의 편집에서 더하거나 지울 수 있다.
 * 스타레일 고난이도 콘텐츠(종말·허구·혼돈)는 서버가 공식 버전 업데이트 안내에서 읽은 기수 일정(endgameCycle)으로 항목마다 따로 비운다.
 * 일정을 받지 못했을 때만 2주 기준일을 쓴다: 2026-10-05, 10-19, 11-02, 11-16, 11-30, 12-14가 바뀌는 월요일이다
 * (4.6 버전에서 한 주 밀렸다. 2026-01-12가 같은 주기).
 * 이상 중재는 버전마다 바뀌어서(VERSION_ITEMS) 다음 버전 공지가 올라오면 비운다. 일정을 모르면 비우지 않고 둔다.
 * 젠레스(시유 방어전·위험한 강습전, 격주 금요일)와 명조(역경의 탑, 2주)는 정확한 주를 확인하지 못해서 기준일을 두고
 * 화면에서 다음 초기화 날짜를 맞출 수 있게 한다
 */
export const GAME_DEFS: Record<ChecklistGame, GameDef> = {
  genshin: {
    game: 'genshin',
    resetHour: 5,
    sections: [
      { id: 'daily', title: '일일', period: { kind: 'daily' }, items: [item('genshin.commission', '일일 의뢰 4개 + 보상 받기'), item('genshin.resin', '레진 쓰기')] },
      { id: 'weekly', title: '주간', period: { kind: 'weekly' }, items: [item('genshin.weekly-boss', '주간 보스 3번 (레진 할인)'), item('genshin.reputation', '평판 의뢰')] },
      {
        id: 'endgame',
        title: '고난이도 콘텐츠',
        period: { kind: 'semimonthly', days: [1, 16] },
        items: [item('genshin.theater', '환상극장 (매달 1일)'), item('genshin.abyss', '나선 비경 (매달 16일)')],
      },
    ],
  },
  starrail: {
    game: 'starrail',
    resetHour: 5,
    sections: [
      { id: 'daily', title: '일일', period: { kind: 'daily' }, items: [item('starrail.training', '일일 훈련'), item('starrail.power', '개척력 쓰기')] },
      {
        id: 'weekly',
        title: '주간',
        period: { kind: 'weekly' },
        items: [item('starrail.echo', '전쟁의 여운 (주간 보스) 3번'), item('starrail.su', '주기 점수 (시뮬레이션 우주·화폐 전쟁)')],
      },
      {
        id: 'endgame',
        title: '고난이도 콘텐츠',
        period: { kind: 'biweekly', anchor: '2026-01-12' },
        items: [item('starrail.moc', '혼돈의 기억'), item('starrail.pf', '허구 이야기'), item('starrail.as', '종말의 환영'), item('starrail.aa', '이상 중재')],
      },
    ],
  },
  zzz: {
    game: 'zzz',
    resetHour: 5,
    sections: [
      { id: 'daily', title: '일일', period: { kind: 'daily' }, items: [item('zzz.activity', '일일 활약도'), item('zzz.battery', '배터리 쓰기')] },
      { id: 'weekly', title: '주간', period: { kind: 'weekly' }, items: [item('zzz.weekly-boss', '주간 보스 3번'), item('zzz.hollow', '할로우 제로 주간 보상')] },
      {
        id: 'endgame',
        title: '고난이도 콘텐츠',
        period: { kind: 'biweekly', anchor: '2026-01-02' },
        items: [item('zzz.shiyu', '시유 방어전'), item('zzz.assault', '위험한 강습전')],
      },
    ],
  },
  wuwa: {
    game: 'wuwa',
    resetHour: 5,
    sections: [
      { id: 'daily', title: '일일', period: { kind: 'daily' }, items: [item('wuwa.activity', '일일 활약도'), item('wuwa.stamina', '스태미나 쓰기')] },
      { id: 'weekly', title: '주간', period: { kind: 'weekly' }, items: [item('wuwa.weekly-boss', '주간 보스 3번')] },
      { id: 'endgame', title: '고난이도 콘텐츠', period: { kind: 'biweekly', anchor: '2026-01-05' }, items: [item('wuwa.tower', '역경의 탑')] },
    ],
  },
  bluearchive: {
    game: 'bluearchive',
    resetHour: 4,
    extra: { title: '시즌', note: '총력전·대결전 기간에만', empty: '지금 열린 총력전·대결전이 없어요.', prefix: 'ba.season.' },
    sections: [
      {
        id: 'daily',
        title: '일일',
        period: { kind: 'daily' },
        items: [
          item('ba.cafe', '카페 (학생 쓰다듬기·AP 받기)'),
          item('ba.schedule', '스케줄'),
          item('ba.arena', '전술 대항전'),
          item('ba.tasks', '일일 과제 보상'),
        ],
      },
    ],
  },
  /**
   * 림버스 컴퍼니: 하루는 오전 6시(한국 시간)에 바뀌고, 주간 미션·거울 던전 주간 보너스는 목요일 오전 6시에 바뀐다
   * (목요일 오전 10시 정기 점검보다 먼저). 끈 채광 보너스는 하루 3번.
   * 게임 내 우편 보상(점검·사과 보상 광기)은 서버가 스팀 공지에서 읽은 것을 받을 수 있는 동안 항목으로 보여 준다
   */
  limbus: {
    game: 'limbus',
    resetHour: 6,
    extra: { title: '우편 보상', note: '받을 수 있는 동안만', empty: '지금 받을 수 있는 우편 보상이 없어요.', prefix: 'limbus.mail.' },
    sections: [
      {
        id: 'daily',
        title: '일일',
        period: { kind: 'daily' },
        items: [item('limbus.daily', '일일 미션'), item('limbus.thread', '끈 채광 보너스 3번'), item('limbus.module', '남은 엔케팔린 모듈로 바꾸기')],
      },
      {
        id: 'weekly',
        title: '주간',
        period: { kind: 'weekly', weekday: 3 },
        items: [item('limbus.weekly', '주간 미션'), item('limbus.mirror', '거울 던전 주간 보너스 3번')],
      },
    ],
  },
  /**
   * 실버 팰리스: 공식 공지(「탐정의 지령」 안내)에 「당일 기록」은 매일 04:00, 「이번 주 기록」은 매주 월요일 04:00(서버 시간)에 초기화된다고 적혀 있다.
   * 서버 시간은 공지들이 쓰는 UTC+8로 봤다(한국 시간 05:00). 「도시 유람」은 공지가 일일 퀘스트라고 부르는 콘텐츠다.
   * 고난도 콘텐츠(「심층 사고」)는 초기화 주기를 확인하지 못해 넣지 않았다: 화면의 편집에서 더할 수 있다
   */
  silverpalace: {
    game: 'silverpalace',
    resetHour: 5,
    sections: [
      {
        id: 'daily',
        title: '일일',
        period: { kind: 'daily' },
        items: [item('sp.tour', '도시 유람 (일일 퀘스트)'), item('sp.order-daily', '탐정의 지령 · 당일 기록')],
      },
      { id: 'weekly', title: '주간', period: { kind: 'weekly' }, items: [item('sp.order-weekly', '탐정의 지령 · 이번 주 기록')] },
    ],
  },
  /**
   * 메이플스토리: 하루는 자정(한국 시간)에 바뀐다. 주간 보스와 에픽 던전은 목요일 자정(공식 공지: "매주 목요일 오전 0시에 맞춰 주간 초기화"),
   * 아케인 리버의 주간 퀘스트와 무릉도장은 월요일 자정에 바뀐다. 주간이 둘이라 월요일 것은 셋째 구역 자리에 둔다.
   * 캐릭터마다 하는 일이 달라서 흔한 것만 넣었다: 화면의 편집에서 더하거나 지울 수 있다
   */
  maplestory: {
    game: 'maplestory',
    resetHour: 0,
    sections: [
      {
        id: 'daily',
        title: '일일',
        period: { kind: 'daily' },
        items: [item('maple.symbol', '심볼 일일 퀘스트'), item('maple.park', '몬스터파크'), item('maple.daily-boss', '일일 보스')],
      },
      {
        id: 'weekly',
        title: '주간 보스·던전',
        period: { kind: 'weekly', weekday: 3 },
        items: [item('maple.weekly-boss', '주간 보스'), item('maple.epic', '에픽 던전')],
      },
      {
        id: 'endgame',
        title: '주간 퀘스트',
        period: { kind: 'weekly' },
        items: [item('maple.weekly-quest', '아케인 리버 주간 퀘스트'), item('maple.dojo', '무릉도장')],
      },
    ],
  },
  /**
   * 트릭컬 리바이브: 일일 퀘스트는 매일 04:00, 주간(보람찬 한주)과 주간 상품은 월요일 04:00(한국 시간)에 바뀐다 (공식 라운지 공지 2848925·6053793·4814915).
   * 보람찬 하루·한주는 아홉 개 가운데 여섯 개를 하면 보상을 받는다. 무료 카드 뽑기와 데일리 상점의 무료 상자는 2026-09-24 업데이트 공지(8228598).
   * 빵주의 데이트 횟수는 목요일 오전 11시에 바뀌어서(8346896) 04:00에 비우는 여기에는 넣지 않았다
   */
  trickcal: {
    game: 'trickcal',
    resetHour: 4,
    sections: [
      {
        id: 'daily',
        title: '일일',
        period: { kind: 'daily' },
        items: [item('trickcal.daily', '보람찬 하루 퀘스트 6개'), item('trickcal.card', '무료 카드 뽑기'), item('trickcal.shop', '데일리 상점 무료 상자')],
      },
      { id: 'weekly', title: '주간', period: { kind: 'weekly' }, items: [item('trickcal.weekly', '보람찬 한주 퀘스트 6개')] },
    ],
  },
  /**
   * 로스트아크: 하루는 오전 6시, 주간은 수요일 오전 6시(한국 시간)에 바뀐다. 횟수와 시각은 2026-12-23 업데이트 공지(13623):
   * 모험가 의뢰는 캐릭터마다 하루 5회, 모험 섬 보상은 계정에 하루 1회, 월드 보스는 계정에 주 1회, 황금 나침반은 매주 수요일 06시 초기화.
   * 캐릭터마다 하는 일이 달라서 흔한 것만 넣었다: 화면의 편집에서 더하거나 지울 수 있다
   */
  lostark: {
    game: 'lostark',
    resetHour: 6,
    sections: [
      { id: 'daily', title: '일일', period: { kind: 'daily' }, items: [item('lostark.request', '모험가 의뢰 5회'), item('lostark.island', '모험 섬')] },
      {
        id: 'weekly',
        title: '주간',
        period: { kind: 'weekly', weekday: 2 },
        items: [
          item('lostark.raid', '주간 레이드'),
          item('lostark.world-boss', '월드 보스'),
          item('lostark.guardian', '가디언 프론티어'),
          item('lostark.compass', '황금 나침반'),
        ],
      },
    ],
  },
}

// ---- 시간 계산 (한국 시간 = UTC+9, 서머타임 없음)

const HOUR = 60 * 60 * 1000
const DAY = 24 * HOUR
const KST = 9 * HOUR

/** 게임 날짜 번호: 초기화 시각 전이면 전날로 센다 (1970-01-01 = 0) */
export const gameDay = (now: number, resetHour: number) => Math.floor((now + KST - resetHour * HOUR) / DAY)

/** 게임 날짜 번호의 초기화 시각 (그날이 시작되는 때, ms) */
const dayStart = (day: number, resetHour: number) => day * DAY - KST + resetHour * HOUR

/** "2026-01-05" → 게임 날짜 번호 */
export const dayOf = (date: string) => Math.floor(Date.parse(`${date}T00:00:00Z`) / DAY)

/** 게임 날짜 번호 → "2026-01-05" */
export const dateOf = (day: number) => new Date(day * DAY).toISOString().slice(0, 10)

/** 1970-01-05가 월요일 (게임 날짜 번호 4) */
const MONDAY = 4

/**
 * 지금 주기의 열쇠와 다음 초기화 시각. 체크는 체크한 주기의 열쇠를 적어 두고, 열쇠가 바뀌면 비워진 것으로 본다
 */
export function cycle(period: Period, now: number, resetHour: number): { key: string; next: number } {
  const day = gameDay(now, resetHour)
  switch (period.kind) {
    case 'daily':
      return { key: `d${day}`, next: dayStart(day + 1, resetHour) }
    case 'weekly': {
      const weekday = Number.isInteger(period.weekday) && period.weekday! >= 0 && period.weekday! <= 6 ? period.weekday! : 0
      const first = MONDAY + weekday
      const week = Math.floor((day - first) / 7)
      // 월요일 주기는 예전 열쇠 모양 그대로 (체크가 비워지지 않게)
      return { key: weekday === 0 ? `w${week}` : `w${first + week * 7}`, next: dayStart(first + (week + 1) * 7, resetHour) }
    }
    case 'biweekly': {
      const anchor = dayOf(period.anchor)
      const n = Math.floor((day - anchor) / 14)
      return { key: `b${anchor + n * 14}`, next: dayStart(anchor + (n + 1) * 14, resetHour) }
    }
    case 'semimonthly': {
      const date = new Date(day * DAY)
      const year = date.getUTCFullYear()
      const month = date.getUTCMonth()
      const days = [...period.days].sort((a, b) => a - b)
      const today = date.getUTCDate()
      // 지금 주기가 시작된 날: 오늘 이하에서 가장 큰 날 (없으면 지난달의 마지막 날)
      const started = [...days].reverse().find((d) => d <= today)
      const startKey = started !== undefined ? Date.UTC(year, month, started) : Date.UTC(year, month - 1, days[days.length - 1])
      const upcoming = days.find((d) => d > today)
      const nextDate = upcoming !== undefined ? Date.UTC(year, month, upcoming) : Date.UTC(year, month + 1, days[0])
      return { key: `s${Math.floor(startKey / DAY)}`, next: dayStart(Math.floor(nextDate / DAY), resetHour) }
    }
  }
}

/** 공식 일정으로 비우는 고난이도 콘텐츠 항목 (항목 id → 기수 일정의 콘텐츠) */
export const ENDGAME_MODES: Record<string, string> = { 'starrail.moc': 'moc', 'starrail.pf': 'pf', 'starrail.as': 'as', 'starrail.aa': 'aa' }

/** 버전마다 바뀌는 항목 (구역의 2주 주기를 따르지 않는다. 지금 버전을 모르면 체크를 그대로 둔다) */
export const VERSION_ITEMS: ReadonlySet<string> = new Set(['starrail.aa'])

/**
 * 공식 기수 일정으로 정한 항목의 주기: 지금 열린 기수가 바뀌면 비워진다. 다음 초기화는 같은 콘텐츠의 다음 기수가 열리는 때
 * (모르면 지금 기수가 닫히는 때, 이상 중재처럼 끝을 아직 모르면 null). 지금 열린 기수를 모르면 null (2주 기준일로 계산한다)
 */
export function endgameCycle(
  itemId: string,
  seasons: EndgameSeason[] | null,
  now: number,
): { key: string; next: number | null; name: string; start: number; until: number | null } | null {
  const mode = ENDGAME_MODES[itemId]
  if (!mode || !seasons) return null
  const mine = seasons
    .filter((season) => season.mode === mode)
    // 끝이 없으면(null) 아직 모르는 것: 다음 기수가 나올 때까지 열려 있다
    .map((season) => ({ name: season.name, start: Date.parse(season.startsAt), end: season.endsAt == null ? Infinity : Date.parse(season.endsAt) }))
    .filter((season) => Number.isFinite(season.start) && !Number.isNaN(season.end) && season.start < season.end)
    .sort((a, b) => a.start - b.start)
  const current = [...mine].reverse().find((season) => season.start <= now && now < season.end)
  if (!current) return null
  const following = mine.find((season) => season.start > now)
  return {
    key: `e${Math.floor(current.start / 60000)}`,
    next: following ? following.start : Number.isFinite(current.end) ? current.end : null,
    name: current.name,
    start: current.start,
    until: Number.isFinite(current.end) ? current.end : null,
  }
}

/**
 * 항목의 지금 주기 열쇠: 공식 기수 일정이 있으면 기수마다, 없으면 구역 주기마다.
 * 공식 일정을 쓰기 전(2주 주기)에 체크해 둔 것도 지금 기수가 열린 뒤에 체크한 것이면 그대로 체크된 것으로 본다
 */
export function entryKey(
  itemId: string,
  period: Period,
  now: number,
  resetHour: number,
  seasons: EndgameSeason[] | null,
  stored: string | undefined,
): string {
  const base = cycle(period, now, resetHour)
  const own = endgameCycle(itemId, seasons, now)
  // 버전마다 바뀌는 항목은 지금 버전을 모르면(일정을 못 받았거나 점검 중) 비우지 않는다: 적어 둔 열쇠를 그대로 쓴다.
  // 그때 새로 체크하면 체크한 때(v + 분)를 적어 두고, 나중에 일정을 받으면 지금 기수가 열린 뒤에 한 체크는 그대로 둔다
  if (!own) return VERSION_ITEMS.has(itemId) ? (stored ?? `v${Math.floor(now / 60000)}`) : base.key
  if (VERSION_ITEMS.has(itemId) && stored !== undefined && /^v\d+$/.test(stored) && Number(stored.slice(1)) * 60000 >= own.start) return stored
  if (period.kind === 'biweekly' && stored === base.key && base.next - 14 * DAY >= own.start) return base.key
  return own.key
}

/** 블루 아카이브 시즌 항목: 지금 열려 있는 총력전·대결전 (한국 공지로 확정된 것만) */
export interface SeasonItem {
  id: string
  label: string
  /** 끝나는 때 */
  until: string | null
}

const RAID_NAME: Record<string, string> = { total_assault: '총력전', elimination: '대결전' }

/** 림버스 컴퍼니 우편 보상 항목: 아직 받을 수 있는 것 (마감이 가까운 것부터) */
export function currentMail(rewards: LimbusReward[] | null, now: number): SeasonItem[] {
  if (!rewards) return []
  return rewards
    // 아직 받을 수 없는 보상(예: 다음 정기 업데이트 이후)은 받을 수 있게 된 뒤에 보여 준다
    .filter((reward) => Date.parse(reward.until) > now && (!reward.from || Date.parse(reward.from) <= now))
    .map((reward) => ({ id: `limbus.mail.${reward.id}`, label: reward.name ? `${reward.items} · ${reward.name}` : reward.items, until: reward.until }))
    .slice(0, 5)
}

export function currentSeasons(schedule: FutureSchedule | null, now: number): SeasonItem[] {
  if (!schedule) return []
  return schedule.contents
    .filter((content) => content.type === 'raid' && content.confirmed && content.raidType && RAID_NAME[content.raidType])
    .filter((content) => Date.parse(content.startAt) <= now && (!content.endAt || now < Date.parse(content.endAt)))
    .map((content) => ({ id: `ba.season.${content.id}`, label: `${RAID_NAME[content.raidType as string]} · ${content.name}`, until: content.endAt }))
    .slice(0, 2)
}

// ---- 저장 (이 브라우저에만)

const STORAGE_KEY = 'warpluck.checklist.v1'
const MAX_ITEMS = 30
const MAX_LABEL = 40

export interface GameState {
  /** 고친 구역만 (없으면 기본 항목) */
  sections?: Partial<Record<SectionId, ChecklistItem[]>>
  /** 고난이도 콘텐츠 2주 기준일을 바꿨으면 그 날짜 */
  anchor?: string
  /** 항목 id → 체크한 주기의 열쇠 */
  checks: Record<string, string>
}

export interface ChecklistState {
  /** 화면에 보이는 게임 */
  visible: ChecklistGame[]
  games: Partial<Record<ChecklistGame, GameState>>
}

export const emptyChecklist = (): ChecklistState => ({ visible: [...CHECKLIST_GAMES], games: {} })

const isGame = (value: unknown): value is ChecklistGame => typeof value === 'string' && (CHECKLIST_GAMES as string[]).includes(value)
const isDate = (value: unknown): value is string => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value) && !Number.isNaN(Date.parse(value))

function readItems(raw: unknown): ChecklistItem[] | undefined {
  if (!Array.isArray(raw)) return undefined
  return raw
    .flatMap((value) => {
      const entry = (value ?? {}) as { id?: unknown; label?: unknown }
      return typeof entry.id === 'string' && entry.id.length <= 60 && typeof entry.label === 'string' && entry.label.trim()
        ? [{ id: entry.id, label: entry.label.trim().slice(0, MAX_LABEL) }]
        : []
    })
    .slice(0, MAX_ITEMS)
}

/** 망가진 저장값이어도 열린다: 알아볼 수 있는 것만 읽는다 */
export function loadChecklist(): ChecklistState {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null') as { visible?: unknown; games?: unknown } | null
    if (!raw || typeof raw !== 'object') return emptyChecklist()
    // 저장할 때 알던 게임(known, 없으면 처음 다섯 게임)에 없던 새 게임은 보이게 더한다. 감춘 게임은 그대로 감춘다
    const known = Array.isArray((raw as { known?: unknown }).known) ? CHECKLIST_GAMES.filter((game) => ((raw as { known: unknown[] }).known).includes(game)) : FIRST_GAMES
    const visible = Array.isArray(raw.visible)
      ? CHECKLIST_GAMES.filter((game) => (raw.visible as unknown[]).includes(game) || !known.includes(game))
      : [...CHECKLIST_GAMES]
    const games: ChecklistState['games'] = {}
    if (raw.games && typeof raw.games === 'object') {
      for (const [game, value] of Object.entries(raw.games as Record<string, unknown>)) {
        if (!isGame(game) || !value || typeof value !== 'object') continue
        const entry = value as { sections?: unknown; anchor?: unknown; checks?: unknown }
        const sections: GameState['sections'] = {}
        if (entry.sections && typeof entry.sections === 'object') {
          for (const id of ['daily', 'weekly', 'endgame'] as SectionId[]) {
            const items = readItems((entry.sections as Record<string, unknown>)[id])
            if (items) sections[id] = items
          }
        }
        const checks: Record<string, string> = {}
        if (entry.checks && typeof entry.checks === 'object') {
          for (const [id, key] of Object.entries(entry.checks as Record<string, unknown>).slice(0, 200)) {
            if (typeof key === 'string' && key.length <= 40) checks[id] = key
          }
        }
        games[game] = { sections, checks, ...(isDate(entry.anchor) ? { anchor: entry.anchor } : {}) }
      }
    }
    return { visible, games }
  } catch {
    return emptyChecklist()
  }
}

export function saveChecklist(state: ChecklistState) {
  try {
    // 읽은 값을 그대로 다시 저장하면 글자까지 같게 한다 (달라지면 고친 것으로 보고 계정에 또 올린다)
    const games: ChecklistState['games'] = {}
    for (const game of Object.keys(state.games) as ChecklistGame[]) {
      const entry = state.games[game]
      if (entry) games[game] = { sections: entry.sections ?? {}, checks: entry.checks ?? {}, ...(entry.anchor ? { anchor: entry.anchor } : {}) }
    }
    const body = (value: ChecklistState) => JSON.stringify({ visible: value.visible, games: value.games, known: CHECKLIST_GAMES })
    writeStored(STORAGE_KEY, body({ visible: state.visible, games }), body(emptyChecklist()))
  } catch {
    // 저장소를 쓸 수 없는 브라우저면 이번 화면에서만 기억한다
  }
}

/** 화면에 쓰는 구역: 기본값에 고친 항목·기준일을 반영 */
export function sectionsOf(game: ChecklistGame, state: GameState | undefined): SectionDef[] {
  return GAME_DEFS[game].sections.map((section) => {
    const items = state?.sections?.[section.id] ?? section.items
    const period = section.period.kind === 'biweekly' && state?.anchor ? { kind: 'biweekly' as const, anchor: state.anchor } : section.period
    return { ...section, items, period }
  })
}

export const MAX_CHECKLIST_ITEMS = MAX_ITEMS
export const MAX_CHECKLIST_LABEL = MAX_LABEL

export const newItemId = () => `c-${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`
