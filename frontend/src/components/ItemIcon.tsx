import { useState } from 'react'
import { displayName } from '../icons'

interface Props {
  src: string | null
  name: string | null
  /** 'top' = 최고 등급(5성·S급), 'second' = 그 아래(4성·A급) */
  rarity: 'top' | 'second'
  size?: 'small' | 'medium' | 'large'
  /** 그림이 없을 때 보여줄 것: 이름 첫 글자, 또는 공통 뱅부 그림 (뱅부는 아이콘 자료가 없다) */
  fallback?: 'initial' | 'bangboo'
}

/** 아이콘이 없거나(새 캐릭터, 뱅부 등) 못 불러오면 이름 첫 글자나 공통 그림을 보여준다. 이름은 옆에 글로 있으니 그림은 장식으로 둔다 */
export function ItemIcon({ src, name, rarity, size = 'medium', fallback = 'initial' }: Props) {
  const [failed, setFailed] = useState<string | null>(null)
  const className = `item-icon ${rarity} ${size}`
  if (src && failed !== src) {
    return (
      <span className={className} aria-hidden="true">
        <img src={src} alt="" loading="lazy" decoding="async" onError={() => setFailed(src)} />
      </span>
    )
  }
  if (fallback === 'bangboo') {
    return (
      <span className={`${className} placeholder bangboo`} aria-hidden="true">
        <BangbooGlyph />
      </span>
    )
  }
  const initial = Array.from(displayName(name ?? '').trim())[0] ?? '?'
  return (
    <span className={`${className} placeholder`} aria-hidden="true">
      {initial}
    </span>
  )
}

/** 모든 뱅부에 같이 쓰는 단순한 그림: 귀 두 개가 달린 둥근 몸통과 화면 얼굴 */
function BangbooGlyph() {
  return (
    <svg className="bangboo-glyph" viewBox="0 0 24 24">
      <rect x="6.2" y="1.8" width="3.4" height="9" rx="1.7" fill="currentColor" opacity="0.92" />
      <rect x="14.4" y="1.8" width="3.4" height="9" rx="1.7" fill="currentColor" opacity="0.92" />
      <rect x="3.8" y="8.4" width="16.4" height="13.4" rx="5.2" fill="currentColor" />
      <rect x="6.4" y="11.3" width="11.2" height="6.6" rx="2.6" fill="#1d1f2b" opacity="0.85" />
      <circle cx="9.6" cy="14.6" r="1.15" fill="#fff" />
      <circle cx="14.4" cy="14.6" r="1.15" fill="#fff" />
    </svg>
  )
}
