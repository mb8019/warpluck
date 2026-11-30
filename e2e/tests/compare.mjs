// 운 비교: 저장한 계정 목록(가린 UID와 그 아래 메모)에서 골라 운을 나란히 보기, 저장할 때 메모 적기.
// 저장은 실제 기록 URL이 있어야 해서 목록·비교·저장 응답을 흉내 낸다. 맨 끝의 "real server" 항목만 실제 서버에 묻는다.
// 쓰는 법: node tests/compare.mjs <base>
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
const out = (name) => new URL(`../out/compare-${name}`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))

/** 목록: 서버는 UID를 가려서 주고, 비교는 key로 청한다 */
const LISTED = [
  { key: 'keyAAAAAAAAAAAAAAAAAAA', uid: '80****011', memo: '민수 본계', updatedAt: '2026-11-28T02:00:00Z', createdAt: '2026-10-02T02:00:00Z' },
  { key: 'keyBBBBBBBBBBBBBBBBBBB', uid: '80****012', memo: '<b>굵게</b> 지현 & 부계정', updatedAt: '2026-11-26T03:00:00Z', createdAt: null },
  // 등록한 때를 보내지 않는 예전 서버의 줄, 그리고 오랫동안 저장하지 않은 계정
  { key: 'keyCCCCCCCCCCCCCCCCCCC', uid: '80****013', memo: null, updatedAt: '2026-11-19T03:00:00Z' },
  { key: 'keyDDDDDDDDDDDDDDDDDDD', uid: '80****015', memo: null, updatedAt: '2026-06-15T03:00:00Z', createdAt: '2026-06-15T02:59:00Z' },
  ...Array.from({ length: 6 }, (_, i) => ({ key: `keyMORE${i}AAAAAAAAAAAAAA`, uid: `81****10${i}`, memo: `친구 ${i + 1}`, updatedAt: '2026-11-10T03:00:00Z' })),
]
const luck = (topPercent, fiveStarCount, averagePity) => ({ fiveStarCount, completedPulls: 500, pulls: 520, averagePity, expectedAveragePity: 62.5, topPercent })
const pool = (banner, label, totalPulls, topCount, topPercent) => ({ banner, label, totalPulls, topCount, topPercent })
/** 비교 결과: 계정마다 정해 둔 숫자 */
const COMPARED = {
  keyAAAAAAAAAAAAAAAAAAA: { overall: luck(12.3, 9, 58.1), duels: { played: 6, won: 3 }, recordCount: 540, fullHistory: true, pools: [pool('CHARACTER_EVENT', '캐릭터 이벤트 워프', 420, 7, 20.5), pool('LIGHT_CONE_EVENT', '광추 이벤트 워프', 120, 2, 9.9)] },
  keyBBBBBBBBBBBBBBBBBBB: { overall: luck(71.4, 6, 74.2), duels: { played: 4, won: 1 }, recordCount: 470, fullHistory: false, pools: [pool('CHARACTER_EVENT', '캐릭터 이벤트 워프', 470, 6, 71.4)] },
  keyCCCCCCCCCCCCCCCCCCC: { overall: null, duels: null, recordCount: 30, fullHistory: true, pools: [pool('STANDARD', '상시 워프', 30, 0, null)] },
  keyDDDDDDDDDDDDDDDDDDD: { overall: luck(3.2, 12, 49.5), duels: { played: 8, won: 7 }, recordCount: 610, fullHistory: true, pools: [pool('CHARACTER_EVENT', '캐릭터 이벤트 워프', 610, 12, 3.2)] },
}

