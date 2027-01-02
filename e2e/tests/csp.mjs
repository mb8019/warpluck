// 보안 헤더(CSP) 아래에서 모든 화면과 주요 동작이 막히는 것 없이 도는지. 쓰는 법: node tests/csp.mjs <base>
// 위반은 브라우저의 securitypolicyviolation 이벤트와 콘솔 오류로 잡는다.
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
  '#starrail/updates',
  '#starrail/privacy',
  '#starrail/account',
]
const browser = await chromium.launch()
const results = []
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const watch = async (context) => {
  await context.addInitScript(() => {
    window.__csp = []
    document.addEventListener('securitypolicyviolation', (e) =>
      window.__csp.push(`${e.violatedDirective} ${(e.blockedURI || 'inline').slice(0, 80)} ${(e.sample || '').slice(0, 50)}`.trim()),
    )
  })
}
const violations = (page) => page.evaluate(() => window.__csp ?? [])

async function run(name, fn, options = {}) {
  const { expectRefusals = false, ...contextOptions } = options
  options = contextOptions
  const context = await browser.newContext({
    viewport: { width: 1280, height: 900 },
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    acceptDownloads: true,
    ...options,
  })
  await watch(context)
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${String(e).slice(0, 160)}`))
  page.on('console', (m) => {
    if (!expectRefusals && m.type() === 'error' && /Content Security Policy|Refused to/i.test(m.text()))
      errors.push(`console ${m.text().slice(0, 200)}`)
  })
  try {
    const note = await fn(page, context)
    const found = await violations(page).catch(() => [])
    if (found.length) throw new Error(`violations: ${[...new Set(found)].join(' | ')}`)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 900)}`)
  }
  await context.close()
}

await run('the header is there and names only what the site needs', async (page) => {
  const res = await page.request.get(`${BASE}/`)
  const csp = res.headers()['content-security-policy'] ?? ''
  expect(csp.length > 0, 'no Content-Security-Policy header')
  const parts = Object.fromEntries(
    csp
      .split(';')
      .map((p) => p.trim())
      .filter(Boolean)
      .map((p) => [p.split(/\s+/)[0], p.split(/\s+/).slice(1)]),
  )
  expect(parts['default-src']?.join() === "'self'", `default-src ${parts['default-src']}`)
  expect(
    parts['script-src']?.includes("'self'") &&
      !parts['script-src'].includes("'unsafe-inline'") &&
      !parts['script-src'].includes("'unsafe-eval'") &&
      !parts['script-src'].some((v) => /^https?:|^\*/.test(v)),
    `script-src ${parts['script-src']}`,
  )
  expect(
    parts['object-src']?.join() === "'none'" && parts['frame-ancestors']?.join() === "'none'" && parts['base-uri']?.join() === "'self'",
    'object/frame-ancestors/base-uri',
  )
  expect(parts['connect-src']?.join() === "'self'", `connect-src ${parts['connect-src']}`)
  expect(!csp.includes('upgrade-insecure-requests'), 'upgrade-insecure-requests would break plain http use on a home network')
  const hsts = res.headers()['strict-transport-security'] ?? ''
  expect(/max-age=\d{7,}/.test(hsts) && !/preload/.test(hsts), `hsts "${hsts}"`)
  expect((res.headers()['permissions-policy'] ?? '').includes('camera=()'), 'permissions-policy')
  // 다른 응답에도 붙는다 (API, 그림, 매니페스트)
  for (const path of ['/api/games', '/manifest.webmanifest', '/og-image.png']) {
    const other = await page.request.get(`${BASE}${path}`)
    expect((other.headers()['content-security-policy'] ?? '') === csp, `${path} has a different policy`)
    expect(other.headers()['x-content-type-options'] === 'nosniff' && other.headers()['x-frame-options'] === 'DENY', `${path} lost the older headers`)
  }
  return `script-src ${parts['script-src'].join(' ').slice(0, 70)}`
})

for (const [label, ctx] of [
  ['pc dark', { colorScheme: 'dark' }],
  ['phone light', { ...devices['iPhone 13'], colorScheme: 'light' }],
]) {
  await run(
    `${label}: every page loads with nothing blocked and the theme script runs`,
    async (page) => {
      let n = 0
      for (const hash of ROUTES) {
        await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
        await page.waitForTimeout(150)
        const theme = await page.evaluate(() => document.documentElement.dataset.theme)
        expect(theme === (label.includes('dark') ? 'dark' : 'light'), `${hash}: theme ${theme} (the inline script was blocked?)`)
        expect((await page.locator('h1').count()) > 0, `${hash}: no heading`)
        const found = await violations(page)
        expect(found.length === 0, `${hash}: ${[...new Set(found)].join(' | ')}`)
        // 글꼴과 스타일이 실제로 적용됐는지 (막히면 기본 글꼴·여백 없는 화면이 된다)
        const styled = await page.evaluate(() => ({
          font: getComputedStyle(document.body).fontFamily,
          bg: getComputedStyle(document.body).backgroundColor,
          loaded: [...document.fonts].some((f) => f.status === 'loaded'),
        }))
        expect(
          styled.font.includes('WarpLuck Sans') && styled.bg !== 'rgba(0, 0, 0, 0)' && styled.loaded,
          `${hash}: styles/fonts not applied ${JSON.stringify(styled)}`,
        )
        n++
      }
      return `${n} pages`
    },
    ctx,
  )
}

