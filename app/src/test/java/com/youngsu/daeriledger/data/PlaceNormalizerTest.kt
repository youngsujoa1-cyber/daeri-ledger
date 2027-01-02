package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 장소 글자 → 동 단위 이름 (v1.0.40).
 *
 * 실기기 제보(2026-12-02 01:13): 같은 콜의 도착지가 콜 앱 화면에 따라 `신현동` 으로도
 * `경기 광주시 신현동 504-13` 으로도 읽혀 떴던 콜 두 줄 · 운행 기록 두 건이 생겼다.
 */
class PlaceNormalizerTest {

    @Test
    fun `주소에서 동 단위 이름만 뽑는다`() {
        assertEquals("신현동", PlaceNormalizer.dongOf("경기 광주시 신현동 504-13"))
        assertEquals("신현동", PlaceNormalizer.dongOf("신현동"))
        assertEquals("청담동", PlaceNormalizer.dongOf("서울 강남구 청담동"))
        assertEquals("덕풍동", PlaceNormalizer.dongOf("경기 하남시 덕풍동 카/하남덕풍동하남양꼬치"))
        assertEquals("성내동", PlaceNormalizer.dongOf("서울 강동구 성내동 성내동 404-24"))
        assertEquals("성내3동", PlaceNormalizer.dongOf("서울 강동구 성내3동 404-24"))
        assertEquals("태평리", PlaceNormalizer.dongOf("성남시 수정구 태평리"))
        assertEquals("을지로3가", PlaceNormalizer.dongOf("서울 중구 을지로3가"))
        assertEquals("백암면", PlaceNormalizer.dongOf("용인시 처인구 백암면 박곡리"))
    }

    @Test
    fun `동을 못 찾으면 빈 글자`() {
        // 프로그램 이름·도로명·숫자만 있는 글자는 동네를 모르는 것으로 둔다 — 서로 다른 콜을 묶지 않게
        assertEquals("", PlaceNormalizer.dongOf("카카오T 대리"))
        assertEquals("", PlaceNormalizer.dongOf("수원평동로100"))
        assertEquals("", PlaceNormalizer.dongOf("탁송)ⓓ탁/전기/대구"))
        assertEquals("", PlaceNormalizer.dongOf(""))
        assertEquals("", PlaceNormalizer.dongOf("   "))
        assertEquals("", PlaceNormalizer.dongOf(null))
    }

    @Test
    fun `주소 상세도만 다르면 같은 동네`() {
        assertTrue(PlaceNormalizer.sameDong("신현동", "경기 광주시 신현동 504-13"))
        assertTrue(PlaceNormalizer.sameDong("청담동", "서울 강남구 청담동 12-3"))
        assertFalse(PlaceNormalizer.sameDong("청담동", "경기 광주시 신현동 504-13"))
        // 동네를 모르는 글자끼리는 절대 같다고 하지 않는다
        assertFalse(PlaceNormalizer.sameDong("카카오T 대리", ""))
        assertFalse(PlaceNormalizer.sameDong("수원평동로100", "수원평동로100"))
    }

    // ============================================================ v1.0.41
    // 실기기 02:07~02:10 — 도착지가 `경기 용인시 처인구 ...` 로 잘려 같은 콜이 네 건 등록됐다

    @Test
    fun `말줄임을 떼고 남은 글자를 견준다`() {
        assertEquals("경기 용인시 처인구", PlaceNormalizer.clean("경기 용인시 처인구 ..."))
        assertEquals("경기 용인시 처인구", PlaceNormalizer.clean("  경기   용인시  처인구  …"))
        assertEquals("경기 용인시 처인구 역북동", PlaceNormalizer.clean("경기 용인시 처인구 역북동..."))
        assertEquals("", PlaceNormalizer.clean("..."))
        assertEquals("", PlaceNormalizer.clean(null))
    }

    @Test
    fun `말줄임으로 잘린 주소는 같은 곳으로 본다`() {
        // 제보 화면 그대로 — 같은 글자가 다시 읽혔다
        assertTrue(PlaceNormalizer.samePlace("경기 용인시 처인구 ...", "경기 용인시 처인구 ..."))
        assertTrue(PlaceNormalizer.samePlace("경기 용인시 처인구 ...", "경기 용인시 처인구 …"))
        // 잘린 주소와 번지까지 나온 주소 — 앞부분이 같으니 같은 콜이다
        assertTrue(PlaceNormalizer.samePlace("경기 용인시 처인구 ...", "경기 용인시 처인구 역북동 123"))
        assertTrue(PlaceNormalizer.samePlace("경기 용인시 처인구 역북동 123", "경기 용인시 처인구 ..."))
        // 동이 같은 쪽이 하나라도 있으면 동으로 견준다
        assertTrue(PlaceNormalizer.samePlace("신현동", "경기 광주시 신현동 504-13"))
    }

    @Test
    fun `말줄임이어도 다른 주소는 같은 곳이 아니다`() {
        assertFalse(PlaceNormalizer.samePlace("경기 용인시 처인구 ...", "경기 용인시 수지구 ..."))
        assertFalse(PlaceNormalizer.samePlace("경기 용인시 처인구 ...", "경기 성남시 분당구 정자동"))
        // 동이 다르면 주소가 비슷해도 다른 곳
        assertFalse(PlaceNormalizer.samePlace("경기 용인시 처인구 역북동 123", "경기 용인시 처인구 삼가동 45"))
        // 모르는 글자끼리는 묶지 않는다
        assertFalse(PlaceNormalizer.samePlace("", "경기 용인시 처인구 ..."))
        assertFalse(PlaceNormalizer.samePlace("...", "경기 용인시 처인구 ..."))
        assertFalse(PlaceNormalizer.samePlace(null, null))
        assertFalse(PlaceNormalizer.samePlace("카카오T 대리", "경기 용인시 처인구 ..."))
        // 4자도 안 겹치는 앞부분(`경기` 뿐)은 같은 곳으로 보지 않는다
        assertFalse(PlaceNormalizer.samePlace("경기", "경기 성남시 분당구 정자동"))
    }

    // ============================================================ v1.0.45
    // 사용자: `"나중에 운행기록 등록할 때는 지역만 짧게 등록하자"`
    // 실기기 콜 화면 원문을 그대로 넣어 검증한다.

