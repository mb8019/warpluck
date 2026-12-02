# 넥슨 Open API 흉내 서버 (로컬 테스트 스택용): 이 샌드박스에는 넥슨 키가 없고 API 서버에도 닿지 않아서,
# 공식 설명서(openapi.nexon.com의 메이플스토리 "공지 정보 조회")에 적힌 모양대로 답한다. 진짜 응답을 옮긴 것이 아니다.
# - 키 헤더(x-nxopen-api-key)가 없으면 진짜처럼 400 (OPENAPI00005)
# - 날짜는 띄운 날에 맞춘다: 썬데이 메이플은 돌아오는 일요일, 이벤트는 며칠 뒤에 끝난다
# - $STACK_TMP/nexon.off 파일이 있으면 500 (받지 못할 때의 화면을 볼 때)
import datetime, http.server, json, os, random, sys, urllib.parse
HERE = os.path.dirname(os.path.abspath(__file__))
TMP = os.environ.get('STACK_TMP', HERE)
LOG = open(os.path.join(TMP, 'nexonmock.log'), 'a')
KST = datetime.timezone(datetime.timedelta(hours=9))

def stamp(day, hour=0, minute=0):
    return datetime.datetime(day.year, day.month, day.day, hour, minute, tzinfo=KST).strftime('%Y-%m-%dT%H:%M+09:00')

def lists():
    today = datetime.datetime.now(KST).date()
    sunday = today + datetime.timedelta(days=(6 - today.weekday()) % 7)
    def notice(i, title, days_ago):
        return {'title': title, 'url': f'https://maplestory.nexon.com/News/Notice/All/{i}', 'notice_id': i, 'date': stamp(today - datetime.timedelta(days=days_ago))}
    def event(i, title, started, ends):
        return {'title': title, 'url': f'https://maplestory.nexon.com/News/Event/{i}', 'notice_id': i, 'date': stamp(today - datetime.timedelta(days=started), 10),
                'date_event_start': stamp(today - datetime.timedelta(days=started), 10), 'date_event_end': stamp(today + datetime.timedelta(days=ends), 23, 59)}
    return {
        '/maplestory/v1/notice': {'notice': [
            notice(150550, '(흉내) 넥슨 정기점검 안내', 1),
            notice(150506, '[패치완료] (흉내) ver1.2.421 마이너버전(4) 패치 (16:05 적용)', 8),
            notice(150494, '[점검완료] (흉내) 전체 월드 채널 점검 (17:00~17:50)', 13),
            notice(150474, '(흉내) ver1.2.422 클라이언트 패치(4:00~10:00)', 0),
            notice(150460, '(흉내) 결제 이벤트 안내', 16)]},
        '/maplestory/v1/notice-update': {'update_notice': [
            {'title': '(흉내) 클라이언트 1.2.421 업데이트 안내', 'url': 'https://maplestory.nexon.com/News/Update/816', 'notice_id': 816, 'date': stamp(today - datetime.timedelta(days=14))},
            {'title': '(흉내) 클라이언트 1.2.420 업데이트 안내', 'url': 'https://maplestory.nexon.com/News/Update/815', 'notice_id': 815, 'date': stamp(today - datetime.timedelta(days=41))}]},
        '/maplestory/v1/notice-event': {'event_notice': [
            {'title': '썬데이 메이플', 'url': 'https://maplestory.nexon.com/News/Event/1421', 'notice_id': 1421, 'date': stamp(today, 10),
             'date_event_start': stamp(sunday), 'date_event_end': stamp(sunday, 23, 59)},
            event(1416, '(흉내) 겨울 맞이 출석 이벤트', 13, 14),
            event(1410, '(흉내) 프리미엄PC방 접속보상 이벤트', 12, 15),
            event(1408, '(흉내) 오늘 끝나는 이벤트', 20, 0)]},
    }

DETAIL = {'title': '썬데이 메이플', 'url': 'https://maplestory.nexon.com/News/Event/1421', 'contents':
          '<div class="gen_container"><img src="https://lwi.nexon.com/maplestory/x.png" alt="">'
          '<p class="b_srch" style="top:14%">썬데이 메이플</p><p class="b_srch" style="top:36%">이벤트 기간</p>'
          '<p class="b_srch" style="top:59%">(흉내) 스타포스 강화 비용 30% 할인</p><p class="b_srch" style="top:71%">(흉내) 솔 에르다 획득량 2배</p>'
          '<a href="https://maplestory.nexon.com/Guide/N23GameInformation/Articles/412" title="게임정보 \'스타포스 강화\' 바로가기"></a></div>'}

