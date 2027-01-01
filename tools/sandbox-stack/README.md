# 테스트용 스택 (도커 이미지 빌드 없이)

저장소의 `docker compose up --build`는 도커 안에서 gradle·npm이 바깥에서 받아 와야 해서, 바깥 접속이 프록시로만 되는 곳(Claude Code의 클라우드 컨테이너 등)에서는 잘 안 돼요. 여기 것은 **밖에서 미리 만든 jar와 dist를 그대로 담아** 띄워요. 브라우저 테스트(`e2e/`)를 로컬에서 돌릴 때 써요.

```bash
cd backend && ./gradlew bootJar
cd ../frontend && npm run build
bash tools/sandbox-stack/up.sh tools/sandbox-stack/compose.ytmock.yml   # http://localhost:8000
cd e2e && node run.mjs http://localhost:8000 --mock-hoyo
bash tools/sandbox-stack/up.sh down
```

| 파일 | 하는 일 |
|---|---|
| `up.sh` | 이미지 두 개를 만들고 저장소의 `docker-compose.yml` 위에 `compose.test.yml`을 덮어 띄워요. `KEEP_DB=1`(DB 유지), `JAR=경로`(다른 버전의 jar) |
| `compose.test.yml` | 백엔드·프런트를 위 이미지로 바꾸고, 백엔드의 바깥 요청을 `172.17.0.1:40326`(전달기)으로, 디스코드 웹후크를 가짜 서버로 돌려요 |
| `compose.ytmock.yml` | 유튜브를 흉내 서버로 (방송 시작 시각을 읽는 흐름) |
| `compose.nexonmock.yml` | 넥슨 Open API를 흉내 서버로 (메이플스토리 소식 화면을 채워서 볼 때. 안 붙이면 그 화면은 "준비 중") |
| `compose.discordmock.yml` | 디스코드 로그인을 흉내 서버로 (로그인·내 계정 화면을 볼 때. 안 붙이면 로그인 단추가 보이지 않아요) |
| `compose.everymin.yml` | 디스코드 알림 확인을 1분마다 (알림이 실제로 나가는지 볼 때) |
| `fwd.py` | 도커 브리지에서 받은 연결을 이 기계의 프록시(`HTTPS_PROXY`)로 넘겨요 |
| `hook.py` | 가짜 디스코드 웹후크: 받은 본문을 `$STACK_TMP/hook.jsonl`에 남겨요 |
| `nexonmock.py` | 넥슨 Open API 흉내 서버: 공식 설명서의 모양대로 공지 목록 셋과 썬데이 공지 본문을 답해요(진짜 응답을 옮긴 것이 아니에요). `$STACK_TMP/nexon.off` 파일을 두면 500 |
| `discordmock.py` | 디스코드 로그인(OAuth2) 흉내 서버: 동의 화면 없이 바로 돌려보내요. 누구로 로그인할지는 흉내 서버 주소(`172.17.0.1`)의 `mockuser` 쿠키(`번호:사용자 이름:보이는 이름`, `cancel`, `badcode`)로 정하고, 없으면 정해 둔 한 사람이에요. `$STACK_TMP/discord.off` 파일을 두면 500 |
| `ytmock.py` | 유튜브 흉내 서버. 명조 라이브 탭 페이지(`wuwa_streams.html`)는 저장소에 넣지 않아서, 없으면 "못 받음"으로 답해요. 실버 팰리스 라이브 탭은 출시 프리뷰 방송 하나가 든 페이지를, 게시물 탭은 서버 테스트와 같은 페이지를 줘요(`$STACK_TMP/posts.html`을 두면 그 파일). `$STACK_TMP/feed-<채널 번호>.xml`을 두면 그 채널의 RSS 대신 그 파일을 줘요(새 영상 알림을 끝까지 볼 때) |

- 임시 파일은 `$STACK_TMP`(기본 `/tmp/warpluck-stack`)에 둬요. 저장소 안에는 아무것도 만들지 않아요.
- **예전 버전에서 올리기 확인**: 지금 배포된 커밋으로 jar를 따로 만들어 `JAR=그 jar bash up.sh` → 자료를 넣고 → `KEEP_DB=1 bash up.sh`(새 jar). DB 마이그레이션이 있는 변경은 이렇게 한 번 봐요.
- 진짜 디스코드 웹후크 주소나 다른 비밀 값은 여기에도 넣지 않아요.