    @Test
    fun `운행 기록에는 동네 이름만 남긴다`() {
        assertEquals("이의동", PlaceNormalizer.shortArea("24ⓚ■\\이의동 1379"))
        assertEquals("김량장동", PlaceNormalizer.shortArea("김량장동 286"))
        assertEquals("이의동", PlaceNormalizer.shortArea("이의동 1379"))
        assertEquals("성내동", PlaceNormalizer.shortArea("서울 강동구 성내동 성내동 404-24"))
        assertEquals("덕풍동", PlaceNormalizer.shortArea("경기 하남시 덕풍동 카/하남덕풍동하남양꼬치"))
        assertEquals("남사읍", PlaceNormalizer.shortArea("[2:53]남사읍완장리이편한세"))
        assertEquals("상도동", PlaceNormalizer.shortArea("동작구 상도동 동작상도동906번지"))
    }

    @Test
    fun `생활권·시 이름이 붙은 동네는 뒤 동 이름만 쓴다`() {
        assertEquals("백현동", PlaceNormalizer.shortArea("분당백현동.백현마을7단지아"))
        assertEquals("서현동", PlaceNormalizer.shortArea("분당서현동.만강본"))
        assertEquals("신봉동", PlaceNormalizer.shortArea("(용인시수지구)수지신봉동"))
        assertEquals("내손동", PlaceNormalizer.shortArea("3.5/의왕내손동.인덕원센트럴자"))
        assertEquals("인창동", PlaceNormalizer.shortArea("(구리시)구리인창동한진그랑빌@/"))
        assertEquals("인계동", PlaceNormalizer.shortArea("(수원시팔달구)수원인계동(중부대로106번길8/톨포"))
        assertEquals("안양동", PlaceNormalizer.shortArea("(안양시만안구)안양동/수누리감자탕 안양만안점"))
    }

    @Test
    fun `앞 배지·기호와 뒤 건물 이름을 떼어 낸다`() {
        assertEquals("반월동", PlaceNormalizer.shortArea("반월동244-3'엔카모터스"))
        assertEquals("장안동", PlaceNormalizer.shortArea("장안동아씨네화덕족발"))
        assertEquals("보라동", PlaceNormalizer.shortArea("IG보라동남부cc"))
        assertEquals("보라동", PlaceNormalizer.shortArea("40Ⓚ⑫즉후/복장/보라동남부cc2/2"))
        assertEquals("평촌동", PlaceNormalizer.shortArea("45Ⓚgo후불//18:00 평촌동옥돌양곱창대창본"))
        assertEquals("장지동", PlaceNormalizer.shortArea("15Ⓚ★장지동11-2"))
        assertEquals("태전동", PlaceNormalizer.shortArea("태전동와인곳간"))
        assertEquals("세진종합주방", PlaceNormalizer.shortArea("(제휴)세진종합주방"))
        assertEquals("학암동", PlaceNormalizer.shortArea("(하남시)학암동/힐스테이트센트럴위레아파트 정"))
        assertEquals("분당운중", PlaceNormalizer.shortArea("A●분당운중.전주장작불곰탕"))
    }

    @Test
    fun `동네를 모르면 생활권·역 이름을 쓰고 그것도 없으면 기호만 뗐다`() {
        assertEquals("광교", PlaceNormalizer.shortArea("과1)수원시)고)광교에일린의뜰"))
        assertEquals("위례", PlaceNormalizer.shortArea("서울)위례신도시송파꿈에그린위례24단"))
        assertEquals("강남역", PlaceNormalizer.shortArea("강남역 2번출구"))
        // 도로명만 있는 글자는 번지만 떼고 그대로 둔다 — 빈 칸을 만들지 않는다
        assertEquals("수원평동로", PlaceNormalizer.shortArea("수원평동로100"))
        assertEquals("", PlaceNormalizer.shortArea("   "))
        assertEquals("", PlaceNormalizer.shortArea(null))
    }

    @Test
    fun `짧은 지역명도 같은 동네 판정과 호환된다`() {
        // 장부에 동만 넣어도 예전처럼 긴 주소로 들어간 기록과 같은 곳으로 본다
        assertTrue(PlaceNormalizer.samePlace("이의동", "경기 용인시 수지구 이의동 1379"))
        assertTrue(PlaceNormalizer.samePlace("김량장동", "김량장동 286"))
        assertFalse(PlaceNormalizer.samePlace("이의동", "김량장동"))
    }

