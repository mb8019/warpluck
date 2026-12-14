// 버전 재화(#starrail/income) 화면 테스트. 쓰는 법: node tests/income.mjs <base>
// 서버 응답을 정해 둔 값으로 바꿔 놓고 본다. 기대값은 앱 코드가 아니라 손으로 구한 값이다 (식을 주석에 적었다).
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
const shot = (name) => new URL(`../out/income-${name}.png`, import.meta.url).pathname
const KEY = 'warpluck.income.v1'
/** 한국 시간 12월 14일(월) 낮 12시 */
const NOON = '2026-12-14T03:00:00Z'

const item = (id, group, label, kind, jade, more = {}) => ({ id, group, label, kind, jade, tickets: 0, paid: null, basis: 'fixed', optional: false, startsAt: null, endsAt: null, note: null, levels: [], ...more })
const LEVELS = [
  { label: '별 전부 + 추가 보상', jade: 900 },
  { label: '별 전부', jade: 800 },
  { label: '별 절반', jade: 360 },
  { label: '안 해요', jade: 0 },
]
/**
 * 정해 둔 응답. 초기화는 서버 시간(UTC+8) 4시 = 20:00Z, 주는 월요일 4시 = 일요일 20:00Z.
 * 9.1 (11-10 22:00Z ~ 12-22 22:00Z): 일일 초기화 11-11 … 12-22 = 42번, 주간 11-15·22·29·12-06·13·20 = 6번, 달 초기화 11-30 20:00Z = 1번
 * 9.0 (10-06 22:00Z ~ 11-10 22:00Z): 일일 35번, 주간 10-11·18·25·11-01·08 = 5번
 */
const REPORT = {
  game: 'starrail',
  currency: '성옥',
  ticket: '별의 궤도 전용티켓',
  pullCost: 160,
  reset: { offsetHours: 8, hour: 4, weekday: 1 },
  checkedAt: '2026-12-14T02:57:00Z',
  stale: false,
  versions: [
    { version: '9.2', name: '', startsAt: '2026-12-22T22:00:00Z', endsAt: '2027-02-02T22:00:00Z', upcoming: true, estimatedEnd: true, detailed: false, asOf: null, items: [item('routine-daily', 'routine', '일일 훈련', 'daily', 60)] },
    {
      version: '9.1',
      name: '시험 버전',
      startsAt: '2026-11-10T22:00:00Z',
      endsAt: '2026-12-22T22:00:00Z',
      upcoming: false,
      estimatedEnd: false,
      detailed: true,
      asOf: '2026-12-14',
      items: [
        item('routine-daily', 'routine', '일일 훈련', 'daily', 60),
        item('routine-weekly', 'routine', '주간 점수 보상', 'weekly', 225),
        item('endgame-moc-1', 'endgame', '혼돈의 기억 · 시험', 'once', 800, { startsAt: '2026-11-15T20:00:00Z', endsAt: '2026-12-27T20:00:00Z', levels: LEVELS }),
        item('event-a', 'event', '먼저 끝난 이벤트', 'once', 1200, { basis: 'wiki', endsAt: '2026-12-01T20:00:00Z' }),
        item('event-b', 'event', '아직 하는 이벤트', 'once', 500, { basis: 'estimate', endsAt: '2026-12-22T20:00:00Z', note: '어림한 까닭' }),
        item('gift-login', 'gift', '출석 이벤트', 'once', 0, { tickets: 10 }),
        item('paid-monthly', 'paid', '월정액', 'daily', 100, { paid: 'monthly' }),
        item('paid-pass', 'paid', '유료 패스', 'once', 680, { tickets: 4, paid: 'pass' }),
        item('extra-embers', 'extra', '잔화 교환', 'monthly', 0, { tickets: 5, optional: true }),
        item('extra-hoyolab', 'extra', 'HoYoLAB 출석 체크', 'monthly', 60, { basis: 'wiki', optional: true }),
      ],
    },
    {
      version: '9.0',
      name: '지난 버전',
      startsAt: '2026-10-06T22:00:00Z',
      endsAt: '2026-11-10T22:00:00Z',
      upcoming: false,
      estimatedEnd: false,
      detailed: false,
      asOf: null,
      items: [
        item('routine-daily', 'routine', '일일 훈련', 'daily', 60),
        item('routine-weekly', 'routine', '주간 점수 보상', 'weekly', 225),
        item('gift-usual', 'gift', '선물', 'once', 300, { basis: 'estimate', endsAt: '2026-11-01T00:00:00Z' }),
        item('paid-monthly', 'paid', '월정액', 'daily', 100, { paid: 'monthly' }),
      ],
    },
  ],
}

