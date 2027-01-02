// 실버 팰리스(운 분석·뽑기 계획·리딤코드·특별방송·일퀘 체크) 테스트. 쓰는 법: node tests/silverpalace.mjs <base>
// 리딤코드·특별방송 화면은 정해 둔 목록(서버 응답을 흉내 냄)으로 보고, 마지막에 실제 서버 응답의 모양을 본다.
// 운 분석·뽑기 계획은 실제 서버의 계산을 공지의 숫자로 따로 짠 계산(아래 hazardOf)과 견준다: 앱 코드를 쓰지 않는다.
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

/** 보상 소식: 기한이 있는 우편, 아직 안 열린 이벤트, 기한 없는 코드, 이미 끝난 것 */
const POST = 'https://www.youtube.com/post/UgkxTESTPOST0001'
const reward = (id, extra) => ({ id, kind: 'mail', title: id, items: [], codes: [], postedAt: '2026-12-13T04:00:00Z', from: null, until: null, url: POST, ...extra })
const REWARDS = {
  rewards: [
    // 12월 20일 23:59(UTC+8)까지 = 한국 시간 12월 21일 오전 12:59까지
    reward('Additional Compensation', { items: ['리액터 결정 ×300', '안정제 ×15'], until: '2026-12-20T15:59:00Z' }),
    reward('Event Details', { kind: 'event', items: ['온스'], from: '2026-12-16T20:00:00Z', until: '2026-12-30T19:59:59Z' }),
    reward('Code Gift', { kind: 'code', codes: ['POSTCODE1'] }),
    reward('Already Over', { items: ['온스 ×1'], until: '2026-12-14T03:59:00Z' }),
  ],
  checkedAt: NOW,
  stale: false,
}

