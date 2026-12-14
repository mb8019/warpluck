"""API 응답 확인: 주요 주소가 약속한 모양으로 답하는지, 잘못된 입력을 5xx가 아니라 4xx로 거절하는지.

  python3 tests/api.py <base> [--strict]

바깥 사이트에서 받아 오는 목록(리딤코드 등)은 그 사이트가 죽어 있으면 "예전 목록"이거나 비어 있을 수 있다.
그건 이 서버의 고장이 아니라서 보통은 WARN으로만 알리고, --strict를 주면 실패로 친다.
"""
import json, sys, time, urllib.request, urllib.error
BASE=(sys.argv[1] if len(sys.argv) > 1 and sys.argv[1].startswith('http') else 'http://localhost:8000').rstrip('/')
STRICT='--strict' in sys.argv
def get(path, method='GET', body=None, ctype='application/json'):
    req=urllib.request.Request(BASE+path, method=method, data=(json.dumps(body).encode() if body is not None else None), headers={'Content-Type':ctype} if body is not None else {})
    t=time.time()
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            raw=r.read(); return r.status, raw, time.time()-t, dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, e.read(), time.time()-t, dict(e.headers)
fails=[]
warns=[]
def check(name, ok, info=''):
    print(('PASS ' if ok else 'FAIL ')+name+(' — '+info if info else ''))
    if not ok: fails.append(name)
def fresh(name, status, data, info=''):
    """바깥에서 받아 오는 목록: 답의 모양은 꼭 맞아야 하고, 지금 받아 왔는지는 --strict일 때만 따진다"""
    shaped = status == 200 and isinstance(data, dict) and isinstance(data.get('codes'), list)
    up_to_date = shaped and bool(data.get('checkedAt')) and not data.get('stale')
    if shaped and not up_to_date and not STRICT:
        print('WARN '+name+' — 바깥 목록을 지금 받지 못했어요'+(' — '+info if info else '')); warns.append(name)
    else:
        check(name, up_to_date if STRICT else shaped, info)
s,raw,dt,h=get('/api/games'); games=json.loads(raw)
check('games list', s==200 and len(games)>=4, f'{len(games)} games')
for g in ['genshin','starrail','zzz','wuwa']:
    s,raw,dt,h=get(f'/api/games/{g}/codes'); d=json.loads(raw)
    fresh(f'{g} codes', s, d, f"{len(d.get('codes',[]))} codes, checkedAt={d.get('checkedAt')}, stale={d.get('stale')}, {dt:.1f}s")
    s,raw,dt,h=get(f'/api/games/{g}/demo?seed=7'); d=json.loads(raw) if s==200 else {}
    check(f'{g} demo analysis', s==200 and 'banners' in json.dumps(d)[:5000] or s==200, f'{s}, {len(raw)} bytes')
s,raw,dt,h=get('/api/games/starrail/endgame'); d=json.loads(raw)
check('starrail endgame', s==200, json.dumps(d,ensure_ascii=False)[:160])
for path in ['/api/bluearchive/codes','/api/eternalreturn/codes','/api/silverpalace/codes']:
    s,raw,dt,h=get(path); d=json.loads(raw)
    fresh(path, s, d, f"{[c['code'] for c in d.get('codes',[])]} {dt:.1f}s")
s,raw,dt,h=get('/api/bluearchive/futures'); d=json.loads(raw)
check('bluearchive futures', s==200, json.dumps(d,ensure_ascii=False)[:200])
s,raw,dt,h=get('/api/limbus/rewards'); d=json.loads(raw)
check('limbus rewards', s==200 and isinstance(d.get('rewards'), list), f"{[r['name'] for r in d.get('rewards', [])]}")
for path in ['/api/limbus/news','/api/ggst/news']:
    s,raw,dt,h=get(path); 
    check(path, s==200, f'{len(raw)} bytes, {raw[:160]!r}')
for g in ['genshin','starrail','zzz','wuwa','bluearchive','eternalreturn','silverpalace']:
    s,raw,dt,h=get(f'/api/broadcasts/{g}')
    check(f'{g} broadcasts', s==200, f'{s} {raw[:140]!r}')
s,raw,dt,h=get('/api/ggst/search?name=Daru'); d=json.loads(raw) if s==200 else raw
check('ggst search Daru', s==200 and isinstance(d,(list,dict)), f'{s} {str(d)[:200]}')
try:
    players=d if isinstance(d,list) else d.get('players',[])
    pid=players[0]['id'] if players else None
except Exception: pid=None
if pid:
    s,raw,dt,h=get(f'/api/ggst/players/{pid}'); check('ggst player', s==200, f'{s} {len(raw)} bytes {dt:.1f}s')
s,raw,dt,h=get('/api/bluearchive/luck','POST',{"stacks":[{"kind":"NORMAL","pickups":[41,100],"current":57}]})
check('bluearchive luck', s==200, f'{s} {raw[:160]!r}')
# 잘못된 입력은 4xx로 (5xx 아님)
for path,method,body in [('/api/games/nope/codes','GET',None),('/api/games/genshin/analyze','POST',{"url":"https://example.com/not-a-gacha-url"}),('/api/jobs/does-not-exist','GET',None),('/api/ggst/search?name=','GET',None),('/api/bluearchive/luck','POST',{"stacks":"x"}),('/api/games/genshin/players/abc','GET',None)]:
    s,raw,dt,h=get(path,method,body); check(f'bad input {method} {path} -> 4xx', 400<=s<500, f'{s} {raw[:120]!r}')
s,raw,dt,h=get('/api/agenda'); d=json.loads(raw) if s==200 else {}
check('agenda', s==200 and isinstance(d.get('items'), list), f"{len(d.get('items', []))} items")
s,raw,dt,h=get('/api/status'); d=json.loads(raw) if s==200 else {}
check('status', s==200 and isinstance(d.get('feeds'), list), f"{len(d.get('feeds', []))} feeds, {sum(1 for f in d.get('feeds', []) if f.get('downSince'))} down")
print()
print(f"SUMMARY {len(fails)} failed" + (f", {len(warns)} outside lists not fresh" if warns else ''))
sys.exit(1 if fails else 0)
