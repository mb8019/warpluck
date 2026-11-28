# 도커 브리지(172.17.0.1)에서 받은 연결을 이 기계의 에이전트 프록시(127.0.0.1)로 넘긴다 (테스트 스택 백엔드용)
import socket, threading, sys
LISTEN=(sys.argv[1], int(sys.argv[2])); TARGET=('127.0.0.1', int(sys.argv[3]))
def pipe(a,b):
    try:
        while True:
            d=a.recv(65536)
            if not d: break
            b.sendall(d)
    except OSError: pass
    finally:
        for s in (a,b):
            try: s.shutdown(socket.SHUT_RDWR)
            except OSError: pass
srv=socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); srv.bind(LISTEN); srv.listen(128)
while True:
    c,_=srv.accept()
    try:
        u=socket.create_connection(TARGET)
    except OSError:
        c.close(); continue
    threading.Thread(target=pipe,args=(c,u),daemon=True).start(); threading.Thread(target=pipe,args=(u,c),daemon=True).start()
