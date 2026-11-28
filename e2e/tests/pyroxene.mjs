// 블루 아카이브 청휘석 계획: 가진 청휘석과 한 달 수입으로 다가오는 픽업 모집마다 천장까지 갈 수 있는지.
// 브라우저 시계를 고정하고 미래시 응답을 흉내 내서, 언제 돌려도 같은 숫자가 나온다.
// 쓰는 법: node tests/pyroxene.mjs <base>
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
const out = (name) => new URL(`../out/pyroxene-${name}`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))

/** 한국 시간 12월 1일 낮 12시 */
const NOW = '2026-12-01T03:00:00Z'
const recruit = (type, student, since, until, extra = {}) => ({ type, pickup: true, rerun: false, student, studentId: null, since, until, ...extra })
const content = (id, name, startAt, endAt, confirmed, recruitments, tags = []) => ({
  id,
  name,
  type: 'event',
  raidType: null,
  runType: 'new',
  startAt,
  endAt,
  confirmed,
  spoiler: false,
  tags,
  recruitments,
})
const A = ['2026-11-24T02:00:00Z', '2026-12-08T02:00:00Z']
const B = ['2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z']
const C = ['2026-12-22T02:00:00Z', '2027-01-05T02:00:00Z']
const FUTURES = {
  checkedAt: NOW,
  stale: false,
  contents: [
    content('ended', '끝난 이벤트', '2026-11-10T02:00:00Z', '2026-11-24T02:00:00Z', true, [recruit('usual', '끝난학생', '2026-11-10T02:00:00Z', '2026-11-24T02:00:00Z')]),
    content('a', '진행 중 이벤트', ...A, true, [
      recruit('usual', '세나(사복)', ...A, { rerun: true }),
      recruit('given', '배포학생', ...A),
      { ...recruit('usual', '함께나오는학생', ...A), pickup: false },
    ]),
    content('b', '다음 이벤트', ...B, true, [recruit('limited', '세이아(수영복)', ...B), recruit('limited', '하스미(수영복)', ...B), recruit('usual', '카스미(수영복)', ...B)], ['recruit_free_100']),
    content('c', '예상 이벤트', ...C, false, [recruit('usual', '안나', ...C), recruit('fes', '호시노(임전)', ...C), recruit('recollect', '리콜렉트학생', ...C)]),
    content('d', '예상 4', '2027-01-05T02:00:00Z', '2027-01-19T02:00:00Z', false, [recruit('usual', '에리나', '2027-01-05T02:00:00Z', '2027-01-19T02:00:00Z')]),
    content('e', '예상 5', '2027-01-19T02:00:00Z', '2027-02-02T02:00:00Z', false, [recruit('usual', '츠무기', '2027-01-19T02:00:00Z', '2027-02-02T02:00:00Z')]),
    content('f', '예상 6', '2027-02-02T02:00:00Z', '2027-02-09T02:00:00Z', false, [recruit('usual', '칸나', '2027-02-02T02:00:00Z', '2027-02-09T02:00:00Z')]),
    content('raid', '총력전', '2026-12-10T02:00:00Z', '2026-12-17T02:00:00Z', true, []),
  ],
}
/** 운 분석에 적어 둔 스택: 한정 50, 일반 150, 이번 기간 마일리지 10 */
const RECORD = { SPECIAL: { pickups: [], current: 50 }, NORMAL: { pickups: [], current: 150 }, mileage: 10 }

async function run(name, fn, options = {}, futures = (route) => route.fulfill({ json: FUTURES })) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  await context.clock.install({ time: new Date(NOW) })
  await context.route('**/api/bluearchive/futures', futures)
  await context.addInitScript((record) => {
    if (!localStorage.getItem('warpluck.bluearchive.v1')) localStorage.setItem('warpluck.bluearchive.v1', JSON.stringify(record))
  }, RECORD)
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL|status of 502/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 700)}`)
    await page.screenshot({ path: out(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}.png`), fullPage: true }).catch(() => {})
  }
  await context.close()
}

