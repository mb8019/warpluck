// 뽑기 계획 화면 테스트. 쓰는 법: node tests/plan.mjs <base>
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
const shot = (name) => new URL(`../out/plan-${name}.png`, import.meta.url).pathname

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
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
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 600)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
const api = async (page, game, params) => (await page.request.get(`${BASE}/api/games/${game}/plan?${new URLSearchParams(params)}`)).json()
// 화면과 같은 규칙: 0과 100에 붙은 값은 "미만·이상"
const pct = (c) => (c >= 1 ? '100%' : c >= 0.999 ? '99.9% 이상' : c <= 0 ? '0%' : c < 0.001 ? '0.1% 미만' : `${(c * 100).toFixed(1)}%`)
const hero = (page) => page.locator('.plan-hero-value')
const settled = async (page) => {
  await page.waitForTimeout(450)
  await page.locator('.plan-result:not([data-loading])').waitFor()
}
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
}
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))

await run(
  'opens with defaults that match the API',
  async (page) => {
    await page.goto(`${BASE}/#starrail/plan`, { waitUntil: 'networkidle' })
    expect((await page.locator('h1').innerText()) === '뽑기 계획', 'heading')
    expect((await page.locator('.site-nav [aria-current="page"]').innerText()).includes('뽑기 계획'), 'menu not active')
    const d = await api(page, 'starrail', {})
    expect((await hero(page).innerText()) === pct(d.chance), `hero ${await hero(page).innerText()} vs ${pct(d.chance)}`)
    expect((await page.locator('.plan-hero-label').innerText()) === '90회 안에 픽업을 얻을 확률', await page.locator('.plan-hero-label').innerText())
    const rows = await page.locator('.plan-table tbody tr').allInnerTexts()
    expect(rows.length === 5 && rows[4].includes('100%') && rows[4].includes('180회'), rows.join(' | '))
    expect(rows[0].includes(`${d.needed[0].pulls}회`) && rows[0].includes((d.needed[0].pulls * 160).toLocaleString()), rows[0])
    // 게임 탭에는 계획 화면이 있는 게임만: 뽑기 계획의 네 게임과 블루 아카이브(청휘석 계획), 실버 팰리스, 트릭컬 리바이브(엘다인 픽업)
    const tabs = await page.locator('.game-switcher .game-tab').allInnerTexts()
    expect(tabs.length === 7 && tabs[4] === '블루 아카이브' && tabs[5] === '실버 팰리스' && tabs[6] === '트릭컬 리바이브', `tabs ${tabs}`)
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    expect((await overflow(page)) <= 0, 'overflow')
    await page.screenshot({ path: shot('pc-light'), fullPage: true })
    return `${pct(d.chance)} for 90 pulls`
  },
  { colorScheme: 'light' },
)