# 스타포스 강화 기록 (/maplestory/v1/history/starforce). 설명서에는 값의 보기가 없어서 "파괴 방지 미적용" 같은 말은 짐작으로 적었다.
# 키에 따라 다르게 답한다: badkey → 400 OPENAPI00005, limit → 429, maint → 400 OPENAPI00010, odd → 모양이 다른 응답,
# many → 날마다 무작위로 많은 기록(진짜 확률로 굴린 것), 그 밖 → 아래의 정해 둔 기록(브라우저 테스트가 손으로 구한 기댓값과 견준다)
SALE = {'success_rate': None, 'destroy_decrease_rate': None, 'cost_discount_rate': '30', 'plus_value': None, 'starforce_event_range': None}
SURE = {'success_rate': '100', 'destroy_decrease_rate': None, 'cost_discount_rate': None, 'plus_value': None, 'starforce_event_range': '5,10,15'}
TWICE = {'success_rate': None, 'destroy_decrease_rate': None, 'cost_discount_rate': None, 'plus_value': '1', 'starforce_event_range': '0,1,2,3,4,5,6,7,8,9,10'}
GENTLE = {'success_rate': None, 'destroy_decrease_rate': '30', 'cost_discount_rate': None, 'plus_value': None, 'starforce_event_range': '15,16,17,18,19,20,21'}
ROD = '(흉내) 아케인셰이드 샤이닝로드'
HELM = '(흉내) 에테르넬 나이트헬름'

def attempt(day, n, before, after, result, item=ROD, guard=False, events=(), superior=False, scroll=None):
    at = datetime.datetime(day.year, day.month, day.day, 21, 0, 0, tzinfo=KST) + datetime.timedelta(seconds=n * 7)
    return {'id': f'mock-{day}-{n}', 'item_upgrade_result': result, 'before_starforce_count': before, 'after_starforce_count': after,
            'starcatch_result': None, 'superior_item_flag': '슈페리얼 장비' if superior else '슈페리얼 장비 아님',
            'destroy_defence': '파괴 방지 적용' if guard else '파괴 방지 미적용', 'chance_time': '찬스타임 미적용',
            'event_field_flag': '파괴 방지 필드 이벤트 미적용', 'upgrade_item': scroll, 'protect_shield': '프로텍트 실드 미적용',
            'bonus_stat_upgrade': '보너스 스탯 부여 아이템 아님', 'character_name': '(흉내)캐릭터', 'world_name': '스카니아', 'target_item': item,
            'date_create': at.strftime('%Y-%m-%dT%H:%M:%S.000+09:00'), 'starforce_event_list': list(events)}

def fixed(day, today):
    ago = (today - day).days
    A = lambda *a, **k: attempt(day, *a, **k)
    if ago == 1:
        return [A(1, 15, 16, '성공'), A(2, 16, 16, '실패(유지)'), A(3, 16, 17, '성공'), A(4, 17, 17, '실패(유지)'), A(5, 17, 17, '실패(유지)'),
                A(6, 17, 12, '파괴'), A(7, 15, 15, '실패(유지)', item=HELM, guard=True), A(8, 15, 16, '성공', item=HELM, events=[SALE, SURE]),
                A(9, 10, 12, '성공', item=HELM, events=[TWICE]), A(10, 5, 6, '성공', item=HELM), A(11, 22, 22, '실패(유지)', item=HELM, events=[GENTLE]),
                A(12, 17, 17, '실패(유지)', item=HELM, events=[GENTLE]), A(13, 3, 4, '성공', item='(흉내) 타일런트 케이프', superior=True),
                A(14, 0, 17, '성공', item=HELM, scroll='(흉내) 17성 강화권')]
    if ago == 2:
        return [A(1, 12, 13, '성공'), A(2, 12, 12, '실패(유지)'), A(3, 13, 13, '실패(유지)'), A(4, 13, 14, '성공'), A(5, 14, 14, '실패(유지)')]
    if ago == 20:
        return [A(1, 20, 21, '성공'), A(2, 21, 21, '실패(유지)'), A(3, 21, 12, '파괴')]
    if ago == 40:
        return [A(1, 18, 18, '실패(유지)'), A(2, 18, 18, '실패(유지)'), A(3, 18, 18, '실패(유지)'), A(4, 18, 19, '성공')]
    return []

