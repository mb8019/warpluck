// 블루 아카이브 청휘석 계획: 가진 청휘석과 항목별로 모으는 양(일일·주간 임무, 출석, 전술 대회, 총력전, 대결전, 참가 임무,
// 이벤트, 점검 보상)으로 다가오는 픽업 모집마다 몇 번 뽑을 수 있고 픽업이 나올 확률이 얼마인지, 천장까지 갈 수 있는지,
// 목표를 정하면 그 전 모집에 얼마나 써도 되는지. 모으는 양은 접혀 있고 결과(모집 목록)가 먼저 보인다.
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
    // 종합전술시험: 열려 있는 날마다 참가 임무 (12/22 ~ 12/28, 7일)
    { ...raid('jfd1', null, '2026-12-22T02:00:00Z', '2026-12-28T19:00:00Z'), type: 'joint_firing_drill' },
    // 세지 않는 것: 제약해제결전, 상설화된 이벤트, 메인 스토리
    raid('un1', 'unlimit', '2026-12-09T02:00:00Z', '2027-01-04T19:00:00Z'),
    { ...content('perm', '상설 이벤트', '2026-12-29T02:00:00Z', '2027-01-05T02:00:00Z', false, []), runType: 'permanent' },
    { ...content('story', '메인 스토리', '2026-12-08T02:00:00Z', '2026-12-15T02:00:00Z', false, []), type: 'main_story' },
  ],
}
/** 운 분석에 적어 둔 스택: 한정 50, 일반 150, 이번 기간 마일리지 10 */
const RECORD = { SPECIAL: { pickups: [], current: 50 }, NORMAL: { pickups: [], current: 150 }, mileage: 10 }

async function run(name, fn, options = {}, futures = (route) => route.fulfill({ json: FUTURES }), record = RECORD) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  await context.clock.install({ time: new Date(NOW) })
  await context.route('**/api/bluearchive/futures', futures)
  await context.addInitScript((record) => {
    if (!localStorage.getItem('warpluck.bluearchive.v1')) localStorage.setItem('warpluck.bluearchive.v1', JSON.stringify(record))
  }, record)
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

/** 모으는 양(접혀 있다)을 펼친다 */
const unfold = async (page) => {
  if ((await page.locator('.pyro-earn').getAttribute('open')) === null) await page.locator('.pyro-earn > summary').click()
}
/** 화면을 연다. 모으는 양의 칸과 요약을 읽고 고칠 수 있게 펼쳐 둔다 (earn: false면 처음 모습 그대로) */
const open = async (page, { earn = true } = {}) => {
  await page.goto(`${BASE}/#bluearchive/plan`, { waitUntil: 'networkidle' })
  await page.locator('.pyro').waitFor()
  if (earn) await unfold(page)
}
/** 새로 고친다 (모으는 양은 다시 접히므로 펼친다) */
const reopen = async (page) => {
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.pyro-row').first().waitFor()
  await unfold(page)
}
/** 모집 줄을 학생 이름으로 읽는다. 숫자가 같은 학생은 한 줄에 묶여 있어서, 같은 줄의 학생은 글이 같다 (row는 몇째 줄인지) */
const rows = (page) =>
  page.evaluate(() =>
    Object.fromEntries(
      [...document.querySelectorAll('.pyro-row')].flatMap((row, index) =>
        [...row.querySelectorAll('.pyro-student')].map((student) => [
          student.querySelector('.student-name').textContent,
          {
            row: index,
            text: row.querySelector('.pyro-meter').innerText.replace(/\s+/g, ' '),
            enough: row.querySelector('.pyro-meter').classList.contains('enough'),
            chosen: student.querySelector('.pyro-choose').getAttribute('aria-pressed') === 'true',
            type: student.querySelector('.recruit-type').textContent,
            fill: Math.round(parseFloat(row.querySelector('.meter-fill').style.width)),
          },
        ]),
      ),
    ),
  )
/** 펼친 "모으는 양"의 요약 칸 */
const summary = (page) =>
  page.evaluate(() => Object.fromEntries([...document.querySelectorAll('.pyro-summary > div')].map((tile) => [tile.querySelector('dt').textContent.trim(), tile.querySelector('dd').innerText.replace(/\s+/g, ' ')])))
const choose = (page, student) => page.getByRole('button', { name: new RegExp(`\\(${student.replace(/[()]/g, '\\$&')}\\)`) }).click()
/** "내 목표"에 적힌 글: 학생 이름 → 판정과 채우는 방법 (얼마나 뽑을지 고르는 칸의 글은 빼고) */
const goals = (page) =>
  page.evaluate(() =>
    Object.fromEntries(
      [...document.querySelectorAll('.pyro-goal')].map((item) => [
        item.querySelector('.pyro-goal-name').firstChild.textContent,
        [item.querySelector('.pyro-goal-name'), item.querySelector('.pyro-goal-verdict'), item.querySelector('.pyro-goal-ways')]
          .map((part) => (part ? part.innerText.replace(/\s+/g, ' ') : ''))
          .join(' ')
          .trim(),
      ]),
    ),
  )
/** 날짜별 청휘석 표("표로 보기")를 읽는다: 모집이 끝나는 날 → [그날 가진 양, 목표에 쓰는 양, 남는 양] */
const balanceTable = async (page) => {
  const table = page.locator('.pyro-balance-table')
  if ((await table.getAttribute('open')) === null) await table.locator('summary').click()
  return page.evaluate(() =>
    Object.fromEntries([...document.querySelectorAll('.pyro-balance-table tbody tr')].map((row) => [row.querySelector('th').textContent, [...row.querySelectorAll('td')].map((cell) => cell.innerText.replace(/\s+/g, ' ').trim())])),
  )
}
/** 그래프에서 지금 가리키는 때의 글 (화면 낭독기가 읽는 글) */
const chartSays = (page) => page.locator('.pyro-chart').getAttribute('aria-valuetext')
/** 그래프에 적힌 목표 이름 */
const chartLabels = (page) => page.locator('.pyro-chart .plan-label').allTextContents()

/** 목표에서 얼마나 뽑을지 고르는 칸 */
const planOf = (page, student) => page.getByLabel(`${student}에서 뽑을 횟수`, { exact: true })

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

await run('the results come first: what is earned is folded into one line, and equal recruitments share a row', async (page) => {
  await open(page, { earn: false })
  await page.locator('.pyro-row').first().waitFor()
  // 모으는 양은 접혀 있고 한 줄에 한 달 어림이 보인다
  expect((await page.locator('.pyro-earn').getAttribute('open')) === null, 'what is earned should start folded')
  const line = (await page.locator('.pyro-earn > summary').innerText()).replace(/\s+/g, ' ')
  expect(line.includes('모으는 양') && line.includes('한 달에 약 7,520개 + 티켓 10회') && line.includes('고치기'), `the folded line: ${line}`)
  expect(!(await page.getByLabel('일일 임무', { exact: true }).isVisible()) && !(await page.getByRole('button', { name: /^월간 청휘석 패키지/ }).isVisible()), 'the income fields show while folded')
  // 가진 것과 지금 스택은 늘 보인다
  expect(await page.getByLabel('지금 가진 청휘석').isVisible(), 'the pyroxene field is hidden')
  const stacks = (await page.locator('.pyro-stacks').innerText()).replace(/\s+/g, ' ')
  expect(stacks.includes('한정 픽업 50') && stacks.includes('일반 150') && stacks.includes('운 분석에서 고치기'), `stacks: ${stacks}`)
  // 첫 모집 줄이 첫 화면 안에 있다 (1280×900)
  const top = await page.locator('.pyro-row').first().evaluate((row) => Math.round(row.getBoundingClientRect().top + window.scrollY))
  expect(top < 800, `the first recruitment starts at ${top}px, below the first screen`)
  // 숫자가 같은 학생은 한 줄에: 같은 기간의 한정 둘(세이아·하스미)은 한 줄, 일반(카스미)은 다른 줄
  let seen = await rows(page)
  expect(seen['세이아(수영복)'].row === seen['하스미(수영복)'].row && seen['세이아(수영복)'].row !== seen['카스미(수영복)'].row, JSON.stringify(Object.fromEntries(Object.entries(seen).map(([name, row]) => [name, row.row]))))
  expect(seen['호시노(임전)'].row !== seen['안나'].row, 'a limited and a normal recruitment were merged')
  expect((await page.locator('.pyro-row').count()) === 6 && (await page.locator('.pyro-student').count()) === 7, `rows ${await page.locator('.pyro-row').count()} students ${await page.locator('.pyro-student').count()}`)
  // 한 줄에 묶여 있어도 학생마다 고를 수 있고, 고르면 그 학생만 따로 떨어진다
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  await choose(page, '하스미(수영복)')
  seen = await rows(page)
  expect(seen['하스미(수영복)'].chosen && !seen['세이아(수영복)'].chosen && seen['하스미(수영복)'].row !== seen['세이아(수영복)'].row, 'choosing one student of a shared row')
  // 펼치면 칸이 나오고 다시 접을 수 있다
  await page.locator('.pyro-earn > summary').click()
  expect(await page.getByLabel('일일 임무', { exact: true }).isVisible(), 'the income fields did not open')
  await page.locator('.pyro-earn > summary').click()
  expect(!(await page.getByLabel('일일 임무', { exact: true }).isVisible()), 'the income fields did not fold again')
  return line
})

/** 기본값: 수입 칸에 처음 들어 있는 글 */
const DEFAULTS = [['일일 임무', '20'], ['주간 임무', '120'], ['출석', '150'], ['전술 대회', '20'], ['총력전', '1650'], ['대결전', '650'], ['참가 임무', '10'], ['이벤트', '900'], ['점검 보상', '440'], ['그 밖에', '']]

