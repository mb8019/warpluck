// 실버 팰리스(리딤코드·특별방송) 테스트. 쓰는 법: node tests/silverpalace.mjs <base>
// 화면은 정해 둔 목록(서버 응답을 흉내 냄)으로 보고, 마지막에 실제 서버 응답의 모양을 본다.
// 기대하는 글("12월 22일 오전 12:59까지" 등)은 공지의 기한(12/21 23:59 UTC+8)을 손으로 한국 시간으로 옮긴 것이다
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
const shot = (name) => new URL(`../out/silverpalace-${name}.png`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () =>
    (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}:${v.nodes[0].html.slice(0, 80)}`),
  )
}

const REDEEM = 'https://silverpalace.elementagames.com/special/gift/'
const NOTICE = 'https://silverpalace.elementagames.com/ko-kr/newsDetail?id=230'
/** 한국 시간 2026년 12월 14일 오후 1시 */
const NOW = '2026-12-14T04:00:00Z'
const LAUNCH = {
  code: 'SILVERPALACE1214',
  rewards: ['리액터 결정 1,600', '온스 30,000', '육성 재료와 무기'],
  redeemUrl: REDEEM,
  // 12월 21일 23:59(UTC+8)까지 = 한국 시간 12월 22일 오전 12:59까지
  expiresAt: '2026-12-21T16:00:00Z',
  noticeUrl: NOTICE,
}
const list = (codes, extra = {}) => ({ game: 'silverpalace', supported: true, codes, checkedAt: NOW, stale: false, ...extra })
const CODES = list([
  LAUNCH,
  // UTC 0시에 끝나도 날짜만 아는 값으로 보지 않는다: 한국 시간 12월 20일 오전 8:59까지
  { code: 'SPMIDNIGHT', rewards: ['온스 100'], redeemUrl: REDEEM, expiresAt: '2026-12-20T00:00:00Z', noticeUrl: null },
])
const AGENDA = {
  generatedAt: NOW,
  items: [
    {
      id: 'code:silverpalace:SILVERPALACE1214',
      game: 'silverpalace',
      kind: 'code-end',
      title: 'SILVERPALACE1214',
      detail: '리액터 결정 1,600 · 온스 30,000 · 육성 재료와 무기',
      at: '2026-12-21T16:00:00Z',
      dateOnly: false,
      tentative: false,
      page: 'codes',
      url: null,
    },
  ],
}

async function run(name, fn, options = {}) {
  const { codes = CODES, clock = true, mock = true, allow = null, ...ctx } = options
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...ctx })
  if (clock) await context.clock.install({ time: new Date(NOW) })
  if (mock) {
    await context.route('**/api/silverpalace/codes', (route) => (typeof codes === 'function' ? codes(route) : route.fulfill({ json: codes })))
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
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 700)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
const row = (page, c) => page.locator('.code-row', { hasText: c })
const open = async (page, hash = '#silverpalace') => {
  await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
  await page.locator('.codes').waitFor({ timeout: 10000 })
}

await run('the game opens on its redeem codes; the menu has redeem codes and broadcasts', async (page) => {
  await open(page)
  expect((await page.title()) === '리딤코드 · 실팰 | 워프럭', `title ${await page.title()}`)
  expect((await page.locator('h1').innerText()) === '리딤코드', 'heading')
  expect((await page.locator('#codes-title').innerText()).trim() === '실버 팰리스 리딤코드', await page.locator('#codes-title').innerText())
  const menu = await page.locator('.site-nav .nav-item').allInnerTexts()
  expect(menu.map((item) => item.trim()).join() === '리딤코드,특별방송', `menu ${JSON.stringify(menu)}`)
  expect((await page.locator('.site-nav .nav-item').first().getAttribute('aria-current')) === 'page', 'menu item not current')
  expect((await page.locator('.site-nav .nav-item').nth(1).getAttribute('aria-current')) === null, 'the other menu item is current too')
  expect((await page.locator('html').getAttribute('data-game')) === 'silverpalace', 'data-game')
  expect((await page.locator('.game-select-value').innerText()).trim() === '실버 팰리스', await page.locator('.game-select-value').innerText())
  // 리딤코드 화면의 게임 탭: 코드가 있는 게임들 사이에 실버 팰리스도 있고 지금 고른 것이다
  const tab = page.locator('.game-switcher .game-tab[data-game="silverpalace"]')
  expect((await tab.count()) === 1 && (await tab.getAttribute('aria-pressed')) === 'true', `game tab: pressed=${await tab.getAttribute('aria-pressed')}`)
  // 이 화면에서 그 게임에 없는 화면의 주소로 바꿔도 리딤코드 화면에 남는다
  for (const hash of ['#silverpalace/codes', '#silverpalace/futures', '#silverpalace/records', '#silverpalace/plan']) {
    await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
    await page.locator('.code-row').first().waitFor({ timeout: 10000 })
    expect((await page.locator('h1').innerText()) === '리딤코드', `${hash}: ${await page.locator('h1').innerText()}`)
  }
  // 다른 게임에서 게임 고르기로 온다 (키보드)
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  const button = page.locator('.game-select-button')
  await button.focus()
  await page.keyboard.press('Enter')
  const options = page.locator('.game-select-list')
  await options.waitFor()
  const names = await page.locator('.game-select-name').allInnerTexts()
  expect(names.at(-1).trim() === '실버 팰리스', `game list ${JSON.stringify(names)}`)
  for (let i = 0; i < 12; i++) {
    if ((await options.getAttribute('aria-activedescendant'))?.endsWith('silverpalace')) break
    await page.keyboard.press('ArrowDown')
  }
  await page.keyboard.press('Enter')
  await options.waitFor({ state: 'detached' })
  await page.locator('.code-row').first().waitFor({ timeout: 10000 })
  expect(page.url().endsWith('#silverpalace/codes') || page.url().endsWith('#silverpalace'), `url ${page.url()}`)
  return `menu ${menu.join()}, ${names.length} games`
})

await run('a code row: rewards, the deadline in Korean time, the official redeem page and the notice', async (page, context) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: BASE })
  await open(page)
  await page.locator('.code-row').first().waitFor()
  expect((await page.locator('.code-row').count()) === 2, 'rows')
  const first = row(page, 'SILVERPALACE1214')
  expect((await first.locator('.code-rewards').innerText()) === '리액터 결정 1,600 · 온스 30,000 · 육성 재료와 무기', await first.locator('.code-rewards').innerText())
  expect((await first.locator('.code-expiry').innerText()) === '12월 22일 오전 12:59까지', await first.locator('.code-expiry').innerText())
  expect((await row(page, 'SPMIDNIGHT').locator('.code-expiry').innerText()) === '12월 20일 오전 8:59까지', await row(page, 'SPMIDNIGHT').locator('.code-expiry').innerText())
  // 교환 페이지는 코드가 채워진 채로 열리지 않아서 "교환하기"가 아니라 "교환 페이지"
  const redeem = first.locator('a.code-redeem')
  expect((await redeem.innerText()) === '교환 페이지' && (await redeem.getAttribute('href')) === REDEEM, `redeem ${await redeem.innerText()} ${await redeem.getAttribute('href')}`)
  expect((await redeem.getAttribute('target')) === '_blank' && (await redeem.getAttribute('rel')) === 'noreferrer', 'redeem link opens here or leaks the referrer')
  expect((await redeem.getAttribute('aria-label')) === 'SILVERPALACE1214 교환 페이지 (새 창)', await redeem.getAttribute('aria-label'))
  const notice = first.locator('a.code-notice')
  expect((await notice.getAttribute('href')) === NOTICE && (await notice.getAttribute('target')) === '_blank', 'notice link')
  expect((await row(page, 'SPMIDNIGHT').locator('a.code-notice').count()) === 0, 'a notice link without a notice')
  // 복사
  await first.getByRole('button', { name: 'SILVERPALACE1214 복사' }).click()
  await first.getByRole('button', { name: 'SILVERPALACE1214 복사됨' }).waitFor({ timeout: 3000 })
  expect((await page.evaluate(() => navigator.clipboard.readText())) === 'SILVERPALACE1214', 'clipboard')
  // 받아 오는 목록이 아니라서 "방금 확인" 같은 확인 시각을 붙이지 않는다
  expect((await page.locator('.codes .card-head .badge').count()) === 0, `a checked-at badge: ${await page.locator('.codes .card-head').innerText()}`)
  // 쓰는 법 안내와 출처
  const hint = (await page.locator('.codes .hint').last().innerText()).replace(/\s+/g, ' ')
  for (const part of ['교환 페이지', '로그인', '캐릭터당 한 번', '우편', '30일', '실버 팰리스 공식 공지']) expect(hint.includes(part), `hint lacks "${part}": ${hint}`)
  expect((await page.locator('.codes .hint a').last().getAttribute('href')) === 'https://silverpalace.elementagames.com/ko-kr/news', 'source link')
  const footer = (await page.locator('.footer').innerText()).replace(/\s+/g, ' ')
  expect(footer.includes('비공식 팬 사이트이며 Elementa와 관련이 없어요'), `footer: ${footer.slice(0, 200)}`)
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  await page.screenshot({ path: shot('pc-dark'), fullPage: true })
  return hint.slice(0, 60)
}, { colorScheme: 'dark' })

for (const timezoneId of ['America/Los_Angeles', 'UTC', 'Pacific/Kiritimati']) {
  await run(`time zone ${timezoneId}: Korean time on the row`, async (page) => {
    await open(page)
    await page.locator('.code-row').first().waitFor()
    expect((await row(page, 'SILVERPALACE1214').locator('.code-expiry').innerText()) === '12월 22일 오전 12:59까지', await row(page, 'SILVERPALACE1214').locator('.code-expiry').innerText())
    expect((await row(page, 'SPMIDNIGHT').locator('.code-expiry').innerText()) === '12월 20일 오전 8:59까지', 'utc-midnight code')
    return 'ok'
  }, { timezoneId })
}

await run('used marks are kept under this game and hide the deadline from 오늘 한눈에', async (page) => {
  await page.goto(`${BASE}/#silverpalace/today`, { waitUntil: 'networkidle' })
  await page.locator('.today-item').first().waitFor()
  const item = page.locator('.today-item[data-game="silverpalace"]')
  const text = (await item.innerText()).replace(/\s+/g, ' ')
  // 12월 22일 01:00(한국 시간)에 끝난다
  expect(text.includes('실팰') && text.includes('리딤코드 마감') && text.includes('SILVERPALACE1214') && text.includes('리액터 결정 1,600'), `today row: ${text}`)
  expect((await page.locator('.future-group', { has: item }).locator('.future-day').innerText()).includes('12월 22일'), 'day of the deadline')
  expect((await item.locator('a.limbus-title').getAttribute('href')) === '#silverpalace/codes', 'link of the today row')
  expect((await page.locator('.checklist-chips .chip, .chip').filter({ hasText: '실팰' }).count()) >= 1, 'no game chip for 실팰')
  await item.locator('a.limbus-title').click()
  await page.locator('.code-row').first().waitFor()
  await page.getByRole('checkbox', { name: 'SILVERPALACE1214 사용완료' }).check()
  expect((await row(page, 'SILVERPALACE1214').getAttribute('class')).includes('used'), 'row not marked')
  expect((await page.locator('.code-summary').innerText()).replace(/\s+/g, ' ') === '안 쓴 코드 1개 · 사용완료 1개', await page.locator('.code-summary').innerText())
  const saved = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.codes.used.v1')))
  expect(JSON.stringify(saved) === JSON.stringify({ silverpalace: ['SILVERPALACE1214'] }), JSON.stringify(saved))
  await page.reload({ waitUntil: 'networkidle' })
  expect(await page.getByRole('checkbox', { name: 'SILVERPALACE1214 사용완료' }).isChecked(), 'not remembered')
  await page.goto(`${BASE}/#silverpalace/today`, { waitUntil: 'networkidle' })
  await page.locator('.today').first().waitFor().catch(() => {})
  await page.waitForTimeout(400)
  expect((await page.locator('.today-item[data-game="silverpalace"]').count()) === 0, 'a used code is still on 오늘 한눈에')
  return text.slice(0, 80)
})

