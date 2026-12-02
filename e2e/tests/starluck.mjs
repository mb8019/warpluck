// 메이플스토리 스타포스 운 분석 화면 테스트. 쓰는 법: node tests/starluck.mjs <base>
// 화면의 계산은 /api/maplestory/starforce/history의 응답을 바꿔 끼워서 본다 (기댓값은 손으로 구해 주석에 적었다. 순위(상위 %)만
// 이 파일에 따로 짠 계산으로 견준다). 서버는 이상한 입력으로 두드려 보고, 테스트 스택(흉내 넥슨 서버)이면 처음부터 끝까지 받아 본다.
// 진짜 넥슨 키는 쓰지 않는다: 운영 서버에서는 가짜 키가 거절되는 것까지만 본다.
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
const shot = (name) => new URL(`../out/starluck-${name}.png`, import.meta.url).pathname
const API = '**/api/maplestory/starforce/history'
const KEY = 'test_e2e_SECRET0123456789'
/** 한국 시간 2026년 12월 2일 오후 3시 */
const NOW = new Date('2026-12-02T06:00:00Z')

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL|Failed to load resource/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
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

/** 시도 하나 (서버가 정리해 준 모양) */
const A = (at, before, result, more = {}) => ({
  at, before, after: result === 'success' ? before + 1 : result === 'destroy' ? 12 : before, result,
  starCatch: 'no', guard: 'no', sure: 'no', cut: 0, skip: null, item: '아케인셰이드 샤이닝로드', ...more,
})
const D = '2026-11-30T12:00:'
/**
 * 손으로 구한 기댓값 (지금 확률 = 표 × 1.05, 파괴는 남은 확률에 비례):
 *  17성: 성공 0.15×1.05 = 0.1575, 파괴 0.068×(1−0.1575)/(1−0.15) = 0.0674      × 5번 (성공 1, 유지 3, 파괴 1)
 *  15성 파괴 방지: 성공 0.315, 파괴 0                                            × 1번 (유지)
 *  16성 파괴 감소 30%: 성공 0.315, 파괴 0.021×0.685/0.7×0.7 = 0.014385           × 1번 (성공)
 *  14성: 성공 0.315                                                              × 1번 (유지)
 *  5성, 파괴 감소를 못 읽음(터지지 않는 별이라 상관없다): 성공 0.7875            × 1번 (성공)
 *  2025-06-10 (스타캐치가 있던 때) 10성: 스타캐치 성공 0.525, 스타캐치 없이 0.5   × 1번씩 (성공, 유지)
 *  2026-03-19 (스타캐치가 사라진 날) 12성 스타캐치 성공: 0.42                    × 1번 (성공)
 * → 견준 시도 12번, 성공 5번, 기대 0.7875+0.315+0.315+0.315+0.7875+1.025+0.42 = 3.965 → "4.0번", 차이 +1.035 → "+1.0번"
 * → 터질 수 있던 시도 6번(17성 5 + 16성 1), 파괴 1번, 기대 0.337+0.014385 = 0.351385 → "0.4번", 차이 +0.6
 * 견주지 않는 것: 확정 성공 1, 슈페리얼 1, 개편 전 1, 읽지 못함 5 (그날의 스타캐치 없는 시도, 확정인데 실패, skip unknown, 하락, 20성의 파괴 감소 모름)
 */
const HAND = [
  A(D + '01Z', 17, 'keep'), A(D + '02Z', 17, 'keep'), A(D + '03Z', 17, 'destroy'), A(D + '04Z', 17, 'keep'), A(D + '05Z', 17, 'success'),
  A(D + '06Z', 15, 'keep', { guard: 'yes', item: '에테르넬 나이트헬름' }),
  A(D + '07Z', 16, 'success', { cut: 30, item: '에테르넬 나이트헬름' }),
  A(D + '08Z', 14, 'keep', { item: '에테르넬 나이트헬름' }),
  A(D + '09Z', 5, 'success', { cut: null, item: '에테르넬 나이트헬름' }),
  A('2025-06-10T03:00:00Z', 10, 'success', { starCatch: 'yes' }), A('2025-06-10T03:00:10Z', 10, 'keep'),
  A('2026-03-19T03:00:00Z', 12, 'success', { starCatch: 'yes' }), A('2026-03-19T03:00:10Z', 12, 'keep'),
  A(D + '20Z', 15, 'success', { sure: 'yes' }), A(D + '21Z', 15, 'keep', { sure: 'yes' }),
  A(D + '22Z', 3, 'success', { skip: 'superior' }), A(D + '23Z', 3, 'success', { skip: 'unknown' }),
  A('2025-03-10T03:00:00Z', 17, 'keep'),
  { ...A(D + '24Z', 17, 'keep'), result: 'drop', after: 16 },
  A(D + '25Z', 20, 'keep', { cut: null }),
]

