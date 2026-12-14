// 리딤코드 "사용완료" 체크 테스트. 쓰는 법: node tests/used.mjs <base>
import { createRequire } from 'node:module'
import fs from 'node:fs'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const shot = (name) => new URL(`../out/used-${name}.png`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () =>
    (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}:${v.nodes[0].html.slice(0, 80)}`),
  )
}
const KEY = 'warpluck.codes.used.v1'

const now = new Date().toISOString()
const code = (c, rewards, extra = {}) => ({
  code: c,
  rewards,
  redeemUrl: `https://hsr.hoyoverse.com/gift?code=${c}`,
  expiresAt: null,
  noticeUrl: null,
  ...extra,
})
const SR = {
  game: 'starrail',
  supported: true,
  checkedAt: now,
  stale: false,
  codes: [
    code('STARRAILGIFT', ['성옥 ×50', '신용 포인트 ×10,000']),
    code('HSRFESTIVAL26', ['성옥 ×100']),
    code('TB7YZKJ3XM2P', ['여행자의 가이드 ×3']),
  ],
}
// 명조 코드는 소문자가 섞이기도 한다
const WUWA = {
  game: 'wuwa',
  supported: true,
  checkedAt: now,
  stale: false,
  codes: [
    { code: 'WuWa4Ever', rewards: ['별의 소리 ×100'], redeemUrl: null, expiresAt: '2026-12-02T03:00:00Z', noticeUrl: null },
    { code: 'WUTHERINGGIFT', rewards: ['별의 소리 ×50'], redeemUrl: null, expiresAt: null, noticeUrl: null },
  ],
}
const ER = {
  game: 'eternalreturn',
  supported: true,
  checkedAt: now,
  stale: false,
  codes: [
    {
      code: 'KGA26ESPORTS',
      rewards: ['이벤트 NP ×200'],
      redeemUrl: null,
      expiresAt: '2026-11-30T15:00:00Z',
      noticeUrl: 'https://store.steampowered.com/news/app/1049590/view/1',
    },
  ],
}
const item = (id, game, title, at) => ({
  id,
  game,
  kind: 'code-end',
  title,
  detail: null,
  at,
  dateOnly: false,
  tentative: false,
  page: 'codes',
  url: null,
})

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  await context.route('**/api/games/starrail/codes', (route) => route.fulfill({ json: SR }))
  await context.route('**/api/games/wuwa/codes', (route) => route.fulfill({ json: WUWA }))
  await context.route('**/api/eternalreturn/codes', (route) => route.fulfill({ json: ER }))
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
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 700)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
const saved = (page) => page.evaluate((key) => JSON.parse(localStorage.getItem(key) ?? 'null'), KEY)
const row = (page, c) => page.locator('.code-row', { hasText: c })

await run(
  'check, count, remember after reload, uncheck',
  async (page) => {
    await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
    // 처음 여는 화면은 글꼴·스크립트를 받느라 늦을 수 있어서 줄이 그려질 때까지 기다린다
    await page.locator('.code-row').first().waitFor()
    expect((await page.locator('.code-row').count()) === 3, 'rows')
    expect((await page.locator('.code-summary').count()) === 0, 'summary before any check')
    const box = page.getByRole('checkbox', { name: 'HSRFESTIVAL26 사용완료' })
    expect(!(await box.isChecked()), 'checked at start')
    await box.check()
    expect((await row(page, 'HSRFESTIVAL26').getAttribute('class')).includes('used'), 'row not marked')
    expect(
      (await page.locator('.code-summary').innerText()).replace(/\s+/g, ' ') === '안 쓴 코드 2개 · 사용완료 1개',
      await page.locator('.code-summary').innerText(),
    )
    expect(JSON.stringify(await saved(page)) === JSON.stringify({ starrail: ['HSRFESTIVAL26'] }), JSON.stringify(await saved(page)))
    // 글자(사용완료)를 눌러도 체크된다
    await row(page, 'TB7YZKJ3XM2P').locator('.code-used span').click()
    expect(await page.getByRole('checkbox', { name: 'TB7YZKJ3XM2P 사용완료' }).isChecked(), 'label click')
    // 복사·교환하기는 그대로 쓸 수 있다
    expect(
      await row(page, 'HSRFESTIVAL26')
        .getByRole('link', { name: /교환하기/ })
        .isVisible(),
      'redeem link gone',
    )
    await page.reload({ waitUntil: 'networkidle' })
    expect(await page.getByRole('checkbox', { name: 'HSRFESTIVAL26 사용완료' }).isChecked(), 'not remembered')
    expect((await page.locator('.code-summary').innerText()).includes('안 쓴 코드 1개'), 'summary after reload')
    const decoration = await row(page, 'HSRFESTIVAL26')
      .locator('.code-value')
      .evaluate((el) => getComputedStyle(el).textDecorationLine)
    expect(decoration === 'line-through', `decoration ${decoration}`)
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await page.screenshot({ path: shot('pc-light'), fullPage: true })
    await page.getByRole('checkbox', { name: 'HSRFESTIVAL26 사용완료' }).uncheck()
    await page.getByRole('checkbox', { name: 'TB7YZKJ3XM2P 사용완료' }).uncheck()
    expect((await page.locator('.code-summary').count()) === 0, 'summary after unchecking all')
    expect((await saved(page)) !== null && Object.keys(await saved(page)).length === 0, `left over: ${JSON.stringify(await saved(page))}`)
    return 'ok'
  },
  { colorScheme: 'light' },
)

