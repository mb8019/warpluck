// 이상한 주소로 열기: 모르는 #값, 깨진 인코딩, 아주 긴 값, 스크립트 글자가 들어가도 화면이 뜨고 글자 그대로만 다뤄지는지.
// 저장소(localStorage)에 이상한 값이 들어 있어도 열리는지도 본다. 쓰는 법: node tests/fuzz.mjs <base>
import { createRequire } from 'node:module'
const { chromium } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const PATHS = [
  '/#',
  '/#/',
  '/#//',
  '/#nope',
  '/#genshin/',
  '/#genshin/nope',
  '/#genshin/codes/extra',
  '/#GENSHIN',
  '/#genshin%2Fcodes',
  '/#%',
  '/#%E0%A4%A',
  '/#genshin/%00',
  '/#<script>alert(1)</script>',
  '/#"><img src=x onerror=alert(1)>',
  '/#javascript:alert(1)',
  `/#${'a'.repeat(5000)}`,
  '/#genshin/' + 'codes'.repeat(500),
  '/?open=today&open=codes',
  '/?open=',
  '/?open[]=today',
  '/?x=<script>alert(1)</script>#starrail',
  '/index.html',
  '/index.html#zzz/plan',
  '//',
  '/a/b/c#wuwa',
  '/#starrail/income/',
  '/#wuwa/income/x',
  '/#genshin/income',
  '/#zzz/income',
  '/#silverpalace/income',
  '/#limbus/income',
  '/#bluearchive/records',
  '/#ggst/codes',
  '/#limbus/plan',
  '/#eternalreturn/records',
  '/#silverpalace/records',
  '/#silverpalace/luck',
  '/#silverpalace/plan/',
  '/#silverpalace/compare',
  '/#silverpalace/futures',
  '/#silverpalace/codes/',
  '/#trickcal',
  '/#trickcal/luck',
  '/#trickcal/plan',
  '/#trickcal/broadcasts',
  '/#lostark',
  '/#lostark/luck',
  '/#lostark/codes',
  '/#lostark/party/x',
  '/#maplestory/records',
  '/#maplestory/plan',
  '/#maplestory/starforce/',
  '/#maplestory/meso/',
  '/#maplestory/party/nope',
  '/#maplestory/party/abcdefghijkmnpqrstuv/x',
  '/#maplestory/starluck/',
  '/#maplestory/starluck/x',
  '/#ggst/broadcasts',
  '/#starrail/today/',
  '/#__proto__',
  '/#constructor/prototype',
]
const STORAGE = [
  { 'warpluck.game': '<script>alert(1)</script>' },
  { 'warpluck.game': '__proto__' },
  { 'warpluck.theme': 'neon' },
  { 'warpluck.recordGame': 'bluearchive' },
  { 'warpluck.checklist.v1': '{"visible":"all","games":[1,2]}' },
  { 'warpluck.checklist.v1': 'x'.repeat(200000) },
  { 'warpluck.trickcal.plan.v1': '{"faith":-5,"copies":99,"pulls":"x","luckPulls":1e99,"luckHits":[3]}' },
  { 'warpluck.today.v1': '{"hidden":{"a":1}}' },
  { 'warpluck.codes.used.v1': '{"starrail":{"x":1}}' },
  { 'warpluck.seen.v1': '[]' },
  { 'warpluck.bluearchive.v1': '{"records":"none"}' },
  { 'warpluck.bluearchive.v1': 'null' },
  { 'warpluck.hoyoAll': '{"x":1}' },
  { 'warpluck.maplestory.starforce.v1': '{"level":"x","from":[],"to":{}}', 'warpluck.maplestory.meso.v1': '{"characters":{"length":3},"prices":"x"}' },
  { 'warpluck.maplestory.meso.v1': 'x'.repeat(200000) },
  { 'warpluck.seen.v1': '{"codes":{"genshin":"x"},"broadcasts":7}' },
  { 'warpluck.silverpalace.v1': '{"LIMITED_CHARACTER":{"pickups":"all","current":"x"},"LIMITED_WEAPON":[1,2],"STANDARD_CHARACTER":null,"STANDARD_WEAPON":{"pickups":[null,7,{"count":1e99},{"count":-3,"name":{}}],"current":-5}}' },
  { 'warpluck.silverpalace.v1': '[]' },
  { 'warpluck.income.v1': '{"level":"x","always":[1],"picked":{"4.7":"all","x":{}},"fromNow":1}' },
  { 'warpluck.income.v1': 'x'.repeat(200000) },
  { 'warpluck.silverpalace.v1': 'x'.repeat(200000) },
]
const browser = await chromium.launch()
let bad = 0
let loads = 0
const check = async (context, label, path) => {
  const page = await context.newPage()
  const errors = []
  let dialog = false
  page.on('pageerror', (e) => errors.push(String(e).slice(0, 200)))
  page.on('dialog', (d) => {
    dialog = true
    d.dismiss().catch(() => {})
  })
  const res = await page.goto(`${BASE}${path}`, { waitUntil: 'networkidle', timeout: 30000 }).catch((e) => {
    errors.push(`goto ${e.message.slice(0, 80)}`)
    return null
  })
  await page.waitForTimeout(200)
  const info = await page
    .evaluate(() => ({
      h1: document.querySelector('h1')?.textContent ?? null,
      scripts: document.querySelectorAll('script:not([src])').length,
      imgs: document.querySelectorAll('img[onerror]').length,
    }))
    .catch(() => ({ h1: null, scripts: -1, imgs: -1 }))
  loads++
  const problems = [...errors]
  if (dialog) problems.push('a dialog opened (script ran)')
  if (res && res.status() >= 500) problems.push(`http ${res.status()}`)
  if (!info.h1) problems.push('no heading')
  if (info.imgs > 0) problems.push('injected element')
  if (problems.length) {
    bad++
    console.log(`BAD ${label} ${path.slice(0, 70)}: ${problems.join(' | ')}`)
  }
  await page.close()
}
const context = await browser.newContext({ locale: 'ko-KR', timezoneId: 'Asia/Seoul' })
for (const path of PATHS) await check(context, 'address', path)
await context.close()
for (const values of STORAGE) {
  const ctx = await browser.newContext({ locale: 'ko-KR', timezoneId: 'Asia/Seoul' })
  await ctx.addInitScript((v) => {
    try {
      for (const [k, x] of Object.entries(v)) localStorage.setItem(k, x)
    } catch {}
  }, values)
  for (const path of ['/', '/#starrail/checklist', '/#starrail/today', '/#starrail/codes', '/#bluearchive', '/#starrail/privacy', '/#starrail/account', '/#maplestory', '/#maplestory/meso', '/#maplestory/party', '/#starrail/income', '/#wuwa/income', '/#genshin/income', '/#zzz/income', '/#silverpalace', '/#silverpalace/plan'])
    await check(ctx, `storage ${Object.keys(values)[0]}`, path)
  await ctx.close()
}
await browser.close()
console.log(`\nSUMMARY ${bad} bad of ${loads} loads`)
process.exit(bad ? 1 : 0)
