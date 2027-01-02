import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react'
import { extraGame, GUIDES } from '../games'
import type { GameInfo, GameSlug, SiteGame } from '../types'
import { preloadFirstScreens } from '../panels'

interface Props {
  games: GameInfo[]
  /** 고를 수 있는 게임 (순서대로) */
  order: SiteGame[]
  selected: SiteGame
  disabled: boolean
  onSelect: (game: SiteGame) => void
  /** 게임마다 안 본 새 소식 수 (리딤코드·쿠폰, 특별방송, 림버스 우편 보상) */
  news?: Partial<Record<SiteGame, number>>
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
 * 사이드바의 게임 고르기 (펼침 목록). 본문 위 게임 탭과 같은 동작이라, 어느 쪽으로 바꿔도 사이드바 메뉴와 탭이 함께 바뀐다.
 * 게임마다 안 본 새 소식이 있으면 목록에 "새 소식"을 붙이고, 닫혀 있을 때는 다른 게임에 새 소식이 있다는 점을 찍는다.
 * 기본 select로는 꼬리표를 꾸밀 수 없어서 버튼과 listbox로 만들었다 (방향키·Home·End·Enter·Esc, 바깥을 누르면 닫힌다)
 */
export function GameSelect({ games, order, selected, disabled, onSelect, news = {} }: Props) {
  const phone = usePhone()
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState<SiteGame>(selected)
  const root = useRef<HTMLDivElement>(null)
  const button = useRef<HTMLButtonElement>(null)
  const listbox = useRef<HTMLUListElement>(null)
  const id = useId()
  const labelId = `${id}-label`
  const buttonId = `${id}-button`
  const listId = `${id}-list`
  const optionId = (slug: SiteGame) => `${id}-option-${slug}`

  const fullLabel = (slug: SiteGame) => {
    const extra = extraGame(slug)
    if (extra) return extra.label
    return games.find((game) => game.slug === slug)?.label ?? GUIDES[slug as GameSlug].short
  }
  const shortLabel = (slug: SiteGame) => extraGame(slug)?.short ?? GUIDES[slug as GameSlug].short
  const count = (slug: SiteGame) => news[slug] ?? 0
  const others = order.some((slug) => slug !== selected && count(slug) > 0)

  // 열면 고른 게임에 초점을 둔다 (목록 전체가 하나의 초점, 고른 칸은 aria-activedescendant로 알린다)
  useEffect(() => {
    if (!open) return
    listbox.current?.focus()
    listbox.current?.querySelector<HTMLElement>('[data-active="true"]')?.scrollIntoView({ block: 'nearest' })
  }, [open])

  useEffect(() => {
    if (open) listbox.current?.querySelector<HTMLElement>('[data-active="true"]')?.scrollIntoView({ block: 'nearest' })
  }, [active, open])

  // 바깥을 누르면 닫는다
  useEffect(() => {
    if (!open) return
    const onPointer = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    document.addEventListener('pointerdown', onPointer)
    return () => document.removeEventListener('pointerdown', onPointer)
  }, [open])

  // 막혀 있는 동안(기록을 불러오는 중)에는 닫는다
  useEffect(() => {
    if (disabled) setOpen(false)
  }, [disabled])

  const show = () => {
    setActive(selected)
    setOpen(true)
  }

  const close = (focusButton = true) => {
    setOpen(false)
    if (focusButton) button.current?.focus()
  }

  const choose = (slug: SiteGame) => {
    close()
    if (slug !== selected) onSelect(slug)
  }

  const onButtonKey = (event: KeyboardEvent<HTMLButtonElement>) => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      show()
    }
  }

  const onListKey = (event: KeyboardEvent<HTMLUListElement>) => {
    const index = order.indexOf(active)
    const move = (next: number) => {
      event.preventDefault()
      setActive(order[Math.max(0, Math.min(order.length - 1, next))])
    }
    switch (event.key) {
      case 'ArrowDown':
        move(index + 1)
        break
      case 'ArrowUp':
        move(index - 1)
        break
      case 'Home':
        move(0)
        break
      case 'End':
        move(order.length - 1)
        break
      case 'Enter':
      case ' ':
        event.preventDefault()
        choose(active)
        break
      case 'Escape':
        event.preventDefault()
        close()
        break
      case 'Tab':
        close(false)
        break
      default: {
        // 글자를 누르면 그 글자로 시작하는 다음 게임으로
        if (event.key.length === 1) {
          const start = index + 1
          const found = [...order.slice(start), ...order.slice(0, start)].find((slug) =>
            fullLabel(slug).toLowerCase().startsWith(event.key.toLowerCase()),
          )
          if (found) setActive(found)
        }
      }
    }
  }

  return (
    <div className="game-select" ref={root}>
      <span className="game-select-label" id={labelId}>
        게임
      </span>
      <button
        ref={button}
        id={buttonId}
        type="button"
        className="game-select-button"
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={open ? listId : undefined}
        aria-labelledby={`${labelId} ${buttonId}`}
        disabled={disabled}
        onClick={() => (open ? close() : show())}
        onKeyDown={onButtonKey}
        // 게임을 바꾸려는 것 같으면 각 게임의 첫 화면 조각을 미리 받는다 (바꾸자마자 "불러오는 중"이 깜빡이지 않게)
        onPointerEnter={preloadFirstScreens}
        onFocus={preloadFirstScreens}
      >
        <span className="game-select-value">{phone ? shortLabel(selected) : fullLabel(selected)}</span>
        {others && (
          <>
            <span className="news-dot" aria-hidden="true" />
            <span className="visually-hidden">, 다른 게임에 새 소식</span>
          </>
        )}
        <svg className="game-select-chevron" viewBox="0 0 12 12" width="12" height="12" aria-hidden="true" focusable="false">
          <path d="M2.5 4.5 6 8l3.5-3.5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </button>
      {open && (
        <ul
          ref={listbox}
          id={listId}
          className="game-select-list"
          role="listbox"
          // 낮은 화면에서는 목록이 스크롤 칸이 된다: 키보드로도 닿아야 한다
          tabIndex={0}
          aria-labelledby={labelId}
          aria-activedescendant={optionId(active)}
          onKeyDown={onListKey}
        >
          {order.map((slug) => {
            const n = count(slug)
            return (
              <li
                key={slug}
                id={optionId(slug)}
                role="option"
                className="game-select-option"
                data-game={slug}
                data-active={slug === active}
                aria-selected={slug === selected}
                onPointerMove={() => setActive(slug)}
                onClick={() => choose(slug)}
              >
                <span className="game-select-name">{fullLabel(slug)}</span>
                {n > 0 && (
                  <span className="news-tag">
                    새 소식<span className="visually-hidden"> {n}개</span>
                  </span>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </div>
  )
}
