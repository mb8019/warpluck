// 오늘 한눈에 화면 테스트. 쓰는 법: node tests/today.mjs <base>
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
const shot = (name) => new URL(`../out/today-${name}.png`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
}

// 정해 둔 일정 (지금 = 한국 시간 2026-11-27 14:00)
const NOW = Date.parse('2026-11-27T05:00:00Z')
const item = (id, game, kind, title, at, extra = {}) => ({
  id,
  game,
  kind,
  title,
  detail: null,
  at,
  dateOnly: false,
  tentative: false,
  page: 'codes',
  url: null,
  ...extra,
})
const AGENDA = {
  generatedAt: new Date(NOW - 3 * 60000).toISOString(),
  items: [
    item('b1', 'genshin', 'broadcast', '7.3 버전 특별 방송', '2026-11-27T04:30:00Z', {
      page: 'broadcasts',
      url: 'https://www.youtube.com/watch?v=abc',
    }),
    item('c1', 'eternalreturn', 'code-end', 'KGA26ESPORTS', '2026-11-27T15:00:00Z', { detail: '200 이벤트 NP (7일) · 시즌 조각팩 3개' }),
    item('s1', 'limbus', 'schedule', '오늘 열리는 이벤트', '2026-11-26T15:00:00Z', { dateOnly: true, page: 'futures' }),
    item('e1', 'starrail', 'endgame-end', '허구 이야기', '2026-11-29T20:00:00Z', { detail: '취상 작문', page: 'checklist' }),
    item('r1', 'bluearchive', 'raid-start', '대결전 · 비나', '2026-12-01T02:00:00Z', { tentative: true, page: 'futures' }),
    item('w1', 'limbus', 'reward-end', '광기 ×1,000', '2026-12-03T01:00:00Z', {
      detail: '정기 업데이트 오류 보상',
      page: 'luck',
      url: 'https://store.steampowered.com/x',
    }),
    item('p1', 'bluearchive', 'pickup-end', '세나(사복) · 나구사', '2026-12-08T02:00:00Z', { detail: '팬데믹 해저드', page: 'futures' }),
    item('far', 'wuwa', 'code-end', 'FARCODE', '2026-12-20T15:00:00Z'),
    // 지난 일정과 끝난 방송은 서버가 주더라도 보이지 않아야 한다
    item('old', 'wuwa', 'code-end', 'OLDCODE', '2026-11-27T04:00:00Z'),
    item('b0', 'zzz', 'broadcast', '끝난 방송', '2026-11-27T02:00:00Z', { page: 'broadcasts' }),
  ],
}

