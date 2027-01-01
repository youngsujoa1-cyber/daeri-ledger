# 대리장부 v1.1.58 (99) — 도로명 동선 좌표(`광주탄벌길`·`용인양지로63번길`) · 카카오T 경유 `있음`/`입력` 오인식과 24,000→30,000 역산 방지 (2027-01-02)

Play 제출은 하지 않았다 (`제출 39` = `v1.1.57 (98)` 검토 중).

## 1. 도로명 동선 지도 — `광주탄벌길`·`용인양지로63번길` 도착지가 사라졌다

### 제보 (2027-01-02 02:00 KST, `attachments/2027-01-02/56091`·`56089`)

1월 1일 `하루 운행 리포트` 7건 · 239,000원 · 운행 47.8km · 공차 4.4km 중

| # | 콜 | 지도 |
|---|---|---|
| ① | `정자동 → 광주탄벌길` (로지 · 20:29 · 40,000) | 1번 마커·선 모두 안 보임 |
| ② | `송정동 → 용인양지로63번길` (콜마너 · 21:12 · 40,000) | `② 송정동` 점만, 도착지·선 없음 |
| ③~⑦ | `양지읍 → 신현동` … `정자동 → 왕곡동` | 정상 |

### 원인

진짜 도로는 **`탄벌길`(경기도 광주시 탄벌동)** · **`양지로63번길`(경기도 용인시 처인구 양지읍)** 인데, 콜 앱이 시·군 이름을 도로명 앞에 **붙여** 보냈다(`광주` + `탄벌길`, `용인` + `양지로63번길`).

- `CallScreenParser` 는 `광주탄벌길`·`용인양지로63번길` 을 `…길` 로 끝나 도로명(`PlacePick.isRoadName`)으로 봤고, `PlacePick.roadInAddress` 가 **글자 그대로**(`광주탄벌길`)를 역변환 주소에서 찾았다. 진짜 주소 `경기도 광주시 탄벌길 7 (탄벌동)` 에는 `광주탄벌길` 이 없어 **정상 주소가 REJECTED** 됐다 — `광주 탄벌길` 질의(붙여 쓴 이름을 나눈 `PlacePick.regionSplits`)가 Geocoder 에서 진짜 도로를 돌려줘도 주소 확인에서 버려졌다.
- `용인양지로63번길` 은 숫자가 있어 `regionSplits` 도 비었고, 붙여 쓴 이름 하나(`용인양지로63번길`)로만 물어 지오코더가 찾지 못한 채 모든 후보가 주소 확인에서 떨어졌다.
- 그래서 두 콜의 **도착지 `toPoint` 가 null** → `DayReportCalc.Row` 의 `drawable` 은 `fromPoint` 만으로 참이지만, 선은 점이 2개 이상일 때만 그리므로 **선·도착 점이 없다**.

