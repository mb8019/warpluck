# 유튜브 흉내 서버 (로컬 테스트 스택용): 이 샌드박스에서는 유튜브 영상 페이지가 확인 페이지로 돌려보내서 방송 시작 시각을 읽을 수 없다.
# - /feeds/videos.xml?channel_id=… : 진짜 유튜브 RSS를 그대로 전달
# - /channel/<명조 채널>/streams : 미리 받아 둔 진짜 라이브 탭 페이지 (STREAMS=off 이면 500)
# - /watch?v=… : 정해 둔 시작 시각을 담은 최소 페이지 (모르는 영상은 404)
import http.server, os, sys, urllib.request, urllib.parse
HERE = os.path.dirname(os.path.abspath(__file__))
# 마지막은 메이플스토리 Maple Now (26.11.12): 공식 유튜브 커뮤니티 글의 "방송 일정: 2026년 11월 12일 17시"
STARTS = {'f2T-9DIyuWI': '2026-11-06T11:00:00+00:00', 'fY7pOAzNwq4': '2026-09-25T11:00:00+00:00', 'AyLdwN2PNU4': '2026-08-14T11:00:00+00:00',
          '3Dv6YPfzog8': '2026-11-12T08:00:00+00:00'}
WUWA = 'UCKuq0c-RXYaulECSuu5hFug'
LOG = open(os.path.join(os.environ.get('STACK_TMP', HERE), 'ytmock.log'), 'a')
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body=b'', ctype='text/html; charset=utf-8'):
        self.send_response(code); self.send_header('Content-Type', ctype); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query)
        LOG.write(self.path + '\n'); LOG.flush()
        if u.path == '/feeds/videos.xml':
            try:
                with urllib.request.urlopen('https://www.youtube.com' + self.path, timeout=20) as r:
                    return self.send(200, r.read(), 'text/xml; charset=utf-8')
            except Exception as e:
                return self.send(404)
        if u.path == f'/channel/{WUWA}/streams':
            page = os.path.join(HERE, 'wuwa_streams.html')
            # 받아 둔 페이지가 없으면(저장소에는 넣지 않는다) 못 받은 것으로 답한다: 서버는 예전 목록이나 빈 목록으로 버틴다
            if os.path.exists(os.path.join(HERE, 'streams.off')) or not os.path.exists(page): return self.send(500)
            return self.send(200, open(page, 'rb').read())
        if u.path == '/watch':
            start = STARTS.get(q.get('v', [''])[0])
            if not start: return self.send(404)
            return self.send(200, ('{"liveBroadcastDetails":{"isLiveNow":false,"startTimestamp":"%s"}}' % start).encode())
        self.send(404)
http.server.ThreadingHTTPServer((sys.argv[1], int(sys.argv[2])), H).serve_forever()
