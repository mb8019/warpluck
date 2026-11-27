// 홈 화면에 추가(매니페스트·아이콘·설치 버튼·바로 가기) 테스트. 쓰는 법: node tests/install.mjs <base>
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
const shot = (name) => new URL(`../out/install-${name}.png`, import.meta.url).pathname
const overflow = (page) =>
  page.evaluate(() => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width))
const axe = async (page) => {
  await page.evaluate(axeSource)
  return page.evaluate(async () =>
    (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}:${v.nodes[0].html.slice(0, 80)}`),
  )
}

async function run(name, fn, options = {}) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'ko-KR', timezoneId: 'Asia/Seoul', ...options })
  const page = await context.newPage()
  const errors = []
  const warnings = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
    if (/manifest/i.test(m.text())) warnings.push(m.text().slice(0, 200))
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    if (warnings.length) throw new Error(`manifest messages: ${warnings.join(' | ')}`)
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 900)}`)
    await page.screenshot({ path: shot(`fail-${name.replace(/[^a-z0-9]+/gi, '_')}`), fullPage: true }).catch(() => {})
  }
  await context.close()
}
// PNG 머리에서 크기와 색 방식(2 = 불투명 RGB, 6 = 투명 포함)을 읽는다
const png = (buffer) => ({
  ok: buffer.subarray(1, 4).toString() === 'PNG',
  width: buffer.readUInt32BE(16),
  height: buffer.readUInt32BE(20),
  color: buffer[25],
})
// 브라우저가 "설치할 수 있다"고 알리는 것을 흉내 낸다
const offer = (page, outcome) =>
  page.evaluate((result) => {
    const event = new Event('beforeinstallprompt', { cancelable: true })
    event.prompt = () => {
      window.__prompted = (window.__prompted ?? 0) + 1
      return Promise.resolve()
    }
    event.userChoice = Promise.resolve({ outcome: result })
    window.dispatchEvent(event)
    return event.defaultPrevented
  }, outcome)