await run('inputs recalculate: pity, guarantee, copies, banner, pulls', async (page) => {
  await page.goto(`${BASE}/#genshin/plan`, { waitUntil: 'networkidle' })
  await page.getByLabel('지금 스택').fill('70')
  await page.getByLabel('뽑을 횟수').fill('20')
  await settled(page)
  let d = await api(page, 'genshin', { pity: 70, pulls: 20 })
  expect((await hero(page).innerText()) === pct(d.chance), `pity: ${await hero(page).innerText()} vs ${pct(d.chance)}`)
  await page.getByLabel(/픽업 확정이에요/).check()
  await settled(page)
  d = await api(page, 'genshin', { pity: 70, pulls: 20, guaranteed: true })
  expect((await hero(page).innerText()) === pct(d.chance) && d.chance === 1, `guaranteed: ${await hero(page).innerText()}`)
  await page.getByLabel('목표').selectOption('3')
  await settled(page)
  d = await api(page, 'genshin', { pity: 70, pulls: 20, guaranteed: true, copies: 3 })
  expect((await hero(page).innerText()) === pct(d.chance), `copies: ${await hero(page).innerText()} vs ${pct(d.chance)}`)
  expect(
    (await page.locator('.plan-hero-label').innerText()) === '20회 안에 픽업 3개를 얻을 확률',
    await page.locator('.plan-hero-label').innerText(),
  )
  // 무기 배너: 목표는 5개까지, 스택은 79까지로 맞춰진다
  await page.getByLabel('목표').selectOption('7')
  await page.getByLabel('지금 스택').fill('88')
  await page.getByRole('button', { name: '무기 이벤트 기원' }).click()
  await settled(page)
  expect((await page.getByLabel('지금 스택').inputValue()) === '79', `pity not clamped: ${await page.getByLabel('지금 스택').inputValue()}`)
  expect((await page.getByLabel('목표').inputValue()) === '5', 'copies not clamped')
  expect((await page.getByLabel('목표').locator('option').count()) === 5, 'weapon copies options')
  expect((await page.locator('.plan-result .hint').innerText()).includes('37.5%'), 'weapon note')
  // 재화로 넣기: 원석 16,000개 + 뽑기권 5장 = 105회
  await page.getByLabel('또는 원석').fill('16000')
  await page.getByLabel('뽑기권').fill('5')
  await settled(page)
  expect((await page.getByLabel('뽑을 횟수').inputValue()) === '105', `pulls from wallet: ${await page.getByLabel('뽑을 횟수').inputValue()}`)
  d = await api(page, 'genshin', { banner: 'WEAPON_EVENT', pity: 79, guaranteed: true, copies: 5, pulls: 105 })
  expect((await hero(page).innerText()) === pct(d.chance), `weapon: ${await hero(page).innerText()} vs ${pct(d.chance)}`)
  // 횟수를 직접 고치면 재화 칸이 비워진다
  await page.getByLabel('뽑을 횟수').fill('300')
  expect((await page.getByLabel('또는 원석').inputValue()) === '', 'currency not cleared')
  // 이상한 값은 범위 안으로
  await page.getByLabel('뽑을 횟수').fill('99999')
  await page.getByLabel('지금 스택').fill('-5')
  await page.getByLabel('지금 스택').blur()
  await settled(page)
  expect((await page.getByLabel('지금 스택').inputValue()) === '0', 'negative pity')
  expect((await page.locator('.plan-hero-label').innerText()).startsWith('2,000회 안에'), await page.locator('.plan-hero-label').innerText())
  expect((await page.locator('.error').count()) === 0, 'error shown')
  return 'ok'
})

await run('wuwa weapon has no 50/50, zzz words are S급', async (page) => {
  await page.goto(`${BASE}/#wuwa/plan`, { waitUntil: 'networkidle' })
  await page.getByRole('button', { name: '무기 이벤트 튜닝' }).click()
  await settled(page)
  expect((await page.getByLabel(/픽업 확정이에요/).count()) === 0, 'guarantee box shown for wuwa weapon')
  expect((await page.locator('.plan-result .stats').innerText()).includes('늘 픽업'), 'always featured')
  expect((await page.locator('.plan-table tbody tr').last().innerText()).includes('80회'), 'worst 80')
  expect((await page.locator('.plan-form .hint').innerText()).includes('별의 소리나 뽑기권'), await page.locator('.plan-form .hint').innerText())
  await page.goto(`${BASE}/#zzz/plan`, { waitUntil: 'networkidle' })
  expect((await page.locator('.plan-form').innerText()).includes('다음 S급은 픽업 확정이에요'), 'zzz wording')
  expect((await page.locator('.plan-form').innerText()).includes('폴리크롬'), 'zzz currency')
  return 'ok'
})

await run('fills pity from a loaded record (sample)', async (page) => {
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page
    .getByRole('tab', { name: '샘플 체험' })
    .click()
    .catch(async () => {
      await page.getByText('샘플 체험').first().click()
    })
  await page.getByRole('button', { name: /샘플/ }).last().click()
  await page.locator('.results').waitFor({ timeout: 20000 })
  const now = await page.locator('#banner-CHARACTER_EVENT .current-pity-now, #banner-CHARACTER_EVENT .current-pity').first().innerText()
  await page.locator('.site-nav .nav-item', { hasText: '뽑기 계획' }).click()
  await page.getByRole('button', { name: '불러온 기록으로 채우기' }).click()
  await settled(page)
  const pity = await page.getByLabel('지금 스택').inputValue()
  expect(now.includes(pity), `pity ${pity} not in "${now}"`)
  return `pity ${pity}`
})

