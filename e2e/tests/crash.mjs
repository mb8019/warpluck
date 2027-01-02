// 화면을 그리다 오류가 났을 때: 빈 화면 대신 안내가 나오고, 메뉴로 다른 화면에 갈 수 있는지. 쓰는 법: node tests/crash.mjs <base>
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const shot = (name) => new URL(`../out/crash-${name}.png`, import.meta.url).pathname

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  const uncaught = []
  page.on('pageerror', (e) => uncaught.push(String(e).slice(0, 160)))
  try {
    const note = await fn(page, context, uncaught)
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 600)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
// 목록 칸은 있지만 내용이 깨진 응답: 모양 확인은 지나가고 그리다가 오류가 난다
const BROKEN_CODES = { game: 'starrail', supported: true, checkedAt: new Date().toISOString(), stale: false, codes: [null, { code: 5 }] }

for (const [label, ctx] of [
  ['pc light', { colorScheme: 'light' }],
  ['phone dark', { ...devices['iPhone 13'], colorScheme: 'dark' }],
]) {
  await run(
    `${label}: a page that fails to draw shows a notice, the menu still works`,
    async (page, context, uncaught) => {
      await context.route('**/api/games/starrail/codes', (route) => route.fulfill({ json: BROKEN_CODES }))
      await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
      const notice = page.getByRole('alert').filter({ hasText: '화면을 그리지 못했어요' })
      await notice.waitFor()
      expect(await notice.getByRole('button', { name: '새로 고침' }).isVisible(), 'no reload button')
      expect((await notice.innerText()).includes('메뉴에서'), 'no hint about the menu')
      // 메뉴와 게임 고르기는 그대로 있다
      expect((await page.locator('nav a.nav-item').count()) >= 4, 'menu gone')
      expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
      const over = await page.evaluate(
        () => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
      )
      expect(over <= 1, `overflow ${over}`)
      await page.screenshot({ path: shot(label.replace(/ /g, '-')), fullPage: true })
      // 다른 화면으로 가면 다시 그린다
      await page.locator('nav a.nav-item').filter({ hasText: '뽑기 계획' }).first().click()
      await page.locator('h1', { hasText: '뽑기 계획' }).waitFor()
      expect((await page.getByText('화면을 그리지 못했어요').count()) === 0, 'notice stayed after leaving')
      // 돌아오면 (아직 깨진 응답이라) 다시 안내가 나온다: 빈 화면이 되지 않는다
      await page.goBack()
      await notice.waitFor()
      // 새로 고침을 누르면 다시 받는다 (이번에는 멀쩡한 응답)
      await context.unroute('**/api/games/starrail/codes')
      await context.route('**/api/games/starrail/codes', (route) =>
        route.fulfill({
          json: { ...BROKEN_CODES, codes: [{ code: 'STARRAILGIFT', rewards: ['성옥 ×50'], redeemUrl: null, expiresAt: null, noticeUrl: null }] },
        }),
      )
      await notice.getByRole('button', { name: '새로 고침' }).click()
      await page.locator('.code-row').first().waitFor()
      expect((await page.getByText('화면을 그리지 못했어요').count()) === 0, 'notice after reload')
      return 'ok'
    },
    ctx,
  )
}

// 화면 조각(따로 받는 스크립트)을 못 받을 때: 연결이 끊겼거나, 새 버전이 올라간 뒤 열려 있던 탭에서 생긴다.
// 스스로 새로 고치지 않고(적던 것과 결과가 사라진다) 그 자리에만 안내를 보여 준다
/** 떼어 둔 화면 조각의 파일 이름 앞부분 (frontend/src/panels.tsx) */
const PIECES = [
  'AccountPanel', 'BroadcastsPanel', 'ChangelogPanel', 'ChecklistPanel', 'CodesPanel', 'ComparePanel', 'FuturesPanel', 'GgstNewsPanel', 'GgstPanel', 'HistoryPanel', 'IncomePanel',
  'LimbusPanel', 'LostArkNewsPanel', 'MapleNewsPanel', 'MesoPlanPanel', 'PartyPanel', 'PlanPanel', 'PrivacyPanel', 'PyroxenePlan', 'RecruitmentCalculator', 'ShareCard', 'SilverPalaceLuck', 'SilverPalaceRewards', 'StarforceLuckPanel', 'StarforcePanel', 'StatsPanel', 'TodayPanel', 'TrickcalPlan',
]
const PIECE_URL = new RegExp(`/assets/(${PIECES.join('|')})-[^/]+\\.js$`)
/**
 * 게임을 볼 때 쉬는 틈에 미리 받는 조각: 그 게임의 메뉴에 있는 화면과 모든 게임에 있는 화면 가운데 자주 여는 것 (메뉴를 보고 따로 적은 것.
 * frontend/src/panels.tsx의 panel(게임들, …)과 같아야 한다)
 */
