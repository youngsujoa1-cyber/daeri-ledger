# 대리장부 v1.1.55 (96) — 통계 기간 설정: 올해·작년·사용자 지정 기간 (2027-01-01)

## 왜

- 통계 화면 칩이 `이번 달`·`지난 달`·`최근 3개월`·`전체` 4개뿐이라 **지난해 한 해**나 **원하는 기간**을
  한 번에 볼 방법이 없었다. 오른쪽 기간 텍스트도 `12/1 ~ 12/31` 처럼 연도를 보여 주지 않았다.
- 사용자 요청:
  - `작년` 칩으로 `2026-01-01 ~ 2026-12-31` 을 원탭 조회
  - `올해` 칩으로 `2027-01-01 ~ 2027-12-31` 조회
  - `기간 설정` 으로 **시작일 → 종료일**을 직접 골라 조회

## 수정

### 1. `ui/stats/StatsRange.kt` (신규) — 기간 계산·표시 순수 함수

- 칩 id 상수: `STATS_PERIOD_THIS_MONTH(0)`·`LAST_MONTH(1)`·`RECENT_3M(2)`·`ALL(3)`·`THIS_YEAR(4)`·`LAST_YEAR(5)`·`CUSTOM(6)`
  — 기존 id 0~3 은 그대로, `올해=4`·`작년=5`·`기간 설정=6` 추가.
- `resolveStatsRange(period, today, firstDay, customFrom, customTo)`:
  - `이번 달` — 이번 달 1일 ~ 말일 · `지난 달` — 지난달 1일 ~ 말일 · `최근 3개월` — 두 달 전 1일 ~ 오늘 · `전체` — 첫 기록 영업일(없으면 오늘) ~ 오늘 (기존 규칙 그대로)
  - `올해` — `today.year-01-01 ~ today.year-12-31`
  - `작년` — `(today.year-1)-01-01 ~ (today.year-1)-12-31` (윤년이면 366일 그대로)
  - `기간 설정` — 고른 두 날짜. 없으면 **직전 해 1/1 ~ 12/31** 기본값. `from > to` 면 자동 스왑(`orderedStatsRange`)
- `statsShowsYear(period, today, from, to)` — 해가 다르거나(`최근 3개월` 이 해를 걸칠 때 등) `from.year != today.year`(1월에 보는 `지난 달`),
  또는 `전체`·`올해`·`작년`·`기간 설정` 이면 연도 표시
- `formatStatsRange(from, to, showYear)` — 연도 없이 `1/1 ~ 1/31` / 연도와 함께 `2026.1.1 ~ 2026.12.31` (0 패딩 없음)

### 2. `ui/stats/StatsScreen.kt` — 칩 7개·기간 텍스트 탭·상태 유지

- 칩 순서·라벨: `이번 달`·`지난 달`·`최근 3개월`·`올해`·`작년`·`전체`·`기간 설정`
  — `HorizontalScrollView` 안 `ChipGroup(singleLine, singleSelection)` 그대로라 가로 스크롤로 잘리지 않는다.
  `isSelectionRequired = true` 로 켜진 칩을 다시 눌러도 선택이 풀리지 않게 했다.
- `기간 설정` 칩을 누르면 바로 조회하지 않고 **시작일 → 종료일 선택 창**을 연다. 취소하면 직전 칩·기간을 그대로 되돌린다(`selectChip(previous)`).
- 오른쪽 기간 텍스트(`periodRangeText`)를 눌러도 같은 창이 열리고, 탭 가능함이 보이도록 `▾` 와 터치 리플
  (`?attr/selectableItemBackgroundBorderless`)을 붙였다.
- 확인하면 `customFrom/customTo` 를 스왑 정리해 저장, `period = 6`, 칩을 `기간 설정` 으로 켜고 즉시 `refresh()`.
- 고른 기간·날짜는 `SharedPreferences("stats_period")`(`period`, `custom_from`, `custom_to`)에 저장 —
  하단 탭을 오가거나 앱을 다시 켜도 유지된다.
- `refresh()` 는 `resolveStatsRange` 결과 `(from, to)` 를 그대로
  `summaryBetween`·`platformStats`·`expenseTotalsByCategory`·`ridesBetween`·`offDaysBetween`·`spotStats` 에 넘긴다.
  `firstBusinessDay()` 는 `전체` 일 때만 묻는다. 금액 합산은 종전처럼 모두 `Long`.

### 3. `ui/stats/StatsRangeDialog.kt` + `res/layout/dialog_stats_range.xml` (신규)

- `MaterialAlertDialog` 제목 `기간 설정`, 안내 한 줄 `조회할 시작일과 종료일을 골라 주세요`,
  **`시작일` / `종료일` 두 줄**(각각 누르면 `DatePickerDialog` 로 연도·월·일 선택, 날짜는 `2026년 1월 1일 (목)` 꼴),
  버튼 `취소`·`확인`.
- 확인 → 고른 두 날짜를 그대로 전달(스왑은 `orderedStatsRange`), 취소·뒤로가기·바깥 터치 → `onCancel` 만 부른다.

### 4. 버전

- `app/build.gradle.kts`: **`versionCode = 96` / `versionName = "1.1.55"`** + 변경 주석.
- DB·파싱·정산 로직 무변경 · 새 권한 0개 · `proguard-rules.pro` 무변경.

## 검증

- **단위 테스트 총 1,134개 통과** (기존 1,099 + 신규 35), 실패 0
  - ui 110 (기존 75 + 신규 35) · auto 495 · report 160 · data 284 · overlay+settings+util+update 85
  - 신규 `StatsRangeTest` ×26 — 이번 달(1월·윤년 2월)·모르는 id, 지난 달(1월→작년 12월, 3월→2월 말), 최근 3개월,
    올해, 작년(2027-01-01→2026 한 해·중간에 봐도·윤년 2024 366일), 전체(첫 기록/기록 없음),
    기간 설정(기본값 작년 한 해·지정 날짜·역순 스왑·해 걸친 날짜·하루만·한쪽만 있을 때 기본값),
    연도 표시(해 걸침·올해/작년/전체/기간 설정·같은 해 이번 달/최근 3개월·1월의 지난 달),
    문자열(`1/1 ~ 1/31`, `2026.1.1 ~ 2026.12.31`, 0 패딩 없음), `orderedStatsRange`
  - 신규 `StatsScreenPeriodTest` ×9 (Robolectric, 실제 `MainActivity`·`StatsScreen`) — 칩 7개·id 순서,
    `작년`/`올해` 원탭 조회 텍스트, `이번 달` 연도 없음, `기간 설정` 창 열림(시작일·종료일·기본값 작년 한 해)·취소 시
    직전 기간·칩 유지, 확인 시 작년 한 해 기간 설정 전환, 시작일 2025-12-20·종료일 2025-01-05 → `2025.1.5 ~ 2025.12.20`
    스왑, 새 화면 인스턴스에서도 고른 날짜 유지, 기간 텍스트 탭으로 창 열림
- **`lintRelease`: 0 errors / 522 warnings** (신규 경고는 `dialog_stats_range.xml` HardcodedText 5건 — 다른 레이아웃과 같은 기존 방식)
- 기존 테스트 변경 없음 — 1,099개 그대로 통과