await run(
  'chart: hover and keyboard show values, phone fits',
  async (page) => {
    await page.goto(`${BASE}/#starrail/plan`, { waitUntil: 'networkidle' })
    const chart = page.locator('.plan-chart')
    const box = await chart.boundingBox()
    expect(box.width <= 390 - 32 + 1, `chart width ${box.width}`)
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
    expect((await chart.getAttribute('aria-valuetext')).startsWith('90회 안에'), await chart.getAttribute('aria-valuetext'))
    await chart.focus()
    await page.keyboard.press('End')
    expect((await chart.getAttribute('aria-valuetext')) === '180회 안에 100%', await chart.getAttribute('aria-valuetext'))
    expect((await page.locator('.plan-tooltip').innerText()).includes('100%'), 'tooltip')
    await page.keyboard.press('Home')
    expect((await chart.getAttribute('aria-valuetext')) === '0회 안에 0%', await chart.getAttribute('aria-valuetext'))
    await page.keyboard.press('Escape')
    expect((await page.locator('.plan-tooltip').count()) === 0, 'tooltip stays after Escape')
    // 초점을 주면서 화면이 움직였으니 자리를 다시 잰다
    const at = await chart.boundingBox()
    await page.mouse.move(at.x + at.width / 2, at.y + at.height / 2)
    await page.locator('.plan-tooltip').waitFor()
    const tip = await page.locator('.plan-tooltip').boundingBox()
    expect(tip.x >= 0 && tip.x + tip.width <= 390, `tooltip off screen ${JSON.stringify(tip)}`)
    await page.screenshot({ path: shot('phone-dark-hover') })
    await page.mouse.move(5, 5)
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await page.screenshot({ path: shot('phone-dark'), fullPage: true })
    return `chart ${Math.round(box.width)}px`
  },
  { ...devices['iPhone 13'], colorScheme: 'dark' },
)

await run('address, back button and games without a plan page', async (page) => {
  await page.goto(`${BASE}/#zzz/plan`, { waitUntil: 'networkidle' })
  await page.locator('.game-switcher .game-tab[data-game="wuwa"]').click()
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#wuwa/plan'), page.url())
  // 없는 주소(#ggst/plan)로 바꾸면 지금 화면에 그대로 있고 주소도 되돌린다 (다른 없는 주소와 같은 규칙)
  await page.evaluate(() => {
    window.location.hash = '#ggst/plan'
  })
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#wuwa/plan'), `after unknown hash: ${page.url()}`)
  expect((await page.locator('h1').innerText()) === '뽑기 계획', 'left the page')
  // 블루 아카이브에는 자기 계획 화면(청휘석 계획)이 있어서 그리로 간다
  await page.locator('.game-select-button').click()
  await page.getByRole('option', { name: /블루 아카이브/ }).click()
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#bluearchive/plan'), page.url())
  expect((await page.locator('h1').innerText()) === '청휘석 계획', `h1 ${await page.locator('h1').innerText()}`)
  // 계획 화면이 없는 게임으로 바꾸면 그 게임의 첫 화면으로
  await page.locator('.game-select-button').click()
  await page.getByRole('option', { name: /길티기어/ }).click()
  await page.waitForTimeout(300)
  expect(page.url().endsWith('#ggst'), page.url())
  return 'ok'
})

// ---- 버전 재화와 잇기: 이번 버전이 끝날 때까지 더 모이는 것을 뽑을 횟수에 더한다

const incomeItem = (id, group, kind, jade, more = {}) => ({ id, group, label: id, kind, jade, tickets: 0, paid: null, basis: 'fixed', optional: false, startsAt: null, endsAt: null, note: null, levels: [], ...more })
/**
 * 정해 둔 버전 재화 응답. 지금은 2026-12-16 03:00Z, 버전은 12-22 22:00Z에 끝난다. 일일 초기화는 20:00Z라서
 * 지금 열려 있는 것(12-15 20:00Z)부터 12-22 20:00Z까지 8번 남았다.
 * 무과금: 일일 60 × 8 = 480 + 선물 300 = 780 (끝난 이벤트 500은 0) + 티켓 10장 → 780 ÷ 160 = 4회 + 10 = 14회
 * 월정액: + 90 × 8 = 720 → 1,500 ÷ 160 = 9회 + 10 = 19회
 * 월정액 + 패스: + 680과 티켓 4장 → 2,180 ÷ 160 = 13회 + 14 = 27회
 */
