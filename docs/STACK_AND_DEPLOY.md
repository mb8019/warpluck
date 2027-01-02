# 워프럭 기술 스택과 서버 배포 안내

워프럭(WarpLuck)을 어떤 기술로 만들었는지와, 개인 서버(리눅스)에 올려서 여러 사람이 쓰게 할 때 해야 할 일을 정리했어요.
처음 보는 사람도 이 문서만 보고 서버에 올릴 수 있게 썼어요.

## 한눈에 보기

```
브라우저 ──HTTPS──▶ (서버의 HTTPS 프록시, 예: Caddy) ──▶ frontend: nginx (컨테이너, 80 → 호스트 8000)
                                                         ├─ 정적 파일: React 화면, 아이콘, 글꼴
                                                         └─ /api/* ──▶ backend: Spring Boot (컨테이너, 8080)
                                                                          ├─ db: PostgreSQL (컨테이너, 볼륨 warpluck_db-data)
                                                                          ├─ 호요버스 뽑기 기록 API (기록 URL로 직접 조회)
                                                                          ├─ Enka.Network (UID 공개 프로필)
                                                                          ├─ 리딤코드 목록 (커뮤니티 API·wuwa-today·명조 위키)
                                                                          ├─ 넥슨 포럼 (블루 아카이브 쿠폰 공지)·몰루로그 (미래시)
                                                                          ├─ puddle.farm (길티기어 전적)
                                                                          ├─ 디스코드 웹후크 (새 코드 알림, 설정했을 때만)
                                                                          └─ Anthropic API (AI 해설, 키가 있을 때만)
```

- 컨테이너는 세 개예요: `frontend`(nginx), `backend`(Java), `db`(PostgreSQL). `docker-compose.yml` 하나로 같이 떠요.
- 밖으로 열리는 포트는 `frontend`의 8000번 하나뿐이에요. 백엔드와 DB는 컨테이너 네트워크 안에서만 보여요.

## 기술 스택

### 백엔드 (`backend/`)

| 기술 | 버전 | 쓰는 곳 |
|---|---|---|
| Java (Eclipse Temurin) | 21 | 실행 환경. 가상 스레드(virtual threads)로 요청과 기록 받기 작업을 처리 |
| Spring Boot | 4.1.1 | 웹 서버(Tomcat 내장), REST API, 설정, 검증 |
| Spring Web MVC + RestClient | Spring 7 | API 컨트롤러, 호요버스·Enka 호출 |
| Spring JDBC (`JdbcClient`) | Spring 7 | UID 저장 기록 읽기·쓰기 (ORM 없이 SQL 직접) |
| Flyway | 12 | DB 스키마 마이그레이션 (`src/main/resources/db/migration/V1~V3`), 시작할 때 자동 적용 |
| PostgreSQL / H2 | 17 / 2.4 | 운영 DB / 로컬 개발·테스트용 메모리 DB (PostgreSQL 호환 모드) |
| Caffeine | 3.2 | 메모리 캐시: 분석 작업 결과(30분), UID 조회 결과, Enka 프로필(10분), AI 해설(24시간) |
| Jackson | 3 | JSON |
| Bean Validation (Hibernate Validator) | 9 | 요청 값 검증 |
| Spring Boot Actuator | 4.1 | `/actuator/health` (컨테이너 안에서만, nginx로는 열지 않음) |
| Anthropic Java SDK | 2.73 | AI 해설 (Claude). 키가 없으면 규칙 기반 기본 해설 |
| Gradle (wrapper) | 9.8 | 빌드 |
| JUnit 5, Mockito, MockMvc | | 테스트 (179개) |

패키지 구성 (`io.github.mb8019.warpluck`):

| 패키지 | 하는 일 |
|---|---|
| `api` | REST 컨트롤러, 게임 목록, 오류 응답(RFC 9457 ProblemDetail) |
| `gacha` | 기록 URL 검사(호스트 화이트리스트), 호요버스 API 페이지 넘기기, 명조 튜닝 기록 API, 파일(UIGF·SRGF) 가져오기, 체험용 가상 기록 |
| `game` | 게임·배너 카탈로그 (배너 코드, 천장, 확률 모델, 상시 풀) |
| `analysis` | 천장 횟수·픽업 판정(50/50), 배너별·종합 리포트, 가챠 기록 목록 |
| `luck` | 운 퍼센타일 계산 (천장 분포 합성곱, 종합 점수는 FFT 합성곱) |
| `job` | URL 불러오기를 백그라운드 작업으로 돌리고 진행 상황 제공 |
| `store` | UID로 저장한 기록 (PostgreSQL), 저장한 계정 분석 결과 캐시 |
| `profile` | Enka.Network 공개 프로필 |
| `codes` | 리딤코드 목록 (호요버스는 커뮤니티 API 두 곳, 명조는 wuwa-today 목록과 팬 위키를 30분마다 받음, 실패하면 예전 목록) |
| `bluearchive` | 블루 아카이브: 모집 스택 운 계산(직접 입력), 공식 공지에서 쿠폰 읽기(30분), 몰루로그 미래시(1시간) |
| `ggst` | 길티기어 -Strive- 닉네임 검색과 전적 (puddle.farm API, 5분 캐시, 서버 전체 분당 요청 상한) |
| `notify` | 새 리딤코드·쿠폰(나온 날)과 만료 하루 전 마감 임박 디스코드 알림 (게임별 메시지와 역할 멘션, 알린 코드는 DB에 적어 두어 다시 알리지 않음) |
| `ai` | AI 해설 생성과 캐시, 기본 해설 |
| `config` | 설정 값, 요청 제한(IP당 분당 횟수), 오류 메시지 |

