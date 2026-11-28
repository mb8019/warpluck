// 기록 통계: 달별 막대 차트, 눈에 띄는 기록, 표, 파일로 내보내기(CSV), 결산 카드.
// 쓰는 법: node tests/stats.mjs <base>
import { createRequire } from 'node:module'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'wl-stats-'))
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const out = (name) => new URL(`../out/stats-${name}`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
const number = (text) => Number(String(text).replace(/[^\d.-]/g, ''))

async function run(name, fn, options = {}) {
  const context = await browser.newContext({
    viewport: { width: 1280, height: 900 },
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    acceptDownloads: true,
    ...options,
  })
  // 결과가 나올 때마다 묻는 AI 코멘트는 여기서 보는 것이 아니고 1분에 10번까지만 받아 주므로, 서버에 묻지 않고 바로 답한다
  await context.route('**/api/comment', (route) => route.fulfill({ json: { text: '테스트 코멘트', source: 'template' } }))
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 700)}`)
    await page.screenshot({ path: out(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}.png`), fullPage: true }).catch(() => {})
  }
  await context.close()
}

/** 기록 화면에서 샘플 결과를 띄운다 */
async function sample(page, game) {
  await page.goto(`${BASE}/#${game}/records`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: '샘플 체험' }).click()
  await page.getByRole('button', { name: /샘플/ }).last().click()
  await page.locator('.record-stats').waitFor({ timeout: 20000 })
}

/**
 * 여러 해에 걸친 스타레일 기록 파일(SRGF)을 만든다: 2024년 3월 ~ 2026년 11월, 2025년 8월은 한 번도 안 뽑은 달.
 * 이름 하나는 엑셀 수식처럼 생겼다 (내보낸 파일에서 수식으로 읽히면 안 된다)
 */
function longFile() {
  let seed = 4242
  const rand = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff
  const pad = (n) => String(n).padStart(2, '0')
  const list = []
  const months = {}
  let id = 1600000000000000000n
  const pity = { 11: 0, 12: 0, 1: 0 }
  const four = { 11: 0, 12: 0, 1: 0 }
  let tops = 0
  for (let year = 2024; year <= 2026; year++) {
    for (let month = 1; month <= 12; month++) {
      if ((year === 2024 && month < 3) || (year === 2026 && month > 11) || (year === 2025 && month === 8)) continue
      const pulls = 10 + Math.floor(rand() * 70) + (month === 12 ? 60 : 0)
      months[`${year}-${pad(month)}`] = pulls
      for (let i = 0; i < pulls; i++) {
        const type = rand() < 0.65 ? 11 : rand() < 0.6 ? 12 : 1
        pity[type]++
        four[type]++
        let [rank, itemId, name, itemType] = [3, '20000', '무료 광추', '광추']
        if (pity[type] >= 60 + Math.floor(rand() * 20)) {
          tops++
          rank = 5
          const lost = type !== 1 && rand() < 0.4
          ;[itemId, name, itemType] =
            type === 1
              ? ['1004', '웰트', '캐릭터']
              : lost
                ? ['1003', '히메코', '캐릭터']
                : type === 12
                  ? ['23026', '찬란하게 빛나는 밤', '광추']
                  : [['1310', '1308', '1212', '1309'][tops % 4], ['반디', '아케론', '경류', '로빈'][tops % 4], '캐릭터']
          pity[type] = 0
        } else if (four[type] >= 10 || rand() < 0.05) {
          rank = 4
          ;[itemId, name, itemType] = [['1001', '1002', '1009'][i % 3], ['Mar. 7th', '단항', '아스타'][i % 3], '캐릭터']
          four[type] = 0
        }
        const time = `${year}-${pad(month)}-${pad(1 + Math.floor((i / pulls) * 27))} ${pad(8 + (i % 12))}:${pad(i % 60)}:${pad((i * 7) % 60)}`
        list.push({ gacha_id: '2077', gacha_type: String(type), item_id: itemId, count: '1', time, name, lang: 'ko-kr', item_type: itemType, rank_type: String(rank), id: String(++id) })
      }
    }
  }
  list.findLast((record) => record.rank_type === '4').name = '=HYPERLINK("http://example.invalid","눌러 보세요")'
  const file = path.join(tmp, 'srgf-long.json')
  const info = { uid: '800000001', lang: 'ko-kr', region_time_zone: 8, export_timestamp: 1795000000, export_app: 'test', export_app_version: '1', srgf_version: 'v1.0' }
  fs.writeFileSync(file, JSON.stringify({ info, list }))
  return { file, months, total: list.length, tops }
}