BASE_SUCCESS = [95, 90, 85, 85, 80, 75, 70, 65, 60, 55, 50, 45, 40, 35, 30, 30, 30, 15, 15, 15, 30, 15, 15, 10, 10, 10, 7, 5, 3, 1]
BASE_DESTROY = [2.1, 2.1, 6.8, 6.8, 8.5, 10.5, 12.75, 17, 18, 18, 18, 18.6, 19, 19.4, 19.8]

def many(day):
    rng = random.Random(day.toordinal())
    out, star = [], 12
    if rng.random() < 0.6:
        return out
    for n in range(rng.randint(30, 160)):
        if star >= 25:
            star = 12
        before = BASE_SUCCESS[star] / 100
        success = before * 1.05
        destroy = (BASE_DESTROY[star - 15] / 100) * (1 - success) / (1 - before) if star >= 15 else 0
        roll = rng.random()
        if roll < success:
            out.append(attempt(day, n, star, star + 1, '성공')); star += 1
        elif roll < success + destroy:
            out.append(attempt(day, n, star, 12, '파괴')); star = 12
        else:
            out.append(attempt(day, n, star, star, '실패(유지)'))
    return out

def starforce(query, key):
    if 'badkey' in key:
        return 400, {'error': {'name': 'OPENAPI00005', 'message': 'Invalid API Key'}}
    if 'limit' in key:
        return 429, {'error': {'name': 'OPENAPI00007', 'message': 'Too Many Requests'}}
    if 'maint' in key:
        return 400, {'error': {'name': 'OPENAPI00010', 'message': 'Game Server Maintenance'}}
    if 'odd' in key:
        return 200, {'count': 1, 'starforce_history': 'none'}
    count = query.get('count', [''])[0]
    if not count.isdigit() or not 10 <= int(count) <= 1000:
        return 400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}}
    today = datetime.datetime.now(KST).date()
    cursor = query.get('cursor', [None])[0]
    if cursor:
        # 이어 받기: "mock.<날짜>.<몇 번째부터>"
        parts = cursor.split('.')
        if len(parts) != 3 or parts[0] != 'mock':
            return 400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}}
        try:
            day, start = datetime.date.fromisoformat(parts[1]), int(parts[2])
        except ValueError:
            return 400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}}
    else:
        try:
            day, start = datetime.date.fromisoformat(query.get('date', [''])[0]), 0
        except ValueError:
            return 400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}}
    if day > today or day < datetime.date(2023, 12, 27):
        return 400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}}
    rows = many(day) if 'many' in key else fixed(day, today)
    # 이틀 전의 기록은 3개씩 나눠 준다 (이어 받기를 시험하게)
    size = 3 if 'many' not in key and (today - day).days == 2 else int(count)
    part = rows[start:start + size]
    more = start + size < len(rows)
    return 200, {'count': len(part), 'next_cursor': f'mock.{day}.{start + size}' if more else None, 'starforce_history': list(reversed(part))}

class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body):
        raw = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code); self.send_header('Content-Type', 'application/json; charset=utf-8'); self.send_header('Content-Length', str(len(raw))); self.end_headers(); self.wfile.write(raw)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        # 키는 남기지 않는다 (있었는지만)
        LOG.write(f"{u.path} key={'yes' if self.headers.get('x-nxopen-api-key') else 'no'}\n"); LOG.flush()
        if os.path.exists(os.path.join(TMP, 'nexon.off')):
            return self.send(500, {'error': {'name': 'OPENAPI00001', 'message': 'Internal Server Error'}})
        if not self.headers.get('x-nxopen-api-key'):
            return self.send(400, {'error': {'name': 'OPENAPI00005', 'message': 'Invalid API Key'}})
        if u.path == '/maplestory/v1/history/starforce':
            return self.send(*starforce(urllib.parse.parse_qs(u.query), self.headers.get('x-nxopen-api-key')))
        if u.path == '/maplestory/v1/notice-event/detail':
            return self.send(200, DETAIL) if urllib.parse.parse_qs(u.query).get('notice_id') == ['1421'] else self.send(400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}})
        body = lists().get(u.path)
        return self.send(200, body) if body else self.send(404, {'error': {'name': 'OPENAPI00003', 'message': 'Invalid Identifier'}})

http.server.ThreadingHTTPServer((sys.argv[1], int(sys.argv[2])), H).serve_forever()
