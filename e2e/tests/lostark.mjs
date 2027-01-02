// 로스트아크 소식·특별방송·오늘 한눈에·일퀘 체크 테스트. 쓰는 법: node tests/lostark.mjs <base>
// 정해 둔 응답을 흉내 내서 보고, 마지막에 실제 서버 응답의 모양을 본다. 기대하는 글은 공식 홈페이지에 적힌 한국 시간을 손으로 옮긴 것이다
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
const shot = (name) => new URL(`../out/lostark-${name}.png`, import.meta.url).pathname
const SITE = 'https://lostark.game.onstove.com'
/** 한국 시간 2027년 1월 2일 오후 1시 */
const NOW = '2027-01-02T04:00:00Z'
const view = (n) => `${SITE}/News/Notice/Views/${n}`
const NEWS = {
  events: [
    { id: '1', title: '사전등록', url: view(1), startsAt: '2026-11-24T13:00:00Z', endsAt: '2026-12-22T21:00:00Z', extra: [{ label: '쿠폰 확인 기간', endsAt: '2027-01-19T21:00:00Z' }] },
    { id: '2', title: '크리스마스&신년 핫타임', url: view(2), startsAt: '2026-12-24T21:00:00Z', endsAt: '2027-01-03T21:00:00Z', extra: [] },
    { id: '3', title: '오늘 밤 이벤트', url: 'https://evil.example/x', startsAt: null, endsAt: '2027-01-02T14:59:00Z', extra: [] },
    { id: '4', title: '아크 부스터', url: view(4), startsAt: '2026-12-22T21:00:00Z', endsAt: null, extra: [] },
  ],
  shop: [{ id: '5', title: '겨울의 추억 패키지', url: view(5), startsAt: null, endsAt: '2027-01-12T21:00:00Z', extra: [] }],
  maintenance: [
    // 정기 점검: 수요일 오전 6시~10시
    { id: '6', title: '1월 6일(수) 정기 점검 안내', url: view(6), postedAt: '2027-01-02T03:00:00Z', startsAt: '2027-01-05T21:00:00Z', endsAt: '2027-01-06T01:00:00Z' },
    { id: '7', title: '임시 점검', url: view(7), postedAt: '2027-01-02T02:00:00Z', startsAt: '2027-01-02T03:30:00Z', endsAt: '2027-01-02T05:00:00Z' },
    { id: '8', title: '밤샘 점검', url: view(8), postedAt: '2026-12-29T02:00:00Z', startsAt: '2026-12-29T14:00:00Z', endsAt: '2026-12-29T21:00:00Z' },
    { id: '9', title: '시간을 못 읽은 점검', url: view(9), postedAt: '2026-12-22T02:00:00Z', startsAt: null, endsAt: null },
  ],
  notices: [{ id: '10', title: '알려진 이슈를 안내해 드립니다.', url: view(10), postedAt: '2026-12-31T09:00:00Z' }],
  checkedAt: '2027-01-02T03:50:00Z',
  stale: false,
}

async function open(hash, { news = NEWS, status = 200, now = NOW, ...options } = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  page.problems = []
  page.on('pageerror', (error) => page.problems.push(error.message))
  await page.clock.install({ time: new Date(now) })
  await page.route('**/api/lostark/news', (route) =>
    route.fulfill({ status, contentType: 'application/json', body: typeof news === 'string' ? news : JSON.stringify(news) }),
  )
  await page.goto(`${BASE}/#${hash}`, { waitUntil: 'networkidle' })
  return page
}
async function run(name, body) {
  try {
    const note = await body()
    results.push(true)
    console.log(`PASS ${name}${note ? ` (${note})` : ''}`)
  } catch (error) {
    results.push(false)
    console.log(`FAIL ${name}: ${error.message.slice(0, 500)}`)
  }
}
const row = async (page, title) => (await page.locator('.limbus-item', { hasText: title }).innerText()).replace(/\s+/g, ' ')

await run('the first screen is the news, with a menu of two', async () => {
  const page = await open('lostark')
  expect(page.url().endsWith('#lostark/news'), page.url())
  expect((await page.title()) === '소식 · 로아 | 워프럭', await page.title())
  const menu = await page.locator('.sidebar nav .nav-item').allInnerTexts()
  expect(menu.join() === '소식,특별방송', `menu ${menu}`)
  // 게임 탭은 다 안 들어가서 밀린다: 맨 끝의 로스트아크가 잘리지 않아야 한다 (글꼴을 나중에 받아도)
  const tab = await page.locator('.game-tab[aria-pressed="true"]').evaluate((el) => [el.getBoundingClientRect().right, el.parentElement.getBoundingClientRect().right, el.getBoundingClientRect().left - el.parentElement.getBoundingClientRect().left])
  expect(tab[0] <= tab[1] + 1 && tab[2] >= 0, `tab cut off ${tab}`)
  await page.locator('.game-select-button').click()
  const box = await page.locator('.game-select-list').evaluate((el) => [el.scrollHeight, el.clientHeight, el.querySelectorAll('[role=option]').length])
  expect(box[0] <= box[1] && box[2] === 12, `game list ${box}`)
  await page.context().close()
})