await run('counts what gathers by the end of each recruitment, source by source, against the cost of the ceiling', async (page) => {
  await open(page)
  // 기본: 패키지는 안 산 것. 일일 20·주간 120·출석 10일에 150·전술 대회 20·총력전 골드 1,650·대결전 650과 티켓·참가 임무 10·이벤트 900·점검 보상 440
  for (const pack of ['월간 청휘석 패키지', '하프 월간 청휘석 패키지'])
    expect((await page.getByRole('button', { name: new RegExp(`^${pack}`) }).getAttribute('aria-pressed')) === 'false', `${pack} should start off`)
  for (const [label, value] of DEFAULTS)
    expect((await page.getByLabel(label, { exact: true }).inputValue()) === value, `${label} starts at ${await page.getByLabel(label, { exact: true }).inputValue()}`)
  expect((await page.getByRole('button', { name: /^골드/ }).getAttribute('aria-pressed')) === 'true', 'gold should be the starting tier')
  expect((await page.getByRole('button', { name: /^201~500위/ }).getAttribute('aria-pressed')) === 'true', '201~500위 should be the starting rank')
  expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'true', 'the ticket should start on')
  let top = await summary(page)
  // 한 달 어림: (20+20)×30 + 120×30/7 + 출석 450 + 총력전 1,650(일정에 하나뿐이라 30일에 한 번) + 대결전 650×30/28
  //  + 참가 임무 10×7×(총력전 1 + 종합전술시험 1) + (이벤트 900 + 점검 440)×30/14 = 7,522.1
  expect(top['한 달에 모으는 양'].startsWith('약 7,520개') && top['한 달에 모으는 양'].includes('모집 약 62회 + 티켓 10회'), `income ${top['한 달에 모으는 양']}`)
  expect(top['하루에'] === '약 251개', `per day ${top['하루에']}`)
  // 하루에는 청휘석만, 천장까지의 날수는 티켓 10회(1,200개어치)까지 쳐서: 19,200 ÷ (8,720 ÷ 30)
  expect(top['천장 한 번 (200스택)'].startsWith('19,200개') && top['천장 한 번 (200스택)'].includes('약 67일 (티켓 포함)'), `ceiling ${top['천장 한 번 (200스택)']}`)
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  let seen = await rows(page)
  // 하루에 55개씩(일일 20 + 전술 대회 20 + 출석 15).
  // 진행 중(6일 남음): 14,000 + 55×6. 대결전은 12/8에 끝나지만 보상은 그 뒤라 아직 없다. 일반 150스택 → 50회, 마일리지 10에서 시작해 티켓 없음
  expect(seen['세나(사복)'].text.includes('모이는 청휘석 14,330개 / 천장까지 6,000개') && seen['세나(사복)'].text.includes('8,330개 남아요'), seen['세나(사복)'].text)
  expect(seen['세나(사복)'].text.includes('일반 모집 스택 150스택에서 모집 50회') && !seen['세나(사복)'].text.includes('티켓') && !seen['세나(사복)'].text.includes('그때까지'), seen['세나(사복)'].text)
  // 다음 기간(20일 뒤 끝): 55×20 + 주간 2번 240 + 총력전이 열린 7일의 참가 임무 70 + 그날 시작하는 이벤트와 점검 보상 1,340 = 2,750.
  // 진행 중인 대결전의 누적 점수 보상은 더하지 않는다. 한정 50스택 → 150회, 마일리지 티켓 20회와 대결전 티켓 10회를 빼고 120회 × 120
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 16,750개 / 천장까지 14,400개') && seen['세이아(수영복)'].text.includes('2,350개 남아요'), seen['세이아(수영복)'].text)
  expect(seen['세이아(수영복)'].text.includes('한정 픽업 50스택에서 모집 150회, 그중 티켓 30회') && seen['세이아(수영복)'].enough, seen['세이아(수영복)'].text)
  expect(seen['세이아(수영복)'].text.includes('그때까지 대결전 1번 · 이벤트 1개'), seen['세이아(수영복)'].text)
  expect(seen['카스미(수영복)'].text.includes('모이는 청휘석 16,750개 / 천장까지 4,800개') && seen['카스미(수영복)'].text.includes('그중 티켓 10회'), seen['카스미(수영복)'].text)
  // 페스도 한정 스택: 34일 뒤 끝 → 55×34 + 주간 4번 480 + 총력전 1,650 + 참가 임무 14일(총력전 7 + 종합전술시험 7) 140
  //  + 이벤트 2개 2,680 = 6,820 (두 번째 대결전은 1/6에 받는다)
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 20,820개 / 천장까지 14,400개'), seen['호시노(임전)'].text)
  expect(seen['호시노(임전)'].text.includes('그때까지 총력전 1번 · 대결전 1번 · 이벤트 2개'), seen['호시노(임전)'].text)
  // 1/19에 끝나는 모집: 48일 → 2,640 + 주간 6번 720 + 총력전 1,650 + 두 번째 대결전 650 + 이벤트 3개 4,020
  //  + 참가 임무 20일(7 + 7 + 30일 뒤로 이은 총력전의 엿새) 200 = 9,880. 대결전 티켓 2장
  expect(seen['에리나'].text.includes('모이는 청휘석 23,880개 / 천장까지 3,600개') && seen['에리나'].text.includes('그중 티켓 20회'), seen['에리나'].text)
  // 일정이 끝난 뒤는 평균 간격으로 잇는다: 총력전은 30일 뒤(1/22), 대결전은 28일 뒤(2/3), 종합전술시험은 30일 뒤(1/28).
  // 2/9에 끝나는 모집(69일): 3,795 + 주간 9번 1,080 + 총력전 2번 3,300 + 대결전 2번 1,300 + 참가 임무 28일 280 + 이벤트 5개 6,700 = 16,455.
  // 12월에 받은 대결전 티켓은 50일이 지나 못 쓰고, 1월과 2월 것 2장만 쓴다
  expect(seen['칸나'].text.includes('모이는 청휘석 30,455개 / 천장까지 3,600개') && seen['칸나'].text.includes('그중 티켓 20회'), seen['칸나'].text)
  expect(seen['칸나'].text.includes('그때까지 총력전 2번 · 대결전 3번 · 이벤트 5개'), seen['칸나'].text)

  // 세이아를 뽑기로 하면 그만큼(청휘석 14,400개와 대결전 티켓)이 뒤에서 빠지고, 한정 스택은 0에서 다시 시작한다
  await choose(page, '세이아(수영복)')
  seen = await rows(page)
  expect(seen['세이아(수영복)'].chosen && seen['세이아(수영복)'].text.includes('2,350개 남아요'), seen['세이아(수영복)'].text)
  // 같은 기간의 다음 한정: 0스택 → 200회. 마일리지는 150에서 이어지고 150에서 받아 둔 티켓 10장을 먼저 쓴다.
  // 그 뒤 170·270·330에서 10장씩 (350은 마지막 모집에 받아서 못 쓴다) → 티켓 40회, 160회 × 120
  expect(seen['하스미(수영복)'].text.includes('모이는 청휘석 2,350개 / 천장까지 19,200개'), seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].text.includes('모집 200회, 그중 티켓 40회'), seen['하스미(수영복)'].text)
  // 모자라면 몇 번까지 뽑을 수 있고 그 안에 나올 확률이 얼마인지 말한다. 2,350개로: 넘겨받은 티켓 10회, 청휘석 10회(1,200개),
  // 마일리지 170의 티켓 10회, 남은 1,150개로 9회 → 39회. 0스택에서 39회 안에 나올 확률 1 − 0.993^39 = 24%
  expect(seen['하스미(수영복)'].text.includes('39회 뽑을 수 있어요 · 나올 확률 약 24% · 천장까지 161회 모자라요') && !seen['하스미(수영복)'].enough, seen['하스미(수영복)'].text)
  expect(seen['하스미(수영복)'].fill === 12, `meter ${seen['하스미(수영복)'].fill}%`)
  // 카스미도 같은 39회 (일반 150스택이라 천장까지 50회 가운데)
  expect(seen['카스미(수영복)'].text.includes('모이는 청휘석 2,350개 / 천장까지 3,600개') && seen['카스미(수영복)'].text.includes('39회 뽑을 수 있어요 · 나올 확률 약 24% · 천장까지 11회 모자라요'), seen['카스미(수영복)'].text)
  // 대결전 티켓은 세이아에 썼으니 페스에는 없다
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 6,420개 / 천장까지 19,200개') && seen['호시노(임전)'].text.includes('한정 픽업 0스택에서 모집 200회'), seen['호시노(임전)'].text)
  expect(seen['안나'].text.includes('모이는 청휘석 6,420개 / 천장까지 6,000개') && seen['안나'].text.includes('420개 남아요'), seen['안나'].text)
  await page.getByText('1개 뽑기로 함').waitFor()

  // 가진 티켓은 청휘석보다 먼저 쓴다
  await page.getByLabel('모집 티켓 (횟수)').fill('30')
  seen = await rows(page)
  expect(seen['세나(사복)'].text.includes('천장까지 2,400개') && seen['세나(사복)'].text.includes('그중 티켓 30회'), seen['세나(사복)'].text)
  expect(seen['세이아(수영복)'].text.includes('천장까지 10,800개') && seen['세이아(수영복)'].text.includes('그중 티켓 60회'), seen['세이아(수영복)'].text)
  // 고른 모집(세이아)에서 티켓을 다 썼으니 그 뒤에는 남지 않는다
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 10,020개 / 천장까지 19,200개'), seen['호시노(임전)'].text)
  return seen['하스미(수영복)'].text
})

await run('what is earned can be set source by source: tier and rank buttons, the ticket, typed numbers, and back to the defaults', async (page) => {
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('12000')
  const field = (label) => page.getByLabel(label, { exact: true })
  // 등급 단추의 이름은 "실버 1,450"처럼 숫자가 따라온다 (게임 탭 "실버 팰리스"와 가른다)
  const chip = (name) => page.getByRole('button', { name: new RegExp(`^${name} \\d`) })
  const ticket = page.getByRole('button', { name: '10회 모집 티켓도 받아요' })
  // 총력전 등급을 누르면 칸이 채워진다: 플래티넘 1,200 + 누적 점수 650
  for (const [name, total] of [['플래티넘', '1,850'], ['골드', '1,650'], ['실버', '1,450'], ['브론즈', '1,250']])
    expect((await chip(name).innerText()).includes(total), `${name}: ${await chip(name).innerText()}`)
  await chip('플래티넘').click()
  expect((await field('총력전').inputValue()) === '1850', `the field after pressing a tier: ${await field('총력전').inputValue()}`)
  expect((await chip('플래티넘').getAttribute('aria-pressed')) === 'true' && (await chip('골드').getAttribute('aria-pressed')) === 'false', 'the pressed tier')
  let top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 7,720개'), `platinum: ${top['한 달에 모으는 양']}`)
  // 직접 적으면 어느 등급도 눌려 있지 않다
  await field('총력전').fill('2000')
  for (const name of ['플래티넘', '골드', '실버', '브론즈']) expect((await chip(name).getAttribute('aria-pressed')) === 'false', `${name} stayed pressed`)
  // 전술 대회 순위를 누르면 그 순위의 일일 보상으로 채워진다
  for (const [name, daily] of [['1위', '45'], ['2위', '40'], ['3~10위', '35'], ['11~100위', '30'], ['101~200위', '25'], ['201~500위', '20'], ['501~1,000위', '18']])
    expect((await chip(name).innerText()).replace(/\s+/g, ' ').endsWith(daily), `${name}: ${await chip(name).innerText()}`)
  await chip('1위').click()
  expect((await field('전술 대회').inputValue()) === '45' && (await chip('1위').getAttribute('aria-pressed')) === 'true', `rank chip: ${await field('전술 대회').inputValue()}`)
  expect((await chip('201~500위').getAttribute('aria-pressed')) === 'false', 'the old rank stayed pressed')
  await field('그 밖에').fill('450')
  top = await summary(page)
  // 7,522.1 + 350(총력전) + 25×30(전술 대회) + 450
  expect(top['한 달에 모으는 양'].startsWith('약 9,070개'), `edited: ${top['한 달에 모으는 양']}`)
  let seen = await rows(page)
  // 20일: 하루 95개(20 + 45 + 15 + 450/30) 1,900 + 주간 240 + 참가 임무 70 + 이벤트와 점검 보상 1,340 = 3,550 (총력전 보상은 이 모집이 끝난 뒤)
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 15,550개'), seen['세이아(수영복)'].text)
  // 34일: 95×34 + 주간 480 + 총력전 2,000 + 참가 임무 140 + 이벤트 2개 2,680 = 8,530
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 20,530개'), seen['호시노(임전)'].text)
  // 대결전 티켓을 끄면 티켓이 빠진다
  await ticket.click()
  expect((await ticket.getAttribute('aria-pressed')) === 'false', 'the ticket button did not turn off')
  seen = await rows(page)
  expect(seen['세이아(수영복)'].text.includes('천장까지 15,600개') && seen['세이아(수영복)'].text.includes('그중 티켓 20회'), seen['세이아(수영복)'].text)
  expect(!(await summary(page))['한 달에 모으는 양'].includes('티켓'), 'the monthly figure still counts the ticket')
  // 다른 칸도 고칠 수 있다: 전술 대회 45와 그 밖에 450만 남긴다
  for (const label of ['이벤트', '점검 보상', '일일 임무', '주간 임무', '대결전', '출석', '참가 임무']) await field(label).fill('0')
  seen = await rows(page)
  // 20일: 45×20 + 450×20/30 = 1,200
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 13,200개'), seen['세이아(수영복)'].text)
  // 하나씩 되살려 본다: 출석 150 → 하루 15개, 점검 보상 440 → 이벤트가 시작하는 날, 참가 임무 10 → 총력전이 열린 7일
  await field('출석').fill('150')
  expect((await rows(page))['세이아(수영복)'].text.includes('모이는 청휘석 13,500개'), `attendance: ${(await rows(page))['세이아(수영복)'].text}`)
  await field('점검 보상').fill('440')
  expect((await rows(page))['세이아(수영복)'].text.includes('모이는 청휘석 13,940개'), `maintenance: ${(await rows(page))['세이아(수영복)'].text}`)
  await field('참가 임무').fill('10')
  expect((await rows(page))['세이아(수영복)'].text.includes('모이는 청휘석 14,010개'), `participation: ${(await rows(page))['세이아(수영복)'].text}`)
  // 기본값으로 돌아간다 (가진 청휘석은 그대로)
  await page.getByRole('button', { name: '기본값으로' }).click()
  for (const [label, value] of DEFAULTS) expect((await field(label).inputValue()) === value, `${label} after reset: ${await field(label).inputValue()}`)
  expect((await ticket.getAttribute('aria-pressed')) === 'true' && (await chip('골드').getAttribute('aria-pressed')) === 'true', 'buttons after reset')
  expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '12000', 'the reset cleared the pyroxene I have')
  top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 7,520개'), `after reset: ${top['한 달에 모으는 양']}`)
  seen = await rows(page)
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 14,750개 / 천장까지 14,400개') && seen['세이아(수영복)'].text.includes('350개 남아요'), seen['세이아(수영복)'].text)
  // 설명은 접혀 있다가 누르면 펼쳐진다
  const about = page.locator('.pyro-about')
  expect((await about.getAttribute('open')) === null, 'the explanation should start closed')
  await about.locator('summary').click()
  await about.getByText('정기 점검 한 번에 받는 수예요').waitFor()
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
  expect(top['한 달에 모으는 양'].startsWith('약 9,110개') && (await monthly.getAttribute('aria-pressed')) === 'true', `with the monthly pack: ${top['한 달에 모으는 양']}`)
  // 살 때 바로 받은 392개는 지금 가진 청휘석에 들어 있다고 보고, 매일 40개와 30일 뒤 다시 살 때의 392개를 더한다.
  // 20일: 55×20 + 40×20 + 주간 240 + 참가 임무 70 + 이벤트와 점검 보상 1,340 = 3,550
  expect((await rows(page))['세이아(수영복)'].text.includes('모이는 청휘석 15,550개'), (await rows(page))['세이아(수영복)'].text)
  // 34일: 55×34 + 40×34 + 다시 살 때 392 + 주간 480 + 총력전 1,650 + 참가 임무 140 + 이벤트 2개 2,680 = 8,572
  expect((await rows(page))['호시노(임전)'].text.includes('모이는 청휘석 20,572개'), (await rows(page))['호시노(임전)'].text)
  await half.click()
  top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 9,890개'), `with both packs: ${top['한 달에 모으는 양']}`)
  await monthly.click()
  top = await summary(page)
  expect(top['한 달에 모으는 양'].startsWith('약 8,300개') && (await monthly.getAttribute('aria-pressed')) === 'false', `half only: ${top['한 달에 모으는 양']}`)
  return top['한 달에 모으는 양']
})

