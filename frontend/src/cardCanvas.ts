import type { Tone } from './format'

/**
 * 그림 카드(결과 공유 카드, 결산 카드)를 그릴 때 같이 쓰는 것들. 카드는 브라우저 안에서 캔버스로 그리고 서버로 보내지 않는다.
 * 색은 지금 화면의 테마·게임 색(CSS 변수)을 그대로 읽어 쓴다
 */

export const CARD_WIDTH = 1200
export const CARD_HEIGHT = 630
export const PAD = 56
const KST = 'Asia/Seoul'

/** 화면에서 읽은 색 */
export interface Palette {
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

/** 글자를 쓰는 도구 */
export interface Pen {
  font: (weight: number, size: number) => string
  text: (value: string, x: number, y: number, style: string, color: string, align?: CanvasTextAlign) => void
  /** 너비를 넘으면 끝을 …으로 줄인다 (지금 정해 둔 글꼴로 잰다) */
  fit: (value: string, width: number) => string
  /** 너비에 들어갈 때까지 글자를 줄인 글꼴 (min보다 작게는 줄이지 않는다) */
  shrink: (value: string, width: number, weight: number, size: number, min: number) => string
}

function pen(ctx: CanvasRenderingContext2D, colors: Palette): Pen {
  const font = (weight: number, size: number) => `${weight} ${size}px ${colors.font}`
  return {
    font,
    text: (value, x, y, style, color, align = 'left') => {
      ctx.font = style
      ctx.fillStyle = color
      ctx.textAlign = align
      ctx.fillText(value, x, y)
    },
    fit: (value, width) => {
      if (ctx.measureText(value).width <= width) return value
      let cut = value
      while (cut.length > 1 && ctx.measureText(`${cut}…`).width > width) cut = cut.slice(0, -1)
      return `${cut}…`
    },
    shrink: (value, width, weight, size, min) => {
      let current = size
      ctx.font = font(weight, current)
      while (current > min && ctx.measureText(value).width > width) {
        current -= 2
        ctx.font = font(weight, current)
      }
      return font(weight, current)
    },
  }
}

/** 카드를 그리는 쪽에 넘겨주는 것 */
export interface Sheet {
  ctx: CanvasRenderingContext2D
  colors: Palette
  pen: Pen
  /** 부탁한 그림 (못 받은 것은 null) */
  images: (HTMLImageElement | null)[]
}

/** 카드에 적는 오늘 날짜 (한국 시간) */
export const cardDate = (now: Date = new Date()) =>
  now.toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric', timeZone: KST })

/** 저장할 파일 이름에 붙이는 오늘 날짜 (한국 시간, 2026-11-28) */
export const fileDate = (now: Date = new Date()) => now.toLocaleDateString('sv-SE', { timeZone: KST })

/**
 * 카드 한 장을 그려 PNG로 돌려준다. 캔버스를 쓸 수 없으면 null.
 * words는 카드에 쓰는 글자 전부(글꼴을 미리 받는 데 쓴다), icons는 미리 받아 둘 그림 주소
 */
export async function renderCard(words: string[], icons: (string | null)[], paint: (sheet: Sheet) => void): Promise<Blob | null> {
  const colors = palette()
  const canvas = document.createElement('canvas')
  canvas.width = CARD_WIDTH
  canvas.height = CARD_HEIGHT
  const ctx = canvas.getContext('2d')
  if (!ctx) return null
  const [images] = await Promise.all([
    Promise.all(icons.map((icon) => (icon ? loadImage(icon) : Promise.resolve(null)))),
    loadFonts(colors.font, `워프럭 뽑기 운 기록부 ${words.join(' ')}`),
  ])
  ctx.textBaseline = 'alphabetic'
  paint({ ctx, colors, pen: pen(ctx, colors), images })
  return new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
}

/** 바탕, 위쪽 게임 색 띠, 머리(사이트 이름과 게임) */
export function drawFrame({ ctx, colors, pen }: Sheet, gameLabel: string) {
  ctx.fillStyle = colors.bg
  ctx.fillRect(0, 0, CARD_WIDTH, CARD_HEIGHT)
  ctx.fillStyle = colors.accent
  ctx.fillRect(0, 0, CARD_WIDTH, 10)
  pen.text('워프럭', PAD, 78, pen.font(900, 38), colors.text)
  const brand = ctx.measureText('워프럭').width
  pen.text('뽑기 운 기록부', PAD + brand + 16, 78, pen.font(400, 22), colors.muted)
  pen.text(gameLabel, CARD_WIDTH - PAD, 78, pen.font(700, 30), colors.text, 'right')
  ctx.fillStyle = colors.border
  ctx.fillRect(PAD, 104, CARD_WIDTH - PAD * 2, 2)
}

/** 맨 아래 오른쪽: 어디서 언제 만든 카드인지 */
export function drawFooter({ colors, pen }: Sheet, site: string, date: string) {
  pen.text(`${site} · ${date}`, CARD_WIDTH - PAD, CARD_HEIGHT - 16, pen.font(400, 18), colors.muted, 'right')
}

/** 정사각형 칸에 그림을 가득 채워 그린다. 그림이 없으면 이름 첫 글자 */
export function drawTile({ ctx, colors, pen }: Sheet, x: number, y: number, size: number, image: HTMLImageElement | null, name: string) {
  ctx.save()
  ctx.beginPath()
  // 둥근 모서리를 못 그리는 옛 브라우저에서는 네모로
  if (typeof ctx.roundRect === 'function') ctx.roundRect(x, y, size, size, 6)
  else ctx.rect(x, y, size, size)
  ctx.clip()
  ctx.fillStyle = colors.surface
  ctx.fillRect(x, y, size, size)
  if (image) {
    // 가운데를 맞춰 가득 차게
    const scale = Math.max(size / image.naturalWidth, size / image.naturalHeight)
    const w = image.naturalWidth * scale
    const h = image.naturalHeight * scale
    ctx.drawImage(image, x + (size - w) / 2, y + (size - h) / 2, w, h)
  } else {
    pen.text(Array.from(name.trim())[0] ?? '?', x + size / 2, y + size / 2 + Math.round(size * 0.18), pen.font(800, Math.round(size / 2)), colors.text, 'center')
  }
  ctx.restore()
}
