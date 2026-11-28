import { CARD_WIDTH, PAD, cardDate, drawFooter, drawFrame, drawTile, renderCard, type Sheet } from './cardCanvas'
import { josa } from './format'
import { WALLET, type GameGuide } from './games'
import { displayName, iconUrl, type IconIndex } from './icons'
import { highlights, monthRows, topPulls, type MonthRow } from './recordStats'
import type { ShareStat } from './shareCard'
import type { AnalysisReport, GameInfo, PoolReport } from './types'

/**
 * 결산 카드: 한 해의 뽑기 기록을 그림 한 장(1200×630 PNG)으로 만든다. 브라우저 안에서 그리고 서버로 보내지 않는다.
 * UID·기록 URL 같은 계정 정보는 넣지 않는다. 불러온 기록에 있는 달만 센다
 */

/** 그 해에 얻은 최고 등급을 이만큼 보여 준다 */
const MAX_TOPS = 8

export interface RecapData {
  gameLabel: string
  year: string
  /** "2026년 워프 결산" */
  title: string
  demo: boolean
  /** "1,234회" */
  totalText: string
  /** "5월~11월 기록" */
  period: string
  /** "성옥 197,440개어치" */
  worth: string
  stats: ShareStat[]
  /** 1월부터 12월까지 열두 칸 (기록이 없는 달은 0) */
  months: number[]
  topLabel: string
  topCount: number
  tops: { name: string; pityText: string; icon: string | null }[]
  fastest: { name: string; pityText: string } | null
  slowest: { name: string; pityText: string } | null
  site: string
  date: string
}

const monthNumber = (row: MonthRow) => Number(row.month.slice(5, 7))

/** 그 해 기록에서 카드에 넣을 것을 고른다. 그 해의 달별 기록이 없으면 null */
export function recapData(
  game: GameInfo,
  guide: GameGuide,
  report: AnalysisReport,
  pools: PoolReport[],
  icons: IconIndex | null,
  year: string,
  demo: boolean,
  now: Date = new Date(),
): RecapData | null {
  const rows = monthRows(report.months, year)
  if (rows.length === 0) return null
  const found = highlights(pools, rows, guide.topRank, year)
  if (found.pulls === 0) return null
  const tops = topPulls(pools, guide.topRank, year)
  const months = Array.from({ length: 12 }, () => 0)
  for (const row of rows) months[monthNumber(row) - 1] = row.pulls
  const first = monthNumber(rows[0])
  const last = monthNumber(rows[rows.length - 1])
  const wallet = WALLET[game.slug]
  const stats: ShareStat[] = [
    { label: game.topRarityLabel, value: `${found.top}개`, sub: `${guide.secondRarity} ${found.second}개` },
    { label: `평균 ${game.topRarityLabel} 간격`, value: found.averagePity === null ? '–' : `${found.averagePity}회` },
  ]
  if (found.duel) {
    stats.push({
      label: '픽업 승부',
      value: `${found.duel.played}전 ${found.duel.won}승`,
      sub: found.duel.winStreak >= 2 ? `최다 ${found.duel.winStreak}연승` : undefined,
    })
  }
  if (found.busiest) stats.push({ label: `가장 많이 뽑은 달`, value: `${monthNumber(found.busiest)}월`, sub: `${found.busiest.pulls.toLocaleString()}회` })
  const pityText = (pull: { pity: number; pityExact: boolean }) => `${pull.pity}${pull.pityExact ? '' : '+'}회`
  return {
    gameLabel: game.label,
    year,
    title: `${year}년 ${game.pullTerm} 결산`,
    demo,
    totalText: `${found.pulls.toLocaleString()}회`,
    period: first === last ? `${first}월 기록` : `${first}월~${last}월 기록`,
    worth: `${wallet.currency} ${(found.pulls * wallet.perPull).toLocaleString()}개어치`,
    stats,
    months,
    topLabel: game.topRarityLabel,
    topCount: tops.length,
    tops: tops
      .slice(-MAX_TOPS)
      .reverse()
      .map((pull) => ({ name: displayName(pull.name), pityText: pityText(pull), icon: iconUrl(icons, game.slug, pull.itemId, pull.name) })),
    fastest: found.fastest && { name: displayName(found.fastest.name), pityText: pityText(found.fastest) },
    slowest: found.slowest && { name: displayName(found.slowest.name), pityText: pityText(found.slowest) },
    site: window.location.host,
    date: cardDate(now),
  }
}

/** 결산 카드를 그려 PNG로 돌려준다. 캔버스를 쓸 수 없으면 null */
export function renderRecapCard(data: RecapData): Promise<Blob | null> {
  const words = [
    '샘플 결과 얻은 최근 기록 가장 빨리 늦게 없어요 월 0123456789',
    data.gameLabel,
    data.title,
    data.totalText,
    data.period,
    data.worth,
    data.topLabel,
    data.site,
    data.date,
    ...data.stats.flatMap((stat) => [stat.label, stat.value, stat.sub ?? '']),
    ...data.tops.flatMap((pull) => [pull.name, pull.pityText]),
    data.fastest?.name ?? '',
    data.slowest?.name ?? '',
  ]
  return renderCard(
    words,
    data.tops.map((pull) => pull.icon),
    (sheet) => draw(sheet, data),
  )
}