const incomeReport = (game, more = {}) => ({
  game,
  currency: '성옥',
  ticket: '별의 궤도 전용티켓',
  pullCost: 160,
  reset: { offsetHours: 8, hour: 4, weekday: 1 },
  checkedAt: '2026-12-16T02:00:00Z',
  stale: false,
  versions: [
    {
      version: '9.1',
      name: '',
      startsAt: '2026-11-10T22:00:00Z',
      endsAt: '2026-12-22T22:00:00Z',
      upcoming: false,
      estimatedEnd: false,
      detailed: true,
      asOf: '2026-12-01',
      items: [
        incomeItem('routine-daily', 'routine', 'daily', 60),
        incomeItem('event-over', 'event', 'once', 500, { endsAt: '2026-12-10T22:00:00Z' }),
        incomeItem('gift-open', 'gift', 'once', 300, { tickets: 10 }),
        incomeItem('paid-monthly', 'paid', 'daily', 90, { paid: 'monthly' }),
        incomeItem('paid-pass', 'paid', 'once', 680, { tickets: 4, paid: 'pass' }),
      ],
    },
  ],
  ...more,
})
const withIncome = async (page, game, body) => {
  await page.clock.setFixedTime(new Date('2026-12-16T03:00:00Z'))
  await page.route(`**/api/games/${game}/income`, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) }))
}
const chips = (page) => page.locator('.plan-income .chip')
const pressed = async (page) => (await page.locator('.plan-income .chip[aria-pressed="true"]').allInnerTexts()).join('|')
const pullsField = (page) => page.getByLabel('뽑을 횟수')

await run('income: what the rest of this version brings is added to the pulls', async (page) => {
  await withIncome(page, 'starrail', incomeReport('starrail'))
  await page.goto(`${BASE}/#starrail/plan`, { waitUntil: 'networkidle' })
  await page.locator('.plan-income').waitFor()
  expect((await page.locator('.plan-income .field-label').innerText()) === '9.1 버전이 끝날 때까지 더 모으면', await page.locator('.plan-income .field-label').innerText())
  expect((await chips(page).allInnerTexts()).join('|') === '더하지 않기|무과금 +14회|월정액 +19회|월정액 + 패스 +27회', (await chips(page).allInnerTexts()).join('|'))
  expect((await pressed(page)) === '더하지 않기', 'nothing added at first')
  expect((await page.locator('.plan-income .plan-note').innerText()).includes('오늘부터 12월 23일 (수)까지'), await page.locator('.plan-income .plan-note').innerText())
  expect((await page.locator('.plan-income a').getAttribute('href')) === '#starrail/income', 'link to the income screen')
  // 횟수를 직접 둔 채(기본 90회) 더하면 90 + 14
  await chips(page).nth(1).click()
  await settled(page)
  expect((await pullsField(page).inputValue()) === '104', `pulls ${await pullsField(page).inputValue()}`)
  expect((await page.locator('.plan-hero-label').innerText()) === '104회 안에 픽업을 얻을 확률', await page.locator('.plan-hero-label').innerText())
  const d = await api(page, 'starrail', { pulls: 104 })
  expect((await hero(page).innerText()) === pct(d.chance), `hero ${await hero(page).innerText()} vs ${pct(d.chance)}`)
  expect((await page.locator('.plan-income .plan-note').innerText()).includes('성옥 780개와 뽑기권 10장을 더했어요'), await page.locator('.plan-income .plan-note').innerText())
  // 다른 합계로 바꾸면 앞에 더한 것을 빼고 더한다: 90 + 19, 90 + 27. 빼면 90
  await chips(page).nth(2).click()
  expect((await pullsField(page).inputValue()) === '109', `monthly ${await pullsField(page).inputValue()}`)
  await chips(page).nth(3).click()
  expect((await pullsField(page).inputValue()) === '117', `pass ${await pullsField(page).inputValue()}`)
  await chips(page).nth(0).click()
  expect((await pullsField(page).inputValue()) === '90' && (await pressed(page)) === '더하지 않기', `back ${await pullsField(page).inputValue()}`)
  // 재화를 적었으면 합친 뒤에 나눈다: (100 + 780) ÷ 160 = 5회 + 뽑기권 2 + 10 = 17회 (따로 나누면 0 + 4 + 12 = 16회)
  await page.getByLabel('또는 성옥').fill('100')
  await page.getByLabel('뽑기권', { exact: true }).fill('2')
  expect((await pullsField(page).inputValue()) === '2', `wallet ${await pullsField(page).inputValue()}`)
  await chips(page).nth(1).click()
  expect((await pullsField(page).inputValue()) === '17', `wallet + income ${await pullsField(page).inputValue()}`)
  // 더한 채 재화를 고치면 같이 맞춰진다: (260 + 780) ÷ 160 = 6회 + 12 = 18회
  await page.getByLabel('또는 성옥').fill('260')
  expect((await pullsField(page).inputValue()) === '18', `wallet edited ${await pullsField(page).inputValue()}`)
  await settled(page)
  expect((await page.locator('.plan-hero-label').innerText()) === '18회 안에 픽업을 얻을 확률', await page.locator('.plan-hero-label').innerText())
  // 횟수를 직접 고치면 더한 것이 풀리고 재화 칸이 비워진다
  await pullsField(page).fill('50')
  expect((await pressed(page)) === '더하지 않기' && (await page.getByLabel('또는 성옥').inputValue()) === '', 'typing the pulls clears what was added')
  await settled(page)
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  expect((await overflow(page)) <= 0, 'overflow')
  await page.screenshot({ path: shot('income'), fullPage: true })
  return '90 → 104 → 109 → 117 → 90, wallet 17 → 18'
})

