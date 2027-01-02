package com.youngsu.daeriledger.auto

import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.PlaceNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 콜 화면 파서 — 여러 대리 앱의 콜 카드 모양을 흉내 낸 글자 목록으로 규칙을 고정한다.
 * (실기기에서는 접근성 서비스가 이 글자 목록을 만든다)
 */
class CallScreenParserTest {

    @Test
    fun `화살표 한 줄에서 출발·도착·요금을 읽는다`() {
        val call = CallScreenParser.parse(
            listOf(
                "카카오T 대리",
                "콜",
                "정자동 → 역삼역",
                "예상요금 45,000원",
                "3.2km · 약 12분",
                "수락",
                "거절"
            )
        )
        assertEquals("정자동", call?.fromPlace)
        assertEquals("역삼역", call?.toPlace)
        assertEquals(45_000, call?.amount)
        assertEquals(CallStatus.DROPPED, call?.status)
    }

    @Test
    fun `이름표 다음 줄에서 출발지·도착지를 읽는다`() {
        val call = CallScreenParser.parse(
            listOf(
                "로지D1",
                "출발",
                "분당구 정자동 7",
                "도착",
                "강남구 역삼동 123-45",
                "요금",
                "38,000원",
                "배차완료"
            )
        )
        assertEquals("분당구 정자동 7", call?.fromPlace)
        assertEquals("강남구 역삼동 123-45", call?.toPlace)
        assertEquals(38_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `한 줄에 붙은 출발 이름표도 읽는다`() {
        val call = CallScreenParser.parse(
            listOf("콜마너", "출발: 수내역 2번 출구", "도착지: 판교역", "4.5만원", "운행 중")
        )
        assertEquals("수내역 2번 출구", call?.fromPlace)
        assertEquals("판교역", call?.toPlace)
        assertEquals(45_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `경유지가 있으면 순서대로 담는다`() {
        val call = CallScreenParser.parse(
            listOf("출발", "정자동", "경유", "서현역", "도착", "수원역", "요금 55,000원")
        )
        assertEquals("정자동", call?.fromPlace)
        assertEquals("서현역", call?.viaPlace)
        assertEquals("수원역", call?.toPlace)
        assertEquals("정자동 → 서현역 → 수원역", call?.routeLabel)
    }

    @Test
    fun `화살표가 여러 개면 가운데가 경유지다`() {
        val call = CallScreenParser.parse(listOf("정자동 ▶ 서현역 ▶ 수원역", "50,000원"))
        assertEquals("정자동", call?.fromPlace)
        assertEquals("서현역", call?.viaPlace)
        assertEquals("수원역", call?.toPlace)
    }

    @Test
    fun `운행 완료 화면은 운행 완료로 읽는다`() {
        val call = CallScreenParser.parse(
            listOf("출발", "강남역", "도착", "역삼역", "45,000원", "운행 완료")
        )
        assertEquals(CallStatus.COMPLETED, call?.status)
        assertTrue(call!!.status.isDriven)
    }

    @Test
    fun `배차 취소는 떴던 콜로 남겨 자동 등록 대상이 되지 않는다`() {
        val call = CallScreenParser.parse(
            listOf("출발", "강남역", "도착", "역삼역", "45,000원", "배차 취소")
        )
        assertEquals(CallStatus.DROPPED, call?.status)
        assertTrue(!call!!.status.isDriven)
    }

    @Test
    fun `거리·시간 숫자를 요금으로 착각하지 않는다`() {
        val call = CallScreenParser.parse(
            listOf("정자동 → 역삼역", "12.4km", "약 28분", "요금 없음", "수락")
        )
        // v1.1.1 — 요금 0 인 카드는 `떴던 콜`에도 쌓지 않는다. 금액 판정만 확인한다
        assertNull(call)
        assertEquals(
            0,
            CallScreenParser.detectAmount(listOf("정자동 → 역삼역", "12.4km", "약 28분", "요금 없음", "수락"))
        )
    }

    @Test
    fun `금액이 여러 개면 가장 큰 예상요금을 고른다`() {
        val call = CallScreenParser.parse(
            listOf("정자동 → 역삼역", "기본요금 15,000원", "예상요금 42,000원", "팁 3,000원")
        )
        assertEquals(42_000, call?.amount)
    }

    @Test
    fun `콜 카드가 아니면 null`() {
        assertNull(CallScreenParser.parse(listOf("카카오톡", "안녕하세요", "오늘 뭐 해?")))
        assertNull(CallScreenParser.parse(listOf("정자동 → 역삼역"))) // 요금도 이름표도 없다
        assertNull(CallScreenParser.parse(emptyList()))
    }

    @Test
    fun `같은 글자가 겹쳐 읽혀도 한 번만 쓴다`() {
        val call = CallScreenParser.parse(
            listOf("정자동 → 역삼역", "정자동 → 역삼역", "45,000원", "45,000원", "수락")
        )
        assertEquals("정자동", call?.fromPlace)
        assertEquals(45_000, call?.amount)
    }

    @Test
    fun `출발과 도착이 같으면 콜로 보지 않는다`() {
        assertNull(CallScreenParser.parse(listOf("역삼역 → 역삼역", "20,000원")))
    }

    @Test
    fun `콜 화면인지 미리 판단한다`() {
        assertTrue(
            CallScreenParser.looksLikeCallScreen(
                listOf("로지분할", "출발", "정자동", "도착", "역삼역", "45,000원")
            )
        )
        assertTrue(!CallScreenParser.looksLikeCallScreen(listOf("설정", "알림", "계정")))
    }

    @Test
    fun `장소에 붙은 이름표와 꼬리표를 떼어 낸다`() {
        val call = CallScreenParser.parse(
            listOf("출발 강남구 역삼동", "도착지: 성남시 분당구 정자동 (두산위브)", "요금 30,000원")
        )
        assertEquals("강남구 역삼동", call?.fromPlace)
        assertEquals("성남시 분당구 정자동", call?.toPlace)
    }

    // ---------------------------------------------------------------- v1.0.34 보강

    @Test
    fun `금액에 원이 없이 이름표만 있어도 읽는다`() {
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("요금 45,000")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("예상 요금: 45,000")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("현금 45,000")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("카드 45,000")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("금액 45,000")))
    }

    @Test
    fun `하이픈·물결표로 이어진 구간도 읽는다`() {
        val dash = CallScreenParser.parse(listOf("로지분할", "정자동 - 역삼역", "45,000원", "수락"))
        assertEquals("정자동", dash?.fromPlace)
        assertEquals("역삼역", dash?.toPlace)

        val tilde = CallScreenParser.parse(listOf("콜마너", "수내역 ~ 판교역", "20,000원"))
        assertEquals("수내역", tilde?.fromPlace)
        assertEquals("판교역", tilde?.toPlace)
    }

    @Test
    fun `주소·날짜·전화번호의 하이픈을 구간으로 읽지 않는다`() {
        // 주소 번지(`123-45`)는 도착지 이름 안에 그대로 남는다
        val call = CallScreenParser.parse(
            listOf("출발", "역삼동 123-45", "도착", "정자동 7번지", "요금 30,000원")
        )
        assertEquals("역삼동 123-45", call?.fromPlace)
        assertEquals("정자동 7번지", call?.toPlace)

        // 날짜·전화번호 줄은 구간으로 보지 않는다
        val dated = CallScreenParser.parse(
            listOf("2026-11-30", "010-1234-5678", "출발", "태평리", "도착", "동탄", "요금 32,000원")
        )
        assertEquals("태평리", dated?.fromPlace)
        assertEquals("동탄", dated?.toPlace)
    }

    @Test
    fun `누적 수입·포인트 같은 지갑 숫자는 콜 요금으로 잡지 않는다`() {
        // 실기기: 어제 매출 `348,100원` 이 태평리 → 동탄 콜의 요금으로 잡혔다
        val call = CallScreenParser.parse(
            listOf(
                "오늘 총수입 348,100원",
                "출발 태평리",
                "도착 동탄",
                "요금 32,000원",
                "수락"
            )
        )
        assertEquals("태평리", call?.fromPlace)
        assertEquals("동탄", call?.toPlace)
        assertEquals(32_000, call?.amount)
    }

    @Test
    fun `잔액·충전·보유 포인트 줄과 바로 앞줄의 큰 금액은 요금이 아니다`() {
        assertEquals(
            0,
            CallScreenParser.detectAmount(listOf("보유 포인트 348,100원", "충전 50,000원"))
        )
        // 이름표 줄과 금액 줄이 따로 있는 경우 — 앞줄에 지갑 낱말이 있으면 건너뛴다
        assertEquals(
            0,
            CallScreenParser.detectAmount(listOf("누적 수입", "348,100원"))
        )
    }

    @Test
    fun `구간줄에서 먼 금액보다 가까운 금액을 고른다`() {
        val call = CallScreenParser.parse(
            listOf(
                "출발", "태평리", "도착", "동탄",              // 구간 (0~3줄)
                "요금 32,000원",                          // 구간 바로 아래
                "광고", "이벤트", "설문",
                "최고 요금 180,000원"                   // 구간에서 멀리 떨어진 큰 숫자
            )
        )
        assertEquals(32_000, call?.amount)
    }

    @Test
    fun `대리장부 매출화면의 숫자는 요금으로 잡히지 않는다`() {
        // 대리장부 오늘 화면 — 금액은 모두 매출·지출 숫자다
        val amount = CallScreenParser.detectAmount(
            listOf("오늘 총수입", "348,100원", "순수익 210,000원", "지출 12,000원", "수수료·보험 25,000원")
        )
        assertEquals(0, amount)
    }

    @Test
    fun `거리·시간이 같이 적힌 줄을 구간으로 읽지 않는다`() {
        // `약 3.2km ~ 12분` 같은 통계 줄이 `~` 구간으로 오해되지 않아야 한다
        val call = CallScreenParser.parse(
            listOf("출발", "태평리", "도착", "동탄", "약 3.2km ~ 12분", "요금 32,000원")
        )
        assertEquals("태평리", call?.fromPlace)
        assertEquals("동탄", call?.toPlace)
        assertEquals(32_000, call?.amount)
    }

    @Test
    fun `화살표 구간에 거리가 붙어 있어도 그대로 읽는다`() {
        val call = CallScreenParser.parse(listOf("정자동 → 역삼역 · 3.2km", "45,000원", "수락"))
        assertEquals("정자동", call?.fromPlace)
        assertEquals("역삼역", call?.toPlace)
        assertEquals(45_000, call?.amount)
    }

    // ============================================================ v1.0.36
    // 실기기 로지분할 · 카카오T 대리 화면에서 나온 문제들

    /** 실기기 로지분할 `오더` 탭 — 위쪽에 `오더 | 배차 | 완료` 탭, 아래에 대기 오더 한 줄 */
    private fun rojiWaitingScreen(priceLine: String) = listOf(
        "로지분할",
        "오더", "배차", "완료", "화면전환", "빠른설정", "거부",
        "3.0",
        "$priceLine/분당야탑동490 → 2태강빌딩",
        "1", "근처기사님수", "거부오더", "보기"
    )

    @Test
    fun `로지 오더 탭의 콜은 잡은 콜이 아니라 떴던 콜이다`() {
        // 실기기: 잡지도 않았는데 `잡은 콜`(배차)에 올라갔다 — 사용자 "잡지도않았는데 잡은콜에뜸"
        val call = CallScreenParser.parse(rojiWaitingScreen("40ⓚgo후불"))
        assertEquals("분당야탑동490", call?.fromPlace)
        assertEquals("2태강빌딩", call?.toPlace)
        assertEquals(CallStatus.DROPPED, call?.status)
        assertTrue(!call!!.status.isDriven)
    }

    @Test
    fun `로지 40ⓚ 는 40,000원으로 읽고 앞의 요금 꼬리표는 출발지에서 뗀다`() {
        assertEquals(40_000, CallScreenParser.detectAmount(listOf("40ⓚgo후불/분당야탑동490")))
        // 3.0(만원 단위)보다 ⓚ 표기를 먼저 고른다
        assertEquals(40_000, CallScreenParser.parse(rojiWaitingScreen("40ⓚgo후불"))?.amount)
        assertEquals(120_000, CallScreenParser.detectAmount(listOf("120ⓚ☆후불")))
    }

    @Test
    fun `3_0 처럼 소수점 한 자리는 만원 단위로 읽는다`() {
        assertEquals(30_000, CallScreenParser.detectAmount(listOf("3.0")))
        assertEquals(25_000, CallScreenParser.detectAmount(listOf("2.5")))
        // 거리(`3.2km`)·평점(`4.8점`)·시간(`2.5분`)은 금액이 아니다
        assertEquals(0, CallScreenParser.detectAmount(listOf("3.2km")))
        assertEquals(0, CallScreenParser.detectAmount(listOf("4.8점")))
        assertEquals(0, CallScreenParser.detectAmount(listOf("2.5분")))
    }

    @Test
    fun `45 처럼 쉼표 없는 단독 숫자는 천원 단위 45,000원이다`() {
        // 사용자: "예를들어 45면 45000원이야"
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("요금 45")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("후불 45")))
        assertEquals(120_000, CallScreenParser.detectAmount(listOf("120")))

        val call = CallScreenParser.parse(
            listOf("출발", "정자동", "도착", "역삼역", "45", "배차완료")
        )
        assertEquals(45_000, call?.amount)

        // 날짜·시간·기사님 수·건물 번호는 금액이 아니다
        val dated = CallScreenParser.parse(
            listOf("12월01일 09:00", "출발", "정자동", "도착", "역삼역", "5시간기준", "1", "2태강빌딩", "요금 없음")
        )
        assertNull(dated)
        assertEquals(
            0,
            CallScreenParser.detectAmount(
                listOf("12월01일 09:00", "출발", "정자동", "도착", "역삼역", "5시간기준", "1", "2태강빌딩")
            )
        )
    }

    @Test
    fun `카카오T 대리의 실제수익 탭은 도착지가 아니다`() {
        // 실기기: `정자1동 → 실제수익` 이라는 가짜 콜이 잡혔다
        assertNull(CallScreenParser.parse(listOf("카카오T 대리", "정자1동 → 실제수익", "25,000")))
        assertNull(CallScreenParser.parse(listOf("카카오T 대리", "총수입 → 순수익", "25,000")))

        val real = CallScreenParser.parse(
            listOf(
                "카카오T 대리", "실제수익", "빠른설정", "화면설정", "전체비우기", "장부등록",
                "성남시분당구 정자동 콜텐타워1 → 다산동 다산유승한내들공원부아파트 3103동",
                "25,000"
            )
        )
        assertEquals("성남시분당구 정자동 콜텐타워1", real?.fromPlace)
        assertEquals("다산동 다산유승한내들공원부아파트 3103동", real?.toPlace)
        assertEquals(25_000, real?.amount)
    }

    @Test
    fun `원이 없이 쉼표만 찍힌 금액도 요금으로 읽는다`() {
        assertEquals(25_000, CallScreenParser.detectAmount(listOf("25,000")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("45,000")))
    }