for (const timezoneId of ['Asia/Seoul', 'America/Los_Angeles', 'Pacific/Kiritimati']) {
  await run(`events and maintenance in Korean time (${timezoneId})`, async () => {
    const page = await open('lostark/news', { timezoneId })
    const pre = await row(page, '사전등록')
    expect(pre.includes('기간은 끝났어요') && /쿠폰 확인 기간: 1월 20일 오전 6:00까지.*18일 남았어요/.test(pre), pre)
    const hot = await row(page, '크리스마스')
    expect(/1월 4일 오전 6:00까지/.test(hot) && hot.includes('2일 남았어요'), hot)
    expect((await row(page, '오늘 밤 이벤트')).includes('오늘 끝나요'), 'today')
    expect((await row(page, '아크 부스터')).includes('끝나는 날은 공지에서 확인해 주세요'), 'open ended')
    const regular = await row(page, '정기 점검 안내')
    expect(regular.includes('1월 6일 (수) 오전 6:00 ~ 오전 10:00') && regular.endsWith('예정'), regular)
    expect((await row(page, '임시 점검')).endsWith('점검 중'), 'now')
    const night = await row(page, '밤샘 점검')
    expect(night.includes('12월 29일 (화) 오후 11:00 ~ 12월 30일 (수) 오전 6:00') && night.endsWith('끝났어요'), night)
    expect((await row(page, '시간을 못 읽은 점검')).includes('시간은 공지에서 확인해 주세요'), 'unknown time')
    expect((await page.getByRole('region', { name: '상점 판매' }).locator('.limbus-item').count()) === 1, 'shop')
    const links = await page.locator('.lostark-news a').evaluateAll((all) => all.map((a) => [a.href, a.rel, a.target]))
    expect(links.every(([href, rel, target]) => href.startsWith(`${SITE}/`) && rel === 'noreferrer' && target === '_blank'), JSON.stringify(links))
    expect(page.problems.length === 0, page.problems.join())
    if (timezoneId === 'Asia/Seoul') await page.screenshot({ path: shot('news'), fullPage: true })
    await page.context().close()
  })
}

await run('no list yet, an old list, errors and broken answers never break the screen', async () => {
  const empty = { events: [], shop: [], maintenance: [], notices: [], checkedAt: null, stale: false }
  const cases = [
    [{ news: empty }, '아직 소식을 받아 오지 못했어요'],
    [{ news: { ...empty, checkedAt: NOW } }, '지금 진행 중인 이벤트가 없어요'],
    [{ news: { ...empty, checkedAt: NOW, stale: true } }, '이벤트 목록을 받지 못했어요'],
    [{ news: { ...NEWS, stale: true } }, '예전에 받아 둔 소식을 보여 주고 있어요'],
    [{ news: { detail: '지금은 로스트아크 소식을 볼 수 없어요.' }, status: 503 }, '로스트아크 소식을 볼 수 없어요'],
    [{ news: '<html>404</html>', status: 404 }, null],
    [{ news: 'null' }, null],
    [{ news: { ...NEWS, events: [null] } }, null],
    [{ news: { ...NEWS, events: [{ id: '1', title: 't', url: 'u' }] } }, null],
    [{ news: { ...NEWS, maintenance: [{ ...NEWS.maintenance[0], startsAt: 'x', endsAt: 7 }] } }, '시간은 공지에서 확인해 주세요'],
  ]
  for (const [options, text] of cases) {
    const page = await open('lostark/news', options)
    const main = await page.locator('main').innerText()
    expect(page.problems.length === 0 && !/Invalid|NaN|undefined/.test(main), `${JSON.stringify(options).slice(0, 80)}: ${page.problems} ${main.slice(0, 200)}`)
    if (text) expect(main.includes(text), `${text}: ${main.slice(0, 300)}`)
    else expect((await page.locator('.lostark-news [role=alert]').count()) === 1, `no notice for ${JSON.stringify(options).slice(0, 80)}`)
    await page.context().close()
  }
  return `${cases.length} answers`
})

