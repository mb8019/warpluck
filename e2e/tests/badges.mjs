// 새 소식 꼬리표 + 게임 고르기 펼침 목록 테스트. 쓰는 법: node tests/badges.mjs <base>
import { createRequire } from 'node:module'
import fs from 'node:fs'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const KEY = 'warpluck.seen.v1'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}

async function run(name, fn, options = {}) {
  const { seed, mockNews, ...ctx } = options
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...ctx })
  if (mockNews)
    await context.route('**/api/news', async (route) => {
      const res = await route.fetch()
      const body = await res.json()
      mockNews(body)
      await route.fulfill({ response: res, json: body })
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
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 500)}`)
    await page
      .screenshot({ path: new URL(`../out/fail-badge-${name.replace(/[^a-z0-9]+/gi, '_')}.png`, import.meta.url).pathname, fullPage: true })
      .catch(() => {})
  }
  await context.close()
}

/** 처음 들어와서 본 것을 기억하게 한 뒤, 그중 일부를 안 본 것으로 되돌린다 */
async function forget(page, keys) {
  await page.waitForFunction((k) => !!localStorage.getItem(k), KEY)
  await page.evaluate(
    ([k, drop]) => {
      const seen = JSON.parse(localStorage.getItem(k))
      for (const key of drop) seen[key] = []
      localStorage.setItem(k, JSON.stringify(seen))
    },
    [KEY, keys],
  )
}
/** 블루 아카이브 쿠폰이 없는 날에도 꼬리표를 볼 수 있게 요약에 시험용 쿠폰을 하나 끼운다 */
const withCoupon = (body) => {
  body.games.bluearchive.codes = [...(body.games.bluearchive.codes ?? []), 'E2ETESTCOUPON']
}
const newsLoaded = (page) => page.waitForResponse((r) => r.url().endsWith('/api/news') && r.ok())

await run(
  'first visit shows no badges and remembers what is there',
  async (page) => {
    const loaded = newsLoaded(page)
    await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
    await loaded
    await page.waitForTimeout(300)
    expect((await page.locator('.news-tag, .news-dot').count()) === 0, 'badges on first visit')
    const seen = await page.evaluate((k) => JSON.parse(localStorage.getItem(k)), KEY)
    expect(
      seen['bluearchive:codes']?.length >= 1 && seen['limbus:rewards']?.length >= 1,
      `seen not initialised: ${JSON.stringify(seen).slice(0, 200)}`,
    )
    return Object.keys(seen).join(', ')
  },
  { mockNews: withCoupon },
)

await run(
  'new coupon: dot on the picker, tag in the list, tag on the menu until opened',
  async (page) => {
    await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
    await forget(page, ['bluearchive:codes'])
    await page.reload({ waitUntil: 'networkidle' })
    const button = page.locator('.game-select-button')
    await button.locator('.news-dot').waitFor({ timeout: 5000 })
    const name = await button.evaluate((b) => b.textContent)
    expect(name.includes('다른 게임에 새 소식'), `button name: ${name}`)
    // 키보드로 열고 고른다
    await button.focus()
    await page.keyboard.press('ArrowDown')
    const list = page.getByRole('listbox')
    await list.waitFor()
    const option = page.getByRole('option', { name: /블루 아카이브/ })
    expect((await option.innerText()).includes('새 소식'), 'option has no tag')
    expect((await page.getByRole('option', { name: /원신/ }).innerText()).includes('새 소식') === false, 'genshin tagged')
    for (let i = 0; i < 10; i++) {
      const active = await list.getAttribute('aria-activedescendant')
      if (active?.endsWith('bluearchive')) break
      await page.keyboard.press('ArrowDown')
    }
    await page.keyboard.press('Enter')
    await list.waitFor({ state: 'detached' })
    expect(page.url().endsWith('#bluearchive'), `url ${page.url()}`)
    expect(await button.evaluate((b) => document.activeElement === b), 'focus did not return to the button')
    const coupons = page.locator('.site-nav .nav-item', { hasText: '쿠폰' })
    expect((await coupons.innerText()).includes('새로'), 'menu tag missing')
    expect((await coupons.textContent()).includes('새 소식 1개'), 'screen reader text missing')
    await coupons.click()
    await page.waitForTimeout(400)
    expect(!(await coupons.innerText()).includes('새로'), 'menu tag still there after opening')
    await page.reload({ waitUntil: 'networkidle' })
    await page.waitForTimeout(400)
    expect((await page.locator('.news-tag, .news-dot').count()) === 0, 'badge came back after reload')
    return 'picker dot → list tag → menu tag → cleared'
  },
  { mockNews: withCoupon },
)

await run('codes page: dot on the game tab, cleared by opening that game', async (page) => {
  await page.goto(`${BASE}/#genshin/codes`, { waitUntil: 'networkidle' })
  await forget(page, ['eternalreturn:codes'])
  await page.reload({ waitUntil: 'networkidle' })
  const tab = page.locator('.game-switcher .game-tab[data-game="eternalreturn"]')
  await tab.locator('.news-dot').waitFor({ timeout: 5000 })
  expect((await tab.getAttribute('aria-label')).endsWith('새 소식'), 'tab label')
  expect((await page.locator('.game-switcher .news-dot').count()) === 1, 'other tabs have dots')
  await tab.click()
  await page.waitForTimeout(400)
  expect((await page.locator('.news-dot').count()) === 0, 'dot still there')
  const seen = await page.evaluate((k) => JSON.parse(localStorage.getItem(k))['eternalreturn:codes'], KEY)
  const have = (await (await page.request.get(`${BASE}/api/eternalreturn/codes`)).json()).codes.length
  expect(seen.length === have, `seen ${seen} but the site has ${have}`)
  return 'ok'
})

