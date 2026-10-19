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

export const toneOfPity = (pity: number, softPityStart: number): Tone => {
  if (pity <= softPityStart * 0.6) return 'great'
  if (pity < softPityStart) return 'fair'
  return 'bad'
}
