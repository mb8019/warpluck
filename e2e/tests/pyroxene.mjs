// 블루 아카이브 청휘석 계획: 가진 청휘석과 항목별로 모으는 양(일일·주간 임무, 전술 대회, 총력전, 대결전, 이벤트)으로
// 다가오는 픽업 모집마다 천장까지 갈 수 있는지.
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
  runType: 'first',
  startAt,
  endAt,
  confirmed,
  spoiler: false,
  tags,
  recruitments,
})
/** 총력전(total_assault)·대결전(elimination)·제약해제결전(unlimit) */
const raid = (id, raidType, startAt, endAt) => ({ id, name: id, type: 'raid', raidType, runType: 'first', startAt, endAt, confirmed: false, spoiler: false, tags: [], recruitments: [] })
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
    // 보상은 끝난 다음 날에 받는다: 대결전 12/9 04시, 총력전 12/23 04시, 대결전 1/6 04시 (한국 시간).
    // 첫 대결전은 지금 진행 중이라 누적 점수 보상은 받은 것으로 보고, 끝나야 받는 티켓만 센다
    raid('el1', 'elimination', '2026-12-01T02:00:00Z', '2026-12-07T19:00:00Z'),
    raid('ta1', 'total_assault', '2026-12-15T02:00:00Z', '2026-12-21T19:00:00Z'),
    raid('el2', 'elimination', '2026-12-29T02:00:00Z', '2027-01-04T19:00:00Z'),
    // 세지 않는 것: 제약해제결전, 상설화된 이벤트, 메인 스토리
    raid('un1', 'unlimit', '2026-12-09T02:00:00Z', '2027-01-04T19:00:00Z'),
    { ...content('perm', '상설 이벤트', '2026-12-29T02:00:00Z', '2027-01-05T02:00:00Z', false, []), runType: 'permanent' },
    { ...content('story', '메인 스토리', '2026-12-08T02:00:00Z', '2026-12-15T02:00:00Z', false, []), type: 'main_story' },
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

