import { GAME_ORDER, GUIDES } from '../games'
import type { GameInfo, GameSlug } from '../types'

interface Props {
  games: GameInfo[]
  selected: GameSlug
  disabled: boolean
  onSelect: (game: GameSlug) => void
  /** 이 게임들만 보여 준다 (리딤코드는 호요버스 세 게임) */
  only?: GameSlug[]
}

export function GameSwitcher({ games, selected, disabled, onSelect, only }: Props) {
  return (
    <nav className="game-switcher" aria-label="게임 선택">
      {GAME_ORDER.filter((slug) => !only || only.includes(slug)).map((slug) => {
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
            {/* 휴대폰에서는 줄임 이름을 보여 준다 (예: 붕괴: 스타레일 → 스타레일) */}
            <span className="name-full" aria-hidden="true">
              {label}
            </span>
            <span className="name-short" aria-hidden="true">
              {GUIDES[slug].short}
            </span>
          </button>
        )
      })}
    </nav>
  )
}