async function run(name, fn, options = {}) {
  const { codes = CODES, clock = true, mock = true, allow = null, ...ctx } = options
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...ctx })
  if (clock) await context.clock.install({ time: new Date(NOW) })
  if (mock) {
    await context.route('**/api/silverpalace/codes', (route) => (typeof codes === 'function' ? codes(route) : route.fulfill({ json: codes })))
    await context.route('**/api/silverpalace/rewards', (route) => route.fulfill({ json: REWARDS }))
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
const open = async (page, hash = '#silverpalace/codes') => {
  await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
  await page.locator('.codes').waitFor({ timeout: 10000 })
}

const openLuck = async (page, hash = '#silverpalace') => {
  await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
  await page.locator('#sp-luck-title').waitFor({ timeout: 10000 })
}
const STORE = 'warpluck.silverpalace.v1'
/**
 * 따로 짠 계산. 공지(「개막 규칙 설명」과 12월 19일의 「스튜디오 편지」)의 숫자: 기본 확률, 확정 횟수,
 * 확률이 오르기 시작하는 순번(start, 66번째)과 확정 바로 앞 순번의 확률(top). 그 사이는 고르게 오른다고 본다
 */
const MODELS = {
  LIMITED_CHARACTER: { base: 0.004, start: 66, top: 0.3, hard: 100 },
  LIMITED_WEAPON: { base: 0.004, start: 66, top: 0.144, hard: 80 },
  STANDARD_CHARACTER: { base: 0.008, start: 66, top: 0.358, hard: 80 },
  STANDARD_WEAPON: { base: 0.008, start: 66, top: 0.358, hard: 80 },
}
/** n번째 개막에서 나올 확률 */
const hazardOf = ({ base, start, top, hard }) => (n) => (n >= hard ? 1 : n < start ? base : base + ((n - start + 1) * (top - base)) / (hard - start))
/** 하나를 얻기까지의 평균 횟수 = Σ (n번째 전까지 안 나왔을 확률) */
const expectedPulls = (model) => {
  const hazard = hazardOf(model)
  let alive = 1
  let total = 0
  for (let n = 1; n <= model.hard; n++) {
    total += alive
    alive *= 1 - hazard(n)
  }
  return total
}
/** 지금 횟수 pity에서 pulls번 안에 copies개를 얻을 확률: (얻은 수, 쌓인 횟수)마다의 확률을 한 번씩 밀어 간다 */
const chanceOf = (model, pity, copies, pulls) => {
  const hazard = hazardOf(model)
  let states = new Map([[`0:${pity}`, 1]])
  let done = 0
  for (let i = 0; i < pulls; i++) {
    const next = new Map()
    const add = (key, value) => next.set(key, (next.get(key) ?? 0) + value)
    for (const [key, value] of states) {
      const [got, count] = key.split(':').map(Number)
      const hit = hazard(count + 1)
      if (got + 1 >= copies) done += value * hit
      else add(`${got + 1}:0`, value * hit)
      add(`${got}:${count + 1}`, value * (1 - hit))
    }
    states = next
  }
  return done
}
// 화면과 같은 규칙: 0과 100에 붙은 값은 "미만·이상"
const pct = (c) => (c >= 1 ? '100%' : c >= 0.999 ? '99.9% 이상' : c <= 0 ? '0%' : c < 0.001 ? '0.1% 미만' : `${(c * 100).toFixed(1)}%`)
/** 운 분석에 기록을 하나 적는다 */
const addPickup = async (page, count, name = '') => {
  if (name) await page.locator('.pickup-form .name-input').fill(name)
  await page.locator('.pickup-form .number-input').fill(String(count))
  await page.getByRole('button', { name: '기록 추가' }).click()
}
/** 고친 뒤의 계산이 끝나기를 기다린다 (350ms 뒤에 묻는다) */
const settledLuck = async (page) => {
  await page.waitForTimeout(500)
  await page.locator('.results:not([aria-busy="true"])').waitFor({ timeout: 10000 })
}
const settledPlan = async (page) => {
  await page.waitForTimeout(450)
  await page.locator('.plan-result:not([data-loading])').waitFor({ timeout: 10000 })
}

await run('the game opens on 운 분석; the menu has 운 분석, 뽑기 계획, 버전 재화, 리딤코드 and 특별방송', async (page) => {
  await openLuck(page)
  expect((await page.title()) === '운 분석 · 실팰 | 워프럭', `title ${await page.title()}`)
  expect((await page.locator('h1').innerText()) === '개막 운 분석', 'heading')
  const menu = await page.locator('.site-nav .nav-item').allInnerTexts()
  expect(menu.map((item) => item.trim()).join() === '운 분석,뽑기 계획,버전 재화,리딤코드,특별방송', `menu ${JSON.stringify(menu)}`)
  expect((await page.locator('.site-nav .nav-item').first().getAttribute('aria-current')) === 'page', 'menu item not current')
  expect((await page.locator('.site-nav [aria-current="page"]').count()) === 1, 'more than one menu item is current')
  expect((await page.locator('html').getAttribute('data-game')) === 'silverpalace', 'data-game')
  expect((await page.locator('.game-select-value').innerText()).trim() === '실버 팰리스', await page.locator('.game-select-value').innerText())
  // 운 분석의 게임 탭: 운 분석이 있는 게임들 사이에 실버 팰리스도 있고 지금 고른 것이다
  const luckTab = page.locator('.game-switcher .game-tab[data-game="silverpalace"]')
  expect((await luckTab.count()) === 1 && (await luckTab.getAttribute('aria-pressed')) === 'true', `luck game tab: pressed=${await luckTab.getAttribute('aria-pressed')}`)
  // 리딤코드는 제 주소로
  await open(page)
  expect((await page.title()) === '리딤코드 · 실팰 | 워프럭', `title ${await page.title()}`)
  expect((await page.locator('h1').innerText()) === '리딤코드', 'heading of codes')
  expect((await page.locator('#codes-title').innerText()).trim() === '실버 팰리스 리딤코드', await page.locator('#codes-title').innerText())
  expect((await page.locator('.site-nav [aria-current="page"]').innerText()).trim() === '리딤코드', 'codes not current in the menu')
  // 리딤코드 화면의 게임 탭: 코드가 있는 게임들 사이에 실버 팰리스도 있고 지금 고른 것이다
  const tab = page.locator('.game-switcher .game-tab[data-game="silverpalace"]')
  expect((await tab.count()) === 1 && (await tab.getAttribute('aria-pressed')) === 'true', `game tab: pressed=${await tab.getAttribute('aria-pressed')}`)
  // 이 게임에 없는 화면(기록을 불러올 길이 없어서 가챠 기록·운 비교는 없다)의 주소로 바꿔도 보던 화면에 남고,
  for (const hash of ['#silverpalace/futures', '#silverpalace/records', '#silverpalace/compare']) {
    await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
    await page.locator('.code-row').first().waitFor({ timeout: 10000 })
    expect((await page.locator('h1').innerText()) === '리딤코드', `${hash}: ${await page.locator('h1').innerText()}`)
  }
  // 그 주소로 처음 열면 첫 화면(운 분석)이 뜬다
  for (const hash of ['#silverpalace/futures', '#silverpalace/records', '#silverpalace/compare']) {
    await page.goto('about:blank')
    await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
    await page.locator('#sp-luck-title').waitFor({ timeout: 10000 })
    expect((await page.locator('h1').innerText()) === '개막 운 분석', `${hash} opened fresh: ${await page.locator('h1').innerText()}`)
  }
  // 다른 게임에서 게임 고르기로 온다 (키보드)
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  const button = page.locator('.game-select-button')
  await button.focus()
  await page.keyboard.press('Enter')
  const options = page.locator('.game-select-list')
  await options.waitFor()
  const names = await page.locator('.game-select-name').allInnerTexts()
  expect(names.some((name) => name.trim() === '실버 팰리스'), `game list ${JSON.stringify(names)}`)
  for (let i = 0; i < 12; i++) {
    if ((await options.getAttribute('aria-activedescendant'))?.endsWith('silverpalace')) break
    await page.keyboard.press('ArrowDown')
  }
  await page.keyboard.press('Enter')
  await options.waitFor({ state: 'detached' })
  await page.locator('#sp-luck-title').waitFor({ timeout: 10000 })
  expect(page.url().endsWith('#silverpalace'), `url ${page.url()}`)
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

await run('reward posts: items, the deadline in Korean time, the link; what ended is left out', async (page) => {
  const out = []
  for (const theme of ['light', 'dark']) {
    for (const width of [360, 1280]) {
      await page.emulateMedia({ colorScheme: theme })
      await page.setViewportSize({ width, height: 900 })
      await open(page)
      const card = page.locator('section', { has: page.locator('#sp-rewards-title') })
      await card.locator('.limbus-item').first().waitFor({ timeout: 5000 })
      const rows = await card.locator('.limbus-item').allInnerTexts()
      expect(rows.length === 3, `${rows.length} rows`)
      expect(/우편 보상/.test(rows[0]) && rows[0].includes('12월 21일 오전 12:59까지') && rows[0].includes('리액터 결정 ×300 · 안정제 ×15') && rows[0].includes('12월 13일 (일)쯤 올라옴'), rows[0])
      // 12월 17일 오전 5시부터, 12월 31일 오전 4:59까지
      expect(/이벤트 보상/.test(rows[1]) && rows[1].includes('12월 17일 (목)부터') && rows[1].includes('12월 31일 오전 4:59까지'), rows[1])
      expect(rows[2].includes('코드 POSTCODE1') && rows[2].includes('기한은 글에 없어요'), rows[2])
      expect((await card.locator('.limbus-item a').first().getAttribute('href')) === POST, 'link')
      expect((await overflow(page)) <= 0, `overflow at ${width}`)
      const problems = await axe(page)
      expect(problems.length === 0, `axe ${theme} ${width}: ${problems.join(', ')}`)
      await page.screenshot({ path: shot(`rewards-${theme}-${width}`), fullPage: true })
      out.push(`${theme} ${width}`)
    }
  }
  return out.join(', ')
})

await run('reward posts: an older server and odd answers leave a line, and the codes stay', async (page, context) => {
  let answer
  await context.unroute('**/api/silverpalace/rewards')
  await context.route('**/api/silverpalace/rewards', (route) => route.fulfill(answer))
  const card = page.locator('section', { has: page.locator('#sp-rewards-title') })
  for (const [name, response, text] of [
    ['404', { status: 404, json: { status: 404 } }, '받아 오지 못했어요'],
    ['html', { status: 200, contentType: 'text/html', body: '<html></html>' }, '받아 오지 못했어요'],
    ['null', { json: null }, '받아 오지 못했어요'],
    ['not a list', { json: { ...REWARDS, rewards: 'x' } }, '받아 오지 못했어요'],
    ['never fetched', { json: { rewards: [], checkedAt: null, stale: false } }, '받아 오지 못했어요'],
    ['empty', { json: { ...REWARDS, rewards: [] } }, '보상 소식이 없어요'],
    ['stale', { json: { ...REWARDS, stale: true } }, '예전에 받아 둔 소식'],
    ['odd rows', { json: { ...REWARDS, rewards: [null, 7, {}, reward('x', { items: 'x' }), reward('Odd', { kind: '?', items: ['온스'], until: 'soon', from: 5, postedAt: 'x', url: 'javascript:alert(1)' })] } }, 'Odd'],
  ]) {
    answer = response
    // 주소의 #만 같으면 다시 받지 않아서 새로 고친다
    await open(page)
    await page.reload({ waitUntil: 'networkidle' })
    await card.getByText(text).first().waitFor({ timeout: 5000 }).catch(() => { throw new Error(`${name}: no "${text}"`) })
    expect((await page.locator('.code-row').count()) === 2, `${name}: codes gone`)
    expect((await card.locator('a[href^="javascript"]').count()) === 0 && !/NaN|Invalid|undefined/.test(await card.innerText()), `${name}: ${await card.innerText()}`)
  }
  return 'ok'
}, { allow: /404|Failed to load resource/ })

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
    expect((await page.locator('.site-nav .nav-item').count()) === 5, `${name}: menu gone`)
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

// ---- 운 분석 (직접 적기)

await run('luck: typed records give the list, the counts and the numbers of the server; names stay in this browser', async (page) => {
  const sent = []
  page.on('request', (request) => {
    if (request.url().endsWith('/api/silverpalace/luck')) sent.push(request.postData() ?? '')
  })
  await openLuck(page)
  expect((await page.locator('.results').count()) === 0 && (await page.getByText('5성이 나온 횟수를 하나 이상 적거나').count()) === 1, 'not empty at first')
  expect(sent.length === 0, 'asked the server with nothing typed')
  expect((await page.getByRole('tab').allInnerTexts()).map((text) => text.replace(/\s+/g, '')).join() === '기간한정공연0,기간한정독백0,상설공연0,상설독백0', `tabs ${await page.getByRole('tab').allInnerTexts()}`)
  // 기간 한정 공연: 41번째, 100번째(확정), 7번째에 나왔고 지금 57회 쌓였다
  await addPickup(page, 41, '첫 번째 탐정')
  await addPickup(page, 100)
  await addPickup(page, 7, '<b>굵게</b>')
  await page.locator('#sp-current').fill('57')
  const answer = page.waitForResponse((response) => response.url().endsWith('/api/silverpalace/luck') && response.request().postData().includes('"current":57') && response.request().postData().includes('[41,100,7]'))
  const body = await (await answer).json()
  await settledLuck(page)
  // 목록: 최근에 적은 것이 위로, 확정에서 나온 것에는 꼬리표, 이름을 안 적은 것은 "이름 없음"
  const rows = (await page.locator('.stack-row').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
  expect(rows.length === 3 && rows[0].startsWith('<b>굵게</b>') && rows[0].includes('7회') && rows[1].startsWith('이름 없음') && rows[1].includes('100회 확정') && rows[2].startsWith('첫 번째 탐정') && rows[2].includes('41회'), `rows ${JSON.stringify(rows)}`)
  expect((await page.locator('.stack-row b').count()) === 0, 'a typed name became markup')
  expect((await page.locator('#sp-tab-LIMITED_CHARACTER .tab-count').innerText()) === '3', 'tab count')
  // 서버에는 이름 없이 숫자만 갔다
  expect(sent.length >= 1 && !sent.some((text) => text.includes('탐정') || text.includes('굵게') || text.includes('name')), `names were sent: ${sent.at(-1)}`)
  const last = JSON.parse(sent.at(-1))
  expect(JSON.stringify(Object.keys(last)) === '["stacks"]' && last.stacks.every((stack) => JSON.stringify(Object.keys(stack)) === '["kind","pickups","current"]'), `request ${sent.at(-1)}`)
  // 숫자: 평균은 (41 + 100 + 7) / 3 = 49.3, 기대는 따로 계산한 평균(67.1), 계산한 개막은 148 + 57 = 205
  const expected = expectedPulls(MODELS.LIMITED_CHARACTER)
  expect(expected.toFixed(1) === '67.1', `oracle ${expected}`)
  const stats = (await page.locator('.summary .summary-stats').innerText()).replace(/\s+/g, ' ')
  expect(stats.includes('계산한 개막 205회') && stats.includes('적은 5성 3개') && stats.includes('평균 횟수 49.3') && stats.includes('기대 67.1') && stats.includes('기대보다 17.8회 빨리'), `stats ${stats}`)
  expect(body.overall.averagePity === 49.3 && body.overall.expectedAveragePity === 67.1 && body.overall.pulls === 205, `server ${JSON.stringify(body.overall)}`)
  // 평균보다 훨씬 빨리 얻었으니 운이 좋은 쪽이다. 화면의 숫자는 서버가 준 그대로
  expect(body.overall.topPercent > 0 && body.overall.topPercent < 50, `topPercent ${body.overall.topPercent}`)
  expect((await page.locator('.summary-percent').innerText()).includes(String(body.overall.topPercent)), `percent ${await page.locator('.summary-percent').innerText()} vs ${body.overall.topPercent}`)
  expect((await page.locator('.summary .eyebrow').innerText()) === '실버 팰리스 개막 운', 'eyebrow')
  const card = (await page.locator('.card.banner', { has: page.locator('#sp-stack-LIMITED_CHARACTER') }).innerText()).replace(/\s+/g, ' ')
  for (const part of ['기간 한정 공연', '한정 5성 캐릭터 평균 49.3회 · 기대 67.1회보다 17.8회 빨랐어요', '한정 5성 캐릭터 3명', '0.4%', '종합 1.4%', '지금 57회', '한정 5성 캐릭터 확정까지 43회']) expect(card.includes(part), `card lacks "${part}": ${card}`)
  expect((await page.locator('.card.banner').count()) === 1, 'cards of stacks without records')
  // 이 브라우저에는 이름까지 남고, 다시 열어도 그대로다
  const saved = await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), STORE)
  expect(saved.LIMITED_CHARACTER.current === 57 && saved.LIMITED_CHARACTER.pickups.map((entry) => `${entry.name}:${entry.count}`).join() === '첫 번째 탐정:41,:100,<b>굵게</b>:7', JSON.stringify(saved.LIMITED_CHARACTER))
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
  await page.screenshot({ path: shot('luck-pc-dark'), fullPage: true })
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.stack-row').first().waitFor()
  await settledLuck(page)
  expect((await page.locator('.stack-row').count()) === 3 && (await page.locator('#sp-current').inputValue()) === '57', 'not remembered')
  expect((await page.locator('.summary-percent').innerText()).includes(String(body.overall.topPercent)), 'another number after reload')
  // 하나를 지우면 목록과 숫자가 바뀐다: (41 + 7) / 2 = 24
  await page.getByRole('button', { name: '이름 없음 100회 기록 지우기' }).click()
  await page.waitForResponse((response) => response.url().endsWith('/api/silverpalace/luck') && response.request().postData().includes('[41,7]'))
  await settledLuck(page)
  expect((await page.locator('.stack-row').count()) === 2 && (await page.locator('#sp-tab-LIMITED_CHARACTER .tab-count').innerText()) === '2', 'row not removed')
  expect((await page.locator('.summary .summary-stats').innerText()).replace(/\s+/g, ' ').includes('평균 횟수 24'), await page.locator('.summary .summary-stats').innerText())
  return `상위 ${body.overall.topPercent}% for 41·100·7 + 57`
}, { colorScheme: 'dark' })

await run('luck: each kind keeps its own records and limits; the four kinds are summed', async (page) => {
  await openLuck(page)
  // 키보드로 탭을 고른다 (탭마다 단추라서 Tab으로 옮기고 Enter로 고른다)
  await page.locator('#sp-tab-LIMITED_CHARACTER').focus()
  await page.keyboard.press('Tab')
  await page.keyboard.press('Enter')
  expect((await page.locator('#sp-tab-LIMITED_WEAPON').getAttribute('aria-selected')) === 'true' && (await page.locator('#sp-tab-LIMITED_CHARACTER').getAttribute('aria-selected')) === 'false', 'the keyboard does not pick the tab')
  expect((await page.locator('#sp-panel').getAttribute('aria-labelledby')) === 'sp-tab-LIMITED_WEAPON', 'panel label')
  expect((await page.locator('#sp-panel .hint').first().innerText()).includes('「추리 탄환」'), 'note of 기간 한정 독백')
  // 기간 한정 독백은 80회가 확정: 81은 안 되고 80은 된다
  await addPickup(page, 81)
  expect((await page.locator('#sp-count-error').innerText()) === '나온 횟수는 1~80 사이 숫자로 적어 주세요.', await page.locator('#sp-count-error').innerText())
  await addPickup(page, 80, '동기')
  expect((await page.locator('#sp-count-error').count()) === 0, 'error stays after a good value')
  expect((await page.locator('.stack-row').innerText()).includes('80회 확정'), 'no guaranteed tag at 80')
  // 지금 횟수는 0~79로 맞춘다
  await page.locator('#sp-current').fill('500')
  expect((await page.locator('#sp-current').inputValue()) === '79', `current ${await page.locator('#sp-current').inputValue()}`)
  await page.locator('#sp-current').fill('-4')
  expect((await page.locator('#sp-current').inputValue()) === '0', `negative current ${await page.locator('#sp-current').inputValue()}`)
  // 상설 독백에 70번째 하나
  await page.locator('#sp-tab-STANDARD_WEAPON').click()
  expect((await page.locator('.stack-row').count()) === 0, 'records of another kind are shown')
  await addPickup(page, 70)
  const answer = await page.waitForResponse((response) => response.url().endsWith('/api/silverpalace/luck') && response.request().postData().includes('[70]'))
  const body = await answer.json()
  await settledLuck(page)
  const counts = (await page.getByRole('tab').allInnerTexts()).map((text) => text.replace(/\D+/g, '')).join()
  expect(counts === '0,1,0,1', `tab counts ${counts}`)
  // 묶음마다의 기대: 기간 한정 독백 65.4, 상설 55.2 (따로 계산). 합친 평균은 (80 + 70) / 2 = 75
  expect(expectedPulls(MODELS.LIMITED_WEAPON).toFixed(1) === '65.4' && expectedPulls(MODELS.STANDARD_WEAPON).toFixed(1) === '55.2', 'oracle')
  const byKind = Object.fromEntries(body.stacks.map((stack) => [stack.kind, stack]))
  expect(byKind.LIMITED_WEAPON.luck.expectedAveragePity === 65.4 && byKind.STANDARD_WEAPON.luck.expectedAveragePity === 55.2, JSON.stringify(body.stacks.map((stack) => stack.luck)))
  expect(body.overall.averagePity === 75 && body.overall.pulls === 150 && body.overall.topPercent > 50, JSON.stringify(body.overall))
  const cards = await page.locator('.card.banner h3').allInnerTexts()
  expect(cards.join() === '기간 한정 독백,상설 독백', `cards ${cards}`)
  const weapon = (await page.locator('.card.banner').first().innerText()).replace(/\s+/g, ' ')
  expect(weapon.includes('한정 5성 동기 1개') && weapon.includes('종합 1.5%') && weapon.includes('한정 5성 동기 확정까지 80회'), `weapon card ${weapon}`)
  const standard = (await page.locator('.card.banner').nth(1).innerText()).replace(/\s+/g, ' ')
  expect(standard.includes('0.8%') && standard.includes('종합 1.8%'), `standard card ${standard}`)
  // 한 종류만 지운다 (물어본 뒤): 취소하면 남고, 확인하면 그 종류만 비운다
  page.once('dialog', (dialog) => dialog.dismiss())
  await page.getByRole('button', { name: '상설 독백 모두 지우기' }).click()
  expect((await page.locator('.stack-row').count()) === 1, 'cleared after cancelling')
  let asked = ''
  page.once('dialog', (dialog) => {
    asked = dialog.message()
    dialog.accept()
  })
  await page.getByRole('button', { name: '상설 독백 모두 지우기' }).click()
  expect(asked === '상설 독백 기록을 모두 지울까요?', `confirm text: ${asked}`)
  await page.locator('.stack-row').waitFor({ state: 'detached' })
  await settledLuck(page)
  const saved = await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), STORE)
  expect(saved.STANDARD_WEAPON.pickups.length === 0 && saved.LIMITED_WEAPON.pickups.length === 1 && saved.LIMITED_WEAPON.pickups[0].count === 80, JSON.stringify(saved))
  expect((await page.locator('.card.banner h3').allInnerTexts()).join() === '기간 한정 독백', 'card of the cleared kind stays')
  return `${cards.join(' + ')}: 상위 ${body.overall.topPercent}%`
})

