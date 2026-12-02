// 메이플스토리 메소 계획 화면 테스트. 쓰는 법: node tests/meso.mjs <base>
// 기대값은 앱 코드가 아니라 손으로 구한 값이다 (식을 주석에 적었다). 결정 값은 넥슨 업데이트 공지의 표에서 옮겨 적었다.
import { createRequire } from 'node:module'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
const { chromium } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const shot = (name) => new URL(`../out/meso-${name}.png`, import.meta.url).pathname
const KEY = 'warpluck.maplestory.meso.v1'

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

const open = async (page, saved) => {
  if (saved !== undefined) await page.addInitScript(([key, value]) => localStorage.setItem(key, value), [KEY, typeof saved === 'string' ? saved : JSON.stringify(saved)])
  await page.goto(`${BASE}/#maplestory/meso`, { waitUntil: 'networkidle' })
  await page.locator('.meso .plan-hero-value').waitFor()
}
const hero = (page) => page.locator('.meso .plan-hero-value').innerText()
/** 결과의 작은 숫자들: { '파는 결정': '3개…', … } */
const stats = (page) =>
  page.evaluate(() =>
    Object.fromEntries(
      [...document.querySelectorAll('.meso .stats div')].map((box) => {
        // 덧붙인 작은 글(.sub)은 빼고 읽는다
        const value = box.querySelector('dd').cloneNode(true)
        value.querySelectorAll('.sub').forEach((el) => el.remove())
        return [box.querySelector('dt').textContent, value.textContent]
      }),
    ),
  )
const SHORT = { week: '주간', month: '월간', day: '일일' }
/** 펼쳐 둔 캐릭터의 보스 한 줄 (자쿰처럼 주간과 일일에 다 있는 보스가 있어서 묶음의 이름에 주기가 붙는다) */
const boss = (page, period, name) => page.getByRole('group', { name: `${SHORT[period]} ${name}`, exact: true })
const pick = (page, period, name, tier) =>
  boss(page, period, name)
    .getByRole('button', { name: new RegExp(`^${tier}`) })
    .click()
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
}
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
/** 저장값 모양의 캐릭터 */
const character = (id, picks, name = '') => ({ id, name, picks: Object.fromEntries(picks.map(([key, tier, party = 1, days = 7]) => [key, { tier, party, days }])) })
/** 값이 싼 주간 보스 14마리 (메소): 합 182,130,000. 가장 싼 둘(자쿰 4,040,000, 반반 또는 블러디퀸 4,070,000)을 빼면 174,020,000 */
const FOURTEEN = [
  ['자쿰:week', '카오스'], // 4,040,000
  ['파풀라투스:week', '카오스'], // 6,550,000
  ['피에르:week', '카오스'], // 4,080,000
  ['반반:week', '카오스'], // 4,070,000
  ['블러디퀸:week', '카오스'], // 4,070,000
  ['벨룸:week', '카오스'], // 4,640,000
  ['매그너스:week', '하드'], // 4,280,000
  ['스우:week', '노멀'], // 8,350,000
  ['데미안:week', '노멀'], // 8,750,000
  ['가디언 엔젤 슬라임:week', '노멀'], // 12,700,000
  ['루시드:week', '이지'], // 14,900,000
  ['윌:week', '이지'], // 16,100,000
  ['더스크:week', '노멀'], // 22,000,000
  ['진 힐라:week', '노멀'], // 67,600,000
]

