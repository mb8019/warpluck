// 보스 파티(#게임/party): 참가·탈퇴, 갈 보스·잡은 보스 체크, 보스 넣기·빼기, 파티 관리.
// 대부분은 파티 API를 흉내 낸다 (라이브에서도 돈다). 이름이 "real"로 시작하는 항목은 로컬 스택의 디스코드 흉내 서버가 있을 때만
// 두 사람이 실제로 로그인해서 끝까지 돌린다 (끝나면 계정을 지워서 남는 것이 없다).
// 쓰는 법: node tests/party.mjs <base>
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
const shot = (name) => new URL(`../out/party-${name}.png`, import.meta.url).pathname
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}:${v.nodes[0].html.slice(0, 120)}`))
}
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
const URL_PARTY = `${BASE}/#maplestory/party`
const INVITE = 'abcdefghijkmnpqrstuv'
const FACE = 'https://cdn.discordapp.com/avatars/900000000000000001/8342729096ea3675442027381ff50dfe.png?size=64'
const GONE = FACE.replace('8342', '0000')
const member = (id, name, me = false, username = null, avatar = null) => ({ id, name, username, avatar, me })
const boss = (id, name, going = [], cleared = false, period = 'week') => ({ id, name, period, going, cleared })
/** 게임마다 비워지는 때가 다르다 */
const ends = (game) => ({ weekEnds: { maplestory: '2027-01-06T15:00:00Z', lostark: '2027-01-05T21:00:00Z' }[game] ?? '2027-01-07T15:00:00Z', monthEnds: '2027-01-31T15:00:00Z' })
const PARTY = () => ({
  id: 'p1',
  game: 'maplestory',
  ...ends('maplestory'),
  name: '목요일 보스팟',
  members: [member('m1', '민수', true, 'minsu_01', FACE), member('m2', '지영', false, 'jiyoung', GONE), member('m3', '현우')],
  // 일부러 표의 순서와 다르게: 화면은 표의 순서대로, 직접 적은 것은 맨 뒤에 보인다
  bosses: [boss('b4', '길드 레이드'), boss('b3', '하드 검은 마법사', ['m2'], false, 'month'), boss('b2', '하드 윌', ['m2', 'm3']), boss('b1', '하드 루시드', ['m1'], true)],
})

/** 참가할 수 있는 파티: 다른 게임 것이 먼저 오고, 하나는 꽉 찼다 */
const OPEN = () => [
  { id: 'o1', game: 'starrail', name: '레일 모임', members: [member('x1', '현우', false, 'hyunwoo')], bosses: [], full: false },
  { id: 'o2', game: 'maplestory', name: '초보 환영', members: [member('x2', '지영', false, 'jiyoung', FACE)], bosses: ['하드 루시드', '하드 윌'], full: false },
  { id: 'o3', game: 'maplestory', name: '꽉 찬 파티', members: Array.from({ length: 12 }, (_, i) => member(`f${i}`, `사람${i}`)), bosses: [], full: true },
]

