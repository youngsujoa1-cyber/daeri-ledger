package com.youngsu.daeriledger.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.23 배터리 최적화의 **순수 로직** 검사.
 *
 * 실사용자 제보: `"배터리가 너무 빨리 단다"`. 대리 앱을 켜 두고 대기하면 오더 목록·배차 시계가
 * 몇 초에 한 번 다시 그려지고, 그때마다 `windows` IPC 와 전체 화면 트리 탐색을 먼저 다 돌린 뒤
 * 디바운스로 버리고 있었다. [ScreenScanThrottle] 이 그 탐색 자체를 앱마다 250ms 에 한 번으로 줄이고,
 * [normalizeWhitespace] 가 노드마다 만들던 `Regex("\s+")` 할당을 없앤다.
 */
class ScreenScanThrottleTest {

    // ------------------------------------------------ 내용 갱신 스로틀 (v1.1.32: 60ms)

    @Test
    fun `v1_1_32 - 배포 스로틀은 0_06초마다 한 번 훑는다`() {
        // 순삭 콜 제보로 250ms → 60ms 로 좁혔다 — 같은 앱의 내용 갱신을 더 자주 훑는다
        val throttle = ScreenScanThrottle(minIntervalMs = CallCaptureService.CONTENT_THROTTLE_MS)
        assertTrue(throttle.allow("com.kakao.wheel.driver", now = 1_000L))
        assertFalse(throttle.allow("com.kakao.wheel.driver", now = 1_030L))
        assertFalse(throttle.allow("com.kakao.wheel.driver", now = 1_059L))
        assertTrue(throttle.allow("com.kakao.wheel.driver", now = 1_060L))
    }

    @Test
    fun `같은 앱의 내용 갱신은 0_25초에 한 번만 훑는다`() {
        val throttle = ScreenScanThrottle(minIntervalMs = 250L)
        assertTrue(throttle.allow("com.kakao.taxi.driver", now = 1_000L))
        // 시계·목록이 0.05초마다 바뀌어도 트리 탐색은 하지 않는다
        assertFalse(throttle.allow("com.kakao.taxi.driver", now = 1_050L))
        assertFalse(throttle.allow("com.kakao.taxi.driver", now = 1_200L))
        assertFalse(throttle.allow("com.kakao.taxi.driver", now = 1_249L))
        // 0.25초가 지나면 다시 훑는다
        assertTrue(throttle.allow("com.kakao.taxi.driver", now = 1_250L))
    }

    @Test
    fun `거른 이벤트는 시각을 밀지 않는다`() {
        // 0.05초마다 이벤트가 와도 마지막으로 **훑은** 때부터 0.25초를 센다
        val throttle = ScreenScanThrottle(minIntervalMs = 250L)
        assertTrue(throttle.allow("logi.d1", now = 1_000L))
        assertFalse(throttle.allow("logi.d1", now = 1_240L))
        assertTrue("거른 이벤트가 시각을 밀면 영영 못 읽어요", throttle.allow("logi.d1", now = 1_250L))
    }

    @Test
    fun `앱마다 따로 센다 — 로지 3개를 함께 띄워도 서로 막지 않는다`() {
        val throttle = ScreenScanThrottle(minIntervalMs = 250L)
        assertTrue(throttle.allow("logi.d1", now = 1_000L))
        assertTrue(throttle.allow("logi.d2", now = 1_000L))
        assertTrue(throttle.allow("logi.d3", now = 1_010L))
        assertFalse(throttle.allow("logi.d1", now = 1_020L))
        assertTrue(throttle.allow("logi.d2", now = 1_260L))
    }

    @Test
    fun `시계가 뒤로 가도 막지 않는다`() {
        val throttle = ScreenScanThrottle(minIntervalMs = 250L)
        assertTrue(throttle.allow("colmaner", now = 10_000L))
        // 기기 시계가 9초로 돌아간 경우 — 음수 차이를 '아직 안 됐다'로 오해하면 안 된다
        assertTrue(throttle.allow("colmaner", now = 9_000L))
        assertFalse(throttle.allow("colmaner", now = 9_100L))
    }

    @Test
    fun `서비스가 다시 붙으면 기억을 지운다`() {
        val throttle = ScreenScanThrottle(minIntervalMs = 250L)
        assertTrue(throttle.allow("daeri", now = 1_000L))
        assertFalse(throttle.allow("daeri", now = 1_050L))
        throttle.clear()
        assertTrue(throttle.allow("daeri", now = 1_060L))
    }

    // ------------------------------------------------ 글자 정규화 (정규식 대체)

    /** 예전 구현 — 이 함수와 결과가 같아야 콜 인식이 달라지지 않는다 */
    private fun oldNormalize(raw: String): String = raw.replace(Regex("\\s+"), " ").trim()

    @Test
    fun `공백·줄바꿈 정규화는 예전 정규식과 결과가 같다`() {
        val samples = listOf(
            "출발지   도착",
            "  강남역  →   삼성역  ",
            "1.4K",
            "",
            "   ",
            "줄\n바꿈\t탭",
            "청담동\n→\n갈현동",
            "38,000원",
            "굿서비스 07089490500",
            "a\u000Bb\u000Cc"
        )
        samples.forEach { raw ->
            assertEquals("'$raw'", oldNormalize(raw), normalizeWhitespace(raw))
        }
    }

    @Test
    fun `정규화 결과는 앞뒤 공백이 없고 공백이 겹치지 않는다`() {
        val text = normalizeWhitespace("  출발지 \u00A0 강남역   →  삼성역 \n")
        assertEquals("출발지 \u00A0 강남역 → 삼성역", text)
        // 공백이 없는 글자는 그대로 (가장 흔한 짧은 지명·금액)
        assertEquals("강남역", normalizeWhitespace("강남역"))
        assertEquals("", normalizeWhitespace(""))
    }
}
