import { checkedLabel } from '../time'

/** "3분 전 확인" 꼬리표. 시각이 없거나 읽지 못하면 그리지 않는다 (빈 꼬리표가 자리를 차지하지 않게) */
export function CheckedBadge({ at, now }: { at: string | null | undefined; now?: number }) {
  const label = at ? checkedLabel(at, now) : ''
  return label ? <span className="badge subtle">{label}</span> : null
}