    @Test
    fun `포인트로 보여 주는 카카오T·티맵·핸들포유 요금을 읽는다`() {
        // 사용자: "카카오핸들티맭은 포인트로 나오잖아"
        assertEquals(36_000, CallScreenParser.detectAmount(listOf("36,000P")))
        assertEquals(36_000, CallScreenParser.detectAmount(listOf("36,000 P")))
        assertEquals(36_000, CallScreenParser.detectAmount(listOf("36000P")))
        assertEquals(36_000, CallScreenParser.detectAmount(listOf("36,000포인트")))
        assertEquals(36_000, CallScreenParser.detectAmount(listOf("36,000 포인트")))
        assertEquals(36_000, CallScreenParser.detectAmount(listOf("포인트 36,000")))

        // 사용자: "현금콜은 또원으로나온다" — 현금 콜은 원 단위
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("현금 45,000원")))

        val call = CallScreenParser.parse(
            listOf("카카오T 대리", "출발", "정자동", "도착", "역삼역", "36,000P", "배차완료")
        )
        assertEquals(36_000, call?.amount)
    }

    @Test
    fun `화살표 없이 두 줄로 그려진 콜 카드도 읽는다`() {
        val call = CallScreenParser.parse(
            listOf(
                "카카오T 대리",
                "성남시 분당구 정자동",
                "강남구 역삼동 123",
                "예상요금 45,000원",
                "수락"
            )
        )
        assertEquals("성남시 분당구 정자동", call?.fromPlace)
        assertEquals("강남구 역삼동 123", call?.toPlace)
        assertEquals(45_000, call?.amount)
    }

    @Test
    fun `한 화면에 콜 카드가 여러 개면 카드마다 한 건씩 뽑는다`() {
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지분할",
                "정자동 → 역삼역", "45,000원",
                "수내역 → 판교역", "32,000원", "수락",
                "태평리 → 동탄", "28,000원"
            )
        )
        assertEquals(3, calls.size)
        assertEquals("정자동", calls[0].fromPlace)
        assertEquals(45_000, calls[0].amount)
        assertEquals("수내역", calls[1].fromPlace)
        assertEquals(32_000, calls[1].amount)
        assertEquals("태평리", calls[2].fromPlace)
        assertEquals(28_000, calls[2].amount)
        assertEquals(CallStatus.DROPPED, calls[1].status)
    }

    @Test
    fun `로지 배차 탭에 카드 하나와 요금만 있어도 배차로 읽는다`() {
        // 사용자: "로지는배차받은데보면 요금이있어" — 배차 탭에는 `배차완료` 글자가 없을 수 있다
        val call = CallScreenParser.parse(
            listOf("로지분할", "오더", "배차", "완료", "40ⓚgo후불/분당야탑동490 → 2태강빌딩", "40,000원", "상세보기")
        )
        assertEquals("분당야탑동490", call?.fromPlace)
        assertEquals(40_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
        assertTrue(call!!.status.isDriven)
    }

    @Test
    fun `대기 오더 목록 글자가 있으면 배차·운행 낱말이 섞여도 떴던 콜이다`() {
        // 화면 한쪽에 `운행 중` 이 있어도 오더 목록의 콜은 배차가 아니다
        assertEquals(
            CallStatus.DROPPED,
            CallScreenParser.detectStatus(
                listOf("오더", "배차", "완료", "근처기사님수", "거부오더", "운행 중")
            )
        )
        // 반대로 배차 상세는 그대로 배차
        assertEquals(
            CallStatus.ASSIGNED,
            CallScreenParser.detectStatus(listOf("배차완료", "운행 중"))
        )
    }

    @Test
    fun `지번 주소의 하이픈을 구간으로 쪼개지 않는다`() {
        // 실기기 카카오T 대리: `내위치 : 경기 성남시 분당구 정자동 96-1 …` 이
        // `… 정자동 96 → 1 준코뮤직타운 정자점` 으로 두 동강 났다
        assertNull(
            CallScreenParser.parse(
                listOf(
                    "카카오T 대리",
                    "내위치 : 경기 성남시 분당구 정자동 96-1 준코뮤직타운 정자점",
                    "예상요금 45,000원",
                    "수락"
                )
            )
        )
        // 지번이 붙은 주소는 한 곳으로 남는다
        val call = CallScreenParser.parse(
            listOf(
                "카카오T 대리",
                "경기 성남시 분당구 정자동 96-1 준코뮤직타운 정자점 → 강남구 역삼동 123-45",
                "45,000원"
            )
        )
        assertEquals("경기 성남시 분당구 정자동 96-1 준코뮤직타운 정자점", call?.fromPlace)
        assertEquals("강남구 역삼동 123-45", call?.toPlace)
        assertEquals(45_000, call?.amount)
    }

    @Test
    fun `UI 이름표는 장소로 인정하지 않는다`() {
        val labels = listOf(
            "실제수익", "총수입", "순수익", "오늘매출", "근처기사님수", "거부오더",
            "빠른설정", "화면설정", "전체비우기", "장부등록", "떴던콜", "잡은콜"
        )
        labels.forEach { label ->
            assertNull(
                "$label 은 장소가 아니에요",
                CallScreenParser.parse(listOf("정자1동 → $label", "25,000"))
            )
        }
    }
    // ============================================================ v1.0.38
    // 실기기: 로지 3단 분할 `오더` 목록 · 수락/닫기 콜 팝업 · 공지 문구

    /** 실기기 로지 `오더` 탭 — 표 머리 `거리 | 출발지 | 도착지`, `탐색`·`기본순서`·`자동배차` 단추 */
    private fun rojiOrderListScreen() = listOf(
        "로지분할", "정산", "메뉴", "환경설정",
        "오더", "배차", "완료", "화면전환", "빠른설정", "거부",
        "지역", "백금삼거리(교차로):17", "5.3 Km", "자동배차",
        "탐색", "기본순서", "요금/거리", "포함키워드", "제외키워드",
        "거리", "출발지", "도착지",
        "1.2", "27ⓚ즉후/사카나야[일식]", "과1)야탑역[수인분당선]",
        "1.3", "20ⓚ즉후/20:20출/금곡동 식구", "정자동 동양파라곤3단지아파트",
        "2.5", "40ⓚ국/후불/21:00/분당구미동.영덕강구항1/4", "서울)외의동.더하우스소호"
    )

    @Test
    fun `공지·보험·사용법 안내 문구는 콜로 읽지 않는다`() {
        // 실기기: `KB → 로지렌트 건당 대리보험사용자`(45,000원)가 콜로 잡혀 장부에 저절로 들어갔다
        assertNull(
            CallScreenParser.parse(listOf("로지분할", "KB → 로지렌트 건당 대리보험사용자", "45,000원"))
        )
        // 실기기: `전체화면 → 분할상태에서 콜마너 전체화면으로 표…` 가 구간으로 잡혔다
        assertNull(
            CallScreenParser.parse(
                listOf("콜마너분할", "전체화면 → 분할상태에서 콜마너 전체화면으로 표시됩니다", "32,000원")
            )
        )
        // 공지·약관·점검·업데이트·고객센터 줄이 섞인 화면에도 콜은 없다
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지분할",
                "공지 · 업데이트 안내",
                "수수료·보험 안내 · 약관 동의",
                "KB → 로지렌트 건당 대리보험사용자",
                "45,000원",
                "고객센터 문의 · 점검 시간"
            )
        )
        assertTrue("공지 문구는 콜이 아니에요: ${calls.map { it.routeLabel }}", calls.isEmpty())
    }

    @Test
    fun `로지 오더 목록 - 거리 표 머리와 탐색·자동배차가 있으면 배차가 아니다`() {
        // 사용자: "잡은 콜로 떴는데, 난 잡지 않았거든. 로지 계열이 그냥 다 잡은 콜로 뜨는 것 같아"
        val calls = CallScreenParser.parseAll(rojiOrderListScreen())
        assertTrue("오더 목록에서 콜을 읽어야 해요: $calls", calls.isNotEmpty())
        calls.forEach { call ->
            assertEquals(
                "오더 목록 콜은 떴던 콜이어야 해요: ${call.routeLabel}",
                CallStatus.DROPPED,
                call.status
            )
            assertTrue("잡은 콜로 올리면 안 돼요: ${call.routeLabel}", !call.status.isDriven)
        }
        // 시각 꼬리표는 출발지에서 떼고, 금액은 그 줄의 것을 읽는다
        val call = calls.firstOrNull { it.fromPlace == "금곡동 식구" }
        assertNotNull("20:20출/금곡동 식구 를 출발지로 읽어야 해요: ${calls.map { it.routeLabel }}", call)
        assertEquals("정자동 동양파라곤3단지아파트", call!!.toPlace)
    }

    @Test
    fun `로지 배차 목록 - 출발지·도착지·요금 표 머리면 배차다`() {
        // 실기기 `배차` 탭: 탭 아래 표 머리가 `출발지 | 도착지 | 요금` 이고 `거리`·`탐색` 이 없다
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "정산", "메뉴", "환경설정",
                "오더", "배차", "완료",
                "출발지", "도착지", "요금",
                "금곡동 식구", "정자동 동양파라곤3단지아파트", "45,000원"
            )
        )
        assertEquals("금곡동 식구", call?.fromPlace)
        assertEquals("정자동 동양파라곤3단지아파트", call?.toPlace)
        assertEquals(45_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
        assertTrue(call!!.status.isDriven)
    }

    @Test
    fun `탭만 보이는 화면의 카드 하나는 배차로 올리지 않는다`() {
        // v1.0.36 은 카드가 하나면 `오더|배차|완료` 탭만 보고 배차로 올렸다 — 그 규칙을 없앤다
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "금곡동 식구", "정자동 동양파라곤3단지아파트", "45,000원"
            )
        )
        assertEquals(CallStatus.DROPPED, call?.status)
        assertTrue(!call!!.status.isDriven)
    }

    @Test
    fun `수락·닫기 콜 팝업은 잡은 콜이 아니다`() {
        // 실기기 사진 배경: `수락` / `닫기` 단추가 달린 콜 상세 팝업
        val call = CallScreenParser.parse(
            listOf(
                "콜 도착",
                "금곡동 식구 → 정자동 동양파라곤3단지아파트",
                "45,000원",
                "수락", "닫기"
            )
        )
        assertEquals(CallStatus.DROPPED, call?.status)
    }

    @Test
    fun `오더 목록의 출발 시각 꼬리표는 출발지에서 뗀다`() {
        // `20:20출/금곡동 식구` 가 그대로 남으면 팝업에서 온 `금곡동 식구` 와 다른 줄로 갈라져
        // 같은 콜이 `잡은 콜` 에 네 건씩 쌓인다
        val call = CallScreenParser.parse(
            listOf(
                "오더", "배차", "완료", "거리", "출발지", "도착지",
                "20ⓚ즉후/20:20출/금곡동 식구", "정자동 동양파라곤3단지아파트", "수락"
            )
        )
        assertEquals("금곡동 식구", call?.fromPlace)
        assertEquals("정자동 동양파라곤3단지아파트", call?.toPlace)
        assertEquals("금곡동 식구 → 정자동 동양파라곤3단지아파트", call?.routeLabel)
    }
    // ------------------------------ v1.0.38 실기기: 대리 앱별 `잡은 콜` 화면

    @Test
    fun `카카오T 대리 잡은 콜 - 두 줄 블록과 고객과 통화 단추로 배차를 읽는다`() {
        // 실기기 사진: `개포동 / 현대자동차블루핸즈 개포점` -> `서울 강남구 개포동 / 디에이치…`
        // 화살표 없이 두 줄 블록 두 개로 그려지고, 요금은 `13,600`(원 없이 쉼표만)
        val call = CallScreenParser.parse(
            listOf(
                "카카오T 대리",
                "개포동", "현대자동차블루핸즈 개포점",
                "서울 강남구 개포동", "디에이치퍼스티어아이파크아파트 게이트4",
                "카드 | 확정", "13,600",
                "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기",
                "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림"
            )
        )
        assertEquals("개포동", call?.fromPlace)
        assertEquals("서울 강남구 개포동", call?.toPlace)
        assertEquals(13_600, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
        assertTrue(call!!.status.isDriven)
    }

    /** 실기기 티맵 대리 배차 화면 — 오른쪽 위에 `콜 취소` 단추가 있지만 지금 운행 중이다 */
    private fun tmapAssignedScreen() = listOf(
        "출발지로 이동", "콜 취소",
        "취소불가", "등록된 차량정보가 없어요.",
        "고객과의 대화", "받은 메시지가 없습니다.", "대화하기", "전화하기",
        "이천시 송정동 340-3", "수백당 이천직영점",
        "이천시 진리동 26-2", "XYM호텔",
        "지도로 위치보기", "셔스등록을 위해 폰 마이터링 중입니다.",
        "실수익 16,800P", "고객에게 도착알림"
    )

    @Test
    fun `티맵 잡은 콜 - 콜 취소 단추가 있어도 운행 중이면 배차다`() {
        // 함정: DROPPED_WORDS 의 `콜 취소` 가 `출발지로 이동`·`고객에게 도착알림` 보다 세면
        // 지금 달리고 있는 콜이 `떴던 콜` 로 내려간다
        assertEquals(CallStatus.ASSIGNED, CallScreenParser.detectStatus(tmapAssignedScreen()))

        val call = CallScreenParser.parse(tmapAssignedScreen())
        assertEquals("이천시 송정동 340-3", call?.fromPlace)
        assertEquals("이천시 진리동 26-2", call?.toPlace)
        assertEquals(16_800, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `취소 결과 문구는 그대로 떴던 콜이다`() {
        // `콜 취소` 단추가 아니라 **취소되었다**는 결과 — 이때는 배차가 아니다
        assertEquals(
            CallStatus.DROPPED,
            CallScreenParser.detectStatus(listOf("콜이 취소되었습니다", "배차가 취소되었습니다"))
        )
        assertEquals(
            CallStatus.DROPPED,
            CallScreenParser.detectStatus(listOf("출발지로 이동", "콜이 취소되었습니다"))
        )
    }

    @Test
    fun `콜마너 잡은 콜 - 출발지·도착지 두 줄과 요금에서 예상 수익금을 고르지 않는다`() {
        val call = CallScreenParser.parse(
            listOf(
                "콜마너", "고객전화", "상황실",
                "지사명", "K드라이브(K드라이브)",
                "고객명", "***",
                "출발지", "경기 하남시 덕풍동", "카/하남덕풍동하남양꼬치",
                "도착지", "서울 강동구 성내동 성내동 404-24", "성내3동404-24",
                "출도", "경로거리 : 9.3km", "(예상소요시간 : 16분)",
                "적요", "(2-2){홍불25K|완료20분후입금}5,", "전화 먼저//2콜//",
                "요금", "25,000원 (예상 수익금:19,764원)",
                "현금", "0원",
                "입금합계", "합계 : 25,000원", "예상 후불요금 : 25,000원",
                "고객위치", "출도경로", "길안내"
            )
        )
        assertEquals("경기 하남시 덕풍동", call?.fromPlace)
        assertEquals("서울 강동구 성내동 성내동 404-24", call?.toPlace)
        // `19,764원`(예상 수익금)이 아니라 `25,000원`(요금)이다
        assertEquals(25_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `로지 배차 표 - 화살표 없이 칸으로 들어와도 출발지·도착지를 읽는다`() {
        // 실기기: 출발지 칸 `탁송)ⓓ탁/전기/대구ㅈ…`, 도착지 칸 `[12:7]톨포]수원평동로100`
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "정산", "메뉴", "환경설정",
                "오더", "배차", "완료",
                "출발지", "도착지", "요금",
                "탁송)ⓓ탁/전기/대구ㅈ...", "[12:7]톨포]수원평동로100"
            )
        )
        assertEquals("탁송)ⓓ탁/전기/대구ㅈ...", call?.fromPlace)
        // v1.0.42 — 칸 앞 시각 배지 `[12:7]` 은 떼어 낸다
        assertEquals("톨포]수원평동로100", call?.toPlace)
        assertEquals(CallStatus.ASSIGNED, call?.status)
        // 도로명 주소 끝 `100` 은 요금(100,000원)이 아니다
        assertEquals(0, call?.amount)
    }

    @Test
    fun `도로명 주소 끝 숫자는 요금으로 읽지 않는다`() {
        assertEquals(0, CallScreenParser.detectAmount(listOf("수원평동로100")))
        assertEquals(0, CallScreenParser.detectAmount(listOf("[12:7]톨포]수원평동로100")))
        assertEquals(0, CallScreenParser.detectAmount(listOf("성내동 404-24")))
        // 요금 이름표가 붙은 숫자는 그대로 읽는다
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("요금 45")))
    }

    // ============================================================ v1.0.39
    // 실기기: 로지 3단 분할 — `오더` 창과 `배차` 창이 한 화면에 함께 떠 있다

    /** 실기기 로지 `오더` 창 — `탐색`·`기본순서`·`자동배차`, 표 머리 `거리 | 출발지 | 도착지`, 콜 카드 */
    private fun rojiSplitOrderPane() = listOf(
        "로지분할", "오더", "배차", "완료", "화면전환", "빠른설정", "거부",
        "지역", "백금삼거리(교차로):17", "5.3 Km", "자동배차",
        "탐색", "기본순서", "요금/거리", "포함키워드", "제외키워드",
        "거리", "출발지", "도착지",
        "1.2", "27ⓚ즉후/사카나야[일식]", "과1)야탑역[수인분당선]",
        "2.5", "40ⓚ국/후불/21:00/분당구미동.영덕강구항1/4", "서울)외의동.더하우스소호",
        // 오더 카드가 화살표 한 줄로 그려지는 경우
        "금곡동 식구 → 정자동 동양파라곤3단지아파트"
    )

    /**
     * 실기기 로지 `배차` 창 — 표 머리 `출발지 | 도착지 | 요금`,
     * 행 `즉후/22:20출/30k` | `[21:50]신림동1730번지/` | `70` (70,000원)
     */
    private fun rojiSplitAssignedPane() = listOf(
        "출발지", "도착지", "요금",
        "즉후/22:20출/30k", "[21:50]신림동1730번지/", "70"
    )

    @Test
    fun `로지 3단 분할 - 배차 창의 표 행은 오더 창과 한 화면에 있어도 잡은 콜이다`() {
        // 사용자: "내가 지금 잡은 콜인데, 잡은 콜에 입력이 안 되네. 이거 도저히 방법이 없는 건가?"
        // 창 순서는 기기마다 달라서 두 순서를 다 본다 (`출발지`·`도착지` 머리 글자가 겹쳐 한 번만 남는 경우 포함)
        listOf(
            "배차 창이 먼저" to (rojiSplitAssignedPane() + rojiSplitOrderPane()),
            "오더 창이 먼저" to (rojiSplitOrderPane() + rojiSplitAssignedPane())
        ).forEach { (paneOrder, texts) ->
            val calls = CallScreenParser.parseAll(texts)
            val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
            val assigned = calls.filter { it.status.isDriven }
            assertEquals("$paneOrder — 잡은 콜은 표 행 한 건이어야 해요: $dump", 1, assigned.size)
            val call = assigned.first()
            assertEquals("$paneOrder — 출발지 칸: $dump", "즉후/22:20출/30k", call.fromPlace)
            // v1.0.42 — 도착지 칸 앞 시각 배지 `[21:50]` 은 떼어 낸다
            assertEquals("$paneOrder — 도착지 칸: $dump", "신림동1730번지/", call.toPlace)
            // 요금 칸 `70` = 70,000원 — 출발지 글자 속 `30k`(30,000원)를 쓰면 안 된다
            assertEquals("$paneOrder — 요금 칸 70 이 70,000원이어야 해요: $dump", 70_000, call.amount)
            assertEquals(CallStatus.ASSIGNED, call.status)
            // 같은 화면의 `오더` 목록 화살표 카드는 그대로 떴던 콜이고, 표 행을 덮어쓰지 않는다
            val orderCall = calls.firstOrNull { it.toPlace == "정자동 동양파라곤3단지아파트" }
            assertNotNull("$paneOrder — 오더 목록 콜이 사라졌어요: $dump", orderCall)
            assertEquals("$paneOrder — 오더 콜은 떴던 콜이어야 해요: $dump", CallStatus.DROPPED, orderCall!!.status)
            calls.filter { !it.status.isDriven }.forEach { dropped ->
                assertEquals("$paneOrder — 오더 콜은 떴던 콜이어야 해요: ${dropped.routeLabel}", CallStatus.DROPPED, dropped.status)
            }
        }
    }

    @Test
    fun `로지 3단 분할 - 오더 목록 콜은 배차 표가 있어도 떴던 콜로 남는다`() {
        val calls = CallScreenParser.parseAll(rojiSplitOrderPane() + rojiSplitAssignedPane())
        val orderCall = calls.firstOrNull { it.toPlace == "정자동 동양파라곤3단지아파트" }
        assertNotNull("오더 목록 콜을 읽어야 해요: ${calls.map { it.routeLabel }}", orderCall)
        assertEquals(CallStatus.DROPPED, orderCall!!.status)
        assertTrue(!orderCall.status.isDriven)
    }

    @Test
    fun `배차 표의 요금 칸이 비면 다음 행 장소를 요금으로 읽지 않는다`() {
        // 요금 칸이 빈 배차 목록에서 다음 행 출발지 칸(`27ⓚ…`)이 금액으로 잡히면 안 된다
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지분할", "출발지", "도착지", "요금",
                "즉후/22:20출/30k", "[21:50]신림동1730번지/",
                "27ⓚ즉후/사카나야[일식]", "과1)야탑역[수인분당선]"
            )
        )
        val call = calls.firstOrNull { it.fromPlace == "즉후/22:20출/30k" }
        assertNotNull("배차 표 행을 읽어야 해요: ${calls.map { it.routeLabel }}", call)
        assertEquals(CallStatus.ASSIGNED, call!!.status)
    }

    // ============================================================ v1.0.42
    // 실기기: 카카오T 대리 메뉴 가짜 콜 · 로지분할(D1) `배차` 탭 표 행

    /** 실기기 카카오T 대리 `떴던 콜` 목록 — 메뉴 글자가 콜로 잡혀 있던 02:49 줄 */
    private fun kakaoMenuNoiseScreen() = listOf(
        "카카오T 대리", "떴던 콜", "잡은 콜 8", "떴던 콜 61",
        "오늘", "3일", "전체", "스쳐간 콜 61건",
        "02:49", "떴던 콜", "예약콜 리스트 → 정렬옵션", "-",
        "카카오T 대리 대리"
    )

    @Test
    fun `카카오T 대리 예약콜 리스트 메뉴는 콜이 아니다`() {
        // 사용자 화면 02:49: `예약콜 리스트 → 정렬옵션`(금액 `-`)이 떴던 콜로 쌓였다
        val calls = CallScreenParser.parseAll(kakaoMenuNoiseScreen())
        assertTrue("메뉴 글자는 콜이 아니에요: ${calls.map { it.routeLabel }}", calls.isEmpty())
        // 표기가 조금 달라도(붙여쓰기·`정렬 옵션`) 콜이 아니다
        assertNull(CallScreenParser.parse(listOf("예약콜리스트 → 정렬 옵션", "-")))
        assertNull(CallScreenParser.parse(listOf("예약콜 목록 → 정렬기준", "-")))
        // 같은 화면에 진짜 콜이 있으면 그 콜만 남는다
        val mixed = CallScreenParser.parseAll(kakaoMenuNoiseScreen() + listOf("02:51", "떴던 콜", "정자동 → 역삼역", "25,000원"))
        assertEquals(1, mixed.size)
        assertEquals("정자동 → 역삼역", mixed.first().routeLabel)
    }

    /** 실기기 로지분할(D1) `배차` 탭 — 머리 `출발지 | 도착지 | 요금`, 행 `=역북동명돈` · `[2:53]남사읍완장리이편한세` · `40` */
    private fun rojiD1AssignedRow() = listOf(
        "로지분할", "정산", "메뉴", "환경설정",
        "오더", "배차", "완료",
        "출발지", "도착지", "요금",
        "=역북동명돈", "[2:53]남사읍완장리이편한세", "40"
    )

    @Test
    fun `로지분할 D1 배차 탭 - 앞 기호 = 와 대괄호 시각 표기를 떼고 40을 40,000원으로 읽는다`() {
        // 사용자 화면 02:54: 이 행이 잡은 콜·떴던 콜 어디에도 들어오지 않았다
        val call = CallScreenParser.parse(rojiD1AssignedRow())
        assertNotNull("배차 표 행을 읽어야 해요", call)
        assertEquals("역북동명돈", call!!.fromPlace)
        assertEquals("남사읍완장리이편한세", call.toPlace)
        assertEquals("역북동명돈 → 남사읍완장리이편한세", call.routeLabel)
        assertEquals(40_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `로지분할 D1 배차 탭 - 칸 이름표 다음 줄에도 표 행이 있다`() {
        // 접근성 트리에 따라 이름표(`출발지`·`도착지`)가 값 줄과 떨어져 여러 줄로 내려온 경우
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "출발지", "도착지", "요금",
                "", "=역북동명돈", "", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        assertEquals("역북동명돈", call?.fromPlace)
        assertEquals("남사읍완장리이편한세", call?.toPlace)
        assertEquals(40_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `로지분할 D1 배차 탭 - 머리 칸에 정렬 표시가 붙어도 읽는다`() {
        // `출발지 ▼` 처럼 정렬 아이콘이 붙어 오면 `clean(line) == 출발지` 비교가 실패해 표를 통째로 놓쳤다
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "출발지 ▼", "도착지", "요금 ▼",
                "=역북동명돈", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        assertEquals("역북동명돈", call?.fromPlace)
        assertEquals("남사읍완장리이편한세", call?.toPlace)
        assertEquals(40_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `로지분할 D1 배차 탭 - 세 칸이 한 줄로 합쳐 와도 읽는다`() {
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "출발지 도착지 요금",
                "=역북동명돈", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        assertEquals("역북동명돈", call?.fromPlace)
        assertEquals("남사읍완장리이편한세", call?.toPlace)
        assertEquals(40_000, call?.amount)
        assertEquals(CallStatus.ASSIGNED, call?.status)
    }

    @Test
    fun `로지분할 D1 배차 탭 - 표 머리 글자가 아예 없어도 장소 두 줄과 요금으로 읽는다`() {
        // 머리 칸이 접근성 트리에 없으면 지금까지 아무 콜도 잡히지 않았다 (사용자: 잡은 콜·떴던 콜 모두 비어 있음)
        val call = CallScreenParser.parse(
            listOf(
                "로지분할", "정산", "메뉴", "환경설정",
                "오더", "배차", "완료",
                "=역북동명돈", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        assertNotNull("머리가 없어도 표 행을 읽어야 해요", call)
        assertEquals("역북동명돈", call!!.fromPlace)
        assertEquals("남사읍완장리이편한세", call.toPlace)
        assertEquals(40_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `로지 오더 탭에서는 머리 없는 장소 두 줄을 배차로 올리지 않는다`() {
        // `오더` 탭은 `거리` 머리·`탐색`·`기본순서`·`자동배차` 가 있어 잡은 콜이 되면 안 된다
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "자동배차", "탐색", "기본순서", "거리", "출발지", "도착지",
                "1.2", "27ⓚ즉후/사카나야[일식]", "과1)야탑역[수인분당선]",
                "=역북동명돈", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        assertTrue("오더 목록 콜은 잡은 콜이 아니어야 해요: ${calls.map { it.routeLabel }}", calls.none { it.status.isDriven })
    }

    @Test
    fun `이름표 카드에서도 앞 기호와 시각 표기를 떼어 낸다`() {
        val call = CallScreenParser.parse(
            listOf("로지분할", "출발", "=역북동명돈", "도착", "[2:53]남사읍완장리이편한세", "40,000원")
        )
        assertEquals("역북동명돈", call?.fromPlace)
        assertEquals("남사읍완장리이편한세", call?.toPlace)
    }

    // ============================================================
    // v1.0.44 — 잡은 콜이 떴던 콜로 내려가던 구멍 · 메뉴가 콜로 잡히던 구멍
    // ============================================================

    @Test
    fun `잡은 콜 화면의 도착알림 받기 단추는 대기 오더가 아니다`() {
        // `받기` 를 줄 안에서 찾기만 해도 대기 오더로 보던 규칙 때문에,
        // `도착알림 받기` 가 있는 잡은 콜 화면이 `떴던 콜` 로 내려갔다
        val screen = listOf(
            "카카오T 대리",
            "고객과 통화",
            "정자동 → 역삼역",
            "도착알림 받기",
            "알림 받기",
            "예상요금 45,000원"
        )
        assertEquals(CallStatus.ASSIGNED, CallScreenParser.detectStatus(screen))
        assertEquals(CallStatus.ASSIGNED, CallScreenParser.parse(screen)?.status)
    }

    @Test
    fun `오더 카드의 받기 단추는 그대로 대기 오더다`() {
        val screen = listOf("로지", "정자동 → 역삼역", "40ⓚ", "받기", "거절")
        assertEquals(CallStatus.DROPPED, CallScreenParser.detectStatus(screen))
        assertEquals(CallStatus.DROPPED, CallScreenParser.parse(screen)?.status)
        // `콜 받기` 처럼 띄어 쓴 단추도 같은 단추다
        assertEquals(
            CallStatus.DROPPED,
            CallScreenParser.detectStatus(listOf("정자동 → 역삼역", "40ⓚ", "콜 받기"))
        )
    }

    @Test
    fun `앱 메뉴가 화살표로 이어져도 콜로 읽지 않는다`() {
        // `콜 설정 → 자동배차`, `정렬옵션 → 기본순서` — 메뉴 글자가 화살표로 이어지고 요금이 곁에 있다
        val screen = listOf(
            "카카오T 대리",
            "콜 설정 → 자동배차",
            "예상요금 45,000원",
            "정렬옵션 → 기본순서"
        )
        assertNull(CallScreenParser.parse(screen))
    }

    // ============================================================ v1.0.45
    // 실기기 `떴던 콜` 원문 (2026-12-02). 각 화면 글자를 그대로 넣어 규칙을 고정한다.

    @Test
    fun `요일 범위 괄호 화살표는 구간이 아니다`() {
        // 50325 카드 2: `고정수행(월 → 금)일일기사/9:00출` — 150,000원 가짜 콜
        val screen = listOf("로지분할", "고정수행(월 → 금)일일기사/9:00출", "150,000원", "장부 등록")
        assertNull(CallScreenParser.parse(screen))
    }

    @Test
    fun `추천가 제휴 배지 줄은 도착지가 아니다`() {
        // 50325 카드 3·4: `분당동 → 추천가 | 제휴 |`
        assertNull(CallScreenParser.parse(listOf("분당동 → 추천가 | 제휴 |", "19,200원")))
        assertNull(CallScreenParser.parse(listOf("분당동 → 제휴 |", "18,400원")))
    }

    @Test
    fun `앞 꼬리표와 번지가 붙은 화살표 구간을 읽는다`() {
        // 50325 카드 1: `24ⓚ■\이의동 1379 → 김량장동 286` · 30,000원
        val call = CallScreenParser.parse(
            listOf("로지분할 · 대리", "24ⓚ■\\이의동 1379 → 김량장동 286", "30,000원", "장부 등록")
        )
        assertNotNull(call)
        assertEquals(30_000, call!!.amount)
        assertEquals("이의동", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("김량장동", PlaceNormalizerShort.of(call.toPlace))
    }

    @Test
    fun `티맵 오픈콜 - 현위치가 아니라 가까운 두 주소를 읽는다`() {
        // 50329 실기기 원문 그대로 (16줄)
        val screen = listOf(
            "종료",
            "성남시 분당구 정자동",
            "최대",
            "|",
            "거리순",
            "오픈콜",
            "16,000",
            "현금",
            "콜카드 설정",
            "새로고침",
            "19.5km",
            "서빙고동",
            "동작구 상도동 동작상도동906번지",
            "오픈콜",
            "|",
            "32분"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull(call)
        assertEquals("서빙고동", call!!.fromPlace)
        assertEquals("동작구 상도동 동작상도동906번지", call.toPlace)
        assertEquals(16_000, call.amount)
        assertEquals(CallStatus.DROPPED, call.status)
        // 상단 현위치(`성남시 분당구 정자동`)를 출발지로 잡지 않는다
        assertTrue(call.fromPlace != "성남시 분당구 정자동")
        assertEquals("상도동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `콜마너분할 - 거리 요금 출발지 시간 도착지 순서로 읽는다`() {
        // 50331 실기기 원문 (30줄 중 보이는 부분)
        val screen = listOf(
            "위치 : 정자동 파빌리온골프장 잔액 : 34,974원",
            "위치 : 정자동 파빌리온골프장 잔액 : 34,974원",
            "거리", "요금", "시간", "출발지", "도착지", "예약콜",
            "거리", "요금", "시간", "출발지", "도착지", "예약콜",
            "최신", "25km", "일반 설정",
            "23", "후불31K", "(제휴)세진종합주방", "64분", "(하남시)학암동/힐스테이트센트럴위레아파트 정",
            "4.9", "후불35K", "A●분당운중.전주장작불곰탕", "44분", "(용인시기흥구)백현마을7단지..."
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals(2, calls.size)
        assertEquals("세진종합주방", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[0].fromPlace))
        assertEquals("학암동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[0].toPlace))
        assertEquals(31_000, calls[0].amount)
        assertEquals("분당운중", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[1].fromPlace))
        assertEquals(35_000, calls[1].amount)
        // 상단 잔액 34,974원은 요금이 아니다
        assertTrue(calls.none { it.amount == 34_974 })
    }

    @Test
    fun `콜마너2 - 시·구 꼬리표가 붙은 출발지도 지역명만 남긴다`() {
        // 50343 실기기 원문 (콜마너2 기사용 · com.callmanerdriver2sharp2)
        val screen = listOf(
            "위치 : 정자동 신한은행(신한PWM분당센터지점) 잔액 :", "133,380원",
            "거리", "요금", "시간", "출발지", "도착지",
            "최신", "15km", "일반 설정",
            "6.9", "후불31K", "(제휴)산아래염소이야기", "55분", "(안양시만안구)안양동/수누리감자탕 안양만안점",
            "3.2", "후불25K", "장안로25번길 6-8/블루핸즈 분당점", "22분", "(용인시수지구)톨포/디지털밸리로 5",
            "12", "후불40K", "IG보라동남부cc", "36분", "(용인시수지구)수지신봉동"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals(3, calls.size)
        assertEquals("안양동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[0].toPlace))
        assertEquals(31_000, calls[0].amount)
        assertEquals("보라동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[2].fromPlace))
        assertEquals("신봉동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[2].toPlace))
        assertEquals(40_000, calls[2].amount)
        // 상단 잔액은 요금이 아니다
        assertTrue(calls.none { it.amount == 133_380 })
    }

    @Test
    fun `로지 D1 - 거리 출발지 도착지 세 줄 행을 읽고 고정수행은 건너뛴다`() {
        // 50333 실기기 원문 (로지D1 · com.logisoft.Logi4)
        val screen = listOf(
            "오더", "배차", "완료", "화면 전환", "빠른 설정", "거부",
            "도착지", "출발지", "거리",
            "12.2", "40Ⓚ⑫즉후/복장/보라동남부cc2/2", "과1)수원시)고)광교에일린의뜰",
            "12.2", "40Ⓚ⑫즉후/복장/보라동남부cc1/2", "과1)고)수지신봉동",
            "12.9", "45Ⓚgo후불//18:00 평촌동옥돌양곱창대창본", "서울)위례신도시송파꿈에그린위례24단",
            "3.7", "150Ⓚ즉후/고정수행(월-금)일일기사/9:00출", "과1)고객업무후 판교종료/8시간기준1",
            "12.4", "15Ⓚ★장지동11-2", "태전동와인곳간",
            "19", "근처 기사님수", "거부오더", "보기"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals(4, calls.size)
        val short = calls.map {
            com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(it.fromPlace) to
                com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(it.toPlace)
        }
        assertEquals("보라동" to "광교", short[0])
        assertEquals("보라동" to "신봉동", short[1])
        assertEquals("평촌동" to "위례", short[2])
        assertEquals("장지동" to "태전동", short[3])
        assertEquals(40_000, calls[0].amount)
        assertEquals(45_000, calls[2].amount)
        assertEquals(15_000, calls[3].amount)
        // `고정수행(월-금)일일기사` 150Ⓚ 행은 콜이 아니다
        assertTrue(calls.none { it.amount == 150_000 })
    }

    @Test
    fun `v1_0_71 - 한 화면의 콜 카드를 12개까지 읽는다`() {
        // 사용자: `"떳던콜보관도 40개정도가자"` — 콜이 바글바글한 화면에서 아래쪽 콜이 잘리지 않게 6 → 12
        val froms = listOf(
            "정자동", "수내동", "판교동", "삼평동", "백현동", "이매동", "야탑동",
            "서현동", "금곡동", "구미동", "동원동", "운중동", "대장동", "석운동"
        )
        val tos = listOf(
            "역삼동", "청담동", "삼성동", "신사동", "논현동", "압구정동", "대치동",
            "도곡동", "개포동", "잠원동", "반포동", "서초동", "양재동", "방배동"
        )
        // 로지 D1 배차 표 — `거리 · 요금+출발지 · 도착지` 세 줄이 한 행 (실기기 캡처 50333 과 같은 모양)
        fun screen(rows: Int): List<String> = buildList {
            addAll(listOf("오더", "배차", "완료", "화면 전환", "빠른 설정", "거부", "도착지", "출발지", "거리"))
            repeat(rows) { index ->
                add("${10 + index}.2")
                add("30Ⓚ즉후/복장/${froms[index]}")
                add("과1)고)${tos[index]}")
            }
            addAll(listOf("19", "근처 기사님수", "거부오더", "보기"))
        }

        // 예전 상한(6)이면 6건에서 잘렸을 9행 화면 — 이제 모두 읽는다
        val nine = CallScreenParser.parseAll(screen(9))
        assertEquals("9행이면 9건이어야 해요: ${nine.map { it.routeLabel }}", 9, nine.size)
        assertEquals(30_000, nine.last().amount)

        // 상한은 12 — 14행이면 앞 12건만, 13·14번째는 버린다
        val fourteen = CallScreenParser.parseAll(screen(14))
        assertEquals("한 화면 12건까지", 12, fourteen.size)
    }

    @Test
    fun `로지 D2 - 거리 출발지 도착지 행에서 앞 요금·예약 꼬리표를 뗀다`() {
        // 50335 실기기 원문 (로지D2 · com.logisoft.Logi5)
        val screen = listOf(
            "오더잠금", "탐색", "기본순서", "지역", "백궁삼거리(교차로):75m", "5.3 Km",
            "자동배차중", "요금/거리", "포함키워드", "제외키워드",
            "오더", "배차", "완료", "화면 전환", "빠른 설정", "거부",
            "거리", "출발지", "도착지",
            "3.1", "굿/[예약 3일20:30]후불/12.3목)20:30/분당서현동.만강본", "2.5/분당백현동.백현마을7단지아",
            "3.1", "굿/[예약 3일20:30]후불/12.3목)20:30/분당서현동.만강본", "3.5/의왕내손동.인덕원센트럴자",
            "3.7", "150Ⓚ즉후/고정수행(월-금)일일기사/9:00출"
        )
        // v1.1.1 — 요금이 0 인 예약 목록 행은 `떴던 콜`에도 쌓지 않는다 (가짜 0원 콜 방지).
        //  예약 시각 배지는요금이 있는 콜에서 보존된다.
        val calls = CallScreenParser.parseAll(screen)
        assertTrue("요금 0 예약 목록을 잡았어요: $calls", calls.isEmpty())
    }

    @Test
    fun `로지 D3 - 고정수행 공지 줄은 콜로 잡지 않는다`() {
        // 50337 실기기 원문 (로지D3 · com.logisoft.Logi6)
        val screen = listOf(
            "오더", "배차", "완료", "화면 전환", "빠른 설정", "거부",
            "도착지", "출발지", "거리",
            "3.7", "150Ⓚ즉후/고정수행(월-금)일일기사/9:00출", "과1)고객업무후 판교종료/8시간기준1",
            "21", "근처 기사님수", "거부오더", "보기"
        )
        assertTrue(CallScreenParser.parseAll(screen).isEmpty())
    }

    @Test
    fun `카카오T 콜 대기 - 탁송 배지를 떼고 죽전동을 도착지로 읽는다`() {
        // 50347 실기기 원문 → 50349 오인식(분당동 → 추천가 | 제휴 |) 재현
        val screen = listOf(
            "콜 대기중.", "내위치 : 경기 성남시 분당구 정자동 95-2 미소야", "분당정자파크부점",
            "출발지", "도착지", "실제수익",
            "4.8km", "분당동", "탁송 용인시수지구 죽전동 …", "추천가 | 제휴 | 26분", "20,800", "카드 | 확정"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull(call)
        assertEquals("분당동", call!!.fromPlace)
        assertEquals("죽전동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(20_800, call.amount)
        assertTrue(call.toPlace != "추천가 | 제휴 |")
    }

    @Test
    fun `카카오T 예약콜 리스트의 추천가 거리 태그도 도착지가 아니다`() {
        val screen = listOf(
            "콜 대기중.", "출발지", "도착지", "실제수익",
            "48.8km", "양성면", "경기 수원 영통구 이의동", "44,000 P",
            "추천가 | 34km", "카드 | 확정"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull(call)
        assertTrue(call!!.toPlace != "추천가 | 34km")
    }

    // ============================================================ v1.0.47
    // 실기기: 50387 카카오T 대리 운행 시작 전 화면 & 하이픈 단어 오인식 방지

    @Test
    fun `v1_0_47 - 카카오T 운행 시작 전 화면 - 문정동에서 학암동을 정상 파싱한다`() {
        val screen = listOf(
            "운행 시작 전",
            "문정동",
            "탁사발 두부공방 문정역점",
            "고객에게 전화",
            "경기 하남시 학암동",
            "위례중흥S-클래스아파트",
            "길안내",
            "28,100 P",
            "대기 종료",
            "배정취소",
            "경유지 추가"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull(call)
        assertEquals("문정동", call!!.fromPlace)
        assertEquals("경기 하남시 학암동", call.toPlace)
        assertEquals(28_100, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertTrue(call.fromPlace != "위례중흥S")
        assertTrue(call.toPlace != "클래스아파트")
    }

    @Test
    fun `v1_0_47 - S-클래스아파트 같은 건물명 내부 하이픈은 구간으로 쪼개지 않는다`() {
        val call = CallScreenParser.parse(listOf("위례중흥S-클래스아파트", "30,000원"))
        assertNull(call)
    }

    // ============================================================ v1.0.48
    // 실기기 2026-12-03 01:14 콜마너 상세 화면 — `배차 취소 → 출도` 가짜 콜 3건 · 떴던 콜 35건

    @Test
    fun `v1_0_48 - 콜마너 상세 - 배차 취소 단추와 출도를 장소로 읽지 않고 정상 콜 한 건만 잡는다`() {
        // 제보 스크린샷 원문 (콜마너 · 2026-12-03 01:14:27)
        val screen = listOf(
            "콜마너",
            "2026-12-03 01:14:27",
            "출발지  즉후)금천구가산동디지털엠파이…",
            "도착지  *용인시수지구풍덕천동 신정마을 진",
            "요금    45K",
            "운행 상태  운행시작 >",
            "배차 취소",
            "더 보기",
            "건수 / 운행요금 / 수수료",
            "함께 가기 등록",
            "출도"
        )
        val calls = CallScreenParser.parseAll(screen)
        // `배차 취소 → 출도`, `배차 취소 → 용인시수지구풍…` 같은 가짜 콜은 0건이다
        assertEquals(1, calls.size)
        assertTrue(calls.none { it.fromPlace.contains("배차") || it.toPlace.contains("출도") })

        val call = calls.first()
        // `즉후)`·`*` 태그만 떼고 장소는 그대로 들고 있는다
        assertEquals("금천구가산동디지털엠파이…", call.fromPlace)
        assertEquals("용인시수지구풍덕천동 신정마을 진", call.toPlace)
        assertEquals(45_000, call.amount)
        // `운행 상태 운행시작` 이 보이는 잡은 콜 — `배차 취소` 단추에 끌려 떴던 콜로 내려가지 않는다
        assertEquals(CallStatus.ASSIGNED, call.status)

        // 운행 기록에는 지역만 짧게 — 가산동 · 풍덕천동 (v1.0.45 규칙)
        assertEquals("가산동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("풍덕천동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_0_48 - 배차 취소와 함께 가기 등록은 어떤 모양으로 와도 구간이 아니다`() {
        // 화면 갱신 순간에 단추 글자가 화살표로 이어져 `배차 취소 → 출도` 가짜 콜이 됐다
        assertTrue(CallScreenParser.parseAll(listOf("배차 취소 → 출도", "45,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("배차 취소 → 용인시수지구풍덕천동 신정마을", "45,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("배차 취소", "출도", "45,000원")).isEmpty())
        // `함께 가기 등록` 도 장소가 아니다
        assertTrue(CallScreenParser.parseAll(listOf("출도 → 함께 가기 등록", "45,000원")).isEmpty())
    }

    @Test
    fun `v1_0_48 - 콜마너 서 명 단추는 출발지로 읽지 않는다`() {
        // 실기기 2026-12-03 01:30 — `서 명 → 용인시수지구풍덕천동 45,000원` 이 잡은 콜로 들어갔다
        assertTrue(CallScreenParser.parseAll(listOf("서 명 → 용인시수지구풍덕천동", "45,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("서명 → 용인시수지구풍덕천동", "45,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("고객 서명 → 용인시수지구풍덕천동", "45,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("전자서명 → 용인시수지구풍덕천동", "45,000원")).isEmpty())

        // 실제 콜마너 상세 화면에 서명 단추가 섞여 있어도 정상 콜 한 건만 잡혀야 한다
        val screen = listOf(
            "콜마너",
            "2026-12-03 01:30:12",
            "출발지  즉후)금천구가산동디지털엠파이…",
            "도착지  *용인시수지구풍덕천동 신정마을 진",
            "요금    45K",
            "운행 상태  운행시작 >",
            "서 명",
            "배차 취소"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals(1, calls.size)
        assertTrue(calls.none { it.fromPlace.contains("서") || it.toPlace.contains("서명") })
        assertEquals("금천구가산동디지털엠파이…", calls.first().fromPlace)
        assertEquals(45_000, calls.first().amount)
    }

    // ============================================================ v1.0.49
    // 실기기 2026-12-03 02:50 로지 `배차` 탭 — 화면의 `지도` 단추 글자가 출발지로 잡혀
    // `지도 → 금곡동 20,000원` 가짜 콜이 먼저 들어가고, 1분 뒤 진짜 `풍덕천동 → 금곡동` 이 또 들어갔다

    @Test
    fun `v1_0_49 - 로지 배차 탭의 지도 단추는 출발지로 읽지 않는다`() {
        // 제보 스크린샷 50423 원문 — 머리 `출발지 | 도착지 | 요금`, 행 `즉후/풍덕천동[풍덕천로1` · `[2:50]성남시)ㄹㅋ/금곡동청솔20` · `20`
        val screen = listOf(
            "로지분할", "정산", "메뉴", "환경설정",
            "오더", "배차", "완료",
            "출발지", "도착지", "요금",
            "지도",
            "즉후/풍덕천동[풍덕천로1", "[2:50]성남시)ㄹㅋ/금곡동청솔20", "20"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("`지도` 가짜 콜 없이 한 건이어야 해요: $dump", 1, calls.size)

        val call = calls.first()
        assertTrue("출발지가 `지도` 면 안 돼요: $dump", !call.fromPlace.contains("지도"))
        assertTrue("출발지는 풍덕천동이어야 해요: $dump", call.fromPlace.contains("풍덕천동"))
        assertTrue("도착지는 금곡동이어야 해요: $dump", call.toPlace.contains("금곡동"))
        assertEquals("20,000원이어야 해요: $dump", 20_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        // 장부 카드에는 지역만 짧게 — `풍덕천동 → 금곡동`
        assertEquals("풍덕천동", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("금곡동", PlaceNormalizerShort.of(call.toPlace))
    }

    @Test
    fun `v1_0_49 - 지도 단추가 표 행 사이에 끼어도 정상 행 한 건만 잡는다`() {
        // 접근성 트리에서 단추 글자가 머리와 값 사이에 들어오는 순서 (D1 배차 표 모양)
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "출발지", "도착지", "요금",
                "지도",
                "=역북동명돈", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("가짜 콜 없이 한 건이어야 해요: $dump", 1, calls.size)
        assertEquals("역북동명돈", calls.first().fromPlace)
        assertEquals("남사읍완장리이편한세", calls.first().toPlace)
        assertEquals(40_000, calls.first().amount)
        assertEquals(CallStatus.ASSIGNED, calls.first().status)
    }

    @Test
    fun `v1_0_49 - 지도·지도보기 단추 글자는 어떤 모양으로 와도 구간이 아니다`() {
        assertTrue(CallScreenParser.parseAll(listOf("지도 → 금곡동", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("지도보기 → 금곡동", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("지도 보기 → 금곡동", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("지도 열기 → 금곡동", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("금곡동 → 지도", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("지도 - 금곡동", "20,000원")).isEmpty())
        // 이름표 카드에서도 `지도` 는 출발지가 아니다
        assertTrue(CallScreenParser.parseAll(listOf("출발지", "지도", "도착지", "금곡동", "20,000원")).isEmpty())
        // 단추 이름 뒤에 이동 표시(`▶`·`>`)가 붙어도 단추다
        assertTrue(CallScreenParser.parseAll(listOf("지도 ▶ → 금곡동", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("지도 보기 > → 금곡동", "20,000원")).isEmpty())
    }

    @Test
    fun `v1_0_49 - 지도가 들어간 지명은 그대로 읽는다`() {
        // `경기도`·`지동`·`지도읍` 처럼 `지도` 가 들어간 지명을 글자 통째로 막으면 안 된다
        val gyeonggi = CallScreenParser.parse(listOf("경기도 성남시 분당구 정자동 → 금곡동", "20,000원"))
        assertNotNull("경기도 지명을 막으면 안 돼요", gyeonggi)
        assertTrue(gyeonggi!!.fromPlace.contains("경기도"))

        val jidong = CallScreenParser.parse(listOf("지동 → 금곡동", "20,000원"))
        assertNotNull("지동 지명을 막으면 안 돼요", jidong)
        assertEquals("지동", jidong!!.fromPlace)

        val island = CallScreenParser.parse(listOf("신안군 지도읍 → 목포시", "45,000원"))
        assertNotNull("지도읍 지명을 막으면 안 돼요", island)
        assertTrue(island!!.fromPlace.contains("지도읍"))
    }

    // ============================================================ v1.0.50
    // 실기기 2026-12-03 05:29 카카오T 콜 대기 — `탁송` 줄 아래 프로모션 배너가 도착지로 잡혔다

    @Test
    fun `v1_0_50 - 카카오T 콜 대기 - 혜택 배너는 도착지로 읽지 않는다`() {
        // 제보: `금곡동 → 이영수님을 위한 혜택 20,000원` 가짜 콜
        val screen = listOf(
            "콜 대기중..", "내위치 : 경기 성남시 분당구 정자동 95-2 미소야", "분당정자파크부점",
            "출발지", "도착지", "실제수익",
            "1.9km", "금곡동",
            "이영수님을 위한 혜택", "프로단독배정권 매주 2개 받으세요!",
            "탁송 용인시수지구 신봉동 …", "20,000 P", "추천가 | 제휴 | 28분", "카드 | 확정"
        )
        val call = CallScreenParser.parse(screen)
        assertTrue("혜택 배너를 도착지로 읽으면 안 돼요: $call", call == null || call.toPlace != "이영수님을 위한 혜택")
    }

    @Test
    fun `v1_0_50 - 카카오T 콜 대기 - 탁송 행은 배너와 결합하지 않고 신봉동을 도착지로 읽는다`() {
        val screen = listOf(
            "출발지", "도착지", "실제수익",
            "1.9km", "금곡동", "탁송 용인시수지구 신봉동 …", "20,000 P",
            "추천가 | 제휴 | 28분", "카드 | 확정",
            "이영수님을 위한 혜택", "프로단독배정권 매주 2개 받으세요!"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull("진짜 콜은 그대로 읽어야 해요", call)
        assertEquals("금곡동", call!!.fromPlace)
        assertEquals("신봉동", PlaceNormalizerShort.of(call.toPlace))
        assertEquals(20_000, call.amount)
    }

    @Test
    fun `v1_0_50 - 카카오T 콜 대기 - 도착지 칸이 비면 배너·금액으로 대신 채우지 않는다`() {
        // `탁송` 배지만 남고 도착지 글자가 빠진 트리 — 배너나 `20,000 P` 가 도착지가 되면 가짜 콜이다
        val screen = listOf(
            "출발지", "도착지", "실제수익",
            "1.9km", "금곡동", "탁송", "추천가 | 제휴 | 28분", "20,000 P", "카드 | 확정",
            "이영수님을 위한 혜택", "프로단독배정권 매주 2개 받으세요!"
        )
        val calls = CallScreenParser.parseAll(screen)
        val bad = calls.filter { it.toPlace.contains("혜택") || it.toPlace.contains("20,000") }
        assertTrue("배너·금액이 도착지가 되면 안 돼요: $calls", bad.isEmpty())
    }

    // ============================================================ v1.0.52
    // 실기기 2026-12-03 20:33 카카오T `배정 완료`(운행 중) — 화면 아래 안내 문구가 출발지/도착지로 읽혔다

    @Test
    fun `v1_0_52 - 카카오T 배정 완료 화면은 백현동에서 언남동으로 읽는다`() {
        // 실기기 캡처 그대로 (30,400 P · 카드 · 확정 · 법인)
        val screen = listOf(
            "배정 완료 | 배정취소 | 메뉴",
            "백현동",
            "랩오브 파리바게뜨 판교테크원타워",
            "∨",
            "경기 용인 기흥구 언남동",
            "장미마을삼성래미안2차아파트",
            "카드 | 확정 | 30,400 P | 법인",
            "고객과 통화 | 고객과 메시지",
            "고객과 만날 장소 길찾기",
            "고객에게 위치정보가 공유됩니다.",
            "밀어서 고객에게 도착알림"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)

        val call = calls.first()
        assertEquals("출발지는 백현동이어야 해요: $dump", "백현동", call.fromPlace)
        assertTrue("도착지는 언남동이어야 해요: $dump", call.toPlace.contains("언남동"))
        assertEquals("30,400 P 를 읽어야 해요: $dump", 30_400, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        // 장부 카드에는 지역만 짧게 — `백현동 → 언남동`
        assertEquals("백현동", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("언남동", PlaceNormalizerShort.of(call.toPlace))
    }

    @Test
    fun `v1_0_52 - 카카오T 안내 문구는 이웃해도 장소로 읽지 않는다`() {
        // 상세 주소 줄이 빠지고 안내·단추 문구가 장소 블록 바로 뒤에 붙는 트리 —
        //  `백현동 → 고객에게 위치정보가 공유됩니다.` 가짜 콜이 만들어졌다 (v1.0.51)
        val screen = listOf(
            "배정 완료", "배정취소", "메뉴",
            "백현동", "경기 용인 기흥구 언남동",
            "카드 | 확정 | 30,400 P | 법인",
            "고객에게 위치정보가 공유됩니다.",
            "밀어서 고객에게 도착알림"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        val bad = calls.filter {
            it.fromPlace.contains("위치정보") || it.toPlace.contains("위치정보") ||
                it.toPlace.contains("도착알림") || it.fromPlace.contains("도착알림")
        }
        assertTrue("안내·단추 문구가 장소가 되면 안 돼요: $dump", bad.isEmpty())
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        assertEquals("백현동", calls.first().fromPlace)
        assertTrue(calls.first().toPlace.contains("언남동"))
    }

    @Test
    fun `v1_0_52 - 카카오T 안내 문구는 이어진 줄에서도 구간이 아니다`() {
        // 안내·단추 문구가 화살표·물결표·하이픈으로 이어져도 구간이 아니다
        assertTrue(CallScreenParser.parseAll(listOf("고객에게 위치정보가 공유됩니다. → 밀어서 고객에게 도착알림", "30,400 P")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("고객과 통화 → 고객과 메시지", "20,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("고객과 만날 장소 길찾기 ~ 경기 용인 기흥구 언남동", "30,400 P")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("고객에게 위치정보가 공유됩니다. - 경기 용인 기흥구 언남동", "30,400 P")).isEmpty())
        // 이름표 카드에서도 안내 문구는 출발지·도착지가 아니다
        val labelled = CallScreenParser.parseAll(
            listOf("출발지", "고객에게 위치정보가 공유됩니다.", "도착지", "경기 용인 기흥구 언남동", "30,400 P")
        )
        assertTrue("이름표 카드에서도 안내 문구는 장소가 아니에요: $labelled", labelled.isEmpty())
    }

    @Test
    fun `v1_0_52 - 결제·복장 접두어(카드·정장)를 떼고 지명만 남긴다`() {
        // 실기기 2026-12-03 19:58 콜마너 — `카드]정장)분당정자 → 알파리…` 25,000원
        val call = CallScreenParser.parse(listOf("카드]정장)분당정자 → 알파리퍼스트", "25,000원"))
        assertNotNull(call)
        assertEquals("출발지는 지명만 남아야 해요: ${call!!.fromPlace}", "분당정자", call.fromPlace)
        assertEquals("분당정자", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("알파리퍼스트", call.toPlace)
        assertEquals(25_000, call.amount)

        // 결제·복장 태그가 하나만 붙어도, 여러 개 겹쳐도 같은 곳이 된다
        listOf("카드]분당정자", "정장)분당정자", "현금]정장)분당정자", "후불] 카드] 정장) 분당정자").forEach { line ->
            val parsed = CallScreenParser.parse(listOf("$line → 알파리퍼스트", "25,000원"))
            assertEquals("접두어를 떼야 해요: $line", "분당정자", parsed?.fromPlace)
        }
        // 지명 꼴로 끝나는 낱말은 괄호가 붙어 있어도 그대로 둔다
        val dong = CallScreenParser.parse(listOf("정자동) → 금곡동", "25,000원"))
        assertEquals("정자동", dong?.fromPlace)
    }

    @Test
    fun `v1_0_52 - 완료 탭처럼 상태 낱말과 구간이 한 줄에 있어도 콜은 잃지 않는다`() {
        // `운행 완료`·`배정 완료` 를 줄 안에서 찾기로 막으면 이런 행의 진짜 콜을 잃는다
        listOf("운행 완료 백현동 → 언남동", "배정 완료 | 백현동 → 언남동").forEach { line ->
            val call = CallScreenParser.parse(listOf(line, "30,400 P"))
            assertNotNull("콜을 읽어야 해요: $line", call)
            assertTrue("도착지는 언남동이어야 해요: $line", call!!.toPlace.contains("언남동"))
            assertEquals("백현동", PlaceNormalizerShort.of(call.fromPlace))
        }
        // 이름표만 있는 줄은 여전히 장소가 아니다
        val calls = CallScreenParser.parseAll(listOf("배정 완료", "배정취소", "메뉴", "백현동 → 언남동", "30,400 P"))
        assertEquals(calls.joinToString { it.routeLabel }, 1, calls.size)
        assertEquals("백현동", calls.first().fromPlace)
    }

    @Test
    fun `v1_0_54 - 앞 기호· 법 태그·결제 슬래시를 떼고 출발지를 읽는다`() {
        // 실기기 2026-12-03 23:15 — 오늘 운행 카드·떴던 콜 카드에 첨부처럼 남았던 글자들
        listOf(
            "♥법/화성월문리산장어전복한우" to "화성월문리산장어전복한우",
            "법]분당백현.판교알파리움205동" to "분당백현.판교알파리움205동",
            "ⓥ\\만세구 향남읍 행정리" to "만세구 향남읍 행정리",
            "●카드]정장)분당정자" to "분당정자",
            "카드/분당정자" to "분당정자",
            "현금/분당정자" to "분당정자"
        ).forEach { (raw, expected) ->
            val call = CallScreenParser.parse(listOf("$raw → 수지성복자이2차", "45,000원"))
            assertNotNull("콜을 읽어야 해요: $raw", call)
            assertEquals("출발지 앞 기호를 떼야 해요: $raw", expected, call!!.fromPlace)
            assertEquals("도착지는 그대로: $raw", "수지성복자이2차", call.toPlace)
            assertEquals(45_000, call.amount)
        }
    }

    @Test
    fun `v1_0_54 - 기호가 붙은 떴던 콜과 깨끗한 글자는 같은 콜이다`() {
        val decorated = CallScreenParser.parse(listOf("♥법/화성월문리산장어전복한우 → 수지성복자이2차", "45,000원"))!!
        val clean = CallScreenParser.parse(listOf("화성월문리산장어전복한우 → 수지성복자이2차", "45,000원"))!!
        assertEquals("앞 기호가 붙어도 같은 출발지여야 해요", clean.fromPlace, decorated.fromPlace)
        assertTrue(clean.routeLabel == decorated.routeLabel)
    }

    // ============================================================ v1.0.55
    // 사용자가 직접 확정한 현업 기준 — 현금·후불 구분 (2026-12-04)

    @Test
    fun `v1_0_55 - 카카오T 카드·포인트·법인 표시는 후불로 읽는다`() {
        // 실기기 카카오T `배정 완료` — `카드 | 확정 | 30,400 P | 법인`. 법인이 붙어 있어도 카드 표시가 이긴다
        val screen = listOf(
            "배정 완료 | 배정취소 | 메뉴",
            "백현동",
            "경기 용인 기흥구 언남동",
            "카드 | 확정 | 30,400 P | 법인",
            "고객과 통화 | 고객과 메시지",
            "밀어서 고객에게 도착알림"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull(call)
        assertEquals(PaymentType.CARD, call!!.payment)
    }

    @Test
    fun `v1_0_55 - 즉후)카 태그가 붙은 출발지는 지명만 남고 후불로 읽는다`() {
        // 실기기 2026-12-04 `50562` 콜마너 배차 상세 — `즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구 35,000원`
        val call = CallScreenParser.parse(
            listOf("즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구", "35,000원", "운행시작")
        )
        assertNotNull(call)
        assertEquals("출발지는 지명만 남아야 해요: ${call!!.fromPlace}", "수지구청지하주차장", call.fromPlace)
        assertEquals("삼동 뉴서울CC입구", call.toPlace)
        assertEquals(35_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
    }

    @Test
    fun `v1_0_58 - 법인 표시는 기본 후불이고 현금 표시가 함께 있으면 현금이다`() {
        // 2026-12-05 사용자 확정: `법인` · `법/` · `법]` · `법)` 표기가 붙은 콜은 기본 **후불**
        // (오늘 캡처 `50996` 의 `법]용인동천동14` 도 후불). `가짜 콜` 이 아니라 결제 표시일 뿐이다
        listOf(
            "도착지  법]용인동천동14",
            "법인",
            "법/",
            "법)",
            "법인콜",
            "♥법/화성월문리산장어전복한우"
        ).forEach { text ->
            assertEquals("후불이어야 해요: $text", PaymentType.CARD, CallScreenParser.detectPayment(listOf(text)))
        }
        // 같은 콜 글자에 현금·선불·계좌가 함께 적혀 있으면 현금이 이긴다
        listOf(
            "법인 | 현금",
            "법]용인동천동14 현금결제",
            "법/ 선불",
            "법인 계좌이체"
        ).forEach { text ->
            assertEquals("현금이어야 해요: $text", PaymentType.CASH, CallScreenParser.detectPayment(listOf(text)))
        }

        // 50996 화면의 출발지·도착지 그대로 파싱해도 결제 수단은 후불로 남는다
        val call = CallScreenParser.parse(
            listOf("출발지  ●정장)논현.서울황태본점(논현로…", "도착지  법]용인동천동14", "요금  50K", "운행 중")
        )
        assertNotNull(call)
        assertTrue("출발지는 지명만 남아야 해요: ${call!!.fromPlace}", call.fromPlace.contains("논현.서울황태본점"))
        assertTrue("앞 기호·복장 태그는 떼야 해요: ${call.fromPlace}", !call.fromPlace.contains("정장"))
        assertEquals("용인동천동14", call.toPlace)
        assertEquals(50_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
    }

    @Test
    fun `v1_0_58 - 카드 약어(카 슬래시·대괄호·괄호) 표기는 후불이고 카카오·카페는 아니다`() {
        // 사용자 확인(`"카 도후불이네"`) — `카/` · `카]` · `카)` 도 후불이다
        listOf("카/", "카]", "카)", "즉후)카/수지구청지하주차장", "카/분당정자", "카]용인동천동14").forEach { text ->
            assertEquals("후불이어야 해요: $text", PaymentType.CARD, CallScreenParser.detectPayment(listOf(text)))
        }
        // 같은 콜에 현금·선불·계좌가 있으면 현금이 이긴다
        listOf("카/ 현금", "카] 현금결제", "카/ 선불 35,000원", "카) 계좌").forEach { text ->
            assertEquals("현금이어야 해요: $text", PaymentType.CASH, CallScreenParser.detectPayment(listOf(text)))
        }
        // `카카오`·`카페`·`카센터` 의 `카` 는 결제 표시가 아니다 — 구분자가 붙은 표기만 본다
        listOf(
            "카카오T 대리",
            "카페 정자점 → 수내역 45,000원",
            "카센터 앞 → 역삼역 30,000원",
            "카카오T 대리 정자동 → 역삼역 45,000원"
        ).forEach { text ->
            assertEquals("결제 표시가 없어요: $text", PaymentType.CASH, CallScreenParser.detectPayment(listOf(text)))
        }
    }

    @Test
    fun `v1_1_1 - 콜마너 예약콜 조회 화면은 아직 출발 전이라 잡지 않는다`() {
        // 실기기 제보 — `요금 0` · `운행 상태  예약` · `12.16수)19:30/…`
        val screen = listOf(
            "이천농협설봉지점  잔액 : 146,329원",
            "예약콜 리스트", "정렬옵션",
            "12.16수)19:30/",
            "출발지  정자동 파밀리온",
            "도착지  역삼역",
            "요금    0",
            "운행 상태", "예약",
            "더 보기"
        )
        // **잡은 콜로는 올리지 않는다** — 떴던 콜로만 남겨 두고, `운행시작` 화면을 읽을 때 등록한다
        val parsed = CallScreenParser.parseAll(screen)
        assertTrue("예약콜을 잡은 콜로 올렸어요: $parsed", parsed.all { !it.status.isDriven })

        // `운행 상태 예약` 이 한 줄로 와도 잡은 콜이 아니다
        val oneLine = CallScreenParser.parseAll(
            listOf("운행 상태  예약", "출발지  정자동", "도착지  역삼역", "요금  30,000")
        )
        assertTrue("예약콜을 잡은 콜로 올렸어요: $oneLine", oneLine.all { !it.status.isDriven })

        // 같은 날 예약 시각이 30분 넘게 뒤면 보류, 곧 출발이면 그대로 잡는다
        val now = java.time.LocalDateTime.of(2026, 12, 12, 14, 0)
        assertTrue(CallScreenParser.isReservedAhead(listOf("[예약 12일19:30] 수지구청역 → 송파동남로18"), now))
        assertTrue(!CallScreenParser.isReservedAhead(listOf("[예약 12일14:10] 수지구청역 → 송파동남로18"), now))
        assertTrue(!CallScreenParser.isReservedAhead(listOf("수지구청역 → 송파동남로18"), now))
        // `운행시작` 으로 바뀌면 그때는 잡은 콜
        val started = CallScreenParser.parseAll(
            listOf("운행 상태  운행시작", "출발지  정자동", "도착지  역삼역", "요금  30,000")
        )
        assertTrue("운행시작인데 잡은 콜이 아니에요", started.any { it.status.isDriven })
        // 예약 배지(`예약)`)만 있고 상태가 `운행시작` 이면 실시간 콜 — 그대로 잡는다
        assertNotNull(
            CallScreenParser.parse(
                listOf("예약)", "출발지  정자동", "도착지  역삼역", "요금  30,000", "운행 상태  운행시작 >")
            )
        )
    }

    @Test
    fun `v1_1_1 - 로지 배차 탭의 예약콜(요금 0)은 잡지 않는다`() {
        val today = LocalDate.of(2026, 12, 12)
        val screen = listOf(
            "배차",
            "출발지 : [예약 5일8:30]즉후/수지구청역",
            "도착지 : [22:0]송파동남로18",
            "요금 : 0"
        )
        assertTrue("요금 0 예약콜을 잡았어요", CallScreenParser.parseAll(screen).isEmpty())
        assertNull(CallScreenParser.parse(screen))

        // 다른 날 예약(19일)은 요금이 있어도 잡지 않는다
        assertTrue(
            CallScreenParser.reservedOnOtherDay(
                listOf(
                    "출발지 : [예약 19일8:30]즉후/수지구청역",
                    "도착지 : [22:0]송파동남로18",
                    "요금 : 65,000"
                ),
                today
            )
        )
        // `12/16(수)` · `12.16수)` 모양도 같은 규칙
        assertTrue(
            CallScreenParser.reservedOnOtherDay(
                listOf("출발지 : [예약]수지구청역 12/16(수) 19:30", "요금 65,000"), today
            )
        )
        assertTrue(
            CallScreenParser.reservedOnOtherDay(
                listOf("12.16수)19:30/ 수지구청역 → 송파동남로18", "요금 65,000"), today
            )
        )
        // 오늘·어제(야간 영업일) 예약과 일반 콜은 막지 않는다
        assertTrue(!CallScreenParser.reservedOnOtherDay(listOf("[예약 12일8:30] 수지구청역 → 송파동남로18"), today))
        assertTrue(!CallScreenParser.reservedOnOtherDay(listOf("[예약 11일23:30] 수지구청역 → 송파동남로18"), today))
        assertTrue(!CallScreenParser.reservedOnOtherDay(listOf("수지구청역 → 송파동남로18 65,000"), today))

        // 요금 0 이어도 **떴던 콜**이면 콜이 아니다
        assertTrue(
            CallScreenParser.parseAll(
                listOf("로지D1", "수지구청역 → 송파동남로18", "예상요금 0원", "수락", "거절")
            ).isEmpty()
        )
        // 반면 배차 표의 0원은 **법인 후불 콜**일 수 있어 잡는다
        val zeroAssigned = CallScreenParser.parse(
            listOf("배차", "출발지", "도착지", "요금", "수지구청역", "송파동남로18", "0", "운행 시작")
        )
        assertNotNull(zeroAssigned)
        assertEquals(CallStatus.ASSIGNED, zeroAssigned?.status)
        assertEquals(0, zeroAssigned?.amount)
    }

    @Test
    fun `v1_0_58 - 콜마너 과거 운행 내역 조회 화면은 새 콜로 읽지 않는다`() {
        // 실기기 캡처 `50996` (2026-12-05 01:07) — 1시간 뒤 다시 잡혔던 건 `운행 종료` 상태의 조회 화면이었다
        val screen = listOf(
            "이천농협설봉지점  잔액 : 146,329원",
            "전체", "~", "조회",
            "2026-12-04 21:45:23",
            "출발지  ●정장)논현.서울황태본점(논현로…",
            "도착지  법]용인동천동14",
            "요금    50K",
            "운행 상태", "운행 종료",
            "더 보기",
            "건수", "1",
            "운행요금", "50,000",
            "수수료", "10,000",
            "함께 가기 등록"
        )
        assertTrue("조회 화면인데 콜로 읽었어요", CallScreenParser.parseAll(screen).isEmpty())
        assertNull(CallScreenParser.parse(screen))

        // `운행 상태` 와 `운행 종료` 가 한 줄로 합쳐 와도 같다
        assertTrue(
            CallScreenParser.parseAll(
                listOf("운행 상태  운행 종료", "출발지  논현.서울황태본점(논현로…", "도착지  법]용인동천동14", "요금  50K")
            ).isEmpty()
        )
        // 기간 조회 + 합계 칸이 있는 조회 화면도 막는다
        assertTrue(
            CallScreenParser.parseAll(
                listOf("전체", "~", "조회", "출발지  논현.서울황태본점 → 도착지  용인동천동14", "50K", "건수", "운행요금", "수수료", "함께 가기 등록")
            ).isEmpty()
        )
        // 실시간 잡은 콜 상세(`운행 상태  운행시작`)는 그대로 한 건으로 잡는다 (v1.0.48 규칙 보호)
        val live = CallScreenParser.parseAll(
            listOf(
                "출발지  즉후)금천구가산동디지털엠파이…", "도착지  *용인시수지구풍덕천동 신정마을 진",
                "요금    45K", "운행 상태  운행시작 >", "배차 취소", "더 보기",
                "건수 / 운행요금 / 수수료", "함께 가기 등록", "출도"
            )
        )
        assertEquals("실시간 상세는 한 건이어야 해요", 1, live.size)
        assertEquals(CallStatus.ASSIGNED, live.first().status)
    }

    // ============================================================ v1.0.58
    // 실기기 캡처 `51000` (2026-12-05 02:02) — 01:04 `증포동 → 세곡동 (55,000원)` 뒤
    // 01:58 `지사명 → 세곡동 (55,000원)` 이 또 잡혔다. 콜마너 화면의 칸 이름표 `지사명` 이 출발지로 들어왔다.

    @Test
    fun `v1_0_58 - 지사명 같은 칸 이름표는 출발지로 읽지 않는다`() {
        // 화살표 한 줄로 와도, 이름표 카드로 와도 콜이 아니다
        assertTrue(CallScreenParser.parseAll(listOf("지사명 → 세곡동", "55,000원", "운행 중")).isEmpty())
        assertTrue(
            CallScreenParser.parseAll(listOf("출발지", "지사명", "도착지", "세곡동", "55,000원", "운행 중")).isEmpty()
        )
        // 이름표에 값이 붙어 와도(`지사명)세종지사`) 장소 칸이 아니다
        assertTrue(CallScreenParser.parseAll(listOf("지사명)세종지사 → 세곡동", "55,000원")).isEmpty())
        listOf("기사명", "업체명", "상호명", "운행상태", "차량번호").forEach { label ->
            assertTrue(
                "$label 은 장소가 아니에요",
                CallScreenParser.parseAll(listOf("$label → 세곡동", "55,000원")).isEmpty()
            )
        }
        // 진짜 출발지는 그대로 읽는다 — `증포동 → 세곡동`
        val call = CallScreenParser.parse(listOf("증포동 → 세곡동", "55,000원", "운행 중"))
        assertNotNull(call)
        assertEquals("증포동", call!!.fromPlace)
        assertEquals("세곡동", call.toPlace)
        assertEquals(55_000, call.amount)
    }

    @Test
    fun `v1_0_58 - 콜마너 배차 상세·운행 종료·정산 화면의 지사명 줄을 출발지로 쓰지 않는다`() {
        // 배차 상세에 칸 이름표가 섞여 오는 모양 — 진짜 출발지·도착지는 `출발지`·`도착지` 칸이다
        val detail = listOf(
            "지사명", "세종지사",
            "출발지  증포동",
            "도착지  세곡동",
            "요금    55K",
            "운행 상태  운행시작 >",
            "배차 취소"
        )
        val calls = CallScreenParser.parseAll(detail)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        assertEquals("출발지는 증포동이어야 해요: $dump", "증포동", calls.first().fromPlace)
        assertEquals("세곡동", calls.first().toPlace)
        assertEquals(55_000, calls.first().amount)
        assertTrue(
            "지사명이 장소로 들어갔어요: $dump",
            calls.none { it.fromPlace.contains("지사") || it.toPlace.contains("지사") }
        )

        // 정산 화면에 지사명·기사명·합계가 섞여 와도 가짜 콜이 생기지 않는다
        val settle = listOf(
            "지사명", "세종지사", "기사명", "홍길동",
            "건수", "운행요금", "수수료", "함께 가기 등록"
        )
        assertTrue("정산 화면에서 가짜 콜이 생겼어요", CallScreenParser.parseAll(settle).isEmpty())
    }

    @Test
    fun `v1_0_55 - 현금·선불·계좌 표시와 표시 없음은 현금이다`() {
        listOf(
            listOf("16,000 / 현금 / 콜카드 설정"),
            listOf("풍덕천동 → 삼동", "16,000", "콜카드 설정"),
            listOf("선불35K"),
            listOf("계좌"),
            listOf("출발", "정자동", "도착", "역삼역", "45,000원") // 결제 표시 없음
        ).forEach { texts ->
            assertEquals("현금이어야 해요: $texts", PaymentType.CASH, CallScreenParser.detectPayment(texts))
        }
    }

    @Test
    fun `v1_0_55 - 후불 표시는 괄호·슬래시·요금이 붙어도 후불이다`() {
        listOf(
            "후불31K", "카드40K", "카드]", "후불]", "즉후)", "즉시후불)", "카/", "후/",
            "카드 | 확정 | 30,400 P | 법인", "40ⓚgo후불/분당야탑동490", "후불 45"
        ).forEach { text ->
            assertEquals("후불이어야 해요: $text", PaymentType.CARD, CallScreenParser.detectPayment(listOf(text)))
        }
    }

    @Test
    fun `v1_0_55 - 공지·지갑 포인트·다른 카드의 결제 표시에 흔들리지 않는다`() {
        // 티맵 오픈콜 하단 `콜카드 설정` 단추의 `카드` 는 결제 표시가 아니다
        assertEquals(
            PaymentType.CASH,
            CallScreenParser.detectPayment(listOf("정자동 → 역삼역", "16,000", "현금", "콜카드 설정"))
        )
        // 지갑 잔액의 `포인트` 도 결제 표시가 아니다
        assertEquals(PaymentType.CASH, CallScreenParser.detectPayment(listOf("보유 포인트 12,000P", "정자동 → 역삼역")))
        // 공지·안내 문구의 `카드` 는 결제 표시가 아니다
        assertEquals(PaymentType.CASH, CallScreenParser.detectPayment(listOf("카드 결제 안내", "정자동 → 역삼역")))
    }

    @Test
    fun `v1_0_55 - 한 화면에 여러 카드가 있어도 결제 수단은 카드마다 따로 읽는다`() {
        val screen = listOf(
            "로지분할",
            "정자동 → 역삼역", "45,000원", "후불", "수락",
            "수내역 → 판교역", "32,000원", "현금", "수락"
        )
        val calls = CallScreenParser.parseAll(screen)
        val first = calls.firstOrNull { it.fromPlace == "정자동" }
        val second = calls.firstOrNull { it.fromPlace == "수내역" }
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(PaymentType.CARD, first!!.payment)
        assertEquals(PaymentType.CASH, second!!.payment)
    }

    @Test
    fun `v1_0_55 - 즉시후불 괄호 태그도 떼어 낸다`() {
        val call = CallScreenParser.parse(listOf("즉시후불)수지구청지하주차장 → 삼동", "35,000원"))
        assertNotNull(call)
        assertEquals("수지구청지하주차장", call!!.fromPlace)
        assertEquals(PaymentType.CARD, call.payment)
    }

    /** 장소 글자를 짧은 지역명으로 바꿔 보는 도우미 — 파서는 원문을 그대로 들고 있는다 */
    // ============================================================ v1.0.56
    // 사용자 제공 실기기 캡처 4장 (대구사랑·대구시민, 2026-12-04)

    @Test
    fun `v1_0_56 - 대구사랑 오더상세의 잡은 콜을 읽는다`() {
        // 캡처 50598 — `취소요청` · `완 료[587초]` · `대 기` → 배차가 끝난 잡은 콜
        val screen = listOf(
            "오더상세",
            "오더 접수업체",
            "업체", "5000번■(800)",
            "센터", "053-755-2266",
            "전화", "050356900664",
            "고객", "[개인]",
            "구분", "개인[전]",
            "운행정보",
            "출발", "[출발] 신천역4",
            "도착", "[도착] 서재메가태왕아너스",
            "상세", "[4106]고향집칼국수/좌표/꾹! 전화먼저",
            "금액", "26,000원",
            "결제", "현금결제",
            "거리", "1192 m",
            "시간", "21:17:26(전)",
            "콜비", "5,200원",
            "취소요청", "완 료[587초]", "대 기",
            "티맵 길안내", "구글 길안내", "카카오내비", "카카오맵", "닫기"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        // `[출발]` 같은 표 칸 이름표는 장소가 아니다
        assertEquals("출발지는 신천역4여야 해요: $dump", "신천역4", call.fromPlace)
        assertEquals("도착지는 서재메가태왕아너스여야 해요: $dump", "서재메가태왕아너스", call.toPlace)
        // `콜비 5,200원` 이 아니라 `금액 26,000원` 이다
        assertEquals("요금은 26,000원이어야 해요: $dump", 26_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals("배차가 끝난 잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_0_56 - 대구사랑 배차 확인 팝업은 떴던 콜이다`() {
        // 캡처 50597 — `배차 확인` / `경남/진주시 ∨ 칠곡럭키A` / `예상요금 : 110000원` / `취소` `확인`
        val screen = listOf(
            "대구사랑 대리운전",
            "메뉴", "공지", "당일내역",
            "GPS ON", "65,526원", "오더", "완료", "설정",
            "거리", "3.0", "위치", "봉무동[206M]",
            "자동배차", "오더보기", "지원보기", "순환차량",
            "배차 확인",
            "경남/진주시",
            "칠곡럭키A",
            "거리 : (시)Km",
            "예상요금 : 110000원",
            "취소", "확인",
            "자료 수신중...",
            "우선배차", "보유0개", "사용0개", "사용"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 경남/진주시여야 해요: $dump", "경남/진주시", call.fromPlace)
        assertEquals("도착지는 칠곡럭키A여야 해요: $dump", "칠곡럭키A", call.toPlace)
        assertEquals("요금은 110,000원이어야 해요: $dump", 110_000, call.amount)
        // `취소`/`확인` 누르기 전 화면 — 잡은 콜이 아니다
        assertEquals(CallStatus.DROPPED, call.status)
    }

    @Test
    fun `v1_0_56 - 대구시민 오더상세의 떴던 콜을 읽는다`() {
        // 캡처 50599 — `확 정` / `취소 2초` → 확정 전
        val screen = listOf(
            "오더상세",
            "출발", "[서버]와룔고등학교정문",
            "도착", "지묘동/50대기사님",
            "받을금액", "현금", "29,000원",
            "기본요금", "29,000원",
            "콜수수료", "-5,800원",
            "결제방식", "현금결제",
            "거리", "758m",
            "고객명", "[개인]",
            "고객전화", "***_****_****",
            "확 정", "취소 2초"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        // `[서버]` 태그와 `/50대기사님` 은 장소가 아니다
        assertEquals("출발지는 와룔고등학교정문이어야 해요: $dump", "와룔고등학교정문", call.fromPlace)
        assertEquals("도착지는 지묘동이어야 해요: $dump", "지묘동", call.toPlace)
        // 콜수수료 -5,800원이 아니라 받을금액이다
        assertEquals("요금은 29,000원이어야 해요: $dump", 29_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals("확정 전 화면은 떴던 콜이어야 해요: $dump", CallStatus.DROPPED, call.status)
    }

    @Test
    fun `v1_0_56 - 대구시민 오더상세의 잡은 콜을 읽는다`() {
        // 캡처 50601 — `대 기` / `완 료[447초]` / `취소요청`
        val screen = listOf(
            "오더상세",
            "출발", "성당동한일병원(1/2)",
            "도착", "서변동",
            "받을금액", "현금", "20,000원",
            "기본요금", "20,000원",
            "콜수수료", "-4,000원",
            "상세", "[업소] [전화먼저] [8283]전화먼저요/좌표로 위치확인요/달서구 장기로 102",
            "결제방식", "현금결제",
            "거리", "1269m",
            "접수시간", "19:47:02(전)",
            "구분", "업소[전]",
            "고객명", "[업소]-박사옹의 8번식당",
            "고객전화", "0507-515-0212",
            "업체전화", "053-550-8879",
            "업체명", "하나친구대리콜(291)",
            "대 기", "완 료[447초]", "취소요청"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 성당동한일병원이어야 해요: $dump", "성당동한일병원", call.fromPlace)
        assertEquals("도착지는 서변동이어야 해요: $dump", "서변동", call.toPlace)
        assertEquals("요금은 20,000원이어야 해요: $dump", 20_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals("배차가 끝난 잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_0_56 - 오더 목록은 팝업 규칙 없이도 떴던 콜로 남는다`() {
        // `대구사랑` 오더 목록 — 이름표·`[출발]` 태그가 있어도 잡지 않은 오더는 떴던 콜
        val orderList = listOf(
            "대구사랑 대리운전",
            "오더", "배차", "완료",
            "자동배차", "탐색",
            "출발", "[출발] 신천역4", "도착", "[도착] 서재메가태왕아너스",
            "26,000원"
        )
        val listed = CallScreenParser.parseAll(orderList)
        val dump = listed.joinToString { "${it.routeLabel}=${it.status.id}" }
        assertEquals("한 건이어야 해요: $dump", 1, listed.size)
        assertEquals(CallStatus.DROPPED, listed.first().status)
        assertEquals("신천역4", listed.first().fromPlace)
    }

    @Test
    fun `v1_0_56 - 전용 캡처가 없는 지역 앱도 공통 오더상세 모양으로 잡힌다`() {
        // 트리콜·수퍼드라이버·오픈마일·별대리 — 화면 이름만 다르고 `출발·도착·요금·완료/취소요청` 틀은 같다
        val screen = listOf(
            "오더상세",
            "출발지", "수성구 범어동",
            "도착지", "달서구 상인동",
            "요금 28,000원",
            "결제 현금",
            "대 기", "완 료[301초]", "취소요청"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("수성구 범어동", call.fromPlace)
        assertEquals("달서구 상인동", call.toPlace)
        assertEquals(28_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    // ============================================================ v1.0.57
    // 사용자 제공 실기기 캡처 (대구세종·대구시민, 2026-12-04 21:08~21:11)

    @Test
    fun `v1_0_57 - 대구세종 접수내역확인의 잡은 콜을 읽는다`() {
        // 캡처 50966 · 50973 위 — `접 수 내 역 확 인` / `금액: 20,000원` / `출발: 호림1공영주차장 부근`
        // `도착: 2.0/대실역` / `고객에게전화(볼륨업)` · `완료보고(제한상태)` · `닫기`
        val screen = listOf(
            "세종연합 V.120 코인: 115,720원(1H)",
            "접 수 내 역 확 인",
            "친구친구",
            "회사", "053-222-7900",
            "개인-",
            "고객", "0502-4963-1284",
            "고객번호 : 3934",
            "금액: 20,000원",
            "입금: 4,000원",
            "출발: 호림1공영주차장 부근",
            "도착: 2.0/대실역",
            "적요: ★ 전화먼저",
            "성서공단로11길 6-10 경조식당",
            "고객에게전화(볼륨업)", "센터전화",
            "완료보고(제한상태)", "길안내", "닫기"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 호림1공영주차장 부근이어야 해요: $dump", "호림1공영주차장 부근", call.fromPlace)
        // `2.0/` 은 앞 거리 숫자다 — 도착지는 `대실역`
        assertEquals("도착지는 대실역이어야 해요: $dump", "대실역", call.toPlace)
        // `입금: 4,000원` 이 아니라 `금액: 20,000원` 이다
        assertEquals("요금은 20,000원이어야 해요: $dump", 20_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals("접수내역확인은 잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_0_57 - 대구세종 배차요청 팝업은 떴던 콜이다`() {
        // 캡처 50966 · 50973 가운데 — `배 차 요 청` / `성주군청 부근/월촌역(상인` / `도착:43k` / `요청` `취소`
        val screen = listOf(
            "세종연합 V.120 코인: 138,250원(1H)",
            "함께하는 세종연합",
            "22 동덕아세아택시 부근 3.0/백천...",
            "30k",
            "48 성주군청 부근/월촌역(상인",
            "배 차 요 청",
            "성주군청 부근/월촌역(상인",
            "도착:43k",
            "고객거리:48Km",
            "요청", "취소",
            "SEJONG"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 성주군청 부근이어야 해요: $dump", "성주군청 부근", call.fromPlace)
        assertEquals("도착지는 월촌역이어야 해요: $dump", "월촌역", call.toPlace)
        // `43k` 는 43,000원 — 위의 코인 잔액(`138,250원`)이 아니다
        assertEquals("요금은 43,000원이어야 해요: $dump", 43_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals("`요청`/`취소` 누르기 전 화면은 떴던 콜이어야 해요: $dump", CallStatus.DROPPED, call.status)
    }

    @Test
    fun `v1_0_57 - 대구시민 배차 확인 팝업은 떴던 콜이고 요금은 예상요금이다`() {
        // 캡처 50963 가운데 — 오더 목록 위에 `배차 확인` / `팔달초등학교` ↓ `상인동` / `예상요금 : 21000원`
        val screen = listOf(
            "대구시민",
            "메뉴", "공지", "담당내역", "GPS ON",
            "오더", "완료", "설정", "41,477원",
            "위치", "사수동[172M]", "거리", "1.5",
            "오더보기", "지점보기", "순환차량", "자동배차",
            "거리", "출발지", "도착지", "요금",
            "2.7", "팔달초등학교", "상인동", "2.1K",
            "3.7", "비산7동행정복지센터", "대구의료원4", "1.4K",
            "배차 확인",
            "거리", "2.7",
            "출발", "팔달초등학교",
            "도착", "상인동",
            "거리 : 2.7Km",
            "예상요금 : 21000원",
            "취소", "확인"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 팔달초등학교여야 해요: $dump", "팔달초등학교", call.fromPlace)
        assertEquals("도착지는 상인동이어야 해요: $dump", "상인동", call.toPlace)
        assertEquals("요금은 예상요금 21,000원이어야 해요: $dump", 21_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals(CallStatus.DROPPED, call.status)
    }

    @Test
    fun `v1_0_57 - 대구시민 오더상세의 완료594초는 잡은 콜이다`() {
        // 캡처 50963 아래 — `받을금액 현금 29,000원` / `도착 지묘동-50대기사님` / `대기` · `완료[594초]` · `취소요청`
        val screen = listOf(
            "오더상세",
            "출발", "와룔고등학교정문",
            "도착", "지묘동/50대기사님",
            "받을금액", "현금", "29,000원",
            "기본요금", "29,000원",
            "콜수수료", "-5,800원",
            "상세", "[개인] [전화먼저]", "[6107]전화먼저**규정속도준수**",
            "결제방식", "현금결제", "거리", "758m",
            "접수시간", "22:26:45(전)", "구분", "개인[전]",
            "고객명", "[개인]", "고객전화", "0507-515-0942",
            "업체명", "엣시에스대리(1226)", "업체전화", "053-589-4499",
            "대기", "완료[594초]", "취소요청"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 와룔고등학교정문이어야 해요: $dump", "와룔고등학교정문", call.fromPlace)
        assertEquals("도착지는 지묘동이어야 해요: $dump", "지묘동", call.toPlace)
        assertEquals("요금은 29,000원이어야 해요: $dump", 29_000, call.amount)
        assertEquals(PaymentType.CASH, call.payment)
        assertEquals("완료[594초] 는 잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
    }

    // ============================================================ v1.0.59
    // 실기기 캡처 (2026-12-05 20:16) — 콜마너 분할 화면: 위쪽은 오더 목록, 아래쪽은 **실시간 배차 상세**.
    // 아래쪽이 `전체 ~ 조회` · `건수/운행요금/수수료` 를 그려서 과거 내역 조회 화면으로 오인돼 통째로 버려졌다.
    // 빨간 토스트(`운행 시작을 눌러야 보험이 적용됩니다`)가 `운행시작 >` 단추를 덮고 있는 순간에도 잡은 콜이어야 한다.

    @Test
    fun `v1_0_59 - 콜마너 분할 실시간 배차 화면은 과거 내역 조회로 막지 않고 잡은 콜로 읽는다`() {
        val screen = listOf(
            // 위쪽 창 — 오더 목록
            "인텔리지오피스텔  잔액 : 163,330원",
            "최신", "5km", "일반 설정",
            "거리", "요금", "시간", "출발지", "도착지",
            "4.8", "후불40K", "용인죽전동CU수지단대점", "35분", "(의왕시)의왕내손동인덕원센트럴",
            "2.2", "복합21K", "□즉후)구미동 56-1", "20분", "(용인시기흥구)영덕동 975-5",
            "3.8", "현금30K", "분당운중동.판교화로", "35분", "(군포시)군포산본.충무주공2단지",
            "예약콜",
            // 아래쪽 창 — 실시간 배차 상세
            "인텔리지오피스텔  잔액 : 196,329원",
            "전체", "~", "조회",
            "2026-12-05 20:16:01",
            "출발지", "상담/분당정자동.젤존타워3",
            "도착지", "용인죽전동1154,현인마을이편한…",
            "요금", "35K",
            "운행 상태", "운행 시작을 눌러야 보험이 적용됩니다",
            "건수", "0",
            "운행요금", "0",
            "수수료", "0",
            "함께 가기 등록"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("실시간 배차 한 건만 잡아야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
        assertTrue("출발지가 분당정자동이어야 해요: $dump", call.fromPlace.contains("분당정자동"))
        assertTrue("도착지가 용인죽전동이어야 해요: $dump", call.toPlace.contains("용인죽전동"))
        assertEquals("요금은 35,000원이어야 해요: $dump", 35_000, call.amount)
    }

    @Test
    fun `v1_0_59 - 운행시작 단추가 토스트에 덮였거나 남아 있어도 잡은 콜로 읽는다`() {
        val base = listOf(
            "인텔리지오피스텔  잔액 : 196,329원",
            "전체", "~", "조회",
            "2026-12-05 20:16:01",
            "출발지", "상담/분당정자동.젤존타워3",
            "도착지", "용인죽전동1154,현인마을이편한…",
            "요금", "35K",
            "건수", "0",
            "운행요금", "0",
            "수수료", "0",
            "함께 가기 등록"
        )
        // 1) 토스트가 단추 글자를 가린 순간 — 화면 글자에 `운행시작` 이 남지 않는다
        listOf(
            base + listOf("운행 상태", "운행 시작을 눌러야 보험이 적용됩니다"),
            // 2) 단추 글자가 그대로 보이는 순간
            base + listOf("운행 상태", "운행시작 >"),
            // 3) 토스트와 단추가 같은 줄에 섞여 읽힌 순간
            base + listOf("운행", "운행 시작을 눌러야 보험이 적용됩니다", "운행시작 >")
        ).forEach { screen ->
            val calls = CallScreenParser.parseAll(screen)
            val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
            assertEquals("한 건이어야 해요: $dump", 1, calls.size)
            val call = calls.first()
            assertEquals("잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
            assertEquals("35,000원이어야 해요: $dump", 35_000, call.amount)
        }
    }

    @Test
    fun `v1_0_59 - 오더 목록만 있는 콜마너 화면은 잡은 콜로 올리지 않는다`() {
        // 위 창 오더 목록만 읽혔을 때는 실시간 상세 창이 없다 — 목록 행은 그대로 `떴던 콜` 이다
        val list = listOf(
            "인텔리지오피스텔  잔액 : 163,330원",
            "최신", "5km", "일반 설정",
            "거리", "요금", "시간", "출발지", "도착지",
            "4.8", "후불40K", "용인죽전동CU수지단대점", "35분", "(의왕시)의왕내손동인덕원센트럴",
            "예약콜"
        )
        assertTrue(
            "오더 목록이 잡은 콜로 올라갔어요",
            CallScreenParser.parseAll(list).none { it.status == CallStatus.ASSIGNED }
        )
    }

    @Test
    fun `v1_0_59 - 콜마너 현금 0원은 후불이고 현금 금액이 있으면 현금이다`() {
        // 사용자 확정 (2026-12-05): "콜마너는 현금 옆에 0원이라고 써 있으면 후불이야"
        listOf(
            // 금액이 이름표와 다른 줄에 오는 화면
            listOf(
                "요금", "35,000원 (예상 수익금:27,671원)",
                "현금", "0원",
                "입금합계", "합계 : 35,000원", "예상 후불요금 : 35,000원"
            ),
            // 한 줄로 오는 화면
            listOf("요금 35,000원", "현금 0원", "예상 후불요금 : 35,000원"),
            listOf("요금 35,000원", "현금 : 0원", "합계 : 35,000원"),
            listOf("요금 35,000원", "현금 0"),
            // 후불 표시가 아예 없어도 현금 칸이 0원이면 후불이다
            listOf("요금 35,000원", "현금", "0원")
        ).forEach { texts ->
            assertEquals("후불이어야 해요: $texts", PaymentType.CARD, CallScreenParser.detectPayment(texts))
        }
        // 0원보다 큰 금액이 적혀 있으면 현금이다 — `예상 후불요금` 이 함께 있어도 현금이 이긴다
        listOf(
            listOf("요금 35,000원", "현금", "35,000원", "예상 후불요금 : 35,000원"),
            listOf("요금 35,000원", "현금 35,000원"),
            listOf("요금 35,000원", "현금 : 30,000원", "예상 후불요금 : 5,000원"),
            listOf("받을금액", "현금", "29,000원")
        ).forEach { texts ->
            assertEquals("현금이어야 해요: $texts", PaymentType.CASH, CallScreenParser.detectPayment(texts))
        }
    }

    @Test
    fun `v1_0_59 - 콜마너 실기기 상세 화면은 잡은 콜 35,000원 후불로 읽는다`() {
        // 실기기 캡처 2026-12-05 20:16 — 출발지 `상담/분당정자동.젤존타워3` / 도착지 `용인죽전동1154,현인마을이편한세상`
        // `요금 35,000원 (예상 수익금:27,671원)` / `현금 0원` / `입금합계 합계 : 35,000원 · 예상 후불요금 : 35,000원`
        val screen = listOf(
            "고객전화", "상황실",
            "지사명", "청방(청방)",
            "고객명", "전대식/상무",
            "출발지", "청/후)경기 성남시분당구 정자동", "젤존타워3 ㏛청방㏛", "상담/분당정자동.젤존타워3",
            "도착지", "경기 용인시수지구 죽전동 단천상로", "현인마을 이-편한세상(죽전동 1154)", "용인죽전동1154,현인마을이편한세상",
            "출도", "경로거리 : 3.4km", "(예상소요시간 : 10분)",
            "적요", "(2-1)%%2콜/", "[자택]경기용인시수지구단천상로30(죽전동1154,현인마을이편한세상)",
            "요금", "35,000원 (예상 수익금:27,671원)",
            "현금", "0원",
            "입금합계", "합계 : 35,000원", "예상 후불요금 : 35,000원",
            "00분06초가 지나면 배차를 취소할 수 없어요!",
            "고객위치", "출도경로", "길안내",
            "배차 취소", "서 명", "운행 시작"
        )
        val calls = CallScreenParser.parseAll(screen)
        val call = calls.firstOrNull { it.routeLabel.contains("정자동") }
        assertNotNull("콜로 읽지 못했어요: ${calls.joinToString { it.routeLabel }}", call)
        assertEquals(35_000, call!!.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertEquals("현금 0원은 후불이어야 해요: ${call.payment}", PaymentType.CARD, call.payment)
    }

    // ============================================================ v1.0.60
    // 실기기 캡처 (2026-12-05 21:26) — 콜마너 운행 내역: 위에는 방금 잡은 콜(`운행 상태 운행시작 >`),
    // 아래에는 이미 끝난 콜(`운행 상태 운행 종료`)이 함께 보인다. 아래 카드의 `운행 종료` 때문에
    // 화면 전체가 과거 내역 조회로 막혀, 위쪽 살아 있는 콜(보험 적용 전, 꼭 등록해야 하는 콜)을 놓쳤다.

    @Test
    fun `v1_0_60 - 콜마너 새 콜과 끝난 콜이 함께 보이면 위쪽 살아 있는 콜 40,000원 한 건만 잡는다`() {
        val screen = listOf(
            "잔액 : 186,614원",
            "전체", "~", "조회",
            // 위 카드 — 방금 잡은 콜
            "2026-12-05 21:24:42",
            "출발지  상담/분당금곡동.와인플레이분당점",
            "도착지  개포동.개포디에이치퍼스티어",
            "요금    40K",
            "운행 상태  운행시작 >",
            // 아래 카드 — 이미 끝난 콜
            "2026-12-05 20:16:01",
            "출발지  분당정자동.젤존타워3",
            "도착지  용인죽전동1154,현인마을이편한…",
            "요금    35K",
            "운행 상태  운행 종료",
            "더 보기",
            "운행 시작을 눌러야 보험이 적용됩니다",
            "건수", "1",
            "운행요금", "35,000",
            "수수료", "7,000",
            "함께 가기 등록"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("살아 있는 콜 한 건만 잡아야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지는 금곡동.와인플레이분당점이어야 해요: $dump", call.fromPlace.contains("와인플레이분당점"))
        assertTrue("도착지는 개포동.개포디에이치퍼스티어여야 해요: $dump", call.toPlace.contains("개포디에이치퍼스티어"))
        assertEquals("요금은 40,000원이어야 해요(아래 35,000원이 섞였다): $dump", 40_000, call.amount)
        assertEquals("잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
        assertTrue(
            "끝난 콜(분당정자동·죽전동)이 섞였어요: $dump",
            calls.none { it.fromPlace.contains("젤존타워") || it.toPlace.contains("현인마을") }
        )
    }

    @Test
    fun `v1_0_60 - 이름표와 값이 다른 줄로 와도 살아 있는 위 콜만 잡는다`() {
        val screen = listOf(
            "잔액 : 186,614원",
            "전체", "~", "조회",
            "2026-12-05 21:24:42",
            "출발지", "상담/분당금곡동.와인플레이분당점",
            "도착지", "개포동.개포디에이치퍼스티어",
            "요금", "40K",
            "운행 상태", "운행시작 >",
            "2026-12-05 20:16:01",
            "출발지", "분당정자동.젤존타워3",
            "도착지", "용인죽전동1154,현인마을이편한…",
            "요금", "35K",
            "운행 상태", "운행 종료",
            "더 보기",
            "건수", "1",
            "운행요금", "35,000",
            "수수료", "7,000",
            "함께 가기 등록"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지: $dump", call.fromPlace.contains("와인플레이분당점"))
        assertTrue("도착지: $dump", call.toPlace.contains("개포디에이치퍼스티어"))
        assertEquals("요금 40,000: $dump", 40_000, call.amount)
        assertEquals("잡은 콜: $dump", CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_0_60 - 끝난 콜만 있는 조회 화면은 그대로 막는다`() {
        // 다른 카드와 섞이는 경우가 아니면 v1.0.58 규칙 그대로 — 50996 조회 화면은 콜이 아니다
        val screen = listOf(
            "이천농협설봉지점  잔액 : 146,329원",
            "전체", "~", "조회",
            "2026-12-04 21:45:23",
            "출발지  ●정장)논현.서울황태본점(논현로…",
            "도착지  법]용인동천동14",
            "요금    50K",
            "운행 상태  운행 종료",
            "더 보기",
            "건수", "1",
            "운행요금", "50,000",
            "수수료", "10,000",
            "함께 가기 등록"
        )
        assertTrue("조회 화면인데 콜로 읽었어요", CallScreenParser.parseAll(screen).isEmpty())
    }

    // ============================================================ v1.0.62
    // 실기기 캡처 (2026-12-06 00:47 로지D1 `최근 읽은 콜 화면`) — 9줄:
    // `출발지 / 도착지 / 요금 / 오더 / 배차 / 완료 / 즉후/^송도프렌즈스크린 / [0:45]광주시)**광주송정동우림필 / 65`
    // `즉후/^` 꼬리표가 남아 00:45 에 잡은 `송도 → 송정동 65,000원` 과 다른 콜로 읽혔고,
    // 00:50 에 같은 콜이 장부에 한 건 더 등록됐다.

    @Test
    fun `v1_0_62 - 로지 분할 즉후 꼬리표를 떼고 송도프렌즈스크린으로 읽는다`() {
        val screen = listOf(
            "출발지", "도착지", "요금", "오더", "배차", "완료",
            "즉후/^송도프렌즈스크린", "[0:45]광주시)**광주송정동우림필", "65"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("배차 표 행 한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지 칸: $dump", "송도프렌즈스크린", call.fromPlace)
        assertEquals("잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
        assertEquals("요금 칸 65 = 65,000원: $dump", 65_000, call.amount)
        // 장부·목록에 들어가는 짧은 지명은 앞서 잡은 콜과 같은 `송도 → 송정동` 이다
        assertEquals("송도", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("송정동", PlaceNormalizerShort.of(call.toPlace))
    }

    @Test
    fun `v1_0_62 - 상담 신용 꼬리표가 붙은 출발지도 지명만 남는다`() {
        // 콜마너 실시간 배차 상세(2026-12-05 20:16)와 같은 모양 — `상담/분당정자동.젤존타워3`
        listOf("상담/", "즉현/", "신용/").forEach { tag ->
            val calls = CallScreenParser.parseAll(
                listOf(
                    "출발지", tag + "분당정자동.젤존타워3",
                    "도착지", "용인죽전동1154,현인마을이편한세상",
                    "요금", "35K"
                )
            )
            val call = calls.firstOrNull()
            assertNotNull("$tag 표 행을 읽어야 해요: ${calls.map { it.routeLabel }}", call)
            assertEquals("$tag 꼬리표가 남았어요: ${call!!.routeLabel}", "분당정자동.젤존타워3", call.fromPlace)
            assertEquals(35_000, call.amount)
        }
    }

    // ============================================================ v1.0.63
    // 실기기 제보 (2026-12-06 13:06 · 콜마너2 기사용 `com.callmanerdriver2sharp2`) —
    // 오더 목록(대기 콜) 화면의 적요·목록 줄이 `에스원-3D]/... → k/기사즉시... 10,000원` 으로 읽혀
    // `오늘 운행` 에 자동 등록됐다 (1분 뒤 `13:07 광주삼동 → 성복동 50,000원` 실제 배차는 정상).

    @Test
    fun `v1_0_63 - 콜마너 오더 목록의 적요·기사즉시 줄은 출발지 도착지로 읽지 않는다`() {
        // 콜마너 5칸 표(거리·요금·시간·출발지·도착지)의 칸에 적요 메모가 섞여 들어온 화면
        val screen = listOf(
            "위치 : 정자동 파빌리온골프장 잔액 : 120,000원",
            "거리", "요금", "시간", "출발지", "도착지",
            "최신", "5km", "일반 설정",
            "4.2", "후불10K", "에스원-3D]/기사즉시 출발", "20분", "k/기사즉시대기",
            "고객전화", "길안내"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertTrue(
            "적요·기사즉시 줄을 출발지·도착지로 읽었어요: $dump",
            calls.none {
                it.fromPlace.contains("에스원") || it.toPlace.contains("에스원") ||
                    it.fromPlace.contains("기사즉시") || it.toPlace.contains("기사즉시")
            }
        )
        assertTrue("오인식이 잡은 콜로 올라갔어요: $dump", calls.none { it.status == CallStatus.ASSIGNED })
    }

    @Test
    fun `v1_0_63 - 콜마너 적요의 차량 사무실 대괄호 메모는 장소가 아니다`() {
        // 13:08 상세 화면 적요 끝줄 — `[차량]260수5076(차량K8)|[사무실]순화동.에스원빌딩|`
        val screen = listOf(
            "적요",
            "2콜★독촉금지★세미정장必/대기.경유거부금지/",
            "[차량]260수5076(차량K8)|[사무실]순화동.에스원빌딩|"
        )
        assertTrue(
            "적요 메모를 콜로 읽었어요: ${CallScreenParser.parseAll(screen).map { it.routeLabel }}",
            CallScreenParser.parseAll(screen).isEmpty()
        )
        // 같은 글자가 화살표로 이어져도 구간이 아니다
        assertNull(
            CallScreenParser.parse(
                listOf("에스원-3D]/기사즉시 출발 → k/기사즉시대기", "10,000원")
            )
        )
    }

    @Test
    fun `v1_0_63 - 콜마너 13시 08분 실제 배차 상세는 광주삼동에서 성복동으로 읽는다`() {
        // 실기기 `최근 읽은 콜 화면` 원문 (콜마너2 기사용 · 2026-12-06 13:08:24 · 30줄)
        val screen = listOf(
            "고객전화", "상황실", "고객위치", "출도경로", "길안내",
            "배차 취소", "배차 취소, 취소 가능 시간 만료", "서 명", "운행 시작",
            "지사명", "청방(청방)",
            "고객명", "VVIP/김송범/부사장",
            "출발지", "청/후)경기 광주시 삼동 13:50/욕고기가감이다",
            "법인/금연)13:50/광주삼동.욕고기가감이다삼동점",
            "도착지", "경기 용인시수지구 성복동 성복역롯데캐슬클라시엘아파트",
            "용인성복동.성복롯데클라시에",
            "출도", "경로거리 : 26.9km (예상소요시간 : 34분)",
            "적요",
            "2콜★독촉금지★세미정장必/대기.경유거부금지/",
            "주행시핸드폰조작/복장불량/전동휠.킥보드금지/",
            "교통법규위반시/고객클레임접수시/법인배차영구제한합니다./",
            "[차량]260수5076(차량K8)|[사무실]순화동.에스원빌딩|"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("실제 배차 한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지는 광주 삼동이어야 해요: $dump", call.fromPlace.contains("광주") && call.fromPlace.contains("삼동"))
        assertTrue("도착지는 성복동이어야 해요: $dump", call.toPlace.contains("성복동"))
        assertEquals("운행 시작 단추가 보이면 잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, call.status)
        assertTrue(
            "적요 메모가 섞였어요: $dump",
            calls.none { it.fromPlace.contains("에스원") || it.toPlace.contains("에스원") }
        )
    }

    // ============================================================ v1.0.64
    // 실기기 제보 (2026-12-06) — 로지분할 `자배 도착지설정` 창이 `떴던 콜` 로, 티맵 `등록된 차량정보가…`
    // 안내문이 출발지로 들어가 가짜 콜·가짜 운행이 생겼다.

    @Test
    fun `v1_0_64 - 로지 자배 도착지설정 창은 콜이 아니다`() {
        // 캡처 `51316` — 21:04·21:05 `강남/서초,하남/광주/성남, → 자배 도착지설정` (금액 `-`) 이 두 번 쌓였다
        val screen = listOf(
            "로지분할",
            "오더", "배차", "완료",
            "자배 도착지설정",
            "강남/서초,하남/광주/성남,",
            "저장", "취소"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertTrue("자동배차 지역 설정 창을 콜로 읽었어요: $dump", calls.isEmpty())
        assertNull("설정 창에서 콜이 만들어졌어요", CallScreenParser.parse(screen))
    }

    @Test
    fun `v1_0_64 - 자배 도착지설정 글자는 어떤 표기로 와도 출발지 도착지가 아니다`() {
        // 공백·붙여쓰기·`자동배차 지역` 표기가 달라도, 지역 목록과 이어져도 장소가 아니다
        listOf(
            "자배도착지설정", "도착지 설정", "도착지설정", "자배 출발지설정", "자동배차 지역"
        ).forEach { title ->
            val calls = CallScreenParser.parseAll(
                listOf(
                    title,
                    "강남/서초,하남/광주/성남,",
                    "저장", "취소"
                )
            )
            val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
            assertTrue("'$title' 창을 콜로 읽었어요: $dump", calls.isEmpty())
            assertTrue(
                "'$title' 글자가 장소로 들어갔어요: $dump",
                calls.none { it.fromPlace.contains("설정") || it.toPlace.contains("설정") }
            )
        }
    }

    @Test
    fun `v1_0_64 - 설정 창이 떠 있어도 뒤의 진짜 배차는 잃지 않는다`() {
        // 배차 상세 단추(`고객전화`·`길안내`)가 함께 보이는 화면 — 설정 창 글자만 장소에서 뺀다
        val screen = listOf(
            "로지D1",
            "자배 도착지설정",
            "강남/서초,하남/광주/성남,",
            "출발지", "정자동",
            "도착지", "대장동",
            "요금 31,000원",
            "현금",
            "고객전화", "길안내"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("진짜 배차 한 건이어야 해요: $dump", 1, calls.size)
        assertEquals("출발지", "정자동", calls.first().fromPlace)
        assertEquals("도착지", "대장동", calls.first().toPlace)
        assertEquals(31_000, calls.first().amount)
        assertTrue("설정 창 글자가 섞였어요: $dump", calls.none { it.fromPlace.contains("설정") })
    }

    @Test
    fun `v1_0_64 - 티맵 등록된 차량정보가 안내문은 출발지가 아니다`() {
        // 캡처 `51330` 22:39 — `등록된 차량정보가… → 대장동 31,000원` 이 운행 기록에 등록됐다
        val screen = listOf(
            "티맵 대리",
            "등록된 차량정보가…",
            "정자동",
            "대장동",
            "31,000원",
            "현금"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertTrue(
            "차량 안내문이 출발지로 들어갔어요: $dump",
            calls.none { it.fromPlace.contains("차량") || it.fromPlace.contains("등록") }
        )
        // 안내문을 건너뛰고 바로 아래 장소 두 줄을 출발지·도착지로 읽는다
        val call = calls.firstOrNull()
        assertNotNull("실제 주소를 읽지 못했어요: $dump", call)
        assertEquals("출발지", "정자동", call!!.fromPlace)
        assertEquals("도착지", "대장동", call.toPlace)
        assertEquals(31_000, call.amount)
    }

    @Test
    fun `v1_0_64 - 등록된 차량정보 안내문이 화살표로 이어져도 구간이 아니다`() {
        // 글자가 붙어 오거나 `없습니다`·`등록` 이 섞여 와도 장소로 읽지 않는다
        listOf("등록된 차량정보가 없습니다", "등록된차량정보가…", "차량 정보 등록하기").forEach { notice ->
            assertNull(
                "'$notice' 를 콜로 읽었어요",
                CallScreenParser.parse(listOf("$notice → 대장동", "31,000원", "현금"))
            )
        }
    }

    // ============================================================ v1.0.65
    // 사용자 2026-12-07: `"그리고 P자 붙은 건 후불이야"`

    @Test
    fun `v1_0_65 - P 가 붙은 콜은 후불이다`() {
        listOf(
            "실수익 24,000P",        // 티맵콜 하단 — 사용자 사진
            "실수익 24,000P 고객에게 도착알림",
            "30,400 P",              // 카카오T
            "36,000P",               // 쉼표가 붙은 금액 뒤 P (v1.0.65 — 토막 나눔에 걸리던 자리)
            "P", "p", "P)", "[P]", "P/", "P]상도동"
        ).forEach { text ->
            assertEquals("후불이어야 해요: $text", PaymentType.CARD, CallScreenParser.detectPayment(listOf(text)))
        }
    }

    @Test
    fun `v1_0_65 - P 가 있어도 현금 표시가 함께 있으면 현금이 이긴다`() {
        listOf(
            listOf("16,000 / 현금 / P"),
            listOf("현금 24,000P"),
            listOf("P)상도동 → 삼동", "35,000원", "현금"),
            listOf("선불 24,000P")
        ).forEach { texts ->
            assertEquals("현금이어야 해요: $texts", PaymentType.CASH, CallScreenParser.detectPayment(texts))
        }
    }

    @Test
    fun `v1_0_65 - 지갑 포인트·주차장·영문 P 는 결제 표시가 아니다`() {
        listOf(
            listOf("보유 포인트 12,000P", "정자동 → 역삼역"),
            listOf("PICKUP 32P", "정자동 → 역삼역"),
            listOf("P 주차장", "정자동 → 역삼역", "16,000"),
            listOf("출발", "정자동", "도착", "역삼역", "45,000원") // 결제 표시 없음
        ).forEach { texts ->
            assertEquals("현금이어야 해요: $texts", PaymentType.CASH, CallScreenParser.detectPayment(texts))
        }
    }

    @Test
    fun `v1_0_65 - 티맵 실수익 24,000P 화면을 금액 24,000원 후불 콜로 읽는다`() {
        // 사용자 사진 그대로 — 티맵콜 배차 화면. 금액 뒤 `P` 도 금액으로 읽고 결제는 후불이다
        val call = CallScreenParser.parse(
            listOf(
                "출발지로 이동", "콜 취소",
                "티맵콜", "현대 그랜저HG | 32******",
                "고객과의 대화", "받은 메시지가 없습니다.", "대화하기", "전화하기",
                "수원시 영통구 이의동 1308-3", "몽의종삼플랫폼",
                "강남구 논현동 265-10", "BLESS HOME",
                "지도로 위치보기", "셰스등록을 위해 폰 마이터링 중입니다.",
                "실수익 24,000P", "고객에게 도착알림"
            )
        )
        assertNotNull(call)
        assertEquals(24_000, call!!.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_0_65 - 금액 뒤 P 도 금액으로 읽는다`() {
        assertEquals(24_000, CallScreenParser.detectAmount(listOf("실수익 24,000P")))
        assertEquals(24_000, CallScreenParser.detectAmount(listOf("24,000P")))
        assertEquals(24_000, CallScreenParser.detectAmount(listOf("24,000 p")))
        assertEquals(50_000, CallScreenParser.detectAmount(listOf("현금 50,000P")))
    }

    // ============================================================ v1.0.66
    // 실기기 제보 (2026-12-08 캡처 `51508`·`51512`·`51514`·`51520`)
    //  · 카카오T `배정 완료` 화면 아래 안내문 `출발지에 도착하시면 도착완료 해주세요.` 의 `도착하시면` 이
    //    행정구역 `면` 으로 읽혀 `도착하시면 → 정자동 110,000원` 가짜 콜이 같은 후불을 한 건 더 만들었다.
    //  · 콜마너분할 `떴던 콜` 의 정렬 칩 `최신` 이 도착지로 잡혔다.
    //  · 카카오T `공지사항` 창이 콜 화면으로 읽힐 수 있었다.

    /** 실기기 캡처 `51512`/`51484` 그대로 — 제휴콜 배정 완료(카드 | 확정 88,000 P) */
    private val kakaoPartnerCardScreen = listOf(
        "카카오T 대리",
        "제휴콜 배정 완료",
        "배정취소", "메뉴",
        "배정취소 가능 잔여 시간 : 54초",
        "성남시분당구 정자동 느티로 16",
        "젤존타워1(정자동 17-1)",
        "천안시서북구 성거읍천흥리 충남예스고등학교",
        "카드 | 확정", "88,000 P",
        "고객", "상황실", "메모",
        "고객과 만날 장소 길찾기",
        "출발지에 도착하시면 도착완료 해주세요.",
        "밀어서 고객에게 도착알림"
    )

    @Test
    fun `v1_0_66 - 카카오T 제휴콜 배정 완료는 정자동에서 성거읍 88,000P 후불 한 건이다`() {
        val calls = CallScreenParser.parseAll(kakaoPartnerCardScreen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지는 정자동 주소여야 해요: $dump", call.fromPlace.contains("정자동"))
        assertTrue("도착지는 성거읍이어야 해요: $dump", call.toPlace.contains("성거읍"))
        assertEquals("88,000 P 를 읽어야 해요: $dump", 88_000, call.amount)
        assertEquals("카드·P 표시는 후불이에요: $dump", PaymentType.CARD, call.payment)
        assertEquals("배차·운행 중 단추가 보이면 잡은 콜이에요: $dump", CallStatus.ASSIGNED, call.status)
        // 장부 카드에는 동·읍 이름만 — `정자동 → 성거읍`
        assertEquals("정자동", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("성거읍", PlaceNormalizerShort.of(call.toPlace))
    }

    @Test
    fun `v1_0_66 - 도착하시면 도착완료 해주세요 안내문은 어떤 모양으로도 장소가 아니다`() {
        // 캡처 `51508` 의 `20:06 도착하시면 → 정자동 110,000원` 을 만든 줄 그대로
        val variants = listOf(
            listOf("카카오T 대리", "정자동", "출발지에 도착하시면 도착완료 해주세요.", "밀어서 고객에게 도착알림", "110,000원"),
            listOf("도착하시면 → 정자동", "110,000원"),
            listOf("출발지에 도착하시면 ~ 정자동", "110,000원"),
            listOf("출발지에 도착하시면 - 정자동", "110,000원"),
            listOf("출발지에 도착하시면", "정자동", "110,000원"),
            listOf("출발지", "출발지에 도착하시면 도착완료 해주세요.", "도착지", "정자동", "110,000원"),
            listOf("진행 안내", "도착완료 해주세요. → 정자동", "110,000원")
        )
        variants.forEach { screen ->
            val dump = CallScreenParser.parseAll(screen).joinToString { it.routeLabel }
            assertTrue("안내문이 장소가 됐어요: $screen → $dump", CallScreenParser.parseAll(screen).isEmpty())
            assertNull("안내문으로 콜이 만들어졌어요: $screen", CallScreenParser.parse(screen))
        }
    }

    @Test
    fun `v1_0_66 - 실제 행정구역 면 이름은 그대로 읽는다`() {
        // 서술어 `~시면` 을 막아도 `마장면`·`퇴촌면` 같은 진짜 면 이름은 장소다
        val call = CallScreenParser.parse(listOf("로지D1", "마장면 → 갈산동", "45,000원", "배차완료"))
        assertEquals("출발지는 마장면이어야 해요", "마장면", call?.fromPlace)
        assertEquals("갈산동", call?.toPlace)
        val second = CallScreenParser.parse(listOf("로지D1", "경기 광주시 퇴촌면 → 삼동", "32,000원", "배차완료"))
        assertTrue("퇴촌면을 읽어야 해요", second!!.fromPlace.contains("퇴촌면"))
    }

    @Test
    fun `v1_0_66 - 카카오T 현금 확정은 현금이고 수익 23,200 이 요금을 덮지 않는다`() {
        // 캡처 `51514` — `현금 | 확정 29,000원` 아래 보조 숫자 `수익 23,200`
        val screen = listOf(
            "카카오T 대리",
            "야탑동",
            "운동생활PT 분당야탑점",
            "경기 용인 수지구 성복동",
            "성동마을엘지빌리지1차아파트",
            "현금 | 확정", "29,000원", "수익 23,200",
            "고객과 통화", "고객과 메시지",
            "고객과 만날 장소 길찾기",
            "고객에게 위치정보가 공유됩니다.",
            "밀어서 고객에게 도착알림"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지는 야탑동이어야 해요: $dump", "야탑동", call.fromPlace)
        assertTrue("도착지는 성복동이어야 해요: $dump", call.toPlace.contains("성복동"))
        assertEquals("보조 수익(23,200)이 아니라 현금 29,000원이 요금이에요: $dump", 29_000, call.amount)
        assertEquals("현금 표시는 현금이에요: $dump", PaymentType.CASH, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
        // `수익 23,200` 은 요금으로 쓰지 않는다
        assertEquals(29_000, CallScreenParser.detectAmount(listOf("현금 | 확정", "29,000원", "수익 23,200")))
    }

    /** 실기기 캡처 `51520` 그대로 — 콜마너 배차 상세(요금 40,000원 · 현금 0원) */
    private fun callmanerDetailScreen(cashLine: List<String>) = listOf(
        "콜마너",
        "지사명", "청방(청방)",
        "고객명", "VIP/조용철/대표",
        "출발지",
        "성/후)경기 성남시분당구 금곡동",
        "외인플레이 ㈜청방㈜",
        "상담/분당금곡동.와인플레이분당점",
        "도착지",
        "서울 강남구 개포동",
        "디에이치퍼스티어아이파크",
        "개포동.개포디에이치퍼스티어",
        "출도",
        "경로거리 : 13.3km (예상소요시간 : 17분)",
        "적요",
        "(4-4)++4콜/★안전운행★안전운행",
        "[자택]분당이매동.동부코오롱 @501동604호]이매동121|",
        "[회사]신대방동.농심본사",
        "요금",
        "40,000원 (예상 수익금:31,624원)",
        "현금"
    ) + cashLine + listOf(
        "입금합계",
        "합계 : 40,000원",
        "예상 후불요금 : 40,000원",
        "배차 취소", "서 명", "운행 시작"
    )

    @Test
    fun `v1_0_66 - 콜마너 배차 상세는 현금 0원이면 후불이고 적요가 섞이지 않는다`() {
        val calls = CallScreenParser.parseAll(callmanerDetailScreen(listOf("0원")))
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지는 금곡동이어야 해요: $dump", call.fromPlace.contains("금곡동"))
        assertTrue("도착지는 개포동이어야 해요: $dump", call.toPlace.contains("개포동"))
        assertEquals("요금은 40,000원이어야 해요 (예상 수익금 31,624 아님): $dump", 40_000, call.amount)
        assertEquals("현금 0원은 후불이에요: $dump", PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertTrue(
            "적요 메모가 구간에 섞였어요: $dump",
            calls.none { it.fromPlace.contains("자택") || it.toPlace.contains("회사") || it.toPlace.contains("이매동") }
        )
    }

    @Test
    fun `v1_0_66 - 콜마너 배차 상세도 현금에 금액이 있으면 현금이다`() {
        listOf(listOf("10,000원"), listOf("40,000원")).forEach { cashLine ->
            val calls = CallScreenParser.parseAll(callmanerDetailScreen(cashLine))
            val dump = calls.joinToString { "${it.routeLabel}=${it.amount}/${it.payment}" }
            assertEquals("한 건이어야 해요: $dump", 1, calls.size)
            assertEquals("현금이어야 해요: $cashLine → $dump", PaymentType.CASH, calls.first().payment)
            assertEquals("요금은 40,000원이어야 해요: $dump", 40_000, calls.first().amount)
        }
    }

    @Test
    fun `v1_0_66 - 콜마너분할 정렬 칩 최신은 도착지가 아니다`() {
        // 캡처 `51508` — `04:04 평택고덕국제6로 → 최신 40,000원`
        val screen = listOf(
            "콜마너분할",
            "떴던 콜",
            "정렬", "최신", "3건", "전체",
            "04:04 평택고덕국제6로 → 최신", "40,000",
            "04:04 정자동 → 보정동", "24,000"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { it.routeLabel }
        assertTrue("`최신` 이 도착지로 잡혔어요: $dump", calls.none { it.toPlace.contains("최신") || it.fromPlace.contains("최신") })
        // 진짜 구간은 그대로 읽는다
        assertTrue("정자동 → 보정동은 남아야 해요: $dump", calls.any { it.fromPlace.contains("정자동") && it.toPlace.contains("보정동") })
    }

    @Test
    fun `v1_0_66 - 카카오T 공지사항 창은 콜이 아니다`() {
        val screens = listOf(
            listOf(
                "카카오T 대리", "공지사항", "카카오 T 대리팀입니다", "연말 이벤트 진행 안내",
                "안녕하세요. 카카오 T 대리팀입니다.",
                "12월 1일 → 12월 31일", "50,000원 상당 혜택", "확인"
            ),
            listOf("카카오T 대리", "공지 사항", "연말 이벤트 진행 안내", "자세히 보기", "닫기")
        )
        screens.forEach { screen ->
            val dump = CallScreenParser.parseAll(screen).joinToString { it.routeLabel }
            assertTrue("공지사항 창을 콜로 읽었어요: $screen → $dump", CallScreenParser.parseAll(screen).isEmpty())
            assertNull("공지사항에서 콜이 만들어졌어요", CallScreenParser.parse(screen))
        }
    }

    @Test
    fun `v1_0_66 - 공지 글자가 콜 카드와 함께 보이면 그 콜은 잃지 않는다`() {
        val call = CallScreenParser.parse(
            listOf("카카오T 대리", "공지사항", "출발", "정자동", "도착", "역삼역", "예상요금 45,000원", "카드 | 확정")
        )
        assertNotNull("배차 카드가 함께 보이면 콜을 읽어야 해요", call)
        assertEquals("정자동", call!!.fromPlace)
        assertEquals("역삼역", call.toPlace)
        assertEquals(45_000, call.amount)
    }

    @Test
    fun `v1_0_68 - 경유콜 출발지의 경 와 등급 배지를 떼고 지명만 읽는다`() {
        // 실기기 캡처 `51653` — `01:45 경)석촌동[노랑… → 안산원시동 65,000원`
        val call = CallScreenParser.parse(
            listOf("로지D1", "오더", "경)석촌동[노랑… → 안산원시동", "65,000원", "수락", "거절")
        )
        assertNotNull("경유콜을 읽지 못했어요", call)
        assertEquals("석촌동", call!!.fromPlace)
        assertEquals("안산원시동", call.toPlace)
        assertEquals(65_000, call.amount)
    }

    @Test
    fun `v1_0_68 - 위젯 클래스 이름 줄은 콜 화면 글자가 아니다`() {
        // 실기기 캡처 `51655` — 로지D3 `상세배차정보` 를 읽으면 `TextView` 가 14줄 연속으로 들어왔다
        val screen = listOf(
            "로지D3", "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소",
            "생신", "닫기", "운행 시작", "16분 58초 남음"
        ) + List(14) { "TextView" } + listOf("석촌동 → 안산원시동", "65,000원")
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { it.routeLabel }
        assertTrue("TextView 가 장소로 들어갔어요: $dump", calls.none { it.fromPlace.contains("TextView") || it.toPlace.contains("TextView") })
        assertTrue(
            "TextView 14줄이 끼어도 진짜 구간은 읽어야 해요: $dump",
            calls.any { it.fromPlace.contains("석촌동") && it.toPlace.contains("안산원시동") && it.amount == 65_000 }
        )
    }

    @Test
    fun `v1_0_68 - 위젯 클래스 이름만 있는 줄을 알아본다`() {
        listOf(
            "TextView", "android.widget.TextView", "ImageView", "button", "android.view.View",
            "TextView{1a2b3 c4d5}", "androidx.recyclerview.widget.RecyclerView"
        ).forEach { text -> assertTrue("클래스 이름을 못 알아봤어요: $text", CallPrograms.isViewClassName(text)) }
        listOf("정자동", "주소 보기", "Text", "텍스트뷰", "오더", "")
            .forEach { text -> assertTrue("사람 글자를 클래스 이름으로 봤어요: $text", !CallPrograms.isViewClassName(text)) }
    }

    // ============================================================ v1.0.69
    // 실기기 제보 2026-12-09 01:00 (`51643` · `51670`) — 콜마너 배차 상세가 `현금 0원` ·
    // `예상 후불요금 : 35,000원` 인데 `오늘` 카드에 `삼평동 → 신천동 35,000원 (콜마너 · 현금)` 으로 들어갔다.

    /** 캡처 `51643` 의 콜마너 배차 상세 화면 — 실제로 읽힌 순서대로 */
    private val callmanerDetail51643 = listOf(
        "지사명", "청방(청방)",
        "고객전화", "상황실",
        "고객명", "송태정/상무",
        "출발지", "청/후)경기 성남시분당구 삼평동", "H스퀘어N동 ㏛청방㏛", "분당삼평동.H스퀘어N동",
        "도착지", "서울 송파구 신천동 더샵스타리버아파트 101동", "신천동.더샵스타리버101동",
        "출도", "경로거리 : 20.6km", "(예상소요시간 : 22분)",
        "적요", "/[자택: 송파구 올림픽로 35길 93 (더샵스타리버) 101동][차량:232버 7162]",
        "요금", "35,000원 (예상 수익금:27,671원)",
        "현금", "0원",
        "입금합계", "합계 : 35,000원", "예상 후불요금 : 35,000원",
        "고객위치", "출도경로", "길안내",
        "배차 취소", "서 명", "운행 시작"
    )

    @Test
    fun `v1_0_69 - 콜마너 51643 화면을 그대로 읽으면 35,000원 후불이다`() {
        val calls = CallScreenParser.parseAll(callmanerDetail51643)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("콜 한 건으로 읽어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("삼평동", PlaceNormalizerShort.of(call.fromPlace))
        assertEquals("신천동", PlaceNormalizerShort.of(call.toPlace))
        assertEquals(35_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertEquals("현금 0원 · 예상 후불요금 35,000원은 후불이어야 해요: $dump", PaymentType.CARD, call.payment)
        assertTrue("결제 표시를 읽었어야 해요: $dump", call.paymentKnown)
    }

    @Test
    fun `v1_0_69 - 현금과 0원 사이에 TextView·공백이 끼어도 후불이다`() {
        listOf(
            // 위젯 이름이 두 줄 끼고 금액이 오는 경우 (v1.0.68 의 `TextView` 더미 줄)
            listOf("요금", "35,000원 (예상 수익금:27,671원)", "현금", "TextView", "TextView", "0원", "입금합계", "예상 후불요금 : 35,000원"),
            // 빈 줄·공백만 있는 줄이 끼는 경우
            listOf("요금", "35,000원", "현금", "", "   ", "0 원", "예상 후불요금 : 35,000원"),
            // `현금` · `입금합계` 이름표가 먼저 오고 값이 뒤에 몰려 오는 표
            listOf("요금", "현금", "입금합계", "35,000원", "0원", "합계 : 35,000원", "예상 후불요금 : 35,000원"),
            // 한 줄로 오는 경우 그대로
            listOf("요금 35,000원", "현금 0원", "예상 후불요금 : 35,000원")
        ).forEach { texts ->
            assertEquals("후불이어야 해요: $texts", PaymentType.CARD, CallScreenParser.detectPayment(texts))
        }
    }

    @Test
    fun `v1_0_69 - 청 방 후 표시는 후불이다`() {
        listOf(
            "청/후)경기 성남시분당구 삼평동",
            "성/후)경기 성남시분당구 금곡동",
            "청/후)분당삼평동.H스퀘어N동"
        ).forEach { text ->
            assertEquals("후불이어야 해요: $text", PaymentType.CARD, CallScreenParser.detectPayment(listOf(text)))
        }
        // `청/현)` 처럼 현금 표시가 붙은 콜은 현금이다
        assertEquals(PaymentType.CASH, CallScreenParser.detectPayment(listOf("청/현)경기 성남시분당구 삼평동")))
    }

    @Test
    fun `v1_0_69 - 현금 칸에 금액이 적혀 있으면 예상 후불요금이 있어도 현금이다`() {
        listOf(
            listOf("요금 35,000원", "현금", "35,000원", "예상 후불요금 : 35,000원"),
            listOf("현금 : 30,000원", "예상 후불요금 : 5,000원"),
            listOf("청/후)성남시분당구 삼평동", "현금", "29,000원") // 현금 칸 금액이 이긴다
        ).forEach { texts ->
            assertEquals("현금이어야 해요: $texts", PaymentType.CASH, CallScreenParser.detectPayment(texts))
        }
        // `예상 후불요금 : 0원` 은 후불 표시가 아니다 — 금액을 못 읽은 현금 칸은 지금까지처럼 현금
        assertEquals(
            PaymentType.CASH,
            CallScreenParser.detectPayment(listOf("현금", "입금합계", "예상 후불요금 : 0원"))
        )
    }

    @Test
    fun `v1_0_69 - 결제 칸이 없는 화면은 표시가 없었다고 알려 준다`() {
        val none = CallScreenParser.readPayment(listOf("정자동 → 역삼역", "16,000"))
        assertEquals(PaymentType.CASH, none.type)
        assertTrue("결제 표시가 없는데 표시가 있었다고 해요", !none.marked)
        listOf(
            listOf("현금 0원"),
            listOf("후불40K"),
            listOf("청/후)경기 성남시분당구 삼평동"),
            listOf("현금", "35,000원")
        ).forEach { texts ->
            assertTrue("결제 표시를 못 봤어요: $texts", CallScreenParser.readPayment(texts).marked)
        }
    }

    // ---------------------------------------------------------------- v1.0.70

    @Test
    fun `v1_0_70 - 같은 구간이라도 접수 시각과 요금이 다르면 두 콜로 모두 모은다`() {
        // 오더 목록에 같은 구간 콜이 두 건 떴다 — 예전에는 `from == from && to == to` 만 보고
        // 두 번째 카드를 버렸다 (금액·시각 단서를 보지 않았다)
        val screen = listOf(
            "로지D1", "오더",
            "[20:20] 정자동 → 역삼역", "45,000원", "수락", "거절",
            "[20:40] 정자동 → 역삼역", "55,000원", "수락", "거절"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals("같은 구간 두 콜이 한 건으로 합쳐졌어요", 2, calls.size)
        assertEquals(setOf(45_000, 55_000), calls.map { it.amount }.toSet())
        assertTrue("두 건 모두 같은 구간이어야 해요", calls.all { it.fromPlace == "정자동" && it.toPlace == "역삼역" })
    }

    @Test
    fun `v1_0_70 - 시각이 같아도 요금이 다르면 다른 콜이다`() {
        val screen = listOf(
            "로지D1", "오더",
            "정자동 → 역삼역", "45,000원", "수락",
            "정자동 ▶ 역삼역", "55,000원", "수락"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals("요금이 다른 같은 구간 콜이 한 건으로 합쳐졌어요", 2, calls.size)
        assertEquals(setOf(45_000, 55_000), calls.map { it.amount }.toSet())
    }

    @Test
    fun `v1_0_70 - 같은 콜이 두 줄로 보이면(같은 요금) 지금까지처럼 한 건이다`() {
        // 팝업과 목록이 같은 콜을 다시 그리는 화면 — 요금·시각 단서가 같으면 한 건이어야 한다
        val screen = listOf(
            "로지D1", "오더",
            "정자동 → 역삼역", "45,000원", "수락",
            "정자동 ▶ 역삼역", "45,000원", "수락"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals("같은 콜이 두 건으로 늘었어요", 1, calls.size)
        assertEquals(45_000, calls.first().amount)
    }

    @Test
    fun `v1_0_70 - 경유 배지는 잘리기 전 원문으로 미리 판정한다`() {
        // 실기기 로지 오더 목록 — `경)석촌동[노랑… → 안산원시동 65,000원`
        val call = CallScreenParser.parse(
            listOf("로지D1", "오더", "경)석촌동[노랑... → 안산원시동", "65,000원", "수락", "거절")
        )
        assertNotNull(call)
        assertTrue("경유 배지를 못 봤어요", call!!.hasViaBadge)
        assertEquals("석촌동", call.fromPlace)

        // 배지가 없는 보통 콜은 false
        val plain = CallScreenParser.parse(listOf("로지D1", "정자동 → 역삼역", "45,000원", "수락"))
        assertFalse("경유콜이 아닌데 배지가 있다고 해요", plain!!.hasViaBadge)
    }

    @Test
    fun `v1_0_70 - 경유 배지가 300자 밖에 있어도 hasViaBadge 에는 남는다`() {
        // 카드 창(window) 안이라도 300자를 넘기면 `snippet` 에서는 배지가 잘려 나간다
        // 창은 구간 줄 위로 3줄·아래로 5줄이다 — 그 안에서 300자를 넘기도록 긴 줄을 둘다
        val filler = List(3) { i -> "고객 안내 ${i}번 " + "가".repeat(110) }
        val screen = listOf("로지D1") + listOf("정자동 → 역삼역", "45,000원") + filler +
            listOf("경)수내역 경유")
        val call = CallScreenParser.parse(screen)
        assertNotNull(call)
        assertTrue("잘린 원문 밖의 경유 배지를 놓쳤어요", call!!.hasViaBadge)
        assertFalse(
            "이 테스트는 snippet 이 잘리는 상황을 만든다: ${call.snippet}",
            com.youngsu.daeriledger.data.PlaceNormalizer.hasViaBadge(call.snippet)
        )
    }

    @Test
    fun `v1_0_70 - 현금 이름표만 있는 줄보다 다른 위치의 후불 표시가 이긴다`() {
        // 화면 어딘가에 `현금` 글자만 있고 금액은 못 읽었지만, 다른 칸에 `후불`·`카드`·`법인` 이 분명히 있다
        listOf(
            listOf("요금 35,000원", "현금", "후불 35,000원"),
            listOf("현금", "카드"),
            listOf("현금", "법인"),
            listOf("받을금액", "현금", "결제방식", "카드결제")
        ).forEach { texts ->
            assertEquals("후불이어야 해요: $texts", PaymentType.CARD, CallScreenParser.detectPayment(texts))
        }
        // 같은 줄에 붙은 결제 칸은 지금까지처럼 현금이 이긴다
        listOf(
            listOf("카/ 현금"),
            listOf("카) 계좌"),
            listOf("16,000 / 현금 / 콜카드 설정")
        ).forEach { texts ->
            assertEquals("현금이어야 해요: $texts", PaymentType.CASH, CallScreenParser.detectPayment(texts))
        }
        // 현금 칸 금액을 읽었거나 `현금 0원` 이면 지금까지 규칙 그대로다
        assertEquals(
            PaymentType.CASH,
            CallScreenParser.detectPayment(listOf("현금 35,000원", "후불 35,000원"))
        )
        assertEquals(
            PaymentType.CARD,
            CallScreenParser.detectPayment(listOf("현금 0원", "카드"))
        )
    }

    // 실기기 제보 (2026-12-09 12:55 · 콜마너분할 `com.jway.partition`) —
    //  앱의 이벤트·프로모션 문구가 `12:55 운행 완료 자동 입력 60,000원` 으로 장부에 등록됐다.
    @Test
    fun `v1_0_72 - 콜마너분할 이벤트 문구는 출발지 도착지로 읽지 않는다`() {
        val screen = listOf(
            "12:55", "운행 완료",
            "3콜 타주실 거죠 → 4콜은 더 좋아요",
            "60,000원"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertTrue(
            "이벤트 문구가 콜로 잡혔어요: ${calls.map { "${it.fromPlace} → ${it.toPlace} ${it.amount}" }}",
            calls.isEmpty()
        )
    }

    @Test
    fun `v1_0_72 - 이벤트 문구가 섞인 화면에서도 진짜 콜은 남는다`() {
        val screen = listOf(
            "콜마너분할", "3콜 타주실 거죠", "4콜은 더 좋아요", "60,000원",
            "야탑동 → 금천시흥동", "35,000원"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals("진짜 콜 한 건만 남아야 해요: ${calls.map { it.fromPlace }}", 1, calls.size)
        assertEquals("야탑동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[0].fromPlace))
        assertEquals(35_000, calls[0].amount)
    }

    // 실기기 `최근 읽은 콜 화면` 원문 (콜마너분할 · 2026-12-09 12:56:30 · 30줄)
    //  ※ 장소 칸의 예약 날짜는 `오늘·어제`만 예약콜로 인정된다(`CallScreenParser.reservedOnOtherDay`) —
    //    촬영일 고정 문자열(`12/11`)을 그대로 두면 그날이 지나는 순간 테스트가 깨지므로 어제·오늘로 만든다.
    @Test
    fun `v1_0_72 - 콜마너분할 현금35K 50K 콜 두 건을 최근 읽은 콜 원문에서 읽는다`() {
        val today = java.time.LocalDate.now()
        val yesterday = today.minusDays(1)
        val weekdays = arrayOf("월", "화", "수", "목", "금", "토", "일")
        fun stamp(day: java.time.LocalDate, mark: String) =
            "%02d/%02d(%s)".format(day.monthValue, day.dayOfMonth, weekdays[day.dayOfWeek.value - 1]) + mark
        val screen = listOf(
            "위치 : 정자동 신한은행(신한PWM분당센터지점) 잔액 :", "28,500원",
            "위치 : 정자동 신한은행(신한PWM분당센터지점) 잔액 :", "28,500원",
            "거리", "요금", "시간", "출발지", "도착지", "예약콜",
            "거리", "요금", "시간", "출발지", "도착지", "예약콜",
            "최신", "5km", "일반 설정",
            "4.9", "현금35K", "야탑동맛고을공영주차장지하3층", "28분", "(금천구)금천시흥동벽산5단지",
            "5.7", "현금50K", stamp(yesterday, "10:00)11일10시출/신차/보정동381-1 .후퍼옵틱보정스타벅스점"), "76분",
            "(양주시)톨포]양주백석읍부흥로992. 마들창호",
            "18", "현금50K", stamp(today, "09:00)10일9시출발/!]용인고림로22")
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals(
            "완전한 콜 두 건이어야 해요: ${calls.map { "${it.fromPlace} → ${it.toPlace} ${it.amount}" }}",
            2, calls.size
        )
        assertEquals(35_000, calls[0].amount)
        assertEquals("야탑동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[0].fromPlace))
        assertEquals("금천시흥동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[0].toPlace))
        assertEquals(50_000, calls[1].amount)
        assertEquals("보정동", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[1].fromPlace))
        assertEquals("백석읍", com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(calls[1].toPlace))
        // 두 건 모두 `떴던 콜` · 현금 콜이다
        assertEquals(CallStatus.DROPPED, calls[0].status)
        assertEquals(CallStatus.DROPPED, calls[1].status)
        assertEquals(PaymentType.CASH, calls[0].payment)
        assertEquals(PaymentType.CASH, calls[1].payment)
        // 상단 잔액 28,500원은 요금이 아니다
        assertTrue(calls.none { it.amount == 28_500 })
    }

    @Test
    fun `v1_0_73 - 로지 과거오더 수입 조회 화면은 잡은 콜도 떴던 콜도 아니다`() {
        // 실기기 2026-12-09 캡처 그대로 — `출발지 | 도착지 | 요금` 이 표 머리에 있어 배차 표로 읽혔다
        val screen = listOf(
            "로지", "일별수입", "월별수입", "입출금내역", "과거오더",
            "2026-12-02", "2026-12-09", "검색",
            "날짜", "배차", "완료", "출발지", "도착지", "요금", "적요",
            "12-03", "03:20", "03:46", "분당정자동젤", "백현동양평해", "20-", "현금",
            "상황실명", "전화번호", "오더번호", "전화", "닫기"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertTrue(
            "과거 운행 기록이 오늘 콜로 들어왔어요: ${calls.map { "${it.routeLabel} ${it.amount} ${it.status}" }}",
            calls.isEmpty()
        )
        assertNull(CallScreenParser.parse(screen))
        // 탭 이름이 안 읽혀도 표 머리에 `날짜` 칸이 있으면 과거 조회 화면이다
        val headOnly = listOf(
            "날짜", "배차", "완료", "출발지", "도착지", "요금", "적요",
            "12-03", "03:20", "03:46", "분당정자동젤", "백현동양평해", "20-", "현금"
        )
        assertTrue("날짜 칸이 있는 표는 과거 기록이에요", CallScreenParser.parseAll(headOnly).isEmpty())
    }

    @Test
    fun `v1_0_73 - 날짜 칸이 붙은 배차 표 행은 잡은 콜로 올리지 않는다`() {
        // 탭·표 머리가 온전히 읽히지 않은 순간에도 날짜 칸(`12-03`)이 보이면 오늘 콜이 아니다
        val screen = listOf(
            "로지분할", "오더", "배차", "완료",
            "출발지", "도착지", "요금",
            "12-03", "03:20", "03:46", "분당정자동젤", "백현동양평해", "20-"
        )
        assertTrue(
            "과거 행이 잡은 콜이 됐어요",
            CallScreenParser.parseAll(screen).none { it.status.isDriven }
        )
        // 예약 콜의 `12/11(금)10:00)` 처럼 장소 칸에 붙은 날짜는 그대로 읽는다
        //  ※ 날짜는 `어제`로 만든다 — 오늘·어제가 아니면 예약콜로 보지 않는 규칙이 있어 고정 날짜는 하루만 유효하다
        val yesterday = java.time.LocalDate.now().minusDays(1)
        val weekdays = arrayOf("월", "화", "수", "목", "금", "토", "일")
        val stamp = "%02d/%02d(%s)".format(
            yesterday.monthValue, yesterday.dayOfMonth, weekdays[yesterday.dayOfWeek.value - 1]
        )
        val reserved = CallScreenParser.parse(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "=역북동명돈", "[2:53]${stamp}10:00)11일10시출/남사읍완장리이편한세", "40"
            )
        )
        assertEquals("역북동명돈", reserved?.fromPlace)
        assertEquals(CallStatus.ASSIGNED, reserved?.status)
    }

    @Test
    fun `v1_0_73 - 로지D2 시간 과금 칸은 콜이 아니다`() {
        // 실기기 2026-12-09 18:02 `떴던 콜` 목록: `시간 → 과금` (로지D2 · 대리 · 금액 `-`)
        val screen = listOf("로지D2", "대리", "18:02", "떴던 콜", "시간 → 과금", "-")
        val calls = CallScreenParser.parseAll(screen)
        assertTrue(
            "표 칸 이름이 콜로 잡혔어요: ${calls.map { it.routeLabel }}",
            calls.isEmpty()
        )
        // 한쪽만 와도 장소가 아니다
        assertNull(CallScreenParser.parse(listOf("로지D2", "시간 → 정자동", "-")))
        assertNull(CallScreenParser.parse(listOf("로지D2", "정자동 → 과금", "-")))
        // 표 머리로 와도 그대로 잡히지 않는다
        assertTrue(CallScreenParser.parseAll(listOf("시간", "출발지", "과금", "도착지", "25,000원")).isEmpty())
    }

    private object PlaceNormalizerShort {
        fun of(place: String): String = com.youngsu.daeriledger.data.PlaceNormalizer.shortArea(place)
    }

    // ============================================================
    // v1.0.73 — 로지 `오더` 목록의 떴던 콜이 `잡은 콜` 로 올라가던 구멍
    // ============================================================

    /** 실기기 2026-12-09 14:48 제보 — 타지 않은 로지 오더 `분당정자동젤… → 백현동양평해… 20` 이 자동 입력됨 */
    @Test
    fun `v1_0_73 - 표 머리 없이 시각 배지만 있는 로지 오더 목록은 잡은 콜로 올리지 않는다`() {
        // `거리` 머리·`탐색`·`자동배차` 가 가려진 순간, `[14:48]` 배지만 보고 배차 표로 올려 버렸다
        val screen = listOf(
            "로지분할", "정산", "메뉴", "환경설정", "빠른설정",
            "오더", "배차", "완료",
            "[14:48]분당정자동젤[젤라떼리아]",
            "백현동양평해[양평해장국]",
            "20"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertTrue(
            "타지 않은 오더가 잡은 콜이 됐어요: ${calls.map { "${it.routeLabel} ${it.amount} ${it.status}" }}",
            calls.none { it.status.isDriven }
        )
        val call = CallScreenParser.parse(screen)
        assertTrue(
            "시각 배지만 있는 화면은 잡은 콜이면 안 돼요: ${call?.status}",
            call == null || call.status == CallStatus.DROPPED
        )
    }

    @Test
    fun `v1_0_73 - 시각 배지가 붙어도 명확한 배차 기호가 없으면 배차 표로 읽지 않는다`() {
        // 앞 기호는 `▶`·`▸` 만 배차 표시다 — `[23:10]` 은 떴던 콜에도 붙는다
        val dropped = listOf(
            "로지분할", "오더", "배차", "완료",
            "[23:10]정자동파빌리온", "[23:20]역삼역2번출구", "25"
        )
        assertTrue(
            "잡은 콜로 올라갔어요",
            CallScreenParser.parseAll(dropped).none { it.status.isDriven }
        )
        // 배차 기호가 있으면 머리 없이도 그대로 표 행이다 (v1.0.42 규칙 유지)
        val assigned = CallScreenParser.parse(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "▶역북동명돈", "[2:53]남사읍완장리이편한세", "40"
            )
        )
        assertEquals("역북동명돈", assigned?.fromPlace)
        assertEquals(40_000, assigned?.amount)
        assertEquals(CallStatus.ASSIGNED, assigned?.status)
    }

    @Test
    fun `v1_0_73 - 배차 표 행이라도 대기 오더 글자가 함께 보이면 떴던 콜로 내린다`() {
        // 표 머리가 있어도 같은 화면에 `수락` 단추가 있으면 잡지 않은 오더다 (tableStatus 방어)
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지분할", "오더", "배차", "완료",
                "출발지", "도착지", "요금",
                "=역북동명돈", "[2:53]남사읍완장리이편한세", "40",
                "수락"
            )
        )
        assertEquals(1, calls.size)
        assertEquals("역북동명돈", calls.first().fromPlace)
        assertEquals(CallStatus.DROPPED, calls.first().status)
    }

    // ============================================================
    // v1.0.74 — 콜마너 배차 화면의 `경로거리`(거리 이름표)와 `50K`(요금 표기)가 도착지로 들어가던 문제
    // 실기기 2026-12-09 21:15·21:16: `청담동 → 경로거리` · `청담동 → 50K` 가짜 콜 두 건 (각 50,000원)
    // ============================================================

    @Test
    fun `v1_0_74 - 콜마너 경로거리 줄은 도착지가 아니다`() {
        // 배차 상세에서 도착지 칸 값이 비어 있고 그 아래 거리 이름표 줄이 올라온 모양
        val screen = listOf(
            "콜마너", "고객전화", "상황실",
            "출발지", "청담동105-4",
            "도착지", "경로거리 : 20.6km",
            "요금", "50,000원",
            "현금", "0원",
            "출도", "(예상소요시간 : 22분)",
            "운행 상태  운행시작 >", "배차 취소"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.amount}" }
        assertTrue(
            "경로거리가 도착지로 들어갔어요: $dump",
            calls.none { it.toPlace.contains("경로거리") || it.fromPlace.contains("경로거리") }
        )
        // 진짜 도착지가 화면에 없으니 콜 자체를 만들지 않는다
        assertTrue("가짜 콜이 만들어졌어요: $dump", calls.isEmpty())
        // 화살표 한 줄로 와도 같다
        assertNull(
            CallScreenParser.parse(listOf("콜마너", "청담동 → 경로거리", "50,000원", "운행 중"))
        )
        listOf("경로 거리 : 20.6km", "경로거리", "경로 거리").forEach { line ->
            assertNull("$line 은 장소가 아니에요", CallScreenParser.parse(listOf("청담동 → $line", "50,000원")))
        }
    }

    @Test
    fun `v1_0_74 - 50K 같은 요금 표기는 도착지가 아니다`() {
        // 배차 상세에서 도착지 칸 값 대신 요금 배지 `50K` 가 올라온 모양
        val screen = listOf(
            "콜마너", "고객전화", "상황실",
            "출발지", "청담동105-4",
            "도착지", "50K",
            "요금", "50,000원",
            "현금", "0원",
            "출도", "경로거리 : 20.6km",
            "운행 상태  운행시작 >", "배차 취소"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.amount}" }
        assertTrue("50K 가 도착지로 들어갔어요: $dump", calls.none { it.toPlace == "50K" })
        assertTrue("가짜 콜이 만들어졌어요: $dump", calls.isEmpty())
        // 화살표·이름표 어느 모양으로 와도 요금 표기는 장소가 아니다
        listOf("50K", "35K", "4.5K", "50k", "현금50K", "후불35K", "카드50K", "선불35K").forEach { token ->
            assertNull(
                "$token 은 장소가 아니에요",
                CallScreenParser.parse(listOf("청담동105-4 → $token", "50,000원", "운행 중"))
            )
        }
        // 장소로는 막아도 **금액으로 읽기는 그대로**다
        assertEquals(50_000, CallScreenParser.detectAmount(listOf("50K")))
        assertEquals(35_000, CallScreenParser.detectAmount(listOf("요금 35K")))
    }

    @Test
    fun `v1_0_74 - 콜마너 상세의 진짜 도착지와 50K 요금은 그대로 읽는다`() {
        // 막는 것은 `경로거리`·`50K` 뿐 — 진짜 도착지가 있으면 한 건으로 그대로 잡는다
        val screen = listOf(
            "콜마너", "고객전화", "상황실",
            "출발지", "청담동105-4",
            "도착지", "서울 강남구 역삼동",
            "출도", "경로거리 : 20.6km (예상소요시간 : 22분)",
            "요금", "50K",
            "현금", "0원",
            "입금합계", "합계 : 50,000원", "예상 후불요금 : 50,000원",
            "배차 취소", "서 명", "운행 시작"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("청담동105-4", call.fromPlace)
        assertEquals("서울 강남구 역삼동", call.toPlace)
        assertEquals("50K 는 50,000원이어야 해요: $dump", 50_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    // ============================================================ v1.1.3 — 가짜 0원 콜 차단
    // 실기기 제보 2026-12-12 17:07 (`52594`) — 하루 리포트에 0원 콜 두 건이 끼었다.
    //  · `PM 09: → AM 08:00 메시지 수신` (로지, 17:07) — 로지의 야간 메시지 수신 안내 문구
    //  · `가남읍 → 금당리천우한우가실분` (콜마너, 17:00) — 오더 목록의 대기 콜

    @Test
    fun `v1_1_3 - 로지 메시지 수신 안내 문구는 0원 콜이 아니다`() {
        // 제보 화면 그대로 — 야간 메시지 수신 설정 안내가 `PM 09: → AM 08:00 메시지 수신` 으로 읽혔다
        val reported = listOf("로지D1", "배차", "PM 09: → AM 08:00 메시지 수신", "0원", "운행 중")
        assertTrue(
            "메시지 수신 안내를 콜로 잡았어요: ${CallScreenParser.parseAll(reported).joinToString { it.routeLabel }}",
            CallScreenParser.parseAll(reported).isEmpty()
        )
        assertNull(CallScreenParser.parse(reported))

        // 시각 표기(AM/PM·오전/오후 + 숫자)만 있는 칸은 장소가 아니다 — 요금이 있어도 마찬가지다
        listOf(
            "PM 09:", "AM 08:00", "PM 09:00", "AM 8", "오전 9:", "오후 8:00", "오후 8시",
            "PM 09:30", "am 07", "pm 11:59"
        ).forEach { time ->
            assertNull("$time 은 장소가 아니에요", CallScreenParser.parse(listOf("$time → 정자동", "45,000원", "운행 중")))
            assertNull("$time 은 장소가 아니에요", CallScreenParser.parse(listOf("정자동 → $time", "45,000원", "운행 중")))
        }

        // 수신 설정·안내 낱말이 섞인 칸도 장소가 아니다
        listOf(
            "AM 08:00 메시지 수신", "메시지 수신", "메시지수신", "수신거부", "수신 설정",
            "수신설정", "야간알림", "야간 알림"
        ).forEach { noise ->
            assertNull("$noise 는 장소가 아니에요", CallScreenParser.parse(listOf("$noise → 정자동", "45,000원", "운행 중")))
            assertNull("$noise 는 장소가 아니에요", CallScreenParser.parse(listOf("정자동 → $noise", "45,000원", "운행 중")))
        }

        // 진짜 콜은 그대로다 (`PM`·`수신` 이 들어간 지명을 막지 않는다)
        val real = CallScreenParser.parse(listOf("로지D1", "PM마트 → 정자동", "45,000원", "운행 중"))
        assertNotNull(real)
        assertEquals("PM마트", real!!.fromPlace)
        assertEquals(45_000, real.amount)
    }

    @Test
    fun `v1_1_3 - 콜마너 오더 목록의 0원 카드는 배차 단어가 섞여도 잡지 않는다`() {
        // 제보 화면 — 대기 오더(가남읍 → 금당리천우한우가실분) 카드가 아래 단추 `고객전화`·`운행 중`
        //  글자와 함께 화면에 있어 `0원` 배차 콜로 장부에 자동 등록됐다.
        listOf(
            listOf(
                "콜마너",
                "위치 : 경기 용인시 수지구 풍덕천동  잔액 : 165,000원",
                "전체", "~", "조회",
                "가남읍 → 금당리천우한우가실분",
                "요금 0",
                "고객전화"
            ),
            listOf(
                "콜마너",
                "위치 : 경기 용인시 수지구 풍덕천동  잔액 : 165,000원",
                "가남읍 → 금당리천우한우가실분",
                "0원",
                "운행 중"
            ),
            listOf(
                "콜마너",
                "가남읍 → 금당리천우한우가실분",
                "요금 0원",
                "출도경로"
            ),
            // 오더 목록(대기 콜) 화면의 0원은 표 행으로 읽혀도 잡지 않는다
            listOf(
                "콜마너",
                "탐색",
                "출발지", "도착지", "요금",
                "가남읍", "금당리천우한우가실분", "0",
                "운행 중"
            )
        ).forEach { screen ->
            val dump = CallScreenParser.parseAll(screen).joinToString { "${it.routeLabel}=${it.amount}/${it.status.id}" }
            assertTrue("오더 목록의 0원 카드를 잡았어요: $dump", CallScreenParser.parseAll(screen).isEmpty())
            assertNull("오더 목록의 0원 카드를 잡았어요: $dump", CallScreenParser.parse(screen))
        }
    }

    @Test
    fun `v1_1_3 - 법인 후불 0원 콜은 잡은 콜 자리에서만 살린다`() {
        // 로지 배차 탭 표 행 (v1.1.1 보호) — 표에 `0` + `운행 시작`
        val roji = CallScreenParser.parse(
            listOf("배차", "출발지", "도착지", "요금", "수지구청역", "송파동남로18", "0", "운행 시작")
        )
        assertNotNull("로지 배차 표의 0원 법인 콜을 놓쳤어요", roji)
        assertEquals(CallStatus.ASSIGNED, roji!!.status)
        assertEquals(0, roji.amount)

        // 콜마너 배차 상세 (v1.0.66 보호) — `요금 0원` · `현금 0원` · `예상 후불요금 : 0원`
        val callmaner = CallScreenParser.parseAll(callmanerDetailScreen(listOf("0원")).replaceAmountWithZero())
        val dump = callmaner.joinToString { "${it.routeLabel}=${it.amount}/${it.status.id}/${it.payment}" }
        assertEquals("콜마너 상세의 0원 법인 콜은 한 건이어야 해요: $dump", 1, callmaner.size)
        assertEquals(0, callmaner.first().amount)
        assertEquals(CallStatus.ASSIGNED, callmaner.first().status)

        // 실시간 배차 상세 (배차·운행 중 단추) + 0원 → 살린다
        val live = CallScreenParser.parseAll(
            listOf(
                "콜마너", "출발지", "즉후)분당금곡동", "도착지", "서울 강남구 개포동",
                "요금", "0원", "현금", "0원", "예상 후불요금 : 0원",
                "운행 상태", "운행시작 >", "고객전화", "배차 취소", "출도"
            )
        )
        assertEquals("실시간 배차 상세의 0원 콜은 한 건이어야 해요: ${live.map { it.routeLabel }}", 1, live.size)
        assertEquals(CallStatus.ASSIGNED, live.first().status)
        assertEquals(0, live.first().amount)

        // 금액이 있는 콜은 지금까지처럼 그대로 잡는다 (요금 0 조건이 다른 콜을 건드리지 않는다)
        val paid = CallScreenParser.parse(
            listOf("콜마너", "가남읍 → 금당리천우한우가실분", "90,000원", "운행 중")
        )
        assertNotNull(paid)
        assertEquals(90_000, paid!!.amount)
    }

    @Test
    fun `v1_1_6 - 로지 조건 칩(퀵보드·법인후불·정장필수)은 구간으로 읽지 않는다`() {
        // 실기기 제보 2026-12-13 16:45 (캡처 `52727`) — 배차 상세의 조건 칩이 화살표로 이어져 내려왔다.
        // 그대로 두면 `퀵보드… → 법인후… → 정장필…` 95,000원 콜이 장부에 들어간다
        val screen = listOf(
            "로지", "배차", "16:45", "95,000원",
            "퀵보드… → 법인후… → 정장필…",
            "후불", "배차완료"
        )
        val dump = CallScreenParser.parseAll(screen).joinToString { "${it.routeLabel}=${it.amount}" }
        assertTrue("콜 조건 칩을 구간으로 읽었어요: $dump", CallScreenParser.parseAll(screen).isEmpty())
        assertNull("콜 조건 칩을 구간으로 읽었어요: $dump", CallScreenParser.parse(screen))

        // 말줄임으로 잘린 주소는 그대로 지명이다 — 조건 낱말만 거른다
        val truncated = CallScreenParser.parse(
            listOf("카카오T 대리", "배차완료", "분당동 → 경기 용인시 처인구 ...", "35,500원")
        )
        assertEquals("분당동", truncated?.fromPlace)
        assertEquals("경기 용인시 처인구 ...", truncated?.toPlace)
    }

    @Test
    fun `v1_1_6 - 구간 사이에 낀 결제·옷차림 조건은 경유지가 아니다`() {
        val call = CallScreenParser.parse(
            listOf("로지", "배차완료", "여주삼군 → 법인후불 → 잠실", "95,000원", "후불")
        )
        assertNotNull("조건 낱말이 낀 구간을 통째로 놓쳤어요", call)
        assertEquals("여주삼군", call!!.fromPlace)
        assertEquals("잠실", call.toPlace)
        assertEquals("결제 조건이 경유지로 들어갔어요", "", call.viaPlace)
    }

    @Test
    fun `v1_1_6 - 같은 콜의 제대로 된 구간(16시46분)은 그대로 읽는다`() {
        // 제보 2번째 카드 — `여주삼군 → 잠실` 95,000원
        val call = CallScreenParser.parse(
            listOf("로지", "16:46", "여주삼군 → 잠실엘스@동문129", "95,000원", "후불", "배차완료")
        )
        assertNotNull(call)
        assertEquals("여주삼군", call!!.fromPlace)
        assertEquals("잠실엘스@동문129", call.toPlace)
        assertEquals(95_000, call.amount)
    }

    @Test
    fun `v1_1_7 - 사무실이 정산하며 메모를 붙인 도착지도 도착지 칸으로 읽는다`() {
        // 실기기 제보 2026-12-13 19:26 (캡처 `52736` 3번째 카드) — 사무실이 정산 금액과 도착지를 고쳐 두었다.
        // 파서는 그 글자를 그대로 도착지로 읽는다 — 같은 콜인지는 중복 판정(`PlaceNormalizer.stripWaitMemo`)이 가른다
        val screen = listOf("로지", "19:26", "여주삼군 → 32분대기-잠실...", "100,000원", "후불", "배차완료")
        val call = CallScreenParser.parse(screen)
        assertNotNull("정산 메모가 붙은 콜을 통째로 놓쳤어요", call)
        assertEquals("여주삼군", call!!.fromPlace)
        assertEquals("32분대기-잠실...", call.toPlace)
        assertEquals(100_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    /** 콜마너 상세 화면의 요금을 0원으로 바꾼 사본 — 법인 후불 `0원` 콜 재현 */    private fun List<String>.replaceAmountWithZero(): List<String> = map { line ->
        when {
            line.startsWith("40,000원") -> "0원"
            line.startsWith("합계") -> "합계 : 0원"
            line.startsWith("예상 후불요금") -> "예상 후불요금 : 0원"
            else -> line
        }
    }

    // ============================================================ v1.1.14
    // 실기기 제보(2026-12-14 21:15 로지D1 `52845`) — `상세배차정보` 창을 그대로 읽은 30줄.
    //  장부에 `21:12 정자동 → 주별내동` · `21:12 연기 → 별내동` 두 건이 들어간 화면이다.

    @Test
    fun `v1_1_14 - 상세배차정보 창의 회사·자택 두 줄은 정자동·별내동으로 짧아진다`() {
        val screen = listOf(
            "상세배차정보", "경로 안내", "출발지", "[회사]분당정자동 25-1 에스케이유타워",
            "도착지", "[자택]남양주별내동.남광하우스토리 ■법인후불/", "요금", "55000원", "운행 중"
        )
        val call = CallScreenParser.parse(screen)
        assertNotNull("배차 상세의 두 줄을 놓쳤어요", call)
        assertEquals(55_000, call!!.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        // 장부에 들어가는 이름 — `남양` 만 떼진 `주별내동` 이 나오면 안 된다
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_14 - 상세배차정보 창 30줄만으로는 가짜 콜을 만들지 않는다`() {
        // 21:15:06 접근성이 읽은 그대로 — 단추·상황실 번호·입금액·적요·차량번호가 섞여 있다.
        //  이 창만 보고는 콜을 만들지 않는다(구간 칸이 이름표 없이 떨어져 있다).
        //  두 건이 들어간 것은 같은 콜을 **다른 화면**이 다르게 읽었기 때문이고,
        //  그 중복은 SeenCallStore 의 `같은 순간` 규칙(v1.1.14)이 막는다.
        val screen = listOf(
            "상세배차정보", "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기",
            "출발대기: 0분 3초", "중간대기:", "운행 중 (중간 대기 시작)", "상황실", "07089490500",
            "굿서비스 굿서비스", "발주사 이용개시번호", "92201484897", "요금", "55000원", "서명", "입금액",
            "11000원", "고객", "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장", "메모",
            "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
            "안전운행,친절서비스필/청바지,모자,츄리닝,킥보드外불가", "[차량]125호7745", "적요",
            "[굿서비스 07089490500 21:11] 고객1.0/ 고객과의 거리: 89미터 ★대기,경유 발생시 종료후 상황실연락必★",
            "전화", "0508-5073-8340", "전화"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertTrue("이 창이 콜을 만들면 안 됩니다: $calls", calls.isEmpty())
    }

    // ============================================================ v1.1.20
    // 실기기 제보 (2026-12-15 19:59~20:01, 대구시민·대구사랑 대리운전)
    //  사용자: "안잡혔는데잡힌다네 대구프로그램", "확인누르고가야잡히는거로하면좋을듯",
    //          "이건대구사랑 이거도 누른다음에사게"
    //  · `오더` 목록의 표 행(`거리 | 출발지 | 도착지 | 요금`)이 `잡은 콜` 로 올라가고
    //    요금이 `1.4K`(14,000원) 대신 지갑 잔액 `41,410원` 으로 들어갔다.
    //  · `배차 확인` 팝업(확인을 누르기 전 화면)도 `잡은 콜` 로 올라갔다.

    /** 캡처 `53155` — 대구시민 `오더` 목록. 표 머리 `거리 | 출발지 | 도착지 | 요금`, 잔액 `41,410원` */
    private fun daeguCitizenOrderList() = listOf(
        "메뉴", "공지", "당일내역", "GPS ON",
        "오더", "완료", "설정", "41,410원",
        "위치", "용산시장4[78M]", "거리", "2.0",
        "오더보기", "지원보기", "순환차량", "자동배차",
        "거리", "출발지", "도착지", "요금",
        "3.4", "개인", "평리4동주민센터", "대신동", "1.4K", "현금",
        "(시)", "업소", "성주광영3", "화원", "3.8K", "현금",
        "우선배차", "보유1개", "사용2개", "사용"
    )

    @Test
    fun `v1_1_20 - 대구시민 오더 목록의 표 행은 잡은 콜이 아니라 떴던 콜이다`() {
        val calls = CallScreenParser.parseAll(daeguCitizenOrderList())
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        // 오더 목록은 **아직 잡지 않은** 콜이다 — 한 건도 `잡은 콜` 로 올라가면 안 된다
        assertTrue(
            "오더 목록이 잡은 콜로 올라갔어요: $dump",
            calls.none { it.status.isDriven }
        )
        // 1번째 행 — `1.4K` 는 1.4만원(14,000원)이지 지갑 잔액 41,410원이 아니다
        val first = calls.firstOrNull { it.fromPlace == "평리4동주민센터" }
        assertNotNull("평리4동주민센터 행을 읽어야 해요: $dump", first)
        assertEquals("대신동", first!!.toPlace)
        assertEquals("요금은 1.4만원(14,000원)이어야 해요: $dump", 14_000, first.amount)
        assertEquals(CallStatus.DROPPED, first.status)
        assertEquals(PaymentType.CASH, first.payment)
        // 2번째 행 — `3.8K` 는 3.8만원(38,000원)
        val second = calls.firstOrNull { it.fromPlace == "성주광영3" }
        assertNotNull("성주광영3 행을 읽어야 해요: $dump", second)
        assertEquals("화원", second!!.toPlace)
        assertEquals("요금은 3.8만원(38,000원)이어야 해요: $dump", 38_000, second.amount)
        assertEquals(CallStatus.DROPPED, second.status)
        // 잔액(41,410원)은 어느 행의 요금도 아니다
        assertTrue("지갑 잔액이 요금으로 들어갔어요: $dump", calls.none { it.amount == 41_410 })
    }

    @Test
    fun `v1_1_20 - 대구시민 배차 확인 팝업은 확인 전이므로 떴던 콜이고 요금은 예상요금이다`() {
        // 캡처 `53157` — 오더 목록 위에 `배차 확인` / `출발 평리4동주민센터` ↓ `도착 대신동` /
        // `거리 : 3.4Km` / `예상요금 : 14000원` / `취소` `확인`
        val screen = daeguCitizenOrderList() + listOf(
            "배차 확인",
            "출발", "평리4동주민센터",
            "도착", "대신동",
            "거리 : 3.4Km",
            "예상요금 : 14000원",
            "취소", "확인",
            "자료 수신중..."
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("팝업의 한 건만이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("평리4동주민센터", call.fromPlace)
        assertEquals("대신동", call.toPlace)
        // 지갑 잔액 `41,410원` 이 아니라 `예상요금 : 14000원`
        assertEquals("요금은 예상요금 14,000원이어야 해요: $dump", 14_000, call.amount)
        assertEquals("확인을 누르기 전 팝업은 떴던 콜이어야 해요: $dump", CallStatus.DROPPED, call.status)
    }

    @Test
    fun `v1_1_20 - 대구사랑 배차 확인 팝업도 떴던 콜이고 요금은 예상요금이다`() {
        // 캡처 `53158` — `배차 확 인` / `이현3` ↓ `만촌동` / `거리 : 2.9Km` / `예상요금 : 19000원` /
        // `취소` `확인`. 대구사랑 화면의 잔액은 `68,472원`
        val screen = listOf(
            "대구사랑 대리운전",
            "메뉴", "공지", "당일내역",
            "GPS ON", "68,472원", "오더", "완료", "설정",
            "거리", "2.0", "위치", "용산시장4[78M]",
            "자동배차", "오더보기", "지원보기", "순환차량",
            "거리", "출발지", "도착지", "요금",
            "2.9", "개인", "이현3", "만촌동", "1.9K", "현금",
            "배차 확 인",
            "이현3",
            "아래 화살표",
            "만촌동",
            "거리 :", "2.9Km",
            "예상요금 :", "19000원",
            "취소", "확인"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertEquals("팝업의 한 건만이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("이현3", call.fromPlace)
        assertEquals("만촌동", call.toPlace)
        // 지갑 잔액 `68,472원` 이 아니라 `예상요금` 19,000원
        assertEquals("요금은 예상요금 19,000원이어야 해요: $dump", 19_000, call.amount)
        assertEquals("확인을 누르기 전 팝업은 떴던 콜이어야 해요: $dump", CallStatus.DROPPED, call.status)
    }

    @Test
    fun `v1_1_20 - 배차 확인 팝업은 배차·운행 완료 글자가 뒤에 있어도 떴던 콜이다`() {
        // 확인을 누르기 전 팝업이므로, 뒤 화면(또는 창)에 `배차완료`·`운행 완료` 가 보여도 올리지 않는다
        listOf("배차완료", "운행 완료", "운행중", "배차 되었습니다").forEach { word ->
            val screen = listOf(
                "대구시민", "오더", "완료", "설정",
                "거리", "출발지", "도착지", "요금",
                word,
                "배차 확인",
                "출발", "평리4동주민센터", "도착", "대신동",
                "거리 : 3.4Km", "예상요금 : 14000원", "취소", "확인"
            )
            val calls = CallScreenParser.parseAll(screen)
            val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
            assertTrue("`$word` 가 있어도 팝업은 떴던 콜이어야 해요: $dump", calls.none { it.status.isDriven })
            assertTrue("가짜 콜이에요: $dump", calls.all { it.fromPlace == "평리4동주민센터" })
        }
    }

    @Test
    fun `v1_1_20 - 거리 머리를 못 읽은 오더 목록도 구분 칸으로 떴던 콜임을 알아본다`() {
        // 접근성 트리에서 `거리` 머리 칸이 빠지고 `출발지 | 도착지 | 요금` 만 남아도,
        // 콜 종류 칸(`개인`·`업소`)이 붙은 행은 오더 목록이다 — 잡은 콜 표에는 그런 칸이 없다
        val screen = listOf(
            "오더", "완료", "설정", "41,410원", "자동배차", "오더보기",
            "출발지", "도착지", "요금",
            "3.4", "개인", "평리4동주민센터", "대신동", "1.4K", "현금"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertTrue("오더 목록이 잡은 콜로 올라갔어요: $dump", calls.none { it.status.isDriven })
        val call = calls.firstOrNull { it.fromPlace == "평리4동주민센터" }
        assertNotNull("행을 읽어야 해요: $dump", call)
        assertEquals("대신동", call!!.toPlace)
        assertEquals("요금은 14,000원이어야 해요: $dump", 14_000, call.amount)
    }

    @Test
    fun `v1_1_20 - 대구 오더상세의 취소요청·완료·대기 단추는 그대로 잡은 콜이다`() {
        // 확인을 누른 뒤 실제로 배차된 화면은 그대로 `잡은 콜` 이어야 한다 (기존 v1.0.56 규칙)
        listOf(
            "대구시민" to listOf("성당동한일병원", "서변동"),
            "대구사랑" to listOf("신천역4", "서재메가태왕아너스")
        ).forEach { (app, route) ->
            val screen = listOf(
                app, "오더상세",
                "출발", route[0],
                "도착", route[1],
                "금액", "26,000원",
                "결제", "현금결제",
                "거리", "1192 m",
                "콜비", "5,200원",
                "취소요청", "완 료[587초]", "대 기",
                "닫기"
            )
            val calls = CallScreenParser.parseAll(screen)
            val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
            assertEquals("한 건이어야 해요: $dump", 1, calls.size)
            assertEquals(route[0], calls.first().fromPlace)
            assertEquals(route[1], calls.first().toPlace)
            assertEquals(26_000, calls.first().amount)
            assertEquals("배차된 화면은 잡은 콜이어야 해요: $dump", CallStatus.ASSIGNED, calls.first().status)
        }
    }

    @Test
    fun `v1_1_20 - 대구 표의 1점4K·3점8K 는 만원 단위 요금이다`() {
        // `1.4K` = 1.4만원 = 14,000원 (1,400원도 4,000원도 아니다)
        assertEquals(14_000, CallScreenParser.detectAmount(listOf("1.4K")))
        assertEquals(38_000, CallScreenParser.detectAmount(listOf("3.8K")))
        assertEquals(21_000, CallScreenParser.detectAmount(listOf("2.1K")))
        assertEquals(9_000, CallScreenParser.detectAmount(listOf("0.9K")))
        // 소수점 없는 `K` 는 그대로 천원 단위다 (콜마너 `후불31K` · `50K`)
        assertEquals(50_000, CallScreenParser.detectAmount(listOf("50K")))
        assertEquals(31_000, CallScreenParser.detectAmount(listOf("후불31K")))
        assertEquals(45_000, CallScreenParser.detectAmount(listOf("4.5만원")))
    }

    // ============================================================ v1.1.21
    // 실기기 2026-12-16 제보 — 대구시민·대구사랑 목록이 잡은 콜로 올라가고 지갑 잔액이 요금이 되던 문제,
    // 콜마너 `현금 0원`(후불)이 현금으로 남던 문제, `(청/후)` 지명 꼬리표·여러 줄 도착지.

    /** 대구시민 `당일내역` — 머리에 지갑 잔액 `37,431원`, 아래로 시간·구간 카드가 이어진다 (캡처 `53273`) */
    private fun daeguCitizenDailyList() = listOf(
        "대구시민",
        "메뉴", "공지", "당일내역", "GPS ON",
        "37,431원",
        "오더", "완료", "설정",
        "오더보기", "지원보기", "순환차량", "자동배차",
        "20:56 철곡구암 → 사월역",
        "21:04 세번들드에르디안A → 태전동",
        "21:06 대신태왕아너스A → 풍세면풍",
        "21:06 동변7동우체국 → 동변동"
    )

    @Test
    fun `v1_1_21 - 목록 머리의 지갑 잔액은 어느 콜의 요금도 아니다`() {
        val calls = CallScreenParser.parseAll(daeguCitizenDailyList())
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        assertTrue("지갑 잔액이 요금으로 들어갔어요: $dump", calls.none { it.amount == 37_431 })
    }

    @Test
    fun `v1_1_21 - 대구 목록 카드에 붙은 K 요금은 도착지 글자에 남지 않는다`() {
        // 캡처 `53269` — `대구역 → 옥포이진캐스빌 2.1K` · `현충4 → 이곡사랑부담담 죽전4 1.9K`
        val screen = listOf(
            "대구사랑 대리운전",
            "68,472원",
            "대구역 → 옥포이진캐스빌 2.1K",
            "현충4 → 이곡사랑부담담 죽전4 1.9K",
            "남산역 → 고성동"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}" }
        val first = calls.firstOrNull { it.fromPlace == "대구역" }
        assertNotNull("대구역 콜을 읽어야 해요: $dump", first)
        assertEquals("도착지에 요금 글자가 붙었어요: $dump", "옥포이진캐스빌", first!!.toPlace)
        assertEquals("요금은 2.1K(21,000원)여야 해요: $dump", 21_000, first.amount)
        // 지갑 잔액 68,472원은 요금이 아니다
        assertTrue("지갑 잔액이 요금으로 들어갔어요: $dump", calls.none { it.amount == 68_472 })
    }

    @Test
    fun `v1_1_21 - 콜마너 현금 0원은 후불요금 칸이 없어도 후불이다`() {
        // `현금` 이름표와 `0원` 이 다른 줄로 와도 후불이다 (사용자: `"후불인데현금잡힘"`)
        listOf(
            listOf("현금 0원"),
            listOf("현금 : 0원"),
            listOf("현금: 0원"),
            listOf("현금", "0원"),
            listOf("현금", "0"),
            listOf("현금", "TextView", "0원")
        ).forEach { lines ->
            assertEquals(
                "`${lines.joinToString(" / ")}` 은 후불이어야 해요",
                PaymentType.CARD,
                CallScreenParser.detectPayment(lines)
            )
        }
        // 현금 0원과 함께 다른 현금 줄이 있어도 후불이 이긴다
        assertEquals(
            PaymentType.CARD,
            CallScreenParser.detectPayment(listOf("현금", "0원", "미수금", "0원"))
        )
    }

    @Test
    fun `v1_1_21 - 후불(카드·법인수송전용) 표시는 후불이다`() {
        listOf(
            "후불(카드/법인수송전용)",
            "후불(카드/법인 수송전용)",
            "(청/후)",
            "후불요금 : 35,000원",
            "합계 : 35,000원 후불요금 : 35,000원"
        ).forEach { line ->
            assertEquals("`$line` 은 후불이어야 해요", PaymentType.CARD, CallScreenParser.detectPayment(listOf(line)))
        }
    }

    @Test
    fun `v1_1_21 - 콜마너 상세의 청후 꼬리표와 여러 줄 도착지를 지명으로 읽는다`() {
        // 캡처 `53273` 01:13 — 출발지 `(청/후)경기 성남시 분당구 삼평동 …`,
        // 도착지 `서울 강남구` / `A동` / `도곡동.대림아크로빌`, `현금 0원`, `후불요금 : 35,000원`
        val screen = listOf(
            "콜마너",
            "지사명", "청방(청방)",
            "고객명", "김윤진/대표",
            "출발지", "(청/후)경기 성남시 분당구 삼평동 740 ㅇ청방빌딩", "분당삼평동.H스퀘어N동",
            "도착지", "서울 강남구", "A동", "도곡동.대림아크로빌",
            "출도", "경로거리 : 11.3km", "(예상소요시간 : 11분)",
            "요금", "35,000원 (수익금:25,285원)",
            "현금", "0원",
            "입금합계", "합계 : 35,000원", "후불요금 : 35,000원",
            "고객위치", "출도경로", "길안내", "서명", "운행시작"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals("한 건이어야 해요: ${calls.map { it.routeLabel }}", 1, calls.size)
        val call = calls.first()
        assertEquals("경기 성남시 분당구 삼평동 740 ㅇ청방빌딩", call.fromPlace)
        assertEquals("A동 이 아니라 동 이름이 있는 줄을 도착지로 써야 해요", "도곡동.대림아크로빌", call.toPlace)
        assertEquals(35_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertTrue("후불 표시를 읽었어야 해요", call.paymentKnown)
        assertEquals(CallStatus.ASSIGNED, call.status)
        // 장부에는 동 이름으로 짧게 들어간다 — 목록에서 먼저 읽은 `삼평동 → 도곡동` 과 같은 곳
        assertEquals("삼평동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("도곡동", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_21 - 잡은 콜 글자가 있는 화면만 배차로 인정한다`() {
        val accepted = listOf(
            "대구시민", "오더상세", "출발", "성당동한일병원", "도착", "서변동",
            "금액", "26,000원", "취소요청", "완 료[587초]", "대 기"
        )
        assertTrue("오더상세는 잡은 콜이에요", CallScreenParser.hasExplicitDispatchMark(accepted))
        listOf("운행중", "운행 중", "배차완료", "접수내역확인", "고객에게전화", "완료보고").forEach { word ->
            assertTrue("`$word` 는 잡은 콜 표시예요", CallScreenParser.hasExplicitDispatchMark(listOf("대구시민", word)))
        }
        // 목록·팝업 화면의 글자는 잡은 콜 표시가 아니다
        listOf(
            listOf("대구시민", "오더", "완료", "설정", "거리", "출발지", "도착지", "요금"),
            listOf("배차 확인", "출발", "평리4동주민센터", "도착", "대신동", "예상요금 : 14000원", "취소", "확인"),
            listOf("대구역 → 옥포이진캐스빌 2.1K")
        ).forEach { lines ->
            assertFalse("목록 화면은 잡은 콜이 아니에요: ${lines.joinToString()}", CallScreenParser.hasExplicitDispatchMark(lines))
        }
        // 파서도 그 판정을 카드에 실어 준다
        assertTrue(CallScreenParser.parseAll(accepted).first().dispatchMarked)
    }

    // ============================================================ v1.1.33
    // 사용자 2026-12-21 제보 — 티맵 대리 현금콜 `고객에게 받을 현금 29,000원` + `실수익 23,200P`
    //  · 화면 금액이 이미 손님에게 받는 총 요금인데 29,000 ÷ 0.8 = 36,250 으로 역산됐다.
    //  · 사용자: `"티맵대리 현금콜은 이렇게나오거든 29000원 이건역산안해도돼"` · `"카카오현금콜도 이런식이야"`

    /** 실기기 티맵 대리 운행중 화면 (00:38 정자동 → 이매동 캡처) */
    private fun tmapCashScreen() = listOf(
        "고객센터", "운행중", "신고하기",
        "성남시 분당구 정자동 95-1", "몽스베이커리 정자역점",
        "성남시 분당구 이매동 132", "아름마을태영아파트",
        "티맵으로 길안내",
        "고객에게 받을 현금 29,000원", "실수익 23,200P", "운행완료"
    )

    @Test
    fun `v1_1_33 - 티맵 현금 화면은 29,000원 현금 콜로 읽는다`() {
        val calls = CallScreenParser.parseAll(tmapCashScreen())
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지는 정자동이어야 해요: $dump", call.fromPlace.contains("정자동"))
        assertTrue("도착지는 이매동이어야 해요: $dump", call.toPlace.contains("이매동"))
        assertEquals("실수익 23,200 이 아니라 고객에게 받을 현금 29,000원이 요금이에요: $dump", 29_000, call.amount)
        assertEquals("현금 표시는 현금이에요: $dump", PaymentType.CASH, call.payment)
        assertTrue("운행 중 화면은 잡은 콜이에요: $dump", call.status.isDriven)
    }

    @Test
    fun `v1_1_33 - 카카오T 현금 화면도 29,000원 현금 콜로 읽는다`() {
        // `고객에게 받을 현금 29,000원` / `실수익 23,200P` 가 함께 찍히는 카카오 현금콜 화면
        val screen = listOf(
            "카카오T 대리",
            "성남시 분당구 정자동 95-1", "몽스베이커리 정자역점",
            "성남시 분당구 이매동 132", "아름마을태영아파트",
            "고객에게 받을 현금 29,000원", "실수익 23,200P",
            "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("고객에게 받을 현금 29,000원이 요금이어야 해요: $dump", 29_000, call.amount)
        assertEquals("현금 표시는 현금이에요: $dump", PaymentType.CASH, call.payment)
    }

    @Test
    fun `v1_1_33 - 현금 금액과 실수익 P 가 함께 있어도 현금이고 금액은 현금 쪽이다`() {
        val lines = listOf("고객에게 받을 현금 29,000원", "실수익 23,200P")
        assertEquals(PaymentType.CASH, CallScreenParser.detectPayment(lines))
        assertEquals(29_000, CallScreenParser.detectAmount(lines))
        // 실수익 P 만 있는 티맵 후불 화면은 지금처럼 후불이다
        assertEquals(PaymentType.CARD, CallScreenParser.detectPayment(listOf("실수익 24,000P")))
        assertEquals(24_000, CallScreenParser.detectAmount(listOf("실수익 24,000P")))
    }

    // ============================================================ v1.1.38
    // 사용자 제보 (2026-12-24 23:45) — `"티맵인데 경유지랑목적지랑바꼈어"`
    // 실기기 `최근 읽은 콜 화면` 18줄 원문 그대로 — 출발 주소/상호 아래 `경유지1:` 줄, 그 아래 도착 주소/상세.

    private fun tmapWaypointCapture() = listOf(
        "고객과의 만남",
        "콜 취소",
        "BMW 5시리즈(7세대)",
        "|",
        "용인시 기흥구 구갈동 361-3",
        "오리촌",
        "경유지1: 구갈동 엘리트빌",
        "용인시 기흥구 신갈동 736",
        "신흥덕 롯데캐슬 레이시티 102동",
        "고객님과 기사님 안전 및 서비스 품질을 위한 콜 모니터링 중입니다.",
        "실수익 23,200P",
        "12******",
        "고객과의 대화",
        "받은 메시지가 없습니다.",
        "chat",
        "대화하기",
        "call",
        "전화하기"
    )

    @Test
    fun `v1_1_38 - 티맵 경유지1 화면은 경유지를 가운데, 도착지를 맨 뒤에 읽는다`() {
        val calls = CallScreenParser.parseAll(tmapWaypointCapture())
        val dump = calls.joinToString { "${it.fromPlace} / ${it.viaPlace} / ${it.toPlace} = ${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지: $dump", "용인시 기흥구 구갈동 361-3", call.fromPlace)
        assertEquals("경유지 — `경유지1:` 이름표를 뗀 이름: $dump", "구갈동 엘리트빌", call.viaPlace)
        assertEquals("도착지 — 신갈동 주소가 도착지여야 해요: $dump", "용인시 기흥구 신갈동 736", call.toPlace)
        assertEquals(
            "카드 표시 순서: $dump",
            "구갈동 → 구갈동 → 신갈동",
            listOf(call.fromPlace, call.viaPlace, call.toPlace).joinToString(" → ") { PlaceNormalizer.shortArea(it) }
        )
        assertEquals("실수익 23,200P 는 기존대로 후불 역산 대상 금액: $dump", 23_200, call.amount)
        assertEquals("후불: $dump", PaymentType.CARD, call.payment)
        assertEquals("운행 중 배차: $dump", CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_1_38 - 경유지1·경유지2 다중 경유지도 순서대로 담는다`() {
        val screen = listOf(
            "용인시 기흥구 구갈동 361-3", "오리촌",
            "경유지1: 구갈동 엘리트빌",
            "경유지2: 신갈동 현대아파트",
            "용인시 기흥구 신갈동 736", "신흥덕 롯데캐슬 레이시티 102동",
            "실수익 23,200P"
        )
        val call = CallScreenParser.parseAll(screen).first()
        assertEquals("용인시 기흥구 구갈동 361-3", call.fromPlace)
        assertEquals("구갈동 엘리트빌 · 신갈동 현대아파트", call.viaPlace)
        assertEquals("용인시 기흥구 신갈동 736", call.toPlace)
    }

    @Test
    fun `v1_1_38 - 경유지 줄이 빠진 부분 읽기도 도착지를 잃지 않는다`() {
        val noVia = tmapWaypointCapture().filterNot { it.startsWith("경유지") }
        val calls = CallScreenParser.parseAll(noVia)
        val dump = calls.joinToString { "${it.fromPlace} / ${it.viaPlace} / ${it.toPlace}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("용인시 기흥구 구갈동 361-3", call.fromPlace)
        assertEquals("", call.viaPlace)
        assertEquals("용인시 기흥구 신갈동 736", call.toPlace)
    }

    @Test
    fun `v1_1_38 - 일반 경유 이름표 화면도 그대로 경유지를 읽는다`() {
        val call = CallScreenParser.parse(
            listOf("출발", "정자동", "경유1: 서현역", "도착", "수원역", "요금 55,000원")
        )
        assertEquals("정자동", call?.fromPlace)
        assertEquals("서현역", call?.viaPlace)
        assertEquals("수원역", call?.toPlace)
    }

    // ============================================================ v1.1.39
    // 사용자 제보 (2026-12-25 21:34) — 티맵 배차 화면 `경유지1: 죽전동` + 다음 줄 `e편한세상…아파트`
    // (2줄 경유지) 가 있고, 그 아래 진짜 도착지 `수원시 영통구 망포동 488` 이 이어진다.
    // v1.1.38 은 경유지 상세 줄을 소비하지 않아 `아파트` 꼬리만 보고 그 줄을 도착지로 골랐다.

    /** 실기기 티맵 배차 화면 17줄 원문 그대로 (2026-12-25 21:34, `com.tmapmobility.drive.driver`) */
    private fun tmapDeathJeonWaypointCapture() = listOf(
        "출발지로 이동",
        "콜 취소",
        "티맵콜",
        "르노(삼성) 그랑 콜레오스 하... | 14******",
        "고객과의 대화",
        "받은 메시지가 없습니다.",
        "대화하기",
        "전화하기",
        "성남시 분당구 정자동 25-1",
        "킨스타워",
        "경유지1: 죽전동",
        "e편한세상죽전프리미어포레아파트",
        "수원시 영통구 망포동 488",
        "망포늘푸른벽산아파트 112동",
        "지도로 위치보기",
        "실수익 40,000P",
        "고객에게 도착알림"
    )

    @Test
    fun `v1_1_39 - 티맵 2줄 경유지 화면은 죽전동을 경유지로, 망포동 주소를 도착지로 읽는다`() {
        val calls = CallScreenParser.parseAll(tmapDeathJeonWaypointCapture())
        val dump = calls.joinToString { "${it.fromPlace} / ${it.viaPlace} / ${it.toPlace} = ${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지: $dump", "성남시 분당구 정자동 25-1", call.fromPlace)
        assertTrue("경유지에 죽전동이 있어야 해요: $dump", call.viaPlace.contains("죽전동"))
        assertFalse("경유지 상세가 도착지로 새면 안 돼요: $dump", call.viaPlace.contains("수원시"))
        assertEquals("도착지 — 망포동 주소여야 해요: $dump", "수원시 영통구 망포동 488", call.toPlace)
        assertEquals("실수익 40,000P: $dump", 40_000, call.amount)
        assertEquals("후불(카드): $dump", PaymentType.CARD, call.payment)
        assertEquals("배차(운행 중): $dump", CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_1_39 - 경유지 앞 불릿이 붙은 티맵 화면도 죽전동을 경유지로 읽는다`() {
        val screen = listOf(
            "출발지로 이동", "콜 취소", "티맵콜",
            "르노(삼성) 그랑 콜레오스 하... | 14******",
            "고객과의 대화", "받은 메시지가 없습니다.", "대화하기", "전화하기",
            "◦ 성남시 분당구 정자동 25-1",
            "킨스타워",
            "• 경유지1: 죽전동",
            "e편한세상죽전프리미어포레아파트",
            "• 수원시 영통구 망포동 488",
            "망포늘푸른벽산아파트 112동",
            "지도로 위치보기", "실수익 40,000P", "고객에게 도착알림"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.fromPlace} / ${it.viaPlace} / ${it.toPlace} = ${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("불릿을 뗀 출발지: $dump", "성남시 분당구 정자동 25-1", call.fromPlace)
        assertTrue("경유지에 죽전동: $dump", call.viaPlace.contains("죽전동"))
        assertEquals("불릿을 뗀 도착지: $dump", "수원시 영통구 망포동 488", call.toPlace)
        assertEquals(40_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
    }

    @Test
    fun `v1_1_39 - 경유지1 라벨과 이름이 다른 줄이어도 출발지가 경유지로 바뀌지 않는다`() {
        val screen = listOf(
            "출발지로 이동", "콜 취소",
            "성남시 분당구 정자동 25-1", "킨스타워",
            "경유지1", "죽전동", "e편한세상죽전프리미어포레아파트",
            "수원시 영통구 망포동 488", "망포늘푸른벽산아파트 112동",
            "지도로 위치보기", "실수익 40,000P", "고객에게 도착알림"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.fromPlace} / ${it.viaPlace} / ${it.toPlace} = ${it.amount}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("출발지가 경유지 이름으로 바뀌면 안 돼요: $dump", "성남시 분당구 정자동 25-1", call.fromPlace)
        assertTrue("경유지에 죽전동: $dump", call.viaPlace.contains("죽전동"))
        assertEquals("도착지: $dump", "수원시 영통구 망포동 488", call.toPlace)
        assertEquals(40_000, call.amount)
    }

    @Test
    fun `v1_1_39 - 출발지 블록 없이 경유지 라벨만 있어도 경유지 이름을 출발지로 읽지 않는다`() {
        val screen = listOf(
            "경유지1", "죽전동", "e편한세상죽전프리미어포레아파트",
            "수원시 영통구 망포동 488", "실수익 40,000P"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.fromPlace} / ${it.viaPlace} / ${it.toPlace}" }
        assertTrue("경유지 이름이 출발지로 읽히면 안 돼요: $dump", calls.none { it.fromPlace.contains("죽전동") })
    }

    @Test
    fun `v1_1_39 - 한 줄 경유지 구갈동 엘리트빌 화면도 그대로 읽는다`() {
        val call = CallScreenParser.parseAll(
            listOf(
                "용인시 기흥구 구갈동 361-3", "오리촌",
                "경유지1: 구갈동 엘리트빌",
                "용인시 기흥구 신갈동 736", "신흥덕 롯데캐슬 레이시티 102동",
                "실수익 23,200P"
            )
        ).first()
        assertEquals("용인시 기흥구 구갈동 361-3", call.fromPlace)
        assertEquals("구갈동 엘리트빌", call.viaPlace)
        assertEquals("용인시 기흥구 신갈동 736", call.toPlace)
        assertEquals(23_200, call.amount)
    }

    // ============================================================ v1.1.40
    // 사용자 2026-12-26 00:41 제보 — 티맵 대리 현금 콜 `고객에게 받을 현금 48,000원` +
    // `실수익 42,400P (보너스 포함)`. 48,000 × 0.8 = 38,400이어야 할 실수익에 티맵 지원금 4,000이 붙어
    // 42,400P → 42,400 ÷ 0.8 = 53,000원콜 (충매출 53,000 · 수수료 10,600 · 순수익 42,400 보험 전).

    /** 실기기 티맵 대리 운행중 화면 그대로 (00:41 오산 원동 → 안성 대덕면 캡처) */
    private fun tmapBonusCashScreen(netLine: String = "실수익 42,400P (보너스 포함)") = listOf(
        "고객센터", "운행중", "신고하기",
        "오산시 원동 805-1", "원동청구아파트",
        "안성시 대덕면 466-9", "신화원룸",
        "티맵으로 길안내",
        "고객에게 받을 현금 48,000원", netLine, "운행완료"
    )

    /** 티맵 계산 조건 — 수수료 20%, 보험 전 순수익을 보려고 고용·산재 0% */
    private fun tmapBonusTerms() = AutoRideBuilder.Terms(
        programId = "tmap",
        feePercent = 20.0,
        tipFeePercent = 20.0,
        insurancePerCall = 1_500,
        employmentPercent = 0.0,
        netShown = true
    )

    @Test
    fun `v1_1_40 - 티맵 현금 48,000원 + 실수익 42,400P 보너스 포함 화면은 총매출 53,000원이다`() {
        val calls = CallScreenParser.parseAll(tmapBonusCashScreen())
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertTrue("출발지는 원동이어야 해요: $dump", call.fromPlace.contains("원동"))
        assertTrue("도착지는 대덕면이어야 해요: $dump", call.toPlace.contains("대덕면"))
        assertEquals("실수익 42,400 을 수수료 차감 후 금액으로 저장해요: $dump", 42_400, call.amount)
        assertEquals("보너스 화면은 후불(÷0.8 역산)로 봐요: $dump", PaymentType.CARD, call.payment)
        assertTrue("운행 중 화면은 잡은 콜이에요: $dump", call.status.isDriven)

        val ride = AutoRideBuilder.build(
            terms = tmapBonusTerms(),
            amount = call.amount,
            capturedAt = 1_700_000_000_000L,
            fromPlace = call.fromPlace,
            viaPlace = call.viaPlace,
            toPlace = call.toPlace,
            cutoffHour = 12,
            payment = call.payment
        )
        assertEquals("42,400 ÷ 0.8 = 53,000원", 53_000, ride.gross)
        assertEquals("수수료 20% = 10,600원", 10_600, ride.feeAmount)
        assertEquals("보험 전 순수익 42,400원", 42_400, ride.net)
    }

    @Test
    fun `v1_1_40 - 보너스 문구가 없어도 실수익이 현금×0_8 보다 크면 총매출 53,000원이다`() {
        // `(보너스 포함)` 이 없어도 42,400 > 38,400 → 실수익 기준으로 역산한다
        val call = CallScreenParser.parseAll(tmapBonusCashScreen(netLine = "실수익 42,400P")).first()
        assertEquals(42_400, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        val ride = AutoRideBuilder.build(
            terms = tmapBonusTerms(),
            amount = call.amount,
            capturedAt = 1_700_000_000_000L,
            fromPlace = call.fromPlace,
            viaPlace = call.viaPlace,
            toPlace = call.toPlace,
            cutoffHour = 12,
            payment = call.payment
        )
        assertEquals(53_000, ride.gross)
        assertEquals(10_600, ride.feeAmount)
        assertEquals(42_400, ride.net)
    }

    @Test
    fun `v1_1_40 - 일반 티맵 현금 콜 29,000원 + 실수익 23,200P 는 지금처럼 29,000원 현금이다`() {
        // 23,200 == 29,000 × 0.8 → 보너스가 아니다 — v1.1.33 규칙 그대로
        val call = CallScreenParser.parseAll(tmapCashScreen()).first()
        val dump = "${call.routeLabel}=${call.amount}/${call.payment}"
        assertEquals("현금 금액 그대로여야 해요: $dump", 29_000, call.amount)
        assertEquals("현금 표시는 현금이에요: $dump", PaymentType.CASH, call.payment)
        val ride = AutoRideBuilder.build(
            terms = tmapBonusTerms(),
            amount = call.amount,
            capturedAt = 1_700_000_000_000L,
            fromPlace = call.fromPlace,
            viaPlace = call.viaPlace,
            toPlace = call.toPlace,
            cutoffHour = 12,
            payment = call.payment
        )
        assertEquals("현금은 역산하지 않아요", 29_000, ride.gross)
        assertEquals(5_800, ride.feeAmount)
        assertEquals(23_200, ride.net)
    }

    @Test
    fun `v1_1_40 - 일반 티맵 후불 실수익 24,000P 는 지금처럼 총매출 30,000원이다`() {
        val call = CallScreenParser.parse(
            listOf(
                "출발지로 이동", "콜 취소",
                "수원시 영통구 이의동 1308-3", "몽의종삼플랫폼",
                "강남구 논현동 265-10", "BLESS HOME",
                "지도로 위치보기", "실수익 24,000P", "고객에게 도착알림"
            )
        )!!
        assertEquals(24_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        val ride = AutoRideBuilder.build(
            terms = tmapBonusTerms(),
            amount = call.amount,
            capturedAt = 1_700_000_000_000L,
            fromPlace = call.fromPlace,
            viaPlace = call.viaPlace,
            toPlace = call.toPlace,
            cutoffHour = 12,
            payment = call.payment
        )
        assertEquals(30_000, ride.gross)
        assertEquals(6_000, ride.feeAmount)
        assertEquals(24_000, ride.net)
    }

    @Test
    fun `v1_1_40 - detectAmount 와 detectPayment 도 보너스 화면을 실수익 기준으로 읽는다`() {
        val lines = listOf("고객에게 받을 현금 48,000원", "실수익 42,400P (보너스 포함)")
        assertEquals(42_400, CallScreenParser.detectAmount(lines))
        assertEquals(PaymentType.CARD, CallScreenParser.detectPayment(lines))
        // 보너스가 없는 현금 화면은 종전 그대로
        val normal = listOf("고객에게 받을 현금 29,000원", "실수익 23,200P")
        assertEquals(29_000, CallScreenParser.detectAmount(normal))
        assertEquals(PaymentType.CASH, CallScreenParser.detectPayment(normal))
    }

    // ---- v1.1.40 (2) 콜마너 번지 숫자 오인 — 2026-12-26 01:03 제보 (`충북 음성군 금왕읍` / `금왕읍/무극리 93`)
    //  번지 `93` 이 `93,000원` 으로 읽혔다. ROAD_NUMBER 가 `로|길|동` 만 보고 `리|읍|면|가` 를 놓쳐,
    //  구간 가까이의 93,000(score 60) 이 떨어진 진짜 요금 `60,000원`(score 100)을 눌렀다.

    /** 실기기 콜마너 운행 내역 초록 카드 원문 그대로 (2026-12-26 01:03:19) */
    private fun callmanerGreenCardScreen() = listOf(
        "2026-12-26 01:03:19",
        "출발지", "(제휴)보개농업협동조합",
        "도착지", "금왕읍/무극리 93",
        "요금", "60K",
        "운행 상태", "기사도착전", "도착알림"
    )

    /** 실기기 콜마너 배차 상세 원문 그대로 (2026-12-26 01:08, 지사명 카카오T대리) */
    private fun callmanerKakaoDetailScreen() = listOf(
        "고객전화", "상황실",
        "지사명", "카카오T대리(카카오T대리)",
        "고객명", "***",
        "출발지", "경기 안성시 가사동", "(제휴)보개농업협동조합",
        "도착지", "충북 음성군 금왕읍", "금왕읍/무극리 93",
        "출도", "경로거리 : 43.6km", "(예상소요시간 : 36분)",
        "적요", "/",
        "요금", "60,000원 (예상 수익금: 47,436원)",
        "현금", "60000원",
        "입금합계", "합계 : 0원",
        "차감합계", "합계 : 12,564원", "예상 운행수수료 : 12,000원", "예상 고용보험료 : 261원", "예상 산재보험료 : 303원",
        "고객위치", "출도경로", "길안내", "배차 취소", "도착 알림"
    )

    @Test
    fun `v1_1_40 - 콜마너 초록 카드의 번지 93 은 요금이 아니라 60K 60,000원이다`() {
        val calls = CallScreenParser.parseAll(callmanerGreenCardScreen())
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("번지 93 이 아니라 요금 60K = 60,000원이에요: $dump", 60_000, call.amount)
        assertTrue("93,000원이 되면 안 돼요: $dump", call.amount != 93_000)
        assertTrue("도착지에 무극리 93 이 있어야 해요: $dump", call.toPlace.contains("무극리"))
        assertEquals("현금: $dump", PaymentType.CASH, call.payment)
        assertTrue("기사도착전 도착알림은 잡은 콜이에요: $dump", call.status.isDriven)
    }

    @Test
    fun `v1_1_40 - 콜마너 상세 금왕읍 무극리 93 화면은 60,000원 현금이고 역산하지 않는다`() {
        val calls = CallScreenParser.parseAll(callmanerKakaoDetailScreen())
        val dump = calls.joinToString { "${it.routeLabel}=${it.status.id}/${it.amount}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("번지 93 이 아니라 요금 60,000원이에요: $dump", 60_000, call.amount)
        assertTrue("93,000원이 되면 안 돼요: $dump", call.amount != 93_000)
        assertEquals("현금 60000원: $dump", PaymentType.CASH, call.payment)
        assertTrue("출발지 가사동: $dump", call.fromPlace.contains("가사동"))
        assertTrue("도착지 금왕읍: $dump", call.toPlace.contains("금왕읍"))
        assertEquals("배차(잡은 콜): $dump", CallStatus.ASSIGNED, call.status)

        // 콜마너는 총매출 플랫폼 — 현금 콜 60,000원을 그대로 총매출로 쓰고 ÷0.8 역산하지 않는다
        val ride = AutoRideBuilder.build(
            terms = AutoRideBuilder.Terms(
                programId = "colmaner",
                feePercent = 20.0,
                tipFeePercent = 20.0,
                insurancePerCall = 1_500,
                employmentPercent = 0.0,
                netShown = false
            ),
            amount = call.amount,
            capturedAt = 1_700_000_000_000L,
            fromPlace = call.fromPlace,
            viaPlace = call.viaPlace,
            toPlace = call.toPlace,
            cutoffHour = 12,
            payment = call.payment
        )
        assertEquals("60,000원을 그대로 총매출로 — 75,000원으로 역산하지 않아요", 60_000, ride.gross)
        assertEquals("수수료 20% = 12,000원", 12_000, ride.feeAmount)
        assertEquals("60,000 − 12,000 − 보험 1,500 = 46,500원", 46_500, ride.net)
    }

    // ============================================================ v1.1.41 — 경유/ 머리표 · 경유 사슬 · 괄호 주소 (널리 감사)
    // 실기기 2026-12-26 20:07 로지D2 — 출발지 `경유/` + `정자동백궁프라자1차지하1층>이매동106-6>`,
    // 도착지 `서울 강남구 역삼동)역삼아이파크207동`, 40,000원.

    @Test
    fun `v1_1_41 - 경유 표시와 사슬이 붙은 로지 요약 줄도 출발 경유 도착으로 나눈다`() {
        val calls = CallScreenParser.parseAll(
            listOf(
                "로지D2", "경유/경유/정자동백궁프라자1차지하1층>이매동106-6> → 서울 강남구 역삼동)역삼아이파크207동",
                "40,000원", "배차완료", "현금"
            )
        )
        val dump = calls.joinToString { it.routeLabel }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("경유/경유/ 가 장소에 남으면 안 돼요: $dump", "정자동백궁프라자1차지하1층", call.fromPlace)
        assertEquals("이매동106-6", call.viaPlace)
        assertEquals("서울 강남구 역삼동)역삼아이파크207동", call.toPlace)
        assertTrue("경유 표시: $dump", call.hasViaBadge)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("이매동", PlaceNormalizer.shortViaList(call.viaPlace))
        assertEquals("역삼동", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_41 - 로지 목록 행의 경유 표시와 사슬도 같은 규칙으로 읽는다`() {
        val screen = listOf(
            "오더", "배차", "완료", "화면 전환", "빠른 설정", "거부",
            "거리", "출발지", "도착지",
            "5.3", "40Ⓚ경유/정자동백궁프라자1차지하1층>이매동106-6>", "과1)고)서울 강남구 역삼동)역삼아이파크207동",
            "19", "근처 기사님수", "거부오더", "보기"
        )
        val call = CallScreenParser.parseAll(screen).single()
        assertEquals(40_000, call.amount)
        assertEquals("정자동백궁프라자1차지하1층", call.fromPlace)
        assertEquals("이매동106-6", call.viaPlace)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("이매동", PlaceNormalizer.shortViaList(call.viaPlace))
        assertEquals("역삼동", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_41 - 티맵 경유지 이름 앞에 경유 표시가 붙어도 경유지를 잃지 않는다`() {
        val screen = listOf(
            "운행 시작 전", "성남시 분당구 정자동 25-1", "킨스타워",
            "경유1: 경유/죽전동", "e편한세상죽전프리미어포레아파트",
            "수원시 영통구 망포동 488", "망포동 488",
            "고객에게 전화", "길안내", "28,100 P", "배정취소"
        )
        val call = CallScreenParser.parseAll(screen).single()
        assertTrue("경유지에 죽전동: ${call.viaPlace}", call.viaPlace.contains("죽전동"))
        assertFalse("경유 표시가 경유지에 남으면 안 돼요: ${call.viaPlace}", call.viaPlace.contains("경유/"))
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("망포동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals("죽전동", PlaceNormalizer.shortViaList(call.viaPlace))
    }

    @Test
    fun `v1_1_41 - 카카오T 괄호 뒤 건물 이름이 붙은 도착지도 괄호 앞 동네를 쓴다`() {
        val screen = listOf(
            "운행 시작 전", "정자동", "백궁프라자", "고객에게 전화",
            "서울 강남구 역삼동)역삼아이파크207동", "고객님", "길안내", "28,100 P", "대기 종료", "배정취소", "경유지 추가"
        )
        val call = CallScreenParser.parseAll(screen).single()
        assertEquals("서울 강남구 역삼동)역삼아이파크207동", call.toPlace)
        assertEquals("역삼동", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_41 - 콜마너 리 번지와 상호 속 협동 을 동네 이름으로 오인하지 않는다`() {
        val screen = listOf(
            "출발지", "(제휴)보개농업협동조합", "도착지", "무극리 93", "요금", "60K",
            "운행 상태", "기사도착전", "도착알림"
        )
        val call = CallScreenParser.parseAll(screen).single()
        assertEquals(60_000, call.amount)
        assertEquals("무극리", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals("콜마너 상호가 업협동 으로 잘리면 안 돼요", "보개농업협동조합", PlaceNormalizer.shortArea(call.fromPlace))
    }

    // ============================================================ v1.1.44 — 고유 번호 · 공지사항 스냅샷

    /** `55086` — 콜마너 상세. `운행번호` 값이 두 줄로 접혀 온다: `198050332:An(카카오` / `ID:507618352)` */
    private fun colmanerDetail55086() = listOf(
        "위치 : 정자동 파빌리온골프장 잔액 : 24,000원", "고객전화", "상황실",
        "출발지", "경기 파주시 금촌동", "금촌동봉마담살롱",
        "도착지", "경기 파주시 법원읍", "법원읍웅담초교",
        "적요", "{후불37K|완료오전09시입금}/",
        "요금", "37,000원 (수익금:27,676원)", "현금", "0원",
        "입금합계", "합계 : 37,000원", "후불요금 : 37,000원",
        "차감합계", "합계 : 9,324원", "운행수수료 : 7,400원", "고용보험료 : 161원",
        "건당보험료 : 1,576원", "산재보험료 : 187원",
        "상황실 연락처", "16448830",
        "접수시간", "2026-12-27 오전02:58:52", "배차시간", "2026-12-27 오전02:58:54",
        "운행번호", "198050332:An(카카오", "ID:507618352)",
        "고객위치", "출도경로", "길안내"
    )

    @Test
    fun `v1_1_44 - 콜마너 운행번호 198050332 와 카카오 ID 507618352 를 고유 번호로 읽는다`() {
        val call = CallScreenParser.parseAll(colmanerDetail55086()).single()
        assertEquals(37_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertEquals("금촌동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("법원읍", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals("cm:ride:198050332|cm:kakao:507618352", call.externalKey)
    }

    @Test
    fun `v1_1_44 - 운행번호가 한 줄에 붙어 오거나 없는 카드도 올바로 읽는다`() {
        val noNumber = colmanerDetail55086()
            .filterNot { it == "운행번호" || it == "198050332:An(카카오" || it == "ID:507618352)" }
        val insertAt = noNumber.indexOf("고객위치")
        // 이름표와 값이 한 줄에 붙어 오는 화면
        val inline = noNumber.take(insertAt) + "운행번호 198050332:An(카카오 ID:507618352)" + noNumber.drop(insertAt)
        assertEquals("cm:ride:198050332|cm:kakao:507618352", CallScreenParser.parseAll(inline).single().externalKey)
        // 운행번호가 없는 카드
        assertEquals("", CallScreenParser.parseAll(noNumber).single().externalKey)
    }

    @Test
    fun `v1_1_44 - 카카오T 공지사항 창은 콜이 아니고 최근 읽은 콜 화면 스냅샷도 넘기지 않는다`() {
        // 실기기 캡처 `55082`·`55084` (2026-12-27 05:26, 카카오T 대리 공지사항 창)의 본문 모양
        val notice = listOf(
            "이영수 프리미엄 기사님", "공지사항", "2026.12.23", "더보기",
            "12/23 연말 이벤트 진행 안내",
            "안녕하세요, 카카오 T 대리팀입니다. 어느덧 한 해의 끝자락, 크리스마스를 앞둔 연말에도 고객의 안전한 귀가를 책임져주시는 기사님들께 감사의 마음을 전하고자 연말 이벤트를 준비했습니다.",
            "# 이벤트 일시 ▪ 12월 23일 (수) 20시 ~ 익일 01시",
            "# 참여 대상 ▪ 이벤트 시간 내 카카오 T 대리 앱콜을 수락 후 운행 완료 하신 모든 기사님",
            "※ 카카오 T 전화콜, 제휴콜, 제휴탁송콜 제외 ※ 예약콜의 경우 실제 이동을 시작한 시점이 기준입니다",
            "# 이벤트 참여 방법 - 이벤트 시간 내 카카오 T 대리 앱콜 수락 후 운행 완료 1콜당 교환권 1장 제공",
            "# 선물 리스트 ▪ 5,000P ▪ 프로단독배정권 1장",
            "# 교환권 사용 방법 ▪ 이벤트 기간 동안 기사앱 우측 상단 메뉴 > 교환권 사용하러 가기 를 통해 교환권을 사용하실 수 있습니다.",
            "※ 운행시작과 종료를 제시시간에 맞춰 처리해주세요. 비정상적인 운행거리 또는 운행시간일 경우 교환권이 지급되지 않을 수 있습니다.",
            "※ 운행 중 GPS 위치정보가 제대로 전송되지 않아 교환권 발급이 되지 않는 경우가 있습니다.",
            "﻿나의 예약", "0건", "콜 찾기 시작", "공지", "메뉴"
        )
        assertTrue("공지 전용 창인데 스냅샷을 넘깁니다", CallScreenParser.isNoticeOnlyScreen(notice))
        assertTrue("공지사항을 콜로 읽었어요", CallScreenParser.parseAll(notice).isEmpty())
        assertNull(CallScreenParser.parse(notice))

        // 콜 목록 위에 공지 배너가 한 줄 끽어 든 화면은 공지 전용이 아니다 — 스냅샷도 그대로 남긴다
        val withCall = listOf("카카오T 대리", "공지사항", "출발", "정자동", "도착", "역삼역", "예상요금 45,000원", "수락")
        assertFalse("콜 카드가 함께 보이면 공지 전용이 아닙니다", CallScreenParser.isNoticeOnlyScreen(withCall))
        assertNotNull(CallScreenParser.parse(withCall))
    }

    // ============================================================ v1.1.51 — 콜마너 `고객정보` 꺼트머리 `|`
    // 실기기 2026-12-29 05:19 ③ `용인구갈동 → 고산동`(콜마너): 주소 칸 끝에 칸 구분 기호 `|` 가 붙어 왔다
    //  — `용인구갈동.기흥ICT밸리A동||` · `광주고산동.오포자이디오브4블록405동|`.

    @Test
    fun `v1_1_51 - 콜마너 주소 끝 파이프를 떼고 읽는다`() {
        val screen = listOf(
            "콜마너", "출발지", "용인구갈동.기흥ICT밸리A동||",
            "도착지", "광주고산동.오포자이디오브4블록405동|",
            "요금", "50K", "운행 상태", "기사도착전", "도착알림"
        )
        val call = CallScreenParser.parseAll(screen).single()
        assertEquals("용인구갈동.기흥ICT밸리A동", call.fromPlace)
        assertEquals("광주고산동.오포자이디오브4블록405동", call.toPlace)
        assertEquals("구갈동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("고산동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(50_000, call.amount)
        assertFalse("주소에 파이프가 남으면 안 됩니다", call.fromPlace.contains('|') || call.toPlace.contains('|'))
    }

    // ============================================================ v1.1.56 — 콜마너2 `202동~205동` 물결표를 구간으로 읽던 문제
    // 실기기 2027-01-01 22:51 (콜마너2 `com.callmanerdriver2sharp2`, 지사명 카카오T대리):
    //  도착지 `구미동/까치마을 2단지 202동~205동 지` 의 숫자 범위 물결표를 `tildeRoute` 가 갈라
    //  장부에 `구미동 → 205동 지`(22:49 카카오 화면은 `까치마을 → 205동 지하1층…`)가 들어갔다.
    //  사용자: `"아냐두개잡은건맞아"` · `"카카오어플은취소되고 다시콜마너로잡은거야"` — 두 건이 따로 잡힌 것은 정상.

    /** 실기기 `최근 읽은 콜 화면` 그대로 — 콜마너2 기사용, 01-01 22:53:16, 30줄 */
    private fun callmaner2LiveDetail20270101() = listOf(
        "위치 : 신현동 모란곰창집신현점 잔액 : 60,158원",
        "조회",
        "함께 가기 등록",
        "고객전화",
        "상황실",
        "고객위치",
        "출도경로",
        "길안내",
        "배차 취소",
        "배차 취소",
        "운행 시작",
        "전체",
        "~",
        "더 보기",
        "건수",
        "1",
        "운행요금",
        "40,000",
        "수수료",
        "8,000",
        "2027-01-01 22:51:15",
        "출발지",
        "후불)(제휴)신현리1차현대모닝사이드2단지아",
        "도착지",
        "구미동/까치마을 2단지 202동~205동 지",
        "요금",
        "26K",
        "운행 상태",
        "기사도착전",
        "도착알림 >"
    )

    /** 실기기 배차 상세 화면 그대로 — 콜마너2, 지사명 `카카오T대리(카카오T대리)` (입금합계까지 보이는 상세) */
    private fun callmaner2KakaoDetail20270101() = listOf(
        "포읍 현대모닝사이드1차2단지아파트(20",
        "고객전화",
        "상황실",
        "지사명",
        "카카오T대리(카카오T대리)",
        "고객명",
        "***",
        "출발지",
        "후)경기 광주시 신현동",
        "후불)",
        "(제휴)신현리1차현대모닝사이드2단지아",
        "도착지",
        "경기 성남시분당구 구미동",
        "구미동/까치마을 2단지 202동~205동",
        "지",
        "출도",
        "경로거리 : 8.3km",
        "(예상소요시간 : 16분)",
        "적요",
        "{후불26K]완료오전09시입금} /",
        "요금",
        "26,000원 (예상 수익금:20,555원)",
        "현금",
        "0원",
        "입금합계",
        "합계 : 26,000원",
        "예상 후불요금 : 26,000원",
        "합계 : 5,445원",
        "고객위치",
        "출도경로",
        "길안내",
        "배차 취소",
        "운행 시작"
    )

    @Test
    fun `v1_1_56 - 콜마너2 최근 읽은 콜 화면 30줄을 그대로 읽으면 신현리에서 구미동이다`() {
        val calls = CallScreenParser.parseAll(callmaner2LiveDetail20270101())
        val dump = calls.joinToString { "${it.routeLabel}=${it.amount}/${it.status.id}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("(제휴)신현리1차현대모닝사이드2단지아", call.fromPlace)
        assertEquals("구미동/까치마을 2단지 202동~205동 지", call.toPlace)
        assertEquals("신현리1차현대모닝사이드2단지아", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("구미동", PlaceNormalizer.shortArea(call.toPlace))
        // 요금은 이 카드의 `26K` — 위 배경 줄의 `운행요금 40,000` 이 아니다
        assertEquals("요금은 26,000원이어야 해요: $dump", 26_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertFalse("205동이 출발지로 읽히면 안 됩니다", call.fromPlace.contains("205동"))
        assertFalse("경로 거리 줄이 섞이면 안 됩니다", call.toPlace.contains("km"))
    }

    @Test
    fun `v1_1_56 - 콜마너2 상세에 운행 상태 줄이 아직 없던 순간에도 신현리에서 구미동이다`() {
        // 22:51 잡힌 직후처럼 `운행 상태`·`기사도착전`·`도착알림` 이 아직 그려지지 않은 화면
        val noStatus = callmaner2LiveDetail20270101()
            .filterNot { it == "운행 상태" || it == "기사도착전" || it == "도착알림 >" }
        // `운행 시작` 단추까지 없던 순간(배차 직후)
        val noLive = noStatus.filterNot { it == "운행 시작" }
        listOf(noStatus, noLive).forEachIndexed { n, screen ->
            val call = CallScreenParser.parseAll(screen).single()
            val dump = "${n}: ${call.routeLabel}=${call.amount}/${call.status.id}/${call.payment}"
            assertEquals("(제휴)신현리1차현대모닝사이드2단지아", call.fromPlace)
            assertEquals("구미동/까치마을 2단지 202동~205동 지", call.toPlace)
            assertEquals("구미동", PlaceNormalizer.shortArea(call.toPlace))
            assertEquals("요금은 26,000원이어야 해요: $dump", 26_000, call.amount)
            assertEquals(PaymentType.CARD, call.payment)
            assertEquals(CallStatus.ASSIGNED, call.status)
        }
    }

    @Test
    fun `v1_1_56 - 콜마너2 배차 상세(지사명 카카오T대리)는 신현동에서 구미동이다`() {
        val calls = CallScreenParser.parseAll(callmaner2KakaoDetail20270101())
        val dump = calls.joinToString { "${it.routeLabel}=${it.amount}/${it.status.id}/${it.payment}" }
        assertEquals("한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("경기 광주시 신현동", call.fromPlace)
        assertEquals("경기 성남시분당구 구미동", call.toPlace)
        assertEquals("신현동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("구미동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals("요금은 26,000원이어야 해요: $dump", 26_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_1_56 - 숫자 범위 물결표는 구간이 아니다`() {
        // 건물 동·호·층·번·단지·시각·분 같은 범위는 출발지·도착지 두 곳으로 갈라 읽지 않는다
        val ranges = listOf(
            "구미동/까치마을 2단지 202동~205동 지",
            "까치마을 101동~103동",
            "현대아파트 2층~3층",
            "래미안 101호~105호",
            "아파트 1단지~2단지",
            "상가 1번~3번",
            "행사 10시~12시"
        )
        ranges.forEach { line ->
            val call = CallScreenParser.parseAll(listOf("출발지", line, "도착지", "야탑동", "요금", "30K")).single()
            assertEquals("범위 줄이 통째로 출발지여야 해요: $line", line, call.fromPlace)
            assertEquals("도착지는 이름표 값을 따라야 해요: $line", "야탑동", call.toPlace)
            assertTrue("화살표 없는 이름표 화면에서 범위 줄만으로 콜이 생기면 안 됩니다: $line",
                CallScreenParser.parseAll(listOf(line, "30,000원")).isEmpty())
        }
        // 시간·분 범위 줄도 구간을 만들지 않는다 (`분` 꼬리는 장소 정리가 이미 떼어 낸다)
        assertTrue(CallScreenParser.parseAll(listOf("예상 2~3분", "30,000원")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("약 3.2km ~ 12분", "32,000원")).isEmpty())
        // 진짜 물결표 구간은 그대로 읽는다
        val route = CallScreenParser.parseAll(listOf("콜마너", "정자동 ~ 역삼역", "30,000원")).single()
        assertEquals("정자동", route.fromPlace)
        assertEquals("역삼역", route.toPlace)
        assertEquals(30_000, route.amount)
        val route2 = CallScreenParser.parseAll(listOf("콜마너", "수내역~판교역", "25,000원")).single()
        assertEquals("수내역", route2.fromPlace)
        assertEquals("판교역", route2.toPlace)
    }

    // ============================================================ v1.1.57 — 콜마너 메뉴·로딩 문구와 결제+요금 칸을 장소로 읽던 문제
    // 실기기 2027-01-02 12:20 캡처 (`56084`) — 장부 `오늘` 화면:
    //  · 22:55 `조회중 → 일반 설정` (콜마너 `대리 현금` 0원)
    //  · 23:00 `일반 설정 → 창신타운/대박...` (콜마너 60,000원)
    //  · 00:08 `일반 설정 → 복합30K` (30,000원) · `00:0? 일반 설정 → 복합33K` (33,000원)

    @Test
    fun `v1_1_57 - 조회중·일반 설정 같은 로딩·설정 문구는 장소가 아니다`() {
        val noise = listOf(
            "조회중", "조회 중", "검색중", "검색 중", "로딩중", "로딩 중", "확인중", "확인 중",
            "일반 설정", "일반설정", "기본 설정", "기본설정", "상세 설정", "상세설정", "일반 설정 >"
        )
        noise.forEach { word ->
            val asFrom = CallScreenParser.parseAll(listOf("콜마너", "$word → 역삼역", "30,000원", "현금"))
            assertTrue("$word 가 출발지로 읽히면 안 됩니다: ${asFrom.map { it.routeLabel }}", asFrom.isEmpty())
            val asTo = CallScreenParser.parseAll(listOf("콜마너", "정자동 → $word", "30,000원", "현금"))
            assertTrue("$word 가 도착지로 읽히면 안 됩니다: ${asTo.map { it.routeLabel }}", asTo.isEmpty())
        }
    }

    @Test
    fun `v1_1_57 - 조회중 에서 일반 설정 으로 읽히던 0원 가짜 콜은 저장되지 않는다`() {
        // 콜마너 잡은 콜 상세처럼 `운행 상태`·`운행시작`·`배차 취소` 가 함께 있어도 0원 자동 입력이 되면 안 된다
        val screen = listOf(
            "콜마너", "조회중 → 일반 설정", "대리", "현금", "0원",
            "운행 상태", "운행시작", "배차 취소", "고객전화", "상황실", "출도경로"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertTrue("가짜 0원 콜이 만들어졌어요: ${calls.map { it.routeLabel }}", calls.isEmpty())
        assertNull(CallScreenParser.parse(screen))
        // 줄이 나뉘어 들어와도 같다
        assertTrue(CallScreenParser.parseAll(listOf("콜마너", "조회 중", "→", "일반설정", "0원")).isEmpty())
    }

    @Test
    fun `v1_1_57 - 일반 설정 이 출발지가 되던 60K·복합30K·복합33K 콜은 장소가 없다`() {
        val screens = listOf(
            listOf(
                "콜마너", "일반 설정 → 창신타운/대박...", "60,000원", "대리", "현금",
                "고객전화", "상황실", "출도경로", "배차 취소", "운행 상태", "운행시작"
            ),
            listOf("콜마너", "일반 설정 → 복합30K", "30,000원", "대리", "후불", "운행 상태", "운행시작"),
            listOf("콜마너", "일반 설정 → 복합33K", "33,000원", "대리", "후불", "운행 상태", "운행시작")
        )
        screens.forEach { screen ->
            val calls = CallScreenParser.parseAll(screen)
            assertTrue(
                "설정 메뉴·결제 문구가 섞인 콜이 만들어졌어요: ${calls.map { "${it.routeLabel}=${it.amount}" }}",
                calls.isEmpty()
            )
            assertTrue(calls.none { it.fromPlace == "일반 설정" || it.toPlace == "일반 설정" })
        }
    }

    @Test
    fun `v1_1_57 - 복합30K 복합 33K 복합 30,000원 같은 결제+요금 칸은 장소가 아니다`() {
        val tokens = listOf(
            "복합30K", "복합 30K", "복합33K", "복합 33K", "복합30,000", "복합 30,000원",
            "현금 35K", "카드40K", "후불35K", "선불 20K", "계좌 30,000원"
        )
        tokens.forEach { token ->
            val asFrom = CallScreenParser.parseAll(listOf("콜마너", "$token → 역삼역", "30,000원", "현금"))
            assertTrue("$token 이 출발지로 읽히면 안 됩니다: ${asFrom.map { it.routeLabel }}", asFrom.isEmpty())
            val asTo = CallScreenParser.parseAll(listOf("콜마너", "정자동 → $token", "30,000원", "현금"))
            assertTrue("$token 이 도착지로 읽히면 안 됩니다: ${asTo.map { it.routeLabel }}", asTo.isEmpty())
        }
    }

    @Test
    fun `v1_1_57 - 복합30K 요금 칸의 금액 읽기는 그대로다`() {
        val k = CallScreenParser.parseAll(listOf("콜마너", "정자동 → 역삼역", "복합30K", "현금")).single()
        assertEquals("정자동", k.fromPlace)
        assertEquals("역삼역", k.toPlace)
        assertEquals(30_000, k.amount)
        val comma = CallScreenParser.parseAll(listOf("콜마너", "정자동 → 역삼역", "복합 33,000원", "후불")).single()
        assertEquals(33_000, comma.amount)
        val spaced = CallScreenParser.parseAll(listOf("콜마너", "정자동 → 역삼역", "복합 33K", "후불")).single()
        assertEquals(33_000, spaced.amount)
    }

    @Test
    fun `v1_1_57 - 지명 안의 복합은 그대로 장소다`() {
        val bus = CallScreenParser.parseAll(listOf("콜마너", "복합터미널 → 동대구역", "30,000원", "현금")).single()
        assertEquals("복합터미널", bus.fromPlace)
        assertEquals("동대구역", bus.toPlace)
        assertEquals(30_000, bus.amount)
        val gimpo = CallScreenParser.parseAll(listOf("콜마너", "김포복합환승센터 → 강남역", "45,000원", "현금")).single()
        assertEquals("김포복합환승센터", gimpo.fromPlace)
        assertEquals("강남역", gimpo.toPlace)
        assertEquals(45_000, gimpo.amount)
    }

    // ============================================================ v1.1.58 — 카카오T 경유 추가 화면의 `있음`·`입력`
    // 실기기 제보(2027-01-02 02:29 캡처 `56097`): 02:02 `정자동 → 보정동`(카카오T 대리 후불 · 24,000원)을 타던 중
    // 사용자가 카카오T 대리 기사용(`com.kakao.wheel.driver`)에서 경유를 넣으려다 경유 추가 화면을 열었고,
    // 그 화면의 칸 이름표가 떨어진 `있음`·`입력` 이 `02:07 보정동 → 있음 → 입력`(30,000원) 이라는 가짜 운행이 됐다.
    // 경유 당시 원문은 대기 화면으로 덮여 남아 있지 않아, 이름표가 떨어진 꼴과 붙여 쓴 꼴을 모두 흉내 낸다.

    @Test
    fun `v1_1_58 - 카카오T 경유 추가 화면의 있음·없음·입력·추가 는 출발지도 도착지도 되지 않는다`() {
        val tokens = listOf(
            "있음", "없음", "입력", "미입력", "추가",
            "경유있음", "경유없음", "경유지있음", "경유지없음", "경유지추가", "경유지입력",
            "도착지입력", "출발지입력", "경 유 있 음", "입력 "
        )
        tokens.forEach { token ->
            val asFrom = CallScreenParser.parseAll(
                listOf("카카오T 대리", "$token → 보정동", "30,000원", "대리", "후불")
            )
            assertTrue("`$token` 이 출발지로 읽히면 안 됩니다: ${asFrom.map { it.routeLabel }}", asFrom.isEmpty())
            val asTo = CallScreenParser.parseAll(
                listOf("카카오T 대리", "보정동 → $token", "30,000원", "대리", "후불")
            )
            assertTrue("`$token` 이 도착지로 읽히면 안 됩니다: ${asTo.map { it.routeLabel }}", asTo.isEmpty())
            val asVia = CallScreenParser.parseAll(
                listOf("카카오T 대리", "정자동 → $token", "30,000원", "대리", "후불")
            )
            assertTrue("`$token` 이 도착지로 읽히면 안 됩니다(경유 자리): ${asVia.map { it.routeLabel }}", asVia.isEmpty())
        }
    }

    @Test
    fun `v1_1_58 - 02시07분 보정동 → 있음 → 입력 화면은 새 운행으로 읽히지 않는다`() {
        // 기기 캡처(오늘 화면)에 그대로 남은 잘못된 줄 모양 — 24,000원이 ÷0.8 역산돼 30,000원으로 찍혔다
        val shown = listOf("02:07", "보정동 → 있음 → 입력", "30,000원", "카카오T 대리 후불")
        assertTrue(
            "24,000원짜리 경유 추가 화면도 콜이 아닙니다: ${CallScreenParser.parseAll(listOf("보정동 → 있음 → 입력", "24,000원", "후불")).map { it.routeLabel }}",
            CallScreenParser.parseAll(listOf("보정동 → 있음 → 입력", "24,000원", "후불")).isEmpty()
        )
        assertTrue(
            "`보정동 → 있음 → 입력` 이 콜로 읽히면 안 됩니다: ${CallScreenParser.parseAll(shown).map { it.routeLabel }}",
            CallScreenParser.parseAll(shown).isEmpty()
        )
        assertNull("`보정동 → 있음 → 입력` 이 콜이 되면 안 됩니다", CallScreenParser.parse(shown))

        // 칸 이름표가 붙은 모양 그대로 — `경유지 있음` → 이름표가 떨어져 `있음`, `도착지 입력` → `입력`
        val labeled = listOf(
            "카카오T 대리",
            "콜",
            "보정동 → 경유지 있음 → 도착지 입력",
            "24,000원",
            "대리",
            "후불"
        )
        assertTrue(
            "`경유지 있음`·`도착지 입력` 이 장소가 되면 안 됩니다: ${CallScreenParser.parseAll(labeled).map { it.routeLabel }}",
            CallScreenParser.parseAll(labeled).isEmpty()
        )

        // 줄이 나뉘어 `경유지 있음` / `도착지 입력` 만 있는 중간 화면
        val formOnly = listOf("카카오T 대리", "경유지 있음", "도착지 입력", "30,000원", "후불")
        assertTrue(
            "경유 추가 폼만 있는 화면은 콜이 아닙니다: ${CallScreenParser.parseAll(formOnly).map { it.routeLabel }}",
            CallScreenParser.parseAll(formOnly).isEmpty()
        )
    }

    @Test
    fun `v1_1_58 - 있음·입력·추가 가 지명 안에 들어 있으면 그대로 장소다`() {
        val a = CallScreenParser.parseAll(listOf("카카오T 대리", "정자동 → 추가식당", "30,000원", "후불")).single()
        assertEquals("정자동", a.fromPlace)
        assertEquals("추가식당", a.toPlace)
        assertEquals(30_000, a.amount)
        val b = CallScreenParser.parseAll(listOf("카카오T 대리", "보정동 → 있음마트", "30,000원", "후불")).single()
        assertEquals("있음마트", b.toPlace)
        val c = CallScreenParser.parseAll(listOf("카카오T 대리", "입력약국 → 구미동", "30,000원", "후불")).single()
        assertEquals("입력약국", c.fromPlace)
        assertEquals("구미동", c.toPlace)
    }

    @Test
    fun `v1_1_58 - 진짜 경유 콜 읽기는 그대로다`() {
        // 화살표 한 줄: 출발 → 경유 → 도착
        val call = CallScreenParser.parseAll(
            listOf("카카오T 대리", "정자동 → 서현역 → 수원역", "55,000원", "대리", "후불")
        ).single()
        assertEquals("정자동", call.fromPlace)
        assertEquals("서현역", call.viaPlace)
        assertEquals("수원역", call.toPlace)
        assertEquals(55_000, call.amount)
        // 이름표: 출발 / 경유 / 도착
        val labeled = CallScreenParser.parseAll(
            listOf("카카오T 대리", "출발", "정자동", "경유", "서현역", "도착", "수원역", "요금 55,000원", "후불")
        ).single()
        assertEquals("정자동", labeled.fromPlace)
        assertEquals("서현역", labeled.viaPlace)
        assertEquals("수원역", labeled.toPlace)
        // 카카오T 운행 시작 전 화면의 `경유지 추가` 단추는 원래처럼 콜을 깨지 않는다
        val withAddButton = CallScreenParser.parse(
            listOf(
                "운행 시작 전", "문정동", "탁사발 두부공방 문정역점", "고객에게 전화",
                "경기 하남시 학암동", "위례중흥S-클래스아파트", "길안내", "28,100 P",
                "대기 종료", "배정취소", "경유지 추가"
            )
        )
        assertNotNull(withAddButton)
        assertEquals("문정동", withAddButton!!.fromPlace)
        assertEquals("경기 하남시 학암동", withAddButton.toPlace)
    }

    @Test
    fun `v1_1_58 - 경유 추가 입력 폼 화면은 구간·총 요금 24,000원이 같이 보여도 콜이 아니다`() {
        // 경유 추가 화면에 원래 구간과 총 요금이 함께 보이는 모양 — 이 24,000원을 카카오T 후불 실제수익으로 보고
        // ÷0.8 역산하면 30,000원이 된다 (실기기 02:07 `보정동 → 있음 → 입력 30,000원`). 입력 폼 화면은 콜이 아니다.
        val form = listOf(
            "카카오T 대리", "정자동 → 보정동", "24,000원", "카드 | 확정",
            "경유지 있음", "도착지 입력", "대리", "후불"
        )
        assertTrue(
            "입력 폼 화면이 콜로 읽히면 24,000원이 30,000원으로 역산됩니다: ${CallScreenParser.parseAll(form).map { it.routeLabel to it.amount }}",
            CallScreenParser.parseAll(form).isEmpty()
        )
        assertNull(CallScreenParser.parse(form))
        // `도착지 입력` 이 없이 `입력` 자리표시 하나만 있어도 입력 폼 화면이다
        assertTrue(
            CallScreenParser.parseAll(listOf("카카오T 대리", "정자동 → 보정동", "24,000원", "후불", "입력")).isEmpty()
        )
        // `특이사항 입력` 같은 이름표는 입력 폼 글자가 아니다 — 정상 카카오T 후불 카드는 그대로 읽는다
        val normal = listOf("카카오T 대리", "정자동 → 역삼역", "19,200 P", "카드 | 확정", "배차완료", "특이사항 입력")
        val call = CallScreenParser.parseAll(normal).single()
        assertEquals("정자동", call.fromPlace)
        assertEquals("역삼역", call.toPlace)
        assertEquals("카카오T 후불 화면 금액은 실제수익 그대로다", 19_200, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
    }

    // ============================================================ v1.1.60 — 콜마너2 새 홈·콜리스트 화면과 `자동`·0원 오인식
    // 실기기 제보 2027-01-02 16:01 (`attachments/2027-01-02/56129`·`56131`·`56133`, 녹화 `56135`):
    //  · 장부 `오늘` 화면: `16:01 콜마너 → 자동` (콜마너 · 대리 · 현금) `0원` · `실수익 0원`, `잡은 콜 1건 콜마너2 → 자동`
    //  · `최근 읽은 콜 화면` 16:03:37 (`콜마너분할` · `com.jway.partition` · 4줄):
    //      `콜마너 분할` / `종료 하시겠습니까.` / `예` / `아니요`
    //  · 16:04 새 콜마너2 홈(`56133`): `● 출근`(또는 `● 콜 대기`), `도착 자동`·`일반 자동`, `콜 수요 지도`,
    //      `케어플러스 적용 중`, `자동+콜리스트`, `콜리스트만 보기`
    //  · 콜리스트 로딩(녹화 `56135`): `최신` · `5km` · `일반 설정` /
    //      `(1열) 거리 요금 출발지 (2열) 운행시간 도착지` / `조회중·`
    // 사용자: `"콜마너가좀바껴서그런지이게잡혔네"`
    //
    // 원인: 새 콜리스트 머리 줄(28자, `출발지`·`도착지`·`요금` 포함)이 한 줄 배차 표 머리([fareHeaderIndex] 2번)로
    //  읽혀 아래 `콜마너2`(앱 이름) · `도착 자동`(→ cleanPlace 가 `도착` 을 떼 `자동`)이 배차 표 행이 됐다.
    //  표 행은 상태가 늘 `ASSIGNED`([tableStatus])이고 0원도 살리므로(`draft.assignedTable`), 0원 `잡은 콜` 이 장부에 들어갔다.

    /** 실기기 캡처 `56133` 의 새 콜마너2 홈 화면을 위에서 아래로 그대로 옮긴 목록 */
    private fun callmaner2Home20270102() = listOf(
        "콜마너2",
        "정자동 신한은행(신한PWM분당센터지점) | 잔액 79,200원",
        "Q&A",
        "케어플러스가 궁금하신가요?",
        "자세히 알려드려요",
        "자세히보기 >",
        "공지사항",
        "전체보기 >",
        "다 끝난 운행인데 눈·비 때문에 억울하게 톡박 쓰지 …",
        "[안내] 콜마너 고객센터 운영 시간 단축 안내(12/22)",
        "● 출근",
        "정자동",
        "신한은행(신한PWM분당센터지점)",
        "↗ 북동쪽 · 50m",
        "케어플러스 적용 중",
        "혜택 보기 >",
        "콜 수요 지도",
        "사용 중 >",
        "도착 자동",
        "연계",
        "좌표 시군구 29개 >",
        "일반 자동",
        "요금 전체",
        "5.0km 이내 >",
        "자동+콜리스트",
        "콜리스트만 보기"
    )

    /** 실기기 녹화 `56135` 의 콜리스트 로딩 화면 — 이 머리 줄 아래에 콜마너2·도착 자동 이 같이 읽혔다 */
    private fun callmaner2ListLoading20270102(tail: List<String>) = listOf(
        "정자동 신한은행(신한PWM분당센터지점) | 잔액 79,200원",
        "최신",
        "5km",
        "일반 설정",
        "(1열) 거리 요금 출발지 (2열) 운행시간 도착지",
        "조회중·"
    ) + tail

    @Test
    fun `v1_1_60 - 콜마너2 새 홈 화면 56133 은 출근·콜 대기 어느 쪽이어도 콜이 아니다`() {
        val home = callmaner2Home20270102()
        listOf(
            home,
            home.map { if (it == "● 출근") "● 콜 대기" else it },
            // 하단 단추가 아직 안 그려진 순간(토글만 있는 화면)
            home.filterNot { it == "자동+콜리스트" || it == "콜리스트만 보기" },
            // 홈 화면 맨 위 앱 이름 없이 토글·카드만 읽힌 순간
            home.filterNot { it == "콜마너2" }
        ).forEachIndexed { n, screen ->
            val dump = CallScreenParser.parseAll(screen).joinToString { "${it.routeLabel}=${it.amount}/${it.status.id}" }
            assertTrue("콜마너2 홈 화면($n)이 콜로 읽혔어요: $dump", CallScreenParser.parseAll(screen).isEmpty())
            assertNull("콜마너2 홈 화면($n)이 콜이 됐어요", CallScreenParser.parse(screen))
        }
    }

    @Test
    fun `v1_1_60 - 콜리스트 로딩 머리 줄 아래 콜마너2·도착 자동 이 0원 잡은 콜이 되지 않는다`() {
        // 제보 그대로: `16:01 콜마너 → 자동` 0원 · `잡은 콜 1건 콜마너2 → 자동`
        val screens = listOf(
            callmaner2ListLoading20270102(
                listOf("콜마너2", "도착 자동", "일반 자동", "콜리스트만 보기", "자동+콜리스트")
            ),
            callmaner2ListLoading20270102(listOf("콜마너2", "도착 자동", "일반 자동")),
            callmaner2ListLoading20270102(listOf("콜마너2", "자동")),
            callmaner2ListLoading20270102(listOf("콜마너2", "도착 자동", "대리", "현금", "0원")),
            // 로딩 글자가 빠지고 머리 줄 바로 아래에 온 순간
            listOf(
                "정자동 신한은행(신한PWM분당센터지점) | 잔액 79,200원",
                "최신", "5km", "일반 설정",
                "(1열) 거리 요금 출발지 (2열) 운행시간 도착지",
                "콜마너2", "도착 자동"
            )
        )
        screens.forEachIndexed { n, screen ->
            val calls = CallScreenParser.parseAll(screen)
            val dump = calls.joinToString { "${it.fromPlace} → ${it.toPlace} ${it.amount}원 ${it.status}" }
            assertTrue("새 콜리스트 로딩 화면($n)에서 가짜 콜이 만들어졌어요: $dump", calls.isEmpty())
            assertTrue("출발지가 콜마너2 면 안 됩니다($n): $dump", calls.none { it.fromPlace == "콜마너2" || it.fromPlace == "콜마너" })
            assertTrue("도착지가 자동 이면 안 됩니다($n): $dump", calls.none { it.toPlace == "자동" })
            assertNull(CallScreenParser.parse(screen))
        }
        // 머리 줄 자체도 장소가 아니다
        assertTrue(
            "콜리스트 머리 줄이 장소가 됐어요",
            CallScreenParser.parseAll(listOf("콜마너2", "(1열) 거리 요금 출발지 (2열) 운행시간 도착지", "30,000원")).isEmpty()
        )
        assertTrue(
            "운행시간 도착지 머리 줄이 장소가 됐어요",
            CallScreenParser.parseAll(listOf("콜마너2", "거리 요금 출발지 운행시간 도착지", "30,000원")).isEmpty()
        )
    }

    @Test
    fun `v1_1_60 - 콜마너 분할 종료 하시겠습니까 팝업은 콜이 아니다`() {
        // 실기기 `최근 읽은 콜 화면` 16:03:37 그대로 (콜마너분할 · com.jway.partition · 4줄)
        val dialog = listOf("콜마너 분할", "종료 하시겠습니까.", "예", "아니요")
        assertTrue("종료 팝업이 콜이 됐어요: ${CallScreenParser.parseAll(dialog).map { it.routeLabel }}", CallScreenParser.parseAll(dialog).isEmpty())
        assertNull(CallScreenParser.parse(dialog))
        // 요금·앱 이름이 곁에 섞여 와도 팝업 화면은 콜이 아니다
        listOf(
            dialog + listOf("0원", "현금", "콜마너2"),
            listOf("콜마너2") + dialog + listOf("30,000원"),
            listOf("콜마너2", "콜마너 분할", "종료하시겠습니까?", "예", "아니요", "자동")
        ).forEachIndexed { n, screen ->
            assertTrue("종료 팝업($n)이 콜이 됐어요", CallScreenParser.parseAll(screen).isEmpty())
        }
        // 토스트 `종료하려면 한번 더 누르세요.` 도 콜이 아니다
        assertTrue(CallScreenParser.parseAll(listOf("콜마너2", "종료하려면 한번 더 누르세요.")).isEmpty())
    }

    @Test
    fun `v1_1_60 - 자동 수동 콜마너2 같은 콜마너2 UI 낱말은 출발지 도착지가 되지 않는다`() {
        val tokens = listOf(
            "자동", "수동", "콜마너", "콜마너2", "콜마너3", "콜마너 분할", "콜마너분할",
            "일반 자동", "도착 자동", "연계", "요금 전체", "콜 수요 지도", "콜리스트만 보기",
            "자동+콜리스트", "케어플러스 적용 중", "케어플러스", "종료", "아니요", "출근", "콜 대기",
            "● 출근", "사용 중", "혜택 보기", "자세히보기", "전체보기"
        )
        tokens.forEach { token ->
            val asFrom = CallScreenParser.parseAll(listOf("콜마너", "$token → 역삼역", "30,000원", "현금"))
            assertTrue("`$token` 이 출발지로 읽히면 안 됩니다: ${asFrom.map { it.routeLabel }}", asFrom.isEmpty())
            val asTo = CallScreenParser.parseAll(listOf("콜마너", "정자동 → $token", "30,000원", "현금"))
            assertTrue("`$token` 이 도착지로 읽히면 안 됩니다: ${asTo.map { it.routeLabel }}", asTo.isEmpty())
            val asVia = CallScreenParser.parseAll(listOf("콜마너", "정자동 → $token → 역삼역", "30,000원", "현금"))
            assertTrue("`$token` 이 경유지로 읽히면 안 됩니다: ${asVia.map { it.routeLabel }}", asVia.all { it.viaPlace.isBlank() })
        }
    }

    @Test
    fun `v1_1_60 - 지명 안에 들어간 자동·콜마너 는 그대로 장소다`() {
        val a = CallScreenParser.parseAll(listOf("콜마너", "현대자동차블루핸즈 개포점 → 역삼역", "30,000원", "현금")).single()
        assertEquals("현대자동차블루핸즈 개포점", a.fromPlace)
        assertEquals("역삼역", a.toPlace)
        assertEquals(30_000, a.amount)
        val b = CallScreenParser.parseAll(listOf("콜마너", "정자동 → 자동차정비", "30,000원", "현금")).single()
        assertEquals("정자동", b.fromPlace)
        assertEquals("자동차정비", b.toPlace)
        // 기존 콜마너 정상 콜 읽기는 그대로다 (앱 이름 줄 `콜마너` 는 장소가 아니지만 콜은 살아 있다)
        val normal = CallScreenParser.parseAll(listOf("콜마너", "정자동 ~ 역삼역", "30,000원")).single()
        assertEquals("정자동", normal.fromPlace)
        assertEquals("역삼역", normal.toPlace)
        assertEquals(30_000, normal.amount)
    }

    @Test
    fun `v1_1_60 - 잔액 79,200원 은 0원 표시가 아니다 - 0원 빈 화면을 살리지 않는다`() {
        // 콜마너2 홈 마키바의 `잔액 79,200원` 은 `0원` 이라는 글자가 들어 있어 0원 표시로 읽혔다.
        // 0원 표시가 없고 배차 낱말도 없는 이 화면은 0원 콜로 살리면 안 된다.
        val balanceOnly = listOf(
            "콜마너", "정자동 신한은행(신한PWM분당센터지점) | 잔액 79,200원",
            "출발지", "정자동", "도착지", "역삼역", "취소요청", "완료", "대기"
        )
        val dump = CallScreenParser.parseAll(balanceOnly).joinToString { "${it.routeLabel}=${it.amount}/$it.status" }
        assertTrue("잔액 79,200원 이 0원 표시가 되어 빈 콜이 살아났어요: $dump", CallScreenParser.parseAll(balanceOnly).isEmpty())
        // 진짜 `현금 0원`·`요금 0원` 후불 콜은 그대로 살아 있다
        val realZero = listOf(
            "콜마너", "출발지", "즉후)분당금곡동", "도착지", "서울 강남구 개포동",
            "요금", "0원", "현금", "0원", "예상 후불요금 : 0원",
            "운행 상태", "운행시작 >", "고객전화", "배차 취소", "출도"
        )
        val zero = CallScreenParser.parseAll(realZero).single()
        assertEquals("분당금곡동", zero.fromPlace)
        assertEquals("서울 강남구 개포동", zero.toPlace)
        assertEquals(0, zero.amount)
        assertEquals(CallStatus.ASSIGNED, zero.status)
        assertEquals(PaymentType.CARD, zero.payment)
    }

    // ============================================================ v1.1.61 — 콜마너2 새 2줄 콜리스트 (거리·요금·출발지 / 운행시간·도착지)
    // 실기기 제보 2027-01-02 (`attachments/2027-01-02/56140` 위쪽 콜 3건 + 아래쪽 조회중, `56142` 위·아래 둘 다 조회중):
    //  · 56140: 상단 `정자역4번출입구 | 잔액 14,000원 자동` / `최신` `10km` `일반 설정` /
    //      `(1열) 거리 요금 출발지 (2열) 운행시간 도착지` 아래
    //      `9.7 현금20K 상대원동 왕십리곱창` + `17분 (성남시수정구)위례35단지` (3건) / 하단 `… 잔액 79,247원` 창은 `조회중`
    //  · 56142: 위·아래 두 창 모두 `조회중・・・` / `조회중` — 콜 0건
    //  · v1.1.60 파서는 이 새 콜리스트를 하나도 읽지 못했다(합쳐진 줄 0건 · 칸별 분리 0건):
    //    머리가 한 줄이라 옛 5칸 표(`isColumnTable`: 칸 이름이 각각 따로 선 줄)가 아니고, 행도 화살표·이름표가 아니라
    //    거리·요금·운행시간 칸이라 일반 규칙에 걸리지 않았다. 칸별로 쪼개져 오면 `normalize` 가 같은 `현금20K` 칸을
    //    한 번만 남겨 뒤 행이 더 어긋났다. `isCallmanerHomeScreen` 은 이 화면을 막지 않는다(`자동`·`일반 설정` 은 홈 낱말이 아니다).
    //  → 머리 줄이 보이고 배차 상세 신호가 없으면 정리 전 원문 줄을 전용 파서로 읽는다.

    private val cm2ListHeader20270102 = "(1열) 거리 요금 출발지 (2열) 운행시간 도착지"

    /** 실기기 캡처 `56140` 위 창(콜 3건) + 아래 창(조회중) — 시각 줄이 한 줄씩 합쳐져 온 모양 */
    private fun callmaner2ListWithThree20270102Merged() = listOf(
        "정자역4번출입구 | 잔액 14,000원 자동",
        "최신", "10km", "일반 설정",
        cm2ListHeader20270102,
        "9.7 현금20K 상대원동 왕십리곱창",
        "17분 (성남시수정구)위례35단지",
        "5.2 현금20K 운중동정선한우",
        "21분 (용인시수지구)용인신봉동.동일하",
        "9.5 현금25K 스틱)문형동참숯구이아리아리",
        "24분 (성남시수정구)성남태평동.탄리사",
        "예약콜^",
        "정자역4번출입구 | 잔액 79,247원 자동",
        "최신", "5km", "일반 설정",
        cm2ListHeader20270102,
        "조회중"
    )

    /** 실기기 캡처 `56140` — 다섯 칸이 각각 따로 온 모양 */
    private fun callmaner2ListWithThree20270102Split() = listOf(
        "정자역4번출입구 | 잔액 14,000원 자동",
        "최신", "10km", "일반 설정",
        cm2ListHeader20270102,
        "9.7", "현금20K", "상대원동 왕십리곱창",
        "17분", "(성남시수정구)위례35단지",
        "5.2", "현금20K", "운중동정선한우",
        "21분", "(용인시수지구)용인신봉동.동일하",
        "9.5", "현금25K", "스틱)문형동참숯구이아리아리",
        "24분", "(성남시수정구)성남태평동.탄리사",
        "예약콜^",
        "정자역4번출입구 | 잔액 79,247원 자동",
        "최신", "5km", "일반 설정",
        cm2ListHeader20270102,
        "조회중"
    )

    /** 실기기 캡처 `56142` — 위·아래 분할 화면 둘 다 빈 `조회중` 상태 (오버레이 앱 단추 글자 포함) */
    private fun callmaner2BothLoading20270102() = listOf(
        "정자동 호헌주 | 잔액 14,000원 자동",
        "최신", "5km", "일반 설정",
        cm2ListHeader20270102,
        "조회중・・・",
        "기사님", "엔돌포유",
        "예약콜^",
        "기사님", "CALL MANER",
        "정자동 호헌주 | 잔액 79,247원 자동",
        "최신", "5km", "일반 설정",
        cm2ListHeader20270102,
        "조회중",
        "대리 기사용", "kakao T", "SMART DL", "일반 설정"
    )

    /** 56140 의 세 콜을 정확히 읽었는지 — 요금·결제·떴던 콜 상태까지 */
    private fun assertCallmaner2Three(calls: List<ParsedCall>, label: String) {
        val dump = calls.joinToString { "${it.fromPlace} → ${it.toPlace} ${it.amount}원 ${it.payment}/${it.status}" }
        assertEquals("$label 콜 수가 3건이어야 해요: $dump", 3, calls.size)
        assertEquals("$label 1번 출발지", "상대원동 왕십리곱창", calls[0].fromPlace)
        assertEquals("$label 1번 도착지", "위례35단지", calls[0].toPlace)
        assertEquals("$label 1번 요금", 20_000, calls[0].amount)
        assertEquals("$label 1번 결제", PaymentType.CASH, calls[0].payment)
        assertTrue("$label 1번 결제 표시", calls[0].paymentKnown)
        assertEquals("$label 2번 출발지", "운중동정선한우", calls[1].fromPlace)
        assertEquals("$label 2번 도착지", "용인신봉동.동일하", calls[1].toPlace)
        assertEquals("$label 2번 요금", 20_000, calls[1].amount)
        assertEquals("$label 2번 결제", PaymentType.CASH, calls[1].payment)
        assertEquals("$label 3번 출발지", "문형동참숯구이아리아리", calls[2].fromPlace)
        assertEquals("$label 3번 도착지", "성남태평동.탄리사", calls[2].toPlace)
        assertEquals("$label 3번 요금", 25_000, calls[2].amount)
        assertEquals("$label 3번 결제", PaymentType.CASH, calls[2].payment)
        calls.forEachIndexed { n, c ->
            assertEquals("$label ${n + 1}번 상태는 떴던 콜이어야 해요", CallStatus.DROPPED, c.status)
            assertFalse("$label ${n + 1}번은 잡은 콜 표시가 없어야 해요", c.dispatchMarked)
        }
        // 하단 `조회중`·`잔액`·`자동`·`예약콜`·`일반 설정`·`최신` 같은 글자가 콜로 잡히면 안 된다
        listOf("조회중", "잔액", "자동", "예약콜", "일반 설정", "최신", "10km", "5km", "콜마너").forEach { word ->
            assertTrue("`$word` 가 콜로 잡혔어요: $dump", calls.none { it.fromPlace.contains(word) || it.toPlace.contains(word) })
        }
    }

    @Test
    fun `v1_1_61 - 콜마너2 새 콜리스트 56140 합쳐진 줄은 3건을 정확히 읽는다`() {
        val calls = CallScreenParser.parseAll(callmaner2ListWithThree20270102Merged())
        assertCallmaner2Three(calls, "56140 합쳐진 줄")
        // 스틱) 접두사는 떼고, (성남시수정구) 시·군·구 꼬리표는 도착지에서 뗀다
        assertEquals("문형동참숯구이아리아리", calls[2].fromPlace)
        assertEquals("용인신봉동.동일하", calls[1].toPlace)
        assertTrue("모든 콜이 떴던 콜이어야 해요", calls.all { it.status == CallStatus.DROPPED })
    }

    @Test
    fun `v1_1_61 - 콜마너2 새 콜리스트 56140 칸별로 쪼개져 온 3건도 정확히 읽는다`() {
        val calls = CallScreenParser.parseAll(callmaner2ListWithThree20270102Split())
        assertCallmaner2Three(calls, "56140 칸별 분리")
    }

    @Test
    fun `v1_1_61 - 콜마너2 빈 조회중 화면 56142 는 두 창 모두 비어 콜 0건이다`() {
        val screen = callmaner2BothLoading20270102()
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.fromPlace} → ${it.toPlace} ${it.amount}원 ${it.status}" }
        assertTrue("56142 빈 로딩 화면이 콜로 읽혔어요: $dump", calls.isEmpty())
        assertNull("56142 빈 로딩 화면이 콜이 됐어요", CallScreenParser.parse(screen))
        // `조회중・・・`·`조회중 . . .` 처럼 점이 붙어도, 홈 토글 낱말이 섞여도 콜이 아니다
        val noisy = screen.map { if (it == "조회중・・・") "조회중 . . ." else it } + listOf("도착 자동", "일반 자동", "콜리스트만 보기", "콜 수요 지도")
        assertTrue(
            "56142 변형이 콜로 읽혔어요: ${CallScreenParser.parseAll(noisy).map { it.routeLabel }}",
            CallScreenParser.parseAll(noisy).isEmpty()
        )
        // 머리 줄·잔액 줄·조회중만 있는 화면도 콜이 아니다
        assertTrue(CallScreenParser.parseAll(listOf("콜마너2", cm2ListHeader20270102, "30,000원", "조회중")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("정자역4번출입구 | 잔액 79,247원 자동", cm2ListHeader20270102, "최신", "5km", "일반 설정")).isEmpty())
    }

    @Test
    fun `v1_1_61 - 콜마너2 콜리스트는 홈 토글 낱말과 오버레이 단추가 섞여도 3건을 잃지 않는다`() {
        // isCallmanerHomeScreen 은 `자동`·`일반 설정` 을 홈 낱말로 보지 않지만, 혹시 홈 낱말이 함께 보이거나
        // 떠 있는 앱 단추 글자가 사이에 끼어도 진짜 콜리스트 행은 살아야 한다.
        val screen = listOf(
            "정자역4번출입구 | 잔액 14,000원 자동",
            "최신", "10km", "일반 설정", "도착 자동", "일반 자동", "콜리스트만 보기", "콜 수요 지도",
            cm2ListHeader20270102,
            "9.7", "현금20K", "기사님", "상대원동 왕십리곱창", "17분", "엔돌포유", "(성남시수정구)위례35단지",
            "5.2", "현금20K", "kakao T", "운중동정선한우", "21분", "(용인시수지구)용인신봉동.동일하",
            "9.5", "현금25K", "CALL MANER", "스틱)문형동참숯구이아리아리", "24분", "(성남시수정구)성남태평동.탄리사",
            "예약콜^",
            "정자역4번출입구 | 잔액 79,247원 자동",
            "최신", "5km", "일반 설정",
            cm2ListHeader20270102,
            "조회중", "대리 기사용", "SMART DL"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertCallmaner2Three(calls, "56140 홈 낱말·오버레이 섞임")
    }

    @Test
    fun `v1_1_61 - 콜마너2 콜리스트는 카드 후불 금액 표기와 1시간5분 운행시간을 읽는다`() {
        val screen = listOf(
            cm2ListHeader20270102,
            "12", "후불35K", "IG보라동남부cc", "1시간5분", "(용인시수지구)수지신봉동",
            "3.2", "카드25,000원", "장안로25번길 6-8/블루핸즈 분당점", "22분", "(용인시수지구)톨포/디지털밸리로 5",
            "4.9", "25,000", "오토)분당운중.전주장작불곰탕", "44분", "(용인시기흥구)백현마을7단지...",
            "2.2", "현금20", "구미동 56-1", "20분", "(용인시기흥구)영덕동 975-5"
        )
        val calls = CallScreenParser.parseAll(screen)
        val dump = calls.joinToString { "${it.fromPlace} → ${it.toPlace} ${it.amount}원 ${it.payment}/${it.paymentKnown} ${it.status}" }
        assertEquals("콜 수가 4건이어야 해요: $dump", 4, calls.size)
        // 후불35K · 12(거리) · 1시간5분
        assertEquals("IG보라동남부cc", calls[0].fromPlace)
        assertEquals("수지신봉동", calls[0].toPlace)
        assertEquals(35_000, calls[0].amount)
        assertEquals(PaymentType.CARD, calls[0].payment)
        assertTrue(calls[0].paymentKnown)
        // 카드25,000원
        assertEquals("장안로25번길 6-8/블루핸즈 분당점", calls[1].fromPlace)
        assertEquals("톨포/디지털밸리로 5", calls[1].toPlace)
        assertEquals(25_000, calls[1].amount)
        assertEquals(PaymentType.CARD, calls[1].payment)
        // 결제 낱말 없이 쉼표 금액만 — 현금 기본이되 결제 표시는 없음(paymentKnown=false)
        assertEquals("분당운중.전주장작불곰탕", calls[2].fromPlace)
        assertEquals("백현마을7단지...", calls[2].toPlace)
        assertEquals(25_000, calls[2].amount)
        assertEquals(PaymentType.CASH, calls[2].payment)
        assertFalse("결제 낱말이 없으면 paymentKnown 은 false 여야 해요", calls[2].paymentKnown)
        // 현금20 → 20,000원 현금
        assertEquals("구미동 56-1", calls[3].fromPlace)
        assertEquals("영덕동 975-5", calls[3].toPlace)
        assertEquals(20_000, calls[3].amount)
        assertEquals(PaymentType.CASH, calls[3].payment)
        assertTrue(calls[3].paymentKnown)
        // 운행시간(`1시간5분`·`22분`·`44분`·`20분`)이 장소에 섞이면 안 된다
        listOf("1시간5분", "22분", "44분", "20분").forEach { d ->
            assertTrue("`$d` 가 장소에 섞였어요: $dump", calls.none { it.fromPlace.contains(d) || it.toPlace.contains(d) })
        }
        // `오토)` 접두사는 뗀다
        assertEquals("분당운중.전주장작불곰탕", calls[2].fromPlace)
    }

    @Test
    fun `v1_1_61 - 콜마너2 콜리스트는 한 줄에 다 합쳐 온 행과 섞인 모양도 읽는다`() {
        // 한 콜이 한 줄로 통째로 합쳐 온 경우
        val wholeLine = listOf(
            cm2ListHeader20270102,
            "9.7 현금20K 상대원동 왕십리곱창 17분 (성남시수정구)위례35단지",
            "5.2 현금20K 운중동정선한우 21분 (용인시수지구)용인신봉동.동일하",
            "9.5 현금25K 스틱)문형동참숯구이아리아리 24분 (성남시수정구)성남태평동.탄리사"
        )
        assertCallmaner2Three(CallScreenParser.parseAll(wholeLine), "한 줄 통째로 합쳐진 56140")
        // 거리+요금은 한 줄, 출발지는 따로, 운행시간+도착지는 한 줄인 섞인 모양
        val mixed = listOf(
            cm2ListHeader20270102,
            "9.7 현금20K", "상대원동 왕십리곱창", "17분 (성남시수정구)위례35단지",
            "5.2 현금20K", "운중동정선한우", "21분 (용인시수지구)용인신봉동.동일하",
            "9.5 현금25K", "스틱)문형동참숯구이아리아리", "24분 (성남시수정구)성남태평동.탄리사"
        )
        assertCallmaner2Three(CallScreenParser.parseAll(mixed), "섞인 모양 56140")
    }

    @Test
    fun `v1_1_61 - 콜마너2 콜리스트는 보이는 창마다 따로 읽는다 - 위아래 두 창에 콜이 있으면 모두 읽는다`() {
        val screen = listOf(
            "정자역4번출입구 | 잔액 14,000원 자동", "최신", "10km", "일반 설정",
            cm2ListHeader20270102,
            "9.7 현금20K 상대원동 왕십리곱창", "17분 (성남시수정구)위례35단지",
            "예약콜^",
            "정자역4번출입구 | 잔액 79,247원 자동", "최신", "5km", "일반 설정",
            cm2ListHeader20270102,
            "5.2 현금20K 운중동정선한우", "21분 (용인시수지구)용인신봉동.동일하"
        )
        val calls = CallScreenParser.parseAll(screen)
        assertEquals(
            "창마다 한 건씩 두 건이어야 해요: ${calls.map { it.routeLabel }}",
            2, calls.size
        )
        assertEquals("상대원동 왕십리곱창", calls[0].fromPlace)
        assertEquals("운중동정선한우", calls[1].fromPlace)
        assertTrue(calls.all { it.status == CallStatus.DROPPED && it.amount == 20_000 })
    }

    // ============================================================ v1.1.62 — 콜마너 56154(배차 상세) · 56155(운행 목록)
    // 실기기 제보 2027-01-02 19:57 (콜마너1): 같은 `60,000원` 콜이
    //  · 배차 상세(`56154`): 출발지 `경기 시흥시 정왕동 정왕어린이도서관` + 둘째 줄 `카/시흥정왕동어린이도서관`,
    //    도착지 `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}` + 둘째 줄 `광주삼리평촌길12-81`
    //  · 운행 목록(`56155`): 출발지 `카/시흥정왕동어린이도서관`, 도착지 `광주삼리평촌길12-81` · 요금 `60K` · `운행 상태 운행시작 >`
    // 로 읽혔다. 상세와 목록이 서로 다른 글자로 읽혀 잡은 콜이 두 줄(자동 등록 시 120,000원)이 됐고,
    // 목록 도착지의 짧은 지역명은 `광주삼리평촌길`(도로명)로 떨어졌다.

    /** 실기기 캡처 `56154` 콜마너 배차 상세 — 줄마다 따로 온 모양 */
    private fun colmaner56154Detail() = listOf(
        "정왕동 청솔 | 잔액 25,510원",
        "고객전화", "상황실", "지사명", "K드라이브(K드라이브)", "고객명", "***",
        "출발지", "경기 시흥시 정왕동 정왕어린이도서관", "카/시흥정왕동어린이도서관",
        "도착지", "경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}", "광주삼리평촌길12-81",
        "출도", "경로거리 : 62.1km", "(예상소요시간 : 58분)",
        "적요", "{후불60K]완료20분후입금}전화먼저/5업/",
        "요금", "60,000원 (예상 수익금:47,436원)",
        "현금", "0원",
        "입금합계", "합계 : 60,000원", "예상 후불요금 : 60,000원",
        "차감합계", "합계 : 13,644원", "예상 운행수수료 : 12,000원", "예상 고용보험료 : 261원", "예상 산재보험료 : 303원",
        "상황실 연락처", "15778738",
        "고객위치", "출도경로", "길안내", "배차 취소", "운행 시작"
    )

    /** 실기기 캡처 `56154` — 각 칸의 두 줄이 줄바꿈 포함 한 노드로 합쳐 온 모양 */
    private fun colmaner56154DetailMerged() = listOf(
        "정왕동 청솔 | 잔액 25,510원",
        "고객전화", "상황실", "지사명", "K드라이브(K드라이브)", "고객명", "***",
        "출발지", "경기 시흥시 정왕동 정왕어린이도서관\n카/시흥정왕동어린이도서관",
        "도착지", "경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}\n광주삼리평촌길12-81",
        "출도", "경로거리 : 62.1km\n(예상소요시간 : 58분)",
        "적요", "{후불60K]완료20분후입금}전화먼저/5업/",
        "요금", "60,000원 (예상 수익금:47,436원)",
        "현금", "0원",
        "입금합계", "합계 : 60,000원\n예상 후불요금 : 60,000원",
        "차감합계", "합계 : 13,644원\n예상 운행수수료 : 12,000원\n예상 고용보험료 : 261원\n예상 산재보험료 : 303원",
        "상황실 연락처", "15778738",
        "고객위치", "출도경로", "길안내", "배차 취소", "운행 시작"
    )

    /** 실기기 캡처 `56155` 콜마너 운행 목록 — 같은 콜의 둘째 줄 별칭만 보여 주는 화면 */
    private fun colmaner56155List() = listOf(
        "정왕동 청솔 | 잔액 25,510원",
        "전체", "~", "조회",
        "2027-01-02 19:57:26",
        "출발지", "카/시흥정왕동어린이도서관",
        "도착지", "광주삼리평촌길12-81",
        "요금", "60K",
        "운행 상태", "운행시작 >",
        "더 보기",
        "운행 시작을 눌러야 보험이 적용됩니다",
        "건수", "0", "운행요금", "0", "수수료", "0", "함께가기 등록"
    )

    private fun assertColmaner56154(calls: List<ParsedCall>, label: String) {
        val dump = calls.joinToString { "${it.fromPlace} → ${it.toPlace} ${it.amount}원 ${it.payment}/${it.status}" }
        assertEquals("$label 콜 한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("$label 출발지", "경기 시흥시 정왕동 정왕어린이도서관", call.fromPlace)
        assertEquals("$label 도착지", "경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}", call.toPlace)
        assertEquals("$label 요금", 60_000, call.amount)
        assertEquals("$label 결제는 후불이어야 해요: $dump", PaymentType.CARD, call.payment)
        assertTrue("$label 결제 표시", call.paymentKnown)
        assertEquals("$label 상태", CallStatus.ASSIGNED, call.status)
        assertEquals("$label 출발지 짧은 이름", "정왕동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("$label 도착지 짧은 이름", "곤지암읍", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_62 - 콜마너 56154 배차 상세는 60,000원 후불 ASSIGNED 로 읽는다`() {
        assertColmaner56154(CallScreenParser.parseAll(colmaner56154Detail()), "56154 줄마다 따로")
    }

    @Test
    fun `v1_1_62 - 콜마너 56154 줄바꿈 한 노드로 합쳐 온 상세도 1건 60,000원 후불 ASSIGNED 다`() {
        // 정식 주소+별칭 두 줄이 한 노드로 오면 40자가 넘어 도착지를 잃고 0건이 됐다 — 줄바꿈을 갈라 읽는다
        assertColmaner56154(CallScreenParser.parseAll(colmaner56154DetailMerged()), "56154 한 노드 합침")
    }

    @Test
    fun `v1_1_62 - 콜마너 56155 운행 목록은 별칭 구간과 60,000원으로 읽고 도착지 짧은 이름은 삼리다`() {
        val calls = CallScreenParser.parseAll(colmaner56155List())
        val dump = calls.joinToString { "${it.fromPlace} → ${it.toPlace} ${it.amount}원 ${it.payment}/${it.status}" }
        assertEquals("56155 콜 한 건이어야 해요: $dump", 1, calls.size)
        val call = calls.first()
        assertEquals("56155 출발지", "시흥정왕동어린이도서관", call.fromPlace)
        assertEquals("56155 도착지", "광주삼리평촌길12-81", call.toPlace)
        assertEquals(60_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
        // `광주삼리평촌길12-81` 은 `광주` + `삼리` + `평촌길` + 번지 — 도로명(`광주삼리평촌길`)이 아니라 `삼리` 다
        assertEquals("삼리", PlaceNormalizer.shortArea(call.toPlace))
    }

    @Test
    fun `v1_1_62 - 콜마너 56154 라벨만 있는 로딩 화면은 0건이다`() {
        // 라벨만 먼저 그려지는 순간 `입금합계 → 차감합계 0원 ASSIGNED` 가짜 콜이 생겼다
        val loading = listOf(
            "정왕동 청솔 | 잔액 25,510원",
            "고객전화", "상황실", "지사명", "K드라이브(K드라이브)", "고객명", "***",
            "출발지", "도착지", "출도", "적요", "요금", "현금", "0원",
            "입금합계", "차감합계", "상황실 연락처", "15778738",
            "고객위치", "출도경로", "길안내", "배차 취소", "운행 시작"
        )
        val dump = CallScreenParser.parseAll(loading).joinToString { it.routeLabel }
        assertTrue("56154 로딩 라벨 화면이 콜로 읽혔어요: $dump", CallScreenParser.parseAll(loading).isEmpty())
        assertNull("56154 로딩 라벨 화면이 콜이 됐어요", CallScreenParser.parse(loading))
        // 합계·예상 요금·보험료 줄까지 0원으로 먼저 그려진 순간도 장소가 아니다
        val loadingWithTotals = loading + listOf(
            "합계 : 0원", "예상 후불요금 : 0원", "예상 운행수수료 : 0원",
            "예상 고용보험료 : 0원", "예상 산재보험료 : 0원"
        )
        val dump2 = CallScreenParser.parseAll(loadingWithTotals).joinToString { it.routeLabel }
        assertTrue("56154 합계 라벨 화면이 콜로 읽혔어요: $dump2", CallScreenParser.parseAll(loadingWithTotals).isEmpty())
        // 정산 칸 이름표는 장소로 쓰지 않는다
        assertTrue(CallScreenParser.parseAll(listOf("입금합계", "차감합계", "0원", "운행 시작")).isEmpty())
        assertTrue(CallScreenParser.parseAll(listOf("상황실 연락처", "15778738", "운행 시작", "0원")).isEmpty())
    }
}