await run('income: counts what was chosen on the income screen, and the largest number stays 2,000', async (page) => {
  await withIncome(page, 'starrail', incomeReport('starrail'))
  // 버전 재화 화면에서 일일을 세지 않기로 한 사람: 무과금 300 ÷ 160 = 1회 + 10 = 11회, 월정액 1,020 → 6 + 10 = 16회
  await page.addInitScript(() => localStorage.setItem('warpluck.income.v1', JSON.stringify({ level: 1, always: { 'routine-daily': false }, picked: {}, fromNow: false })))
  await page.goto(`${BASE}/#starrail/plan`, { waitUntil: 'networkidle' })
  await page.locator('.plan-income').waitFor()
  expect((await chips(page).allInnerTexts()).join('|') === '더하지 않기|무과금 +11회|월정액 +16회|월정액 + 패스 +24회', (await chips(page).allInnerTexts()).join('|'))
  await pullsField(page).fill('1995')
  await chips(page).nth(1).click()
  expect((await pullsField(page).inputValue()) === '2000', `capped ${await pullsField(page).inputValue()}`)
  await settled(page)
  return 'ok'
})

await run('income: a phone screen, an answer of the wrong shape, and a time between versions', async (page) => {
  await withIncome(page, 'genshin', incomeReport('genshin', { currency: '원석', ticket: '뒤얽힌 인연' }))
  await page.goto(`${BASE}/#genshin/plan`, { waitUntil: 'networkidle' })
  await page.locator('.plan-income').waitFor()
  await chips(page).nth(3).click()
  await settled(page)
  expect((await pullsField(page).inputValue()) === '117', `phone ${await pullsField(page).inputValue()}`)
  expect((await page.locator('.plan-income .plan-note').innerText()).includes('원석 2,180개와 뽑기권 14장을 더했어요'), await page.locator('.plan-income .plan-note').innerText())
  expect((await overflow(page)) <= 0, 'overflow on a phone')
  await page.screenshot({ path: shot('income-phone'), fullPage: true })
  // 모양이 틀린 답: 그 칸만 없고 계획은 그대로 된다
  await page.unroute('**/api/games/genshin/income')
  await page.route('**/api/games/genshin/income', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '{"versions":"x","reset":null}' }))
  await page.reload({ waitUntil: 'networkidle' })
  await settled(page)
  expect((await page.locator('.plan-income').count()) === 0 && (await pullsField(page).inputValue()) === '90', 'wrong shape')
  // 버전과 버전 사이(끝난 뒤): 칸이 없다
  await page.unroute('**/api/games/genshin/income')
  await page.route('**/api/games/genshin/income', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(incomeReport('genshin')) }))
  await page.clock.setFixedTime(new Date('2026-12-22T22:00:00Z'))
  await page.reload({ waitUntil: 'networkidle' })
  await settled(page)
  expect((await page.locator('.plan-income').count()) === 0, 'after the version ended')
  // 끝나기 1분 전: 날마다 받는 것은 지금 열려 있는 한 번(12-22 20:00Z)만 남았다 → 60 + 300 = 360 → 2회 + 10 = 12회
  await page.clock.setFixedTime(new Date('2026-12-22T21:59:00Z'))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.plan-income').waitFor()
  expect((await chips(page).nth(1).innerText()) === '무과금 +12회', await chips(page).nth(1).innerText())
  return 'ok'
}, { ...devices['iPhone 13'], locale: 'ko-KR', timezoneId: 'Asia/Seoul' })

