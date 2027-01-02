# 유튜브 흉내 서버 (로컬 테스트 스택용): 이 샌드박스에서는 유튜브 영상 페이지가 확인 페이지로 돌려보내서 방송 시작 시각을 읽을 수 없다.
# - /feeds/videos.xml?channel_id=… : 진짜 유튜브 RSS를 그대로 전달 (STACK_TMP에 feed-<채널>.xml이 있으면 그 파일)
# - /channel/<명조 채널>/streams : 미리 받아 둔 진짜 라이브 탭 페이지 (STREAMS=off 이면 500)
# - /channel/<실버 팰리스 채널>/streams : 출시 프리뷰 방송 하나가 든 최소 페이지 (RSS에서 밀려난 뒤에도 지난 방송이 보이는지 보려고)
# - /channel/<실버 팰리스 채널>/posts : 서버 테스트와 같은 게시물 탭 (STACK_TMP에 posts.html이 있으면 그 파일)
# - /channel/<트릭컬 채널>/posts : 서버 테스트와 같은 쿠폰 게시물 (STACK_TMP에 posts-trickcal.html이 있으면 그 파일)
# - /watch?v=… : 정해 둔 시작 시각을 담은 최소 페이지 (모르는 영상은 404)
import http.server, os, sys, urllib.request, urllib.parse
HERE = os.path.dirname(os.path.abspath(__file__))
# 마지막은 메이플스토리 Maple Now (26.11.12): 공식 유튜브 커뮤니티 글의 "방송 일정: 2026년 11월 12일 17시"
STARTS = {'f2T-9DIyuWI': '2026-11-06T11:00:00+00:00', 'fY7pOAzNwq4': '2026-09-25T11:00:00+00:00', 'AyLdwN2PNU4': '2026-08-14T11:00:00+00:00',
          '3Dv6YPfzog8': '2026-11-12T08:00:00+00:00',
          # 실버 팰리스 출시 프리뷰 방송 (시각은 흉내: 진짜 시작 시각은 이 샌드박스에서 읽을 수 없다)
          # 로스트아크 윈터 쇼케이스 (시각은 흉내)
          'z0c7GHG80pI': '2026-12-12T10:00:00+00:00',
          'HzGn6Ywz0Sk': '2026-12-05T12:00:00+00:00'}
WUWA = 'UCKuq0c-RXYaulECSuu5hFug'
SILVER_PALACE = 'UC53zdVfeiX0CSqm-pwol-3A'
TRICKCAL = 'UCI37oS0O5OlmQNeiyIywEAQ'
SILVER_PALACE_STREAMS = ('<html><script>var ytInitialData = {"items":[{"richItemRenderer":{"content":{"lockupViewModel":{"contentImage":{"thumbnailViewModel":'
                         '{"overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"48:10"}}]}}]}},'
                         '"metadata":{"lockupMetadataViewModel":{"title":{"content":"Silver Palace | Official Launch Special Preview"}}},'
                         '"contentId":"HzGn6Ywz0Sk","contentType":"LOCKUP_CONTENT_TYPE_VIDEO"}}}}]};</script></html>')
LOG = open(os.path.join(os.environ.get('STACK_TMP', HERE), 'ytmock.log'), 'a')
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, code, body=b'', ctype='text/html; charset=utf-8'):
        self.send_response(code); self.send_header('Content-Type', ctype); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query)
        LOG.write(self.path + '\n'); LOG.flush()
        if u.path == '/feeds/videos.xml':
            # 시험용: STACK_TMP에 feed-<채널>.xml을 두면 진짜 RSS 대신 그것을 준다 (새 영상 알림을 끝까지 볼 때)
            canned = os.path.join(os.environ.get('STACK_TMP', HERE), 'feed-%s.xml' % os.path.basename(q.get('channel_id', [''])[0]))
            if os.path.isfile(canned): return self.send(200, open(canned, 'rb').read(), 'text/xml; charset=utf-8')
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
        if u.path == f'/channel/{SILVER_PALACE}/streams':
            if os.path.exists(os.path.join(HERE, 'streams.off')): return self.send(500)
            return self.send(200, SILVER_PALACE_STREAMS.encode())
        if u.path == f'/channel/{SILVER_PALACE}/posts':
            # 서버 테스트와 같은 게시물 (STACK_TMP에 posts.html이 있으면 그 파일)
            canned = os.path.join(os.environ.get('STACK_TMP', HERE), 'posts.html')
            page = canned if os.path.isfile(canned) else os.path.join(HERE, '../../backend/src/test/resources/silverpalace/posts.html')
            return self.send(200, open(page, 'rb').read())
        if u.path == f'/channel/{TRICKCAL}/posts':
            canned = os.path.join(os.environ.get('STACK_TMP', HERE), 'posts-trickcal.html')
            page = canned if os.path.isfile(canned) else os.path.join(HERE, '../../backend/src/test/resources/trickcal/posts.html')
            return self.send(200, open(page, 'rb').read())
        if u.path == '/watch':
            start = STARTS.get(q.get('v', [''])[0])
            if not start: return self.send(404)
            return self.send(200, ('{"liveBroadcastDetails":{"isLiveNow":false,"startTimestamp":"%s"}}' % start).encode())
        self.send(404)
http.server.ThreadingHTTPServer((sys.argv[1], int(sys.argv[2])), H).serve_forever()
