# 넥슨 Open API 흉내 서버 (로컬 테스트 스택용): 이 샌드박스에는 넥슨 키가 없고 API 서버에도 닿지 않아서,
# 공식 설명서(openapi.nexon.com의 메이플스토리 "공지 정보 조회")에 적힌 모양대로 답한다. 진짜 응답을 옮긴 것이 아니다.
# - 키 헤더(x-nxopen-api-key)가 없으면 진짜처럼 400 (OPENAPI00005)
# - 날짜는 띄운 날에 맞춘다: 썬데이 메이플은 돌아오는 일요일, 이벤트는 며칠 뒤에 끝난다
# - $STACK_TMP/nexon.off 파일이 있으면 500 (받지 못할 때의 화면을 볼 때)
import datetime, http.server, json, os, sys, urllib.parse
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

class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body):
        raw = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code); self.send_header('Content-Type', 'application/json; charset=utf-8'); self.send_header('Content-Length', str(len(raw))); self.end_headers(); self.wfile.write(raw)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        # 키는 남기지 않는다 (있었는지만)
        LOG.write(f"{self.path} key={'yes' if self.headers.get('x-nxopen-api-key') else 'no'}\n"); LOG.flush()
        if os.path.exists(os.path.join(TMP, 'nexon.off')):
            return self.send(500, {'error': {'name': 'OPENAPI00001', 'message': 'Internal Server Error'}})
        if not self.headers.get('x-nxopen-api-key'):
            return self.send(400, {'error': {'name': 'OPENAPI00005', 'message': 'Invalid API Key'}})
        if u.path == '/maplestory/v1/notice-event/detail':
            return self.send(200, DETAIL) if urllib.parse.parse_qs(u.query).get('notice_id') == ['1421'] else self.send(400, {'error': {'name': 'OPENAPI00004', 'message': 'Invalid Parameter'}})
        body = lists().get(u.path)
        return self.send(200, body) if body else self.send(404, {'error': {'name': 'OPENAPI00003', 'message': 'Invalid Identifier'}})

http.server.ThreadingHTTPServer((sys.argv[1], int(sys.argv[2])), H).serve_forever()
