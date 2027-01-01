// 버전 재화(#starrail/income, #wuwa/income, #genshin/income, #zzz/income, #silverpalace/income) 화면 테스트. 쓰는 법: node tests/income.mjs <base>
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

// ---- 명조: 같은 화면을 다른 게임의 말과 숫자로 쓴다
const WUWA_LEVELS = [
  { label: '끝까지 (4주에 800)', jade: 200 },
  { label: '4분의 3 (4주에 600)', jade: 150 },
  { label: '절반 (4주에 400)', jade: 100 },
  { label: '안 해요', jade: 0 },
]
/** 7.1 (11-10 22:00Z ~ 12-22 22:00Z): 9.1과 같은 기간이라 일일 초기화 42번, 주간 6번 */
const WUWA = {
  game: 'wuwa',
  currency: '별의 소리',
  ticket: '금빛 파도의 무늬',
  pullCost: 160,
  reset: { offsetHours: 8, hour: 4, weekday: 1 },
  checkedAt: '2026-12-14T02:57:00Z',
  stale: false,
  versions: [
    {
      version: '7.1',
      name: '시험 버전',
      startsAt: '2026-11-10T22:00:00Z',
      endsAt: '2026-12-22T22:00:00Z',
      upcoming: false,
      estimatedEnd: true,
      detailed: true,
      asOf: '2026-12-15',
      items: [
        item('routine-daily', 'routine', '일일 활약도 보상', 'daily', 60),
        item('routine-weekly', 'routine', '주간 활약도 보상', 'weekly', 160),
        item('endgame-tower', 'endgame', '역경의 탑', 'weekly', 200, { basis: 'estimate', levels: WUWA_LEVELS }),
        item('endgame-wastes', 'endgame', '죽음의 노래와 바닷속 폐허', 'weekly', 200, { basis: 'estimate', levels: WUWA_LEVELS }),
        item('endgame-matrix', 'endgame', '종말 매트릭스', 'once', 100, { basis: 'estimate' }),
        item('event-a', 'event', '어림한 이벤트', 'once', 400, { basis: 'estimate' }),
        item('gift-login', 'gift', '7일 출석 이벤트', 'once', 0, { tickets: 5, basis: 'estimate' }),
        item('paid-monthly', 'paid', '달빛 관측 카드 (월정액)', 'daily', 100, { paid: 'monthly' }),
        item('paid-pass', 'paid', '선약 방송국 유료 패스', 'once', 680, { tickets: 5, paid: 'pass' }),
      ],
    },
  ],
}
const WUWA_KEY = 'warpluck.income.wuwa.v1'
const openWuwa = async (page) => {
  await page.route('**/api/games/wuwa/income', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(WUWA) }))
  await page.goto(`${BASE}/#wuwa/income`, { waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
}
// 7.1 버전 전체 (고난이도는 처음 값인 둘째 단계 = 한 주 150): 일일 60×42 = 2,520 · 주간 160×6 = 960 · 탑 150×6 = 900 · 폐허 900 · 매트릭스 100 · 이벤트 400
// → 5,780 = 36회(5,780÷160 = 36.1) + 티켓 5 = 41회. 월정액 +4,200 → 9,980 = 62회 + 5 = 67회. 패스 +680·티켓 5 → 10,660 = 66회 + 10 = 76회
const WUWA_FULL = { 무과금: ['41회', '별의 소리 5,780 · 티켓 5장'], 월정액: ['67회', '별의 소리 9,980 · 티켓 5장'], '월정액 + 패스': ['76회', '별의 소리 10,660 · 티켓 10장'] }

await run('wuwa: totals, words and the weekly share of the 4-week modes', async (page) => {
  await openWuwa(page)
  await sameTotals(page, WUWA_FULL, 'whole version')
  expect((await amount(page, '역경의 탑')) === '900\n150 × 6주', await amount(page, '역경의 탑'))
  expect((await amount(page, '주간 활약도 보상')) === '960\n160 × 6주', await amount(page, '주간 활약도 보상'))
  const text = await page.locator('.income').innerText()
  expect(text.includes('뽑기 한 번은 별의 소리 160개예요') && text.includes('금빛 파도의 무늬 한 장을 한 번으로'), 'the currency words')
  expect(text.includes('출석 이벤트가 끝나는 다음 날로 어림했어요') && text.includes('4주마다 새로 열려서'), 'the wuwa hints')
  expect(!/성옥|혼돈의 기억|화폐 전쟁|별의 궤도/.test(text), 'star rail words on the wuwa screen')
  expect((await page.locator('.income-notes a').getAttribute('href')) === 'https://wutheringwaves.fandom.com/wiki/Version', 'the wiki link')
  expect((await page.locator('.intro .lead').innerText()).includes('별의 소리와 뽑기 횟수'), await page.locator('.intro .lead').innerText())
  // 끝까지: 탑·폐허가 한 주 200 → 1,200씩, 합계 6,380 = 39회 + 5 = 44회. 안 해요: 0씩, 합계 3,980 = 24회 + 5 = 29회
  await page.getByRole('button', { name: /^끝까지/ }).click()
  expect((await totals(page))['무과금'].join() === '44회,별의 소리 6,380 · 티켓 5장', JSON.stringify(await totals(page)))
  await page.getByRole('button', { name: /^안 해요/ }).click()
  expect((await totals(page))['무과금'].join() === '29회,별의 소리 3,980 · 티켓 5장', JSON.stringify(await totals(page)))
  const found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
  await page.screenshot({ path: shot('wuwa'), fullPage: true })
})

await run('wuwa: choices are kept apart from star rail', async (page) => {
  // 스타레일에서 일일 훈련을 빼 둔 사람: 명조의 일일 활약도(같은 이름표 routine-daily)는 그대로 센다
  await page.addInitScript(([key]) => localStorage.getItem('income-test-set') || (localStorage.setItem(key, '{"level":1,"always":{"routine-daily":false},"picked":{"7.1":{"event-a":false}},"fromNow":false}'), localStorage.setItem('income-test-set', '1')), [KEY])
  await openWuwa(page)
  await sameTotals(page, WUWA_FULL, 'star rail choices leaked in')
  // 명조에서 이벤트를 빼면: 5,380 = 33회 + 5 = 38회. 명조의 이름표에만 남는다
  await row(page, '어림한 이벤트').getByRole('checkbox').uncheck()
  expect((await totals(page))['무과금'].join() === '38회,별의 소리 5,380 · 티켓 5장', JSON.stringify(await totals(page)))
  const stored = await page.evaluate(([a, b]) => [localStorage.getItem(a), localStorage.getItem(b)], [WUWA_KEY, KEY])
  expect(JSON.parse(stored[0]).picked['7.1']['event-a'] === false, `wuwa choices: ${stored[0]}`)
  expect(JSON.parse(stored[1]).always['routine-daily'] === false && stored[1] === '{"level":1,"always":{"routine-daily":false},"picked":{"7.1":{"event-a":false}},"fromNow":false}', `star rail choices changed: ${stored[1]}`)
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
  expect((await totals(page))['무과금'][0] === '38회', 'the wuwa choice was not remembered')
  // 스타레일 화면은 스타레일의 것대로: 일일 훈련 2,520이 빠져 3,850 = 24회 + 10 = 34회
  await page.goto(`${BASE}/#starrail/income`, { waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
  expect((await totals(page))['무과금'].join() === '34회,성옥 3,850 · 티켓 10장', JSON.stringify(await totals(page)))
})

await run('wuwa: broken saved values and an old server', async (page) => {
  for (const value of ['x', '[]', '{"level":99,"always":7,"picked":{"7.1":"all"},"fromNow":"yes"}', 'null']) {
    await page.goto(`${BASE}/#wuwa`, { waitUntil: 'domcontentloaded' })
    await page.evaluate(([key, v]) => localStorage.setItem(key, v), [WUWA_KEY, value])
    await openWuwa(page)
    await sameTotals(page, WUWA_FULL, `saved ${value}`)
    await page.unroute('**/api/games/wuwa/income')
  }
  // 새 화면 + 예전 서버(명조를 아직 모르는 서버는 404로 답한다)
  await page.route('**/api/games/wuwa/income', (route) => route.fulfill({ status: 404, contentType: 'application/problem+json', body: '{"detail":"버전 재화 계산을 지원하지 않는 게임이에요."}' }))
  await page.goto(`${BASE}/#wuwa/codes`, { waitUntil: 'domcontentloaded' })
  await page.goto(`${BASE}/#wuwa/income`, { waitUntil: 'networkidle' })
  await page.getByText('버전 재화는 준비 중이에요').waitFor()
})

const GENSHIN_LEVELS = (all, most, half) => [
  { label: '끝까지', jade: all },
  { label: '거의 다', jade: most },
  { label: '절반쯤', jade: half },
  { label: '안 해요', jade: 0 },
]
/** 7.1 (11-10 22:00Z ~ 12-22 22:00Z): 일일 초기화 42번, 달 초기화(12월 1일) 1번 */
const GENSHIN = {
  game: 'genshin',
  currency: '원석',
  ticket: '뒤얽힌 인연',
  pullCost: 160,
  reset: { offsetHours: 8, hour: 4, weekday: 1 },
  checkedAt: '2026-12-14T02:57:00Z',
  stale: false,
  versions: [
    {
      version: '7.1',
      name: '시험 버전',
      startsAt: '2026-11-10T22:00:00Z',
      endsAt: '2026-12-22T22:00:00Z',
      upcoming: false,
      estimatedEnd: true,
      detailed: true,
      asOf: '2026-12-15',
      items: [
        item('routine-daily', 'routine', '일일 의뢰', 'daily', 60),
        item('endgame-abyss-1', 'endgame', '나선 비경 (11월 16일)', 'once', 800, { startsAt: '2026-11-15T20:00:00Z', levels: GENSHIN_LEVELS(800, 600, 400) }),
        item('endgame-theater-1', 'endgame', '현실 속 환상극 (12월 1일)', 'once', 1000, { startsAt: '2026-11-30T20:00:00Z', levels: GENSHIN_LEVELS(1000, 800, 440) }),
        item('endgame-stygian', 'endgame', '지맥 제압전', 'once', 450, { basis: 'wiki', startsAt: '2026-11-18T02:00:00Z' }),
        item('event-a', 'event', '조사한 이벤트', 'once', 920, { basis: 'wiki' }),
        item('gift-compensation-1', 'gift', '서버 점검 업데이트 보상', 'once', 300),
        item('paid-monthly', 'paid', '공월 축복 (월정액)', 'daily', 100, { paid: 'monthly' }),
        item('paid-pass', 'paid', '기행 유료 패스 (진주의 노래)', 'once', 680, { tickets: 4, paid: 'pass' }),
        item('extra-stardust', 'extra', '스타더스트 교환 (달마다 뒤얽힌 인연 5개)', 'monthly', 0, { tickets: 5, optional: true }),
      ],
    },
  ],
}
const openGenshin = async (page) => {
  await page.route('**/api/games/genshin/income', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(GENSHIN) }))
  await page.goto(`${BASE}/#genshin/income`, { waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
}

// 7.1 버전 전체 (처음 값인 둘째 단계): 일일 60×42 = 2,520 · 나선 비경 600 · 환상극 800 · 지맥 제압전 450 · 이벤트 920 · 점검 보상 300
// → 5,590 = 34회(5,590÷160 = 34.9). 월정액 +4,200 → 9,790 = 61회. 패스 +680·티켓 4 → 10,470 = 65회 + 4 = 69회
await run('genshin: totals, words and the two monthly modes on one level button', async (page) => {
  await openGenshin(page)
  await sameTotals(page, { 무과금: ['34회', '원석 5,590'], 월정액: ['61회', '원석 9,790'], '월정액 + 패스': ['69회', '원석 10,470 · 티켓 4장'] }, 'whole version')
  expect((await amount(page, '나선 비경')) === '600' && (await amount(page, '현실 속 환상극')) === '800', `${await amount(page, '나선 비경')} / ${await amount(page, '현실 속 환상극')}`)
  const text = await page.locator('.income').innerText()
  expect(text.includes('뽑기 한 번은 원석 160개예요') && text.includes('뒤얽힌 인연 한 장을 한 번으로'), 'the currency words')
  expect(text.includes('점검 예고가 올라와야') && text.includes('달마다 16일에 새로 열리는 나선 비경'), 'the genshin hints')
  expect(!/성옥|별의 소리|혼돈의 기억|역경의 탑|별의 궤도/.test(text), 'other games\' words on the genshin screen')
  expect((await page.locator('.income-notes a').getAttribute('href')) === 'https://genshin-impact.fandom.com/wiki/Version', 'the wiki link')
  expect((await page.locator('.intro .lead').innerText()).includes('원석과 뽑기 횟수'), await page.locator('.intro .lead').innerText())
  // 끝까지: 800 + 1,000 → 5,990 = 37회. 절반쯤: 400 + 440 → 5,030 = 31회. 안 해요: 0 + 0 → 4,190 = 26회
  await page.getByRole('button', { name: /^끝까지/ }).click()
  expect((await totals(page))['무과금'].join() === '37회,원석 5,990', JSON.stringify(await totals(page)))
  await page.getByRole('button', { name: /^절반쯤/ }).click()
  expect((await totals(page))['무과금'].join() === '31회,원석 5,030', JSON.stringify(await totals(page)))
  await page.getByRole('button', { name: /^안 해요/ }).click()
  expect((await totals(page))['무과금'].join() === '26회,원석 4,190', JSON.stringify(await totals(page)))
  // 스타더스트 교환을 더하면: 달 초기화 한 번 → 티켓 5장, 26 + 5 = 31회. 원신의 이름표로만 기억한다
  await row(page, '스타더스트 교환').getByRole('checkbox').check()
  expect((await totals(page))['무과금'].join() === '31회,원석 4,190 · 티켓 5장', JSON.stringify(await totals(page)))
  const stored = await page.evaluate(() => [localStorage.getItem('warpluck.income.genshin.v1'), localStorage.getItem('warpluck.income.v1'), localStorage.getItem('warpluck.income.wuwa.v1')])
  expect(JSON.parse(stored[0]).level === 3 && stored[1] === null && stored[2] === null, `stored: ${stored.join(' | ')}`)
  const found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
  expect((await overflow(page)) <= 0, 'the page scrolls sideways')
  await page.screenshot({ path: shot('genshin'), fullPage: true })
})

await run('genshin: broken saved values and an old server', async (page) => {
  for (const value of ['x', '[]', '{"level":-4,"always":"no","picked":[1],"fromNow":3}', 'null']) {
    await page.goto(`${BASE}/#genshin`, { waitUntil: 'domcontentloaded' })
    await page.evaluate((v) => localStorage.setItem('warpluck.income.genshin.v1', v), value)
    await openGenshin(page)
    expect((await totals(page))['무과금'].join() === '34회,원석 5,590', `saved ${value}: ${JSON.stringify(await totals(page))}`)
    await page.unroute('**/api/games/genshin/income')
  }
  // 새 화면 + 예전 서버(원신을 아직 모르는 서버는 404로 답한다)
  await page.route('**/api/games/genshin/income', (route) => route.fulfill({ status: 404, contentType: 'application/problem+json', body: '{"detail":"버전 재화 계산을 지원하지 않는 게임이에요."}' }))
  await page.goto(`${BASE}/#genshin/codes`, { waitUntil: 'domcontentloaded' })
  await page.goto(`${BASE}/#genshin/income`, { waitUntil: 'networkidle' })
  await page.getByText('버전 재화는 준비 중이에요').waitFor()
})

/** 3.4 (12-01 22:00Z ~ 01-12 22:00Z): 일일 초기화 42번, 주간 6번, 달 초기화(1월 1일) 1번 */
const ZZZ = {
  game: 'zzz',
  currency: '폴리크롬',
  ticket: '기밀 마스터 테이프',
  pullCost: 160,
  reset: { offsetHours: 8, hour: 4, weekday: 1 },
  checkedAt: '2026-12-14T02:57:00Z',
  stale: false,
  versions: [
    {
      version: '3.4',
      name: '시험 버전',
      startsAt: '2026-12-01T22:00:00Z',
      endsAt: '2027-01-12T22:00:00Z',
      upcoming: false,
      estimatedEnd: false,
      detailed: true,
      asOf: '2026-12-15',
      items: [
        item('routine-daily', 'routine', '일일 활약도', 'daily', 60),
        item('routine-weekly', 'routine', '주간 리두', 'weekly', 60),
        item('routine-bounty', 'routine', '현상금 의뢰 (제로 공동)', 'weekly', 160),
        item('endgame-assault-1', 'endgame', '위험한 강습전 (12월 2일)', 'once', 300, { basis: 'wiki', startsAt: '2026-12-01T22:00:00Z', endsAt: '2026-12-17T20:00:00Z', levels: GENSHIN_LEVELS(300, 200, 150) }),
        item('endgame-shiyu-1', 'endgame', '시유 방어전 격변 구간 (12월 11일)', 'once', 780, { basis: 'wiki', startsAt: '2026-12-10T20:00:00Z', endsAt: '2026-12-24T20:00:00Z', levels: GENSHIN_LEVELS(780, 520, 260) }),
        item('endgame-shiyu-2', 'endgame', '시유 방어전 격변 구간 (12월 25일)', 'once', 780, { basis: 'wiki', startsAt: '2026-12-24T20:00:00Z', endsAt: '2027-01-07T20:00:00Z', levels: GENSHIN_LEVELS(780, 520, 260) }),
        item('event-a', 'event', '조사한 이벤트', 'once', 900, { basis: 'wiki' }),
        item('gift-compensation-1', 'gift', '서버 점검 업데이트 보상', 'once', 300),
        item('gift-program', 'gift', '신규 프로그램 (7일 출석)', 'once', 0, { tickets: 10, basis: 'wiki' }),
        item('paid-monthly', 'paid', '로프넷 회원 (월정액)', 'daily', 100, { paid: 'monthly' }),
        item('paid-pass', 'paid', '리두 펀드 성장 플랜 (유료 패스)', 'once', 1480, { basis: 'wiki', paid: 'pass' }),
        item('extra-signal', 'extra', '신호 상점 (달마다 기밀 마스터 테이프 5장)', 'monthly', 0, { tickets: 5, basis: 'wiki', optional: true }),
      ],
    },
  ],
}
const openZzz = async (page) => {
  await page.route('**/api/games/zzz/income', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ZZZ) }))
  await page.goto(`${BASE}/#zzz/income`, { waitUntil: 'networkidle' })
  await page.locator('.income-totals').waitFor()
}

