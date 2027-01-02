// 워프럭 기능 테스트: 실제로 눌러 보며 결과를 확인한다.
// 쓰는 법: node tests/interact.mjs <base> [--mock-hoyo]
import { createRequire } from 'node:module'
import fs from 'node:fs'
const { chromium, devices } = createRequire(import.meta.url)('playwright')

const BASE = process.argv[2] ?? 'http://localhost:8000'
const MOCK_HOYO = process.argv.includes('--mock-hoyo')
const live = (name) => fs.readFileSync(new URL(`../fixtures/${name}`, import.meta.url), 'utf8')
const results = []
const browser = await chromium.launch()

async function run(name, fn, contextOptions = {}) {
  const { allow400, ...ctxOptions } = contextOptions
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...ctxOptions })
  if (MOCK_HOYO) {
    for (const g of ['genshin', 'starrail', 'zzz']) {
      await context.route(`**/api/games/${g}/codes`, (route) =>
        route.fulfill({ status: 200, contentType: 'application/json', body: live(`codes-${g}.json`) }),
      )
    }
  }
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/ERR_TUNNEL_CONNECTION_FAILED/.test(m.text()) && !(contextOptions.allow400 && /status of 4\d\d/.test(m.text())))
      errors.push(`console ${m.text().slice(0, 160)}`)
  })
  page.on('response', (r) => {
    if (r.status() >= 500) errors.push(`http ${r.status()} ${r.url()}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name, note ?? ''])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name, String(e.message ?? e).slice(0, 400)])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 400)}`)
    await page
      .screenshot({ path: new URL(`../out/fail-${name.replace(/[^a-z0-9]+/gi, '_')}.png`, import.meta.url).pathname, fullPage: true })
      .catch(() => {})
  }
  await context.close()
}
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}

await run('luck: sample analysis shows a result', async (page) => {
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: /샘플/ }).click()
  await page.getByRole('button', { name: '샘플 기록으로 분석하기' }).click()
  await page
    .getByText(/상위 \d+(\.\d+)?%/)
    .first()
    .waitFor({ timeout: 20000 })
  const text = await page.locator('body').innerText()
  expect(!/NaN|undefined/.test(text), 'NaN/undefined in result')
  const top = text.match(/상위 (\d+(?:\.\d+)?)%/)[1]
  return `상위 ${top}%`
})

await run('luck: every hoyo game + wuwa sample works', async (page) => {
  const out = []
  for (const g of ['genshin', 'zzz', 'wuwa']) {
    await page.goto(`${BASE}/#${g}`, { waitUntil: 'networkidle' })
    await page.getByRole('tab', { name: /샘플/ }).click()
    await page.getByRole('button', { name: '샘플 기록으로 분석하기' }).click()
    await page
      .getByText(/상위 \d+(\.\d+)?%/)
      .first()
      .waitFor({ timeout: 20000 })
    out.push(g)
  }
  return out.join(', ')
})

await run('records: gacha history after a sample', async (page) => {
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: /샘플/ }).click()
  await page.getByRole('button', { name: '샘플 기록으로 분석하기' }).click()
  await page
    .getByText(/상위 \d+(\.\d+)?%/)
    .first()
    .waitFor({ timeout: 20000 })
  await page.goto(`${BASE}/#starrail/records`, { waitUntil: 'networkidle' })
  await page.waitForTimeout(500)
  const text = await page.locator('main, body').first().innerText()
  expect(text.length > 200, 'records page nearly empty')
  return text.split('\n').slice(0, 3).join(' / ').slice(0, 120)
})

await run(
  'luck: bad URL shows an error message, no crash',
  async (page) => {
    await page.goto(`${BASE}/#genshin`, { waitUntil: 'networkidle' })
    const box = page.locator('textarea, input[type="url"], input[type="text"]').first()
    await box.fill('https://example.com/not-a-gacha-link')
    await page
      .getByRole('button', { name: /분석하기|불러오기/ })
      .first()
      .click()
    await page.waitForTimeout(1500)
    const text = await page.locator('body').innerText()
    const msg = text.match(/[^\n]*(URL이 아니에요|주소|링크)[^\n]*/)?.[0] ?? ''
    expect(msg, 'no error text shown')
    return msg.slice(0, 80)
  },
  { allow400: true },
)

