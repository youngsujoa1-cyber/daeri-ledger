import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// 공용 콜밭 제보 서버 키 — 소스에 적지 않고 local.properties(저장소 제외)에서 읽어 BuildConfig 로 넣는다.
// local.properties 에 `FIREBASE_API_KEY=...` 한 줄을 두거나, 같은 이름의 환경 변수를 쓰면 된다.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val firebaseApiKey: String =
    localProperties.getProperty("FIREBASE_API_KEY")
        ?: System.getenv("FIREBASE_API_KEY")
        ?: ""

// 카카오맵 JavaScript 키 — 소스에 적지 않고 local.properties(저장소 제외)에서 읽어 BuildConfig 로 넣는다.
// local.properties 에 `KAKAO_JS_KEY=...` 한 줄을 두거나, 같은 이름의 환경 변수를 쓰면 된다.
// 값이 비어 있으면(오픈소스 빌드) 지도 피커는 예전 OpenStreetMap 타일 지도로 동작한다.
val kakaoJsKey: String =
    localProperties.getProperty("KAKAO_JS_KEY")
        ?: System.getenv("KAKAO_JS_KEY")
        ?: ""

// 카카오 REST API 키(선택) — 없으면 앱이 이미 쓰는 JavaScript 키로 같은 coord2address 를 부른다.
// JS 키는 카카오 SDK 와 같은 KA 헤더(등록 도메인 origin)가 있어야 통과한다.
val kakaoRestKey: String =
    localProperties.getProperty("KAKAO_REST_KEY")
        ?: System.getenv("KAKAO_REST_KEY")
        ?: ""

// 카카오 네이티브 앱 키 — 카카오톡 공식 공유(피드 템플릿)를 쓰기 위한 Android 앱 키 (v1.1.10).
// local.properties(저장소 제외)의 `KAKAO_NATIVE_KEY` 또는 같은 이름의 환경 변수에서 읽는다.
// 비어 있는 오픈소스 빌드에서는 카카오톡 공유를 건너뛰고 기존 안드로이드 공유 시트로 보낸다.
val kakaoNativeKey: String =
    localProperties.getProperty("KAKAO_NATIVE_KEY")
        ?: System.getenv("KAKAO_NATIVE_KEY")
        ?: ""

// 운영자(관리자) 모드 암호 — 콜밭 등록·삭제를 5명 대기 없이 바로 반영하는 잠금 해제 열쇠.
// 소스에 적지 않고 local.properties(저장소 제외)의 `ADMIN_PASS=...` 에서만 읽어 BuildConfig 로 넣는다.
// 값이 비어 있는 오픈소스 빌드에서는 설정 화면 버전을 5번 눌러도 운영자 모드가 켜지지 않는다.
val adminPass: String =
    localProperties.getProperty("ADMIN_PASS")
        ?: System.getenv("ADMIN_PASS")
        ?: ""

// 구글 로그인 웹 클라이언트 ID — v1.1.26 `투폰·쓰리폰 묶기` (Firebase Auth > Google 제공업체 > 웹 SDK 구성).
// 비밀값은 아니지만 다른 키들과 같이 local.properties(저장소 제외)의 `GOOGLE_WEB_CLIENT_ID` 에서만 읽는다.
// 비어 있는 오픈소스 빌드에서는 구글 로그인 버튼을 건너뛰고 6자리 코드로만 묶는다.
val googleWebClientId: String =
    localProperties.getProperty("GOOGLE_WEB_CLIENT_ID")
        ?: System.getenv("GOOGLE_WEB_CLIENT_ID")
        ?: ""

// 업로드 키스토어(Play App Signing) — 저장소 밖(projects/keystores)에 두고 keystore.properties 로만 읽는다.
// 파일이 없으면 release 빌드는 서명 없이 만들어지고(로컬 배포용 아님), 저장소에는 아무 키도 들어가지 않는다.
val keystorePropertiesFile: File? = listOf(
    rootProject.file("../keystores/keystore.properties"),
    rootProject.file("keystore.properties")
).firstOrNull { it.exists() }
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile != null) keystorePropertiesFile.inputStream().use { load(it) }
}

