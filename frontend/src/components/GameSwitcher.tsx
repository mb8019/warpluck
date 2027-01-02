import { useEffect, useRef } from 'react'
import { extraGame, GUIDES } from '../games'
import type { GameInfo, GameSlug, SiteGame } from '../types'
import { preloadFirstScreens } from '../panels'

interface Props {
  games: GameInfo[]
  /** 보여 줄 게임 (순서대로) */
  order: SiteGame[]
  selected: SiteGame
  disabled: boolean
  onSelect: (game: SiteGame) => void
  /** 게임마다 지금 화면(리딤코드·특별방송)의 안 본 새 소식 수: 점을 찍는다 */
  news?: Partial<Record<SiteGame, number>>
}

export function GameSwitcher({ games, order, selected, disabled, onSelect, news = {} }: Props) {
  const nav = useRef<HTMLElement>(null)
  // 탭이 다 안 들어가면 가로로 밀리는데, 고른 게임 탭이 잘려 보이지 않게 그 탭까지 민다 (세로 스크롤은 건드리지 않는다).
  // 글꼴이나 게임 이름을 나중에 받으면 탭이 넓어져서 다시 잘리므로 그때도 민다
  useEffect(() => {
    let left = false
    const reveal = () => {
      const view = nav.current
      const tab = view?.querySelector<HTMLElement>('[aria-pressed="true"]')
      if (left || !view || !tab) return
      const start = tab.getBoundingClientRect().left - view.getBoundingClientRect().left + view.scrollLeft
      if (start < view.scrollLeft) view.scrollLeft = start
      else if (start + tab.offsetWidth > view.scrollLeft + view.clientWidth) view.scrollLeft = start + tab.offsetWidth - view.clientWidth
    }
    reveal()
    void document.fonts?.ready.then(reveal)
    return () => {
      left = true
    }
  }, [selected, order, games])
  return (
    // 탭에 손을 대면 각 게임의 첫 화면 조각을 미리 받는다 (바꾸자마자 "불러오는 중"이 깜빡이지 않게)
    <nav className="game-switcher" aria-label="게임 선택" ref={nav} onPointerEnter={preloadFirstScreens} onFocus={preloadFirstScreens}>
      {order.map((slug) => {
        const extra = extraGame(slug)
        const short = extra ? extra.short : GUIDES[slug as GameSlug].short
        const label = extra ? extra.label : (games.find((game) => game.slug === slug)?.label ?? short)
        const fresh = slug !== selected && (news[slug] ?? 0) > 0
        return (
          <button
            key={slug}
            type="button"
            className="game-tab"
            data-game={slug}
            aria-pressed={selected === slug}
            aria-label={fresh ? `${label}, 새 소식` : label}
            disabled={disabled && selected !== slug}
            onClick={() => onSelect(slug)}
          >
            {/* 휴대폰에서는 줄임 이름을 보여 준다 (예: 붕괴: 스타레일 → 스타레일) */}
            <span className="name-full" aria-hidden="true">
              {label}
            </span>
            <span className="name-short" aria-hidden="true">
              {short}
            </span>
            {fresh && <span className="news-dot" aria-hidden="true" />}
          </button>
        )
      })}
    </nav>
  )
}