const open = async (page) => {
  await page.goto(`${BASE}/#bluearchive/plan`, { waitUntil: 'networkidle' })
  await page.locator('.pyro').waitFor()
}
/** 모집 줄을 학생 이름으로 읽는다 */
const rows = (page) =>
  page.evaluate(() =>
    Object.fromEntries(
      [...document.querySelectorAll('.pyro-row')].map((row) => [
        row.querySelector('.student-name').textContent,
        {
          text: row.querySelector('.pyro-meter').innerText.replace(/\s+/g, ' '),
          enough: row.querySelector('.pyro-meter').classList.contains('enough'),
          chosen: row.querySelector('.pyro-choose').getAttribute('aria-pressed') === 'true',
          type: row.querySelector('.recruit-type').textContent,
          fill: Math.round(parseFloat(row.querySelector('.meter-fill').style.width)),
        },
      ]),
    ),
  )
const summary = (page) =>
  page.evaluate(() => Object.fromEntries([...document.querySelectorAll('.pyro-summary > div')].map((tile) => [tile.querySelector('dt').textContent.trim(), tile.querySelector('dd').innerText.replace(/\s+/g, ' ')])))
const choose = (page, student) => page.getByRole('button', { name: new RegExp(`\\(${student.replace(/[()]/g, '\\$&')}\\)`) }).click()

await run('lists pickup recruitments by period, without given, recollect, non-pickup or ended ones', async (page) => {
  await open(page)
  const menu = await page.locator('.nav-item', { hasText: '청휘석 계획' }).count()
  expect(menu >= 1, 'the menu has no 청휘석 계획')
  expect((await page.title()).startsWith('청휘석 계획'), `title ${await page.title()}`)
  const groups = await page.locator('.pyro-group h3').allInnerTexts()
  expect(groups.length === 4, `the first four periods should show, got ${groups.length}`)
  expect(groups[0].includes('진행 중') && groups[0].includes('11월 24일') && groups[0].includes('7일 남음'), `group 1: ${groups[0]}`)
  expect(groups[1].includes('확정') && groups[1].includes('7일 뒤 시작') && groups[1].includes('무료 100회 모집 기간'), `group 2: ${groups[1]}`)
  expect(groups[2].includes('예상') && groups[2].includes('21일 뒤 시작'), `group 3: ${groups[2]}`)
  const seen = await rows(page)
  const names = Object.keys(seen)
  expect(JSON.stringify(names) === JSON.stringify(['세나(사복)', '세이아(수영복)', '하스미(수영복)', '카스미(수영복)', '호시노(임전)', '안나', '에리나']), `rows ${names}`)
  expect(seen['세이아(수영복)'].type === '한정 신규' && seen['호시노(임전)'].type === '페스 신규' && seen['세나(사복)'].type === '복각', 'recruitment labels')
  // 나머지 기간은 "더 보기"로
  await page.getByRole('button', { name: /뒤 일정 더 보기 \(모집 2개\)/ }).click()
  expect((await page.locator('.pyro-group').count()) === 6, 'all six periods after 더 보기')
  expect((await page.getByRole('button', { name: /뒤 일정 더 보기/ }).count()) === 0, 'the button should go away')
  return names.join(', ')
})

