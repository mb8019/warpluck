# 운 분석을 따로 다시 계산해서 앱의 결과(luck-dump.mjs)와 견준다. 규칙은 넥슨 공지의 표에서 다시 적었다 (앱 코드를 옮긴 것이 아니다)
import json, math, sys
from datetime import datetime, timezone, timedelta
KST = timezone(timedelta(hours=9))
SUCCESS = [95, 90, 85, 85, 80, 75, 70, 65, 60, 55, 50, 45, 40, 35, 30, 30, 30, 15, 15, 15, 30, 15, 15, 10, 10, 10, 7, 5, 3, 1]
DESTROY = {15: 2.1, 16: 2.1, 17: 6.8, 18: 6.8, 19: 8.5, 20: 10.5, 21: 12.75, 22: 17, 23: 18, 24: 18, 25: 18, 26: 18.6, 27: 19, 28: 19.4, 29: 19.8}
REFORM = datetime(2025, 3, 21, tzinfo=KST)
GONE = datetime(2026, 3, 19, tzinfo=KST)
GONE_END = datetime(2026, 3, 20, tzinfo=KST)

def chance(a):
    if a['skip'] == 'unknown': return 'unknown'
    if a['skip']: return 'special'
    star = a['before']
    if not (0 <= star <= 29): return 'unknown'
    at = datetime.fromisoformat(a['at'].replace('Z', '+00:00'))
    if at < REFORM: return 'old'
    if a['result'] == 'drop' or a['sure'] == 'unknown': return 'unknown'
    if a['sure'] == 'yes': return 'sure' if a['result'] == 'success' else 'unknown'
    if 'unknown' in (a['starCatch'], a['guard']): return 'unknown'
    if a['starCatch'] == 'yes' or at >= GONE_END: boost = True
    elif at < GONE: boost = False
    else: return 'unknown'
    base = SUCCESS[star] / 100
    p = base * 1.05 if boost else base
    d = DESTROY.get(star, 0) / 100
    if boost: d = d * (1 - p) / (1 - base)
    if a['guard'] == 'yes': d = 0
    if d > 0:
        if a['cut'] is None: return 'unknown'
        d *= 1 - a['cut'] / 100
    if a['result'] == 'destroy' and d == 0: return 'unknown'
    return p, d

def dist(ps):
    out = [1.0]
    for p in ps:
        if p <= 0: continue
        nxt = [0.0] * (len(out) + 1)
        q = 1 - p
        for i, v in enumerate(out):
            nxt[i] += v * q
            nxt[i + 1] += v * p
        out = nxt
    return out

bad = 0
def same(what, a, b, tol=1e-9):
    global bad
    if (a is None) != (b is None) or (a is not None and abs(a - b) > tol):
        bad += 1
        if bad < 15: print('  DIFF', what, a, b)

sets = json.load(open(sys.argv[1]))
for n, s in enumerate(sets):
    luck = s['luck']
    left = {'sure': 0, 'special': 0, 'old': 0, 'unknown': 0}
    ps, ds, wins, booms = [], [], 0, 0
    for a in s['attempts']:
        c = chance(a)
        if isinstance(c, str):
            left[c] += 1
            continue
        ps.append(c[0])
        if c[1] > 0: ds.append(c[1])
        wins += a['result'] == 'success'
        booms += a['result'] == 'destroy'
    for k in left: same(f'{n} left.{k}', left[k], luck['left'][k])
    same(f'{n} compared', len(ps), luck['compared']); same(f'{n} successes', wins, luck['successes']); same(f'{n} destroys', booms, luck['destroys'])
    same(f'{n} risky', len(ds), luck['risky'])
    same(f'{n} expectedSuccess', sum(ps), luck['expectedSuccess'], 1e-6); same(f'{n} expectedDestroy', sum(ds), luck['expectedDestroy'], 1e-6)
    # 큰 묶음은 앱이 정규분포로 어림한다: 0.5%p 안에서 같아야 한다
    tol = 1e-9 if len(ps) <= 3000 else 5e-3
    if ps:
        d = dist(ps); same(f'{n} successTop', sum(d[wins + 1:]) + d[wins] / 2, luck['successTop'], tol)
    else: same(f'{n} successTop', None, luck['successTop'])
    if ds:
        d = dist(ds); same(f'{n} destroyTop', sum(d[:booms]) + d[booms] / 2, luck['destroyTop'], 1e-9 if len(ds) <= 3000 else 5e-3)
    else: same(f'{n} destroyTop', None, luck['destroyTop'])
    same(f'{n} rows tries', len(ps), sum(r['tries'] for r in luck['rows'])); same(f'{n} items tries', len(ps), sum(r['tries'] for r in luck['items']))
# 어림하는 쪽(3,000번 넘는 묶음)도 한 번은 봤어야 한다
if not any(s['luck']['compared'] > 3000 and s['luck']['risky'] > 3000 for s in sets):
    bad += 1; print('  큰 묶음이 없다')
print(f'운 분석: 묶음 {len(sets)}개, 어긋남 {bad}')
sys.exit(1 if bad else 0)