async function run(name, fn, options = {}) {
  const { now = NOON, reply = REPORT, ...rest } = options
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...rest })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    // 일부러 틀린 응답을 주는 테스트에서는 브라우저가 실패한 요청을 적는다
    if (m.type() === 'error' && !/TUNNEL|Failed to load resource/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  if (now) await page.clock.setFixedTime(new Date(now))
  if (reply !== null)
    await page.route('**/api/games/starrail/income', (route) =>
      typeof reply === 'function' ? reply(route) : route.fulfill({ status: 200, contentType: 'application/json', body: typeof reply === 'string' ? reply : JSON.stringify(reply) }),
    )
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

const open = async (page, saved) => {
  if (saved !== undefined) await page.addInitScript(([key, value]) => localStorage.getItem('income-test-set') || (localStorage.setItem(key, value), localStorage.setItem('income-test-set', '1')), [KEY, typeof saved === 'string' ? saved : JSON.stringify(saved)])
  await page.goto(`${BASE}/#starrail/income`, { waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
}
/** 합계 셋: { 무과금: ['49회', '성옥 6,370 · 티켓 10장'], … } */
const totals = (page) =>
  page.evaluate(() => Object.fromEntries([...document.querySelectorAll('.income-total')].map((box) => [box.querySelector('dt').textContent, [box.querySelector('.income-pulls').textContent, box.querySelector('.income-total-sub').textContent]])))
const sameTotals = async (page, want, why) => {
  const got = await totals(page)
  expect(JSON.stringify(got) === JSON.stringify(want), `${why}: ${JSON.stringify(got)} ≠ ${JSON.stringify(want)}`)
}
const row = (page, label) => page.locator('.income-row', { hasText: label })
const amount = (page, label) => row(page, label).locator('.income-amount').innerText()
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
}

// 9.1 버전 전체: 일일 60×42 = 2,520 · 주간 225×6 = 1,350 · 고난이도 800 · 이벤트 1,200 + 500 → 6,370 = 39회(6,370÷160 = 39.8) + 티켓 10 = 49회
// 월정액 +100×42 = 4,200 → 10,570 = 66회 + 10 = 76회. 패스 +680·티켓 4 → 11,250 = 70회 + 14 = 84회
const FULL = { 무과금: ['49회', '성옥 6,370 · 티켓 10장'], 월정액: ['76회', '성옥 10,570 · 티켓 10장'], '월정액 + 패스': ['84회', '성옥 11,250 · 티켓 14장'] }
// 12월 14일 낮(03:00Z)부터: 일일 12-13 20:00Z에 열린 것부터 12-22까지 10번 = 600 · 주간 12-13·12-20 = 2번 = 450 · 고난이도 800 · 끝난 이벤트 0 · 남은 이벤트 500
// → 2,350 = 14회 + 10 = 24회. 월정액 +1,000 → 3,350 = 20 + 10 = 30회. 패스 → 4,030 = 25 + 14 = 39회
const LEFT = { 무과금: ['24회', '성옥 2,350 · 티켓 10장'], 월정액: ['30회', '성옥 3,350 · 티켓 10장'], '월정액 + 패스': ['39회', '성옥 4,030 · 티켓 14장'] }

await run('opens on the current version and adds up the whole version (hand-calculated)', async (page) => {
  await open(page)
  expect((await page.title()) === '버전 재화 · 스타레일 | 워프럭', `title ${await page.title()}`)
  expect((await page.locator('#income-version').innerText()) === '9.1 버전 「시험 버전」', await page.locator('#income-version').innerText())
  const period = await page.locator('.income-period').innerText()
  // 12-14 03:00Z에서 12-22 22:00Z까지 8일 19시간
  expect(period === '11월 11일 (수) ~ 12월 23일 (수) · 42일 · 8일 남았어요', period)
  await sameTotals(page, FULL, 'whole version')
  expect((await amount(page, '일일 훈련')) === '2,520\n60 × 42일', await amount(page, '일일 훈련'))
  expect((await amount(page, '주간 점수 보상')) === '1,350\n225 × 6주', await amount(page, '주간 점수 보상'))
  expect((await amount(page, '월정액')) === '4,200\n100 × 42일', await amount(page, '월정액'))
  expect((await amount(page, '유료 패스')) === '680 + 티켓 4장', await amount(page, '유료 패스'))
  expect((await amount(page, '출석 이벤트')) === '티켓 10장', await amount(page, '출석 이벤트'))
  // 고르면 더하는 것은 처음에 빠져 있다
  expect(!(await row(page, '잔화 교환').getByRole('checkbox').isChecked()), 'embers start unchecked')
  expect((await amount(page, '잔화 교환')).includes('안 세요'), await amount(page, '잔화 교환'))
  // 묶음 합계
  const sums = await page.evaluate(() => Object.fromEntries([...document.querySelectorAll('.income-group h3')].map((h) => [h.firstChild.textContent, h.querySelector('.income-group-sum')?.textContent ?? null])))
  expect(JSON.stringify(sums) === JSON.stringify({ '날마다·주마다': '3,870', 고난이도: '800', '버전 이벤트': '1,700', '보상·선물': '티켓 10장', '돈을 쓰면 (월정액·패스)': null, '고르면 더하는 것': '0' }), JSON.stringify(sums))
  // 근거 표시와 덧붙인 글
  expect((await row(page, '아직 하는 이벤트').innerText()).includes('어림') && (await row(page, '아직 하는 이벤트').innerText()).includes('어림한 까닭'), 'estimate tag and note')
  expect((await row(page, '먼저 끝난 이벤트').innerText()).includes('위키'), 'wiki tag')
  expect((await row(page, '아직 하는 이벤트').innerText()).includes('12월 23일 오전 5:00까지'), await row(page, '아직 하는 이벤트').innerText())
  await page.screenshot({ path: shot('pc'), fullPage: true })
})

await run('counting from today drops what ended and what already passed (hand-calculated)', async (page) => {
  await open(page)
  await page.getByRole('button', { name: '오늘부터 남은 것' }).click()
  await sameTotals(page, LEFT, 'from today')
  expect((await amount(page, '일일 훈련')) === '600\n60 × 10일', await amount(page, '일일 훈련'))
  expect((await amount(page, '주간 점수 보상')) === '450\n225 × 2주', await amount(page, '주간 점수 보상'))
  expect((await amount(page, '먼저 끝난 이벤트')) === '0', await amount(page, '먼저 끝난 이벤트'))
  expect((await row(page, '먼저 끝난 이벤트').innerText()).includes('끝났어요'), 'ended tag')
  expect(await row(page, '먼저 끝난 이벤트').getByRole('checkbox').isDisabled(), 'ended row cannot be ticked')
  // 다시 열어도 기억한다
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
  await sameTotals(page, LEFT, 'after reload')
  await page.getByRole('button', { name: '버전 전체' }).click()
  await sameTotals(page, FULL, 'back to the whole version')
})

// 초기화(한국 시간 오전 5시 = 20:00Z) 바로 앞뒤. 12-13 19:59Z에는 12-12 20:00Z에 열린 일일(11번 = 660)과 12-06에 열린 주간(3번 = 675)이 아직 남아 있다
// → 660 + 675 + 800 + 500 = 2,635 = 16회 + 10 = 26회. 20:00Z가 되면 위 LEFT와 같다 (24회)
for (const [at, pulls, daily, weekly, zone] of [
  ['2026-12-13T19:59:59Z', '26회', '660\n60 × 11일', '675\n225 × 3주', 'Asia/Seoul'],
  ['2026-12-13T20:00:00Z', '24회', '600\n60 × 10일', '450\n225 × 2주', 'Asia/Seoul'],
  ['2026-12-13T19:59:59Z', '26회', '660\n60 × 11일', '675\n225 × 3주', 'America/Los_Angeles'],
  ['2026-12-13T20:00:00Z', '24회', '600\n60 × 10일', '450\n225 × 2주', 'Pacific/Kiritimati'],
]) {
  await run(
    `the daily and weekly reset at ${at} in ${zone} (hand-calculated)`,
    async (page) => {
      await open(page, { fromNow: true })
      expect((await totals(page))['무과금'][0] === pulls, JSON.stringify(await totals(page)))
      expect((await amount(page, '일일 훈련')) === daily, await amount(page, '일일 훈련'))
      expect((await amount(page, '주간 점수 보상')) === weekly, await amount(page, '주간 점수 보상'))
      // 날짜 글은 어느 시간대에서 봐도 한국 시간이다
      const period = await page.locator('.income-period').innerText()
      expect(period.startsWith('11월 11일 (수) ~ 12월 23일 (수) · 42일'), period)
    },
    { now: at, timezoneId: zone },
  )
}

await run('endgame level, unticking a row and adding the optional rows (hand-calculated)', async (page) => {
  await open(page)
  // 별 전부 + 추가 보상 900: 6,470 = 40회 + 10 = 50회
  await page.getByRole('button', { name: /^별 전부 \+ 추가 보상/ }).click()
  expect((await totals(page))['무과금'].join() === '50회,성옥 6,470 · 티켓 10장', JSON.stringify(await totals(page)))
  // 안 해요: 5,570 = 34회 + 10 = 44회
  await page.getByRole('button', { name: /^안 해요/ }).click()
  expect((await totals(page))['무과금'].join() === '44회,성옥 5,570 · 티켓 10장', JSON.stringify(await totals(page)))
  await page.getByRole('button', { name: /^별 전부 800/ }).click()
  // 이벤트 하나를 빼면 5,170 = 32회 + 10 = 42회
  await row(page, '먼저 끝난 이벤트').getByRole('checkbox').uncheck()
  expect((await totals(page))['무과금'].join() === '42회,성옥 5,170 · 티켓 10장', JSON.stringify(await totals(page)))
  expect((await amount(page, '먼저 끝난 이벤트')).includes('안 세요'), 'says it is not counted')
  await row(page, '먼저 끝난 이벤트').getByRole('checkbox').check()
  // 고르면 더하는 것: 잔화 교환 티켓 5 × 1달, HoYoLAB 60 × 1달 → 6,430 = 40회 + 15 = 55회
  await row(page, '잔화 교환').getByRole('checkbox').check()
  await row(page, 'HoYoLAB 출석 체크').getByRole('checkbox').check()
  expect((await totals(page))['무과금'].join() === '55회,성옥 6,430 · 티켓 15장', JSON.stringify(await totals(page)))
  expect((await amount(page, '잔화 교환')) === '티켓 5장\n티켓 5장 × 1달', await amount(page, '잔화 교환'))
  // 기본과 다른 것만 저장한다. 다시 열어도 그대로다
  const saved = await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), KEY)
  expect(JSON.stringify(saved) === JSON.stringify({ level: 1, always: { 'extra-embers': true, 'extra-hoyolab': true }, picked: {}, fromNow: false }), JSON.stringify(saved))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
  expect((await totals(page))['무과금'][0] === '55회', 'kept after reload')
})