await run('counts what gathers by the end of each recruitment against the cost of the ceiling', async (page) => {
  await open(page)
  // 기본: 패키지는 안 산 것, 한 달 10,000개
  for (const pack of ['월간 청휘석 패키지', '하프 월간 청휘석 패키지'])
    expect((await page.getByRole('button', { name: new RegExp(`^${pack}`) }).getAttribute('aria-pressed')) === 'false', `${pack} should start off`)
  let top = await summary(page)
  expect(top['한 달 수입'].startsWith('10,000개') && top['한 달 수입'].includes('모집 약 83회'), `income ${top['한 달 수입']}`)
  expect(top['천장 한 번 (200스택)'].startsWith('19,200개') && top['천장 한 번 (200스택)'].includes('약 58일'), `ceiling ${top['천장 한 번 (200스택)']}`)
  expect(top['지금 스택'].includes('한정 픽업 50') && top['지금 스택'].includes('일반 150'), `stacks ${top['지금 스택']}`)
  await page.getByLabel('지금 가진 청휘석').fill('12000')
  let seen = await rows(page)
  // 진행 중(6일 남음): 12,000 + 2,000. 일반 150스택 → 50회, 마일리지 10에서 시작해 티켓 없음
  expect(seen['세나(사복)'].text.includes('모이는 청휘석 14,000개 / 천장까지 6,000개') && seen['세나(사복)'].text.includes('8,000개 남아요'), seen['세나(사복)'].text)
  expect(seen['세나(사복)'].text.includes('일반 모집 스택 150스택에서 모집 50회') && !seen['세나(사복)'].text.includes('티켓'), seen['세나(사복)'].text)
  // 다음 기간(20일 뒤 끝): 12,000 + 6,666. 한정 50스택 → 150회, 그중 마일리지 티켓 20회 → 130회 × 120
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 18,666개 / 천장까지 15,600개'), seen['세이아(수영복)'].text)
  expect(seen['세이아(수영복)'].text.includes('한정 픽업 50스택에서 모집 150회, 그중 티켓 20회') && seen['세이아(수영복)'].enough, seen['세이아(수영복)'].text)
  // 페스도 한정 스택: 34일 뒤 끝 → 12,000 + 11,333
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 23,333개 / 천장까지 15,600개'), seen['호시노(임전)'].text)

  // 세이아를 뽑기로 하면 그만큼이 뒤에서 빠지고, 한정 스택은 0에서 다시 시작한다
  await choose(page, '세이아(수영복)')
  seen = await rows(page)
  expect(seen['세이아(수영복)'].chosen && seen['세이아(수영복)'].text.includes('3,066개 남아요'), seen['세이아(수영복)'].text)
  expect(seen['세나(사복)'].text.includes('14,000개'), 'an earlier recruitment should not change')
  // 같은 기간의 다음 한정: 0스택 → 200회. 마일리지는 150에서 이어지고 150에서 받아 둔 티켓 10장을 먼저 쓴다.
  // 그 뒤 170·270·330에서 10장씩 (350은 마지막 모집에 받아서 못 쓴다) → 티켓 40회, 160회 × 120
  expect(seen['하스미(수영복)'].text.includes('모이는 청휘석 3,066개 / 천장까지 19,200개'), seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].text.includes('모집 200회, 그중 티켓 40회'), seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].text.includes('천장까지 16,134개(모집 135회) 모자라요') && !seen['하스미(수영복)'].enough, seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].fill === 16, `meter ${seen['하스미(수영복)'].fill}%`)
  expect(seen['카스미(수영복)'].text.includes('모이는 청휘석 3,066개 / 천장까지 3,600개') && seen['카스미(수영복)'].text.includes('534개(모집 5회) 모자라요'), seen['카스미(수영복)'].text)
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 7,733개 / 천장까지 19,200개') && seen['호시노(임전)'].text.includes('한정 픽업 0스택에서 모집 200회'), seen['호시노(임전)'].text)
  expect(seen['안나'].text.includes('1,733개 남아요'), seen['안나'].text)
  await page.getByText('1개 뽑기로 함').waitFor()

  // 가진 티켓은 청휘석보다 먼저 쓴다
  await page.getByLabel('모집 티켓 (횟수)').fill('30')
  seen = await rows(page)
  expect(seen['세나(사복)'].text.includes('천장까지 2,400개') && seen['세나(사복)'].text.includes('그중 티켓 30회'), seen['세나(사복)'].text)
  expect(seen['세이아(수영복)'].text.includes('천장까지 12,000개') && seen['세이아(수영복)'].text.includes('그중 티켓 50회'), seen['세이아(수영복)'].text)
  // 고른 모집(세이아)에서 티켓을 다 썼으니 그 뒤에는 남지 않는다
  expect(seen['호시노(임전)'].text.includes('천장까지 19,200개'), seen['호시노(임전)'].text)
  return seen['하스미(수영복)'].text
})