await run('games are kept apart, lower-case codes and coupons work', async (page) => {
  await page.goto(`${BASE}/#wuwa/codes`, { waitUntil: 'networkidle' })
  await page.getByRole('checkbox', { name: 'WuWa4Ever 사용완료' }).check()
  await page.goto(`${BASE}/#eternalreturn/codes`, { waitUntil: 'networkidle' })
  await page.locator('.code-row').first().waitFor()
  expect(!(await page.getByRole('checkbox', { name: 'KGA26ESPORTS 사용완료' }).isChecked()), 'another game is checked')
  await page.getByRole('checkbox', { name: 'KGA26ESPORTS 사용완료' }).check()
  expect(
    (await page.locator('.code-summary').innerText()).replace(/\s+/g, ' ') === '안 쓴 쿠폰 0개 · 사용완료 1개',
    await page.locator('.code-summary').innerText(),
  )
  expect((await page.locator('.codes .hint').first().innerText()).includes('쿠폰은'), 'coupon wording')
  await page.reload({ waitUntil: 'networkidle' })
  await page.goto(`${BASE}/#wuwa/codes`, { waitUntil: 'networkidle' })
  await page.locator('.code-row').first().waitFor()
  expect(await page.getByRole('checkbox', { name: 'WuWa4Ever 사용완료' }).isChecked(), 'lower-case code forgotten after reload')
  expect(!(await page.getByRole('checkbox', { name: 'WUTHERINGGIFT 사용완료' }).isChecked()), 'unchecked code is checked')
  const s = await saved(page)
  expect(JSON.stringify(s.wuwa) === '["WuWa4Ever"]' && JSON.stringify(s.eternalreturn) === '["KGA26ESPORTS"]', JSON.stringify(s))
  return JSON.stringify(s)
})

await run('broken saved value is ignored, not a crash', async (page) => {
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  for (const bad of ['{not json', '[1,2]', '"text"', JSON.stringify({ starrail: 'x', 'BAD GAME': ['A'], wuwa: [1, null, 'has space', 'OK1'] })]) {
    await page.evaluate(([key, value]) => localStorage.setItem(key, value), [KEY, bad])
    await page.reload({ waitUntil: 'networkidle' })
    expect((await page.locator('.code-row').count()) === 3, `rows with ${bad}`)
    expect((await page.locator('.code-row.used').count()) === 0, `used with ${bad}`)
  }
  // 망가진 값 위에 체크하면 쓸 수 있는 것만 남기고 저장한다
  await page.getByRole('checkbox', { name: 'STARRAILGIFT 사용완료' }).check()
  const s = await saved(page)
  expect(JSON.stringify(s) === JSON.stringify({ wuwa: ['OK1'], starrail: ['STARRAILGIFT'] }), JSON.stringify(s))
  return 'ok'
})

