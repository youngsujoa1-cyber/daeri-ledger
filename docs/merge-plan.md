# 대리장부 Pro 기능 병합 계획 (2026-12-09 작성)

목표: **앱 하나(`com.youngsu.daeriledger`, 이름 `대리장부`)** 로 출시하고, Pro(`com.youngsu.daeriledger.pro`)의
자동 콜 인식·수수료 역산·콜밭·플로팅 아이콘·스티커 기능을 이 앱에 합친다. Pro 앱은 스토어에 올리지 않는다.
수익은 Pro 앱의 현재 광고 구성(하단 배너 + 전면 광고)을 **그대로** 가져오고 기능 잠금은 두지 않는다(사용자 결정 2026-12-09).

## 현재 격차 (2026-12-09 14:35 기준)
- Pro: `1.0.72-pro` / versionCode 40 / Kotlin 82개 / 테스트 505개
- 무료: `1.0.34` / versionCode 35 / Kotlin 52개 / Play Alpha 게시(12-05), 14일 테스트 12/11 종료 예정
- **Pro에만 있는 파일 33개** (`app/src/main/java/com/youngsu/daeriledger/` 기준)
  - `auto/` 11개: `CallCaptureService`, `CallScreenParser`, `CallIntake`, `CallPrograms`, `CallNotifier`,
    `AutoRideBuilder`, `AutoPermissions`, `PendingCallActionReceiver`, `ScreenDebounce`, `SeenCallBus`, `CallScreenLog`
  - `data/` 10개: `SeenCall`, `SeenCallStore`, `PlaceNormalizer`, `CallAmounts`, `CallSpot*` 4개, `SpotLocator`
  - `overlay/` 4개: `FloatingIconService`, `MiniCallPopup`, `StickerPress`, `EdgeSnap`
  - `ui/` 3개: `SeenCallsActivity`, `StickerToggle`, `StickerStyleDialog`
  - `ui/settings/WatchAppsActivity`, `ui/widget/RouteRowLayout`, `util/` 4개(`AppShare`, `BackupFileKind`, `RideListLabel`, `RouteTextSplit`)
- **무료에만 있는 파일 3개**: `data/BackupKind.kt`, `data/ReviewGate.kt`, `review/ReviewPrompt.kt`
  → 병합 후에도 유지한다(백업 종류·인앱 리뷰). Pro 쪽에 같은 역할 코드가 있으면 중복을 정리한다.

## 병합 순서 (한 번에 한 단계, 각 단계마다 빌드·테스트)
1. **기준 확정**: `projects/daeri-ledger`를 새 브랜치(`merge/pro-features`)로 연다. 무료 쪽 최신(1.0.34)과 Pro 최신(1.0.72)의 공통 파일 차이를 파일별로 확인해, 어느 쪽을 기준으로 할지 정한다(공통 파일은 Pro 쪽이 더 최신인 경우가 많다).
2. **데이터 계층 이식**: `SeenCall`, `SeenCallStore`, `PlaceNormalizer`, `CallAmounts`, `CallSpot*`, `SpotLocator` + DB 스키마(v7, `via_badge` 포함) 마이그레이션. 기존 무료 앱 사용자의 DB가 깨지지 않는지 v6→v7 경로를 테스트로 고정.
3. **자동 인식 계층 이식**: `auto/` 11개 + `AndroidManifest`의 접근성 서비스·포그라운드 서비스·리시버 등록, `strings.xml` 문구.
4. **UI 계층 이식**: `SeenCallsActivity`(떴던 콜 화면), `StickerToggle`, `StickerStyleDialog`, `WatchAppsActivity`, `RouteRowLayout`, 오버레이 4개(플로팅 아이콘·미니 팝업).
5. **광고·설정 정리**: Pro의 `ads/`(배너 + 전면) 설정을 그대로 이식, 무료의 인앱 리뷰(`ReviewGate`·`ReviewPrompt`)는 유지해 두 쪽이 겹치지 않게 정리.
6. **공개 전 점검**: 접근성 서비스 용도 고지 문구, Play 데이터 보안 양식(접근성·기기 내 저장) 갱신, 스토어 설명에 "콜 화면 자동 장부 기록" 명시.
7. **빌드·배포**: versionCode는 Play에 올라간 값보다 높게, `topster-upload.jks` 서명. Alpha 업로드 후 이영수 님 실기기 확인 → 프로덕션.

## 주의
- 무료 앱의 Play 비공개 테스트가 진행 중이므로(12/11 프로덕션 신청 예정) **병합은 출시 후 첫 업데이트**로 올린다. 출시 전 코드를 바꾸지 않는다.
- 접근성 권한은 사용자가 직접 켜야 하므로, 병합 후 첫 실행 시 안내 화면을 둔다.
- `local.properties`의 `KAKAO_JS_KEY`가 필요하다(없으면 콜밭 지도가 숨는다).