await run('luck: counts that cannot be are refused in Korean and nothing is added', async (page) => {
  await openLuck(page)
  const count = page.locator('.pickup-form .number-input')
  for (const value of ['', '0', '101', '-3', '1.5', '1e3']) {
    await count.fill(value)
    await page.getByRole('button', { name: '기록 추가' }).click()
    expect((await page.locator('#sp-count-error').innerText()) === '나온 횟수는 1~100 사이 숫자로 적어 주세요.', `"${value}": ${await page.locator('#sp-count-error').innerText().catch(() => 'no message')}`)
    expect((await count.getAttribute('aria-invalid')) === 'true' && (await count.getAttribute('aria-describedby')) === 'sp-count-error', `"${value}": not marked`)
    expect(await count.evaluate((node) => node === document.activeElement), `"${value}": focus not on the field`)
    expect((await page.locator('.stack-row').count()) === 0, `"${value}" was added`)
  }
  expect((await page.evaluate((key) => localStorage.getItem(key), STORE)) === null || !(await page.evaluate((key) => localStorage.getItem(key), STORE)).includes('"count"'), 'a bad count was saved')
  // 이름은 40자까지
  await page.locator('.pickup-form .name-input').fill('가'.repeat(60))
  await count.fill('100')
  await page.keyboard.press('Enter')
  await page.locator('.stack-row').waitFor()
  expect((await page.locator('#sp-count-error').count()) === 0 && (await count.getAttribute('aria-invalid')) === 'false', 'error stays')
  expect((await page.locator('.stack-row .pull-label').innerText()) === '가'.repeat(40), 'name not cut at 40')
  expect((await count.inputValue()) === '' && (await page.locator('.pickup-form .name-input').inputValue()) === '', 'the form is not emptied')
  return 'ok'
})