const EVERY_GAME = ['ChecklistPanel', 'TodayPanel']
/** 잘 열지 않는 화면: 쉬는 틈에 받지 않고 그 화면으로 가는 링크에 손을 댈 때 받는다 (조각 → 사이드바의 링크) */
const ON_INTENT = { ChangelogPanel: '.sidebar-updates', PrivacyPanel: '.sidebar-privacy', AccountPanel: '.sidebar-login', PartyPanel: '.sidebar-party' }
/** 결과가 있어야 보이는 조각: 쉬는 틈에 받지 않고 분석을 시작할 때 받는다 */
const WITH_RESULTS = ['HistoryPanel', 'ShareCard', 'StatsPanel']
const BY_GAME = {
  starrail: [...EVERY_GAME, 'BroadcastsPanel', 'CodesPanel', 'ComparePanel', 'IncomePanel', 'PlanPanel'],
  maplestory: [...EVERY_GAME, 'BroadcastsPanel', 'MapleNewsPanel', 'MesoPlanPanel', 'StarforceLuckPanel', 'StarforcePanel'],
}
/** 게임마다의 첫 화면 조각 (게임을 고르려 할 때 미리 받는다) */
const FIRST_SCREENS = ['CodesPanel', 'GgstPanel', 'LimbusPanel', 'LostArkNewsPanel', 'RecruitmentCalculator', 'SilverPalaceLuck', 'StarforcePanel']
/** 스크립트 이름들에서 받은 조각 이름 */
const piecesIn = (files) => [...new Set(files.map((file) => file.split('-')[0]).filter((name) => PIECES.includes(name)))].sort()

await run('a screen piece that cannot be fetched shows a notice in its place, without reloading', async (page, context, uncaught) => {
  let loads = 0
  page.on('domcontentloaded', () => loads++)
  let blocked = 0
  // 길티기어 화면 조각만 없는 것처럼 답한다 (새 버전이 올라가 예전 조각이 없어진 경우)
  const gone = (route) => {
    blocked++
    return route.fulfill({ status: 404, contentType: 'text/html', body: '<html>not found</html>' })
  }
  await context.route(/\/assets\/GgstPanel-[^/]+\.js$/, gone)
  await page.goto(`${BASE}/#ggst`, { waitUntil: 'networkidle' })
  const notice = page.locator('.piece-failed')
  await notice.waitFor({ timeout: 15000 })
  expect((await notice.getAttribute('role')) === 'alert', 'the notice is not announced')
  // 기다려도 스스로 새로 고치지 않고, 본문 전체가 오류 안내로 바뀌지도 않는다
  await page.waitForTimeout(1500)
  expect(loads === 1, `the page loaded ${loads} times (want: no reload by itself)`)
  expect(blocked >= 1, 'the piece was never asked for')
  expect((await page.locator('.crash').count()) === 0, 'the whole page was replaced by the crash notice')
  expect((await page.locator('h1').count()) === 1 && (await page.locator('.game-select-button').count()) === 1, 'the heading or the menu is gone')
  expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
  await page.screenshot({ path: shot('piece'), fullPage: true })
  // 다른 화면은 그대로 열린다
  await page.locator('.game-select-button').click()
  await page.getByRole('option', { name: /스타레일/ }).click()
  await page.locator('h1', { hasText: '뽑기 운 분석' }).waitFor()
  expect((await page.locator('.piece-failed').count()) === 0, 'the notice stayed on another screen')
  // 안내의 단추로 새로 고치면 (이번에는 조각이 있다) 화면이 뜬다
  await page.goto(`${BASE}/#ggst`)
  await notice.waitFor()
  await context.unroute(/\/assets\/GgstPanel-[^/]+\.js$/, gone)
  await notice.getByRole('button', { name: '새로 고침' }).click()
  await page.locator('main .card:not(.piece-failed):not(.muted)').first().waitFor({ timeout: 15000 })
  expect((await page.locator('.piece-failed').count()) === 0, 'the notice is still there after reloading')
  expect(page.url().endsWith('#ggst'), `address after reloading: ${page.url()}`)
  return `${loads} loads, piece asked ${blocked} times`
})

