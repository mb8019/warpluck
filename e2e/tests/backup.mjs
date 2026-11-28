// 브라우저 자료 백업: 내보내기 → 지우기 → 가져오기. 쓰는 법: node tests/backup.mjs <base>
import { createRequire } from 'node:module'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
const { chromium, devices } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const axeSource = fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8')
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'wl-backup-'))
const results = []
const browser = await chromium.launch()
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}

async function run(name, fn, options = {}) {
  const context = await browser.newContext({
    viewport: { width: 1280, height: 900 },
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    acceptDownloads: true,
    ...options,
  })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(`pageerror ${e}`))
  page.on('console', (m) => {
    if (m.type() === 'error' && !/TUNNEL/.test(m.text())) errors.push(`console ${m.text().slice(0, 160)}`)
  })
  try {
    const note = await fn(page, context)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 500)}`)
    await page
      .screenshot({ path: new URL(`../out/fail-backup-${name.replace(/[^a-z0-9]+/gi, '_')}.png`, import.meta.url).pathname, fullPage: true })
      .catch(() => {})
  }
  await context.close()
}

const BA = { NORMAL: { pickups: [{ id: 'a1', student: '호시노', stack: 41 }], current: 57 }, SPECIAL: { pickups: [], current: 12 }, mileage: 30 }
const seed = (page) =>
  page.evaluate((ba) => {
    localStorage.setItem('warpluck.bluearchive.v1', JSON.stringify(ba))
    localStorage.setItem('warpluck.theme', 'dark')
    localStorage.setItem('other.site.key', 'keep me')
  }, BA)

for (const [label, options] of [
  ['pc', {}],
  ['phone', { ...devices['iPhone 13'] }],
]) {
  await run(
    `${label}: export, clear, import brings the data back`,
    async (page) => {
      await page.goto(`${BASE}/#bluearchive/privacy`, { waitUntil: 'networkidle' })
      await seed(page)
      await page.reload({ waitUntil: 'networkidle' })
      // 일퀘 체크도 하나 해 둔다
      await page.goto(`${BASE}/#starrail/checklist`, { waitUntil: 'networkidle' })
      await page
        .locator('.checklist input[type="checkbox"]')
        .nth(8)
        .check()
        .catch(async () => {
          await page.locator('input[type="checkbox"]').nth(8).check()
        })
      const checklistBefore = await page.evaluate(() => localStorage.getItem('warpluck.checklist.v1'))
      expect(checklistBefore && checklistBefore.includes('checks'), 'checklist not saved')
      await page.goto(`${BASE}/#bluearchive/privacy`, { waitUntil: 'networkidle' })
      const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '파일로 내보내기' }).click()])
      const name = download.suggestedFilename()
      expect(/^warpluck-backup-\d{4}-\d{2}-\d{2}\.json$/.test(name), `file name ${name}`)
      const file = path.join(tmp, `${label}-${name}`)
      await download.saveAs(file)
      const saved = JSON.parse(fs.readFileSync(file, 'utf8'))
      expect(saved.app === 'warpluck' && saved.version === 1, 'header')
      expect(JSON.parse(saved.data['warpluck.bluearchive.v1']).NORMAL.current === 57, 'ba data in file')
      expect(!('other.site.key' in saved.data), 'exported a key that is not ours')
      await page.getByText(`${name} 파일로 내보냈어요`).waitFor()
      // 지운다
      await page.getByRole('button', { name: '이 브라우저에서 지우기' }).click()
      await page.getByRole('button', { name: '지우기', exact: true }).click()
      await page.waitForTimeout(200)
      expect((await page.evaluate(() => localStorage.getItem('warpluck.bluearchive.v1'))) === null, 'not cleared')
      // 가져온다
      await page.locator('input[type="file"]').setInputFiles(file)
      const confirm = page.locator('.confirm', { hasText: '내보낸 파일이에요' })
      await confirm.waitFor()
      const text = await confirm.innerText()
      expect(text.includes('블루 아카이브 모집 기록') && text.includes('일퀘 체크') && text.includes('화면 설정'), `summary: ${text}`)
      await page.evaluate(axeSource)
      const axe = await page.evaluate(async () => (await window.axe.run(document)).violations.map((v) => `${v.id}:${v.nodes.length}`))
      expect(axe.length === 0, `axe ${axe}`)
      const overflow = await page.evaluate(
        () => Math.max(document.documentElement.scrollWidth, window.innerWidth) - Math.min(window.innerWidth, screen.width),
      )
      expect(overflow <= 0, `overflow ${overflow}`)
      await page.screenshot({ path: new URL(`../out/backup-confirm-${label}.png`, import.meta.url).pathname, fullPage: true })
      await confirm.getByRole('button', { name: '가져오기', exact: true }).click()
      await page.getByText('가져왔어요').waitFor()
      const after = await page.evaluate(() => ({
        ba: localStorage.getItem('warpluck.bluearchive.v1'),
        theme: localStorage.getItem('warpluck.theme'),
        other: localStorage.getItem('other.site.key'),
        checklist: localStorage.getItem('warpluck.checklist.v1'),
      }))
      expect(JSON.parse(after.ba).NORMAL.pickups[0].student === '호시노', 'ba not restored')
      expect(
        after.theme === 'dark' && after.other === 'keep me' && after.checklist === checklistBefore,
        `restored ${JSON.stringify(after).slice(0, 200)}`,
      )
      await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle' }), page.getByRole('button', { name: '새로 고침' }).click()])
      await page.goto(`${BASE}/#bluearchive`, { waitUntil: 'networkidle' })
      // 화면 조각을 받는 동안에는 안내 한 줄이 먼저 나올 수 있어서, 기록이 보일 때까지 잠깐 기다린다
      const shown = await page
        .waitForFunction(() => /호시노|57/.test(document.body.innerText), null, { timeout: 5000 })
        .then(() => true)
        .catch(() => false)
      expect(shown, 'ba page does not show the restored record')
      return name
    },
    options,
  )
}

