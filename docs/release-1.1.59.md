# 대리장부 v1.1.59 (100) — 하루 운행 리포트 하단 중복 `합계` 줄 제거 (2027-01-02)

Play 제출은 하지 않았다 (사용자 확인 후 진행).

## 사용자 요청 (2027-01-02 10:55 KST, `#111186`)

- 첨부 이미지: `attachments/2027-01-02/56111-7b65a89dc7424038ad6d3e37d22f4c39.jpg`
- 원문: `"위에매출있는데 궂이 아래있을필요없을거같아"`
- 1월 1일 하루 운행 리포트(콜 4건)의 맨 아래 `합계  콜 4건 · 운행 94.1km · 공차 11.6km   160,000 / +팁 16,000` 영역에 빨간 동그라미.

## 수정 전 → 후

| | 전 (v1.1.58) | 후 (v1.1.59) |
|---|---|---|
| 맨 위 | `176,000원` · `실수익 144,000원 · 팁 16,000원` · `콜 4건 · 총 105.8km · 시간당 40,563원` | 그대로 |
| 요약 줄 거리 | `총 105.8km` | `총 105.8km (운행 94.1 · 공차 11.6)` — 하단에서 사라진 운행/공차 내역을 괄호로 합침 |
| 콜 행 | `#1~#4` 경로 · 프로그램 · 시각 · 거리 · 금액 · `+팁` | 그대로 |
| 하단 | 구분선 + `합계` + `콜 4건 · 운행 94.1km · 공차 11.6km` + 호박색 `160,000` + `+팁 16,000` | **없음** — 마지막 콜 행 아래 약 72px 여백 뒤 바로 꼬리말 |
| 꼬리말 | `대리장부 자동 기록 · 지도 © OpenStreetMap` / `대리장부 받기 — play.google.com/…` | 그대로 |
| 카드 높이 | 4콜 1,934px | 4콜 1,826px (**−108px**) |

- 하단에서 빠진 정보의 자리:
  - 운행/공차 거리 → 위쪽 요약 줄 괄호 `(운행 94.1 · 공차 11.6)` (거리를 잰 콜이 있을 때만. 공차가 0이면 `(운행 94.1)` 만, 좌표가 없으면 거리 칸 자체가 없다)
  - 지출 → 맨 위 실수익 줄 `실수익 … · 팁 … · 지출 …` (원래 있던 자리)
  - 콜 수 → 맨 위 `콜 N건` · 행별 금액·팁은 그대로
  - 총매출 합계(160,000)는 맨 위 큰 숫자 `176,000원(총수입 = 총매출 + 팁)`과 행별 금액 합으로 이미 보이며, 같은 금액 줄을 새로 만들지 않았다.

## 바뀐 파일

- `app/src/main/java/com/youngsu/daeriledger/report/ReportRenderer.kt`
  - `table()`: 하단 합계 블록(구분선 · `합계` · 콜 수/거리/지출 줄 · 호박색 총매출 · `+팁` 줄) 삭제. `rowTop` 을 그대로 돌려준다.
  - `heightFor()`: `TABLE_TOP + TABLE_HEADER + rows × ROW_HEIGHT + FOOTER_HEIGHT` 로 정리 — 합계 줄 몫(104px)이 빠져 카드가 짧아졌다. 마지막 콜 행 내용 밑변과 꼬리말 첫 줄 글자 꼭대기 사이 **72px** 여백.
  - `TABLE_TOP` · `TABLE_HEADER` · `ROW_CONTENT_BOTTOM` 상수 추가, `tableContentBottom(report, scale)` 추가(테스트용 — 마지막 콜 행 내용 밑변 y).
  - 쓰이지 않게 된 `DIVIDER` 색·`won()` 도우미 삭제.
- `app/src/main/java/com/youngsu/daeriledger/report/DayReportCalc.kt`
  - `Report.statsLine()`: `총 105.8km (운행 94.1 · 공차 11.6)` — `distanceBreakdown()` 추가. `kmNumber(km)` (`94.1`, 단위 없음) 추가, `kmText` 는 `kmNumber + "km"`.
  - `distanceLine()` 은 동선 지도 화면(`RouteMapActivity`) 요약 줄이 계속 쓰므로 그대로 둔다.
- `app/src/main/res/layout/activity_day_report.xml` — 주석만 갱신. 앱 화면에는 별도 `합계` 뷰가 없다 — 화면은 `ReportRenderer` 가 그린 **비트맵 한 장**을 그대로 보여 주므로(하단은 `ImageButton`/버튼 칸뿐) 그림에서 줄을 없앤 것이 앱 화면에도 그대로 적용된다.
- `app/src/main/java/com/youngsu/daeriledger/ui/report/DayReportActivity.kt` — 변경 없음(같은 비트맵을 표시).
- `app/src/test/java/com/youngsu/daeriledger/report/ReportRendererTest.kt` — +2
  - `마지막 콜 행 아래에는 합계 줄 없이 꼬리말 여백만 남는다` — 마지막 콜 행 밑변과 꼬리말 글자 꼭대기 간격 48~100px(실제 72px), 카드가 합계 줄만큼 짧아졌는지, 링크 줄이 카드 밖으로 안 나가는지.
  - `운행·공차 거리를 합친 요약 줄이 한 줄에 다 들어간다` — 괄호 내역 포함 여부 + 27px 글자로 카드 폭(1000px) 안에 들어가는지(`measureText`).