await run('counts what gathers by the end of each recruitment, source by source, against the cost of the ceiling', async (page) => {
  await open(page)
  // 기본: 패키지는 안 산 것, 일일 20·주간 120·전술 대회 20·총력전 골드 1,650·대결전 650과 티켓·이벤트 540
  for (const pack of ['월간 청휘석 패키지', '하프 월간 청휘석 패키지'])
    expect((await page.getByRole('button', { name: new RegExp(`^${pack}`) }).getAttribute('aria-pressed')) === 'false', `${pack} should start off`)
  for (const [label, value] of [['일일 임무', '20'], ['주간 임무', '120'], ['전술 대회', '20'], ['총력전', '1650'], ['대결전', '650'], ['이벤트', '540'], ['그 밖에', '']])
    expect((await page.getByLabel(label, { exact: true }).inputValue()) === value, `${label} starts at ${await page.getByLabel(label, { exact: true }).inputValue()}`)
  expect((await page.getByRole('button', { name: /^골드/ }).getAttribute('aria-pressed')) === 'true', 'gold should be the starting tier')
  expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'true', 'the ticket should start on')
  let top = await summary(page)
  // 한 달 어림: (20+20)×30 + 120×30/7 + 총력전 1,650(일정에 하나뿐이라 30일에 한 번) + 대결전 650×30/28 + 이벤트 540×30/14 = 5,217.9
  expect(top['한 달에 모으는 양'].startsWith('약 5,220개') && top['한 달에 모으는 양'].includes('모집 약 43회 + 티켓 10회'), `income ${top['한 달에 모으는 양']}`)
  expect(top['하루에'] === '약 174개', `per day ${top['하루에']}`)
  // 하루에는 청휘석만, 천장까지의 날수는 티켓 10회(1,200개어치)까지 쳐서: 19,200 ÷ (6,420 ÷ 30)
  expect(top['천장 한 번 (200스택)'].startsWith('19,200개') && top['천장 한 번 (200스택)'].includes('약 90일 (티켓 포함)'), `ceiling ${top['천장 한 번 (200스택)']}`)
  expect(top['지금 스택'].includes('한정 픽업 50') && top['지금 스택'].includes('일반 150'), `stacks ${top['지금 스택']}`)
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  let seen = await rows(page)
  // 진행 중(6일 남음): 14,000 + 40×6. 대결전은 12/8에 끝나지만 보상은 그 뒤라 아직 없다. 일반 150스택 → 50회, 마일리지 10에서 시작해 티켓 없음
  expect(seen['세나(사복)'].text.includes('모이는 청휘석 14,240개 / 천장까지 6,000개') && seen['세나(사복)'].text.includes('8,240개 남아요'), seen['세나(사복)'].text)
  expect(seen['세나(사복)'].text.includes('일반 모집 스택 150스택에서 모집 50회') && !seen['세나(사복)'].text.includes('티켓') && !seen['세나(사복)'].text.includes('그때까지'), seen['세나(사복)'].text)
  // 다음 기간(20일 뒤 끝): 40×20 + 주간 2번 240 + 그날 시작하는 이벤트 540 = 1,580. 진행 중인 대결전의 누적 점수 보상은 더하지 않는다.
  // 한정 50스택 → 150회, 마일리지 티켓 20회와 대결전 티켓 10회를 빼고 120회 × 120
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 15,580개 / 천장까지 14,400개') && seen['세이아(수영복)'].text.includes('1,180개 남아요'), seen['세이아(수영복)'].text)
  expect(seen['세이아(수영복)'].text.includes('한정 픽업 50스택에서 모집 150회, 그중 티켓 30회') && seen['세이아(수영복)'].enough, seen['세이아(수영복)'].text)
  expect(seen['세이아(수영복)'].text.includes('그때까지 대결전 1번 · 이벤트 1개'), seen['세이아(수영복)'].text)
  expect(seen['카스미(수영복)'].text.includes('모이는 청휘석 15,580개 / 천장까지 4,800개') && seen['카스미(수영복)'].text.includes('그중 티켓 10회'), seen['카스미(수영복)'].text)
  // 페스도 한정 스택: 34일 뒤 끝 → 40×34 + 주간 4번 480 + 총력전 1,650 + 이벤트 2개 1,080 = 4,570 (두 번째 대결전은 1/6에 받는다)
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 18,570개 / 천장까지 14,400개'), seen['호시노(임전)'].text)
  expect(seen['호시노(임전)'].text.includes('그때까지 총력전 1번 · 대결전 1번 · 이벤트 2개'), seen['호시노(임전)'].text)
  // 1/19에 끝나는 모집: 48일 → 1,920 + 주간 6번 720 + 총력전 1,650 + 두 번째 대결전 650 + 이벤트 3개 1,620. 대결전 티켓 2장
  expect(seen['에리나'].text.includes('모이는 청휘석 20,560개 / 천장까지 3,600개') && seen['에리나'].text.includes('그중 티켓 20회'), seen['에리나'].text)
  // 일정이 끝난 뒤는 평균 간격으로 잇는다: 총력전은 30일 뒤(1/22), 대결전은 28일 뒤(2/3). 2/9에 끝나는 모집에는 총력전 2번·대결전 3번.
  // 12월에 받은 대결전 티켓은 50일이 지나 못 쓰고, 1월과 2월 것 2장만 쓴다
  expect(seen['칸나'].text.includes('모이는 청휘석 25,140개 / 천장까지 3,600개') && seen['칸나'].text.includes('그중 티켓 20회'), seen['칸나'].text)
  expect(seen['칸나'].text.includes('그때까지 총력전 2번 · 대결전 3번 · 이벤트 5개'), seen['칸나'].text)

  // 세이아를 뽑기로 하면 그만큼(청휘석 14,400개와 대결전 티켓)이 뒤에서 빠지고, 한정 스택은 0에서 다시 시작한다
  await choose(page, '세이아(수영복)')
  seen = await rows(page)
  expect(seen['세이아(수영복)'].chosen && seen['세이아(수영복)'].text.includes('1,180개 남아요'), seen['세이아(수영복)'].text)
  expect(seen['세나(사복)'].text.includes('14,240개'), 'an earlier recruitment should not change')
  // 같은 기간의 다음 한정: 0스택 → 200회. 마일리지는 150에서 이어지고 150에서 받아 둔 티켓 10장을 먼저 쓴다.
  // 그 뒤 170·270·330에서 10장씩 (350은 마지막 모집에 받아서 못 쓴다) → 티켓 40회, 160회 × 120
  expect(seen['하스미(수영복)'].text.includes('모이는 청휘석 1,180개 / 천장까지 19,200개'), seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].text.includes('모집 200회, 그중 티켓 40회'), seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].text.includes('천장까지 18,020개(모집 151회) 모자라요') && !seen['하스미(수영복)'].enough, seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].fill === 6, `meter ${seen['하스미(수영복)'].fill}%`)
  expect(seen['카스미(수영복)'].text.includes('모이는 청휘석 1,180개 / 천장까지 3,600개') && seen['카스미(수영복)'].text.includes('2,420개(모집 21회) 모자라요'), seen['카스미(수영복)'].text)
  // 대결전 티켓은 세이아에 썼으니 페스에는 없다
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 4,170개 / 천장까지 19,200개') && seen['호시노(임전)'].text.includes('한정 픽업 0스택에서 모집 200회'), seen['호시노(임전)'].text)
  expect(seen['안나'].text.includes('모이는 청휘석 4,170개 / 천장까지 6,000개') && seen['안나'].text.includes('1,830개(모집 16회) 모자라요'), seen['안나'].text)
  await page.getByText('1개 뽑기로 함').waitFor()

  // 가진 티켓은 청휘석보다 먼저 쓴다
  await page.getByLabel('모집 티켓 (횟수)').fill('30')
  seen = await rows(page)
  expect(seen['세나(사복)'].text.includes('천장까지 2,400개') && seen['세나(사복)'].text.includes('그중 티켓 30회'), seen['세나(사복)'].text)
  expect(seen['세이아(수영복)'].text.includes('천장까지 10,800개') && seen['세이아(수영복)'].text.includes('그중 티켓 60회'), seen['세이아(수영복)'].text)
  // 고른 모집(세이아)에서 티켓을 다 썼으니 그 뒤에는 남지 않는다
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 7,770개 / 천장까지 19,200개'), seen['호시노(임전)'].text)
  return seen['하스미(수영복)'].text
})