await run('accessible and fits from 320px, dark and light', async () => {
  for (const [width, colorScheme] of [[320, 'light'], [360, 'dark'], [1280, 'light'], [1280, 'dark']]) {
    const page = await open('lostark/news', { viewport: { width, height: 800 }, colorScheme })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), `overflow at ${width}`)
    await page.evaluate(axeSource)
    const bad = await page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}: ${v.nodes[0].target}`))
    expect(bad.length === 0, `${width} ${colorScheme}: ${bad.join(' | ')}`)
    if (width === 360) await page.screenshot({ path: shot('phone'), fullPage: true })
    await page.context().close()
  }
})

await run('broadcasts: the source, the next one and the empty text', async () => {
  for (const broadcasts of [[], [{ id: 'yt-1', game: 'lostark', title: '로스트아크 On Air | 2027.01.08 19:00', version: null, startsAt: '2027-01-08T10:00:00Z', endsAt: null, region: null, url: 'https://www.youtube.com/watch?v=aaaaaaaaaa1', watchUrl: 'https://www.youtube.com/watch?v=aaaaaaaaaa1', image: null }]]) {
    const page = await open('lostark')
    await page.route('**/api/broadcasts/lostark', (route) => route.fulfill({ contentType: 'application/json', body: JSON.stringify({ game: 'lostark', broadcasts, checkedAt: NOW, stale: false }) }))
    await page.locator('.sidebar nav .nav-item', { hasText: '특별방송' }).click()
    await page.locator('main a', { hasText: '로스트아크 공식 유튜브' }).waitFor()
    const main = await page.locator('main').innerText()
    expect(broadcasts.length ? main.includes('로스트아크 On Air | 2027.01.08 19:00') && main.includes('오후 7:00') : main.includes('로아온'), main.slice(0, 400))
    await page.context().close()
  }
})

await run('today: event deadlines and maintenance, linked to the news', async () => {
  const context = await browser.newContext({ locale: 'ko-KR', timezoneId: 'Asia/Seoul', viewport: { width: 1280, height: 900 } })
  const page = await context.newPage()
  await page.clock.install({ time: new Date(NOW) })
  let asked = ''
  const one = (id, kind, title, at, detail = null) => ({ id, game: 'lostark', kind, title, detail, at, dateOnly: false, tentative: false, page: 'news', url: view(1) })
  await page.route('**/api/agenda*', (route) => {
    asked = route.request().url()
    return route.fulfill({ contentType: 'application/json', body: JSON.stringify({ generatedAt: NOW, items: [one('a', 'event-end', '핫타임', '2027-01-03T15:00:00Z'), one('b', 'maintenance', '정기 점검', '2027-01-05T21:00:00Z')] }) })
  })
  await page.goto(`${BASE}/#lostark/today`, { waitUntil: 'networkidle' })
  expect(asked.includes('lostark'), asked)
  const text = (await page.locator('main').innerText()).replace(/\s+/g, ' ')
  // 4일 0시에 끝나는 이벤트는 3일 일정이다
  expect(/1월 3일.*이벤트 마감.*핫타임.*1월 6일.*점검 시작.*정기 점검/.test(text), text.slice(0, 600))
  expect((await page.locator('main a[href="#lostark/news"]').count()) >= 2, 'no link to the news')
  await context.close()
})

await run('checklist: 6 am every day, Wednesday 6 am every week', async () => {
  const context = await browser.newContext({ locale: 'ko-KR', timezoneId: 'Asia/Seoul', viewport: { width: 1280, height: 900 } })
  const page = await context.newPage()
  // 1월 6일은 수요일. 오전 5시 59분에 체크하면 1분 뒤에 일일도 주간도 비워진다
  await page.clock.install({ time: new Date('2027-01-05T20:59:00Z') })
  await page.goto(`${BASE}/#lostark/checklist`, { waitUntil: 'networkidle' })
  const boxes = ['모험가 의뢰 5회', '모험 섬', '주간 레이드', '월드 보스', '가디언 프론티어', '황금 나침반']
  for (const name of boxes) await page.getByRole('checkbox', { name, exact: true }).check()
  await page.clock.setFixedTime(new Date('2027-01-05T21:00:01Z'))
  await page.reload({ waitUntil: 'networkidle' })
  for (const name of boxes) expect(!(await page.getByRole('checkbox', { name, exact: true }).isChecked()), `${name} still checked`)
  for (const name of boxes) await page.getByRole('checkbox', { name, exact: true }).check()
  // 다음 날 오전 6시: 일일만
  await page.clock.setFixedTime(new Date('2027-01-06T21:00:01Z'))
  await page.reload({ waitUntil: 'networkidle' })
  const left = []
  for (const name of boxes) if (await page.getByRole('checkbox', { name, exact: true }).isChecked()) left.push(name)
  expect(left.join() === boxes.slice(2).join(), `still checked: ${left}`)
  await context.close()
})

await run('the real server', async () => {
  const response = await fetch(`${BASE}/api/lostark/news`)
  const news = await response.json()
  expect(response.status === 200, `status ${response.status}`)
  for (const list of ['events', 'shop', 'maintenance', 'notices']) {
    expect(Array.isArray(news[list]) && news[list].every((one) => one.title && one.url.startsWith(`${SITE}/`)), list)
    expect(new Set(news[list].map((one) => one.id)).size === news[list].length, `${list} has the same one twice`)
  }
  const broadcasts = await (await fetch(`${BASE}/api/broadcasts/lostark`)).json()
  expect(broadcasts.game === 'lostark' && Array.isArray(broadcasts.broadcasts), JSON.stringify(broadcasts).slice(0, 200))
  for (const method of ['POST', 'PUT', 'DELETE']) expect((await fetch(`${BASE}/api/lostark/news`, { method })).status < 500, method)
  return `${news.events.length} events, ${news.shop.length} shop, ${news.maintenance.length} maintenance, ${news.notices.length} notices, ${broadcasts.broadcasts.length} broadcasts`
})

await browser.close()
const passed = results.filter(Boolean).length
console.log(`SUMMARY ${passed}/${results.length} passed`)
process.exit(passed === results.length ? 0 : 1)