await run('pieces that fail in the background leave the screen alone: what was typed and the results stay', async (page, context, uncaught) => {
  let loads = 0
  page.on('domcontentloaded', () => loads++)
  const failed = new Set()
  // 떼어 둔 조각을 모두 못 받는다 (첫 화면이 뜬 직후 연결이 끊긴 것처럼)
  await context.route(PIECE_URL, (route) => {
    failed.add(route.request().url().split('/').pop().split('-')[0])
    return route.abort()
  })
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'domcontentloaded' })
  const box = page.locator('main textarea').first()
  await box.fill('적는 중이던 주소')
  // 쉬는 틈의 미리 받기(이 게임의 조각)가 모두 실패할 때까지 기다린다
  const want = BY_GAME.starrail
  const deadline = Date.now() + 15000
  while (failed.size < want.length && Date.now() < deadline) await page.waitForTimeout(200)
  expect([...failed].sort().join() === [...want].sort().join(), `pieces fetched in the background: ${[...failed].sort()} (want ${[...want].sort()})`)
  await page.waitForTimeout(1000)
  expect(loads === 1, `the page reloaded by itself (${loads} loads)`)
  expect((await box.inputValue()) === '적는 중이던 주소', 'what was typed is gone')
  expect((await page.locator('.piece-failed, .crash').count()) === 0, 'a notice appeared on a screen that needs no piece')
  // 샘플 결과를 띄운다: 결과 아래 공유 카드 조각만 안내로 바뀌고 결과는 그대로 보인다
  await page.getByRole('tab', { name: '샘플 체험' }).click()
  await page.getByRole('button', { name: /샘플/ }).last().click()
  await page.locator('.summary').first().waitFor({ timeout: 20000 })
  await page.locator('.piece-failed').first().waitFor({ timeout: 10000 })
  expect((await page.locator('.crash').count()) === 0, 'the results were replaced by the crash notice')
  // 가챠 기록 화면도 조각(통계·기록 표) 자리에만 안내가 나오고, 돌아오면 결과가 그대로 있다
  await page.locator('nav a.nav-item', { hasText: '가챠 기록' }).first().click()
  await page.locator('.piece-failed').first().waitFor({ timeout: 10000 })
  expect((await page.locator('.crash').count()) === 0, 'the record screen was replaced by the crash notice')
  await page.locator('nav a.nav-item', { hasText: '운 분석' }).first().click()
  await page.locator('.summary').first().waitFor({ timeout: 10000 })
  // 다시 열어도 "불러오는 중"에 머물지 않고 안내가 나온다
  await page.locator('.piece-failed').first().waitFor({ timeout: 10000 })
  expect((await page.getByText('화면을 불러오는 중이에요…').count()) === 0, 'a piece is still shown as loading')
  expect(loads === 1, `the page reloaded by itself (${loads} loads)`)
  expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
  await page.screenshot({ path: shot('piece-results'), fullPage: true })
  return `${failed.size} pieces failed, results kept`
})

/** 그 게임의 조각을 다 받을 때까지 기다린다 (다른 게임의 조각은 받지 않는다) */
async function waitForPieces(page, scripts, want) {
  const missing = () => want.filter((name) => !scripts.some((file) => file.startsWith(`${name}-`)))
  const deadline = Date.now() + 15000
  while (missing().length > 0 && Date.now() < deadline) await page.waitForTimeout(200)
  expect(missing().length === 0, `pieces not fetched in the background: ${missing()}`)
  await page.waitForLoadState('networkidle')
  await page.waitForTimeout(800)
}

