// 메이플스토리 스타포스 계산 화면 테스트. 쓰는 법: node tests/starforce.mjs <base>
// 기대값은 앱 코드가 아니라 손으로(식을 주석에 적었다) 또는 따로 짠 계산으로 구한 값이다.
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
const shot = (name) => new URL(`../out/starforce-${name}.png`, import.meta.url).pathname
const KEY = 'warpluck.maplestory.starforce.v1'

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
  await page.goto(`${BASE}/#maplestory`, { waitUntil: 'networkidle' })
  await page.locator('.starforce .plan-hero-value').waitFor()
}
/** 기본값 위에 덮어쓴 저장값 */
const plan = (patch) => ({ level: 200, from: 0, to: 17, guard: false, mvp: 'none', pcRoom: false, sale: false, sure: false, twice: false, gentle: false, restore: 'plain', spare: 0, fee: 0, ...patch })
const settled = async (page) => {
  await page.waitForTimeout(150)
  await page.locator('.starforce .plan-result:not([data-loading])').waitFor()
}
const hero = (page) => page.locator('.plan-hero-value').innerText()
/** 결과의 작은 숫자들: { '평균 강화 횟수': '1회', … } */
const stats = (page) =>
  page.evaluate(() => Object.fromEntries([...document.querySelectorAll('.starforce .stats div')].map((box) => [box.querySelector('dt').textContent, box.querySelector('dd').textContent])))
const rows = (page) => page.locator('.starforce-table tbody tr').allInnerTexts()
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
}
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))

await run('opens as the MapleStory home screen with defaults', async (page) => {
  await open(page)
  expect((await page.locator('h1').innerText()) === '스타포스 계산', 'heading')
  // 메뉴의 첫 칸이 스타포스 계산이라 주소가 그 화면의 것으로 맞춰진다
  expect(page.url().endsWith('#maplestory/starforce'), page.url())
  // 게임 탭에는 모든 게임이 있다 (뽑기 계획과 다른 화면이라 그쪽 탭에 섞이지 않는다)
  const tabs = await page.locator('.game-switcher .game-tab').allInnerTexts()
  expect(tabs.length === 10 && tabs[8] === '메이플스토리', `tabs ${tabs}`)
  // 열기만 해서는 이 브라우저에 아무것도 남기지 않는다
  expect((await page.evaluate((key) => localStorage.getItem(key), KEY)) === null, 'saved without any change')
  expect((await page.title()) === '스타포스 계산 · 메이플 | 워프럭', await page.title())
  expect((await page.locator('.site-nav [aria-current="page"]').innerText()).includes('스타포스 계산'), 'menu not active')
  expect((await page.getByLabel('지금 별').inputValue()) === '0' && (await page.getByLabel('목표 별').inputValue()) === '17', 'default stars')
  expect((await page.locator('.chip[aria-pressed="true"]').first().innerText()) === '200', 'default level chip')
  // 200레벨 0성 → 17성, 따로 짠 계산: 평균 1,288,366,878.6 메소, 32.9회
  expect((await hero(page)) === '12억 8,837만', await hero(page))
  const s = await stats(page)
  expect(s['평균 강화 횟수'] === '32.9회', JSON.stringify(s))
  // 15·16성에서 터질 수 있다(따로 짠 계산): 한 번도 안 터질 확률 88.1%, 평균 0.1347번
  expect(s['한 번도 안 터질 확률'] === '88.1%' && s['평균 파괴 횟수'] === '0.13번', JSON.stringify(s))
  expect((await rows(page)).length === 17, `rows ${(await rows(page)).length}`)
  await page.screenshot({ path: shot('default'), fullPage: true })
})

