// 메이플스토리 소식 화면 테스트. 쓰는 법: node tests/maplenews.mjs <base>
// 화면의 여러 모습은 /api/maplestory/news의 응답을 바꿔 끼워서 본다 (서버에 넥슨 키가 있든 없든 같은 결과가 나오게).
// 마지막 테스트만 실제 서버의 응답을 본다: 키가 없으면 "준비 중", 있으면(테스트 스택의 흉내 서버 포함) 목록이 보여야 한다.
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
const shot = (name) => new URL(`../out/maplenews-${name}.png`, import.meta.url).pathname
/** 한국 시간 2026년 12월 4일(금) 오후 3시 */
const NOW = new Date('2026-12-04T06:00:00Z')

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    // 응답을 일부러 실패시키는 테스트에서 브라우저가 남기는 "Failed to load resource"는 뺀다
    if (m.type() === 'error' && !/TUNNEL|Failed to load resource/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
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

const FULL = {
  available: true,
  sunday: {
    id: 1423,
    title: '스페셜 썬데이 메이플',
    special: true,
    date: '2026-12-06',
    startsAt: '2026-12-05T15:00:00Z',
    endsAt: '2026-12-06T14:59:00Z',
    url: 'https://maplestory.nexon.com/News/Event/1423',
    benefits: ['스타포스 강화 비용 30% 할인', '5, 10, 15성에서 강화 시도 시 성공확률 100%'],
    benefitsRead: true,
    topic: '스타포스 강화',
  },
  events: [
    { id: 1408, title: '직업 추천 AWARDS', url: 'https://maplestory.nexon.com/News/Event/1408', startsAt: '2026-11-12T01:00:00Z', endsAt: '2026-12-04T14:59:00Z' },
    { id: 1416, title: '메이플스토리X 블루 아카이브', url: 'https://maplestory.nexon.com/News/Event/1416', startsAt: '2026-11-19T01:00:00Z', endsAt: '2026-12-05T14:59:00Z' },
    { id: 1410, title: '프리미엄PC방 접속보상 이벤트', url: 'https://maplestory.nexon.com/News/Event/1410', startsAt: '2026-11-20T01:00:00Z', endsAt: '2026-12-17T14:59:00Z' },
    { id: 1334, title: 'VIP 사우나', url: 'https://maplestory.nexon.com/News/Event/1334', startsAt: '2026-06-18T01:00:00Z', endsAt: null },
  ],
  maintenance: [
    { id: 150600, title: '12/10(목) ver1.2.422 클라이언트 패치(4:00~10:00)', url: 'https://maplestory.nexon.com/News/Notice/All/150600', postedAt: '2026-12-03T15:00:00Z', kind: 'maintenance', done: false },
    { id: 150506, title: '[패치완료] 11/24(화) ver1.2.421 마이너버전(4) 패치 (16:05 적용)', url: 'https://maplestory.nexon.com/News/Notice/All/150506', postedAt: '2026-11-23T15:00:00Z', kind: 'patch', done: true },
  ],
  updates: [{ id: 816, title: '클라이언트 1.2.421 업데이트 안내', url: 'https://maplestory.nexon.com/News/Update/816', postedAt: '2026-11-17T15:00:00Z', kind: 'update', done: false }],
  checkedAt: '2026-12-04T05:50:00Z',
  stale: false,
}

/** 응답을 바꿔 끼우고 화면을 연다. answer가 함수면 route를 직접 다룬다 */
const open = async (page, answer, { clock = true } = {}) => {
  if (clock) await page.context().clock.setFixedTime(NOW)
  await page.route('**/api/maplestory/news', (route) =>
    typeof answer === 'function' ? answer(route) : route.fulfill({ status: 200, contentType: 'application/json', body: typeof answer === 'string' ? answer : JSON.stringify(answer) }),
  )
  await page.goto(`${BASE}/#maplestory/news`, { waitUntil: 'networkidle' })
  await page.locator('.maple-news').waitFor()
}
const text = (page) => page.locator('.maple-news').innerText()
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
}
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))