await run('screen pieces are separate scripts: only the current game’s menu screens are fetched in the background, rare screens when their link is touched, result pieces when an analysis starts', async (page, context) => {
  // 로그인이 꺼져 있는 서버처럼: 로고 옆 단추가 내 계정 화면으로 간다 (켜져 있으면 바로 디스코드로 가서 조각이 필요 없다)
  await context.route('**/api/auth/me', (route) => route.fulfill({ json: { enabled: false, user: null } }))
  const scripts = []
  page.on('request', (request) => {
    if (request.resourceType() === 'script') scripts.push(request.url().split('/').pop())
  })
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'load' })
  // 처음 받는 스크립트에는 조각이 들어 있지 않고, 쉬는 틈에 이 게임의 조각만 따로 받는다
  await waitForPieces(page, scripts, BY_GAME.starrail)
  expect(piecesIn(scripts).join() === [...BY_GAME.starrail].sort().join(), `pieces fetched for 스타레일: ${piecesIn(scripts)}`)
  const before = scripts.length
  await page.locator('nav a.nav-item', { hasText: '운 비교' }).first().click()
  await page.locator('.compare-pick').waitFor()
  await page.locator('nav a.nav-item', { hasText: '뽑기 계획' }).first().click()
  await page.locator('h1', { hasText: '뽑기 계획' }).waitFor()
  expect(scripts.length === before, `scripts fetched after the first screen was idle: ${scripts.slice(before)}`)
  // 잘 열지 않는 화면(업데이트 기록·개인정보 안내·내 계정)은 그 링크에 손을 대면 받는다
  for (const [name, link] of Object.entries(ON_INTENT)) {
    expect(!scripts.some((file) => file.startsWith(`${name}-`)), `${name} was fetched before its link was touched`)
    // 스치고 지나가면 받지 않는다 (마우스가 들어왔다가 곧바로 나갔다)
    await page.locator(link).evaluate((a) => {
      a.dispatchEvent(new PointerEvent('pointerover', { bubbles: true, relatedTarget: document.body }))
      a.dispatchEvent(new PointerEvent('pointerout', { bubbles: true, relatedTarget: document.body }))
    })
    await page.waitForTimeout(400)
    expect(!scripts.some((file) => file.startsWith(`${name}-`)), `${name} was fetched although the pointer only passed over its link`)
    await page.locator(link).hover()
    await waitForPieces(page, scripts, [name])
  }
  // 결과가 있어야 보이는 조각(공유 카드·기록 통계·기록 목록)은 분석을 시작하면 받는다: 결과가 뜨면 그 자리에 바로 있다
  expect(!WITH_RESULTS.some((name) => scripts.some((file) => file.startsWith(`${name}-`))), `result pieces were fetched before any analysis: ${piecesIn(scripts)}`)
  await page.locator('nav a.nav-item', { hasText: '운 분석' }).first().click()
  await page.getByRole('tab', { name: '샘플 체험' }).click()
  await page.getByRole('button', { name: /샘플/ }).last().click()
  await page.locator('.summary').first().waitFor({ timeout: 20000 })
  await waitForPieces(page, scripts, WITH_RESULTS)
  await page.locator('.share-card').first().waitFor({ timeout: 10000 })
  expect((await page.locator('.piece-failed').count()) === 0 && (await page.getByText('화면을 불러오는 중이에요…').count()) === 0, 'a result piece is missing or still loading')
  // 게임을 고르려 하면(목록 단추에 손을 대면) 게임마다의 첫 화면 조각을 받는다
  await page.locator('.game-select-button').hover()
  await waitForPieces(page, scripts, FIRST_SCREENS)
  // 메이플스토리로 바꾸면 첫 화면은 이미 받아 둔 것으로 뜨고, 메이플의 나머지 조각을 쉬는 틈에 받는다
  const beforeMaple = scripts.length
  await page.locator('.game-select-button').click()
  await page.getByRole('option', { name: /메이플/ }).click()
  await page.locator('h1', { hasText: '스타포스 계산' }).waitFor()
  expect(!scripts.slice(beforeMaple).some((file) => file.startsWith('StarforcePanel-')), 'the first screen of 메이플스토리 was fetched again after switching')
  await waitForPieces(page, scripts, BY_GAME.maplestory)
  const afterMaple = scripts.length
  for (const label of ['메소 계획', '스타포스 운 분석', '소식']) {
    await page.locator('nav a.nav-item', { hasText: label }).first().click()
    await page.locator('h1', { hasText: label }).waitFor()
  }
  expect(scripts.length === afterMaple, `scripts fetched when opening 메이플스토리 screens: ${scripts.slice(afterMaple)}`)
  // 블루 아카이브·길티기어·림버스·실버 팰리스의 첫 화면 말고 다른 조각은 받지 않았다
  const never = PIECES.filter((name) => ![...BY_GAME.starrail, ...BY_GAME.maplestory, ...FIRST_SCREENS, ...Object.keys(ON_INTENT), ...WITH_RESULTS].includes(name))
  expect(!never.some((name) => scripts.some((file) => file.startsWith(`${name}-`))), `pieces of other games were fetched: ${piecesIn(scripts).filter((name) => never.includes(name))}`)
  return `${before} scripts for 스타레일, ${afterMaple} after 메이플스토리`
})