// 3.4 버전 전체 (처음 값인 둘째 단계): 일일 60×42 = 2,520 · 주간 리두 60×6 = 360 · 현상금 160×6 = 960 · 강습전 200 · 격변 구간 520×2 = 1,040
// · 이벤트 900 · 점검 보상 300 → 6,280 = 39회(6,280÷160 = 39.25) + 테이프 10장 = 49회
// 월정액 +100×42 = 4,200 → 10,480 = 65회 + 10 = 75회. 패스 +1,480 → 11,960 = 74회(74.75) + 10 = 84회
await run(
  'zzz: totals, words, two weekly lines, and cycles that end when the next one opens',
  async (page) => {
    await openZzz(page)
    await sameTotals(page, { 무과금: ['49회', '폴리크롬 6,280 · 티켓 10장'], 월정액: ['75회', '폴리크롬 10,480 · 티켓 10장'], '월정액 + 패스': ['84회', '폴리크롬 11,960 · 티켓 10장'] }, 'whole version')
    const text = await page.locator('.income').innerText()
    expect(text.includes('뽑기 한 번은 폴리크롬 160개예요') && text.includes('기밀 마스터 테이프 한 장을 한 번으로'), 'the currency words')
    expect(text.includes('2주마다 새로 열리는 시유 방어전 격변 구간'), 'the zzz hints')
    expect(!/성옥|별의 소리|원석|나선 비경|혼돈의 기억|역경의 탑/.test(text), 'other games\' words on the zzz screen')
    expect((await page.locator('.income-notes a').getAttribute('href')) === 'https://zenless-zone-zero.fandom.com/wiki/Version', 'the wiki link')
    // 단계마다 받는 양이 줄마다 달라서 단추에는 숫자를 적지 않는다
    expect((await page.getByRole('button', { name: /^끝까지/ }).innerText()).trim() === '끝까지', await page.getByRole('button', { name: /^끝까지/ }).innerText())
    // 끝까지: 300 + 780×2 = 1,860 → 6,900 = 43회 + 10 = 53회. 안 해요: 5,040 = 31회(31.5) + 10 = 41회
    await page.getByRole('button', { name: /^끝까지/ }).click()
    expect((await totals(page))['무과금'].join() === '53회,폴리크롬 6,900 · 티켓 10장', JSON.stringify(await totals(page)))
    await page.getByRole('button', { name: /^안 해요/ }).click()
    expect((await totals(page))['무과금'].join() === '41회,폴리크롬 5,040 · 티켓 10장', JSON.stringify(await totals(page)))
    await page.getByRole('button', { name: /^거의 다/ }).click()
    // 오늘(12월 26일 09:00 한국 시간)부터: 일일 60×19 = 1,140 · 주간 리두 60×4 = 240 · 현상금 160×4 = 640 · 끝난 강습전과 첫 격변 구간은 0
    // · 열려 있는 격변 구간 520 · 이벤트 900 · 점검 보상 300 → 3,740 = 23회(23.375) + 10 = 33회
    // 월정액 +100×19 = 1,900 → 5,640 = 35회 + 10 = 45회. 패스 +1,480 → 7,120 = 44회(44.5) + 10 = 54회
    await page.getByRole('button', { name: '오늘부터 남은 것' }).click()
    await sameTotals(page, { 무과금: ['33회', '폴리크롬 3,740 · 티켓 10장'], 월정액: ['45회', '폴리크롬 5,640 · 티켓 10장'], '월정액 + 패스': ['54회', '폴리크롬 7,120 · 티켓 10장'] }, 'from today')
    expect((await amount(page, '위험한 강습전')) === '0' && (await amount(page, '12월 11일')) === '0' && (await amount(page, '12월 25일')) === '520', 'ended cycles are zero')
    // 신호 상점을 더하면: 이 버전 안의 달 초기화(1월 1일) 한 번 → 테이프 5장, 33 + 5 = 38회
    await row(page, '신호 상점').getByRole('checkbox').check()
    expect((await totals(page))['무과금'].join() === '38회,폴리크롬 3,740 · 티켓 15장', JSON.stringify(await totals(page)))
    const stored = await page.evaluate(() => [localStorage.getItem('warpluck.income.zzz.v1'), localStorage.getItem('warpluck.income.v1'), localStorage.getItem('warpluck.income.genshin.v1')])
    expect(JSON.parse(stored[0]).fromNow === true && stored[1] === null && stored[2] === null, `stored: ${stored.join(' | ')}`)
    const found = await axe(page)
    expect(found.length === 0, `axe: ${found.join(', ')}`)
    expect((await overflow(page)) <= 0, 'the page scrolls sideways')
    await page.screenshot({ path: shot('zzz'), fullPage: true })
  },
  { now: '2026-12-26T00:00:00Z' },
)

