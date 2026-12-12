package com.youngsu.daeriledger.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 창마다 따로 읽는 규칙 (v1.0.45) — 0.25초 디바운스·0.5초 상한 (v1.0.71).
 *
 * 실기기 제보: `"로지도 3개인데 다 인식이 안 되는 느낌"`. 로지 D1·D2·D3(와 콜마너 1/2/3)을
 * 번갈아 보면 서명을 하나만 들고 있을 때 한 창이 다른 창의 갱신에 묻혔다.
 *
 * 2026-12-06 `"더빠르겨는안대?"` → 0.5초/1초(v1.0.61) · 2026-12-09 떴던 콜 누락 대화 → **0.25초/0.5초**(v1.0.71).
 */
class ScreenDebounceTest {

    /** 배포 빌드와 같은 값 — [com.youngsu.daeriledger.auto.CallCaptureService] 의 상수와 같다 */
    private val windowMs = 250L
    private val maxWaitMs = 500L

    @Test
    fun `같은 창을 같은 글자로 다시 보면 건너뛴다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_100L))
        // 0.25초가 지나면 다시 읽는다
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L + windowMs))
    }

    @Test
    fun `창이 다르면 서로 막지 않는다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        // 다른 앱(로지 D2)의 창은 같은 글자라도 따로 읽는다
        assertTrue(debounce.shouldParse("logi5#2", 100, now = 1_100L))
        // 세 번째 창(로지 D3)도 마찬가지
        assertTrue(debounce.shouldParse("logi6#3", 100, now = 1_200L))
        // 다시 첫 창 — 자기 글자가 그대로면 건너뛴다 (마지막으로 읽은 지 0.25초가 안 됐다)
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_200L))
    }

    @Test
    fun `같은 창이라도 글자가 바뀌면 바로 읽는다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("colmaner#8", 100, now = 1_000L))
        assertTrue(debounce.shouldParse("colmaner#8", 200, now = 1_000L))
    }

    @Test
    fun `오래된 창 기억은 버린다`() {
        val debounce = ScreenDebounce(windowMs, maxEntries = 2)
        assertTrue(debounce.shouldParse("a#1", 1, now = 0L))
        assertTrue(debounce.shouldParse("b#2", 2, now = 1_000L))
        assertTrue(debounce.shouldParse("c#3", 3, now = 2_000L))
        // 가장 오래된 `a#1` 은 잊혔으니 같은 글자라도 다시 읽는다
        assertTrue(debounce.shouldParse("a#1", 1, now = 2_100L))
    }

    // ------------------------------------------------ v1.0.61 — 1초 안에 반드시 한 번 읽는다

    @Test
    fun `화면이 0_5초마다 바뀌어도 1초 안에 반드시 한 번은 읽는다`() {
        // 로지 오더 목록·배차 시계가 0.5초마다 새로 그려지는 화면 — 글자가 매번 달라진다
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        val reads = ArrayList<Long>()
        var t = 10_000L
        while (t <= 15_000L) {
            if (debounce.shouldParse("colmaner#8", signature = (t / 500).toInt(), now = t)) {
                reads.add(t)
            }
            t += 500L
        }
        // 5초 동안 최소 5번은 읽었고, 읽기 사이 간격은 어느 때도 1초를 넘지 않는다
        assertTrue("5초 안에 읽은 횟수: ${reads.size}", reads.size >= 5)
        var previous = 10_000L - 1_000L
        reads.forEach { at ->
            assertTrue("읽기 사이 ${at - previous}ms — 1초 상한을 넘었다", at - previous <= 1_000L)
            previous = at
        }
        assertEquals(10_000L, reads.first())
    }

    @Test
    fun `글자가 그대로여도 상한이 지나면 한 번은 다시 읽는다`() {
        // 상한은 창 크기와 상관없이 지켜진다 — 창을 길게 잡아도 상한마다 한 번은 읽는다
        val debounce = ScreenDebounce(windowMs = 5_000L, maxWaitMs = 1_000L)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_500L))
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_999L))
        // 마지막으로 읽은 지 1초 — 글자가 같아도 반드시 한 번 읽는다
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 2_000L))
        // 그 뒤 다시 1초를 세어 잰다
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 2_900L))
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 3_000L))
    }

    @Test
    fun `화면이 조용해지면 0_25초 만에 읽는다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_249L))
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_250L))
    }

    // ------------------------------------------------ v1.0.71 — 0.25초 간격

    @Test
    fun `배포 빌드는 0_25초 디바운스와 0_5초 상한을 쓴다`() {
        // 요청: 떴던 콜이 빠지는 이유가 "화면이 잠깐 멈춘 순간만 읽어서" 였다 — 0.5초 → 0.25초
        assertEquals(250L, CallCaptureService.SCREEN_DEBOUNCE_MS)
        assertEquals(500L, CallCaptureService.SCREEN_MAX_WAIT_MS)
        // 상한은 디바운스의 2배 — v1.0.61 의 0.5초/1초 비율 그대로
        assertEquals(CallCaptureService.SCREEN_DEBOUNCE_MS * 2, CallCaptureService.SCREEN_MAX_WAIT_MS)
    }

    @Test
    fun `0_25초 만에 같은 화면이 다시 떠도 다시 읽는다`() {
        // 1초에 네 번까지 — 예전 0.5초 간격이면 놓쳤을 같은 글자 화면을 다시 본다
        val debounce = ScreenDebounce(
            CallCaptureService.SCREEN_DEBOUNCE_MS,
            CallCaptureService.SCREEN_MAX_WAIT_MS
        )
        var reads = 0
        var t = 1_000L
        while (t < 2_000L) {
            if (debounce.shouldParse("colmaner#8", 777, now = t)) reads++
            t += 250L
        }
        assertEquals("1초 동안 같은 화면을 4번 읽어야 해요", 4, reads)
    }
}
