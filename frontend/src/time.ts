/** 여러 화면이 같이 쓰는 한국 시간 날짜·시각 글과 작은 도우미 (화면마다 같은 함수를 따로 두지 않게) */

/** 날짜와 시각은 한국 시간으로 적는다 */
export const KST = 'Asia/Seoul'

/** 한국 시간 날짜 (YYYY-MM-DD) */
export const kstDate = (time: number) => new Date(time).toLocaleDateString('sv-SE', { timeZone: KST })

/** "11월 29일 (일)": 한국 시간 날짜(YYYY-MM-DD)를 */
export const dateLabel = (date: string) =>
  new Date(`${date}T12:00:00+09:00`).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "11월 29일 (일)": 시각(ISO)을 한국 날짜로 */
export const dayLabel = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: KST })

/** "12월 16일 오후 11:59까지" */
export const untilLabel = (iso: string) =>
  `${new Date(iso).toLocaleString('ko-KR', { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone: KST })}까지`

/** "방금 확인", "3분 전 확인", "2시간 전 확인". 시각을 읽지 못하면 빈 글 (서버가 이상한 값을 줘도 "NaN시간 전"이 나오지 않게) */
export function checkedLabel(checkedAt: string, now = Date.now()): string {
  const at = Date.parse(checkedAt)
  if (!Number.isFinite(at)) return ''
  const minutes = Math.max(0, Math.round((now - at) / 60000))
  if (minutes < 1) return '방금 확인'
  if (minutes < 60) return `${minutes}분 전 확인`
  return `${Math.round(minutes / 60)}시간 전 확인`
}

/** 바깥 링크는 https 주소만 (서버가 거른 주소지만 한 번 더 막는다) */
export const httpsUrl = (url: string | null | undefined) => (url && /^https:\/\/[^\s]+$/.test(url) ? url : null)

/** 확률(0~1)을 글로: 100%와 0%는 꼭 그럴 때만, 그 가까이는 "99.9% 이상"·"0.1% 미만" */
export const chancePct = (chance: number) =>
  chance >= 1 ? '100%' : chance >= 0.999 ? '99.9% 이상' : chance <= 0 ? '0%' : chance < 0.001 ? '0.1% 미만' : `${(chance * 100).toFixed(1)}%`