await run('opens empty, and adding bosses adds up (hand-calculated)', async (page) => {
  await open(page)
  expect((await page.locator('h1').innerText()) === '메소 계획', 'heading')
  expect((await page.title()) === '메소 계획 · 메이플 | 워프럭', await page.title())
  expect((await page.locator('.site-nav [aria-current="page"]').innerText()).includes('메소 계획'), 'menu not active')
  expect((await hero(page)) === '0', await hero(page))
  expect((await page.getByText('보스를 도는 캐릭터를 더해 주세요').count()) === 1, 'no hint for the empty plan')
  // 열기만 해서는 이 브라우저에 아무것도 남기지 않는다
  expect((await page.evaluate((key) => localStorage.getItem(key), KEY)) === null, 'saved without any change')
  await page.getByRole('button', { name: '캐릭터 추가' }).click()
  // 스우 하드 48,900,000 + 데미안 하드 46,400,000 = 95,300,000
  await pick(page, 'week', '스우', '하드')
  await pick(page, 'week', '데미안', '하드')
  expect((await hero(page)) === '9,530만', await hero(page))
  // 선택받은 세렌 노멀 167,000,000을 셋이서: 55,666,666 (버림) → 150,966,666
  await pick(page, 'week', '선택받은 세렌', '노멀')
  await page.getByLabel('캐릭터 1 주간 선택받은 세렌 파티원 수').selectOption('3')
  expect((await hero(page)) === '1억 5,097만', await hero(page))
  expect((await boss(page, 'week', '선택받은 세렌').locator('xpath=..').locator('.meso-boss-value').innerText()) === '5,566만 6,666', 'party share')
  let s = await stats(page)
  expect(s['파는 결정'] === '3개' && s['월간 보스 (한 달에 한 번)'] === '0', JSON.stringify(s))
  // 월간: 검은 마법사 하드 465,000,000 → 주간 수입은 그대로, 4주 동안 = 4 × 150,966,666 + 465,000,000 = 1,068,866,664
  await pick(page, 'month', '검은 마법사', '하드')
  s = await stats(page)
  expect((await hero(page)) === '1억 5,097만' && s['월간 보스 (한 달에 한 번)'] === '4억 6,500만' && s['4주 동안'] === '10억 6,887만' && s['파는 결정'] === '3개', JSON.stringify(s))
  // 일일: 시그너스 노멀 1,360,000을 일주일에 5일 → +6,800,000 = 157,766,666, 결정 3 + 5 = 8개
  await pick(page, 'day', '시그너스', '노멀')
  await page.getByLabel('캐릭터 1 일일 시그너스 일주일에 며칠').selectOption('5')
  s = await stats(page)
  expect((await hero(page)) === '1억 5,777만' && s['파는 결정'] === '8개', `${await hero(page)} ${JSON.stringify(s)}`)
  // 고른 난이도를 다시 누르면 빠진다: 데미안 46,400,000을 빼면 111,366,666
  await pick(page, 'week', '데미안', '하드')
  expect((await hero(page)) === '1억 1,137만', await hero(page))
  expect((await boss(page, 'week', '데미안').getByRole('button', { pressed: true }).count()) === 0, 'still pressed')
  // 줄의 요약: 주간 보스 2마리 (스우, 세렌)
  expect((await page.locator('.meso-character-sum').innerText()) === '일주일에 1억 1,137만 · 주간 보스 2/12', await page.locator('.meso-character-sum').innerText())
  await page.screenshot({ path: shot('one'), fullPage: true })
})

