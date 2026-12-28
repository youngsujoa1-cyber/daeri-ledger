# 대리장부 v1.1.47 (88) — 홈 이벤트 배너 실시간 내 순위·순위 보기 (2026-12-28)

`v1.1.46 (87)` 의 홈 이벤트 배너 위에 사용자 피드백을 반영한 버전입니다.
기존 파싱·정산·DB(v11·투폰 묶기) 로직은 한 줄도 바꾸지 않았고, **새 권한은 0개**(v1.1.46 APK와 권한 목록 동일)입니다.

## 1. 홈 이벤트 배너 — 2줄째 실시간 내 순위 + `순위 보기` (v1.1.47)

- 배너를 2줄 구조로 정리 (높이는 약 73dp — 제목이 한 줄로 들어가 v1.1.46 2줄 제목 배너와 비슷한 높이)
  - **1줄(본문, 탭 → `ReferralActivity`)**: `[이벤트]` 태그 + `이달의 추천왕 · 1등 2만 원권 (1/30 마감)` + `›`
  - **2줄**: 왼쪽 **실시간 내 순위**(2줄까지), 오른쪽에 **`순위 보기`** + **`초대하기`** 버튼 나란히
- **2줄째 문구** — `ReferralManager` / `ReferralCloud` **5분 캐시**(`ReferralManager.CACHE_MS`)로 가져온 실시간 내 상태
  - 인정 인원 ≥ 1명이고 순위 있음: **`내 순위 3위 · 2명 인정`** (앰버 `@color/accent`)
  - 아직 참여·인정 0명(또는 오프라인·오류): **`내 순위 · 아직 없음 (순위 확인해 보세요)`** (보조 색 `@color/text_secondary`)
  - `ReferralEvent.bannerRankText(rank, qualifiedCount)` — 순수 함수, `BANNER_RANK_NONE` 상수
- **버튼**
  - **`순위 보기`**(보조 테두리 버튼 — 앰버 1dp 테두리·투명 배경, `eventBannerShowRank`) → `ReferralActivity` 이동
  - **`초대하기`**(앰버 채움 버튼, `eventBannerInvite`) → `ReferralManager.shareInvite` 로 공유 시트 즉시 실행(종전과 동일)
- 배너 본문(위 텍스트 줄) 탭 → `ReferralActivity` 이동 그대로 유지
- 마감(`2027-01-30 23:59:59 KST`) 뒤 → 배너 전체 `GONE` 유지, **순위표를 부르지도 않는다**
- 홈(오늘) 탭에서만 표시, 다른 탭에서는 숨김 · 광고 배너는 종전대로 화면 최하단 고정
- `MainActivity.refreshEventBanner()` — 홈 탭에서 보일 때만 2줄째를 맞춘다:
  `cachedBoard`(5분 캐시)를 먼저 보여 주고 `refreshBoard(force = false)` 결과로 다시 그린다.
  5분 안에 받은 같은 달 캐시가 있으면 서버를 다시 부르지 않는다 (탭 전환·복귀마다 추가 읽기 없음).

## 2. Robolectric 테스트의 실제 Firestore 호출 차단 (v1.1.47)

- `app/build.gradle.kts` 테스트 설정에 `systemProperty("daeri.unitTests", "true")` 추가
- `ReferralManager.unitTestNoNetwork` — 단위 테스트 JVM 에서만 `ReferralCloud` 서버 호출을 건너뛴다
  - `refreshBoard`: `boardFetcherForTest` 가 있으면 그 가짜 순위표를, 없으면 빈 순위표(`available = true`)를 돌려준다
  - `ensureMyProfile`: 서버에 프로필을 올리지 않는다 (시도 카운터 `profileEnsureAttempts` 는 그대로 증가)
  - → v1.1.46 테스트 실행 때 실제 Firestore 에 테스트 프로필(`PGJDCS`)이 새로 생기지 않게 함 · 운영 APK 에서는 항상 false
- `ReferralManager.boardFetcherForTest` / `resetBoardFetcherForTest()` — 테스트 전용 순위표 공급자

## 3. 검증

- 단위·Robolectric **전체 1022개 / 65개 클래스 통과** (v1.1.46 1015개 + 신규 7개)
  - `ReferralCodeTest` 24 (+1): `bannerRankText` 순위 있음 ↔ 0명·미참여 문구, `BANNER_SHOW_RANK`·`BANNER_INVITE` 문구
  - `ReferralEventBannerTest` 15 (+6):
    - 인정 인원·순위 있음 → `내 순위 3위 · 2명 인정` (앰버 강조)
    - 아직 참여·인정 0명 → `내 순위 · 아직 없음 (순위 확인해 보세요)` (보조 색)
    - 오프라인 → 순위 없음 안내 + `순위 보기` → `ReferralActivity`, `초대하기` → 공유 시트
    - `순위 보기`·`초대하기` 버튼이 2줄째에 나란히, `순위 보기` → `ReferralActivity`
    - 5분 캐시 — 홈 탭을 다시 열어도 5분 안에는 순위를 다시 부르지 않는다 (캐시 비우면 다시 부름)
    - 마감 뒤 — 배너 숨김 + 순위표를 부르지 않는다
  - 전체 실행은 샌드박스 메모리(4GB) 때문에 3묶음(`data·util·auto` / `report·overlay·settings·update` / `ui`)으로 나눠 실행해 모두 통과
    (`ui` 묶음에서 `ReferralActivityTest` 1건이 Robolectric LEGACY SQLite 연결 포인터 오류로 1회 실패 → 단독 재실행 8/8 통과, 코드 문제 아님)
- `lintRelease`: **0 errors**, 535 warnings (v1.1.46 대비 +2 — 새 layout 문구의 `HardcodedText` 경고, 기존 배너와 같은 방식)
- **APK**: `downloads/daeri-ledger-v1.1.47.apk` = `downloads/daeri-ledger.apk`
  - versionCode **88** / versionName **1.1.47** · Topster 서명(SHA-256 `48ce0687…`) · v2 스킴 검증 · 권한 v1.1.46과 **동일**
  - 크기 5,941,118 bytes · SHA-256 `8fd30dcc05ec3223a42a361cbf5d0045e108f0f32c9438f1d2e3d430581da90f`
- **AAB**: `downloads/daeri-ledger-v1.1.47.aab` — `bundletool validate` 통과 · jarsigner 검증(Topster) · versionCode 88 / versionName 1.1.47
  - 크기 8,084,586 bytes · SHA-256 `13b148cb30da03a0b7ffe8879226539f5ef1018942205b391a4b3f56e55c185a`
- 샌드박스 CPU 300초 제한 때문에 빌드는 `proguard-rules.pro` 에 `-dontoptimize` 를 임시로 붙여 진행하고 원본 복원(md5 `8ae96e8abcaf0eaff449f354b5d7639b`, 커밋본과 동일)