await run('manifest and icons are real files with the right types', async (page) => {
  const res = await page.request.get(`${BASE}/manifest.webmanifest`)
  expect(res.status() === 200, `manifest ${res.status()}`)
  expect(res.headers()['content-type'] === 'application/manifest+json', `type ${res.headers()['content-type']}`)
  expect(res.headers()['x-content-type-options'] === 'nosniff', 'security header missing on the manifest')
  const manifest = JSON.parse(await res.text())
  expect(manifest.name === '워프럭' && manifest.short_name === '워프럭' && manifest.lang === 'ko', 'names')
  expect(manifest.start_url === '/' && manifest.scope === '/' && manifest.id === '/' && manifest.display === 'standalone', 'start')
  expect(/^#[0-9a-f]{6}$/.test(manifest.theme_color) && manifest.background_color === manifest.theme_color, 'colors')
  expect(manifest.icons.length === 3, 'icons')
  const seen = []
  for (const icon of manifest.icons) {
    const file = await page.request.get(`${BASE}${icon.src}`)
    expect(file.status() === 200 && file.headers()['content-type'] === 'image/png', `${icon.src} ${file.status()} ${file.headers()['content-type']}`)
    const info = png(await file.body())
    expect(info.ok && `${info.width}x${info.height}` === icon.sizes, `${icon.src} is ${info.width}x${info.height}, manifest says ${icon.sizes}`)
    // 잘라 쓰는 아이콘은 바탕이 꽉 차야 한다 (투명하면 흰 테두리가 생긴다)
    if (icon.purpose === 'maskable') expect(info.color === 2, `${icon.src} has transparency`)
    expect(/max-age=\d+/.test(file.headers()['cache-control'] ?? ''), `${icon.src} cache: ${file.headers()['cache-control']}`)
    seen.push(`${icon.sizes} ${icon.purpose}`)
  }
  expect(
    manifest.icons.some((i) => i.sizes === '192x192') &&
      manifest.icons.some((i) => i.sizes === '512x512' && i.purpose === 'any') &&
      manifest.icons.some((i) => i.purpose === 'maskable'),
    'need 192, 512 and a maskable icon',
  )
  const apple = await page.request.get(`${BASE}/apple-touch-icon.png`)
  const appleInfo = png(await apple.body())
  expect(
    apple.status() === 200 && appleInfo.width === 180 && appleInfo.height === 180 && appleInfo.color === 2,
    `apple icon ${apple.status()} ${JSON.stringify(appleInfo)}`,
  )
  // 없는 아이콘은 첫 화면 대신 404
  for (const missing of ['/app-icon-999.png', '/apple-touch-icon-precomposed.png']) {
    const none = await page.request.get(`${BASE}${missing}`)
    if (missing === '/app-icon-999.png') expect(none.status() === 404, `${missing} ${none.status()}`)
  }
  expect(manifest.shortcuts.map((s) => s.url).join() === '/?open=today,/?open=codes,/?open=checklist', 'shortcuts')
  return seen.join(', ')
})

await run('page head points at them and the browser reads the manifest without complaints', async (page, context) => {
  await page.goto(`${BASE}/#genshin`, { waitUntil: 'networkidle' })
  expect((await page.locator('link[rel=manifest]').getAttribute('href')) === '/manifest.webmanifest', 'manifest link')
  expect((await page.locator('link[rel=apple-touch-icon]').getAttribute('href')) === '/apple-touch-icon.png', 'apple icon link')
  expect((await page.locator('meta[name=apple-mobile-web-app-title]').getAttribute('content')) === '워프럭', 'apple title')
  const description = await page.locator('meta[name=description]').getAttribute('content')
  expect(description.includes('명조') && description.includes('리딤코드'), description)
  const cdp = await context.newCDPSession(page)
  const parsed = await cdp.send('Page.getAppManifest')
  expect(parsed.url.endsWith('/manifest.webmanifest') && parsed.errors.length === 0, `manifest errors: ${JSON.stringify(parsed.errors)}`)
  const { installabilityErrors } = await cdp.send('Page.getInstallabilityErrors')
  // 시험용 브라우저 창(시크릿과 같다)이라 생기는 것만 넘어간다
  const real = installabilityErrors.filter((e) => e.errorId !== 'in-incognito')
  expect(real.length === 0, `installability: ${JSON.stringify(installabilityErrors)}`)
  return `browser: ${installabilityErrors.map((e) => e.errorId).join() || 'installable'}`
})

await run(
  'address bar color follows the light and dark screen',
  async (page) => {
    await page.goto(`${BASE}/#genshin`, { waitUntil: 'networkidle' })
    const state = () =>
      page.evaluate(() => {
        const rgb = getComputedStyle(document.body).backgroundColor.match(/\d+/g).slice(0, 3).map(Number)
        return {
          theme: document.documentElement.dataset.theme,
          bar: document.querySelector('meta[name=theme-color]').content,
          body: '#' + rgb.map((n) => n.toString(16).padStart(2, '0')).join(''),
        }
      })
    const dark = await state()
    expect(dark.theme === 'dark' && dark.bar === dark.body, `dark ${JSON.stringify(dark)}`)
    await page.getByRole('button', { name: '밝게 보기' }).click()
    const light = await state()
    expect(light.theme === 'light' && light.bar === light.body && light.bar !== dark.bar, `light ${JSON.stringify(light)}`)
    // 새로 고쳐도 그리기 전에 맞춘다 (index.html의 스크립트)
    await page.reload({ waitUntil: 'domcontentloaded' })
    const again = await state()
    expect(again.theme === 'light' && again.bar === light.bar, `after reload ${JSON.stringify(again)}`)
    return `${dark.bar} / ${light.bar}`
  },
  { colorScheme: 'dark' },
)

await run('shortcuts open the right page and drop the question mark part', async (page) => {
  const open = async (path) => {
    await page.goto(`${BASE}${path}`, { waitUntil: 'networkidle' })
    return { url: page.url().slice(BASE.length), h1: await page.locator('h1').first().innerText() }
  }
  let r = await open('/?open=today')
  expect(r.url === '/#genshin/today' && r.h1 === '오늘 한눈에', JSON.stringify(r))
  r = await open('/?open=codes')
  expect(r.url === '/#genshin/codes' && r.h1 === '리딤코드', JSON.stringify(r))
  r = await open('/?open=checklist')
  expect(r.url === '/#genshin/checklist' && r.h1 === '일퀘 체크', JSON.stringify(r))
  // 마지막으로 본 게임을 따라간다
  await page.goto(`${BASE}/#bluearchive`, { waitUntil: 'networkidle' })
  r = await open('/?open=codes')
  expect(r.url === '/#bluearchive/codes' && r.h1 === '쿠폰', JSON.stringify(r))
  r = await open('/?open=today')
  expect(r.url === '/#bluearchive/today', JSON.stringify(r))
  // 리딤코드가 없는 게임이면 그 게임의 첫 화면
  await page.goto(`${BASE}/#ggst`, { waitUntil: 'networkidle' })
  r = await open('/?open=codes')
  expect(r.url === '/#ggst' && r.h1 === '전적 검색', JSON.stringify(r))
  // 주소에 화면이 적혀 있으면 그쪽이 먼저
  r = await open('/?open=today#zzz/codes')
  expect(r.url === '/#zzz/codes' && r.h1 === '리딤코드', JSON.stringify(r))
  // 모르는 값은 평소처럼 연다
  r = await open('/?open=%3Cscript%3E')
  expect(r.url.endsWith('#zzz') && (await page.locator('script[src]').count()) === 1, JSON.stringify(r))
  // 뒤로 가기가 물음표 주소로 돌아가지 않는다
  await open('/?open=today')
  await page.locator('.sidebar-privacy').click()
  await page.waitForTimeout(200)
  await page.goBack()
  await page.waitForTimeout(200)
  expect(page.url().slice(BASE.length) === '/#zzz/today', page.url())
  return 'ok'
})

await run(
  'install button appears only when the browser offers it, and asks once',
  async (page) => {
    await page.goto(`${BASE}/#starrail`, { waitUntil: 'networkidle' })
    expect((await page.locator('.footer-install').count()) === 0, 'line shown without an offer')
    expect(await offer(page, 'dismissed'), 'the browser banner was not held back')
    const line = page.locator('.footer-install')
    await line.waitFor()
    expect((await line.innerText()).replace(/\s+/g, ' ') === '홈 화면에 추가 앱처럼 주소창 없이 바로 열 수 있어요.', await line.innerText())
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await line.getByRole('button', { name: '홈 화면에 추가' }).click()
    await page.waitForFunction(() => window.__prompted === 1)
    // 같은 신호는 한 번만 쓸 수 있어서, 취소하면 다음 신호가 올 때까지 사라진다
    await line.waitFor({ state: 'detached' })
    // 안내 화면에서도 된다
    await page.locator('.sidebar-privacy').click()
    const section = page.locator('section[aria-labelledby=privacy-install]')
    await section.waitFor()
    expect((await section.getByRole('button').count()) === 0, 'button without an offer')
    await offer(page, 'dismissed')
    await section.getByRole('button', { name: '홈 화면에 추가' }).click()
    await section.getByText('넣지 않았어요').waitFor()
    await offer(page, 'accepted')
    await section.getByRole('button', { name: '홈 화면에 추가' }).click()
    await section.getByText('홈 화면에 넣었어요.').waitFor()
    expect((await section.getByText('넣지 않았어요').count()) === 0, 'old message left')
    expect((await section.getByRole('button').count()) === 0 && (await page.locator('.footer-install').count()) === 0, 'still offering after adding')
    expect((await page.evaluate(() => window.__prompted)) === 3, 'prompt count')
    const text = await section.innerText()
    expect(text.includes('안드로이드') && text.includes('아이폰') && text.includes('PC') && text.includes('이 브라우저 자료 백업'), 'instructions')
    const v2 = await axe(page)
    expect(v2.length === 0, `axe ${v2}`)
    await section.screenshot({ path: shot('section-pc') })
    return 'ok'
  },
  { colorScheme: 'light' },
)

await run('browser menu install while the page is open is noticed', async (page) => {
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  await offer(page, 'accepted')
  await page.locator('.footer-install').waitFor()
  await page.evaluate(() => window.dispatchEvent(new Event('appinstalled')))
  await page.locator('.footer-install').waitFor({ state: 'detached' })
  await page.locator('section[aria-labelledby=privacy-install]').getByText('홈 화면에 넣었어요.').waitFor()
  return 'ok'
})

// 홈 화면에서 연 화면: 안드로이드·PC는 display-mode로, 아이폰은 navigator.standalone으로 안다
for (const [label, script] of [
  [
    'display-mode',
    () => {
      const real = window.matchMedia.bind(window)
      window.matchMedia = (query) =>
        query === '(display-mode: standalone)' ? { matches: true, media: query, addEventListener() {}, removeEventListener() {} } : real(query)
    },
  ],
  [
    'iphone flag',
    () => {
      Object.defineProperty(Navigator.prototype, 'standalone', { get: () => true })
    },
  ],
]) {
  await run(
    `opened from the home screen (${label}): no install line, says so`,
    async (page, context) => {
      await context.addInitScript(script)
      await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
      await offer(page, 'accepted')
      await page.waitForTimeout(200)
      expect((await page.locator('.footer-install').count()) === 0, 'install line inside the installed app')
      const section = page.locator('section[aria-labelledby=privacy-install]')
      expect((await section.innerText()).includes('지금 홈 화면에서 연 화면이에요.'), 'no installed note')
      expect((await section.getByRole('button').count()) === 0, 'button inside the installed app')
      // 밝은·어두운 화면 바꾸기는 그대로 된다 (matchMedia를 같이 쓴다)
      const before = await page.evaluate(() => document.documentElement.dataset.theme)
      await page.locator('.theme-toggle').click()
      expect((await page.evaluate(() => document.documentElement.dataset.theme)) !== before, 'theme toggle broke')
      return 'ok'
    },
    label === 'iphone flag' ? { ...devices['iPhone 13'] } : {},
  )
}

await run(
  'iphone: shows how to add from the share menu, fits the screen',
  async (page) => {
    await page.goto(`${BASE}/#starrail/codes`, { waitUntil: 'networkidle' })
    const line = page.locator('.footer-install')
    expect((await line.innerText()).includes('공유 버튼') && (await line.getByRole('button').count()) === 0, await line.innerText())
    expect((await overflow(page)) <= 0, 'overflow')
    await page.locator('.footer-privacy a').click()
    const section = page.locator('section[aria-labelledby=privacy-install]')
    await section.waitFor()
    expect((await overflow(page)) <= 0, 'overflow on the info page')
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await section.screenshot({ path: shot('section-phone') })
    return 'ok'
  },
  { ...devices['iPhone 13'], colorScheme: 'dark' },
)

await run(
  'android phone with an offer: button fits and is big enough to tap',
  async (page) => {
    await page.goto(`${BASE}/#zzz/today`, { waitUntil: 'networkidle' })
    expect((await page.locator('.footer-install').count()) === 0, 'line without an offer on android')
    await offer(page, 'accepted')
    const button = page.locator('.footer-install').getByRole('button')
    await button.waitFor()
    const box = await button.boundingBox()
    expect(box.height >= 24 && box.width >= 24, `tap target ${box.width}x${box.height}`)
    expect((await overflow(page)) <= 0, 'overflow')
    const v = await axe(page)
    expect(v.length === 0, `axe ${v}`)
    await page.locator('.footer').screenshot({ path: shot('footer-android') })
    return `button ${Math.round(box.width)}x${Math.round(box.height)}`
  },
  { ...devices['Pixel 7'], colorScheme: 'dark' },
)

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