await run('a goal shows whether it can be reached and how many pulls the recruitments before it can take', async (page) => {
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  // 목표를 정하기 전에는 안내만 있다
  await page.getByText('눌러 목표로 정하면').waitFor()
  expect((await page.locator('.pyro-goals').count()) === 0, 'a goal box without a goal')
  await choose(page, '호시노(임전)')
  // 목표: 20,820개 모이고 14,400개 든다 (한정 50스택에서 150회, 마일리지 티켓 20회와 대결전 티켓 10회를 빼고 120회)
  let mine = await goals(page)
  expect(Object.keys(mine).length === 1 && mine['호시노(임전)'].includes('천장까지 갈 수 있어요 · 6,420개 남아요'), JSON.stringify(mine))
  expect(mine['호시노(임전)'].includes('12월 22일') && !mine['호시노(임전)'].includes('더 모으면'), mine['호시노(임전)'])
  expect((await page.getByText('눌러 목표로 정하면').count()) === 0, 'the hint should go away once there is a goal')
  let seen = await rows(page)
  // 일반 스택 모집(세나, 카스미)은 한정 목표의 스택과 상관없다: 천장까지 50회를 다 뽑아도 목표에 6,420개가 남는 범위다
  expect(seen['세나(사복)'].text.includes('목표(호시노(임전))를 지키면서 천장까지 갈 수 있어요') && seen['세나(사복)'].enough, seen['세나(사복)'].text)
  expect(seen['카스미(수영복)'].text.includes('목표(호시노(임전))를 지키면서 천장까지 갈 수 있어요'), seen['카스미(수영복)'].text)
  // 같은 한정 스택인 세이아: 뽑다가 픽업이 나오면 스택이 0으로 돌아가서 목표가 150회가 아니라 200회(19,200개)가 든다.
  // 세이아에서 대결전 티켓 10회를 먼저 쓰고 청휘석으로 13회까지: 20,820 − 13×120 = 19,260 ≥ 19,200 → 23회
  // 50스택에서 23회 안에 나올 확률: 1 − 0.993^23 = 15%
  expect(seen['세이아(수영복)'].text.includes('목표(호시노(임전))를 지키려면 여기서는 23회까지 뽑을 수 있어요 · 나올 확률 약 15%') && !seen['세이아(수영복)'].enough, seen['세이아(수영복)'].text)
  expect(seen['세이아(수영복)'].fill === 15, `meter ${seen['세이아(수영복)'].fill}% (23 of 150)`)
  expect(seen['세이아(수영복)'].text.includes('목표와 같은 스택이라') && !seen['카스미(수영복)'].text.includes('같은 스택'), 'the same-stack note')
  expect(seen['세이아(수영복)'].text.includes('모이는 청휘석 16,750개 / 천장까지 14,400개'), 'the numbers under the verdict should stay')
  // 목표 뒤의 모집은 목표에 쓰고 남은 것으로 본다: 6,420개. 같은 기간이라 마일리지가 150에서 이어져서 50회 가운데 20회는 보상 티켓 → 3,600개
  expect(seen['안나'].text.includes('천장까지 갈 수 있어요 · 2,820개 남아요') && !seen['안나'].text.includes('목표'), seen['안나'].text)
  expect(seen['안나'].text.includes('모이는 청휘석 6,420개 / 천장까지 3,600개'), seen['안나'].text)

  // 가진 티켓 30회를 더하면: 세이아에서 티켓 40회를 다 쓰고 청휘석으로 13회까지 → 53회
  await page.getByLabel('모집 티켓 (횟수)').fill('30')
  seen = await rows(page)
  // 53회면 100스택(50%)을 지난다: 1 − 0.993^52 × 0.5 = 65%
  expect(seen['세이아(수영복)'].text.includes('여기서는 53회까지 뽑을 수 있어요 · 나올 확률 약 65%'), seen['세이아(수영복)'].text)
  await page.getByLabel('모집 티켓 (횟수)').fill('')

  // 목표에서 얼마나 뽑을지 고른다: 기본은 천장까지(50스택이라 150회), 평균만큼(50스택에서 나올 때까지 평균 67.9 → 68회), 횟수 정하기.
  // 평균만큼 뽑아도 꼭 나오는 것은 아니라서 그때의 확률도 적는다: 1 − 0.993^67 × 0.5 = 69%
  const plan = planOf(page, '호시노(임전)')
  expect((await plan.inputValue()) === 'ceiling', `the plan starts at ${await plan.inputValue()}`)
  const choices = (await plan.locator('option').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim()).join(' | ')
  expect(choices === '천장까지 (150회 · 확정) | 평균만큼 (약 68회 · 확률 약 69%) | 횟수 정하기', `plan choices: ${choices}`)
  await plan.selectOption('average')
  mine = await goals(page)
  // 68회: 대결전 티켓 10회를 빼고 58회 × 120 = 6,960개. 50스택에서 68회(100스택을 지난다): 1 − 0.993^67 × 0.5 = 69%
  expect(mine['호시노(임전)'].includes('68회 뽑을 수 있어요 · 나올 확률 약 69% · 13,860개 남아요'), mine['호시노(임전)'])
  seen = await rows(page)
  expect(seen['호시노(임전)'].text.includes('모이는 청휘석 20,820개 / 68회에 6,960개') && seen['호시노(임전)'].text.includes('한정 픽업 50스택에서 모집 68회, 그중 티켓 10회'), seen['호시노(임전)'].text)
  // 목표가 덜 쓰니 앞 모집의 여유가 늘어난다. 세이아에서 픽업이 나와 스택이 0이 되면 호시노의 평균은 91회(청휘석 81회)로 바뀐다:
  // 세이아에서 112회(티켓 10회 + 마일리지 티켓 10회 + 청휘석 92회 = 11,040개)까지 → 20,820 − 11,040 = 9,780 ≥ 81 × 120
  expect(seen['세이아(수영복)'].text.includes('여기서는 112회까지 뽑을 수 있어요 · 나올 확률 약 77%'), seen['세이아(수영복)'].text)
  // 뒤의 모집은 목표가 다 뽑은 것(픽업이 나온 것)으로 보고 남은 것으로 센다: 13,860개. 같은 기간이라 마일리지는 68에서 이어진다
  expect(seen['안나'].text.includes('모이는 청휘석 13,860개'), seen['안나'].text)
  // 횟수를 직접 정한다: 처음에는 100회가 들어 있고, 30회로 고치면 티켓 10회를 빼고 20회 × 120 = 2,400개. 1 − 0.993^30 = 19%
  await plan.selectOption('custom')
  const amount = page.getByLabel('호시노(임전)에서 뽑을 횟수 (회)', { exact: true })
  expect((await amount.inputValue()) === '100', `the count starts at ${await amount.inputValue()}`)
  await amount.fill('30')
  mine = await goals(page)
  expect(mine['호시노(임전)'].includes('30회 뽑을 수 있어요 · 나올 확률 약 19% · 18,420개 남아요'), mine['호시노(임전)'])
  // 천장보다 많이 적으면 천장까지로 본다 (50스택이라 150회). 적힌 수도 바로 그 횟수로 바뀐다 (적힌 수와 계산이 따로 놀지 않게)
  await amount.fill('999')
  mine = await goals(page)
  expect(mine['호시노(임전)'].includes('천장까지 갈 수 있어요 · 6,420개 남아요'), `over the ceiling: ${mine['호시노(임전)']}`)
  expect((await amount.inputValue()) === '150', `the count after typing over the ceiling: ${await amount.inputValue()}`)
  // 이미 가장 큰 값일 때 숫자를 더 쳐도(150 → 1507) 적힌 수는 150 그대로다
  await amount.focus()
  await amount.press('End')
  await page.keyboard.type('7')
  expect((await amount.inputValue()) === '150', `typing past the ceiling: ${await amount.inputValue()}`)
  // 한 글자씩 지워서 다시 적을 수 있다: 150 → 15 → 1 → 빈칸. 비어 있는 동안 칸이 멋대로 채워지지 않고(0회 목표는 없으니) 계산은 마지막 횟수 그대로다
  await amount.focus()
  await amount.press('End')
  await amount.press('Backspace')
  expect((await amount.inputValue()) === '15', `after one backspace: ${await amount.inputValue()}`)
  await amount.press('Backspace')
  await amount.press('Backspace')
  expect((await amount.inputValue()) === '', `the count could not be emptied: ${await amount.inputValue()}`)
  mine = await goals(page)
  expect(mine['호시노(임전)'].includes('1회 뽑을 수 있어요 · 나올 확률 약 1%'), `while the count is empty: ${mine['호시노(임전)']}`)
  // 빈칸에는 지금 계산에 쓰는 횟수가 흐리게 보인다 (0이 아니다)
  expect((await amount.getAttribute('placeholder')) === '1', `placeholder while empty: ${await amount.getAttribute('placeholder')}`)
  // 이어서 45를 친다: 티켓 10회를 빼고 35회 × 120 = 4,200개. 1 − 0.993^45 = 27%
  await page.keyboard.type('45')
  mine = await goals(page)
  expect((await amount.inputValue()) === '45' && mine['호시노(임전)'].includes('45회 뽑을 수 있어요 · 나올 확률 약 27% · 16,620개 남아요'), `after typing 45: ${await amount.inputValue()} ${mine['호시노(임전)']}`)
  // 0을 적어도 마찬가지로 전의 횟수 그대로고, 비워 둔 채 칸을 떠나면 그 횟수가 다시 적힌다
  await amount.fill('0')
  expect((await goals(page))['호시노(임전)'].includes('45회 뽑을 수 있어요'), 'a count of 0 should not be taken')
  await amount.fill('')
  await amount.blur()
  expect((await amount.inputValue()) === '45', `the count after leaving it empty: ${await amount.inputValue()}`)
  expect((await goals(page))['호시노(임전)'].includes('45회 뽑을 수 있어요 · 나올 확률 약 27% · 16,620개 남아요'), 'the plan changed by leaving the field empty')
  // 한 글자씩 지워서 비운 채 떠나도 지우기 전의 횟수로 돌아간다: 지우는 동안 지나간 4회가 남지 않는다
  await amount.focus()
  await amount.press('End')
  await amount.press('Backspace')
  expect((await amount.inputValue()) === '4' && (await goals(page))['호시노(임전)'].includes('4회 뽑을 수 있어요'), `after erasing one digit: ${await amount.inputValue()}`)
  await amount.press('Backspace')
  expect((await amount.inputValue()) === '' && (await amount.getAttribute('placeholder')) === '4', `erased: "${await amount.inputValue()}" placeholder ${await amount.getAttribute('placeholder')}`)
  await amount.blur()
  expect((await amount.inputValue()) === '45', `the count after erasing and leaving: ${await amount.inputValue()}`)
  expect((await goals(page))['호시노(임전)'].includes('45회 뽑을 수 있어요 · 나올 확률 약 27% · 16,620개 남아요'), `the plan after erasing and leaving: ${(await goals(page))['호시노(임전)']}`)
  // 숫자가 아닌 글(-)만 남기고 떠나도 그 글이 남지 않고 횟수가 다시 적힌다
  await amount.focus()
  await amount.press('ControlOrMeta+a')
  await page.keyboard.type('-')
  await amount.blur()
  const left = await amount.evaluate((input) => ({ value: input.value, bad: input.validity.badInput }))
  expect(left.value === '45' && !left.bad, `after junk in the count: ${JSON.stringify(left)}`)
  // 정한 횟수는 이 브라우저에 남고, 목표에서 빼면 같이 지워진다
  await amount.fill('30')
  let kept = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')).plans)
  expect(JSON.stringify(kept) === JSON.stringify({ '호시노(임전)@2026-12-22T02:00:00Z': 30 }), `stored plans ${JSON.stringify(kept)}`)
  await reopen(page)
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  expect((await planOf(page, '호시노(임전)').inputValue()) === 'custom' && (await page.getByLabel('호시노(임전)에서 뽑을 횟수 (회)', { exact: true }).inputValue()) === '30', 'the plan was not kept after a reload')
  await choose(page, '호시노(임전)')
  kept = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')).plans)
  expect(JSON.stringify(kept) === '{}', `plans after dropping the goal ${JSON.stringify(kept)}`)
  await choose(page, '호시노(임전)')
  expect((await planOf(page, '호시노(임전)').inputValue()) === 'ceiling', 'a goal chosen again should start at the ceiling')
  // 평균만큼으로 정한 목표가 모자랄 때: 91회 가운데 몇 회까지 되는지 말한다
  await page.getByLabel('지금 가진 청휘석').fill('')
  await planOf(page, '호시노(임전)').selectOption('average')
  mine = await goals(page)
  // 6,820개로: 티켓 10회 + 청휘석 56회(6,720개) = 66회. 68회에는 티켓을 빼고 58회 × 120 = 6,960개가 든다 → 140개 모자람
  expect(mine['호시노(임전)'].includes('68회에 140개 모자라요 · 68회 가운데 66회까지 뽑을 수 있어요 (나올 확률 약 68%)'), mine['호시노(임전)'])
  await planOf(page, '호시노(임전)').selectOption('ceiling')
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  // 청휘석이 넉넉해 보여도 같은 스택이면 다 뽑을 수는 없다: 23,180개면 목표에 15,600개가 남지만,
  // 세이아를 천장까지(14,400개) 뽑으면 목표는 0스택에서 19,200개가 든다. 청휘석으로 90회 + 대결전 티켓 10회 + 마일리지 티켓 10회 = 110회까지
  await page.getByLabel('지금 가진 청휘석').fill('23180')
  seen = await rows(page)
  expect(seen['세이아(수영복)'].text.includes('여기서는 110회까지 뽑을 수 있어요 · 나올 확률 약 77%') && !seen['세이아(수영복)'].text.includes('천장까지 갈 수 있어요'), seen['세이아(수영복)'].text)
  // 그 말대로 세이아까지 목표로 정하면(천장까지 150회) 호시노가 모자란다고 나온다
  await choose(page, '세이아(수영복)')
  mine = await goals(page)
  // 호시노는 0스택에서 200회: 남는 15,600개로 130회, 그사이 마일리지 70·130·150의 티켓 30회 → 160회. 1 − 0.993^159 × 0.5 = 84%
  expect(mine['호시노(임전)'].includes('천장까지 3,600개 모자라요 · 200회 가운데 160회까지 뽑을 수 있어요 (나올 확률 약 84%)'), mine['호시노(임전)'])
  await choose(page, '세이아(수영복)')

  // 목표 때문이 아니라 그 모집에 쓸 청휘석이 없어서 못 뽑는 것이면 목표 탓을 하지 않는다
  await choose(page, '호시노(임전)')
  await choose(page, '칸나')
  await page.getByLabel('지금 가진 청휘석').fill('')
  seen = await rows(page)
  mine = await goals(page)
  expect(mine['칸나'].includes('천장까지 갈 수 있어요 · 12,855개 남아요'), mine['칸나'])
  // 한정 스택인 세이아는 일반 스택 목표와 상관없고, 2,750개밖에 안 모여서 자기 천장(14,400개)에 못 간다: 보통 줄처럼 말한다.
  // 대결전 티켓 10회 + 청휘석 22회 = 32회. 50스택에서 32회 안에 나올 확률 1 − 0.993^32 = 20%
  expect(seen['세이아(수영복)'].text.includes('32회 뽑을 수 있어요 · 나올 확률 약 20% · 천장까지 118회 모자라요') && !seen['세이아(수영복)'].text.includes('목표'), seen['세이아(수영복)'].text)
  // 같은 일반 스택인 세나는 다르다: 한 번이라도 뽑다가 픽업이 나오면 스택이 150에서 0으로 돌아가서,
  // 칸나가 50회가 아니라 200회(티켓 20회를 빼고 16,800개)가 든다. 모이는 것은 16,455개라 한 번도 안전하지 않다
  expect(seen['세나(사복)'].text.includes('여기서 뽑으면 목표(칸나)가 모자라요') && seen['세나(사복)'].fill === 0, seen['세나(사복)'].text)
  await choose(page, '칸나')

  // 목표가 모자라면 얼마나, 어떻게 채울 수 있는지 알려 준다
  await page.getByLabel('지금 가진 청휘석').fill('11000')
  await choose(page, '세이아(수영복)')
  mine = await goals(page)
  // 13,750개 모이고 14,400개 든다 → 650개 모자람. 20일 남았으니 하루 33개.
  // 패키지는 작은 것부터 사 본다: 하프는 바로 176 + 20×20 = 576이라 모자라고, 월간은 바로 392 + 40×20 = 1,192라 된다
  // 13,750개로 114회 + 대결전 티켓 10회 + 마일리지 70·130의 티켓 20회 = 144회. 1 − 0.993^143 × 0.5 = 82%
  expect(mine['세이아(수영복)'].includes('천장까지 650개 모자라요 · 150회 가운데 144회까지 뽑을 수 있어요 (나올 확률 약 82%)'), mine['세이아(수영복)'])
  expect(mine['세이아(수영복)'].includes('하루 33개씩 더 모으면 돼요') && mine['세이아(수영복)'].includes('월간 청휘석 패키지를 지금 사면 갈 수 있어요'), mine['세이아(수영복)'])
  expect(!mine['세이아(수영복)'].includes('하프'), `the half pack is not enough here: ${mine['세이아(수영복)']}`)
  seen = await rows(page)
  expect(seen['세나(사복)'].text.includes('목표(세이아(수영복))가 이미 모자라요. 여기서 뽑으면 더 모자라요') && seen['세나(사복)'].fill === 0, seen['세나(사복)'].text)
  // 550개 모자라면 하프로 된다
  await page.getByLabel('지금 가진 청휘석').fill('11100')
  mine = await goals(page)
  expect(mine['세이아(수영복)'].includes('하루 28개씩 더 모으면 돼요') && mine['세이아(수영복)'].includes('하프 월간 청휘석 패키지를 지금 사면 갈 수 있어요'), mine['세이아(수영복)'])
  // 그 말대로 사면(바로 받은 176개가 가진 청휘석에 들어오고 단추를 누른다) 갈 수 있다고 나온다: 11,276 + 2,750 + 20×20 − 14,400 = 26
  await page.getByLabel('지금 가진 청휘석').fill('11276')
  await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).click()
  mine = await goals(page)
  expect(mine['세이아(수영복)'].includes('천장까지 갈 수 있어요 · 26개 남아요'), `after buying the half pack: ${mine['세이아(수영복)']}`)
  await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).click()
  // 많이 모자라면 패키지를 다 사도 모자란다고 알려 준다: 둘 다 사면 바로 568 + 60×20 = 1,768
  await page.getByLabel('지금 가진 청휘석').fill('2000')
  mine = await goals(page)
  // 4,750개로 39회 + 대결전 티켓 10회 = 49회 (마일리지 70에 못 미친다). 100스택 앞이라 1 − 0.993^49 = 29%
  expect(mine['세이아(수영복)'].includes('천장까지 9,650개 모자라요 · 150회 가운데 49회까지 뽑을 수 있어요 (나올 확률 약 29%)') && mine['세이아(수영복)'].includes('하루 483개씩 더 모으면 돼요'), mine['세이아(수영복)'])
  expect(mine['세이아(수영복)'].includes('패키지를 다 사도 7,882개 모자라요'), mine['세이아(수영복)'])
  // 월간 패키지를 이미 샀으면(매일 40개씩 800개가 더 모인다) 하프만 권한다
  await page.getByRole('button', { name: /^월간 청휘석 패키지/ }).click()
  mine = await goals(page)
  // 5,550개로 46회 + 티켓 10회 = 56회: 100스택(50%)을 지나서 1 − 0.993^55 × 0.5 = 66%
  expect(mine['세이아(수영복)'].includes('천장까지 8,850개 모자라요 · 150회 가운데 56회까지 뽑을 수 있어요 (나올 확률 약 66%)') && mine['세이아(수영복)'].includes('하프 월간 청휘석 패키지를 사도 8,274개 모자라요'), mine['세이아(수영복)'])
  expect(!mine['세이아(수영복)'].includes('다 사도'), 'a pack that is already bought was suggested')
  await page.getByRole('button', { name: /^월간 청휘석 패키지/ }).click()

  // 앞의 목표도 모자랄 때: "하루 몇 개 더"는 앞의 목표가 먼저 가져가는 것까지 친 값이다.
  // 화면이 말한 수를 "그 밖에"(한 달 치)에 넣으면 그 목표가 채워지고, 하나 적게 넣으면 안 채워진다
  await choose(page, '안나')
  mine = await goals(page)
  const more = Number(/하루 ([\d,]+)개씩 더 모으면/.exec(mine['안나'])?.[1].replace(/,/g, ''))
  expect(Number.isFinite(more) && more > 0 && mine['세이아(수영복)'].includes('모자라요'), `advice for the later goal: ${mine['안나']}`)
  await page.getByLabel('그 밖에', { exact: true }).fill(String(more * 30))
  expect((await goals(page))['안나'].includes('천장까지 갈 수 있어요'), `with ${more} more a day: ${(await goals(page))['안나']}`)
  await page.getByLabel('그 밖에', { exact: true }).fill(String((more - 1) * 30))
  expect((await goals(page))['안나'].includes('모자라요'), `with ${more - 1} more a day: ${(await goals(page))['안나']}`)
  await page.getByLabel('그 밖에', { exact: true }).fill('')
  await choose(page, '안나')

  // 목표가 둘이면 더 빠듯한 쪽이 앞 모집의 여유를 정한다
  await page.getByLabel('지금 가진 청휘석').fill('30000')
  await choose(page, '호시노(임전)')
  mine = await goals(page)
  // 세이아: 32,750 − 14,400 = 18,350 남음. 호시노: 36,820 − 14,400(세이아) − 19,200(0스택에서 200회, 대결전 티켓은 세이아에 씀) = 3,220 남음
  expect(mine['세이아(수영복)'].includes('18,350개 남아요') && mine['호시노(임전)'].includes('3,220개 남아요'), JSON.stringify(mine))
  seen = await rows(page)
  // 3,220개 = 26회: 더 빠듯한 호시노가 정한다
  expect(seen['세나(사복)'].text.includes('목표(호시노(임전))를 지키려면 여기서는 26회까지 뽑을 수 있어요'), seen['세나(사복)'].text)
  // 두 목표 사이의 하스미: 세이아가 남긴 마일리지 티켓 10회, 청휘석 10회, 마일리지 170의 티켓 10회, 다시 청휘석 16회(합쳐 26회) → 46회
  expect(seen['하스미(수영복)'].text.includes('목표(호시노(임전))를 지키려면 여기서는 46회까지 뽑을 수 있어요'), seen['하스미(수영복)'].text)
  await page.getByText('2개 뽑기로 함').waitFor()
  return JSON.stringify(mine)
})

