# 대리장부 v1.1.48 (89) — 로지 약칭·0원·요금 정정 수정 + 한 번 탭 IMMEDIATE 인앱 업데이트 (2026-12-28)

`v1.1.47 (88)` 뒤 실기기 제보 두 가지를 반영한 버전입니다.

1. **로지 2시간 4분 중복** — 19:31 `정자동 → 운중동` `30,000원`(실수익 21,842원) 콜을 탄 뒤 21:35 같은 앱 카드가
   `분당정자 → 분당운중동.산운1단…` 으로 다시 보여 주어 장부에 두 건이 들어간 문제
2. **업데이트를 두 번 눌러야 하던 것** — 사용자(2026-12-28): `"업데이트를 두 번 눌러야 되잖아 · 바로 그렇게 하죠 · 그거를 좀 티 나게 올려주면 되잖아"`
   → Google Play 공식 **한 번 탭 즉시 업데이트(`IMMEDIATE`)** 로 전환

기존 파싱·정산·DB(v11·투폰 묶기)·추천왕 로직과 **새 권한 0개**(v1.1.47 APK와 권한 목록 동일)는 그대로입니다.
**2시간 중복 창(`DETAIL_WINDOW_MS`·`SAME_DEST_WINDOW_MS`)은 넓히지 않았습니다** — 같은 구간·같은 요금의 진짜 재운행은 종전처럼 따로 기록됩니다.

## 1. 로지 약칭 중복 — `PlaceNormalizer` (견주기만, 표시는 그대로)

실기기 제보(2026-12-28 19:31·21:35): 로지 `상세배차정보` 로 잡은 `분당정자동.SKU타워 → 분당운중동.산운1단지아파트`
`30,000원`(발주사 이용개시번호·오더번호 있음) 뒤, 2시간 4분 뒤 **고유 번호가 없는 카드**가
`분당정자 → 분당운중동.산운1단...` `30,000원`(배차완료)으로 다시 읽혔다.

- 고유 번호가 없어 `findDrivenTwin` 의 24시간 fallback(상세 주소 대신 동 이름으로 견주는 규칙)으로 넘어갔는데,
  `dongOf("분당정자")` 가 빈 글자라 `정자동` ↔ `분당정자` 가 서로 다른 곳이 되고, `분당운중동.산운1단...`(말줄임)도
  상세 비교가 빗나가 **같은 콜이 새 줄·새 운행으로 한 건 더** 들어갔다.
- **`PlaceNormalizer.AREA_ALIASES`** — 로지·콜마너 카드가 `동` 을 빼고 적는 분당권 생활권 약칭을 동 이름으로 풉니다:
  `분당정자→정자동` · `분당운중→운중동` · `분당서현→서현동` · `분당수내→수내동` · `분당야탑→야탑동` · `분당이매→이매동` ·
  `분당백현→백현동` · `분당금곡→금곡동` · `분당구미→구미동` · `분당삼평→삼평동` · `분당판교→판교동` · `분당동판교→판교동`
- **`dongOf(place)`** — `동/읍/면` 토큰을 못 찾으면 토큰이 약칭 표 그대로일 때 매핑된 동을 돌려줍니다.
- **`isBareAreaName(name)`** — 앞 표시기호·결제 태그를 떼고(`clean`) 남은 글자가 약칭 그대로면 `true` —
  `분당정자` 는 동네 전체를 가리키는 이름이라 동 이름뿐인 칸으로 봅니다(v1.1.25 규칙).
- **`shortArea(...)` 는 그대로** — 장부 카드·목록에 보이는 짧은 이름(`분당정자`·`분당운중`)과 기존 표시 규칙은 바꾸지 않았습니다.
- 결과: 24시간 상세 fallback 이 `정자동 ↔ 분당정자`·`운중동 ↔ 분당운중동.산운1단…` 을 같은 곳으로 보고,
  `hasDifferentDetailDriven` 도 `false` 가 되어 장부 중복 검사(`findDuplicateRide`)가 기존 기록을 돌려줍니다 — **새 줄 0 · 새 운행 0**.

## 2. `0원`(요금 수정 중) 새 줄 차단 — `SeenCallStore`

요금을 고치는 동안 화면에 `0원` 이 잠깐 보이면 금액 비교 규칙(`amount <= 0 → null`)이 모두 빗나가
`0원` 잡은 콜이 **새 줄**로 생기고, 나중에 30,000원이 채워져 장부에 두 건이 되던 문제입니다.

- `findRecentDuplicate`: 고유 번호 검사(`findExternalKeyTwin`) 바로 뒤에
  `if (newStatus.isDriven && amount <= 0) findZeroFareDrivenTwin(...)?.let { return it }` 추가.