await run('other versions: the past one, the estimated next one, and the comparison table (hand-calculated)', async (page) => {
  await open(page)
  const tabs = await page.getByRole('group', { name: '버전', exact: true }).getByRole('button').allInnerTexts()
  expect(tabs.join() === '9.2 예상,9.1 지금,9.0', tabs.join())
  // 9.0: 일일 60×35 = 2,100 · 주간 225×5 = 1,125 · 선물 300 → 3,525 = 22회. 월정액 +3,500 → 7,025 = 43회. 패스가 없어 그대로 43회
  await page.getByRole('button', { name: '9.0', exact: true }).click()
  await sameTotals(page, { 무과금: ['22회', '성옥 3,525'], 월정액: ['43회', '성옥 7,025'], '월정액 + 패스': ['43회', '성옥 7,025'] }, '9.0')
  expect((await page.locator('.income-period').innerText()) === '10월 7일 (수) ~ 11월 11일 (수) · 35일 · 지난 버전이에요', await page.locator('.income-period').innerText())
  expect((await page.getByRole('button', { name: '오늘부터 남은 것' }).count()) === 0, 'a past version has no "from today"')
  expect((await page.locator('.income-head').innerText()).includes('지난 버전들의 평균'), 'says it uses averages')
  // 9.2: 일일 60×42 = 2,520 = 15회
  await page.getByRole('button', { name: '9.2 예상' }).click()
  await sameTotals(page, { 무과금: ['15회', '성옥 2,520'], 월정액: ['15회', '성옥 2,520'], '월정액 + 패스': ['15회', '성옥 2,520'] }, '9.2')
  expect((await page.locator('.income-head').innerText()).includes('모두 어림이에요'), 'says it is an estimate')
  expect((await page.getByRole('button', { name: '오늘부터 남은 것' }).count()) === 0, 'an upcoming version has no "from today"')
  const table = await page.evaluate(() => [...document.querySelectorAll('.income-compare tbody tr')].map((tr) => [...tr.children].map((cell) => (cell.tagName === 'TH' ? cell.firstChild.textContent : cell.textContent)).join('|')))
  expect(table.join(' / ') === '9.2 예상|42일|15회|15회|15회 / 9.1 지금|42일|49회|76회|84회 / 9.0|35일|22회|43회|43회', table.join(' / '))
})