await run('luck: broken saved values open as far as they can be read', async (page, context) => {
  const cases = [
    ['not json', '{{{', 0],
    ['null', 'null', 0],
    ['a list', '[1,2,3]', 0],
    ['wrong shapes', JSON.stringify({ LIMITED_CHARACTER: { pickups: 'all', current: 'x' }, LIMITED_WEAPON: 7, STANDARD_CHARACTER: null }), 0],
    // 읽을 수 있는 줄만 남긴다: 41과 100(120은 확정 횟수로 맞춤). 0·음수·글자·빈 줄은 버린다. 지금 횟수 500은 99로
    ['some good rows', JSON.stringify({ LIMITED_CHARACTER: { pickups: [{ id: 'a', name: '남는 것', count: 41 }, { count: 0 }, null, { count: -5 }, { count: 'x' }, 'row', { name: {}, count: 120 }], current: 500 } }), 2],
    // id가 겹치거나 뒤에 붙일 id와 같은 줄: 줄마다 따로 남는다 (하나를 지워도 다른 줄은 그대로)
    ['same ids', JSON.stringify({ LIMITED_CHARACTER: { pickups: [{ id: 'saved-1', name: '하나', count: 5 }, { name: '둘', count: 6 }, { id: 'saved-1', name: '셋', count: 7 }], current: 0 } }), 3],
    ['huge', JSON.stringify({ LIMITED_CHARACTER: { pickups: Array.from({ length: 5000 }, (_, i) => ({ id: `i${i}`, name: 'x'.repeat(500), count: 50 })), current: 1 } }), 100],
  ]
  for (const [label, value, rows] of cases) {
    await page.goto(`${BASE}/#silverpalace/today`, { waitUntil: 'networkidle' })
    await page.evaluate(([key, text]) => localStorage.setItem(key, text), [STORE, value])
    await openLuck(page)
    await page.waitForTimeout(700)
    expect((await page.locator('.stack-row').count()) === rows, `${label}: ${await page.locator('.stack-row').count()} rows`)
    expect((await page.locator('h1').innerText()) === '개막 운 분석' && (await page.locator('.piece-failed').count()) === 0, `${label}: screen broke`)
    if (label === 'some good rows') {
      expect((await page.locator('#sp-current').inputValue()) === '99', `current ${await page.locator('#sp-current').inputValue()}`)
      const texts = (await page.locator('.stack-row').allInnerTexts()).map((text) => text.replace(/\s+/g, ' '))
      expect(texts[0].includes('이름 없음') && texts[0].includes('100회 확정') && texts[1].includes('남는 것') && texts[1].includes('41회'), `rows ${JSON.stringify(texts)}`)
    }
    if (label === 'same ids') {
      await page.getByRole('button', { name: '둘 6회 기록 지우기' }).click()
      const left = (await page.locator('.stack-row .pull-label').allInnerTexts()).join()
      expect(left === '셋,하나', `after removing one of the rows with the same id: ${left}`)
    }
    if (label === 'huge') expect((await page.locator('.stack-row .pull-label').first().innerText()).length === 40, 'long saved name')
    // 뽑기 계획도 같은 저장값을 읽는다
    await page.goto(`${BASE}/#silverpalace/plan`, { waitUntil: 'networkidle' })
    await page.locator('.plan-hero-value').waitFor({ timeout: 10000 })
  }
  return `${cases.length} values`
})