/** 따로 짠 순위 계산: 확률이 제각각인 시도에서 k번 넘게 일어날 확률과 꼭 k번일 확률 */
function tail(ps, k) {
  let dist = [1]
  for (const p of ps) {
    const next = new Array(dist.length + 1).fill(0)
    dist.forEach((v, i) => { next[i] += v * (1 - p); next[i + 1] += v * p })
    dist = next
  }
  return { above: dist.slice(k + 1).reduce((a, b) => a + b, 0), equal: dist[k] ?? 0, below: dist.slice(0, k).reduce((a, b) => a + b, 0) }
}
const label = (top) => { const p = Math.round(top * 100); return p < 1 ? '상위 1% 안' : p > 99 ? '하위 1% 안' : p <= 50 ? `상위 ${p}%` : `하위 ${100 - p}%` }

/** 응답을 바꿔 끼운다. answer(요청 본문, 몇 번째) → { status, body } 또는 기록 목록 */
async function mock(page, answer) {
  const calls = []
  await page.route(API, async (route) => {
    const request = route.request()
    const body = request.postDataJSON()
    calls.push({ method: request.method(), body })
    const got = await answer(body, calls.length - 1)
    if (Array.isArray(got)) return route.fulfill({ json: { from: body.from, to: body.to, attempts: got, truncated: false, unread: 0 } })
    return route.fulfill({ status: got.status ?? 200, contentType: 'application/json', body: typeof got.body === 'string' ? got.body : JSON.stringify(got.body) })
  })
  return calls
}

async function open(page) {
  await page.clock.setFixedTime(NOW)
  await page.goto(`${BASE}/#maplestory/starluck`)
  await page.getByRole('heading', { name: '스타포스 운 분석', level: 1 }).waitFor()
}

async function fetchWith(page, key = KEY, period = '30') {
  await page.getByLabel('넥슨 API 키').fill(key)
  await page.getByLabel('기간').selectOption(period)
  await page.getByRole('button', { name: '기록 받기' }).click()
}

await run('메뉴에서 들어가고 제목과 안내가 보인다', async (page) => {
  await page.goto(`${BASE}/#maplestory`)
  await page.getByRole('link', { name: '스타포스 운 분석' }).first().click()
  await page.getByRole('heading', { name: '스타포스 운 분석', level: 1 }).waitFor()
  expect(page.url().endsWith('#maplestory/starluck'), `주소 ${page.url()}`)
  expect((await page.title()).startsWith('스타포스 운 분석'), `제목 ${await page.title()}`)
  await page.getByText('Data based on NEXON Open API').first().waitFor()
  expect(await page.getByLabel('넥슨 API 키').getAttribute('type') === 'password', '키 칸은 가려져 있어야 한다')
  expect(await page.getByRole('button', { name: '기록 받기' }).isDisabled(), '키가 비면 받기 단추를 못 누른다')
  expect((await page.getByRole('heading', { name: '결과' }).count()) === 0, '받기 전에는 결과가 없다')
})

