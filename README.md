# 워프럭 (WarpLuck)

붕괴: 스타레일 워프 기록으로 **내 5성 운이 전체 유저 중 상위 몇 %인지** 계산하고, AI(Claude)가 결과를 해설해 주는 비공식 팬 사이트입니다.

- 워프 기록 URL을 붙여넣거나, 다른 기록 사이트에서 내보낸 UIGF v4 / SRGF 파일을 올리면 분석해요.
- 게임이 없어도 **샘플로 체험** 탭에서 확률 모델로 만든 가상 기록을 바로 볼 수 있어요.
- 다른 유저 데이터를 모으지 않고도 **확률 모델로 전체 유저 분포를 정확히 계산**해요 (아래 계산 방식 참고).

## 구조

```
[유저 PC] get-warp-url.ps1 ── 게임 웹 캐시에서 워프 기록 URL 추출
     │ URL 붙여넣기
     ▼
[frontend] React + Vite ── nginx (정적 파일, /api 프록시)
     ▼
[backend] Spring Boot 4 (Java 21)
     ├─ warp      호요버스 API를 페이지 끝까지 읽기, JSON 가져오기, 샘플 기록 생성
     ├─ analysis  천장 횟수·픽업(50/50) 판정, 배너별·종합 리포트
     ├─ luck      확률 모델과 퍼센타일 계산 (이 프로젝트의 핵심)
     └─ ai        통계 JSON → Claude → 해설 문장 (캐시, IP별 요청 제한, 실패 시 기본 해설)
```

## 운 퍼센타일 계산 방식

### 확률 모델

| 배너 | 기본 확률 | 소프트 천장 | 천장 | 픽업 확률 |
|---|---|---|---|---|
| 캐릭터 이벤트 / 정규 | 0.6% | 74회부터 +6%p씩 | 90 | 50% |
| 광추 이벤트 | 0.8% | 66회부터 +7%p씩 | 80 | 75% |

기본 확률, 천장, 픽업 확률은 게임 공지 기준이에요. 소프트 천장 구간은 커뮤니티 통계로 추정된 값이에요.
이 모델로 계산한 평균 획득 횟수는 캐릭터 62.3회, 광추 53.4회예요. 공지된 종합 확률 1.6%, 1.87%와 일치하는 걸 테스트로 확인해요
(`LuckCalculatorTest.modelReproducesOfficialConsolidatedRates`).

### 지표

5성 k개를 총 S회 만에 얻었다면, 같은 개수의 5성을 얻은 무작위 유저 중 S회보다 적게 쓴 사람의 비율을 "상위 X%"로 보여줘요. 동점은 절반으로 셉니다.

1. 5성 하나를 n회 만에 얻을 확률 분포 `pmf[n]`을 확률 모델에서 바로 계산
2. 그 분포를 k번 합성곱해서 "5성 k개를 얻는 데 드는 총 횟수"의 분포를 계산
3. 분포에서 S회의 위치(누적 확률)가 퍼센타일

- **종합 운**은 배너마다 확률 구조가 달라서 평균을 단순 비교하지 않아요. 배너별 분포를 다시 합성곱해서 계산해요.
- **50/50**은 이항분포로 같은 방식(많이 이길수록 상위)으로 계산해요.
- 퍼센타일에는 S회 이하 구간만 필요해서 그 뒤는 잘라내요. 계산량이 `k × S × 90` 수준으로 묶이고, 잘라도 결과는 정확해요.
- 정확한 계산이 **몬테카를로 시뮬레이션 20만 회** 결과와 0.3%p 안에서 맞는지 테스트해요.

### 데이터 처리에서 신경 쓴 부분

- 게임 서버는 **최근 6개월** 기록만 줘요. 그래서 기록 첫 구간은 시작 천장 횟수를 몰라요. 기본값으로 첫 5성 이전 구간은 계산에서 빼고, 첫 픽업 판정은 "판정 불가"로 둬요. 계정이 6개월 이내라면 "첫 워프부터 기록이 다 있어요"를 체크하면 돼요.
- 픽뚫(상시 5성)은 시작 상태를 몰라도 확실해서 바로 셉니다. 확정 상태에서는 상시가 나올 수 없기 때문이에요.
- 아직 5성이 안 나온 **진행 중 구간**은 운 계산에서 빼요.
- 천장은 같은 종류 배너끼리 이어지므로 배너가 아니라 `gacha_type` 단위로 시간순 정렬(id 기준)해서 셉니다.
- 상시 5성 목록은 `application.yml`의 `warpluck.standard-five-stars`에 있어요. **게임 업데이트로 상시 풀이 바뀌면 갱신해야 해요.**

