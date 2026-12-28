package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * **이달의 추천왕** 규칙 (v1.1.45) — 초대 코드 생성·정리·검증, 닉네임, KST 월, 보상 표, 공유 링크·설치 리퍼러 파싱.
 */
class ReferralCodeTest {

    // ------------------------------------------------------------ 코드 생성

    @Test
    fun `기기 해시에서 같은 코드가 결정적으로 나온다`() {
        val hash = "0123456789abcdef0123456789abcdef"
        val a = ReferralCode.generate(hash)
        val b = ReferralCode.generate(hash)
        assertEquals(a, b)
        assertEquals(6, a.length)
        assertTrue(ReferralCode.isValid(a))
    }

    @Test
    fun `다른 기기 해시는 다른 코드가 된다`() {
        val a = ReferralCode.generate("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
        val b = ReferralCode.generate("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        assertFalse(a == b)
    }

    @Test
    fun `코드에는 0 O 1 I 가 한 글자도 나오지 않는다`() {
        val banned = setOf('0', 'O', '1', 'I')
        for (i in 0 until 500) {
            val hash = String.format("%032x", i * 2654435761L)
            val code = ReferralCode.generate(hash)
            assertEquals("길이 6", 6, code.length)
            assertTrue("형식 $code", ReferralCode.isValid(code))
            for (ch in code) {
                assertFalse("금지 문자 $ch in $code", ch in banned)
                assertTrue("알파벳 밖 $ch", ch in ReferralCode.ALPHABET)
            }
        }
    }

    @Test
    fun `알파벳은 32글자이고 0 O 1 I 를 뺀 대문자·숫자다`() {
        assertEquals(32, ReferralCode.ALPHABET.length)
        assertEquals(32, ReferralCode.ALPHABET.toCharArray().distinct().size)
        for (ch in ReferralCode.ALPHABET) {
            assertTrue(ch.toString(), ch in '2'..'9' || ch in 'A'..'Z')
        }
        assertFalse('0' in ReferralCode.ALPHABET)
        assertFalse('O' in ReferralCode.ALPHABET)
        assertFalse('1' in ReferralCode.ALPHABET)
        assertFalse('I' in ReferralCode.ALPHABET)
    }

    // ------------------------------------------------------------ 입력 정리 · 검증

    @Test
    fun `입력은 공백·하이픈·밑줄을 떼고 대문자로 바꾼다`() {
        assertEquals("4K8M9P", ReferralCode.normalize(" 4k8m9p "))
        assertEquals("4K8M9P", ReferralCode.normalize("4k8-m9p"))
        assertEquals("4K8M9P", ReferralCode.normalize("4K8M_9P"))
        assertEquals("4K8M9P", ReferralCode.normalize("4K8M 9P"))
    }

    @Test
    fun `형식 오류 코드는 거절한다`() {
        assertFalse(ReferralCode.isValid(""))
        assertFalse(ReferralCode.isValid("4K8M9"))     // 5자리
        assertFalse(ReferralCode.isValid("4K8M9PX"))   // 7자리
        assertFalse(ReferralCode.isValid("4K8M90"))    // 0
        assertFalse(ReferralCode.isValid("4K8M9O"))    // O
        assertFalse(ReferralCode.isValid("4K8M91"))    // 1
        assertFalse(ReferralCode.isValid("4K8M9I"))    // I
        assertFalse(ReferralCode.isValid("4k8m9p"))    // 소문자
        assertFalse(ReferralCode.isValid("4K8M9!"))    // 기호
    }

    @Test
    fun `기본 닉네임은 기사님_ + 코드 뒤 4자리`() {
        assertEquals("기사님_M9P3", ReferralCode.defaultNickname("4K8M9P3"))
        assertEquals("기사님_M9P3", ReferralCode.defaultNickname("ABK8M9P3")) // 8자리여도 뒤 4자리
    }

    @Test
    fun `닉네임은 1~12자만 받고 공백을 정리한다`() {
        assertEquals("밤길기사", ReferralCode.normalizeNickname("  밤길기사  "))
        assertEquals("밤길 기사", ReferralCode.normalizeNickname("밤길   기사"))
        assertEquals("열두글자닉네임입니다", ReferralCode.normalizeNickname("열두글자닉네임입니다"))
        assertEquals("12자", "가나다라마바사아자차카타".length, 12)
        assertEquals("가나다라마바사아자차카타", ReferralCode.normalizeNickname("가나다라마바사아자차카타"))
        assertNull(ReferralCode.normalizeNickname(""))
        assertNull(ReferralCode.normalizeNickname("   "))
        // 13자 — 거절
        assertNull(ReferralCode.normalizeNickname("가나다라마바사아자차카타파"))
        // 제어문자는 지운다
        assertEquals("기사님", ReferralCode.normalizeNickname("기사\n님"))
    }

    // ------------------------------------------------------------ KST 월

    @Test
    fun `월은 KST 기준으로 나뉜다`() {
        // 2026-12-31 14:59:59 UTC = 2026-12-31 23:59:59 KST → 2026-12
        assertEquals("2026-12", ReferralCode.monthKey(Instant.parse("2026-12-31T14:59:59Z").toEpochMilli()))
        // 2026-12-31 15:00:00 UTC = 2027-01-01 00:00:00 KST → 2027-01
        assertEquals("2027-01", ReferralCode.monthKey(Instant.parse("2026-12-31T15:00:00Z").toEpochMilli()))
        // 2026-12-28 05:18 UTC = 2026-12-28 14:18 KST → 2026-12
        assertEquals("2026-12", ReferralCode.monthKey(Instant.parse("2026-12-28T05:18:00Z").toEpochMilli()))
    }

    // ------------------------------------------------------------ 오픈 기념 1차 이벤트 기간 (v1.1.46)

    @Test
    fun `이벤트 기간 키는 2026-12 와 2027-01 을 2027-01 하나로 합친다`() {
        // 2026-12-01 00:00:00 KST = 2026-11-30 15:00:00 UTC
        assertEquals("2027-01", ReferralCode.eventPeriodKey(Instant.parse("2026-11-30T15:00:00Z").toEpochMilli()))
        // 2026-12-28 15:00 KST
        assertEquals("2027-01", ReferralCode.eventPeriodKey(Instant.parse("2026-12-28T06:00:00Z").toEpochMilli()))
        // 2026-12-31 23:59:59 KST = 2026-12-31 14:59:59 UTC
        assertEquals("2027-01", ReferralCode.eventPeriodKey(Instant.parse("2026-12-31T14:59:59Z").toEpochMilli()))
        // 2027-01-01 00:00:00 KST = 2026-12-31 15:00:00 UTC
        assertEquals("2027-01", ReferralCode.eventPeriodKey(Instant.parse("2026-12-31T15:00:00Z").toEpochMilli()))
        // 마감 순간 2027-01-30 23:59:59 KST = 2027-01-30 14:59:59 UTC
        assertEquals("2027-01", ReferralCode.eventPeriodKey(Instant.parse("2027-01-30T14:59:59Z").toEpochMilli()))
        // 2027-02-01 00:00:00 KST = 2027-01-31 15:00:00 UTC → 다음 달
        assertEquals("2027-02", ReferralCode.eventPeriodKey(Instant.parse("2027-01-31T15:00:00Z").toEpochMilli()))
        // 자연 월(monthKey)은 바뀌지 않는다
        assertEquals("2026-12", ReferralCode.monthKey(Instant.parse("2026-12-28T06:00:00Z").toEpochMilli()))
        assertEquals("2027-01", ReferralCode.monthKey(Instant.parse("2027-01-15T06:00:00Z").toEpochMilli()))
    }

    @Test
    fun `이벤트는 2027-01-30 23시 59분 59초까지고 1월 31일 0시부터 끝난다`() {
        // 2026-12-01 00:00:00 KST — 시작
        assertTrue(ReferralEvent.isActive(Instant.parse("2026-11-30T15:00:00Z").toEpochMilli()))
        // 시작 직전은 아직 아니다
        assertFalse(ReferralEvent.isActive(Instant.parse("2026-11-30T14:59:59Z").toEpochMilli()))
        // 마감일 2027-01-30 23:59:59 KST — 활성
        assertTrue(ReferralEvent.isActive(Instant.parse("2027-01-30T14:59:59Z").toEpochMilli()))
        assertTrue(ReferralEvent.isActive(Instant.parse("2027-01-30T14:59:59.999Z").toEpochMilli()))
        // 2027-01-31 00:00:00 KST — 마감 (종료)
        assertFalse(ReferralEvent.isActive(Instant.parse("2027-01-30T15:00:00Z").toEpochMilli()))
        assertFalse(ReferralEvent.isActive(Instant.parse("2027-02-01T00:00:00Z").toEpochMilli()))
    }

    @Test
    fun `마감 뒤에는 홈 배너와 안내 팝업이 모두 숨는다`() {
        val lastSecond = Instant.parse("2027-01-30T14:59:59Z").toEpochMilli() // 2027-01-30 23:59:59 KST
        val ended = Instant.parse("2027-01-30T15:00:00Z").toEpochMilli()    // 2027-01-31 00:00:00 KST
        // 마감 직전
        assertTrue(ReferralEvent.bannerVisible(lastSecond))
        assertTrue(ReferralEvent.popupDue(lastSecond, hiddenForever = false, snoozedDay = ""))
        // 숨김 플래그가 없으면 마감 날에도 뜬다
        assertTrue(ReferralEvent.popupDue(lastSecond, hiddenForever = false, snoozedDay = "2027-01-29"))
        // 마감 뒤 — 배너 숨김 · 팝업 미표시 (숨김 플래그와 상관없이)
        assertFalse(ReferralEvent.bannerVisible(ended))
        assertFalse(ReferralEvent.popupDue(ended, hiddenForever = false, snoozedDay = ""))
        assertFalse(ReferralEvent.popupDue(ended, hiddenForever = false, snoozedDay = "2027-01-29"))
        assertFalse(ReferralEvent.popupDue(ended, hiddenForever = true, snoozedDay = ""))
        assertFalse(ReferralEvent.bannerVisible(Instant.parse("2027-01-31T14:59:59Z").toEpochMilli()))
    }

    @Test
    fun `팝업은 다시 보지 않기 전까지 하루에 한 번이고 닫은 날만 숨는다`() {
        // 2026-12-28 15:00 KST
        val day1 = Instant.parse("2026-12-28T06:00:00Z").toEpochMilli()
        // 2026-12-28 23:59:59 KST — 같은 날 마지막 초
        val day1Late = Instant.parse("2026-12-28T14:59:59Z").toEpochMilli()
        // 2026-12-29 00:00:00 KST — 다음 날 첫 초
        val day2 = Instant.parse("2026-12-28T15:00:00Z").toEpochMilli()
        assertEquals("2026-12-28", ReferralEvent.dayKey(day1))
        assertEquals("2026-12-28", ReferralEvent.dayKey(day1Late))
        assertEquals("2026-12-29", ReferralEvent.dayKey(day2))

        // 아직 닫은 적 없음 → 뜬다
        assertTrue(ReferralEvent.popupDue(day1, hiddenForever = false, snoozedDay = ""))
        // 오늘 닫았다 → 같은 날(자정 직전까지)은 안 뜬다
        assertFalse(ReferralEvent.popupDue(day1, hiddenForever = false, snoozedDay = "2026-12-28"))
        assertFalse(ReferralEvent.popupDue(day1Late, hiddenForever = false, snoozedDay = "2026-12-28"))
        // 다음 날(KST 00:00) → 다시 1회 뜬다
        assertTrue(ReferralEvent.popupDue(day2, hiddenForever = false, snoozedDay = "2026-12-28"))
        // 다시 보지 않기 → 같은 날이든 다음 날이든 영구 미표시
        assertFalse(ReferralEvent.popupDue(day1, hiddenForever = true, snoozedDay = ""))
        assertFalse(ReferralEvent.popupDue(day2, hiddenForever = true, snoozedDay = "2026-12-28"))
        assertFalse(ReferralEvent.popupDue(day2, hiddenForever = true, snoozedDay = ""))
    }

    @Test
    fun `이벤트 문구는 1월 30일 밤 12시 마감으로 통일돼 있다`() {
        assertEquals("이벤트 기간: ~ 2027-01-30 23:59 (밤 12시) 마감", ReferralEvent.PERIOD_TEXT)
        assertEquals("이달의 추천왕 · 1등 2만 원권 (1/30 마감)", ReferralEvent.BANNER_TEXT)
        assertTrue(ReferralEvent.BANNER_TEXT.contains("1/30 마감"))
        assertFalse(ReferralEvent.BANNER_TEXT.contains("1/31"))
        assertEquals("이달의 추천왕 이벤트 (오픈 기념)", ReferralEvent.POPUP_TITLE)
        assertEquals(
            "친구 초대하고 운행 3건 기록되면 인정! 1등 GS25/CU 2만 원권 등 총 10명 증정 (~2027년 1월 30일 24:00 마감)",
            ReferralEvent.POPUP_MESSAGE
        )
        assertEquals("닫기", ReferralEvent.POPUP_CLOSE)
        assertEquals("추천왕 보기", ReferralEvent.POPUP_VIEW)
        assertEquals("다시 보지 않기", ReferralEvent.POPUP_HIDE_FOREVER)
        // 기간 이름 — 이벤트 키는 오픈 기념 1차 이벤트, 그 밖은 자연 월 라벨
        assertEquals("오픈 기념 1차 이벤트", ReferralEvent.shortLabel("2027-01"))
        assertEquals("2026년 12월", ReferralEvent.shortLabel("2026-12"))
        assertEquals("2027년 2월", ReferralEvent.shortLabel("2027-02"))
    }

    @Test
    fun `월 라벨을 한국어로 바꾼다`() {
        assertEquals("2026년 12월", ReferralCode.monthLabel("2026-12"))
        assertEquals("2027년 1월", ReferralCode.monthLabel("2027-01"))
        assertEquals("이상한값", ReferralCode.monthLabel("이상한값"))
    }

    // ------------------------------------------------------------ 보상 규칙

    @Test
    fun `보상 표는 최대 월 49,000원이다`() {
        assertEquals(49_000, ReferralReward.maxMonthlyWon)
        assertEquals(4, ReferralReward.TIERS.size)
        assertEquals("1등", ReferralReward.TIERS[0].rankLabel)
        assertEquals("GS25/CU 2만 원권", ReferralReward.TIERS[0].reward)
        assertEquals(10, ReferralReward.TIERS[0].minQualified)
        assertEquals("GS25/CU 1만 원권", ReferralReward.TIERS[1].reward)
        assertEquals(5, ReferralReward.TIERS[1].minQualified)
        assertEquals("GS25/CU 5천 원권", ReferralReward.TIERS[2].reward)
        assertEquals(3, ReferralReward.TIERS[2].minQualified)
        assertEquals("4~10등", ReferralReward.TIERS[3].rankLabel)
        assertEquals("메가커피 아메리카노 1잔", ReferralReward.TIERS[3].reward)
        assertEquals(1, ReferralReward.TIERS[3].minQualified)
    }

    @Test
    fun `등수별 최소 인원을 못 채우면 보상이 없다`() {
        // 1등 최소 10명
        assertNull(ReferralReward.rewardFor(1, 9))
        assertEquals("GS25/CU 2만 원권", ReferralReward.rewardFor(1, 10))
        assertEquals("GS25/CU 2만 원권", ReferralReward.rewardFor(1, 15))
        // 2등 최소 5명
        assertNull(ReferralReward.rewardFor(2, 4))
        assertEquals("GS25/CU 1만 원권", ReferralReward.rewardFor(2, 5))
        // 3등 최소 3명
        assertNull(ReferralReward.rewardFor(3, 2))
        assertEquals("GS25/CU 5천 원권", ReferralReward.rewardFor(3, 3))
        // 4~10등 최소 1명
        assertNull(ReferralReward.rewardFor(4, 0))
        assertEquals("메가커피 아메리카노 1잔", ReferralReward.rewardFor(4, 1))
        assertEquals("메가커피 아메리카노 1잔", ReferralReward.rewardFor(10, 1))
        // 11등 아래·0 이하 등수는 없다
        assertNull(ReferralReward.rewardFor(11, 50))
        assertNull(ReferralReward.rewardFor(0, 50))
        assertNull(ReferralReward.rewardFor(-1, 50))
    }

    @Test
    fun `필수 고지 문구가 그대로 들어 있다`() {
        assertEquals(
            "※ 친구 운행 3건 완료 시 인정 · 동점 시 해당 인원을 먼저 달성한 순 · 당첨 시 내 코드 화면 캡처로 수령",
            ReferralReward.NOTICE
        )
    }

    // ------------------------------------------------------------ 공유 링크 · 설치 리퍼러

    @Test
    fun `공유 링크는 Play 스토어 주소에 referrer=ref 인코딩을 붙인다`() {
        val link = ReferralShare.link("4K8M9P")
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.youngsu.daeriledger&referrer=ref%3D4K8M9P",
            link
        )
    }

    @Test
    fun `공유 문구에는 링크와 수동 입력용 6자리 코드가 함께 있다`() {
        val msg = ReferralShare.message("4K8M9P")
        assertTrue(msg.contains("4K8M9P"))
        assertTrue(msg.contains("referrer=ref%3D4K8M9P"))
        assertTrue(msg.contains("https://play.google.com/store/apps/details?id=com.youngsu.daeriledger"))
    }

    @Test
    fun `설치 리퍼러는 풀린 값과 인코딩된 값을 모두 읽는다`() {
        assertEquals("4K8M9P", ReferralReferrer.parse("ref=4K8M9P"))
        assertEquals("4K8M9P", ReferralReferrer.parse("ref%3D4K8M9P"))
        assertEquals("4K8M9P", ReferralReferrer.parse("ref%3d4K8M9P"))
        assertEquals("4K8M9P", ReferralReferrer.parse("ref%3D4k8m9p"))
        assertEquals("4K8M9P", ReferralReferrer.parse("utm_source=share&ref=4K8M9P&utm_medium=link"))
        assertEquals("4K8M9P", ReferralReferrer.parse("utm_source=share&ref%3D4K8M9P"))
        assertEquals("4K8M9P", ReferralReferrer.parse("REF=4K8M9P"))
        assertEquals("4K8M9P", ReferralReferrer.parse("ref= 4K8-M9P "))
    }

    @Test
    fun `잘못된 리퍼러 파라미터는 null 이다`() {
        assertNull(ReferralReferrer.parse(""))
        assertNull(ReferralReferrer.parse("   "))
        assertNull(ReferralReferrer.parse("utm_source=google-play&utm_medium=organic"))
        assertNull(ReferralReferrer.parse("ref="))
        assertNull(ReferralReferrer.parse("ref%3D"))
        assertNull(ReferralReferrer.parse("ref=ABC"))           // 길이 부족
        assertNull(ReferralReferrer.parse("ref=4K8M90"))        // 0 금지
        assertNull(ReferralReferrer.parse("ref=4K8M91"))        // 1 금지
        assertNull(ReferralReferrer.parse("ref=4K8M9I"))        // I 금지
        assertNull(ReferralReferrer.parse("ref=4K8M9O"))        // O 금지
        assertNull(ReferralReferrer.parse("ref=4K8M9PX"))       // 7자리
        assertNull(ReferralReferrer.parse("4K8M9P"))            // ref 키 없음
        assertNull(ReferralReferrer.parse("other=4K8M9P"))
        assertNull(ReferralReferrer.parse("xref=4K8M9P"))
    }

    // ------------------------------------------------------------ 수동·자동 공통 검증

    @Test
    fun `형식 오류 본인 코드 이미 입력한 기기를 차단한다`() {
        val my = "4K8M9P"
        assertEquals(ReferralInvite.MSG_BAD_FORMAT, ReferralInvite.rejectReason("123", my, false))
        assertEquals(ReferralInvite.MSG_BAD_FORMAT, ReferralInvite.rejectReason("4K8M90", my, false))
        assertEquals(ReferralInvite.MSG_SELF, ReferralInvite.rejectReason("4k8m9p", my, false))
        assertEquals(ReferralInvite.MSG_SELF, ReferralInvite.rejectReason("4K8-M9P", my, false))
        // 이미 넣은 기기는 다른 코드도, 같은 코드도 거절 (기기당 평생 1회)
        assertEquals(ReferralInvite.MSG_ALREADY, ReferralInvite.rejectReason("AB23CD", my, true))
        assertEquals(ReferralInvite.MSG_ALREADY, ReferralInvite.rejectReason("4K8M9P", my, true))
        // 받을 수 있는 코드
        assertNull(ReferralInvite.rejectReason("ab23cd", my, false))
        assertNull(ReferralInvite.rejectReason("AB23-CD", my, false))
        assertNotNull(ReferralInvite.rejectReason("", my, false))
    }

    // ------------------------------------------------------------ 홈 배너 2줄째 · 버튼 (v1.1.47)

    @Test
    fun `배너 2줄째 문구는 순위와 인정 인원을 보여 주고 없으면 순위 없음 안내다`() {
        assertEquals("내 순위 3위 · 2명 인정", ReferralEvent.bannerRankText(3, 2))
        assertEquals("내 순위 1위 · 10명 인정", ReferralEvent.bannerRankText(1, 10))
        assertEquals("내 순위 · 아직 없음 (순위 확인해 보세요)", ReferralEvent.bannerRankText(null, 0))
        assertEquals("내 순위 · 아직 없음 (순위 확인해 보세요)", ReferralEvent.bannerRankText(null, 5))
        assertEquals("내 순위 · 아직 없음 (순위 확인해 보세요)", ReferralEvent.bannerRankText(2, 0))
        assertEquals("내 순위 · 아직 없음 (순위 확인해 보세요)", ReferralEvent.bannerRankText(0, 1))
        assertEquals(ReferralEvent.BANNER_RANK_NONE, ReferralEvent.bannerRankText(null, 0))
        assertEquals("순위 보기", ReferralEvent.BANNER_SHOW_RANK)
        assertEquals("초대하기", ReferralEvent.BANNER_INVITE)
    }
}