### 프론트엔드 (`frontend/`)

| 기술 | 버전 | 쓰는 곳 |
|---|---|---|
| React | 19.3 | 화면 (함수 컴포넌트 + hooks, 라우터 라이브러리 없이 주소 `#게임/records`로 화면 전환) |
| TypeScript | 5.9 | 타입 검사 (`npm run build`가 함께 검사) |
| Vite | 8.3 | 개발 서버(`/api`는 8080으로 프록시)와 빌드 |
| CSS (직접 작성) | | CSS 변수로 밝은/어두운 화면, 반응형(사이드바 ↔ 위쪽 머리글), 외부 UI 라이브러리 없음 |
| WarpLuck Sans (Pretendard Variable 기반) | | 글꼴 (OFL). 굵기 400~920만 남겨 27% 줄이고 이름을 바꿈. 글자 범위별로 쪼갠 woff2라 쓰는 글자의 파일만 받음 |
| 아이콘 (webp 128px) | | 캐릭터·무기 그림. genshin-optimizer + StarRailRes + wuthering-waves-assets 자료를 `tools/icons/build_icons.py`(Python, Pillow)로 줄여 저장 |
| nginx | 1.29 | 빌드한 파일 제공, `/api` 프록시, gzip(미리 압축한 `.gz` 그대로 전송), 캐시 헤더, 보안 헤더 |

### 인프라·도구

| 기술 | 쓰는 곳 |
|---|---|
| Docker, Docker Compose v2 | 세 컨테이너 빌드·실행 (`docker-compose.yml`, 프로젝트 이름 `warpluck`) |
| GitHub Actions | `.github/workflows/ci.yml`: 백엔드 테스트, 프론트 빌드, Docker 이미지 빌드 |
| PowerShell 스크립트 | `tools/windows/warpluck.ps1`: Windows PC에서 한 번에 설치·업데이트·실행 (서버에는 필요 없음) |
| `get-gacha-url.ps1` | 게임 캐시(명조는 게임 로그)에서 기록 URL을 뽑는 사용자용 스크립트. 사이트의 명령이 매번 최신판을 받아 바로 실행 (nginx가 `no-cache`, `utf-8`로 제공) |
| Playwright, axe-core | 브라우저 E2E와 접근성 검사 (개발할 때 사용) |

## 주요 동작 방식

- **기록 받기:** 사용자가 붙여넣은 기록 URL(authkey)로 서버가 호요버스 API를 배너마다 페이지 단위로 읽어요(페이지 사이 0.3초). 오래 걸려서 백그라운드 작업으로 돌리고, 화면은 0.7초마다 진행 상황을 물어봐요. 명조는 튜닝 기록 링크의 값으로 쿠로 게임즈 기록 API(`gmserver-api.aki-game2.net`)에 배너 종류마다 한 번씩 물어봐요.
- **UID 저장:** 사용자가 고를 때만 저장해요. 다시 불러오면 새 기록만 이어 붙이고, 저장한 기록에 닿은 페이지에서 멈춰서 빨라요.
- **운 계산:** 배너마다 "같은 횟수를 뽑은 사람 중 상위 몇 %"를 확률 모델로 정확히 계산하고, 종합은 배너별 점수를 합성곱해서 구해요. 종합은 "전체"와 "상시 제외" 두 가지예요.
- **보안·개인정보:**
  - 기록 URL(authkey)은 저장하지도, 로그에 남기지도 않아요.
  - 서버가 대신 요청을 보내므로 URL 호스트를 `hoyoverse.com`, `mihoyo.com`으로 제한해요(SSRF 방지). 명조는 링크의 호스트로 요청하지 않고, 설정(`warpluck.kuro`)에 적힌 기록 API 주소로만 보내요.
  - nginx가 `X-Forwarded-For`를 실제 접속 IP로 덮어써서, 헤더를 위조해 요청 제한을 피할 수 없어요.

## 설정 (환경 변수)

`docker-compose.yml`과 같은 폴더의 `.env`에 써요 (`.env.example` 참고, `.env`는 커밋하지 않아요).