await run('손으로 구한 기댓값과 같다 (성공·파괴, 시대별 확률, 빼는 시도)', async (page) => {
  // 가장 최근 조각에만 기록을 돌려준다
  const calls = await mock(page, (body, n) => (n === 0 ? HAND : []))
  await open(page)
  await fetchWith(page)
  await page.getByRole('heading', { name: '결과' }).waitFor()
  const text = async (id) => (await page.getByTestId(id).innerText()).replace(/\s+/g, ' ')
  expect((await text('success-detail')) === '성공 5번 · 기대 4.0번 (+1.0번)', `성공: ${await text('success-detail')}`)
  expect((await text('destroy-detail')) === '파괴 1번 · 기대 0.4번 (+0.6번) · 터질 수 있던 시도 6번', `파괴: ${await text('destroy-detail')}`)
  const summary = (await page.locator('.sfl-summary').innerText()).replace(/\s+/g, ' ')
  expect(summary.includes('12번 받은 기록 20번'), `견준 시도: ${summary}`)
  // 순위는 따로 짠 계산과 견준다
  const won = tail([0.1575, 0.1575, 0.1575, 0.1575, 0.1575, 0.315, 0.315, 0.315, 0.7875, 0.525, 0.5, 0.42], 5)
  const broke = tail([0.0674, 0.0674, 0.0674, 0.0674, 0.0674, 0.014385], 1)
  const successTop = label(won.above + won.equal / 2)
  const destroyTop = label(broke.below + broke.equal / 2)
  expect((await text('success-luck')).endsWith(successTop), `성공 운 ${await text('success-luck')} (기대 ${successTop})`)
  expect((await text('destroy-luck')).endsWith(destroyTop), `파괴 운 ${await text('destroy-luck')} (기대 ${destroyTop})`)
  const left = (await page.getByRole('list', { name: '견주지 않은 시도' }).innerText()).replace(/\s+/g, ' ')
  for (const part of ['이벤트 등) 1번', '쓴 시도 1번', '개편 전의 시도 1번', '읽지 못한 시도 5번']) expect(left.includes(part), `빼는 시도 "${part}": ${left}`)
  // 별마다: 17성은 5번 가운데 1번 성공 = 20.0%, 기대 15.75% → 15.8%
  const row17 = (await page.locator('.sfl-row', { hasText: '17 → 18성' }).innerText()).replace(/\s+/g, ' ')
  expect(row17.includes('실제 20.0%') && row17.includes('기대 15.8% · 5번'), `17성 줄: ${row17}`)
  const row10 = (await page.locator('.sfl-row', { hasText: '10 → 11성' }).innerText()).replace(/\s+/g, ' ')
  // 스타캐치가 있던 때: (0.525 + 0.5) / 2 = 51.25% → 51.3%
  expect(row10.includes('실제 50.0%') && row10.includes('기대 51.3% · 2번'), `10성 줄: ${row10}`)
  // 표에 같은 숫자
  await page.getByText('표로 보기').click()
  const cells = (await page.locator('.sfl-table').first().locator('tbody tr', { hasText: '17 → 18성' }).innerText()).replace(/\s+/g, ' ')
  expect(cells === '17 → 18성 5 1 0.8 1 0.3', `표의 17성 줄: ${cells}`)
  // 장비: 많이 한 것부터 (샤이닝로드 8번: 17성 5 + 10성 2 + 12성 1, 나이트헬름 4번)
  const items = (await page.locator('.sfl-items tbody').innerText()).replace(/[ \t]+/g, ' ').split('\n').map((line) => line.trim()).filter(Boolean).join('|')
  expect(items === '아케인셰이드 샤이닝로드 8 3 1 18성|에테르넬 나이트헬름 4 2 0 17성', `장비 표: ${items}`)
  expect(calls.length === 2, `30일이면 요청 2번: ${calls.length}`)
  await page.screenshot({ path: shot('hand'), fullPage: true })
  return `${successTop}, ${destroyTop}`
})

await run('기간을 16일씩 나눠 최근 것부터 받고 키는 본문으로만 보낸다', async (page) => {
  const calls = await mock(page, () => [])
  await open(page)
  await fetchWith(page, `  ${KEY}  `, '90')
  await page.getByRole('heading', { name: '결과' }).waitFor()
  await page.getByText('이 기간에는 스타포스 강화 기록이 없어요').waitFor()
  // 90일: 2026-09-04 ~ 2026-12-02, 16일씩 6조각 (마지막은 10일)
  const ranges = calls.map((call) => `${call.body.from}~${call.body.to}`).join(' ')
  expect(ranges === '2026-11-17~2026-12-02 2026-11-01~2026-11-16 2026-10-16~2026-10-31 2026-09-30~2026-10-15 2026-09-14~2026-09-29 2026-09-04~2026-09-13', `조각: ${ranges}`)
  expect(calls.every((call) => call.method === 'POST' && call.body.key === KEY && Object.keys(call.body).sort().join() === 'from,key,to'), '본문은 key·from·to뿐, 키는 앞뒤 빈칸을 뗀 것')
  // "전부"는 개편 다음 날부터
  calls.length = 0
  await fetchWith(page, KEY, 'all')
  await page.getByRole('status').waitFor({ state: 'detached', timeout: 20000 })
  expect(calls.at(-1).body.from === '2025-03-21' && calls[0].body.to === '2026-12-02', `전부: ${calls.at(-1).body.from} ~ ${calls[0].body.to}`)
  return `${calls.length}조각`
})

