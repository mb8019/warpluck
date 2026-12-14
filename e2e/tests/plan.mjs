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
    // 게임 탭에는 계획 화면이 있는 게임만: 뽑기 계획의 네 게임과 블루 아카이브(청휘석 계획), 실버 팰리스
    const tabs = await page.locator('.game-switcher .game-tab').allInnerTexts()
    expect(tabs.length === 6 && tabs[4] === '블루 아카이브' && tabs[5] === '실버 팰리스', `tabs ${tabs}`)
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

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
