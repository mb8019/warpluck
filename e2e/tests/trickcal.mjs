// 트릭컬 리바이브 쿠폰 테스트. 쓰는 법: node tests/trickcal.mjs <base>
// 정해 둔 목록(서버 응답을 흉내 냄)으로 보고, 마지막에 실제 서버 응답의 모양을 본다. 기대하는 글은 게시물의 기한을 손으로 옮긴 것이다
import { createRequire } from 'node:module'
import fs from 'node:fs'
const { chromium } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const shot = (name) => new URL(`../out/trickcal-${name}.png`, import.meta.url).pathname

const REDEEM = 'http://coupon.a.prod.service.trickcal.io'
const POST = 'https://www.youtube.com/post/Ugkx6Sg1L_4qYoJLwbVEM0vwySyQKPLtJ07J'
/** 한국 시간 2027년 1월 2일 오후 1시 */
const NOW = '2027-01-02T04:00:00Z'
const list = (codes, extra = {}) => ({ game: 'trickcal', supported: true, codes, checkedAt: NOW, stale: false, ...extra })
const CODES = list([
  // 게시물: "~1월 14일 10시59분"
  { code: 'NewYearGift', rewards: ['엘리프 2,027개', '크리스마스의 온기 이름 꾸미기'], redeemUrl: REDEEM, expiresAt: '2027-01-14T02:00:00Z', noticeUrl: POST },
  // 게시물에 날짜만: "~1월 26일"
  { code: 'DATEONLY', rewards: [], redeemUrl: REDEEM, expiresAt: '2027-01-27T00:00:00Z', noticeUrl: POST },
  { code: 'NODEADLINE', rewards: ['골드 1개'], redeemUrl: null, expiresAt: null, noticeUrl: null },
])
const AGENDA = {
  generatedAt: NOW,
  items: [
    { id: 'code:trickcal:NewYearGift', game: 'trickcal', kind: 'code-end', title: 'NewYearGift', detail: '엘리프 2,027개', at: '2027-01-14T02:00:00Z', dateOnly: false, tentative: false, page: 'codes', url: null },
  ],
}

async function run(name, fn, options = {}) {
  const { codes = CODES, mock = true, allow = null, ...ctx } = options
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...ctx })
  if (mock) {
    await context.clock.install({ time: new Date(NOW) })
    await context.route('**/api/trickcal/codes', (route) => (typeof codes === 'function' ? codes(route) : route.fulfill({ json: codes })))
    await context.route('**/api/agenda*', (route) => route.fulfill({ json: AGENDA }))
  }
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL/.test(m.text()) && !(allow && allow.test(m.text()))) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push(true)
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push(false)
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 700)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
const row = (page, code) => page.locator('.code-row', { hasText: code })
const open = async (page) => {
  await page.goto(`${BASE}/#trickcal`, { waitUntil: 'networkidle' })
  await page.locator('.codes').waitFor({ timeout: 10000 })
}

await run('the game opens on 쿠폰, can be picked from the list, and other pages fall back to it', async (page) => {
  await open(page)
  expect((await page.locator('h1').innerText()) === '쿠폰', 'h1')
  expect((await page.locator('#codes-title').innerText()) === '트릭컬 리바이브 쿠폰', await page.locator('#codes-title').innerText())
  expect((await page.locator('html').getAttribute('data-game')) === 'trickcal', 'data-game')
  expect((await page.locator('nav a.nav-item').first().innerText()).includes('쿠폰'), 'menu')
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await page.locator('.game-switcher .game-tab[data-game="trickcal"]').click()
  await page.locator('#codes-title', { hasText: '트릭컬' }).waitFor()
  for (const hash of ['#trickcal/luck', '#trickcal/broadcasts', '#trickcal/plan']) {
    await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
    expect((await page.locator('#codes-title').count()) === 1, `${hash} is not the coupon screen`)
  }
})

await run('a coupon row: rewards, the deadline, the official page and the post', async (page) => {
  await open(page)
  const first = row(page, 'NewYearGift')
  expect((await first.locator('.code-value').innerText()) === 'NewYearGift', 'the letter case changed')
  expect((await first.locator('.code-rewards').innerText()) === '엘리프 2,027개 · 크리스마스의 온기 이름 꾸미기', 'rewards')
  expect((await first.locator('.code-expiry').innerText()) === '1월 14일 오전 10:59까지', await first.locator('.code-expiry').innerText())
  const redeem = first.locator('.code-redeem')
  expect((await redeem.innerText()) === '쿠폰 입력' && (await redeem.getAttribute('href')) === REDEEM, 'redeem')
  expect((await redeem.getAttribute('rel')) === 'noreferrer' && (await redeem.getAttribute('target')) === '_blank', 'redeem attributes')
  expect((await first.locator('.code-notice').getAttribute('href')) === POST, 'notice')
  expect((await row(page, 'DATEONLY').locator('.code-expiry').innerText()) === '1월 26일까지', await row(page, 'DATEONLY').locator('.code-expiry').innerText())
  expect((await row(page, 'NODEADLINE').locator('.code-expiry').count()) === 0, 'an unknown deadline is shown')
})

