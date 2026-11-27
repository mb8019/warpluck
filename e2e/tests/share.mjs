// 결과 공유 카드 테스트. 쓰는 법: node tests/share.mjs <base>
import { createRequire } from 'node:module'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'wl-share-'))
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const out = (name) => new URL(`../out/share-${name}`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))

async function run(name, fn, options = {}) {
  const context = await browser.newContext({
    viewport: { width: 1280, height: 900 },
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    acceptDownloads: true,
    ...options,
  })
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

/** 샘플 결과를 띄운다 */
async function sample(page, game) {
  await page.goto(`${BASE}/#${game}`, { waitUntil: 'networkidle' })
  await page
    .getByRole('tab', { name: '샘플 체험' })
    .click()
    .catch(async () => {
      await page.getByText('샘플 체험').first().click()
    })
  await page.getByRole('button', { name: /샘플/ }).last().click()
  await page.locator('.results').waitFor({ timeout: 20000 })
}

/**
 * 미리 보기 그림을 PNG 바이트와 크기, 색 가짓수로 읽는다.
 * 바이트는 "그림 저장"으로 내려받은 파일에서 읽는다: 화면 안에서 blob: 주소를 fetch로 읽는 것은 사이트의 CSP(connect-src 'self')가 막는다
 */
const readPreview = async (page) => {
  const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '그림 저장' }).click()])
  const bytes = fs.readFileSync(await download.path())
  const seen = await page.evaluate(async () => {
    const img = document.querySelector('.share-preview')
    await img.decode()
    const canvas = new OffscreenCanvas(img.naturalWidth, img.naturalHeight)
    const ctx = canvas.getContext('2d')
    ctx.drawImage(img, 0, 0)
    const colors = new Set()
    for (let y = 5; y < img.naturalHeight; y += 25)
      for (let x = 5; x < img.naturalWidth; x += 25) colors.add(ctx.getImageData(x, y, 1, 1).data.slice(0, 3).join(','))
    const px = (x, y) => [...ctx.getImageData(x, y, 1, 1).data.slice(0, 3)]
    return {
      width: img.naturalWidth,
      height: img.naturalHeight,
      colors: colors.size,
      corner: px(600, 300),
      band: px(600, 4),
      alt: img.alt,
      blob: img.src.startsWith('blob:'),
    }
  })
  const png = bytes.subarray(1, 4).toString() === 'PNG'
  return {
    type: png && seen.blob ? 'image/png' : 'unknown',
    size: bytes.length,
    head: [...bytes.subarray(0, 8)],
    ...seen,
    base64: bytes.toString('base64'),
    file: download.suggestedFilename(),
  }
}

for (const [label, game, options] of [
  ['pc-light', 'starrail', { colorScheme: 'light' }],
  ['pc-dark', 'genshin', { colorScheme: 'dark' }],
  ['phone-dark', 'zzz', { ...devices['iPhone 13'], colorScheme: 'dark' }],
]) {
  await run(
    `${label}: makes a 1200x630 PNG card from the sample result`,
    async (page, context) => {
      await sample(page, game)
      const card = page.locator('.share-card')
      await card.scrollIntoViewIfNeeded()
      await card.getByRole('button', { name: '카드 만들기' }).click()
      await page.locator('.share-preview').waitFor({ timeout: 15000 })
      const p = await readPreview(page)
      expect(p.type === 'image/png' && p.head.join(',') === '137,80,78,71,13,10,26,10', `not a PNG: ${p.type} ${p.head}`)
      expect(p.width === 1200 && p.height === 630, `size ${p.width}x${p.height}`)
      expect(p.colors > 12, `card looks blank: ${p.colors} colours`)
      // 바탕색은 지금 테마를 따른다
      const dark = label.includes('dark')
      const lum = (p.corner[0] + p.corner[1] + p.corner[2]) / 3
      expect(dark ? lum < 90 : lum > 180, `background ${p.corner} for ${label}`)
      expect(p.alt.includes('상위') && p.alt.includes('운 분석 결과 카드') && !/UID|\d{9}/.test(p.alt), `alt: ${p.alt}`)
      fs.writeFileSync(out(`${label}.png`), Buffer.from(p.base64, 'base64'))
      // 저장
      const [download] = await Promise.all([page.waitForEvent('download'), card.getByRole('button', { name: '그림 저장' }).click()])
      const name = download.suggestedFilename()
      expect(new RegExp(`^warpluck-${game}-\\d{4}-\\d{2}-\\d{2}\\.png$`).test(name), `file name ${name}`)
      const file = path.join(tmp, `${label}-${name}`)
      await download.saveAs(file)
      expect(fs.statSync(file).size === p.size, 'saved file differs from the preview')
      await card.getByText(`${name} 파일로 저장했어요`).waitFor()
      // 화면
      const box = await page.locator('.share-preview').boundingBox()
      const limit = await page.evaluate(() => Math.min(window.innerWidth, screen.width))
      expect(box.x >= 0 && box.x + box.width <= limit + 1, `preview wider than the screen: ${JSON.stringify(box)}`)
      expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
      await page.evaluate(axeSource)
      const v = await page.evaluate(async () => (await window.axe.run(document)).violations.map((x) => `${x.id}:${x.nodes.length}`))
      expect(v.length === 0, `axe ${v}`)
      await card.screenshot({ path: out(`${label}-section.png`) })
      return `${Math.round(p.size / 1024)} KB, ${p.colors} colours`
    },
    options,
  )
}