await run('the average choice says its odds, which stay low when the stack is already high', async (page) => {
  await open(page)
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  await choose(page, '칸나')
  // 일반 150스택이라 천장까지 50회. 나올 때까지 평균은 (1 − 0.993^50) ÷ 0.007 = 42.3 → 43회인데,
  // 43회 안에 나올 확률은 1 − 0.993^43 = 26%뿐이다 (평균이 천장 가까이여도 "평균만큼"이 거의 확정이라는 뜻이 아니다)
  const plan = planOf(page, '칸나')
  const choices = (await plan.locator('option').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim()).join(' | ')
  expect(choices === '천장까지 (50회 · 확정) | 평균만큼 (약 43회 · 확률 약 26%) | 횟수 정하기', `plan choices: ${choices}`)
  let mine = await goals(page)
  expect(mine['칸나'].includes('천장까지 갈 수 있어요 · 12,855개 남아요'), mine['칸나'])
  // 평균만큼이면 7회 덜 뽑는다: 840개가 더 남는다
  await plan.selectOption('average')
  mine = await goals(page)
  expect(mine['칸나'].includes('43회 뽑을 수 있어요 · 나올 확률 약 26% · 13,695개 남아요'), mine['칸나'])
  // 횟수 정하기는 천장까지 남은 횟수를 넘지 않는 데서 시작한다 (100회가 아니라 50회)
  await plan.selectOption('custom')
  const amount = page.getByLabel('칸나에서 뽑을 횟수 (회)', { exact: true })
  expect((await amount.inputValue()) === '50', `the count starts at ${await amount.inputValue()}`)
  mine = await goals(page)
  expect(mine['칸나'].includes('천장까지 갈 수 있어요 · 12,855개 남아요'), mine['칸나'])
  return choices
})

await run('choosing with the keyboard keeps the focus on the button, even when a shared row splits or joins again', async (page) => {
  await open(page, { earn: false })
  await page.locator('.pyro-row').first().waitFor()
  const button = (student) => page.getByRole('button', { name: new RegExp(`\\(${student.replace(/[()]/g, '\\$&')}\\)`) })
  /** 지금 초점이 있는 곳: "뽑을게요" 단추면 "학생:눌림", 아니면 요소 이름 */
  const focused = () =>
    page.evaluate(() => {
      const element = document.activeElement
      return element?.classList.contains('pyro-choose') ? `${element.closest('.pyro-student').querySelector('.student-name').textContent}:${element.getAttribute('aria-pressed')}` : String(element?.tagName)
    })
  // 세이아·하스미는 한 줄에 묶여 있다. 둘째 학생을 키보드로 고르면 그 학생이 줄에서 떨어져 나오는데(단추가 새로 그려진다), 초점은 그 단추에 남는다
  let seen = await rows(page)
  expect(seen['세이아(수영복)'].row === seen['하스미(수영복)'].row, 'the two students should share a row first')
  await button('하스미(수영복)').focus()
  await page.keyboard.press('Enter')
  await page.getByText('1개 뽑기로 함').waitFor()
  expect((await focused()) === '하스미(수영복):true', `focus after choosing: ${await focused()}`)
  seen = await rows(page)
  expect(seen['세이아(수영복)'].row !== seen['하스미(수영복)'].row, 'the chosen student should leave the shared row')
  // 다시 눌러 빼면 줄이 다시 묶인다: 그래도 초점은 그 단추에 남는다
  await page.keyboard.press('Space')
  await page.getByText('눌러 목표로 정하면').waitFor()
  expect((await focused()) === '하스미(수영복):false', `focus after dropping: ${await focused()}`)
  seen = await rows(page)
  expect(seen['세이아(수영복)'].row === seen['하스미(수영복)'].row, 'the two students should share a row again')
  // 첫 학생도, 묶이지 않은 줄의 학생도 마찬가지
  for (const student of ['세이아(수영복)', '카스미(수영복)', '세나(사복)']) {
    await button(student).focus()
    await page.keyboard.press('Enter')
    expect((await focused()) === `${student}:true`, `focus after choosing ${student}: ${await focused()}`)
    await page.keyboard.press('Enter')
    expect((await focused()) === `${student}:false`, `focus after dropping ${student}: ${await focused()}`)
  }
  // 마우스로 눌러도 초점이 사라지지 않는다
  await button('하스미(수영복)').click()
  expect((await focused()) === '하스미(수영복):true', `focus after a click: ${await focused()}`)
  return await focused()
})

await run(
  'a stack close to the ceiling: the average is the ceiling, and the choice says so',
  async (page) => {
    await open(page)
    await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
    // 일반 190스택: 천장까지 10회. 평균은 (1 − 0.993^10) ÷ 0.007 = 9.7 → 10회로 천장과 같다: "확률 확정"이 아니라 "확정"
    await choose(page, '세나(사복)')
    let choices = (await planOf(page, '세나(사복)').locator('option').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim()).join(' | ')
    expect(choices === '천장까지 (10회 · 확정) | 평균만큼 (10회 · 확정) | 횟수 정하기', `choices at 190: ${choices}`)
    await planOf(page, '세나(사복)').selectOption('average')
    expect((await goals(page))['세나(사복)'].includes('천장까지'), `the average at 190 is the ceiling: ${(await goals(page))['세나(사복)']}`)
    // 한정 182스택: 천장까지 18회. 평균은 (1 − 0.993^18) ÷ 0.007 = 17.0 → 17회, 그 안에 나올 확률은 1 − 0.993^17 = 11%
    await choose(page, '세이아(수영복)')
    choices = (await planOf(page, '세이아(수영복)').locator('option').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim()).join(' | ')
    expect(choices === '천장까지 (18회 · 확정) | 평균만큼 (약 17회 · 확률 약 11%) | 횟수 정하기', `choices at 182: ${choices}`)
    expect(!/확률 확정|NaN/.test(await page.locator('.pyro-goals').innerText()), 'odd wording')
    return choices
  },
  {},
  undefined,
  { SPECIAL: { pickups: [], current: 182 }, NORMAL: { pickups: [], current: 190 }, mileage: 0 },
)

await run('dropping a far goal keeps its row in place, and junk in a number field does not stay', async (page) => {
  await open(page)
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  await choose(page, '칸나')
  await reopen(page)
  // 새로 고치면 고른 모집이 있는 기간까지만 펼쳐 둔다 ("더 보기"를 누르지 않았다). 그 목표를 키보드로 빼도 그 줄은 그대로 있고 초점도 남는다
  const far = page.getByRole('button', { name: /\(칸나\)/ })
  expect((await far.getAttribute('aria-pressed')) === 'true', 'the far goal should be shown after a reload')
  await far.focus()
  await page.keyboard.press('Enter')
  await page.getByText('눌러 목표로 정하면').waitFor()
  const state = await page.evaluate(() => {
    const element = document.activeElement
    return element?.classList.contains('pyro-choose') ? `${element.closest('.pyro-student').querySelector('.student-name').textContent}:${element.getAttribute('aria-pressed')}` : String(element?.tagName)
  })
  expect(state === '칸나:false', `after dropping the far goal: ${state}`)
  expect((await rows(page))['칸나'] !== undefined, 'the row of the dropped goal went away')
  // 숫자가 아닌 글(-)만 적고 떠나면 지워진다 (값은 0인데 글이 남아 보이지 않게)
  const extra = page.getByLabel('그 밖에', { exact: true })
  await extra.focus()
  await page.keyboard.type('-')
  await extra.blur()
  const left = await extra.evaluate((input) => ({ value: input.value, bad: input.validity.badInput }))
  expect(left.value === '' && !left.bad, `junk left in the field: ${JSON.stringify(left)}`)
  return state
})

