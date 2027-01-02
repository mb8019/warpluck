// 테스트를 차례로 돌리고 결과를 모아 보여 준다.
//
//   node run.mjs [주소] [--only 이름,이름] [--skip 이름,이름] [--mock-hoyo] [--list]
//
// 주소를 비우면 http://localhost:8000 (저장소의 docker compose로 띄운 스택).
// --mock-hoyo: 호요버스 리딤코드 목록을 받아 둔 예시(fixtures)로 바꾼다 (바깥 사이트에 닿지 않는 곳에서 돌릴 때).
// 테스트마다 out/<이름>.log에 전체 출력을, 실패하면 out/에 화면 그림을 남긴다.
import { spawn } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const args = process.argv.slice(2)
const value = (name) => (args.includes(name) ? (args[args.indexOf(name) + 1] ?? '') : '')
const base = (
  args.find((arg, index) => /^https?:\/\//.test(arg) && args[index - 1] !== '--only' && args[index - 1] !== '--skip') ?? 'http://localhost:8000'
).replace(/\/+$/, '')
const only = value('--only').split(',').filter(Boolean)
const skip = value('--skip').split(',').filter(Boolean)
const mockHoyo = args.includes('--mock-hoyo')

/** 이름, 실행할 것, 무엇을 보는지. 위에서부터 차례로 돈다 */
const TESTS = [
  ['http', ['bash', 'tests/http.sh'], '웹 서버 응답: 보안 헤더, 압축, 캐시, 내려받기, 숨겨야 할 경로'],
  ['api', ['python3', 'tests/api.py'], 'API 응답 모양과 잘못된 입력 거절'],
  ['sweep', ['node', 'tests/sweep.mjs'], '모든 화면 × 휴대폰·PC × 밝게·어둡게: 오류, 넘침, 깨진 글자, 접근성'],
  ['width', ['node', 'tests/width.mjs'], '좁은 화면(320·360·390)에서 가로로 넘치는지'],
  ['navfit', ['node', 'tests/navfit.mjs'], '휴대폰 머리글의 메뉴가 화면 안에 들어가는지'],
  ['interact', ['node', 'tests/interact.mjs'], '눌러 보기: 샘플 분석, 복사, 게임 바꾸기, 일퀘 체크, 길티기어 검색'],
  ['fileimport', ['node', 'tests/fileimport.mjs'], '기록 파일 올리기'],
  ['badges', ['node', 'tests/badges.mjs'], '새 소식 꼬리표와 게임 고르기'],
  ['backup', ['node', 'tests/backup.mjs'], '브라우저 자료 내보내기·가져오기'],
  ['plan', ['node', 'tests/plan.mjs'], '뽑기 계획'],
  ['pyroxene', ['node', 'tests/pyroxene.mjs'], '블루 아카이브 청휘석 계획'],
  ['income', ['node', 'tests/income.mjs'], '스타레일 버전 재화'],
  ['starforce', ['node', 'tests/starforce.mjs'], '메이플스토리 스타포스 계산'],
  ['starluck', ['node', 'tests/starluck.mjs'], '메이플스토리 스타포스 운 분석'],
  ['meso', ['node', 'tests/meso.mjs'], '메이플스토리 메소 계획'],
  ['party', ['node', 'tests/party.mjs'], '보스 파티: 초대, 갈 보스 체크, 관리'],
  ['maplenews', ['node', 'tests/maplenews.mjs'], '메이플스토리 소식'],
  ['silverpalace', ['node', 'tests/silverpalace.mjs'], '실버 팰리스 운 분석·뽑기 계획·일퀘 체크·리딤코드·특별방송'],
  ['lostark', ['node', 'tests/lostark.mjs'], '로스트아크 소식'],
  ['trickcal', ['node', 'tests/trickcal.mjs'], '트릭컬 리바이브 쿠폰'],
  ['compare', ['node', 'tests/compare.mjs'], '운 비교: 저장한 UID 목록(메모), 순위·표, 저장할 때 메모'],
  ['today', ['node', 'tests/today.mjs'], '오늘 한눈에'],
  ['share', ['node', 'tests/share.mjs'], '결과 공유 카드'],
  ['stats', ['node', 'tests/stats.mjs'], '기록 통계: 달별 차트, 표, 내보내기, 결산 카드'],
  ['used', ['node', 'tests/used.mjs'], '리딤코드 사용완료 체크'],
  ['account', ['node', 'tests/account.mjs'], '디스코드 로그인과 내 계정: 사용완료 체크 맞추기, 내 UID'],
  ['install', ['node', 'tests/install.mjs'], '홈 화면에 추가 (매니페스트, 아이콘, 설치 버튼)'],
  ['meta', ['node', 'tests/meta.mjs'], '탭 제목과 링크 미리보기'],
  ['csp', ['node', 'tests/csp.mjs'], '보안 헤더(CSP) 아래에서 막히는 것이 없는지'],
  ['crash', ['node', 'tests/crash.mjs'], '화면을 그리다 오류가 나도 빈 화면이 되지 않는지'],
  ['apifail', ['node', 'tests/apifail.mjs'], '서버가 죽거나 이상한 응답을 줄 때'],
  ['fuzz', ['node', 'tests/fuzz.mjs'], '이상한 주소와 저장값'],
  ['perf', ['node', 'tests/perf.mjs'], '첫 화면 무게 (정보만: 실패로 치지 않는다)'],
]
/** --mock-hoyo를 알아듣는 테스트 */
const TAKES_MOCK = new Set(['sweep', 'interact'])
/** 결과가 정보뿐인 테스트 (실패해도 전체를 실패로 치지 않는다) */
const INFO_ONLY = new Set(['perf'])

if (args.includes('--list')) {
  for (const [name, , about] of TESTS) console.log(`${name.padEnd(11)} ${about}`)
  process.exit(0)
}
const unknown = [...only, ...skip].filter((name) => !TESTS.some(([known]) => known === name))
if (unknown.length) {
  console.error(`모르는 테스트: ${unknown.join(', ')} (node run.mjs --list)`)
  process.exit(2)
}

const out = path.join(here, 'out')
fs.mkdirSync(out, { recursive: true })
const chosen = TESTS.filter(([name]) => (only.length ? only.includes(name) : true) && !skip.includes(name))
console.log(`${base} 에서 ${chosen.length}개 테스트를 돌려요${mockHoyo ? ' (호요버스 리딤코드는 예시 자료)' : ''}\n`)

const run = (name, command) =>
  new Promise((resolve) => {
    const extra = mockHoyo && TAKES_MOCK.has(name) ? ['--mock-hoyo'] : []
    const child = spawn(command[0], [...command.slice(1), base, ...extra], { cwd: here, env: { ...process.env, E2E_OUT: out } })
    const log = fs.createWriteStream(path.join(out, `${name}.log`))
    let tail = ''
    const keep = (chunk) => {
      log.write(chunk)
      tail = (tail + chunk).slice(-4000)
    }
    child.stdout.on('data', keep)
    child.stderr.on('data', keep)
    child.on('error', (error) => keep(`\n실행하지 못했어요: ${error.message}\n`))
    child.on('close', (code) => {
      log.end()
      resolve({ code: code ?? 1, tail })
    })
  })

let failed = 0
for (const [name, command] of chosen) {
  const started = Date.now()
  const { code, tail } = await run(name, command)
  const lines = tail.trim().split('\n')
  const seconds = Math.round((Date.now() - started) / 1000)
  const ok = code === 0 || INFO_ONLY.has(name)
  if (!ok) failed++
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name.padEnd(11)} ${String(seconds).padStart(4)}초  ${lines.at(-1) ?? ''}`)
  if (!ok) {
    // 무엇이 틀렸는지 바로 보이게, 실패한 줄을 몇 개 보여 준다
    const bad = lines.filter((line) => /^(FAIL|BAD|OVER|WARN)\b/.test(line)).slice(0, 8)
    for (const line of bad) console.log(`     ${line.slice(0, 300)}`)
    console.log(`     전체 출력: out/${name}.log`)
  }
}
console.log(`\n${chosen.length - failed}/${chosen.length} 통과${failed ? `, ${failed}개 실패` : ''}`)
process.exit(failed ? 1 : 0)