async function upload(page, file) {
  await page.goto(`${BASE}/#starrail/records`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: /파일/ }).click()
  await page.locator('input[type="file"]').setInputFiles(file)
  await page
    .getByRole('button', { name: /불러오기|분석하기|가져오기/ })
    .first()
    .click()
  await page.locator('.record-stats').waitFor({ timeout: 30000 })
}

/** 화면의 통계를 읽는다 */
const read = (page) =>
  page.evaluate(() => {
    const stats = document.querySelector('.record-stats')
    const tiles = Object.fromEntries([...stats.querySelectorAll('.stat-tiles > div')].map((tile) => [tile.querySelector('dt').textContent.trim(), tile.querySelector('dd').textContent.trim()]))
    const rows = [...stats.querySelectorAll('.stats-table tbody tr')].map((row) => [...row.children].map((cell) => cell.textContent.trim()))
    const scroll = stats.querySelector('.mc-scroll')
    return {
      tiles,
      rows,
      head: [...stats.querySelectorAll('.stats-table thead th')].map((cell) => cell.textContent.trim()),
      columns: stats.querySelectorAll('.mc-column').length,
      bars: [...stats.querySelectorAll('.mc-bar')].map((bar) => bar.getBoundingClientRect().height),
      barWidth: Math.max(...[...stats.querySelectorAll('.mc-bar')].map((bar) => bar.getBoundingClientRect().width)),
      chips: [...stats.querySelectorAll('.chip')].map((chip) => [chip.textContent.trim(), chip.getAttribute('aria-pressed')]),
      intro: stats.querySelector('.history-head p').textContent,
      scroll: scroll ? [scroll.scrollLeft, scroll.scrollWidth, scroll.clientWidth] : null,
      recap: document.querySelector('.recap-card h2')?.textContent ?? null,
    }
  })

const download = async (page, button) => {
  const [file] = await Promise.all([page.waitForEvent('download'), button.click()])
  return { name: file.suggestedFilename(), text: fs.readFileSync(await file.path(), 'utf8'), bytes: fs.readFileSync(await file.path()) }
}

/** CSV 한 줄을 칸으로 나눈다 (따옴표 안의 쉼표와 겹따옴표를 살핀다) */
const cells = (line) => {
  const found = []
  let cell = ''
  let quoted = false
  for (let i = 0; i < line.length; i++) {
    const ch = line[i]
    if (quoted && ch === '"' && line[i + 1] === '"') (cell += '"'), i++
    else if (ch === '"') quoted = !quoted
    else if (ch === ',' && !quoted) found.push(cell), (cell = '')
    else cell += ch
  }
  return [...found, cell]
}

