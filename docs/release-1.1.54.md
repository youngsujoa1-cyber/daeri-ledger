# 대리장부 v1.1.54 (95) — 인앱 업데이트 안전망 · 3시간 재알림 · 버튼 시인성 (2026-12-29)

## 왜

- 2026-12-29 16:32~17:45 사용자 제보:
  1. 본인 폰(`1.1.52`, APK 덮어 설치)과 다른 폰(`1.1.30`, Play 설치) 모두 Play 스토어엔 `업데이트` 버튼이
     보이는데 앱을 열면 인앱 업데이트 팝업이 뜨지 않았다.
  2. 원인은 `v1.1.48` 의 `IMMEDIATE` 변경이 아니라 **Google Play 인앱 업데이트 API(`appUpdateInfo`) 자체의
     캐시 시차 / 조용한 실패**다.
  3. 사용자 요청:
     - `"일정 시간 지났다가 들어가면 다시 알려주는 기능으로 해 줘."`
     - `"그 버튼을 좀 진하게 해 가지고 확실하게 보이게끔 해 줘. 저번에 거 보니까 첫 번째 버튼은 보이는데
       두 번째 게 좀 약간 투명하게 돼 있더라고."`
     - (홈 이벤트 배너의 보조 버튼 `순위 보기` 가 투명 배경 + 1dp 테두리라 흐려 보이던 것도 같은 결로 수정)

## 수정

### 1. `update/AppUpdate.kt` — Play 가 놓쳐도 직접 확인하는 안전망 + 3시간 쿨다운

- **3시간 쿨다운** — `COOLDOWN_MS = 3 * 60 * 60 * 1000L`
  - 안내(Play 시트 · 한 줄 안내 · 스토어 안내 창)를 **띄우거나 닫은 시각**을 `SharedPreferences("app_update")`
    `last_prompt_at` 에 남긴다 (`markPrompt`). 스토어 페이지를 읽은 시각은 `last_check_at` (`markChecked`).
  - `shouldRecheck(now, lastAt, cooldownMs)` — `lastAt <= 0`(한 번도 없음)이면 true, `now - lastAt >= cooldownMs` 면 true.
  - `recheckDue(context, now)` — `onResume` 에서 다시 확인할 때인가(마지막 안내·닫기 뒤 3시간).
  - **방금 닫고 돌아온 직후엔 재프롬프트 금지 유지**: `resume()` 은 3시간이 지나지 않았으면 아무것도 띄우지 않는다.
- **스토어 버전 직접 확인 안전망** — Play Core `appUpdateInfo` 가 실패하거나 `UPDATE_NOT_AVAILABLE`·`UNKNOWN`
  (또는 `IMMEDIATE`·`FLEXIBLE` 둘 다 막힘)일 때만 뒤에서 돈다. **Play 공식 `IMMEDIATE`(한 번 탭) 우선 흐름은 그대로.**
  - `STORE_PAGE_URL = https://play.google.com/store/apps/details?id=com.youngsu.daeriledger&hl=ko`
  - 백그라운드 스레드(`DaeriLedgerStoreUpdate`)에서 `HttpURLConnection` + `Accept-Encoding: gzip`(약 190 KB)으로
    읽는다. 연결·읽기 5초, 전체 5초 타임아웃, `runCatching` — 절대 앱을 막거나 던지지 않는다.
  - `parseStoreVersion(html)` — 페이지의 버전 칸 `"141":[[["1.1.53"]],...]` 에서 게시된 `versionName` 만 읽는다
    (출시 노트 글 속 버전 숫자는 무시).
  - `isNewerVersion(remote, local)` — 자리마다 **숫자 비교**(`1.1.9 < 1.1.10`, `-debug` 꼬리 무시, 못 읽으면 false).
  - 더 새 판이면 **`showStoreUpdateDialog(activity, version)`** — `dialog_store_update.xml` 의 MaterialAlertDialog:
    - `업데이트` (`storeUpdateGo`) — **불투명 앰버 채움 `@color/accent` + `@color/bg` 글자**, 15sp bold, 48dp
    - `닫기` (`storeUpdateClose`) — **불투명 `@color/surface_high` 채움 + 앰버 1.5dp 테두리 + `@color/text_primary` 글자**
    - `업데이트` → `openPlayStore(activity)`(`market://details?id=…`, 실패 시 웹 주소) · `닫기`·뒤로가기·바깥 터치 → `markPrompt` (3시간 숨김)
  - 단위 테스트(`daeri.unitTests=true`)에서는 네트워크를 건드리지 않는다 (`storeVersionFetcherForTest` 로만 주입).