for (const width of [320, 375, 720, 860, 900, 1000, 1100, 1160, 1280]) {
  await run(
    `${width}px: a goal with its own count keeps the verdict readable`,
    async (page) => {
      await open(page, { earn: false })
      await page.locator('.pyro-row').first().waitFor()
      await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
      await choose(page, '호시노(임전)')
      await planOf(page, '호시노(임전)').selectOption('average')
      // 가장 긴 판정 글: "68회에 140개 모자라요 · 68회 가운데 66회까지 뽑을 수 있어요 (나올 확률 약 68%)"
      await page.locator('.pyro-goal-verdict', { hasText: '68회 가운데 66회까지' }).waitFor()
      await planOf(page, '호시노(임전)').selectOption('custom')
      await page.getByLabel('호시노(임전)에서 뽑을 횟수 (회)', { exact: true }).fill('68')
      await page.locator('.pyro-goal-verdict', { hasText: '68회 가운데 66회까지' }).waitFor()
      const box = await page.locator('.pyro-goal').evaluate((goal) => {
        const verdict = goal.querySelector('.pyro-goal-verdict')
        const style = getComputedStyle(verdict)
        const select = goal.querySelector('select')
        const count = goal.querySelector('.pyro-goal-count input')
        const name = goal.querySelector('.pyro-goal-name')
        return {
          goal: Math.round(goal.getBoundingClientRect().width),
          verdict: Math.round(verdict.getBoundingClientRect().width),
          lines: Math.round(verdict.getBoundingClientRect().height / parseFloat(style.lineHeight)),
          below: verdict.getBoundingClientRect().top >= Math.max(name.getBoundingClientRect().bottom, select.getBoundingClientRect().bottom, count.getBoundingClientRect().bottom) - 0.5,
          selectFont: parseFloat(getComputedStyle(select).fontSize),
          countFont: parseFloat(getComputedStyle(count).fontSize),
          // 고르는 칸에서 가장 긴 글("평균만큼 (약 68회 · 확률 약 69%)")의 폭과, 칸에서 글이 쓸 수 있는 폭 (화살표 자리 24px을 뺀다)
          text: Math.ceil(
            Math.max(
              ...[...select.options].map((option) => {
                const pen = document.createElement('canvas').getContext('2d')
                const font = getComputedStyle(select)
                pen.font = `${font.fontWeight} ${font.fontSize} ${font.fontFamily}`
                return pen.measureText(option.textContent.replace(/\s+/g, ' ').trim()).width
              }),
            ),
          ),
          room: Math.floor(select.clientWidth - parseFloat(getComputedStyle(select).paddingLeft) - parseFloat(getComputedStyle(select).paddingRight) - 24),
          inside: [select, count, verdict].every((part) => part.getBoundingClientRect().right <= goal.getBoundingClientRect().right + 0.5),
        }
      })
      // 판정은 이름과 고르는 칸 아래 줄을 통째로 쓴다 (옆에 끼어 찌그러지지 않는다): 세 줄을 넘지 않는다
      expect(box.below && box.verdict >= box.goal - 1 && box.lines <= 3, `verdict ${JSON.stringify(box)}`)
      expect(box.inside, `a part sticks out of the goal: ${JSON.stringify(box)}`)
      // 고르는 칸의 글이 잘리지 않는다
      expect(box.text <= box.room, `the choice is cut off: text ${box.text}px in ${box.room}px`)
      // 고르는 칸과 횟수 칸의 글자는 16px 아래로 내려가지 않는다 (아이폰은 그보다 작은 칸에 초점이 가면 화면을 확대한다)
      expect(box.selectFont >= 16 && box.countFont >= 16, `font sizes ${JSON.stringify(box)}`)
      expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
      await page.screenshot({ path: out(`goal-${width}.png`), fullPage: false })
      // 그래프: 가진 것 옆에 둘 때도 좁아지지 않는다 (480px은 되거나, 그보다 좁은 화면에서는 카드 폭을 다 쓴다).
      // 표는 숫자가 길 때로 잰다 (가진 것 30,000개: "36,820개", "호시노(임전)에 6,960개")
      await page.getByLabel('지금 가진 청휘석').fill('30000')
      await balanceTable(page)
      const graph = await page.locator('.pyro-balance').evaluate((group) => {
        const scroll = group.querySelector('.table-scroll')
        return {
          chart: Math.round(group.querySelector('.pyro-chart').getBoundingClientRect().width),
          card: Math.round(group.closest('.card').getBoundingClientRect().width),
          sideways: scroll.scrollWidth - scroll.clientWidth,
        }
      })
      expect(graph.chart >= Math.min(480, graph.card - 2), `the chart is squeezed: ${JSON.stringify(graph)}`)
      // 표: 휴대폰 폭에서도 남는 양까지 옆으로 밀지 않고 보인다
      expect(graph.sideways <= 1, `the table needs sideways scrolling: ${JSON.stringify(graph)}`)
      expect((await overflow(page)) <= 0, `overflow with the table open ${await overflow(page)}`)
      return JSON.stringify({ ...box, ...graph })
    },
    { viewport: { width, height: 900 } },
  )
}

/** 같은 학생의 모집이 나흘 사이로 두 번 있는 일정 (예상 일정이 며칠 밀려도 따라가는 범위 안이다) */
const TWICE = {
  checkedAt: NOW,
  stale: false,
  contents: [
    { ...content('t1', '첫 모집', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z', true, [recruit('limited', '쌍둥이', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z')]), type: 'pickup' },
    { ...content('t2', '둘째 모집', '2026-12-12T02:00:00Z', '2026-12-26T02:00:00Z', true, [recruit('limited', '쌍둥이', '2026-12-12T02:00:00Z', '2026-12-26T02:00:00Z')]), type: 'pickup' },
  ],
}

await run(
  'the same student listed twice: each recruitment keeps its own count',
  async (page) => {
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    const buttons = page.getByRole('button', { name: /\(쌍둥이\)/ })
    const plans = page.getByLabel('쌍둥이에서 뽑을 횟수', { exact: true })
    const counts = page.getByLabel('쌍둥이에서 뽑을 횟수 (회)', { exact: true })
    const stored = () => page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')))
    expect((await buttons.count()) === 2, `buttons ${await buttons.count()}`)
    await buttons.nth(0).click()
    await buttons.nth(1).click()
    await page.getByText('2개 뽑기로 함').waitFor()
    // 첫 모집은 30회로, 둘째 모집은 평균만큼
    await plans.nth(0).selectOption('custom')
    await counts.nth(0).fill('30')
    await plans.nth(1).selectOption('average')
    let kept = await stored()
    expect(
      JSON.stringify(Object.entries(kept.plans).sort()) === JSON.stringify([['쌍둥이@2026-12-08T02:00:00Z', 30], ['쌍둥이@2026-12-12T02:00:00Z', 'average']].sort()),
      `stored plans ${JSON.stringify(kept.plans)}`,
    )
    await reopen(page)
    expect((await plans.nth(0).inputValue()) === 'custom' && (await counts.nth(0).inputValue()) === '30' && (await plans.nth(1).inputValue()) === 'average', 'the two plans were mixed up after a reload')
    // 첫 모집을 목표에서 빼면 그 횟수만 지워진다. 남은 목표(둘째 모집)는 평균만큼 그대로다
    await buttons.nth(0).click()
    await page.getByText('1개 뽑기로 함').waitFor()
    kept = await stored()
    expect(JSON.stringify(kept.plans) === JSON.stringify({ '쌍둥이@2026-12-12T02:00:00Z': 'average' }) && JSON.stringify(kept.chosen) === JSON.stringify(['쌍둥이@2026-12-12T02:00:00Z']), JSON.stringify(kept))
    expect((await plans.count()) === 1 && (await plans.first().inputValue()) === 'average', 'the remaining goal lost its plan')
    // 첫 모집을 다시 고르면 천장까지에서 시작한다 (둘째 모집의 "평균만큼"이 옮겨 붙지 않는다)
    await buttons.nth(0).click()
    await page.getByText('2개 뽑기로 함').waitFor()
    expect((await plans.nth(0).inputValue()) === 'ceiling' && (await plans.nth(1).inputValue()) === 'average', `plans after choosing again: ${await plans.nth(0).inputValue()} ${await plans.nth(1).inputValue()}`)
    await reopen(page)
    expect((await plans.nth(0).inputValue()) === 'ceiling' && (await plans.nth(1).inputValue()) === 'average', 'the plans were mixed up after the second reload')
    return JSON.stringify(kept.plans)
  },
  {},
  (route) => route.fulfill({ json: TWICE }),
)