| 변수 | 기본값 | 설명 |
|---|---|---|
| `POSTGRES_PASSWORD` | (필수) | DB 비밀번호. 서버에서는 긴 무작위 값으로 (`openssl rand -base64 32`) |
| `WARPLUCK_PORT` | `8000` | 사이트 포트. 서버에서는 `127.0.0.1:8000` (HTTPS 프록시만 들어오게) |
| `ANTHROPIC_API_KEY` | 비움 | AI 해설용 키. 비우면 기본 해설 (비용 없음) |
| `WARPLUCK_AI_MODEL` | `.env.example`의 값 | AI 해설 모델 |
| `WARPLUCK_AI_REFUSAL_FALLBACK` | `true` | 거절 폴백을 지원하지 않는 모델을 쓰면 `false` (`.env.example` 설명 참고) |
| `WARPLUCK_ENKA_ENABLED` | `true` | UID 조회 때 Enka 공개 프로필을 쓸지 |
| `WARPLUCK_DISCORD_WEBHOOK_URL` | 비움 | 새 리딤코드·쿠폰과 마감 임박을 알릴 디스코드 웹후크 주소 (비밀값, 비우면 알림 없음) |
| `WARPLUCK_DISCORD_ROLES` | 비움 | 게임별로 부를 디스코드 역할 번호 (예: `wuwa=123…,bluearchive=456…,limbus=789…,eternalreturn=012…,silverpalace=345…,trickcal=678…,lostark=901…`, 비우면 아무도 부르지 않음) |
| `WARPLUCK_SITE_URL` | 비움 | 알림의 게임 이름에 걸 사이트 주소 (예: `https://warpluck.example.com`). 디스코드 로그인의 돌아올 주소도 이 값으로 만들어요 |
| `WARPLUCK_NOTIFY_CRON` | `0 0/30 9-23 * * *` | 확인 시각 (초 분 시 일 월 요일, 한국 시간). 기본은 오전 9시~밤 11시 30분마다, 실제 확인은 5분 뒤 |
| `WARPLUCK_NOTIFY_ETERNALRETURN_CRON` | `0 0/10 9-23 * * *` | 이터널 리턴 쿠폰만 그 사이에도 따로 확인하는 시각. 기본은 오전 9시~밤 11시 10분마다 (비우면 위 시각에만 확인) |
| `WARPLUCK_CHARACTER_REVEALS_ENABLED` | `true` | 새 캐릭터 공개(버전 초·말 다음 버전 캐릭터 예고)를 같은 웹후크로 알릴지. 원신·스타레일·젠레스는 HoYoLAB 공식 소식, 명조는 한국 공식 유튜브, 실버 팰리스는 공식 유튜브 영어 채널의 캐릭터 PV(키 필요 없음), 역할은 게임별 (웹후크가 있어야 켜짐) |
| `WARPLUCK_LIMBUS_VIDEOS_ENABLED` | `true` | 림버스 컴퍼니 새 유튜브 영상을 같은 웹후크로 알릴지 (웹후크가 있어야 켜짐) |
| `WARPLUCK_LIMBUS_VIDEOS_CRON` | `0 */10 9-23 * * *` | 유튜브 영상 확인 시각. 기본은 오전 9시~밤 11시 10분마다 |
| `WARPLUCK_YOUTUBE_API_KEY` | (비어 있음) | YouTube Data API v3 키 (무료, 비밀값). 넣으면 영상 목록을 공식 API로 받고, 없거나 실패하면 RSS로 받아요. RSS는 몇 시간씩 404를 주기도 해서 권장해요 (README 참고) |
| `WARPLUCK_LIMBUS_ENABLED` | `true` | 림버스 컴퍼니 소식 화면(스팀 공지·공식 유튜브를 30분마다 받아 둠) |
| `WARPLUCK_NEXON_API_KEY` | (비어 있음) | 넥슨 Open API 키 (무료, 비밀값. openapi.nexon.com에서 메이플스토리로 발급). 넣으면 메이플스토리 소식 화면(썬데이 메이플·이벤트·점검)이 켜지고, 없으면 그 화면만 "준비 중"으로 보여요 |
| `WARPLUCK_DISCORD_CLIENT_ID` | (비어 있음) | 디스코드로 로그인: 디스코드 개발자 포털에서 만든 앱의 Client ID. 비밀값과 둘 다 있어야 켜지고, 없으면 로그인 단추가 보이지 않아요 |
| `WARPLUCK_DISCORD_CLIENT_SECRET` | (비어 있음) | 그 앱의 Client Secret (비밀값). 앱의 OAuth2 → Redirects에 `사이트 주소/api/auth/discord/callback`을 넣어야 해요. 사이트 주소는 `WARPLUCK_SITE_URL`(비우면 접속한 주소) |
| `WARPLUCK_MAPLESTORY_ENABLED` | `true` | 메이플스토리 소식 화면 (끄면 넥슨에 묻지 않아요) |
| `WARPLUCK_WALPURGIS_ALERTS_ENABLED` | `true` | 새 발푸르기스의 밤 공지를 같은 웹후크로 한 번 알릴지 |
| `WARPLUCK_ETERNALRETURN_ENABLED` | `true` | 이터널 리턴 쿠폰(님블뉴런 스팀 공지 한국어판을 5분마다 읽음, 새 쿠폰·마감 전날은 같은 웹후크로 알림). 특별방송은 `WARPLUCK_BROADCASTS_ENABLED`를 따라요 |
| `WARPLUCK_SILVERPALACE_ENABLED` | `true` | 실버 팰리스 리딤코드(공식 공지로 확인해 설정에 넣어 둔 목록. 바깥에 묻지 않음, 새 코드·마감 전날은 같은 웹후크로 알림) |
| `WARPLUCK_SILVERPALACE_REWARDS_ENABLED` | `true` | 실버 팰리스 보상 소식(공식 유튜브 채널의 게시물 탭을 30분마다 읽음, 키 필요 없음, `www.youtube.com`에 나갈 수 있어야 해요) |
| `WARPLUCK_SILVERPALACE_REWARD_ALERTS_ENABLED` | `true` | 새 보상 글과 마감 하루 전을 같은 웹후크로 알릴지 (웹후크가 있어야 켜짐, `silverpalace` 역할) |
| `WARPLUCK_LOSTARK_ENABLED` | `true` | 로스트아크 소식(공식 홈페이지의 이벤트·점검·공지 목록을 30분마다 읽음, 키 필요 없음, `lostark.game.onstove.com`에 나갈 수 있어야 함) |
| `WARPLUCK_TRICKCAL_ENABLED` | `true` | 트릭컬 리바이브 쿠폰(공식 유튜브 채널의 게시물 탭을 30분마다 읽음, 키 필요 없음, `www.youtube.com`에 나갈 수 있어야 함. 새 쿠폰·마감 전날은 같은 웹후크로 알림, `trickcal` 역할) |
| `WARPLUCK_LIMBUS_REWARDS_ENABLED` | `true` | 림버스 컴퍼니 게임 내 우편 보상(스팀 공지 한국어판을 30분마다 읽음, `store.steampowered.com`에 나갈 수 있어야 해요) |
| `WARPLUCK_LIMBUS_REWARD_ALERTS_ENABLED` | `true` | 새 우편 보상과 마감 하루 전을 같은 웹후크로 알릴지 (웹후크가 있어야 켜짐) |
| `WARPLUCK_BROADCASTS_ENABLED` | `true` | 게임별 특별방송 화면(HoYoLAB 공식 소식·블아 한섭 공식 커뮤니티·일섭 공식 사이트 페스 방송과 각 게임 공식 유튜브에 예약된 방송 라이브를 30분마다 받아 둠) |
| `WARPLUCK_BROADCAST_ALERTS_ENABLED` | `true` | 특별방송이 시작되면 같은 웹후크로 그 게임 역할을 불러 한 번 알릴지 |
| `WARPLUCK_GGST_NEWS_ENABLED` | `true` | 길티기어 새소식 화면(아크 시스템 웍스 스팀 공식 공지를 30분마다 받아 둠) |
| `WARPLUCK_ENDGAME_ENABLED` | `true` | 스타레일 고난이도 콘텐츠 기수 일정(HoYoLAB 공식 버전 업데이트 공지·점검 예고를 6시간마다 읽음, 일퀘 체크 초기화에 씀). 끄면 2주 기준일로 비우고, 이상 중재는 비우지 않아요 |
| `WARPLUCK_WUWA_INCOME_ENABLED` | `true` | 명조 버전 재화(공식 사이트 공지의 버전 업데이트 내용 안내를 6시간마다 읽음). 끄면 그 화면만 안내가 나와요 |
| `WARPLUCK_GENSHIN_INCOME_ENABLED` | `true` | 원신 버전 재화(HoYoLAB 공식 공지의 버전 업데이트 안내를 6시간마다 읽음). 끄면 그 화면만 안내가 나와요 |
| `WARPLUCK_ZZZ_INCOME_ENABLED` | `true` | 젠레스 버전 재화(HoYoLAB 공식 공지의 버전 업데이트 공지를 6시간마다 읽음). 끄면 그 화면만 안내가 나와요 |
| `WARPLUCK_ENDGAME_ALERTS_ENABLED` | `true` | 스타레일 고난이도 콘텐츠 기수가 끝나기 하루 전에 같은 웹후크로 한 번 알릴지 (웹후크가 있어야 켜짐, 역할은 `starrail=…`) |
| `WARPLUCK_FEED_ALERTS_ENABLED` | `true` | 받아 두는 목록을 오래 못 받으면 디스코드로 한 번 알리고, 다시 받기 시작하면 알릴지 (역할은 부르지 않음, 상태는 `GET /api/status`) |
| `WARPLUCK_FEED_ALERTS_AFTER` | `12h` | 이만큼 넘게 못 받으면 알려요 |
| `WARPLUCK_ADMIN_WEBHOOK_URL` | (없음) | 위 알림만 보낼 다른 채널의 웹후크 주소(비밀값). 비우면 `WARPLUCK_DISCORD_WEBHOOK_URL`로 보내요 |
| `WARPLUCK_PICKUP_ALERTS_ENABLED` | `true` | 블루 아카이브 모집(한국 공지로 확정된 픽업)이 시작할 때와 끝나기 하루 전에 같은 웹후크로 알릴지 (역할은 `bluearchive=…`, `mollulog.net`에 나갈 수 있어야 해요) |
| `WARPLUCK_RAID_ALERTS_ENABLED` | `true` | 블루 아카이브 총력전·대결전(한국 공지로 확정된 회차)이 시작할 때와 끝나기 하루 전에 같은 웹후크로 알릴지 (역할은 `bluearchive=…`, 일정은 모집과 같은 몰루로그 미래시) |