await run('a price the notices never stated is typed in by hand', async (page) => {
  await open(page, { characters: [character('a', [['스우:week', '하드']])], prices: {}, have: 0, goal: 0 })
  const row = boss(page, 'week', '벨로나')
  expect((await row.getByRole('button', { name: /^하드/ }).innerText()).includes('값 모름'), 'unknown price is not marked')
  await pick(page, 'week', '벨로나', '하드')
  // 값을 모르면 세지 않고(파는 결정은 스우 하나) 적어 달라고 한다
  expect((await hero(page)) === '4,890만' && (await stats(page))['파는 결정'] === '1개', `${await hero(page)} ${JSON.stringify(await stats(page))}`)
  expect((await row.locator('xpath=..').locator('.meso-boss-value').innerText()).includes('값을 적어 주세요'), 'no prompt for the missing price')
  // 30억을 적으면 48,900,000 + 3,000,000,000 = 3,048,900,000
  const price = page.getByLabel('주간 벨로나 하드 결정 값 (메소)')
  await price.fill('3,000,000,000')
  expect((await hero(page)) === '30억 4,890만' && (await stats(page))['파는 결정'] === '2개', `${await hero(page)} ${JSON.stringify(await stats(page))}`)
  // 쉼표나 글자를 섞어 적어도 커서가 튀지 않고 숫자만 센다. 칸을 떠나면 쉼표를 넣는다
  await price.fill('')
  await price.pressSequentially('12a,345')
  expect((await price.inputValue()) === '12a,345' && (await hero(page)) === '4,891만 2,345', `${await price.inputValue()} ${await hero(page)}`)
  await price.blur()
  expect((await price.inputValue()) === '12,345', await price.inputValue())
  await price.fill('3,000,000,000')
  expect((await row.getByRole('button', { name: /^하드/ }).innerText()).includes('30억'), 'the chip does not show the typed price')
  const saved = await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), KEY)
  expect(saved.prices['벨로나:week/하드'] === 3000000000, JSON.stringify(saved.prices))
  // 공식 값이 있는 칸에는 값을 적는 칸이 없다
  expect((await page.getByLabel('주간 스우 하드 결정 값 (메소)').count()) === 0, 'a price field for an official price')
  // 자쿰은 주간(카오스)과 일일(이지·노멀)에 다 있다: 둘 다 골라도 칸의 이름이 겹치지 않는다
  await pick(page, 'week', '자쿰', '카오스')
  await pick(page, 'day', '자쿰', '노멀')
  expect((await page.getByLabel('캐릭터 1 주간 자쿰 파티원 수').count()) === 1 && (await page.getByLabel('캐릭터 1 일일 자쿰 파티원 수').count()) === 1, 'the two 자쿰 rows are not told apart')
  // 일일 자쿰 노멀은 값을 몰라 세지 않는다: 자쿰 카오스 4,040,000만 더해진다 → 3,052,940,000, 결정 3개
  expect((await hero(page)) === '30억 5,294만' && (await stats(page))['파는 결정'] === '3개', `${await hero(page)} ${JSON.stringify(await stats(page))}`)
})

await run('twelve weekly bosses per character (hand-calculated)', async (page) => {
  // 14마리를 골랐다: 합 182,130,000에서 가장 싼 둘(4,040,000 + 4,070,000)을 빼고 174,020,000
  await open(page, { characters: [character('a', FOURTEEN, '본캐')], prices: {}, have: 0, goal: 0 })
  expect((await hero(page)) === '1억 7,402만', await hero(page))
  expect((await stats(page))['파는 결정'] === '12개', JSON.stringify(await stats(page)))
  expect((await page.locator('.meso-character-sum').innerText()).endsWith('주간 보스 12/12'), await page.locator('.meso-character-sum').innerText())
  const note = page.getByText('주간 보스를 14마리 골랐어요')
  expect((await note.count()) === 1 && (await note.innerText()).includes('값이 큰 12마리만'), 'no note about the 12-boss limit')
  // 하나를 빼면(자쿰) 13마리: 여전히 하나가 넘친다 → 182,130,000 - 4,040,000 = 178,090,000에서 4,070,000을 빼고 174,020,000 (그대로)
  await pick(page, 'week', '자쿰', '카오스')
  expect((await hero(page)) === '1억 7,402만' && (await page.getByText('주간 보스를 13마리 골랐어요').count()) === 1, await hero(page))
  // 진 힐라를 하드(100,000,000)로 올리면 +32,400,000 = 206,420,000
  await pick(page, 'week', '진 힐라', '하드')
  expect((await hero(page)) === '2억 642만', await hero(page))
})

