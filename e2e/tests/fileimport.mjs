// 기록 파일 올리기: 스타레일 기록 파일(SRGF)을 올리면 분석 결과가 나오고, 다른 게임 화면에 올리면 어느 게임 파일인지 알려 주는지.
// 쓰는 법: node tests/fileimport.mjs <base>
import { createRequire } from 'node:module'
const { chromium } = createRequire(import.meta.url)('playwright')
const BASE = process.argv[2] ?? 'http://localhost:8000'
const FIXTURE = new URL('../fixtures/srgf-test.json', import.meta.url).pathname
const results = []
const expect = (cond, msg) => {
  if (!cond) throw new Error(msg)
}
const browser = await chromium.launch()

async function run(name, fn) {
  const page = await browser.newPage({ locale: 'ko-KR' })
  const errors = []
  page.on('pageerror', (e) => errors.push(String(e)))
  try {
    const note = await fn(page)
    if (errors.length) throw new Error(errors.join(' | '))
    results.push([true, name])
    console.log(`PASS ${name}${note ? ' — ' + note : ''}`)
  } catch (e) {
    results.push([false, name])
    console.log(`FAIL ${name} — ${String(e.message ?? e).slice(0, 500)}`)
    await page.screenshot({ path: new URL(`../out/fail-fileimport-${results.length}.png`, import.meta.url).pathname, fullPage: true }).catch(() => {})
  }
  await page.close()
}
const upload = async (page, hash) => {
  await page.goto(`${BASE}/${hash}`, { waitUntil: 'networkidle' })
  await page.getByRole('tab', { name: /파일/ }).click()
  await page.locator('input[type="file"]').setInputFiles(FIXTURE)
  await page
    .getByRole('button', { name: /분석하기|가져오기/ })
    .first()
    .click()
}

await run('a star rail record file is analysed and the UID is masked', async (page) => {
  await upload(page, '#starrail')
  await page
    .getByText(/상위 \d+(\.\d+)?%/)
    .first()
    .waitFor({ timeout: 15000 })
  const text = await page.locator('body').innerText()
  expect(text.includes('반디'), 'the five-star in the file is not shown')
  expect(text.includes('80****001') && !text.includes('800000001'), 'the UID is not masked')
  return text.match(/상위 [\d.]+%/)[0]
})

await run('the same file on another game says which game it belongs to', async (page) => {
  await upload(page, '#genshin')
  const alert = page.locator('[role="alert"]').first()
  await alert.waitFor({ timeout: 10000 })
  const text = await alert.innerText()
  expect(text.includes('붕괴: 스타레일 기록 파일이에요'), text)
  return text.slice(0, 40)
})

await browser.close()
const failed = results.filter((r) => !r[0])
console.log(`\nSUMMARY ${results.length - failed.length}/${results.length} passed`)
process.exit(failed.length ? 1 : 0)