async function run(name, fn, options = {}) {
  const { mock = true, allow = null, ...ctx } = options
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...ctx })
  if (mock) {
    await context.clock.install({ time: new Date(NOW) })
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
const groups = (page) =>
  page
    .locator('.future-group')
    .evaluateAll((els) =>
      els.map((el) => ({
        day: el.querySelector('.future-day').textContent.trim(),
        rows: [...el.querySelectorAll('.today-item')].map((li) => li.innerText.replace(/\s+/g, ' ').trim()),
      })),
    )

await run(
  'groups by day, deadlines at midnight belong to the day before',
  async (page) => {
    await page.goto(`${BASE}/#starrail/today`, { waitUntil: 'networkidle' })
    expect((await page.locator('h1').innerText()) === '오늘 한눈에', 'heading')
    expect((await page.locator('.sidebar-today').getAttribute('aria-current')) === 'page', 'sidebar link not current')
    expect((await page.locator('.game-switcher').count()) === 0, 'game tabs shown on a general page')
    const g = await groups(page)
    const days = g.map((x) => x.day)
    expect(days[0].startsWith('오늘') && days[0].includes('11월 27일 (금)'), `first day: ${days[0]}`)
    const today = g[0].rows
    // 방송 중 → 자정까지(이리 쿠폰) → 날짜만 아는 림버스 일정 순서
    expect(today.length === 3, `today rows: ${today.join(' || ')}`)
    expect(today[0].startsWith('방송 중') && today[0].includes('원신') && today[0].includes('특별방송') && today[0].includes('지금 보기'), today[0])
    expect(
      today[1].startsWith('자정까지') && today[1].includes('이리') && today[1].includes('쿠폰 마감') && today[1].includes('KGA26ESPORTS'),
      today[1],
    )
    expect(today[2].startsWith('하루 중') && today[2].includes('림버스'), today[2])
    expect(days[1].startsWith('3일 뒤') && days[1].includes('11월 30일 (월)'), `second day: ${days[1]}`)
    expect(
      g[1].rows[0].startsWith('오전 5:00') &&
        g[1].rows[0].includes('스타레일') &&
        g[1].rows[0].includes('고난이도 초기화') &&
        g[1].rows[0].includes('취상 작문'),
      g[1].rows[0],
    )
    const all = g.flatMap((x) => x.rows).join(' || ')
    expect(all.includes('예상') && all.includes('대결전 · 비나'), 'tentative raid')
    expect(all.includes('오전 10:00 까지') && all.includes('우편 보상 마감'), `limbus reward wording: ${all.slice(0, 600)}`)
    expect(!all.includes('OLDCODE') && !all.includes('끝난 방송'), 'past items shown')
    // 2주 뒤 것은 처음에는 감춘다
    expect(!all.includes('FARCODE'), 'far item shown before asking')
    // 서버에 없는 고난이도 초기화(원신·젠레스·명조)를 일퀘 체크 규칙으로 더한다: 12월 1일 05:00 환상극장
    expect(all.includes('환상극장') && all.includes('원신'), `no local reset: ${all.slice(0, 400)}`)
    await page.getByRole('button', { name: /한 달 뒤까지 보기/ }).click()
    const more = (await groups(page)).flatMap((x) => x.rows).join(' || ')
    expect(more.includes('FARCODE') && more.includes('나선 비경'), 'far items after asking')
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    expect((await overflow(page)) <= 0, 'overflow')
    await page.screenshot({ path: shot('pc-light'), fullPage: true })
    return `${g.length} days`
  },
  { colorScheme: 'light' },
)

await run('rows link to the right pages and the live link opens outside', async (page) => {
  await page.goto(`${BASE}/#genshin/today`, { waitUntil: 'networkidle' })
  const href = (text) => page.locator('.today-item', { hasText: text }).locator('a.limbus-title').getAttribute('href')
  expect((await href('KGA26ESPORTS')) === '#eternalreturn/codes', await href('KGA26ESPORTS'))
  expect((await href('광기 ×1,000')) === '#limbus', await href('광기 ×1,000'))
  expect((await href('대결전 · 비나')) === '#bluearchive/futures', await href('대결전 · 비나'))
  expect((await href('허구 이야기')) === '#starrail/checklist', await href('허구 이야기'))
  const live = page.locator('.today-item', { hasText: '7.3 버전 특별 방송' }).getByRole('link', { name: '지금 보기' })
  expect(
    (await live.getAttribute('href')) === 'https://www.youtube.com/watch?v=abc' && (await live.getAttribute('rel')).includes('noreferrer'),
    'live link',
  )
  await page.locator('.today-item', { hasText: 'KGA26ESPORTS' }).locator('a.limbus-title').click()
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#eternalreturn/codes') && (await page.locator('h1').innerText()) === '쿠폰', page.url())
  return 'ok'
})

await run('hiding a game is remembered in this browser', async (page) => {
  await page.goto(`${BASE}/#genshin/today`, { waitUntil: 'networkidle' })
  const chip = page.getByRole('button', { name: /^블아/ })
  expect((await chip.getAttribute('aria-pressed')) === 'true', 'chip not pressed')
  await chip.click()
  expect(
    !(await groups(page))
      .flatMap((x) => x.rows)
      .join(' ')
      .includes('대결전'),
    'still shown after hiding',
  )
  expect(JSON.parse(await page.evaluate(() => localStorage.getItem('warpluck.today.v1'))).hidden.includes('bluearchive'), 'not saved')
  await page.reload({ waitUntil: 'networkidle' })
  expect((await page.getByRole('button', { name: /^블아/ }).getAttribute('aria-pressed')) === 'false', 'not remembered')
  expect(
    !(await groups(page))
      .flatMap((x) => x.rows)
      .join(' ')
      .includes('대결전'),
    'shown after reload',
  )
  await page.getByRole('button', { name: /^블아/ }).click()
  expect(
    (await groups(page))
      .flatMap((x) => x.rows)
      .join(' ')
      .includes('대결전'),
    'not shown after showing again',
  )
  return 'ok'
})

await run('uses the checklist anchor for zzz and wuwa resets', async (page) => {
  await page.goto(`${BASE}/#zzz/today`, { waitUntil: 'networkidle' })
  // 일퀘 체크에서 젠레스 기준일을 12월 5일로 맞춰 둔 사람
  await page.evaluate(() =>
    localStorage.setItem('warpluck.checklist.v1', JSON.stringify({ visible: ['zzz'], games: { zzz: { checks: {}, anchor: '2026-12-05' } } })),
  )
  await page.reload({ waitUntil: 'networkidle' })
  const g = await groups(page)
  const row = g.flatMap((x) => x.rows.map((r) => `${x.day} :: ${r}`)).find((r) => r.includes('시유 방어전'))
  expect(row && row.includes('12월 5일') && row.includes('오전 5:00') && row.includes('예상'), `zzz reset: ${row}`)
  return row.slice(0, 60)
})

await run(
  'phone: header link, fits the screen (dark)',
  async (page) => {
    await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
    const link = page.locator('.sidebar-today')
    expect(await link.isVisible(), 'header link hidden on phone')
    expect((await overflow(page)) <= 0, `overflow on home ${await overflow(page)}`)
    await page.screenshot({ path: shot('phone-header'), clip: { x: 0, y: 0, width: 390, height: 120 } })
    await link.click()
    await page.waitForTimeout(300)
    expect(page.url().endsWith('#starrail/today'), page.url())
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await page.screenshot({ path: shot('phone-dark'), fullPage: true })
    return 'ok'
  },
  { ...devices['iPhone 13'], colorScheme: 'dark' },
)

await run(
  'narrow phone (360px) header still fits with the new link',
  async (page) => {
    for (const hash of ['#starrail', '#zzz/plan', '#bluearchive', '#ggst', '#eternalreturn/today']) {
      await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
      const o = await overflow(page)
      expect(o <= 0, `${hash} overflow ${o}`)
    }
    return 'ok'
  },
  { viewport: { width: 360, height: 740 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true },
)

await run(
  'real data: page loads from the server list',
  async (page) => {
    await page.goto(`${BASE}/#limbus/today`, { waitUntil: 'networkidle' })
    await page.locator('.today .card').waitFor()
    const api = await (await page.request.get(`${BASE}/api/agenda?games=genshin,starrail,zzz,wuwa,bluearchive,ggst,limbus,eternalreturn,maplestory,silverpalace,trickcal,lostark`)).json()
    expect(Array.isArray(api.items) && typeof api.generatedAt === 'string', 'api shape')
    const text = await page.locator('.today').innerText()
    const soon = api.items.filter((i) => Date.parse(i.at) - Date.now() <= 14 * 86400000 && Date.parse(i.at) > Date.now() && !i.dateOnly)
    for (const i of soon.slice(0, 5)) expect(text.includes(i.title), `missing ${i.title}`)
    await page.screenshot({ path: shot('pc-real'), fullPage: true })
    return `${api.items.length} items from the server, ${soon.length} within two weeks`
  },
  { mock: false },
)

await run(
  'server error shows a message',
  async (page, context) => {
    await context.route('**/api/agenda*', (route) => route.fulfill({ status: 502, body: '<html>bad gateway</html>', contentType: 'text/html' }))
    await page.goto(`${BASE}/#starrail/today`, { waitUntil: 'networkidle' })
    await page.getByRole('alert').waitFor()
    return (await page.getByRole('alert').innerText()).slice(0, 60)
  },
  { mock: false, allow: /status of 502/ },
)

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