await run('ninety crystals per account (hand-calculated)', async (page) => {
  // 같은 14마리를 고른 캐릭터 8개: 캐릭터마다 12개씩 96개 → 90개까지. 가장 싼 6개는 모두 4,070,000짜리(캐릭터마다 하나씩 남은 것)
  // 8 × 174,020,000 - 6 × 4,070,000 = 1,367,740,000
  await open(page, { characters: Array.from({ length: 8 }, (_, index) => character(`c${index}`, FOURTEEN, `캐릭 ${index + 1}`)), prices: {}, have: 0, goal: 0 })
  expect((await hero(page)) === '13억 6,774만', await hero(page))
  expect((await stats(page))['파는 결정'] === '90개', JSON.stringify(await stats(page)))
  const note = page.getByText('결정이 96개라서 6개는 팔 수 없어요')
  expect((await note.count()) === 1, 'no note about the 90-crystal limit')
  // 캐릭터마다의 표: 여덟 줄, 더하면 전체와 같다. 못 파는 6개가 어느 캐릭터 것인지도 적힌다
  const table = await page.locator('.meso-table tbody tr').allInnerTexts()
  expect(table.length === 8 && table.every((text) => text.includes('12마리') && text.includes('2마리는 못 잡아요')), table.join(' / '))
  const unsold = table.reduce((sum, text) => sum + Number(/(\d+)개는 못 팔아요/.exec(text)?.[1] ?? 0), 0)
  expect(unsold === 6, `unsold in the table ${unsold}`)
  const total = await page.evaluate(() => {
    const read = (text) => {
      const eok = /([\d,]+)억/.exec(text)
      const man = /([\d,]+)만/.exec(text)
      return (eok ? Number(eok[1].replace(/,/g, '')) * 1e8 : 0) + (man ? Number(man[1].replace(/,/g, '')) * 1e4 : 0)
    }
    return [...document.querySelectorAll('.meso-table tbody tr')].reduce((sum, row) => sum + read(row.cells[2].firstChild.textContent), 0)
  })
  expect(Math.abs(total - 1_367_740_000) < 100_000, `sum of the table ${total}`)
  // 일일 보스 결정도 90개에 들어간다고 본다: 시그너스 노멀 1,360,000은 가장 싸서 7개를 더해도 팔 것이 늘지 않는다
  // 저장된 계획을 열면 첫 캐릭터가 펼쳐져 있다
  await pick(page, 'day', '시그너스', '노멀')
  expect((await hero(page)) === '13억 6,774만' && (await page.getByText('결정이 103개라서 13개는 팔 수 없어요').count()) === 1, await hero(page))
  await page.screenshot({ path: shot('many'), fullPage: true })
})

