# 앱(frontend/src/mesoPlan.ts)과 따로 짠 계산: 규칙을 다시 적어서 dump.mjs가 낸 앱의 값과 견준다.
#  - 캐릭터마다 주간 보스는 값이 큰 12마리까지  - 계정에서 (주간 + 일일) 결정은 값이 큰 90개까지  - 월간 보스는 따로
#  - 값을 몰라 0인 결정은 세지 않는다
#  - 파티면 값을 파티원 수로 나눈다(버림)  - 목표까지: (목표 - 가진 것) / (주간 + 월간 × 12 / 52) 올림
# 결정 값 표(CLEARS)는 덤프에 실린 것을 쓴다: 표의 값 자체는 공지와 사람이 견준다
# 쓰는 법: run.sh (어긋나면 0이 아닌 값으로 끝난다)
import json, sys, math
from fractions import Fraction as F
data = json.load(open(sys.argv[1])); bad = 0
for i, row in enumerate(data):
    plan = row['plan']; table = {f"{c['boss']}:{c['period']}": c for c in row['clears']}
    pool = []; per = {}; monthly_all = 0
    for ch in plan['characters']:
        week = []; day = []; month = 0
        for key, p in ch['picks'].items():
            clear = table[key]; tier = next(t for t in clear['tiers'] if t['name'] == p['tier'])
            price = tier['price'] if tier['price'] is not None else plan['prices'].get(f"{key}/{p['tier']}", 0)
            mine = price // p['party']
            if clear['period'] == 'month': month += mine
            elif clear['period'] == 'week': week.append(mine)
            else: day += [mine] * p['days']
        week.sort(reverse=True)
        per[ch['id']] = dict(month=month, picked=len(week), over=max(0, len(week) - 12))
        pool += [(v, ch['id']) for v in week[:12]] + [(v, ch['id']) for v in day]
        monthly_all += month
    # 값이 큰 90개의 합 (값이 같은 것 가운데 누구 것을 파는지는 합에 영향이 없다)
    values = sorted((v for v, _ in pool if v > 0), reverse=True)
    weekly = sum(values[:90]); r = row['result']
    need = plan['goal'] - plan['have']; avg = F(weekly) + F(monthly_all) * 12 / 52
    weeks = 0 if need <= 0 else (math.ceil(F(need) / avg) if avg > 0 else None)
    checks = [('weekly', weekly, r['weekly']), ('monthly', monthly_all, r['monthly']), ('crystals', len(values), r['crystals']), ('unsold', max(0, len(values) - 90), r['unsold']), ('weeks', weeks, r['weeks'])]
    # 캐릭터별 합은 계정 합과 같아야 하고, 월간·고른 수·넘친 수가 같아야 한다
    checks.append(('sum of characters', weekly, sum(c['weekly'] for c in r['characters'])))
    checks.append(('unsold by character', max(0, len(values) - 90), sum(c['unsold'] for c in r['characters'])))
    for c in r['characters']:
        mine = per[c['id']]
        checks += [('char monthly', mine['month'], c['monthly']), ('char picked', mine['picked'], c['weeklyBosses']), ('char over', mine['over'], c['overKills'])]
    # 캐릭터 하나의 몫은 그 캐릭터 결정의 합을 넘지 않는다
    for c in r['characters']:
        if c['weekly'] > sum(v for v, who in pool if who == c['id']): checks.append(('char more than own', 0, 1))
    for name, mine, theirs in checks:
        if mine != theirs: bad += 1; print('MISMATCH', i, name, mine, theirs)
print('plans', len(data), 'mismatch', bad)
sys.exit(1 if bad else 0)
