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
  'BroadcastsPanel', 'ChangelogPanel', 'ChecklistPanel', 'CodesPanel', 'ComparePanel', 'FuturesPanel', 'GgstNewsPanel', 'GgstPanel', 'HistoryPanel',
  'LimbusPanel', 'MapleNewsPanel', 'MesoPlanPanel', 'PlanPanel', 'PrivacyPanel', 'PyroxenePlan', 'RecruitmentCalculator', 'ShareCard', 'StarforceLuckPanel', 'StarforcePanel', 'StatsPanel', 'TodayPanel',
]
const PIECE_URL = new RegExp(`/assets/(${PIECES.join('|')})-[^/]+\\.js$`)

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
  // 쉬는 틈의 미리 받기가 모두 실패할 때까지 기다린다
  const deadline = Date.now() + 15000
  while (failed.size < PIECES.length && Date.now() < deadline) await page.waitForTimeout(200)
  expect(failed.size === PIECES.length, `only ${failed.size} of ${PIECES.length} pieces were fetched in the background`)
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

await run('screen pieces are separate scripts fetched in the background, so opening a screen later needs no request', async (page) => {
  const scripts = []
  page.on('request', (request) => {
    if (request.resourceType() === 'script') scripts.push(request.url().split('/').pop())
  })
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'load' })
  // 처음 받는 스크립트에는 조각이 들어 있지 않고, 쉬는 틈에 하나씩 따로 받는다
  const missing = () => PIECES.filter((name) => !scripts.some((file) => file.startsWith(`${name}-`)))
  const deadline = Date.now() + 15000
  while (missing().length > 0 && Date.now() < deadline) await page.waitForTimeout(200)
  expect(missing().length === 0, `pieces not fetched in the background: ${missing()}`)
  await page.waitForLoadState('networkidle')
  const before = scripts.length
  await page.locator('nav a.nav-item', { hasText: '운 비교' }).first().click()
  await page.locator('.compare-pick').waitFor()
  await page.locator('nav a.nav-item', { hasText: '뽑기 계획' }).first().click()
  await page.locator('h1', { hasText: '뽑기 계획' }).waitFor()
  expect(scripts.length === before, `scripts fetched after the first screen was idle: ${scripts.slice(before)}`)
  return `${before} scripts up front and in the background`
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