- `app/src/test/java/com/youngsu/daeriledger/report/ReportRendererTest.kt` 의 `ReportRendererPixelTest` — +1
  - `카드 맨 아래에는 합계 금액이 더 그려지지 않는다` — 마지막 콜 행 아래 픽셀에 예전 합계 금액의 호박색(`0xFFFFC24B`)이 **0개**, 꼬리말 두 줄은 그대로 보이는지.
- `app/src/test/java/com/youngsu/daeriledger/report/DayReportCalcTest.kt` — 기존 2개 테스트의 `statsLine()` 검증을 새 꼴로 갱신
  - 거리 테스트: 요약 줄 전체가 `콜 2건  ·  총 …km (운행 … · 공차 …)  ·  시간당 …원` 인지.
  - 도착지 좌표 없는 테스트: 공차 없이 `(운행 …)` 만 들어가고 `공차` 가 없는지.
- `app/build.gradle.kts` — `versionCode = 100` / `versionName = "1.1.59"` + 변경 주석.
- 건드리지 않은 것: DB 스키마·권한·`proguard-rules.pro`·스토어 문안·동선 지도(`RouteMapActivity`/`RouteMapView`)·`distanceLine()`.

## 검증

- **단위·Robolectric 테스트 1,161개 / 69클래스 — 건너뜀 0** (v1.1.58 1,158 + 신규 3)
  - auto **511** (11클래스: `CallScreenParserTest` 240 · `CallIntakeTest` 152 · 나머지 9클래스 119)
  - data **284** (21클래스)
  - report **171** (13클래스: `ReportPlaceResolverTest` 71 · `PlacePickTest` 32 · `DayReportCalcTest` 26 · `ReportRendererTest` 13 · `ReportRendererPixelTest` 5 · 나머지 7클래스 24)
  - overlay **42** (3) · settings **9** (1) · update **16** (2) · util **18** (4)
  - ui **110** (14클래스: `StatsRangeTest` 26 · `StatsScreenPeriodTest` 9 · `ReferralEventBannerTest` 15 · `SeenCallsCardTest` 10 · `AutoCardSettingsTest` 10 · `WorkPauseTest` 9 · `ReferralActivityTest` 8 · `RouteRowUiTest` 5 · `SisterAppsTest` 5 · `StickerSetupTest` 4 · `LedgerLinkActivityTest` 4 · `StickerAppsActivityTest` 3 · `TodayBannerTest` 1 · `TodayEmptyFabTest` 1)
  - **예외 1건(기존 flake, 이번 변경과 무관)**: `ReferralActivityTest` 가 `LedgerLinkActivityTest` 바로 뒤 같은 JVM 청크에서 돌면 `IllegalStateException: Illegal connection pointer 198` (Robolectric SQLite 연결 포인터가 앞 테스트의 `LedgerLinkActivity` 백그라운드 `refresh()` 러너블과 섞임)로 1개 실패, **단독 실행하면 8/8 통과**. v1.1.58 릴리스에서 바뀐 report 코드와 무관한 순서 의존 flake.
- **`lintRelease`**: **0 errors / 522 warnings** (v1.1.57·1.1.58 과 동일, 신규 경고 없음)
- **미리보기 렌더 확인**: `DayReportPreviewTest` → `app/build/report-previews/day-report-online.png` (10콜 · OSM 타일) — 하단 합계 없음, 요약 줄 `콜 10건 · 총 215.8km (운행 111.9 · 공차 104.0) · 시간당 28,709원` 한 줄 유지, 마지막 행과 꼬리말 사이 여백 자연스러움.
- **서명 릴리스 AAB**: `downloads/daeri-ledger-v1.1.59.aab` · `downloads/daeri-ledger-release.aab` (같은 파일)
  - **8,483,478 bytes** · SHA-256 `447535b26d8892bb57f2dc8ae5d859de0ffa374394ead6b7a015e60e882179ff`
  - 매니페스트 `versionCode=100` · `versionName=1.1.59` (bundletool dump manifest 로 확인)
  - 업로드 키 `CN=Topster, O=Topster, C=KR` SHA-256 `48:CE:06:87:23:3B:19:21:05:10:10:6C:A6:F3:43:DD:56:52:DA:13:39:7F:80:3F:64:8B:EC:F3:A3:8D:D0:E6`
- **실기기 미확인**: 에뮬레이터·`/dev/kvm` 없음 — 실제 폰에서 리포트 화면·공유 이미지는 Play 업데이트 뒤 확인한다.
- Play Console 제출은 하지 않았다.
