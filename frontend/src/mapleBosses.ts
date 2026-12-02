/**
 * 메이플스토리 보스의 강렬한 힘의 결정 값 (한국 서버). 넥슨 업데이트 공지의 "기존 가격 → 변경 가격" 표를 이어 붙인 값이다:
 * 2025-04-17, 2025-10-23, 2026-06-18, 2026-09-17, 2026-10-22 공지 (News/Update/768·786·806·813·815). 그 뒤 공지(816)에는 값이 바뀐 것이 없다.
 * 공지에 값이 한 번도 적히지 않은 칸은 null이다 (낮은 일일 보스, 벨로나 하드, 림보·발드릭스 익스트림): 지어내지 않고 화면에서 직접 적게 한다.
 * 발록·카웅은 결정을 주는지부터 공식 글에 없어서 뺐다. 챌린저스 시즌 보스는 결정을 주지 않는다.
 * 한 줄은 "한 번의 처치"다: 같은 줄의 난이도는 처치 횟수를 같이 쓴다(난이도 무관). 자쿰·파풀라투스·매그너스처럼 일일과 주간이 따로인 보스는 두 줄이다.
 * 값이 바뀌는 패치가 나오면 이 표를 고친다 (PRICES_AS_OF도 같이)
 */

export type Period = 'day' | 'week' | 'month'

export interface Tier {
  /** 난이도 이름 */
  name: string
  /** 혼자 잡았을 때의 결정 값 (메소). 공식 글에 값이 없으면 null */
  price: number | null
}

export interface Clear {
  boss: string
  period: Period
  tiers: Tier[]
}

/** 이 표가 어느 공지까지의 값인지 */
export const PRICES_AS_OF = '2026-10-22'