/** 흉내 낸 서버. state를 바꾸면 다음 답이 바뀐다. fail: 바꾸는 요청에 줄 상태 코드, list: GET에 줄 상태 코드, slow: 체크 답을 늦추는 시간 */
async function fake(context, start = {}) {
  const state = { enabled: true, user: { name: '민수' }, parties: [PARTY()], open: OPEN(), fail: null, list: null, slow: 0, calls: [], ...start }
  const problem = (route, status, detail) => route.fulfill({ status, contentType: 'application/problem+json', body: JSON.stringify({ status, detail }) })
  const view = (route) => route.fulfill({ json: { parties: state.parties, open: state.open } })
  // 한 사람은 사진이 있고, 한 사람은 예전 주소라 못 받는다
  await context.route('https://cdn.discordapp.com/**', (route) => (route.request().url() === FACE ? route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64"><rect width="64" height="64" fill="#5865f2"/></svg>' }) : route.fulfill({ status: 404 })))
  await context.route('**/api/auth/me', (route) => route.fulfill({ json: { enabled: state.enabled, user: state.enabled ? state.user : null } }))
  await context.route('**/api/account', (route) => (state.user ? route.fulfill({ json: { name: state.user.name, codes: {}, players: [] } }) : problem(route, 401, '로그인이 풀렸어요. 다시 로그인해 주세요.')))
  await context.route('**/api/account/settings', (route) => route.fulfill({ json: { owner: 'o', settings: {} } }))
  await context.route(/\/api\/party(\/.*)?$/, async (route) => {
    const method = route.request().method()
    const path = new URL(route.request().url()).pathname.split('/').slice(3)
    const body = route.request().postDataJSON()
    state.calls.push([method, path.join('/'), body])
    if (!state.user) return problem(route, 401, '로그인이 풀렸어요. 다시 로그인해 주세요.')
    if (method === 'GET') return state.list ? problem(route, state.list, '안 돼요.') : view(route)
    if (state.fail) return problem(route, state.fail, '파티나 보스를 찾지 못했어요.')
    if (path[1] === 'join') {
      const found = state.open.find((p) => p.id === path[0])
      if (!found) return problem(route, 404, '파티나 보스를 찾지 못했어요.')
      state.open = state.open.filter((p) => p !== found)
      state.parties.push({ ...found, ...ends(found.game), members: [...found.members, member('me', '민수', true, 'minsu_01')], bosses: found.bosses.map((name, i) => boss(`j${i}`, name)) })
      return view(route)
    }
    if (path.length === 0) {
      state.parties.push({ id: `n${state.parties.length}`, game: body.game, ...ends(body.game), name: body.name.trim(), members: [member('n', '민수', true)], bosses: [] })
      return view(route)
    }
    const party = state.parties.find((p) => p.id === path[0])
    if (path[1] === 'bosses' && method === 'POST') party.bosses.push(boss(`n${state.calls.length}`, body.name, [], false, body.period))
    if (path[1] === 'bosses' && method === 'DELETE') party.bosses = party.bosses.filter((b) => b.id !== path[2])
    const target = party.bosses.find((b) => b.id === path[2])
    const me = party.members.find((m) => m.me).id
    if (path[3] === 'going') target.going = body.on ? [...target.going.filter((id) => id !== me), me] : target.going.filter((id) => id !== me)
    if (path[3] === 'cleared') target.cleared = body.on
    if (path[1] === 'members') {
      if (path[2] === me) {
        state.parties = state.parties.filter((p) => p !== party)
        party.members = party.members.filter((m) => m.id !== me)
        if (party.members.length) state.open.unshift({ id: party.id, game: party.game, name: party.name, members: party.members, bosses: party.bosses.map((b) => b.name), full: false })
      }
      else party.members = party.members.filter((m) => m.id !== path[2])
    }
    if (path.length === 1 && method === 'PUT') party.name = body.name
    if (path.length === 1 && method === 'DELETE') state.parties = state.parties.filter((p) => p !== party)
    // 답은 이 순간의 것으로 정해 두고 늦게 준다
    const answer = JSON.stringify({ parties: state.parties, open: state.open })
    if (state.slow) await new Promise((resolve) => setTimeout(resolve, state.slow))
    return route.fulfill({ contentType: 'application/json', body: answer }).catch(() => {})
  })
  return state
}

async function run(name, fn, options = {}) {
  if (process.env.ONLY && !new RegExp(process.env.ONLY).test(name)) return
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL|CONNECTION_RESET|status of (400|401|404|500|502)/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 900)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 50)}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}

const row = (page, name) => page.locator('.party-bosses > li', { has: page.locator('b', { hasText: name }) })
const going = (page, name) => page.getByRole('checkbox', { name: `${name} 갈게요` })
const cleared = (page, name) => page.getByRole('checkbox', { name: `${name} 잡음` })
const posted = (state) => state.calls.filter(([method, path]) => method !== 'GET')

await run('login off: says it is getting ready and asks the server for nothing', async (page, context) => {
  const state = await fake(context, { enabled: false })
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await page.locator('.party', { hasText: '디스코드 로그인이 아직 준비 중이라' }).waitFor()
  expect(state.calls.length === 0 && (await page.locator('.party a[href^="/api/auth"]').count()) === 0, 'a login link or a party request while login is off')
})

const open = (page, name) => page.locator('.party-open > li', { has: page.getByRole('heading', { name }) })