await run('키와 기록을 주소·저장소·화면 글에 남기지 않는다', async (page) => {
  const seen = []
  page.on('request', (request) => seen.push(request.url()))
  await mock(page, (body) => (body.to === '2026-12-02' ? HAND : []))
  await open(page)
  await fetchWith(page)
  await page.getByRole('heading', { name: '결과' }).waitFor()
  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie, location.href, ...[...document.querySelectorAll('body *')].filter((element) => element.tagName !== 'INPUT').map((element) => [...element.attributes].map((a) => a.value).join(' ') + (element.children.length ? '' : element.textContent))]))
  expect(!stored.includes('SECRET'), '키가 저장소나 화면 글에 있다')
  expect(!JSON.stringify(await page.evaluate(() => ({ ...localStorage }))).includes('샤이닝로드'), '기록이 저장소에 있다')
  expect(seen.every((url) => !url.includes('SECRET')), '키가 주소에 있다')
  // 다른 화면에 다녀와도 결과는 남고(이 탭의 메모리), 키 칸은 비어 있다
  await page.getByRole('link', { name: '메소 계획' }).first().click()
  await page.getByRole('heading', { name: '메소 계획', level: 1 }).waitFor()
  await page.getByRole('link', { name: '스타포스 운 분석' }).first().click()
  await page.getByTestId('success-detail').waitFor()
  expect((await page.getByLabel('넥슨 API 키').inputValue()) === '', '다녀오면 키 칸은 비어 있어야 한다')
  // 결과 지우기
  await page.getByRole('button', { name: '결과 지우기' }).click()
  expect((await page.getByRole('heading', { name: '결과' }).count()) === 0, '지우면 결과가 없어야 한다')
  // 새로 고치면 아무것도 없다
  await fetchWith(page)
  await page.getByTestId('success-detail').waitFor()
  await page.reload()
  await page.getByRole('heading', { name: '스타포스 운 분석', level: 1 }).waitFor()
  expect((await page.getByRole('heading', { name: '결과' }).count()) === 0 && (await page.getByLabel('넥슨 API 키').inputValue()) === '', '새로 고치면 결과와 키가 없어야 한다')
})

await run('키 모양이 아니면 보내지 않고 알려 준다', async (page) => {
  const calls = await mock(page, () => [])
  await open(page)
  for (const bad of ['짧음', 'has space 0123456789', 'a'.repeat(301), 'test_0123456789<script>']) {
    await fetchWith(page, bad)
    await page.getByRole('alert').filter({ hasText: '넥슨 API 키의 모양이 아니에요' }).waitFor()
  }
  expect(calls.length === 0, `보낸 요청 ${calls.length}`)
})

await run('받다가 실패하면 까닭을 알리고 받은 데까지 보여 준다', async (page) => {
  await mock(page, (body, n) => (n === 0 ? HAND : { status: 429, body: { detail: '넥슨의 요청 한도에 걸렸어요. 잠시 뒤에 다시 해 주세요.', status: 429 } }))
  await open(page)
  await fetchWith(page, KEY, '90')
  await page.getByRole('alert').filter({ hasText: '넥슨의 요청 한도에 걸렸어요' }).waitFor()
  await page.getByText('받다가 멈춰서 2026년 11월 17일부터의 기록만 견줬어요.').waitFor()
  await page.getByTestId('success-detail').waitFor()
  expect(await page.getByRole('button', { name: '기록 받기' }).isEnabled(), '다시 받을 수 있어야 한다')
  // 처음부터 실패하면 결과 없이 안내만
  await page.getByRole('button', { name: '결과 지우기' }).click()
  await page.unroute(API)
  await mock(page, () => ({ status: 400, body: { detail: '넥슨이 이 API 키를 받아 주지 않았어요. 키를 다시 확인해 주세요.', status: 400 } }))
  await fetchWith(page)
  await page.getByRole('alert').filter({ hasText: '키를 다시 확인해 주세요' }).waitFor()
  expect((await page.getByRole('heading', { name: '결과' }).count()) === 0, '결과가 없어야 한다')
})