그 밖의 값은 `backend/src/main/resources/application.yml`의 `warpluck.*`이고, 환경 변수로 바꿀 수 있어요 (예: `warpluck.hoyo.page-delay` → `WARPLUCK_HOYO_PAGE_DELAY`). 바꾸려면 `docker-compose.override.yml`(아래 5번)의 `backend.environment`에 더하면 돼요.

| 값 | 기본 | 뜻 |
|---|---|---|
| `warpluck.hoyo.requests-per-minute` | 10 | IP당 분당 URL 불러오기 횟수 (세 게임 한 번에 불러오기는 3번으로 센다) |
| `warpluck.hoyo.page-delay` | 300ms | 호요버스 페이지 사이 간격 (너무 줄이면 호요버스가 막아요) |
| `warpluck.ai.requests-per-minute` | 10 | IP당 분당 AI 해설 새로 만들기 횟수 |
| (코드 고정) | 30 / 10 | IP당 분당 UID 조회 / 파일 가져오기 횟수 |
| (코드 고정) | 60 | IP당 분당 블루 아카이브 운 계산 횟수 (입력을 고칠 때마다 다시 계산해서 넉넉히) |
| `warpluck.bluearchive.enabled` | true | 블루 아카이브 쿠폰·미래시를 받을지 (`WARPLUCK_BLUEARCHIVE_ENABLED`). 서버가 `forum.nexon.com`·`mollulog.net`에 나갈 수 있어야 해요 |
| `warpluck.ggst.enabled` | true | 길티기어 전적 검색을 켤지 (`WARPLUCK_GGST_ENABLED`). 서버가 `puddle.farm`에 나갈 수 있어야 해요 |
| `warpluck.ggst.upstream-per-minute` | 120 | puddle.farm에 보내는 서버 전체 분당 요청 상한 (IP당 검색·조회는 분당 30번, 코드 고정) |