await run('logged out: login comes first, and an old invite link just opens the party screen', async (page, context) => {
  const state = await fake(context, { user: null })
  await page.goto(`${URL_PARTY}/${INVITE}`, { waitUntil: 'networkidle' })
  await page.getByRole('heading', { name: '보스 파티', exact: true, level: 2 }).waitFor()
  expect(page.url() === URL_PARTY, `the invite stayed in the address: ${page.url()}`)
  expect((await page.locator('.party-login').getAttribute('href')) === '/api/auth/discord/login?page=maplestory%2Fparty', 'login link')
  expect((await page.locator('.party-open').count()) === 0 && state.calls.length === 0, 'parties asked for before the login')
})

await run('joining and leaving: every party is listed after the login, one button goes in and one goes out', async (page, context) => {
  const state = await fake(context, { parties: [] })
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  // 지금 보고 있는 게임의 파티가 먼저
  const names = (await page.locator('.party-open h3').allInnerTexts()).map((text) => text.replace(/\s+/g, ' '))
  expect(JSON.stringify(names) === JSON.stringify(['초보 환영 메이플', '꽉 찬 파티 메이플', '레일 모임 스타레일']), names.join('|'))
  const text = (await open(page, '초보 환영').innerText()).replace(/\s+/g, ' ')
  expect(text.includes('지영 @jiyoung') && text.includes('하드 루시드 · 하드 윌'), text)
  expect(await open(page, '꽉 찬 파티').getByRole('button', { name: '자리 없음' }).isDisabled(), 'a full party can be joined')
  let problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
  await page.screenshot({ path: shot('open'), fullPage: true })

  await page.getByRole('button', { name: '초보 환영 참가' }).click()
  await row(page, '하드 루시드').waitFor()
  await open(page, '초보 환영').waitFor({ state: 'detached' })
  // 탈퇴: 한 번 묻고, 취소하면 그대로다. 파티장이 아니면 관리 단추가 없다
  expect((await page.getByRole('button', { name: '파티 관리' }).count()) === 0, 'a member can manage')
  await page.getByRole('button', { name: '초보 환영 탈퇴' }).click()
  await page.getByText('초보 환영을 탈퇴할까요? 내 체크가 지워져요.').waitFor()
  problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
  await page.getByRole('button', { name: '취소' }).click()
  expect(posted(state).length === 1, 'cancel sent something')
  await page.getByRole('button', { name: '초보 환영 탈퇴' }).click()
  await page.getByRole('button', { name: '탈퇴하기' }).click()
  await open(page, '초보 환영').waitFor()
  expect(JSON.stringify(posted(state).map(([method, path]) => `${method} ${path}`)) === JSON.stringify(['POST o2/join', 'DELETE o2/members/me']), JSON.stringify(posted(state)))

  // 그 사이 없어진 파티: 까닭을 말하고 목록에서 뺀다
  state.open = state.open.filter((p) => p.id !== 'o1')
  await page.getByRole('button', { name: '레일 모임 참가' }).click()
  await page.locator('.party-error', { hasText: '찾지 못했어요' }).waitFor()
  await open(page, '레일 모임').waitFor({ state: 'detached' })
})

await run('no other party, and a server that does not know the open list yet', async (page, context) => {
  const state = await fake(context, { open: [] })
  for (const answer of [[], undefined]) {
    state.open = answer
    await page.goto('about:blank')
    await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
    await page.getByText('지금은 다른 파티가 없어요.').waitFor()
    await page.getByRole('heading', { name: '목요일 보스팟' }).waitFor()
  }
  state.open = [{ ...OPEN()[0], members: null }]
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.party-error', { hasText: '서버 응답을 읽지 못했어요' }).waitFor()
})

