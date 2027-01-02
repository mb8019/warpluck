# 디스코드 로그인(OAuth2) 흉내 서버 (로컬 테스트 스택용): 진짜 디스코드 앱 없이 로그인 흐름을 끝까지 돌려 본다.
# 디스코드 설명서(OAuth2 인가 코드 방식)에 적힌 모양대로 답한다. 진짜 응답을 옮긴 것이 아니다.
# - GET  /oauth2/authorize : 동의 화면 대신 바로 돌려보낸다 (prompt=none처럼). 누구로 로그인할지는 이 서버 주소의 쿠키로 정한다:
#       mockuser=<계정 번호>:<사용자 이름>:<보이는 이름>[:<사진 이름>]   (URL 인코딩. 없으면 정해 둔 한 사람)
#       mockuser=cancel → 취소한 것처럼(error=access_denied), mockuser=badcode → 토큰 단계에서 거절되는 코드
#   client_id·redirect_uri·scope가 틀리면 진짜처럼 돌려보내지 않고 400
# - POST /api/oauth2/token : 코드는 한 번만 쓸 수 있고, client_id·client_secret·redirect_uri가 맞아야 한다
# - GET  /api/users/@me    : 토큰의 주인 (identify 범위에서 주는 것만)
# - $STACK_TMP/discord.off 파일이 있으면 토큰 단계에서 500 (디스코드가 안 될 때의 화면을 볼 때)
import http.server, json, os, secrets, sys, urllib.parse
HERE = os.path.dirname(os.path.abspath(__file__))
TMP = os.environ.get('STACK_TMP', HERE)
LOG = open(os.path.join(TMP, 'discordmock.log'), 'a')
CLIENT_ID = '100000000000000099'
CLIENT_SECRET = 'test_mock_secret_0123456789'
DEFAULT_USER = {'id': '900000000000000001', 'username': 'mockuser', 'global_name': '흉내 사용자'}
CODES = {}   # 코드 → (사용자, redirect_uri)
TOKENS = {}  # 토큰 → 사용자

def log(line):
    LOG.write(line + '\n'); LOG.flush()

class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send(self, status, body, content_type='application/json', headers=()):
        data = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header('Content-Type', content_type)
        self.send_header('Content-Length', str(len(data)))
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(data)

    def cookie(self, name):
        for part in (self.headers.get('Cookie') or '').split(';'):
            key, _, value = part.strip().partition('=')
            if key == name:
                return urllib.parse.unquote(value)
        return None

    def do_GET(self):
        url = urllib.parse.urlsplit(self.path)
        query = urllib.parse.parse_qs(url.query)
        one = lambda name: (query.get(name) or [''])[0]
        if url.path == '/oauth2/authorize':
            redirect = one('redirect_uri')
            log(f'authorize client_id={one("client_id")} scope={one("scope")} prompt={one("prompt")} redirect_uri={redirect}')
            if one('client_id') != CLIENT_ID or one('response_type') != 'code' or one('scope') != 'identify' \
                    or not redirect.endswith('/api/auth/discord/callback'):
                return self.send(400, {'message': 'Invalid OAuth2 request (mock)', 'code': 0})
            who = self.cookie('mockuser')
            if who == 'cancel':
                back = {'error': 'access_denied', 'error_description': 'The resource owner or authorization server denied the request', 'state': one('state')}
            else:
                user = dict(DEFAULT_USER)
                if who and who != 'badcode':
                    parts = (who.split(':') + ['', '', ''])[:4]
                    user = {'id': parts[0], 'username': parts[1] or 'mockuser', 'global_name': parts[2] or None, 'avatar': parts[3] or None}
                code = secrets.token_urlsafe(22)
                if who != 'badcode':
                    CODES[code] = (user, redirect)
                back = {'code': code, 'state': one('state')}
            return self.send(302, b'', 'text/plain', [('Location', redirect + '?' + urllib.parse.urlencode(back))])
        if url.path == '/api/users/@me':
            auth = self.headers.get('Authorization') or ''
            user = TOKENS.get(auth[7:]) if auth.startswith('Bearer ') else None
            log(f'users/@me {"ok" if user else "401"}')
            if not user:
                return self.send(401, {'message': '401: Unauthorized', 'code': 0})
            return self.send(200, {'id': user['id'], 'username': user['username'], 'global_name': user['global_name'], 'avatar': user.get('avatar'),
                                   'discriminator': '0', 'public_flags': 0, 'flags': 0, 'banner': None, 'accent_color': None,
                                   'locale': 'ko', 'mfa_enabled': False, 'premium_type': 0})
        self.send(404, {'message': '404: Not Found', 'code': 0})

    def do_POST(self):
        url = urllib.parse.urlsplit(self.path)
        if url.path != '/api/oauth2/token':
            return self.send(404, {'message': '404: Not Found', 'code': 0})
        length = int(self.headers.get('Content-Length') or 0)
        form = urllib.parse.parse_qs(self.rfile.read(length).decode('utf-8', 'replace'))
        one = lambda name: (form.get(name) or [''])[0]
        if os.path.exists(os.path.join(TMP, 'discord.off')):
            log('token 500 (discord.off)')
            return self.send(500, {'message': '500: Internal Server Error', 'code': 0})
        if (self.headers.get('Content-Type') or '').split(';')[0] != 'application/x-www-form-urlencoded':
            return self.send(400, {'error': 'unsupported_grant_type'})
        if one('client_id') != CLIENT_ID or one('client_secret') != CLIENT_SECRET:
            log('token 401 (client)')
            return self.send(401, {'error': 'invalid_client'})
        found = CODES.pop(one('code'), None)   # 코드는 한 번만
        if one('grant_type') != 'authorization_code' or not found or found[1] != one('redirect_uri'):
            log('token 400 (invalid_grant)')
            return self.send(400, {'error': 'invalid_grant', 'error_description': 'Invalid "code" in request.'})
        token = secrets.token_urlsafe(24)
        TOKENS[token] = found[0]
        log(f'token ok user={found[0]["id"]}')
        self.send(200, {'token_type': 'Bearer', 'access_token': token, 'expires_in': 604800, 'refresh_token': secrets.token_urlsafe(24), 'scope': 'identify'})

if __name__ == '__main__':
    http.server.ThreadingHTTPServer((sys.argv[1], int(sys.argv[2])), Handler).serve_forever()
