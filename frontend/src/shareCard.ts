import { displayName, iconUrl, type IconIndex } from './icons'
import { grade, percent, plainLuck, type Tone } from './format'
import type { AnalysisReport, GameInfo } from './types'

/**
 * 결과 공유 카드: 운 분석 결과를 그림 한 장(1200×630 PNG)으로 만든다. 디스코드 같은 곳에 올리기 좋은 크기다.
 * 브라우저 안에서 캔버스로 그린다 (서버로 아무것도 보내지 않는다). UID·기록 URL 같은 계정 정보는 넣지 않는다.
 * 색은 지금 화면의 테마·게임 색(CSS 변수)을 그대로 읽어 쓴다
 */

export const CARD_WIDTH = 1200
export const CARD_HEIGHT = 630
const PAD = 56
/** 최근 최고 등급을 이만큼 보여 준다 */
const MAX_RECENT = 8
const MAX_BANNERS = 4
const KST = 'Asia/Seoul'

export interface ShareStat {
  label: string
  value: string
  sub?: string
}

export interface ShareData {
  gameLabel: string
  topLabel: string
  topPercent: number
  percentText: string
  gradeLabel: string
  tone: Tone
  sentence: string
  stats: ShareStat[]
  banners: { label: string; percentText: string; tone: Tone }[]
  recent: { name: string; pity: number; icon: string | null }[]
  /** 샘플 체험 결과인지 (카드에 "샘플 결과"라고 적는다) */
  demo: boolean
  site: string
  date: string
}

/** 분석 결과에서 카드에 넣을 것만 고른다. 종합 운이 없으면(계산할 기록이 없으면) null */
export function shareData(game: GameInfo, report: AnalysisReport, icons: IconIndex | null, demo: boolean, now: Date = new Date()): ShareData | null {
  const overall = report.overall
  if (!overall) return null
  const { label, tone } = grade(overall.topPercent)
  const stats: ShareStat[] = [
    { label: `분석한 ${game.pullTerm}`, value: `${report.recordCount.toLocaleString()}회` },
    { label: game.topRarityLabel, value: `${overall.fiveStarCount}개` },
    {
      label: `평균 ${game.topRarityLabel} 간격`,
      value: overall.averagePity === null ? '–' : `${overall.averagePity}회`,
      sub: `기대 ${overall.expectedAveragePity}회`,
    },
  ]
  // 픽업 승부를 가장 많이 한 배너의 전적
  const duel = report.pools
    .filter((pool) => pool.fiftyFifty && pool.fiftyFifty.played > 0)
    .sort((a, b) => b.fiftyFifty!.played - a.fiftyFifty!.played)[0]
  if (duel?.fiftyFifty) stats.push({ label: '픽업 승부', value: `${duel.fiftyFifty.played}전 ${duel.fiftyFifty.won}승`, sub: duel.label })
  const banners = report.pools
    .filter((pool) => pool.luck)
    .sort((a, b) => b.totalPulls - a.totalPulls)
    .slice(0, MAX_BANNERS)
    .map((pool) => ({ label: pool.label, percentText: percent(pool.luck!.topPercent), tone: grade(pool.luck!.topPercent).tone }))
  const recent = report.pools
    .flatMap((pool) => pool.fiveStars)
    .filter((pull) => pull.name)
    .sort((a, b) => (b.time ?? '').localeCompare(a.time ?? ''))
    .slice(0, MAX_RECENT)
    .map((pull) => ({ name: displayName(pull.name!), pity: pull.pity, icon: iconUrl(icons, game.slug, pull.itemId, pull.name) }))
  return {
    gameLabel: game.label,
    topLabel: game.topRarityLabel,
    topPercent: overall.topPercent,
    percentText: percent(overall.topPercent),
    gradeLabel: label,
    tone,
    sentence: plainLuck(overall.topPercent),
    stats,
    banners,
    recent,
    demo,
    site: window.location.host,
    date: now.toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric', timeZone: KST }),
  }
}

/** 화면에서 읽은 색 */
interface Palette {
  bg: string
  surface: string
  border: string
  text: string
  muted: string
  accent: string
  tones: Record<Tone, string>
  font: string
}

function palette(): Palette {
  const root = getComputedStyle(document.documentElement)
  const read = (name: string, fallback: string) => root.getPropertyValue(name).trim() || fallback
  return {
    bg: read('--bg', '#111318'),
    surface: read('--surface-2', '#20242d'),
    border: read('--border', '#323844'),
    text: read('--text', '#e7e9ee'),
    muted: read('--muted', '#a7adb9'),
    accent: read('--accent', '#9cc8f5'),
    tones: {
      great: read('--great', '#e8c062'),
      good: read('--good', '#7ccb9c'),
      fair: read('--fair', '#9cc8f5'),
      poor: read('--poor', '#f0a868'),
      bad: read('--bad', '#ee8b90'),
    },
    font: getComputedStyle(document.body).fontFamily || 'sans-serif',
  }
}