for (const [label, game, options] of [
  ['pc-light', 'starrail', { colorScheme: 'light' }],
  ['phone-dark', 'zzz', { ...devices['iPhone 13'], colorScheme: 'dark' }],
]) {
  await run(
    `${label}: the sample shows monthly bars, highlights and a matching table`,
    async (page) => {
      await sample(page, game)
      const stats = page.locator('.record-stats')
      await stats.scrollIntoViewIfNeeded()
      const seen = await read(page)
      expect(seen.columns >= 5, `only ${seen.columns} months in the sample`)
      expect(seen.rows.length === seen.columns, `table rows ${seen.rows.length} vs bars ${seen.columns}`)
      const total = number(Object.entries(seen.tiles).find(([name]) => name.startsWith('총'))[1])
      const summed = seen.rows.reduce((sum, row) => sum + number(row[1]), 0)
      expect(total > 0 && total === summed, `total ${total} vs table sum ${summed}`)
      // 배너별 칸을 더하면 그 달의 수
      for (const row of seen.rows) expect(row.slice(4).reduce((sum, cell) => sum + number(cell), 0) === number(row[1]), `banner columns of ${row[0]}: ${row}`)
      // 막대: 굵기는 24px까지, 가장 많이 뽑은 달이 가장 높다
      expect(seen.barWidth <= 24.5, `bar ${seen.barWidth}px wide`)
      const oldestFirst = [...seen.rows].reverse()
      const peak = oldestFirst.reduce((best, row, index) => (number(row[1]) > number(oldestFirst[best][1]) ? index : best), 0)
      expect(seen.bars[peak] === Math.max(...seen.bars), `tallest bar is not the busiest month (${oldestFirst[peak][0]})`)
      expect(seen.tiles['가장 많이 뽑은 달'].startsWith(oldestFirst[peak][0]), `busiest tile ${seen.tiles['가장 많이 뽑은 달']} vs ${oldestFirst[peak][0]}`)
      // 막대에 올리면(휴대폰은 누르면) 그 달의 숫자가 나온다
      const plot = page.locator('.mc-plot')
      await plot.scrollIntoViewIfNeeded()
      const box = await plot.boundingBox()
      const index = Math.min(seen.columns - 1, Math.floor(seen.columns * 0.6))
      const x = box.x + ((index + 0.5) / seen.columns) * box.width
      if (label.startsWith('phone')) await page.touchscreen.tap(x, box.y + box.height * 0.8)
      else await page.mouse.move(x, box.y + box.height * 0.8)
      const tip = (await page.locator('.mc-tip').innerText({ timeout: 3000 })).replace(/\s+/g, ' ')
      expect(tip.startsWith(oldestFirst[index][0]) && tip.includes(`${oldestFirst[index][1]}회`), `tip "${tip}" for ${oldestFirst[index]}`)
      const tipBox = await page.locator('.mc-tip').boundingBox()
      const limit = await page.evaluate(() => Math.min(window.innerWidth, screen.width))
      expect(tipBox.x >= 0 && tipBox.x + tipBox.width <= limit + 1, `tip outside the screen ${JSON.stringify(tipBox)}`)
      await page.locator('.month-chart').screenshot({ path: out(`${label}-chart.png`) })
      expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
      await page.locator('.stats-table summary').click()
      await page.evaluate(axeSource)
      const v = await page.evaluate(async () => (await window.axe.run(document)).violations.map((x) => `${x.id}:${x.nodes.length}`))
      expect(v.length === 0, `axe ${v}`)
      await stats.screenshot({ path: out(`${label}.png`) })
      return `${seen.columns} months, ${total} pulls, tip "${tip}"`
    },
    options,
  )
}

await run('keyboard: arrow keys walk through the months and say them', async (page) => {
  await sample(page, 'genshin')
  const seen = await read(page)
  const oldestFirst = [...seen.rows].reverse()
  await page.locator('.mc-plot').focus()
  await page.keyboard.press('ArrowLeft')
  const last = (await page.locator('.mc-tip').innerText()).replace(/\s+/g, ' ')
  expect(last.startsWith(oldestFirst.at(-1)[0]), `first arrow should show the latest month: ${last}`)
  await page.keyboard.press('ArrowLeft')
  const before = (await page.locator('.mc-tip').innerText()).replace(/\s+/g, ' ')
  expect(before.startsWith(oldestFirst.at(-2)[0]), `second arrow: ${before}`)
  const spoken = await page.locator('.month-chart [aria-live]').innerText()
  expect(spoken.startsWith(`${oldestFirst.at(-2)[0]}: ${oldestFirst.at(-2)[1]}회`), `spoken "${spoken}"`)
  await page.keyboard.press('Home')
  const first = (await page.locator('.mc-tip').innerText()).replace(/\s+/g, ' ')
  expect(first.startsWith(oldestFirst[0][0]), `Home: ${first}`)
  await page.keyboard.press('ArrowLeft')
  expect((await page.locator('.mc-tip').innerText()).replace(/\s+/g, ' ') === first, 'left of the first month should stay')
  await page.keyboard.press('End')
  expect((await page.locator('.mc-tip').innerText()).replace(/\s+/g, ' ') === last, 'End should go to the latest month')
  await page.keyboard.press('Tab')
  expect((await page.locator('.mc-tip').count()) === 0, 'the tip should go away when focus leaves')
  return `${last} ← ${before}`
})