async function run(name, fn, options = {}, mocks = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  // 시계를 그때에 세워 둔다 (흐르게 두면 화면이 늦게 뜬 만큼 시간이 가서, 1초 차이를 보는 줄이 느린 곳에서 어긋난다)
  if (mocks.clock) await context.clock.setFixedTime(new Date(mocks.clock))
  const sent = []
  if (!mocks.real) {
    await context.route('**/api/games/starrail/players', mocks.players ?? ((route) => route.fulfill({ json: { players: LISTED } })))
    await context.route('**/api/games/starrail/compare', async (route) => {
      const body = route.request().postDataJSON()
      sent.push(body)
      // 서버처럼: 모르는 이름(목록에서 내린 계정)은 말없이 뺀다
      const players = (body.keys ?? []).flatMap((key) => {
        const listed = LISTED.find((player) => player.key === key)
        return listed && COMPARED[key] ? [{ ...listed, ...COMPARED[key] }] : []
      })
      await route.fulfill({ json: { players } })
    })
  }
  await context.route('**/api/comment', (route) => route.fulfill({ json: { text: '테스트 코멘트', source: 'template' } }))
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL|status of 502/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, sent, context)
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
  await page.goto(`${BASE}/#starrail/compare`, { waitUntil: 'networkidle' })
  await page.locator('.compare-pick').waitFor()
}
const pick = (page, uid) => page.getByRole('checkbox', { name: new RegExp(uid.replace(/\*/g, '\\*')) })
const compareButton = (page) => page.getByRole('button', { name: '비교하기' })

await run('the list shows masked UIDs with the memo underneath, and memos are plain text', async (page) => {
  await open(page)
  expect((await page.locator('.nav-item', { hasText: '운 비교' }).count()) >= 1, 'the menu has no 운 비교')
  expect((await page.title()).startsWith('운 비교'), `title ${await page.title()}`)
  const options = await page.locator('.compare-option').evaluateAll((rows) =>
    rows.map((row) => ({ uid: row.querySelector('.compare-uid').textContent, memo: row.querySelector('.compare-memo').textContent, below: row.querySelector('.compare-uid').getBoundingClientRect().bottom <= row.querySelector('.compare-memo').getBoundingClientRect().top + 1 })),
  )
  expect(options.length === 10, `${options.length} accounts listed`)
  expect(options[0].uid === 'UID 80****011' && options[0].memo === '민수 본계' && options[0].below, JSON.stringify(options[0]))
  expect(options[2].memo === '메모 없음', `no memo: ${options[2].memo}`)
  // 메모는 글자 그대로 보인다 (태그로 읽지 않는다)
  expect(options[1].memo === '<b>굵게</b> 지현 & 부계정', options[1].memo)
  expect((await page.locator('.compare-list b').count()) === 0, 'a memo was rendered as HTML')
  // 고르기 전에는 비교할 수 없다
  expect(await compareButton(page).isDisabled(), 'compare should need two accounts')
  await pick(page, '80****011').check()
  expect(await compareButton(page).isDisabled(), 'one account should not be enough')
  await page.getByText('두 계정 이상 고르면 비교할 수 있어요').waitFor()
  return options.slice(0, 3).map((o) => `${o.uid} / ${o.memo}`).join(' | ')
})

