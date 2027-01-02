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
# 버전 재화: 버전마다 일일 훈련 줄이 있고, 숫자는 0 이상의 정수다. 지원하지 않는 게임은 한국어로 거절한다
for game,daily in (('starrail',60),('wuwa',60),('genshin',60),('zzz',60)):
    s,raw,dt,h=get(f'/api/games/{game}/income'); d=json.loads(raw) if s==200 else {}
    items=[i for v in d.get('versions',[]) for i in v.get('items',[])]
    check(f'{game} income', s==200 and d.get('game')==game and d.get('pullCost')==160 and d.get('reset')=={'offsetHours':8,'hour':4,'weekday':1} and all(any(i['id']=='routine-daily' and i['jade']==daily for i in v['items']) for v in d['versions']) and all(isinstance(i['jade'],int) and isinstance(i['tickets'],int) and i['jade']>=0 and i['tickets']>=0 and i['kind'] in ('daily','weekly','monthly','once') for i in items), f"{s} {len(d.get('versions',[]))} versions {len(items)} items")
s,raw,dt,h=get('/api/games/silverpalace/income'); d=json.loads(raw) if s==200 else {}
check('silverpalace income', s==200 and d.get('game')=='silverpalace' and d.get('pullCost')==160 and len(d.get('versions',[]))>=1 and all(i['jade']>=0 and i['tickets']>=0 and i['kind']=='once' for v in d['versions'] for i in v['items']), f'{s} {raw[:120]!r}')
s,raw,dt,h=get('/api/games/bluearchive/income'); check('income of a game without it', s==404 and '지원하지 않는' in raw.decode('utf-8','replace'), f'{s} {raw[:120]!r}')
for path in ['/api/bluearchive/codes','/api/eternalreturn/codes','/api/silverpalace/codes','/api/trickcal/codes']:
    s,raw,dt,h=get(path); d=json.loads(raw)
    fresh(path, s, d, f"{[c['code'] for c in d.get('codes',[])]} {dt:.1f}s")
s,raw,dt,h=get('/api/bluearchive/futures'); d=json.loads(raw)
check('bluearchive futures', s==200, json.dumps(d,ensure_ascii=False)[:200])
s,raw,dt,h=get('/api/limbus/rewards'); d=json.loads(raw)
check('limbus rewards', s==200 and isinstance(d.get('rewards'), list), f"{[r['name'] for r in d.get('rewards', [])]}")
s,raw,dt,h=get('/api/lostark/news'); d=json.loads(raw)
check('lostark news', s==200 and all(isinstance(d.get(k), list) for k in ('events','shop','maintenance','notices')) and all(r['url'].startswith('https://lostark.game.onstove.com/') for k in ('events','shop','maintenance','notices') for r in d[k]), f"{len(d.get('events', []))} events {d.get('checkedAt')}")
s,raw,dt,h=get('/api/silverpalace/rewards'); d=json.loads(raw)
check('silverpalace rewards', s==200 and isinstance(d.get('rewards'), list) and all(r['kind'] in ('mail','event','code','giveaway') and (r['items'] or r['codes']) and r['url'].startswith('https://www.youtube.com/post/Ug') for r in d['rewards']), f"{d.get('checkedAt')} {[r['title'] for r in d.get('rewards', [])]}")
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
# 실버 팰리스: 66번째부터 고르게 올라 확정 바로 앞이 top, 확정에서 100% (공지의 숫자로 따로 계산한 평균과 견준다)
def sp_expected(base, top, hard, start=66):
    alive, total = 1.0, 0.0
    for n in range(1, hard + 1):
        total += alive
        alive *= 1 - (1.0 if n >= hard else base if n < start else (base + (n - start + 1) * (top - base) / (hard - start)))
    return total