await run('what is earned can be set source by source: tier buttons, the ticket, typed numbers, and back to the defaults', async (page) => {
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('12000')
  const field = (label) => page.getByLabel(label, { exact: true })
  const tier = (name) => page.getByRole('button', { name: new RegExp(`^${name}`) })
  const ticket = page.getByRole('button', { name: '10회 모집 티켓도 받아요' })
  // 총력전 등급을 누르면 칸이 채워진다: 플래티넘 1,200 + 누적 점수 650
  for (const [name, total] of [['플래티넘', '1,850'], ['골드', '1,650'], ['실버', '1,450'], ['브론즈', '1,250']])
    expect((await tier(name).innerText()).includes(total), `${name}: ${await tier(name).innerText()}`)
  await tier('플래티넘').click()
  expect((await field('총력전').inputValue()) === '1850', `the field after pressing a tier: ${await field('총력전').inputValue()}`)
  expect((await tier('플래티넘').getAttribute('aria-pressed')) === 'true' && (await tier('골드').getAttribute('aria-pressed')) === 'false', 'the pressed tier')
  let top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 5,420개'), `platinum: ${top['한 달에 모으는 양']}`)
  // 직접 적으면 어느 등급도 눌려 있지 않다
  await field('총력전').fill('2000')
  for (const name of ['플래티넘', '골드', '실버', '브론즈']) expect((await tier(name).getAttribute('aria-pressed')) === 'false', `${name} stayed pressed`)
  await field('전술 대회').fill('45')
  await field('그 밖에').fill('450')
  top = await summary(page)
  // 5,217.9 + 350(총력전) + 25×30(전술 대회) + 450
  expect(top['한 달에 모으는 양'].startsWith('약 6,770개'), `edited: ${top['한 달에 모으는 양']}`)
  let seen = await rows(page)
  // 20일: (20+45)×20 + 450×20/30 + 주간 240 + 이벤트 540 = 2,380 (총력전 보상은 이 모집이 끝난 뒤)
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 14,380개'), seen['세이아(수영복)'].text)
  // 34일: 80×34 + 주간 480 + 총력전 2,000 + 이벤트 1,080 = 6,280
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 18,280개'), seen['호시노(임전)'].text)
  // 대결전 티켓을 끄면 티켓이 빠진다
  await ticket.click()
  expect((await ticket.getAttribute('aria-pressed')) === 'false', 'the ticket button did not turn off')
  seen = await rows(page)
  expect(seen['세이아(수영복)'].text.includes('천장까지 15,600개') && seen['세이아(수영복)'].text.includes('그중 티켓 20회'), seen['세이아(수영복)'].text)
  expect(!(await summary(page))['한 달에 모으는 양'].includes('티켓'), 'the monthly figure still counts the ticket')
  // 이벤트·일일·주간·대결전도 고칠 수 있다
  await field('이벤트').fill('0')
  await field('일일 임무').fill('0')
  await field('주간 임무').fill('0')
  await field('대결전').fill('0')
  seen = await rows(page)
  // 20일: 45×20 + 450×20/30 = 1,200
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 13,200개'), seen['세이아(수영복)'].text)
  // 기본값으로 돌아간다 (가진 청휘석은 그대로)
  await page.getByRole('button', { name: '기본값으로' }).click()
  for (const [label, value] of [['일일 임무', '20'], ['주간 임무', '120'], ['전술 대회', '20'], ['총력전', '1650'], ['대결전', '650'], ['이벤트', '540'], ['그 밖에', '']])
    expect((await field(label).inputValue()) === value, `${label} after reset: ${await field(label).inputValue()}`)
  expect((await ticket.getAttribute('aria-pressed')) === 'true' && (await tier('골드').getAttribute('aria-pressed')) === 'true', 'buttons after reset')
  expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '12000', 'the reset cleared the pyroxene I have')
  top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 5,220개'), `after reset: ${top['한 달에 모으는 양']}`)
  seen = await rows(page)
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 13,580개 / 천장까지 14,400개') && seen['세이아(수영복)'].text.includes('820개(모집 7회) 모자라요'), seen['세이아(수영복)'].text)
  return top['한 달에 모으는 양']
})

