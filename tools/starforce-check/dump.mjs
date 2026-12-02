// 앱 계산의 결과를 JSON으로 낸다 (무작위 계획 여러 개). 견주는 쪽(oracle.py)은 규칙을 따로 다시 적어서 계산한다
import { calculate, MVP_GRADES } from './starforce.ts'
let seed = Number(process.argv[2] ?? 1)
const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff }
const pick = (list) => list[Math.floor(rnd() * list.length)]
const N = Number(process.argv[3] ?? 300)
const out = []
for (let i = 0; i < N; i += 1) {
  const level = pick([20, 60, 94, 95, 100, 107, 110, 120, 130, 135, 140, 150, 160, 200, 250, 143, 207, 299])
  const top = level < 95 ? 5 : level < 108 ? 8 : level < 118 ? 10 : level < 128 ? 15 : level < 138 ? 20 : 30
  const cap = Math.min(top, pick([top, 25, 22, 20, 17]))
  const from = Math.floor(rnd() * cap)
  const to = from + 1 + Math.floor(rnd() * (cap - from))
  const plan = { level, from, to, guard: rnd() < 0.5, mvp: pick(MVP_GRADES).key, pcRoom: rnd() < 0.5, sale: rnd() < 0.4, sure: rnd() < 0.4, twice: rnd() < 0.3, gentle: rnd() < 0.4,
    restore: pick(['plain', 'full']), spare: pick([0, 0, 1_000_000_000, 123_456_789]), fee: pick([0, 500_000_000]) }
  const r = calculate(plan)
  out.push({ plan, cost: r.cost, recovery: r.recovery, attempts: r.attempts, destroys: r.destroys, safe: r.safe, counts: r.destroyCounts, visits: r.visits, spread: r.spread })
}
console.log(JSON.stringify(out))