await run('그만 받기를 누르면 멈추고 받은 데까지 보여 준다', async (page) => {
  let release
  const gate = new Promise((resolve) => { release = resolve })
  const calls = await mock(page, async (body, n) => {
    if (n === 1) await gate
    return n === 0 ? HAND : []
  })
  await open(page)
  await fetchWith(page, KEY, '90')
  await page.getByText('90일 가운데 16일을 받았어요').waitFor()
  expect(await page.getByLabel('넥슨 API 키').isDisabled(), '받는 동안 키 칸은 잠근다')
  await page.getByRole('button', { name: '그만 받기' }).click()
  await page.getByTestId('success-detail').waitFor()
  release()
  await page.getByText('받다가 멈춰서').waitFor()
  expect((await page.getByRole('alert').count()) === 0, '스스로 멈춘 것은 오류가 아니다')
  await page.waitForTimeout(300)
  expect(calls.length === 2, `멈춘 뒤에는 더 보내지 않는다: ${calls.length}`)
})

await run('서버 응답이 이상해도 화면이 깨지지 않는다', async (page) => {
  const odd = [
    { body: 'null' }, { body: '[]' }, { body: '<html>' }, { body: { attempts: 'x' } }, { body: { attempts: [null] } }, { body: { attempts: [{}] } },
    { body: { attempts: [{ ...HAND[0], result: 'win' }] } }, { body: { attempts: [{ ...HAND[0], before: '17' }] } }, { body: { attempts: [{ ...HAND[0], guard: true }] } }, { body: { attempts: [{ ...HAND[0], before: 1.5 }] } },
    { body: { attempts: [{ ...HAND[0], item: null }] } }, { status: 500, body: 'oops' }, { status: 502, body: '<html>bad gateway</html>' },
  ]
  let index = 0
  await mock(page, () => odd[index])
  await open(page)
  for (index = 0; index < odd.length; index += 1) {
    await fetchWith(page)
    await page.getByRole('alert').waitFor()
    expect((await page.getByRole('heading', { name: '결과' }).count()) === 0, `${index}번째: 결과가 없어야 한다`)
    expect(!(await page.getByRole('alert').innerText()).match(/undefined|NaN|TypeError|JSON/), `${index}번째 안내: ${await page.getByRole('alert').innerText()}`)
  }
  // 모양은 맞지만 값이 이상한 시도: 견주지 않고 "읽지 못한 시도"로 센다 (NaN이 화면에 나오지 않는다)
  await page.unroute(API)
  await mock(page, (body, n) => (n === 0 ? [A('어제', 17, 'keep'), A(D + '01Z', 99, 'keep'), A(D + '02Z', -3, 'keep'), A(D + '04Z', 17, 'keep', { cut: 500 }),
    A(D + '05Z', 17, 'destroy', { guard: 'yes' }), A(D + '06Z', 3, 'destroy'), A(D + '07Z', 30, 'keep'), A(D + '08Z', 17, 'keep', { item: '<img src=x onerror=alert(1)>' })] : []))
  await fetchWith(page)
  await page.getByRole('heading', { name: '결과' }).waitFor()
  const all = await page.locator('.starforce-luck').innerText()
  expect(!/NaN|undefined|Infinity|Invalid/.test(all), `이상한 글: ${all.match(/.{20}(NaN|undefined|Infinity|Invalid).{20}/)?.[0]}`)
  expect(all.includes('읽지 못한 시도 7번'), `읽지 못한 시도: ${all.match(/읽지 못한[^\n]*/)?.[0]}`)
  expect(all.includes('<img src=x onerror=alert(1)>') && (await page.locator('.starforce-luck img').count()) === 0, '장비 이름은 글로만 보여야 한다')
})

await run('좁은 화면·어두운 화면에서 넘치지 않고 접근성 검사를 지난다', async (page) => {
  await mock(page, (body, n) => (n === 0 ? HAND : []))
  await open(page)
  await fetchWith(page)
  await page.getByTestId('success-detail').waitFor()
  await page.getByText('표로 보기').click()
  const over = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
  expect(over <= 0, `옆으로 ${over}px 넘친다`)
  await page.evaluate(axeSource)
  const violations = await page.evaluate(async () => (await window.axe.run(document, { runOnly: ['wcag2a', 'wcag2aa'] })).violations.map((v) => `${v.id}: ${v.nodes[0].html.slice(0, 120)}`))
  expect(violations.length === 0, violations.join(' | '))
  await page.screenshot({ path: shot('phone-dark'), fullPage: true })
}, { viewport: { width: 360, height: 780 }, colorScheme: 'dark' })