await run('uid lookup: unknown uid shows a friendly message', async (page) => {
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: /UID/ }).click()
  await page.locator('input[inputmode="numeric"], input[type="text"]').first().fill('100000001')
  await page
    .getByRole('button', { name: /보기|찾기|불러오기/ })
    .first()
    .click()
  await page.waitForTimeout(4000)
  const text = await page.locator('body').innerText()
  expect(!/NaN|undefined/.test(text), 'NaN/undefined')
  return text.match(/(저장된[^\n]{0,40}|기록[^\n]{0,40}없[^\n]{0,20}|찾지[^\n]{0,30})/)?.[0] ?? 'no crash'
})

await run(
  'theme toggle persists after reload',
  async (page) => {
    await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
    const before = await page.evaluate(() => getComputedStyle(document.body).backgroundColor)
    await page.locator('.theme-toggle').first().click()
    await page.waitForTimeout(200)
    const after = await page.evaluate(() => getComputedStyle(document.body).backgroundColor)
    expect(before !== after, 'background did not change')
    await page.reload({ waitUntil: 'networkidle' })
    const reloaded = await page.evaluate(() => getComputedStyle(document.body).backgroundColor)
    expect(reloaded === after, 'theme not persisted')
    return `${before} → ${after}`
  },
  { colorScheme: 'light' },
)

await run('codes: copy puts the code on the clipboard', async (page, context) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: BASE })
  const tested = []
  for (const g of ['genshin', 'bluearchive', 'eternalreturn', 'silverpalace', 'trickcal']) {
    // 쿠폰이 하나도 없는 게임(기한이 다 지난 때)은 건너뛴다: 화면에 복사할 줄이 없다
    const api = g === 'genshin' ? `/api/games/${g}/codes` : `/api/${g}/codes`
    const have = MOCK_HOYO && g === 'genshin' ? 1 : (await (await page.request.get(`${BASE}${api}`)).json()).codes.length
    if (have === 0) continue
    tested.push(g)
    await page.goto(`${BASE}/#${g}/codes`, { waitUntil: 'networkidle' })
    const first = page.locator('.code-row').first()
    await first.waitFor({ timeout: 10000 })
    const code = (await first.locator('.code-value').innerText()).trim()
    await first.locator('button', { hasText: '복사' }).click()
    await first.locator('button', { hasText: '복사됨' }).waitFor({ timeout: 3000 })
    const clip = await page.evaluate(() => navigator.clipboard.readText())
    expect(clip === code, `${g}: clipboard ${clip} != ${code}`)
  }
  expect(tested.length > 0, 'no game has a code to copy')
  return tested.join(', ')
})