await run('one step: cost divided by the success rate (hand-calculated)', async (page) => {
  // 200레벨 0성 → 1성: 한 번 223,200 메소, 성공 99.75% → 223,200 / 0.9975 = 223,759.4
  await open(page, plan({ from: 0, to: 1 }))
  expect((await hero(page)) === '22만 3,759', await hero(page))
  let s = await stats(page)
  expect(s['평균 강화 횟수'] === '1회' && !('한 번도 안 터질 확률' in s), JSON.stringify(s))
  const row = (await rows(page))[0]
  expect(row.includes('0성 → 1성') && row.includes('99.75%') && row.includes('22만 3,200'), row)
  // 14성 → 15성: 111,984,100 / 0.315 = 355,505,079.4, 1 / 0.315 = 3.17회. 15성에서 강화하지 않으니 터질 일이 없다
  await page.getByLabel('지금 별').selectOption('14')
  await settled(page)
  expect((await page.getByLabel('목표 별').inputValue()) === '15', 'target follows the current star')
  expect((await hero(page)) === '3억 5,551만', await hero(page))
  s = await stats(page)
  expect(s['평균 강화 횟수'] === '3.2회' && !('평균 파괴 횟수' in s), JSON.stringify(s))
  expect((await page.locator('.starforce-counts').count()) === 0 && (await page.getByText('장비가 터지면').count()) === 0, 'destroy parts shown below 15 stars')
  expect(await page.getByLabel(/파괴 방지를 켜요/).isDisabled(), 'guard can be ticked below 16 stars')
})

await run('discounts: sunday sale, MVP and PC room (hand-calculated)', async (page) => {
  await open(page, plan({ from: 0, to: 1 }))
  // 썬데이 30%: 223,200 × 0.7 / 0.9975 = 156,631.6
  await page.getByLabel('강화 비용 30% 할인').check()
  await settled(page)
  expect((await hero(page)) === '15만 6,632', await hero(page))
  await page.getByLabel('강화 비용 30% 할인').uncheck()
  // MVP 다이아(10%) + PC방(5%)은 더한다: 223,200 × 0.85 / 0.9975 = 190,195.5
  await page.getByLabel('MVP 등급').selectOption('diamond')
  await page.getByLabel(/프리미엄 PC방/).check()
  await settled(page)
  expect((await hero(page)) === '19만 195', await hero(page))
  // 셋 다: 223,200 × 0.85 × 0.7 / 0.9975 = 133,136.8
  await page.getByLabel('강화 비용 30% 할인').check()
  await settled(page)
  expect((await hero(page)) === '13만 3,137', await hero(page))
  // 17성 → 18성은 MVP·PC방 할인이 없다(17성까지): 130,688,600 × 0.7 / 0.1575 = 580,838,222.2. 파괴되면 12성부터라 손으로는 어렵다: 한 번 비용만 본다
  await page.getByLabel('지금 별').selectOption('17')
  await settled(page)
  const row = (await rows(page)).find((text) => text.startsWith('17성 → 18성'))
  // 130,688,600 × 0.7 = 91,482,020
  expect(row && row.includes('9,148만 2,020'), row)
  // 16성 → 17성은 할인을 받는다: 83,999,600 × 0.85 × 0.7 = 49,979,762
  const before = (await rows(page)).find((text) => text.startsWith('16성 → 17성'))
  expect(before && before.includes('4,997만 9,762'), before)
})

await run('guard and the 100% event at 15 stars (hand-calculated)', async (page) => {
  await open(page, plan({ from: 15, to: 16 }))
  // 그냥: 따로 짠 계산 266,749,758.9 (터지면 12성부터 다시), 안 터질 확률 31.5 / (31.5 + 2.055) = 93.9%
  expect((await hero(page)) === '2억 6,675만', await hero(page))
  expect((await stats(page))['한 번도 안 터질 확률'] === '93.9%', JSON.stringify(await stats(page)))
  expect((await rows(page)).length === 4, `rows ${(await rows(page)).join(' / ')}`)
  // 파괴 방지: 메소 3배, 안 터진다 → 3 × 71,316,500 / 0.315 = 679,204,761.9
  await page.getByLabel(/파괴 방지를 켜요/).check()
  await settled(page)
  expect((await hero(page)) === '6억 7,920만', await hero(page))
  let s = await stats(page)
  expect(s['한 번도 안 터질 확률'] === '100%' && s['평균 파괴 횟수'] === '0번', JSON.stringify(s))
  let list = await rows(page)
  expect(list.length === 1 && list[0].includes('파괴 방지') && list[0].includes('2억 1,395만'), list.join(' / '))
  expect((await page.locator('.starforce-counts').count()) === 0, 'destroy counts shown when it cannot break')
  // 5·10·15성 100%: 한 번에 끝난다. 파괴 방지 값도 붙지 않는다 → 71,316,500
  await page.getByLabel('5·10·15성에서 강화하면 100% 성공').check()
  await settled(page)
  expect((await hero(page)) === '7,131만 6,500', await hero(page))
  s = await stats(page)
  expect(s['평균 강화 횟수'] === '1회', JSON.stringify(s))
  list = await rows(page)
  expect(list[0].includes('100%') && !list[0].includes('파괴 방지'), list[0])
})