await run('zzz: an old server', async (page) => {
  await page.route('**/api/games/zzz/income', (route) => route.fulfill({ status: 404, contentType: 'application/problem+json', body: '{"detail":"버전 재화 계산을 지원하지 않는 게임이에요."}' }))
  await page.goto(`${BASE}/#zzz/income`, { waitUntil: 'networkidle' })
  await page.getByText('버전 재화는 준비 중이에요').waitFor()
})

/** 실버 팰리스 1.0 (12-14 03:00Z ~ 01-24 22:00Z): 공지에 숫자가 적힌 것뿐이라 날마다·주마다 줄과 월정액이 없다 */
const SILVER = {
  game: 'silverpalace',
  currency: '리액터 결정',
  ticket: '판별 탄환·추리 탄환',
  pullCost: 160,
  reset: { offsetHours: 8, hour: 4, weekday: 1 },
  checkedAt: null,
  stale: false,
  versions: [
    {
      version: '1.0',
      name: '',
      startsAt: '2026-12-14T03:00:00Z',
      endsAt: '2027-01-24T22:00:00Z',
      upcoming: false,
      estimatedEnd: false,
      detailed: true,
      asOf: '2026-12-15',
      items: [
        item('gift-welcome', 'gift', '환영 선물 (판별 탄환 20 · 추리 탄환 10)', 'once', 0, { tickets: 30, startsAt: '2026-12-15T02:00:00Z' }),
        item('gift-opening', 'gift', '개막 출석 (판별 탄환 10)', 'once', 0, { tickets: 10 }),
        item('gift-code', 'gift', '리딤코드 SILVERPALACE1214', 'once', 1600, { endsAt: '2026-12-21T16:00:00Z' }),
        item('paid-pass', 'paid', '탐정의 지령 「진리의 여정」 (유료 패스)', 'once', 680, { tickets: 5, paid: 'pass' }),
      ],
    },
  ],
}
// 버전 전체: 코드 1,600 = 10회 + 탄환 40 = 50회. 월정액 줄이 없어 월정액도 같다. 패스: 2,280 = 14회(14.25) + 탄환 45 = 59회
// 12월 26일부터: 코드는 12월 22일 01:00(한국 시간)에 끝나서 0 → 탄환 40 = 40회, 패스 680 = 4회(4.25) + 45 = 49회
await run(
  'silverpalace: only what the notices state, with a plain warning that much is missing',
  async (page) => {
    await page.route('**/api/games/silverpalace/income', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(SILVER) }))
    await page.goto(`${BASE}/#silverpalace/income`, { waitUntil: 'networkidle' })
    await page.locator('.income-totals').waitFor()
    await sameTotals(
      page,
      { 무과금: ['50회', '리액터 결정 1,600 · 티켓 40장'], 월정액: ['50회', '리액터 결정 1,600 · 티켓 40장'], '월정액 + 패스': ['59회', '리액터 결정 2,280 · 티켓 45장'] },
      'the whole version',
    )
    const text = await page.locator('.income').innerText()
    expect(text.includes('공식 공지와 공식 유튜브 게시글에 숫자가 적힌 것만 넣었어요') && text.includes('실제로는 이보다 많이 받아요'), 'the warning that much is missing')
    expect(text.includes('월정액은 공지에 숫자가 없어서') && text.includes('숫자는 공식 공지와 공식 유튜브 게시글에 적힌 것만 옮겼어요') && (await page.locator('.income-notes a').count()) === 0, 'the words of this game')
    expect((await page.getByRole('heading', { name: '버전 재화' }).count()) === 1 && (await page.locator('.lead').innerText()).includes('리액터 결정'), 'the intro')
    expect((await page.getByText('고난이도는 얼마나 깨나요?').count()) === 0, 'no endgame section without endgame lines')
    expect(!/undefined|NaN|Invalid/.test(text), 'odd text on the screen')
    await page.getByRole('button', { name: '오늘부터 남은 것' }).click()
    await sameTotals(
      page,
      { 무과금: ['40회', '리액터 결정 0 · 티켓 40장'], 월정액: ['40회', '리액터 결정 0 · 티켓 40장'], '월정액 + 패스': ['49회', '리액터 결정 680 · 티켓 45장'] },
      'from today',
    )
    const stored = await page.evaluate(() => [localStorage.getItem('warpluck.income.silverpalace.v1'), localStorage.getItem('warpluck.income.v1')])
    expect(JSON.parse(stored[0]).fromNow === true && stored[1] === null, `stored: ${stored.join(' | ')}`)
    const found = await axe(page)
    expect(found.length === 0, `axe: ${found.join(', ')}`)
    expect((await overflow(page)) <= 0, 'the page scrolls sideways')
    await page.screenshot({ path: shot('silverpalace'), fullPage: true })
  },
  { now: '2026-12-26T00:00:00Z' },
)