android {
    namespace = "com.youngsu.daeriledger"
    compileSdk = 36

    defaultConfig {
        // 대리장부 v1.1.10 — 하루 운행 리포트 `공유하기` 가 **카카오톡 공식 공유**로 간다.
        //  사용자 요청(`"난 그냥자동으로가길원하는데"`)대로, 카톡이 깔려 있으면 말풍선 하나에
        //  리포트 그림 + 노란 [대리장부 다운받기] 버튼(피드 템플릿)이 붙어 카톡 친구·단톡방 고르기로 바로 넘어간다.
        //  카톡이 없거나 업로드·전송이 실패하면 지금까지의 안드로이드 공유 시트로 물러난다 (2026-12-14)
        applicationId = "com.youngsu.daeriledger"
        minSdk = 26
        targetSdk = 36
        // 대리장부 v1.1.12 — R8 이 카카오 SDK 안의 Retrofit 서비스 인터페이스(Call<T>)를 난독화·제거해
        //  `Unable to create call adapter for interface J3.c` 로 카톡 공유가 실패하던 문제 (2026-12-14)
        // 대리장부 v1.1.17 — 운행 완료로 처음 읽은 콜의 위치(도착지)가 출발지 GPS 로 저장되던 문제 (2026-12-15)
        // 대리장부 v1.1.18 — 넓은 읍·면(포곡읍)의 도착지 GPS 를 10km 거리만으로 믿던 문제 (2026-12-15)
        // 대리장부 v1.1.19 — 떴던 콜 거리 표시(내 위치 450m)·떴던 콜 보관 100건·화면 읽기 간격 0.08초 (2026-12-15)
        // 대리장부 v1.1.20 — 대구시민·대구사랑: `오더` 목록 표(`거리 | 출발지 | 도착지 | 요금`) 행이 잡은 콜로
        //  올라가고 요금이 지갑 잔액으로 들어가던 문제 · `배차 확인` 팝업은 `확인` 전이면 떴던 콜 · `1.4K`=14,000원 (2026-12-15)
        // 대리장부 v1.1.21 — 대구시민·대구사랑은 **잡은 콜 글자**(`취소요청`·`운행중`·`배차완료`)가 있을 때만 배차로 인정 · 목록 머리의
        //  지갑 잔액(`37,431원`)을 요금으로 쓰지 않음 · 콜마너 `현금 0원`은 언제나 후불 · `(청/후)` 지명 꼬리표 · 도착지 여러 줄 주소
        //  · 티맵 경유콜(`청담동 → 갈현동 → 기안동`) 두 건 분리 · Google Play 인앱 업데이트 (2026-12-16)
        // 대리장부 v1.1.22 — 하루 동선 지도에서 판교 `시흥동` 출발지가 서울 금천구 `시흥동` 으로 찍히던 문제 (2026-12-17)
        //  · 저장 GPS 를 **주소로 먼저** 확인(거리보다 앞) · Geocoder 후보 5→10건 · 이웃 정류지 시·군을 붙여
        //    다시 찾기(`성남시 시흥동`) · 출발지 칸은 요금과 상관없이 가까운 후보
        // 대리장부 v1.1.23 — 실사용자 제보 `"배터리가 너무 빨리 단다"` (2026-12-17)
        //  · 접근성: 화면 꺼짐 즉시 무시 · 트리 탐색 전 내용 갱신 스로틀(250ms) · 디바운스 0.12초/상한 0.45초
        //    · notificationTimeout 30→100ms · 노드마다 만들던 정규식을 순수 공백 정규화로
        //  · 콜밭 지도: 융합(fused) 있으면 그것만 · 갱신 5초·15m · 워치독 30초/35초
        // 대리장부 v1.1.24 — 폴드7 커버 화면 실사용 제보 (2026-12-17)
        //  · `새 판 준비됐어요 · 지금 재시작` 안내 막대를 하단 탭 바(bottomNav) 위에 앉혀
        //    탭 글자(`지갑·달력·동선·통계·설정`)와 광고 배너를 덮지 않게
        //  · 오늘 탭 빈 상태 안내 글자가 오른쪽 아래 `+ 운행 기록` 버튼에 가리지 않게
        //    왼쪽 정렬 + 버튼 폭만큼 오른쪽 여백 확보
        // 대리장부 v1.1.25 — 새벽 로지분할 중복 입력 실사용 제보 (2026-12-18 02:20)
        //  · `SeenCallStore.hasDifferentDetailDriven`: 한쪽이 동 이름뿐(`대치동`)이거나 빈 칸이면
        //    "서로 다른 건물"로 단정하지 않고 장부 중복 검사를 타게 (`정자동 젤존빌딩` ↔ `정자동 백궁빌딩` 은 그대로 분리)
        //  · `SeenCallStore.findDrivenTwin`: 2시간 초과·중간 다른 콜 이후 24시간 fallback 에서도
        //    한쪽이 동 이름뿐이고 같은 동네면 같은 콜로 매칭
        // 대리장부 v1.1.26 — 투폰·쓰리폰 묶기 (최대 3대 실시간 일지 동기화, 구글 로그인 + 6자리 코드) (2026-12-18)
        //  · 탄 콜(운행)·지출·휴무 달력·통계·백업이 linked 폰들 사이에서 하나의 일지가 된다 (DB v10: sync_id·updated_at·dirty·origin)
        //  · 삭제는 tombstone 으로 전파 · 마지막에 쓴 쪽이 이긴다(updated_at) · 연결이 끊기면 dirty 로 쌓아두고 다시 연결되면 올린다
        //  · 두 폰이 같은 콜을 동시에 잡아도 교차 기기 중복을 걸러내 한 건만 남긴다
        //  · 폰마다 따로: 운행 중/퇴근 정지 스위치, 떴던 콜 목록, 어플 스티커 설정
        //  · Firebase `daeri-ledger-spots` Spark 무료 한도 안에서 동작 — Firestore REST + Identity Toolkit REST
        // 대리장부 v1.1.27 — v1.1.26 실사용 제보: 설정 → `투폰 · 쓰리폰 묶기` 를 누르면 화면이 열리자마자 앱이 꺼지던 문제 (2026-12-18)
        //  · `LedgerLinkActivity` 의 `이 폰` 카드가 `roundedCard(this, accentColor(), accentColor())` 로
        //    **해석된 색(int)** 을 색 리소스 id 자리에 넘겨 `context.color()` 가 `Resources.NotFoundException` 으로 죽었다
        //  · 고침: `roundedCard(this, R.color.surface_high, R.color.accent)` — 카드 채움은 surface_high, 테두리는 앰버 그대로
        //  · 같은 화면을 Robolectric 으로 열어 보는 테스트 추가 (묶기 전 1대 · 묶은 뒤 2대, 이 폰만 앰버 테두리)
        // 대리장부 v1.1.28 — 투폰·쓰리폰 묶기 첫 동기화 429(무료 한도) 수정 (2026-12-18)
        //  · 5년치 12,038건을 한꺼번에 올리려다 Firestore 429 로 멈추던 문제
        //    — 묶을 때는 **오늘 영업일 이후** 기록만 올린다. 옛날 기록은 이 폰에만 남고(JSON 백업/복원으로 이동)
        //    — v1.1.27 이 전체를 dirty=1 로 만들어 둔 줄은 업데이트 뒤 첫 동기화에서 옛날 것부터 한 번만 dirty=0 으로 정리
        //  · 올리기 순서를 최신 먼저(영업일 DESC · 시간 DESC)로 바꿔 오늘 탄 콜이 항상 첫 배치에 올라간다
        //  · :commit 배치 사이 450ms 쉬고 한 번에 운행 5배치(1,000건)까지만 — 남으면 "과거 기록 나눠 올리는 중 (N건 남음)"
        //  · 429 를 만나면 60초 → 3분 → 10분 쉬며 "서버 무료 한도 대기 · 잠시 뒤 이어서 올려요" 를 보여 주고, 내려받기는 계속 돈다
        //  · 묶기 화면에 "오늘 탄 콜·지출과 앞으로 새로 적는 기록만 실시간으로 맞춰져요" 안내 추가
        // 대리장부 v1.1.29 — 설정 맨 아래 `정보` 위에 `함께 쓰면 좋은 앱` 구역 추가 (2026-12-18)
        //  · PinLink — 실시간 위치 공유(com.youngsu.pinlink) · 구름 날씨 레이더(com.youngsu.rainradar)
        //  · 두 앱의 실제 런처 아이콘을 drawable-nodpi 에 넣고 40dp 둥근 네모(원래 색 그대로, 틴트 없음)로 보여 준다
        //  · 누르면 `market://details?id=<패키지>` → Play 스토어 앱이 없으면 `https://play.google.com/store/apps/details?id=<패키지>`
        //  · 매니페스트 <queries> 에 market 스킴을 넣어 Android 11+ 에서도 스토어 앱 존재를 볼 수 있다
        // 대리장부 v1.1.30 — 투폰·쓰리폰 묶기 실사용 제보 두 가지 + 구글 로그아웃 (2026-12-18)
        //  · 6자리 코드 만들기 실패: `createPairCode` 가 새 코드를 쓰기 전에 `GET pair_codes/{code}` 로
        //    비었는지 봤는데, 규칙의 `allow get` 이 `resource.data.expiresAt` 을 보므로 **없는 문서는 404 가 아니라 403** 이 왔다.
        //    그 403 을 "남의 코드"로 잘못 읽어 8번을 다 건너뛰고 "코드를 만들지 못했어요" 로 실패
        //    → 사전 GET 을 빼고 바로 PATCH 로 만든다(없으면 create, 남의 코드면 403 이라 그때만 다음 코드로)
        //  · 같은 구글 계정으로 로그인한 2번째 폰이 `아직 묶지 않았어요` 로 남던 문제:
        //    2번 폰이 1번 폰보다 먼저 구글 로그인했거나 로그인 때 조회를 놓치면, 그 뒤 1번 폰이 일지를 만들어도 다시 찾지 않았다
        //    → 묶기 화면에 들어오거나 상태를 새로고침할 때 `ledger_members/{googleUid}` 를 다시 확인해 빈 자리가 있으면 자동 합류
        //    (직접 `이 폰 묶기 해제` 한 일지는 자동으로 다시 합류하지 않고, 같은 구글 계정의 일지 찾기 단추로만 들어간다)
        //  · 구글 계정 로그아웃 추가: 구글 줄·`로그아웃` 단추 → 확인 뒤 구글 연결을 끊고 익명 세션으로 전환
        //    (묶인 폰은 일지의 이 기기 칸·구성원을 새 익명 uid 로 먼저 바꿔 로그아웃 뒤에도 같은 일지와 계속 맞춰진다. 장부 DB 는 그대로)
        // 대리장부 v1.1.31 — 하루 운행 리포트 지도 좌표 (2026-12-19 실기기 제보 `"대장동이 강북으로잡혔데"`)
        //  · ② `양재동 → 대장동`(46,000원 · 다음 콜 판교동): 3.5만 원 이상이면 출발지 12km 안 후보를 지우던
        //    규칙이 다음 콜 힌트를 보기 전에 성남 분당구 대장동(양재동 11km)을 지워 강북 엉뚱한 점이 잡힘
        //    → `PlacePick.choose` 가 다음 콜 출발지 힌트를 12km 규칙보다 먼저 본다
        //  · ④ `문정동 → 죽전동`: 직전 도착지 학암동이 하남시라 `하남시 문정동` 을 물었고 없는 조합이라
        //    기기 Geocoder 가 하남시 덕풍동 일대를 돌려줌 → 시·군을 붙여 찾은 후보는 역변환 주소로 동 이름 확인
        // 대리장부 v1.1.32 — 순삭 콜 포착 개선 (2026-12-19 제보 `"다른어플들은 떳던콜이 순삭돼도잘잡히는데우리거는왜그러지?"`)
        //  · 접근성 설정 notificationTimeout 100ms → 25ms, typeNotificationStateChanged 추가
        //  · 화면 내용 갱신 60ms마다 전체 창 스캔 + 그 전에 event.source 부분 트리 빠른 읽기
        //    (부분 트리로는 배차·운행 완료를 확정하지 않아 3단 분할 배차 탭을 보호 — CallFastRead)
        //  · 알림·토스트(TypeNotificationStateChanged) 글자로 오는 콜도 읽되 같은 글자 2초 반복은 차단
        // 대리장부 v1.1.33 — 티맵·카카오T 현금콜 20% 역산 버그 (2026-12-21 제보 `"티맵대리 현금콜은 이렇게나오거든 29000원 이건역산안해도돼"`,
        //  `"카카오현금콜도 이런식이야"`)
        //  · `고객에게 받을 현금 29,000원` + `실수익 23,200P` 화면이 29,000 ÷ 0.8 = 36,250원으로 저장됨
        //  · Platforms tmap 에 cashShownAsGross = true — 현금 콜은 화면 금액을 총요금으로 본다 (후불은 기존 ÷0.8 유지)
        // 대리장부 v1.1.34 — 하루 동선 지도 ① `내정로107번길` 출발지가 충남 아산으로 (2026-12-21 23:57 제보,
        //  `"내가 분당 정자동에서 장호원갔다가 장호원안에서 여기 아산을 왔는데 이렇게 되어 있네"`)
        //  · 첫 콜 기준점(anchor)을 기기의 마지막 위치(하루를 다 돌고 도착한 아산)보다 **그날 기록의 가장 이른
        //    GPS** 로 먼저 잡는다 — `firstValidDayGps`
        //  · 도로명 지명(`내정로107번길`)은 동 이름이 없어 주소 판정이 null 로 미뤄져, 시·군을 붙여 물은
        //    `아산시 내정로107번길`(없는 도로) fuzzy 를 받아들이던 문제 — `PlacePick.isRoadName` 도로명은
        //    역변환 주소에 그 도로 이름이 그대로 있을 때만 시·군 보완·재시도 결과를 받는다
        //  · 경유지 `정자동` 은 분당으로 제대로 찍혀 보라 선이 ①→정자동→장호원으로 꺾였다 (운행 178.4km 부풀림)
        // 대리장부 v1.1.35 — v1.1.34 뒤에도 ① `내정로107번길` 이 이천시로 (2026-12-22 00:30 제보,
        //  `"내정로는 분당 정자동인데, 백현동은 판교였고. 그런데 이렇게 돼 있네, 또."`)
        //  · Rule A: 경유지가 있는 콜은 경유지(`백현동`=판교)를 **먼저** 찾아 출발지의 기준점으로 쓴다
        //    — 출발지 GPS 가 없을 때 도착지·다음 콜 GPS(둘 다 이천)가 기준점이 되던 것 (firstValidDayGps 뒤)
        //  · Rule B: 도로명(`내정로107번길`)은 **모든 경로**(기본 후보·시·군 보완·재시도)에서 역변환 주소에 그 도로
        //    이름이 있을 때만 채택, 주소를 못 읽은 후보는 확인된 후보를 밀어내지 못한다
        //    + 시·군 보완 질의는 경유지의 시·구(`성남시 분당구 내정로107번길`)도 함께 (SpotLocator.geocodeRegion)
        //  · Rule C: 캐시에 남은 도로명 좌표도 주소 확인에 실패하면 버리고 다시 찾는다 (디스크 캐시는 없음)
        // 대리장부 v1.1.36 — v1.1.35 뒤에 도착지 `장호원` 이 경기 수원시 권선구 구운동(서수원)으로 (2026-12-22 01:11 제보,
        //  `"내정로는 분당 정자동인데, 백현동은 판교였고"` — ① 내정로·경유 백현동은 제자리로 돌아왔고 `장호원` 만 튀어
        //  `② 이천사동` 까지 공차 46.2km · 총 127.4km)
        //  · 기기 Geocoder 가 `장호원` 에 같은 글자가 든 사업장(`장호원숯불갈비` · 구운동)을 fuzzy 로 먼저 돌려줘,
        //    기준점이 분당 정자동으로 옮겨지자(약 18km) 진짜 장호원읍(약 52km)보다 가까워 [PlacePick.choose] 가 그것을 골랐다
        //  · 접미사 없이 쓴 동네 이름(`장호원` = 장호원읍 · `원시` · `여주가남`)은 주소의 동네 이름으로 견주고
        //    (`PlacePick.isBareTownName` · `townMatchesName`), 기본 후보도 주소로 확인해 `REJECTED` 면 버리고 다른 후보·
        //    보완 질의(`이천시 장호원`)에서 확인된 후보를 먼저 쓴다 — 모두 주소와 다르면 마지막 후보를 그대로 쓴다
        //  · 읍·면 아래 `리` 이름(`이천사동` → `사동` ↔ 대월면 사동리)도 `PlacePick.addressHasTown` 으로 확인
        // 대리장부 v1.1.37 — v1.1.36(77) 덮어 설치 뒤에도 12/21 동선 지도가 `장호원` → 서수원 구운동 그대로 (2026-12-22 01:52 제보)
        //  · 앱에 디스크 지오코드 캐시는 없었다 — 그래도 `GEOCODE_CACHE_VERSION` 을 올려 첫 리포트 화면에서
        //    `RouteMapStore` 를 한 번 비운다 (`ReportPlaceResolver.invalidateStaleCaches`)
        //  · 원인: 기기 역변환이 도로명·시만 주거나 예산(4초)이 바닥나 `checkCandidate` 가 UNKNOWN 이 되면,
        //    이름 그대로의 질의(`장호원`)에 섞인 사업장 fuzzy(`장호원숯불갈비` · 분당 18km)가 장호원읍(52km)을 거리로 이겼고,
        //    기본 후보가 모두 REJECTED 여도 마지막 후보를 그대로 쓰는 `pickedRejected` 폴백이 남아 있었다
        //  · 접미사 없는 동네 이름은 행정 이름 꼴 질의(`장호원읍`·`여주 가남읍` — titled) 후보를 먼저 고르고 plain 은 없을 때만
        //  · 다음 콜 힌트는 힌트 거리끼리 견준다 (`PlacePick.hintPrefers` — 장호원읍 14.8km ↔ 사업장 49.1km)
        //  · 주소로 REJECTED 된 후보는 마지막 후보여도 쓰지 않는다 — UNKNOWN(오프라인)일 때만 후보를 쓴다
        // 대리장부 v1.1.38 — 티맵 대리 `경유지1:` 화면에서 경유지·도착지가 뒤바뀌던 버그 수정 (2026-12-24 23:45 제보)
        //  · 실기기 18줄: `용인시 기흥구 구갈동 361-3` / `오리촌` / `경유지1: 구갈동 엘리트빌` / `용인시 기흥구 신갈동 736`
        //  · `경유지1:` 은 숫자 때문에 이름표에 걸리지 않아 blockDrafts 가 경유지를 도착지로 읽어 `구갈동 → 신갈동 → 구갈동` 으로 표시됨
        //  · 경유지 줄(`경유지1:`·`경유지2:`)을 먼저 떼어 from·via·to 로 읽는 waypointDrafts 추가 (다중 경유지 ` · ` 연결)
        //  · 같은 콜이 경유지 유무·순서만 다르게 읽혀 5~6분 뒤 다시 들어와도 한 줄로 합치고 경유지를 채움
        //    (`findWaypointVariantTwin` — 10분 창, 같은 프로그램·금액·출발 동·동네 묶음, 더 나은 경로 선택)
        // 대리장부 v1.1.39 — 티맵 `경유지1: 죽전동` 2줄 경유지가 도착지로 새고, 요약 카드 뒤에 경유지가 버려지던 버그 수정 (2026-12-25 21:32 제보)
        //  · 실기기 17줄: `성남시 분당구 정자동 25-1` / `킨스타워` / `경유지1: 죽전동` / `e편한세상죽전프리미어포레아파트` / `수원시 영통구 망포동 488`
        //  · CallScreenParser: 경유지 아래 상세 줄(건물·아파트)을 경유지에 붙이고, 도착지는 행정주소(시·구·동 + 번지)를 먼저 고른다
        //  · `경유지1` 라벨과 이름이 다른 줄일 때 출발지가 경유지 이름으로 바뀌던 문제, 경유지 줄 앞 불릿(`•`·`◦`) 수정
        //  · CallIntake·SeenCallStore: 요약 카드처럼 경유지 없이 먼저 잡힌 같은 콜에 새 화면의 경유지를 합친다(기존 경유지는 지우지 않음)
        // 대리장부 v1.1.40 — 티맵 현금 콜 보너스(지원금) 4,000원이 장부에서 사라지던 버그 수정 (2026-12-26 00:41 제보)
        //  · 실기기 화면: `고객에게 받을 현금 48,000원` / `실수익 42,400P (보너스 포함)` → 48,000원 총매출·실수익 36,816원으로 저장됨
        //  · CallScreenParser: 현금 + 실수익이 함께이고 `보너스` 가 실수익 줄 곁에 있거나 실수익 > 현금×0.8 + 100 이면
        //    실수익 금액(42,400)을 수수료 차감 후 금액으로 보고 후불(=÷0.8)로 판정 → 총매출 53,000원 · 수수료 10,600원 · 순수익 42,400원(보험 전)
        //  · 일반 현금 콜(`고객에게 받을 현금 29,000원` + `실수익 23,200P`, v1.1.33)과 v1.1.38·39 경유지 수정은 그대로
        // 대리장부 v1.1.40 (2) — 콜마너 번지 숫자 오인 (2026-12-26 01:03 제보, `충북 음성군 금왕읍` / `금왕읍/무극리 93`)
        //  · `ROAD_NUMBER` 가 `로|길|동` 만 보고 `리|읍|면|가` 를 놓쳐 번지 `93` 이 `93,000원`(score 60)으로 읽혀,
        //    구간 가까이의 그 값이 떨어진 진짜 요금 `60,000원`(score 100)을 눌렀다 → `리|읍|면|가` 도 주소 꼬리표로 본다
        //  · `금왕읍/무극리 93` 화면 그대로 — 요금 60K · 60,000원 현금 (콜마너는 ÷0.8 역산 없음)
        // 대리장부 v1.1.41 — 로지D2 상세배차정보 경유지·도착지 수정 (2026-12-26 20:07 제보)
        //  · 실기기: `출발지` 칸 = `경유/` / `정자동백궁프라자1차지하1층>이매동106-6>` / `상세:경기 성남시 분당구 정자동 159-1` / `백궁프라자1차`,
        //    `도착지` 칸 = `서울 강남구 역삼동)역삼아이파크207동`, 요금 40000원
        //  · 오늘 운행 카드가 `정자동 → 파크207동` 으로 찍혔다 — `)역삼아이파크207동` 에서 건물 동 번호 `207동` 을 행정동으로 잘라 `파크207동` 이 됨
        //    → PlaceNormalizer.trimAreaPrefix/adminTail 은 두 자리 이상 숫자+동(건물 동 호수)을 동네 이름으로 자르지 않는다
        //  · 출발지 칸의 `>` 사슬(출발>경유>경유>)을 출발지 + 경유지(들)로 나눠 `이매동` 을 잃지 않는다 (LogiDetailParser.routeAfter · splitWaypointChain)
        //    → 장부 카드 `정자동 → 이매동 → 역삼동`, 다중 경유지는 ` · ` 로 잇고 각각 줄인다(shortViaList)
        //  · `경유/` · `경유/경유/` · `경유1:` · `경유지:` 머리표를 장소에서 뗀다 (PlaceNormalizer.stripLeadNoise 음)·잡은 콜의 `경유/경유/` 중복 제거
        //  · 감사(로지·티맵·카카오T·콜마너): 경유 표시를 경유콜 배지로 인정, `경유/` 목록 셀 꼬리표 처리, 상호 속 `협동`(콜마너 `(제휴)보개농업협동조합`)을 동네로 오인하던 것 수정
        // 대리장부 v1.1.43 — v1.1.42 뒤 12/26 동선 지도에서 ③~⑥번 도착지가 사라지고 `공차 71.2km` (2026-12-27 04:12 제보 `"선이이게정상인가?"`)
        //  · 지오코딩 예산 6초가 뒤쪽 도착지 전에 바닥 → `remember(key, null)` 로 실패를 캐시에 확정, 역변환 4초 소진 시 strictTown 이 정상 후보를 REJECTED
        //  · ReportPlaceResolver: 예산 25초/15초로 상향, 예산 소진 null 은 캐시에 박지 않음, 역변환 예산 소진은 PlaceCheck.UNAVAILABLE 로 분리해 후보를 버리지 않음
        //  · DayReportCalc/ReportRenderer: 직전 콜의 도착지 좌표(toPoint)를 알 때만 공차 선·거리를 계산 (도착지 누락 시 출발지→다음 출발지를 공차로 오인하지 않게)
        //  · GEOCODE_CACHE_VERSION 은 3 그대로 — 규칙 변경이 아니므로 정상 좌표 캐시를 다시 날리지 않는다
        // 대리장부 v1.1.43 — v1.1.42 뒤 12/26 동선 지도에서 ③~⑥번 도착지가 사라지고 `공차 71.2km` (2026-12-27 04:12 제보 `"선이이게정상인가?"`)
        //  · 지오코딩 예산 6초가 뒤쪽 도착지 전에 바닥 → `remember(key, null)` 로 실패를 캐시에 확정, 역변환 4초 소진 시 strictTown 이 정상 후보를 REJECTED
        //  · ReportPlaceResolver: 예산 25초/15초로 상향, 예산 소진 null 은 캐시에 박지 않음, 역변환 예산 소진은 PlaceCheck.UNAVAILABLE 로 분리해 후보를 버리지 않음
        //  · DayReportCalc/ReportRenderer: 직전 콜의 도착지 좌표(toPoint)를 알 때만 공차 선·거리를 계산 (도착지 누락 시 출발지→다음 출발지를 공차로 오인하지 않게)
        //  · GEOCODE_CACHE_VERSION 은 3 그대로 — 규칙 변경이 아니므로 정상 좌표 캐시를 다시 날리지 않는다
        // 대리장부 v1.1.44 — 고유 번호(로지 `발주사 이용개시번호`·`오더번호`, 콜마너 `운행번호`)로 중복 차단 (2026-12-27 05:24~05:31 제보)
        //  · 01:17 로지 `금촌동 → 법원읍`(40,000원) 상세완료정보를 05:22 에 다시 열어 2시간 창·다른 콜 뒤에도 주소 글자 차이가 나 같은 콜이 중복 입력됨
        //  · LogiDetailParser 가 `발주사 이용개시번호`(92201490447, 한 줄·두 줄 이름표)를 `clientOrderNo` 로 파싱해 `logi:launch:…` 토큰,
        //    `오더번호`는 `logi:order:…` 토큰으로 묶고, 콜마너 `운행번호`(198050332:An(카카오 ID:507618352))는 `cm:ride:…`·`cm:kakao:…` 토큰으로 묶는다
        //  · DB v11: seen_calls.external_key ADD COLUMN DEFAULT '' + 기존 raw_snippet 번호 백필 (기존 행은 그대로)
        //  · SeenCallStore.findRecentDuplicate 가 같은 프로그램의 고유 번호 토큰이 겹치면 시간 창 없이 같은 콜로 차단, 기존 24h·2h 규칙은 그대로
        //  · 카카오T 공지사항 전용 창은 콜로 읽지 않고 `최근 읽은 콜 화면` 진단 스냅샷도 덮지 않는다
        // 대리장부 v1.1.45 — 이달의 추천왕 (무로그인 초대 코드 + 실시간 추천왕 순위표) (2026-12-28)
        //  · 기기 해시에서 결정적으로 만드는 6자리 초대 코드(0·O·1·I 제외) · 닉네임(최대 12자) · 공유하기
        //  · 공유 링크: Play 스토어 주소에 referrer=ref%3D<코드> — 설치 뒤 첫 실행에서 Play 설치 리퍼러(AIDL 직접 binder)로
        //    코드를 자동 적용(pending) · 수동 입력 칸도 그대로
        //  · 친구 코드는 기기당 평생 1회 · 본인 코드 차단 · 내 운행 기록이 3건 이상이면 Firestore `referral_events` 에 인정 1회 전송
        //  · 순위표(월간 KST): 인정 인원 내림차순 → 동점이면 먼저 달성한 순(문서 createTime) · TOP 10 · 5분 캐시
        //  · 보상 안내(최대 월 49,000원): 1등 2만 원권(10명) · 2등 1만 원권(5명) · 3등 5천 원권(3명) · 4~10등 커피(1명)
        //  · 새 외부 SDK 없음 — 기존처럼 Firestore REST(HttpURLConnection). 규칙: docs/referral-firestore-rules.md
        //  · 기존 파싱/정산/투폰 묶기/DB 로직은 한 줄도 바꾸지 않는다
        // 대리장부 v1.1.46 — 이달의 추천왕 오픈 기념 1차 이벤트 (2026-12-28 실기기 피드백)
        //  · 홈(오늘) 탭 맨 위 이벤트 배너 `이달의 추천왕 · 1등 2만 원권 (1/30 마감)` — 탭하면 ReferralActivity,
        //    마감(2027-01-30 23:59:59 KST) 이후 자동 숨김 · 광고 배너는 종전대로 최하단
        //  · 안내 팝업: `다시 보지 않기` 누르기 전까지 하루 1번(KST 날짜) — 닫기·뒤로가기·바깥 터치·추천왕 보기=오늘 하루 숨김,
        //    `다시 보지 않기`=영구 숨김(`referral_popup_hide_forever`) · 마감 뒤에는 기존·신규 모두 미표시
        //  · 오픈 기념 1차 이벤트 기간: 2026-12-01 00:00:00 KST ~ 2027-01-30 23:59:59 KST (1/30 토요일 밤 12시 마감)
        //    → 2026-12 + 2027-01 을 Firestore `month` 키 "2027-01" 하나로 합산 (ReferralCode.eventPeriodKey)
        //  · ReferralActivity 맨 위·보상 안내 카드에 `이벤트 기간: ~ 2027-01-30 23:59 (밤 12시) 마감` 표시
        //  · 기존 파싱/정산/DB(v11) 로직 무수정 · 새 권한 0개
        // 대리장부 v1.1.47 — 홈 이벤트 배너 2줄째 실시간 내 순위 + `순위 보기` 보조 버튼 (2026-12-28)
        //  · 배너 2줄째(보조 라인): ReferralManager/ReferralCloud 5분 캐시로 실시간 내 상태
        //    — 인정 ≥1명·순위 있음: `내 순위 3위 · 2명 인정` (앰버) / 0명·미참여·오프라인: `내 순위 · 아직 없음 (순위 확인해 보세요)`
        //  · 버튼: `순위 보기`(보조 테두리 → ReferralActivity) + `초대하기`(앰버 채움 → 공유 시트 즉시)
        //    본문 탭 → ReferralActivity 유지 · 마감(2027-01-30 23:59:59 KST) 뒤 배너 전체 숨김 유지 · 광고 배너 최하단 유지
        //  · 단위 테스트 네트워크 가드(`daeri.unitTests`): Robolectric 이 실제 Firestore 에 테스트 프로필을 만들지 않게
        //  · 기존 파싱/정산/DB(v11) 로직 무수정 · 새 권한 0개
        // 대리장부 v1.1.48 — 로지 2시간 4분 뒤 약칭 카드(`분당정자 → 분당운중동.산운1단…`) 중복 수정 (2026-12-28)
        //  · PlaceNormalizer: 생활권 약칭(`분당정자`→`정자동`·`분당운중`→`운중동` 등 분당권)을 견주기(`dongOf`·`isBareAreaName`)에서만 풀어 준다
        //    — 장부·카드에 보이는 `shortArea` 표시는 종전 그대로, 2시간 창은 넓히지 않는다
        //  · SeenCallStore.findRecentDuplicate: 잡은 콜이 `0원`(요금 수정 중)으로 다시 읽히면 금액을 견주지 않고 같은 구간 잡은 콜을 돌려준다
        //    (`findZeroFareDrivenTwin` · 24시간 · 다른 콜을 잡았으면 차단 해제)
        //  · CallIntake: 같은 고유 번호(발주사 이용개시번호·오더번호·운행번호)면 요금 변경을 기존 줄에 반영하고,
        //    이미 장부에 들어간 기록의 총매출·수수료·팁·보험료를 새 금액으로 다시 계산한다(`repairEnteredAmount`)
        // 대리장부 v1.1.49 — 로지 0원 완료된 오더창 3번째 건(중복) 완전 차단 (2026-12-28)
        //  · SeenCallStore.findZeroFareDrivenTwin: 0원 잡은 콜 화면은 그 사이 다른 콜(카카오T 등)을 잡았어도
        //    24시간 안의 같은 프로그램·같은 구간 잡은 콜(가장 최근)로 묶는다 — 실기기 22:03 로지 50,000 → 22:36 카카오T → 22:43 로지 0원
        //  · CallIntake: `0원` 운행 완료(COMPLETED) 화면은 자동으로 장부에 새 운행을 만들지 않는다(잡은 콜 대기로만 두고 실제 요금이 오면 등록)
        //    — 법인 후불 `0원` 배차(ASSIGNED) 콜의 기존 자동 등록 규칙(v1.1.1)은 그대로
        //  · 두 겹 모두 기존 파싱/정산/DB(v11) 로직과 새 권한 0개
        // 대리장부 v1.1.50 — 로지 오더번호·금액변경 중복 수정 (2026-12-29)
        //  · SeenCallStore.findKeyAdoptionTwin: 번호가 비어 있던 줄·다른 종류 번호만 있던 줄에 같은 구간 완료 화면의
        //    번호를 받아들이고(번호 다툼이 없을 때만), findFareChangedTwin 은 오더 번호를 아는 줄의 요금 변경을
        //    다른 콜 뒤에도 차단 유지 — 실기기 22:03 50,000 → 00:04 상세완료정보 → 01:18 57,000 새 줄 방지
        //  · CallExternalKey.conflicts: 같은 종류 번호가 다르면 다른 오더 (같은 구간·요금이어도 새 콜)
        //  · LogiDetailParser.isDetailScreen: 제목이 잘린 상/하단 반쪽 상세 화면도 로지 상세로 인식
        // 대리장부 v1.1.51 — 붙여 쓴 지역명·고산동 오매칭 + GPS 우선 (2026-12-29)
        //  · PlacePick.gluedHints / adminHints: 공백·`시` 없이 붙은 시·군·구 접두어(`광주고산동` → `광주`, `용인구갈동` → `용인`)를
        //    내장 콜밭 시·군·구 뿌리 집합(AREA_STEMS)으로 검증해 단서로 꺼낸다
        //  · PlacePick.hintTownQueries + ReportPlaces: `광주 고산동`·`광주시 고산동` 질의로 후보를 확보,
        //    붙여 쓴 주소에서 단서를 버리고 동 이름만으로 찾지 않는다 / GEOCODE_CACHE_VERSION 4 → 5
        //  · PlaceNormalizer.clean·callQueryPlace · CallScreenParser.cleanPlace: 콜마너 `고객정보` 꼴 `|` 제거,
        //    `용인구갈동` → `구갈동` 이 되도록 trimAreaPrefix·adminTail 가드 개선
        //  · GPS 우선: 운행 시작·첫 완료 전환 때만 출발지·도착지 GPS 를 1회 저장하고 잠금(CallIntake),
        //    최근 5분·정확도 200m 안의 마지막 위치만 사용(LastKnownGps), 리포트는 유효 GPS 를 지오코딩 없이 1순위로 사용
        // 대리장부 v1.1.52 — 고산동 2차 폴백·UNAVAILABLE 오매칭 차단 + 경기 광주시 질의 (2026-12-29)
        //  · DayReportCalc.build: coordsOf 가 단서 있는 원문으로 찾다 일부러 비운 칸(blockedOf)은 짧은 지명(`고산동`)으로
        //    pointOf 2차 폴백을 다시 묻지 않는다 (의정부 고산동 48.3km 재채택 차단)
        //  · ReportPlaces: 시·군·구 단서(`adminHints`)가 있는 이름은 역변환 예산 소진(UNAVAILABLE)도 통과시키지 않는다
        //    (verify · doGeocode · verifiedByName · ref==null) / GEOCODE_CACHE_VERSION 5 → 6
        //  · PlacePick.hintTownQueries: 광역시와 겹치는 `광주` 는 `경기 광주시 고산동`·`경기도 광주시 고산동` 질의도 추가
        // 대리장부 v1.1.53 — 전국 법정동·읍·면 5,070개 좌표 내장 (2026-12-29)
        //  · res/raw/towns.tsv (dongnae-kr 2026.11.2, MIT — docs/THIRD_PARTY_NOTICES.md) + data/TownCoords.kt
        //  · ReportPlaceResolver: 내 콜밭·내장 콜밭 다음 · 지오코딩 앞에서 내장 법정동 좌표표(townPoint)로 먼저 찾는다
        //    (도로명 제외 · 이름 안의 동/동 이름 하나 · adminHints 필터 · 1행 즉시 · 여러 행은 PlacePick.choose)
        //  · GEOCODE_CACHE_VERSION 6 → 7
        // 대리장부 v1.1.54 — 인앱 업데이트 안전망 · 3시간 재알림 · 버튼 시인성 (2026-12-29)
        //  · AppUpdate: onResume 3시간 쿨다운(COOLDOWN_MS, SharedPreferences last_prompt_at) 뒤 다시 안내
        //  · Play appUpdateInfo 가 실패·UPDATE_NOT_AVAILABLE·UNKNOWN 이거나 IMMEDIATE·FLEXIBLE 둘 다 막히면
        //    스토어 페이지(play.google.com/store/apps/details?id=com.youngsu.daeriledger&hl=ko)를 백그라운드로 읽어
        //    게시된 versionName 파싱 → isNewerVersion 숫자 비교 → 불투명 앰버 `업데이트` 버튼 안내 창(dialog_store_update.xml)
        //  · activity_main.xml eventBannerShowRank: 투명 배경 → @color/accent_dim 불투명 채움 + 1.5dp 앰버 테두리
        // 대리장부 v1.1.55 — 통계 기간 설정: 올해·작년·사용자 지정 기간 (2027-01-01)
        //  · StatsScreen 칩: 이번 달·지난 달·최근 3개월·올해(4)·작년(5)·전체·기간 설정(6) — 가로 스크롤 그대로
        //  · 기간 설정 칩·오른쪽 기간 텍스트(▾) 탭 → 시작일→종료일 DatePickerDialog 2단계(dialog_stats_range.xml)
        //    기본값 작년 1/1~12/31 · from > to 자동 스왑 · 취소하면 직전 칩·기간 유지
        //  · 기간 텍스트 연도 표시: 해가 다르거나 올해·작년·전체·기간 설정이면 `2026.1.1 ~ 2026.12.31`
        //  · StatsRange.kt 순수 함수(resolveStatsRange·formatStatsRange·statsShowsYear) + 단위·Robolectric 테스트 35개
        //  · 고른 기간·날짜는 SharedPreferences("stats_period")에 남겨 화면 전환·재실행에도 유지
        // 대리장부 v1.1.56 — 콜마너2 도착지 `202동~205동` 물결표를 구간으로 오인하던 문제 (2027-01-01)
        //  · CallScreenParser.TILDE_RANGE: `202동~205동`·`2층~3층`·`101호~105호`·`1단지~2단지`·`10시~12시` 같은
        //    숫자 범위 물결표는 tildeRoute·lineHasRoute 가 구간으로 읽지 않는다 (`정자동 ~ 역삼역` 은 그대로)
        //  · 배차 상세에 `운행 상태` 줄이 아직 없던 순간(잡은 직후)에도 출발지·도착지 이름표를 제대로 읽는다
        //    (`구미동 → 205동 지` → `신현리1차현대모닝사이드2단지아 → 구미동`, `신현동 → 구미동`)
        //  · 단위 회귀 테스트 4개(실기기 콜마너2 30줄·운행 상태 없는 순간·지사명 카카오T대리 상세·숫자 범위 물결표)
        // 대리장부 v1.1.57 — 콜마너 메뉴·로딩 문구·결제+요금 칸 오인식 수정 + 큰 글씨 배치 (2027-01-02)
        //  · CallScreenParser: `조회중`·`검색중`·`로딩중`·`확인중`(띄어쓰기 무관) 과 `일반 설정`·`기본 설정`·`상세 설정` 등
        //    설정 메뉴 이름은 출발지·도착지로 읽지 않는다 (`조회중 → 일반 설정` 0원 가짜 콜 차단)
        //  · 결제 낱말+요금 칸(`복합30K`·`복합 33K`·`복합 30,000원`)과 결제 낱말 하나(`복합`)도 장소가 아니다
        //    — `김포복합환승센터`·`복합터미널` 같은 지명은 그대로 두고, 요금 읽기(`복합30K`→30,000원)도 그대로
        //  · screen_today.xml: 칩 줄 아래 8dp 여백 — 큰 글씨에서 `● 운행 중` 과 `오늘 운행 N건` 이 닿던 문제
        //  · item_ride.xml: 시간 칸을 글자 폭에 맞춤(최소 46dp)·한 줄 고정 — `22:55` 가 `22:5 / 5` 로 줄바꿈되던 문제
        //  · 단위 회귀 테스트 6개
        // 대리장부 v1.1.58 — 시·군 접두어가 붙은 도로명(`광주탄벌길`·`용인양지로63번길`) 동선 좌표 수정 (2027-01-02)
        //  · PlacePick.roadSplit/roadStem: 도로명 앞에 붙여 보낸 시·군·생활권 접두어를 뗌 (`광주`+`탄벌길`, `용인`+`양지로63번길`)
        //    · `성남대로`·`광주대로` 처럼 떼면 도로 꼴이 아니면 떼지 않는다 · `분당수서로` 같은 진짜 도로는 그대로 확인됨
        //  · roadToken·adminHints: 뗀 도로 이름으로 주소를 견주고, 접두어 시·군을 지역 단서로 씀
        //  · ReportPlaceResolver.roadHintQueries/roadHintCandidates: `경기 광주시 탄벌길`·`용인시 처인구 양지로63번길` 질의 + 역변환 확인
        //  · roadTownPoint: 지오코딩 실패 시 도로 뿌리(`탄벌`·`양지`)와 같은 동·읍·면(내장 towns.tsv)으로 폴백
        //  · 시·군 단서가 붙은 도로명은 주소에서 도로 이름이 확인(CONFIRMED)될 때만 채택 · GEOCODE_CACHE_VERSION 7 → 8
        // 대리장부 v1.1.59 — 하루 운행 리포트 이미지 하단 중복 `합계` 줄 제거 (2027-01-02)
        //  · ReportRenderer.table: 구분선·`합계`·콜 수·총매출(호박색)·+팁 줄을 없애고 마지막 콜 행 아래 꼬리말 여백만 남김
        //  · heightFor: 합계 줄 몫(104px)을 빼 카드가 그만큼 짧아짐 · tableContentBottom() 추가
        //  · DayReportCalc.statsLine: 하단에서 사라진 운행/공차 거리 내역을 `총 105.8km (운행 94.1 · 공차 11.6)` 괄호로 합침
        // 대리장부 v1.1.60 — 콜마너2 새 홈·콜리스트 로딩·종료 팝업 오인식(`콜마너2 → 자동` 0원) 차단 (2027-01-02)
        //  · CallScreenParser: 새 콜리스트 머리 `(1열) 거리 요금 출발지 (2열) 운행시간 도착지` 가 한 줄 배차 표 머리로 읽히던 것 차단
        //    (한 줄 머리는 `출발지 도착지 요금` 세 낱말만으로 된 줄만 인정)
        //  · 콜마너2 새 홈/대기 화면(`자동+콜리스트`·`콜리스트만 보기`·`콜 수요 지도`·`케어플러스 적용 중`·`도착 자동`·`일반 자동`)과
        //    `콜마너 분할 / 종료 하시겠습니까. / 예 / 아니요` 팝업은 화면째 콜이 아니다
        //  · `콜마너2`·`자동`·`수동`·`콜리스트만 보기`·`종료`·`아니요` 같은 UI 낱말은 칸 전체가 같을 때만 장소에서 거름
        //  · `0원` 표시는 숫자 경계로만 인정 — `잔액 79,200원` 안의 `0원` 이 0원 빈 화면을 살리지 않는다
        //  · 단위 회귀 테스트 6개 (v1.1.60 절)
        // 대리장부 v1.1.61 — 콜마너2 새 2줄 콜리스트(거리·요금·출발지 / 운행시간·도착지) 3건 파싱 (2027-01-02)
        //  · CallScreenParser: 머리 줄 `(1열) 거리 요금 출발지 (2열) 운행시간 도착지` 아래 2줄(또는 다섯 칸) 콜을 전용 파서로 읽는다
        //    (`9.7 현금20K 상대원동 왕십리곱창` / `17분 (성남시수정구)위례35단지` → 20,000원 현금 떴던 콜)
        //    · 한 줄로 합쳐 온 행·칸별 분리·한 줄 통째로 합친 행 모두 지원, 창마다 머리 줄로 나눠 분할 화면의 여러 목록을 읽음
        //    · 금액 `현금20K`·`카드25,000원`·`후불35K`·`25,000`·`현금20`, 운행시간 `17분`·`1시간5분` 인식
        //    · `스틱)`·`오토)` 차량 조건 태그와 `(성남시수정구)` 시·군·구 꼬리표를 장소에서 뗌 (`(제휴)` 는 유지)
        //    · 하단 `조회중`·`예약콜`·`잔액`·`자동`·`일반 설정`·필터 칩은 콜로 잡지 않음 — 빈 로딩 화면(`56142`) 0건
        //  · 단위 회귀 테스트 7개 (v1.1.61 절)
        // 대리장부 v1.1.62 — 콜마너 56154(배차 상세) ↔ 56155(운행 목록) 중복 저장·이중 매출 방지 + 보완 (2027-01-02)
        //  · SeenCallStore: 같은 프로그램·같은 금액·5분 안 잡은 콜의 양쪽 구간이 정식 주소↔짧은 별칭으로 맞으면
        //    (`출발지`·`도착지` 둘 다, 상대 `rawSnippet` 공백/`카/` 제거 후 포함) 한 줄로 합치고 더 긴 상세 주소를 남김
        //  · CallScreenParser.normalize: 줄바꿈 포함 한 노드로 합쳐 온 칸(40자 초과 도착지)을 줄마다 갈라 읽음
        //  · CallScreenParser·SeenCallStore: `입금합계`·`차감합계`·`예상 후불요금`·`예상 운행수수료`·`상황실 연락처` 등 이름표를 장소에서 제외
        //  · PlaceNormalizer.shortArea: 도로명 앞에 붙어 읽힌 리 이름(`광주삼리평촌길12-81` → `삼리`)을 도로명 대신 씀
        //  · 단위 회귀 테스트 10개 (v1.1.62 절)
        versionCode = 103
        versionName = "1.1.62"

        // AdMob 앱 ID — 기본(debug)은 Google 공식 테스트 ID, release 는 buildTypes 에서 실제 ID 로 바꾼다.
        manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"

        // 키가 비어 있으면 앱은 공용 제보를 조용히 건너뛰고 로컬 콜밭만 쓴다
        buildConfigField("String", "FIREBASE_API_KEY", "\"$firebaseApiKey\"")

        // 키가 비어 있으면 지도 피커는 OpenStreetMap 타일 지도로 폴백한다
        buildConfigField("String", "KAKAO_JS_KEY", "\"$kakaoJsKey\"")

        // 비어 있으면 현위치 역지오코딩은 JS 키 + KA 헤더로 부른다 (v1.0.28)
        buildConfigField("String", "KAKAO_REST_KEY", "\"$kakaoRestKey\"")

        // 비어 있으면 운영자 모드 잠금 해제가 아예 되지 않는다 (오픈소스 빌드 안전장치)
        buildConfigField("String", "ADMIN_PASS", "\"$adminPass\"")

        // 비어 있으면 카카오톡 공식 공유를 건너뛴다 (오픈소스 빌드 안전장치)
        buildConfigField("String", "KAKAO_NATIVE_KEY", "\"$kakaoNativeKey\"")

        // 비어 있으면 구글 로그인 버튼을 건너뛴다 — 6자리 코드로만 묶는다 (v1.1.26)
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (keystorePropertiesFile != null) {
            create("release") {
                val storeFileName = keystoreProperties.getProperty("storeFile")
                val candidates = listOf(
                    rootProject.file(storeFileName),
                    keystorePropertiesFile.parentFile.resolve(storeFileName)
                )
                storeFile = candidates.firstOrNull { it.exists() }
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // 개인 테스트용 APK — 정식 앱과 같은 폰에 함께 설치되도록 `.debug` 를 붙인다
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Play 스토어 업로드용 서명 — keystore.properties 가 있을 때만 붙는다.
            signingConfigs.findByName("release")?.let { signingConfig = it }

            // release 빌드는 실제 AdMob 앱 ID (대리장부) 사용
            manifestPlaceholders["admobAppId"] = "ca-app-pub-4832055633016363~1323543030"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        // v1.1.45 이달의 추천왕 — Play 설치 리퍼러 서비스의 공식 AIDL(IInstallReferrerService)을 직접 선언해
        // 외부 SDK 없이 binder 로 부른다 (app/src/main/aidl/.../IInstallReferrerService.aidl)
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric 이 받는 Android 런타임(android-all)을 둘 홈 폴더 — 워크스페이스 공용 캐시를 그대로 쓴다.
        // 저장소를 어디에 두느냐에 따라 `../../` 가 쓰기 안 되는 곳(`/`)이 될 수 있어,
        // 그 상위 폴더에 쓸 수 있을 때만 공용 캐시를 쓰고 아니면 저장소 안 `.robolectric` 을 쓴다.
        val sharedRobolectricHome = rootProject.file("../../.robolectric")
        val robolectricHome = if (sharedRobolectricHome.parentFile?.canWrite() == true) {
            sharedRobolectricHome
        } else {
            rootProject.file(".robolectric")
        }.apply { mkdirs() }
        // 테스트 JVM 의 임시 폴더 — 기본 /tmp 가 작은 환경에서 Robolectric 네이티브 런타임 압축이 실패한다
        val testTmp = rootProject.file(".test-tmp").apply { mkdirs() }
        unitTests.all { test ->
            test.systemProperty("user.home", robolectricHome.absolutePath)
            test.systemProperty("java.io.tmpdir", testTmp.absolutePath)
            test.systemProperty("robolectric.logging", "stdout")
            // Maven Central 이 이 환경에서 429 로 막혀 있어 Google 미러에서 받는다
            test.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            // 이 환경에는 Robolectric 네이티브 라이브러리(.so)가 없어 SQLite 를 JVM 구현(LEGACY)으로 돌린다
            test.systemProperty("robolectric.sqliteMode", "LEGACY")
            // v1.1.47 — 단위 테스트 표시: ReferralManager 가 실제 Firestore 로 프로필·순위표를 부르지 않게 한다
            test.systemProperty("daeri.unitTests", "true")
            test.maxHeapSize = "2g"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.ktx)

    implementation(libs.play.services.ads)
    implementation(libs.guava)
    implementation(libs.play.review.ktx)
    // 플레이 스토어 인앱 업데이트 (v1.1.21)
    implementation(libs.play.app.update.ktx)
    implementation(libs.play.services.auth)
    implementation(libs.kakao.share)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