await run('limbus reward: tag on 최신 소식', async (page) => {
  await page.goto(`${BASE}/#limbus/futures`, { waitUntil: 'networkidle' })
  await forget(page, ['limbus:rewards'])
  await page.reload({ waitUntil: 'networkidle' })
  const news = page.locator('.site-nav .nav-item', { hasText: '최신 소식' })
  await news.locator('.news-tag').waitFor({ timeout: 5000 })
  const have = (await (await page.request.get(`${BASE}/api/news`)).json()).games.limbus.rewards.length
  expect((await news.textContent()).includes(`새 소식 ${have}개`), `${await news.textContent()} (site has ${have})`)
  await news.click()
  await page.waitForTimeout(400)
  expect((await page.locator('.news-tag').count()) === 0, 'still tagged')
  return 'ok'
})

await run(
  'new broadcast (mocked summary): tag on 특별방송, past ones never count',
  async (page) => {
    await page.goto(`${BASE}/#genshin`, { waitUntil: 'networkidle' })
    await forget(page, ['genshin:broadcasts'])
    await page.reload({ waitUntil: 'networkidle' })
    const bc = page.locator('.site-nav .nav-item', { hasText: '특별방송' })
    await bc.locator('.news-tag').waitFor({ timeout: 5000 })
    await bc.click()
    await page.waitForTimeout(400)
    expect((await bc.locator('.news-tag').count()) === 0, 'still tagged')
    return 'ok'
  },
  {
    mockNews: (body) => {
      body.games.genshin.broadcasts = ['genshin-7.3']
    },
    seed: true,
  },
)

await run('dropdown: Escape and outside click close it, list is accessible (axe)', async (page) => {
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await forget(page, ['wuwa:codes', 'limbus:rewards'])
  await page.reload({ waitUntil: 'networkidle' })
  const button = page.locator('.game-select-button')
  await button.click()
  await page.getByRole('listbox').waitFor()
  expect((await button.getAttribute('aria-expanded')) === 'true', 'aria-expanded')
  await page.evaluate(axeSource)
  const open = await page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
  await page.keyboard.press('Escape')
  await page.getByRole('listbox').waitFor({ state: 'detached' })
  await button.click()
  await page.getByRole('listbox').waitFor()
  await page.mouse.click(900, 600)
  await page.getByRole('listbox').waitFor({ state: 'detached' })
  const closed = await page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
  expect(open.length === 0 && closed.length === 0, `axe open=${open} closed=${closed}`)
  return 'axe 0 (open and closed)'
})

for (const theme of ['light', 'dark']) {
  await run(
    `phone (${theme}): header picker opens inside the screen and picks a game`,
    async (page) => {
      await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
      await forget(page, ['bluearchive:codes'])
      await page.reload({ waitUntil: 'networkidle' })
      const button = page.locator('.game-select-button')
      await button.locator('.news-dot').waitFor({ timeout: 5000 })
      await button.click()
      const list = page.getByRole('listbox')
      await list.waitFor()
      const box = await list.boundingBox()
      const overflow = await page.evaluate(
        () => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
      )
      expect(box.x >= 0 && box.x + box.width <= 390 + 1 && overflow <= 0, `list ${JSON.stringify(box)} overflow ${overflow}`)
      await page.evaluate(axeSource)
      const v = await page.evaluate(async () => (await window.axe.run(document)).violations.map((x) => `${x.id}:${x.nodes.length}`))
      expect(v.length === 0, `axe ${v}`)
      await page.screenshot({ path: new URL(`../out/phone-picker-${theme}.png`, import.meta.url).pathname })
      await page.getByRole('option', { name: /블루 아카이브/ }).click()
      await list.waitFor({ state: 'detached' })
      expect(page.url().endsWith('#bluearchive'), page.url())
      const coupons = page.locator('.site-nav .nav-item', { hasText: '쿠폰' })
      expect((await coupons.innerText()).includes('새로'), 'menu tag on phone')
      await page.screenshot({ path: new URL(`../out/phone-menu-${theme}.png`, import.meta.url).pathname })
      return `list ${Math.round(box.width)}px wide`
    },
    { ...devices['iPhone 13'], colorScheme: theme, mockNews: withCoupon },
  )
}

await run(
  'PC screenshots of the picker with badges',
  async (page) => {
    await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
    await forget(page, ['bluearchive:codes', 'limbus:rewards'])
    await page.reload({ waitUntil: 'networkidle' })
    await page.locator('.game-select-button .news-dot').waitFor()
    await page.screenshot({ path: new URL('../out/pc-closed.png', import.meta.url).pathname })
    await page.locator('.game-select-button').click()
    await page.getByRole('listbox').waitFor()
    await page.screenshot({ path: new URL('../out/pc-open.png', import.meta.url).pathname })
    return 'saved'
  },
  { mockNews: withCoupon },
)

await run('privacy clear forgets what was seen', async (page) => {
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  await page.waitForFunction((k) => !!localStorage.getItem(k), KEY)
  await page.getByRole('button', { name: '이 브라우저에서 지우기' }).click()
  await page.getByRole('button', { name: '지우기', exact: true }).click()
  await page.waitForTimeout(200)
  const left = await page.evaluate((k) => localStorage.getItem(k), KEY)
  expect(left === null, 'seen not cleared')
  return 'cleared'
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