await run('the balance chart rises with what gathers and falls where a goal spends, with the same numbers in a table', async (page) => {
  await open(page, { earn: false })
  await page.locator('.pyro-row').first().waitFor()
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  // 목표가 없을 때: 모이기만 한다. 모집이 끝나는 날마다 그날까지 모이는 양은 위의 수입 테스트에서 손으로 구한 수와 같다:
  // 12/8 330 · 12/22 2,750 · 1/5 6,820 · 1/19 9,880 · 2/9 16,455.
  // 2/2(62일): 55×62 + 주간 8번 960 + 총력전 2번 3,300 + 대결전 650(2/3 것은 아직) + 참가 임무 28일 280 + 이벤트 4개 5,360 = 13,960
  let table = await balanceTable(page)
  const plain = (date, gathered) => JSON.stringify(table[date]) === JSON.stringify([`${gathered}개`, '-', `${gathered}개`])
  expect(JSON.stringify(Object.keys(table)) === JSON.stringify(['오늘', '12월 8일 (화)', '12월 22일 (화)', '1월 5일 (화)', '1월 19일 (화)', '2월 2일 (화)', '2월 9일 (화)']), `table rows ${Object.keys(table)}`)
  expect(plain('오늘', '14,000'), `today ${table['오늘']}`)
  for (const [date, gathered] of [['12월 8일 (화)', '14,330'], ['12월 22일 (화)', '16,750'], ['1월 5일 (화)', '20,820'], ['1월 19일 (화)', '23,880'], ['2월 2일 (화)', '27,960'], ['2월 9일 (화)', '30,455']])
    expect(plain(date, gathered), `${date} without a goal: ${table[date]}`)
  const heads = (await page.locator('.pyro-balance-table thead th').allTextContents()).join(' | ')
  expect(heads === '모집이 끝나는 날 | 그날 가진 양 | 목표에 쓰는 양 | 남는 양', `table heads ${heads}`)
  expect((await page.locator('.pyro-balance').innerText()).includes('목표를 정하면 그 모집에 쓰는 만큼 줄어드는 것도 보여요'), 'the note without a goal')
  expect((await chartLabels(page)).length === 0 && (await page.locator('.pyro-chart circle.plan-dot').count()) === 0, 'marks without a goal')
  // 가로축은 한국 시간 날짜: 70일이 안 되면 두 주마다
  const axis = (await page.locator('.pyro-chart .plan-axis').allTextContents()).join(' ')
  expect(axis.includes('오늘') && axis.includes('12/15') && axis.includes('1/12') && axis.includes('1만') && !/NaN|undefined/.test(axis), `axis ${axis}`)

  // 호시노를 목표로: 1/5에 20,820개에서 14,400개를 쓰고 6,420개가 남는다. 그 뒤는 그만큼 낮게 이어진다
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  await choose(page, '호시노(임전)')
  table = await balanceTable(page)
  expect(JSON.stringify(table['1월 5일 (화)']) === JSON.stringify(['20,820개', '호시노(임전)에 14,400개', '6,420개']), `the goal's day ${table['1월 5일 (화)']}`)
  expect(plain('12월 22일 (화)', '16,750'), `before the goal ${table['12월 22일 (화)']}`)
  for (const [date, left] of [['1월 19일 (화)', '9,480'], ['2월 2일 (화)', '13,560'], ['2월 9일 (화)', '16,055']]) expect(plain(date, left), `${date} after the goal: ${table[date]}`)
  expect((await page.locator('.pyro-balance').innerText()).includes('목표로 정한 모집이 끝나는 날에 그 목표에 쓰는 만큼 줄어요'), 'the note with a goal')
  expect(JSON.stringify(await chartLabels(page)) === JSON.stringify(['✓ 호시노(임전)']) && (await page.locator('.pyro-chart circle.plan-dot').count()) === 1, `labels ${await chartLabels(page)}`)
  // 표의 수는 목표 칸·모집 줄의 수와 같다
  const mine = await goals(page)
  const seen = await rows(page)
  expect(mine['호시노(임전)'].includes('6,420개 남아요') && seen['호시노(임전)'].text.includes('모이는 청휘석 20,820개 / 천장까지 14,400개'), 'the table disagrees with the goal')

  // 키보드로 살펴본다: Home은 오늘, 방향키는 하루씩(하루에 55개), End는 마지막 날
  const chart = page.locator('.pyro-chart')
  await chart.focus()
  expect((await chartSays(page)) === '12월 1일 (화) 14,000개', `before any key: ${await chartSays(page)}`)
  // 처음 누른 방향키가 바로 다음 날로 간다 (오늘에 머물면 화면 낭독기가 아무 말도 하지 않는다)
  await page.keyboard.press('ArrowRight')
  expect((await chartSays(page)) === '12월 2일 (수) 14,055개', `the first key: ${await chartSays(page)}`)
  await page.keyboard.press('Home')
  expect((await chartSays(page)) === '12월 1일 (화) 14,000개', `home: ${await chartSays(page)}`)
  for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowRight')
  expect((await chartSays(page)) === '12월 4일 (금) 14,165개', `three days on: ${await chartSays(page)}`)
  let tip = (await chart.locator('.plan-tooltip').innerText()).replace(/\n/g, ' | ')
  expect(tip === '14,165개 | 12월 4일 (금)', `tooltip ${tip}`)
  expect((await chartLabels(page)).length === 0, 'the goal name should step aside while pointing')
  await page.keyboard.press('ArrowLeft')
  expect((await chartSays(page)) === '12월 3일 (목) 14,110개', `back a day: ${await chartSays(page)}`)
  // Page Up은 일곱 칸: 12/3에서 12/10으로. 9일 치 495 + 주간 120 + 12/8에 시작한 이벤트와 점검 보상 1,340 = 1,955
  await page.keyboard.press('PageUp')
  expect((await chartSays(page)) === '12월 10일 (목) 15,955개', `seven on: ${await chartSays(page)}`)
  // 위·아래 방향키도 한 칸: 12/9는 8일 치 440 + 120 + 1,340 = 1,900
  await page.keyboard.press('ArrowDown')
  expect((await chartSays(page)) === '12월 9일 (수) 15,900개', `one back: ${await chartSays(page)}`)
  // 모집이 끝나는 날(12/8)은 끝나는 때 하나만 있다: 표와 같은 14,330개 (같은 날짜에 다른 양이 또 나오지 않는다)
  await page.keyboard.press('ArrowLeft')
  expect((await chartSays(page)) === '12월 8일 (화) 14,330개', `the day a recruitment ends: ${await chartSays(page)}`)
  await page.keyboard.press('ArrowLeft')
  expect((await chartSays(page)) === '12월 7일 (월) 14,330개', `the day before: ${await chartSays(page)}`)
  await page.keyboard.press('ArrowUp')
  await page.keyboard.press('ArrowUp')
  await page.keyboard.press('ArrowUp')
  expect((await chartSays(page)) === '12월 10일 (목) 15,955개', `three on: ${await chartSays(page)}`)
  await page.keyboard.press('PageDown')
  expect((await chartSays(page)) === '12월 3일 (목) 14,110개', `seven back: ${await chartSays(page)}`)
  await page.keyboard.press('End')
  expect((await chartSays(page)) === '2월 9일 (화) 16,055개', `end: ${await chartSays(page)}`)
  // 목표에 쓰는 때까지 뒤로 간다
  for (let i = 0; i < 80 && !(await chartSays(page)).includes('써요'); i++) await page.keyboard.press('ArrowLeft')
  expect((await chartSays(page)) === '1월 5일 (화) 6,420개 · 20,820개에서 호시노(임전)에 14,400개 써요', `the goal's day: ${await chartSays(page)}`)
  tip = (await chart.locator('.plan-tooltip').innerText()).replace(/\n/g, ' | ')
  expect(tip === '6,420개 | 1월 5일 (화) | 20,820개에서 호시노(임전)에 14,400개 써요', `tooltip on the goal's day ${tip}`)
  await page.keyboard.press('Escape')
  expect((await chart.locator('.plan-tooltip').count()) === 0 && (await chartLabels(page)).length === 1, 'escape should put the chart back')

  // 마우스로 내려가는 자리 근처를 가리키면 그때를 보여 준다 (하루 간격의 점 사이에 끼어 있어도)
  const dot = await chart.locator('circle.plan-dot').boundingBox()
  await page.mouse.move(dot.x + dot.width / 2 + 3, dot.y - 30)
  tip = (await chart.locator('.plan-tooltip').innerText()).replace(/\n/g, ' | ')
  expect(tip.includes('20,820개에서 호시노(임전)에 14,400개 써요'), `hover near the drop: ${tip}`)
  const box = await chart.boundingBox()
  const tipBox = await chart.locator('.plan-tooltip').boundingBox()
  expect(tipBox.x >= box.x - 1 && tipBox.x + tipBox.width <= box.x + box.width + 1, `the tooltip leaves the chart: ${JSON.stringify(tipBox)} in ${JSON.stringify(box)}`)
  await page.mouse.move(5, 5)
  expect((await chart.locator('.plan-tooltip').count()) === 0, 'the tooltip should go away with the pointer')

  // 모자라는 목표: 가진 것이 0이면 6,820개로 68회 가운데 66회(티켓 10회 + 청휘석 56회 = 6,720개)를 뽑고 100개가 남는다
  await page.getByLabel('지금 가진 청휘석').fill('')
  await planOf(page, '호시노(임전)').selectOption('average')
  table = await balanceTable(page)
  expect(JSON.stringify(table['1월 5일 (화)']) === JSON.stringify(['6,820개', '호시노(임전)에 6,720개 (△ 68회 가운데 66회)', '100개']), `a short goal ${table['1월 5일 (화)']}`)
  expect(JSON.stringify(await chartLabels(page)) === JSON.stringify(['△ 호시노(임전)']), `label of a short goal ${await chartLabels(page)}`)
  await chart.focus()
  await page.keyboard.press('End')
  for (let i = 0; i < 80 && !(await chartSays(page)).includes('써요'); i++) await page.keyboard.press('ArrowLeft')
  expect((await chartSays(page)) === '1월 5일 (화) 100개 · 6,820개에서 호시노(임전)에 6,720개 써요 · △ 호시노(임전): 68회 가운데 66회까지 뽑아요', `a short goal read aloud: ${await chartSays(page)}`)
  await page.keyboard.press('Escape')
  await planOf(page, '호시노(임전)').selectOption('ceiling')
  await choose(page, '호시노(임전)')

  // 같은 날 끝나는 목표 둘: 세이아에 14,400개(16,750 → 2,350), 이어서 하스미는 0스택 200회 가운데 39회
  // (넘겨받은 티켓 10회, 청휘석 10회, 마일리지 170의 티켓 10회, 청휘석 9회 → 청휘석 19회 = 2,280개) → 70개
  await page.getByLabel('지금 가진 청휘석').fill('14000')
  await choose(page, '세이아(수영복)')
  await choose(page, '하스미(수영복)')
  table = await balanceTable(page)
  expect(
    JSON.stringify(table['12월 22일 (화)']) === JSON.stringify(['16,750개', '세이아(수영복)에 14,400개 · 하스미(수영복)에 2,280개 (△ 200회 가운데 39회)', '70개']),
    `two goals on a day ${table['12월 22일 (화)']}`,
  )
  // 그 뒤는 70개에서 다시 모인다: 1/5까지 4,070개
  expect(plain('1월 5일 (화)', '4,140'), `after both goals ${table['1월 5일 (화)']}`)
  expect(JSON.stringify(await chartLabels(page)) === JSON.stringify(['✓ 세이아(수영복)', '△ 하스미(수영복)']), `labels of two goals ${await chartLabels(page)}`)
  await chart.focus()
  await page.keyboard.press('Home')
  for (let i = 0; i < 80 && !(await chartSays(page)).includes('써요'); i++) await page.keyboard.press('ArrowRight')
  expect(
    (await chartSays(page)) === '12월 22일 (화) 70개 · 16,750개에서 세이아(수영복)에 14,400개, 하스미(수영복)에 2,280개 써요 · △ 하스미(수영복): 200회 가운데 39회까지 뽑아요',
    `two goals read aloud: ${await chartSays(page)}`,
  )
  await page.keyboard.press('Escape')
  // 목표가 셋을 넘으면 이름은 적지 않고 점만 찍는다 (가리키면 나온다)
  await choose(page, '세나(사복)')
  await choose(page, '칸나')
  expect((await chartLabels(page)).length === 0 && (await page.locator('.pyro-chart circle.plan-dot').count()) === 4, `four goals: labels ${await chartLabels(page)}`)
  expect(!/NaN|undefined|Infinity/.test(await page.locator('.pyro-balance').innerText()) && !/NaN/.test(await page.locator('.pyro-chart path.plan-line').getAttribute('d')), 'broken numbers in the chart')
  return JSON.stringify(table['12월 22일 (화)'])
})

for (const width of [375, 1280]) {
  await run(
    `${width}px: a goal's name on the chart sits by its own drop, or is left out`,
    async (page) => {
      await open(page, { earn: false })
      await page.locator('.pyro-row').first().waitFor()
      await page.getByLabel('지금 가진 청휘석').fill('30000')
      await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
      // 두 주 간격으로 끝나는 목표 둘 (12/22, 1/5). 둘 다 갈 수 있다 (위의 목표 테스트: 18,350개·3,220개 남음)
      await choose(page, '세이아(수영복)')
      await choose(page, '호시노(임전)')
      await page.getByText('2개 뽑기로 함').waitFor()
      const marks = await page.locator('.pyro-chart').evaluate((chart) => ({
        drops: [...chart.querySelectorAll('circle.plan-dot')].map((dot) => Number(dot.getAttribute('cx'))),
        labels: [...chart.querySelectorAll('.plan-label')].map((label) => {
          const box = label.getBBox()
          return { text: label.textContent, left: box.x, right: box.x + box.width, top: box.y, bottom: box.y + box.height }
        }),
        width: chart.getBoundingClientRect().width,
      }))
      const owner = { '✓ 세이아(수영복)': 0, '✓ 호시노(임전)': 1 }
      expect(marks.drops.length === 2 && marks.labels.every((label) => label.text in owner), `marks ${JSON.stringify(marks)}`)
      for (const label of marks.labels) {
        const own = marks.drops[owner[label.text]]
        const other = marks.drops[1 - owner[label.text]]
        // 이름은 자기 목표가 내려가는 자리 바로 옆에서 시작하거나 끝난다
        expect(Math.abs(label.left - own) <= 10 || Math.abs(label.right - own) <= 10, `"${label.text}" is not next to its drop: ${JSON.stringify(label)} drop ${own}`)
        // 다른 목표가 내려가는 자리를 넘지 않고, 그래프 밖으로 나가지 않는다
        expect(!(label.left < other && other < label.right), `"${label.text}" crosses the other drop: ${JSON.stringify(label)} other ${other}`)
        expect(label.left >= 0 && label.right <= marks.width + 1, `"${label.text}" leaves the chart: ${JSON.stringify(label)}`)
      }
      // 두 이름이 옆으로 겹치지 않는다 (겹치면 아래 것이 위 목표의 둘째 줄로 읽힌다)
      if (marks.labels.length === 2) expect(marks.labels[0].right <= marks.labels[1].left || marks.labels[1].right <= marks.labels[0].left, `the names overlap sideways: ${JSON.stringify(marks.labels)}`)
      // 넓은 화면에서는 둘 다 적고, 좁은 화면에서는 자리가 되는 것만 적는다 (못 적은 이름은 가리키면 나온다)
      expect(width >= 1280 ? marks.labels.length === 2 : marks.labels.length >= 1, `labels at ${width}px: ${marks.labels.map((label) => label.text)}`)
      await page.locator('.pyro-chart').focus()
      await page.keyboard.press('Home')
      for (let i = 0; i < 80 && !(await chartSays(page)).includes('써요'); i++) await page.keyboard.press('ArrowRight')
      expect((await chartSays(page)) === '12월 22일 (화) 18,350개 · 32,750개에서 세이아(수영복)에 14,400개 써요', `the first goal read aloud: ${await chartSays(page)}`)
      await page.keyboard.press('Escape')
      await page.screenshot({ path: out(`chart-names-${width}.png`), fullPage: false })
      return marks.labels.map((label) => label.text).join(' | ')
    },
    { viewport: { width, height: 900 } },
  )
}

/** 그래프의 가장자리: 그릴 날이 없는 일정, 한 주가 안 되는 일정, 같은 날 다른 때에 끝나는 모집 */
const oneBanner = (student, since, until) => ({
  checkedAt: NOW,
  stale: false,
  contents: [{ ...content('one', '모집 하나', since, until, true, [recruit('usual', student, since, until)]), type: 'pickup' }],
})

await run(
  'no chart when every recruitment has started and none has an end date',
  async (page) => {
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    // 모집은 보이지만 그릴 날이 없다: 제목과 표만 남지 않고 그래프 묶음이 통째로 없다
    expect((await page.locator('.pyro-row').count()) === 1 && (await page.locator('.pyro-balance').count()) === 0, `rows ${await page.locator('.pyro-row').count()} chart groups ${await page.locator('.pyro-balance').count()}`)
    return 'ok'
  },
  {},
  (route) => route.fulfill({ json: oneBanner('끝모름', '2026-11-24T02:00:00Z', null) }),
)

await run(
  'a schedule shorter than a week still names its last day on the chart',
  async (page) => {
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    await page.getByLabel('지금 가진 청휘석').fill('1000')
    const axis = (await page.locator('.pyro-chart .plan-axis').allTextContents()).join(' ')
    expect(axis.includes('오늘') && axis.includes('12/4'), `axis ${axis}`)
    // 12/4 낮 11시까지 이틀 치(23시간이 모자라 사흘은 아니다): 1,000 + 55×2 = 1,110
    const table = await balanceTable(page)
    expect(JSON.stringify(table) === JSON.stringify({ 오늘: ['1,000개', '-', '1,000개'], '12월 4일 (금)': ['1,110개', '-', '1,110개'] }), JSON.stringify(table))
    return axis
  },
  {},
  (route) => route.fulfill({ json: oneBanner('사흘', '2026-11-24T02:00:00Z', '2026-12-04T02:00:00Z') }),
)

await run(
  'two recruitments ending at different hours of one day are told apart by the hour',
  async (page) => {
    await open(page)
    await page.locator('.pyro-row').first().waitFor()
    await page.getByLabel('지금 가진 청휘석').fill('1000')
    const table = await balanceTable(page)
    // 12/22 낮 11시, 11시 30분, 오후 5시 (한국 시간): 날짜가 같아서 시각까지 적고, 정각이 아니면 분까지 적는다
    expect(JSON.stringify(Object.keys(table)) === JSON.stringify(['오늘', '12월 22일 (화) 오전 11시', '12월 22일 (화) 오전 11:30', '12월 22일 (화) 오후 5시']), `rows ${Object.keys(table)}`)
    const chart = page.locator('.pyro-chart')
    await chart.focus()
    await page.keyboard.press('End')
    expect((await chartSays(page)).startsWith('12월 22일 (화) 오후 5시 '), `the last stop: ${await chartSays(page)}`)
    await page.keyboard.press('ArrowLeft')
    expect((await chartSays(page)).startsWith('12월 22일 (화) 오전 11:30 '), `the stop before: ${await chartSays(page)}`)
    await page.keyboard.press('ArrowLeft')
    expect((await chartSays(page)).startsWith('12월 22일 (화) 오전 11시 '), `the first stop of that day: ${await chartSays(page)}`)
    await page.keyboard.press('ArrowLeft')
    expect((await chartSays(page)).startsWith('12월 21일 (월) ') && !(await chartSays(page)).includes('시 '), `a plain day: ${await chartSays(page)}`)
    return Object.keys(table).join(' | ')
  },
  {},
  (route) =>
    route.fulfill({
      json: {
        checkedAt: NOW,
        stale: false,
        contents: [
          { ...content('m1', '아침에 끝나는 모집', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z', true, [recruit('usual', '아침', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z')]), type: 'pickup' },
          { ...content('m2', '저녁에 끝나는 모집', '2026-12-08T02:00:00Z', '2026-12-22T08:00:00Z', true, [recruit('usual', '저녁', '2026-12-08T02:00:00Z', '2026-12-22T08:00:00Z')]), type: 'pickup' },
          { ...content('m3', '낮에 끝나는 모집', '2026-12-08T02:00:00Z', '2026-12-22T02:30:00Z', true, [recruit('usual', '낮', '2026-12-08T02:00:00Z', '2026-12-22T02:30:00Z')]), type: 'pickup' },
        ],
      },
    }),
)

