import type { Theme } from '../theme'

interface Props {
  theme: Theme
  onToggle: () => void
}

/** 누르면 바뀔 화면을 글자로 보여준다 (보이는 글자가 곧 버튼 이름이 되게 aria-label을 따로 두지 않는다) */
export function ThemeToggle({ theme, onToggle }: Props) {
  const toLight = theme === 'dark'
  return (
    <button type="button" className="text-button theme-toggle" onClick={onToggle}>
      {toLight ? '밝게 보기' : '어둡게 보기'}
    </button>
  )
}