for (const [name, saved, want] of [
  ['not JSON', '{oops', '49회'],
  ['null', 'null', '49회'],
  ['an array', '[1,2]', '49회'],
  ['wrong types', { level: 'x', always: 7, picked: [1], fromNow: 'yes' }, '49회'],
  ['a level past the end', { level: 9 }, '44회'],
  ['a huge level', { level: 1e9 }, '49회'],
  ['odd ids and versions', { always: { '<script>': true, 'extra-embers': 'yes' }, picked: { 'nine.one': { 'event-a': false }, 9.1: { 'event-a': null, __proto__: false } } }, '49회'],
  ['a real saved choice', { picked: { 9.1: { 'event-a': false } } }, '42회'],
]) {
  await run(`a saved value that is ${name}`, async (page) => {
    await open(page, saved)
    expect((await totals(page))['무과금'][0] === want, JSON.stringify(await totals(page)))
  })
}

const broken = (change) => {
  const copy = JSON.parse(JSON.stringify(REPORT))
  change(copy)
  return copy
}
for (const [name, reply, message] of [
  ['a wrong number', broken((r) => (r.versions[1].items[0].jade = 'many')), '서버 응답을 읽지 못했어요'],
  ['a negative number', broken((r) => (r.versions[1].items[0].jade = -5)), '서버 응답을 읽지 못했어요'],
  ['a wrong date', broken((r) => (r.versions[1].endsAt = 'soon')), '서버 응답을 읽지 못했어요'],
  ['a wrong kind', broken((r) => (r.versions[1].items[0].kind = 'hourly')), '서버 응답을 읽지 못했어요'],
  ['no reset', broken((r) => delete r.reset), '서버 응답을 읽지 못했어요'],
  ['a zero pull cost', broken((r) => (r.pullCost = 0)), '서버 응답을 읽지 못했어요'],
  ['no versions list', broken((r) => delete r.versions), '서버 응답을 읽지 못했어요'],
  ['a null item', broken((r) => (r.versions[1].items[0] = null)), '서버 응답을 읽지 못했어요'],
  ['not JSON', '<html>', '서버 응답을 읽지 못했어요'],
  ['no versions yet', broken((r) => (r.versions = [])), '아직 버전 공지를 받아 오지 못했어요'],
  ['an older server (404)', (route) => route.fulfill({ status: 404, contentType: 'application/json', body: '{"status":404,"error":"Not Found"}' }), '버전 재화는 준비 중이에요'],
  ['a turned-off server (503)', (route) => route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"지금은 버전 재화를 계산할 수 없어요."}' }), '서버가 응답하지 않아요'],
  ['a dead server', (route) => route.abort(), null],
]) {
  await run(
    `the server answers with ${name}`,
    async (page) => {
      await page.goto(`${BASE}/#starrail/income`, { waitUntil: 'networkidle' })
      const notice = page.locator('.income .card')
      await notice.first().waitFor()
      const text = await notice.first().innerText()
      expect(text.length > 5 && !/undefined|NaN|\[object/.test(text) && /요\.?$/.test(text.trim()), `notice: ${text}`)
      if (message) expect(text.includes(message), `notice: ${text}`)
      expect((await page.locator('h1').innerText()) === '버전 재화', 'the page title stays')
      expect((await page.locator('.income-totals').count()) === 0, 'no totals')
      return text
    },
    { reply },
  )
}

await run('an unknown group, a long label and a stale notice still draw', async (page) => {
  await open(page)
}, {
  reply: broken((r) => {
    r.stale = true
    r.checkedAt = null
    r.versions[1].name = ''
    r.versions[1].items.push(item('odd-1', 'mystery', '아주긴이름'.repeat(40), 'once', 999_999, { basis: 'unknown', note: 'x'.repeat(300) }))
  }),
})

await run('keyboard and accessibility', async (page) => {
  await open(page)
  const found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
  // 체크는 글자판으로도 풀 수 있다
  await row(page, '먼저 끝난 이벤트').getByRole('checkbox').focus()
  await page.keyboard.press('Space')
  expect((await totals(page))['무과금'][0] === '42회', 'space unticks')
  await page.emulateMedia({ colorScheme: 'light' })
  const light = await axe(page)
  expect(light.length === 0, `axe (light): ${light.join(', ')}`)
})

for (const width of [320, 360, 390, 768]) {
  await run(
    `fits a ${width}px screen`,
    async (page) => {
      await open(page, { fromNow: true, always: { 'extra-embers': true } })
      expect((await overflow(page)) <= 0, `the page is ${await overflow(page)}px wider than the screen`)
      const out = await page.evaluate(() =>
        [...document.querySelectorAll('.income button, .income input, .income td, .income th, .income-amount')].filter((el) => {
          const r = el.getBoundingClientRect()
          return r.width > 0 && (r.right > window.innerWidth + 0.5 || r.left < -0.5)
        }).length,
      )
      expect(out === 0, `${out} things are cut off`)
      const found = await axe(page)
      expect(found.length === 0, `axe: ${found.join(', ')}`)
      if (width === 390) await page.screenshot({ path: shot('phone'), fullPage: true })
    },
    { viewport: { width, height: 800 }, reply: broken((r) => r.versions[1].items.push(item('event-long', 'event', '이름이 아주 긴 이벤트: 줄이 바뀌어도 숫자가 잘리지 않아야 해요', 'once', 123_456, { tickets: 20, basis: 'estimate', endsAt: '2026-12-22T20:00:00Z' }))) },
  )
}

// 흉내 내지 않은 진짜 서버: 공지를 받았으면 합계가 나오고, 아직이면 안내가 나온다
await run(
  'the real server',
  async (page) => {
    const response = await page.request.get(`${BASE}/api/games/starrail/income`)
    expect(response.status() === 200, `status ${response.status()}`)
    const report = await response.json()
    await page.goto(`${BASE}/#starrail/income`, { waitUntil: 'networkidle' })
    if (report.versions.length === 0) {
      await page.getByText('아직 버전 공지를 받아 오지 못했어요').waitFor()
      return 'no notices yet'
    }
    await page.locator('.income-totals').waitFor()
    const got = await totals(page)
    const pulls = Object.values(got).map(([count]) => Number(count.replace(/[^0-9]/g, '')))
    expect(pulls[0] > 20 && pulls[0] <= pulls[1] && pulls[1] <= pulls[2] && pulls[2] < 400, JSON.stringify(got))
    const text = await page.locator('.income').innerText()
    expect(!/undefined|NaN|Invalid/.test(text), 'odd text on the screen')
    const found = await axe(page)
    expect(found.length === 0, `axe: ${found.join(', ')}`)
    return `${report.versions.map((v) => v.version).join(' ')} · ${JSON.stringify(got['무과금'])}`
  },
  { now: null, reply: null },
)

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\n${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
