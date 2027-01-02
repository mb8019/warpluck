// 탭 제목과 링크 미리보기(OG 태그) 테스트. 쓰는 법: node tests/meta.mjs <base>
import { createRequire } from 'node:module'
import http from 'node:http'
import https from 'node:https'
const { chromium } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}

async function run(name, fn) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul' })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 700)}`)
  }
  await context.close()
}
// 첫 화면을 원하는 Host로 받는다 (브라우저로는 Host를 바꿀 수 없다)
const fetchHtml = (host, headers = {}) =>
  new Promise((resolve, reject) => {
    const url = new URL(BASE)
    const lib = url.protocol === 'https:' ? https : http
    const req = lib.request(
      {
        hostname: url.hostname,
        port: url.port || (url.protocol === 'https:' ? 443 : 80),
        path: '/',
        method: 'GET',
        headers: { ...(host ? { Host: host } : {}), ...headers },
        servername: url.hostname,
      },
      (res) => {
        const chunks = []
        res.on('data', (c) => chunks.push(c))
        res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body: Buffer.concat(chunks).toString('utf8') }))
      },
    )
    req.on('error', reject)
    req.end()
  })
const meta = (html, key) => (html.match(new RegExp(`<meta (?:property|name)="${key}" content="([^"]*)"`)) ?? [])[1]
const png = (buffer) => ({ ok: buffer.subarray(1, 4).toString() === 'PNG', width: buffer.readUInt32BE(16), height: buffer.readUInt32BE(20) })

await run('tab title names the page and the game', async (page) => {
  const cases = [
    ['#genshin', '운 분석 · 원신 | 워프럭'],
    ['#starrail/records', '가챠 기록 · 스타레일 | 워프럭'],
    ['#zzz/plan', '뽑기 계획 · 젠레스 | 워프럭'],
    ['#starrail/income', '버전 재화 · 스타레일 | 워프럭'],
    ['#wuwa/income', '버전 재화 · 명조 | 워프럭'],
    ['#genshin/income', '버전 재화 · 원신 | 워프럭'],
    ['#zzz/income', '버전 재화 · 젠레스 | 워프럭'],
    ['#wuwa/codes', '리딤코드 · 명조 | 워프럭'],
    ['#genshin/broadcasts', '특별방송 · 원신 | 워프럭'],
    ['#bluearchive', '운 분석 · 블아 | 워프럭'],
    ['#bluearchive/futures', '미래시 · 블아 | 워프럭'],
    ['#bluearchive/codes', '쿠폰 · 블아 | 워프럭'],
    ['#ggst', '전적 검색 · 길티기어 | 워프럭'],
    ['#ggst/news', '새소식 · 길티기어 | 워프럭'],
    ['#limbus', '최신 소식 · 림버스 | 워프럭'],
    ['#limbus/futures', '발푸밤·일정 · 림버스 | 워프럭'],
    ['#eternalreturn', '쿠폰 · 이리 | 워프럭'],
    ['#eternalreturn/broadcasts', '특별방송 · 이리 | 워프럭'],
    ['#silverpalace', '운 분석 · 실팰 | 워프럭'],
    ['#silverpalace/plan', '뽑기 계획 · 실팰 | 워프럭'],
    ['#silverpalace/income', '버전 재화 · 실팰 | 워프럭'],
    ['#silverpalace/codes', '리딤코드 · 실팰 | 워프럭'],
    ['#silverpalace/broadcasts', '특별방송 · 실팰 | 워프럭'],
    ['#trickcal', '쿠폰 · 트릭컬 | 워프럭'],
    ['#lostark', '소식 · 로아 | 워프럭'],
    ['#lostark/broadcasts', '특별방송 · 로아 | 워프럭'],
    ['#trickcal/plan', '뽑기 계획 · 트릭컬 | 워프럭'],
    ['#maplestory', '스타포스 계산 · 메이플 | 워프럭'],
    ['#maplestory/starluck', '스타포스 운 분석 · 메이플 | 워프럭'],
    ['#maplestory/meso', '메소 계획 · 메이플 | 워프럭'],
    ['#maplestory/party', '보스 파티 | 워프럭'],
    ['#maplestory/news', '소식 · 메이플 | 워프럭'],
    ['#maplestory/broadcasts', '특별방송 · 메이플 | 워프럭'],
    ['#starrail/today', '오늘 한눈에 | 워프럭'],
    ['#limbus/checklist', '일퀘 체크 | 워프럭'],
    ['#ggst/updates', '업데이트 기록 | 워프럭'],
    ['#zzz/privacy', '개인정보·안내 | 워프럭'],
    ['#wuwa/account', '내 계정 | 워프럭'],
  ]
  for (const [hash, title] of cases) {
    await page.goto(`${BASE}/${hash}`, { waitUntil: 'domcontentloaded' })
    await page.locator('h1').first().waitFor()
    const got = await page.title()
    expect(got === title, `${hash}: "${got}" (wanted "${title}")`)
  }
  return `${cases.length} pages`
})