await run('shows Sunday Maple, events, maintenance and updates', async (page) => {
  await open(page, FULL)
  expect((await page.locator('h1').innerText()) === '소식', 'heading')
  expect((await page.title()) === '소식 · 메이플 | 워프럭', await page.title())
  expect((await page.locator('.site-nav [aria-current="page"]').innerText()).includes('소식'), 'menu not active')
  // 썬데이: 12월 6일은 일요일, 금요일(12월 4일)에서 이틀 뒤
  const sunday = await page.locator('.maple-sunday').innerText()
  expect(sunday.includes('12월 6일 (일)') && sunday.includes('스페셜') && sunday.includes('2일 뒤예요'), sunday)
  const lines = await page.locator('.maple-benefits li').allInnerTexts()
  expect(lines.join('|') === '스타포스 강화 비용 30% 할인|5, 10, 15성에서 강화 시도 시 성공확률 100%', lines.join('|'))
  expect(sunday.includes('공지에 글로 적힌 것만 옮겼어요'), 'no note that the list may be incomplete')
  expect((await page.locator('.maple-sunday a').getAttribute('href')) === 'https://maplestory.nexon.com/News/Event/1423', 'sunday link')
  // 이벤트: 서버가 준 순서대로. 끝나는 날까지: 오늘(12월 4일), 내일, 13일 뒤, 끝나는 날 모름
  const events = await page.locator('section[aria-labelledby="maple-events"] .limbus-item').allInnerTexts()
  expect(events.length === 4, `events ${events.length}`)
  expect(events[0].includes('직업 추천 AWARDS') && events[0].includes('12월 4일 오후 11:59까지') && events[0].includes('오늘 끝나요'), events[0])
  expect(events[1].includes('내일 끝나요') && events[2].includes('13일 남았어요'), `${events[1]} / ${events[2]}`)
  expect(events[3].includes('끝나는 날 모름') && !/남았어요|끝나요/.test(events[3]), events[3])
  expect((await page.locator('section[aria-labelledby="maple-events"] .badge').innerText()) === '4개', 'event count')
  // 점검·패치: 종류와 올린 날(한국 날짜), 끝난 것 표시
  const notices = await page.locator('section[aria-labelledby="maple-maintenance"] .limbus-item').allInnerTexts()
  expect(notices.length === 2 && notices[0].includes('점검') && notices[0].includes('12월 4일에 올라옴') && !notices[0].includes('끝났어요'), notices[0])
  expect(notices[1].includes('패치') && notices[1].includes('11월 24일') && notices[1].includes('끝났어요'), notices[1])
  const updates = await page.locator('section[aria-labelledby="maple-updates"] .limbus-item').allInnerTexts()
  expect(updates.length === 1 && updates[0].includes('업데이트') && updates[0].includes('11월 18일'), updates.join(' / '))
  // 넥슨이 요구하는 표기와, 공식 공지를 확인하라는 안내
  const whole = await text(page)
  expect(whole.includes('Data based on NEXON Open API') && whole.includes('공식 홈페이지의 공지'), 'attribution or guide to the official notices is missing')
  expect((await page.locator('.maple-news .badge').first().innerText()) === '10분 전 확인', await page.locator('.maple-news .badge').first().innerText())
  // 바깥 링크는 새 창, 공식 사이트로만
  const links = await page.locator('.maple-news a').evaluateAll((list) => list.map((a) => [a.href, a.target, a.rel]))
  expect(links.length >= 8 && links.every(([href, target, rel]) => href.startsWith('https://maplestory.nexon.com/') && target === '_blank' && rel.includes('noreferrer')), JSON.stringify(links.slice(0, 3)))
  const found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
  await page.screenshot({ path: shot('full'), fullPage: true })
})

await run('without a key on the server it says it is being prepared', async (page) => {
  await open(page, { available: false, sunday: null, events: [], maintenance: [], updates: [], checkedAt: null, stale: false })
  const whole = await text(page)
  expect(whole.includes('메이플스토리 소식은 준비 중이에요') && !whole.includes('썬데이 메이플'), whole)
  expect((await page.locator('.maple-news a').getAttribute('href')) === 'https://maplestory.nexon.com/News/Event', 'link to the official site')
  expect((await page.locator('.crash, [role="alert"]').count()) === 0, 'shown as an error')
  const found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
})

await run('image-only Sunday notice, no Sunday notice, nothing received yet, stale', async (page, context) => {
  // 혜택이 그림뿐인 공지: 옮기지 못했다고 말하고 가이드 이름과 공지 링크를 준다
  await open(page, { ...FULL, sunday: { ...FULL.sunday, special: false, benefits: [], topic: '어빌리티' } })
  let sunday = await page.locator('.maple-sunday').innerText()
  expect(sunday.includes('그림으로만 올라와서') && sunday.includes('어빌리티') && !sunday.includes('스페셜') && (await page.locator('.maple-benefits').count()) === 0, sunday)
  // 본문을 아직 못 읽었을 때는 "그림뿐"이라고 하지 않는다
  let unread = await context.newPage()
  await open(unread, { ...FULL, sunday: { ...FULL.sunday, benefits: [], benefitsRead: false } })
  sunday = await unread.locator('.maple-sunday').innerText()
  expect(sunday.includes('혜택을 아직 읽어 오지 못했어요') && !sunday.includes('그림으로만'), sunday)
  await unread.close()
  // 썬데이 공지가 없을 때 (월~목)
  let second = await context.newPage()
  await open(second, { ...FULL, sunday: null })
  expect((await text(second)).includes('지금은 올라온 썬데이 메이플 공지가 없어요') && (await second.locator('.maple-sunday').count()) === 0, 'no note when there is no Sunday notice')
  expect((await second.locator('section[aria-labelledby="maple-events"] .limbus-item').count()) === 4, 'events are gone with the Sunday notice')
  await second.close()
  // 키는 있는데 아직 한 번도 못 받았을 때
  second = await context.newPage()
  await open(second, { available: true, sunday: null, events: [], maintenance: [], updates: [], checkedAt: null, stale: true })
  expect((await text(second)).includes('아직 소식을 받아 오지 못했어요'), await text(second))
  await second.close()
  // 일부를 못 받아 예전 것을 보여 줄 때, 그리고 빈 목록들
  second = await context.newPage()
  await open(second, { ...FULL, stale: true, events: [], maintenance: [], updates: [] })
  const whole = await text(second)
  expect(whole.includes('일부 실패해서') && whole.includes('진행 중 이벤트가 없어요') && whole.includes('게임 점검·패치 안내가 없어요') && !whole.includes('업데이트 안내'), whole)
  await second.close()
})

