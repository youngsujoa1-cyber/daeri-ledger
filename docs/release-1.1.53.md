# 대리장부 v1.1.53 (94) — 전국 법정동·읍·면 5,070곳 좌표 내장 (2026-12-29)

`v1.1.52 (93)` 은 Play 에 올라가지 않았고, v1.1.51·52 의 고산동 수정(GPS 1순위 · 2차 폴백 차단 ·
`경기 광주시 고산동` 질의)을 그대로 이어받은 위에 이번 버전이 얹힙니다.

## 왜

- 12/28 하루 운행 리포트 ③ `용인구갈동 → 고산동`(콜마너 · 50,000원)이 **경기도 광주시 고산동**이 아니라
  **의정부시 고산동(48.3km)** 으로 찍혔습니다. v1.1.51·52 가 단서(`광주`)로 의정부 후보를 막았지만,
  **기기 Geocoder 가 아무것도 못 돌려주면**(지하주차장·비행기모드·일시 오류) 핀은 그대로 비었습니다.
- 하루 리포트는 지명 → 좌표를 내 콜밭 → 내장 콜밭(1,500곳) → 기기 Geocoder 순으로 찾았는데,
  Geocoder 는 기기 밖에서 실패할 수 있고 결과도 동명이인에 좌우됩니다.

## 수정 — 앱에 전국 법정동 좌표가 들어갑니다

- **`app/src/main/res/raw/towns.tsv`** (270,874 B, 5,070행 6열)
  - `시도short / 시군구 / 읍면동 / 위도 / 경도 / 반경km`
  - 자료: **dongnae-kr 2026.11.2** (MIT) — `docs/THIRD_PARTY_NOTICES.md` 에 라이선스 고지
  - `경기 광주시 고산동 37.37344 / 127.22186` · `경기 남양주시 다산동 37.61302 / 127.16028` ·
    `서울 성동구 성수동1가 / 2가` · `경기 고양시 덕양구 화정동` 등
- **`data/TownCoords.kt`** (신규) — `CallSpots.kt` 와 같은 패턴
  - `@Volatile cache`, `openRawResource(R.raw.towns).bufferedReader().useLines`, `split('\t')`, 실패행 skip
  - `Town(sido, sgg, town, lat, lng, radiusKm)`
  - 조회표 `Index`: `byTown(squeeze(동))` · `byKey(squeeze(시도+시군구+동))` · `byGroup`(`~가` 접두 그룹 —
    `성수동` → 성수동1가/2가)
  - `matchesHint(town, hint)` — 시·도·시·군·구 단서 견주기(`광주광역시`·`경기도` 는 시·도에만,
    `광주시`·`남양주시`·`분당구` 는 뗀 뿌리로 시·군·구에, `중구` 같은 두 글자 구는 그대로)
- **`report/ReportPlaces.kt`**
  - 생성자에 테스트 주입용 `towns: List<TownCoords.Town>? = null` — 기본이면 `TownCoords.all(context)`.
    기존 지오코딩 규칙 테스트는 `towns = emptyList()` 로 격리했다.
  - 신규 **`townPoint(name, ref, hint, fareWon, preferNearby)`**:
    1. 도로명(`언남로29번길` 등)이면 `null` — 표에 없으므로 건드리지 않는다
    2. 이름 안의 동·읍·면(`광주고산동.오포…` → `고산동`) 또는 이름 자체가 동 하나(`고산동`)면
       `byTown`(+ 없으면 `~가` 접두 그룹) 조회. 붙여 쓴 전체 이름(`경기광주시고산동`)은 `byKey` 로 통째로 찾는다
    3. `PlacePick.adminHints(name)` 이 있으면 맞는 시·도/시·군·구 행만 남긴다 —
       **단서가 있는데 맞는 행이 0이면 `null`** (`부산시 고산동` 같은 없는 조합을 다른 동네로 지어내지 않는다)
    4. 1행이면 즉시 그 좌표 (지오코딩 시간 예산 0)
    5. 2행 이상이면 동명이인 — 기존 `PlacePick.choose(candidates, ref, hint, fareWon, preferNearby)` 그대로
  - 연결 지점 정확히 3곳 — `fromMySpots` · `fromBuiltIn` **다음**, `geocodeSmart` **앞**:
    `resolve()` · `resolveFor()` · `knownOrFind()`
  - `GEOCODE_CACHE_VERSION` **6 → 7** (규칙 변경)
- `versionCode 94 / versionName "1.1.53"`.

## 검증

- **단위 테스트: 1,090개 통과** (기존 1,081 + 신규 9), 실패 0
  - report 160(기존 154 + 신규 6) · auto 495 · data+overlay+settings+update 342(339 + 신규 3) · ui 75 · util 18
  - 신규 `ReportPlaceResolverTest` v1_1_53 ×6:
    1. `용인구갈동 → 고산동`, 원문 `광주고산동.오포자이디오브4블록405동|`, **Geocoder 완전 실패(빈 결과)** →
       `DayReportCalc.build` 결과 `toPoint` = 내장표 **경기도 광주시 고산동 (37.37344 / 127.22186)**,
       의정부 고산동 아님, 지오코딩 호출 0회
    2. `창곡동 → 다산동`(원문 `경기 남양주시 다산동 4152-1`), Geocoder 실패 → **남양주시 다산동 (37.61302 / 127.16028)**
    3. 동명이인 `화정동`(고양/안산) · `정자동`(분당/수원) · `시흥동`(판교/금천) 이 기준점에 가까운 행 선택
    4. 도로명 `언남로29번길` · `정자동내정로107번길` → `townPoint` = `null` (미개입)
    5. `부산시 고산동` · `광주광역시 고산동` → `null` (단서 불일치 오매칭 금지),
       `광주고산동…` · `경기 광주시 고산동` → 경기 광주시 고산동
    6. `성수동` → `~가` 그룹 `성수동1가 / 성수동2가` 에서 기준점 가까운 곳 선택 (`서울 성동구 성수동` 포함)
  - 신규 `TownCoordsTest` ×3: 5,070행 로드·경기 광주시 고산동 좌표, `byTown`·`byKey`·`~가` 그룹 조회,
    시·도·시·군·구 단서(`광주광역시`≠경기 광주시, `중구` 규칙)
  - 기존 조정: 지오코딩 규칙만 확인하는 테스트 **14개**(생성자 15곳)에 `towns = emptyList()` 격리 —
    내장표가 먼저 찾아 버려 `lookup` 질의 횟수·예산 소진·Geocoder 오답 폴백을 확인할 수 없게 된 테스트들이다
    (`콜카드 원문 고양 화정동`, `출발지 시흥동 판교`, `양재동→대장동`, `문정동`×2, `과거 seen_calls 원문`,
    `12월 26일 6콜 예산`, `지오코딩 예산 캐시`, `v1_1_50 창곡동→다산동`, `v1_1_51`×2, `v1_1_52`×3).
    `GEOCODE_CACHE_VERSION` 기대값 6 → 7.
- `lintRelease`: **0 errors / 535 warnings**
- 서명: `CN=Topster, O=Topster, C=KR` (기존 키 유지) · 새 권한 0개 · `proguard-rules.pro` 무변경