await run('import refuses files that are not ours', async (page) => {
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  await page.evaluate(() => localStorage.setItem('warpluck.bluearchive.v1', '{"mileage":7}'))
  const cases = [
    ['not-json.json', 'this is not json', '파일을 읽지 못했어요'],
    ['other-app.json', JSON.stringify({ app: 'someone-else', version: 1, data: { 'warpluck.theme': 'dark' } }), '워프럭에서 내보낸 파일이 아니에요'],
    ['newer.json', JSON.stringify({ app: 'warpluck', version: 2, data: { 'warpluck.theme': 'dark' } }), '새 버전'],
    ['no-data.json', JSON.stringify({ app: 'warpluck', version: 1, data: { 'evil.key': 'x', 'warpluck.theme': 5 } }), '가져올 자료가 없어요'],
    ['huge.json', JSON.stringify({ app: 'warpluck', version: 1, data: { 'warpluck.theme': 'x'.repeat(1100 * 1024) } }), '파일이 너무 커요'],
  ]
  for (const [name, content, message] of cases) {
    const file = path.join(tmp, name)
    fs.writeFileSync(file, content)
    await page.locator('input[type="file"]').setInputFiles(file)
    await page.getByRole('alert').filter({ hasText: message }).waitFor({ timeout: 4000 })
  }
  expect((await page.evaluate(() => localStorage.getItem('warpluck.bluearchive.v1'))) === '{"mileage":7}', 'data changed by a refused file')
  return `${cases.length} bad files refused`
})

await run('import keeps only our keys and cancel changes nothing', async (page) => {
  await page.goto(`${BASE}/#starrail/privacy`, { waitUntil: 'networkidle' })
  await page.evaluate(() => {
    localStorage.setItem('warpluck.theme', 'light')
    localStorage.setItem('other.site.key', 'mine')
  })
  const file = path.join(tmp, 'mixed.json')
  fs.writeFileSync(
    file,
    JSON.stringify({
      app: 'warpluck',
      version: 1,
      exportedAt: '2026-11-20T03:00:00Z',
      data: { 'warpluck.theme': 'dark', 'other.site.key': 'hacked', __proto__: 'x', 'warpluck.<script>': 'x', 'warpluck.checklist.v1': '{"broken' },
    }),
  )
  await page.locator('input[type="file"]').setInputFiles(file)
  const confirm = page.locator('.confirm', { hasText: '내보낸 파일이에요' })
  await confirm.waitFor()
  expect((await confirm.innerText()).includes('11월 20일'), await confirm.innerText())
  await confirm.getByRole('button', { name: '취소' }).click()
  expect((await page.evaluate(() => localStorage.getItem('warpluck.theme'))) === 'light', 'cancel changed data')
  await page.locator('input[type="file"]').setInputFiles(file)
  await confirm.getByRole('button', { name: '가져오기', exact: true }).click()
  await page.getByText('가져왔어요').waitFor()
  const after = await page.evaluate(() => ({
    theme: localStorage.getItem('warpluck.theme'),
    other: localStorage.getItem('other.site.key'),
    keys: Object.keys(localStorage).sort(),
  }))
  expect(after.theme === 'dark' && after.other === 'mine', JSON.stringify(after))
  expect(!after.keys.some((k) => k.includes('script') || k === '__proto__'), `bad keys: ${after.keys}`)
  // 망가진 일퀘 값이 들어와도 화면은 열린다
  await page.goto(`${BASE}/#starrail/checklist`, { waitUntil: 'networkidle' })
  expect((await page.locator('h1').innerText()).includes('일퀘 체크'), 'checklist page broke')
  return after.keys.join(', ')
})

await browser.close()
fs.rmSync(tmp, { recursive: true, force: true })
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