await run('a new code shows as news until its screen is opened', async (page, context) => {
  await context.route('**/api/news', async (route) => {
    const res = await route.fetch()
    const body = await res.json().catch(() => ({ games: {} }))
    body.games = { ...(body.games ?? {}), silverpalace: { codes: ['SILVERPALACE1214', 'BRANDNEWCODE'], broadcasts: null, rewards: null } }
    await route.fulfill({ response: res, json: body })
  })
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  // 처음 온 사람에게는 꼬리표를 붙이지 않는다: 본 적 있는 목록을 넣어 두고 다시 연다
  await page.evaluate(() => {
    const key = 'warpluck.seen.v1'
    const seen = JSON.parse(localStorage.getItem(key) ?? '{}')
    seen['silverpalace:codes'] = ['SILVERPALACE1214']
    localStorage.setItem(key, JSON.stringify(seen))
  })
  await page.reload({ waitUntil: 'networkidle' })
  const tab = page.locator('.game-switcher .game-tab[data-game="silverpalace"]')
  await tab.locator('.news-dot').waitFor({ timeout: 5000 })
  await tab.click()
  await page.locator('.code-row').first().waitFor()
  await page.waitForTimeout(400)
  expect((await page.locator('.game-switcher .game-tab[data-game="silverpalace"] .news-dot').count()) === 0, 'dot still there after opening')
  const seen = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.seen.v1'))['silverpalace:codes'])
  expect(seen.includes('BRANDNEWCODE'), `seen ${JSON.stringify(seen)}`)
  return 'dot → cleared'
})

