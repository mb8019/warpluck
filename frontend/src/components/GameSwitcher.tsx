import { GAME_ORDER, GUIDES } from '../games'
import type { GameInfo, GameSlug } from '../types'

interface Props {
  games: GameInfo[]
  selected: GameSlug
  disabled: boolean
  onSelect: (game: GameSlug) => void
}

export function GameSwitcher({ games, selected, disabled, onSelect }: Props) {
  return (
    <nav className="game-switcher" aria-label="게임 선택">
      {GAME_ORDER.map((slug) => {
        const info = games.find((game) => game.slug === slug)
        return (
          <button
            key={slug}
            type="button"
            className="game-tab"
            data-game={slug}
            aria-pressed={selected === slug}
            disabled={disabled && selected !== slug}
            onClick={() => onSelect(slug)}
          >
            <span className="game-dot" aria-hidden="true" />
            <span className="game-name">{info?.label ?? GUIDES[slug].short}</span>
            <span className="game-term">{info ? `${info.pullTerm} · ${info.topRarityLabel}` : ''}</span>
          </button>
        )
      })}
    </nav>
  )
}