await run('다른 시간대의 브라우저에서도 한국 날짜로 묻는다', async (page) => {
  const calls = await mock(page, () => [])
  // 한국은 12월 3일 0시 30분, 로스앤젤레스는 아직 12월 2일 아침
  await page.clock.setFixedTime(new Date('2026-12-02T15:30:00Z'))
  await page.goto(`${BASE}/#maplestory/starluck`)
  await fetchWith(page)
  await page.getByRole('heading', { name: '결과' }).waitFor()
  expect(calls[0].body.to === '2026-12-03' && calls.at(-1).body.from === '2026-11-04', `${calls.at(-1).body.from} ~ ${calls[0].body.to}`)
  await page.getByText('2026년 11월 4일 ~ 2026년 12월 3일').waitFor()
}, { timezoneId: 'America/Los_Angeles' })

await run('서버: 이상한 입력을 한국어 안내로 거절한다 (5xx 없음)', async (page) => {
  const today = new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
  const post = (data, headers = { 'Content-Type': 'application/json' }) => page.request.post(`${BASE}/api/maplestory/starforce/history`, { data, headers })
  const bodies = [
    '', '{', 'null', '[]', '"x"', '17', '{}', JSON.stringify({ key: null, from: today, to: today }), JSON.stringify({ key: 17, from: today, to: today }),
    JSON.stringify({ key: ['a'], from: today, to: today }), JSON.stringify({ key: 'short', from: today, to: today }),
    JSON.stringify({ key: 'test_\u0000SECRET0123456789', from: today, to: today }), JSON.stringify({ key: 'test_SECRET0123\r\nX-Evil: 1', from: today, to: today }),
    JSON.stringify({ key: 'k'.repeat(5000), from: today, to: today }), JSON.stringify({ key: KEY, from: null, to: today }), JSON.stringify({ key: KEY, from: today, to: null }),
    JSON.stringify({ key: KEY, from: '2026-13-45', to: today }), JSON.stringify({ key: KEY, from: today, to: '2020-01-01' }), JSON.stringify({ key: KEY, from: '2023-12-27', to: '2023-12-28' }),
    JSON.stringify({ key: KEY, from: '2026-01-01', to: '2026-03-01' }), JSON.stringify({ key: KEY, from: '9999-12-31', to: '9999-12-31' }),
    JSON.stringify({ key: KEY, from: { a: 1 }, to: [today] }), JSON.stringify({ key: KEY, from: today + 'T00:00', to: today }), JSON.stringify({ key: KEY, from: 'x'.repeat(100000), to: today }),
  ]
  for (const data of bodies) {
    // 글자 그대로 보낸다 (Buffer가 아니면 Playwright가 JSON으로 다시 적는다)
    const response = await post(Buffer.from(data))
    const text = await response.text()
    expect(response.status() === 400, `${data.slice(0, 60)} → ${response.status()} ${text.slice(0, 100)}`)
    expect(/[가-힣]/.test(JSON.parse(text).detail) && !text.includes('SECRET'), `안내: ${text.slice(0, 160)}`)
  }
  expect((await post('key=x', { 'Content-Type': 'application/x-www-form-urlencoded' })).status() === 415, '폼으로 보내면 415')
  for (const method of ['get', 'put', 'delete', 'patch']) {
    const response = await page.request[method](`${BASE}/api/maplestory/starforce/history`)
    expect(response.status() === 405, `${method} → ${response.status()}`)
  }
})