await run('luck: when the server cannot answer the typed records stay and the screen says so', async (page, context) => {
  let mode = 'ok'
  const GOOD = { kind: 'LIMITED_CHARACTER', label: '기간 한정 공연', target: '한정 5성 캐릭터', weapon: false, hardPity: 100, baseRate: 0.004, officialRate: 0.014, rampStart: 66, pickups: 1, current: 0, luck: { fiveStarCount: 1, completedPulls: 41, pulls: 41, averagePity: 41, expectedAveragePity: 67.1, topPercent: 20.5 } }
  const answers = {
    // 서버가 아니라 앞단(프록시)이 답한 5xx: 본문이 우리 모양이 아니다
    500: (route) => route.fulfill({ status: 500, body: 'boom' }),
    502: (route) => route.fulfill({ status: 502, contentType: 'text/html', body: '<html>proxy</html>' }),
    404: (route) => route.fulfill({ status: 404, json: { detail: '찾을 수 없어요.' } }),
    429: (route) => route.fulfill({ status: 429, json: { detail: '계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.' } }),
    html: (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<html>proxy</html>' }),
    empty: (route) => route.fulfill({ json: {} }),
    'stacks is text': (route) => route.fulfill({ json: { stacks: 'x', overall: null } }),
    'stack is null': (route) => route.fulfill({ json: { stacks: [null], overall: null } }),
    'luck is text': (route) => route.fulfill({ json: { stacks: [{ ...GOOD, luck: 'lucky' }], overall: GOOD.luck } }),
    'overall is a list': (route) => route.fulfill({ json: { stacks: [GOOD], overall: [] } }),
    'no hard pity': (route) => route.fulfill({ json: { stacks: [{ ...GOOD, hardPity: 0 }], overall: GOOD.luck } }),
    cut: (route) => route.abort(),
    // 평균 칸이 빠진 답: 받아들이되 "undefined"나 "NaN"을 그리지 않는다
    'no average': (route) => route.fulfill({ json: { stacks: [{ ...GOOD, luck: { fiveStarCount: 0, completedPulls: 0, pulls: 5, expectedAveragePity: 71.1, topPercent: 20.5 } }], overall: { fiveStarCount: 0, completedPulls: 0, pulls: 5, expectedAveragePity: 71.1, topPercent: 20.5 } } }),
    // 화면이 모르는 묶음은 그리지 않는다
    'unknown kind': (route) => route.fulfill({ json: { stacks: [GOOD, { ...GOOD, kind: 'DEBUT', label: '<img src=x onerror=alert(1)>' }], overall: GOOD.luck } }),
    ok: (route) => route.fulfill({ json: { stacks: [GOOD], overall: GOOD.luck } }),
  }
  await context.route('**/api/silverpalace/luck', (route) => answers[mode](route))
  await openLuck(page)
  await addPickup(page, 41, '남는 기록')
  await settledLuck(page)
  expect((await page.locator('.summary-percent').innerText()).includes('20.5'), 'the good answer is not shown')
  let n = 1
  for (const key of Object.keys(answers)) {
    mode = key
    // 지금 횟수를 바꿔 다시 묻게 한다
    await page.locator('#sp-current').fill(String(n++))
    await page.waitForTimeout(900)
    expect((await page.locator('h1').innerText()) === '개막 운 분석' && (await page.locator('.stack-row').count()) === 1, `${key}: the screen or the record is gone`)
    expect((await page.locator('.stack-row').innerText()).includes('남는 기록'), `${key}: record text`)
    const shown = await page.locator('main').innerText()
    expect(!/undefined|NaN/.test(shown), `${key}: undefined or NaN on the screen`)
    if (key === 'ok' || key === 'unknown kind' || key === 'no average') {
      expect((await page.locator('.card.error').count()) === 0, `${key}: error stays: ${await page.locator('.card.error').innerText().catch(() => '')}`)
      expect((await page.locator('.card.banner h3').allInnerTexts()).join() === '기간 한정 공연', `${key}: cards ${await page.locator('.card.banner h3').allInnerTexts()}`)
      expect((await page.locator('main img').count()) === 0, `${key}: injected element`)
    } else {
      const message = await page.locator('.card.error[role="alert"] p').innerText()
      // 앞에 받은 결과는 지금 기록의 것이 아니라서 같이 두지 않는다
      expect((await page.locator('.summary').count()) === 0 && (await page.locator('.card.banner').count()) === 0, `${key}: the result of the earlier records stays under the error`)
      expect(/[가-힣]/.test(message) && message.includes('요') && !/boom|proxy|undefined|TypeError|<html/.test(message), `${key}: message "${message}"`)
      if (key === '429') expect(message === '계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.', `429 message: ${message}`)
    }
  }
  expect((await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), STORE)).LIMITED_CHARACTER.pickups[0].name === '남는 기록', 'saved record lost')
  // 못 받은 뒤에는 기록을 고치지 않아도 "다시 계산"으로 한 번 더 묻는다
  mode = '429'
  await page.locator('#sp-current').fill('77')
  await page.locator('.card.error').waitFor()
  mode = 'ok'
  await page.getByRole('button', { name: '다시 계산' }).click()
  await page.locator('.summary-percent').waitFor({ timeout: 5000 })
  expect((await page.locator('.card.error').count()) === 0 && (await page.locator('.summary-percent').innerText()).includes('20.5'), 'retry did not bring the result back')
  return `${Object.keys(answers).length} answers, then a retry`
}, { allow: /Failed to load resource|404|500|502|429/ })

for (const width of [320, 360, 768]) {
  await run(`luck fits at ${width}px`, async (page) => {
    await page.goto(`${BASE}/#silverpalace/today`, { waitUntil: 'networkidle' })
    await page.evaluate((key) => localStorage.setItem(key, JSON.stringify({
      LIMITED_CHARACTER: { pickups: [{ id: 'a', name: '이름이 아주 긴 한정 5성 캐릭터의 이름이 여기에 들어가요 끝', count: 100 }, { id: 'b', name: '', count: 7 }], current: 99 },
      STANDARD_WEAPON: { pickups: [{ id: 'c', name: 'Averyveryverylongnamewithoutanyspaces1234', count: 80 }], current: 12 },
    })), STORE)
    await openLuck(page)
    await settledLuck(page)
    expect((await page.locator('.card.banner').count()) === 2, 'cards')
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
    await page.locator('#sp-tab-STANDARD_WEAPON').click()
    expect((await overflow(page)) <= 0, `overflow on the last tab ${await overflow(page)}`)
    // 틀린 값을 넣어 안내가 떠도 넘치지 않는다
    await page.getByRole('button', { name: '기록 추가' }).click()
    await page.locator('#sp-count-error').waitFor()
    expect((await overflow(page)) <= 0, `overflow with the error ${await overflow(page)}`)
    if (width === 360) {
      const v = await axe(page)
      expect(v.length === 0, `axe ${v}`)
      await page.screenshot({ path: shot('luck-phone'), fullPage: true })
    }
    return 'ok'
  }, { viewport: { width, height: 780 }, isMobile: width < 500, hasTouch: width < 500, colorScheme: 'light' })
}

// ---- 뽑기 계획