const long = longFile()

await run('a multi-year file: year filter, an empty month, exports without account details', async (page) => {
  await upload(page, long.file)
  const stats = page.locator('.record-stats')
  const all = await read(page)
  expect(all.columns === 33, `months from 2024-03 to 2026-11 should be 33, got ${all.columns}`)
  expect(JSON.stringify(all.chips.map(([text]) => text)) === JSON.stringify(['전체', '2026년', '2025년', '2024년']), `chips ${JSON.stringify(all.chips)}`)
  expect(number(all.tiles['총 워프']) === long.total, `total ${all.tiles['총 워프']} vs ${long.total}`)
  expect(number(all.tiles['5성']) === long.tops, `five stars ${all.tiles['5성']} vs ${long.tops}`)
  expect(all.intro.includes('2024년 3월부터 2026년 11월까지 33개월'), all.intro)
  expect('운이 가장 좋았던 배너' in all.tiles, `no banner luck tile: ${Object.keys(all.tiles)}`)
  expect(all.recap === '2026년 결산 카드', `recap for the whole range: ${all.recap}`)

  await stats.getByRole('button', { name: '2025년' }).click()
  const year = await read(page)
  expect(year.columns === 12 && year.rows.length === 12, `2025 should have 12 months, got ${year.columns}`)
  const expected = Object.entries(long.months).filter(([month]) => month.startsWith('2025'))
  const sum = expected.reduce((total, [, pulls]) => total + pulls, 0)
  expect(number(year.tiles['총 워프']) === sum, `2025 total ${year.tiles['총 워프']} vs ${sum}`)
  // 한 번도 안 뽑은 달도 0으로 자리를 지킨다
  const august = year.rows.find((row) => row[0] === '2025년 8월')
  expect(august && number(august[1]) === 0, `August 2025 row: ${august}`)
  expect(year.bars[7] === 0, `August 2025 bar is ${year.bars[7]}px tall`)
  expect(!('운이 가장 좋았던 배너' in year.tiles), 'banner luck is for the whole range only')
  expect(year.recap === '2025년 결산 카드', `recap title ${year.recap}`)

  // 달별 통계 파일
  const months = await download(page, stats.getByRole('button', { name: /달별 통계 내려받기/ }))
  expect(/^warpluck-starrail-months-2025-\d{4}-\d{2}-\d{2}\.csv$/.test(months.name), `file name ${months.name}`)
  expect(months.bytes[0] === 0xef && months.bytes[1] === 0xbb && months.bytes[2] === 0xbf, 'no BOM: Excel would garble Korean')
  const lines = months.text.replace(/^﻿/, '').trimEnd().split('\r\n')
  expect(lines.length === 13, `months csv has ${lines.length} lines`)
  expect(lines[0].startsWith('달,워프 수,5성,4성,'), `header ${lines[0]}`)
  for (const [month, pulls] of expected) {
    const line = lines.find((row) => row.startsWith(`${month},`))
    expect(line && number(cells(line)[1]) === pulls, `${month}: ${line} vs ${pulls}`)
  }
  expect(lines.some((row) => row.startsWith('2025-08,0,0,0')), 'the empty month is missing from the file')
  await stats.getByText(`${months.name} 파일로 저장했어요`).waitFor()

  // 기록 파일: 전체 범위, 수식처럼 생긴 이름은 글자로
  await stats.getByRole('button', { name: '전체' }).click()
  const records = await download(page, stats.getByRole('button', { name: /기록 내려받기/ }))
  expect(/^warpluck-starrail-records-all-\d{4}-\d{2}-\d{2}\.csv$/.test(records.name), `file name ${records.name}`)
  const recordLines = records.text.replace(/^﻿/, '').trimEnd().split('\r\n')
  expect(recordLines[0] === '시간 (게임 서버 시간),배너,등급,이름,종류,몇 번째 워프,횟수가 정확한지,픽업', `header ${recordLines[0]}`)
  const five = recordLines.filter((row) => cells(row)[2] === '5성')
  expect(five.length === long.tops, `five-star rows ${five.length} vs ${long.tops}`)
  const times = recordLines.slice(1).map((row) => cells(row)[0])
  expect(JSON.stringify(times) === JSON.stringify([...times].sort()), 'records are not oldest first')
  const formula = recordLines.find((row) => row.includes('HYPERLINK'))
  expect(formula && cells(formula)[3].startsWith(`'=HYPERLINK(`), `formula cell: ${formula}`)
  for (const file of [months, records]) expect(!/800000001|80\*+001|authkey/i.test(file.text), `${file.name} has account details`)
  return `${long.total} pulls, 2025: ${sum}, files ${months.name}, ${records.name}`
})

