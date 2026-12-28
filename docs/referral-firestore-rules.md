# 이달의 추천왕 — Firestore 보안 규칙 (v1.1.45)

`대리장부 v1.1.45 (86)` 의 **무로그인 초대 코드 + 실시간 추천왕 순위표**가 쓰는 Firebase Firestore 컬렉션과
보안 규칙입니다.

> **v1.1.46 (87) — 오픈 기념 1차 이벤트 기간 통합**
> `2026-12-01 00:00:00 KST ~ 2027-01-30 23:59:59 KST`(2027년 1월 30일 토요일 밤 12시 마감)의 인정 이벤트는
> KST 달이 `2026-12`·`2027-01` 로 갈리지 않도록 **`month = "2027-01"` 하나로 기록·집계**합니다
> (앱 `ReferralCode.eventPeriodKey`). 규칙의 `month` 정규식 `^[0-9]{4}-[0-9]{2}$` 를 그대로 통과하므로
> **규칙은 바꿀 필요가 없습니다.** 마감 뒤(`2027-01-31 00:00:00 KST` 부터)에는 앱의 홈 이벤트 배너·안내 팝업을 숨기고,
> `2027-02-01` 부터는 다시 KST 달(`2027-02`, …)로 집계합니다. 프로젝트는 기존 공용 콜밭·투폰 묶기와 같은 **`daeri-ledger-spots`** (Spark 무료 플랜)입니다.

## 1. 추가되는 컬렉션 2개

| 컬렉션 | 문서 id | 들어가는 값 | 앱이 하는 일 |
|---|---|---|---|
| `referral_profiles/{code}` | 내 초대 코드 6자리 (`[2-9A-HJ-NP-Z]{6}` — 0·O·1·I 없음) | `code`(string) · `nickname`(string, 1~12자) · `ownerHash`(string, 32자리 소문자 hex = 기기 해시) · `createdAt`(timestamp) · `updatedAt`(timestamp) | **get** (코드 존재 확인·순위표 닉네임 읽기) · **create** (처음 프로필 올리기) · **update** (닉네임 바꾸기, ownerHash·createdAt 불변) |
| `referral_events/{eventId}` | `32자리 기기해시` (친구 기기 해시 — 기기당 평생 한 줄) | `month`(string KST `YYYY-MM`, 인정된 달) · `inviterCode`(string, 초대한 사람 코드) · `refereeHash`(string, 32자리 hex = 문서 id) · `qualifiedAt`(timestamp) | **get / list** (그 달 이벤트를 `month ==` 로 조회해 순위표 계산) · **create** (친구가 운행 3건을 채운 순간 한 번) |

- 문서 id 가 **친구 기기 해시**라서 같은 기기는 달이 바뀌어도 **평생 한 줄만** 생깁니다 (두 번째 create 는 409 `ALREADY_EXISTS`, 앱은 성공으로 처리). 그 달 순위표는 `month` 필드(KST `YYYY-MM`, 운행 3건을 채운 순간의 달)로 모읍니다.
- 동점 tie-break 시각은 필드가 아니라 Firestore 가 문서에 자동으로 붙이는 **`createTime`(서버 시각)** 을 읽습니다 — 클라이언트 시계를 믿지 않습니다.
- 앱의 초대 코드 입력은 **기기당 평생 1회**(SharedPreferences `referral.entered_code`)이고, 본인 코드는 앱에서 먼저 막습니다. 규칙에서도 `ownerHash != refereeHash` 와 초대한 사람 프로필 존재 여부를 확인합니다.
- 로그인(`request.auth`) 없이 동작하는 공개 읽기·제한 쓰기 구조입니다 (기존 `spot_reports` 와 같은 방식). `DELETE` 는 규칙으로 막혀 있습니다.

## 2. Firebase 콘솔에서 할 일

Firebase 콘솔 → 프로젝트 **`daeri-ledger-spots`** → **Firestore Database → 규칙(Rules)** 탭 →
아래 **전체 규칙(3장)** 을 그대로 붙여넣고 **게시(Publish)**.

> 기존 규칙(`docs/firestore-rules-v1.1.26.rules`)은 한 줄도 바꾸지 않았고, 맨 아래 catch-all
> `match /{document=**} { allow read, write: if false; }` **바로 위**에 이달의 추천왕 블록만 새로 들어갑니다.
> 규칙을 게시하기 전에는 앱이 프로필·순위표를 못 읽어 `순위표를 못 불러왔어요` / `프로필 형식이 서버 규칙에 맞지 않아 거절됐어요` 같은 안내를 보여 줄 뿐, 앱이 죽지는 않습니다.

### 2-1. 새 블록만 (기존 규칙 사이에 이미 붙여 둔 경우)

