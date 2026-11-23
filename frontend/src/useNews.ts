import { useEffect, useMemo, useRef, useState } from 'react'
import { fetchNews } from './api'
import type { Page } from './components/Navigation'
import { countNews, kindOfPage, loadSeen, markSeen, saveSeen, withDefaults, type NewsCounts, type Seen } from './news'
import type { NewsSummary, SiteGame } from './types'

/** 새 소식 번호를 다시 받는 간격 */
const REFRESH_MS = 10 * 60 * 1000
/** 화면을 다시 보거나 메뉴를 열 때, 이보다 오래됐으면 새로 받는다 */
const STALE_MS = 60 * 1000

/**
 * 게임별 안 본 새 소식 수. 열 때와 10분마다(창을 다시 볼 때도) 번호를 받고, 지금 보는 화면의 것은 본 것으로 친다
 */
export function useNews(game: SiteGame, page: Page): NewsCounts {
  const [summary, setSummary] = useState<NewsSummary | null>(null)
  const [seen, setSeen] = useState<Seen>(loadSeen)
  const loadedAt = useRef(0)
  const load = useRef<() => void>(() => {})

  useEffect(() => {
    let alive = true
    let controller: AbortController | null = null
    load.current = () => {
      loadedAt.current = Date.now()
      controller?.abort()
      controller = new AbortController()
      fetchNews(controller.signal)
        .then((next) => {
          if (alive) setSummary(next)
        })
        .catch(() => {
          // 받지 못하면 꼬리표 없이 둔다 (다음 확인 때 다시)
        })
    }
    load.current()
    const timer = window.setInterval(() => load.current(), REFRESH_MS)
    const onVisible = () => {
      if (document.visibilityState === 'visible' && Date.now() - loadedAt.current > STALE_MS) load.current()
    }
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      alive = false
      controller?.abort()
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', onVisible)
    }
  }, [])

  // 리딤코드·특별방송 화면을 열면 번호도 새로 받는다 (화면에 보인 것과 꼬리표가 어긋나지 않게)
  useEffect(() => {
    if (kindOfPage(game, page) && Date.now() - loadedAt.current > STALE_MS) load.current()
  }, [game, page])

  useEffect(() => {
    if (!summary) return
    setSeen((before) => {
      let next = withDefaults(summary, before)
      const kind = kindOfPage(game, page)
      if (kind) next = markSeen(summary, next, game, kind)
      return next
    })
  }, [summary, game, page])

  const first = useRef(true)
  useEffect(() => {
    // 처음 읽어 온 그대로면 다시 쓰지 않는다
    if (first.current) {
      first.current = false
      return
    }
    saveSeen(seen)
  }, [seen])

  return useMemo(() => (summary ? countNews(summary, seen) : {}), [summary, seen])
}