await run('the list: order of the boss table, who goes, totals, and when it empties', async (page, context) => {
  await fake(context)
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await page.getByRole('heading', { name: '목요일 보스팟' }).waitFor()
  const names = await page.locator('.party-boss b').allInnerTexts()
  expect(JSON.stringify(names) === JSON.stringify(['하드 루시드', '하드 윌', '하드 검은 마법사', '길드 레이드']), `order ${names}`)
  const sum = (await page.locator('.party-sum').innerText()).replace(/\s+/g, ' ')
  expect(sum === '4마리 중 1마리 잡았고, 나는 1마리에 가요.', sum)
  const goers = (await row(page, '하드 윌').locator('.party-going').innerText()).replace(/\s+/g, ' ')
  expect(goers === '2명 지영 현우', goers)
  // 프로필: 사진(못 받으면 이름의 첫 글자), 이름, 하나뿐인 디스코드 아이디
  const people = (await page.locator('.party-head .party-members li').allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
  expect(JSON.stringify(people) === JSON.stringify(['민수 (나) @minsu_01', '지영 @jiyoung', '현우']), people.join('|'))
  await page.waitForFunction(() => document.querySelectorAll('.party-head .party-members img').length === 1)
  expect((await page.locator('.party-head .party-members img').getAttribute('src')) === FACE && (await page.locator('.party-head .party-members [data-initial]').evaluateAll((all) => all.map((e) => e.dataset.initial).join(''))) === '지현', 'faces')
  expect((await row(page, '길드 레이드').innerText()).includes('아직 간다는 사람이 없어요'), 'nobody')
  const hint = await page.locator('.party-bosses + .hint').innerText()
  // 2027-01-07은 목요일, 2027-02-01은 월요일
  expect(hint === '체크는 1월 7일 (목) 0시에 비워져요. 월간 보스는 2월 1일 (월) 0시예요.', hint)
  expect((await going(page, '하드 루시드').isChecked()) && !(await going(page, '하드 윌').isChecked()) && (await cleared(page, '하드 루시드').isChecked()), 'checks')
  const problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
  await page.screenshot({ path: shot('pc'), fullPage: true })
})

await run('checks show at once, quick clicks end in the last state, and a refused one is put back with the reason', async (page, context) => {
  const state = await fake(context, { slow: 400 })
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await going(page, '하드 윌').click()
  expect(await going(page, '하드 윌').isChecked(), 'the check waited for the server')
  expect((await row(page, '하드 윌').innerText()).includes('3명'), await row(page, '하드 윌').innerText())
  // 첫 답이 오기 전에 둘을 더 누른다: 중간에 풀려 보이지 않는다
  await cleared(page, '하드 윌').click()
  await going(page, '길드 레이드').click()
  for (let i = 0; i < 16; i++) {
    expect((await going(page, '하드 윌').isChecked()) && (await cleared(page, '하드 윌').isChecked()) && (await going(page, '길드 레이드').isChecked()), `a check flickered at ${i * 100}ms`)
    await page.waitForTimeout(100)
  }
  expect(JSON.stringify(posted(state)) === JSON.stringify([['PUT', 'p1/bosses/b2/going', { on: true }], ['PUT', 'p1/bosses/b2/cleared', { on: true }], ['PUT', 'p1/bosses/b4/going', { on: true }]]), JSON.stringify(posted(state)))
  state.slow = 0
  state.fail = 404
  await going(page, '하드 루시드').click()
  await page.locator('.party-error', { hasText: '찾지 못했어요' }).waitFor()
  await page.waitForFunction(() => [...document.querySelectorAll('.party-bosses > li')].find((li) => li.textContent.includes('하드 루시드')).querySelector('input').checked)
  // 인터넷이 끊겨 되돌릴 자료도 못 받으면 마지막으로 받은 것으로 되돌린다
  state.list = 500
  await cleared(page, '하드 윌').click()
  await page.waitForFunction(() => [...document.querySelectorAll('.party-bosses > li')].find((li) => li.textContent.includes('하드 윌')).querySelectorAll('input')[1].checked)
  state.list = null
  state.fail = null
  await page.getByRole('button', { name: '다시 받기' }).click()
  await page.locator('.party-error').waitFor({ state: 'detached' })
})

await run('a friend\'s change and a new party come in while the screen is open', async (page, context) => {
  const state = await fake(context)
  await page.clock.install()
  await page.goto(URL_PARTY)
  await row(page, '하드 윌').waitFor()
  state.parties[0].bosses.find((b) => b.id === 'b2').going = ['m3']
  state.open.push({ id: 'o9', game: 'zzz', name: '방금 만든 파티', members: [member('z', '수아')], bosses: [], full: false })
  await page.clock.runFor(31_000)
  await open(page, '방금 만든 파티').waitFor()
  await row(page, '하드 윌').locator('.party-going', { hasText: /^1명현우$/ }).waitFor()
})

await run('bosses: picking a tier adds it, pressing again or 빼기 removes it, and a name can be typed', async (page, context) => {
  const state = await fake(context)
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await page.getByRole('button', { name: '보스 넣기·빼기' }).click()
  const tier = (name) => page.locator('.party-tiers').getByRole('button', { name, exact: true })
  expect((await tier('하드 루시드').getAttribute('aria-pressed')) === 'true' && (await tier('노멀 루시드').getAttribute('aria-pressed')) === 'false', 'pressed tiers')
  expect((await page.locator('.party-choices li', { hasText: '시그너스' }).count()) === 0, 'a daily boss is offered')
  await tier('익스트림 검은 마법사').click()
  await row(page, '익스트림 검은 마법사').getByText('월간').waitFor()
  await tier('노멀 스우').click()
  await row(page, '노멀 스우').waitFor()
  expect(JSON.stringify(posted(state).map(([, , body]) => body)) === JSON.stringify([{ name: '익스트림 검은 마법사', period: 'month' }, { name: '노멀 스우', period: 'week' }]), JSON.stringify(posted(state)))
  await tier('노멀 스우').click()
  await row(page, '노멀 스우').waitFor({ state: 'detached' })
  await page.getByLabel('목록에 없으면 직접 적기').fill('카이 <b>레이드</b>')
  await page.keyboard.press('Enter')
  await row(page, '카이 <b>레이드</b>').waitFor()
  // 월간 보스를 직접 적으면 월간으로 들어간다
  await page.getByRole('button', { name: '하드 검은 마법사 빼기' }).click()
  await row(page, '하드 검은 마법사').waitFor({ state: 'detached' })
  await page.getByLabel('목록에 없으면 직접 적기').fill(' 하드  검은 마법사 ')
  await page.keyboard.press('Enter')
  for (let i = 0; i < 30 && posted(state).at(-1)[2]?.period !== 'month'; i++) await page.waitForTimeout(100)
  expect(posted(state).at(-1)[2].period === 'month', JSON.stringify(posted(state).at(-1)))
  await page.getByRole('button', { name: '길드 레이드 빼기' }).click()
  await row(page, '길드 레이드').waitFor({ state: 'detached' })
  const problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
})

await run('managing: the leader renames, removes a friend, and deletes after a question', async (page, context) => {
  const state = await fake(context)
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await page.getByRole('button', { name: '파티 관리' }).click()
  await page.locator('.party-box').getByLabel('파티 이름').fill('새 이름')
  await page.getByRole('button', { name: '이름 바꾸기' }).click()
  await page.getByRole('heading', { name: '새 이름' }).waitFor()
  const before = posted(state).length
  await page.getByRole('button', { name: '현우 내보내기' }).click()
  await page.getByText('현우 님을 내보낼까요? 이 파티에는 다시 들어올 수 없어요.').waitFor()
  await page.getByRole('button', { name: '취소' }).click()
  expect(posted(state).length === before, 'cancel sent something')
  await page.getByRole('button', { name: '현우 내보내기' }).click()
  await page.getByRole('button', { name: '내보내기', exact: true }).click()
  await page.getByRole('heading', { name: '파티원 2명' }).waitFor()
  const problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
  await page.getByRole('button', { name: '파티 없애기' }).click()
  await page.getByRole('button', { name: '없애기', exact: true }).click()
  await page.getByRole('heading', { name: '파티 만들기' }).waitFor()
  await page.getByLabel('파티 이름').fill('  우리  ')
  await page.keyboard.press('Enter')
  await page.getByRole('heading', { name: '우리 메이플' }).waitFor()
  await page.getByText('지금은 혼자예요.').waitFor()
})

await run('several parties of several games: the game is chosen when making one, other games type the name, every game shows them all', async (page, context) => {
  const state = await fake(context)
  await page.goto(`${BASE}/#starrail/party`, { waitUntil: 'networkidle' })
  // 다른 게임에서 열어도 메이플 파티가 보이고, 새 파티는 보고 있던 게임이 골라져 있다
  await page.getByRole('heading', { name: '목요일 보스팟 메이플' }).waitFor()
  const game = page.getByLabel('게임', { exact: true }).last()
  expect((await game.inputValue()) === 'starrail', await game.inputValue())
  expect((await game.locator('option').count()) >= 11, 'games to choose')
  for (const [slug, name, when] of [['starrail', '주간 보스', '금요일 0시'], ['lostark', '토요일 레이드', '수요일 오전 6시']]) {
    await game.selectOption(slug)
    await page.getByText(`체크는 매주 ${when}에 비워져요.`).waitFor()
    await page.getByLabel('파티 이름').fill(name)
    await page.keyboard.press('Enter')
    await page.getByRole('heading', { name }).waitFor()
  }
  expect(JSON.stringify(posted(state).map(([, , body]) => body)) === JSON.stringify([{ game: 'starrail', name: '주간 보스' }, { game: 'lostark', name: '토요일 레이드' }]), JSON.stringify(posted(state)))
  const card = page.locator('section.party', { has: page.getByRole('heading', { name: '주간 보스' }) })
  await card.getByRole('button', { name: '보스 넣기·빼기' }).click()
  expect((await page.locator('.party-choices').count()) === 0, 'maple bosses in a star rail party')
  await card.getByLabel('보스나 레이드 이름').fill('하드 검은 마법사')
  await page.keyboard.press('Enter')
  await card.locator('.party-boss b').waitFor()
  expect(JSON.stringify(posted(state).at(-1)[2]) === JSON.stringify({ name: '하드 검은 마법사', period: 'week' }), JSON.stringify(posted(state).at(-1)))
  const ark = page.locator('section.party', { has: page.getByRole('heading', { name: '토요일 레이드 로아' }) })
  await ark.getByRole('button', { name: '보스 넣기·빼기' }).click()
  await ark.getByLabel('보스나 레이드 이름').fill('토요일 레이드')
  await page.keyboard.press('Enter')
  await ark.getByText('체크는 1월 6일 (수) 오전 6시에 비워져요.').waitFor()
  await card.getByText('체크는 1월 8일 (금) 0시에 비워져요.').waitFor()
  const problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
  await page.screenshot({ path: shot('many'), fullPage: true })
})

await run('strange answers: an old server, a failing server, a wrong shape, and a login that ended', async (page, context) => {
  const state = await fake(context, { list: 404 })
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await page.getByText('보스 파티는 아직 준비 중이에요.').waitFor()
  state.list = 500
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.party-error').waitFor()
  state.list = null
  state.parties = [{ ...PARTY(), members: null }]
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.party-error', { hasText: '서버 응답을 읽지 못했어요' }).waitFor()
  state.parties = [PARTY()]
  await page.getByRole('button', { name: '다시 받기' }).click()
  await going(page, '하드 윌').waitFor()
  state.user = null
  await going(page, '하드 윌').click()
  await page.locator('.party-login').waitFor()
})

await run('a 320px phone in the light theme: long names do not push the page wide', async (page, context) => {
  const party = PARTY()
  party.name = 'W'.repeat(20)
  party.members = Array.from({ length: 12 }, (_, i) => member(`m${i}`, `아주긴디스코드이름${'ㅋ'.repeat(20)}${i}`, i === 0, `u${'w'.repeat(30)}`, FACE))
  party.bosses.push(boss('long', 'M'.repeat(30), party.members.map((m) => m.id)))
  await fake(context, { parties: [party] })
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  await page.getByRole('button', { name: '보스 넣기·빼기' }).click()
  await page.getByRole('button', { name: '파티 관리' }).click()
  await page.getByRole('button', { name: /11 내보내기$/ }).click()
  expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}px`)
  const problems = await axe(page)
  expect(problems.length === 0, problems.join(' | '))
}, { ...devices['iPhone 13'], viewport: { width: 320, height: 700 }, defaultBrowserType: undefined, colorScheme: 'light' })

await run('phone picture', async (page, context) => {
  await fake(context)
  await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
  expect((await overflow(page)) <= 0, 'overflow')
  await page.screenshot({ path: shot('phone'), fullPage: true })
  await page.getByRole('button', { name: '보스 넣기·빼기' }).click()
  await page.getByRole('button', { name: '파티 관리' }).click()
  await page.screenshot({ path: shot('phone-open'), fullPage: true })
}, { ...devices['iPhone 13'], viewport: { width: 375, height: 812 }, defaultBrowserType: undefined })

const MOCK_DISCORD = 'http://172.17.0.1:9012'
const started = await fetch(`${BASE}/api/auth/discord/login`, { redirect: 'manual' })
if ((started.headers.get('location') ?? '').startsWith(`${MOCK_DISCORD}/oauth2/authorize?`)) {
  await run('real login (mock discord): two people share a party without any link, to the end', async (page, context) => {
    const as = (ctx, id, name) => ctx.addCookies([{ name: 'mockuser', value: encodeURIComponent(`${id}:e2e${id.slice(-3)}:${name}:8342729096ea3675442027381ff50dfe`), url: MOCK_DISCORD }])
    await as(context, '900000000000000301', '파티 민수')
    await page.goto(URL_PARTY, { waitUntil: 'networkidle' })
    await page.locator('.party-login').click()
    await page.getByLabel('파티 이름').fill('진짜 파티')
    await page.keyboard.press('Enter')
    await page.getByRole('heading', { name: '진짜 파티' }).waitFor()
    await page.getByRole('button', { name: '보스 넣기·빼기' }).click()
    await page.locator('.party-tiers').getByRole('button', { name: '하드 루시드', exact: true }).click()
    await going(page, '하드 루시드').check()

    const other = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR' })
    for (const c of [context, other]) await c.route('https://cdn.discordapp.com/**', (route) => route.fulfill({ status: 404 }))
    await as(other, '900000000000000302', '파티 지영')
    const friend = await other.newPage()
    await friend.goto(URL_PARTY, { waitUntil: 'networkidle' })
    await friend.locator('.party-login').click()
    await open(friend, '진짜 파티').locator('.party-members', { hasText: '파티 민수 @e2e301' }).waitFor()
    await friend.getByRole('button', { name: '진짜 파티 참가' }).click()
    await row(friend, '하드 루시드').waitFor()
    // 탈퇴했다가 다시 참가할 수 있다
    await friend.getByRole('button', { name: '진짜 파티 탈퇴' }).click()
    await friend.getByRole('button', { name: '탈퇴하기' }).click()
    await friend.getByRole('button', { name: '진짜 파티 참가' }).click()
    await row(friend, '하드 루시드').locator('.party-going', { hasText: /^1명파티 민수$/ }).waitFor()
    // 서로의 디스코드 프로필이 보인다 (사진 주소는 진짜 디스코드의 모양)
    await friend.locator('.party-head .party-members li', { hasText: '파티 민수 @e2e301' }).waitFor()
    const members = await friend.evaluate(() => fetch('/api/party').then((r) => r.json()).then((d) => d.parties[0].members))
    expect(members[0].avatar === 'https://cdn.discordapp.com/avatars/900000000000000301/8342729096ea3675442027381ff50dfe.png?size=64', JSON.stringify(members))
    await going(friend, '하드 루시드').check()
    await cleared(friend, '하드 루시드').check()
    await friend.waitForLoadState('networkidle')
    await page.reload({ waitUntil: 'networkidle' })
    await row(page, '하드 루시드').locator('.party-going', { hasText: /^2명파티 민수파티 지영$/ }).waitFor()
    expect(await cleared(page, '하드 루시드').isChecked(), 'cleared by a friend')

    // 파티장이 계정을 지우면 남은 사람이 파티장이 되고, 그 사람까지 지우면 남는 것이 없다
    const drop = (p) => p.evaluate(() => fetch('/api/account', { method: 'DELETE' }).then((r) => r.status))
    expect((await drop(page)) === 200, 'account delete')
    await friend.reload({ waitUntil: 'networkidle' })
    await row(friend, '하드 루시드').locator('.party-going', { hasText: /^1명파티 지영$/ }).waitFor()
    await friend.getByRole('button', { name: '파티 관리' }).click()
    await friend.getByRole('button', { name: '이름 바꾸기' }).waitFor()
    expect((await drop(friend)) === 200, 'account delete')
    await other.close()
  })
} else {
  console.log('SKIP real login: the mock discord of tools/sandbox-stack is needed')
}

await browser.close()
const failed = results.filter(([ok]) => !ok).length
console.log(`\nSUMMARY ${results.length - failed}/${results.length} passed`)
process.exit(failed ? 1 : 0)
