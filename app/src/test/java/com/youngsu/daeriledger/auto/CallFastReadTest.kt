package com.youngsu.daeriledger.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.32 순삭 콜 포착 보강의 **순수 로직** 검사.
 *
 * 사용자 제보(2026-12-19): `"다른어플들은 떳던콜이 순삭돼도잘잡히는데우리거는왜그러지?"`
 * - `event.source` 부분 트리 빠른 읽기 규칙([CallFastRead]) — 스스로 완전한 **떴던 콜** 카드만 받고,
 *   3단 분할 `배차` 탭 표·배차완료 화면은 전체 창 읽기에 맡긴다.
 * - 알림·토스트 글자 다듬기([cleanNotificationLines])와 반복 차단([NotificationTextDedup]).
 * - 접근성 설정 XML 의 `notificationTimeout` 25ms·`typeNotificationStateChanged`.
 */
class CallFastReadTest {

    // ------------------------------------------------ 빠른 읽기: 받는 것

    @Test
    fun `빠른 읽기 - 화살표 카드 한 장은 떴던 콜로 받는다`() {
        // 기존 창의 목록 안에 0.1초 만에 떴다 사라진 콜 카드
        val card = listOf("로지D1", "정자동 → 역삼역", "예상요금 45,000원", "수락", "거절")
        assertTrue("스스로 완전한 떴던 콜 카드는 빠르게 읽어야 해요", CallFastRead.accept(card))
        val parsed = CallScreenParser.parseAll(card)
        assertEquals(1, parsed.size)
        assertFalse(parsed.first().status.isDriven)
        assertEquals(45_000, parsed.first().amount)
    }

    @Test
    fun `빠른 읽기 - 출발 도착 이름표 카드도 받는다`() {
        val card = listOf("출발", "정자동", "도착", "역삼역", "예상요금 45,000원")
        assertTrue(CallFastRead.accept(card))
    }

    @Test
    fun `빠른 읽기 - 3단 분할 오더 창의 떴던 콜 카드는 받는다`() {
        // 실기기 로지분할 `오더` 탭 (CallIntakeTest 와 같은 원문) — 잡지 않은 오더라 떴던 콜
        val orderPane = listOf(
            "로지분할", "오더", "배차", "완료", "자동배차", "탐색", "기본순서", "요금/거리",
            "거리", "출발지", "도착지",
            "1.3", "20ⓚ즉후/20:20출/금곡동 식구", "정자동 동양파라곤3단지아파트"
        )
        assertTrue(CallFastRead.accept(orderPane))
        assertTrue(CallScreenParser.parseAll(orderPane).all { !it.status.isDriven })
    }

    // ------------------------------------------------ 빠른 읽기: 거르는 것 (분할 화면 보호)

    @Test
    fun `빠른 읽기 - 배차 표 행 조각만 있으면 받지 않는다`() {
        // 로지분할 `배차` 탭 표의 행만 event.source 로 온 경우 — 이름표·탭 글자가 부분 트리 밖에 있다.
        // 이 조각을 떴던 콜로 넘기면 잡은 콜 표 위에 가짜 줄이 쌓인다.
        val rowFragment = listOf(
            "출발지", "도착지", "요금",
            "즉후/22:20출/30k", "[21:50]신림동1730번지/", "70"
        )
        // 이름표 머리 없이 행만 온 진짜 조각
        val onlyRow = listOf("즉후/22:20출/30k", "[21:50]신림동1730번지/", "70")
        assertFalse("표 행 조각만으로는 새 콜을 만들지 않는다", CallFastRead.accept(onlyRow))
        // 머리까지 함께 온 `배차` 표는 배차 상태(ASSIGNED)로 읽히므로 빠른 읽기는 거른다 — 전체 창 읽기가 맡는다
        assertTrue(CallScreenParser.parseAll(rowFragment).any { it.status.isDriven })
        assertFalse("배차 표를 부분 트리로 잡은 콜 확정하지 않는다", CallFastRead.accept(rowFragment))
    }

    @Test
    fun `빠른 읽기 - 배차완료가 보이는 부분 트리는 받지 않는다`() {
        val assigned = listOf(
            "카카오T 대리", "출발", "정자동", "도착", "역삼역",
            "예상요금 45,000원", "카드 | 확정", "배차완료"
        )
        assertTrue(CallScreenParser.parseAll(assigned).any { it.status.isDriven })
        assertFalse(CallFastRead.accept(assigned))
    }

    @Test
    fun `빠른 읽기 - 두 줄 조각은 콜 카드가 아니다`() {
        assertFalse(CallFastRead.accept(listOf("정자동 → 역삼역", "45,000원")))
        assertFalse(CallFastRead.accept(emptyList()))
    }

    @Test
    fun `빠른 읽기 - 콜이 아닌 글자는 받지 않는다`() {
        // 이벤트·공지 배너 (화살표와 금액이 있어도 콜 카드가 아니다)
        val notice = listOf(
            "카카오T 대리팀입니다", "연말 이벤트 진행 안내", "첫 운행 → 5,000원 적립", "자세히 보기"
        )
        assertFalse(CallFastRead.accept(notice))
    }

    // ------------------------------------------------ 알림·토스트 글자

