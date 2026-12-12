// 디스코드로 로그인한 계정: 로그인 링크와 내 계정 화면, 사용완료 체크를 계정에 맞추기, 내 UID, 저장 칸의 "내 계정".
// 진짜 디스코드로는 로그인할 수 없어서 대부분은 계정 API를 흉내 낸다 (라이브에서도 돈다). 이름이 "real"로 시작하는 항목은 실제 서버에 묻고,
// 로컬 스택에 디스코드 흉내 서버(tools/sandbox-stack/compose.discordmock.yml)가 붙어 있으면 로그인부터 계정 지우기까지 끝까지 돌린다
// (끝나면 만든 계정을 지워서 서버에 남는 것이 없다).
// 쓰는 법: node tests/account.mjs <base>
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
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b)
const shot = (name) => new URL(`../out/account-${name}.png`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}:${v.nodes[0].html.slice(0, 80)}`))
}
const USED_KEY = 'warpluck.codes.used.v1'
const SYNCED_KEY = 'warpluck.account.synced'
const BASE_KEY = 'warpluck.account.base.v1'
const ENABLED_KEY = 'warpluck.account.enabled'
const used = (page) => page.evaluate((key) => JSON.parse(localStorage.getItem(key) ?? 'null'), USED_KEY)
const box = (page, code) => page.getByRole('checkbox', { name: `${code} 사용완료` })

const now = new Date().toISOString()
const code = (c) => ({ code: c, rewards: ['성옥 ×50'], redeemUrl: `https://hsr.hoyoverse.com/gift?code=${c}`, expiresAt: null, noticeUrl: null })
const SR = { game: 'starrail', supported: true, checkedAt: now, stale: false, codes: [code('STARRAILGIFT'), code('HSRFESTIVAL26'), code('TB7YZKJ3XM2P')] }
const PLAYERS = [
  { game: 'starrail', uid: '812345678', memo: '민수 본계', updatedAt: '2026-11-28T03:00:00Z', records: 1234 },
  { game: 'wuwa', uid: '500123456', memo: null, updatedAt: '2026-12-01T10:00:00Z', records: 80 },
]

/**
 * 흉내 낸 계정 서버. state를 바꾸면 다음 답이 바뀐다:
 * enabled(로그인 기능), user(로그인한 사람, null이면 로그아웃), codes·players(계정의 자료), fail(코드 저장 요청에 줄 상태 코드)
 */
async function fake(context, start = {}) {
  const state = { enabled: true, user: { name: '테스트 사용자' }, codes: {}, players: [], fail: null, calls: [], ...start }
  const view = () => ({ name: state.user.name, codes: state.codes, players: state.players })
  const denied = (route) =>
    route.fulfill({ status: 401, contentType: 'application/problem+json', body: JSON.stringify({ status: 401, detail: '로그인이 풀렸어요. 다시 로그인해 주세요.' }) })
  await context.route('**/api/auth/me', (route) => route.fulfill({ json: { enabled: state.enabled, user: state.enabled ? state.user : null } }))
  await context.route('**/api/auth/logout', (route) => {
    state.calls.push(['logout', route.request().method()])
    state.user = null
    return route.fulfill({ json: { enabled: true, user: null } })
  })
  await context.route('**/api/account', (route) => {
    const method = route.request().method()
    state.calls.push(['account', method])
    if (!state.user) return denied(route)
    if (method === 'DELETE') {
      state.user = null
      state.codes = {}
      state.players = []
      return route.fulfill({ json: { enabled: true, user: null } })
    }
    return route.fulfill({ json: view() })
  })
  await context.route('**/api/account/codes', (route) => {
    const body = route.request().postDataJSON()
    state.calls.push(['used', route.request().method(), body])
    if (state.fail === 401) {
      state.user = null
      return denied(route)
    }
    if (state.fail) return route.fulfill({ status: state.fail, contentType: 'text/html', body: '<html>bad gateway</html>' })
    const others = (state.codes[body.game] ?? []).filter((c) => c !== body.code)
    state.codes = { ...state.codes, [body.game]: body.used ? [...others, body.code] : others }
    if (state.codes[body.game].length === 0) delete state.codes[body.game]
    return route.fulfill({ json: { codes: state.codes } })
  })
  await context.route('**/api/account/codes/merge', (route) => {
    const body = route.request().postDataJSON()
    state.calls.push(['merge', body])
    if (!state.user) return denied(route)
    for (const [game, codes] of Object.entries(body.codes ?? {})) state.codes[game] = [...new Set([...(state.codes[game] ?? []), ...codes])]
    return route.fulfill({ json: { codes: state.codes } })
  })
  await context.route('**/api/account/players/**', (route) => {
    const [game, uid] = new URL(route.request().url()).pathname.split('/').slice(-2)
    state.calls.push(['drop', route.request().method(), game, uid])
    state.players = state.players.filter((player) => !(player.game === game && player.uid === uid))
    return route.fulfill({ json: view() })
  })
  return state
}

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  await context.route('**/api/games/starrail/codes', (route) => route.fulfill({ json: SR }))
  await context.route('**/api/comment', (route) => route.fulfill({ json: { text: '테스트 코멘트', source: 'template' } }))
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    // 일부러 실패시키거나 끊은 요청(401·404·500·502, 연결 끊김)을 브라우저가 적는 줄은 뺀다
    if (m.type() === 'error' && !/TUNNEL|CONNECTION_RESET|status of (401|404|500|502)/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 900)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 60)}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}

await run('logged out: a login button next to the logo and a link under the codes, and the account page explains what login does', async (page, context) => {
  const state = await fake(context, { user: null })
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await page.locator('.code-row').first().waitFor()
  // 로고 옆의 단추: 누르면 바로 디스코드 로그인을 시작하고, 끝나면 보던 화면으로 돌아온다
  const side = page.locator('.sidebar-top .sidebar-login')
  expect((await side.innerText()).trim() === '로그인' && (await side.getAttribute('aria-label')) === '디스코드로 로그인', `login button: ${await side.innerText()}`)
  expect((await side.getAttribute('href')) === '/api/auth/discord/login?page=starrail%2Fcodes', `login button goes to ${await side.getAttribute('href')}`)
  expect((await page.getByRole('link', { name: '디스코드로 로그인' }).first().getAttribute('class')) === 'sidebar-login', 'the login button is not the first login link of the page')
  const [logo, button] = [await page.locator('.brand').boundingBox(), await side.boundingBox()]
  expect(button.x >= logo.x + logo.width && button.y < logo.y + logo.height && button.y + button.height > logo.y, `the button is not beside the logo: ${JSON.stringify([logo, button])}`)
  const note = page.locator('.code-used-note')
  expect((await note.innerText()).includes('체크는 이 브라우저에만 저장돼요. 디스코드로 로그인하면 계정에 저장돼서 다른 기기에서도 보여요.'), await note.innerText())
  // 로그인하고 나면 보던 화면으로 돌아오게 지금 화면을 같이 보낸다
  expect((await note.getByRole('link', { name: '디스코드로 로그인' }).getAttribute('href')) === '/api/auth/discord/login?page=starrail%2Fcodes', 'login link from the codes page')
  // 로그인하지 않으면 체크는 이 브라우저에만 남고 계정 API를 부르지 않는다
  await box(page, 'HSRFESTIVAL26').check()
  expect(same(await used(page), { starrail: ['HSRFESTIVAL26'] }), JSON.stringify(await used(page)))
  await page.goto(`${BASE}/#starrail/account`)
  await page.locator('h1', { hasText: '내 계정' }).waitFor()
  const card = page.locator('.account')
  await card.getByRole('heading', { name: '디스코드로 로그인' }).waitFor()
  const text = await card.innerText()
  expect(text.includes('사용완료 체크가 계정에 저장돼요') && text.includes('계정 번호와 이름뿐이에요'), text)
  expect((await card.getByRole('link', { name: '디스코드로 로그인' }).getAttribute('href')) === '/api/auth/discord/login?page=starrail%2Faccount', 'login button')
  // 내 계정 화면에서 누르면 로그인한 뒤 이 화면으로 돌아온다
  expect((await side.getAttribute('href')) === '/api/auth/discord/login?page=starrail%2Faccount' && (await side.getAttribute('aria-current')) === null, `login button on the account page: ${await side.getAttribute('href')}`)
  expect((await page.title()) === '내 계정 | 워프럭', await page.title())
  expect(!state.calls.some(([kind]) => kind === 'used' || kind === 'merge' || kind === 'account'), `account API was called: ${JSON.stringify(state.calls)}`)
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  await page.screenshot({ path: shot('logged-out'), fullPage: true })
  // 개인정보·안내에 로그인하면 저장하는 것이 적혀 있다
  await page.goto(`${BASE}/#starrail/privacy`)
  await page.locator('#privacy-stored').waitFor()
  expect((await page.locator('.privacy').innerText()).includes('디스코드로 로그인하면 디스코드 계정 번호와 그때의 이름'), 'privacy page does not mention login')
})

