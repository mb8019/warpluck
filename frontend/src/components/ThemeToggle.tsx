import type { Theme } from '../theme'

interface Props {
  theme: Theme
  onToggle: () => void
}

/** 누르면 바뀔 화면을 글자로 보여준다 (보이는 글자가 곧 버튼 이름이 되게 aria-label을 따로 두지 않는다).
 *  휴대폰 머리글에서는 글자를 화면 밖에 두고(이름으로는 남는다) 해·달 그림만 보인다 */
export function ThemeToggle({ theme, onToggle }: Props) {
  const toLight = theme === 'dark'
  return (
    <button type="button" className="text-button theme-toggle" onClick={onToggle}>
      <svg className="theme-icon" viewBox="0 0 20 20" width="20" height="20" aria-hidden="true" focusable="false">
        {toLight ? (
          <g fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round">
            <circle cx="10" cy="10" r="3.6" />
            <path d="M10 1.8v2.1M10 16.1v2.1M1.8 10h2.1M16.1 10h2.1M4.2 4.2l1.5 1.5M14.3 14.3l1.5 1.5M4.2 15.8l1.5-1.5M14.3 5.7l1.5-1.5" />
          </g>
        ) : (
          <path d="M16.5 12.6A7 7 0 0 1 7.4 3.5a7 7 0 1 0 9.1 9.1Z" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" />
        )}
      </svg>
      <span className="theme-text">{toLight ? '밝게 보기' : '어둡게 보기'}</span>
    </button>
  )
}