await run('monthly packages are off by default and add to what is earned when pressed', async (page) => {
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('12000')
  const monthly = page.getByRole('button', { name: /^월간 청휘석 패키지/ })
  const half = page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ })
  expect((await monthly.innerText()).includes('+1,592') && (await half.innerText()).includes('+776'), 'package amounts')
  await monthly.click()
  let top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 6,810개') && (await monthly.getAttribute('aria-pressed')) === 'true', `with the monthly pack: ${top['한 달에 모으는 양']}`)
  // 20일: (40 + 1,592/30)×20 = 1,861 + 주간 240 + 이벤트 540
  expect((await rows(page))['세이아(수영복)'].text.includes('모이는 청휘석 14,641개'), (await rows(page))['세이아(수영복)'].text)
  await half.click()
  top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 7,590개'), `with both packs: ${top['한 달에 모으는 양']}`)
  await monthly.click()
  top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 5,990개') && (await monthly.getAttribute('aria-pressed')) === 'false', `half only: ${top['한 달에 모으는 양']}`)
  return top['한 달에 모으는 양']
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
  await page.getByRole('button', { name: /^실버/ }).click()
  await page.getByLabel('전술 대회', { exact: true }).fill('35')
  await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).click()
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  await choose(page, '츠무기')
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.pyro-row').first().waitFor()
  expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '24000', 'pyroxene was not kept')
  expect((await page.getByLabel('모집 티켓 (횟수)').inputValue()) === '10', 'tickets were not kept')
  expect((await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).getAttribute('aria-pressed')) === 'true', 'the pack was not kept')
  expect((await page.getByLabel('총력전', { exact: true }).inputValue()) === '1450' && (await page.getByRole('button', { name: /^실버/ }).getAttribute('aria-pressed')) === 'true', 'the tier was not kept')
  expect((await page.getByLabel('전술 대회', { exact: true }).inputValue()) === '35', 'the tactical challenge number was not kept')
  expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'false', 'the ticket choice was not kept')
  // 고른 모집이 뒤쪽 기간에 있으면 거기까지는 펼쳐 둔다
  const seen = await rows(page)
  expect(seen['츠무기']?.chosen === true, `the chosen recruitment is not shown: ${Object.keys(seen)}`)
  expect(sent.length === 0, `sent to the server: ${sent}`)
  const stored = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')))
  expect(stored.pyroxene === 24000 && stored.packs.half === true && stored.packs.monthly === false && stored.chosen.length === 1, JSON.stringify(stored))
  expect(stored.income.raid === 1450 && stored.income.arena === 35 && stored.income.elimTicket === false && stored.income.daily === 20, JSON.stringify(stored.income))
  // 이상한 저장값으로도 열린다: 넘치는 값은 범위 안으로, 못 읽는 값은 기본값으로
  await page.evaluate(() =>
    localStorage.setItem(
      'warpluck.bluearchive.plan.v1',
      '{"pyroxene":"많이","tickets":-5,"income":{"daily":1e99,"weekly":"x","raid":-3,"elim":null,"elimTicket":"no","event":[540]},"packs":7,"chosen":[1,null,{}]}',
    ),
  )
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.pyro-row').first().waitFor()
  const field = (label) => page.getByLabel(label, { exact: true })
  expect((await field('일일 임무').inputValue()) === '99999' && (await field('주간 임무').inputValue()) === '120', 'broken daily or weekly')
  expect((await field('총력전').inputValue()) === '' && (await field('대결전').inputValue()) === '650' && (await field('이벤트').inputValue()) === '540', 'broken raid numbers')
  expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'true', 'a broken ticket value should fall back to on')
  expect(!/NaN|undefined|Infinity/.test(await page.locator('main').innerText()), 'broken text')
  // 예전 저장값(한 달 수입 한 칸)과 수입 칸이 아예 다른 모양인 값: 항목은 기본값으로 시작하고 나머지는 그대로
  for (const income of ['', ',"income":7', ',"income":null', ',"income":[1,2]']) {
    await page.evaluate((extra) => localStorage.setItem('warpluck.bluearchive.plan.v1', `{"pyroxene":5000,"tickets":20,"monthly":13000${extra},"packs":{"half":true},"chosen":[]}`), income)
    await page.reload({ waitUntil: 'networkidle' })
    await page.locator('.pyro-row').first().waitFor()
    const top = await summary(page)
    expect(top['한 달에 모으는 양'].startsWith('약 5,990개'), `old settings (${income}): ${top['한 달에 모으는 양']}`)
    expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '5000' && (await page.getByLabel('모집 티켓 (횟수)').inputValue()) === '20', 'old settings lost what I have')
  }
  return JSON.stringify(stored)
})

