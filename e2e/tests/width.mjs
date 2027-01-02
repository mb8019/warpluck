// 아주 좁은 화면(320), 폭이 좁은 휴대폰(360), iPhone 13(390)에서 화면마다 가로로 넘치는지. 쓰는 법: node tests/width.mjs <base> [route...]
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const HOYO = ['genshin', 'starrail', 'zzz', 'wuwa']
const routes =
  process.argv.length > 3
    ? process.argv.slice(3)
    : [
        ...HOYO.flatMap((g) => [`#${g}`, `#${g}/records`, `#${g}/compare`, `#${g}/plan`, `#${g}/codes`, `#${g}/broadcasts`]),
        '#bluearchive',
        '#bluearchive/futures',
        '#starrail/income',
        '#wuwa/income',
        '#genshin/income',
        '#zzz/income',
        '#silverpalace/income',
        '#bluearchive/plan',
        '#bluearchive/codes',
        '#bluearchive/broadcasts',
        '#ggst',
        '#ggst/news',
        '#limbus',
        '#limbus/futures',
        '#eternalreturn',
        '#eternalreturn/broadcasts',
        '#silverpalace',
        '#silverpalace/plan',
        '#silverpalace/codes',
        '#silverpalace/broadcasts',
        '#trickcal/codes',
        '#trickcal/plan',
        '#lostark/news',
        '#lostark/broadcasts',
        '#maplestory',
        '#maplestory/starluck',
        '#maplestory/meso',
        '#maplestory/party',
        '#maplestory/news',
        '#maplestory/broadcasts',
        '#starrail/checklist',
        '#starrail/updates',
        '#starrail/privacy',
        '#starrail/account',
        '#starrail/today',
      ]
const browser = await chromium.launch()
let bad = 0
// 320은 화면을 400%로 키운 PC와 같은 폭이다 (WCAG 1.4.10 리플로)
const WIDTHS = [
  ['320', { viewport: { width: 320, height: 640 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true }],
  ['360', { viewport: { width: 360, height: 740 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true }],
  ['390', devices['iPhone 13']],
]
for (const [name, opts] of WIDTHS) {
  const context = await browser.newContext({ ...opts, locale: 'ko-KR', timezoneId: 'Asia/Seoul' })
  const page = await context.newPage()
  for (const route of routes) {
    await page.goto(`${BASE}/${route}`, { waitUntil: 'networkidle' })
    await page.waitForTimeout(250)
    const info = await page.evaluate(() => {
      const limit = Math.min(window.innerWidth, screen.width)
      const over = Math.max(document.documentElement.scrollWidth, window.innerWidth) - limit
      const wide = [...document.querySelectorAll('body *')]
        .filter((el) => {
          const r = el.getBoundingClientRect()
          return r.width > 0 && r.right > limit + 1 && getComputedStyle(el).position !== 'fixed'
        })
        .slice(0, 3)
        .map((el) => `${el.tagName.toLowerCase()}.${String(el.className).split(' ')[0]}(${Math.round(el.getBoundingClientRect().right)})`)
      return { over, wide, hash: location.hash }
    })
    if (info.over > 1) {
      bad++
      console.log(`OVER ${name} ${route} +${info.over}px ${info.wide.join(' ')}`)
    }
  }
  await context.close()
}
await browser.close()
console.log(`\nSUMMARY ${bad} overflowing of ${routes.length * WIDTHS.length}`)
process.exit(bad ? 1 : 0)
