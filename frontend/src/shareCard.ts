import { CARD_WIDTH, PAD, cardDate, drawFooter, drawFrame, drawTile, renderCard, type Sheet } from './cardCanvas'
import { displayName, iconUrl, type IconIndex } from './icons'
import { grade, percent, plainLuck, type Tone } from './format'
import type { AnalysisReport, GameInfo } from './types'

/**
 * 결과 공유 카드: 운 분석 결과를 그림 한 장(1200×630 PNG)으로 만든다. 디스코드 같은 곳에 올리기 좋은 크기다.
 * 브라우저 안에서 캔버스로 그린다 (서버로 아무것도 보내지 않는다). UID·기록 URL 같은 계정 정보는 넣지 않는다.
 * 색은 지금 화면의 테마·게임 색(CSS 변수)을 그대로 읽어 쓴다
 */

/** 최근 최고 등급을 이만큼 보여 준다 */
const MAX_RECENT = 8
const MAX_BANNERS = 4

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
    date: cardDate(now),
  }
}

/** 운 분석 결과 카드를 그려 PNG로 돌려준다. 캔버스를 쓸 수 없으면 null */
export function renderShareCard(data: ShareData): Promise<Blob | null> {
  const words = [
    '종합 운 샘플 결과 최근 배너별 회',
    data.gameLabel,
    data.percentText,
    data.gradeLabel,
    data.sentence,
    data.site,
    data.date,
    ...data.stats.flatMap((stat) => [stat.label, stat.value, stat.sub ?? '']),
    ...data.banners.flatMap((banner) => [banner.label, banner.percentText]),
    ...data.recent.map((pull) => pull.name),
  ]
  return renderCard(
    words,
    data.recent.map((pull) => pull.icon),
    (sheet) => draw(sheet, data),
  )
}

function draw(sheet: Sheet, data: ShareData) {
  const { ctx, colors, images } = sheet
  const { font, text, fit, shrink } = sheet.pen
  drawFrame(sheet, data.gameLabel)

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
      drawTile(sheet, x, stripY, tile, images[index], pull.name)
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

  drawFooter(sheet, data.site, data.date)
}
