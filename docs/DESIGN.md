# 디자인 시안 (Figma)

워프럭의 색·글자·컴포넌트와 화면을 Figma 파일 하나에 정리했어요.

**Figma 파일: [WarpLuck 웹 디자인](https://www.figma.com/design/fY33KDOc9Yp48SvIRRrJBg/WarpLuck-%EC%9B%B9-%EB%94%94%EC%9E%90%EC%9D%B8)**

- `00 Foundations · Components`: 디자인 토큰(어둡게·밝게 테마, 게임 강조색, 글자 스타일)과 컴포넌트(버튼, 메뉴 탭, 꼬리표, 체크 항목, 리딤코드 줄, 휴대폰 머리글, PC 사이드바)
- `01 Phone (390)`: 휴대폰 화면 18가지 × 밝게·어둡게
- `02 PC (1280)`: PC 화면 18가지 × 밝게·어둡게

시안은 게임이 여덟 개이던 때의 화면이에요. 그 뒤에 더한 화면(메이플스토리, 실버 팰리스, 버전 재화, 내 계정 등)은 같은 토큰과 컴포넌트로 만들었고, 지금 모습은 [운영 중인 사이트](https://warpluck.whitekw.com)에서 볼 수 있어요.

## 디자인 원칙

- **어두운 화면이 기본**이고 밝은 화면은 OS 설정을 따라요(직접 바꿀 수도 있어요). 두 테마 모두 글자 대비를 맞췄어요.
- **강조색은 게임마다 하나**이고 링크·선택 표시·버튼에만 써요. 게임을 바꾸면 화면 전체의 강조색이 같이 바뀌어요.
- **운의 좋고 나쁨은 색만으로 알리지 않아요.** 색(`great`~`bad`)과 함께 글("평균 이하", "3.2회 늦게")을 같이 적어요.
- 모서리 2px, 선 1px 실선. 꾸밈보다 숫자가 먼저 읽히게 했어요.
- 휴대폰(390)은 머리글 한 줄 + 가로로 미는 메뉴, PC(1280)는 왼쪽 사이드바.

## 디자인 토큰

![디자인 토큰: 어둡게·밝게 테마 색, 게임 강조색, 글자 스타일](design/foundations.png)

토큰은 코드의 CSS 변수와 이름이 같아요(`frontend/src/styles.css`의 `--bg`, `--surface`, `--accent` 등).

## 컴포넌트

![컴포넌트: 버튼, 메뉴 탭, 꼬리표, 체크 항목, 리딤코드 줄, 휴대폰 머리글, PC 사이드바](design/components.png)

## PC 화면 (1280)

| 운 분석 결과 · 어둡게 | 리딤코드 · 밝게 |
| --- | --- |
| ![PC 운 분석 결과 시안](design/pc-luck-result-dark.png) | ![PC 리딤코드 시안](design/pc-codes-light.png) |
| **가챠 기록 · 어둡게** | **블루 아카이브 미래시 · 어둡게** |
| ![PC 가챠 기록 시안](design/pc-history-dark.png) | ![PC 블루 아카이브 미래시 시안](design/pc-bluearchive-schedule-dark.png) |

## 휴대폰 화면 (390)

| 운 분석 결과 · 어둡게 | 리딤코드 · 어둡게 | 일퀘 체크 · 밝게 | 블루 아카이브 미래시 · 밝게 |
| --- | --- | --- | --- |
| ![휴대폰 운 분석 결과 시안](design/phone-luck-result-dark.png) | ![휴대폰 리딤코드 시안](design/phone-codes-dark.png) | ![휴대폰 일퀘 체크 시안](design/phone-checklist-light.png) | ![휴대폰 블루 아카이브 미래시 시안](design/phone-bluearchive-schedule-light.png) |