    @Test
    fun `v1_0_52 - 결제·복장 접두어(카드·정장)를 떼고 지명만 남긴다`() {
        // 실기기 2026-12-03 19:58 콜마너 장부 카드 — `카드]정장)분당정자 → 알파리…`
        assertEquals("분당정자", PlaceNormalizer.shortArea("카드]정장)분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("카드]분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("정장)분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("현금]정장)분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("후불] 카드] 정장) 분당정자"))
        // 접두어를 떼도 동네 이름이 있으면 그대로 동 단위로 줄인다
        assertEquals("정자동", PlaceNormalizer.shortArea("카드]정장)경기 성남시 분당구 정자동"))
        // 지명 꼴로 끝나는 낱말은 괄호가 붙어 있어도 태그로 보지 않는다
        assertEquals("정자동", PlaceNormalizer.shortArea("정자동)"))
        assertEquals("강남역", PlaceNormalizer.shortArea("강남역)"))
        // 태그를 떼면 장소가 남지 않는 글자는 그대로 둔다 — 빈 칸을 만들지 않는다
        assertEquals("카드]정", PlaceNormalizer.shortArea("카드]정"))
    }

    @Test
    fun `v1_0_52 - 결제·복장 접두어가 붙은 글자도 같은 곳으로 본다`() {
        assertTrue(PlaceNormalizer.samePlace("카드]정장)분당정자", "분당정자"))
        assertTrue(PlaceNormalizer.samePlace("현금]정장)분당정자", "카드]분당정자"))
        assertFalse(PlaceNormalizer.samePlace("카드]정장)분당정자", "금곡동"))
    }

    @Test
    fun `v1_0_53 - 서버로 올리는 콜 출발지는 결제·복장 접두어를 떼고 동네 이름만 남긴다`() {
        // 공용 콜밭 서버에 그대로 올라간 이름 — `세미)️분당운중동정선한우` · `정장)분당운중` 이 보였다 (v1.0.53)
        assertEquals("운중동", RideSpotGate.departureName(PlaceNormalizer.shortArea("세미)️분당운중동정선한우")))
        assertEquals("분당운중", RideSpotGate.departureName(PlaceNormalizer.shortArea("정장)분당운중")))
        assertEquals("분당운중", RideSpotGate.departureName(PlaceNormalizer.shortArea("세미정장)분당운중")))
    }

    @Test
    fun `v1_0_48 - 즉후 태그와 행정 머리를 떼고 동네 이름만 남긴다`() {
        // 실기기 2026-12-03 01:14 콜마너 상세 — `출발지 즉후)금천구가산동디지털엠파이…`
        assertEquals("가산동", PlaceNormalizer.shortArea("즉후)금천구가산동디지털엠파이…"))
        assertEquals("가산동", PlaceNormalizer.shortArea("금천구가산동디지털엠파이"))
        assertEquals("풍덕천동", PlaceNormalizer.shortArea("*용인시수지구풍덕천동 신정마을 진"))
        // 시·군·구가 여러 개 붙어도 가장 가까운 동네 이름을 쓴다
        assertEquals("정자동", PlaceNormalizer.shortArea("성남시분당구정자동"))
        assertEquals("학암동", PlaceNormalizer.shortArea("경기 하남시 학암동"))
        // `구` 가 단어 끝이 아니라 이름 안에 있는 경우는 그대로 둔다
        assertEquals("구로동", PlaceNormalizer.shortArea("구로동 123-4"))
    }

    @Test
    fun `v1_0_54 - 지명 앞 기호·법 태그·슬래시를 떼고 지명만 남긴다`() {
        // 실기기 2026-12-03 23:15 (`50546`·`50544`)
        assertEquals("화성월문리산장어전복한우", PlaceNormalizer.shortArea("♥법/화성월문리산장어전복한우"))
        assertEquals("분당백현.판교알파리움205동", PlaceNormalizer.clean("법]분당백현.판교알파리움205동"))
        assertEquals("만세구 향남읍 행정리", PlaceNormalizer.clean("ⓥ\\만세구 향남읍 행정리"))
        assertEquals("향남읍", PlaceNormalizer.shortArea("ⓥ\\만세구 향남읍 행정리"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("●카드]정장)분당정자"))
        // 결제 슬래시 접두어도 지명 앞이면 뗀다
        assertEquals("분당정자", PlaceNormalizer.shortArea("카드/분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("후불/분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("현금/분당정자"))
    }

    @Test
    fun `v1_0_54 - 기호가 붙어도 같은 곳으로 본다`() {
        assertTrue(PlaceNormalizer.samePlace("♥법/화성월문리산장어전복한우", "화성월문리산장어전복한우"))
        assertTrue(PlaceNormalizer.samePlace("●카드]정장)분당정자", "분당정자"))
        assertTrue(PlaceNormalizer.samePlace("ⓥ\\만세구 향남읍 행정리", "향남읍"))
        assertFalse(PlaceNormalizer.samePlace("♥법/화성월문리산장어전복한우", "분당정자"))
    }

    @Test
    fun `v1_0_54 - 로지 배차 표의 탁송 칸 글자는 건드리지 않는다`() {
        // 기존 `탁송)ⓓ탁/전기/대구ㅈ…` 원문 유지 규칙 — 배지 낱말이 지명 안에 든 경우는 그대로 둔다
        assertEquals("탁송)ⓓ탁/전기/대구", PlaceNormalizer.stripLeadNoise("탁송)ⓓ탁/전기/대구"))
        assertEquals("", PlaceNormalizer.dongOf("탁송)ⓓ탁/전기/대구"))
        // 지명 이어가 아닌 슬래시는 건드리지 않는다
        assertEquals("서울 강동구 성내동 성내동 404-24", PlaceNormalizer.stripLeadNoise("서울 강동구 성내동 성내동 404-24"))
    }

    @Test
    fun `v1_0_54 - 서버로 보낼 상세 출발지는 건물·상호를 남긴다`() {
        assertEquals("화성월문리산장어전복한우", PlaceNormalizer.pinpointArea("♥법/화성월문리산장어전복한우…"))
        assertEquals("정자동 힐튼호텔서울판교", PlaceNormalizer.pinpointArea("정자동 힐튼호텔서울판교"))
        assertEquals("경기 용인 수지구 풍덕천동", PlaceNormalizer.pinpointArea("경기 용인 수지구 풍덕천동 ..."))
        assertEquals("이의동 1379", PlaceNormalizer.pinpointArea("24ⓚ■\\이의동 1379"))
        assertEquals("", PlaceNormalizer.pinpointArea("  "))
    }

    // ============================================================ v1.0.57
    // 실기기 제보(2026-12-05 00:11~00:12) — `마장면오천리 → 갈산동` 직후 `마장면 → 갈산동` 이 1분 만에 또 들어갔다

    @Test
    fun `v1_0_57 - 읍면 아래 리 표기가 달라도 같은 동네다`() {
        assertTrue(PlaceNormalizer.samePlace("마장면오천리", "마장면"))
        assertTrue(PlaceNormalizer.samePlace("마장면", "마장면오천리"))
        assertTrue(PlaceNormalizer.samePlace("백암면근창리", "백암면"))
        assertTrue(PlaceNormalizer.samePlace("모현읍왕산리", "모현읍"))
        assertTrue(PlaceNormalizer.sameDong("마장면오천리", "마장면"))
        // 다른 읍·면은 다른 곳이다
        assertFalse(PlaceNormalizer.samePlace("마장면오천리", "백암면"))
        assertFalse(PlaceNormalizer.samePlace("모현읍왕산리", "모현읍구수리"))
        // 리 이름만으로는 어느 읍·면인지 알 수 없다 — 묶지 않는다
        assertFalse(PlaceNormalizer.samePlace("오천리", "마장면"))
    }

    @Test
    fun `v1_0_57 - 짧은 지역명은 읍면까지만 남긴다`() {
        assertEquals("마장면", PlaceNormalizer.shortArea("마장면오천리"))
        assertEquals("백암면", PlaceNormalizer.shortArea("백암면근창리 123"))
        assertEquals("태평리", PlaceNormalizer.shortArea("태평리"))
    }

    // ============================================================ v1.0.58
    // 실기기 제보(2026-12-05) — 같은 동이어도 건물이 다르면 다른 콜, 같은 건물 재인식은 같은 콜

    @Test
    fun `v1_0_58 - 상세 주소는 건물명·지번까지 같아야 같은 곳이다`() {
        // 같은 동·같은 도착지라도 출발 건물이 다르면 다른 콜이다
        assertFalse(PlaceNormalizer.sameDetailPlace("정자동 젤존빌딩", "정자동 백궁빌딩"))
        assertFalse(PlaceNormalizer.sameDetailPlace("논현.서울황태본점 2번출구", "논현.서울황태본점"))
        // 같은 건물이면 기호·결제 태그·띄어쓰기가 달라도 같다
        assertTrue(PlaceNormalizer.sameDetailPlace("정자동 젤존빌딩", "정자동젤존빌딩"))
        assertTrue(
            PlaceNormalizer.sameDetailPlace(
                "●정장)논현.서울황태본점(논현로…",
                "정장)논현.서울황태본점(논현로…"
            )
        )
        assertTrue(PlaceNormalizer.sameDetailPlace("법]용인동천동14", "용인동천동14"))
        // 말줄임으로 잘린 쪽은 남은 앞부분으로 견준다
        assertTrue(PlaceNormalizer.sameDetailPlace("경기 용인시 처인구 ...", "경기 용인시 처인구 역북동 123"))
    }

    @Test
    fun `v1_0_58 - 상세 주소가 비어 있으면 견주지 않는다`() {
        assertFalse(PlaceNormalizer.sameDetailPlace("", "정자동"))
        assertFalse(PlaceNormalizer.sameDetailPlace("정자동", ""))
        assertFalse(PlaceNormalizer.sameDetailPlace(null, null))
    }

    // ============================================================ v1.0.62
    // 실기기 제보(2026-12-06 00:45·00:50 로지D1) — 배차 표 출발지 `즉후/^송도프렌즈스크린`.
    // 꼬리표가 남아 `송도 → 송정동 65,000원` 과 다른 곳으로 판정됐고, 5분 뒤 같은 콜이 한 건 더 등록됐다.

    @Test
    fun `v1_0_62 - 출발지 앞 콜 조건 꼬리표와 표시 기호를 뗀다`() {
        assertEquals("송도프렌즈스크린", PlaceNormalizer.stripLeadNoise("즉후/^송도프렌즈스크린"))
        assertEquals("송도프렌즈스크린", PlaceNormalizer.stripLeadNoise("즉후/*송도프렌즈스크린"))
        assertEquals("송도프렌즈스크린", PlaceNormalizer.stripLeadNoise("즉후/송도프렌즈스크린"))
        assertEquals("송도프렌즈스크린", PlaceNormalizer.stripLeadNoise("즉현/^송도프렌즈스크린"))
        assertEquals("분당정자동.젤존타워3", PlaceNormalizer.stripLeadNoise("상담/분당정자동.젤존타워3"))
        assertEquals("용인동천동14", PlaceNormalizer.stripLeadNoise("신용/용인동천동14"))
        assertEquals("화성월문리산장어전복한우", PlaceNormalizer.stripLeadNoise("법인/화성월문리산장어전복한우"))
        // 꼬리표 뒤에 표시 기호가 또 붙어도 지명만 남는다
        assertEquals("송도프렌즈스크린", PlaceNormalizer.stripLeadNoise("즉후/=^송도프렌즈스크린"))
        // 요금·출발 시각 칸이 장소 칸에 섞인 옛 표 행은 그대로 둔다 — 그 화면은 따로 읽는다
        assertEquals("즉후/22:20출/30k", PlaceNormalizer.stripLeadNoise("즉후/22:20출/30k"))
    }

    @Test
    fun `v1_0_62 - 즉후 꼬리표가 붙어도 장부에는 앞서 잡은 콜과 같은 짧은 지명이 들어간다`() {
        assertEquals("송도", PlaceNormalizer.shortArea("즉후/^송도프렌즈스크린"))
        assertEquals("송도", PlaceNormalizer.shortArea("송도"))
        assertEquals("송정동", PlaceNormalizer.shortArea("[0:45]광주시)**광주송정동우림필"))
        // 목록 카드의 짧은 이름도 같다
        assertEquals("송도프렌즈스크린", com.youngsu.daeriledger.util.RideListLabel.shortPlace("즉후/^송도프렌즈스크린"))
        // 동 이름을 못 찾는 짧은 지명(`송도`)과 상세 지명(`송도프렌즈스크린`)은 같은 곳으로 보지 않는다 —
        // 중복 판정은 [SeenCallStore] 가 20분 창에서 글자 포함 관계([sameRoutePlace])로 따로 본다
        assertFalse(PlaceNormalizer.samePlace("송도", "송도프렌즈스크린"))
    }

    // 실기기 제보(2026-12-09 01:45~01:47, 로지D1~D3) — `65,000원` 경유콜 하나가
    // `경)석촌동[노랑… → 안산원시동` · `석촌동 → 성곡동` · `석촌동 → 안산원시동` 으로 세 번 읽혔다.

    @Test
    fun `v1_0_68 - 경유 표시 경 와 대괄호 등급 배지를 떼고 지명만 남긴다`() {
        assertEquals("석촌동[노랑...", PlaceNormalizer.stripViaBadge("경)석촌동[노랑..."))
        assertEquals("석촌동", PlaceNormalizer.stripBrackets("석촌동[노랑..."))
        assertEquals("석촌동", PlaceNormalizer.stripLeadNoise("경)석촌동[노랑..."))
        assertEquals("석촌동", PlaceNormalizer.stripLeadNoise("경유)석촌동[노랑…"))
        assertEquals("석촌동", PlaceNormalizer.shortArea("경)석촌동[노랑..."))
        assertEquals("성곡동", PlaceNormalizer.shortArea("경)성곡동"))
        // 닫힌 대괄호·칸 이름표도 장소가 아니다
        assertEquals("정자동", PlaceNormalizer.stripBrackets("정자동[제휴]"))
        assertEquals("신천역4", PlaceNormalizer.stripBrackets("[출발] 신천역4"))
        // 지명 앞 글자 `경기`·`경남` 은 괄호가 없으니 그대로 둔다
        assertEquals("경기 광주시 신현동", PlaceNormalizer.stripViaBadge("경기 광주시 신현동"))
        assertEquals("경기 광주시 신현동 504-13", PlaceNormalizer.stripLeadNoise("경기 광주시 신현동 504-13"))
    }

    @Test
    fun `v1_0_68 - 경유 표시가 붙은 출발지도 같은 곳으로 견준다`() {
        assertTrue(PlaceNormalizer.samePlace("경)석촌동[노랑...", "석촌동"))
        assertTrue(PlaceNormalizer.sameDetailPlace("경)석촌동[노랑...", "석촌동"))
        assertEquals("석촌동", PlaceNormalizer.dongOf("경)석촌동[노랑..."))
    }

    @Test
    fun `v1_0_68 - 경유 표시는 화면 글자 어디에 있어도 알아본다`() {
        assertTrue(
            PlaceNormalizer.hasViaBadge("로지D1 · 경)석촌동[노랑... → 안산원시동 · 65,000원")
        )
        assertTrue(PlaceNormalizer.hasViaBadge("경)성곡동"))
        assertTrue(PlaceNormalizer.hasViaBadge("오더/경유)수내,고등 → 서판교+"))
        assertFalse(PlaceNormalizer.hasViaBadge("석촌동 → 안산원시동 65,000원"))
        assertFalse(PlaceNormalizer.hasViaBadge("경기 광주시 신현동 504-13"))
    }

    // 실기기 제보(2026-12-13 16:46·19:26, 로지) — 사무실이 정산하면서 도착지를 `32분대기-잠실...` 으로
    // 고쳐 두었고, 대리장부가 그 줄을 새 콜로 읽어 장부에 한 건 더 넣었다.

    @Test
    fun `v1_1_7 - 도착지 앞에 붙은 대기·정산 메모를 떼고 지명만 남긴다`() {
        assertEquals("잠실...", PlaceNormalizer.stripWaitMemo("32분대기-잠실..."))
        assertEquals("잠실", PlaceNormalizer.shortArea("32분대기-잠실..."))
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("대기-잠실"))
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("32분-잠실"))
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("[30분대기]잠실"))
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("(대기)잠실"))
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("대기32분-잠실"))
        // 꼬리에 붙은 메모도 뗀다
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("잠실-32분대기"))
        assertEquals("잠실", PlaceNormalizer.stripWaitMemo("잠실(30분대기)"))
    }

    @Test
    fun `v1_1_7 - 메모가 붙은 칸만 알아본다 - 메모 없는 지명은 그대로 둔다`() {
        assertTrue(PlaceNormalizer.hasWaitMemo("32분대기-잠실..."))
        assertTrue(PlaceNormalizer.hasWaitMemo("대기-잠실"))
        assertFalse(PlaceNormalizer.hasWaitMemo("잠실"))
        assertFalse(PlaceNormalizer.hasWaitMemo("잠실엘스@동문129"))
        assertFalse(PlaceNormalizer.hasWaitMemo("여주삼군"))
        // 지명 안에 `대기`·`분` 이 들어 있어도 메모 꼴이 아니면 건드리지 않는다
        assertFalse(PlaceNormalizer.hasWaitMemo("대기동"))
        assertFalse(PlaceNormalizer.hasWaitMemo("지묘동/50대기사님"))
        // 메모만 있는 칸은 지명이 아니다 — 비우지 않고 그대로 둔다
        assertEquals("20분대기", PlaceNormalizer.stripWaitMemo("20분대기"))
        // 메모가 없는 글자는 앞뒤 공백만 정리해 그대로 돌려준다
        assertEquals("경기 광주시 신현동 504-13", PlaceNormalizer.stripWaitMemo(" 경기 광주시 신현동 504-13 "))
    }

    @Test
    fun `v1_1_7 - 메모를 떼면 앞서 잡은 콜과 같은 곳이다`() {
        assertTrue(PlaceNormalizer.sameWaitMemoPlace("잠실엘스@동문129", "32분대기-잠실..."))
        assertTrue(PlaceNormalizer.sameWaitMemoPlace("32분대기-잠실...", "잠실엘스@동문129"))
        assertEquals(
            "잠실",
            PlaceNormalizer.stripWaitMemo("32분대기-잠실...").let { PlaceNormalizer.shortArea(it) }
        )
        // 메모가 어느 쪽에도 없으면 같은 콜로 보지 않는다 — 메모 없는 정상 재운행을 막지 않는다
        assertFalse(PlaceNormalizer.sameWaitMemoPlace("잠실엘스@동문129", "잠실엘스@동문129"))
        // 메모를 떼도 다른 곳이면 다른 콜이다
        assertFalse(PlaceNormalizer.sameWaitMemoPlace("32분대기-잠실...", "삼성동"))
    }

    // 실기기 제보(2026-12-14 21:12·21:15 로지D1 `52843`·`52845`) — `55,000원` 법인 후불 콜 하나가
    // `21:12 정자동 → 주별내동` · `21:12 연기 → 별내동` 으로 장부에 두 건 들어갔다.
    //  상세배차정보의 두 줄은 `[회사]분당정자동 25-1 에스케이유타워` ·
    //  `[자택]남양주별내동.남광하우스토리 ■법인후불/` 이었다.

    @Test
    fun `v1_1_14 - 시 이름이 붙어 읽힌 동은 남양주별내동이 아니라 별내동이다`() {
        // `남양` + `주별내동` 으로 잘려 장부에 `주별내동` 이라는 없는 동네가 들어갔다
        assertEquals("별내동", PlaceNormalizer.shortArea("남양주별내동"))
        assertEquals("별내동", PlaceNormalizer.shortArea("남양주별내동.남광하우스토리"))
        assertEquals("별내동", PlaceNormalizer.shortArea("[자택]남양주별내동.남광하우스토리 ■법인후불/"))
        // 시 이름을 떼는 규칙은 그대로 — 생활권·시 이름이 붙은 다른 지명도 같은 결과다
        assertEquals("정자동", PlaceNormalizer.shortArea("분당정자동 25-1 에스케이유타워"))
        assertEquals("정자동", PlaceNormalizer.shortArea("성남시분당구정자동"))
        assertEquals("신봉동", PlaceNormalizer.shortArea("(용인시수지구)수지신봉동"))
        assertEquals("인창동", PlaceNormalizer.shortArea("(구리시)구리인창동한진그랑빌@/"))
        assertEquals("마장면", PlaceNormalizer.shortArea("마장면오천리"))
    }

    @Test
    fun `v1_1_14 - 견주는 동 이름도 시 이름을 떼고 견준다`() {
        assertEquals("별내동", PlaceNormalizer.dongOf("남양주별내동"))
        assertEquals("별내동", PlaceNormalizer.dongOf("[자택]남양주별내동.남광하우스토리 ■법인후불/"))
        assertEquals("정자동", PlaceNormalizer.dongOf("분당정자동"))
        assertEquals("정자동", PlaceNormalizer.dongOf("[회사]분당정자동 25-1 에스케이유타워"))
        assertEquals("정자동", PlaceNormalizer.dongOf("성남시분당구정자동"))
        // 짧은 지명은 그대로 둔다
        assertEquals("성내3동", PlaceNormalizer.dongOf("성내3동"))
        assertEquals("태평리", PlaceNormalizer.dongOf("성남시 수정구 태평리"))
    }

    @Test
    fun `v1_1_14 - 같은 동네를 다르게 읽은 두 줄은 같은 곳이다`() {
        val home = "[자택]남양주별내동.남광하우스토리 ■법인후불/"
        val company = "[회사]분당정자동 25-1 에스케이유타워"
        assertTrue(PlaceNormalizer.samePlace(home, "별내동"))
        assertTrue(PlaceNormalizer.samePlace("별내동", home))
        assertTrue(PlaceNormalizer.samePlace(company, "정자동"))
        assertTrue(PlaceNormalizer.samePlace("정자동", "분당정자동"))
        // 다른 곳은 여전히 다른 곳이다
        assertFalse(PlaceNormalizer.samePlace("증포동", "논현동"))
        assertFalse(PlaceNormalizer.samePlace("정자동", "별내동"))
    }

    // ============================================================ v1.1.41 — 로지D2 경유/ · 괄호 주소 · 건물 동 · 리 번지
    // 실기기 2026-12-26 20:07 로지D2 상세배차정보:
    //  · 출발지 `경유/` + `정자동백궁프라자1차지하1층>이매동106-6>` → 카드에 `경유/경유/정…` 이 보이고 이매동이 사라졌다
    //  · 도착지 `서울 강남구 역삼동)역삼아이파크207동` → 장부에 `파크207동` 이 찍혔다 (진짜 동은 역삼동)

    @Test
    fun `v1_1_41 - 괄호 뒤 건물 이름이 붙어도 진싸 동네를 고르고 건물 동 번호로 자르지 않는다`() {
        // `)` 앞의 행정동이 진싸 동네다
        assertEquals("역삼동", PlaceNormalizer.shortArea("서울 강남구 역삼동)역삼아이파크207동"))
        assertEquals("역삼동", PlaceNormalizer.dongOf("서울 강남구 역삼동)역삼아이파크207동"))
        assertEquals("역삼동", PlaceNormalizer.shortArea("역삼동)역삼아이파크207동"))
        assertEquals("정자동", PlaceNormalizer.shortArea("경기 성남시 분당구 정자동)백궁프라자"))
        assertEquals("정자동", PlaceNormalizer.dongOf("경기 성남시 분당구 정자동)백궁프라자"))
        assertEquals("덕풍동", PlaceNormalizer.shortArea("경기 하남시 덕풍동)하남덕풍동하남양꼬치"))

        // `)` 앞 동네가 빠진 주소에서도 건물 동 번호(`207동`)로 잘라 `파크207동` 같은 이름을 만들지 않는다
        assertEquals("역삼아이파크207동", PlaceNormalizer.shortArea("역삼아이파크207동"))
        assertEquals("역삼아이파크207동", PlaceNormalizer.dongOf("역삼아이파크207동"))
        assertEquals("역삼아이파크207동", PlaceNormalizer.shortArea("서울)역삼아이파크207동"))
        assertEquals("래미안대치팰리스101동", PlaceNormalizer.shortArea("래미안대치팰리스101동"))

        // 행정동 번호(`성내3동`·`광교2동`·`상계10동`)와 생활권 이름(`분당백현동`)은 종전 그대로
        assertEquals("성내3동", PlaceNormalizer.shortArea("성내3동"))
        assertEquals("광교2동", PlaceNormalizer.shortArea("광교2동"))
        assertEquals("상계10동", PlaceNormalizer.shortArea("상계10동"))
        assertEquals("정자2동", PlaceNormalizer.shortArea("분당정자2동"))
        assertEquals("백현동", PlaceNormalizer.shortArea("분당백현동"))
    }

    @Test
    fun `v1_1_41 - 경유 표시 슬래시와 이름표를 반복해 붙여도 장소 앞에서 뗀다`() {
        assertEquals("정자동", PlaceNormalizer.stripLeadNoise("경유/정자동"))
        assertEquals(
            "정자동백궁프라자1차지하1층>이매동106-6>",
            PlaceNormalizer.stripLeadNoise("경유/경유/정자동백궁프라자1차지하1층>이매동106-6>")
        )
        assertEquals("정자동", PlaceNormalizer.shortArea("경유/경유/정자동백궁프라자1차지하1층>이매동106-6>"))
        assertEquals("정자동", PlaceNormalizer.shortArea("경유/ 정자동백궁프라자1차지하1층>이매동106-6>"))
        assertEquals("구갈동", PlaceNormalizer.shortArea("경유1: 구갈동 엘리트빌"))
        assertEquals("죽전동", PlaceNormalizer.shortArea("경유지: 죽전동"))
        assertEquals("죽전동", PlaceNormalizer.shortArea("경유지1: 죽전동"))
        // 경유 표시뿐인 칸은 그대로 둔다 (빈 칸을 만들지 않는다)
        assertEquals("경유/", PlaceNormalizer.stripLeadNoise("경유/"))
        // 경유/ 도 경유콜 표시로 본다
        assertTrue(PlaceNormalizer.hasViaBadge("경유/정자동"))
        assertTrue(PlaceNormalizer.hasViaBadge("경유/경유/정자동"))
    }

    @Test
    fun `v1_1_41 - 사슬로 이은 경유 구간은 첫 구간이 출발지 나머지가 경유지다`() {
        assertEquals(
            listOf("정자동백궁프라자1차지하1층", "이매동106-6"),
            PlaceNormalizer.splitWaypointChain("정자동백궁프라자1차지하1층>이매동106-6>")
        )
        assertEquals(
            listOf("정자동킨스타워", "이매동106-6", "수내동도촌마을"),
            PlaceNormalizer.splitWaypointChain("정자동킨스타워>이매동106-6>수내동도촌마을>")
        )
        assertEquals(
            listOf("정자동백궁프라자1차지하1층", "이매동106-6"),
            PlaceNormalizer.splitWaypointChain("경유/경유/정자동백궁프라자1차지하1층>이매동106-6>")
        )
        assertTrue(PlaceNormalizer.splitWaypointChain("정자동").isEmpty())
        assertEquals("정자동", PlaceNormalizer.shortArea("정자동백궁프라자1차지하1층>이매동106-6>"))
        assertEquals("이매동", PlaceNormalizer.shortArea("이매동106-6>"))
    }

    @Test
    fun `v1_1_41 - 여러 경유지도 각각 줄여 이매동과 수내동을 모두 남긴다`() {
        assertEquals("이매동 · 수내동", PlaceNormalizer.shortViaList("이매동106-6 · 수내동도촌마을"))
        assertEquals("이매동", PlaceNormalizer.shortViaList("이매동106-6"))
        assertEquals("", PlaceNormalizer.shortViaList(""))
    }

    @Test
    fun `v1_1_41 - 리 읍 면 번지와 상호 속 협동 을 동네로 오인하지 않는다`() {
        assertEquals("무극리", PlaceNormalizer.shortArea("무극리 93"))
        assertEquals("무극리", PlaceNormalizer.dongOf("무극리 93"))
        assertEquals("금왕읍", PlaceNormalizer.shortArea("금왕읍/무극리 93"))
        assertEquals("남평읍", PlaceNormalizer.shortArea("남평읍/교원리 23-4"))
        assertEquals("망포동", PlaceNormalizer.shortArea("수원시 영통구 망포동 488"))
        // 콜마너 실기기 `(제휴)보개농업협동조합` — 상호 속 `협동` 이 `업협동` 으로 잘렸다
        assertEquals("보개농업협동조합", PlaceNormalizer.shortArea("(제휴)보개농업협동조합"))
        // `동` 으로 끝나는 진짜 동네는 그대로 (`태전동`·`정자동`)
        assertEquals("태전동", PlaceNormalizer.shortArea("태전동와인곳간"))
        assertEquals("정자동", PlaceNormalizer.shortArea("정자동와인곳간"))
        assertEquals("은행동", PlaceNormalizer.shortArea("은행동"))
    }

    @Test
    fun `v1_1_42 - 콜카드 원문에서 지도 조회용 한 곳 이름만 남기고 상세 주소를 따로 꺼낸다`() {
        val raw = "경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차"
        // `경유/` 머리표 · `>` 경유 사슬 · `상세:` 뒤 주소 · 꼬리 `,` 를 정리
        assertEquals("정자동백궁프라자1차지하1층", PlaceNormalizer.callQueryPlace(raw))
        assertEquals("정자동백궁프라자1차지하1층", PlaceNormalizer.callQueryPlace("경유/ 정자동백궁프라자1차지하1층>이매동106-6>"))
        assertEquals("정자동백궁프라자1차지하1층", PlaceNormalizer.callQueryPlace("경유/경유/정자동백궁프라자1차지하1층"))
        assertEquals("경기 성남시 분당구 정자동 159-1 백궁프라자1차", PlaceNormalizer.callDetailAddress(raw))
        // `)`) 구분 기호
        assertEquals("역삼동 역삼아이파크207동", PlaceNormalizer.callQueryPlace("역삼동)역삼아이파크207동"))
        assertEquals("", PlaceNormalizer.callDetailAddress("역삼동)역삼아이파크207동"))
        // 이미 정제된 이름·보통 주소는 그대로
        assertEquals("정자동백궁프라자1차지하1층", PlaceNormalizer.callQueryPlace("정자동백궁프라자1차지하1층"))
        assertEquals("경기 고양 덕양구 화정동", PlaceNormalizer.callQueryPlace("경기 고양 덕양구 화정동"))
        assertEquals("정자동", PlaceNormalizer.callQueryPlace("경유/ 정자동"))
        assertEquals("", PlaceNormalizer.callDetailAddress("경기 고양 덕양구 화정동"))
        assertEquals("", PlaceNormalizer.callQueryPlace(""))
    }

    // ============================================================ v1.1.48 — 생활권 약칭(분당정자·분당운중)을 동 이름으로 풀기
    // 실기기 제보(2026-12-28 19:31·21:35): `정자동 → 운중동` 30,000원 콜을 2시간 4분 뒤 같은 앱 카드가
    // `분당정자 → 분당운중동.산운1단…` 으로 다시 보여 줘 같은 콜이 장부에 한 건 더 들어갔다.

    @Test
    fun `v1_1_48 - 동을 빼고 적은 생활권 약칭은 동 이름으로 풀어 견준다`() {
        assertEquals("정자동", PlaceNormalizer.dongOf("분당정자"))
        assertEquals("운중동", PlaceNormalizer.dongOf("분당운중"))
        assertEquals("운중동", PlaceNormalizer.dongOf("분당운중동.산운1단지"))
        assertEquals("정자동", PlaceNormalizer.dongOf("카드]정장)분당정자"))
        assertTrue(PlaceNormalizer.samePlace("정자동", "분당정자"))
        assertTrue(PlaceNormalizer.samePlace("분당정자", "정자동"))
        assertTrue(PlaceNormalizer.samePlace("정자동 25-1 SKU타워", "분당정자"))
        assertTrue(PlaceNormalizer.samePlace("분당운중동.산운1단지", "분당운중"))
        assertTrue(PlaceNormalizer.samePlace("운중동", "분당운중동.산운1단..."))
        // 분당의 같은 꼴 약칭도 함께 푼다
        assertEquals("서현동", PlaceNormalizer.dongOf("분당서현"))
        assertEquals("수내동", PlaceNormalizer.dongOf("분당수내"))
        assertEquals("야탑동", PlaceNormalizer.dongOf("분당야탑"))
        assertEquals("이매동", PlaceNormalizer.dongOf("분당이매"))
        assertEquals("백현동", PlaceNormalizer.dongOf("분당백현"))
        assertEquals("금곡동", PlaceNormalizer.dongOf("분당금곡"))
        assertEquals("구미동", PlaceNormalizer.dongOf("분당구미"))
        assertEquals("삼평동", PlaceNormalizer.dongOf("분당삼평"))
        assertEquals("판교동", PlaceNormalizer.dongOf("분당판교"))
        assertEquals("판교동", PlaceNormalizer.dongOf("분당동판교"))
        // 다른 동네는 여전히 다른 곳 — 서로 다른 분당 약칭을 하나로 묶지 않는다
        assertFalse(PlaceNormalizer.samePlace("분당정자", "금곡동"))
        assertFalse(PlaceNormalizer.samePlace("분당정자", "수내동"))
        assertFalse(PlaceNormalizer.samePlace("분당운중", "백현동"))
    }

    @Test
    fun `v1_1_48 - 약칭은 동네 전체 이름이라 동 이름뿐인 칸으로 본다`() {
        assertTrue(PlaceNormalizer.isBareAreaName("분당정자"))
        assertTrue(PlaceNormalizer.isBareAreaName("분당운중"))
        assertTrue(PlaceNormalizer.isBareAreaName("카드]정장)분당정자"))
        // 상세 건물 이름이 붙었으면 동네 이름만 있는 칸이 아니다
        assertFalse(PlaceNormalizer.isBareAreaName("분당운중동.산운1단지"))
        assertFalse(PlaceNormalizer.isBareAreaName("분당정자동.SKU타워"))
        assertFalse(PlaceNormalizer.isBareAreaName("분당정자파크부점"))
    }

    @Test
    fun `v1_1_48 - 장부에 보이는 짧은 이름은 종전처럼 분당정자 그대로다`() {
        assertEquals("분당정자", PlaceNormalizer.shortArea("카드]정장)분당정자"))
        assertEquals("분당정자", PlaceNormalizer.shortArea("분당정자"))
        assertEquals("분당운중", PlaceNormalizer.shortArea("정장)분당운중"))
        // 상세 주소 비교는 종전처럼 건물까지 보므로 다른 표기는 다르다 (건물 구분 보존)
        assertFalse(PlaceNormalizer.sameDetailPlace("정자동 25-1 SKU타워", "분당정자"))
        assertFalse(PlaceNormalizer.sameDetailPlace("정자동 젤존빌딩", "정자동 백궁빌딩"))
    }

    // ============================================================ v1.1.51 — 콜마너 `고객정보` 꼬리 `|` · 붙여 쓴 시 이름
    // 실기기 2026-12-29 05:19 ③ `용인구갈동 → 고산동`: 원문은 `용인구갈동.기흥ICT밸리A동||` ·
    //  `광주고산동.오포자이디오브4블록405동|`. 끝 `|` 가 남고, `구갈동` 이 `구` 글자 때문에
    //  시 이름을 못 떼어 `dongOf("용인구갈동…")` 이 `구갈동` 이 아니라 `용인구갈동` 이 됐다.

    @Test
    fun `v1_1_51 - 끝 파이프와 붙여 쓴 시 이름을 떼고 동 이름을 꺼낸다`() {
        assertEquals("구갈동", PlaceNormalizer.dongOf("용인구갈동.기흥ICT밸리A동||"))
        assertEquals("구갈동", PlaceNormalizer.dongOf("용인구갈동"))
        assertEquals("고산동", PlaceNormalizer.dongOf("광주고산동.오포자이디오브4블록405동|"))
        assertEquals("구갈동", PlaceNormalizer.shortArea("용인구갈동.기흥ICT밸리A동||"))
        assertEquals("고산동", PlaceNormalizer.shortArea("광주고산동.오포자이디오브4블록405동|"))
        // 첫 글자가 `구` 인 진짜 동 이름이면 시 이름을 떼고 그대로 돌려준다
        assertEquals("구서동", PlaceNormalizer.dongOf("용인구서동"))
        // `금천시흥동`(금천구 시흥동) 처럼 꼬리가 `시` 로 시작하면 종전처럼 시 이름으로 떼지 않는다
        assertEquals("금천시흥동", PlaceNormalizer.shortArea("(금천구)금천시흥동벽산5단지"))
        // 행정 글자가 꼬리 안쪽에 섞인 경우는 예전처럼 떼지 않는다 (`성남시분당구정자동` → 정자동 은 adminTail 몫)
        assertEquals("정자동", PlaceNormalizer.dongOf("성남시분당구정자동"))
    }

    @Test
    fun `v1_1_51 - 끄트머리 파이프는 clean 과 callQueryPlace 에서도 뗀다`() {
        assertEquals("용인구갈동.기흥ICT밸리A동", PlaceNormalizer.clean("용인구갈동.기흥ICT밸리A동||"))
        assertEquals("광주고산동.오포자이디오브4블록405동", PlaceNormalizer.clean("광주고산동.오포자이디오브4블록405동|"))
        assertEquals("용인구갈동.기흥ICT밸리A동", PlaceNormalizer.callQueryPlace("용인구갈동.기흥ICT밸리A동||"))
        assertEquals("광주고산동.오포자이디오브4블록405동", PlaceNormalizer.callQueryPlace("광주고산동.오포자이디오브4블록405동|"))
        // 같은 곳인지 견줄 때도 파이프가 남지 않아 같은 동으로 묶인다
        assertTrue(PlaceNormalizer.samePlace("광주고산동.오포자이디오브4블록405동|", "고산동"))
    }

    // ============================================================ v1.1.62 — 도로명 앞에 붙어 읽힌 리 이름
    // 실기기 제보 2027-01-02 (`56155` 콜마너 운행 목록): 도착지 `광주삼리평촌길12-81` 이
    //  `광주삼리평촌길`(도로명)로 떨어졌다. 배차 상세 주소는 `경기 광주시 곤지암읍삼리 평촌길 12-81` —
    //  `광주` + `삼리` + `평촌길` + 번지 이므로 짧은 이름은 `삼리` 다.

    @Test
    fun `v1_1_62 - 도로명 앞에 붙어 읽힌 리 이름은 도로명 대신 리로 줄인다`() {
        assertEquals("삼리", PlaceNormalizer.shortArea("광주삼리평촌길12-81"))
        assertEquals("삼리", PlaceNormalizer.shortArea("광주삼리평촌길 12-81"))
        assertEquals("오천리", PlaceNormalizer.shortArea("광주오천리평촌길100"))
        // 리 이름이 없는 도로명은 종전처럼 도로명을 그대로 둔다
        assertEquals("수원평동로", PlaceNormalizer.shortArea("수원평동로100"))
        assertEquals("수원영통로", PlaceNormalizer.shortArea("수원영통로123"))
        // 리 표기가 붙은 행정 머리 주소는 종전처럼 읍·면으로 줄인다
        assertEquals("곤지암읍", PlaceNormalizer.shortArea("경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}"))
    }
}