function loadImage(src: string): Promise<HTMLImageElement | null> {
  return new Promise((resolve) => {
    const image = new Image()
    image.decoding = 'async'
    image.onload = () => resolve(image)
    image.onerror = () => resolve(null)
    image.src = src
  })
}

/** 카드에 쓰는 글자의 글꼴 조각을 미리 받는다 (한글 글꼴은 글자 묶음마다 파일이 나뉘어 있다). 못 받으면 기본 글꼴로 그린다 */
async function loadFonts(font: string, text: string) {
  if (!document.fonts?.load) return
  try {
    await Promise.race([
      Promise.all([400, 700, 900].map((weight) => document.fonts.load(`${weight} 32px ${font}`, text))),
      new Promise((resolve) => window.setTimeout(resolve, 3000)),
    ])
  } catch {
    // 글꼴을 못 받아도 카드는 만든다
  }
}

/** 운 분석 결과 카드를 그려 PNG로 돌려준다. 캔버스를 쓸 수 없으면 null */
export async function renderShareCard(data: ShareData): Promise<Blob | null> {
  const colors = palette()
  const canvas = document.createElement('canvas')
  canvas.width = CARD_WIDTH
  canvas.height = CARD_HEIGHT
  const ctx = canvas.getContext('2d')
  if (!ctx) return null
  const words = [
    '워프럭 뽑기 운 기록부 종합 운 샘플 결과 최근 배너별 회',
    data.gameLabel,
    data.percentText,
    data.gradeLabel,
    data.sentence,
    data.site,
    data.date,
    ...data.stats.flatMap((stat) => [stat.label, stat.value, stat.sub ?? '']),
    ...data.banners.flatMap((banner) => [banner.label, banner.percentText]),
    ...data.recent.map((pull) => pull.name),
  ].join(' ')
  const [images] = await Promise.all([Promise.all(data.recent.map((pull) => (pull.icon ? loadImage(pull.icon) : Promise.resolve(null)))), loadFonts(colors.font, words)])
  draw(ctx, data, colors, images)
  return new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
}