```javascript
    // ============================================================ 이달의 추천왕 (v1.1.45)
    // referral_profiles/{code} — 초대 코드 주인 프로필. 누구나 그 문서 하나를 읽고(get), 만들기·닉네임 바꾸기만.
    //   list(목록 훑기)와 delete 는 막는다.
    function referralCodeOk(c) {
      return c is string && c.matches('^[2-9A-HJ-NP-Z]{6}$');
    }
    function referralProfileOk(d) {
      return d.keys().hasAll(['code','nickname','ownerHash','createdAt','updatedAt'])
        && d.keys().hasOnly(['code','nickname','ownerHash','createdAt','updatedAt','app'])
        && referralCodeOk(d.code)
        && d.nickname is string && d.nickname.size() >= 1 && d.nickname.size() <= 12
        && d.ownerHash is string && d.ownerHash.matches('^[0-9a-f]{32}$')
        && d.createdAt is timestamp
        && d.updatedAt is timestamp;
    }
    match /referral_profiles/{code} {
      allow get: if referralCodeOk(code);
      allow list: if false;
      allow create: if referralCodeOk(code)
        && referralProfileOk(request.resource.data)
        && request.resource.data.code == code;
      allow update: if referralCodeOk(code)
        && referralProfileOk(request.resource.data)
        && request.resource.data.code == resource.data.code
        && request.resource.data.ownerHash == resource.data.ownerHash
        && request.resource.data.createdAt == resource.data.createdAt;
      allow delete: if false;
    }

    // referral_events/{32자리 기기해시} — 친구가 운행 3건을 채운 순간 한 줄. 누구나 읽고(get·list), 만들기(create)만.
    //   문서 id 가 친구 기기 해시라 같은 기기는 달이 바뀌어도 평생 한 줄만 생긴다 (그 달은 month 필드로).
    //   초대한 사람의 프로필이 있어야 하고(없는 코드 차단), 자기 코드로는 인정할 수 없다.
    function referralEventOk(eventId, d) {
      return eventId.matches('^[0-9a-f]{32}$')
        && d.keys().hasAll(['month','inviterCode','refereeHash','qualifiedAt'])
        && d.keys().hasOnly(['month','inviterCode','refereeHash','qualifiedAt','app'])
        && d.month is string && d.month.matches('^[0-9]{4}-[0-9]{2}$')
        && d.inviterCode is string && referralCodeOk(d.inviterCode)
        && d.refereeHash is string && d.refereeHash == eventId
        && d.qualifiedAt is timestamp
        && exists(/databases/$(database)/documents/referral_profiles/$(d.inviterCode))
        && get(/databases/$(database)/documents/referral_profiles/$(d.inviterCode)).data.ownerHash != d.refereeHash;
    }
    match /referral_events/{eventId} {
      allow get, list: if true;
      allow create: if referralEventOk(eventId, request.resource.data);
      allow update, delete: if false;
    }
```