await run('comparing ranks the accounts by luck and sends list names, never UIDs', async (page, sent) => {
  await open(page)
  // 목록에서만 고른다: UID를 적어 넣는 칸은 없다
  expect((await page.locator('.compare-pick input:not([type="checkbox"])').count()) === 0, 'there should be no box for typing a UID')
  for (const uid of ['80****012', '80****011', '80****013', '80****015']) await pick(page, uid).check()
  await compareButton(page).click()
  await page.locator('.compare-result').waitFor()
  expect(sent.length === 1, `compare called ${sent.length} times`)
  expect(
    JSON.stringify(sent[0]) === JSON.stringify({ keys: ['keyBBBBBBBBBBBBBBBBBBB', 'keyAAAAAAAAAAAAAAAAAAA', 'keyCCCCCCCCCCCCCCCCCCC', 'keyDDDDDDDDDDDDDDDDDDD'] }),
    `sent ${JSON.stringify(sent[0])}`,
  )
  // 운이 좋은 순서: 80****015(3.2%) → 민수(12.3%) → 지현(71.4%) → 기록이 적은 계정(계산 못 함)
  const rank = await page.locator('.compare-row').evaluateAll((rows) =>
    rows.map((row) => ({ place: row.querySelector('.compare-place').textContent, name: row.querySelector('.compare-name').textContent, text: row.querySelector('.compare-score').innerText.replace(/\s+/g, ' '), bar: row.querySelector('.meter-fill') ? Math.round(parseFloat(row.querySelector('.meter-fill').style.width)) : null })),
  )
  expect(JSON.stringify(rank.map((row) => row.name)) === JSON.stringify(['80****015', '민수 본계', '<b>굵게</b> 지현 & 부계정', '80****013']), `order ${rank.map((row) => row.name)}`)
  expect(rank[0].text.includes('상위 3.2%') && rank[0].text.includes('전설급 운') && rank[0].bar === 97, JSON.stringify(rank[0]))
  expect(rank[2].text.includes('상위 71.4%') && rank[2].text.includes('평균 이하') && rank[2].bar === 29, JSON.stringify(rank[2]))
  expect(rank[3].bar === null && rank[3].text.includes('계산할 기록이 아직 없어요'), JSON.stringify(rank[3]))
  // 표: 좋은 값에 "1위"
  // 칸의 글은 띄어쓰기를 빼고 견준다 ("1위" 꼬리표와 작은 글은 줄이 나뉘거나 붙어 읽힌다)
  const table = await page.locator('.compare-table').first().locator('tbody tr').evaluateAll((rows) => rows.map((row) => [...row.children].map((cell) => cell.innerText.replace(/\s+/g, ''))))
  expect(table[0][1] === '상위3.2%1위' && table[0][4] === '49.5회1위' && table[0][5] === '8전7승1위', `best row ${table[0]}`)
  expect(table[1][0] === '민수본계UID80****011' && table[1][1] === '상위12.3%' && table[1][2] === '540회', `second row ${table[1]}`)
  expect(table[2][2] === '470회일부기록', `partial history: ${table[2][2]}`)
  expect(table[3][1] === '–' && table[3][5] === '–', `no luck row ${table[3]}`)
  // 배너별 운: 누구에게든 기록이 있는 배너만
  const banners = await page.locator('.compare-table').nth(1).locator('tbody tr th').allInnerTexts()
  expect(JSON.stringify(banners) === JSON.stringify(['캐릭터 이벤트 워프', '광추 이벤트 워프', '상시 워프']), `banners ${banners}`)
  expect((await page.locator('.compare-result b, .compare-result th b').count()) > 0, 'values missing')
  expect((await page.locator('.compare-result').innerHTML()).includes('&lt;b&gt;굵게'), 'memo was not escaped in the result')
  // 고른 계정을 바꾸면 앞의 결과는 치운다
  await pick(page, '80****013').uncheck()
  expect((await page.locator('.compare-result').count()) === 0, 'the old result stayed after changing the choice')
  return rank.map((row) => `${row.place}. ${row.name}`).join(', ')
})

await run('eight accounts at most', async (page) => {
  await open(page)
  const boxes = page.locator('.compare-option input')
  for (let i = 0; i < 8; i++) await boxes.nth(i).check()
  await page.getByText('8 / 8').waitFor()
  expect(await boxes.nth(8).isDisabled(), 'a ninth account should not be selectable')
  expect(await boxes.nth(0).isEnabled(), 'a chosen account must stay changeable')
  await boxes.nth(0).uncheck()
  expect(await boxes.nth(8).isEnabled(), 'after taking one out another can be chosen')
  return 'ok'
})

