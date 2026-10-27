import { useEffect, useState } from 'react'
import { extraGame, GUIDES } from '../games'
import type { GameInfo, GameSlug, SiteGame } from '../types'

interface Props {
  games: GameInfo[]
  /** 고를 수 있는 게임 (순서대로) */
  order: SiteGame[]
  selected: SiteGame
  disabled: boolean
  onSelect: (game: SiteGame) => void
}

const PHONE = '(max-width: 560px)'

/** 휴대폰인지 (머리글 한 줄에 들어가게 게임 이름을 줄여 쓴다) */
function usePhone(): boolean {
  const [phone, setPhone] = useState(() => window.matchMedia?.(PHONE).matches ?? false)
  useEffect(() => {
    const media = window.matchMedia?.(PHONE)
    if (!media) return
    const update = () => setPhone(media.matches)
    media.addEventListener('change', update)
    return () => media.removeEventListener('change', update)
  }, [])
  return phone
}

/**
 * 사이드바의 게임 고르기. 본문 위 게임 탭과 같은 동작이라, 어느 쪽으로 바꿔도 사이드바 메뉴와 탭이 함께 바뀐다
 * (블루 아카이브를 고르면 메뉴가 운 분석·미래시·쿠폰으로, 길티기어를 고르면 전적 검색으로)
 */
export function GameSelect({ games, order, selected, disabled, onSelect }: Props) {
  const phone = usePhone()
  const label = (slug: SiteGame) => {
    const extra = extraGame(slug)
    if (extra) return phone ? extra.short : extra.label
    const short = GUIDES[slug as GameSlug].short
    return phone ? short : (games.find((game) => game.slug === slug)?.label ?? short)
  }
  return (
    <label className="game-select">
      <span className="game-select-label">게임</span>
      <select value={selected} disabled={disabled} onChange={(event) => onSelect(event.target.value as SiteGame)}>
        {order.map((slug) => (
          <option key={slug} value={slug}>
            {label(slug)}
          </option>
        ))}
      </select>
    </label>
  )
}