await run('a chosen recruitment stays chosen when its predicted date moves, and old names still work', async (page, context) => {
  // 예전 방식으로 기억된 것(학생 번호@시작하는 때)과 이름으로 기억된 것
  await page.addInitScript(() => {
    if (!localStorage.getItem('warpluck.bluearchive.plan.v1'))
      localStorage.setItem(
        'warpluck.bluearchive.plan.v1',
        JSON.stringify({ pyroxene: 12000, tickets: 0, packs: {}, chosen: ['10123@2026-12-08T02:00:00Z', '안나@2026-12-22T02:00:00Z', '사라진학생@2026-12-22T02:00:00Z'] }),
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
    // 일정이 없으면 총력전·대결전은 30일에 한 번, 이벤트는 14일에 한 번으로 어림한다: 1,200 + 514.3 + 1,650 + 650 + 1,157.1
    let top = await summary(page)
    expect(top['한 달에 모으는 양'].startsWith('약 5,170개') && top['천장 한 번 (200스택)'].includes('약 91일'), JSON.stringify(top))
    await page.getByLabel('일일 임무', { exact: true }).fill('100')
    top = await summary(page)
    expect(top['한 달에 모으는 양'].startsWith('약 7,570개') && top['천장 한 번 (200스택)'].includes('약 66일'), JSON.stringify(top))
    expect((await page.locator('.pyro-row').count()) === 0, 'rows without a schedule')
    return await page.locator('.pyro-targets [role="alert"]').innerText()
  },
  {},
  (route) => route.fulfill({ status: 502, contentType: 'text/html', body: '<html>bad gateway</html>' }),
)

await run(
  'a schedule without raids or events still counts them, at the usual pace',
  async (page) => {
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    const seen = await rows(page)
    // 2/9까지 69일: 40×69 + 주간 9번 1,080 + 총력전 30일마다 2번 3,300 + 대결전 2번 1,300 + 이벤트 14일마다 4개 2,160 = 10,600.
    // 대결전 티켓 2장 → 50회 가운데 20회
    expect(seen['먼학생'].text.includes('모이는 청휘석 10,600개 / 천장까지 3,600개') && seen['먼학생'].text.includes('그중 티켓 20회'), seen['먼학생'].text)
    expect(seen['먼학생'].text.includes('그때까지 총력전 2번 · 대결전 2번 · 이벤트 4개'), seen['먼학생'].text)
    return seen['먼학생'].text
  },
  {},
  (route) =>
    route.fulfill({
      json: {
        checkedAt: NOW,
        stale: false,
        contents: [{ ...content('far', '모집만 있는 일정', '2027-01-26T02:00:00Z', '2027-02-09T02:00:00Z', false, [recruit('usual', '먼학생', '2027-01-26T02:00:00Z', '2027-02-09T02:00:00Z')]), type: 'pickup' }],
      },
    }),
)

/** 경계: 꼭 그때 받는 보상, 진행 중인 시즌, 두 번 온 일정, 티켓 기한, 끝나는 날을 모르는 모집 */
const EDGES = {
  checkedAt: NOW,
  stale: false,
  contents: [
    { ...content('z', '모집 1', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z', false, [recruit('usual', '경계학생', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z')]), type: 'pickup' },
    // 대결전 티켓(12/3 04시에 받는다)의 기한이 끝나는 바로 그때 시작하는 모집과, 하루 뒤에 시작하는 모집. 둘 다 끝나는 때를 모른다
    { ...content('w', '모집 2', '2027-01-21T19:00:00Z', null, false, [recruit('usual', '기한안', '2027-01-21T19:00:00Z', null)]), type: 'pickup' },
    { ...content('v', '모집 3', '2027-01-22T19:00:00Z', null, false, [recruit('usual', '기한밖', '2027-01-22T19:00:00Z', null)]), type: 'pickup' },
    // 총력전 보상을 모집 1이 끝나는 바로 그때 받는다 (센다)
    raid('ta', 'total_assault', '2026-12-14T02:00:00Z', '2026-12-21T02:00:00Z'),
    // 진행 중인 대결전이 두 번 왔다: 한 번만 세고, 누적 점수 보상은 받은 것으로 본다 (티켓만)
    raid('el', 'elimination', '2026-11-25T02:00:00Z', '2026-12-01T19:00:00Z'),
    raid('el', 'elimination', '2026-11-25T02:00:00Z', '2026-12-01T19:00:00Z'),
    // 지금 막 시작한 이벤트(받은 것으로 본다), 두 번 온 이벤트(한 번만), 모집 1이 끝나는 바로 그때 시작하는 이벤트(모집 1에는 안 센다)
    content('e0', '시작한 이벤트', NOW, '2026-12-10T02:00:00Z', true, []),
    content('e2', '두 번 온 이벤트', '2026-12-10T02:00:00Z', '2026-12-22T02:00:00Z', false, []),
    content('e2', '두 번 온 이벤트', '2026-12-10T02:00:00Z', '2026-12-22T02:00:00Z', false, []),
    content('e1', '끝날 때 시작하는 이벤트', '2026-12-22T02:00:00Z', '2027-01-05T02:00:00Z', false, []),
  ],
}

await run(
  'edges: a reward paid exactly at the end, a season in progress, entries listed twice, ticket expiry, no end date',
  async (page) => {
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    const seen = await rows(page)
    // 모집 1 (12/22 끝, 20일): 40×20 + 주간 240 + 총력전 1,650(끝나는 바로 그때) + 이벤트 1개 540 = 3,230. 대결전은 티켓만
    expect(seen['경계학생'].text.includes('모이는 청휘석 3,230개 / 천장까지 4,800개') && seen['경계학생'].text.includes('그중 티켓 10회'), seen['경계학생'].text)
    expect(seen['경계학생'].text.includes('그때까지 총력전 1번 · 대결전 1번 · 이벤트 1개'), seen['경계학생'].text)
    // 모집 2 (1/22 04시, 51일): 2,040 + 주간 7번 840 + 총력전 2번(하나뿐이라 30일 뒤 1/21로 잇는다) 3,300
    //  + 30일 뒤로 이은 대결전 650 + 이벤트 4개(12/10, 12/22, 그 뒤 평균 간격 10.5일로 1/1, 1/12) 2,160 = 8,990.
    // 진행 중이던 대결전의 티켓은 기한이 끝나는 바로 그때라 아직 쓸 수 있다 → 티켓 2장
    expect(seen['기한안'].text.includes('모이는 청휘석 8,990개 / 천장까지 3,600개') && seen['기한안'].text.includes('그중 티켓 20회'), seen['기한안'].text)
    expect(seen['기한안'].text.includes('그때까지 총력전 2번 · 대결전 2번 · 이벤트 4개'), seen['기한안'].text)
    // 모집 3 (하루 뒤, 52일): 2,080 + 840 + 3,300 + 650 + 이벤트 5개(1/22 낮에 하나 더) 2,700 = 9,570. 첫 티켓은 기한이 지났다 → 1장
    expect(seen['기한밖'].text.includes('모이는 청휘석 9,570개 / 천장까지 4,800개') && seen['기한밖'].text.includes('그중 티켓 10회'), seen['기한밖'].text)
    // 끝나는 때를 모르는 모집도 글이 깨지지 않는다
    expect(!/NaN|undefined|Infinity|Invalid/.test(await page.locator('main').innerText()), 'broken text')
    // 두 번 온 대결전으로 간격이 짧아지지 않는다: 한 달 어림의 대결전은 30일에 한 번 (티켓 10회)
    const top = await summary(page)
    expect(top['한 달에 모으는 양'].includes('티켓 10회'), `monthly ${top['한 달에 모으는 양']}`)
    return seen['기한안'].text
  },
  {},
  (route) => route.fulfill({ json: EDGES }),
)

await run(
  'a far-off or broken date in the schedule does not hang the screen',
  async (page) => {
    const started = Date.now()
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    await page.getByLabel('지금 가진 청휘석').fill('1000')
    const seen = await rows(page)
    expect(Date.now() - started < 8000, `took ${Date.now() - started}ms`)
    expect(Object.keys(seen).length === 2 && !/NaN|undefined|Infinity|Invalid/.test(await page.locator('main').innerText()), `rows ${Object.keys(seen)}`)
    return `${Date.now() - started}ms`
  },
  {},
  (route) =>
    route.fulfill({
      json: {
        checkedAt: NOW,
        stale: false,
        contents: [
          { ...content('far', '아주 먼 모집', '9999-01-01T00:00:00Z', '9999-12-31T00:00:00Z', false, [recruit('usual', '먼미래', '9999-01-01T00:00:00Z', '9999-12-31T00:00:00Z')]), type: 'pickup' },
          { ...content('near', '가까운 모집', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z', false, [recruit('usual', '가까운학생', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z')]), type: 'pickup' },
          raid('bad1', 'total_assault', 'not-a-date', 'also-not'),
          raid('bad2', 'elimination', '2026-12-01T02:00:00Z', null),
          content('bad3', '날짜 없는 이벤트', 'x', null, false, []),
        ],
      },
    }),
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
