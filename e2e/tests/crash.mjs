// 화면을 그리다 오류가 났을 때: 빈 화면 대신 안내가 나오고, 메뉴로 다른 화면에 갈 수 있는지. 쓰는 법: node tests/crash.mjs <base>
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const shot = (name) => new URL(`../out/crash-${name}.png`, import.meta.url).pathname

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  const uncaught = []
  page.on('pageerror', (e) => uncaught.push(String(e).slice(0, 160)))
  try {
    const note = await fn(page, context, uncaught)
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 600)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
// 목록 칸은 있지만 내용이 깨진 응답: 모양 확인은 지나가고 그리다가 오류가 난다
const BROKEN_CODES = { game: 'starrail', supported: true, checkedAt: new Date().toISOString(), stale: false, codes: [null, { code: 5 }] }

for (const [label, ctx] of [
  ['pc light', { colorScheme: 'light' }],
  ['phone dark', { ...devices['iPhone 13'], colorScheme: 'dark' }],
]) {
  await run(
    `${label}: a page that fails to draw shows a notice, the menu still works`,
    async (page, context, uncaught) => {
      await context.route('**/api/games/starrail/codes', (route) => route.fulfill({ json: BROKEN_CODES }))
      await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
      const notice = page.getByRole('alert').filter({ hasText: '화면을 그리지 못했어요' })
      await notice.waitFor()
      expect(await notice.getByRole('button', { name: '새로 고침' }).isVisible(), 'no reload button')
      expect((await notice.innerText()).includes('메뉴에서'), 'no hint about the menu')
      // 메뉴와 게임 고르기는 그대로 있다
      expect((await page.locator('nav a.nav-item').count()) >= 4, 'menu gone')
      expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
      const over = await page.evaluate(
        () => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
      )
      expect(over <= 1, `overflow ${over}`)
      await page.screenshot({ path: shot(label.replace(/ /g, '-')), fullPage: true })
      // 다른 화면으로 가면 다시 그린다
      await page.locator('nav a.nav-item').filter({ hasText: '뽑기 계획' }).first().click()
      await page.locator('h1', { hasText: '뽑기 계획' }).waitFor()
      expect((await page.getByText('화면을 그리지 못했어요').count()) === 0, 'notice stayed after leaving')
      // 돌아오면 (아직 깨진 응답이라) 다시 안내가 나온다: 빈 화면이 되지 않는다
      await page.goBack()
      await notice.waitFor()
      // 새로 고침을 누르면 다시 받는다 (이번에는 멀쩡한 응답)
      await context.unroute('**/api/games/starrail/codes')
      await context.route('**/api/games/starrail/codes', (route) =>
        route.fulfill({
          json: { ...BROKEN_CODES, codes: [{ code: 'STARRAILGIFT', rewards: ['성옥 ×50'], redeemUrl: null, expiresAt: null, noticeUrl: null }] },
        }),
      )
      await notice.getByRole('button', { name: '새로 고침' }).click()
      await page.locator('.code-row').first().waitFor()
      expect((await page.getByText('화면을 그리지 못했어요').count()) === 0, 'notice after reload')
      return 'ok'
    },
    ctx,
  )
}

await run('even when the menu itself cannot draw, the whole screen shows a notice', async (page, context, uncaught) => {
  // 게임 목록이 배열이기는 하지만 내용이 깨졌다
  await context.route('**/api/games', (route) => route.fulfill({ json: [null, { slug: 7 }] }))
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.waitForTimeout(300)
  const h1 = await page.locator('h1').first().innerText()
  const blank = (await page.locator('body').innerText()).trim().length
  expect(blank > 20, `blank screen (${blank} chars)`)
  expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
  await page.screenshot({ path: shot('app'), fullPage: true })
  return `heading: ${h1}`
})

await run('responses that are not what was promised become a message, not raw English errors', async (page, context) => {
  const seen = []
  for (const [body, type] of [
    ['{"codes": [', 'application/json'],
    ['null', 'application/json'],
    ['"text"', 'application/json'],
    ['{}', 'application/json'],
    ['<html>login</html>', 'text/html'],
    ['', 'application/json'],
  ]) {
    await context.unroute('**/api/games/zzz/codes').catch(() => {})
    await context.route('**/api/games/zzz/codes', (route) => route.fulfill({ status: 200, contentType: type, body }))
    await page.goto(`${BASE}/#zzz/codes`, { waitUntil: 'networkidle' })
    await page.reload({ waitUntil: 'networkidle' })
    const alert = page.locator('.codes [role=alert]')
    await alert.waitFor()
    const text = await alert.innerText()
    expect(text === '서버 응답을 읽지 못했어요. 잠시 후 다시 시도해 주세요.', `${JSON.stringify(body)} → "${text}"`)
    expect((await page.getByText('화면을 그리지 못했어요').count()) === 0, `${JSON.stringify(body)} crashed the page`)
    seen.push(body.slice(0, 8))
  }
  return `${seen.length} bodies`
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
