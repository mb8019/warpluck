// 넥슨 공지(2026-09-17, 0~19성 표)에 찍힌 확률과 앱의 odds()를 견준다. 20성부터는 같은 규칙으로 계산한 값을 찍어 본다
import { odds, baseCost, maxStar } from './starforce.ts'
const success = [99.75,94.5,89.25,89.25,84,78.75,73.5,68.25,63,57.75,52.5,47.25,42,36.75,31.5,31.5,31.5,15.75,15.75,15.75]
const destroy = {15:2.055,16:2.055,17:6.74,18:6.74,19:8.425}
let bad=0
for (let s=0;s<20;s++){ const o=odds(s); if (Math.abs(o.success*100-success[s])>1e-9) {bad++;console.log('success',s,o.success*100)}
  const d=destroy[s]??0; if (Math.abs(o.destroy*100-d)>1e-9){bad++;console.log('destroy',s,o.destroy*100,d)} }
for (let s=20;s<30;s++){const o=odds(s); console.log(s, (o.success*100).toFixed(4),(o.destroy*100).toFixed(4),((1-o.success-o.destroy)*100).toFixed(4))}
console.log('bad',bad)
for (const L of [140,150,160,200,250]) console.log(L, [0,9,10,14,15,16,17,18,19,20,21,22,24].map(s=>s+':'+baseCost(L,s).toLocaleString()).join(' '))
console.log([94,95,107,108,117,118,127,128,137,138].map(l=>l+':'+maxStar(l)).join(' '))
process.exit(bad ? 1 : 0)