await run('a broken or failing answer shows a notice, never a blank screen', async (page, context) => {
  const cases = [
    ['502', (route) => route.fulfill({ status: 502, contentType: 'text/html', body: '<html>bad gateway</html>' })],
    ['503 problem', (route) => route.fulfill({ status: 503, contentType: 'application/problem+json', body: JSON.stringify({ detail: '지금은 메이플스토리 소식을 볼 수 없어요.' }) })],
    ['not json', 'hello'],
    ['null', 'null'],
    ['empty object', '{}'],
    ['lists are not lists', JSON.stringify({ ...FULL, events: 'x' })],
    ['an event without a title', JSON.stringify({ ...FULL, events: [{ id: 1, url: 'https://maplestory.nexon.com/x', endsAt: null }] })],
    ['a notice without a kind', JSON.stringify({ ...FULL, maintenance: [{ id: 1, title: 'x', url: 'https://maplestory.nexon.com/x', postedAt: '2026-12-01T00:00:00Z' }] })],
    ['an event without an id', JSON.stringify({ ...FULL, events: [{ title: 'x', url: 'https://maplestory.nexon.com/x', endsAt: null }] })],
    ['a topic that is not text', JSON.stringify({ ...FULL, sunday: { ...FULL.sunday, topic: { a: 1 } } })],
    ['a notice without a date', JSON.stringify({ ...FULL, maintenance: [{ id: 1, title: 'x', url: 'https://maplestory.nexon.com/x', kind: 'patch' }] })],
    ['benefits is not a list', JSON.stringify({ ...FULL, sunday: { ...FULL.sunday, benefits: 'x' } })],
    ['aborted', (route) => route.abort()],
  ]
  for (const [label, answer] of cases) {
    const fresh = await context.newPage()
    await open(fresh, answer)
    const alert = fresh.locator('.maple-news [role="alert"]')
    await alert.waitFor({ timeout: 5000 }).catch(() => {})
    expect((await alert.count()) === 1 && (await alert.innerText()).trim().length > 5, `${label}: no notice`)
    expect((await fresh.locator('.crash').count()) === 0 && (await fresh.locator('h1').innerText()) === '소식', `${label}: the page fell over`)
    if (label === '503 problem') expect((await alert.innerText()) === '지금은 메이플스토리 소식을 볼 수 없어요.', await alert.innerText())
    await fresh.close()
  }
  // 낯선 값이 섞여도 그 줄만 조심해서 그린다: 모르는 종류, 다른 사이트 링크, 글자 대신 온 태그
  const odd = {
    ...FULL,
    sunday: { ...FULL.sunday, date: null, benefits: ['<img src=x onerror=alert(1)>'], url: 'javascript:alert(1)' },
    events: [{ id: 1, title: '<b>굵게</b>', url: 'https://evil.example/x', startsAt: null, endsAt: 'not a date' }],
    maintenance: [
      { id: 2, title: '모르는 종류', url: 'https://maplestory.nexon.com/x', postedAt: '2026-12-01T00:00:00Z', kind: 'weird', done: false },
      { id: 3, title: '객체의 기본 이름', url: 'https://maplestory.nexon.com/x', postedAt: 'x', kind: '__proto__', done: false },
      { id: 4, title: '또 다른 기본 이름', url: 'https://maplestory.nexon.com/x', postedAt: '2026-12-01T00:00:00Z', kind: 'constructor', done: false },
    ],
  }
  await open(page, odd)
  const whole = await text(page)
  expect(whole.includes('<b>굵게</b>') && whole.includes('<img src=x onerror=alert(1)>') && whole.includes('이번 일요일'), whole.slice(0, 300))
  expect(!/NaN|undefined|Invalid Date|\[object/.test(whole) && whole.includes('끝나는 날 모름') && whole.includes('객체의 기본 이름') && whole.includes('또 다른 기본 이름'), whole)
  expect((await page.locator('.crash').count()) === 0, 'the page fell over on an odd kind')
  const hrefs = await page.locator('.maple-news a').evaluateAll((list) => list.map((a) => a.href))
  expect(hrefs.every((href) => href.startsWith('https://maplestory.nexon.com/')), hrefs.join(' '))
})

for (const [zone, label] of [
  ['America/Los_Angeles', 'Los Angeles'],
  ['Pacific/Kiritimati', 'Kiritimati (UTC+14)'],
  ['UTC', 'UTC'],
]) {
  await run(
    `dates are Korean dates in a ${label} browser`,
    async (page) => {
      await open(page, FULL)
      const sunday = await page.locator('.maple-sunday').innerText()
      expect(sunday.includes('12월 6일 (일)') && sunday.includes('2일 뒤예요'), sunday)
      const events = await page.locator('section[aria-labelledby="maple-events"] .limbus-item').allInnerTexts()
      expect(events[0].includes('12월 4일 오후 11:59까지') && events[0].includes('오늘 끝나요') && events[1].includes('내일 끝나요'), events.slice(0, 2).join(' / '))
      const notices = await page.locator('section[aria-labelledby="maple-maintenance"] .limbus-item').allInnerTexts()
      expect(notices[0].includes('12월 4일') && notices[1].includes('11월 24일'), notices.join(' / '))
    },
    { timezoneId: zone },
  )
}

await run('around Korean midnight the day words follow the Korean date', async (page, context) => {
  // 한국 시간 12월 5일(토) 오후 11시 59분: 썬데이는 내일, 12월 5일에 끝나는 이벤트는 오늘
  await context.clock.setFixedTime(new Date('2026-12-05T14:59:00Z'))
  await open(page, FULL, { clock: false })
  expect((await page.locator('.maple-sunday').innerText()).includes('내일이에요'), await page.locator('.maple-sunday').innerText())
  let events = await page.locator('section[aria-labelledby="maple-events"] .limbus-item').allInnerTexts()
  expect(events[1].includes('오늘 끝나요') && !/끝나요|남았어요/.test(events[0].replace('12월 4일 오후 11:59까지', '')), events.slice(0, 2).join(' / '))
  // 1분 뒤(12월 6일 0시): 썬데이는 오늘
  const later = await context.newPage()
  await context.clock.setFixedTime(new Date('2026-12-05T15:00:00Z'))
  await open(later, FULL, { clock: false })
  expect((await later.locator('.maple-sunday').innerText()).includes('오늘이에요'), await later.locator('.maple-sunday').innerText())
  await later.close()
})

for (const width of [320, 390, 768]) {
  await run(
    `fits a ${width}px screen`,
    async (page) => {
      const long = '아주 긴 이벤트 이름 '.repeat(10).trim()
      await open(page, { ...FULL, events: [{ ...FULL.events[0], title: long }, ...FULL.events], sunday: { ...FULL.sunday, benefits: [long, ...FULL.sunday.benefits] } })
      expect((await overflow(page)) <= 0, `the page is ${await overflow(page)}px wider than the screen`)
      const found = await axe(page)
      expect(found.length === 0, `axe: ${found.join(', ')}`)
      if (width === 390) await page.screenshot({ path: shot('phone'), fullPage: true })
    },
    { viewport: { width, height: 800 } },
  )
}

await run('the real server answers in the documented shape', async (page) => {
  const response = await page.request.get(`${BASE}/api/maplestory/news`)
  expect(response.status() === 200, `status ${response.status()}`)
  const news = await response.json()
  expect(typeof news.available === 'boolean' && Array.isArray(news.events) && Array.isArray(news.maintenance) && Array.isArray(news.updates), JSON.stringify(news).slice(0, 200))
  // 키가 응답에 섞여 나오지 않는다
  expect(!/api[-_]?key|x-nxopen/i.test(JSON.stringify(news)), 'the answer mentions a key')
  for (const method of ['post', 'put', 'delete']) {
    const refused = await page.request[method](`${BASE}/api/maplestory/news`)
    expect(refused.status() === 405 || refused.status() === 403, `${method} answered ${refused.status()}`)
  }
  await page.goto(`${BASE}/#maplestory/news`, { waitUntil: 'networkidle' })
  await page.locator('.maple-news').waitFor()
  const whole = await text(page)
  if (!news.available) expect(whole.includes('준비 중이에요'), whole)
  else expect(whole.includes('썬데이 메이플') || whole.includes('아직 소식을 받아 오지 못했어요'), whole.slice(0, 200))
  return news.available ? `서버에 키가 있어요: 이벤트 ${news.events.length}개` : '서버에 키가 없어요 (준비 중)'
})

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\n${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