/** 이름을 적을 자리가 까다로운 일정: 긴 이름의 목표(20일 뒤), 짧은 이름의 목표 둘(36일·37일 뒤), 70일 뒤까지 */
const NAMES = {
  checkedAt: NOW,
  stale: false,
  contents: [
    { ...content('n1', '모집 1', '2026-11-24T03:00:00Z', '2026-12-21T02:00:00Z', true, [recruit('usual', '가나다라마바사', '2026-11-24T03:00:00Z', '2026-12-21T02:00:00Z')]), type: 'pickup' },
    { ...content('n2', '모집 2', '2026-11-25T03:00:00Z', '2027-01-06T02:00:00Z', true, [recruit('usual', '하', '2026-11-25T03:00:00Z', '2027-01-06T02:00:00Z')]), type: 'pickup' },
    { ...content('n3', '모집 3', '2026-11-26T03:00:00Z', '2027-01-07T02:00:00Z', true, [recruit('usual', '차', '2026-11-26T03:00:00Z', '2027-01-07T02:00:00Z')]), type: 'pickup' },
    { ...content('n4', '모집 4', '2026-11-27T03:00:00Z', '2027-02-09T02:00:00Z', true, [recruit('usual', '마지막', '2026-11-27T03:00:00Z', '2027-02-09T02:00:00Z')]), type: 'pickup' },
  ],
}

await run(
  'a name is never put where it reads as an earlier goal\'s, and stacked names stay above the axis',
  async (page) => {
    await open(page, { earn: false })
    await page.locator('.pyro-row').first().waitFor()
    await page.getByLabel('지금 가진 청휘석').fill('30000')
    for (const student of ['가나다라마바사', '하', '차']) await choose(page, student)
    await page.getByText('3개 뽑기로 함').waitFor()
    const read = () =>
      page.locator('.pyro-chart').evaluate((chart) => ({
        drops: [...chart.querySelectorAll('circle.plan-dot')].map((dot) => Number(dot.getAttribute('cx'))),
        zero: Number(chart.querySelector('line.plan-grid').getAttribute('y1')),
        labels: [...chart.querySelectorAll('.plan-label')].map((label) => {
          const box = label.getBBox()
          return { text: label.textContent, anchor: label.getAttribute('text-anchor'), left: box.x, right: box.x + box.width, bottom: box.y + box.height }
        }),
      }))
    const marks = await read()
    const named = (student) => marks.labels.find((label) => label.text.endsWith(` ${student}`))
    expect(marks.drops.length === 3, `drops ${JSON.stringify(marks.drops)}`)
    // 긴 이름은 오른쪽에도(다음 목표가 내려가는 자리에 걸린다) 왼쪽에도(세로축에 걸린다) 자리가 없어서 적지 않는다.
    // 그러면 "하"는 왼쪽에 적을 수 있어도 적지 않는다: 긴 이름 목표의 바로 오른쪽이라 그 목표의 이름으로 읽힌다
    expect(named('가나다라마바사') === undefined, `the long name should not fit: ${JSON.stringify(marks.labels)}`)
    expect(named('하') === undefined, `"하" reads as the first goal's name: ${JSON.stringify(marks.labels)}`)
    // 마지막 목표는 내려가는 자리의 오른쪽에서 시작한다
    expect(named('차')?.anchor === 'start' && Math.abs(named('차').left - marks.drops[2]) <= 10, `"차": ${JSON.stringify(named('차'))} drop ${marks.drops[2]}`)

    return JSON.stringify(marks.labels.map((label) => label.text))
  },
  { viewport: { width: 375, height: 900 } },
  (route) => route.fulfill({ json: NAMES }),
)

await run('three goals ending on one day with little saved: their names stay above the axis', async (page) => {
  await open(page, { earn: false })
  await page.locator('.pyro-row').first().waitFor()
  // 가진 것 0개: 12/22에 2,750개에서 세 목표가 다 쓴다. 그 뒤로 16,455개까지 모이므로 12/22의 자리는 그래프 아래쪽이다
  for (const student of ['세이아(수영복)', '하스미(수영복)', '카스미(수영복)']) await choose(page, student)
  await page.getByText('3개 뽑기로 함').waitFor()
  const marks = await page.locator('.pyro-chart').evaluate((chart) => ({
    zero: Number(chart.querySelector('line.plan-grid').getAttribute('y1')),
    labels: [...chart.querySelectorAll('.plan-label')].map((label) => {
      const box = label.getBBox()
      return { text: label.textContent, top: box.y, bottom: box.y + box.height }
    }),
  }))
  expect(marks.labels.length === 3, `labels ${JSON.stringify(marks.labels)}`)
  for (const label of marks.labels) expect(label.bottom <= marks.zero + 1 && label.top >= 0, `"${label.text}" leaves the plot: ${JSON.stringify(label)} zero line ${marks.zero}`)
  // 줄끼리 겹치지 않는다
  const tops = marks.labels.map((label) => label.top).sort((a, b) => a - b)
  expect(tops[1] - tops[0] >= 14 && tops[2] - tops[1] >= 14, `lines overlap: ${tops}`)
  return JSON.stringify(marks.labels.map((label) => label.text))
})

await run(
  'a recruitment listed with an end more than two years away counts as open-ended, so rows and chart agree',
  async (page) => {
    await open(page, { earn: false })
    await page.locator('.pyro-row').first().waitFor()
    await page.getByLabel('지금 가진 청휘석').fill('30000')
    await choose(page, '긴모집')
    await choose(page, '가까운학생')
    await page.getByText('2개 뽑기로 함').waitFor()
    // 긴 모집(내일 시작, 2029년까지)은 끝나는 날을 모르는 것으로 본다: 시작하는 날(12/2)에 그때까지 모인 것으로 뽑는다.
    // 12/2 낮 11시(23시간 뒤라 하루 치가 아직 없다): 30,000개. 일반 150스택에서 50회(마일리지 70에 못 미쳐 티켓 없음) 6,000개 → 24,000개
    // 12/30(28일 23시간): 55×28 + 주간 4번 480 + 14일마다 이은 이벤트 2개 2,680 + 참가 임무 14일 140(15일 뒤 끝나는 종합전술시험 7일, 30일 뒤 받는 총력전 7일)
    //  = 4,840 → 30,000 + 4,840 − 6,000 = 28,840개. 0스택에서 200회, 마일리지 티켓 40회를 빼고 160회 19,200개 → 9,640개
    const table = await balanceTable(page)
    expect(
      JSON.stringify(table) ===
        JSON.stringify({ 오늘: ['30,000개', '-', '30,000개'], '12월 2일 (수)': ['30,000개', '긴모집에 6,000개', '24,000개'], '12월 30일 (수)': ['28,840개', '가까운학생에 19,200개', '9,640개'] }),
      JSON.stringify(table),
    )
    const seen = await rows(page)
    expect(seen['가까운학생'].text.includes('모이는 청휘석 28,840개 / 천장까지 19,200개') && seen['가까운학생'].text.includes('9,640개 남아요'), seen['가까운학생'].text)
    expect(seen['긴모집'].text.includes('모이는 청휘석 30,000개 / 천장까지 6,000개'), seen['긴모집'].text)
    // 먼 날짜는 화면 어디에도 적지 않는다
    expect(!/2029|2028/.test(await page.locator('main').innerText()), 'the far date is shown')
    return JSON.stringify(table)
  },
  {},
  (route) =>
    route.fulfill({
      json: {
        checkedAt: NOW,
        stale: false,
        contents: [
          { ...content('long', '늘 열린 모집', '2026-12-02T02:00:00Z', '2029-02-09T02:00:00Z', true, [recruit('usual', '긴모집', '2026-12-02T02:00:00Z', '2029-02-09T02:00:00Z')]), type: 'pickup' },
          { ...content('near', '가까운 모집', '2026-12-16T02:00:00Z', '2026-12-30T02:00:00Z', true, [recruit('usual', '가까운학생', '2026-12-16T02:00:00Z', '2026-12-30T02:00:00Z')]), type: 'pickup' },
        ],
      },
    }),
)

await run(
  'a goal that has started with no end date spends today: the table has one row for today',
  async (page) => {
    await open(page, { earn: false })
    await page.locator('.pyro-row').first().waitFor()
    await page.getByLabel('지금 가진 청휘석').fill('30000')
    await choose(page, '끝모름')
    // 이미 시작했고 끝나는 날을 모르는 목표는 오늘 가진 것으로 뽑는다: 일반 150스택에서 50회(마일리지 10에서 60까지라 티켓 없음) 6,000개
    const table = await balanceTable(page)
    expect(JSON.stringify(Object.keys(table)) === JSON.stringify(['오늘', '12월 22일 (화)']), `rows ${Object.keys(table)}`)
    expect(JSON.stringify(table['오늘']) === JSON.stringify(['30,000개', '끝모름에 6,000개', '24,000개']), `today ${table['오늘']}`)
    expect((await chartSays(page)) === '12월 1일 (화) 24,000개 · 30,000개에서 끝모름에 6,000개 써요', `today read aloud: ${await chartSays(page)}`)
    return JSON.stringify(table['오늘'])
  },
  {},
  (route) =>
    route.fulfill({
      json: {
        checkedAt: NOW,
        stale: false,
        contents: [
          { ...content('open', '끝을 모르는 모집', '2026-11-24T02:00:00Z', null, true, [recruit('usual', '끝모름', '2026-11-24T02:00:00Z', null)]), type: 'pickup' },
          { ...content('next', '다음 모집', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z', true, [recruit('usual', '다음학생', '2026-12-08T02:00:00Z', '2026-12-22T02:00:00Z')]), type: 'pickup' },
        ],
      },
    }),
)

await run('what was typed and chosen is kept in this browser only', async (page) => {
  const sent = []
  page.on('request', (request) => {
    if (request.url().includes('/api/') && request.method() !== 'GET') sent.push(request.url())
  })
  await open(page)
  await page.getByLabel('지금 가진 청휘석').fill('24000')
  await page.getByLabel('모집 티켓 (횟수)').fill('10')
  await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).click()
  await page.getByRole('button', { name: /^실버 1/ }).click()
  await page.getByLabel('전술 대회', { exact: true }).fill('35')
  await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).click()
  await page.getByRole('button', { name: /뒤 일정 더 보기/ }).click()
  await choose(page, '츠무기')
  await planOf(page, '츠무기').selectOption('average')
  await reopen(page)
  expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '24000', 'pyroxene was not kept')
  expect((await planOf(page, '츠무기').inputValue()) === 'average', 'the plan for the goal was not kept')
  expect((await page.getByLabel('모집 티켓 (횟수)').inputValue()) === '10', 'tickets were not kept')
  expect((await page.getByRole('button', { name: /^하프 월간 청휘석 패키지/ }).getAttribute('aria-pressed')) === 'true', 'the pack was not kept')
  expect((await page.getByLabel('총력전', { exact: true }).inputValue()) === '1450' && (await page.getByRole('button', { name: /^실버 1/ }).getAttribute('aria-pressed')) === 'true', 'the tier was not kept')
  expect((await page.getByLabel('전술 대회', { exact: true }).inputValue()) === '35', 'the tactical challenge number was not kept')
  expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'false', 'the ticket choice was not kept')
  // 고른 모집이 뒤쪽 기간에 있으면 거기까지는 펼쳐 둔다
  const seen = await rows(page)
  expect(seen['츠무기']?.chosen === true, `the chosen recruitment is not shown: ${Object.keys(seen)}`)
  expect(sent.length === 0, `sent to the server: ${sent}`)
  const stored = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')))
  expect(stored.pyroxene === 24000 && stored.packs.half === true && stored.packs.monthly === false && stored.chosen.length === 1, JSON.stringify(stored))
  expect(stored.income.raid === 1450 && stored.income.arena === 35 && stored.income.elimTicket === false && stored.income.daily === 20, JSON.stringify(stored.income))
  expect(stored.income.attendance === 150 && stored.income.join === 10 && stored.income.event === 900 && stored.income.maintenance === 440 && stored.v === 2, JSON.stringify(stored))
  expect(JSON.stringify(stored.plans) === JSON.stringify({ '츠무기@2027-01-19T02:00:00Z': 'average' }), JSON.stringify(stored.plans))
  // 이상한 저장값으로도 열린다: 넘치는 값은 범위 안으로, 못 읽는 값은 기본값으로
  await page.evaluate(() =>
    localStorage.setItem(
      'warpluck.bluearchive.plan.v1',
      '{"pyroxene":"많이","tickets":-5,"income":{"daily":1e99,"weekly":"x","raid":-3,"elim":null,"elimTicket":"no","event":[540],"attendance":{},"join":"10","maintenance":true},"packs":7,"chosen":[1,null,{},"안나@2026-12-22T02:00:00Z","에리나@2027-01-05T02:00:00Z","세나(사복)@2026-11-24T02:00:00Z"],"plans":{"안나@2026-12-22T02:00:00Z":"many","에리나@2027-01-05T02:00:00Z":1e9,"세나(사복)@2026-11-24T02:00:00Z":-5,"없는학생@2026-12-22T02:00:00Z":7,"x":null,"안나":3}}',
    ),
  )
  await reopen(page)
  // 목표 계획의 이상한 값: 못 읽는 것은 천장까지로, 너무 큰 수는 천장까지 남은 횟수로, 0보다 작은 수는 1회로
  expect((await planOf(page, '안나').inputValue()) === 'ceiling', `a broken plan: ${await planOf(page, '안나').inputValue()}`)
  // (에리나의 천장까지 남은 횟수는 앞의 목표들에 따라 달라지므로, 고르는 칸에 적힌 "천장까지 (N회 · 확정)"과 견준다)
  const ceiling = /천장까지 \((\d+)회 · 확정\)/.exec(await planOf(page, '에리나').locator('option').first().innerText())?.[1]
  const huge = await page.getByLabel('에리나에서 뽑을 횟수 (회)', { exact: true }).inputValue()
  expect((await planOf(page, '에리나').inputValue()) === 'custom' && ceiling !== undefined && huge === ceiling, `a huge plan should stop at the ceiling: ${huge} of ${ceiling}`)
  expect((await page.getByLabel('세나(사복)에서 뽑을 횟수 (회)', { exact: true }).inputValue()) === '1', 'a negative plan should become one pull')
  const field = (label) => page.getByLabel(label, { exact: true })
  expect((await field('일일 임무').inputValue()) === '99999' && (await field('주간 임무').inputValue()) === '120', 'broken daily or weekly')
  expect((await field('총력전').inputValue()) === '' && (await field('대결전').inputValue()) === '650' && (await field('이벤트').inputValue()) === '900', 'broken raid numbers')
  expect((await field('출석').inputValue()) === '150' && (await field('참가 임무').inputValue()) === '10' && (await field('점검 보상').inputValue()) === '440', 'broken new fields')
  expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'true', 'a broken ticket value should fall back to on')
  expect(!/NaN|undefined|Infinity/.test(await page.locator('main').innerText()), 'broken text')
  // 예전 저장값(한 달 수입 한 칸)과 수입 칸이 아예 다른 모양인 값: 항목은 기본값으로 시작하고 나머지는 그대로
  for (const income of ['', ',"income":7', ',"income":null', ',"income":[1,2]']) {
    await page.evaluate((extra) => localStorage.setItem('warpluck.bluearchive.plan.v1', `{"pyroxene":5000,"tickets":20,"monthly":13000${extra},"packs":{"half":true},"chosen":[]}`), income)
    await reopen(page)
    const top = await summary(page)
    expect(top['한 달에 모으는 양'].startsWith('약 8,300개'), `old settings (${income}): ${top['한 달에 모으는 양']}`)
    expect((await page.getByLabel('지금 가진 청휘석').inputValue()) === '5000' && (await page.getByLabel('모집 티켓 (횟수)').inputValue()) === '20', 'old settings lost what I have')
  }
  // 바로 전 버전의 저장값(출석·참가 임무·점검 보상 칸이 없고 판 표시도 없다): 적어 둔 값은 그대로, 없는 칸은 기본값으로.
  // 그때 기본값이던 이벤트 540은 새 기본값 900으로 올리고, "그 밖에"는 비운다 (출석·점검 보상을 거기에 적으라고 했었다: 이제 두 번 세게 된다)
  const previous = (event, v) =>
    `{"pyroxene":5000,"tickets":0,"income":{"daily":20,"weekly":120,"arena":30,"raid":1850,"elim":650,"elimTicket":false,"event":${event},"extra":300},"packs":{},"chosen":[]${v}}`
  for (const [saved, event, extra] of [
    [previous(540, ''), '900', ''],
    // 이벤트를 다른 수로 고쳐 둔 사람의 값은 그대로 둔다
    [previous(700, ''), '700', ''],
    // 지금 판에서 적은 값은 540이든 "그 밖에"든 그대로 둔다
    [previous(540, ',"v":2'), '540', '300'],
  ]) {
    await page.evaluate((value) => localStorage.setItem('warpluck.bluearchive.plan.v1', value), saved)
    await reopen(page)
    for (const [label, value] of [['전술 대회', '30'], ['총력전', '1850'], ['이벤트', event], ['그 밖에', extra], ['출석', '150'], ['참가 임무', '10'], ['점검 보상', '440']])
      expect((await field(label).inputValue()) === value, `previous version (${saved.slice(-30)}): ${label} is ${await field(label).inputValue()}`)
    expect((await page.getByRole('button', { name: '10회 모집 티켓도 받아요' }).getAttribute('aria-pressed')) === 'false', 'previous version: the ticket choice')
  }
  return JSON.stringify(stored)
})

