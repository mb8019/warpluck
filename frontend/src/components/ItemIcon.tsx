import { useState } from 'react'
import { displayName } from '../icons'

interface Props {
  src: string | null
  name: string | null
  /** 'top' = 최고 등급(5성·S급), 'second' = 그 아래(4성·A급) */
  rarity: 'top' | 'second'
  size?: 'small' | 'medium' | 'large'
}

/** 아이콘이 없거나(새 캐릭터, 뱅부 등) 못 불러오면 이름 첫 글자를 보여준다. 이름은 옆에 글로 있으니 그림은 장식으로 둔다 */
export function ItemIcon({ src, name, rarity, size = 'medium' }: Props) {
  const [failed, setFailed] = useState<string | null>(null)
  const className = `item-icon ${rarity} ${size}`
  if (src && failed !== src) {
    return (
      <span className={className} aria-hidden="true">
        <img src={src} alt="" loading="lazy" decoding="async" onError={() => setFailed(src)} />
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
