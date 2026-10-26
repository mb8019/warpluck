import type { GameSlug } from '../types'

export type Page = 'luck' | 'records' | 'codes'

export const PAGES: { page: Page; label: string }[] = [
  { page: 'luck', label: '운 분석' },
  { page: 'records', label: '가챠 기록' },
  { page: 'codes', label: '리딤코드' },
]

/** 주소: #게임 = 운 분석, #게임/records = 가챠 기록, #게임/codes = 리딤코드 */
export const pageHash = (game: GameSlug, page: Page) => (page === 'luck' ? `#${game}` : `#${game}/${page}`)

interface Props {
  game: GameSlug
  current: Page
  className: string
}

/** 머리글의 메뉴. 링크라서 뒤로 가기도 된다 */
export function PageNav({ game, current, className }: Props) {
  return (
    <nav className={className} aria-label="메뉴">
      {PAGES.map(({ page, label }) => (
        <a key={page} className="nav-item" href={pageHash(game, page)} aria-current={page === current ? 'page' : undefined}>
          {label}
        </a>
      ))}
    </nav>
  )
}