await run('copy puts the picture on the clipboard, remake keeps working', async (page, context) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: new URL(BASE).origin })
  await sample(page, 'wuwa')
  const card = page.locator('.share-card')
  await card.getByRole('button', { name: '카드 만들기' }).click()
  await page.locator('.share-preview').waitFor({ timeout: 15000 })
  const first = await page.locator('.share-preview').getAttribute('src')
  const copy = card.getByRole('button', { name: '그림 복사' })
  // 결과는 화면을 떠나기 전에 적어 둔다
  let outcome = 'copy not offered in this browser'
  if (await copy.count()) {
    await copy.click()
    await card.getByText(/그림을 복사했어요|복사하지 못했어요/).waitFor()
    const note = await card.locator('.hint').innerText()
    if (note.includes('복사했어요')) {
      const types = await page.evaluate(async () => (await navigator.clipboard.read()).flatMap((item) => item.types))
      expect(types.includes('image/png'), `clipboard types ${types}`)
      outcome = 'copied: the clipboard holds image/png'
    } else {
      outcome = 'copy was offered but the browser refused it'
    }
  }
  await card.getByRole('button', { name: '다시 만들기' }).click()
  await page.waitForFunction((old) => document.querySelector('.share-preview')?.src !== old, first, { timeout: 15000 })
  // 게임을 바꾸면 카드는 사라진다 (결과가 없으니)
  await page.locator('.game-select-button').click()
  await page.getByRole('option', { name: /원신/ }).click()
  await page.waitForTimeout(300)
  expect((await page.locator('.share-card').count()) === 0, 'card stays after leaving the result')
  return outcome
})

await run('a UID result never puts the UID on the card', async (page) => {
  // 서버에 저장한 UID가 없으니 응답을 흉내 낸다: 샘플 분석 결과에 UID를 붙인 것
  const demo = await (await page.request.get(`${BASE}/api/games/starrail/demo?seed=3`)).json()
  await page.route('**/api/games/starrail/players/800123456', (route) =>
    route.fulfill({
      json: { profile: null, report: { ...demo, uid: '800123456' }, updatedAt: '2026-11-20T03:00:00Z', recordCount: demo.recordCount, linked: [] },
    }),
  )
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page
    .getByRole('tab', { name: /UID/ })
    .click()
    .catch(async () => {
      await page.getByText('UID로 보기').first().click()
    })
  await page.locator('#uid-input').fill('800123456')
  await page.locator('form button.primary').click()
  await page.locator('.results').waitFor({ timeout: 20000 })
  expect((await page.locator('.summary').innerText()).includes('800123456'), 'the page itself should show the UID')
  const card = page.locator('.share-card')
  await card.getByRole('button', { name: '카드 만들기' }).click()
  await page.locator('.share-preview').waitFor({ timeout: 15000 })
  const alt = await page.locator('.share-preview').getAttribute('alt')
  expect(!alt.includes('800123456') && !alt.includes('UID'), `alt has the UID: ${alt}`)
  expect(!(await card.innerText()).includes('800123456'), 'card section shows the UID')
  const p = await readPreview(page)
  fs.writeFileSync(out('uid-result.png'), Buffer.from(p.base64, 'base64'))
  return 'no UID in the card text'
})

await browser.close()
fs.rmSync(tmp, { recursive: true, force: true })
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