await run('1+1 below 11 stars and the destroy-rate event (hand-calculated)', async (page) => {
  // 10성 → 12성, 1+1: 한 번 성공하면 12성 → 9,083,700 / 0.525 = 17,302,285.7
  await open(page, plan({ from: 10, to: 12, twice: true }))
  expect((await hero(page)) === '1,730만 2,286', await hero(page))
  let list = await rows(page)
  expect(list.length === 1 && list[0].includes('10성 → 12성'), list.join(' / '))
  // 끄면 11성을 거친다: 9,083,700 / 0.525 + 20,891,500 / 0.4725 = 61,517,100.5
  await page.getByLabel(/1\+1/).uncheck()
  await settled(page)
  expect((await hero(page)) === '6,151만 7,101', await hero(page))
  // 파괴 확률 30% 감소: 15성의 파괴 2.055% → 1.4385%
  await page.getByLabel('지금 별').selectOption('15')
  await page.getByLabel('목표 별').selectOption('16')
  await page.getByLabel('21성 이하에서 파괴 확률 30% 감소').check()
  await settled(page)
  list = await rows(page)
  const row = list.find((text) => text.startsWith('15성 → 16성'))
  expect(row && row.includes('1.439%'), row)
  // 안 터질 확률 31.5 / (31.5 + 1.4385) = 95.6%
  expect((await stats(page))['한 번도 안 터질 확률'] === '95.6%', JSON.stringify(await stats(page)))
  // 평균 파괴 횟수 1.4385 / (31.5 + 1.4385) = 0.0437번이 아니라, 터지면 12성부터 다시 올라오며 또 터질 수 있어 0.0457번(따로 짠 계산). 0번으로 보이면 안 된다
  expect((await stats(page))['평균 파괴 횟수'] === '0.05번', JSON.stringify(await stats(page)))
  // 1+1로 넘어가는 별은 그 장비의 최대 별까지만 적는다: 110레벨(10성까지) 9성에서 성공하면 10성
  await page.getByLabel('장비 레벨').fill('110')
  await page.getByLabel('지금 별').selectOption('1')
  await page.getByLabel('목표 별').selectOption('10')
  await page.getByLabel(/1\+1/).check()
  await settled(page)
  list = await rows(page)
  // 1성 → 3성 → 5성 → 7성 → 9성 → 10성
  expect(list.length === 5 && list.at(-1).startsWith('9성 → 10성') && list.at(-2).startsWith('7성 → 9성') && !list.join(' ').includes('11성'), list.join(' / '))
  // 110레벨 1성 → 10성, 1+1: 74,900/0.945 + 148,900/0.8925 + 222,800/0.7875 + 296,800/0.6825 + 370,700/0.5775 = 1,605,791.2
  expect((await hero(page)) === '160만 5,791', await hero(page))
})

