import { useEffect, useState } from 'react'
import type { GameSlug, SiteGame } from './types'

/**
 * 캐릭터·무기 아이콘. public/icons/{게임}/{item_id}.webp 와 찾기용 index.json은 tools/icons/build_icons.py로 만든다.
 * 기록에 item_id가 있으면 그걸로, 없으면(원신 API, 블루 아카이브 신규 학생) 이름으로 찾는다.
 */
export interface IconIndex {
  ids: Set<string>
  names: Map<string, string>
}

const ROOT = `${import.meta.env.BASE_URL}icons`
const loaded = new Map<SiteGame, Promise<IconIndex | null>>()

/** 대소문자·띄어쓰기·문장부호를 무시한다. build_icons.py의 normalize와 같아야 한다 */
export const normalizeName = (name: string) =>
  name.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '')

/** 젠레스 뱅부(item_id 5xxxx)인지. 뱅부는 아이콘 자료가 없어서 공통 뱅부 그림으로 보여준다 */
export const isBangboo = (game: GameSlug, itemId: string | null) => game === 'zzz' && !!itemId && /^5\d{4}$/.test(itemId)

/** 체험용 기록의 "[샘플] 진" 같은 머리말을 뗀다 */
export const displayName = (name: string) => name.replace(/^\[[^\]]*\]\s*/, '')

function load(game: SiteGame): Promise<IconIndex | null> {
  let pending = loaded.get(game)
  if (!pending) {
    pending = fetch(`${ROOT}/${game}/index.json`)
      .then((response) => (response.ok ? response.json() : Promise.reject(new Error(String(response.status)))))
      .then((data: { ids: string[]; names: Record<string, string> }) => ({
        ids: new Set(data.ids),
        names: new Map(Object.entries(data.names)),
      }))
      .catch(() => {
        // 아이콘이 없어도 기록은 보여준다. 다음에 다시 열면 또 시도한다
        loaded.delete(game)
        return null
      })
    loaded.set(game, pending)
  }
  return pending
}

/**
 * 게임의 아이콘 목록. 받는 중이거나 못 받으면 null (그동안은 글자 아이콘을 보여준다).
 * needed가 false면 받지 않는다: 결과를 보지 않고 떠나는 첫 방문에서 목록(게임마다 수십 KB)을 아낀다
 */
export function useIconIndex(game: SiteGame, needed: boolean): IconIndex | null {
  const [state, setState] = useState<{ game: SiteGame; index: IconIndex | null } | null>(null)
  useEffect(() => {
    if (!needed) return
    let alive = true
    load(game).then((index) => {
      if (alive) setState({ game, index })
    })
    return () => {
      alive = false
    }
  }, [game, needed])
  return state?.game === game ? state.index : null
}

export function iconUrl(index: IconIndex | null, game: SiteGame, itemId: string | null, name: string | null): string | null {
  if (!index) return null
  let id = itemId && index.ids.has(itemId) ? itemId : undefined
  if (!id && name) id = index.names.get(normalizeName(displayName(name)))
  return id ? `${ROOT}/${game}/${id}.webp` : null
}
