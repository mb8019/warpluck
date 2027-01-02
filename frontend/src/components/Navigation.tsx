import type { SiteGame } from '../types'

export type Page = 'luck' | 'records' | 'compare' | 'plan' | 'income' | 'starforce' | 'starluck' | 'meso' | 'party' | 'codes' | 'futures' | 'broadcasts' | 'today' | 'checklist' | 'updates' | 'privacy' | 'account' | 'news'

/**
 * 게임마다 있는 화면. 블루 아카이브는 기록을 불러올 수 없어서 가챠 기록 대신 미래시가 있고, 코드는 "쿠폰"이라 부른다.
 * 길티기어는 뽑기가 없어서 첫 화면(#ggst)이 전적 검색이고, 공식 공지를 모은 새소식(#ggst/news)이 있다. 림버스 컴퍼니는 기록을 불러올 수 없어서
 * 첫 화면(#limbus)이 최신 소식이고, 발푸르기스의 밤·다가오는 일정(#limbus/futures)이 있다. 이터널 리턴은 쿠폰(#eternalreturn/codes)이
 * 첫 화면이고 특별방송이 있다 (운 분석 화면이 없다: homePage). 메이플스토리는 스타포스 계산(#maplestory/starforce)이 첫 화면이다
 * (뽑기 계획과 다른 화면이라 이름을 따로 둔다: 뽑기 계획의 게임 탭에 섞이지 않는다). 내 강화 기록을 확률과 견주는 스타포스 운 분석(#maplestory/starluck), 보스 결정으로 버는 메소 계획(#maplestory/meso)과
 * 썬데이 메이플·이벤트·점검 소식(#maplestory/news)도 있다. 실버 팰리스는 기록을 불러올 수 없어서
 * 5성이 나온 횟수를 직접 적는 운 분석(#silverpalace)이 첫 화면이고, 뽑기 계획·버전 재화·리딤코드·특별방송이 있다.
 * 트릭컬 리바이브는 쿠폰(#trickcal/codes)이 첫 화면이고, 엘다인 픽업의 뽑기 계획(#trickcal/plan, 지금까지 뽑은 운도 같이)이 있다.
 * 로스트아크는 이벤트·점검·공지를 모은 소식(#lostark/news)이 첫 화면이고 특별방송이 있다.
 * 버전 특별방송이 있는 게임(원신·스타레일·젠레스·명조·블루 아카이브·실버 팰리스)은 특별방송(#게임/broadcasts)이 있다.
 * 뽑기 기록을 불러오는 게임(원신·스타레일·젠레스·명조)과 실버 팰리스에는 뽑기 계획(#게임/plan)이 있다: 지금 스택에서 몇 번 더 뽑으면 픽업을 얻을 확률.
 * 스타레일·명조·원신에는 버전 재화(#게임/income)가 있다: 한 버전 동안 새로 얻을 수 있는 뽑기 재화를 항목마다 더한 것
 */
/** 버전 재화 화면이 있는 게임 (버전마다 모이는 뽑기 재화를 조사해 둔 게임) */
const INCOME_GAMES: readonly SiteGame[] = ['starrail', 'wuwa', 'genshin', 'zzz']

export function pagesOf(game: SiteGame): { page: Page; label: string }[] {
  if (game === 'ggst') {
    return [
      { page: 'luck', label: '전적 검색' },
      { page: 'news', label: '새소식' },
    ]
  }
  if (game === 'limbus') {
    return [
      { page: 'luck', label: '최신 소식' },
      { page: 'futures', label: '발푸밤·일정' },
    ]
  }
  if (game === 'eternalreturn') {
    return [
      { page: 'codes', label: '쿠폰' },
      { page: 'broadcasts', label: '특별방송' },
    ]
  }
  if (game === 'trickcal') {
    return [
      { page: 'codes', label: '쿠폰' },
      { page: 'plan', label: '뽑기 계획' },
    ]
  }
  if (game === 'lostark') {
    return [
      { page: 'news', label: '소식' },
      { page: 'broadcasts', label: '특별방송' },
    ]
  }
  if (game === 'silverpalace') {
    return [
      { page: 'luck', label: '운 분석' },
      { page: 'plan', label: '뽑기 계획' },
      { page: 'income', label: '버전 재화' },
      { page: 'codes', label: '리딤코드' },
      { page: 'broadcasts', label: '특별방송' },
    ]
  }
  if (game === 'maplestory') {
    return [
      { page: 'starforce', label: '스타포스 계산' },
      { page: 'starluck', label: '스타포스 운 분석' },
      { page: 'meso', label: '메소 계획' },
      { page: 'news', label: '소식' },
      { page: 'broadcasts', label: '특별방송' },
    ]
  }
  if (game === 'bluearchive') {
    return [
      { page: 'luck', label: '운 분석' },
      { page: 'futures', label: '미래시' },
      { page: 'plan', label: '청휘석 계획' },
      { page: 'codes', label: '쿠폰' },
      { page: 'broadcasts', label: '특별방송' },
    ]
  }
  return [
    { page: 'luck', label: '운 분석' },
    { page: 'records', label: '가챠 기록' },
    { page: 'compare', label: '운 비교' },
    { page: 'plan', label: '뽑기 계획' },
    ...(INCOME_GAMES.includes(game) ? [{ page: 'income' as const, label: '버전 재화' }] : []),
    { page: 'codes', label: '리딤코드' },
    { page: 'broadcasts', label: '특별방송' },
  ]
}