for (const [label, answer] of [
  ['off', (route) => route.fulfill({ json: { enabled: false, user: null } })],
  ['an older server (404)', (route) => route.fulfill({ status: 404, contentType: 'application/problem+json', body: JSON.stringify({ status: 404, detail: 'Not Found' }) })],
  ['a broken answer', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '{"enabled":"yes","user":5}' })],
  ['no answer', (route) => route.abort('connectionreset')],
]) {
  await run(`login ${label}: the login button leads to the account page that says it is not ready, no other login link, checks stay in the browser`, async (page, context) => {
    await context.route('**/api/auth/me', answer)
    // 지난번에는 켜져 있었다고 기억하는 브라우저: 서버가 로그인 기능을 모르면(예전 서버) 그래도 링크를 보이지 않는다
    if (label.includes('404')) await page.addInitScript((key) => localStorage.setItem(key, '1'), ENABLED_KEY)
    let touched = 0
    await context.route('**/api/account**', (route) => {
      touched++
      return route.fulfill({ status: 401, contentType: 'application/problem+json', body: '{"status":401,"detail":"x"}' })
    })
    await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
    await page.locator('.code-row').first().waitFor()
    // 로고 옆 단추는 그대로 있고, 로그인을 시작하는 대신 준비 중이라고 알리는 내 계정 화면으로 간다
    const side = page.locator('.sidebar-login')
    await page.locator('.sidebar-login[href="#starrail/account"]').waitFor()
    expect((await side.innerText()).trim() === '로그인' && (await side.getAttribute('aria-label')) === '디스코드로 로그인', `login button: ${await side.innerText()}`)
    expect((await page.locator('a[href^="/api/auth"]').count()) === 0, 'a link that starts a login while login is off')
    const note = await page.locator('.code-used-note').innerText()
    expect(note.endsWith('체크는 이 브라우저에만 저장돼요.') && (await page.locator('.code-used-note a').count()) === 0, note)
    await box(page, 'STARRAILGIFT').check()
    expect(same(await used(page), { starrail: ['STARRAILGIFT'] }), JSON.stringify(await used(page)))
    await side.click()
    await page.locator('.account').waitFor()
    await page.locator('.account', { hasText: '디스코드 로그인은 아직 준비 중이에요.' }).waitFor()
    expect(page.url() === `${BASE}/#starrail/account` && (await side.getAttribute('aria-current')) === 'page', `after the login button: ${page.url()}`)
    expect((await page.locator('a[href^="/api/auth"]').count()) === 0, 'a login button while login is off')
    expect(touched === 0, 'the account API was called while login is off')
    if (label.includes('404')) expect((await page.evaluate((key) => localStorage.getItem(key), ENABLED_KEY)) === null, 'still remembered as on')
  })
}

await run('after logging in, the checks of this browser are added to the account once; after that the account decides', async (page, context) => {
  const state = await fake(context, { codes: { starrail: ['STARRAILGIFT'], wuwa: ['OLDCODE'] } })
  await page.addInitScript(([key, flag]) => {
    // 로그인하기 전에 이 브라우저에서 체크해 둔 것 (처음 한 번만 넣는다: 새로 고칠 때 다시 넣지 않게)
    if (!sessionStorage.getItem('seeded')) {
      sessionStorage.setItem('seeded', '1')
      localStorage.setItem(key, JSON.stringify({ starrail: ['HSRFESTIVAL26'] }))
      localStorage.removeItem(flag)
    }
  }, [USED_KEY, SYNCED_KEY])
  // 디스코드에서 돌아온 주소
  await page.goto(`${BASE}/?login=ok#starrail/codes`, { waitUntil: 'networkidle' })
  const notice = page.locator('.login-notice')
  await notice.waitFor()
  expect((await notice.getAttribute('role')) === 'status', 'the login notice is not announced as a status')
  expect((await notice.innerText()).includes('디스코드 테스트 사용자 님으로 로그인했어요.'), await notice.innerText())
  // 주소의 ?login= 은 지운다 (새로 고쳐도 다시 뜨지 않게)
  expect(page.url() === `${BASE}/#starrail/codes`, page.url())
  await page.locator('.code-used-note', { hasText: '디스코드 계정(테스트 사용자)에 저장돼서' }).waitFor()
  const merges = state.calls.filter(([kind]) => kind === 'merge')
  expect(merges.length === 1 && same(merges[0][1], { codes: { starrail: ['HSRFESTIVAL26'] } }), `merge calls: ${JSON.stringify(merges)}`)
  // 계정에 있던 것과 이 브라우저에 있던 것이 모두 체크돼 있다
  expect((await box(page, 'STARRAILGIFT').isChecked()) && (await box(page, 'HSRFESTIVAL26').isChecked()) && !(await box(page, 'TB7YZKJ3XM2P').isChecked()), 'boxes after the merge')
  expect(same(await used(page), { starrail: ['STARRAILGIFT', 'HSRFESTIVAL26'], wuwa: ['OLDCODE'] }), JSON.stringify(await used(page)))
  // 계정에서 받은 표시를 기준으로 적어 둔다 (다음에는 여기에 없는 것만 계정에 더한다)
  expect(same(await page.evaluate((key) => JSON.parse(localStorage.getItem(key)), BASE_KEY), await used(page)), 'the baseline is not the account marks')
  expect((await page.locator('.sidebar-login').innerText()).trim() === '내 계정' && (await page.locator('.sidebar-login').getAttribute('href')) === '#starrail/account', 'login button after login')
  await notice.getByRole('button', { name: '닫기' }).click()
  expect((await notice.count()) === 0, 'the notice did not close')
  // 다른 기기에서 체크를 하나 풀고 하나 더 했다: 새로 고치면 따라간다 (다시 합치지 않는다)
  state.codes = { starrail: ['HSRFESTIVAL26', 'TB7YZKJ3XM2P'] }
  await page.reload({ waitUntil: 'networkidle' })
  await page.locator('.code-used-note', { hasText: '디스코드 계정(테스트 사용자)' }).waitFor()
  expect(state.calls.filter(([kind]) => kind === 'merge').length === 1, 'merged again after a reload')
  expect(!(await box(page, 'STARRAILGIFT').isChecked()) && (await box(page, 'HSRFESTIVAL26').isChecked()) && (await box(page, 'TB7YZKJ3XM2P').isChecked()), 'boxes did not follow the account')
  expect(same(await used(page), { starrail: ['HSRFESTIVAL26', 'TB7YZKJ3XM2P'] }), JSON.stringify(await used(page)))
  expect((await page.locator('.login-notice').count()) === 0, 'the login notice came back after a reload')
  return 'merge once, then follow'
})