await run('the accent is silver, and readable in both themes', async (page) => {
  const contrast = (a, b) => {
    const lum = (color) => {
      const hex = color.length === 4 ? `#${[...color.slice(1)].map((c) => c + c).join('')}` : color
      const [r, g, bl] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
      return 0.2126 * r + 0.7152 * g + 0.0722 * bl
    }
    const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x)
    return (hi + 0.05) / (lo + 0.05)
  }
  const out = []
  for (const [theme, accent] of [['dark', '#c9d2e8'], ['light', '#46536e']]) {
    await page.emulateMedia({ colorScheme: theme })
    // 같은 주소로 다시 가면 새로 열리지 않아서 밝기가 그대로 남는다: 빈 화면을 거쳐 새로 연다
    await page.goto('about:blank')
    await open(page)
    await page.waitForFunction((want) => document.documentElement.dataset.theme === want, theme, { timeout: 5000 })
    await page.locator('.code-row').first().waitFor()
    const vars = await page.evaluate(() => {
      const style = getComputedStyle(document.documentElement)
      return ['--accent', '--accent-strong', '--on-accent', '--bg', '--surface'].map((name) => style.getPropertyValue(name).trim())
    })
    expect(vars[0] === accent, `${theme} accent ${vars[0]}`)
    // 강조색 글(링크)은 바탕 위에서, 버튼 글은 강조색 위에서 4.5:1 넘게
    for (const [a, b, what] of [[vars[0], vars[3], 'accent on bg'], [vars[0], vars[4], 'accent on surface'], [vars[2], vars[0], 'text on accent'], [vars[2], vars[1], 'text on strong accent']])
      expect(contrast(a, b) >= 4.5, `${theme} ${what}: ${contrast(a, b).toFixed(2)} (${a} on ${b})`)
    const v = await axe(page)
    expect(v.length === 0, `${theme} axe ${v}`)
    out.push(`${theme} ${vars[0]} ${contrast(vars[0], vars[3]).toFixed(1)}:1`)
    await page.screenshot({ path: shot(`pc-${theme}`), fullPage: true })
  }
  return out.join(', ')
})