## 친구 서버에 배포하기

### 1. 준비물

- 리눅스 서버 (Ubuntu 22.04/24.04 등), 메모리 **2GB 이상** 권장 (Java 백엔드 + PostgreSQL + nginx)
- Docker Engine과 Docker Compose v2 (`docker compose version`이 되어야 해요)
- 도메인 하나 (HTTPS용, 예: `warpluck.example.com`의 A 레코드를 서버 IP로)

### 2. 코드 받기 (비공개 저장소)

저장소가 비공개라서 서버가 GitHub에 로그인해야 해요. 서버 전용 **읽기 전용 Deploy key**를 권해요.

```bash
ssh-keygen -t ed25519 -f ~/.ssh/warpluck_deploy -N ""
cat ~/.ssh/warpluck_deploy.pub
# 위 공개 키를 GitHub 저장소 Settings → Deploy keys → Add deploy key 에 붙여넣기 (Allow write access는 끄기)
GIT_SSH_COMMAND="ssh -i ~/.ssh/warpluck_deploy" git clone git@github.com:mb8019/devops.git warpluck
cd warpluck
git config core.sshCommand "ssh -i ~/.ssh/warpluck_deploy"
```

서버용 설정은 모두 **커밋하지 않는 파일**(`.env`, `docker-compose.override.yml`)에 넣어요. 저장소 파일(`docker-compose.yml`, `nginx.conf`)은 고치지 않아요. 그래야 나중에 `git pull`로 업데이트할 때 충돌이 나지 않아요.

### 3. 설정 파일 (`.env`)

```bash
cp .env.example .env
# POSTGRES_PASSWORD= 뒤에 긴 무작위 값을 넣는다 (한 번 정하면 바꾸지 않기: 바꾸면 기존 DB에 못 들어가요)
sed -i "s|^POSTGRES_PASSWORD=.*|POSTGRES_PASSWORD=$(openssl rand -base64 32 | tr -d '/+=')|" .env
```

### 4. 8000번 포트를 서버 안에서만 열기

HTTPS 없이 밖에서 바로 접속하면 기록 URL(authkey)이 그대로 오가요. 그래서 8000번은 서버 안(HTTPS 프록시)에서만 들어오게 해요.

```bash
sed -i "s|^WARPLUCK_PORT=.*|WARPLUCK_PORT=127.0.0.1:8000|" .env
```

HTTPS 프록시가 **다른 기계**에 있으면(예: 친구의 Nginx Proxy Manager가 VM으로 보낼 때) 그 기계가 들어올 수 있게 8000번을 열어요. 프록시는 `http://<서버 IP>:8000`으로 보내면 돼요.

```bash
sed -i "s|^WARPLUCK_PORT=.*|WARPLUCK_PORT=8000|" .env
```

이때도 공유기에서 8000번을 인터넷에 바로 열지는 마세요. 인터넷에서는 HTTPS 프록시(443)로만 들어오게 해요.

### 5. 실제 접속 IP 전달 (`docker-compose.override.yml`)

앞에 HTTPS 프록시를 두면, 그대로 두었을 때 모든 사용자가 프록시 IP 하나로 보여요. 그러면 요청 제한(IP당 분당 횟수)을 모두가 같이 써서 금방 막혀요.
저장소에 있는 예시를 복사하면 nginx가 `deploy/nginx-realip.conf`를 읽어서 프록시가 알려 준 실제 IP를 써요:

```bash
cp deploy/docker-compose.override.example.yml docker-compose.override.yml
```

- `docker compose`는 `docker-compose.override.yml`을 `docker-compose.yml`과 함께 자동으로 읽어요.
- `deploy/nginx-realip.conf`는 사설 대역에서 온 `X-Forwarded-For`만 믿어요.
  - Docker 네트워크(`172.16.0.0/12`)와 `127.0.0.1`: 같은 서버의 프록시가 `127.0.0.1:8000`으로 보내면 nginx에는 Docker 게이트웨이 IP로 보이거든요.
  - 같은 네트워크(`10.0.0.0/8`, `192.168.0.0/16`)와 Tailscale 같은 사설 VPN(`100.64.0.0/10`): 다른 기계의 프록시가 보낼 때예요.
- 인터넷에서 바로 온 요청은 공인 IP라서 이 헤더로 IP를 속일 수 없어요. 그래도 8000번은 인터넷에 열지 말고 프록시만 거치게 해요.
- 이 파일이 바뀐 업데이트 뒤에는 `docker compose restart frontend`로 nginx가 다시 읽게 해요.
- 백엔드 설정(환경 변수)이나 메모리 제한도 이 파일에 더하면 돼요 (10번 참고).

### 6. 실행

```bash
docker compose up -d --build     # 처음에는 5~10분 (Gradle·npm 의존성 받기)
docker compose ps                # 세 컨테이너가 Up이고, frontend 포트가 127.0.0.1:8000->80인지
curl -s 127.0.0.1:8000/api/games | head -c 100   # JSON이 나오면 정상
```

### 7. HTTPS (Caddy 예시)

