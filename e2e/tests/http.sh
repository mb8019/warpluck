#!/bin/bash
# 웹 서버(nginx) 응답 확인: 보안 헤더, 압축, 캐시, 내려받기, 숨겨야 할 경로.
# 쓰는 법: bash tests/http.sh <base>      (FAIL이 하나라도 있으면 1로 끝난다. INFO는 참고만)
B=${1:-http://localhost:8000}
B=${B%/}
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
FAILS=0
pass(){ echo "PASS $1"; }
fail(){ echo "FAIL $1"; FAILS=$((FAILS + 1)); }
H=$(curl -s -D - -o /dev/null "$B/")
for h in "x-content-type-options: nosniff" "referrer-policy: no-referrer" "x-frame-options: deny"; do echo "$H" | tr 'A-Z' 'a-z' | grep -q "$h" && pass "/ header $h" || fail "/ header $h"; done
for h in content-security-policy strict-transport-security permissions-policy; do echo "$H" | grep -i -q "^$h:" && pass "/ header $h" || fail "/ header $h"; done
echo "$H" | grep -i "^content-security-policy:" | grep -q -i "unsafe-eval\|script-src[^;]*unsafe-inline" && fail "CSP allows unsafe scripts" || pass "CSP has no unsafe script sources"
echo "$H" | grep -i "^server:" | sed 's/^/INFO /'
JS=$(curl -s "$B/" | grep -o '/assets/index-[^"]*\.js' | head -1)
CSS=$(curl -s "$B/" | grep -o '/assets/index-[^"]*\.css' | head -1)
for a in $JS $CSS; do
  R=$(curl -s -D - -o /dev/null -H 'Accept-Encoding: gzip' "$B$a")
  echo "$R" | grep -i -q "content-encoding: gzip" && pass "$a gzip" || fail "$a gzip"
  echo "$R" | grep -i "cache-control" | grep -q -i "immutable\|max-age=[0-9]\{6,\}" && pass "$a long cache" || fail "$a long cache ($(echo "$R" | grep -i cache-control | tr -d '\r'))"
done
R=$(curl -s -D - -o /dev/null "$B/")
echo "$R" | grep -i "cache-control" | grep -q -i "no-cache\|no-store\|max-age=0" && pass "index.html not cached long" || echo "INFO index cache: $(echo "$R" | grep -i -E 'cache-control|expires' | tr -d '\r' | tr '\n' ' ')"
API=$(curl -s -D - -o /dev/null -H 'Accept-Encoding: gzip' "$B/api/limbus/news")
echo "$API" | grep -i -q "content-encoding: gzip" && pass "api json gzip" || echo "INFO api gzip: $(echo "$API" | grep -i content-length | tr -d '\r')"
for s in get-gacha-url.ps1 get-gacha-url-hoyo.ps1; do
  R=$(curl -s -D - -o "$TMP/$s" "$B/$s")
  echo "$R" | grep -i -q 'content-disposition: attachment' && pass "$s attachment" || fail "$s attachment"
  head -c 3 "$TMP/$s" | od -An -tx1 | grep -q "ef bb bf" && echo "INFO $s has UTF-8 BOM" || echo "INFO $s no BOM"
done
code(){ curl -s -o /dev/null -w '%{http_code}' "$B$1"; }
[ "$(code /some/deep/path)" = "200" ] && pass "SPA fallback /some/deep/path -> 200" || echo "INFO /some/deep/path -> $(code /some/deep/path)"
for p in /.env /.git/config /actuator /actuator/env /actuator/health /api/actuator /h2-console /api/h2-console /swagger-ui.html /v3/api-docs /api/v3/api-docs /nginx.conf /api/../etc/passwd /icons/../../etc/passwd; do
  c=$(code "$p"); body=$(curl -s "$B$p" | head -c 200)
  if echo "$body" | grep -q -i -E "root:x|\[core\]|POSTGRES|\"propertySources\"|openapi|H2 Console"; then fail "$p exposes something ($c)"; else pass "$p not exposing ($c)"; fi
done
# 큰 요청·이상한 메서드
c=$(curl -s -o /dev/null -w '%{http_code}' -X TRACE "$B/"); [ "$c" != "200" ] && pass "TRACE refused ($c)" || fail "TRACE allowed"
c=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' --data-binary @<(head -c 3000000 /dev/zero | tr '\0' 'a') "$B/api/comment"); echo "INFO 3MB POST /api/comment -> $c"
c=$(curl -s -o /dev/null -w '%{http_code}' -H 'X-Forwarded-For: 1.2.3.4' "$B/api/games"); echo "INFO XFF spoof -> $c"
echo
echo "SUMMARY $FAILS failed"
[ "$FAILS" = 0 ]