await run('plan: 100회 is certain on 기간 한정 공연; the numbers match a calculation made apart', async (page) => {
  await page.goto(`${BASE}/#silverpalace/plan`, { waitUntil: 'networkidle' })
  await page.locator('.plan-hero-value').waitFor({ timeout: 10000 })
  expect((await page.title()) === '뽑기 계획 · 실팰 | 워프럭' && (await page.locator('h1').innerText()) === '뽑기 계획', `title ${await page.title()}`)
  expect((await page.locator('.site-nav [aria-current="page"]').innerText()).trim() === '뽑기 계획', 'menu not active')
  // 게임 탭: 계획 화면이 있는 게임들 맨 뒤에 실버 팰리스, 지금 고른 것
  const tabs = await page.locator('.game-switcher .game-tab').allInnerTexts()
  expect(tabs.length === 7 && tabs[5] === '실버 팰리스' && (await page.locator('.game-switcher .game-tab').nth(5).getAttribute('aria-pressed')) === 'true', `tabs ${tabs}`)
  const model = MODELS.LIMITED_CHARACTER
  expect((await page.locator('.plan-hero-label').innerText()) === '100회 안에 픽업을 얻을 확률' && (await page.locator('.plan-hero-value').innerText()) === '100%', `${await page.locator('.plan-hero-label').innerText()} ${await page.locator('.plan-hero-value').innerText()}`)
  const stats = (await page.locator('.plan-result .stats').innerText()).replace(/\s+/g, ' ')
  expect(stats.includes(`평균 ${expectedPulls(model).toFixed(1)}회`) && stats.includes('가장 나쁜 경우 100회') && stats.includes('확정 횟수 100회') && !stats.includes('픽업 확률'), `stats ${stats}`)
  // 표: 확률별로 필요한 횟수 = 그 확률에 처음 닿는 횟수 (따로 계산). 재화는 1회 160개
  const need = (target) => {
    for (let pulls = 1; pulls <= model.hard; pulls++) if (chanceOf(model, 0, 1, pulls) >= target - 1e-12) return pulls
  }
  const rows = (await page.locator('.plan-table tbody tr').allInnerTexts()).map((text) => text.replace(/\s+/g, ' '))
  expect(rows.length === 5, `rows ${rows.length}`)
  for (const [index, target] of [[0, 0.5], [1, 0.75], [2, 0.9], [3, 0.99], [4, 1]]) {
    const pulls = need(target)
    expect(rows[index].includes(`${pulls}회`) && rows[index].includes((pulls * 160).toLocaleString('en-US')), `row ${index}: "${rows[index]}" vs ${pulls}회`)
  }
  expect((await page.locator('.plan-table thead').innerText()).includes('리액터 결정'), 'currency in the table head')
  // 이 게임의 말: 지금 횟수, 탄환, 개막. "다음은 확정" 체크는 없다 (한정이 아닌 5성이 나와도 카운트가 그대로라서)
  const form = (await page.locator('.plan-form').innerText()).replace(/\s+/g, ' ')
  for (const part of ['지금 횟수', '마지막 한정 5성 이후 개막한 횟수 (0~99)', '또는 리액터 결정', '탄환', '리액터 결정 160개를 개막 1회로 계산해요', '운 분석에 기록을 적어 두면 지금 횟수를 한 번에 채울 수 있어요']) expect(form.includes(part), `form lacks "${part}": ${form}`)
  expect(!form.includes('스택') && !form.includes('뽑기권'), `words of other games: ${form}`)
  expect((await page.getByLabel(/확정이에요/).count()) === 0, 'a guarantee box')
  expect((await page.getByLabel('목표').locator('option').count()) === 7 && (await page.getByLabel('목표').locator('option').first().innerText()) === '픽업 캐릭터 1개', 'goal options')
  const hint = (await page.locator('.plan-result .hint').innerText()).replace(/\s+/g, ' ')
  for (const part of ['공식 공지의 숫자', '66번째부터 매회 올라요(확정 바로 앞에 30%)', '한정이 아닌 5성이 나와도 카운트는 그대로']) expect(hint.includes(part), `hint lacks "${part}": ${hint}`)
  // 지금 50회에서 20회 더: 51~65번째는 0.4%씩, 66~70번째는 1.27%, 2.14%, 3.01%, 3.88%, 4.75%로 올라서
  // 1 − 0.996^15 · 0.9873·0.9786·0.9699·0.9612·0.9525 = 19.2%
  await page.getByLabel('지금 횟수').fill('50')
  await page.getByLabel('뽑을 횟수').fill('20')
  await settledPlan(page)
  expect(pct(1 - 0.996 ** 15 * 0.9873 * 0.9786 * 0.9699 * 0.9612 * 0.9525) === '19.2%' && (await page.locator('.plan-hero-value').innerText()) === '19.2%', `50 + 20: ${await page.locator('.plan-hero-value').innerText()}`)
  // 지금 78회에서 5회 더: 79~83번째는 12.6%, 13.5%, 14.3%, 15.2%, 16.1%로 올라서 1 − 0.8741·0.8654·0.8567·0.8480·0.8393 = 53.9%
  await page.getByLabel('지금 횟수').fill('78')
  await page.getByLabel('뽑을 횟수').fill('5')
  await settledPlan(page)
  expect(pct(chanceOf(model, 78, 1, 5)) === '53.9%' && (await page.locator('.plan-hero-value').innerText()) === '53.9%', `78 + 5: ${await page.locator('.plan-hero-value').innerText()} vs ${pct(chanceOf(model, 78, 1, 5))}`)
  // 2개를 200회 안에: 확정 두 번이라 100%, 150회면 따로 계산한 값
  await page.getByLabel('지금 횟수').fill('0')
  await page.getByLabel('목표').selectOption('2')
  await page.getByLabel('뽑을 횟수').fill('150')
  await settledPlan(page)
  const two = chanceOf(model, 0, 2, 150)
  expect(two > 0.05 && two < 0.999 && (await page.locator('.plan-hero-value').innerText()) === pct(two), `2 in 150: ${await page.locator('.plan-hero-value').innerText()} vs ${pct(two)}`)
  expect((await page.locator('.plan-hero-label').innerText()) === '150회 안에 픽업 2개를 얻을 확률', await page.locator('.plan-hero-label').innerText())
  expect((await page.locator('.plan-table tbody tr').last().innerText()).includes('200회'), 'worst case of two')
  // 재화로: 리액터 결정 3,200개 + 탄환 5개 = 25회
  await page.getByLabel('또는 리액터 결정').fill('3200')
  await page.getByLabel('탄환').fill('5')
  await settledPlan(page)
  expect((await page.getByLabel('뽑을 횟수').inputValue()) === '25', `pulls from the wallet: ${await page.getByLabel('뽑을 횟수').inputValue()}`)
  // 기간 한정 독백: 80회 확정, 목표는 동기 5개까지, 지금 횟수는 79까지로 맞춘다
  await page.getByLabel('지금 횟수').fill('95')
  await page.getByLabel('목표').selectOption('7')
  await page.getByRole('button', { name: '기간 한정 독백' }).click()
  await settledPlan(page)
  expect((await page.getByLabel('지금 횟수').inputValue()) === '79' && (await page.getByLabel('목표').inputValue()) === '5', `clamped to ${await page.getByLabel('지금 횟수').inputValue()} / ${await page.getByLabel('목표').inputValue()}`)
  expect((await page.getByLabel('목표').locator('option').count()) === 5 && (await page.getByLabel('목표').locator('option').first().innerText()) === '픽업 동기 1개', 'goal options of 독백')
  await page.getByLabel('지금 횟수').fill('0')
  await page.getByLabel('목표').selectOption('1')
  await page.getByLabel('뽑을 횟수').fill('77')
  await settledPlan(page)
  const weapon = chanceOf(MODELS.LIMITED_WEAPON, 0, 1, 77)
  expect((await page.locator('.plan-hero-value').innerText()) === pct(weapon), `독백 77회: ${await page.locator('.plan-hero-value').innerText()} vs ${pct(weapon)}`)
  const weaponStats = (await page.locator('.plan-result .stats').innerText()).replace(/\s+/g, ' ')
  expect(weaponStats.includes(`평균 ${expectedPulls(MODELS.LIMITED_WEAPON).toFixed(1)}회`) && weaponStats.includes('확정 횟수 80회'), `독백 stats ${weaponStats}`)
  expect((await page.locator('.plan-result .hint').innerText()).includes('66번째부터 매회 올라요(확정 바로 앞에 14.4%)'), 'ramp of 독백')
  expect((await page.locator('.error').count()) === 0, 'error shown')
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  expect((await overflow(page)) <= 0, 'overflow')
  await page.screenshot({ path: shot('plan-pc-light'), fullPage: true })
  // 다른 게임의 계획 화면에서 게임 탭으로 온다
  await page.goto(`${BASE}/#starrail/plan`, { waitUntil: 'networkidle' })
  await page.locator('.game-switcher .game-tab', { hasText: '실버 팰리스' }).click()
  await page.getByLabel('지금 횟수').waitFor()
  expect(page.url().endsWith('#silverpalace/plan') && (await page.locator('.plan-hero-value').innerText()) === '100%', `from 스타레일: ${page.url()}`)
  return `2 in 150 = ${pct(two)}, 독백 77회 = ${pct(weapon)}`
}, { colorScheme: 'light' })

await run('plan: the count typed on 운 분석 fills 지금 횟수, each kind its own', async (page) => {
  await page.goto(`${BASE}/#silverpalace/today`, { waitUntil: 'networkidle' })
  await page.evaluate((key) => localStorage.setItem(key, JSON.stringify({ LIMITED_CHARACTER: { pickups: [{ id: 'a', name: '', count: 41 }], current: 57 }, STANDARD_CHARACTER: { pickups: [], current: 33 } })), STORE)
  await page.goto(`${BASE}/#silverpalace/plan`, { waitUntil: 'networkidle' })
  await page.locator('.plan-hero-value').waitFor()
  await page.getByRole('button', { name: '적어 둔 기록으로 채우기' }).click()
  await settledPlan(page)
  expect((await page.getByLabel('지금 횟수').inputValue()) === '57', `filled ${await page.getByLabel('지금 횟수').inputValue()}`)
  // 57회 쌓였으면 43회 안에 확정
  expect((await page.locator('.plan-table tbody tr').last().innerText()).includes('43회'), await page.locator('.plan-table tbody tr').last().innerText())
  expect(!(await page.locator('.plan-form').innerText()).includes('운 분석에 기록을 적어 두면'), 'the hint to type records stays')
  // 기간 한정 독백에는 적은 것이 없다: 채우기 단추 대신 안내 (상설에 적은 것은 쓰지 않는다)
  await page.getByRole('button', { name: '기간 한정 독백' }).click()
  await settledPlan(page)
  expect((await page.getByRole('button', { name: '적어 둔 기록으로 채우기' }).count()) === 0, 'a fill button without a record')
  expect((await page.locator('.plan-form').innerText()).includes('운 분석에 기록을 적어 두면'), 'no hint')
  await page.locator('.plan-form a', { hasText: '운 분석' }).click()
  await page.locator('#sp-luck-title').waitFor()
  expect(page.url().endsWith('#silverpalace') && (await page.locator('#sp-current').inputValue()) === '57', `back to 운 분석: ${page.url()}`)
  // 운 분석의 안내에서 뽑기 계획으로
  await page.locator('.how-to a', { hasText: '뽑기 계획' }).click()
  await page.locator('.plan-hero-value').waitFor()
  expect(page.url().endsWith('#silverpalace/plan'), `to 뽑기 계획: ${page.url()}`)
  return 'ok'
})

