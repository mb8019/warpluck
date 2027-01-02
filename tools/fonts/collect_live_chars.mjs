// 사이트 화면에 실제로 나온 글자(서버에서 온 공지 제목·보상 이름 등)를 모아 tools/fonts/extra-chars.txt에 더한다.
// 핵심 글꼴 조각(make_core_subset.py)에 이 글자들도 담아서, 서버 글이 많은 화면에서도 글꼴을 한 파일만 받게 한다.
// 가끔(새 게임·새 화면을 더했을 때) 돌리면 된다. 빠진 글자가 있어도 깨지지는 않고 그 글자가 든 묶음을 더 받을 뿐이다.
//
//   cd e2e && node ../tools/fonts/collect_live_chars.mjs https://warpluck.whitekw.com
import { createRequire } from 'node:module'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const require = createRequire(path.join(process.cwd(), 'package.json'))
const { chromium } = require('playwright')
const BASE = (process.argv[2] ?? 'https://warpluck.whitekw.com').replace(/\/+$/, '')
const FILE = path.join(path.dirname(fileURLToPath(import.meta.url)), 'extra-chars.txt')
const GAMES = ['genshin', 'starrail', 'zzz', 'wuwa']
const PAGES = [
  '',
  ...GAMES.flatMap((game) => [`#${game}/codes`, `#${game}/broadcasts`, `#${game}/plan`, `#${game}/compare`]),
  ...['', '/futures', '/plan', '/codes', '/broadcasts'].map((page) => `#bluearchive${page}`),
  '#ggst',
  '#ggst/news',
  '#limbus',
  '#limbus/futures',
  '#eternalreturn',
  '#eternalreturn/broadcasts',
  '#silverpalace',
  '#silverpalace/plan',
  '#silverpalace/codes',
  '#silverpalace/broadcasts',
  '#trickcal/codes',
  '#trickcal/plan',
  '#lostark/news',
  '#lostark/broadcasts',
  '#starrail/today',
  '#starrail/checklist',
  '#starrail/updates',
  '#starrail/privacy',
]

const browser = await chromium.launch()
const page = await browser.newPage({ locale: 'ko-KR', viewport: { width: 1280, height: 900 } })
const seen = new Set()
const grab = async () => {
  for (const ch of await page.evaluate(() => document.body.innerText)) if (ch.codePointAt(0) > 0x7f && ch.trim()) seen.add(ch)
}
for (const hash of PAGES) {
  await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
  await page.waitForTimeout(300)
  await grab()
}
// 샘플 결과가 뜬 운 분석·가챠 기록 (아이템 이름과 등급 글자)
for (const game of GAMES) {
  for (const sub of ['', '/records']) {
    await page.goto(`${BASE}/#${game}${sub}`, { waitUntil: 'networkidle' })
    await page.getByRole('tab', { name: '샘플 체험' }).click()
    await page.getByRole('button', { name: /샘플/ }).last().click()
    await page.locator('.results').waitFor({ timeout: 30000 })
    await page.waitForTimeout(1500)
    await grab()
  }
}
await browser.close()

// 이미 모아 둔 글자는 그대로 두고 더하기만 한다 (지난 공지에 나왔던 글자는 다음에도 나오기 쉽다)
const before = new Set(fs.existsSync(FILE) ? [...fs.readFileSync(FILE, 'utf8').split('\n').filter((line) => !line.startsWith('#')).join('')].filter((ch) => ch.trim()) : [])
const all = [...new Set([...before, ...seen])].sort()
const header = [
  '# 사이트 화면에 실제로 나온 글자 (서버에서 온 글 포함). tools/fonts/collect_live_chars.mjs가 모은다.',
  '# make_core_subset.py가 이 글자들도 핵심 글꼴 조각에 담는다. 손으로 글자를 더해도 된다.',
]
fs.writeFileSync(FILE, `${header.join('\n')}\n${all.join('')}\n`)
console.log(`${seen.size} characters seen, ${all.length - before.size} new, ${all.length} in ${path.basename(FILE)}`)