await run('a check is saved to the account; when saving fails it is undone with a notice; when the login is gone it stays in the browser', async (page, context) => {
  const state = await fake(context, { codes: { starrail: ['STARRAILGIFT'] } })
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await page.locator('.code-used-note', { hasText: '디스코드 계정(테스트 사용자)' }).waitFor()
  await box(page, 'HSRFESTIVAL26').check()
  await expectCalls(() => state.calls.filter(([kind]) => kind === 'used').length === 1)
  expect(same(state.calls.find(([kind]) => kind === 'used'), ['used', 'PUT', { game: 'starrail', code: 'HSRFESTIVAL26', used: true }]), JSON.stringify(state.calls))
  await box(page, 'STARRAILGIFT').uncheck()
  await expectCalls(() => state.calls.filter(([kind]) => kind === 'used').length === 2)
  expect(same(state.codes, { starrail: ['HSRFESTIVAL26'] }), JSON.stringify(state.codes))
  expect((await page.locator('.codes [role="alert"]').count()) === 0, 'an error after a successful save')
  // 서버가 저장하지 못하면 체크를 되돌리고 알린다
  state.fail = 502
  await box(page, 'TB7YZKJ3XM2P').check()
  const alert = page.locator('.codes [role="alert"]')
  await alert.waitFor()
  expect((await alert.innerText()).includes('체크를 계정에 저장하지 못했어요. 서버가 응답하지 않아요.'), await alert.innerText())
  expect(!(await box(page, 'TB7YZKJ3XM2P').isChecked()), 'the check stayed although it was not saved')
  expect(same(await used(page), { starrail: ['HSRFESTIVAL26'] }), JSON.stringify(await used(page)))
  // 다시 되면 안내가 사라진다
  state.fail = null
  await box(page, 'TB7YZKJ3XM2P').check()
  await expectCalls(() => same(state.codes, { starrail: ['HSRFESTIVAL26', 'TB7YZKJ3XM2P'] }))
  expect((await alert.count()) === 0, 'the error stayed after a successful save')
  // 로그인이 풀렸으면 (다른 기기에서 계정을 지웠거나 기한이 지났다) 이 브라우저에 남기고 그렇게 알린다
  state.fail = 401
  await box(page, 'STARRAILGIFT').check()
  await alert.waitFor()
  expect((await alert.innerText()).includes('로그인이 풀려서 이 브라우저에만 저장했어요.'), await alert.innerText())
  expect(await box(page, 'STARRAILGIFT').isChecked(), 'the check was undone although it can stay in the browser')
  expect((await page.locator('.sidebar-login').innerText()).trim() === '로그인', 'still shown as logged in')
  expect((await page.evaluate((key) => localStorage.getItem(key), SYNCED_KEY)) === null, 'the merged mark stayed after the login was lost')
  await page.locator('.code-used-note', { hasText: '체크는 이 브라우저에만 저장돼요.' }).waitFor()
  await page.screenshot({ path: shot('lost-login'), fullPage: true })
})

await run('someone else logging in on this browser does not get the marks the last account left here', async (page, context) => {
  // 민수가 로그아웃한 브라우저: 민수 계정에서 받은 체크가 남아 있고, 로그아웃한 뒤에 하나를 더 체크했다
  const state = await fake(context, { user: { name: '지호' }, codes: { starrail: ['TB7YZKJ3XM2P'] } })
  await page.addInitScript(([key, base]) => {
    if (sessionStorage.getItem('seeded')) return
    sessionStorage.setItem('seeded', '1')
    localStorage.setItem(base, JSON.stringify({ starrail: ['STARRAILGIFT'], wuwa: ['OLDCODE'] }))
    localStorage.setItem(key, JSON.stringify({ starrail: ['STARRAILGIFT', 'HSRFESTIVAL26'], wuwa: ['OLDCODE'] }))
  }, [USED_KEY, BASE_KEY])
  await page.goto(`${BASE}/?login=ok#starrail/codes`, { waitUntil: 'networkidle' })
  await page.locator('.code-used-note', { hasText: '디스코드 계정(지호)' }).waitFor()
  // 계정에서 받아 온 것(민수의 체크)은 올리지 않고, 이 브라우저에서만 한 체크만 더한다
  const merges = state.calls.filter(([kind]) => kind === 'merge')
  expect(merges.length === 1 && same(merges[0][1], { codes: { starrail: ['HSRFESTIVAL26'] } }), `merge calls: ${JSON.stringify(merges)}`)
  expect(same(state.codes, { starrail: ['TB7YZKJ3XM2P', 'HSRFESTIVAL26'] }), JSON.stringify(state.codes))
  // 화면은 지호의 계정을 따른다
  expect(same(await used(page), { starrail: ['TB7YZKJ3XM2P', 'HSRFESTIVAL26'] }), JSON.stringify(await used(page)))
  expect(!(await box(page, 'STARRAILGIFT').isChecked()) && (await box(page, 'TB7YZKJ3XM2P').isChecked()), 'boxes do not follow the new account')
})

