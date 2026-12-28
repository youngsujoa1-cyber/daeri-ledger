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

/**
 * **로지 `상세배차정보`·`상세완료정보` 전용 규칙** (v1.1.15).
 *
 * 사용자 지시(2026-12-14): `"아무리생각해도 이화면은다여니까 로지는여기만보면될듯해"`
 * — 기사는 콜을 잡으면 반드시 이 화면을 열고, 지명은 `출발지`·`도착지` 칸에만 있다.
 * 실기기 캡처 `52845`·`52852`·`52856`·`52858`·`52860`·`52864`·`52866` 의 화면 글자를 그대로 옮겨
 * ① 단추·`메모`·`적요` 가 지명으로 읽히지 않는지 ② 위아래 스크롤이 한 건으로 합쳐지는지
 * ③ `메모`·`적요` 로 결제(후불/현금)를 가르는지 고정한다.
 */
class LogiDetailTest {

    // ============================================================ 실기기 화면 글자

    /** `52845` — 상세배차정보 **상단** (2026-12-14 21:15:06 로지D1 이 읽은 그대로) */
    private val top52845 = listOf(
        "상세배차정보", "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기",
        "출발대기: 0분 3초", "중간대기:", "운행 중 (중간 대기 시작)", "상황실", "07089490500",
        "굿서비스 굿서비스", "발주사 이용개시번호", "92201484897", "요금", "55000원", "서명", "입금액",
        "11000원", "고객", "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장", "메모",
        "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
        "안전운행,친절서비스필/청바지,모자,츄리닝,킥보드外불가", "[차량]125호7745", "적요",
        "[굿서비스 07089490500 21:11] 고객1.0/ 고객과의 거리: 89미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "0508-5073-8340", "전화"
    )

