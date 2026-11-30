import type { Outcome } from './types'

export type Tone = 'great' | 'good' | 'fair' | 'poor' | 'bad'

export const OUTCOME_LABEL: Record<Outcome, string | null> = {
  WON: '픽업 승리',
  LOST: '픽뚫',
  GUARANTEED: '확정 픽업',
  UNKNOWN: '판정 불가',
  NONE: null,
}

export const percent = (value: number) => `상위 ${value.toFixed(1)}%`

/** 퍼센타일 구간별 등급. 작을수록 운이 좋다 */
export function grade(topPercent: number): { label: string; tone: Tone } {
  if (topPercent <= 5) return { label: '전설급 운', tone: 'great' }
  if (topPercent <= 25) return { label: '운 좋음', tone: 'good' }
  if (topPercent <= 50) return { label: '평균 이상', tone: 'fair' }
  if (topPercent <= 75) return { label: '평균 이하', tone: 'poor' }
  return { label: '불운', tone: 'bad' }
}

/** "상위 9.4%"를 숫자에 익숙하지 않은 사람도 읽을 수 있는 문장으로 */
export function plainLuck(topPercent: number): string {
  const rank = Math.min(100, Math.max(1, Math.ceil(topPercent)))
  if (topPercent <= 50) return `같은 만큼 뽑은 100명 중 ${rank}등 안에 드는 운이에요.`
  return `같은 만큼 뽑은 100명 중 ${rank}등쯤이에요. 평균보다 운이 조금 아쉬웠어요.`
}

/** 받침에 맞는 조사 (게임마다 용어가 달라서) */
export function josa(word: string, withFinal: string, withoutFinal: string) {
  const last = word.trim().slice(-1)
  const code = last.charCodeAt(0)
  const hasFinal = code >= 0xac00 && code <= 0xd7a3 ? (code - 0xac00) % 28 !== 0 : /[013678lmnr]$/i.test(last)
  return word + (hasFinal ? withFinal : withoutFinal)
}

export function formatDate(iso: string) {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return date.toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })
}

/** 날짜만: "2026. 11. 30." */
export function formatDay(iso: string) {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return date.toLocaleDateString('ko-KR', { dateStyle: 'medium' })
}

/**
 * iso부터 now까지 꽉 찬 달 수 (8월 31일 → 11월 30일은 2달, 12월 1일부터 3달).
 * UTC 달력으로 센다: 보는 곳의 시간대에 따라 답이 달라지지 않게. 날짜를 못 읽거나 앞날이면 0
 */
export function monthsSince(iso: string, now: number): number {
  const from = new Date(iso)
  const to = new Date(now)
  if (Number.isNaN(from.getTime()) || to.getTime() <= from.getTime()) return 0
  const months = (to.getUTCFullYear() - from.getUTCFullYear()) * 12 + to.getUTCMonth() - from.getUTCMonth()
  // 그 달의 같은 날·같은 시각에 아직 못 미쳤으면 한 달을 뺀다
  const reached = Date.UTC(
    to.getUTCFullYear(),
    to.getUTCMonth(),
    from.getUTCDate(),
    from.getUTCHours(),
    from.getUTCMinutes(),
    from.getUTCSeconds(),
    from.getUTCMilliseconds(),
  )
  return Math.max(0, to.getTime() < reached ? months - 1 : months)
}

export const toneOfPity = (pity: number, softPityStart: number): Tone => {
  if (pity <= softPityStart * 0.6) return 'great'
  if (pity < softPityStart) return 'fair'
  return 'bad'
}