- **onResume 재확인**: 화면이 다시 보일 때 3시간이 지났으면 `appUpdateInfo` 를 다시 보고, `UPDATE_AVAILABLE` 이어도 다시 안내한다.
  - `claimCheckSlot()` — 10초 안에 `check()`(onCreate 직후)와 `resume()`(onResume)이 겹쳐 불려도 한 번만 확인한다.
  - `handleResumeState()` — 내려받은 판(`지금 재시작`) · 진행 중인 즉시 업데이트 시트 이어 붙이기는 종전대로.
  - `handleInfo()` 가 `InfoResult(ANNOUNCED/UNSUPPORTED/NONE)` 를 돌려줘 `afterPlayInfo()` 가 스토어 안전망으로 넘긴다.
    `Flow.NONE`(새 판은 있는데 인앱 시트를 못 띄움)이면 스토어 확인이 안 되거나 새 판이 없을 때만 종전 스토어 링크 한 줄 안내.

### 2. `res/layout/activity_main.xml` — 홈 이벤트 배너 `순위 보기`(`eventBannerShowRank`)

| | 이전 (v1.1.47) | 지금 (v1.1.54) |
|---|---|---|
| `app:backgroundTint` | `@android:color/transparent` | **`@color/accent_dim`** (라이트 `#FFF0D2` / 다크 `#4A3A12` — 불투명 앰버 톤) |
| `app:strokeWidth` | `1dp` | **`1.5dp`** (`@color/accent`) |
| `app:rippleColor` | `@color/accent_dim` | `@color/accent` |
| 글자·높이 | `@color/accent` 12sp bold · 34dp | 그대로 (`초대하기` 앰버 채움과 나란히 또렷하게) |

### 3. 버전

- `app/build.gradle.kts`: **`versionCode = 95` / `versionName = "1.1.54"`** + 변경 주석.
- 파싱·정산·DB(v11)·투폰 묶기 로직 무변경 · 새 권한 0개 · `proguard-rules.pro` 무변경.

## 검증

- **단위 테스트 총 1,099개 통과** (기존 1,090 + 신규 9), 실패 0
  - update 16 (AppUpdateTest 7 + 신규 `AppUpdateSafetyNetTest` 9) · report 160 · auto 495 · data+overlay+settings+util 353 · ui 75
  - 신규 `AppUpdateSafetyNetTest` ×9:
    1. `isNewerVersion` 숫자 자리 비교 (`1.1.54>1.1.53`, `1.1.9<1.1.10`, `-debug` 꼬리, 못 읽는 값 false)
    2. `shouldRecheck` 3시간 쿨다운 경계 (2시간 59분 59.999초 false · 정확히 3시간 true · `lastAt=0` true)
    3. `parseStoreVersion` 실제 Play 페이지 모양 `"141":[[["1.1.53"]]]` · 출시 노트 속 `v1.1.99` 무시 · 칸 없음·비숫자 null
    4. `markPrompt`/`recheckDue` — 방금 닫음 false · 3시간 뒤 true
    5. `onResume` 3시간 쿨다운 — 방금 닫은 시각 유지, 3시간 지난 뒤 복귀 호출이 앱을 죽이지 않음(네트워크 없음)
    6. 스토어 안내 창 버튼 — `업데이트` 채움 `accent`·글자 `bg` / `닫기` 채움 `surface_high`(알파 255)·테두리 `accent`·>1dp·글자 `text_primary` / 본문에 `1.1.54` / 중복 표시 차단
    7. `업데이트` → `market://details?id=com.youngsu.daeriledger` 인텐트 · 닫힘 · `닫기` → 3시간 숨김
    8. `onStoreVersion` — 못 읽음(안내·기록 없음) / 낮은 판(안내 없음, `last_check_at` 기록) / 새 판 `9.9.9` → 앰버 안내 창
    9. `activity_main.xml` `eventBannerShowRank` `backgroundTint` = `accent_dim`(알파 255, transparent 아님) · 테두리 `accent`·>1dp · 글자 `accent` · `초대하기` 는 그대로 `accent`
- **`lintRelease`: 0 errors / 517 warnings** (신규 경고는 `dialog_store_update.xml` HardcodedText 4건 — 다른 레이아웃과 같은 기존 방식)
- 기존 테스트 변경 없음 — 1,090개 그대로 통과