await run('monthly packages are off by default and add to the income when pressed', async (page) => {
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('12000')
  const monthly = page.getByRole('button', { name: /^월간 청휘석 패키지/ })
  const half = page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ })
  expect((await monthly.innerText()).includes('+1,592') && (await half.innerText()).includes('+776'), 'package amounts')
  await monthly.click()
  let top = await summary(page)
  expect(top['한 달 수입'].startsWith('11,592개') && (await monthly.getAttribute('aria-pressed')) === 'true', `with the monthly pack: ${top['한 달 수입']}`)
  // 20일 × 11,592 / 30 = 7,728
  expect((await rows(page))['세이아(수영복)'].text.includes('모이는 청휘석 19,728개'), (await rows(page))['세이아(수영복)'].text)
  await half.click()
  top = await summary(page)
  expect(top['한 달 수입'].startsWith('12,368개'), `with both packs: ${top['한 달 수입']}`)
  await monthly.click()
  top = await summary(page)
  expect(top['한 달 수입'].startsWith('10,776개') && (await monthly.getAttribute('aria-pressed')) === 'false', `half only: ${top['한 달 수입']}`)
  // 한 달 수입을 고치면 어림값 안내는 사라진다
  await page.getByText('어림값이에요').waitFor()
  await page.getByLabel('한 달에 모으는 청휘석').fill('13000')
  top = await summary(page)
  expect(top['한 달 수입'].startsWith('13,776개'), `edited income: ${top['한 달 수입']}`)
  expect((await page.getByText('어림값이에요').count()) === 0, 'the default-income note should go away')
  return top['한 달 수입']
})

await run('what was typed and chosen is kept in this browser only', async (page) => {
  const sent = []
  page.on('request', (request) => {
    if (request.url().includes('/api/') && request.method() !== 'GET') sent.push(request.url())
  })
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('24000')
  await page.getByLabel('모집 티켓 (횟수)').fill('10')
  await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).click()
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  await choose(page, '츠무기')
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.pyro-row').first().waitFor()
  expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '24000', 'pyroxene was not kept')
  expect((await page.getByLabel('모집 티켓 (횟수)').inputValue()) === '10', 'tickets were not kept')
  expect((await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).getAttribute('aria-pressed')) === 'true', 'the pack was not kept')
  // 고른 모집이 뒤쪽 기간에 있으면 거기까지는 펼쳐 둔다
  const seen = await rows(page)
  expect(seen['츠무기']?.chosen === true, `the chosen recruitment is not shown: ${Object.keys(seen)}`)
  expect(sent.length === 0, `sent to the server: ${sent}`)
  const stored = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')))
  expect(stored.pyroxene === 24000 && stored.packs.half === true && stored.packs.monthly === false && stored.chosen.length === 1, JSON.stringify(stored))
  // 이상한 저장값으로도 열린다
  await page.evaluate(() => localStorage.setItem('warpluck.bluearchive.plan.v1', '{"pyroxene":"많이","tickets":-5,"monthly":1e99,"packs":7,"chosen":[1,null,{}]}'))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.pyro-row').first().waitFor()
  const top = await summary(page)
  expect(top['한 달 수입'].startsWith('99,999개'), `broken settings: ${top['한 달 수입']}`)
  expect(!/NaN|undefined|Infinity/.test(await page.locator('main').innerText()), 'broken text')
  return JSON.stringify(stored)
})

