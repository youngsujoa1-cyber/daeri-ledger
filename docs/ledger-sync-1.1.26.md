# 투폰·쓰리폰 묶기 (v1.1.26 · versionCode 67 / v1.1.28 오늘만 올리기 · 429 분산)

폰 2~3대가 **하나의 일지를 실시간으로 함께 쓰는** 기능. 무료 한도(Spark) 안에서 돌도록 Firebase SDK 없이
`HttpURLConnection` + `JSONObject` 로 Auth(REST)와 Firestore(REST)를 직접 부른다 (`SpotCloud.kt` 와 같은 방식).

## 무엇이 같아지고 무엇은 폰마다 다른가

| 같아지는 것 (일지에 올라감) | 폰마다 따로 (이 폰에만) |
|---|---|
| 탄 콜(운행 기록), 지출, 휴무일(달력) | 운행 중 / 퇴근 정지 스위치 |
| 달력·통계·백업(같은 DB 에서 나옴) | 떴던 콜 목록 (`seen_calls`) |
| 교차 기기 중복 콜 방지 | 어플 스티커 설정, 앱 설정 |

## 화면

설정 → **투폰·쓰리폰 묶기** (`ui/settings/LedgerLinkActivity.kt`, `res/layout/activity_ledger_link.xml`)

- 기기 카드(최대 3대: 메인폰 · 보조폰 · 3번 폰) — 모델명(`Build.MODEL`), 지금 이 폰 표시, 마지막 맞춤 시각
- **이 폰의 일지 만들기** → 20자 일지 id 를 만들고 **오늘 영업일 이후** 기록만 올림(`markAllDirty`, v1.1.28)
- **6자리 코드로 묶기** — 메인폰이 만든 코드(10분 유효)를 입력하면 그 일지에 합류(빈 자리 있을 때, 최대 3대)
- **폰 한 대 더 묶기 · 6자리 코드** — 메인폰에서 코드를 만들어 보여 줌(남은 시간 표시)
- **구글 로그인으로 연결** — 1탭으로 같은 계정 연결. 앱을 지웠다 다시 깔거나 새 폰이어도 같은 구글 계정으로 일지가 돌아옴
  (자리가 있으면 새 기기로 합류, 3대가 꽉 차 있으면 같은 구글 계정의 예전 폰 자리를 대신함)
- **지금 맞추기**(수동 동기화), 기기 카드 길게/탭 → 그 기기 묶기 해제, **이 폰 묶기 해제**

## 저장 구조 (DB v10)

- `rides` · `expenses` 에 `sync_id`(UUID) · `updated_at` · `dirty` · `origin`(기기 id) 칸 추가
- `off_days` 에 `updated_at` · `dirty` 추가 (`sync_id` 는 `off_YYYY-MM-DD`)
- `sync_tombstones(sync_id, kind, deleted_at, dirty)` — 지운 기록 표시(삭제 전파용). 실제 삭제 대신 tombstone 을 남긴다
- v9 → v10 마이그레이션: 기존 기록에 UUID 를 채우고 `updated_at = created_at`, `dirty = 0` (묶기 전에는 아무것도 안 올라감)

## Firestore 구조 (`docs/firestore-rules-v1.1.26.rules`)

```
ledger_groups/{groupId}
  ownerUid, createdAt, updatedAt
  memberUids: { <uid>: true }                      ← map (updateMask 로 한 사람씩 더하고 뺌)
  devices:    { <deviceId>: { uid, model, joinedAt, lastSyncAt, googleUid } }   ← 최대 3
  entries/{syncId}
    kind: "ride" | "expense" | "off_day"
    updatedAt: millis, deleted: bool, origin: deviceId, payload: JSON 문자열
pair_codes/{6자리}       → groupId, uid, deviceId, createdAt, expiresAt (10분, get 만 허용 · list 금지)
ledger_members/{uid}     → groupId, updatedAt   (재설치·새 폰에서 구글 계정으로 일지 찾기)
```