await run('weeks to the goal (hand-calculated)', async (page) => {
  // 일주일에 150,966,666 (스우 하드 + 데미안 하드 + 세렌 노멀 3인), 가진 것 1억, 목표 10억 → 9억 / 150,966,666 = 5.96 → 6주
  const picks = [
    ['스우:week', '하드'],
    ['데미안:week', '하드'],
    ['선택받은 세렌:week', '노멀', 3],
  ]
  await open(page, { characters: [character('a', picks)], prices: {}, have: 100_000_000, goal: 1_000_000_000 })
  expect((await page.locator('.meso-goal').innerText()).startsWith('약 6주 걸려요 (9억 더 필요하고, 한 주 평균 1억 5,097만)'), await page.locator('.meso-goal').innerText())
  expect((await page.getByLabel('지금 가진 메소').inputValue()) === '100,000,000', await page.getByLabel('지금 가진 메소').inputValue())
  // 월간 보스(검은 마법사 하드 465,000,000)를 더하면 한 주 평균 = 150,966,666 + 465,000,000 × 12 / 52 = 258,274,358 → 9억 / 그 값 = 3.48 → 4주
  await pick(page, 'month', '검은 마법사', '하드')
  const text = await page.locator('.meso-goal').innerText()
  expect(text.startsWith('약 4주 걸려요') && text.includes('한 주 평균 2억 5,827만') && text.includes('월간 보스를 주 단위로 나눠 넣은 값'), text)
  // 이미 모았을 때와 버는 것이 없을 때
  const have = page.getByLabel('지금 가진 메소')
  await have.fill('1000000000')
  expect((await page.locator('.meso-goal').innerText()) === '이미 모았어요.', await page.locator('.meso-goal').innerText())
  await have.fill('')
  await page.getByRole('button', { name: /지우기$/ }).click()
  expect((await page.locator('.meso-goal').innerText()) === '일주일에 버는 메소가 있어야 몇 주 걸리는지 알 수 있어요.', await page.locator('.meso-goal').innerText())
  // 탭으로 칸에 들어오면 전체가 선택되고, 그대로 적으면 값이 바뀐다 (뒤에 붙지 않는다)
  await page.getByLabel('모으려는 메소').fill('1000000000')
  await page.getByLabel('지금 가진 메소').focus()
  await page.keyboard.press('Tab')
  expect(await page.getByLabel('모으려는 메소').evaluate((el) => el === document.activeElement && el.value === '1,000,000,000'), 'tab did not land on the goal field')
  await page.keyboard.type('7')
  expect((await page.getByLabel('모으려는 메소').inputValue()) === '7', await page.getByLabel('모으려는 메소').inputValue())
  // 쉼표가 있는 값의 가운데를 고쳐도 커서가 끝으로 튀지 않는다
  await page.getByLabel('모으려는 메소').fill('1,000,000')
  await page.getByLabel('모으려는 메소').blur()
  await page.getByLabel('모으려는 메소').focus()
  await page.keyboard.press('Home')
  await page.keyboard.press('Delete')
  await page.keyboard.type('25')
  expect((await page.getByLabel('모으려는 메소').inputValue()) === '25,000,000' && (await page.getByLabel('모으려는 메소').evaluate((el) => el.selectionStart)) === 2, await page.getByLabel('모으려는 메소').inputValue())
  // 목표를 지우면 그 줄이 없어진다
  await page.getByLabel('모으려는 메소').fill('')
  await page.locator('.meso-goal').waitFor({ state: 'detached', timeout: 3000 }).catch(() => {})
  expect((await page.locator('.meso-goal').count()) === 0, `the goal line stays without a goal: ${await page.getByLabel('모으려는 메소').inputValue()} / ${await page.locator('.meso-goal').innerText().catch(() => '')}`)
})

await run('characters: name, copy, remove, and the limit of forty', async (page) => {
  await open(page)
  await page.getByRole('button', { name: '캐릭터 추가' }).click()
  await page.getByLabel('이름 (적지 않아도 돼요)').fill('가나다라마바사아자차카타파하')
  // 이름은 12글자까지
  expect((await page.getByLabel('이름 (적지 않아도 돼요)').inputValue()) === '가나다라마바사아자차카타', await page.getByLabel('이름 (적지 않아도 돼요)').inputValue())
  await pick(page, 'week', '스우', '하드')
  // 같은 보스로 하나 더: 48,900,000 × 2 = 97,800,000, 새 캐릭터가 펼쳐지고 초점이 그리로 간다
  await page.getByRole('button', { name: '같은 보스로 하나 더' }).click()
  expect((await hero(page)) === '9,780만', await hero(page))
  expect(await page.evaluate(() => document.activeElement?.classList.contains('meso-toggle') && document.activeElement.getAttribute('aria-expanded') === 'true'), 'focus is lost after copying')
  expect((await page.locator('.meso-toggle').count()) === 2 && (await page.locator('.meso-toggle[aria-expanded="true"] .meso-character-name').innerText()) === '캐릭터 2', 'the copy is not opened')
  // 복사한 쪽을 고쳐도 원래 캐릭터는 그대로다: 캐릭터 2의 스우를 익스트림(545,000,000)으로 → 48,900,000 + 545,000,000
  await pick(page, 'week', '스우', '익스트림')
  expect((await hero(page)) === '5억 9,390만', await hero(page))
  const table = await page.locator('.meso-table tbody tr').allInnerTexts()
  expect(table[0].includes('가나다라마바사아자차카타') && table[0].includes('4,890만') && table[1].includes('캐릭터 2') && table[1].includes('5억 4,500만'), table.join(' / '))
  // 지우면 줄어든다
  await page.getByRole('button', { name: '캐릭터 2 지우기' }).click()
  expect((await hero(page)) === '4,890만' && (await page.locator('.meso-toggle').count()) === 1, await hero(page))
  // 지운 뒤 초점은 남은 캐릭터로 간다 (사라지지 않는다)
  expect(await page.evaluate(() => document.activeElement?.classList.contains('meso-toggle')), 'focus is lost after removing')
  // 빈칸뿐인 이름은 이름이 없는 것으로 본다
  await page.locator('.meso-toggle').click()
  await page.getByLabel('이름 (적지 않아도 돼요)').fill('   ')
  expect((await page.locator('.meso-character-name').innerText()) === '캐릭터 1', await page.locator('.meso-character-name').innerText())
  // 마흔 개까지: 다 차면 더하는 단추가 눌리지 않는다
  await page.evaluate((key) => {
    const one = { name: '', picks: {} }
    localStorage.setItem(key, JSON.stringify({ characters: Array.from({ length: 40 }, (_, index) => ({ ...one, id: `m${index}` })), prices: {}, have: 0, goal: 0 }))
  }, KEY)
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.meso .plan-hero-value').waitFor()
  expect((await page.locator('.meso-toggle').count()) === 40 && (await page.getByRole('button', { name: '캐릭터 추가' }).isDisabled()), 'more than forty characters can be added')
})