await run('a chosen recruitment stays chosen when its predicted date moves, and old names still work', async (page, context) => {
  // 예전 방식으로 기억된 것(학생 번호@시작하는 때)과 이름으로 기억된 것
  await page.addInitScript(() => {
    if (!localStorage.getItem('warpluck.bluearchive.plan.v1'))
      localStorage.setItem(
        'warpluck.bluearchive.plan.v1',
        JSON.stringify({
          pyroxene: 12000,
          tickets: 0,
          packs: {},
          chosen: ['10123@2026-12-08T02:00:00Z', '안나@2026-12-22T02:00:00Z', '사라진학생@2026-12-22T02:00:00Z'],
          // 뽑을 횟수도 "학생@시작하는 때"로 기억한다: 날짜가 이틀 밀려도 따라가고, 사라진 모집 것은 정리된다
          plans: { '안나@2026-12-22T02:00:00Z': 'average', '사라진학생@2026-12-22T02:00:00Z': 20 },
          v: 2,
        }),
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
  expect((await planOf(page, '안나').inputValue()) === 'average' && (await planOf(page, '세이아(수영복)').inputValue()) === 'ceiling', 'the plan did not follow the moved date')
  // 뽑을 횟수만 바꿔도 고른 모집까지 지금 일정의 이름으로 다시 적는다 (고른 것과 횟수가 서로 다른 이름으로 남으면,
  // 날짜가 더 밀렸을 때 목표에서는 빠졌는데 횟수만 남아 있다가 다른 모집에 붙는다). 사라진 모집 것은 둘 다 정리한다
  await planOf(page, '세이아(수영복)').selectOption('custom')
  const renamed = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')))
  expect(JSON.stringify([...renamed.chosen].sort()) === JSON.stringify(['세이아(수영복)@2026-12-08T02:00:00Z', '안나@2026-12-24T02:00:00Z'].sort()), `chosen after changing a plan ${JSON.stringify(renamed.chosen)}`)
  expect(
    JSON.stringify(Object.entries(renamed.plans).sort()) === JSON.stringify([['세이아(수영복)@2026-12-08T02:00:00Z', 100], ['안나@2026-12-24T02:00:00Z', 'average']].sort()),
    `plans after changing a plan ${JSON.stringify(renamed.plans)}`,
  )
  await planOf(page, '세이아(수영복)').selectOption('ceiling')
  // 하나를 더 고르면 지금 일정의 이름으로 다시 적고, 사라진 모집은 정리한다
  await choose(page, '카스미(수영복)')
  const plans = await page.evaluate(() => JSON.parse(localStorage.getItem('warpluck.bluearchive.plan.v1')).plans)
  expect(JSON.stringify(plans) === JSON.stringify({ '안나@2026-12-24T02:00:00Z': 'average' }), `stored plans ${JSON.stringify(plans)}`)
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
    // 일정이 없으면 총력전·대결전·종합전술시험은 30일에 한 번, 이벤트는 14일에 한 번으로 어림한다:
    // 1,200 + 514.3 + 출석 450 + 1,650 + 650 + 참가 임무 140 + 1,340×30/14 = 7,475.7
    let top = await summary(page)
    expect(top['한 달에 모으는 양'].startsWith('약 7,480개') && top['천장 한 번 (200스택)'].includes('약 67일'), JSON.stringify(top))
    await page.getByLabel('일일 임무', { exact: true }).fill('100')
    top = await summary(page)
    expect(top['한 달에 모으는 양'].startsWith('약 9,880개') && top['천장 한 번 (200스택)'].includes('약 52일'), JSON.stringify(top))
    expect((await page.locator('.pyro-row').count()) === 0, 'rows without a schedule')
    expect((await page.locator('.pyro-balance').count()) === 0, 'a chart without a schedule')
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
    // 2/9까지 69일: 55×69 + 주간 9번 1,080 + 총력전 30일마다 2번 3,300 + 대결전 2번 1,300 + 이벤트 14일마다 4개 5,360
    //  + 참가 임무 31일 310 = 15,145. 참가 임무: 총력전 2번(7일씩), 종합전술시험은 총력전과 겹치지 않게 15일 어긋나게 이어서
    //  12/16·1/15에 끝나는 2번(7일씩)과 2/14에 끝나는 시즌의 첫 사흘.
    // 대결전 티켓 2장 → 50회 가운데 20회
    expect(seen['먼학생'].text.includes('모이는 청휘석 15,145개 / 천장까지 3,600개') && seen['먼학생'].text.includes('그중 티켓 20회'), seen['먼학생'].text)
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
    // 모집 1 (12/22 끝, 20일): 55×20 + 주간 240 + 총력전 1,650(끝나는 바로 그때) + 이벤트 1개 1,340 + 참가 임무 12일 120 = 4,450. 대결전은 티켓만.
    // 참가 임무: 총력전 12/14~12/20(7일)과 15일 어긋나게 이은 종합전술시험 12/9~12/15(7일)이 이틀 겹친다. 겹친 날은 한 번만 세서 12일
    expect(seen['경계학생'].text.includes('모이는 청휘석 4,450개 / 천장까지 4,800개') && seen['경계학생'].text.includes('그중 티켓 10회'), seen['경계학생'].text)
    expect(seen['경계학생'].text.includes('그때까지 총력전 1번 · 대결전 1번 · 이벤트 1개'), seen['경계학생'].text)
    // 모집 2 (1/22 04시, 51일): 2,805 + 주간 7번 840 + 총력전 2번(하나뿐이라 30일 뒤 1/21로 잇는다) 3,300
    //  + 30일 뒤로 이은 대결전 650 + 참가 임무 24일(12월의 12일 + 같은 식으로 1/8~1/19의 12일) 240
    //  + 이벤트 4개(12/10, 12/22, 그 뒤 평균 간격 10.5일로 1/1, 1/12) 5,360 = 13,195.
    // 진행 중이던 대결전의 티켓은 기한이 끝나는 바로 그때라 아직 쓸 수 있다 → 티켓 2장
    expect(seen['기한안'].text.includes('모이는 청휘석 13,195개 / 천장까지 3,600개') && seen['기한안'].text.includes('그중 티켓 20회'), seen['기한안'].text)
    expect(seen['기한안'].text.includes('그때까지 총력전 2번 · 대결전 2번 · 이벤트 4개'), seen['기한안'].text)
    // 모집 3 (하루 뒤, 52일): 2,860 + 840 + 3,300 + 650 + 240 + 이벤트 5개(1/22 낮에 하나 더) 6,700 = 14,590. 첫 티켓은 기한이 지났다 → 1장
    expect(seen['기한밖'].text.includes('모이는 청휘석 14,590개 / 천장까지 4,800개') && seen['기한밖'].text.includes('그중 티켓 10회'), seen['기한밖'].text)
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
    // 그래프는 2년 뒤까지만 그린다: 선이 깨지지 않고 가로축 글이 겹치지 않는다
    const far = await page.locator('.pyro-chart').evaluate((chart) => {
      const texts = [...chart.querySelectorAll('.plan-axis')].filter((text) => text.getAttribute('text-anchor') !== 'end').map((text) => text.getBoundingClientRect())
      return {
        line: chart.querySelector('path.plan-line').getAttribute('d'),
        overlap: texts.some((a, i) => texts.some((b, j) => i < j && a.left < b.right && b.left < a.right)),
        ticks: texts.length,
      }
    })
    expect(!/NaN|Infinity/.test(far.line) && !far.overlap && far.ticks >= 3 && far.ticks <= 20, `far chart: ticks ${far.ticks} overlap ${far.overlap}`)
    // 2년 넘게 먼 모집은 그래프와 표에 넣지 않는다 (모이는 양을 그 앞까지만 세므로 넣으면 수가 어긋난다): 가까운 모집이 끝나는 12/22까지만.
    // 표의 수는 그 모집 줄에 적힌 "모이는 청휘석"과 같아야 한다
    let farTable = await balanceTable(page)
    expect(JSON.stringify(Object.keys(farTable)) === JSON.stringify(['오늘', '12월 22일 (화)']) && !/NaN|Invalid|-\d/.test(JSON.stringify(farTable)), `far table ${JSON.stringify(farTable)}`)
    const nearRow = seen['가까운학생'].text
    expect(nearRow.includes(`모이는 청휘석 ${farTable['12월 22일 (화)'][0]}`), `the table and the row disagree: ${farTable['12월 22일 (화)']} / ${nearRow}`)
    // 먼 모집을 목표로 골라도 마찬가지다: 그래프에는 그 목표가 없고, 0 아래로 내려가지 않는다
    await choose(page, '먼미래')
    farTable = await balanceTable(page)
    expect(JSON.stringify(Object.keys(farTable)) === JSON.stringify(['오늘', '12월 22일 (화)']) && !/NaN|Invalid|-\d/.test(JSON.stringify(farTable)), `far table with a far goal ${JSON.stringify(farTable)}`)
    expect((await page.locator('.pyro-chart circle.plan-dot').count()) === 0 && farTable['12월 22일 (화)'][1] === '-', `a far goal in the chart: ${JSON.stringify(farTable)}`)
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
    expect((await page.locator('.pyro-balance').count()) === 0, 'a chart without recruitments')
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
      // 그래프의 표도 펼치고, 그래프에서 한 곳을 가리킨 채로 본다
      await balanceTable(page)
      if (options.hasTouch) {
        // 손가락으로 누르면 손을 뗀 뒤에도 그날의 글이 남고(읽을 수 있게), 다른 곳을 누르면 지워진다
        const box = await page.locator('.pyro-chart').boundingBox()
        await page.touchscreen.tap(box.x + box.width * 0.6, box.y + box.height / 2)
        await page.waitForTimeout(200)
        expect((await page.locator('.pyro-chart .plan-tooltip').count()) === 1, 'the tooltip went away when the finger lifted')
        const title = await page.locator('#pyro-title').boundingBox()
        await page.touchscreen.tap(title.x + 5, title.y + 5)
        await page.waitForTimeout(200)
        expect((await page.locator('.pyro-chart .plan-tooltip').count()) === 0, 'the tooltip stayed after tapping elsewhere')
        // 그래프를 누른 채 위로 밀어 화면을 넘기면(누른 것이 아니다) 글이 남지 않는다
        const touch = await page.context().newCDPSession(page)
        const from = await page.locator('.pyro-chart').boundingBox()
        const point = { x: Math.round(from.x + from.width * 0.5), y: Math.round(from.y + from.height / 2) }
        const before = await page.evaluate(() => scrollY)
        await touch.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [point] })
        for (let step = 1; step <= 8; step++) await touch.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: point.x, y: point.y - step * 12 }] })
        await touch.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] })
        await page.waitForTimeout(300)
        expect((await page.evaluate(() => scrollY)) > before, 'the page did not scroll by the swipe')
        expect((await page.locator('.pyro-chart .plan-tooltip').count()) === 0, 'the tooltip stuck after a swipe that started on the chart')
      }
      await page.locator('.pyro-chart').focus()
      await page.keyboard.press('End')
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
