// 트릭컬 리바이브 쿠폰·뽑기 계획·일퀘 체크 테스트. 쓰는 법: node tests/trickcal.mjs <base>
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

const REDEEM = 'https://coupon.a.prod.service.trickcal.io'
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
  for (const hash of ['#trickcal/luck', '#trickcal/broadcasts']) {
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

// ---- 뽑기 계획 (엘다인 픽업). 기대값은 앱 코드가 아니라 따로 짠 계산(이항 분포)과 손으로 구한 것이다
const field = (page, label) => page.getByLabel(label, { exact: true })
const hero = (page, n = 0) => page.locator('.plan-hero-value').nth(n)
const cells = async (page) => (await page.locator('.plan-table tbody tr').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())

await run('plan: 엘다인 픽업 0.6% with the exchange at 300 신앙심', async (page) => {
  await page.goto(`${BASE}/#trickcal/plan`, { waitUntil: 'networkidle' })
  await hero(page).waitFor()
  // 1 - 0.994^100 = 45.2%
  expect((await hero(page).innerText()) === '45.2%', await hero(page).innerText())
  expect((await page.locator('.plan-hero-label').first().innerText()) === '100회 안에 픽업 사도를 얻을 확률', 'label')
  // 평균 (1 - 0.994^300) / 0.006 = 139.3회. 90%·99%는 300회(교환)와 같아서 마지막 줄 하나로
  expect((await page.locator('.stats').first().innerText()).replace(/\s+/g, ' ').includes('139.3회'), 'average')
  expect((await cells(page)).join('|') === '50% 116회 11,600 16회 더|75% 231회 23,100 131회 더|100% 교환 300회 30,000 200회 더', (await cells(page)).join('|'))
  expect((await page.locator('.plan-result .plan-note').first().innerText()) === '다 뽑으면 신앙심이 100개예요. 교환까지 200개 남아요.', 'faith note')
  // 열기만 해서는 저장하지 않는다
  expect((await page.evaluate(() => localStorage.getItem('warpluck.trickcal.plan.v1'))) === null, 'a default was stored just by opening')
  // 신앙심이 250개면 50회 뒤에 교환. 49회까지는 1 - 0.994^49 = 25.5%
  await field(page, '가진 신앙심').fill('250')
  await field(page, '뽑을 횟수').fill('49')
  expect((await hero(page).innerText()) === '25.5%', await hero(page).innerText())
  await field(page, '뽑을 횟수').fill('50')
  expect((await hero(page).innerText()) === '100%', await hero(page).innerText())
  expect((await page.locator('.plan-result .plan-note').first().innerText()) === '다 뽑으면 신앙심이 300개가 돼서 1명까지 교환할 수 있어요.', 'exchange note')
  // 두 명: 신앙심은 사도가 나와도 줄지 않아서 300회에 한 명은 교환하고 한 명만 더 나오면 된다 (1 - 0.994^300 = 83.6%)
  await field(page, '가진 신앙심').fill('0')
  await field(page, '목표').selectOption('2')
  await field(page, '뽑을 횟수').fill('300')
  expect((await hero(page).innerText()) === '83.6%', await hero(page).innerText())
  expect((await cells(page)).at(-1).startsWith('100% 교환 600회 60,000'), (await cells(page)).at(-1))
  // 이미 교환할 수 있다
  await field(page, '가진 신앙심').fill('600')
  expect((await hero(page).innerText()) === '100%' && (await page.locator('.plan-chart').count()) === 0, 'already enough')
  await page.evaluate(axeSource)
  const bad = await page.evaluate(async () => (await window.axe.run()).violations.map((v) => v.id))
  expect(bad.length === 0, `axe ${bad}`)
})

await run('plan: 엘리프 and tickets fill the pulls, out of range values are trimmed, and the values stay after a reload', async (page) => {
  await page.goto(`${BASE}/#trickcal/plan`, { waitUntil: 'networkidle' })
  await field(page, '또는 엘리프').fill('12350')
  await field(page, '모집 티켓').fill('7')
  // 12,350 ÷ 100 = 123회 + 7장
  expect((await field(page, '뽑을 횟수').inputValue()) === '130', await field(page, '뽑을 횟수').inputValue())
  await field(page, '뽑을 횟수').focus()
  await field(page, '목표').focus()
  expect((await field(page, '또는 엘리프').inputValue()) === '12350', 'only passing through the field cleared the wallet')
  await field(page, '뽑을 횟수').fill('99999')
  await field(page, '가진 신앙심').fill('-5')
  await field(page, '목표').focus()
  expect((await field(page, '뽑을 횟수').inputValue()) === '2000' && (await field(page, '가진 신앙심').inputValue()) === '0', 'not trimmed')
  expect((await field(page, '또는 엘리프').inputValue()) === '', 'the wallet stays next to another number')
  await field(page, '뽑을 횟수').fill('80')
  await field(page, '목표').selectOption('3')
  await page.reload({ waitUntil: 'networkidle' })
  expect((await field(page, '뽑을 횟수').inputValue()) === '80' && (await field(page, '목표').inputValue()) === '3', 'not kept')
  // 망가진 저장값
  for (const raw of ['{"faith":-5,"copies":99,"pulls":"x","luckPulls":1e99,"luckHits":[3]}', '[]', 'null', '{"broken']) {
    await page.evaluate((value) => localStorage.setItem('warpluck.trickcal.plan.v1', value), raw)
    await page.reload({ waitUntil: 'networkidle' })
    await hero(page).waitFor()
    expect(!/NaN|undefined/.test(await page.locator('main').innerText()), raw)
  }
})

await run('luck: compared with everyone who pulled as much', async (page) => {
  await page.goto(`${BASE}/#trickcal/plan`, { waitUntil: 'networkidle' })
  const luck = page.locator('.plan-result').nth(1)
  await field(page, '뽑은 횟수').fill('300')
  // 0.994^300 = 16.4%
  expect((await luck.locator('.plan-hero').innerText()).replace(/\s+/g, ' ') === '300회에 한 명도 안 나올 확률 16.4%', await luck.locator('.plan-hero').innerText())
  await field(page, '나온 픽업 사도').fill('2')
  // 2명 이상 53.8%, 꼭 2명 26.9%, 3명 이상 26.9%, 0~1명 46.2%, 평균 1.8명
  expect((await luck.locator('.plan-hero').innerText()).replace(/\s+/g, ' ') === '300회에 2명 이상 나올 확률 53.8%', await luck.locator('.plan-hero').innerText())
  const stats = (await luck.locator('.stats').innerText()).replace(/\s+/g, ' ')
  expect(stats === '평균으로 나오는 수 1.8명 나보다 많이 나온 사람 26.9% 나와 같은 사람 26.9% 나보다 적게 나온 사람 46.2%', stats)
  await field(page, '나온 픽업 사도').fill('999')
  await field(page, '뽑은 횟수').focus()
  expect((await field(page, '나온 픽업 사도').inputValue()) === '300', 'more than the pulls')
  await page.screenshot({ path: shot('plan'), fullPage: true })
})

await run('plan on a phone: nothing spills over', async (page) => {
  await page.goto(`${BASE}/#trickcal/plan`, { waitUntil: 'networkidle' })
  await field(page, '목표').selectOption('5')
  await field(page, '뽑은 횟수').fill('5000')
  const over = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
  expect(over <= 0, `overflow ${over}`)
  await page.screenshot({ path: shot('plan-phone'), fullPage: true })
}, { viewport: { width: 360, height: 780 } })

await run('checklist: 트릭컬 empties at 04:00, the weekly one on Monday', async (page, context) => {
  // 지금: 한국 시간 2027년 1월 2일 (토) 오후 1시
  await page.goto(`${BASE}/#trickcal/checklist`, { waitUntil: 'networkidle' })
  const card = page.locator('.checklist-game', { hasText: '트릭컬 리바이브' })
  await card.waitFor()
  const labels = (await card.locator('.checklist-item').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
  expect(labels.join('|') === '보람찬 하루 퀘스트 6개|무료 카드 뽑기|데일리 상점 무료 상자|보람찬 한주 퀘스트 6개', JSON.stringify(labels))
  expect((await page.locator('.checklist-games .hint').innerText()).includes('블루 아카이브·트릭컬 리바이브는 오전 4시'), 'hint')
  const box = (name) => card.getByRole('checkbox', { name })
  const at = async (time) => {
    await context.clock.setFixedTime(new Date(time))
    await page.reload({ waitUntil: 'networkidle' })
    await card.waitFor()
    return [await box('보람찬 하루 퀘스트 6개').isChecked(), await box('보람찬 한주 퀘스트 6개').isChecked()].join()
  }
  await box('보람찬 하루 퀘스트 6개').check()
  await box('보람찬 한주 퀘스트 6개').check()
  expect((await at('2027-01-02T18:59:00Z')) === 'true,true', 'emptied before 04:00')
  expect((await at('2027-01-02T19:00:30Z')) === 'false,true', 'Sunday 04:00')
  expect((await at('2027-01-03T18:59:00Z')) === 'false,true', 'before Monday 04:00')
  expect((await at('2027-01-03T19:00:30Z')) === 'false,false', 'Monday 04:00')
})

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
