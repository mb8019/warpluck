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
        const label = info?.label ?? GUIDES[slug].short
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
            <span className="game-dot" aria-hidden="true" />
            {/* 아주 좁은 화면에서는 줄임 이름을 보여 준다 (예: 붕괴: 스타레일 → 스타레일) */}
            <span className="game-name" aria-hidden="true">
              <span className="name-full">{label}</span>
              <span className="name-short">{GUIDES[slug].short}</span>
            </span>
            <span className="game-term" aria-hidden="true">
              {info ? `${info.pullTerm} · ${info.topRarityLabel}` : ''}
            </span>
          </button>
        )
      })}
    </nav>
  )
}