await run('plan: an older server or a broken answer leaves a message, not a blank screen', async (page, context) => {
  let mode = '404'
  const answers = {
    404: (route) => route.fulfill({ status: 404, json: { detail: '찾을 수 없어요.' } }),
    500: (route) => route.fulfill({ status: 500, body: 'boom' }),
    empty: (route) => route.fulfill({ json: {} }),
    'banner not in the list': (route) => route.fulfill({ json: { game: 'silverpalace', banner: 'NOPE', chance: 1, expectedPulls: 1, worstPulls: 1, pulls: 1, needed: [], curve: [], banners: [] } }),
    'text for numbers': (route) => route.fulfill({ json: { game: 'silverpalace', banner: 'LIMITED_CHARACTER', chance: 'x', expectedPulls: null, worstPulls: 0, pulls: 1, needed: 'x', curve: {}, banners: [{ key: 'LIMITED_CHARACTER' }] } }),
    cut: (route) => route.abort(),
  }
  await context.route('**/api/silverpalace/plan*', (route) => answers[mode](route))
  for (const key of Object.keys(answers)) {
    mode = key
    await page.goto(`${BASE}/#silverpalace/today`, { waitUntil: 'networkidle' })
    await page.goto(`${BASE}/#silverpalace/plan`, { waitUntil: 'networkidle' })
    await page.waitForTimeout(700)
    expect((await page.locator('h1').innerText()) === '뽑기 계획' && (await page.locator('.piece-failed').count()) === 0, `${key}: screen broke`)
    const message = (await page.locator('main .error').first().innerText()).trim()
    expect(/[가-힣]/.test(message) && !/boom|undefined|TypeError|NaN/.test(message), `${key}: message "${message}"`)
    expect(!(await page.locator('main').innerText()).includes('NaN'), `${key}: NaN on the screen`)
  }
  return `${Object.keys(answers).length} answers`
}, { allow: /Failed to load resource|404|500/ })

for (const width of [320, 360]) {
  await run(`plan fits at ${width}px`, async (page) => {
    await page.goto(`${BASE}/#silverpalace/plan`, { waitUntil: 'networkidle' })
    await page.locator('.plan-hero-value').waitFor()
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
    if (width === 360) await page.screenshot({ path: shot('plan-phone'), fullPage: true })
    return 'ok'
  }, { viewport: { width, height: 780 }, isMobile: true, hasTouch: true })
}

// ---- 일퀘 체크