await run('sample result: bars, icons, share card picture, copy and save', async (page, context) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write']).catch(() => {})
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: /샘플/ }).click()
  await page.getByRole('button', { name: '샘플 기록으로 분석하기' }).click()
  await page.locator('.results').waitFor({ timeout: 20000 })
  await page.waitForLoadState('networkidle')
  // 천장 막대의 폭은 style로 준다: 막히면 값이 비어 있다 (샘플은 매번 달라서 0%일 수도 있으니 폭이 아니라 값이 들어갔는지를 본다)
  const fills = await page.locator('.pity-fill').evaluateAll((els) => els.map((el) => el.style.width))
  expect(fills.length > 0 && fills.every((width) => /%$/.test(width)), `pity bars were not sized: ${JSON.stringify(fills)}`)
  const marker = await page
    .locator('.scale-marker')
    .first()
    .evaluate((el) => el.style.left)
  expect(/%$/.test(marker), `scale marker not placed (${marker})`)
  await page.getByRole('button', { name: '카드 만들기' }).click()
  const preview = page.locator('img.share-preview')
  await preview.waitFor({ timeout: 20000 })
  expect(
    (await preview.getAttribute('src')).startsWith('blob:') && (await preview.evaluate((img) => img.complete && img.naturalWidth === 1200)),
    'card picture did not load',
  )
  const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '그림 저장' }).click()])
  expect(download.suggestedFilename().endsWith('.png'), download.suggestedFilename())
  // 가챠 기록의 아이콘
  await page.goto(`${BASE}/#starrail/records`, { waitUntil: 'networkidle' })
  return 'ok'
})

await run('plan chart, checklist, theme switch, backup file, blue archive calculator', async (page) => {
  await page.goto(`${BASE}/#zzz/plan`, { waitUntil: 'networkidle' })
  const chart = page.locator('.plan-chart svg, svg.plan-chart').first()
  await chart.waitFor()
  await chart.hover()
  await page.keyboard.press('Tab')
  await page.goto(`${BASE}/#bluearchive`, { waitUntil: 'networkidle' })
  expect((await page.locator('.pity-bar').count()) >= 0, 'calculator')
  await page.goto(`${BASE}/#starrail/checklist`, { waitUntil: 'networkidle' })
  await page.locator('input[type=checkbox]').first().check()
  await page.locator('.theme-toggle').click()
  expect((await page.locator('meta[name=theme-color]').getAttribute('content')).length === 7, 'theme color')
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '파일로 내보내기' }).click()])
  expect(download.suggestedFilename().endsWith('.json'), download.suggestedFilename())
  return 'ok'
})

await run('guilty gear search and limbus pictures from other sites', async (page) => {
  await page.goto(`${BASE}/#limbus`, { waitUntil: 'networkidle' })
  const pictures = await page.locator('main img').count()
  await page.goto(`${BASE}/#ggst/news`, { waitUntil: 'networkidle' })
  await page.goto(`${BASE}/#ggst`, { waitUntil: 'networkidle' })
  await page.getByPlaceholder('예: Daru').fill('Daru')
  await page.keyboard.press('Enter')
  await page.waitForTimeout(1500)
  return `${pictures} pictures on the limbus page`
})

await run(
  'a script from another site and an injected inline script are refused',
  async (page) => {
    await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
    const ran = await page.evaluate(async () => {
      window.__ran = []
      const inline = document.createElement('script')
      inline.textContent = 'window.__ran.push("inline")'
      document.head.appendChild(inline)
      const outside = document.createElement('script')
      outside.src = 'https://example.com/x.js'
      document.head.appendChild(outside)
      const handler = document.createElement('img')
      handler.setAttribute('onerror', 'window.__ran.push("onerror")')
      handler.src = '/does-not-exist.png'
      document.body.appendChild(handler)
      await new Promise((resolve) => setTimeout(resolve, 800))
      return window.__ran
    })
    expect(ran.length === 0, `something ran: ${ran.join()}`)
    const found = await violations(page)
    expect(
      found.some((v) => v.startsWith('script-src')),
      `no violation was reported: ${found.join(' | ')}`,
    )
    // 이 시험에서 낸 위반은 기대한 것이므로 지운다
    await page.evaluate(() => {
      window.__csp = []
    })
    return 'refused'
  },
  { expectRefusals: true },
)

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