    /** `52852` — 같은 콜의 **하단** (스크롤한 화면) */
    private val bottom52852 = listOf(
        "상세배차정보", "고객", "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장", "메모",
        "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
        "안전운행,친절서비스필/청바지,모자,츄리닝,킥보드外불가", "[차량]125호7745", "적요",
        "[굿서비스 07089490500 21:11] 고객1.0/ 고객과의 거리: 89미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "0508-5073-8340", "전화2", "전화",
        "출발지", "분당정자동.SKU타워", "상세:경기 성남시 분당구 정자동 25-1 SKU타워",
        "도착지", "경기 남양주시", "별내동)남양주별내동.남광하우스토리",
        "고객ID", "7616", "오더번호", "1354646609",
        "출발지 도착(19분 14초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    /** `52856` — **상세완료정보** (운행을 마친 같은 콜) */
    private val complete52856 = listOf(
        "상세완료정보", "상황실", "07089490500", "전화", "굿서비스 굿서비스", "발주사 이용개시번호",
        "9220148407", "요금", "55000원", "입금액", "11000원", "고객",
        "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장", "메모",
        "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
        "[차량]125호7745", "적요",
        "[굿서비스 07089490500 21:11] 할증1.0/ 고객과의 거리: 33599미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "000-0000-7616", "전화2", "전화",
        "경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기"
    )

    /** `52860` — 상세배차정보 (삼성에스디에스 법인 콜, 하단까지 보이는 화면) */
    private val screen52860 = listOf(
        "상세배차정보", "고객", "법인명:삼성에스디에스 안대영/상무/", "삼성에스디에스", "메모",
        "[회사]분당백현동531.라스트리트1동", "★★지하3층/D14번기둥★★접수시표시요청",
        "[자택]과천별양동52 과천자이아파트618동", "[차량]239머9878", "적요",
        "[굿서비스 07089490500 23:05] 할증1.0/ 고객과의 거리: 245미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "0508-5065-5633", "전화2", "전화",
        "출발지", "분당백현동.라스트리트1동", "상세:경기 성남시 분당구 백현동 531-0 라스트리트 1동",
        "도착지", "경기 과천시", "별양동)과천별양동.과천자이아파트618동",
        "고객ID", "2061", "오더번호", "1354588530",
        "출발지 도착(19분 46초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    /** `52858` — 로지D3 상세배차정보 (비이피블루 법인 콜) */
    private val screen52858 = listOf(
        "상세배차정보", "입금액", "12000원", "고객", "법인", "법인명:비이피블루제1호 이기준/사장/",
        "비이피블루제1호", "메모", "[자택]용인하갈동79-1번지", "적요",
        "[굿서비스 07089490500 03:24] 도특0.5/ 고객과의 거리: 2086미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "0508-5069-1829", "전화2", "전화",
        "출발지", "한남동.순천향병원장례식장", "도착지", "경기 용인시 하갈동)용인하갈동79-1번지",
        "고객ID", "0059", "오더번호", "1354595486",
        "출발지 도착(17분 47초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    /** `52864` — 일반 vip 현금 콜 (법인·후불·굿서비스 표기 없음) */
    private val screen52864 = listOf(
        "상세배차정보", "상황실", "032-222-2255", "TT)티티에스", "요금", "70000원", "입금액", "14000원",
        "고객", "일반 vip", "메모", "적요",
        "[TT)티티에스 032-222-2255 20:40] 고객과의 거리: 50미터 이내 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "032-222-2255", "전화2", "전화",
        "출발지", "분당정자역환승주차장", "상세:경기 성남시 분당구 정자동 26-0",
        "도착지", "인천 남동구 논현동)인천논현에코11단지후문",
        "고객ID", "3304", "오더번호", "1354700011",
        "출발지 도착(12분 3초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    /** `52866` — 경유콜(`경)` 배지) + 적요 안의 `자택:` 메모 */
    private val screen52866 = listOf(
        "상세배차정보", "요금", "65000원", "서명", "입금액", "13000원", "고객", "법인",
        "법인명:**** G현대건J정인걸소장", "메모", "적요",
        "[고고 02-787-9999 01:45] (후불65,000/업체수동입금)자택: 분당금곡동더헤리티지+A106동 고객과의 거리: 820미터",
        "★기사메모확인필!★오더잘이해했습니다.바로출발", "전화", "02-7879-9999", "전화2", "전화",
        "출발지", "경)석촌동[노랑통닭]", "상세:서울 송파구 석촌동 1-3 노랑통닭 석촌호수점",
        "도착지", "경기 안산시 성곡동)안산원시동/ 안산성곡동+위치보고",
        "고객ID", "8811", "오더번호", "1354660002",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    /** `52870` — 고객란은 `일반 고객`, 결제는 적요의 `{후불65,000…}`·도착지 `카드3860` 이 가른다 */
    private val screen52870 = listOf(
        "상세배차정보", "상황실", "070-8949-7951", "뉴오사랑", "요금", "65000원", "입금액", "13000원",
        "고객", "일반 고객", "메모", "적요",
        "[뉴오사랑 070-8949-7951 00:44] . {후불65,000/종료10분후자동충전} 고객과의 거리: 2083미터",
        "전화", "0508-5000-1111", "전화2", "전화",
        "출발지", "^송도프렌즈스크린", "상세:인천 연수구 송도동 8-20 송도프렌즈스크린",
        "도착지", "경기 광주시 송정동)**광주송정동우림필유/ 카드3860+",
        "고객ID", "4471", "오더번호", "1354707712",
        "출발지 도착(15분 2초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    /** `52872` — 고객란에 `=현금` 이 적혀 있어도 적요의 `{후불25,000…}` 이 이긴다 */
    private val screen52872 = listOf(
        "상세배차정보", "운행 시작", "19분 36초 남음", "운행시작연기", "요금", "25000원", "입금액", "5000원",
        "고객", "일반 ❤•★cd(항상)=현금", "메모", "적요",
        "[이공대리 1533-9400 01:55] {후불25,000/종료10분후자동충전}",
        "전화", "1533-9400", "전화2", "전화",
        "출발지", "♣카-후/야탑동/물고기자리", "상세:경기 성남시 분당구 야탑동 383-7 물고기자리",
        "도착지", "경기 성남시 금토동)금토동,외동로81",
        "고객ID", "5120", "오더번호", "1354709903",
        "출발지 도착(11분 20초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    // ============================================================ 상단·하단 읽기

    @Test
    fun `v1_1_15 - 상세배차정보 상단은 요금·입금액을 읽고 지명은 만들지 않는다`() {
        val fields = LogiDetailParser.read(top52845)
        assertNotNull("상세배차정보 화면을 못 알아봤어요", fields)
        assertEquals(55_000, fields!!.amount)
        // 입금액(`11000원`)을 요금으로 쓰면 안 된다
        assertEquals(11_000, fields.deposit)
        assertFalse("상단만으로 지명을 만들면 안 됩니다", fields.hasRoute)
        // 메모의 `[회사]분당정자동…`·`[자택]남양주별내동…` 은 지명 후보가 아니다
        assertEquals("", fields.fromPlace)
        assertEquals("", fields.toPlace)
        // 결제는 메모의 `■법인후불/` 로 가른다
        assertEquals(PaymentType.CARD, CallScreenParser.readPayment(fields.paymentTexts).type)
        assertTrue(
            "메모·적요가 결제 판정 글자에 들어가야 합니다",
            fields.paymentTexts.any { it.contains("■법인후불/") }
        )
    }

    @Test
    fun `v1_1_15 - 상세배차정보 하단은 출발지 칸과 도착지 칸만 지명으로 읽는다`() {
        val fields = LogiDetailParser.read(bottom52852)!!
        assertEquals("분당정자동.SKU타워", fields.fromPlace)
        assertEquals("별내동)남양주별내동.남광하우스토리", fields.toPlace)
        assertEquals("1354646609", fields.orderNo)
        assertEquals("7616", fields.customerId)
        // 장부에 들어갈 짧은 이름
        assertEquals("정자동", PlaceNormalizer.shortArea(fields.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(fields.toPlace))
        // 단추 `출발지 도착(19분 14초)`·`출발지 도착 연기` 는 절대 지명이 아니다
        assertFalse("`출발지 도착 연기` 단추가 지명으로 새어 들어갔어요", fields.fromPlace.contains("연기"))
        assertFalse(fields.toPlace.contains("연기"))
    }

    @Test
    fun `v1_1_15 - 단추만 있는 화면으로는 콜을 만들지 않는다`() {
        val buttonsOnly = listOf(
            "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기",
            "출발지 도착(19분 14초)", "출발지 도착 연기"
        )
        assertTrue(CallScreenParser.parseAll(buttonsOnly).isEmpty())
        assertNull(LogiDetailHold().resolve("com.logisoft.Logi4", LogiDetailParser.read(buttonsOnly)!!, 1000L))
    }

    // ============================================================ 위아래 스크롤 통합

    @Test
    fun `v1_1_15 - 상단 뒤 하단을 읽으면 한 건으로 합쳐진다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        assertNull("상단만으로는 콜을 내보내지 않는다", hold.resolve(roji, LogiDetailParser.read(top52845)!!, 1_000L))

        val merged = hold.resolve(roji, LogiDetailParser.read(bottom52852)!!, 5_000L)
        assertNotNull("상단 요금과 하단 지명이 합쳐지지 않았어요", merged)
        assertEquals(55_000, merged!!.amount)

        val call = CallScreenParser.logiDetailCall(merged)!!
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(55_000, call.amount)
        assertEquals(PaymentType.CARD, call.payment)
        assertTrue(call.paymentKnown)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_1_15 - 하단이 먼저 읽혀도 상단 요금을 이어 붙인다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        assertNull(hold.resolve(roji, LogiDetailParser.read(bottom52852)!!, 1_000L))
        val merged = hold.resolve(roji, LogiDetailParser.read(top52845)!!, 4_000L)
        assertNotNull(merged)
        assertEquals(55_000, merged!!.amount)
        assertEquals("분당정자동.SKU타워", merged.fromPlace)
    }

    @Test
    fun `v1_1_15 - 너무 오래된 반쪽은 다른 콜로 보고 잇지 않는다`() {
        val hold = LogiDetailHold(windowMs = 60_000L)
        val roji = "com.logisoft.Logi4"
        hold.resolve(roji, LogiDetailParser.read(top52845)!!, 0L)
        assertNull("3분이 지난 상단을 다른 콜의 하단에 붙이면 안 됩니다", hold.resolve(roji, LogiDetailParser.read(bottom52852)!!, 61_000L))
    }

    @Test
    fun `v1_1_15 - 다른 오더번호의 화면에는 앞 콜의 요금을 물려주지 않는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        hold.resolve(roji, LogiDetailParser.read(top52845)!!, 1_000L)
        // ① 55,000원 콜을 온전히 읽어 내보낸다
        assertNotNull(hold.resolve(roji, LogiDetailParser.read(bottom52852)!!, 2_000L))
        // ② 오더번호만 다른 하단 — 같은 구간이어도 다른 콜이므로 앞 콜의 금액을 물려받지 않는다
        val other = bottom52852.map { if (it == "1354646609") "1354999999" else it }
        assertNull("오더번호가 다르면 새 콜이라 상단 요금을 물려주면 안 됩니다", hold.resolve(roji, LogiDetailParser.read(other)!!, 3_000L))
    }

    // ============================================================ 상세완료정보

    @Test
    fun `v1_1_15 - 상세완료정보는 운행 완료로 읽고 같은 콜의 금액을 물려받는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        hold.resolve(roji, LogiDetailParser.read(top52845)!!, 1_000L)
        val assigned = CallScreenParser.logiDetailCall(hold.resolve(roji, LogiDetailParser.read(bottom52852)!!, 5_000L)!!)!!
        assertEquals(CallStatus.ASSIGNED, assigned.status)

        // 상세완료정보 — 하단(지명)만 보이는 화면. 요금 칸이 없어도 같은 오더의 금액을 이어 받는다
        val completeBottom = bottom52852.map { if (it == "상세배차정보") "상세완료정보" else it }
        val merged = hold.resolve(roji, LogiDetailParser.read(completeBottom)!!, 60_000L)
        assertNotNull(merged)
        val completed = CallScreenParser.logiDetailCall(merged!!)!!
        assertEquals(CallStatus.COMPLETED, completed.status)
        assertEquals(assigned.fromPlace, completed.fromPlace)
        assertEquals(assigned.toPlace, completed.toPlace)
        assertEquals(assigned.amount, completed.amount)
    }

    @Test
    fun `v1_1_15 - 상세완료정보 상단·하단이 함께 오면 한 번에 운행 완료로 읽는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        val merged = hold.resolve(roji, LogiDetailParser.read(complete52856)!!, 1_000L)
        assertNull("상세완료정보 상단만으로는 지명이 없어 콜이 아닙니다", merged)
        val call = CallScreenParser.logiDetailCall(
            hold.resolve(roji, LogiDetailParser.read(complete52856 + bottom52852.drop(11))!!, 2_000L)!!
        )!!
        assertEquals(CallStatus.COMPLETED, call.status)
        assertEquals(55_000, call.amount)
    }

    // ============================================================ 실기기 화면 대조

    @Test
    fun `v1_1_15 - 52860 삼성에스디에스 콜은 백현동에서 별양동으로 법인 후불`() {
        val fields = LogiDetailParser.read(screen52860)!!
        assertEquals("백현동", PlaceNormalizer.shortArea(fields.fromPlace))
        assertEquals("별양동", PlaceNormalizer.shortArea(fields.toPlace))
        assertEquals(PaymentType.CARD, CallScreenParser.readPayment(fields.paymentTexts).type)
        assertEquals("1354588530", fields.orderNo)
        // `출발지 도착 연기` 단추와 메모의 `[자택]과천별양동…` 이 지명으로 새면 안 된다
        assertFalse(fields.fromPlace.contains("연기"))
        assertEquals("분당백현동.라스트리트1동", fields.fromPlace)
    }

    @Test
    fun `v1_1_15 - 52858 비이피블루 콜은 한남동에서 하갈동으로 법인 후불`() {
        val fields = LogiDetailParser.read(screen52858)!!
        assertEquals("한남동", PlaceNormalizer.shortArea(fields.fromPlace))
        assertEquals("하갈동", PlaceNormalizer.shortArea(fields.toPlace))
        // 요금 칸이 위로 스크롤돼 없어도 지명·결제는 읽힌다
        assertEquals(PaymentType.CARD, CallScreenParser.readPayment(fields.paymentTexts).type)
        assertEquals("1354595486", fields.orderNo)
    }

    @Test
    fun `v1_1_15 - 52864 일반 vip 콜은 표기가 없으니 현금`() {
        val call = CallScreenParser.parseAll(screen52864).single()
        assertEquals(70_000, call.amount)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("논현동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(PaymentType.CASH, call.payment)
        assertFalse("결제 표기가 없는 화면이니 paymentKnown 은 false", call.paymentKnown)
    }

    @Test
    fun `v1_1_15 - 52866 경유콜은 석촌동에서 성곡동, 적요의 자택 메모는 지명이 아니다`() {
        val call = CallScreenParser.parseAll(screen52866).single()
        assertEquals(65_000, call.amount)
        assertEquals("석촌동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("성곡동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(PaymentType.CARD, call.payment)
        assertTrue("경) 배지로 경유콜임을 알아야 합니다", call.hasViaBadge)
        // 적요 안의 `자택: 분당금곡동…` 이 지명으로 섞이면 안 된다
        assertFalse(call.fromPlace.contains("금곡동"))
        assertFalse(call.toPlace.contains("금곡동"))
    }

    @Test
    fun `v1_1_15 - 52870 일반 고객 콜도 적요의 후불 표기로 후불이다`() {
        val call = CallScreenParser.parseAll(screen52870).single()
        assertEquals(65_000, call.amount)
        assertEquals("송도동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("송정동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(PaymentType.CARD, call.payment)
        assertTrue(call.paymentKnown)
    }

    @Test
    fun `v1_1_15 - 52872 고객란의 현금 글자보다 적요의 후불 표기가 이긴다`() {
        val call = CallScreenParser.parseAll(screen52872).single()
        assertEquals(25_000, call.amount)
        assertEquals("야탑동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("금토동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(PaymentType.CARD, call.payment)
        // `운행시작연기` 단추가 지명으로 새면 안 된다
        assertFalse(call.fromPlace.contains("연기"))
        assertFalse(call.toPlace.contains("연기"))
    }

    // ============================================================ 굿서비스 = 후불

    @Test
    fun `v1_1_15 - 굿서비스 콜은 현금 표기가 없으면 후불이다`() {
        // 법인·후불·메모 표기를 모두 지운 굿서비스 콜 — 상황실·발주사·적요의 `굿서비스` 만 남긴다
        val onlyGoodService = top52845.filterNot {
            it.startsWith("[회사]") || it.startsWith("[자택]") || it.contains("법인")
        }
        val fields = LogiDetailParser.read(onlyGoodService)!!
        assertTrue(
            "굿서비스 표기가 결제 판정 글자에 들어가야 합니다",
            fields.paymentTexts.any { it.contains("굿서비스") || it.contains("07089490500") }
        )
        val call = CallScreenParser.logiDetailCall(
            fields.copy(fromPlace = "분당정자동.SKU타워", toPlace = "별내동)남양주별내동.남광하우스토리")
        )
        assertNotNull("굿서비스 콜이 후불로 판정되지 않았어요", call)
        assertEquals(PaymentType.CARD, call!!.payment)
        assertTrue(call.paymentKnown)
    }

    @Test
    fun `v1_1_15 - 굿서비스라도 현금 표기가 있으면 현금이다`() {
        // 적요 칸 안에 `현금 55,000원` 이 적힌 화면 — 굿서비스라도 손님에게 현금을 받는다
        val withCash = ArrayList(top52845).also { lines ->
            val at = lines.indexOfFirst { it.startsWith("[굿서비스") }
            lines.add(if (at >= 0) at + 1 else lines.size, "현금 55,000원")
        }
        val fields = LogiDetailParser.read(withCash)!!
        val call = CallScreenParser.logiDetailCall(
            fields.copy(fromPlace = "분당정자동.SKU타워", toPlace = "별내동)남양주별내동.남광하우스토리")
        )!!
        assertEquals(PaymentType.CASH, call.payment)
    }

    // ============================================================ 화면인지 알아보기

    @Test
    fun `v1_1_15 - 콜마너 적요의 중괄호 후불 표기를 CARD 로 읽는다`() {
        // 사용자 캡처 `52862` — 적요 `{후불30K]완료20분후입금}`, 출발지 `후)경기 화성시…`·`즉후)카/gs25화성진안점`
        listOf(
            "{후불30K]완료20분후입금}",
            "[후불30K]",
            "{후불65,000/업체수동입금}",
            "(후불25,000/종료10분후자동충전)",
            "즉후)카/gs25화성진안점",
            "후)경기 화성시병점구 진안동 GS25 화성진안점",
            "■법인후불/"
        ).forEach { text ->
            assertEquals("후불로 읽어야 해요: $text", PaymentType.CARD, CallScreenParser.detectPayment(listOf(text)))
        }
        // 금액이 붙은 현금 칸은 그대로 현금이다 (콜마너 `현금 35,000원`)
        assertEquals(PaymentType.CASH, CallScreenParser.detectPayment(listOf("현금", "35,000원")))
    }

    @Test
    fun `v1_1_15 - 다른 앱 화면은 상세 화면으로 보지 않는다`() {
        val callmaner = listOf(
            "콜마너", "고객전화", "상황실", "지사명", "DL4000콜", "고객명", "***",
            "출발지", "경기 화성시병점구 진안동 GS25 화성진안점", "도착지", "경기 용인시기흥구 영덕동",
            "출도", "경로거리 : 9.9km", "적요", "{후불30K]완료20분후입금}", "요금", "30,000원"
        )
        assertFalse(LogiDetailParser.isDetailScreen(callmaner))
        assertNull(LogiDetailParser.read(callmaner))
    }

    @Test
    fun `v1_1_15 - 콜마너 적요의 후불 표기는 후불로 읽고 지명으로는 쓰지 않는다`() {
        val callmaner = listOf(
            "콜마너", "고객전화", "상황실", "지사명", "DL4000콜", "고객명", "***",
            "출발지", "후)경기 화성시병점구 진안동 GS25 화성진안점", "도착지",
            "경기 용인시기흥구 영덕동 용인영덕신일1단지아파트", "출도", "경로거리 : 9.9km",
            "적요", "{후불30K]완료20분후입금}", "요금", "30,000원 (예상 수익금 23,717원)",
            "현금", "0원", "입금합계", "합계 : 30,000원", "예상 후불요금 : 30,000원",
            "고객위치", "출도경로", "길안내", "배차 취소", "운행 시작"
        )
        val call = CallScreenParser.parse(callmaner)
        assertNotNull("콜마너 배차 상세를 못 읽었어요", call)
        assertEquals(PaymentType.CARD, call!!.payment)
        assertEquals(30_000, call.amount)
        // 중괄호가 들어간 적요는 지명이 아니다
        assertFalse(call.fromPlace.contains("후불30K"))
        assertFalse(call.toPlace.contains("후불30K"))
    }

    // ============================================================ v1.1.16 — 요금 0원(법인 후불) 콜

    /** 사용자 지시 2026-12-14: `"0원콜잡혀야하는데"` — 법인 후불 0원 콜 상단 (`요금` 칸에 `0원`) */
    private val topZero = listOf(
        "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기",
        "상황실", "07089490500", "굿서비스 굿서비스", "발주사 이용개시번호", "92201484900",
        "요금", "0원", "서명", "입금액", "0원", "고객", "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장",
        "메모", "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
        "[차량]125호7745", "적요",
        "[굿서비스 07089490500 23:40] 고객1.0/ 고객과의 거리: 120미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "0508-5073-8340", "전화"
    )

    /** 같은 0원 콜의 하단 — `요금` 칸 없이 `출발지`·`도착지`·`오더번호` 만 보인다 */
    private val bottomZero = listOf(
        "상세배차정보", "전화", "0508-5073-8340", "전화2", "전화",
        "출발지", "분당정자동.SKU타워", "상세:경기 성남시 분당구 정자동 25-1 SKU타워",
        "도착지", "경기 남양주시", "별내동)남양주별내동.남광하우스토리",
        "고객ID", "7616", "오더번호", "1354646610",
        "출발지 도착(19분 14초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    @Test
    fun `v1_1_16 - 요금 0원을 읽은 화면과 요금 칸이 없는 화면을 가른다`() {
        val top = LogiDetailParser.read(topZero)!!
        assertEquals(0, top.amount)
        assertTrue("`요금 0원` 을 못 읽은 것으로 보면 안 됩니다", top.fareRead)
        assertTrue("요금 0원도 읽은 요금입니다", top.hasFare)
        assertFalse(top.hasRoute)

        // `요금` 칸이 화면에 없는 하단은 여전히 `요금 미독` 이다 — 이때만 상단을 기다린다
        val bottom = LogiDetailParser.read(bottomZero)!!
        assertFalse(bottom.fareRead)
        assertFalse(bottom.hasFare)
    }

    @Test
    fun `v1_1_16 - 한 화면에 요금 0원과 지명이 다 보이면 기다리지 않고 0원 콜이다`() {
        val screen = topZero + bottomZero.drop(1)
        val merged = LogiDetailHold().resolve("com.logisoft.Logi4", LogiDetailParser.read(screen)!!, 1_000L)
        assertNotNull("요금 0원 콜을 반쪽으로 보고 버렸어요", merged)
        assertEquals(0, merged!!.amount)
        val call = CallScreenParser.logiDetailCall(merged)
        assertNotNull(call)
        assertEquals(0, call!!.amount)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(PaymentType.CARD, call.payment)
        assertEquals(CallStatus.ASSIGNED, call.status)
    }

    @Test
    fun `v1_1_16 - 요금 0원 상단과 하단을 나눠 읽어도 0원 콜 하나로 합친다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        assertNull("지명이 없는 상단만으로는 콜이 아닙니다", hold.resolve(roji, LogiDetailParser.read(topZero)!!, 1_000L))
        val merged = hold.resolve(roji, LogiDetailParser.read(bottomZero)!!, 4_000L)
        assertNotNull("0원 상단과 하단을 잇지 못했어요", merged)
        assertEquals(0, merged!!.amount)
        val call = CallScreenParser.logiDetailCall(merged)!!
        assertEquals(0, call.amount)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(call.toPlace))
        assertEquals(PaymentType.CARD, call.payment)
    }

    @Test
    fun `v1_1_16 - 요금 0원 상세완료정보도 운행 완료 0원 콜로 읽는다`() {
        val complete = (topZero + bottomZero.drop(1)).map {
            if (it == "상세배차정보") "상세완료정보" else it
        }
        val merged = LogiDetailHold().resolve("com.logisoft.Logi4", LogiDetailParser.read(complete)!!, 1_000L)
        val call = CallScreenParser.logiDetailCall(merged)!!
        assertEquals(CallStatus.COMPLETED, call.status)
        assertEquals(0, call.amount)
    }

    @Test
    fun `v1_1_16 - 0원 콜을 내보낸 뒤 다른 오더 하단에 0원을 물려주지 않는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        assertNotNull(hold.resolve(roji, LogiDetailParser.read(topZero + bottomZero.drop(1))!!, 1_000L))
        val other = bottomZero.map { if (it == "1354646610") "1354999999" else it }
        assertNull(
            "오더번호가 다른 하단에 앞 콜의 요금을 물려주면 안 됩니다",
            hold.resolve(roji, LogiDetailParser.read(other)!!, 3_000L)
        )
    }

    // ============================================================ v1.1.41 — 로지D2 경유/ 머리표 · 경유 사슬 · 괄호 도착지
    // 실기기 2026-12-26 20:07 로지D2 `상세배차정보` (오더 1355885969 · 40,000원)
    //  · 출발지 `경유/` + `정자동백궁프라자1차지하1층>이매동106-6>` — 경유지 이매동이 통째로 사라졌다
    //  · 도착지 `서울 강남구 역삼동)역삼아이파크207동` — 장부 카드에 `파크207동` 이 찍혔다

    private fun screen1141(fromLines: List<String> = listOf("경유/", "정자동백궁프라자1차지하1층>이매동106-6>", "상세:경기 성남시 분당구 정자동 159-1", "백궁프라자1차")) =
        listOf(
            "상세배차정보", "상황실", "1588-9479", "요금", "40000원", "입금액", "8000원",
            "고객", "일반 V9-해0-동-구병모", "메모", "★★★근거리기사님/55세이하기사님/비흡연/",
            "킥보드,흡금지/약속시간엄수★★★",
            "적요", "[(HN)1588-1911/5965 20:03] ★★★근거리기사님/55세이하기사님/비흡연/",
            "전화", "0508-5066-3783", "전화2", "전화", "출발지"
        ) + fromLines + listOf(
            "도착지", "서울 강남구 역삼동)역삼아이파크207동",
            "고객ID", "2057", "오더번호", "1355885969", "차량번호", "벤츠 S",
            "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
        )

    @Test
    fun `v1_1_41 - 로지D2 경유 사슬 출발지는 정자동 출발 이매동 경유 역삼동 도착으로 읽는다`() {
        val call = CallScreenParser.parseAll(screen1141()).single()
        assertEquals(40_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertEquals("정자동백궁프라자1차지하1층", call.fromPlace)
        assertEquals("이매동106-6", call.viaPlace)
        assertEquals("서울 강남구 역삼동)역삼아이파크207동", call.toPlace)
        assertTrue("경유콜 표시: ${call.hasViaBadge}", call.hasViaBadge)
        // 장부에 들어갈 짧은 이름 — 출발 → 경유 → 도착
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("이매동", PlaceNormalizer.shortViaList(call.viaPlace))
        assertEquals("역삼동", PlaceNormalizer.shortArea(call.toPlace))
        assertFalse("장소에 경유/ 가 남으면 안 돼요: ${call.fromPlace}", call.fromPlace.contains("경유"))
    }

    @Test
    fun `v1_1_41 - 경유 표시가 두 번 붙고 한 줄로 뭉쳐 읽혀도 같은 경로다`() {
        val doubled = CallScreenParser.parseAll(
            screen1141(listOf("경유/경유/정자동백궁프라자1차지하1층>이매동106-6>", "상세:경기 성남시 분당구 정자동 159-1", "백궁프라자1차"))
        ).single()
        assertEquals("정자동백궁프라자1차지하1층", doubled.fromPlace)
        assertEquals("이매동106-6", doubled.viaPlace)
        assertFalse("경유/경유/ 가 남으면 안 돼요: ${doubled.fromPlace}", doubled.fromPlace.contains("경유"))

        // 접근성이 여러 줄을 한 줄로 뭉쳐 내려준 경우 (`경유/ 정자동… 상세:… 백궁프라자1차`)
        val collapsed = CallScreenParser.parseAll(
            screen1141(listOf("경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차"))
        ).single()
        assertEquals("정자동백궁프라자1차지하1층", collapsed.fromPlace)
        assertEquals("이매동106-6", collapsed.viaPlace)
        assertEquals("서울 강남구 역삼동)역삼아이파크207동", collapsed.toPlace)
        assertEquals("정자동", PlaceNormalizer.shortArea(collapsed.fromPlace))
        assertEquals("이매동", PlaceNormalizer.shortViaList(collapsed.viaPlace))
        assertEquals("역삼동", PlaceNormalizer.shortArea(collapsed.toPlace))
    }

    @Test
    fun `v1_1_41 - 경유지가 둘이면 가운뎃점으로 이어 담고 각각 줄인다`() {
        val call = CallScreenParser.parseAll(
            screen1141(listOf("경유/", "정자동백궁프라자1차지하1층>이매동106-6>수내동도촌마을>", "상세:경기 성남시 분당구 정자동 159-1"))
        ).single()
        assertEquals("정자동백궁프라자1차지하1층", call.fromPlace)
        assertEquals("이매동106-6 · 수내동도촌마을", call.viaPlace)
        assertEquals("이매동 · 수내동", PlaceNormalizer.shortViaList(call.viaPlace))
    }

    @Test
    fun `v1_1_41 - 경유지 칸이 따로 있는 로지 상세도 경유지를 읽는다`() {
        val screen = listOf(
            "상세배차정보", "요금", "40000원", "입금액", "8000원", "고객", "일반",
            "출발지", "정자동.백궁프라자1차", "상세:경기 성남시 분당구 정자동 159-1",
            "경유지", "이매동106-6",
            "도착지", "서울 강남구 역삼동)역삼아이파크207동",
            "고객ID", "2057", "오더번호", "1355885969", "닫기"
        )
        val call = CallScreenParser.parseAll(screen).single()
        assertEquals("이매동106-6", call.viaPlace)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("역삼동", PlaceNormalizer.shortArea(call.toPlace))
        assertTrue(call.hasViaBadge)
    }

    // ============================================================ v1.1.44 — 발주사 이용개시번호 (고유 번호)
    // 실기기 캡처 `55088` (2026-12-27 05:31, 로지 `상세완료정보`):
    //  `발주사 이용개시번호` / `92201490447` — 사용자가 빨간 동그라미로 짚어 준 콜 고유 번호.

    /** `55088` 화면 글자 — 상단에 `발주사 이용개시번호`, 하단에 `출발지`·`도착지`·`오더번호` 가 함께 보인다 */
    private val complete55088 = listOf(
        "상세완료정보", "상황실", "070-8949-0208", "전화", "성심대리(이코노미) 더원드라이브",
        "발주사 이용개시번호", "92201490447", "요금", "40000원", "서명", "입금액", "8000원",
        "고객", "일반 일반", "메모", "적요",
        "[성심대리(이코노미) 070-8949-0208 01:16] {카드40,000/종료10분후자동충전}",
        "고객과의 거리: 52197미터", "전화", "000-0000-5569", "전화2",
        "출발지", "금촌동봉마담살롱", "상세:경기 파주시 금촌동 960-7 봉담쌀롱",
        "도착지", "경기 파주시 법원읍)파주법원읍웅담리웅담초교/",
        "고객ID", "5569", "오더번호", "1355900111",
        "특이사항입력", "경로 안내", "출발지 지도", "갱신", "닫기"
    )

    @Test
    fun `v1_1_44 - 발주사 이용개시번호를 한 줄 이름표에서 읽고 고유 번호 열쇠로 묶는다`() {
        val fields = LogiDetailParser.read(complete55088)!!
        assertEquals("92201490447", fields.clientOrderNo)
        assertEquals("1355900111", fields.orderNo)

        val call = CallScreenParser.parseAll(complete55088).single()
        assertEquals(40_000, call.amount)
        assertEquals(CallStatus.COMPLETED, call.status)
        assertEquals("logi:launch:92201490447|logi:order:1355900111", call.externalKey)
    }

    @Test
    fun `v1_1_44 - 발주사 이용개시번호를 두 줄 이름표와 한 줄 붙임으로 와도 읽는다`() {
        val at = complete55088.indexOf("발주사 이용개시번호")
        // 두 줄 이름표 — 화면에서 좁은 이름표 칸이 `발주사` / `이용개시번호` 로 접힌 모양
        val twoLine = complete55088.take(at) + listOf("발주사", "이용개시번호", "92201490447") + complete55088.drop(at + 2)
        assertEquals("92201490447", LogiDetailParser.read(twoLine)!!.clientOrderNo)

        // 이름표와 값이 한 줄에 붙은 모양
        val inline = complete55088.take(at) + listOf("발주사 이용개시번호: 92201490447") + complete55088.drop(at + 2)
        assertEquals("92201490447", LogiDetailParser.read(inline)!!.clientOrderNo)
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            CallScreenParser.parseAll(twoLine).single().externalKey
        )
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            CallScreenParser.parseAll(inline).single().externalKey
        )
    }

    @Test
    fun `v1_1_44 - 상단·하단을 이어 붙일 때도 발주사 이용개시번호가 남는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi6"
        val top = complete55088.take(complete55088.indexOf("출발지"))
        val bottom = complete55088.drop(complete55088.indexOf("출발지"))
        assertNull("상단만으로는 지명이 없어 콜이 아닙니다", hold.resolve(roji, LogiDetailParser.read(top)!!, 1_000L))
        val merged = hold.resolve(roji, LogiDetailParser.read(bottom)!!, 2_000L)
        assertNotNull("상시간·하단을 잇지 못했어요", merged)
        assertEquals("92201490447", merged!!.clientOrderNo)
        assertEquals("1355900111", merged.orderNo)
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            CallScreenParser.logiDetailCall(merged)!!.externalKey
        )
    }

    @Test
    fun `v1_1_44 - 발주사 이용개시번호가 다르면 같은 요금의 화면을 같은 콜로 잇지 않는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi6"
        hold.resolve(roji, LogiDetailParser.read(complete55088)!!, 1_000L)
        // 2분 뒤 다른 발주사 이용개시번호의 상단 — 같은 구간·요금이라도 다른 콜이다
        val otherTop = complete55088.take(complete55088.indexOf("출발지"))
            .map { if (it == "92201490447") "92201490555" else it }
        val next = hold.resolve(roji, LogiDetailParser.read(otherTop)!!, 120_000L)
        assertNull("번호가 다른 새 콜의 상단에 앞 콜의 지명을 물려주면 안 됩니다", next)
    }

    // ============================================================ v1.1.50 — 제목이 잘린 반쪽 상세 화면
    // 실기기 캡처 `55524`(상단) · `55526`(하단) — 2026-12-29 00:04 `상세완료정보`.
    // 상단에는 `발주사 이용개시번호 92201484897`·`요금 0원`, 하단에는 `출발지`·`도착지`·`오더번호 1355993101` 이 보인다.

    private val top55524minusTitle = listOf(
        "상황실", "07089490500", "전화", "굿서비스 굿서비스", "발주사 이용개시번호", "92201484897",
        "요금", "0원", "서명", "입금액", "0원", "고객", "법인", "법인명:삼성전자.␐ 백종수/부사장/기획팀/",
        "삼성전자", "메모", "★운행종료지종료하지말것/", "차변&지정석보고및기재요망★",
        "[회사]수원시 영통구 삼성로 129(매탄동) 삼성전자",
        "[자택]분당운중동.산운1단지월든힐스108동", "[차량]G80-195누9112(R4지하2층)", "적요",
        "[굿서비스 07089490500 19:37]", "[대기1시간36분]할증1.0/편도/",
        "배정후두분문자(접)010-6249-0996+", "(부사장님)010-8691-9700", "고객과의 거리: 3714미터",
        "★대기,경유 발생시 종료후 상황실연락必★", "전화", "000-0000-3643", "전화",
        "경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기"
    )

    private val bottom55526minusTitle = listOf(
        "메모", "[회사]수원시 영통구 삼성로 129(매탄동) 삼성전자",
        "[자택]분당운중동.산운1단지월든힐스108동", "[차량]G80-195누9112(R4지하2층)", "적요",
        "[굿서비스 07089490500 19:37]", "[대기1시간36분]할증1.0/편도/",
        "배정후두분문자(접)010-6249-0996+", "(부사장님)010-8691-9700", "고객과의 거리: 3714미터",
        "★대기,경유 발생시 종료후 상황실연락必★", "전화", "000-0000-3643", "전화2", "전화",
        "출발지", "20:00/분당정자동.우텐더정자점", "상세:경기 성남시 분당구 정자동 116-2 우텐더정자점",
        "정자점", "도착지", "경기 성남시", "운중동)분당운중동.산운1단지월든힐스",
        "고객ID", "오더번호", "1355993101", "차량번호", "G80195누911",
        "경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기"
    )

    @Test
    fun `v1_1_50 - 제목이 잘려도 상단만 보이는 화면을 로지 상세로 알아본다`() {
        val fields = LogiDetailParser.read(top55524minusTitle)
        assertNotNull("제목이 없는 상단을 로지 상세로 알아보지 못했어요", fields)
        assertEquals(0, fields!!.amount)
        assertTrue(fields.fareRead)
        assertEquals("92201484897", fields.clientOrderNo)
        assertFalse(fields.hasRoute)
        assertTrue(CallScreenParser.parseAll(top55524minusTitle).isEmpty())
    }

    @Test
    fun `v1_1_50 - 제목이 잘려도 출발지·도착지·오더번호가 보이는 하단만 로지 상세로 알아본다`() {
        val fields = LogiDetailParser.read(bottom55526minusTitle)
        assertNotNull("제목이 없는 하단을 로지 상세로 알아보지 못했어요", fields)
        assertEquals("1355993101", fields!!.orderNo)
        assertEquals("20:00/분당정자동.우텐더정자점", fields.fromPlace)
        assertEquals("정자동", PlaceNormalizer.shortArea(fields.fromPlace))
        assertEquals("운중동)분당운중동.산운1단지월든힐스", fields.toPlace)
        assertFalse(fields.hasFare)
        // 고객ID 값이 비어 이름표가 안 읽혀도 오더번호만으로 로지 상세다
        val noCustomerLabel = bottom55526minusTitle.filterNot { it == "고객ID" }
        assertNotNull(LogiDetailParser.read(noCustomerLabel))
    }

    @Test
    fun `v1_1_50 - 제목 없는 상단·하단을 이어 붙이면 0원 완료 콜로 두 번호가 모두 남는다`() {
        val hold = LogiDetailHold()
        val roji = "com.logisoft.Logi4"
        assertNull("상단만으로는 지명이 없어 콜이 아닙니다", hold.resolve(roji, LogiDetailParser.read(top55524minusTitle)!!, 1_000L))
        val merged = hold.resolve(roji, LogiDetailParser.read(bottom55526minusTitle)!!, 3_000L)
        assertNotNull("제목 없는 상단·하단을 잇지 못했어요", merged)
        assertEquals(0, merged!!.amount)
        assertEquals("92201484897", merged.clientOrderNo)
        assertEquals("1355993101", merged.orderNo)
        val call = CallScreenParser.logiDetailCall(merged)!!
        assertEquals(0, call.amount)
        assertEquals("logi:launch:92201484897|logi:order:1355993101", call.externalKey)
        assertEquals("정자동", PlaceNormalizer.shortArea(call.fromPlace))
        assertEquals("운중동", PlaceNormalizer.shortArea(call.toPlace))
    }
}
