// 휴대폰 머리글 메뉴가 "새로" 꼬리표 둘이 붙어도 화면 안에 들어오는지. 쓰는 법: node tests/navfit.mjs <base>
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const browser = await chromium.launch()
let bad = 0
for (const [name, opts] of [
  ['iphone13', devices['iPhone 13']],
  ['small-360', { viewport: { width: 360, height: 740 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true }],
  ['tablet-700', { viewport: { width: 700, height: 900 } }],
]) {
  const context = await browser.newContext({ ...opts, locale: 'ko-KR' })
  await context.route('**/api/news', async (route) => {
    const res = await route.fetch()
    const body = await res.json()
    body.games.starrail.codes = [...(body.games.starrail.codes ?? []), 'E2ENEWCODE']
    body.games.starrail.broadcasts = ['starrail-9.9']
    await route.fulfill({ response: res, json: body })
  })
  const page = await context.newPage()
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.waitForFunction(() => !!localStorage.getItem('warpluck.seen.v1'))
  await page.evaluate(() => {
    const s = JSON.parse(localStorage.getItem('warpluck.seen.v1'))
    s['starrail:codes'] = []
    s['starrail:broadcasts'] = []
    localStorage.setItem('warpluck.seen.v1', JSON.stringify(s))
  })
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.site-nav .news-tag').first().waitFor({ timeout: 5000 })
  const info = await page.evaluate(() => {
    const nav = document.querySelector('.site-nav')
    const items = [...nav.querySelectorAll('.nav-item')].map((a) => {
      const r = a.getBoundingClientRect()
      return [a.textContent.trim().slice(0, 12), Math.round(r.left), Math.round(r.right), Math.round(r.top)]
    })
    return {
      overflow: Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
      width: Math.min(window.innerWidth, screen.width),
      tags: nav.querySelectorAll('.news-tag').length,
      items,
    }
  })
  // 화면 밖으로 나간 칸이 없고, 가로로 넘치지 않아야 한다
  const outsideScreen = info.items.filter(([, left, right]) => left < 0 || right > info.width)
  const ok = info.overflow <= 1 && outsideScreen.length === 0 && info.tags >= 1
  if (!ok) bad++
  console.log(
    `${ok ? 'PASS' : 'FAIL'} ${name} width=${info.width} overflow=${info.overflow} tags=${info.tags} rows=${new Set(info.items.map((item) => item[3])).size}${outsideScreen.length ? ` outside: ${JSON.stringify(outsideScreen)}` : ''}`,
  )
  await page.screenshot({
    path: new URL(`../out/navfit-${name}.png`, import.meta.url).pathname,
    clip: { x: 0, y: 0, width: info.width, height: 130 },
  })
  await context.close()
}
await browser.close()
console.log(`\nSUMMARY ${bad} of 3 screens do not fit`)
process.exit(bad ? 1 : 0)
