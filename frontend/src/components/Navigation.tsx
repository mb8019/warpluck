import type { GameSlug } from '../types'

export type Page = 'luck' | 'records'

export const PAGES: { page: Page; label: string }[] = [
  { page: 'luck', label: '운 분석' },
  { page: 'records', label: '가챠 기록' },
]

/** 주소: #게임 = 운 분석, #게임/records = 가챠 기록 */
export const pageHash = (game: GameSlug, page: Page) => `#${game}${page === 'records' ? '/records' : ''}`

export function PageIcon({ page }: { page: Page }) {
  return page === 'luck' ? (
    <svg className="nav-icon" viewBox="0 0 24 24" aria-hidden="true">
      <path d="M4 19.5h16M7 16V11M12 16V6.5M17 16v-7" />
    </svg>
  ) : (
    <svg className="nav-icon" viewBox="0 0 24 24" aria-hidden="true">
      <rect x="4" y="4" width="16" height="16" rx="3" />
      <path d="M8 9h8M8 12.5h8M8 16h5" />
    </svg>
  )
}

interface Props {
  game: GameSlug
  current: Page
  className: string
}

/** 사이드바(넓은 화면)와 위쪽 바(좁은 화면)에서 같이 쓰는 메뉴. 링크라서 뒤로 가기도 된다 */
export function PageNav({ game, current, className }: Props) {
  return (
    <nav className={className} aria-label="메뉴">
      {PAGES.map(({ page, label }) => (
        <a key={page} className="nav-item" href={pageHash(game, page)} aria-current={page === current ? 'page' : undefined}>
          <PageIcon page={page} />
          <span>{label}</span>
        </a>
      ))}
    </nav>
  )
}
