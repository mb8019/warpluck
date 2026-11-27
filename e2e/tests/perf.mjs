// 첫 화면 무게 재기: 요청 수, 전송량, 그리는 데 걸린 시간
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const browser = await chromium.launch()
for (const route of ['#starrail', '#starrail/codes', '#bluearchive/futures', '#limbus']) {
  const context = await browser.newContext({ ...devices['iPhone 13'], locale: 'ko-KR' })
  const page = await context.newPage()
  const sizes = {}
  let count = 0
  page.on('response', async (r) => {
    count++
    const type = r.request().resourceType()
    const len = Number((await r.allHeaders().catch(() => ({})))['content-length'] ?? 0)
    sizes[type] = (sizes[type] ?? 0) + len
  })
  const t = Date.now()
  await page.goto(`${BASE}/${route}`, { waitUntil: 'networkidle' })
  const ms = Date.now() - t
  const paint = await page.evaluate(() =>
    performance
      .getEntriesByType('paint')
      .map((p) => `${p.name}=${Math.round(p.startTime)}`)
      .join(' '),
  )
  const total = Object.values(sizes).reduce((a, b) => a + b, 0)
  console.log(
    route,
    `requests=${count}`,
    `kB=${Math.round(total / 1024)}`,
    Object.entries(sizes)
      .map(([k, v]) => `${k}:${Math.round(v / 1024)}`)
      .join(' '),
    `load=${ms}ms`,
    paint,
  )
  await context.close()
}
await browser.close()