await run('codes: redeem links point at official pages', async (page) => {
  await page.goto(`${BASE}/#genshin/codes`, { waitUntil: 'networkidle' })
  const hrefs = await page.locator('.code-row a').evaluateAll((as) => as.map((a) => [a.href, a.target, a.rel]))
  expect(hrefs.length > 0, 'no links')
  for (const [href, target, rel] of hrefs) {
    expect(/^https:\/\/(genshin\.hoyoverse\.com|hsr\.hoyoverse\.com|zenless\.hoyoverse\.com)\//.test(href), `odd href ${href}`)
    expect(target !== '_blank' || /noopener|noreferrer/.test(rel), `target=_blank without noopener: ${href}`)
  }
  return `${hrefs.length} links ok`
})

await run('checklist: a tick survives reload', async (page) => {
  await page.goto(`${BASE}/#starrail/checklist`, { waitUntil: 'networkidle' })
  const boxes = page.locator('.checklist-item input[type="checkbox"], li input[type="checkbox"]')
  const n = await boxes.count()
  expect(n > 3, `only ${n} checkboxes`)
  const target = boxes.nth(n - 1)
  const was = await target.isChecked()
  await target.click()
  await page.reload({ waitUntil: 'networkidle' })
  const now = await page
    .locator('.checklist-item input[type="checkbox"], li input[type="checkbox"]')
    .nth(n - 1)
    .isChecked()
  expect(now === !was, 'tick not kept')
  return `${n} checkboxes`
})

await run('ggst: search Daru and open a profile', async (page) => {
  await page.goto(`${BASE}/#ggst`, { waitUntil: 'networkidle' })
  await page.getByPlaceholder('예: Daru').fill('Daru')
  await page.getByRole('button', { name: /검색/ }).click()
  const first = page.locator('.ggst-player').first()
  await first.waitFor({ timeout: 20000 })
  const count = await page.locator('.ggst-player').count()
  await first.click()
  await page.locator('.ggst-profile').waitFor({ timeout: 20000 })
  const text = await page.locator('.ggst-profile').innerText()
  expect(/승|랭크|Vanquisher|Celestial|Tower|Floor/i.test(text), 'profile looks empty')
  await page.getByRole('button', { name: /검색 결과로/ }).click()
  await page.locator('.ggst-player').first().waitFor({ timeout: 5000 })
  return `${count} players, profile ok`
})

await run('ggst: nonsense name shows no-result message', async (page) => {
  await page.goto(`${BASE}/#ggst`, { waitUntil: 'networkidle' })
  await page.getByPlaceholder('예: Daru').fill('zzqqxxjjnoone')
  await page.getByRole('button', { name: /검색/ }).click()
  await page.waitForTimeout(4000)
  const text = await page.locator('body').innerText()
  expect(/없어요|찾지 못|없습니다/.test(text), 'no empty-state text')
  return 'empty state shown'
})

await run('bluearchive: recruitment luck calculator', async (page) => {
  await page.goto(`${BASE}/#bluearchive`, { waitUntil: 'networkidle' })
  await page.locator('#current-stack').fill('57')
  await page.locator('.pickup-form input[type="number"]').first().fill('41')
  await page.locator('.pickup-form button[type="submit"]').click()
  await page.waitForTimeout(1500)
  const text = await page.locator('.results').first().innerText()
  expect(/상위|운|%/.test(text) && !/NaN|undefined/.test(text), `result looks wrong: ${text.slice(0, 120)}`)
  await page.reload({ waitUntil: 'networkidle' })
  const kept = await page.locator('.stack-list li').count()
  expect(kept >= 1, 'pickup not saved after reload')
  return text.replace(/\s+/g, ' ').slice(0, 90)
})

await run('game switching keeps the page kind', async (page) => {
  await page.goto(`${BASE}/#genshin/codes`, { waitUntil: 'networkidle' })
  const pick = async (name) => {
    await page.locator('.game-select-button').click()
    await page.getByRole('option', { name }).click()
  }
  await pick(/젠레스 존 제로/)
  await page.waitForTimeout(500)
  expect(page.url().endsWith('#zzz/codes'), `url ${page.url()}`)
  await pick(/림버스 컴퍼니/)
  await page.waitForTimeout(500)
  const u = page.url()
  expect(u.endsWith('#limbus'), `url ${u}`)
  // 메뉴 링크 이동은 뒤로 가기로 돌아온다
  await page.getByRole('link', { name: '발푸밤·일정' }).first().click()
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#limbus/futures'), page.url())
  await page.goBack()
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#limbus'), `back went to ${page.url()}`)
  return 'select switches game, menu link + back ok'
})

await run('unknown hash falls back without errors', async (page) => {
  await page.goto(`${BASE}/#doesnotexist/whatever`, { waitUntil: 'networkidle' })
  const h = await page.locator('h1, h2').first().innerText()
  expect(h.length > 0, 'no heading')
  return `shows "${h}"`
})

await run('privacy: clear local data', async (page) => {
  await page.goto(`${BASE}/#starrail/checklist`, { waitUntil: 'networkidle' })
  await page.locator('input[type="checkbox"]').last().click()
  const before = await page.evaluate(() => Object.keys(localStorage).length)
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  await page.getByRole('button', { name: '이 브라우저에서 지우기' }).click()
  await page.getByRole('button', { name: '지우기', exact: true }).click()
  await page.getByText('이 브라우저에 남은 워프럭 정보를 지웠어요').waitFor({ timeout: 3000 })
  const left = await page.evaluate(() => Object.keys(localStorage))
  return `${before} keys → ${left.length} left ${left.join(',')}`
})

await run('updates page lists today’s entries', async (page) => {
  await page.goto(`${BASE}/#starrail/updates`, { waitUntil: 'networkidle' })
  const text = await page.locator('body').innerText()
  expect(text.includes('이터널 리턴 쿠폰을 더 자주 확인해요') && text.includes('받을 수 있게 된 날 디스코드로'), 'missing 11/19 entries')
  return 'ok'
})

await run(
  'phone: header menu and theme button usable',
  async (page) => {
    await page.goto(`${BASE}/#eternalreturn/codes`, { waitUntil: 'networkidle' })
    await page.getByRole('link', { name: '특별방송' }).first().click()
    await page.waitForTimeout(400)
    expect(page.url().endsWith('#eternalreturn/broadcasts'), page.url())
    const box = await page.locator('.theme-toggle').first().boundingBox()
    expect(box && box.width >= 24 && box.height >= 24, `theme button too small ${JSON.stringify(box)}`)
    return `tap target ${Math.round(box.width)}×${Math.round(box.height)}`
  },
  { ...devices['iPhone 13'] },
)

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