Caddy는 인증서(Let's Encrypt)를 자동으로 받아요. 서버에 Caddy를 설치하고(`apt install caddy`), `/etc/caddy/Caddyfile`을 이렇게 써요:

```
warpluck.example.com {
    encode zstd gzip
    reverse_proxy 127.0.0.1:8000
}
```

```bash
sudo systemctl reload caddy
```

방화벽은 80, 443만 열면 돼요 (8000은 열지 않아요). nginx·Traefik 등 다른 프록시를 써도 되고, `X-Forwarded-For`를 붙여서 `127.0.0.1:8000`으로 보내기만 하면 돼요.

3~7번을 그대로 따라 해서 시험해 봤어요 (Caddy 2.11 → 워프럭):

- 8000번은 서버 밖에서 접속되지 않아요.
- 같은 IP는 31번째 UID 조회에서 429로 막히고, 다른 IP는 따로 세요.
- 사용자가 `X-Forwarded-For`, `X-Real-IP`, `Forwarded`를 위조해 보내도 무시돼요.
- gzip 압축, 캐시 헤더, 보안 헤더는 프록시를 거쳐도 그대로예요.

### 8. 업데이트

```bash
cd warpluck
git pull                         # .env와 docker-compose.override.yml은 커밋하지 않는 파일이라 부딪히지 않아요
docker compose up -d --build
```

- 바뀐 부분만 다시 빌드해요. 백엔드 코드가 바뀌면 1~2분 걸려요.
- DB 스키마 변경은 백엔드가 시작할 때 Flyway가 자동으로 적용해요.
- 화면 파일(index.html)은 매번 새 버전인지 확인하도록 해 뒀어요. 그래서 업데이트 직후에도 사용자가 옛 화면에 갇히지 않아요. JS·CSS는 파일 이름에 해시가 붙어서 1년 동안 캐시해요.

#### 자동 업데이트 (권장)

main에 PR이 합쳐지면 서버가 5분 안에 스스로 받아서 다시 빌드해요. 서버에서 한 번만 등록하면 돼요.

```bash
cd warpluck
git fetch                        # 비밀번호를 묻지 않고 끝나야 해요 (2번처럼 deploy key로 받았으면 돼요)
./deploy/auto-update.sh          # 한 번 직접 돌려 보기: "업데이트 완료"가 나오면 정상
(crontab -l 2>/dev/null; echo "*/5 * * * * $PWD/deploy/auto-update.sh >> $HOME/warpluck-update.log 2>&1") | crontab -
crontab -l                       # 위 줄이 들어갔는지 확인
```

- **기록:** `~/warpluck-update.log`에 남아요 (`tail -f ~/warpluck-update.log`). 바뀐 게 없을 때는 아무것도 남기지 않아요.
- **빌드 실패:** 지금 돌던 버전이 그대로 돌아요. 같은 커밋은 3번까지 다시 시도해요.
- **새 버전이 안 뜰 때:** 3분 안에 정상으로 뜨지 않으면 직전 버전으로 자동으로 되돌리고 로그에 남겨요. 그 커밋은 다시 시도하지 않고 다음 커밋을 기다려요.
- **스크립트가 바뀐 업데이트:** 이 스크립트 자체가 바뀐 커밋을 받으면 새 스크립트로 이어서 해요 (로그에 "새 스크립트로 이어서 해요").
- **정상 확인 방법:** 컨테이너 안에서 `127.0.0.1`로 백엔드 health와 nginx 첫 화면을 물어봐요. 예전에는 `localhost`로 물어서, IPv6를 켠 Docker(예: Ubuntu 26.04의 docker.io)에서는 사이트가 멀쩡해도 늘 실패로 봤어요. 그때 실패로 남은 커밋은 `git pull`, `rm -f ~/.local/state/warpluck/failed` 후 스크립트를 한 번 돌리면 다시 시도해요.
- **서버에서 고친 파일:** 저장소 파일을 서버에서 직접 고쳐 두었으면 덮어쓰지 않고 멈춰요. 서버 설정은 `.env`와 `docker-compose.override.yml`에만 넣어 주세요.
- **설정 예시 변경:** `.env.example`이나 override 예시가 바뀐 업데이트면 확인하라는 줄을 로그에 남겨요.
- **계정:** cron은 저장소를 받은 계정으로 등록해요. 그 계정은 `docker` 명령을 쓸 수 있어야 해요 (`docker` 그룹).
- **끄기·다시 빌드:** 끄려면 `crontab -e`에서 그 줄을 지워요. 같은 버전을 다시 빌드하려면 `rm ~/.local/state/warpluck/deployed` 후 스크립트를 실행해요.

### 9. 백업과 복구

UID로 저장한 기록은 Docker 볼륨 `warpluck_db-data`에 있어요.

```bash
# 백업 (매일 cron으로 돌리기를 권해요). --clean --if-exists: 복구할 때 있던 표를 먼저 지우고 백업 내용으로 바꾼다
docker compose exec -T db pg_dump --clean --if-exists -U warpluck warpluck | gzip > backup-$(date +%F).sql.gz

# 복구: 백엔드를 잠깐 멈추고 넣은 뒤 다시 켠다
docker compose stop backend
gunzip -c backup-YYYY-MM-DD.sql.gz | docker compose exec -T db psql -q -U warpluck -d warpluck -v ON_ERROR_STOP=1
docker compose start backend
```

- 두 경우 모두 시험해 봤어요. 같은 서버를 백업 시점으로 되돌릴 때와, 새 서버(빈 볼륨으로 처음 켠 상태)로 옮길 때예요.
- 새 서버로 옮길 때는 6번까지 마친 뒤 복구하면 돼요. `.env`의 `POSTGRES_PASSWORD`는 새로 정해도 괜찮아요.
- `docker compose down -v`는 볼륨까지 지우니 쓰지 마세요. 그냥 끌 때는 `docker compose down`이에요.

#### 저장한 UID가 사라진 것 같을 때

저장한 UID는 PostgreSQL 볼륨(`warpluck_db-data`)에 있어서 백엔드·DB를 다시 켜거나, 컨테이너를 다시 만들거나(`docker compose down` → `up`, 자동 업데이트), 기계를 다시 켜도 남아요. 볼륨을 지우는 `docker compose down -v`만 지워요.
백엔드는 켜질 때마다 저장된 UID 수를 로그에 남겨요: `saved uids: genshin 3, starrail 2 (postgresql)`.

```bash
cd ~/warpluck
docker compose logs backend | grep "saved uids" | tail -5        # 켤 때마다 남은 UID 수 (postgresql이어야 해요)
docker volume inspect warpluck_db-data --format '볼륨 만든 때: {{.CreatedAt}}'
docker compose exec -T db psql -U warpluck -d warpluck -c "select game, count(*) from player group by game;"
# 날짜별 백업에 들어 있던 UID 수 (언제부터 비었는지)
for f in ~/warpluck-backups/warpluck-*.sql.gz; do printf '%s  저장된 UID %s개\n' "$(basename "$f")" "$(gunzip -c "$f" | awk '/^COPY public.player /{f=1;next} /^\\\./{f=0} f' | wc -l)"; done
```

- 로그에 `(h2-memory)`와 경고가 나오면 백엔드가 PostgreSQL이 아닌 메모리에 저장하고 있어요(`SPRING_DATASOURCE_URL`이 빠짐). 이 저장소의 `docker-compose.yml`로 켜면 자동으로 들어가요.
- 볼륨 만든 때가 최근이면 볼륨이 새로 만들어진 거예요. 위 복구 명령으로 그 전 날짜 백업을 넣으면 돼요.
- 다른 서버(예: 예전 서버)에 저장한 UID는 그 서버 DB에만 있어요. 아래 "다른 서버에서 UID 기록만 옮겨 오기"로 옮겨요.

#### 매일 자동 백업 (권장)

`deploy/backup.sh`가 위 백업 명령을 돌려서 `~/warpluck-backups/warpluck-YYYY-MM-DD.sql.gz`를 만들고, 최근 14개만 남겨요.

```bash
cd warpluck
./deploy/backup.sh               # 한 번 직접 돌려 보기: "백업 완료"가 나오면 정상
# 매일 새벽 4시 17분(한국 시간)에 돌린다. 서버 시간대가 UTC면 19시 17분이다 (date 로 확인)
(crontab -l 2>/dev/null; echo "17 19 * * * $PWD/deploy/backup.sh >> $HOME/warpluck-backup.log 2>&1") | crontab -
```

- 덤프가 끝까지 만들어졌는지 확인한 뒤에만 그날 파일을 바꿔요. 실패하면 예전 백업은 그대로 두고 `~/warpluck-backup.log`에 남겨요.
- 저장한 UID 기록이 들어 있어서 백업 폴더와 파일은 그 계정만 읽을 수 있어요.
- 보관 개수는 `WARPLUCK_BACKUP_KEEP`, 폴더는 `WARPLUCK_BACKUP_DIR`로 바꿔요.
- 같은 서버 안에만 있으면 서버 디스크가 망가질 때 같이 사라져요. 가끔 다른 컴퓨터로 복사해 두면 더 안전해요 (`scp 계정@서버:~/warpluck-backups/warpluck-YYYY-MM-DD.sql.gz .`).

#### 다른 서버에서 UID 기록만 옮겨 오기

이미 돌고 있는 새 서버로 예전 서버(예: NAS)의 저장 기록을 합칠 때예요. 계정(`player`)과 기록(`gacha_record`)만 옮기고, 디스코드 알림 기록은 옮기지 않아요. 알림 기록까지 덮어쓰면 새 서버가 이미 보낸 코드를 다시 보내요.

```bash
# 예전 서버: db 컨테이너 이름은 docker ps 로 확인 (예: warpluck-db-1)
docker exec warpluck-db-1 pg_dump --data-only --inserts --rows-per-insert=500 --on-conflict-do-nothing \
  -t player -t gacha_record -U warpluck warpluck | gzip > warpluck-uids.sql.gz

# 새 서버: 파일을 옮겨 온 뒤 한 번에(-1) 넣는다
gunzip -c warpluck-uids.sql.gz | docker compose exec -T db psql -q -1 -U warpluck -d warpluck -v ON_ERROR_STOP=1
```

- 같은 계정이 양쪽에 있으면 새 서버의 계정 정보가 남고, 새 서버에 없는 예전 기록만 더해져요.
- 두 번 넣어도 같은 기록이 겹치지 않아요.

### 10. 상태 확인과 로그

```bash
docker compose logs -f backend                                  # 백엔드 로그 (authkey는 로그에 남지 않아요)
docker compose exec backend curl -s localhost:8080/actuator/health   # {"status":"UP"...}이면 정상
docker stats                                                    # 메모리 사용량
```

- 평소 메모리는 백엔드 300MB, DB 50MB, nginx 10MB쯤이에요.
- 메모리가 2GB인 서버라면 백엔드에 상한을 두는 게 좋아요. `docker-compose.override.yml` 예시의 `mem_limit: 1g` 줄 주석을 풀면 돼요.
  - 자바는 컨테이너 메모리의 75%까지 써요(`-XX:MaxRAMPercentage=75`).
  - 1만 4천 건짜리 계정 6개를 동시에 분석해도 768MB 힙 안에서 끝났어요.
- 백엔드 이미지는 실행 jar를 의존성(`lib`, 약 77MB)과 앱 jar로 풀어 따로 층을 만들고, 이미지를 만들 때 한 번 띄워 본 클래스 목록(CDS, `app.jsa`)을 함께 넣어요.
  - 시작 시간이 약 절반이에요 (Docker·PostgreSQL 기준 3.8초 → 1.9초). 업데이트 중 사이트가 멈추는 시간이 그만큼 짧아요.
  - 의존성이 그대로인 업데이트는 서버가 앱 jar와 CDS 층(압축 약 20MB)만 받아요. 예전에는 실행 jar 전체(압축 약 69MB)를 매번 받았어요.

### 11. 공개 전에 정할 것

- **UID 조회 공개 범위:** UID를 아는 사람은 누구나 그 UID로 저장된 분석 결과를 볼 수 있어요 (화면에 안내돼요). 친구끼리만 쓸 거라면 Caddy의 `basicauth`로 사이트 전체에 비밀번호를 걸 수 있어요.
- **AI 해설 비용:** `ANTHROPIC_API_KEY`를 넣으면 해설을 새로 만들 때마다 비용이 나와요. 같은 통계는 24시간 동안 다시 부르지 않고, IP당 분당 10회로 제한돼요.
- **호요버스 요청량:** 사용자가 많아지면 서버 IP 하나로 호요버스에 요청이 몰려요. 동시에 기록을 받는 작업은 최대 32개이고, 넘치면 "잠시 후 다시" 안내가 나가요.

## 저장소 구조

```
backend/            Spring Boot 백엔드 (Dockerfile 포함)
frontend/           React 화면 + nginx 설정 (Dockerfile 포함)
  public/icons/     캐릭터·무기 아이콘 (webp) 과 이름표 index.json
  public/get-gacha-url.ps1  기록 URL 추출 스크립트 (사용자용)
tools/icons/        아이콘 만드는 스크립트 (Python)
tools/windows/      Windows PC 한 번에 실행 스크립트
deploy/             서버용 설정 예시 (docker-compose.override 예시, nginx 실제 IP 설정), 자동 업데이트 스크립트
docs/               이 문서
docker-compose.yml  세 컨테이너 구성
.env.example        설정 예시
```

더 자세한 계산 방식, API 목록, 개발 방법은 [README](../README.md)에 있어요.