await run('income: 실버 팰리스 adds only 리액터 결정 (탄환 differ by banner)', async (page) => {
  await withIncome(page, 'silverpalace', incomeReport('silverpalace', { currency: '리액터 결정', ticket: '판별 탄환·추리 탄환' }))
  await page.goto(`${BASE}/#silverpalace/plan`, { waitUntil: 'networkidle' })
  await page.locator('.plan-income').waitFor()
  // 탄환은 빼고: 780 → 4회, 1,500 → 9회, 2,180 → 13회
  expect((await chips(page).allInnerTexts()).join('|') === '더하지 않기|무과금 +4회|월정액 +9회|월정액 + 패스 +13회', (await chips(page).allInnerTexts()).join('|'))
  const before = Number(await pullsField(page).inputValue())
  await chips(page).nth(1).click()
  await settled(page)
  expect(Number(await pullsField(page).inputValue()) === before + 4, `pulls ${await pullsField(page).inputValue()}`)
  const note = await page.locator('.plan-income .plan-note').innerText()
  expect(note.includes('리액터 결정 780개를 더했어요') && note.includes('탄환은 배너마다 달라서 더하지 않았고'), note)
  expect((await page.locator('.plan-income a').getAttribute('href')) === '#silverpalace/income', 'link')
  return note.slice(0, 60)
})

await run('income: the real server gives a number for every game with a plan', async (page) => {
  const out = []
  for (const game of ['genshin', 'starrail', 'zzz', 'wuwa', 'silverpalace']) {
    await page.goto(`${BASE}/#${game}/plan`, { waitUntil: 'networkidle' })
    await settled(page)
    const response = await page.request.get(`${BASE}/api/games/${game}/income`)
    const now = Date.now()
    const current = response.ok() ? (await response.json()).versions.find((version) => !version.upcoming && Date.parse(version.startsAt) <= now && now < Date.parse(version.endsAt)) : null
    if (!current) {
      // 점검 중이거나 버전 사이: 칸이 없어야 한다
      expect((await page.locator('.plan-income').count()) === 0, `${game}: a field without a current version`)
      out.push(`${game} none`)
      continue
    }
    await page.locator('.plan-income').waitFor()
    const texts = await chips(page).allInnerTexts()
    expect(texts.length === 4 && texts.slice(1).every((text) => /\+[\d,]+회$/.test(text)), `${game} ${texts}`)
    expect((await page.locator('.plan-income .field-label').innerText()).startsWith(`${current.version} 버전`), `${game} version`)
    const count = (text) => Number(text.replace(/.*\+([\d,]+)회$/, '$1').replace(/,/g, ''))
    expect(count(texts[1]) <= count(texts[2]) && count(texts[2]) <= count(texts[3]), `${game} order ${texts}`)
    out.push(`${game} ${texts[1]}`)
  }
  return out.join(', ')
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
