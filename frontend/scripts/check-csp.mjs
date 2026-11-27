// 빌드한 index.html의 인라인 스크립트(밝은·어두운 화면을 그리기 전에 정하는 것)가 nginx.conf의 CSP 해시와 맞는지 본다.
// CSP는 script-src에 적힌 해시의 인라인 스크립트만 실행하게 한다: 스크립트를 고치고 해시를 안 고치면 브라우저가 그 스크립트를 막아서
// 첫 화면이 깜빡인다 (오류는 콘솔에만 나온다). 그래서 빌드할 때 여기서 멈춘다.
//
//   node scripts/check-csp.mjs          (npm run build 끝에 자동으로 돈다)
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'

const html = readFileSync(new URL('../dist/index.html', import.meta.url), 'utf8')
const conf = readFileSync(new URL('../nginx.conf', import.meta.url), 'utf8')

// src가 없는 <script>…</script>의 내용 (브라우저가 해시를 내는 글자 그대로)
const inline = [...html.matchAll(/<script(?![^>]*\ssrc=)[^>]*>([\s\S]*?)<\/script>/g)].map((match) => match[1])
const wanted = inline.map((code) => `'sha256-${createHash('sha256').update(code, 'utf8').digest('base64')}'`)
const policy = (conf.match(/add_header\s+Content-Security-Policy\s+"([^"]+)"/) ?? [])[1]

if (!policy) {
  console.error('nginx.conf에 Content-Security-Policy 머리글이 없어요.')
  process.exit(1)
}
const scriptSrc = (policy.split(';').map((part) => part.trim()).find((part) => part.startsWith('script-src ')) ?? '').split(/\s+/)
const allowed = scriptSrc.filter((value) => value.startsWith("'sha256-"))
const missing = wanted.filter((hash) => !allowed.includes(hash))
const stale = allowed.filter((hash) => !wanted.includes(hash))

if (missing.length || stale.length) {
  console.error('index.html의 인라인 스크립트와 nginx.conf의 CSP 해시가 달라요.')
  if (missing.length) console.error(`  nginx.conf의 script-src에 넣어야 하는 값: ${missing.join(' ')}`)
  if (stale.length) console.error(`  더는 쓰지 않아서 빼야 하는 값: ${stale.join(' ')}`)
  process.exit(1)
}
console.log(`CSP: 인라인 스크립트 ${wanted.length}개의 해시가 nginx.conf와 맞아요.`)
