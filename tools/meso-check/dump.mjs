// 앱의 메소 계획 계산(income)에 무작위 계획을 넣고 결과를 JSON으로 낸다. 견주는 쪽(oracle.py)은 규칙을 따로 다시 적어서 계산한다
import { CLEARS, clearKey } from './mapleBosses.ts'
import { income } from './mesoPlan.ts'
let seed = Number(process.argv[2] ?? 1)
const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff }
const pick = (list) => list[Math.floor(rnd() * list.length)]
const out = []
for (let i = 0; i < Number(process.argv[3] ?? 300); i += 1) {
  // 캐릭터가 많은 계획(90개를 넘기는 경우)과 적은 계획을 섞는다
  const count = pick([0, 1, 2, 5, 12, 25, 40])
  const dense = rnd()
  const prices = {}
  for (const clear of CLEARS) for (const tier of clear.tiers) if (tier.price === null && rnd() < 0.5) prices[`${clearKey(clear)}/${tier.name}`] = Math.floor(rnd() * 5e9)
  const characters = []
  for (let c = 0; c < count; c += 1) {
    const picks = {}
    for (const clear of CLEARS) if (rnd() < dense) picks[clearKey(clear)] = { tier: pick(clear.tiers).name, party: 1 + Math.floor(rnd() * 6), days: 1 + Math.floor(rnd() * 7) }
    characters.push({ id: `c${c}`, name: '', picks })
  }
  const plan = { characters, prices, have: Math.floor(rnd() * 1e11), goal: Math.floor(rnd() * 3e11) }
  // 셋 중 하나는 목표가 딱 떨어지는 경우로: 한 해에 버는 양(주간 × 52 + 월간 × 12)의 몇 배 → 정확히 52의 배수 주
  if (i % 3 === 0) {
    const first = income(plan)
    plan.goal = plan.have + (1 + (i % 4)) * (first.weekly * 52 + first.monthly * 12)
  }
  const r = income(plan)
  out.push({ plan, clears: CLEARS, result: { weekly: r.weekly, monthly: r.monthly, crystals: r.crystals, unsold: r.unsold, weeks: r.weeks, characters: r.characters } })
}
console.log(JSON.stringify(out))