await run(
  'phone: many months scroll sideways inside the chart, starting at the latest',
  async (page) => {
    await upload(page, long.file)
    await page.locator('.mc-scroll').scrollIntoViewIfNeeded()
    const seen = await read(page)
    const [left, scrollWidth, clientWidth] = seen.scroll
    expect(scrollWidth > clientWidth, `33 months should not fit in ${clientWidth}px (content ${scrollWidth}px)`)
    expect(Math.abs(left + clientWidth - scrollWidth) <= 2, `chart should start at the right end: ${seen.scroll}`)
    expect((await overflow(page)) <= 0, `page overflow ${await overflow(page)}`)
    // 보이는 막대를 누르면 그 달
    const box = await page.locator('.mc-scroll').boundingBox()
    await page.touchscreen.tap(box.x + box.width - 30, box.y + box.height - 60)
    const tip = (await page.locator('.mc-tip').innerText({ timeout: 3000 })).replace(/\s+/g, ' ')
    expect(/^2026년 (9|10|11)월/.test(tip), `tip near the right end: ${tip}`)
    await page.locator('.month-chart').screenshot({ path: out('phone-long.png') })
    return `${clientWidth}px of ${scrollWidth}px, ${tip}`
  },
  { ...devices['iPhone SE'], colorScheme: 'light' },
)

for (const [label, options] of [
  ['pc-dark', { colorScheme: 'dark' }],
  ['phone-light', { ...devices['iPhone 13'], colorScheme: 'light' }],
]) {
  await run(
    `${label}: the recap card is a 1200x630 PNG for the chosen year`,
    async (page) => {
      await upload(page, long.file)
      await page.locator('.record-stats').getByRole('button', { name: '2025년' }).click()
      const card = page.locator('.recap-card')
      await card.scrollIntoViewIfNeeded()
      await card.getByRole('button', { name: '카드 만들기' }).click()
      const preview = card.locator('.share-preview')
      await preview.waitFor({ timeout: 20000 })
      const [file] = await Promise.all([page.waitForEvent('download'), card.getByRole('button', { name: '그림 저장' }).click()])
      const bytes = fs.readFileSync(await file.path())
      expect([...bytes.subarray(0, 8)].join(',') === '137,80,78,71,13,10,26,10', 'not a PNG')
      expect(bytes.readUInt32BE(16) === 1200 && bytes.readUInt32BE(20) === 630, `size ${bytes.readUInt32BE(16)}x${bytes.readUInt32BE(20)}`)
      expect(file.suggestedFilename() === 'warpluck-starrail-2025-recap.png', `file name ${file.suggestedFilename()}`)
      const seen = await preview.evaluate(async (img) => {
        await img.decode()
        const canvas = new OffscreenCanvas(img.naturalWidth, img.naturalHeight)
        const ctx = canvas.getContext('2d')
        ctx.drawImage(img, 0, 0)
        const colors = new Set()
        for (let y = 5; y < img.naturalHeight; y += 25) for (let x = 5; x < img.naturalWidth; x += 25) colors.add(ctx.getImageData(x, y, 1, 1).data.slice(0, 3).join(','))
        // 달별 막대가 그려지는 띠에서 바탕과 다른 색이 있는지
        const base = [...ctx.getImageData(600, 610, 1, 1).data.slice(0, 3)]
        let bars = 0
        for (let x = 60; x < 690; x += 4) {
          const [r, g, b] = ctx.getImageData(x, 416, 1, 1).data
          if (Math.abs(r - base[0]) + Math.abs(g - base[1]) + Math.abs(b - base[2]) > 60) bars++
        }
        return { colors: colors.size, base, bars, alt: img.alt }
      })
      expect(seen.colors > 12, `card looks blank: ${seen.colors} colours`)
      expect(seen.bars > 20, `no monthly bars on the card (${seen.bars})`)
      const lum = (seen.base[0] + seen.base[1] + seen.base[2]) / 3
      expect(label.includes('dark') ? lum < 90 : lum > 180, `background ${seen.base} for ${label}`)
      expect(seen.alt.includes('2025년 워프 결산') && !/UID|\d{9}/.test(seen.alt), `alt: ${seen.alt}`)
      fs.writeFileSync(out(`${label}-recap.png`), bytes)
      const box = await preview.boundingBox()
      const limit = await page.evaluate(() => Math.min(window.innerWidth, screen.width))
      expect(box.x >= 0 && box.x + box.width <= limit + 1, `preview wider than the screen: ${JSON.stringify(box)}`)
      // 다른 해를 고르면 만들어 둔 카드는 버린다
      await page.locator('.record-stats').getByRole('button', { name: '2024년' }).click()
      expect((await page.locator('.recap-card h2').innerText()) === '2024년 결산 카드', 'the card title did not follow the year')
      expect((await page.locator('.recap-card .share-preview').count()) === 0, 'the old card is still shown for another year')
      await page.evaluate(axeSource)
      const v = await page.evaluate(async () => (await window.axe.run(document)).violations.map((x) => `${x.id}:${x.nodes.length}`))
      expect(v.length === 0, `axe ${v}`)
      return `${Math.round(bytes.length / 1024)} KB, ${seen.colors} colours`
    },
    options,
  )
}