await run('the choice is remembered in this browser and accounts taken off the list are dropped', async (page, sent, context) => {
  await open(page)
  await pick(page, '80****011').check()
  await pick(page, '80****012').check()
  await pick(page, '80****015').check()
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.compare-option').first().waitFor()
  expect((await pick(page, '80****011').isChecked()) && (await pick(page, '80****012').isChecked()) && (await pick(page, '80****015').isChecked()), 'the chosen accounts were not kept')
  // 브라우저에는 목록의 이름만 남는다 (UID는 없다)
  const stored = await page.evaluate(() => localStorage.getItem('warpluck.compare.v1'))
  expect(stored.includes('keyAAAAAAAAAAAAAAAAAAA') && !/\d{6,}/.test(stored), `stored ${stored}`)
  // 한 계정이 목록에서 내려갔다
  await context.unroute('**/api/games/starrail/players')
  await context.route('**/api/games/starrail/players', (route) => route.fulfill({ json: { players: LISTED.filter((player) => player.uid !== '80****012') } }))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.compare-option').first().waitFor()
  await page.getByText('2 / 8').waitFor()
  await compareButton(page).click()
  await page.locator('.compare-result').waitFor()
  expect(JSON.stringify(sent.at(-1).keys) === JSON.stringify(['keyAAAAAAAAAAAAAAAAAAA', 'keyDDDDDDDDDDDDDDDDDDD']), `keys after unlisting: ${JSON.stringify(sent.at(-1).keys)}`)
  // 이상한 저장값으로도 열린다 (예전 모양의 uids는 버린다)
  await page.evaluate(() => localStorage.setItem('warpluck.compare.v1', '{"starrail":{"keys":[1,null,"x","short-name","keyCCCCCCCCCCCCCCCCCCC"],"uids":["800000015"]},"genshin":7}'))
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.compare-option').first().waitFor()
  await page.getByText('1 / 8').waitFor()
  expect(await pick(page, '80****013').isChecked(), 'the valid saved name should be kept')
  return 'ok'
})

await run(
  'an empty list says how accounts get on it',
  async (page) => {
    await open(page)
    await page.getByText('아직 저장한 계정이 없어요.').waitFor()
    expect(await compareButton(page).isDisabled(), 'nothing to compare')
    expect((await page.locator('.compare-pick a[href="#starrail"]').count()) >= 1, 'no link to the page where accounts are saved')
    return 'ok'
  },
  {},
  { players: (route) => route.fulfill({ json: { players: [] } }) },
)

/** 등록한 날과 오래된 계정 알림을 보는 목록. 지금은 2026-12-01 00:00 UTC (한국 시간 오전 9시)로 둔다 */
const AGES = [
  // 그저께 저장: 알림 없음. 등록은 한국 시간으로 3월 6일 0시 30분
  { key: 'keyAGE1AAAAAAAAAAAAAAA', uid: '80****101', memo: '최근', updatedAt: '2026-11-29T03:00:00Z', createdAt: '2026-03-05T15:30:00Z' },
  // 꼭 석 달 전(9월 1일 0시)에 저장: 알림
  { key: 'keyAGE2AAAAAAAAAAAAAAA', uid: '80****102', memo: '꼭 석 달', updatedAt: '2026-09-01T00:00:00Z', createdAt: '2026-05-01T03:00:00Z' },
  // 석 달에 1초 모자람: 알림 없음. 등록한 때를 적기 전에 저장한 계정
  { key: 'keyAGE3AAAAAAAAAAAAAAA', uid: '80****103', memo: '1초 모자람', updatedAt: '2026-09-01T00:00:01Z', createdAt: null },
  // 0.001초 모자람 (서버는 1초보다 잘게 보낸다): 알림 없음
  { key: 'keyAGE8AAAAAAAAAAAAAAA', uid: '80****108', memo: '조금 모자람', updatedAt: '2026-09-01T00:00:00.001Z', createdAt: null },
  // 1년 전(2025년 11월 30일)에 저장: 12달이 꽉 찼다. 등록한 때를 보내지 않는 예전 서버의 줄
  { key: 'keyAGE4AAAAAAAAAAAAAAA', uid: '80****104', memo: '1년', updatedAt: '2025-11-30T00:00:00Z' },
  // 8월 31일 낮에 저장: 11월에는 31일이 없지만 12월 1일이면 석 달이 꽉 찼다 (9·10·11월)
  { key: 'keyAGE5AAAAAAAAAAAAAAA', uid: '80****105', memo: '말일', updatedAt: '2026-08-31T12:00:00Z', createdAt: '2026-08-31T12:00:00Z' },
  // 앞날이나 못 읽는 날짜로 와도 깨지지 않고 알림도 없다
  { key: 'keyAGE6AAAAAAAAAAAAAAA', uid: '80****106', memo: '앞날', updatedAt: '2027-01-01T00:00:00Z', createdAt: '2027-01-01T00:00:00Z' },
  { key: 'keyAGE7AAAAAAAAAAAAAAA', uid: '80****107', memo: '이상한 날짜', updatedAt: '어제쯤', createdAt: '언젠가' },
]