## AI 코멘트

- AI에게 확률을 계산시키지 않아요. 서버가 계산한 숫자(`LuckSummary`)만 넘기고 해설 문장만 받아요.
- 모델은 기본 `claude-opus-5-5`(effort `low`)예요. `WARPLUCK_AI_MODEL`로 바꿀 수 있어요. 비용을 줄이려면 `claude-haiku-5-5`를 쓰고 `WARPLUCK_AI_REFUSAL_FALLBACK=false`로 두세요.
- 같은 통계면 24시간 동안 결과를 저장해 두고 다시 호출하지 않아요. 새로 생성할 때만 IP당 분당 10회로 제한해요.
- API 키가 없거나 호출이 실패하면 규칙 기반 **기본 해설**로 대체해요. 그래서 키 없이도 로컬 실행과 데모가 돼요.

## 실행

### 로컬 개발

```bash
# 백엔드 (http://localhost:8080)
cd backend
ANTHROPIC_API_KEY=sk-ant-... ./gradlew bootRun   # 키 없이 실행하면 기본 해설

# 프론트엔드 (http://localhost:5173, /api는 8080으로 프록시)
cd frontend
npm install
npm run dev
```

### Docker Compose

```bash
cp .env.example .env   # ANTHROPIC_API_KEY 입력 (비워도 동작)
docker compose up --build
# http://localhost:8000
```

백엔드 포트는 밖으로 열지 않아요. nginx가 `X-Forwarded-For`를 실제 접속 IP로 덮어써서 IP 위조로 요청 제한을 우회할 수 없어요.

### 테스트

```bash
cd backend && ./gradlew test
cd frontend && npm run build   # 타입 체크 포함
```

GitHub Actions(`.github/workflows/ci.yml`)가 백엔드 테스트, 프론트 빌드, Docker 이미지 빌드를 돌려요.

## API

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/analyze` | `{ "url": "...", "fullHistory": false }` 워프 기록 URL로 분석 |
| POST | `/api/analyze/import` | multipart `file` (UIGF v4 / SRGF JSON), `?fullHistory=` |
| GET | `/api/demo?seed=` | 확률 모델로 만든 가상 기록 분석 |
| POST | `/api/comment` | 분석 결과의 `summary`로 AI 코멘트 생성 |

오류는 RFC 9457 `ProblemDetail`로 내려가고, `detail`에 사용자에게 보여줄 문장이 들어 있어요.

## 보안·개인정보

- 워프 기록 URL(authkey)은 저장하지도, 로그에 남기지도 않아요. 약 24시간 동안 기록을 **조회만** 할 수 있는 링크예요.
- 서버가 대신 요청을 보내므로 URL 호스트를 `hoyoverse.com`, `mihoyo.com`으로 제한하고 리다이렉트를 따라가지 않아요 (SSRF 방지).
- 기록 불러오기는 IP당 분당 5회로 제한해서 서버가 호요버스로 요청을 대량으로 보내는 데 악용되지 않게 해요.
- HoYoLAB 쿠키나 계정 비밀번호는 받지 않아요.

## 아직 확인하지 못한 것

- 실제 게임 계정으로 URL 추출 스크립트(`frontend/public/get-warp-url.ps1`)와 `/api/analyze` 흐름을 끝까지 돌려 보지 못했어요. 호요버스 API 호출은 응답 형식을 흉내 낸 모의 서버로만 테스트했어요.
- UIGF v4 / SRGF 가져오기는 `list` 항목 필드 기준으로 만들었어요. 공식 스키마 파일과는 아직 대조하지 않았어요.
- 콜라보 워프 등 새 배너 종류(`gacha_type`)는 아직 무시해요.

## 다음 단계

- PostgreSQL에 기록 누적 (6개월 제한 보완), 실측 분포 vs 이론 분포 비교 페이지
- 결과 공유 카드(OG 이미지), AI 코멘트 스트리밍
- AWS 배포(Terraform), Prometheus + Grafana 모니터링
- 원신·젠레스 존 제로 지원 (확률 모델만 추가)

---

비공식 팬 프로젝트이며 HoYoverse와 관련이 없어요.