**① 번호 마커가 안 보인 이유**: ① 의 출발지 `정자동` 은 정상적으로 분당 정자동(내장 콜밭 `정자동먹자골목`, 37.360356 / 127.113860)으로 찾아져 **핀 ① 은 그려지고 있었다**. 그런데 ⑦ `정자동 → 왕곡동` 의 출발지와 **같은 자리(같은 이름 `정자동` GPS 핀)** 라, 목록 순서대로 ⑦ 핀을 나중에 그리면서 ① 보라 핀(#6C5CE7)을 **정확히 덮었다**. 캡처를 확대하면 ⑦ 청록 핀 테두리 1~2시 방향 뒤로 보라 테두리 호가 살짝 보이고, 핀 옆 `정자동` 이름표도 두 개(①·⑦)가 찍혀 있다. ② 는 출발지 `송정동` GPS 만 유효하고 도착지가 null 이었다.

### 수정

**`report/PlacePick.kt`**

- `RoadSplit(hint, road)` · `LIVING_STEMS` · `roadSplit` · `roadStem` · `gluedRoad` · `isRoadShaped` 추가:
  - `광주탄벌길` → `광주` + `탄벌길` · `용인양지로63번길` → `용인` + `양지로63번길` · `성남판교로` → `성남` + `판교로` · `용인수지로` → `용인` + `수지로` · `수원광교로` → `수원` + `광교로` · `화성반월로` · `성남시판교로` · `분당수서로`(생활권 접두어 `LIVING_STEMS`).
  - 띄어 쓴 `용인 양지로63번길` · `성남시 판교로` · `경기도 용인시 처인구 양지로63번길` 도 같은 조각.
  - **떼지 않는 것**: `성남대로`·`광주대로`·`의정부대로`(→ `대로`), `성남로`(→ `로`), 접두어 없는 `내정로107번길`·`수레실길`·`중부대로`(모두 null). `성남대로` 는 진짜 도로 이름이 4글자라 여기서 떼지 않고, `regionSplits` 도 `대로` 같은 도로 조각 꼬리(`roadStem` 1글자)를 버려 `성남 대로` 라는 질의를 만들지 않는다.
- `roadToken`: 접두어를 뗀 **도로 이름**으로 주소를 견준다(`광주탄벌길` → `탄벌길`). `roadInAddress("광주탄벌길", "경기도 광주시 탄벌길 12 (탄벌동)")` → true.
- `adminHints`: `roadSplit` 의 접두어(`광주`·`용인`)를 **지역 단서**로 넣는다 — 역변환 주소의 시·군·구가 그 단서와 다르면 버린다(`용인양지로63번길` ↔ 안산시 주소 ✗).
- `regionSplits`/`splitQueries`: 뒤 조각이 도로명이면(`광주`+`탄벌길`) `광주 탄벌길` 하나만 묻는다(`…읍/면/동` 꼴 질의 제거).

**`report/ReportPlaces.kt`**

- `roadHintQueries(name)` — 접두어를 뗀 도로 이름에 그 시·군의 시·도·구 이름을 붙인 질의를 만든다(내장 `towns.tsv` 의 시군구에서 유도):
  - `광주탄벌길` → `광주시 탄벌길` · `경기 광주시 탄벌길` · `광주 탄벌길` · `경기도 광주시 탄벌길`
  - `용인양지로63번길` → `용인시 처인구 양지로63번길` · `용인시 기흥구 …` · `용인시 수지구 …` · `경기 용인시 처인구 …` · `용인시 양지로63번길` · `용인 양지로63번길`
  - `광주`(광주광역시와 이름이 겹침)는 내장표에서 `sgg` 가 `광주시` 인 행만 골라 도를 붙인 질의를 함께 묻는다.
- `roadHintCandidates` — 이 질의들은 기본 후보가 없거나 주소로 거부됐을 때만(`doGeocode` 의 `extra` 풀, `regionQualifiedCandidates` 와 합침) 묻고, `verifiedByName` → `checkCandidate` → `roadInAddress` 로 **역변환 주소에 그 도로 이름이 있는 후보(CONFIRMED)만** 채택한다. 없는 도로의 fuzzy·광주광역시 fuzzy·다른 시 같은 이름 도로는 버린다.
- `roadTownPoint` (+`townRoot`) — 지오코딩이 아무것도 못 주면(지하·비행기모드·예산 소진) 도로 뿌리(`roadStem`: `탄벌`·`양지`)와 **같은 이름의 법정동·읍·면**을 내장표에서 찾는다: `광주탄벌길` → 광주시 **탄벌동**(37.41730 / 127.23640) · `용인양지로63번길` → 용인시 **양지면**(37.24195 / 127.28867). 표에 없는 뿌리(`내정`·`광주내정로107번길`)는 null — 엉뚱한 동네를 지어내지 않는다. `resolve`·`resolveFor`·`knownOrFind` 의 `geocodeSmart` 다음에 붙였다.
- `doGeocode` 의 `verify`: **도로명 + 시·군 단서**가 있는 이름은 주소 확인이 `UNKNOWN`(주소를 못 읽음)이어도 버린다(CONFIRMED 만 채택).
- `GEOCODE_CACHE_VERSION` 7 → 8.

**기존 정확도 유지**: 접두어 없는 도로명(`내정로107번길` 등)의 규칙·질의·테스트는 그대로다. ① 이 찾아지면 20:29 분당 정자동 → 21:12 광주시 탄벌동(탄벌 동~송정동 ~2.7km 이웃) → 21:12 광주 송정동 → 21:12 용인시 양지읍으로 이어져 실제 동선과 맞는다.

### 회귀 테스트 (신규 8 · `report/PlacePickTest.kt` 3 + `report/ReportPlaceResolverTest.kt` 5)

- `PlacePickTest` ×3: `roadSplit`(광주탄벌길·용인양지로63번길·성남판교로·용인수지로·수원광교로·화성반월로·분당수서로·띄어 쓴 꼴 / 오매칭 방지 `성남대로`·`광주대로`·`의정부대로`·`성남로`·`내정로107번길` null) · `roadToken`/`roadInAddress`/`adminHints`/지역 단서 · `roadStem`·`regionSplits`/`splitQueries` (`광주탄`+`벌길`·`성남 대로` 를 만들지 않음).
- `ReportPlaceResolverTest` ×5:
  1. **1월 1일 재현** (`정자동 → 광주탄벌길` + `송정동(GPS) → 용인양지로63번길`) — ① 출발지 분당 정자동 · ① 도착지 광주시 탄벌길(오차 <1km) · `paidKm > 8` · ② 도착지 용인 양지로63번길(오차 <1km) · `paidKm > 15` · `광주시 탄벌길`·`용인시 처인구 양지로63번길` 류 질의가 나갔는지.
  2. `용인양지로63번길` — 원래 이름으로 안산의 같은 이름 도로가 돌아와도 지역 단서(`용인`)로 버리고 양지로63번길 채택.
  3. `광주광역시` fuzzy 만 돌아올 때 `경기 광주시 탄벌길` 질의로 찾아 채택.
  4. 지오코더 완전 실패 — `광주탄벌길` → 광주시 탄벌동(37.41730/127.23640) · `용인양지로63번길` → 용인시 양지면(37.24195/127.28867) · `내정로107번길`·`광주내정로107번길` → null.
  5. `성남대로` 는 접두어로 떼지 않고 그대로 찾는다 — `성남 대로`·`대로` 질의 없음.
- 기존 테스트 조정 1개: `v1_1_43 - 지오코딩 예산은 … 캐시 버전` 의 기대값 7 → 8.

## 2. 카카오T 경유 추가 화면 `있음`·`입력` 오인식 + `24,000 → 30,000` 역산 방지

### 제보 (2027-01-02 02:29 캡처 `attachments/2027-01-02/56097`·`56099`)

- `02:02` `카카오T 대리 후불` **`정자동 → 보정동` 24,000원** (실수익 18,408원) — 정상
- `02:07` `카카오T 대리 후불` **`보정동 → 있음 → 입력` 30,000원** (실수익 23,010원) — `02:02` 운행 중 경유를 넣으려고 카카오T 대리 기사용(`com.kakao.wheel.driver`)에서 경유를 누르자 새 콜로 한 건 더 잡혔다.
- 사용자: `"이게 3만 원이 아니라 처음에 잡았을 때 2만 4,000원짜리였잖아. … 경유를 누르면서 2만 4,000원 이렇게 찍혀 있으니까 역산해가지고 3만 원이 된 것 같아. 그렇게 안 바뀌게도 해줘."`

### 원인 — 두 겹

1. **경유 추가 화면의 칸 이름표가 떨어진 글자가 장소가 됐다**: 카카오T 경유 추가 폼의 `경유지 있음`·`도착지 입력` 에서 `cleanPlace` 가 이름표(`경유지`·`도착지`, `ALL_LABELS`)를 떼면 `있음`·`입력` 만 남는다. `있음`·`입력` 은 길이 2의 한글이라 `isPlaceLike` 를 그대로 통과해 `arrowRoute` 가 `보정동 → 있음 → 입력`(경유 `있음`, 도착지 `입력`) 을 만들었다. 경유 당시 원문은 이후 대기 화면으로 덮여 남아 있지 않다(`56099` 는 02:28:53 콜 대기 화면 15줄).
2. **그 화면의 `24,000원` 이 ÷0.8 역산됐다**: `24,000 ÷ 0.8 = 30,000원`.
   - `02:02` 정상: 카카오T 후불 화면 금액 **실제수익 19,200** → `Payout.netShownFor` → `fromNet` ÷0.8 = **총 24,000** · 수수료 4,800(20%) + 보험&세금 3.3% 792 → 실수익 18,408.
   - `02:07` 오인식: 경유 추가 화면에 보인 **`24,000원` 은 손님에게 받는 총 요금**인데, 화면에 후불 표시가 있어 카카오T 후불과 같은 ÷0.8 이 걸려 **30,000** · 수수료 6,000 + 보험&세금 990 → 실수익 23,010 이 됐다. 정상 콜 화면에서 이 값은 실제수익(19,200)인데, 경유 추가 **입력 폼**은 콜 카드가 아니라 총 요금을 보여 주는 화면이다.

### 수정 (`auto/CallScreenParser.kt`)

- **`FORM_UI_WORDS`** (경유·입력 폼의 상태·칸 이름표) — `isStatusOrSettingWord` 로 `isPlaceLike` 에서 거른다(띄어쓰기·양끝 장식을 뺀 **칸 전체**가 같은 낱말일 때만):
  `있음`·`없음`·`입력`·`미입력`·`추가`·`추가하기`·`경유있음`·`경유없음`·`경유입력`·`경유추가`·`경유추가하기`·`경유지있음`·`경유지없음`·`경유지입력`·`경유지추가`·`경유지추가하기`·`경유지선택`·`도착지입력`·`도착지미입력`·`출발지입력`·`출발지미입력`·`상세주소입력`·`경유지주소입력`.
  `정자동입력`·`추가식당`·`있음마트`·`입력약국` 처럼 지명 안에 든 글자는 그대로 장소다.
- **`ROUTE_INPUT_FORM_WORDS` + `isRouteInputFormLine`** — 화면에 `입력`·`미입력`·`도착지입력`·`출발지입력`·`경유지입력`·`경유지선택`·`도착지검색` 같은 **입력 자리표시**가 한 줄이라도 있으면 그 화면은 경유·주소 입력 폼이지 콜 카드가 아니다 → `parseAll` 이 **화면을 통째로** 비운다(역산 방지). 구간과 `24,000원` 이 같이 보이는 변형에서도 새 콜·역산이 생기지 않는다. `특이사항 입력`·`메모 입력` 같은 이름표는 글자가 달라 걸리지 않고, 정상 콜 화면에는 `입력` 자리표시가 없다.
- **유지**: 정상 카카오T `실제수익 → 총 요금` 역산 규칙(`19,200 P` → 24,000 · `50,000 P` → 62,500 · v1_0_69 `예상요금 50,000원` 후불 → 62,500)과 `정자동 → (실제 경유지) → 최종 도착지` 경유 콜 파싱, 중복 규칙(`findDrivenTwin` 등), `경유지 추가` 단추가 있는 정상 카카오T 운행 전 화면은 그대로다.

### 회귀 테스트 (신규 6 · `auto/CallScreenParserTest.kt` 5 + `auto/CallIntakeTest.kt` 1)

- `CallScreenParserTest` ×5:
  - `있음`·`없음`·`입력`·`미입력`·`추가`·`경유있음`·`경유없음`·`경유지있음`·`경유지없음`·`경유지추가`·`경유지입력`·`도착지입력`·`출발지입력`·`경 유 있 음` 이 출발지·도착지로 읽히지 않는다.
  - `02:07 보정동 → 있음 → 입력`(30,000원) · `경유지 있음 → 도착지 입력`(24,000원) · `경유지 있음`/`도착지 입력` 만 있는 폼 화면이 콜이 아니다.
  - `추가식당`·`있음마트`·`입력약국` 은 지명 안 글자라 그대로 장소다.
  - 진짜 경유 콜(화살표 `정자동 → 서현역 → 수원역`, 이름표 `출발/경유/도착`)과 `경유지 추가` 단추가 있는 정상 카카오T 화면이 그대로 읽힌다.
  - **역산 방지**: `정자동 → 보정동` + `24,000원` + `카드 | 확정` + `경유지 있음` + `도착지 입력` 폼 화면은 콜이 아니다(정상 화면 `19,200 P` 카드는 그대로 amount 19,200 · CARD).
- `CallIntakeTest` ×1: `02:02 정자동 → 보정동`(19,200 P 후불 → **총 24,000** · 20% 역산 유지) 뒤 `02:07` 경유 추가 화면 3가지 모양(`보정동 → 있음 → 입력 24,000원`, `경유지 있음 → 도착지 입력`, 폼 + `정자동 → 보정동 24,000원`)을 넣어도 **새 콜·새 운행이 0건**, 장부는 1건 · 총액 **24,000원 그대로**(30,000원으로 부풀지 않음).

### 구 파서 재현

`FORM_UI_WORDS` 와 `isRouteInputFormLine` 검사만 잠시 빼고 새 테스트를 돌려 실패를 확인한 뒤 되돌렸다:

- `입력 폼 화면이 콜로 읽히면 24,000원이 30,000원으로 역산됩니다: [(정자동 → 보정동, 24000)]`
- `있음 이 출발지로 읽히면 안 됩니다: [있음 → 보정동]`
- `24,000원짜리 경유 추가 화면도 콜이 아닙니다: [보정동 → 있음 → 입력]`

## 바뀐 파일

- `app/src/main/java/com/youngsu/daeriledger/report/PlacePick.kt` — `RoadSplit`·`LIVING_STEMS`·`roadSplit`·`roadStem`·`gluedRoad`·`isRoadShaped`, `roadToken`·`adminHints`·`regionSplits`·`splitQueries`
- `app/src/main/java/com/youngsu/daeriledger/report/ReportPlaces.kt` — `roadHintQueries`·`roadHintCandidates`·`roadTownPoint`·`townRoot`, `doGeocode` 의 `extra`/`verify`, `resolve`·`resolveFor`·`knownOrFind` 폴백, `GEOCODE_CACHE_VERSION` 8
- `app/src/main/java/com/youngsu/daeriledger/auto/CallScreenParser.kt` — `FORM_UI_WORDS`·`ROUTE_INPUT_FORM_WORDS`, `isStatusOrSettingWord`·`isRouteInputFormLine`·`parseAll` 차단
- `app/src/test/java/com/youngsu/daeriledger/report/PlacePickTest.kt` (+3) · `ReportPlaceResolverTest.kt` (+5, 캐시 버전 기대값 8)
- `app/src/test/java/com/youngsu/daeriledger/auto/CallScreenParserTest.kt` (+5) · `CallIntakeTest.kt` (+1)
- `app/build.gradle.kts` — `versionCode = 99` / `versionName = "1.1.58"` + 변경 주석
- 건드리지 않은 것: DB 스키마·권한·`proguard-rules.pro`·스토어 문안·`PlaceNormalizer`·`Payout`.

## 검증

- **단위·Robolectric 테스트 1,158개** (v1.1.57 1,144 + report 8 + parser 5 + intake 1) — **실패 0 · 건너뜀 0**. Robolectric 클래스별 청크 `--max-workers=1` 순차 실행.
  - auto **511** = `CallScreenParserTest` 240 · `CallIntakeTest` 152 · 나머지 9클래스 119 (`LogiDetailTest` 36 · `CallProgramsTest` 25 · `CallFastReadTest` 15 · `AutoRideBuilderTest` 14 · `ScreenDebounceTest` 10 · `ScreenScanThrottleTest` 8 · `CallDurationTest` 5 · `ManifestVisibilityTest` 4 · `CallNotifierAmountTest` 2)
  - data **284** (21개 클래스)
  - report **168** (`ReportPlaceResolverTest`·`PlacePickTest` 103 포함 11클래스)
  - overlay + settings + update + util **85** (`EdgeSnapTest` 16 · `FloatingStickerTest` 20 · `StickerPressTest` 6 · `AppPickerSeparationTest` 9 · `AppUpdateSafetyNetTest` 9 · `AppUpdateTest` 7 · `AppShareTest` 3 · `BackupFileKindTest` 3 · `RideListLabelTest` 6 · `RouteTextSplitTest` 6)
  - ui **110** (14클래스: `StatsRangeTest` 26 · `StatsScreenPeriodTest` 9 · `ReferralEventBannerTest` 15 · `SeenCallsCardTest` 10 · `AutoCardSettingsTest` 10 · `WorkPauseTest` 9 · `ReferralActivityTest` 8 · `RouteRowUiTest` 5 · `SisterAppsTest` 5 · `StickerSetupTest` 4 · `LedgerLinkActivityTest` 4 · `StickerAppsActivityTest` 3 · `TodayBannerTest` 1 · `TodayEmptyFabTest` 1)
- **`lintRelease`**: **0 errors / 522 warnings** (v1.1.57 과 동일, 신규 경고 없음)
- **서명 릴리스 AAB**: `downloads/daeri-ledger-v1.1.58.aab` · `downloads/daeri-ledger-release.aab` (같은 파일)
  - **8,484,485 bytes** · SHA-256 `49f4baf6a6b9fb5cd4e9b851f7bf6cf6f2e0db0a4ff28a0bdeba8f6b8a30e556`
  - 매니페스트 `versionCode=99` · `versionName=1.1.58` (bundletool dump manifest 로 확인)
  - 업로드 키 `CN=Topster, O=Topster, C=KR` SHA-256 `48:CE:06:87:23:3B:19:21:05:10:10:6C:A6:F3:43:DD:56:52:DA:13:39:7F:80:3F:64:8B:EC:F3:A3:8D:D0:E6`
- **실기기 미확인**: 에뮬레이터·`/dev/kvm` 없음 — 도로명 핀·선(`광주탄벌길`·`용인양지로63번길`)과 카카오T 경유 화면 차단은 Play 업데이트 뒤 실기기에서 확인한다.
- Play Console 제출은 하지 않았다 (`제출 39` 검토 중). 다음 단계로 `제출 39` 상태 확인 뒤 `제출 40`(v1.1.58) 진행.