await run('restore to the star before it broke (hand-calculated)', async (page) => {
  // 22성 → 23성, 터지면 22성으로 복구(장비 4개): 성공 15.75%, 파괴 16.85%
  // (189,988,600 + 0.1685 × 4 × 1,000,000,000) / 0.1575 = 5,485,641,904.8 · 1 / 0.1575 = 6.3회 · 0.1685 / 0.1575 = 1.1번 · 15.75 / 32.6 = 48.3%
  await open(page, plan({ from: 22, to: 23, restore: 'full', spare: 1_000_000_000 }))
  expect((await hero(page)) === '54억 8,564만', await hero(page))
  let s = await stats(page)
  expect(s['평균 강화 횟수'] === '6.3회' && s['평균 파괴 횟수'] === '1.1번' && s['한 번도 안 터질 확률'] === '48.3%', JSON.stringify(s))
  // 복구에 드는 몫: 0.1685 × 4,000,000,000 / 0.1575 = 4,279,365,079.4
  expect(s['그중 복구에 드는 메소'] === '42억 7,937만', JSON.stringify(s))
  expect((await rows(page)).length === 1, 'restoring in place should not revisit lower stars')
  // 터지는 횟수: 0번 48.3%, 1번 = 0.517 × 0.483 = 25.0%, 2번 = 0.517² × 0.483 = 12.9%, 3번 이상 = 0.517³ = 13.8%
  const counts = await page.locator('.starforce-counts tbody td').allInnerTexts()
  expect(counts.join(' ') === '48.3% 25.0% 12.9% 13.8%', counts.join(' '))
  // 복구 메소를 5억 더하면: (189,988,600 + 0.1685 × 4,500,000,000) / 0.1575 = 6,020,562,539.7
  const fee = page.getByLabel('복구 메소 (한 번에)')
  await fee.fill('500000000')
  await settled(page)
  expect((await hero(page)) === '60억 2,056만', await hero(page))
  // 적는 동안에는 적은 그대로(가운데를 고쳐도 커서가 튀지 않게), 칸을 떠나면 쉼표
  await fee.press('Home')
  await fee.press('Delete')
  await fee.pressSequentially('6')
  expect((await fee.inputValue()) === '600000000' && (await fee.evaluate((el) => el.selectionStart)) === 1, `${await fee.inputValue()} caret ${await fee.evaluate((el) => el.selectionStart)}`)
  await fee.fill('500000000')
  await fee.blur()
  expect((await fee.inputValue()) === '500,000,000', 'fee is not grouped')
  // 탭으로 다시 들어오면 전체가 선택되고, 그대로 적으면 값이 바뀐다 (뒤에 붙지 않는다)
  await page.getByLabel('같은 장비 1개 값 (메소)').focus()
  await page.keyboard.press('Tab')
  expect(await fee.evaluate((el) => el === document.activeElement), 'tab did not land on the fee field')
  await page.keyboard.type('5')
  expect((await fee.inputValue()) === '5', await fee.inputValue())
  await fee.fill('500000000')
  // 12성부터 다시(장비 1개)로 바꾸면 복구 메소 칸이 없어지고 낮은 별을 다시 거친다
  await page.getByRole('button', { name: '같은 장비 1개로 12성부터 다시' }).click()
  await settled(page)
  expect((await page.getByLabel('복구 메소 (한 번에)').count()) === 0, 'fee field stays')
  expect((await rows(page)).length === 11, `rows ${(await rows(page)).length}`)
  s = await stats(page)
  expect(s['한 번도 안 터질 확률'] === '48.3%', JSON.stringify(s))
})

await run('a long plan matches the separately written calculation', async (page) => {
  // 200레벨 15성 → 22성, 파괴 방지: 평균 42,310,509,940.6 메소, 152.2회, 4.2번, 안 터질 확률 19.1% (큰 모의 실험: 0번 19.0%, 1번 15.4%, 2번 12.5%)
  await open(page, plan({ from: 15, to: 22, guard: true }))
  expect((await hero(page)) === '423억 1,051만', await hero(page))
  const s = await stats(page)
  expect(s['평균 강화 횟수'] === '152회' && s['평균 파괴 횟수'] === '4.2번' && s['한 번도 안 터질 확률'] === '19.1%', JSON.stringify(s))
  const counts = await page.locator('.starforce-counts tbody td').allInnerTexts()
  expect(counts.join(' ') === '19.1% 15.4% 12.5% 53.0%', counts.join(' '))
  // 범위(어림): 따로 돌린 20만 번의 모의 실험으로는 85.3억 / 305.7억 / 914.8억. 화면은 2만 번 안팎이라 5% 안에서 맞는지 본다
  const spread = await page.locator('.starforce-spread td').allInnerTexts()
  expect(spread.length === 3 && spread[0].endsWith('이하') && spread[1].endsWith('이하') && spread[2].endsWith('이상'), spread.join(' | '))
  const eok = spread.map((text) => Number(/([\d,]+)억/.exec(text)[1].replace(/,/g, '')) + Number((/([\d,]+)만/.exec(text)?.[1] ?? '0').replace(/,/g, '')) / 10000)
  const want = [85.3, 305.7, 914.8]
  expect(eok.every((value, index) => Math.abs(value - want[index]) / want[index] < 0.05), `spread ${eok} vs ${want}`)
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.starforce .plan-hero-value').waitFor()
  expect((await page.locator('.starforce-spread td').allInnerTexts()).join('|') === spread.join('|'), 'the spread changed on reload')
  // 별마다 표의 평균 메소를 더하면 전체와 같다 (만 단위 반올림 차이만)
  const total = await page.evaluate(() => {
    const read = (text) => {
      const eok = /([\d,]+)억/.exec(text)
      const man = /([\d,]+)만/.exec(text)
      return (eok ? Number(eok[1].replace(/,/g, '')) * 1e8 : 0) + (man ? Number(man[1].replace(/,/g, '')) * 1e4 : 0)
    }
    return [...document.querySelectorAll('.starforce-table tbody tr')].reduce((sum, row) => sum + read(row.cells[5].textContent), 0)
  })
  expect(Math.abs(total - 42_310_510_000) < 200_000, `sum of rows ${total}`)
  // 17성 → 18성 줄: 파괴 방지라 한 번에 130,688,600 × 3 = 392,065,800
  const guarded = (await rows(page)).find((text) => text.startsWith('17성 → 18성'))
  expect(guarded && guarded.includes('파괴 방지') && guarded.includes('3억 9,207만'), guarded)
  await page.screenshot({ path: shot('long'), fullPage: true })
})