await run('checks made while the account cannot be reached stay in the browser and are added when it answers again', async (page, context) => {
  const state = await fake(context, { codes: { starrail: ['STARRAILGIFT'] } })
  let down = true
  await context.route('**/api/account', (route) =>
    down ? route.fulfill({ status: 502, contentType: 'text/html', body: '<html>bad gateway</html>' }) : route.fulfill({ json: { name: '테스트 사용자', codes: state.codes, players: [] } }),
  )
  // 전에 계정과 맞춰 둔 브라우저
  await page.addInitScript(([key, base, flag]) => {
    if (sessionStorage.getItem('seeded')) return
    sessionStorage.setItem('seeded', '1')
    localStorage.setItem(base, JSON.stringify({ starrail: ['STARRAILGIFT'] }))
    localStorage.setItem(key, JSON.stringify({ starrail: ['STARRAILGIFT'] }))
    localStorage.setItem(flag, '1')
  }, [USED_KEY, BASE_KEY, SYNCED_KEY])
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  // 계정에 저장된다고 말하지 않는다
  await page.locator('.code-used-note', { hasText: '지금은 디스코드 계정에 닿지 않아서 체크를 이 브라우저에 저장해요. 다시 닿으면 계정에 더해요.' }).waitFor()
  await box(page, 'HSRFESTIVAL26').check()
  await page.waitForTimeout(400)
  expect(await box(page, 'HSRFESTIVAL26').isChecked(), 'the check was undone')
  expect(!state.calls.some(([kind]) => kind === 'used'), 'saved to the account although it was not linked')
  expect((await page.locator('.codes [role="alert"]').count()) === 0, 'an error for a check that is kept in the browser')
  // 새로 고쳐도 (아직 안 닿는다) 그 체크가 남아 있다
  await page.reload({ waitUntil: 'networkidle' })
  expect(await box(page, 'HSRFESTIVAL26').isChecked(), 'the check was lost by a reload')
  // 다시 닿으면: 다음 체크 때 맞추면서 그동안의 체크를 계정에 더한다
  down = false
  await box(page, 'TB7YZKJ3XM2P').check()
  await page.locator('.code-used-note', { hasText: '디스코드 계정(테스트 사용자)' }).waitFor()
  // 못 닿는 동안에는 열 때마다 다시 더해 본다 (같은 체크를 여러 번 더해도 계정은 그대로다). 계정에서 받아 온 것(STARRAILGIFT)은 올리지 않는다
  const merged = state.calls.filter(([kind]) => kind === 'merge').flatMap(([, body]) => body.codes.starrail ?? [])
  expect(same([...new Set(merged)].sort(), ['HSRFESTIVAL26', 'TB7YZKJ3XM2P']), `merged: ${JSON.stringify(state.calls.filter(([kind]) => kind === 'merge'))}`)
  expect(same(state.codes, { starrail: ['STARRAILGIFT', 'HSRFESTIVAL26', 'TB7YZKJ3XM2P'] }), JSON.stringify(state.codes))
  expect(same(await used(page), state.codes), JSON.stringify(await used(page)))
  // 이제는 체크가 계정에 바로 간다
  await box(page, 'STARRAILGIFT').uncheck()
  await expectCalls(() => state.calls.some(([kind, , body]) => kind === 'used' && body.code === 'STARRAILGIFT' && body.used === false))
})

await run('a check made in another tab shows here even after leaving the codes page, and is not overwritten', async (page, context) => {
  await fake(context, { user: null })
  await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await box(page, 'STARRAILGIFT').check()
  // 이 탭은 다른 화면으로 간다 (체크를 보는 화면이 없다)
  await page.goto(`${BASE}/#starrail/updates`)
  await page.locator('h1', { hasText: '업데이트 기록' }).waitFor()
  const other = await context.newPage()
  await other.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
  await box(other, 'HSRFESTIVAL26').check()
  await other.close()
  await page.goto(`${BASE}/#starrail/codes`)
  await page.locator('.code-row').first().waitFor()
  expect((await box(page, 'STARRAILGIFT').isChecked()) && (await box(page, 'HSRFESTIVAL26').isChecked()), 'the check of the other tab is not shown')
  await box(page, 'TB7YZKJ3XM2P').check()
  expect(same(await used(page), { starrail: ['STARRAILGIFT', 'HSRFESTIVAL26', 'TB7YZKJ3XM2P'] }), `the other tab's check was overwritten: ${JSON.stringify(await used(page))}`)
})

/** 요청이 서버에 닿을 때까지 잠깐 기다린다 */
async function expectCalls(ready) {
  for (let i = 0; i < 50 && !ready(); i++) await new Promise((resolve) => setTimeout(resolve, 100))
  expect(ready(), 'the request never arrived')
}

await run('my account: the UIDs put in it, viewing one, taking one out, logging out', async (page, context) => {
  const state = await fake(context, { codes: { starrail: ['STARRAILGIFT', 'HSRFESTIVAL26'], wuwa: ['OLDCODE'] }, players: PLAYERS })
  const lookups = []
  await context.route('**/api/games/starrail/players/*', (route) => {
    lookups.push(new URL(route.request().url()).pathname)
    return route.fulfill({ json: { profile: null, report: null, updatedAt: null, recordCount: 0, linked: [] } })
  })
  await page.goto(`${BASE}/#wuwa/account`, { waitUntil: 'networkidle' })
  await page.locator('#account-uids').waitFor()
  expect((await page.locator('.account-who').innerText()).includes('디스코드 테스트 사용자 님으로 로그인해 있어요.'), await page.locator('.account-who').innerText())
  const rows = page.locator('.account-list li')
  expect((await rows.count()) === 2, `rows ${await rows.count()}`)
  // 계정 주인에게는 UID 전체와 메모, 기록 수, 마지막으로 저장한 때가 보인다
  const first = (await rows.nth(0).innerText()).replace(/\s+/g, ' ')
  expect(first.includes('스타레일 812345678') && first.includes('민수 본계 · 기록 1,234개 · 마지막 저장 2026. 11. 28. 오후 12:00'), first)
  expect((await rows.nth(1).innerText()).replace(/\s+/g, ' ').includes('명조 500123456 기록 80개'), await rows.nth(1).innerText())
  const usedLine = (await page.locator('.account-used').innerText()).replace(/\s+/g, ' ')
  expect(usedLine === '스타레일 2개 · 명조 1개', usedLine)
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  await page.screenshot({ path: shot('logged-in'), fullPage: true })
  // 빼기: 한 번 더 묻고, 취소하면 그대로
  await page.getByRole('button', { name: '명조 UID 500123456 내 계정에서 빼기' }).click()
  await rows.nth(1).getByRole('button', { name: '취소' }).click()
  expect(!state.calls.some(([kind]) => kind === 'drop'), 'removed without asking')
  await page.getByRole('button', { name: '명조 UID 500123456 내 계정에서 빼기' }).click()
  await rows.nth(1).getByRole('button', { name: '빼기' }).click()
  await page.locator('.privacy-done', { hasText: '명조 UID 500123456을 내 계정에서 뺐어요.' }).waitFor()
  expect(same(state.calls.find(([kind]) => kind === 'drop'), ['drop', 'DELETE', 'wuwa', '500123456']), JSON.stringify(state.calls))
  expect((await rows.count()) === 1, 'the row stayed')
  // 보기: 그 게임의 운 분석 화면이 열리면서 UID로 바로 불러온다
  await page.getByRole('link', { name: '스타레일 UID 812345678 운 분석 보기' }).click()
  await page.locator('h1', { hasText: '뽑기 운 분석' }).waitFor()
  await page.getByRole('tab', { name: 'UID로 보기', selected: true }).waitFor()
  await expectCalls(() => lookups.length === 1)
  expect(lookups[0] === '/api/games/starrail/players/812345678' && (await page.locator('#uid-input').inputValue()) === '812345678', `${lookups} / ${await page.locator('#uid-input').inputValue()}`)
  // UID로 보기 칸에 내 계정의 UID가 단추로 있다 (이 게임 것만)
  const chips = page.locator('.my-uids .chip')
  expect((await chips.count()) === 1 && (await chips.first().innerText()) === '812345678 · 민수 본계', `chips: ${await chips.allInnerTexts()}`)
  await page.locator('#uid-input').fill('')
  await chips.first().click()
  await expectCalls(() => lookups.length === 2)
  expect((await page.locator('#uid-input').inputValue()) === '812345678', 'the chip did not fill the field')
  await page.locator('.input-panel').screenshot({ path: shot('my-uids') })
  // 로그아웃: 이 브라우저의 체크는 남는다
  await page.locator('.sidebar-login').click()
  // 내 계정 화면에서는 단추가 지금 화면으로 표시된다
  await page.locator('.sidebar-login[aria-current="page"]').waitFor()
  await page.getByRole('button', { name: '로그아웃' }).click()
  await page.locator('.account .privacy-done', { hasText: '로그아웃했어요.' }).waitFor()
  await page.locator('.account').getByRole('link', { name: '디스코드로 로그인' }).waitFor()
  expect(same(state.calls.find(([kind]) => kind === 'logout'), ['logout', 'POST']), 'logout was not a POST')
  expect((await page.locator('.sidebar-login').innerText()).trim() === '로그인', 'sidebar after logout')
  expect(same(await used(page), { starrail: ['STARRAILGIFT', 'HSRFESTIVAL26'], wuwa: ['OLDCODE'] }), JSON.stringify(await used(page)))
  expect((await page.evaluate((key) => localStorage.getItem(key), SYNCED_KEY)) === null, 'the merged mark stayed after logout')
})