await run('what was entered is kept, and broken saved values fall back safely', async (page, context) => {
  await open(page)
  await page.getByRole('button', { name: '캐릭터 추가' }).click()
  await pick(page, 'week', '윌', '하드')
  await page.getByLabel('모으려는 메소').fill('5000000000')
  const saved = await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), KEY)
  expect(saved.characters.length === 1 && saved.characters[0].picks['윌:week'].tier === '하드' && saved.goal === 5000000000, JSON.stringify(saved).slice(0, 300))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.meso .plan-hero-value').waitFor()
  // 윌 하드 73,200,000
  expect((await hero(page)) === '7,320만' && (await page.getByLabel('모으려는 메소').inputValue()) === '5,000,000,000', await hero(page))
  const broken = [
    '{',
    '[]',
    'null',
    '"x"',
    '{"characters":"x","prices":[],"have":-1,"goal":1e99}',
    '{"characters":[null,1,"a",{"id":"<b>","name":123,"picks":"x"},{"picks":{"스우:week":{"tier":"없는 난이도"},"없는 보스:week":{"tier":"하드"},"데미안:week":{"tier":"하드","party":99,"days":-3}}}]}',
    // 공식 값이 있는 칸의 값은 저장값으로 바꿀 수 없다 (스우 하드를 1조로 적어 둬도 48,900,000)
    '{"characters":[{"id":"a","name":"","picks":{"스우:week":{"tier":"하드","party":1,"days":7}}}],"prices":{"스우:week/하드":999999999999,"벨로나:week/하드":-5}}',
  ]
  for (const value of broken) {
    const fresh = await context.newPage()
    await fresh.addInitScript(([key, raw]) => localStorage.setItem(key, raw), [KEY, value])
    await fresh.goto(`${BASE}/#maplestory/meso`, { waitUntil: 'networkidle' })
    await fresh.locator('.meso .plan-hero-value').waitFor()
    const text = await fresh.locator('main').innerText()
    expect(!/NaN|undefined|Infinity|\[object/.test(text) && (await fresh.locator('.crash').count()) === 0, `broken with ${value.slice(0, 60)}`)
    // 데미안 하드를 파티 99명으로 적어 둔 값은 6명으로 맞춰진다: 46,400,000 / 6 = 7,733,333
    if (value.includes('party":99')) expect((await fresh.locator('.meso .plan-hero-value').innerText()) === '773만 3,333', await fresh.locator('.meso .plan-hero-value').innerText())
    if (value.includes('999999999999')) expect((await fresh.locator('.meso .plan-hero-value').innerText()) === '4,890만', await fresh.locator('.meso .plan-hero-value').innerText())
    await fresh.close()
  }
})