await run('no codes, a list never fetched, and a turned-off server each say so', async (page, context) => {
  let answer = { json: list([]) }
  await context.unroute('**/api/silverpalace/codes')
  await context.route('**/api/silverpalace/codes', (route) => route.fulfill(answer))
  await open(page)
  await page.getByText('지금 쓸 수 있는 코드가 없어요.').waitFor({ timeout: 5000 })
  expect((await page.locator('.code-row').count()) === 0 && (await page.locator('.code-used-note').count()) === 0, 'rows or the used note with no codes')
  expect((await page.locator('.codes .hint').count()) === 1, 'the how-to hint is gone')
  answer = { json: list([], { checkedAt: null }) }
  await page.reload({ waitUntil: 'networkidle' })
  await page.getByText('지금은 코드 목록을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.').waitFor({ timeout: 5000 })
  answer = { status: 503, contentType: 'application/problem+json', body: JSON.stringify({ status: 503, detail: '지금은 실버 팰리스 리딤코드를 볼 수 없어요.' }) }
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.codes [role="alert"]', { hasText: '지금은 실버 팰리스 리딤코드를 볼 수 없어요.' }).waitFor({ timeout: 5000 })
  return 'ok'
}, { allow: /503|Failed to load resource/ })

// 배포 중간(새 화면 + 예전 서버): 예전 서버는 이 주소를 모른다(404). 깨진 응답도 안내만 보여 준다
const BROKEN = [
  ['404 from an older server', { status: 404, contentType: 'application/json', body: JSON.stringify({ status: 404, error: 'Not Found', path: '/api/silverpalace/codes' }) }],
  ['404 html', { status: 404, contentType: 'text/html', body: '<html>404</html>' }],
  ['502', { status: 502, contentType: 'text/html', body: '<html>bad gateway</html>' }],
  ['broken json', { status: 200, contentType: 'application/json', body: '{"game":"silverpalace","codes":[' }],
  ['null', { status: 200, contentType: 'application/json', body: 'null' }],
  ['empty object', { status: 200, contentType: 'application/json', body: '{}' }],
  ['codes is not a list', { json: list('SILVERPALACE1214') }],
  ['codes is an object', { json: list({ code: 'SILVERPALACE1214' }) }],
  ['html with 200', { status: 200, contentType: 'text/html', body: '<!doctype html><html></html>' }],
]
await run('an older server and broken answers leave a notice, not a blank screen', async (page, context) => {
  let answer = BROKEN[0][1]
  await context.unroute('**/api/silverpalace/codes')
  await context.route('**/api/silverpalace/codes', (route) => route.fulfill(answer))
  for (const [name, broken] of BROKEN) {
    answer = broken
    await page.goto(`${BASE}/#starrail/updates`, { waitUntil: 'networkidle' })
    await open(page)
    await page.waitForTimeout(300)
    expect((await page.locator('h1').innerText()) === '리딤코드', `${name}: heading`)
    expect((await page.locator('#codes-title').count()) === 1 && (await page.locator('.code-row').count()) === 0, `${name}: card`)
    const said = (await page.locator('.codes [role="alert"], .codes .muted').allInnerTexts()).join(' ').trim()
    expect(said.length > 0 && !/undefined|NaN|\[object/.test(await page.locator('main, #root').first().innerText()), `${name}: says "${said}"`)
    expect((await page.locator('.piece-failed').count()) === 0, `${name}: the screen piece failed`)
  }
  return `${BROKEN.length} answers`
}, { allow: /404|502|Failed to load resource/ })

for (const width of [320, 345, 360, 390, 768, 1024]) {
  await run(`width ${width}: fits, and the phone header stays on one row`, async (page) => {
    await open(page)
    await page.locator('.code-row').first().waitFor()
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}px`)
    // 줄 안의 글이 칸 밖으로 나가지 않는다
    const clipped = await page.locator('.code-row').evaluateAll((rows) =>
      rows.flatMap((li) => [...li.querySelectorAll('.code-value, .code-rewards, .code-expiry, .code-redeem, .code-notice, button')].filter((el) => {
        const [a, b] = [el.getBoundingClientRect(), li.getBoundingClientRect()]
        return a.left < b.left - 1 || a.right > b.right + 1
      }).map((el) => el.className || el.tagName)),
    )
    expect(clipped.length === 0, `outside the row: ${clipped}`)
    if (width >= 346 && width <= 400) {
      const tops = await page.evaluate(() => ['.brand', '.sidebar-login', '.game-select', '.sidebar-today', '.theme-toggle'].map((q) => { const r = document.querySelector(q).getBoundingClientRect(); return Math.round(r.top + r.height / 2) }))
      expect(Math.max(...tops) - Math.min(...tops) <= 6, `the first header row wrapped: ${tops}`)
      expect((await page.locator('.game-select-value').innerText()).trim() === '실팰', `short name on a phone: ${await page.locator('.game-select-value').innerText()}`)
    }
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    if (width === 360) await page.screenshot({ path: shot('phone-light-360'), fullPage: true })
    return 'ok'
  }, { viewport: { width, height: 780 }, colorScheme: 'light', isMobile: width < 500, hasTouch: width < 500 })
}

// ---- 특별방송

const BROADCASTS_URL = '**/api/broadcasts/silverpalace'
const CHANNEL = 'https://www.youtube.com/@SilverPalace-Official'
const broadcast = (id, title, startsAt) => ({
  id: `silverpalace-yt-${id}`,
  game: 'silverpalace',
  region: null,
  title,
  startsAt,
  watchUrl: `https://www.youtube.com/watch?v=${id}`,
  noticeUrl: null,
  postedAt: startsAt,
})
// 지금은 한국 시간 12월 14일 오후 1시. 다음 방송은 12월 26일 오후 9시(= 12:00 UTC), 출시 프리뷰는 12월 5일 오후 9시
const NEXT = broadcast('spPreview11', 'Version 1.1 Special Preview', '2026-12-26T12:00:00Z')
const PAST = broadcast('HzGn6Ywz0Sk', 'Official Launch Special Preview', '2026-12-05T12:00:00Z')
const broadcastList = (broadcasts, extra = {}) => ({ game: 'silverpalace', broadcasts, checkedAt: NOW, stale: false, ...extra })
const openBroadcasts = async (page, context, body) => {
  await context.unroute(BROADCASTS_URL)
  await context.route(BROADCASTS_URL, (route) => (typeof body === 'function' ? body(route) : route.fulfill({ json: body })))
  await page.goto('about:blank')
  await page.goto(`${BASE}/#silverpalace/broadcasts`, { waitUntil: 'networkidle' })
  await page.locator('.broadcasts').waitFor({ timeout: 10000 })
}

await run('broadcasts: the next one with its Korean time and the past one folded away', async (page, context) => {
  await openBroadcasts(page, context, broadcastList([PAST, NEXT]))
  expect((await page.title()) === '특별방송 · 실팰 | 워프럭', `title ${await page.title()}`)
  expect((await page.locator('#broadcasts-title').innerText()).trim() === '실버 팰리스 특별방송', await page.locator('#broadcasts-title').innerText())
  expect((await page.locator('.site-nav .nav-item[aria-current="page"]').innerText()).trim() === '특별방송', 'menu item not current')
  const rows = page.locator('.broadcasts > .broadcast-list .broadcast-row')
  expect((await rows.count()) === 1, `rows ${await rows.count()}`)
  const text = (await rows.first().innerText()).replace(/\s+/g, ' ')
  // 12월 26일은 토요일, 12:00 UTC는 한국 시간 오후 9시. 오늘(14일)부터 12일 뒤
  expect(text.includes('12월 26일 (토)') && text.includes('오후 9:00') && text.includes('12일 뒤') && text.includes('Version 1.1 Special Preview'), text)
  const watch = rows.first().locator('a.broadcast-watch')
  expect((await watch.getAttribute('href')) === NEXT.watchUrl && (await watch.getAttribute('target')) === '_blank', 'watch link')
  expect((await watch.getAttribute('rel')) === 'noreferrer', 'rel')
  // 지난 방송은 접혀 있고, 펼치면 다시 보기 링크가 있다
  const past = page.locator('.broadcast-past')
  expect((await past.locator('summary').innerText()).trim() === '지난 방송 1개', await past.locator('summary').innerText())
  await past.locator('summary').click()
  const old = (await past.locator('.broadcast-row').innerText()).replace(/\s+/g, ' ')
  expect(old.includes('12월 5일 (토)') && old.includes('오후 9:00') && old.includes('지난 방송') && old.includes('Official Launch Special Preview'), old)
  expect((await past.locator('a.code-notice').getAttribute('href')) === PAST.watchUrl, 'replay link')
  // 출처 안내는 공식 유튜브(영어 채널)로 간다
  const source = page.locator('.broadcasts > p.hint a').first()
  expect((await source.innerText()).trim() === '실버 팰리스 공식 유튜브(영어 채널)' && (await source.getAttribute('href')) === CHANNEL, `source ${await source.innerText()}`)
  expect((await overflow(page)) <= 0, 'overflow')
  const issues = await axe(page)
  expect(issues.length === 0, `axe ${issues.join(' ; ')}`)
  await page.screenshot({ path: shot('broadcasts'), fullPage: true })
  return text
})

await run('broadcasts: live now, and in another time zone the hour is still Korean time', async (page, context) => {
  // 30분 전에 시작한 방송
  await openBroadcasts(page, context, broadcastList([broadcast('spLiveNow01', 'Version 1.1 Special Preview', '2026-12-14T03:30:00Z')]))
  const text = (await page.locator('.broadcast-row').first().innerText()).replace(/\s+/g, ' ')
  expect(text.includes('방송 중') && text.includes('12월 14일 (월)') && text.includes('오후 12:30') && text.includes('지금 보기'), text)
  return text
}, { timezoneId: 'America/Los_Angeles' })

await run('broadcasts: none scheduled, the server could not read them, a broken answer, an old server', async (page, context) => {
  await openBroadcasts(page, context, broadcastList([]))
  await page.getByText('예약된 다음 방송이 아직 없어요. 새 버전 전의 방송(Special Preview)이 공식 유튜브에 예약되면 여기에 나와요.').waitFor({ timeout: 10000 })
  expect((await page.locator('.broadcast-row').count()) === 0, 'rows on an empty list')
  // 서버가 한 번도 받지 못했을 때
  await openBroadcasts(page, context, broadcastList([], { checkedAt: null }))
  await page.getByText('지금은 특별방송 일정을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.').waitFor({ timeout: 10000 })
  // 예전에 받아 둔 목록
  await openBroadcasts(page, context, broadcastList([NEXT], { stale: true }))
  await page.getByText('최근 확인에 실패해서 예전에 받아 둔 일정을 보여 주고 있어요.').waitFor({ timeout: 10000 })
  expect((await page.locator('.broadcast-row').count()) === 1, 'stale list not shown')
  // 깨진 응답과 예전 서버: 화면은 남고 그 자리에 안내가 나온다
  for (const [name, answer] of [
    ['not a list', (route) => route.fulfill({ json: { game: 'silverpalace', broadcasts: 'x', checkedAt: NOW, stale: false } })],
    ['null', (route) => route.fulfill({ json: null })],
    ['a row without a title', (route) => route.fulfill({ json: broadcastList([{ id: 'silverpalace-yt-x', startsAt: 'never', watchUrl: 'javascript:alert(1)' }]) })],
    ['html', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<html></html>' })],
    ['404', (route) => route.fulfill({ status: 404, json: { message: 'no' } })],
    ['500', (route) => route.fulfill({ status: 500, body: 'x' })],
  ]) {
    await openBroadcasts(page, context, answer)
    expect((await page.locator('#broadcasts-title').innerText()).trim() === '실버 팰리스 특별방송', `${name}: heading gone`)
    expect((await page.locator('a[href^="javascript"]').count()) === 0, `${name}: a javascript link`)
    expect((await page.locator('.site-nav .nav-item').count()) === 2, `${name}: menu gone`)
  }
  return 'ok'
}, { allow: /Failed to load resource|404|500/ })

for (const width of [320, 360, 768]) {
  await run(`broadcasts fit at ${width}px`, async (page, context) => {
    await openBroadcasts(page, context, broadcastList([PAST, NEXT]))
    await page.locator('.broadcast-past summary').click()
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
    if (width === 360) await page.screenshot({ path: shot('broadcasts-phone'), fullPage: true })
    return 'ok'
  }, { viewport: { width, height: 780 }, isMobile: width < 500, hasTouch: width < 500 })
}

// ---- 실제 서버

await run('real server: the list has the shape of the other code lists, with only usable codes', async (page, context) => {
  const res = await context.request.get(`${BASE}/api/silverpalace/codes`)
  expect(res.status() === 200, `status ${res.status()}`)
  const body = await res.json()
  expect(body.game === 'silverpalace' && body.supported === true && body.stale === false && Array.isArray(body.codes), JSON.stringify(body).slice(0, 200))
  expect(typeof body.checkedAt === 'string' && Math.abs(Date.parse(body.checkedAt) - Date.now()) < 5 * 60_000, `checkedAt ${body.checkedAt}`)
  for (const code of body.codes) {
    expect(/^[A-Z0-9]{4,32}$/.test(code.code), `code ${code.code}`)
    expect(Array.isArray(code.rewards) && code.rewards.every((reward) => typeof reward === 'string' && reward.trim().length > 0), `rewards of ${code.code}`)
    // 기한이 꼭 있고 아직 안 지났다
    expect(typeof code.expiresAt === 'string' && Date.parse(code.expiresAt) > Date.now(), `expiresAt of ${code.code}: ${code.expiresAt}`)
    expect(code.redeemUrl === REDEEM, `redeemUrl of ${code.code}: ${code.redeemUrl}`)
    expect(code.noticeUrl === null || /^https:\/\/silverpalace\.elementagames\.com\//.test(code.noticeUrl), `noticeUrl of ${code.code}: ${code.noticeUrl}`)
  }
  expect(new Set(body.codes.map((code) => code.code)).size === body.codes.length, 'the same code twice')
  // 읽기만 한다
  for (const method of ['post', 'put', 'delete']) {
    const status = (await context.request[method](`${BASE}/api/silverpalace/codes`)).status()
    expect(status >= 400 && status < 500, `${method} → ${status}`)
  }
  // 오늘 한눈에와 새 소식에도 같은 코드가 있다 (30일 안에 끝나는 것)
  const agenda = (await (await context.request.get(`${BASE}/api/agenda?games=starrail,silverpalace`)).json()).items.filter((item) => item.game === 'silverpalace')
  const soon = body.codes.filter((code) => Date.parse(code.expiresAt) - Date.now() < 29 * 86_400_000).map((code) => code.code)
  expect(soon.every((code) => agenda.some((item) => item.kind === 'code-end' && item.title === code && item.dateOnly === false && item.page === 'codes')), `agenda ${JSON.stringify(agenda)} lacks one of ${soon}`)
  // 아는 게임을 알려 주지 않는 화면(이 게임이 생기기 전에 받아 둔 탭)에는 실버 팰리스 일정을 주지 않는다: 그 화면은 모르는 게임을 그리다 멈춘다
  for (const query of ['', '?games=', '?games=genshin,starrail', '?other=1']) {
    const items = (await (await context.request.get(`${BASE}/api/agenda${query}`)).json()).items
    expect(Array.isArray(items) && !items.some((item) => item.game === 'silverpalace'), `/api/agenda${query} gives silverpalace to a screen that does not know it`)
  }
  // 이상한 값으로 물어도 5xx가 없다
  for (const query of ['?games=%00', `?games=${'a,'.repeat(3000)}`, '?games=<script>', '?games=silverpalace&games=starrail', `?games=${'x'.repeat(5000)}`, '?games=SILVERPALACE', '?games=,,,']) {
    const status = (await context.request.get(`${BASE}/api/agenda${query}`)).status()
    expect(status < 500, `/api/agenda${query.slice(0, 30)} → ${status}`)
  }
  const news = (await (await context.request.get(`${BASE}/api/news`)).json()).games.silverpalace
  expect(news && JSON.stringify(news.codes) === JSON.stringify(body.codes.map((code) => code.code)) && Array.isArray(news.broadcasts), `news ${JSON.stringify(news)}`)
  // 특별방송: 다른 게임과 같은 모양이고, 방송마다 공식 유튜브 영상으로 간다
  const broadcasts = await (await context.request.get(`${BASE}/api/broadcasts/silverpalace`)).json()
  expect(broadcasts.game === 'silverpalace' && Array.isArray(broadcasts.broadcasts), JSON.stringify(broadcasts).slice(0, 200))
  for (const broadcast of broadcasts.broadcasts) {
    expect(broadcast.game === 'silverpalace' && /^silverpalace-yt-[A-Za-z0-9_-]{11}$/.test(broadcast.id), `broadcast id ${broadcast.id}`)
    expect(/^https:\/\/www\.youtube\.com\/watch\?v=[A-Za-z0-9_-]{11}$/.test(broadcast.watchUrl), `watchUrl ${broadcast.watchUrl}`)
    expect(typeof broadcast.startsAt === 'string' && !Number.isNaN(Date.parse(broadcast.startsAt)), `startsAt ${broadcast.startsAt}`)
    expect(broadcast.title.length > 0 && !/^Silver\s*Palace\s*[|｜]/i.test(broadcast.title), `title ${broadcast.title}`)
  }
  return `${body.codes.map((code) => code.code).join(', ') || 'no codes now'}`
}, { mock: false, clock: false })

await run('real server: the screen shows what the server gives', async (page, context) => {
  const body = await (await context.request.get(`${BASE}/api/silverpalace/codes`)).json()
  await open(page)
  if (body.codes.length === 0) {
    await page.getByText('지금 쓸 수 있는 코드가 없어요.').waitFor({ timeout: 10000 })
    return 'no codes now'
  }
  await page.locator('.code-row').first().waitFor({ timeout: 10000 })
  const shown = await page.locator('.code-value').allInnerTexts()
  expect(JSON.stringify(shown) === JSON.stringify(body.codes.map((code) => code.code)), `shown ${shown}`)
  expect((await page.locator('a.code-redeem').first().getAttribute('href')) === REDEEM, 'redeem link')
  expect((await page.locator('.code-expiry').count()) === body.codes.length, 'a code without a deadline')
  await page.screenshot({ path: shot('real'), fullPage: true })
  return `${shown.join(', ')} · ${await page.locator('.code-expiry').first().innerText()}`
}, { mock: false, clock: false })

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\n${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
