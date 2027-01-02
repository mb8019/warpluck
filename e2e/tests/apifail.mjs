// 서버가 죽었을 때: 모든 /api 요청이 실패해도(502, 끊김, 깨진 JSON, 아주 느림) 화면이 깨지지 않고 안내를 보여 주는지.
// 쓰는 법: node tests/apifail.mjs <base>
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const HOYO = ['genshin', 'starrail', 'zzz', 'wuwa']
const ROUTES = [
  ...HOYO.flatMap((g) => [`#${g}`, `#${g}/records`, `#${g}/compare`, `#${g}/plan`, `#${g}/codes`, `#${g}/broadcasts`]),
  '#starrail/income',
  '#wuwa/income',
  '#genshin/income',
  '#zzz/income',
  '#silverpalace/income',
  '#bluearchive',
  '#bluearchive/futures',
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
  '#starrail/today',
  '#starrail/checklist',
  '#bluearchive/checklist',
  '#limbus/checklist',
  '#starrail/updates',
  '#starrail/privacy',
  '#starrail/account',
]
const MODES = {
  '502 html': (route) => route.fulfill({ status: 502, contentType: 'text/html', body: '<html><body>502 Bad Gateway</body></html>' }),
  '500 problem': (route) =>
    route.fulfill({ status: 500, contentType: 'application/problem+json', body: JSON.stringify({ title: 'Internal Server Error', status: 500 }) }),
  'connection lost': (route) => route.abort('connectionreset'),
  'broken json': (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '{"codes": [' }),
  'wrong shape': (route) => route.fulfill({ status: 200, contentType: 'application/json', body: 'null' }),
  'empty object': (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '{}' }),
  429: (route) =>
    route.fulfill({
      status: 429,
      contentType: 'application/problem+json',
      body: JSON.stringify({ title: 'Too Many Requests', status: 429, detail: '요청이 너무 많아요.' }),
    }),
}
const browser = await chromium.launch()
let bad = 0
let loads = 0
for (const [mode, handler] of Object.entries(MODES)) {
  const context = await browser.newContext({ ...devices['iPhone 13'], locale: 'ko-KR', timezoneId: 'Asia/Seoul' })
  await context.route('**/api/**', handler)
  for (const hash of ROUTES) {
    const page = await context.newPage()
    const errors = []
    page.on('pageerror', (e) => errors.push(String(e).slice(0, 200)))
    await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle', timeout: 30000 }).catch((e) => errors.push(`goto ${e.message.slice(0, 80)}`))
    await page.waitForTimeout(300)
    const info = await page.evaluate(() => ({
      h1: document.querySelector('h1')?.textContent ?? null,
      empty: document.querySelector('main')?.innerText.trim().length ?? 0,
      text: /\b(undefined|NaN)\b|\[object Object\]|Invalid Date/.test(document.body.innerText),
      over: Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
    }))
    loads++
    const problems = [...errors]
    if (!info.h1) problems.push('no heading (blank screen?)')
    if (info.empty < 20) problems.push(`main is nearly empty (${info.empty} chars)`)
    if (info.text) problems.push('raw undefined/NaN/[object Object] on screen')
    if (info.over > 1) problems.push(`overflow +${info.over}px`)
    if (problems.length) {
      bad++
      console.log(`BAD ${mode} ${hash}: ${problems.join(' | ')}`)
    }
    await page.close()
  }
  await context.close()
}
await browser.close()
console.log(`\nSUMMARY ${bad} bad of ${loads} loads`)
process.exit(bad ? 1 : 0)