function draw(ctx: CanvasRenderingContext2D, data: ShareData, colors: Palette, images: (HTMLImageElement | null)[]) {
  const font = (weight: number, size: number) => `${weight} ${size}px ${colors.font}`
  const text = (value: string, x: number, y: number, style: string, color: string, align: CanvasTextAlign = 'left') => {
    ctx.font = style
    ctx.fillStyle = color
    ctx.textAlign = align
    ctx.fillText(value, x, y)
  }
  /** 너비를 넘으면 끝을 …으로 줄인다 */
  const fit = (value: string, width: number) => {
    if (ctx.measureText(value).width <= width) return value
    let cut = value
    while (cut.length > 1 && ctx.measureText(`${cut}…`).width > width) cut = cut.slice(0, -1)
    return `${cut}…`
  }
  /** 너비에 들어갈 때까지 글자를 줄인 글꼴 (min보다 작게는 줄이지 않는다) */
  const shrink = (value: string, width: number, weight: number, size: number, min: number) => {
    let current = size
    ctx.font = font(weight, current)
    while (current > min && ctx.measureText(value).width > width) {
      current -= 2
      ctx.font = font(weight, current)
    }
    return font(weight, current)
  }
  ctx.textBaseline = 'alphabetic'
  ctx.fillStyle = colors.bg
  ctx.fillRect(0, 0, CARD_WIDTH, CARD_HEIGHT)
  // 위쪽 게임 색 띠
  ctx.fillStyle = colors.accent
  ctx.fillRect(0, 0, CARD_WIDTH, 10)

  // 머리: 사이트 이름과 게임
  text('워프럭', PAD, 78, font(900, 38), colors.text)
  const brand = ctx.measureText('워프럭').width
  text('뽑기 운 기록부', PAD + brand + 16, 78, font(400, 22), colors.muted)
  text(data.gameLabel, CARD_WIDTH - PAD, 78, font(700, 30), colors.text, 'right')
  ctx.fillStyle = colors.border
  ctx.fillRect(PAD, 104, CARD_WIDTH - PAD * 2, 2)

  // 왼쪽: 큰 숫자
  const left = PAD
  const leftWidth = 640
  /** 큰 숫자와 문장은 오른쪽 숫자 칸 앞까지 쓸 수 있다 */
  const textWidth = 690
  text(`종합 운${data.demo ? ' · 샘플 결과' : ''}`, left, 158, font(700, 26), colors.muted)
  text(data.percentText, left, 272, shrink(data.percentText, textWidth, 900, 124, 96), colors.tones[data.tone])
  text(data.gradeLabel, left, 322, font(800, 34), colors.text)
  const sentence = shrink(data.sentence, textWidth, 400, 24, 20)
  text(fit(data.sentence, textWidth), left, 360, sentence, colors.muted)

  // 눈금: 왼쪽이 운 좋음, 가운데가 평균
  const scaleY = 394
  ctx.fillStyle = colors.border
  ctx.fillRect(left, scaleY, leftWidth, 6)
  ctx.fillStyle = colors.muted
  ctx.fillRect(left + leftWidth / 2 - 1, scaleY - 8, 2, 22)
  ctx.fillStyle = colors.tones[data.tone]
  const marker = left + (Math.min(98, Math.max(2, data.topPercent)) / 100) * leftWidth
  ctx.fillRect(marker - 4, scaleY - 14, 8, 34)
  text('운 좋음', left, scaleY + 42, font(400, 20), colors.muted)
  text('평균', left + leftWidth / 2, scaleY + 42, font(400, 20), colors.muted, 'center')
  text('운 나쁨', left + leftWidth, scaleY + 42, font(400, 20), colors.muted, 'right')

  // 오른쪽: 숫자 네 개
  const right = 780
  const rightWidth = CARD_WIDTH - PAD - right
  data.stats.slice(0, 4).forEach((stat, index) => {
    const y = 158 + index * 76
    ctx.font = font(400, 21)
    text(fit(stat.label, rightWidth), right, y, font(400, 21), colors.muted)
    text(stat.value, right, y + 38, font(800, 34), colors.text)
    if (stat.sub) {
      ctx.font = font(800, 34)
      const used = ctx.measureText(stat.value).width
      ctx.font = font(400, 20)
      text(fit(stat.sub, rightWidth - used - 14), right + used + 14, y + 38, font(400, 20), colors.muted)
    }
  })

  // 아래: 최근 최고 등급 (그림, 없으면 이름 첫 글자)
  const stripY = 504
  const tile = 72
  const gap = 12
  if (data.recent.length > 0) {
    text(`최근 ${data.topLabel}`, left, stripY - 16, font(700, 20), colors.muted)
    data.recent.forEach((pull, index) => {
      const x = left + index * (tile + gap)
      ctx.save()
      ctx.beginPath()
      // 둥근 모서리를 못 그리는 옛 브라우저에서는 네모로
      if (typeof ctx.roundRect === 'function') ctx.roundRect(x, stripY, tile, tile, 6)
      else ctx.rect(x, stripY, tile, tile)
      ctx.clip()
      ctx.fillStyle = colors.surface
      ctx.fillRect(x, stripY, tile, tile)
      const image = images[index]
      if (image) {
        // 정사각형 칸에 가득 차게 (가운데를 맞춘다)
        const scale = Math.max(tile / image.naturalWidth, tile / image.naturalHeight)
        const w = image.naturalWidth * scale
        const h = image.naturalHeight * scale
        ctx.drawImage(image, x + (tile - w) / 2, stripY + (tile - h) / 2, w, h)
      } else {
        text(Array.from(pull.name.trim())[0] ?? '?', x + tile / 2, stripY + tile / 2 + 13, font(800, 36), colors.text, 'center')
      }
      ctx.restore()
      text(`${pull.pity}회`, x + tile / 2, stripY + tile + 22, font(700, 18), colors.muted, 'center')
    })
  }

  // 아래 오른쪽: 배너별 운
  if (data.banners.length > 0) {
    text('배너별', right, stripY - 16, font(700, 20), colors.muted)
    data.banners.slice(0, 3).forEach((banner, index) => {
      const y = stripY + 18 + index * 32
      ctx.font = font(800, 22)
      const used = ctx.measureText(banner.percentText).width
      text(banner.percentText, CARD_WIDTH - PAD, y, font(800, 22), colors.tones[banner.tone], 'right')
      ctx.font = font(400, 22)
      text(fit(banner.label, rightWidth - used - 16), right, y, font(400, 22), colors.text)
    })
  }

  // 맨 아래: 어디서 만든 카드인지
  text(`${data.site} · ${data.date}`, CARD_WIDTH - PAD, CARD_HEIGHT - 16, font(400, 18), colors.muted, 'right')
}
