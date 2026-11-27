import { useCallback, useEffect, useState } from 'react'

/**
 * 밝은·어두운 화면. html[data-theme]으로 정하고 styles.css가 그 값으로 색을 바꾼다.
 * 첫 화면이 깜빡이지 않도록 index.html의 스크립트가 그리기 전에 먼저 정해 둔다 (같은 규칙).
 */
export type Theme = 'light' | 'dark'

const STORAGE_KEY = 'warpluck.theme'
/** 주소창·상태 표시줄 색: 화면 바탕색(styles.css의 --bg)과 같다. index.html의 스크립트도 같은 값을 쓴다 */
const BAR_COLOR: Record<Theme, string> = { dark: '#111318', light: '#f3efe5' }
const LIGHT_QUERY = '(prefers-color-scheme: light)'

function stored(): Theme | null {
  try {
    const value = localStorage.getItem(STORAGE_KEY)
    return value === 'light' || value === 'dark' ? value : null
  } catch {
    return null
  }
}

const system = (): Theme => (window.matchMedia?.(LIGHT_QUERY).matches ? 'light' : 'dark')

function current(): Theme {
  const value = document.documentElement.dataset.theme
  return value === 'light' || value === 'dark' ? value : (stored() ?? system())
}

/** 고른 적이 없으면 OS 설정을 따라가고, 버튼으로 고르면 그 값을 기억한다 */
export function useTheme(): [Theme, () => void] {
  const [theme, setTheme] = useState<Theme>(current)

  useEffect(() => {
    document.documentElement.dataset.theme = theme
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', BAR_COLOR[theme])
  }, [theme])

  useEffect(() => {
    const media = window.matchMedia?.(LIGHT_QUERY)
    if (!media) return
    const follow = () => {
      if (!stored()) setTheme(system())
    }
    media.addEventListener('change', follow)
    return () => media.removeEventListener('change', follow)
  }, [])

  const toggle = useCallback(() => {
    setTheme((previous) => {
      const next = previous === 'dark' ? 'light' : 'dark'
      try {
        localStorage.setItem(STORAGE_KEY, next)
      } catch {
        // 저장소를 못 쓰면 이번 방문 동안만 바뀐다
      }
      return next
    })
  }, [])

  return [theme, toggle]
}