for (const [label, change] of [
  ['without the monthly counts (an older server)', (report) => delete report.months],
  ['with null instead of the monthly counts', (report) => (report.months = null)],
  [
    'with broken monthly counts',
    (report) =>
      (report.months = [null, 7, { month: '1999-01', pulls: 5 }, { month: '2026-13', pulls: 5 }, { month: '2026-11', pulls: -3, topCount: 'x', byBanner: null }, { pulls: 9 }, { month: '2026-10', pulls: 12.7, topCount: 1, secondCount: 2, byBanner: { STANDARD: 'many' } }]),
  ],
]) {
  await run(`a response ${label} still shows the records`, async (page) => {
    await page.route('**/api/games/*/demo*', async (route) => {
      const response = await route.fetch()
      const report = await response.json()
      change(report)
      await route.fulfill({ response, json: report })
    })
    await page.goto(`${BASE}/#starrail/records`, { waitUntil: 'networkidle' })
    await page.getByRole('tab', { name: '샘플 체험' }).click()
    await page.getByRole('button', { name: /샘플/ }).last().click()
    await page.locator('.history').waitFor({ timeout: 20000 })
    const text = await page.locator('main').innerText()
    expect(!/undefined|NaN|Infinity|\[object/.test(text), `broken text: ${text.match(/.{20}(undefined|NaN|Infinity|\[object).{20}/s)?.[0]}`)
    expect((await page.locator('.crash').count()) === 0, 'the page crashed')
    const seen = await read(page)
    if (label.includes('broken')) {
      // 믿을 수 있는 달만 남는다: 2026년 10월(12회)과 11월(0회)
      expect(seen.columns === 2 && number(seen.tiles['총 워프']) === 12, `kept ${seen.columns} months, total ${seen.tiles['총 워프']}`)
    } else {
      expect(seen.columns === 0 && number(seen.tiles['총 워프']) > 0, `columns ${seen.columns}, total ${seen.tiles['총 워프']}`)
      expect((await page.getByRole('button', { name: /달별 통계 내려받기/ }).count()) === 0, 'months export offered without months')
      expect((await page.getByRole('button', { name: /기록 내려받기/ }).count()) === 1, 'records export is missing')
    }
    return `${seen.columns} months`
  })
}

await browser.close()
fs.rmSync(tmp, { recursive: true, force: true })
const failed = results.filter(([ok]) => !ok)
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