/** 오늘 한눈에(#게임/today)·일퀘 체크(#게임/checklist)·보스 파티(#게임/party)·업데이트 기록(#게임/updates)·개인정보·안내(#게임/privacy)·내 계정(#게임/account)은 게임과 상관없어서 모든 게임에 있다 (메뉴가 아니라 사이드바 아래 링크) */
export const isGeneralPage = (page: Page) => page === 'today' || page === 'checklist' || page === 'party' || page === 'updates' || page === 'privacy' || page === 'account'

export const hasPage = (game: SiteGame, page: Page) => isGeneralPage(page) || pagesOf(game).some((item) => item.page === page)

/** 게임과 상관없는 화면의 이름 */
const GENERAL_LABELS: Partial<Record<Page, string>> = { today: '오늘 한눈에', checklist: '일퀘 체크', party: '보스 파티', updates: '업데이트 기록', privacy: '개인정보·안내', account: '내 계정' }

/**
 * 브라우저 탭 제목: "리딤코드 · 스타레일 | 워프럭", 게임과 상관없는 화면은 "오늘 한눈에 | 워프럭".
 * 탭을 여러 개 열어 두거나 방문 기록·즐겨찾기에서 찾을 때 어느 화면인지 보이게 한다
 */
export function pageTitle(game: SiteGame, gameName: string, page: Page): string {
  const general = GENERAL_LABELS[page]
  if (general) return `${general} | 워프럭`
  const label = pagesOf(game).find((item) => item.page === page)?.label
  return label ? `${label} · ${gameName} | 워프럭` : '워프럭'
}

/** 게임의 첫 화면 (메뉴의 첫 칸. 대부분 운 분석, 이터널 리턴·트릭컬은 쿠폰, 로스트아크는 소식) */
export const homePage = (game: SiteGame): Page => pagesOf(game)[0]?.page ?? 'luck'

/** 주소: #게임 = 운 분석, #게임/records = 가챠 기록, #게임/compare = 운 비교, #게임/plan = 뽑기 계획(블루 아카이브는 청휘석 계획), #게임/income = 버전 재화(스타레일·명조), #게임/codes = 리딤코드, #게임/broadcasts = 특별방송, #게임/checklist = 일퀘 체크, #게임/party = 보스 파티, #게임/updates = 업데이트 기록, #게임/privacy = 개인정보·안내, #ggst/news = 길티기어 새소식, #bluearchive/futures = 미래시, #limbus/futures = 발푸밤·일정 */
export const pageHash = (game: SiteGame, page: Page) => (page === 'luck' ? `#${game}` : `#${game}/${page}`)

interface Props {
  game: SiteGame
  current: Page
  className: string
  /** 메뉴마다 안 본 새 소식 수 (리딤코드·쿠폰, 특별방송, 림버스 최신 소식) */
  news?: Partial<Record<Page, number>>
}

/** 머리글의 메뉴. 링크라서 뒤로 가기도 된다. 안 본 새 소식이 있는 메뉴에는 "새로"를 붙인다 */
export function PageNav({ game, current, className, news = {} }: Props) {
  return (
    <nav className={className} aria-label="메뉴">
      {pagesOf(game).map(({ page, label }) => {
        const n = page === current ? 0 : (news[page] ?? 0)
        return (
          <a key={page} className="nav-item" href={pageHash(game, page)} aria-current={page === current ? 'page' : undefined}>
            {label}
            {n > 0 && (
              <>
                <span className="news-tag" aria-hidden="true">
                  새로
                </span>
                <span className="visually-hidden">, 새 소식 {n}개</span>
              </>
            )}
          </a>
        )
      })}
    </nav>
  )
}
