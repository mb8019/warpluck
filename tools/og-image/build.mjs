// 링크 미리보기 그림 만들기: og.html을 브라우저로 그려서 frontend/public/og-image.png(1200×630)로 저장한다.
// 글꼴은 사이트가 쓰는 WarpLuck Sans(frontend/src/assets/fonts)를 그대로 쓴다.
//
//   cd e2e && npm ci && node ../tools/og-image/build.mjs      (playwright가 설치된 폴더에서 실행)
import { createRequire } from 'node:module'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

// playwright는 실행한 폴더의 node_modules에서 찾는다 (이 폴더에는 따로 설치하지 않는다)
const { chromium } = createRequire(path.join(process.cwd(), 'noop.js'))('playwright')
const here = path.dirname(fileURLToPath(import.meta.url))
const out = path.resolve(here, '../../frontend/public/og-image.png')

const browser = await chromium.launch()
const page = await browser.newPage({ viewport: { width: 1200, height: 630 }, deviceScaleFactor: 1 })
await page.goto(pathToFileURL(path.join(here, 'og.html')).href)
// 한글 글꼴 조각을 다 받은 뒤에 찍는다
await page.evaluate(() => document.fonts.ready)
const missing = await page.evaluate(() => !document.fonts.check("800 132px 'WarpLuck Sans'", '워프럭'))
if (missing) throw new Error('글꼴(WarpLuck Sans)을 읽지 못했어요')
await page.screenshot({ path: out, type: 'png' })
await browser.close()
console.log('saved', out)