await run('deleting the account asks first, then logs out everywhere', async (page, context) => {
  const state = await fake(context, { codes: { starrail: ['STARRAILGIFT'] }, players: PLAYERS })
  await page.goto(`${BASE}/#starrail/account`, { waitUntil: 'networkidle' })
  await page.locator('#account-delete').waitFor()
  const section = page.locator('.account', { has: page.locator('#account-delete') })
  await section.getByRole('button', { name: '계정 지우기' }).click()
  expect((await section.innerText()).includes('정말 지울까요? 되돌릴 수 없어요.'), 'no question before deleting')
  await section.getByRole('button', { name: '취소' }).click()
  expect(!state.calls.some(([kind, method]) => kind === 'account' && method === 'DELETE'), 'deleted without asking')
  await section.getByRole('button', { name: '계정 지우기' }).click()
  await section.getByRole('button', { name: '계정 지우기' }).click()
  await page.locator('.account .privacy-done', { hasText: '계정을 지웠어요.' }).waitFor()
  expect(state.calls.some(([kind, method]) => kind === 'account' && method === 'DELETE') && state.user === null, 'the account was not deleted')
  expect((await page.locator('.sidebar-login').innerText()).trim() === '로그인', 'sidebar after deleting')
  expect(same(await used(page), { starrail: ['STARRAILGIFT'] }), 'the checks of this browser were removed too')
  // 계정이 없어졌으니 이 체크는 이 브라우저만의 것이다: 다시 로그인하면 새 계정에 더한다
  expect((await page.evaluate((key) => localStorage.getItem(key), BASE_KEY)) === null, 'the baseline of the deleted account stayed')
})

await run('the save panel says whether the UID is in my account and can put it in or take it out', async (page, context) => {
  const state = await fake(context, {})
  const demo = await (await context.request.get(`${BASE}/api/games/starrail/demo?seed=5`)).json()
  const job = { id: 'job-e2e-2', game: 'starrail', status: 'DONE', progress: null, report: { ...demo, uid: '81****678' }, error: null, saved: null, savable: true, linked: [] }
  const calls = []
  await context.route('**/api/games/starrail/analyze', (route) => route.fulfill({ status: 202, json: { ...job, status: 'RUNNING', report: null } }))
  await context.route('**/api/jobs/job-e2e-2', (route) => route.fulfill({ json: job }))
  await context.route('**/api/jobs/job-e2e-2/save', (route) => {
    calls.push('save')
    job.saved = { updatedAt: '2026-11-28T03:00:00Z', storedRecords: demo.recordCount, addedRecords: demo.recordCount, listed: true, memo: null }
    // 로그인한 사람이 저장하면 서버가 계정에도 넣는다
    job.mine = true
    state.players = [PLAYERS[0]]
    return route.fulfill({ json: job })
  })
  await context.route('**/api/jobs/job-e2e-2/mine', (route) => {
    calls.push(`mine ${route.request().method()}`)
    job.mine = route.request().method() === 'POST'
    state.players = job.mine ? [PLAYERS[0]] : []
    return route.fulfill({ json: job })
  })
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.locator('#gacha-url').fill('https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=e2e')
  await page.getByRole('button', { name: /분석하기/ }).first().click()
  const panel = page.locator('.save-panel')
  await panel.waitFor({ timeout: 20000 })
  expect((await panel.innerText()).includes('디스코드 테스트 사용자 님으로 로그인해 있어서, 저장하면 이 UID가 내 계정에도 들어가요.'), await panel.innerText())
  await panel.getByRole('button', { name: 'UID로 저장하기' }).click()
  await panel.getByText('내 계정에 들어 있어요.').waitFor()
  // 저장하면 내 계정의 UID 목록을 다시 받는다
  const before = state.calls.filter(([kind, method]) => kind === 'account' && method === 'GET').length
  await panel.getByRole('button', { name: '내 계정에서 빼기' }).click()
  await panel.getByText('이 UID는 아직 내 계정에 없어요.').waitFor()
  await panel.getByRole('button', { name: '내 계정에 넣기' }).click()
  await panel.getByText('내 계정에 들어 있어요.').waitFor()
  expect(same(calls, ['save', 'mine DELETE', 'mine POST']), JSON.stringify(calls))
  await expectCalls(() => state.calls.filter(([kind, method]) => kind === 'account' && method === 'GET').length >= before + 2)
  const v = await axe(page)
  expect(v.length === 0, `axe ${v}`)
  await panel.screenshot({ path: shot('save-panel') })
  // 로그인하지 않은 사람에게는 이 줄들이 없다 (서버가 mine을 주지 않는다)
  return calls.join(', ')
})

await run('the save panel has no account line for someone who is not logged in', async (page, context) => {
  await fake(context, { user: null })
  const demo = await (await context.request.get(`${BASE}/api/games/starrail/demo?seed=5`)).json()
  const job = { id: 'job-e2e-3', game: 'starrail', status: 'DONE', progress: null, report: { ...demo, uid: '81****678' }, error: null, savable: true, linked: [],
    saved: { updatedAt: '2026-11-28T03:00:00Z', storedRecords: demo.recordCount, addedRecords: 0, listed: true, memo: null } }
  await context.route('**/api/games/starrail/analyze', (route) => route.fulfill({ status: 202, json: { ...job, status: 'RUNNING', report: null } }))
  await context.route('**/api/jobs/job-e2e-3', (route) => route.fulfill({ json: job }))
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.locator('#gacha-url').fill('https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=e2e')
  await page.getByRole('button', { name: /분석하기/ }).first().click()
  const panel = page.locator('.save-panel')
  await panel.getByText('UID로 저장돼 있어요.').waitFor({ timeout: 20000 })
  expect((await panel.locator('.save-account').count()) === 0, await panel.innerText())
})

for (const [result, text] of [
  ['cancelled', '디스코드 로그인을 취소했어요.'],
  ['expired', '로그인 시간이 지났거나 다른 브라우저에서 시작한 로그인이에요. 다시 로그인해 주세요.'],
  ['failed', '디스코드에서 로그인 정보를 받지 못했어요. 잠시 후 다시 시도해 주세요.'],
  ['busy', '로그인 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.'],
  ['off', '디스코드 로그인은 아직 준비 중이에요.'],
  // 서버는 로그인시켰는데 브라우저가 쿠키를 받지 않았다
  ['ok', '로그인했지만 이 브라우저가 로그인 쿠키를 받지 않았어요. 쿠키를 막아 두었는지 확인해 주세요.'],
]) {
  await run(`coming back from discord with ?login=${result} while not logged in shows why`, async (page, context) => {
    await fake(context, { user: null })
    await page.goto(`${BASE}/?login=${result}#starrail/account`, { waitUntil: 'networkidle' })
    const notice = page.locator('.login-notice')
    await notice.waitFor()
    expect((await notice.getAttribute('role')) === 'alert', 'not announced as an alert')
    expect((await notice.locator('p').innerText()) === text, await notice.innerText())
    expect(page.url() === `${BASE}/#starrail/account`, page.url())
    await notice.getByRole('button', { name: '닫기' }).click()
    expect((await notice.count()) === 0, 'the notice did not close')
  })
}