await run('silverpalace: an old server', async (page) => {
  await page.route('**/api/games/silverpalace/income', (route) => route.fulfill({ status: 404, contentType: 'application/problem+json', body: '{"detail":"버전 재화 계산을 지원하지 않는 게임이에요."}' }))
  await page.goto(`${BASE}/#silverpalace/income`, { waitUntil: 'networkidle' })
  await page.getByText('버전 재화는 준비 중이에요').waitFor()
})

// 흉내 내지 않은 진짜 서버: 공지를 받았으면 합계가 나오고, 아직이면 안내가 나온다
for (const game of ['starrail', 'wuwa', 'genshin', 'zzz', 'silverpalace'])
await run(
  `the real server (${game})`,
  async (page) => {
    const response = await page.request.get(`${BASE}/api/games/${game}/income`)
    // 이 게임을 아직 모르는 예전 서버(배포 중간)나 꺼 둔 서버: 화면이 안내를 보여 주면 된다
    if (response.status() === 404 || response.status() === 503) {
      await page.goto(`${BASE}/#${game}/income`, { waitUntil: 'networkidle' })
      await page.locator('.income [role="alert"], .income .error, .income .notice').first().waitFor()
      const text = await page.locator('.income').innerText()
      expect(/준비 중이에요|계산할 수 없어요/.test(text) && !/undefined|NaN/.test(text), text.slice(0, 200))
      return `the server answered ${response.status()}`
    }
    expect(response.status() === 200, `status ${response.status()}`)
    const report = await response.json()
    await page.goto(`${BASE}/#${game}/income`, { waitUntil: 'networkidle' })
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
