import type { Theme } from '../theme'

interface Props {
  theme: Theme
  onToggle: () => void
}

/** 지금 화면의 반대쪽 아이콘을 보여준다 (누르면 그 화면으로 바뀐다) */
export function ThemeToggle({ theme, onToggle }: Props) {
  const toLight = theme === 'dark'
  const label = toLight ? '밝은 화면으로 바꾸기' : '어두운 화면으로 바꾸기'
  return (
    <button type="button" className="icon-button theme-toggle" onClick={onToggle} aria-label={label} title={label}>
      {toLight ? (
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="12" cy="12" r="4.2" />
          <path d="M12 2.5v2.2M12 19.3v2.2M2.5 12h2.2M19.3 12h2.2M5.3 5.3l1.6 1.6M17.1 17.1l1.6 1.6M5.3 18.7l1.6-1.6M17.1 6.9l1.6-1.6" />
        </svg>
      ) : (
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M20.2 14.6A8.4 8.4 0 0 1 9.4 3.8a8.4 8.4 0 1 0 10.8 10.8Z" />
        </svg>
      )}
    </button>
  )
}
