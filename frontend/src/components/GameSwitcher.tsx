import { BLUE_ARCHIVE, GUIDES, SITE_GAME_ORDER } from '../games'
import type { GameInfo, SiteGame } from '../types'

interface Props {
  games: GameInfo[]
  selected: SiteGame
  disabled: boolean
  onSelect: (game: SiteGame) => void
}

export function GameSwitcher({ games, selected, disabled, onSelect }: Props) {
  return (
    <nav className="game-switcher" aria-label="게임 선택">
      {SITE_GAME_ORDER.map((slug) => {
        const short = slug === BLUE_ARCHIVE.slug ? BLUE_ARCHIVE.short : GUIDES[slug].short
        const label = slug === BLUE_ARCHIVE.slug ? BLUE_ARCHIVE.label : (games.find((game) => game.slug === slug)?.label ?? short)
        return (
          <button
            key={slug}
            type="button"
            className="game-tab"
            data-game={slug}
            aria-pressed={selected === slug}
            aria-label={label}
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
          </button>
        )
      })}
    </nav>
  )
}
