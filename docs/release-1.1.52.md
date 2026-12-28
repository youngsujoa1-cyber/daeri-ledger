# 대리장부 v1.1.52 (93) — 고산동 2차 폴백 차단 · UNAVAILABLE 오매칭 차단 · 경기 광주시 질의 (2026-12-29)

`v1.1.51 (92)` 을 덮어 설치하고 12/28 하루 운행 리포트 ③ `용인구갈동 → 고산동`(콜마너 · 23:25 · 50,000원)을
다시 열어도 **의정부시 고산동(48.3km)** 이 그대로 찍혀 있던 문제를 고친 버전입니다.

## 원인 (v1.1.51 진단)

1. **주 원인 — `DayReportCalc.build` 의 2차 폴백**
   - `resolveFor("광주고산동.오포자이디오브4블록405동")` 는 시·군 단서(`광주`)로 의정부 후보를 `REJECTED`
     처리하고 `null` 을 돌려줬습니다.
   - 그런데 직후 `DayReportCalc.build` 가 `coordsOf(ride, TO) == null` 이라며 장부의 **짧은 지명 `고산동`**
     으로 `pointOf`(`resolver.resolve("고산동")`)를 한 번 더 불렀고, 그 두 번째 길에는 `adminHints`·
     단서 차단이 전혀 없어 **의정부시 고산동이 그대로 다시 채택**됐습니다.
2. **보조 틈 — 역변환 예산 소진(`PlaceCheck.UNAVAILABLE`)**
   - `adminHints(name)` 이 있는 이름인데 역변환 예산(15초)이 바닥나 `UNAVAILABLE` 이 오면, `verify()` ·
     `doGeocode()` · `verifiedByName()` 이 이를 `UNKNOWN` 과 마찬가지로 통과시켜 의정부 후보가 채택될 수 있었습니다.
3. **광주광역시 혼동**
   - `광주 고산동`·`광주시 고산동` 질의만으로는 기기 Geocoder 가 광주광역시로 해석해 120km 컷(`MAX_REACH_KM`)에
     걸려 버릴 수 있었습니다.

## 수정

- **`DayReportCalc.build`** — `blockedOf: ((Ride, Slot) -> Boolean)?` 추가.
  `coordsOf` 가 **단서 있는 원문으로 찾다가 확인된 자리를 못 얻어 일부러 비운 칸**이면 짧은 지명으로 `pointOf`
  2차 폴백을 다시 묻지 않습니다. 원문 자체가 없는 일반·수동 콜은 종전처럼 `pointOf(ride.fromPlace / toPlace)` 를 씁니다.
  `DayReportActivity` · `RouteMapActivity` 가 `blockedOf = resolver::isBlocked` 를 넘깁니다.
- **`ReportPlaceResolver`**
  - `deliberatelyBlocked` + `isBlocked(ride, slot)` — `resolveFor` 가 `adminHints(key).isNotEmpty()` 인 이름을
    결과 없음(`null`)으로 마칠 때 장부의 짧은 지명(`alias`)을 "일부러 비운 칸"으로 표시합니다.
  - `verify()` (doGeocode) · `verifiedByName()` · `doGeocode` 의 기준점 없음(`ref == null`) 경로 —
    시·군·구 단서가 있는 이름은 `PlaceCheck.UNAVAILABLE` 을 `CONFIRMED` 가 아닌 미검증으로 보고
    후보를 통과시키지 않습니다(→ 다음 후보 탐색 또는 `null`). 단서 없는 이름(`명일동106-6` 등)은
    v1.1.43 규칙 그대로 예산 소진 시 후보를 유지합니다.
  - `GEOCODE_CACHE_VERSION` 5 → 6 (규칙 변경).
- **`PlacePick.hintTownQueries`** — 광역시 이름과 겹치는 시·군 뿌리(`PROVINCE_OF_AMBIGUOUS = 광주 → 경기`)는
  `광주 고산동`·`광주시 고산동` 에 더해 **`경기 광주시 고산동` · `경기도 광주시 고산동`** 질의도 함께 만듭니다.
  이름에 `광주광역시` 처럼 광역시를 분명히 적은 이름에는 도 질의를 더하지 않습니다.
- `versionCode 93 / versionName "1.1.52"`.

## 검증

- 단위 테스트: 기존 1,076개 + 신규 5개 = **1,081개** 모두 통과 (패키지별 실행: report 154 · auto 495 ·
  data·overlay·settings·update 339 · ui 75 · util 18).
  - 신규: `ReportPlaceResolverTest` v1_1_52 ×3 — ① `DayReportCalc.build` 를 직접 통과시켜 의정부 후보만 있는
    상황에서 짧은 지명 `고산동` 2차 폴백 없이 `toPoint == null` ② `경기 광주시 고산동` 질의에만 경기도 광주시
    고산동을 돌려주면 build 결과가 경기도 광주시 고산동(의정부 아님) ③ 역변환 예산 0(`UNAVAILABLE`)에서도
    의정부 후보·핀을 통과시키지 않음. `DayReportCalcTest` v1_1_52 ×1 (`blockedOf` 칸만 폴백 생략) ·
    `PlacePickTest` v1_1_52 ×1 (경기 광주시 질의 생성, `광주광역시` 에는 미생성).
- `lintRelease`: **0 errors** (535 warnings)
- 서명: `CN=Topster, O=Topster, C=KR` — 인증서 SHA-256 `48ce0687…` (v1.1.50·51 과 동일 키) · 새 권한 0개
- R8 정상(`isMinifyEnabled = true`, mapping 생성, `-dontoptimize` 없음)