보안 규칙 요약
- `ledger_groups` 읽기·항목 읽기/쓰기: `request.auth.uid in resource.data.memberUids` (구성원만)
- 합류(비구성원 update): `memberUids` 에 자기 uid 하나만 더하고, `devices` 에 한 대만 더할 때, 그리고 현재 `devices.size() < 3`
- 항목 삭제는 금지 — `deleted=true` tombstone 으로만 지운다(되살아나지 않게)
- `spot_reports` 규칙은 기존 그대로

## 동기화 방식 (`LedgerSyncManager.kt`)

- **당기기(pull)**: `entries` 에서 `updatedAt > lastSyncAt - 10초` 델타만 `runQuery` 로 200건씩, `(updatedAt, __name__)` 커서로 페이지
- **올리기(push)**: `dirty=1` 인 운행·지출·휴무일·tombstone 을 `:commit` 으로 200건씩, 배치 사이 450ms 쉬고 한 번에 운행 5배치(1,000건)까지(최신 먼저). 429(무료 한도)를 만나면 60초 → 3분 → 10분 쉬며 올리기만 건너뛰고 내려받기는 계속 돈다 (v1.1.28)
- **깨우는 시점**: 앱이 화면에 있으면 8초 간격 가벼운 확인 + 화면이 켜질 때(`onAppForeground`) 즉시, 로컬 기록이 바뀌면 600ms 뒤(debounce), 수동 `지금 맞추기`
- **오프라인**: `dirty=1` 로 남아 있다가 연결이 돌아오면 다음 주기에 그대로 올라감
- **합치기 규칙**: `updated_at` 이 큰 쪽이 이긴다(Last-Write-Wins). 이 폰에서 못 올린 변경(`dirty`)이 시각이 같으면 이 폰 것을 지킴.
  tombstone 이 같은 시각 이상이면 되살리지 않음
- **교차 기기 중복 콜 방지**: 동기화 뒤 24시간 내 기록 중 서로 다른 기기(`origin`)가 잡은, 같은 플랫폼·같은 요금·같은 출발/도착 요약(`sameMomentPlace`)·10분 이내 콜을 중복으로 보고
  먼저 적힌 쪽(같은 시각이면 `sync_id` 순)을 남기고 진 쪽은 tombstone(`deleted_at = 진 쪽 updated_at + 1`)으로 지운다. 묶여 있던 떴던 콜(`seen_calls.ride_id`)은 이긴 기록으로 옮긴다
- 첫 묶기 때는 **오늘 영업일 이후** 기록만 `markAllDirty(now)` 로 올라간다 (v1.1.28 — 5년치 12,038건을 전부 올리다 Firestore 429 무료 한도에 걸려 범위를 오늘로 좁힘). 옛날 기록은 이 폰에만 남고, 폰을 바꿀 때는 JSON 백업/복원으로 옮긴다. v1.1.27 이 전체를 `dirty=1` 로 만들어 둔 DB 는 업데이트 뒤 첫 동기화에서 옛날 것부터 한 번만 `dirty=0` 으로 정리한다

## 인증 (REST)

- 익명 Firebase 계정 자동 (`signUp?key=`) → `uid`, `idToken`, `refreshToken`
- 구글 로그인: `play-services-auth` 의 `GoogleSignIn` 로 ID 토큰만 받아 `accounts:signInWithIdp` 로 Firebase 세션 교환
  - 웹 클라이언트 id 는 `local.properties` 의 `GOOGLE_WEB_CLIENT_ID` → `BuildConfig.GOOGLE_WEB_CLIENT_ID`
  - Firebase Auth 에 Android 앱 `com.youngsu.daeriledger` 의 SHA-1 두 개 등록: 업로드 키 + Play 앱 서명 키
- GCP API 키 제한에 Identity Toolkit · Token Service API 추가 필요 (이미 반영)