s,raw,dt,h=get('/api/silverpalace/plan'); d=json.loads(raw) if s==200 else {}
check('silverpalace plan', s==200 and d.get('game')=='silverpalace' and d.get('banner')=='LIMITED_CHARACTER' and d.get('worstPulls')==100 and abs(d.get('expectedPulls',0)-sp_expected(0.004,0.3,100))<0.01 and d.get('chance')==1.0, f"{s} expected {d.get('expectedPulls')} vs {sp_expected(0.004,0.3,100):.3f}")
s,raw,dt,h=get('/api/silverpalace/plan?banner=LIMITED_WEAPON&pity=79&copies=1&pulls=1'); d=json.loads(raw) if s==200 else {}
check('silverpalace plan at the guarantee', s==200 and d.get('chance')==1.0 and d.get('worstPulls')==1, f"{s} {raw[:120]!r}")
s,raw,dt,h=get('/api/silverpalace/luck','POST',{"stacks":[{"kind":"LIMITED_CHARACTER","pickups":[41,100,7],"current":57},{"kind":"STANDARD_WEAPON","pickups":[80],"current":0}]}); d=json.loads(raw) if s==200 else {}
stacks={x.get('kind'):x for x in d.get('stacks',[])} if isinstance(d.get('stacks'),list) else {}
check('silverpalace luck', s==200 and list(stacks)==['LIMITED_CHARACTER','STANDARD_WEAPON'] and abs(stacks['LIMITED_CHARACTER']['luck']['expectedAveragePity']-sp_expected(0.004,0.3,100))<0.06 and abs(stacks['STANDARD_WEAPON']['luck']['expectedAveragePity']-sp_expected(0.008,0.358,80))<0.06 and stacks['LIMITED_CHARACTER']['luck']['pulls']==205 and d['overall']['pulls']==285, f'{s} {raw[:200]!r}')
# 잘못된 입력은 4xx로 (5xx 아님)
for path,method,body in [('/api/games/nope/codes','GET',None),('/api/games/genshin/analyze','POST',{"url":"https://example.com/not-a-gacha-url"}),('/api/jobs/does-not-exist','GET',None),('/api/ggst/search?name=','GET',None),('/api/bluearchive/luck','POST',{"stacks":"x"}),('/api/silverpalace/luck','POST',{"stacks":"x"}),('/api/silverpalace/luck','POST',{"stacks":[{"kind":"NOPE","pickups":[1],"current":0}]}),('/api/silverpalace/luck','POST',{"stacks":[{"kind":"LIMITED_WEAPON","pickups":[81],"current":0}]}),('/api/silverpalace/plan?banner=STANDARD_CHARACTER','GET',None),('/api/silverpalace/plan?pity=100','GET',None),('/api/silverpalace/plan?pulls=abc','GET',None),('/api/silverpalace/luck','GET',None),('/api/games/genshin/players/abc','GET',None)]:
    s,raw,dt,h=get(path,method,body); check(f'bad input {method} {path} -> 4xx', 400<=s<500, f'{s} {raw[:120]!r}')
for path,method,body in [('/api/party','GET',None),('/api/party','POST',{"game":"starrail","name":"x"}),('/api/party','POST',{"game":"etc","name":"x","time":1,"memo":[]}),('/api/party/x/join','POST',None),('/api/party/%00/bosses/x/going','PUT',{"on":True}),('/api/party/x','DELETE',None),('/api/party','POST',[])]:
    s,raw,dt,h=get(path,method,body); check(f'party without a login {method} {path} -> 4xx', 400<=s<500, f'{s} {raw[:120]!r}')
s,raw,dt,h=get('/api/agenda'); d=json.loads(raw) if s==200 else {}
check('agenda', s==200 and isinstance(d.get('items'), list), f"{len(d.get('items', []))} items")
s,raw,dt,h=get('/api/status'); d=json.loads(raw) if s==200 else {}
check('status', s==200 and isinstance(d.get('feeds'), list), f"{len(d.get('feeds', []))} feeds, {sum(1 for f in d.get('feeds', []) if f.get('downSince'))} down")
print()
print(f"SUMMARY {len(fails)} failed" + (f", {len(warns)} outside lists not fresh" if warns else ''))
sys.exit(1 if fails else 0)