await run('equipment level decides the top star', async (page) => {
  await open(page)
  const top = async () => (await page.getByLabel('목표 별').locator('option').allInnerTexts()).at(-1)
  expect((await top()) === '30성', await top())
  const level = page.getByLabel('장비 레벨')
  // 레벨을 손으로 고쳐 적는 동안 지나가는 값(250을 적다 보면 25: 5성까지)이 별을 깎아도, 다 적으면 고르던 별로 돌아온다
  await page.getByLabel('지금 별').selectOption('17')
  await page.getByLabel('목표 별').selectOption('22')
  await level.fill('')
  await level.pressSequentially('25', { delay: 30 })
  expect((await page.getByLabel('목표 별').inputValue()) === '5', `at level 25 the target is ${await page.getByLabel('목표 별').inputValue()}`)
  await level.pressSequentially('0', { delay: 30 })
  await settled(page)
  expect((await page.getByLabel('지금 별').inputValue()) === '17' && (await page.getByLabel('목표 별').inputValue()) === '22', 'typing a level wiped the stars')
  // 끝자리만 지웠다 다시 적어도 (250 → 25 → 200이 아니라 20 → 200) 같다
  await level.press('End')
  await level.press('Backspace')
  await level.press('Backspace')
  await level.pressSequentially('00', { delay: 30 })
  await settled(page)
  expect((await level.inputValue()) === '200' && (await page.getByLabel('지금 별').inputValue()) === '17' && (await page.getByLabel('목표 별').inputValue()) === '22', 'retyping the level wiped the stars')
  await page.getByLabel('지금 별').selectOption('0')
  await page.getByLabel('목표 별').selectOption('17')
  await level.fill('')
  await level.pressSequentially('135', { delay: 30 })
  await settled(page)
  // 135레벨: 20성까지, 비용은 130레벨로
  expect((await top()) === '20성', await top())
  expect((await page.locator('.plan-note').first().innerText()).includes('130레벨로 계산'), await page.locator('.plan-note').first().innerText())
  // 130레벨 0성 → 1성 한 번: 1000 + 130³ / 36 = 62,027.8 → 62,000
  expect((await rows(page))[0].includes('6만 2,000'), (await rows(page))[0])
  // 100레벨: 8성까지 → 목표가 8성으로 내려온다
  await level.fill('100')
  await settled(page)
  expect((await top()) === '8성' && (await page.getByLabel('목표 별').inputValue()) === '8', `${await top()} ${await page.getByLabel('목표 별').inputValue()}`)
  // 범위 밖 값은 받지 않고, 칸을 떠나면 마지막으로 쓴 값으로 돌아온다
  await level.fill('999')
  await level.blur()
  expect((await level.inputValue()) === '100', await level.inputValue())
  await page.getByRole('button', { name: '250레벨', exact: true }).click()
  await settled(page)
  expect((await level.inputValue()) === '250' && (await top()) === '30성', 'chip did not set the level')
})