await run('title follows the menu, the game picker and the back button', async (page) => {
  await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
  expect((await page.title()) === '운 분석 · 스타레일 | 워프럭', await page.title())
  await page.locator('nav.sidebar-nav a, nav a.nav-item').filter({ hasText: '리딤코드' }).first().click()
  await page.waitForFunction(() => document.title.startsWith('리딤코드'))
  expect((await page.title()) === '리딤코드 · 스타레일 | 워프럭', await page.title())
  await page.locator('.sidebar-today').click()
  await page.waitForFunction(() => document.title.startsWith('오늘 한눈에'))
  await page.goBack()
  await page.waitForFunction(() => document.title.startsWith('리딤코드'))
  await page.goto(`${BASE}/#wuwa/codes`)
  await page.waitForFunction(() => document.title === '리딤코드 · 명조 | 워프럭')
  // 모르는 주소는 지금 화면 그대로
  await page.evaluate(() => {
    location.hash = '#nope'
  })
  await page.waitForTimeout(200)
  expect((await page.title()) === '리딤코드 · 명조 | 워프럭', await page.title())
  return 'ok'
})

await run('link preview tags are complete and the picture is a real 1200x630 PNG', async (page) => {
  const res = await fetchHtml(null)
  expect(res.status === 200, `status ${res.status}`)
  for (const key of [
    'og:type',
    'og:site_name',
    'og:locale',
    'og:title',
    'og:description',
    'og:url',
    'og:image',
    'og:image:width',
    'og:image:height',
    'og:image:alt',
    'twitter:card',
    'description',
  ]) {
    expect((meta(res.body, key) ?? '').length > 0, `missing ${key}`)
  }
  expect(meta(res.body, 'og:title').includes('워프럭') && meta(res.body, 'og:description').length <= 200, 'title/description')
  expect(
    meta(res.body, 'og:image:width') === '1200' &&
      meta(res.body, 'og:image:height') === '630' &&
      meta(res.body, 'twitter:card') === 'summary_large_image',
    'sizes',
  )
  expect(!res.body.includes('__SITE_ORIGIN__'), 'placeholder left in the page')
  const image = await page.request.get(`${BASE}/og-image.png`)
  const info = png(await image.body())
  expect(
    image.status() === 200 && image.headers()['content-type'] === 'image/png' && info.ok && info.width === 1200 && info.height === 630,
    `image ${image.status()} ${JSON.stringify(info)}`,
  )
  expect((await image.body()).length < 300 * 1024, 'image too heavy')
  return `og:image ${meta(res.body, 'og:image')}`
})

await run('picture address is absolute on a domain, relative elsewhere, never taken from odd hosts', async () => {
  const local = new URL(BASE).hostname === 'localhost' || /^\d+\./.test(new URL(BASE).hostname)
  if (!local) {
    // 실제 사이트: 그 도메인의 https 주소여야 한다
    const res = await fetchHtml(null)
    const origin = `https://${new URL(BASE).hostname}`
    expect(
      meta(res.body, 'og:image') === `${origin}/og-image.png` && meta(res.body, 'og:url') === `${origin}/`,
      `${meta(res.body, 'og:image')} ${meta(res.body, 'og:url')}`,
    )
    return `live: ${meta(res.body, 'og:image')}`
  }
  const cases = [
    ['warpluck.example.com', 'https://warpluck.example.com'],
    ['WARPLUCK.Example.com:8443', 'https://warpluck.example.com'],
    ['a-b.example.co.kr', 'https://a-b.example.co.kr'],
    ['localhost:8000', ''],
    ['192.168.0.5', ''],
    ['bad_host.example.com', ''],
    ['example', ''],
    ['-bad.example.com', ''],
    ['a..example.com', ''],
  ]
  for (const [host, origin] of cases) {
    const res = await fetchHtml(host)
    // 모양이 틀린 호스트는 nginx가 400으로 돌려보내기도 한다 (그것도 괜찮다)
    if (res.status === 400 && origin === '') continue
    expect(res.status === 200, `${host}: status ${res.status}`)
    expect(
      meta(res.body, 'og:image') === `${origin}/og-image.png` && meta(res.body, 'og:url') === `${origin}/`,
      `${host}: ${meta(res.body, 'og:image')} ${meta(res.body, 'og:url')}`,
    )
    expect(!res.body.includes('__SITE_ORIGIN__'), `${host}: placeholder left`)
  }
  // 따옴표·꺾쇠가 든 호스트는 nginx가 받지 않는다 (받더라도 글자 그대로 들어가면 안 된다)
  const odd = await fetchHtml('evil.com"><script>alert(1)</script>')
  expect(odd.status === 400 || !odd.body.includes('<script>alert(1)'), `odd host: ${odd.status}`)
  // 압축해서 받아도 바뀌어 있고, 바뀌지 않았으면 304
  const gz = await fetchHtml('warpluck.example.com', { 'Accept-Encoding': 'gzip' })
  expect(gz.headers['content-encoding'] === 'gzip', `not compressed: ${gz.headers['content-encoding']}`)
  const first = await fetchHtml('warpluck.example.com')
  expect(first.headers['last-modified'], 'no last-modified')
  const again = await fetchHtml('warpluck.example.com', { 'If-Modified-Since': first.headers['last-modified'] })
  expect(again.status === 304, `conditional: ${again.status}`)
  expect((first.headers['cache-control'] ?? '').includes('no-cache'), `cache: ${first.headers['cache-control']}`)
  return `${cases.length} hosts`
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