    @Test
    fun `알림 - 한 줄 토스트 글자도 콜로 읽힌다`() {
        // 알림·토스트는 구간과 요금이 한 줄에 붙어 온다 — 구간 줄과 요금 줄로 나눠 읽는다
        val lines = cleanNotificationLines(listOf("  정자동 →  역삼역  45,000원 콜  "))
        assertEquals(listOf("정자동 → 역삼역", "45,000원 콜"), lines)
        val parsed = CallScreenParser.parseAll(lines)
        assertTrue("토스트 한 줄에서 구간·금액을 읽어야 해요", parsed.isNotEmpty())
        assertEquals("정자동", parsed.first().fromPlace)
        assertEquals("역삼역", parsed.first().toPlace)
        assertEquals(45_000, parsed.first().amount)
        assertFalse(parsed.first().status.isDriven)
    }

    @Test
    fun `알림 - 금액이 없는 한 줄 토스트는 나누지 않는다`() {
        val lines = cleanNotificationLines(listOf("수내역 → 판교역"))
        assertEquals(listOf("수내역 → 판교역"), lines)
    }

    @Test
    fun `알림 - 제목과 본문을 합쳐 콜로 읽는다`() {
        val lines = cleanNotificationLines(
            listOf("카카오T 대리", "정자동 → 역삼역", "45,000원", "정자동 → 역삼역")
        )
        // 같은 줄은 한 번만 남는다
        assertEquals(listOf("카카오T 대리", "정자동 → 역삼역", "45,000원"), lines)
        val parsed = CallScreenParser.parseAll(lines)
        assertTrue(parsed.isNotEmpty())
        assertEquals(45_000, parsed.first().amount)
        assertFalse(parsed.first().status.isDriven)
    }

    @Test
    fun `알림 - 빈 줄과 위젯 클래스 이름 줄은 뺀다`() {
        val lines = cleanNotificationLines(listOf("", "   ", "TextView", "정자동 → 역삼역", "45,000원"))
        assertEquals(listOf("정자동 → 역삼역", "45,000원"), lines)
    }

    @Test
    fun `알림 - 같은 글자는 2초 안에 한 번만 통과한다`() {
        val dedup = NotificationTextDedup(windowMs = 2_000L)
        val lines = listOf("정자동 → 역삼역", "45,000원")
        val pkg = "com.kakao.wheel.driver"
        assertTrue(dedup.allow(pkg, lines, now = 1_000L))
        // 같은 알림이 다시 올라와도 잠깐 사이면 한 번만
        assertFalse(dedup.allow(pkg, lines, now = 1_200L))
        assertFalse(dedup.allow(pkg, lines, now = 2_999L))
        // 2초가 지나면 다시 통과
        assertTrue(dedup.allow(pkg, lines, now = 3_000L))
        // 다른 글이면(새 콜) 바로 통과
        assertTrue(dedup.allow(pkg, listOf("수내역 → 판교역", "30,000원"), now = 1_050L))
        // 빈 글자는 통과하지 않는다
        assertFalse(dedup.allow(pkg, emptyList(), now = 5_000L))
    }

    @Test
    fun `알림 - 앱마다 따로 기억한다`() {
        val dedup = NotificationTextDedup(windowMs = 2_000L)
        val lines = listOf("정자동 → 역삼역", "45,000원")
        assertTrue(dedup.allow("com.kakao.wheel.driver", lines, now = 1_000L))
        assertTrue(dedup.allow("com.logisoft.Logi4", lines, now = 1_010L))
        assertFalse(dedup.allow("com.logisoft.Logi4", lines, now = 1_020L))
    }

    // ------------------------------------------------ 접근성 설정 XML

    private val serviceConfig: String by lazy {
        // 단위 테스트의 작업 폴더는 모듈 폴더(app) 다
        java.io.File("src/main/res/xml/accessibility_service_config.xml").readText()
    }

    @Test
    fun `v1_1_32 - 접근성 설정은 25ms 응답과 알림 이벤트를 쓴다`() {
        assertTrue(
            "notificationTimeout 이 25ms 여야 해요",
            Regex("""android:notificationTimeout="25"""").containsMatchIn(serviceConfig)
        )
        assertTrue(
            "typeNotificationStateChanged 가 있어야 해요",
            serviceConfig.contains("typeNotificationStateChanged")
        )
        // 0.1~0.2초 만에 사라지는 콜 팝업을 받는 기존 이벤트도 그대로
        listOf(
            "typeWindowStateChanged",
            "typeWindowContentChanged",
            "typeViewScrolled",
            "typeWindowsChanged"
        ).forEach { event ->
            assertTrue("$event 가 빠지면 안 돼요", serviceConfig.contains(event))
        }
    }

    @Test
    fun `v1_1_32 - 접근성 설정은 읽기 전용이고 앱 목록을 비워 둔다`() {
        assertFalse("사용자 대신 누르거나 입력하는 설정은 넣지 않는다", serviceConfig.contains("canPerformGestures=\"true\""))
        assertFalse("packageNames 로 앱을 좁히지 않는다 (CallPrograms 자동 감지)", serviceConfig.contains("android:packageNames"))
        assertTrue(serviceConfig.contains("android:canRetrieveWindowContent=\"true\""))
        assertTrue(serviceConfig.contains("flagRetrieveInteractiveWindows"))
    }
}
