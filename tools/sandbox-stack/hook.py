# 가짜 디스코드 웹후크: 받은 본문을 hook.jsonl에 한 줄씩 남기고 204로 답한다
import http.server, json, sys, datetime
OUT=sys.argv[3]
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        n=int(self.headers.get('Content-Length') or 0); body=self.rfile.read(n).decode('utf-8','replace')
        with open(OUT,'a',encoding='utf-8') as f: f.write(json.dumps({'at':datetime.datetime.utcnow().isoformat()+'Z','path':self.path,'len':n,'body':body},ensure_ascii=False)+'\n')
        self.send_response(204); self.end_headers()
    def log_message(self,*a): pass
http.server.ThreadingHTTPServer((sys.argv[1],int(sys.argv[2])),H).serve_forever()