- **`findZeroFareDrivenTwin`** — 같은 프로그램 · `status.isDriven` · `DRIVEN_DEDUPE_WINDOW_MS`(24시간) 안,
  `PlaceNormalizer.samePlace`(1번의 약칭 포함)로 출발·도착이 같은 콜, `!hasNewerDifferentDrivenCall(...)`
  (그 사이 다른 콜을 새로 잡았으면 차단 해제 — 진짜 새 콜 보호).
- `CallIntake` 는 돌려받은 줄의 기존 요금을 그대로 지킵니다(`parsed.amount <= 0 -> duplicate.amount`) —
  잠깐 `0원` 인 화면이 **새 줄도 만들지, 기존 금액·장부 금액을 0원으로 지우지도 않습니다**.
- `findDrivenTwin` 의 `amount <= 0 → null` 가드는 그대로 둡니다(0원은 위 규칙이 먼저 맡습니다).

## 3. 같은 오더 번호면 요금 정정 반영 + 장부 금액 재계산 — `CallIntake`

사용자에게 안내한 대로 `30,000 → 0 → 35,000` 처럼 요금이 바뀌면 기존 기록의 금액·수수료·순수익을 **최종 금액**으로 갱신합니다.

- `handleOne` 중복 분기:
  - `sameOrder = parsed.externalKey.isNotBlank() && CallExternalKey.overlaps(duplicate.externalKey, parsed.externalKey)`
    (로지 `발주사 이용개시번호`·`오더번호`, 콜마너 `운행번호`·`카카오 ID` — 하나라도 겹치면 같은 콜의 고유 번호)
  - `nextAmount`:
    1. `parsed.amount <= 0` → `duplicate.amount` (수정 중 `0원` 은 기존 요금 유지)
    2. `duplicate.amount <= 0` → `parsed.amount` (`0원` 으로 잡혔던 콜의 요금 채우기)
    3. `sameOrder` → `parsed.amount` (같은 오더의 요금 정정)
    4. `duplicate.status.isDriven` → `duplicate.amount` (번호 없는 화면의 금액 차이는 기존 값 유지)
    5. 그 밖 → `parsed.amount`
- **`repairEnteredAmount(call)`** — `duplicate.autoEntered && rideId > 0 && nextAmount != duplicate.amount` 일 때
  `AutoRideBuilder.build(...)` 로 다시 계산해 이미 장부에 들어간 기록의
  `gross`(총매출) · `feeAmount`(수수료) · `tip` · `insuranceAmount`(건당 보험료)만 바꿉니다.
  저장해 둔 수수료율(`ride.feePercent`) · 결제 수단 · 운행 시각·영업일 · 운행 시간 · 경로 · GPS · 메모 · spot · 정산 여부는 그대로입니다.
  `repaired` 에 OR 되어 화면(오늘 카드·미니 팝업)도 다시 그려집니다.
- `0원` 으로 자동 등록된 운행(법인 후불)에 나중에 실제 요금이 붙어도 **장부에 0원 운행이 남지 않습니다**.
- 기존 테스트 3개의 기대값이 바뀌었습니다(같은 고유 번호의 요금 정정을 반영하므로):
  - `v1_1_44 - 같은 발주사 이용개시번호면 도착지와 요금이 달라도 같은 콜로 막는다`: 40,000 유지 → **45,000 으로 갱신**
  - `v1_1_44 - 콜마너 운행번호를 고유 번호로 저장하고 같은 운행번호 재열람을 막는다`: 37,000 유지 → **38,000 으로 갱신**
  - `v1_1_44 - 콜마너는 운행번호만 또는 카카오 ID만 겹쳐도 중복을 막는다`: 37,000 유지 → **38,000 으로 갱신**
  - 세 테스트 모두 "같은 콜로 한 줄·한 건"이라는 핵심 조건은 그대로 통과합니다.

## 4. 한 번 탭 IMMEDIATE 인앱 업데이트 — `update/AppUpdate.kt`

- 지금까지는 `FLEXIBLE` 부터 써서 Play 시트의 `업데이트` → 뒤에서 내려받기 → 앱의 `새 판 준비됐어요 · 지금 재시작` 을 또 눌러야 했습니다.
- 이제 새 판이 있으면 **우리 앱이 따로 묻는 창 없이 곧바로** Google Play 공식 `AppUpdateType.IMMEDIATE` 시트를 띄웁니다
  (`startUpdateFlow(info, activity, AppUpdateOptions.newBuilder(IMMEDIATE).build())`) —
  기사님이 `업데이트` 를 **한 번** 누르면 내려받기·설치·재시작을 Play 가 한 번에 마칩니다.
- **`chooseFlow`** (순수 함수): 새 판이 없으면 `NONE` · `IMMEDIATE` 가 허용되면 언제나 `IMMEDIATE`(`FLEXIBLE` 도 허용돼도 먼저) ·
  `IMMEDIATE` 만 막힌 기기면 `FLEXIBLE` · 둘 다 막히면 `NONE`.