### 2-2. 전체 규칙 — 콘솔에 통째로 붙여넣는 용도 (기존 v1.1.26 규칙 + 위 블록)

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {

    // ============================================================ 공용 콜밭 (기존 그대로 — v1.1.26 에서 바꾸지 않는다)
    function isValidReport(d) {
      return d.keys().hasAll(['name','kind','lat','lng','address','note','deviceHash','createdAt'])
        && d.keys().hasOnly(['name','kind','lat','lng','address','note','deviceHash','createdAt','app'])
        && d.name is string && d.name.size() >= 1 && d.name.size() <= 60
        && d.kind is string && d.kind.size() <= 20
        && d.lat is number && d.lat >= 33.0 && d.lat <= 39.0
        && d.lng is number && d.lng >= 124.0 && d.lng <= 132.0
        && d.address is string && d.address.size() <= 200
        && d.note is string && d.note.size() <= 300
        && d.deviceHash is string && d.deviceHash.size() >= 8 && d.deviceHash.size() <= 64
        && d.createdAt is timestamp;
    }
    match /spot_reports/{reportId} {
      allow read: if true;
      allow create: if isValidReport(request.resource.data);
      allow update, delete: if false;
    }

    // ============================================================ 투폰·쓰리폰 묶기 (v1.1.26)
    function signedIn() {
      return request.auth != null;
    }
    function groupDoc(gid) {
      return get(/databases/$(database)/documents/ledger_groups/$(gid));
    }
    function isMember(gid) {
      return signedIn() && request.auth.uid in groupDoc(gid).data.memberUids;
    }
    function isDeviceEntry(d, uid) {
      return d is map
        && d.keys().hasAll(['uid','model','joinedAt'])
        && d.uid == uid
        && d.model is string && d.model.size() <= 60
        && d.joinedAt is number;
    }
    function entryOk(e) {
      return e.keys().hasAll(['kind','updatedAt','deleted','origin','payload'])
        && e.kind in ['ride','expense','off_day']
        && e.updatedAt is number && e.updatedAt > 0
        && e.deleted is bool
        && e.origin is string && e.origin.size() <= 40
        && e.payload is string && e.payload.size() <= 8000;
    }

    // 로그인한 사람(uid)마다 어느 일지에 속했는지 한 줄 — 자기 것만 읽고 쓴다 (재설치 복구의 열쇠)
    match /ledger_members/{uid} {
      allow get: if signedIn() && request.auth.uid == uid;
      allow list: if false;
      allow delete: if signedIn() && request.auth.uid == uid;
      allow create, update: if signedIn() && request.auth.uid == uid
        && request.resource.data.keys().hasAll(['groupId','updatedAt'])
        && request.resource.data.groupId is string && request.resource.data.groupId.size() <= 40
        && request.resource.data.updatedAt is number;
    }

    // 6자리 묶기 코드 — 아는 사람만 그 한 건을 읽을 수 있고(get), 목록으로 훑지 못한다(list 금지). 10분 뒤 만료
    match /pair_codes/{code} {
      allow get: if signedIn() && code.matches('^[0-9]{6}$')
        && resource.data.expiresAt is number
        && resource.data.expiresAt > request.time.toMillis();
      allow list: if false;
      allow create: if signedIn() && code.matches('^[0-9]{6}$')
        && request.resource.data.keys().hasAll(['groupId','uid','deviceId','createdAt','expiresAt'])
        && request.resource.data.uid == request.auth.uid
        && request.resource.data.groupId is string && request.resource.data.groupId.size() <= 40
        && request.resource.data.expiresAt is number
        && request.resource.data.expiresAt > request.time.toMillis()
        && request.resource.data.expiresAt <= request.time.toMillis() + 900000
        && request.auth.uid in groupDoc(request.resource.data.groupId).data.memberUids;
      allow update: if signedIn() && resource.data.uid == request.auth.uid;
      allow delete: if signedIn() && resource.data.uid == request.auth.uid;
    }

    // 일지 하나와 그 안의 항목(운행·지출·휴무일)
    match /ledger_groups/{gid} {
      allow get, list: if signedIn() && request.auth.uid in resource.data.memberUids;
      allow create: if signedIn()
        && gid.matches('^[A-Za-z0-9_-]{16,40}$')
        && request.resource.data.keys().hasAll(['ownerUid','createdAt','updatedAt','memberUids','devices'])
        && request.resource.data.ownerUid == request.auth.uid
        && request.resource.data.memberUids.keys().hasOnly([request.auth.uid])
        && request.resource.data.memberUids[request.auth.uid] == true
        && request.resource.data.devices.size() == 1
        && isDeviceEntry(request.resource.data.devices.values()[0], request.auth.uid);
      allow update: if signedIn() && (
        // 구성원의 갱신 — 기기 추가·빼기·마지막 맞춤 시각. 최대 3대
        (request.auth.uid in resource.data.memberUids
          && request.resource.data.ownerUid == resource.data.ownerUid
          && request.resource.data.createdAt == resource.data.createdAt
          && request.resource.data.devices.size() <= 3
          && request.resource.data.memberUids.size() <= 6)
        ||
        // 새 기기 합류 — 6자리 코드로 일지 id 를 받은 로그인 사용자 하나만, 빈 자리가 있을 때
        (!(request.auth.uid in resource.data.memberUids)
          && request.auth.uid in request.resource.data.memberUids
          && request.resource.data.memberUids[request.auth.uid] == true
          && request.resource.data.ownerUid == resource.data.ownerUid
          && request.resource.data.createdAt == resource.data.createdAt
          && resource.data.devices.size() < 3
          && request.resource.data.memberUids.diff(resource.data.memberUids).addedKeys().hasOnly([request.auth.uid])
          && request.resource.data.memberUids.diff(resource.data.memberUids).addedKeys().size() == 1
          && request.resource.data.memberUids.diff(resource.data.memberUids).removedKeys().size() == 0
          && request.resource.data.memberUids.diff(resource.data.memberUids).changedKeys().size() == 0
          && request.resource.data.devices.diff(resource.data.devices).addedKeys().size() == 1
          && request.resource.data.devices.diff(resource.data.devices).removedKeys().size() == 0
          && request.resource.data.devices.diff(resource.data.devices).changedKeys().size() == 0)
      );
      allow delete: if false;

      match /entries/{entryId} {
        allow get, list: if isMember(gid);
        allow create, update: if isMember(gid) && entryOk(request.resource.data);
        allow delete: if false;   // 삭제는 tombstone(deleted=true) 으로만 — 되살아나지 않게
      }
    }

    // ============================================================ 이달의 추천왕 (v1.1.45)
    // referral_profiles/{code} — 초대 코드 주인 프로필. 누구나 그 문서 하나를 읽고(get), 만들기·닉네임 바꾸기만.
    //   list(목록 훑기)와 delete 는 막는다.
    function referralCodeOk(c) {
      return c is string && c.matches('^[2-9A-HJ-NP-Z]{6}$');
    }
    function referralProfileOk(d) {
      return d.keys().hasAll(['code','nickname','ownerHash','createdAt','updatedAt'])
        && d.keys().hasOnly(['code','nickname','ownerHash','createdAt','updatedAt','app'])
        && referralCodeOk(d.code)
        && d.nickname is string && d.nickname.size() >= 1 && d.nickname.size() <= 12
        && d.ownerHash is string && d.ownerHash.matches('^[0-9a-f]{32}$')
        && d.createdAt is timestamp
        && d.updatedAt is timestamp;
    }
    match /referral_profiles/{code} {
      allow get: if referralCodeOk(code);
      allow list: if false;
      allow create: if referralCodeOk(code)
        && referralProfileOk(request.resource.data)
        && request.resource.data.code == code;
      allow update: if referralCodeOk(code)
        && referralProfileOk(request.resource.data)
        && request.resource.data.code == resource.data.code
        && request.resource.data.ownerHash == resource.data.ownerHash
        && request.resource.data.createdAt == resource.data.createdAt;
      allow delete: if false;
    }

    // referral_events/{32자리 기기해시} — 친구가 운행 3건을 채운 순간 한 줄. 누구나 읽고(get·list), 만들기(create)만.
    //   문서 id 가 친구 기기 해시라 같은 기기는 달이 바뀌어도 평생 한 줄만 생긴다 (그 달은 month 필드로).
    //   초대한 사람의 프로필이 있어야 하고(없는 코드 차단), 자기 코드로는 인정할 수 없다.
    function referralEventOk(eventId, d) {
      return eventId.matches('^[0-9a-f]{32}$')
        && d.keys().hasAll(['month','inviterCode','refereeHash','qualifiedAt'])
        && d.keys().hasOnly(['month','inviterCode','refereeHash','qualifiedAt','app'])
        && d.month is string && d.month.matches('^[0-9]{4}-[0-9]{2}$')
        && d.inviterCode is string && referralCodeOk(d.inviterCode)
        && d.refereeHash is string && d.refereeHash == eventId
        && d.qualifiedAt is timestamp
        && exists(/databases/$(database)/documents/referral_profiles/$(d.inviterCode))
        && get(/databases/$(database)/documents/referral_profiles/$(d.inviterCode)).data.ownerHash != d.refereeHash;
    }
    match /referral_events/{eventId} {
      allow get, list: if true;
      allow create: if referralEventOk(eventId, request.resource.data);
      allow update, delete: if false;
    }

    match /{document=**} {
      allow read, write: if false;
    }
  }
}
```

## 3. 참고

- **인덱스 없음**: `referral_events` 는 `month ==` 같은값 필터 하나만 씁니다(복합 인덱스 불필요).
- **무료 한도(Spark)**: 한 기기가 순위표를 열 때마다 이벤트 1쿼리 + 프로필 get 최대 30건을 읽고, 5분 캐시합니다.
  프로필 create 는 기기당 1번, 닉네임을 바꿀 때만 update 1번, 인정 이벤트는 평생 1번입니다.
  (공용 콜밭 `spot_reports` 와 같은 프로젝트의 하루 읽기 5만·쓰기 2만 한도를 함께 씁니다.)
- **로그인 없음**: `request.auth` 를 쓰지 않습니다. 그래서 닉네임 update 는 `ownerHash`(기기 해시)가 같아야만 통과합니다 —
  공개 규칙에서 닉네임까지 서버가 강하게 지킬 수는 없고, 기기 해시는 앱 밖으로 보내지 않습니다(초대 코드는 해시를 한 번 더 SHA-256 한 값).
- **초대 코드 자동 적용(설치 링크)**: Play 스토어 링크 `…&referrer=ref%3D<코드>` 는 서버 규칙과 무관한 Play 설치 리퍼러 기능이고,
  앱이 첫 실행에서 읽은 코드를 수동 입력과 같은 규칙으로 `pending` 저장한 뒤, 위 `referral_events` 로 인정을 보냅니다.
- 클라이언트 코드: `data/Referral.kt` · `data/ReferralAggregator.kt` · `data/ReferralCloud.kt` · `data/ReferralManager.kt` ·
  `data/ReferralStore.kt` · `data/InstallReferrer.kt` · `ui/referral/ReferralActivity.kt`.