for (const timezoneId of ['Asia/Seoul', 'America/Los_Angeles', 'Pacific/Kiritimati']) {
  await run(
    `${timezoneId}: the list says when each account was registered and warns about ones not saved for three months`,
    async (page) => {
      await open(page)
      const rows = Object.fromEntries(
        await page.locator('.compare-option').evaluateAll((items) =>
          items.map((item) => [
            item.querySelector('.compare-memo').textContent,
            {
              registered: item.querySelector('.compare-registered').textContent,
              saved: item.querySelector('.compare-saved').textContent,
              stale: item.querySelector('.compare-stale')?.textContent.replace(/\s+/g, ' ').trim() ?? null,
            },
          ]),
        ),
      )
      expect(Object.keys(rows).length === 8, `rows ${Object.keys(rows)}`)
      // 오래된 계정 알림: 마지막으로 저장한 지 꽉 찬 석 달부터. 어느 시간대에서 보아도 같다
      const warned = Object.entries(rows).filter(([, row]) => row.stale).map(([memo]) => memo)
      expect(JSON.stringify(warned) === JSON.stringify(['꼭 석 달', '1년', '말일']), `warned: ${warned}`)
      expect(rows['꼭 석 달'].stale === '△ 오랫동안 최신화가 안 된 UID예요 (3개월 전에 저장)', rows['꼭 석 달'].stale)
      expect(rows['1년'].stale === '△ 오랫동안 최신화가 안 된 UID예요 (12개월 전에 저장)', rows['1년'].stale)
      expect(rows['말일'].stale === '△ 오랫동안 최신화가 안 된 UID예요 (3개월 전에 저장)', rows['말일'].stale)
      // 등록한 날: 없으면(예전에 저장한 계정, 예전 서버) 모른다고 적는다
      expect(rows['1초 모자람'].registered === '등록한 날 모름' && rows['1년'].registered === '등록한 날 모름', `${rows['1초 모자람'].registered} / ${rows['1년'].registered}`)
      expect(rows['최근'].registered.startsWith('등록 2026. 3. ') && rows['최근'].saved.startsWith('마지막 저장 2026. 11. '), JSON.stringify(rows['최근']))
      if (timezoneId === 'Asia/Seoul') {
        expect(rows['최근'].registered === '등록 2026. 3. 6.', rows['최근'].registered)
        expect(rows['최근'].saved === '마지막 저장 2026. 11. 29. 오후 12:00', rows['최근'].saved)
      }
      // 못 읽는 날짜는 온 글자 그대로 보이고 화면은 깨지지 않는다
      expect(rows['이상한 날짜'].registered === '등록 언젠가' && rows['이상한 날짜'].saved === '마지막 저장 어제쯤', JSON.stringify(rows['이상한 날짜']))
      expect(!/NaN|undefined|Invalid/.test(await page.locator('.compare-list').innerText()), 'broken text in the list')
      // 알림은 고르는 칸의 이름에도 들어 있어서 화면 낭독기도 읽는다
      expect((await pick(page, '80****102').count()) === 1 && (await page.getByRole('checkbox', { name: /오랫동안 최신화가 안 된 UID예요/ }).count()) === 3, 'the warning is not part of the checkbox name')
      // 오래된 계정도 고를 수 있다 (알릴 뿐 막지 않는다)
      await pick(page, '80****102').check()
      expect(await pick(page, '80****102').isChecked(), 'a stale account could not be picked')
      expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}`)
      return warned.join(', ')
    },
    { timezoneId },
    { players: (route) => route.fulfill({ json: { players: AGES } }), clock: '2026-12-01T00:00:00Z' },
  )
}

await run(
  'a list whose registration time is not text shows the error line, not a broken page',
  async (page) => {
    await open(page)
    await page.locator('.compare-pick [role="alert"]').waitFor({ timeout: 10000 })
    expect((await page.locator('.crash').count()) === 0 && (await page.locator('.compare-option').count()) === 0, 'the page crashed or drew the broken list')
    return await page.locator('.compare-pick [role="alert"]').innerText()
  },
  {},
  { players: (route) => route.fulfill({ json: { players: [{ ...LISTED[0], createdAt: 20261130 }] } }) },
)

await run(
  'the list failing shows a message instead of breaking the page',
  async (page) => {
    await open(page)
    await page.locator('.compare-pick [role="alert"]').waitFor({ timeout: 10000 })
    expect((await page.locator('.crash').count()) === 0, 'the page crashed')
    expect(await compareButton(page).isDisabled(), 'nothing to compare without the list')
    return await page.locator('.compare-pick [role="alert"]').innerText()
  },
  {},
  { players: (route) => route.fulfill({ status: 502, contentType: 'text/html', body: '<html>bad gateway</html>' }) },
)

await run('an answer that arrives after the choice changed is thrown away', async (page, sent, context) => {
  // 비교 답이 늦게 온다
  await context.unroute('**/api/games/starrail/compare')
  let release
  const held = new Promise((resolve) => (release = resolve))
  await context.route('**/api/games/starrail/compare', async (route) => {
    const keys = route.request().postDataJSON().keys
    await held
    await route.fulfill({ json: { players: keys.map((key) => ({ ...LISTED.find((p) => p.key === key), ...COMPARED[key] })) } })
  })
  await open(page)
  for (const uid of ['80****011', '80****012', '80****015']) await pick(page, uid).check()
  await compareButton(page).click()
  await page.getByRole('button', { name: '비교하는 중…' }).waitFor()
  // 답이 오기 전에 하나를 뺀다: 단추는 다시 누를 수 있고, 늦게 온 답(세 계정)은 보이지 않는다
  await pick(page, '80****015').uncheck()
  expect(await compareButton(page).isEnabled(), 'the button should be usable again after changing the choice')
  release()
  await page.waitForTimeout(500)
  expect((await page.locator('.compare-result').count()) === 0, 'a result for the old choice was shown')
  return 'ok'
})

for (const [label, players] of [
  ['a null entry', [null]],
  ['an entry without numbers', [{ key: 'keyAAAAAAAAAAAAAAAAAAA', uid: '80****011', memo: null, updatedAt: '2026-11-28T02:00:00Z' }]],
  ['a broken banner list', [{ ...LISTED[0], ...COMPARED.keyAAAAAAAAAAAAAAAAAAA, pools: 'none' }]],
  ['a text where a number should be', [{ ...LISTED[0], ...COMPARED.keyAAAAAAAAAAAAAAAAAAA, overall: { topPercent: '12.3', fiveStarCount: 9 } }]],
]) {
  await run(`a compare answer with ${label} shows the error line, not a broken page`, async (page, sent, context) => {
    await context.unroute('**/api/games/starrail/compare')
    await context.route('**/api/games/starrail/compare', (route) => route.fulfill({ json: { players } }))
    await open(page)
    await pick(page, '80****011').check()
    await pick(page, '80****012').check()
    await compareButton(page).click()
    await page.getByText('서버 응답을 읽지 못했어요').waitFor({ timeout: 5000 })
    expect((await page.locator('.crash').count()) === 0 && (await page.locator('.compare-result').count()) === 0, 'the page broke or showed a result')
    expect(await compareButton(page).isEnabled(), 'the button should be usable again')
    return 'ok'
  })
}

await run(
  'a list with a broken entry shows the error line',
  async (page) => {
    await open(page)
    await page.locator('.compare-pick [role="alert"]').waitFor({ timeout: 5000 })
    expect((await page.locator('.crash').count()) === 0, 'the page crashed')
    return await page.locator('.compare-pick [role="alert"]').innerText()
  },
  {},
  { players: (route) => route.fulfill({ json: { players: [LISTED[0], { key: 5 }, null] } }) },
)

await run('saving a UID asks for a memo and the owner can change it or leave the list', async (page, sent, context) => {
  // 기록 URL로 불러온 결과를 흉내 낸다: 결과는 샘플 분석을 빌려 쓰고 UID만 가린 값으로
  const demo = await (await context.request.get(`${BASE}/api/games/starrail/demo?seed=5`)).json()
  const job = { id: 'job-e2e-1', game: 'starrail', status: 'DONE', progress: null, report: { ...demo, uid: '81****678' }, error: null, saved: null, savable: true, linked: [] }
  const calls = []
  const saved = (listed, memo) => ({ updatedAt: '2026-11-28T03:00:00Z', storedRecords: demo.recordCount, addedRecords: demo.recordCount, listed, memo })
  await context.route('**/api/games/starrail/analyze', (route) => route.fulfill({ status: 202, json: { ...job, status: 'RUNNING', report: null } }))
  await context.route('**/api/jobs/job-e2e-1', (route) => route.fulfill({ json: job }))
  await context.route('**/api/jobs/job-e2e-1/save', (route) => {
    const body = route.request().postDataJSON()
    calls.push(['save', body])
    // 서버는 메모의 앞뒤 공백과 이어진 공백을 다듬어 돌려준다
    job.saved = saved(body.listed, body.memo.trim().replace(/\s+/g, ' ') || null)
    return route.fulfill({ json: job })
  })
  await context.route('**/api/jobs/job-e2e-1/listing', (route) => {
    const body = route.request().postDataJSON()
    calls.push([route.request().method(), body])
    job.saved = saved(body.listed, body.memo.trim() || null)
    return route.fulfill({ json: job })
  })
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.locator('textarea, input[type="url"], input[type="text"]').first().fill('https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=e2e')
  await page.getByRole('button', { name: /분석하기/ }).first().click()
  const panel = page.locator('.save-panel')
  await panel.waitFor({ timeout: 20000 })
  // 저장하기 전: 메모 칸과, 목록에 무엇이 보이는지 안내
  const before = await panel.innerText()
  expect(before.includes('운 비교 목록에 가린 UID(81****678)와 메모가 올라가요'), before)
  const memo = panel.getByLabel(/메모/)
  expect((await memo.getAttribute('maxlength')) === '30', 'memo length limit')
  await memo.fill('  민수   본계 ')
  await panel.getByRole('button', { name: 'UID로 저장하기' }).click()
  await panel.getByText('운 비교 목록에 올라 있어요.').waitFor()
  expect(JSON.stringify(calls[0]) === JSON.stringify(['save', { listed: true, memo: '  민수   본계 ' }]), `save body ${JSON.stringify(calls[0])}`)
  expect((await panel.innerText()).includes('가린 UID(81****678)와 메모 "민수 본계"'), await panel.innerText())
  // 칸은 서버가 다듬은 메모로 다시 채운다. 고치기 전에는 "메모 저장"을 누를 수 없다
  expect((await panel.getByLabel(/메모/).inputValue()) === '민수 본계', `memo field: ${await panel.getByLabel(/메모/).inputValue()}`)
  expect(await panel.getByRole('button', { name: '메모 저장' }).isDisabled(), 'nothing to save yet')
  await panel.getByLabel(/메모/).fill('민수 부계')
  await panel.getByRole('button', { name: '메모 저장' }).click()
  await panel.getByText('메모 "민수 부계"').waitFor()
  expect(JSON.stringify(calls[1]) === JSON.stringify(['PUT', { listed: true, memo: '민수 부계' }]), `listing body ${JSON.stringify(calls[1])}`)
  // 목록에서 내리기, 다시 올리기
  await panel.getByRole('button', { name: '목록에서 내리기' }).click()
  await panel.getByText('운 비교 목록에서 내려 둔 계정이에요.').waitFor()
  expect(calls[2][1].listed === false, `unlist body ${JSON.stringify(calls[2])}`)
  await panel.getByRole('button', { name: '운 비교 목록에 올리기' }).click()
  await panel.getByText('운 비교 목록에 올라 있어요.').waitFor()
  expect(calls[3][1].listed === true && calls[3][1].memo === '민수 부계', `relist body ${JSON.stringify(calls[3])}`)
  // 화면 어디에도 UID 전체는 없다 (결과의 UID는 서버가 가려서 준다)
  expect(!/812345678/.test(await page.locator('body').innerText()), 'a full UID is on the page')
  await page.evaluate(axeSource)
  const v = await page.evaluate(async () => (await window.axe.run(document)).violations.map((x) => `${x.id}:${x.nodes.length}`))
  expect(v.length === 0, `axe ${v}`)
  await panel.screenshot({ path: out('save-panel.png') })
  return calls.map(([kind]) => kind).join(', ')
})

for (const [label, options] of [
  ['pc-dark', { colorScheme: 'dark' }],
  ['phone-light', { ...devices['iPhone SE'], colorScheme: 'light' }],
]) {
  await run(
    `${label}: fits the screen and passes the accessibility check`,
    async (page) => {
      await open(page)
      for (const uid of ['80****011', '80****012', '80****013', '80****015']) await pick(page, uid).check()
      await compareButton(page).click()
      await page.locator('.compare-result').waitFor()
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

await run(
  'real server: the list never has a full UID and unknown names compare to nothing',
  async (page) => {
    for (const game of ['genshin', 'starrail', 'zzz', 'wuwa']) {
      const list = await (await page.request.get(`${BASE}/api/games/${game}/players`)).json()
      expect(Array.isArray(list.players), `${game}: players is not a list`)
      expect(new Set(list.players.map((player) => player.key)).size === list.players.length, `${game}: the same name twice`)
      for (const player of list.players) {
        expect(/^[A-Za-z0-9_-]{22}$/.test(player.key), `${game}: key ${player.key}`)
        expect(player.uid.includes('*') && !/^\d+$/.test(player.uid), `${game}: UID is not masked: ${player.uid}`)
        expect(player.memo === null || (typeof player.memo === 'string' && [...player.memo].length <= 30), `${game}: memo ${player.memo}`)
        // 등록한 때: 없거나(적기 전에 저장한 계정, 아직 예전 서버) 마지막으로 저장한 때보다 늦지 않은 날짜
        expect(player.createdAt == null || (Date.parse(player.createdAt) <= Date.parse(player.updatedAt) + 1000), `${game}: createdAt ${player.createdAt} updatedAt ${player.updatedAt}`)
      }
    }
    // 모르는 이름으로는 아무것도 나오지 않는다
    const compared = await page.request.post(`${BASE}/api/games/starrail/compare`, { data: { keys: ['AAAAAAAAAAAAAAAAAAAAAA'] } })
    expect(compared.status() === 200, `compare ${compared.status()}`)
    const body = await compared.json()
    expect(Array.isArray(body.players) && body.players.length === 0, JSON.stringify(body))
    // 이름 모양이 아닌 것(UID, 제어 문자, 한글)은 거절한다: 서버 오류(500)가 나면 안 된다
    for (const odd of ['100000001', 'no-such-name', '\u0000AAAAAAAAAAAAAAAAAAAAA', '키키키키키키키키키키키키키키키키키키키키키키']) {
      const refused = await page.request.post(`${BASE}/api/games/starrail/compare`, { data: { keys: [odd] } })
      expect(refused.status() === 400, `odd key ${JSON.stringify(odd)} → ${refused.status()}`)
    }
    const none = await page.request.post(`${BASE}/api/games/starrail/compare`, { data: {} })
    expect(none.status() === 400 && (await none.json()).detail.includes('골라 주세요'), `empty compare ${none.status()}`)
    // 화면도 실제 목록으로 열린다
    await open(page)
    await page.locator('.compare-list, .compare-pick .muted').first().waitFor()
    expect((await page.locator('.compare-pick [role="alert"]').count()) === 0, 'the real list failed to load')
    return 'ok'
  },
  {},
  { real: true },
)

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