await run('서버: 가짜 키는 거절되고(흉내 서버면 정해 둔 기록을 끝까지 받는다)', async (page) => {
  const today = new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
  const probe = await page.request.post(`${BASE}/api/maplestory/starforce/history`, { data: { key: 'test_e2e_0123456789', from: today, to: today } })
  const body = await probe.json().catch(() => ({}))
  if (probe.status() !== 200) {
    // 진짜 넥슨: 가짜 키를 받아 주지 않는다 (서버가 꺼 둔 상태면 503)
    expect([400, 503].includes(probe.status()) && /[가-힣]/.test(body.detail ?? ''), `가짜 키 → ${probe.status()} ${JSON.stringify(body).slice(0, 200)}`)
    return `흉내 서버가 아니라 여기까지만 (${probe.status()}: ${body.detail})`
  }
  expect(probe.headers()['cache-control']?.includes('no-store'), `기록 응답은 저장하지 않게: ${probe.headers()['cache-control']}`)
  expect(!JSON.stringify(body).includes('캐릭터') && !JSON.stringify(body).includes('스카니아'), '캐릭터 이름·월드는 보내지 않는다')
  for (const [key, status, words] of [['test_badkey_0123456', 400, '키를 다시 확인'], ['test_limit_01234567', 429, '요청 한도'], ['test_maint_01234567', 502, '점검'], ['test_odd_0123456789', 502, '받지 못했어요']]) {
    const response = await page.request.post(`${BASE}/api/maplestory/starforce/history`, { data: { key, from: today, to: today } })
    const detail = (await response.json()).detail
    expect(response.status() === status && detail.includes(words), `${key} → ${response.status()} ${detail}`)
  }
  // 화면으로 처음부터 끝까지 (시간을 멈추지 않는다: 흉내 서버가 오늘을 기준으로 기록을 준다)
  await page.goto(`${BASE}/#maplestory/starluck`)
  await fetchWith(page, 'test_e2e_0123456789', '90')
  await page.getByRole('heading', { name: '결과' }).waitFor({ timeout: 90000 })
  const text = async (id) => (await page.getByTestId(id).innerText()).replace(/\s+/g, ' ')
  /*
   * 흉내 서버의 정해 둔 기록 (tools/sandbox-stack/nexonmock.py), 손으로 구한 값:
   *  어제: 15성 성공, 16성 유지·성공, 17성 유지 2·파괴 1, 15성 유지(파괴 방지), 10성 성공(1+1), 5성 성공, 22성 유지, 17성 유지(파괴 감소 30%)
   *        + 확정 성공 1, 슈페리얼 1, 강화권 1 (빼는 것)
   *  이틀 전(3개씩 나눠 받음): 12성 성공·유지, 13성 유지·성공, 14성 유지 / 20일 전: 20성 성공, 21성 유지·파괴 / 40일 전: 18성 유지 3·성공 1
   *  성공 기대: 0.315×4(15·16·16·15성) + 0.1575×5(17성 4 + 22성) + 0.525 + 0.7875 = 3.36, 0.42×2 + 0.3675×2 + 0.315 = 1.89, 0.315 + 0.1575×2 = 0.63, 0.1575×4 = 0.63 → 6.51
   *  성공 8번(4 + 2 + 1 + 1), 견준 시도 23번, 받은 기록 26번
   *  파괴 기대: 15성 0.02055 + 16성 0.02055×2 + 17성 0.0674×3 + 17성 0.0674×0.7 + 22성 0.17×0.8425/0.85 = 0.1685
   *            + 20성 0.105×0.685/0.7 = 0.10275 + 21성 0.126375×2 = 0.25275 + 18성 0.0674×4 = 0.2696 → 0.0617 + 0.2022 + 0.0472 + 0.1685 + 0.1028 + 0.2528 + 0.2696 = 1.105, 터질 수 있던 시도 15번, 파괴 2번
   */
  expect((await text('success-detail')) === '성공 8번 · 기대 6.5번 (+1.5번)', `성공: ${await text('success-detail')}`)
  expect((await text('destroy-detail')) === '파괴 2번 · 기대 1.1번 (+0.9번) · 터질 수 있던 시도 15번', `파괴: ${await text('destroy-detail')}`)
  const summary = (await page.locator('.sfl-summary').innerText()).replace(/\s+/g, ' ')
  expect(summary.includes('23번 받은 기록 26번'), `견준 시도: ${summary}`)
  const left = (await page.getByRole('list', { name: '견주지 않은 시도' }).innerText()).replace(/\s+/g, ' ')
  expect(left.includes('이벤트 등) 1번') && left.includes('쓴 시도 2번') && !left.includes('읽지 못한'), `빼는 시도: ${left}`)
  await page.screenshot({ path: shot('stack'), fullPage: true })
  return (await text('success-luck')) + ' / ' + (await text('destroy-luck'))
})

await browser.close()
const failed = results.filter(([ok]) => !ok).length
console.log(`\n${results.length - failed}/${results.length} 통과`)
process.exit(failed ? 1 : 0)