await run('saved values travel with the browser data export', async (page) => {
  await open(page)
  await page.getByRole('button', { name: '캐릭터 추가' }).click()
  await pick(page, 'week', '스우', '하드')
  await page.goto(`${BASE}/#maplestory/privacy`, { waitUntil: 'networkidle' })
  const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '파일로 내보내기' }).click()])
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'meso-')), download.suggestedFilename())
  await download.saveAs(file)
  const saved = JSON.parse(fs.readFileSync(file, 'utf8'))
  expect(JSON.parse(saved.data[KEY]).characters[0].picks['스우:week'].tier === '하드', 'the plan is not in the exported file')
  await page.locator('input[type="file"]').setInputFiles(file)
  const confirm = page.locator('.confirm', { hasText: '내보낸 파일이에요' })
  await confirm.waitFor()
  expect((await confirm.innerText()).includes('메이플스토리 메소 계획'), await confirm.innerText())
})

await run('keyboard only, and no accessibility findings', async (page) => {
  await open(page, { characters: [character('a', FOURTEEN, '본캐'), character('b', [['스우:week', '하드']])], prices: {}, have: 0, goal: 3_000_000_000 })
  // 접힌 캐릭터를 키보드로 펼친다
  const second = page.locator('.meso-toggle').nth(1)
  await second.focus()
  await page.keyboard.press('Enter')
  expect((await second.getAttribute('aria-expanded')) === 'true', 'not expanded by keyboard')
  // 난이도 단추를 스페이스로 누른다: 캐릭터 2의 데미안 노멀 8,750,000 → 174,020,000 + 48,900,000 + 8,750,000 = 231,670,000
  await boss(page, 'week', '데미안').getByRole('button', { name: /^노멀/ }).focus()
  await page.keyboard.press('Space')
  expect((await hero(page)) === '2억 3,167만', await hero(page))
  let found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
  await page.evaluate(() => document.documentElement.setAttribute('data-theme', 'light'))
  found = await axe(page)
  expect(found.length === 0, `axe (light): ${found.join(', ')}`)
})

for (const width of [320, 360, 390, 768]) {
  await run(
    `fits a ${width}px screen`,
    async (page) => {
      const many = Array.from({ length: 8 }, (_, index) => character(`c${index}`, FOURTEEN, index === 0 ? '가나다라마바사아자차카타' : ''))
      many[0].picks['벨로나:week'] = { tier: '하드', party: 6, days: 7 }
      many[0].picks['자쿰:day'] = { tier: '노멀', party: 6, days: 7 }
      await open(page, { characters: many, prices: { '벨로나:week/하드': 999_999_999_999 }, have: 123_456_789_012, goal: 999_999_999_999 })
      expect((await overflow(page)) <= 0, `the page is ${await overflow(page)}px wider than the screen`)
      const out = await page.evaluate(() =>
        [...document.querySelectorAll('.meso input, .meso select, .meso button')].filter((el) => {
          const r = el.getBoundingClientRect()
          return r.width > 0 && (r.right > window.innerWidth + 0.5 || r.left < -0.5)
        }).length,
      )
      expect(out === 0, `${out} controls are cut off`)
      // 메소 칸의 글이 칸 안에 다 보인다 (가장 긴 값: 999,999,999,999)
      const clipped = await page.evaluate(() => [...document.querySelectorAll('.meso .meso-field, .meso .meso-price')].filter((el) => el.scrollWidth > el.clientWidth + 1).map((el) => el.value))
      expect(clipped.length === 0, `clipped: ${clipped.join(' | ')}`)
      const found = await axe(page)
      expect(found.length === 0, `axe: ${found.join(', ')}`)
      if (width === 390) await page.screenshot({ path: shot('phone'), fullPage: true })
    },
    { viewport: { width, height: 800 } },
  )
}

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\n${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