await run('what was entered is kept, and broken saved values fall back to defaults', async (page, context) => {
  await open(page)
  await page.getByLabel('지금 별').selectOption('17')
  await page.getByLabel('목표 별').selectOption('22')
  await page.getByLabel('21성 이하에서 파괴 확률 30% 감소').check()
  await page.getByLabel('같은 장비 1개 값 (메소)').fill('1,234,567,890')
  await settled(page)
  expect((await page.locator('.plan-note', { hasText: '12억 3,457만 메소' }).count()) === 1, 'the readable amount is missing')
  const before = await hero(page)
  const saved = await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), KEY)
  expect(saved.from === 17 && saved.to === 22 && saved.gentle === true && saved.spare === 1234567890, JSON.stringify(saved))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.starforce .plan-hero-value').waitFor()
  expect((await hero(page)) === before && (await page.getByLabel('같은 장비 1개 값 (메소)').inputValue()) === '1,234,567,890', 'not restored')
  // 망가진 저장값들: 화면이 깨지지 않고 범위 안의 값으로 열린다
  for (const broken of ['{', '[]', 'null', '"x"', '{"level":"200","from":-5,"to":99,"mvp":7,"spare":-1,"restore":{}}', '{"level":1e99,"from":1e99,"to":null,"spare":1e99}', '{"level":135,"from":25,"to":3}']) {
    const fresh = await context.newPage()
    await fresh.addInitScript(([key, value]) => localStorage.setItem(key, value), [KEY, broken])
    await fresh.goto(`${BASE}/#maplestory`, { waitUntil: 'networkidle' })
    await fresh.locator('.starforce .plan-hero-value').waitFor()
    const from = Number(await fresh.getByLabel('지금 별').inputValue())
    const to = Number(await fresh.getByLabel('목표 별').inputValue())
    expect(from >= 0 && to > from && to <= 30 && !(await fresh.locator('main').innerText()).match(/NaN|undefined|Infinity/), `${broken} → ${from}→${to}`)
    // 135레벨은 20성까지: 25성 → 3성으로 적힌 값은 19성 → 20성으로 맞춰진다
    if (broken.includes('135')) expect(from === 19 && to === 20, `135레벨: ${from}→${to}`)
    expect((await fresh.locator('.crash').count()) === 0, `crash with ${broken}`)
    await fresh.close()
  }
})

await run('the farthest target still answers quickly and says what it cannot estimate', async (page) => {
  await open(page, plan({ from: 0, to: 30 }))
  const text = await hero(page)
  // 따로 짠 계산: 12성부터 다시 하는 방법으로 0성 → 30성은 평균 3,158,959,651,941,411 메소
  expect(text === '3,158조 9,597억', text)
  expect((await page.getByText('운에 따른 범위는 계산하지 않았어요').count()) === 1, 'no note about the missing spread')
  expect((await rows(page)).length === 30, `rows ${(await rows(page)).length}`)
  expect((await page.locator('.starforce-steps').innerText()).includes('흉내 내서 어림했어요') === false, 'says it estimated a spread it did not compute')
  // 범위 어림이 가장 오래 걸리는 쪽(강화 횟수가 많으면서 아직 흉내를 내는 구간)도 금방 답한다
  await page.getByLabel('지금 별').selectOption('22')
  await page.getByLabel('목표 별').selectOption('27')
  await page.getByRole('button', { name: '터지기 전 별로 복구 (22성까지)' }).click()
  await settled(page)
  expect((await page.locator('.starforce-spread td').count()) === 3, 'this plan should still get a spread')
  const started = Date.now()
  await page.getByLabel('강화 비용 30% 할인').check()
  await settled(page)
  expect(Date.now() - started < 3000, `took ${Date.now() - started}ms`)
})

await run('keyboard only, and no accessibility findings', async (page) => {
  await open(page)
  // 탭으로 레벨 단추에 닿고 스페이스로 고른다
  await page.getByRole('button', { name: '160레벨', exact: true }).focus()
  await page.keyboard.press('Space')
  await settled(page)
  expect((await page.getByLabel('장비 레벨').inputValue()) === '160', 'chip by keyboard')
  await page.getByLabel('목표 별').focus()
  await page.keyboard.press('ArrowDown')
  await settled(page)
  expect((await page.getByLabel('목표 별').inputValue()) === '18', await page.getByLabel('목표 별').inputValue())
  await page.getByLabel(/파괴 방지를 켜요/).focus()
  await page.keyboard.press('Space')
  await settled(page)
  expect(await page.getByLabel(/파괴 방지를 켜요/).isChecked(), 'guard by keyboard')
  const found = await axe(page)
  expect(found.length === 0, `axe: ${found.join(', ')}`)
  await page.emulateMedia({ colorScheme: 'light' })
  await page.evaluate(() => document.documentElement.setAttribute('data-theme', 'light'))
  const light = await axe(page)
  expect(light.length === 0, `axe (light): ${light.join(', ')}`)
})