await run('an unknown ?login= value shows nothing and a shortcut link still opens its page', async (page, context) => {
  await fake(context, { user: null })
  await page.goto(`${BASE}/?login=%3Cscript%3E#starrail/codes`, { waitUntil: 'networkidle' })
  await page.locator('.code-row').first().waitFor()
  expect((await page.locator('.login-notice').count()) === 0, 'a notice for an unknown value')
  await page.goto(`${BASE}/?open=today&login=cancelled`, { waitUntil: 'networkidle' })
  await page.locator('h1', { hasText: '오늘 한눈에' }).waitFor()
  await page.locator('.login-notice').waitFor()
  expect(!page.url().includes('?'), page.url())
})

for (const [label, body] of [
  ['null', 'null'],
  ['an empty object', '{}'],
  ['codes of the wrong shape', '{"name":"x","codes":{"starrail":"A"},"players":[]}'],
  ['players of the wrong shape', '{"name":"x","codes":{},"players":[{"game":5},null]}'],
  ['html', '<html>502</html>'],
]) {
  await run(`the account answers with ${label}: a notice on the account page, the checks of this browser are kept`, async (page, context) => {
    const state = await fake(context, {})
    let broken = true
    await context.route('**/api/account', (route) =>
      broken ? route.fulfill({ status: 200, contentType: 'application/json', body }) : route.fulfill({ json: { name: '테스트 사용자', codes: { starrail: ['STARRAILGIFT'] }, players: PLAYERS } }),
    )
    await page.addInitScript((key) => localStorage.setItem(key, JSON.stringify({ starrail: ['HSRFESTIVAL26'] })), USED_KEY)
    await page.goto(`${BASE}/#starrail/account`, { waitUntil: 'networkidle' })
    const alert = page.locator('.account [role="alert"]')
    await alert.waitFor()
    expect((await alert.innerText()).includes('계정의 자료를 받지 못했어요. 서버 응답을 읽지 못했어요.'), await alert.innerText())
    expect((await page.locator('.crash').count()) === 0, 'the page crashed')
    expect(same(await used(page), { starrail: ['HSRFESTIVAL26'] }), `checks: ${JSON.stringify(await used(page))}`)
    // 다시 받기를 누르면 (이번에는 제대로 온다) 목록이 뜬다
    broken = false
    await alert.getByRole('button', { name: '다시 받기' }).click()
    await page.locator('.account-list li').first().waitFor()
    expect((await alert.count()) === 0, 'the notice stayed')
    expect(state.user !== null, 'logged out by a broken answer')
  })
}

for (const [label, options] of [
  ['phone-light', { ...devices['iPhone SE'], colorScheme: 'light' }],
  ['phone-dark-320', { viewport: { width: 320, height: 640 }, colorScheme: 'dark', isMobile: true, hasTouch: true }],
  ['phone-light-360', { viewport: { width: 360, height: 740 }, colorScheme: 'light', isMobile: true, hasTouch: true }],
  ['pc-dark', { colorScheme: 'dark' }],
]) {
  await run(`${label}: the account page fits the screen with long names and passes the accessibility check`, async (page, context) => {
    await fake(context, {
      user: { name: '아주아주긴이름을가진디스코드사용자WWWWWWWWWWWW' },
      codes: { starrail: ['STARRAILGIFT'], wuwa: ['A'], genshin: ['B'], zzz: ['C'], bluearchive: ['D'], eternalreturn: ['E'] },
      players: [...PLAYERS, { game: 'genshin', uid: '888888888888', memo: 'WWWWWWWWWWWWWWWWWWWWWWWWWWWWWW', updatedAt: 'not a date', records: 1234567 }],
    })
    await page.goto(`${BASE}/?login=ok#starrail/account`, { waitUntil: 'networkidle' })
    await page.locator('.account-list li').nth(2).waitFor()
    expect((await overflow(page)) <= 0, `overflow ${await overflow(page)}px`)
    // 읽지 못하는 날짜는 그대로 적지 않고 뺀다
    const odd = (await page.locator('.account-list li').nth(2).innerText()).replace(/\s+/g, ' ')
    expect(odd.includes('기록 1,234,567개') && !/not a date|Invalid|NaN/.test(odd), odd)
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await page.screenshot({ path: shot(label), fullPage: true })
    if (label.startsWith('phone')) {
      // 휴대폰에서는 머리글의 로고 옆에 그림만 있는 단추로 (이름은 화면 낭독기에 읽힌다), 345px보다 좁으면 머리글에 자리가 없어서 맨 아래 줄의 링크로
      await page.goto(`${BASE}/#starrail/codes`)
      await page.locator('.code-row').first().waitFor()
      const [button, foot] = [page.locator('.sidebar-login'), page.locator('.footer-updates').getByRole('link', { name: '내 계정' })]
      if (page.viewportSize().width <= 345) {
        expect(!(await button.isVisible()) && (await foot.isVisible()) && (await foot.getAttribute('href')) === '#starrail/account', 'no account link at the bottom on a very narrow phone')
      } else {
        const size = await button.boundingBox()
        expect(size.width <= 36 && size.height >= 32 && !(await foot.isVisible()), `account button on a phone: ${JSON.stringify(size)}`)
        expect((await page.getByRole('link', { name: '내 계정' }).first().getAttribute('class')) === 'sidebar-login mine', 'the account button has no name for screen readers')
        // 머리글 첫 줄에 로고·단추·게임 고르기·오늘 한눈에·밝기 버튼이 다 들어간다 (단추 때문에 줄이 늘지 않는다)
        const tops = await page.evaluate(() => ['.brand', '.sidebar-login', '.game-select', '.sidebar-today', '.theme-toggle'].map((q) => { const r = document.querySelector(q).getBoundingClientRect(); return Math.round(r.top + r.height / 2) }))
        expect(Math.max(...tops) - Math.min(...tops) <= 6, `the first header row wrapped: ${tops}`)
      }
      expect((await overflow(page)) <= 0, `codes overflow ${await overflow(page)}px`)
    }
  }, options)
}

// ---- 실제 서버

const me = await (await fetch(`${BASE}/api/auth/me`)).json().catch(() => null)
const started = await fetch(`${BASE}/api/auth/discord/login?page=starrail/codes`, { redirect: 'manual' })
const MOCK_DISCORD = 'http://172.17.0.1:9012'
const full = (started.headers.get('location') ?? '').startsWith(`${MOCK_DISCORD}/oauth2/authorize?`)

