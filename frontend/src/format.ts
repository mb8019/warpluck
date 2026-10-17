export const percent = (value: number) => `상위 ${value.toFixed(1)}%`

/** 퍼센타일 구간별 등급. 작을수록 운이 좋다 */
export function grade(topPercent: number): { label: string; tone: 'great' | 'good' | 'fair' | 'poor' | 'bad' } {
  if (topPercent <= 5) return { label: '전설급 운', tone: 'great' }
  if (topPercent <= 25) return { label: '운 좋음', tone: 'good' }
  if (topPercent <= 50) return { label: '평균 이상', tone: 'fair' }
  if (topPercent <= 75) return { label: '평균 이하', tone: 'poor' }
  return { label: '불운', tone: 'bad' }
}