await run('a screen whose look (CSS) could not be fetched keeps showing the notice, never an unstyled screen', async (page, context, uncaught) => {
  let loads = 0
  page.on('domcontentloaded', () => loads++)
  // 스타포스 계산의 CSS를 한 번만 못 받는다 (연결이 잠깐 끊긴 것처럼). 그 뒤로는 받을 수 있다
  let blocked = 0
  const once = (route) => (blocked++ === 0 ? route.abort() : route.continue())
  await context.route(/\/assets\/StarforcePanel-[^/]+\.css$/, once)
  await page.goto(`${BASE}/#maplestory`, { waitUntil: 'networkidle' })
  const notice = page.locator('.piece-failed')
  await notice.waitFor({ timeout: 15000 })
  // 다른 화면에 갔다가 돌아와도, 모양 없는 화면이 아니라 안내가 나온다 (새로 고쳐야 다시 받는다)
  await page.locator('nav a.nav-item', { hasText: '메소 계획' }).first().click()
  await page.locator('h1', { hasText: '메소 계획' }).waitFor()
  await page.locator('nav a.nav-item', { hasText: '스타포스 계산' }).first().click()
  await notice.waitFor({ timeout: 10000 })
  expect((await page.getByLabel('지금 별').count()) === 0, 'the screen was drawn without its look')
  expect(loads === 1, `the page reloaded by itself (${loads} loads)`)
  expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
  // 안내의 단추로 새로 고치면 화면이 뜬다
  await notice.getByRole('button', { name: '새로 고침' }).click()
  await page.getByLabel('지금 별').waitFor({ timeout: 15000 })
  return `css asked ${blocked} times`
})

await run('even when the menu itself cannot draw, the whole screen shows a notice', async (page, context, uncaught) => {
  // 게임 목록이 배열이기는 하지만 내용이 깨졌다
  await context.route('**/api/games', (route) => route.fulfill({ json: [null, { slug: 7 }] }))
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  await page.waitForTimeout(300)
  const h1 = await page.locator('h1').first().innerText()
  const blank = (await page.locator('body').innerText()).trim().length
  expect(blank > 20, `blank screen (${blank} chars)`)
  expect(uncaught.length === 0, `uncaught: ${uncaught.join(' | ')}`)
  await page.screenshot({ path: shot('app'), fullPage: true })
  return `heading: ${h1}`
})

await run('responses that are not what was promised become a message, not raw English errors', async (page, context) => {
  const seen = []
  for (const [body, type] of [
    ['{"codes": [', 'application/json'],
    ['null', 'application/json'],
    ['"text"', 'application/json'],
    ['{}', 'application/json'],
    ['<html>login</html>', 'text/html'],
    ['', 'application/json'],
  ]) {
    await context.unroute('**/api/games/zzz/codes').catch(() => {})
    await context.route('**/api/games/zzz/codes', (route) => route.fulfill({ status: 200, contentType: type, body }))
    await page.goto(`${BASE}/#zzz/codes`, { waitUntil: 'networkidle' })
    await page.reload({ waitUntil: 'networkidle' })
    const alert = page.locator('.codes [role=alert]')
    await alert.waitFor()
    const text = await alert.innerText()
    expect(text === '서버 응답을 읽지 못했어요. 잠시 후 다시 시도해 주세요.', `${JSON.stringify(body)} → "${text}"`)
    expect((await page.getByText('화면을 그리지 못했어요').count()) === 0, `${JSON.stringify(body)} crashed the page`)
    seen.push(body.slice(0, 8))
  }
  return `${seen.length} bodies`
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