await run('a chosen recruitment stays chosen when its predicted date moves, and old names still work', async (page, context) => {
  // 예전 방식으로 기억된 것(학생 번호@시작하는 때)과 이름으로 기억된 것
  await page.addInitScript(() => {
    if (!localStorage.getItem('warpluck.bluearchive.plan.v1'))
      localStorage.setItem(
        'warpluck.bluearchive.plan.v1',
        JSON.stringify({ pyroxene: 12000, tickets: 0, monthly: 10000, packs: {}, chosen: ['10123@2026-12-08T02:00:00Z', '안나@2026-12-22T02:00:00Z', '사라진학생@2026-12-22T02:00:00Z'] }),
      )
  })
  // 공지가 나오면서 다음 이벤트가 이틀 밀렸고, 세이아에 학생 번호가 붙어 있다
  const moved = JSON.parse(JSON.stringify(FUTURES))
  const shift = (iso) => new Date(Date.parse(iso) + 2 * 86_400_000).toISOString().replace('.000Z', 'Z')
  for (const item of moved.contents.filter((c) => c.id === 'c')) {
    item.startAt = shift(item.startAt)
    for (const r of item.recruitments) r.since = shift(r.since)
  }
  moved.contents.find((c) => c.id === 'b').recruitments[0].studentId = '10123'
  await context.unroute('**/api/bluearchive/futures')
  await context.route('**/api/bluearchive/futures', (route) => route.fulfill({ json: moved }))
  await open(page)
  await page.locator('.pyro-row').first().waitFor()
  let seen = await rows(page)
  expect(seen['세이아(수영복)'].chosen, 'a mark remembered by student number was lost')
  expect(seen['안나'].chosen, 'a mark was lost when the predicted date moved two days')
  expect(!seen['호시노(임전)'].chosen && !seen['하스미(수영복)'].chosen, 'other recruitments got marked')
  await page.getByText('2개 뽑기로 함').waitFor()
  // 하나를 더 고르면 지금 일정의 이름으로 다시 적고, 사라진 모집은 정리한다
  await choose(page, '카스미(수영복)')
  const stored = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')).chosen)
  expect(
    JSON.stringify([...stored].sort()) === JSON.stringify(['세이아(수영복)@2026-12-08T02:00:00Z', '안나@2026-12-24T02:00:00Z', '카스미(수영복)@2026-12-08T02:00:00Z'].sort()),
    `stored ${JSON.stringify(stored)}`,
  )
  // 고른 것을 다시 누르면 빠진다
  await choose(page, '안나')
  seen = await rows(page)
  expect(!seen['안나'].chosen && seen['세이아(수영복)'].chosen && seen['카스미(수영복)'].chosen, 'toggling off did not work')
  return JSON.stringify(stored)
})

await run(
  'the schedule failing leaves the calculator usable',
  async (page) => {
    await open(page)
    await page.locator('.pyro-targets [role="alert"]').waitFor({ timeout: 10000 })
    await page.getByLabel('한 달에 모으는 청휘석').fill('12000')
    const top = await summary(page)
    expect(top['한 달 수입'].startsWith('12,000개') && top['천장 한 번 (200스택)'].includes('약 48일'), JSON.stringify(top))
    expect((await page.locator('.pyro-row').count()) === 0, 'rows without a schedule')
    return await page.locator('.pyro-targets [role="alert"]').innerText()
  },
  {},
  (route) => route.fulfill({ status: 502, contentType: 'text/html', body: '<html>bad gateway</html>' }),
)

await run(
  'an empty schedule says so',
  async (page) => {
    await open(page)
    await page.getByText('미래시에 다가오는 픽업 모집이 없어요.').waitFor({ timeout: 10000 })
    return 'ok'
  },
  {},
  (route) => route.fulfill({ json: { checkedAt: NOW, stale: false, contents: [] } }),
)

for (const [label, options] of [
  ['pc-dark', { colorScheme: 'dark' }],
  ['phone-light', { ...devices['iPhone SE'], colorScheme: 'light' }],
]) {
  await run(
    `${label}: fits the screen and passes the accessibility check`,
    async (page) => {
      await open(page)
      await page.getByLabel('지금 가진 청휘석').fill('12000')
      await choose(page, '세이아(수영복)')
      await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
      // 막대가 다 움직인 뒤에 본다
      await page.waitForTimeout(600)
      expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
      await page.evaluate(axeSource)
      const v = await page.evaluate(async () => (await window.axe.run(document)).violations.map((x) => `${x.id}:${x.nodes.length}`))
      expect(v.length === 0, `axe ${v}`)
      await page.screenshot({ path: out(`${label}.png`), fullPage: true })
      return 'ok'
    },
    options,
  )
}

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