- **`chooseResumeFlow`** (순수 함수): 내려받기 끝(`DOWNLOADED`) → `FLEXIBLE`(`지금 재시작`) ·
  `DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS` → 같은 시트를 다시 띄워 이어서 마칩니다(`IMMEDIATE` 우선) ·
  그 밖(`UPDATE_AVAILABLE` 로 돌아온 화면) → `NONE` (취소 후 돌아온 사용자를 다시 가두지 않습니다).
- **취소·미지원 안내 (세션에 한 번만, 막지 않음)**:
  - 시트를 닫으면(`RESULT_CANCELED`) 하단 탭 바 위에 한 줄 `새 버전이 나왔어요 · 한 번 누르면 바로 업데이트돼요` + `업데이트`
    단추를 **세션에 한 번만** 띄웁니다. 누르면 새로 받은 정보로 시트를 한 번 더 띄우고, 무시하면 그냥 계속 씁니다.
  - 인앱 업데이트 유형이 모두 막힌 기기면 `새 버전이 나왔어요 · Play 스토어에서 업데이트할 수 있어요` + `스토어 열기`
    (`market://details?id=com.youngsu.daeriledger`, 없으면 웹 주소)를 세션에 한 번만 띄웁니다.
  - 공식 시트 전에 우리 앱이 따로 묻는 창은 띄우지 않습니다. 플레이 스토어가 없는 환경(직접 설치 APK·에뮬레이터·테스트)에서는
    종전처럼 조용히 지나갑니다.

## 5. 검증

- 단위·Robolectric **전체 1,037개 / 65개 클래스 통과** (v1.1.47 1,022개 + 신규 15개, 실패 0)
  - `PlaceNormalizerTest` 43 (+3): `dongOf("분당정자")=="정자동"` · `samePlace("정자동","분당정자")` · `isBareAreaName("분당정자")` ·
    분당권 약칭 표 · 다른 동네는 다른 곳 · `shortArea("분당정자")` 유지 · `sameDetailPlace` 다른 건물 구분 유지
  - `SeenCallStoreTest` 70 (+3): 2시간 4분 뒤 약칭 카드 30,000원 매칭 · `0원` 화면은 금액 없이 같은 구간 잡은 콜 매칭(24시간) ·
    다른 콜을 잡았으면 차단 해제
  - `CallIntakeTest` 139 (+4): 실기기 재현 회귀(상세 19:31 → 2시간 4분 뒤 약칭 카드 ⇒ 새 줄 0·운행 0·기존 금액 유지) ·
    2시간 4분 뒤 `0원` 카드 ⇒ 새 줄 0·0원 0 · 같은 오더 `30,000 → 0 → 35,000 → 0 → 40,000` 한 줄·최종 40,000원(총매출·수수료·보험·순수익 재계산) ·
    0원 자동 등록 운행에 요금이 채워짐
  - `AppUpdateTest` 7 (+5): `chooseFlow` IMMEDIATE 우선 · 막힌 기기 FLEXIBLE/NONE · `chooseResumeFlow`(진행 중 이어 붙이기·취소 뒤 복귀 미재시도) ·
    취소 판정·안내 문구 · 스토어 열기 주소
  - 보호 회귀(기존 통과 유지): 다른 고유 번호 4시간 뒤 새 콜 · `정자동 젤존빌딩` ↔ `정자동 백궁빌딩` 별도 운행 · 2시간 창 무변경
  - 샌드박스 메모리(4GB) 때문에 3묶음(`data·util·auto` 35클래스 771개 / `report·overlay·settings·update` 18클래스 191개 / `ui` 12클래스 75개)으로
    나눠 실행. `ui` 묶음에서 `ReferralActivityTest` 1건이 Robolectric LEGACY SQLite `Illegal connection pointer` 로 1회 실패(테스트 간 플레이크) →
    단독 재실행 8/8 통과 확인.
- `lintRelease`: **0 errors**, 535 warnings (v1.1.47과 동일)
- **APK**: `downloads/daeri-ledger-v1.1.48.apk` = `downloads/daeri-ledger.apk`
  - versionCode **89** / versionName **1.1.48** · Topster 서명(SHA-256 `48ce0687…`) · v2 스킴 검증 · 권한 v1.1.47과 **동일**
  - 실제 AdMob 앱 ID `ca-app-pub-4832055633016363~1323543030` · 배너/전면 광고 단위 실제 ID 확인
  - 크기 5,945,090 bytes · SHA-256 `bf6cab564f291496542118e04c870190088ca82ad6f6d8f011a7c5592438aa40`
- 샌드박스 CPU 300초 제한 때문에 release APK 빌드에만 `proguard-rules.pro` 에 `-dontoptimize` 를 임시로 붙여 진행하고 원본 복원
  (md5 `8ae96e8abcaf0eaff449f354b5d7639b`, 커밋본과 동일 · `-dontoptimize` 남김 없음)
- Play 제출은 하지 않습니다 — 사용자 실기기 확인 뒤 진행합니다.
