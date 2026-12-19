package com.youngsu.daeriledger.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 창마다 따로 읽는 규칙 (v1.0.45) — 0.12초 디바운스·0.45초 상한 (v1.1.23).
 *
 * 실기기 제보: `"로지도 3개인데 다 인식이 안 되는 느낌"`. 로지 D1·D2·D3(와 콜마너 1/2/3)을
 * 번갈아 보면 서명을 하나만 들고 있을 때 한 창이 다른 창의 갱신에 묻혔다.
 *
 * 2026-12-06 `"더빠르겨는안대?"` → 0.5초/1초(v1.0.61) · 2026-12-09 떴던 콜 누락 대화 → 0.25초/0.5초(v1.0.71)
 * · 2026-12-15 `"들어오다사라지는것들못읽더라고"` → 0.08초/0.2초(v1.1.19)
 * · 2026-12-17 `"배터리가 너무 빨리 단다"` → **0.12초/0.45초**(v1.1.23, 대신 같은 앱의 내용 갱신은
 * [ScreenScanThrottle] 이 250ms 에 한 번만 훑는다 — 서명이 바뀐 새 콜은 여전히 바로 읽는다).
 * · 2026-12-19 `"다른어플들은 떳던콜이 순삭돼도잘잡히는데우리거는왜그러지?"` → **0.06초/0.25초**
 * (v1.1.32 — 순삭 콜을 놓치지 않도록 전체 창 스캔 스로틀도 60ms 로 좁혔다).
 */
class ScreenDebounceTest {

    /** 배포 빌드와 같은 값 — [com.youngsu.daeriledger.auto.CallCaptureService] 의 상수와 같다 */
    private val windowMs = 60L
    private val maxWaitMs = 250L

    @Test
    fun `같은 창을 같은 글자로 다시 보면 건너뛴다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_050L))
        // 0.12초가 지나면 다시 읽는다
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L + windowMs))
    }

    @Test
    fun `창이 다르면 서로 막지 않는다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        // 다른 앱(로지 D2)의 창은 같은 글자라도 따로 읽는다
        assertTrue(debounce.shouldParse("logi5#2", 100, now = 1_010L))
        // 세 번째 창(로지 D3)도 마찬가지
        assertTrue(debounce.shouldParse("logi6#3", 100, now = 1_020L))
        // 다시 첫 창 — 자기 글자가 그대로면 건너뛴다 (마지막으로 읽은 지 0.12초가 안 됐다)
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_030L))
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

    // ------------------------------------------------ 상한 — 화면이 계속 바뀌어도 반드시 한 번은 읽는다

    @Test
    fun `화면이 계속 바뀌어도 상한마다 한 번은 읽는다`() {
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
        // 글자가 0.5초마다 바뀌므로 5초 동안 11번 모두 읽는다
        assertEquals(11, reads.size)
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
    fun `화면이 조용해지면 0_06초 만에 읽는다`() {
        val debounce = ScreenDebounce(windowMs, maxWaitMs)
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_000L))
        assertFalse(debounce.shouldParse("logi4#1", 100, now = 1_059L))
        assertTrue(debounce.shouldParse("logi4#1", 100, now = 1_060L))
    }

    // ------------------------------------------------ v1.1.23 → v1.1.32 — 0.06초 간격 · 0.06초 스로틀

    @Test
    fun `배포 빌드는 0_06초 디바운스와 0_25초 상한을 쓴다`() {
        // v1.1.32 요청: `"다른어플들은 떳던콜이 순삭돼도잘잡히는데우리거는왜그러지?"`
        // 0.1~0.2초 만에 사라지는 순삭 콜도 읽기 전에 놓치지 않게 간격을 다시 좁혔다.
        assertEquals(60L, CallCaptureService.SCREEN_DEBOUNCE_MS)
        assertEquals(250L, CallCaptureService.SCREEN_MAX_WAIT_MS)
        assertEquals(60L, CallCaptureService.CONTENT_THROTTLE_MS)
        // 부분 트리 빠른 읽기·알림 반복 차단 상수도 함께 고정한다
        assertEquals(120L, CallCaptureService.FAST_DEBOUNCE_MS)
        assertEquals(2_000L, CallCaptureService.NOTIFICATION_DEDUP_MS)
        // 상한은 디바운스보다 넉넉해야 한다 — 같은 화면을 계속 보고 있어도 0.25초마다 한 번은 읽는다
        assertTrue(CallCaptureService.SCREEN_MAX_WAIT_MS >= CallCaptureService.SCREEN_DEBOUNCE_MS * 2)
    }

    @Test
    fun `0_1초 만에 들어왔다 사라진 콜 화면도 읽는다`() {
        // 배차가 걸리면 콜 팝업이 0.1초 만에 사라지는 앱 — 그 사이 새 글자(서명 2)로 바뀌면 바로 읽는다
        val debounce = ScreenDebounce(
            CallCaptureService.SCREEN_DEBOUNCE_MS,
            CallCaptureService.SCREEN_MAX_WAIT_MS
        )
        assertTrue(debounce.shouldParse("kakao#4", 1, now = 1_000L))
        assertTrue("0.1초 만에 뜬 새 콜을 놓쳤어요", debounce.shouldParse("kakao#4", 2, now = 1_100L))
        // 같은 글자로 깜빡이면 다시 파싱하지 않는다 (부하 제한)
        assertFalse(debounce.shouldParse("kakao#4", 2, now = 1_150L))
    }

    @Test
    fun `같은 화면이 0_06초마다 다시 떠도 다시 읽는다`() {
        // 1초에 열일곱 번 — 예전 0.12초 간격이면 놓쳤을 같은 글자 화면을 다시 본다
        val debounce = ScreenDebounce(
            CallCaptureService.SCREEN_DEBOUNCE_MS,
            CallCaptureService.SCREEN_MAX_WAIT_MS
        )
        var reads = 0
        var t = 1_000L
        while (t < 2_000L) {
            if (debounce.shouldParse("colmaner#8", 777, now = t)) reads++
            t += 60L
        }
        assertEquals("1초 동안 같은 화면을 17번 읽어야 해요", 17, reads)
    }
}