await run('real server: says whether login is on, keeps account data behind a login, and never caches it', async (page, context) => {
  expect(me && typeof me.enabled === 'boolean' && me.user === null, `/api/auth/me: ${JSON.stringify(me)}`)
  const meResponse = await context.request.get(`${BASE}/api/auth/me`)
  expect((meResponse.headers()['cache-control'] ?? '').includes('no-store'), `cache-control of /api/auth/me: ${meResponse.headers()['cache-control']}`)
  for (const [method, path, data] of [
    ['get', '/api/account'],
    ['delete', '/api/account'],
    ['put', '/api/account/codes', { game: 'starrail', code: 'A', used: true }],
    ['post', '/api/account/codes/merge', { codes: { starrail: ['A'] } }],
    ['delete', '/api/account/players/starrail/812345678'],
    ['post', '/api/jobs/no-such-job/mine'],
  ]) {
    const response = await context.request[method](`${BASE}${path}`, data ? { data } : {})
    const body = await response.json().catch(() => ({}))
    expect(response.status() === 401 && body.detail === '로그인이 풀렸어요. 다시 로그인해 주세요.', `${method} ${path}: ${response.status()} ${JSON.stringify(body)}`)
  }
  // 로그인 시작 주소: 켜져 있으면 디스코드로, 꺼져 있으면 사이트로 돌려보낸다
  expect(started.status === 302, `login start: ${started.status}`)
  const location = started.headers.get('location') ?? ''
  if (me.enabled) {
    const url = new URL(location)
    expect(url.searchParams.get('scope') === 'identify' && url.searchParams.get('response_type') === 'code', `authorize address: ${location}`)
    expect(url.searchParams.get('redirect_uri') === `${BASE}/api/auth/discord/callback`, `redirect address: ${url.searchParams.get('redirect_uri')}`)
    expect(/^[A-Za-z0-9_-]{43}\.starrail\/codes$/.test(url.searchParams.get('state') ?? ''), `state: ${url.searchParams.get('state')}`)
    const cookie = started.headers.get('set-cookie') ?? ''
    expect(/^warpluck_login=/.test(cookie) && /HttpOnly/i.test(cookie) && /SameSite=Lax/i.test(cookie) && /Path=\/api\/auth/i.test(cookie), `login cookie: ${cookie.replace(/=[^;]+/, '=…')}`)
    if (BASE.startsWith('https://')) expect(/;\s*Secure/i.test(cookie), 'the login cookie is not Secure on an https site')
  } else {
    expect(location === `${BASE}/?login=off#starrail/codes`, `login start while off: ${location}`)
  }
  // 돌아오는 주소를 직접 열어도 (쿠키 없이) 로그인되지 않는다
  const callback = await fetch(`${BASE}/api/auth/discord/callback?code=abc&state=x`, { redirect: 'manual' })
  expect(callback.status === 302 && new RegExp(`^${BASE.replace(/[.]/g, '\\.')}/\\?login=(expired|off)$`).test(callback.headers.get('location') ?? ''), `callback: ${callback.status} ${callback.headers.get('location')}`)
  expect(!/warpluck_session=[A-Za-z0-9_-]{20}/.test(callback.headers.get('set-cookie') ?? ''), 'a session cookie without a login')
  // 화면: 로고 옆 단추는 언제나 있고, 켜져 있을 때만 로그인을 시작한다 (꺼져 있으면 준비 중이라는 내 계정 화면으로)
  await context.unroute('**/api/games/starrail/codes')
  await page.goto(`${BASE}/#starrail/account`, { waitUntil: 'networkidle' })
  await page.locator('.account').waitFor()
  await page.locator(`.sidebar-login[href="${me.enabled ? '/api/auth/discord/login?page=starrail%2Faccount' : '#starrail/account'}"]`).waitFor()
  await page.locator('.account', { hasText: me.enabled ? '디스코드로 로그인' : '디스코드 로그인은 아직 준비 중이에요.' }).first().waitFor()
  return me.enabled ? (full ? 'login on (mock discord)' : 'login on') : 'login off on this server'
})