await run('checklist: 실버 팰리스 has its dailies and a weekly; they empty at 05:00 Korean time', async (page, context) => {
  // 지금: 한국 시간 2026년 12월 14일 (월) 오후 1시 (run이 시계를 맞춰 둔다)
  await page.goto(`${BASE}/#silverpalace/checklist`, { waitUntil: 'networkidle' })
  const card = page.locator('.checklist-game', { hasText: '실버 팰리스' })
  await card.waitFor()
  const chip = page.locator('.checklist-chips .chip', { hasText: '실버 팰리스' })
  expect((await chip.count()) === 1 && (await chip.locator('input').isChecked()), 'no chip for 실버 팰리스')
  const labels = (await card.locator('.checklist-item').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
  expect(labels.join('|') === '도시 유람 (일일 퀘스트)|탐정의 지령 · 당일 기록|탐정의 지령 · 이번 주 기록', `items ${JSON.stringify(labels)}`)
  expect((await page.locator('.checklist-games .hint').innerText()).includes('호요버스 게임·명조·실버 팰리스는 오전 5시'), 'reset hour in the hint')
  const box = (name) => card.getByRole('checkbox', { name })
  await box('도시 유람 (일일 퀘스트)').check()
  await box('탐정의 지령 · 이번 주 기록').check()
  // 화요일 오전 4시 59분: 아직 그대로
  await context.clock.setFixedTime(new Date('2026-12-14T19:59:00Z'))
  await page.reload({ waitUntil: 'networkidle' })
  await card.waitFor()
  expect((await box('도시 유람 (일일 퀘스트)').isChecked()) && (await box('탐정의 지령 · 이번 주 기록').isChecked()), 'emptied before 05:00')
  // 화요일 오전 5시: 일일만 비워진다
  await context.clock.setFixedTime(new Date('2026-12-14T20:00:30Z'))
  await page.reload({ waitUntil: 'networkidle' })
  await card.waitFor()
  expect(!(await box('도시 유람 (일일 퀘스트)').isChecked()), 'the daily stays after 05:00')
  expect(await box('탐정의 지령 · 이번 주 기록').isChecked(), 'the weekly emptied on Tuesday')
  // 다음 월요일 오전 5시: 주간도 비워진다 (그 1분 전에는 그대로)
  await context.clock.setFixedTime(new Date('2026-12-20T19:59:00Z'))
  await page.reload({ waitUntil: 'networkidle' })
  await card.waitFor()
  expect(await box('탐정의 지령 · 이번 주 기록').isChecked(), 'the weekly emptied before Monday 05:00')
  await context.clock.setFixedTime(new Date('2026-12-20T20:00:30Z'))
  await page.reload({ waitUntil: 'networkidle' })
  await card.waitFor()
  expect(!(await box('탐정의 지령 · 이번 주 기록').isChecked()), 'the weekly stays after Monday 05:00')
  expect((await overflow(page)) <= 0, 'overflow')
  return labels.join(', ')
})

await run('checklist: 메이플스토리 empties at midnight, bosses on Thursday and quests on Monday', async (page, context) => {
  // 지금: 한국 시간 2026년 12월 14일 (월) 오후 1시
  await page.goto(`${BASE}/#maplestory/checklist`, { waitUntil: 'networkidle' })
  const card = page.locator('.checklist-game', { hasText: '메이플스토리' })
  await card.waitFor()
  const labels = (await card.locator('.checklist-item').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
  expect(labels.join('|') === '심볼 일일 퀘스트|몬스터파크|일일 보스|주간 보스|에픽 던전|아케인 리버 주간 퀘스트|무릉도장', `items ${JSON.stringify(labels)}`)
  expect((await card.innerText()).includes('매주 목요일'), 'the Thursday note')
  expect((await page.locator('.checklist-games .hint').innerText()).includes('메이플스토리는 자정'), 'reset hour in the hint')
  const box = (name) => card.getByRole('checkbox', { name, exact: true })
  const at = async (iso) => {
    await context.clock.setFixedTime(new Date(iso))
    await page.reload({ waitUntil: 'networkidle' })
    await card.waitFor()
    return [await box('심볼 일일 퀘스트').isChecked(), await box('주간 보스').isChecked(), await box('무릉도장').isChecked()].map((on) => (on ? 'o' : 'x')).join('')
  }
  await box('심볼 일일 퀘스트').check()
  await box('주간 보스').check()
  await box('무릉도장').check()
  // 월요일 밤 11시 59분: 그대로. 화요일 자정: 일일만 비워진다
  expect((await at('2026-12-14T14:59:00Z')) === 'ooo', 'emptied before midnight')
  expect((await at('2026-12-14T15:00:30Z')) === 'xoo', 'Tuesday midnight')
  // 목요일 자정(12월 17일): 주간 보스가 비워진다. 그 1분 전에는 그대로
  expect((await at('2026-12-16T14:59:00Z')) === 'xoo', 'before Thursday midnight')
  expect((await at('2026-12-16T15:00:30Z')) === 'xxo', 'Thursday midnight')
  // 다음 월요일 자정(12월 21일): 주간 퀘스트가 비워진다
  expect((await at('2026-12-20T14:59:00Z')) === 'xxo', 'before Monday midnight')
  expect((await at('2026-12-20T15:00:30Z')) === 'xxx', 'Monday midnight')
  expect((await overflow(page)) <= 0, 'overflow')
  return labels.join(', ')
})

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
  // 보상 소식: 게시물마다 보상이나 코드가 있고, 기한이 지난 것은 없다. 새 소식에는 코드 뒤에 글 번호가 붙는다
  const posts = await (await context.request.get(`${BASE}/api/silverpalace/rewards`)).json()
  expect(Array.isArray(posts.rewards), JSON.stringify(posts).slice(0, 200))
  for (const post of posts.rewards) {
    expect(['mail', 'event', 'code', 'giveaway'].includes(post.kind) && post.items.length + post.codes.length > 0 && post.title, JSON.stringify(post))
    expect(/^https:\/\/www\.youtube\.com\/post\/Ug[A-Za-z0-9_-]+$/.test(post.url) && (post.until === null || Date.parse(post.until) > Date.now()), JSON.stringify(post))
  }
  expect(news && JSON.stringify(news.codes) === JSON.stringify([...body.codes.map((code) => code.code), ...posts.rewards.map((post) => post.id)]) && Array.isArray(news.broadcasts), `news ${JSON.stringify(news)}`)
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

await run('real server: the plan and the luck match a calculation made apart; odd input is refused in Korean', async (page, context) => {
  const get = (query) => context.request.get(`${BASE}/api/silverpalace/plan${query}`)
  // 종합 확률 = 1 ÷ 평균 횟수: 공지의 1.5%·1.8%와 같다 (반올림해서). 한정 공연만 1.49%로 공지(1.4%)보다 조금 높다
  for (const [kind, official] of [['LIMITED_CHARACTER', '1.5'], ['LIMITED_WEAPON', '1.5'], ['STANDARD_CHARACTER', '1.8']]) {
    expect((100 / expectedPulls(MODELS[kind])).toFixed(1) === official, `${kind}: ${100 / expectedPulls(MODELS[kind])}% vs ${official}%`)
  }
  let checked = 0
  for (const [banner, pity, copies, pulls] of [['LIMITED_CHARACTER', 0, 1, 100], ['LIMITED_CHARACTER', 0, 1, 78], ['LIMITED_CHARACTER', 78, 1, 5], ['LIMITED_CHARACTER', 99, 1, 1], ['LIMITED_CHARACTER', 40, 3, 220], ['LIMITED_CHARACTER', 0, 7, 500], ['LIMITED_WEAPON', 0, 1, 77], ['LIMITED_WEAPON', 79, 2, 60], ['LIMITED_WEAPON', 10, 5, 300]]) {
    const res = await get(`?banner=${banner}&pity=${pity}&copies=${copies}&pulls=${pulls}`)
    expect(res.status() === 200, `${banner} ${pity} ${copies} ${pulls} → ${res.status()}`)
    const plan = await res.json()
    const model = MODELS[banner]
    const want = chanceOf(model, pity, copies, pulls)
    expect(Math.abs(plan.chance - want) < 1e-9, `${banner} pity ${pity}, ${copies} in ${pulls}: ${plan.chance} vs ${want}`)
    expect(plan.game === 'silverpalace' && plan.banner === banner && plan.hardPity === model.hard && plan.softPityStart === model.start && plan.guaranteeAfterMiss === false, JSON.stringify(plan).slice(0, 300))
    // 가장 나쁜 경우: 첫 확정까지 남은 횟수 + 그 뒤로는 확정 횟수씩
    expect(plan.worstPulls === model.hard - pity + (copies - 1) * model.hard, `worst ${plan.worstPulls}`)
    expect(plan.banners.map((option) => option.key).join() === 'LIMITED_CHARACTER,LIMITED_WEAPON', `banners ${JSON.stringify(plan.banners)}`)
    checked++
  }
  // 이상한 값: 5xx 없이 거절하고, 거절은 한국어
  for (const query of ['?banner=NOPE', '?banner=STANDARD_CHARACTER', '?banner=%00', '?pity=-1', '?pity=100', '?banner=LIMITED_WEAPON&pity=80', '?copies=0', '?copies=8', '?banner=LIMITED_WEAPON&copies=6', '?pulls=-1', '?pulls=99999', '?pulls=abc', '?pity=1.5', `?banner=${'A'.repeat(5000)}`, '?pity=9999999999999999999', '?pulls=<script>']) {
    const res = await get(query)
    expect(res.status() >= 400 && res.status() < 500, `${query.slice(0, 40)} → ${res.status()}`)
    const detail = (await res.json().catch(() => ({}))).detail ?? ''
    expect(/[가-힣]/.test(detail) && !/Exception|java\.|at io\./.test(detail), `${query.slice(0, 40)}: "${detail}"`)
  }
  for (const method of ['post', 'put', 'delete']) {
    const status = (await context.request[method](`${BASE}/api/silverpalace/plan`)).status()
    expect(status >= 400 && status < 500, `${method} plan → ${status}`)
  }
  const post = (data, headers = { 'content-type': 'application/json' }) => context.request.post(`${BASE}/api/silverpalace/luck`, { data, headers })
  // 평균 횟수는 손으로: (41 + 100 + 7) / 3 = 49.3, 기대는 따로 계산한 평균
  const good = await (await post({ stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [41, 100, 7], current: 57 }, { kind: 'STANDARD_CHARACTER', pickups: [], current: 0 }] })).json()
  expect(good.stacks.length === 2 && good.stacks[0].luck.averagePity === 49.3 && good.stacks[0].luck.expectedAveragePity === Number(expectedPulls(MODELS.LIMITED_CHARACTER).toFixed(1)) && good.stacks[1].luck === null, JSON.stringify(good).slice(0, 400))
  expect(good.stacks[0].baseRate === 0.004 && good.stacks[0].officialRate === 0.014 && good.stacks[0].hardPity === 100 && good.stacks[0].rampStart === 66, 'numbers of the notice')
  // 확정에서만 나온 사람은 가장 운이 나쁜 쪽, 첫 개막마다 나온 사람은 가장 좋은 쪽
  const worst = await (await post({ stacks: [{ kind: 'LIMITED_WEAPON', pickups: [80, 80, 80, 80], current: 0 }] })).json()
  const best = await (await post({ stacks: [{ kind: 'LIMITED_WEAPON', pickups: [1, 1, 1, 1], current: 0 }] })).json()
  expect(worst.overall.topPercent > 99 && best.overall.topPercent < 1, `worst ${worst.overall.topPercent}, best ${best.overall.topPercent}`)
  // 이름이나 다른 값을 같이 보내도 답에 되돌아오지 않는다
  const echoed = await post({ stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [5], current: 0, name: 'SECRET-NAME', memo: 'x' }], extra: 'SECRET-NAME' })
  expect(echoed.status() === 200 && !(await echoed.text()).includes('SECRET-NAME'), `echo: ${echoed.status()}`)
  const bad = [
    {}, { stacks: null }, { stacks: 'x' }, { stacks: [null] }, { stacks: [{}] }, { stacks: [{ kind: 'NOPE', pickups: [1], current: 0 }] },
    { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [0], current: 0 }] }, { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [101], current: 0 }] },
    { stacks: [{ kind: 'LIMITED_WEAPON', pickups: [81], current: 0 }] }, { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [1], current: 100 }] },
    { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [1], current: -1 }] }, { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: 'x', current: 0 }] },
    { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [null], current: 0 }] }, { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: Array(101).fill(50), current: 0 }] },
    { stacks: [{ kind: 'LIMITED_CHARACTER\u0000', pickups: [1], current: 0 }] }, { stacks: [{ kind: 'LIMITED_CHARACTER', pickups: [1e30], current: 0 }] },
    { stacks: Array(50).fill({ kind: 'LIMITED_CHARACTER', pickups: [1], current: 0 }) }, { stacks: [{ kind: 'x'.repeat(100000), pickups: [1], current: 0 }] },
  ]
  for (const body of bad) {
    const res = await post(body)
    const detail = (await res.json().catch(() => ({}))).detail ?? ''
    expect(res.status() >= 400 && res.status() < 500, `${JSON.stringify(body).slice(0, 80)} → ${res.status()}`)
    expect(/[가-힣]/.test(detail) && !/Exception|java\.|at io\./.test(detail), `${JSON.stringify(body).slice(0, 80)}: "${detail}"`)
  }
  for (const [data, type] of [['{', 'application/json'], ['stacks=1', 'application/x-www-form-urlencoded'], ['<x/>', 'text/xml'], ['[]', 'application/json'], ['"x"', 'application/json']]) {
    const status = (await post(data, { 'content-type': type })).status()
    expect(status >= 400 && status < 500, `${type} ${data} → ${status}`)
  }
  for (const method of ['get', 'put', 'delete']) {
    const status = (await context.request[method](`${BASE}/api/silverpalace/luck`)).status()
    expect(status >= 400 && status < 500, `${method} luck → ${status}`)
  }
  return `${checked} plans, ${bad.length} refused bodies`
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
