// 워프럭 전체 화면 훑기: 모든 화면 × 휴대폰/PC × 밝게/어둡게.
// 콘솔 오류, 페이지 오류, 실패한 요청, 가로 스크롤, 깨진 글자(undefined/NaN), 안 뜬 그림, 테마 색, axe 접근성을 본다.
// 쓰는 법: node tests/sweep.mjs <base> [--mock-hoyo] [--no-axe]
// 화면 그림과 results.json은 out/sweep/에 남긴다. 바깥 사이트의 그림을 못 받은 것(스팀·유튜브가 막힌 곳에서 돌릴 때)은
// 이 사이트의 문제가 아니라서 실패로 치지 않고 개수만 알린다
import { createRequire } from 'node:module'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
import fs from 'node:fs'
import path from 'node:path'

const BASE = process.argv[2] ?? 'http://localhost:8000'
const OUT = new URL('../out/sweep/', import.meta.url).pathname
const ORIGIN = new URL(BASE).origin
/** 이 사이트가 아닌 곳의 주소인지 (공지 그림 등) */
const outside = (url) => {
  try {
    return /^https?:/.test(url) && new URL(url).origin !== ORIGIN
  } catch {
    return false
  }
}
const MOCK_HOYO = process.argv.includes('--mock-hoyo')
const AXE = !process.argv.includes('--no-axe')
fs.mkdirSync(OUT, { recursive: true })
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const live = (name) => fs.readFileSync(new URL(`../fixtures/${name}`, import.meta.url), 'utf8')

const HOYO = ['genshin', 'starrail', 'zzz', 'wuwa']
const ROUTES = [
  ...HOYO.flatMap((g) => [`#${g}`, `#${g}/records`, `#${g}/compare`, `#${g}/plan`, `#${g}/codes`, `#${g}/broadcasts`]),
  '#starrail/income',
  '#wuwa/income',
  '#genshin/income',
  '#zzz/income',
  '#silverpalace/income',
  '#bluearchive',
  '#bluearchive/futures',
  '#bluearchive/plan',
  '#bluearchive/codes',
  '#bluearchive/broadcasts',
  '#ggst',
  '#ggst/news',
  '#limbus',
  '#limbus/futures',
  '#eternalreturn',
  '#eternalreturn/codes',
  '#eternalreturn/broadcasts',
  '#silverpalace',
  '#silverpalace/plan',
  '#silverpalace/codes',
  '#silverpalace/broadcasts',
  '#trickcal/codes',
  '#trickcal/plan',
  '#lostark/news',
  '#lostark/broadcasts',
  '#maplestory',
  '#maplestory/starluck',
  '#maplestory/meso',
  '#maplestory/party',
  '#maplestory/news',
  '#maplestory/broadcasts',
  '#starrail/today',
  '#bluearchive/today',
  '#starrail/checklist',
  '#starrail/updates',
  '#starrail/privacy',
  '#starrail/account',
  '#limbus/checklist',
  '#eternalreturn/updates',
  '#ggst/privacy',
  '#silverpalace/today',
]
const VIEWS = [
  { name: 'phone', options: { ...devices['iPhone 13'], deviceScaleFactor: 1 } },
  { name: 'pc', options: { viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1 } },
]
const THEMES = ['light', 'dark']

