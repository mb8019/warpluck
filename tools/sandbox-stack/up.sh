#!/bin/bash
# 테스트용 스택을 이미 만든 jar·dist로 띄운다 (도커 안에서 gradle·npm을 돌리지 않는다: 바깥 접속이 막힌 곳에서도 된다).
#
#   cd backend && ./gradlew bootJar && cd ../frontend && npm run build   # 먼저 만들어 둔다
#   bash tools/sandbox-stack/up.sh [compose 추가 파일...]                  # http://localhost:8000
#
# - KEEP_DB=1 : DB를 지우지 않고 다시 띄운다 (예전 버전 → 새 버전 올리기 확인)
# - JAR=경로   : 다른 jar로 띄운다 (예: 지금 배포된 버전의 jar)
# - 내리기: bash tools/sandbox-stack/up.sh down
# 디스코드 알림은 가짜 웹후크(hook.py)가 받아서 $STACK_TMP/hook.jsonl에 남긴다. 진짜 웹후크 주소는 어디에도 적지 않는다.
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
export STACK_TMP="${STACK_TMP:-${TMPDIR:-/tmp}/warpluck-stack}"
mkdir -p "$STACK_TMP/fe"
export POSTGRES_PASSWORD=test
FILES="-f $REPO/docker-compose.yml -f $HERE/compose.test.yml"

if [ "${1:-}" = down ]; then
  docker compose -p wltest $FILES down -v 2>&1 | tail -1
  pkill -f "$HERE/fwd.py"; pkill -f "$HERE/hook.py"; pkill -f "$HERE/ytmock.py"; pkill -f "$HERE/nexonmock.py"; pkill -f "$HERE/discordmock.py"
  exit 0
fi
for f in "$@"; do FILES="$FILES -f $f"; done

# 도커가 꺼져 있으면 켠다 (컨테이너가 새로 만들어진 직후)
docker info >/dev/null 2>&1 || {
  rm -f /var/run/docker/containerd/containerd.pid /var/run/docker.pid
  (nohup dockerd > "$STACK_TMP/dockerd.log" 2>&1 &)
  for i in $(seq 1 30); do docker info >/dev/null 2>&1 && break; sleep 1; done
}

# 이미지: 만들어 둔 jar와 dist를 그대로 담는다
cp "${JAR:-$REPO/backend/build/libs/app.jar}" "$STACK_TMP/app.jar" || { echo "jar가 없어요: cd backend && ./gradlew bootJar"; exit 1; }
cp "$HERE/Dockerfile.backend" "$STACK_TMP/Dockerfile.backend"
docker build -q -t warpluck-test-backend -f "$STACK_TMP/Dockerfile.backend" "$STACK_TMP" >/dev/null 2>&1 || {
  # 바탕 이미지를 못 받을 때(도커 허브의 요청 제한 등): 전에 만든 이미지에 jar만 바꿔 넣는다. 조용히 예전 jar로 뜨면 안 된다
  docker image inspect warpluck-test-backend >/dev/null 2>&1 || { echo "서버 이미지를 만들지 못했어요 (바탕 이미지를 못 받았어요)"; exit 1; }
  docker tag warpluck-test-backend warpluck-test-backend-base
  printf 'FROM warpluck-test-backend-base\nCOPY app.jar /app/app.jar\n' > "$STACK_TMP/Dockerfile.swap"
  DOCKER_BUILDKIT=0 docker build -q -t warpluck-test-backend -f "$STACK_TMP/Dockerfile.swap" "$STACK_TMP" >/dev/null 2>&1 || { echo "서버 이미지에 새 jar를 넣지 못했어요"; exit 1; }
  echo "바탕 이미지를 못 받아서, 전에 만든 이미지에 jar만 바꿔 넣었어요"
}
[ -d "$REPO/frontend/dist" ] || { echo "dist가 없어요: cd frontend && npm run build"; exit 1; }
rm -rf "$STACK_TMP/fe/dist" && cp -r "$REPO/frontend/dist" "$STACK_TMP/fe/dist"
cp "$REPO/frontend/nginx.conf" "$STACK_TMP/fe/nginx.conf" && cp "$HERE/fe/Dockerfile" "$STACK_TMP/fe/Dockerfile"
# 실제 이미지처럼 미리 압축한 파일을 같이 둔다 (html은 nginx가 주소를 끼워 넣어야 해서 압축하지 않는다)
(cd "$STACK_TMP/fe/dist" && find . -type f \( -name '*.js' -o -name '*.css' -o -name '*.json' -o -name '*.svg' \) -exec gzip -9 -k -f {} \;)
docker build -q -t warpluck-test-frontend "$STACK_TMP/fe" >/dev/null 2>&1 || DOCKER_BUILDKIT=0 docker build -q -t warpluck-test-frontend "$STACK_TMP/fe" >/dev/null 2>&1 || { echo "화면 이미지를 만들지 못했어요"; exit 1; }

# 도우미: 바깥 요청 전달기(백엔드 컨테이너 → 이 기계의 프록시), 가짜 디스코드 웹후크, 유튜브·넥슨·디스코드 로그인 흉내 서버
PROXY_PORT="$(echo "${HTTPS_PROXY:-}" | sed 's/.*://; s#/##g')"
pkill -f "$HERE/fwd.py"; pkill -f "$HERE/hook.py"; sleep 0.3
: > "$STACK_TMP/hook.jsonl"
[ -n "$PROXY_PORT" ] && (nohup python3 "$HERE/fwd.py" 172.17.0.1 40326 "$PROXY_PORT" > "$STACK_TMP/fwd.log" 2>&1 &)
(nohup python3 "$HERE/hook.py" 172.17.0.1 9009 "$STACK_TMP/hook.jsonl" > "$STACK_TMP/hook.log" 2>&1 &)
pgrep -f "$HERE/ytmock.py" >/dev/null || (nohup python3 "$HERE/ytmock.py" 172.17.0.1 9010 > "$STACK_TMP/ytmock.out" 2>&1 &)
pgrep -f "$HERE/nexonmock.py" >/dev/null || (nohup python3 "$HERE/nexonmock.py" 172.17.0.1 9011 > "$STACK_TMP/nexonmock.out" 2>&1 &)
pkill -f "$HERE/discordmock.py"; (nohup python3 "$HERE/discordmock.py" 172.17.0.1 9012 > "$STACK_TMP/discordmock.out" 2>&1 &)

if [ "${KEEP_DB:-}" = 1 ]; then docker compose -p wltest $FILES down 2>&1 | tail -1; else docker compose -p wltest $FILES down -v 2>&1 | tail -1; fi
docker compose -p wltest $FILES up -d 2>&1 | tail -3
for i in $(seq 1 60); do curl -sf -o /dev/null http://localhost:8000/api/games && break; sleep 1; done
curl -s -o /dev/null -w "fe %{http_code}\n" http://localhost:8000/
curl -s -o /dev/null -w "api %{http_code}\n" http://localhost:8000/api/games