await run('today page leaves out deadlines of used codes', async (page, context) => {
  const soon = new Date(Date.now() + 2 * 86400000).toISOString()
  await context.route('**/api/agenda*', (route) =>
    route.fulfill({ json: { generatedAt: now, items: [item('a', 'wuwa', 'WuWa4Ever', soon), item('b', 'eternalreturn', 'KGA26ESPORTS', soon)] } }),
  )
  await page.goto(`${BASE}/#wuwa/today`, { waitUntil: 'networkidle' })
  let text = await page.locator('.today').innerText()
  expect(text.includes('WuWa4Ever') && text.includes('KGA26ESPORTS'), 'both deadlines at first')
  await page.goto(`${BASE}/#wuwa/codes`, { waitUntil: 'networkidle' })
  await page.getByRole('checkbox', { name: 'WuWa4Ever 사용완료' }).check()
  await page.locator('.sidebar-today').click()
  await page.locator('.today .card').waitFor()
  text = await page.locator('.today').innerText()
  expect(!text.includes('WuWa4Ever') && text.includes('KGA26ESPORTS'), `after check: ${text.slice(0, 300)}`)
  expect(text.includes('사용완료'), 'hint does not mention it')
  // 같은 이름이라도 다른 게임의 체크는 상관없다
  await page.evaluate((key) => localStorage.setItem(key, JSON.stringify({ wuwa: ['KGA26ESPORTS'] })), KEY)
  await page.reload({ waitUntil: 'networkidle' })
  text = await page.locator('.today').innerText()
  expect(text.includes('WuWa4Ever') && text.includes('KGA26ESPORTS'), 'other game check hid a deadline')
  return 'ok'
})

await run('backup file carries the marks', async (page) => {
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await page.getByRole('checkbox', { name: 'STARRAILGIFT 사용완료' }).check()
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '파일로 내보내기' }).click()])
  const file = JSON.parse(fs.readFileSync(await download.path(), 'utf8'))
  expect(file.data[KEY] === JSON.stringify({ starrail: ['STARRAILGIFT'] }), JSON.stringify(file.data))
  // 지운 뒤 가져오면 체크가 돌아온다
  await page.evaluate(() => localStorage.clear())
  await page
    .locator('input[type=file]')
    .setInputFiles({ name: 'warpluck-backup.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(file)) })
  const confirm = page.locator('.confirm', { hasText: '내보낸 파일이에요' })
  await confirm.waitFor()
  expect((await confirm.innerText()).includes('리딤코드 사용완료 표시'), await confirm.innerText())
  await confirm.getByRole('button', { name: '가져오기' }).click()
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await page.reload({ waitUntil: 'networkidle' })
  expect(await page.getByRole('checkbox', { name: 'STARRAILGIFT 사용완료' }).isChecked(), 'mark not restored')
  return 'ok'
})

for (const [label, ctx] of [
  ['phone dark', { ...devices['iPhone 13'], colorScheme: 'dark' }],
  ['phone light 360', { viewport: { width: 360, height: 740 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true, colorScheme: 'light' }],
]) {
  await run(
    `${label}: fits, big enough to tap, readable`,
    async (page) => {
      await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
      await page.getByRole('checkbox', { name: 'STARRAILGIFT 사용완료' }).check()
      expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
      const size = await page.locator('.code-used').first().boundingBox()
      expect(size.height >= 24 && size.width >= 24, `tap target ${size.width}x${size.height}`)
      // 체크 칸이 복사·교환하기 단추와 겹치지 않는다
      const boxes = await page
        .locator('.code-row')
        .first()
        .evaluate((li) =>
          [...li.querySelectorAll('.code-used, .code-actions > *')].map((el) => {
            const r = el.getBoundingClientRect()
            return [r.left, r.top, r.right, r.bottom]
          }),
        )
      const hit = (a, b) => a[0] < b[2] - 0.5 && b[0] < a[2] - 0.5 && a[1] < b[3] - 0.5 && b[1] < a[3] - 0.5
      for (let i = 0; i < boxes.length; i++)
        for (let j = i + 1; j < boxes.length; j++) expect(!hit(boxes[i], boxes[j]), `overlap ${i}/${j}: ${JSON.stringify(boxes)}`)
      const v = await axe(page)
      expect(v.length === 0, `axe ${v}`)
      await page.screenshot({ path: shot(label.replace(/ /g, '-')), fullPage: true })
      return `tap ${Math.round(size.width)}x${Math.round(size.height)}`
    },
    ctx,
  )
}

await run('keyboard: space toggles, focus is visible', async (page) => {
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  const box = page.getByRole('checkbox', { name: 'STARRAILGIFT 사용완료' })
  await box.focus()
  await page.keyboard.press('Space')
  expect(await box.isChecked(), 'space did not check')
  const outline = await box.evaluate((el) => getComputedStyle(el).outlineStyle)
  expect(outline !== 'none', `no focus ring (${outline})`)
  await page.keyboard.press('Space')
  expect(!(await box.isChecked()), 'space did not uncheck')
  return 'ok'
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
