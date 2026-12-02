# 앱(frontend/src/starforce.ts)과 따로 짠 계산: 규칙(확률·비용·이벤트)을 공지에서 다시 적고,
# 역행렬 대신 뒤에서부터 푸는 점화식(분수)과 모의 실험으로 구해서 dump.mjs가 낸 앱의 값과 견준다.
# 쓰는 법: run.sh (어긋나면 0이 아닌 값으로 끝난다)
import json, sys, math, random
from fractions import Fraction as F
BASE = [95,90,85,85,80,75,70,65,60,55,50,45,40,35,30,30,30,15,15,15,30,15,15,10,10,10,7,5,3,1]
BOOM = {15:F('2.1'),16:F('2.1'),17:F('6.8'),18:F('6.8'),19:F('8.5'),20:F('10.5'),21:F('12.75'),22:F(17),23:F(18),24:F(18),25:F(18),26:F('18.6'),27:F(19),28:F('19.4'),29:F('19.8')}
MVP = {'none':F(0),'silver':F(3,100),'gold':F(5,100),'diamond':F(1,10)}
def rate(s):
    b = F(BASE[s],100); p = b*F(105,100)
    d = BOOM.get(s,F(0))/100*(1-p)/(1-b)
    return p,d
def price(level,s):
    L = level//10*10
    if s < 10: raw = L**3*(s+1)/36
    else:
        div = {10:571,11:314,12:214,13:157,14:107,17:150,18:70,19:45,21:125}.get(s,200)
        raw = L**3*(s+1)**2.7/div
    return math.floor((1000+raw)/100+0.5)*100
def spares(t): return 1 if t<=18 else 2 if t<=20 else 3 if t==21 else 4
def table(plan):
    rows=[]
    for s in range(plan['to']):
        p,d = rate(s)
        if plan['sure'] and s in (5,10,15): p,d = F(1),F(0)
        if plan['gentle'] and s<=21: d = d*F(7,10)
        guard = plan['guard'] and s in (15,16,17) and p<1
        if guard: d = F(0)
        base = price(plan['level'],s)
        off = MVP[plan['mvp']] + (F(5,100) if plan['pcRoom'] else 0) if s<=16 else F(0)
        c = F(base)*(1-off)*(F(7,10) if plan['sale'] else 1) + (2*base if guard else 0)
        if plan['restore']=='full':
            t=min(s,22); back=t; fix=spares(t)*plan['spare']+plan['fee']
        else:
            back=min(s,12); fix=plan['spare']
        rows.append(dict(p=p,d=d,c=c,gain=2 if plan['twice'] and s<=10 else 1,back=back,fix=fix))
    return rows
def expect(plan, reward):
    """E[s] = a[s] + b[s]*E[anchor] 꼴로 뒤에서부터 푼다. 파괴되어 돌아가는 곳이 여러 군데라 미지수를 여러 개 둔다(선형 결합을 사전으로)"""
    rows=table(plan); n=plan['to']
    # 미지수: E[k] (k = 돌아갈 수 있는 별들). E[s]를 {상수, 미지수별 계수}로 표현
    E={}
    def val(s):
        return {'c':F(0)} if s>=n else E[s]
    for s in range(n-1,-1,-1):
        r=rows[s]; keep=1-r['p']-r['d']
        # E[s](1-keep) = reward + p*E[s+gain] + d*E[back]   (back<=s)
        up=val(s+r['gain'])
        expr={k:v*r['p'] for k,v in up.items()}
        expr['c']=expr.get('c',F(0))+reward(r)
        if r['d']>0:
            if r['back']==s:
                # 자기 자신으로 돌아감: 분모로
                denom=1-keep-r['d']
            else:
                expr[r['back']]=expr.get(r['back'],F(0))+r['d']; denom=1-keep
        else: denom=1-keep
        E[s]={k:v/denom for k,v in expr.items()}
    # 미지수(돌아갈 수 있는 별의 E) 풀기: E[k] = c_k + sum a_kj E[j] 를 분수로 소거한다
    keys=sorted({k for e in E.values() for k in e if k!='c'})
    idx={k:i for i,k in enumerate(keys)}; m=len(keys)
    A=[[F(0)]*(m+1) for _ in range(m)]
    for k in keys:
        i=idx[k]; A[i][i]+=1
        for j,v in E[k].items():
            if j=='c': A[i][m]+=v
            else: A[i][idx[j]]-=v
    for col in range(m):
        piv=next(r for r in range(col,m) if A[r][col]!=0); A[col],A[piv]=A[piv],A[col]
        h=A[col][col]; A[col]=[x/h for x in A[col]]
        for r in range(m):
            if r!=col and A[r][col]!=0:
                f=A[r][col]; A[r]=[x-f*y for x,y in zip(A[r],A[col])]
    sol={k:A[idx[k]][m] for k in keys}
    e=E[plan['from']]
    return e.get('c',F(0))+sum(v*sol[k] for k,v in e.items() if k!='c')
def simulate(plan, runs, rng):
    rows=[dict(p=float(r['p']),d=float(r['d']),c=float(r['c']),gain=r['gain'],back=r['back'],fix=r['fix']) for r in table(plan)]
    tot=att=boom=0; hist=[0,0,0]
    for _ in range(runs):
        s=plan['from']; b=0
        while s<plan['to']:
            r=rows[s]; tot+=r['c']; att+=1; x=rng.random()
            if x<r['p']: s+=r['gain']
            elif x<r['p']+r['d']: tot+=r['fix']; b+=1; s=r['back']
        boom+=b
        if b<3: hist[b]+=1
    return tot/runs, att/runs, boom/runs, [h/runs for h in hist]
data=json.load(open(sys.argv[1])); rng=random.Random(7); bad=0; worst=0; simbad=0; nsim=0
for i,row in enumerate(data):
    plan=row['plan']
    # 앱은 값을 규칙 안으로 맞춘다. 덤프의 계획은 이미 범위 안이다
    cost=expect(plan, lambda r: r['c']+r['d']*r['fix']); att=expect(plan, lambda r: F(1)); boom=expect(plan, lambda r: r['d'])
    for name,mine,theirs in (('cost',cost,row['cost']),('attempts',att,row['attempts']),('destroys',boom,row['destroys'])):
        rel=abs(float(mine)-theirs)/max(1.0,abs(float(mine))); worst=max(worst,rel)
        if rel>1e-7: bad+=1; print('MISMATCH',i,name,float(mine),theirs,plan)
    if abs(sum(row['visits'])-row['attempts'])>1e-6*max(1,row['attempts']): bad+=1; print('visits',i)
    if float(att)<3000 and nsim<60:
        nsim+=1; runs=20000
        c,a,b,hist=simulate(plan,runs,rng); s=hist[0]
        # 모의 실험은 흔들리므로 넉넉한 띠로 본다
        def near(x,y,tol): return abs(x-y)<=tol*max(1.0,abs(y))
        ok=near(c,float(cost),0.08) and near(a,float(att),0.08) and abs(b-float(boom))<=0.08*max(1,float(boom))+0.02 and abs(s-row['safe'])<=0.02 and abs(row['counts'][0]-row['safe'])<1e-12 and all(abs(hist[k]-row['counts'][k])<=0.02 for k in (1,2))
        if not ok: simbad+=1; print('SIM',i,plan,(c,float(cost)),(a,float(att)),(b,float(boom)),(s,row['safe']))
print('plans',len(data),'mismatch',bad,'worst rel',worst,'sim checked',nsim,'sim off',simbad)
sys.exit(1 if bad or simbad else 0)