if (full) {
  const who = (id, name) => encodeURIComponent(`${id}:e2e${id.slice(-3)}:${name}`)
  const asUser = (context, value) => context.addCookies([{ name: 'mockuser', value, url: MOCK_DISCORD }])
  const account = (page) => page.evaluate(() => fetch('/api/account').then(async (r) => ({ status: r.status, body: await r.json().catch(() => null) })))
  const A = '900000000000000201'
  const B = '900000000000000202'
  /** 계정 화면에서 로그인한다 */
  const login = async (page) => {
    await page.goto(`${BASE}/#starrail/account`, { waitUntil: 'networkidle' })
    await page.locator('.account').getByRole('link', { name: '디스코드로 로그인' }).click()
    await page.locator('#account-uids').waitFor()
  }

  await run('real login (mock discord): checks follow the account across browsers, other accounts see nothing, logout and delete work', async (page, context) => {
    await asUser(context, who(A, '테스트 민수'))
    // 로그인하기 전에 체크 하나
    await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
    await box(page, 'HSRFESTIVAL26').check()
    // 코드 아래의 링크로 로그인하면 이 화면으로 돌아온다
    await page.locator('.code-used-note').getByRole('link', { name: '디스코드로 로그인' }).click()
    await page.locator('.login-notice', { hasText: '디스코드 테스트 민수 님으로 로그인했어요.' }).waitFor()
    expect(page.url() === `${BASE}/#starrail/codes`, page.url())
    await page.locator('.code-used-note', { hasText: '디스코드 계정(테스트 민수)' }).waitFor()
    let mine = await account(page)
    expect(mine.status === 200 && mine.body.name === '테스트 민수' && same(mine.body.codes, { starrail: ['HSRFESTIVAL26'] }), JSON.stringify(mine))
    // 로그인 쿠키: 스크립트가 읽지 못하고, 다른 사이트가 시킨 요청에는 붙지 않는다
    const cookies = await context.cookies(BASE)
    const session = cookies.find((cookie) => cookie.name === 'warpluck_session')
    expect(session && session.httpOnly && session.sameSite === 'Lax' && session.path === '/', JSON.stringify(cookies.map(({ name, httpOnly, sameSite, path }) => ({ name, httpOnly, sameSite, path }))))
    expect(!cookies.some((cookie) => cookie.name === 'warpluck_login'), 'the one-time login cookie was not removed')
    expect(!(await page.evaluate(() => document.cookie)).includes('warpluck'), 'a login cookie is readable from scripts')
    // 로그인 쿠키 값은 화면이 저장하는 값 어디에도 없다
    const stored = await page.evaluate(() => JSON.stringify(Object.entries(localStorage)) + JSON.stringify(Object.entries(sessionStorage)))
    expect(!stored.includes(session.value), 'the session value is in web storage')
    await box(page, 'STARRAILGIFT').check()
    for (let i = 0; i < 30 && (await account(page)).body.codes.starrail.length < 2; i++) await page.waitForTimeout(100)
    mine = await account(page)
    expect(same(mine.body.codes, { starrail: ['HSRFESTIVAL26', 'STARRAILGIFT'] }), JSON.stringify(mine.body.codes))

    // 다른 브라우저(같은 디스코드 계정): 로그인하면 같은 체크가 보인다
    const other = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR' })
    await other.route('**/api/games/starrail/codes', (route) => route.fulfill({ json: SR }))
    await asUser(other, who(A, '테스트 민수'))
    const second = await other.newPage()
    await login(second)
    expect((await second.locator('.account-used').innerText()).replace(/\s+/g, ' ') === '스타레일 2개', await second.locator('.account-used').innerText())
    await second.goto(`${BASE}/#starrail/codes`)
    await second.locator('.code-used-note', { hasText: '디스코드 계정(테스트 민수)' }).waitFor()
    expect((await box(second, 'HSRFESTIVAL26').isChecked()) && (await box(second, 'STARRAILGIFT').isChecked()) && !(await box(second, 'TB7YZKJ3XM2P').isChecked()), 'the second browser does not show the checks of the account')
    // 거기서 하나를 풀면 첫 브라우저도 새로 고친 뒤 따라간다
    await box(second, 'HSRFESTIVAL26').uncheck()
    for (let i = 0; i < 30 && (await account(second)).body.codes.starrail.length > 1; i++) await second.waitForTimeout(100)
    await page.reload({ waitUntil: 'networkidle' })
    await page.locator('.code-used-note', { hasText: '디스코드 계정(테스트 민수)' }).waitFor()
    expect(!(await box(page, 'HSRFESTIVAL26').isChecked()) && (await box(page, 'STARRAILGIFT').isChecked()), 'the first browser did not follow')

    // 다른 디스코드 계정에는 아무것도 보이지 않는다
    const stranger = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR' })
    await stranger.route('**/api/games/starrail/codes', (route) => route.fulfill({ json: SR }))
    await asUser(stranger, who(B, '테스트 지호'))
    const third = await stranger.newPage()
    // 이 사람은 로고 옆의 단추로 로그인한다: 보던 화면으로 돌아오고 단추가 "내 계정"으로 바뀐다
    await third.goto(`${BASE}/#starrail/broadcasts`, { waitUntil: 'networkidle' })
    await third.locator('.sidebar-top .sidebar-login', { hasText: '로그인' }).click()
    await third.locator('.login-notice', { hasText: '디스코드 테스트 지호 님으로 로그인했어요.' }).waitFor()
    expect(third.url() === `${BASE}/#starrail/broadcasts`, third.url())
    await third.locator('.sidebar-login.mine[href="#starrail/account"]', { hasText: '내 계정' }).waitFor()
    const theirs = await account(third)
    expect(theirs.body.name === '테스트 지호' && same(theirs.body.codes, {}) && same(theirs.body.players, []), JSON.stringify(theirs))
    // 남의 로그인 쿠키 없이 남의 계정을 바꿀 길이 없다: 지호가 체크해도 민수의 계정은 그대로
    await third.goto(`${BASE}/#starrail/codes`)
    await box(third, 'TB7YZKJ3XM2P').check()
    for (let i = 0; i < 30 && !(await account(third)).body.codes.starrail; i++) await third.waitForTimeout(100)
    expect(same((await account(page)).body.codes, { starrail: ['STARRAILGIFT'] }), 'another account changed this one')

    // 로그아웃: 이 브라우저만 풀린다
    await page.goto(`${BASE}/#starrail/account`)
    await page.getByRole('button', { name: '로그아웃' }).click()
    await page.locator('.account').getByRole('link', { name: '디스코드로 로그인' }).waitFor()
    expect((await account(page)).status === 401, 'still logged in after logout')
    expect((await account(second)).status === 200, 'the other browser was logged out too')
    expect(same(await used(page), { starrail: ['STARRAILGIFT'] }), 'the checks of this browser were removed by logout')
    // 계정 지우기 (다른 브라우저에서): 모든 브라우저의 로그인이 풀리고, 다시 로그인하면 빈 계정이다
    for (const [target, label] of [[second, 'A'], [third, 'B']]) {
      await target.goto(`${BASE}/#starrail/account`)
      const section = target.locator('.account', { has: target.locator('#account-delete') })
      await section.getByRole('button', { name: '계정 지우기' }).click()
      await section.getByRole('button', { name: '계정 지우기' }).click()
      await target.locator('.account .privacy-done', { hasText: '계정을 지웠어요.' }).waitFor()
      expect((await account(target)).status === 401, `${label}: still logged in after deleting the account`)
    }
    await login(page)
    const again = await account(page)
    // 새 계정은 비어 있다. 이 브라우저에 남아 있던 체크는 지운 계정에서 받아 온 것이라 새 계정에 올리지 않고, 화면은 계정을 따른다
    expect(same(again.body.codes, {}) && same(again.body.players, []), JSON.stringify(again.body))
    expect(same(await used(page), {}), `checks after logging in to the new account: ${JSON.stringify(await used(page))}`)
    const section = page.locator('.account', { has: page.locator('#account-delete') })
    await section.getByRole('button', { name: '계정 지우기' }).click()
    await section.getByRole('button', { name: '계정 지우기' }).click()
    await page.locator('.account .privacy-done', { hasText: '계정을 지웠어요.' }).waitFor()
    await other.close()
    await stranger.close()
    return 'two browsers, two accounts'
  })

  for (const [value, text] of [
    ['cancel', '디스코드 로그인을 취소했어요.'],
    ['badcode', '디스코드에서 로그인 정보를 받지 못했어요. 잠시 후 다시 시도해 주세요.'],
  ]) {
    await run(`real login (mock discord): ${value} comes back to the same page with the reason and no login`, async (page, context) => {
      await asUser(context, value)
      await page.goto(`${BASE}/#starrail/account`, { waitUntil: 'networkidle' })
      await page.locator('.account').getByRole('link', { name: '디스코드로 로그인' }).click()
      const notice = page.locator('.login-notice')
      await notice.waitFor()
      expect((await notice.locator('p').innerText()) === text, await notice.innerText())
      expect(page.url() === `${BASE}/#starrail/account`, page.url())
      expect((await page.evaluate(() => fetch('/api/account').then((r) => r.status))) === 401, 'logged in anyway')
      expect(!(await context.cookies(BASE)).some((cookie) => cookie.name.startsWith('warpluck')), 'a login cookie was left behind')
    })
  }

  await run('real login (mock discord): a login link made in another browser does not log this one in', async (page, context) => {
    // 공격자가 자기 브라우저에서 로그인을 시작해 받은 돌아오는 주소를 남에게 열게 해도 (확인 값 쿠키가 없어서) 로그인되지 않는다
    const attacker = await browser.newContext()
    await asUser(attacker, who(B, '공격자'))
    const begun = await attacker.request.get(`${BASE}/api/auth/discord/login?page=starrail/codes`, { maxRedirects: 0 })
    const authorize = await attacker.request.get(begun.headers()['location'], { maxRedirects: 0 })
    const callback = authorize.headers()['location']
    expect(callback.startsWith(`${BASE}/api/auth/discord/callback?code=`), `callback address: ${callback}`)
    await attacker.close()
    await page.goto(callback, { waitUntil: 'networkidle' })
    const notice = page.locator('.login-notice')
    await notice.waitFor()
    expect((await notice.locator('p').innerText()).startsWith('로그인 시간이 지났거나 다른 브라우저에서 시작한 로그인이에요.'), await notice.innerText())
    expect((await page.evaluate(() => fetch('/api/account').then((r) => r.status))) === 401, 'logged in as someone else')
  })
} else {
  console.log(`SKIP real login: ${me?.enabled ? 'this server uses the real discord' : 'login is off on this server'} (the mock discord of tools/sandbox-stack is needed)`)
}

await browser.close()
const failed = results.filter(([ok]) => !ok)
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