export const CLEARS: Clear[] = [
  { boss: '자쿰', period: 'day', tiers: [{ name: '이지', price: null }, { name: '노멀', price: null }] },
  { boss: '자쿰', period: 'week', tiers: [{ name: '카오스', price: 4_040_000 }] },
  { boss: '혼테일', period: 'day', tiers: [{ name: '이지', price: null }, { name: '노멀', price: null }, { name: '카오스', price: null }] },
  { boss: '파풀라투스', period: 'day', tiers: [{ name: '이지', price: null }, { name: '노멀', price: 1_200_000 }] },
  { boss: '파풀라투스', period: 'week', tiers: [{ name: '카오스', price: 6_550_000 }] },
  { boss: '힐라', period: 'day', tiers: [{ name: '노멀', price: null }, { name: '하드', price: 1_280_000 }] },
  { boss: '피에르', period: 'day', tiers: [{ name: '노멀', price: null }] },
  { boss: '피에르', period: 'week', tiers: [{ name: '카오스', price: 4_080_000 }] },
  { boss: '반반', period: 'day', tiers: [{ name: '노멀', price: null }] },
  { boss: '반반', period: 'week', tiers: [{ name: '카오스', price: 4_070_000 }] },
  { boss: '블러디퀸', period: 'day', tiers: [{ name: '노멀', price: null }] },
  { boss: '블러디퀸', period: 'week', tiers: [{ name: '카오스', price: 4_070_000 }] },
  { boss: '벨룸', period: 'day', tiers: [{ name: '노멀', price: null }] },
  { boss: '벨룸', period: 'week', tiers: [{ name: '카오스', price: 4_640_000 }] },
  { boss: '반레온', period: 'day', tiers: [{ name: '이지', price: null }, { name: '노멀', price: null }, { name: '하드', price: 1_070_000 }] },
  { boss: '아카이럼', period: 'day', tiers: [{ name: '이지', price: null }, { name: '노멀', price: 1_110_000 }] },
  { boss: '매그너스', period: 'day', tiers: [{ name: '이지', price: null }, { name: '노멀', price: 1_160_000 }] },
  { boss: '매그너스', period: 'week', tiers: [{ name: '하드', price: 4_280_000 }] },
  { boss: '핑크빈', period: 'day', tiers: [{ name: '노멀', price: null }, { name: '카오스', price: 1_320_000 }] },
  { boss: '시그너스', period: 'day', tiers: [{ name: '노멀', price: 1_360_000 }] },
  { boss: '스우', period: 'week', tiers: [{ name: '노멀', price: 8_350_000 }, { name: '하드', price: 48_900_000 }, { name: '익스트림', price: 545_000_000 }] },
  { boss: '데미안', period: 'week', tiers: [{ name: '노멀', price: 8_750_000 }, { name: '하드', price: 46_400_000 }] },
  { boss: '가디언 엔젤 슬라임', period: 'week', tiers: [{ name: '노멀', price: 12_700_000 }, { name: '카오스', price: 71_300_000 }] },
  { boss: '루시드', period: 'week', tiers: [{ name: '이지', price: 14_900_000 }, { name: '노멀', price: 17_800_000 }, { name: '하드', price: 59_700_000 }] },
  { boss: '윌', period: 'week', tiers: [{ name: '이지', price: 16_100_000 }, { name: '노멀', price: 20_500_000 }, { name: '하드', price: 73_200_000 }] },
  { boss: '더스크', period: 'week', tiers: [{ name: '노멀', price: 22_000_000 }, { name: '카오스', price: 66_300_000 }] },
  { boss: '진 힐라', period: 'week', tiers: [{ name: '노멀', price: 67_600_000 }, { name: '하드', price: 100_000_000 }] },
  { boss: '친위대장 듄켈', period: 'week', tiers: [{ name: '노멀', price: 23_700_000 }, { name: '하드', price: 89_600_000 }] },
  { boss: '검은 마법사', period: 'month', tiers: [{ name: '하드', price: 465_000_000 }, { name: '익스트림', price: 5_680_000_000 }] },
  { boss: '선택받은 세렌', period: 'week', tiers: [{ name: '노멀', price: 167_000_000 }, { name: '하드', price: 302_000_000 }, { name: '익스트림', price: 1_840_000_000 }] },
  { boss: '감시자 칼로스', period: 'week', tiers: [{ name: '이지', price: 238_000_000 }, { name: '노멀', price: 479_000_000 }, { name: '카오스', price: 1_230_000_000 }, { name: '익스트림', price: 4_104_000_000 }] },
  { boss: '최초의 대적자', period: 'week', tiers: [{ name: '이지', price: 261_000_000 }, { name: '노멀', price: 532_000_000 }, { name: '하드', price: 1_390_000_000 }, { name: '익스트림', price: 4_712_000_000 }] },
  { boss: '카링', period: 'week', tiers: [{ name: '이지', price: 320_000_000 }, { name: '노멀', price: 593_000_000 }, { name: '하드', price: 1_560_000_000 }, { name: '익스트림', price: 4_845_000_000 }] },
  { boss: '벨로나', period: 'week', tiers: [{ name: '이지', price: 396_000_000 }, { name: '노멀', price: 824_000_000 }, { name: '하드', price: null }] },
  { boss: '찬란한 흉성', period: 'week', tiers: [{ name: '노멀', price: 576_000_000 }, { name: '하드', price: 2_678_000_000 }] },
  { boss: '림보', period: 'week', tiers: [{ name: '노멀', price: 995_000_000 }, { name: '하드', price: 2_385_000_000 }, { name: '익스트림', price: null }] },
  { boss: '발드릭스', period: 'week', tiers: [{ name: '노멀', price: 1_320_000_000 }, { name: '하드', price: 3_078_000_000 }, { name: '익스트림', price: null }] },
  { boss: '유피테르', period: 'week', tiers: [{ name: '노멀', price: 1_560_000_000 }, { name: '하드', price: 5_387_000_000 }] },
]

/** 줄의 이름표: 저장할 때 쓴다 (보스 이름과 주기) */
export const clearKey = (clear: Clear) => `${clear.boss}:${clear.period}`