await run('in another time zone the deadline is still Korean time', async (page) => {
  await open(page)
  expect((await row(page, 'NewYearGift').locator('.code-expiry').innerText()) === '1월 14일 오전 10:59까지', 'minute')
  expect((await row(page, 'DATEONLY').locator('.code-expiry').innerText()) === '1월 26일까지', 'day')
}, { timezoneId: 'America/Los_Angeles' })

await run('사용완료 is kept for this game, and hides the deadline on 오늘 한눈에', async (page) => {
  await page.goto(`${BASE}/#trickcal/today`, { waitUntil: 'networkidle' })
  const item = page.locator('.today-item', { hasText: 'NewYearGift' })
  await item.waitFor()
  expect((await item.innerText()).includes('쿠폰 마감') && (await item.innerText()).includes('트릭컬'), await item.innerText())
  await open(page)
  await row(page, 'NewYearGift').locator('input[type=checkbox]').check()
  expect(JSON.stringify(await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.codes.used.v1')))) === '{"trickcal":["NewYearGift"]}', 'stored')
  await page.goto(`${BASE}/#trickcal/today`, { waitUntil: 'networkidle' })
  await page.locator('h1', { hasText: '오늘 한눈에' }).waitFor()
  await page.waitForTimeout(300)
  expect((await page.locator('.today-item', { hasText: 'NewYearGift' }).count()) === 0, 'a used coupon is still listed')
})

await run('readable in both themes, no overflow on a phone', async (page) => {
  for (const theme of ['dark', 'light']) {
    for (const width of [320, 390, 1280]) {
      await page.setViewportSize({ width, height: 800 })
      await page.emulateMedia({ colorScheme: theme })
      // 같은 주소를 다시 여는 것은 새로 읽지 않는다: 빈 쪽을 거쳐 처음부터 연다
      await page.goto('about:blank')
      await open(page)
      expect((await page.locator('html').getAttribute('data-theme')) === theme, `theme ${theme}`)
      expect((await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)) <= 0, `overflow ${theme} ${width}`)
      await page.evaluate(axeSource)
      const found = await page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes[0].html.slice(0, 90)}`))
      expect(found.length === 0, `${theme} ${width}: ${found}`)
      await page.screenshot({ path: shot(`${theme}-${width}`), fullPage: true })
    }
  }
})

await run('no coupons, a list never fetched, an old list, an older server and a broken answer each say so', async (page, context) => {
  const answers = [
    [(route) => route.fulfill({ json: list([]) }), '지금 쓸 수 있는 쿠폰이 없어요'],
    [(route) => route.fulfill({ json: list([], { checkedAt: null }) }), '쿠폰 목록을 받아 오지 못했어요'],
    [(route) => route.fulfill({ json: { ...CODES, stale: true } }), '예전에 받아 둔 목록'],
    [(route) => route.fulfill({ status: 503, json: { detail: '지금은 트릭컬 쿠폰을 볼 수 없어요.' } }), '지금은 트릭컬 쿠폰을 볼 수 없어요.'],
    [(route) => route.fulfill({ status: 404, json: { status: 404 } }), '요청에 실패했어요 (404)'],
    [(route) => route.fulfill({ body: '<html>', contentType: 'text/html' }), '서버 응답을 읽지 못했어요'],
  ]
  for (const [answer, text] of answers) {
    await context.unroute('**/api/trickcal/codes')
    await context.route('**/api/trickcal/codes', answer)
    await page.goto('about:blank')
    await open(page)
    await page.locator('.codes', { hasText: text }).waitFor({ timeout: 5000 })
  }
}, { allow: /status of (503|404)/ })

await run('real server: the list has the shape of the other lists, and the screen shows it', async (page) => {
  const response = await page.request.get(`${BASE}/api/trickcal/codes`)
  expect(response.status() === 200, `status ${response.status()}`)
  const data = await response.json()
  expect(data.game === 'trickcal' && data.supported === true && Array.isArray(data.codes), JSON.stringify(data).slice(0, 200))
  for (const code of data.codes) {
    expect(/^[A-Za-z0-9][A-Za-z0-9_-]{3,31}$/.test(code.code), `code ${code.code}`)
    expect(Array.isArray(code.rewards) && code.noticeUrl.startsWith('https://www.youtube.com/post/Ug') && code.redeemUrl === REDEEM, JSON.stringify(code))
    expect(!code.expiresAt || new Date(code.expiresAt) > new Date(), `expired ${code.code}`)
  }
  await open(page)
  await page.waitForTimeout(500)
  expect((await page.locator('.code-row').count()) === data.codes.length, 'rows')
  return data.codes.map((code) => `${code.code} ~${code.expiresAt}`).join(', ') || 'no coupon now'
}, { mock: false })

await browser.close()
const failed = results.filter((ok) => !ok).length
console.log(`${results.length - failed}/${results.length} passed`)
process.exit(failed ? 1 : 0)