for (const width of [320, 360, 390, 768]) {
  await run(
    `fits a ${width}px screen`,
    async (page) => {
      await open(page, plan({ from: 15, to: 25, restore: 'full', spare: 123_456_789_012, fee: 99_999_999_999 }))
      expect((await overflow(page)) <= 0, `the page is ${await overflow(page)}px wider than the screen`)
      // 표는 제 칸 안에서만 옆으로 밀린다
      const box = await page.locator('.starforce-scroll').evaluate((el) => ({ inner: el.scrollWidth, outer: el.clientWidth }))
      expect(box.outer <= width, JSON.stringify(box))
      // 단추와 칸이 화면 밖으로 나가지 않는다
      const out = await page.evaluate(() =>
        [...document.querySelectorAll('.starforce .plan-form input, .starforce .plan-form select, .starforce .plan-form button')].filter((el) => {
          const r = el.getBoundingClientRect()
          return r.right > window.innerWidth + 0.5 || r.left < -0.5
        }).length,
      )
      expect(out === 0, `${out} controls are cut off`)
      const clipped = await page.evaluate(() => [...document.querySelectorAll('.starforce .meso-field')].filter((el) => el.scrollWidth > el.clientWidth + 1).map((el) => el.value))
      expect(clipped.length === 0, `clipped: ${clipped.join(' | ')}`)
      if (width === 390) await page.screenshot({ path: shot('phone'), fullPage: true })
    },
    { viewport: { width, height: 800 } },
  )
}

await run('saved values travel with the browser data export', async (page) => {
  await open(page)
  // 하나 고치면 저장된다
  await page.getByLabel('목표 별').selectOption('9')
  await settled(page)
  expect((await page.evaluate((key) => JSON.parse(localStorage.getItem(key)).to, KEY)) === 9, 'not saved after a change')
  await page.goto(`${BASE}/#maplestory/privacy`, { waitUntil: 'networkidle' })
  const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '파일로 내보내기' }).click()])
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'starforce-')), download.suggestedFilename())
  await download.saveAs(file)
  const saved = JSON.parse(fs.readFileSync(file, 'utf8'))
  expect(JSON.parse(saved.data[KEY]).to === 9, 'the calculator values are not in the exported file')
  // 가져올 때 무엇이 들어 있는지에 이름이 나온다
  await page.locator('input[type="file"]').setInputFiles(file)
  const confirm = page.locator('.confirm', { hasText: '내보낸 파일이에요' })
  await confirm.waitFor()
  expect((await confirm.innerText()).includes('메이플스토리 스타포스 계산'), await confirm.innerText())
})

await run('the guard box is only offered where it can apply', async (page) => {
  // 18성에서 시작하고 터져도 그 별로 복구하면, 파괴 방지를 걸 수 있는 별(15·16·17성)을 지나지 않는다
  await open(page, plan({ from: 18, to: 22, guard: true, restore: 'full' }))
  expect(await page.getByLabel(/파괴 방지를 켜요/).isDisabled(), 'guard is offered from 18 stars with in-place restore')
  expect(!(await rows(page)).join(' ').includes('파괴 방지'), 'a row is marked as guarded')
  // 12성부터 다시 올라오는 복구면 15·16·17성을 다시 지나므로 걸 수 있다
  await page.getByRole('button', { name: '같은 장비 1개로 12성부터 다시' }).click()
  await settled(page)
  expect(await page.getByLabel(/파괴 방지를 켜요/).isEnabled(), 'guard is not offered although the plan passes 15~17 again')
  expect((await rows(page)).filter((text) => text.includes('파괴 방지')).length === 3, 'the three guarded rows are missing')
  await page.getByRole('button', { name: '터지기 전 별로 복구 (22성까지)' }).click()
  await page.getByLabel('지금 별').selectOption('17')
  await settled(page)
  expect(await page.getByLabel(/파괴 방지를 켜요/).isEnabled(), 'guard is not offered at 17 stars')
  // 5·10·15성 100%로 15성 → 16성: 달라질 것이 없으면 범위 표 대신 한 줄
  await page.getByLabel('지금 별').selectOption('15')
  await page.getByLabel('목표 별').selectOption('16')
  await page.getByLabel('5·10·15성에서 강화하면 100% 성공').check()
  await settled(page)
  expect((await page.locator('.starforce-spread').count()) === 0 && (await page.getByText('운에 따른 차이가 거의 없어요').count()) === 1, 'a spread is shown for a fixed cost')
})

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\n${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