const results = []
const browser = await chromium.launch()
for (const view of VIEWS) {
  for (const theme of THEMES) {
    const context = await browser.newContext({ ...view.options, colorScheme: theme, locale: 'ko-KR', timezoneId: 'Asia/Seoul' })
    if (MOCK_HOYO) {
      for (const g of ['genshin', 'starrail', 'zzz']) {
        await context.route(`**/api/games/${g}/codes`, (route) =>
          route.fulfill({ status: 200, contentType: 'application/json', body: live(`codes-${g}.json`) }),
        )
      }
    }
    for (const hash of ROUTES) {
      const page = await context.newPage()
      const issues = []
      // 바깥 사이트에서 못 받은 것 (실패로 치지 않는다)
      const external = []
      page.on('console', (msg) => {
        if (msg.type() !== 'error') return
        if (outside(msg.location().url ?? '')) external.push(`console: ${msg.location().url}`)
        else issues.push(`console: ${msg.text().slice(0, 200)}`)
      })
      page.on('pageerror', (err) => issues.push(`pageerror: ${String(err).slice(0, 200)}`))
      page.on('requestfailed', (req) => {
        const failure = req.failure()?.errorText ?? ''
        if (failure.includes('ERR_ABORTED')) return
        if (outside(req.url())) external.push(`requestfailed: ${req.url()} ${failure}`)
        else issues.push(`requestfailed: ${req.url()} ${failure}`)
      })
      page.on('response', (res) => {
        if (res.status() < 400) return
        if (outside(res.url())) external.push(`http ${res.status()}: ${res.url()}`)
        else issues.push(`http ${res.status()}: ${res.url()}`)
      })
      const started = Date.now()
      await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle', timeout: 45000 }).catch((e) => issues.push(`goto: ${e.message.slice(0, 120)}`))
      await page.waitForTimeout(400)
      const ms = Date.now() - started
      const info = await page.evaluate(() => {
        const doc = document.documentElement
        const text = document.body.innerText
        const bad = [...text.matchAll(/\b(undefined|NaN|null)\b|\[object Object\]|Invalid Date/g)].map((m) => m[0])
        const imgs = [...document.images]
          .filter((img) => img.complete && img.naturalWidth === 0 && img.getAttribute('src'))
          .map((img) => img.getAttribute('src'))
        const wide = [...document.querySelectorAll('body *')]
          .filter((el) => {
            const r = el.getBoundingClientRect()
            return r.width > 0 && r.right > Math.min(window.innerWidth, screen.width) + 1 && getComputedStyle(el).position !== 'fixed'
          })
          .slice(0, 3)
          .map((el) => `${el.tagName.toLowerCase()}.${[...el.classList].join('.')} right=${Math.round(el.getBoundingClientRect().right)}`)
        const heading = document.querySelector('h1, h2')?.textContent?.trim() ?? ''
        const active = document.querySelector('[aria-current="page"]')?.textContent?.trim() ?? ''
        return {
          overflowX: Math.max(doc.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
          bad: [...new Set(bad)],
          brokenImages: imgs.slice(0, 5),
          wide,
          heading,
          active,
          dataTheme: doc.dataset.theme ?? '',
          bg: getComputedStyle(document.body).backgroundColor,
          title: document.title,
          errorBoxes: [...document.querySelectorAll('[role="alert"], .error, .notice-error')]
            .map((e) => e.textContent.trim().slice(0, 80))
            .filter(Boolean)
            .slice(0, 3),
          height: doc.scrollHeight,
        }
      })
      let axe = null
      if (AXE && ((view.name === 'pc' && theme === 'light') || (view.name === 'phone' && theme === 'dark'))) {
        await page.evaluate(axeSource)
        axe = await page.evaluate(async () => {
          const r = await window.axe.run(document, { resultTypes: ['violations'] })
          return r.violations.map((v) => ({
            id: v.id,
            impact: v.impact,
            n: v.nodes.length,
            sample: v.nodes[0]?.target?.join(' ') ?? '',
            summary: v.nodes[0]?.failureSummary?.slice(0, 160) ?? '',
          }))
        })
      }
      const shot = path.join(OUT, `${view.name}-${theme}-${hash.slice(1).replace(/\//g, '_') || 'home'}.png`)
      await page.screenshot({ path: shot, fullPage: true })
      // 안 뜬 그림 중 바깥 사이트 것은 따로 센다
      external.push(...info.brokenImages.filter(outside).map((src) => `image: ${src}`))
      info.brokenImages = info.brokenImages.filter((src) => !outside(src))
      const serious = (axe ?? []).filter((v) => v.impact === 'serious' || v.impact === 'critical')
      results.push({ view: view.name, theme, hash, ms, issues, external, ...info, axe, serious: serious.length })
      const flags = [
        issues.length ? `${issues.length} issues` : '',
        info.overflowX > 1 ? `overflowX=${info.overflowX}` : '',
        info.bad.length ? `bad=${info.bad.join(',')}` : '',
        info.brokenImages.length ? `brokenImg=${info.brokenImages.length}` : '',
        serious.length ? `axe=${serious.map((v) => v.id).join(',')}` : '',
      ]
        .filter(Boolean)
        .join(' ')
      const note = external.length ? ` (바깥 ${external.length})` : ''
      console.log(
        `${flags ? 'WARN' : 'ok  '} ${view.name}/${theme} ${hash} (${ms}ms) h="${info.heading.slice(0, 24)}" active="${info.active.slice(0, 12)}" ${flags}${note}`,
      )
      if (flags) for (const issue of issues.slice(0, 3)) console.log(`     ${issue}`)
      await page.close()
    }
    await context.close()
  }
}
await browser.close()
fs.writeFileSync(path.join(OUT, 'results.json'), JSON.stringify(results, null, 1))
const warn = results.filter((r) => r.issues.length || r.overflowX > 1 || r.bad.length || r.brokenImages.length || r.serious)
const blocked = results.reduce((sum, r) => sum + r.external.length, 0)
console.log(
  `\nSUMMARY ${results.length} page loads, ${warn.length} with issues${blocked ? `, ${blocked} outside resources not loaded (not counted)` : ''}`,
)
process.exit(warn.length ? 1 : 0)
