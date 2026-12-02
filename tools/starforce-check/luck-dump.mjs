// 운 분석(frontend/src/starforceLuck.ts)의 결과를 JSON으로 낸다 (무작위 강화 기록 여러 묶음). 견주는 쪽(luck-oracle.py)은 규칙을 따로 다시 적어서 계산한다
import { analyze } from './starforceLuck.ts'
let seed = Number(process.argv[2] ?? 1)
const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff }
const pick = (list) => list[Math.floor(rnd() * list.length)]
const sets = Number(process.argv[3] ?? 60)
const out = []
for (let i = 0; i < sets; i += 1) {
  // 대부분은 작은 묶음(정확히 세는 쪽), 마지막 하나는 큰 묶음(어림하는 쪽)
  const big = i === sets - 1
  const size = big ? 5000 : pick([0, 1, 2, 5, 20, 60, 200, 400])
  const attempts = []
  for (let n = 0; n < size; n += 1) {
    const before = pick([0, 3, 5, 10, 12, 14, 15, 16, 17, 17, 18, 19, 20, 21, 22, 23, 25, 29, 30])
    const result = pick(['success', 'success', 'keep', 'keep', 'keep', 'destroy', 'drop'])
    // 2025-03-01 ~ 2026-12-01 사이의 때 (개편 전, 스타캐치가 있던 때, 사라진 날, 지금)
    const at = rnd() < 0.05 ? '2026-03-19T0' + Math.floor(rnd() * 10) + ':00:00Z' : new Date(Date.UTC(2025, 2, 1) + Math.floor(rnd() * 640 * 86400000)).toISOString()
    if (big) {
      // 큰 묶음은 모두 견줄 수 있는 시도로 (3,000번을 넘겨야 어림하는 쪽을 탄다)
      const star = pick([12, 15, 16, 17, 17, 18, 20, 22])
      const how = pick(['success', 'keep', 'keep', 'keep', 'keep', star >= 15 ? 'destroy' : 'keep'])
      attempts.push({ at: '2026-11-01T00:00:00Z', before: star, after: how === 'success' ? star + 1 : star, result: how, starCatch: 'no', guard: 'no', sure: 'no', cut: 0, skip: null, item: 'a' })
      continue
    }
    attempts.push({ at, before, after: result === 'success' ? before + 1 : before, result,
      starCatch: pick(['no', 'no', 'no', 'yes', 'unknown']), guard: pick(['no', 'no', 'no', 'no', 'yes', 'unknown']), sure: pick(['no', 'no', 'no', 'no', 'no', 'yes', 'unknown']),
      cut: pick([0, 0, 0, 0, 30, 30, 100, null]), skip: pick([null, null, null, null, null, null, null, 'superior', 'scroll', 'shield', 'unknown']), item: pick(['a', 'b', 'c', '']) })
  }
  const r = analyze(attempts)
  out.push({ attempts, luck: r })
}
console.log(JSON.stringify(out))