function draw(sheet: Sheet, data: RecapData) {
  const { ctx, colors, images } = sheet
  const { font, text, fit, shrink } = sheet.pen
  drawFrame(sheet, data.gameLabel)

  // 왼쪽: 한 해 동안 뽑은 수
  const left = PAD
  const leftWidth = 640
  const textWidth = 690
  text(`${data.title}${data.demo ? ' · 샘플 결과' : ''}`, left, 152, font(700, 26), colors.muted)
  text(data.totalText, left, 252, shrink(data.totalText, textWidth, 900, 108, 84), colors.accent)
  const sub = `${data.period} · ${data.worth}`
  const subFont = shrink(sub, textWidth, 400, 24, 20)
  text(fit(sub, textWidth), left, 294, subFont, colors.muted)

  // 달별 막대: 1월부터 12월까지. 가장 많이 뽑은 달에만 숫자를 적는다
  const base = 420
  const tallest = 68
  const slot = leftWidth / 12
  const bar = 30
  const most = Math.max(...data.months)
  const peak = data.months.indexOf(most)
  data.months.forEach((pulls, index) => {
    const x = left + index * slot + (slot - bar) / 2
    if (pulls > 0 && most > 0) {
      const height = Math.max(3, Math.round((pulls / most) * tallest))
      ctx.fillStyle = colors.accent
      ctx.beginPath()
      // 위쪽 모서리만 둥글게 (못 그리는 옛 브라우저에서는 네모로)
      if (typeof ctx.roundRect === 'function') ctx.roundRect(x, base - height, bar, height, [3, 3, 0, 0])
      else ctx.rect(x, base - height, bar, height)
      ctx.fill()
      if (index === peak) text(pulls.toLocaleString(), x + bar / 2, base - height - 8, font(700, 18), colors.text, 'center')
    }
    text(`${index + 1}월`, x + bar / 2, base + 24, font(400, 17), colors.muted, 'center')
  })
  ctx.fillStyle = colors.border
  ctx.fillRect(left, base, leftWidth, 2)

  // 오른쪽: 숫자 네 개
  const right = 780
  const rightWidth = CARD_WIDTH - PAD - right
  data.stats.slice(0, 4).forEach((stat, index) => {
    const y = 152 + index * 72
    ctx.font = font(400, 21)
    text(fit(stat.label, rightWidth), right, y, font(400, 21), colors.muted)
    text(stat.value, right, y + 36, font(800, 32), colors.text)
    if (stat.sub) {
      ctx.font = font(800, 32)
      const used = ctx.measureText(stat.value).width
      ctx.font = font(400, 20)
      text(fit(stat.sub, rightWidth - used - 14), right + used + 14, y + 36, font(400, 20), colors.muted)
    }
  })

  // 아래: 그 해에 얻은 최고 등급 (그림, 없으면 이름 첫 글자)
  const stripY = 494
  const tile = 64
  const gap = 12
  if (data.tops.length > 0) {
    const more = data.topCount > data.tops.length ? ` · 최근 ${data.tops.length}개` : ''
    text(`${data.year}년에 얻은 ${data.topLabel}${more}`, left, stripY - 14, font(700, 20), colors.muted)
    data.tops.forEach((pull, index) => {
      const x = left + index * (tile + gap)
      drawTile(sheet, x, stripY, tile, images[index], pull.name)
      text(pull.pityText, x + tile / 2, stripY + tile + 21, font(700, 17), colors.muted, 'center')
    })
  } else {
    text(`${data.year}년 기록에는 ${josa(data.topLabel, '이', '가')} 없어요.`, left, stripY + 30, font(400, 22), colors.muted)
  }

  // 아래 오른쪽: 가장 적은·많은 횟수로 나온 최고 등급
  const records = [
    data.fastest && { label: '가장 빨리', ...data.fastest, color: colors.tones.great },
    data.slowest && { label: '가장 늦게', ...data.slowest, color: colors.tones.bad },
  ].filter((record) => !!record)
  if (records.length > 0) {
    text(`${data.topLabel} 기록`, right, stripY - 14, font(700, 20), colors.muted)
    records.forEach((record, index) => {
      const y = stripY + 22 + index * 34
      text(record.label, right, y, font(400, 20), colors.muted)
      const labelWidth = ctx.measureText(record.label).width + 14
      ctx.font = font(800, 22)
      const used = ctx.measureText(record.pityText).width
      text(record.pityText, CARD_WIDTH - PAD, y, font(800, 22), record.color, 'right')
      ctx.font = font(400, 22)
      text(fit(record.name, rightWidth - labelWidth - used - 14), right + labelWidth, y, font(400, 22), colors.text)
    })
  }

  drawFooter(sheet, data.site, data.date)
}
