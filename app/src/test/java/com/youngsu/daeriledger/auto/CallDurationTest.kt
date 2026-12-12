package com.youngsu.daeriledger.auto

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 자동 콜카드의 운행 시간 계산 — 완료 화면을 실제로 읽었을 때만, 이상한 값은 안 남긴다.
 */
class CallDurationTest {

    private val minute = 60_000L
    private val base = 1_766_000_000_000L

    @Test
    fun `배차에서 완료까지 41분을 계산한다`() {
        assertEquals(41, CallDuration.from(base, base + 41 * minute))
    }

    @Test
    fun `한쪽 시각을 모르면 0 - 지어내지 않는다`() {
        assertEquals(0, CallDuration.from(0L, base + 30 * minute))
        assertEquals(0, CallDuration.from(base, 0L))
    }

    @Test
    fun `완료가 배차보다 빠르거나 같으면 0`() {
        assertEquals(0, CallDuration.from(base, base))
        assertEquals(0, CallDuration.from(base, base - 5 * minute))
    }

    @Test
    fun `1분 미만·6시간 초과는 오인식으로 본다`() {
        assertEquals(0, CallDuration.from(base, base + 30_000L))
        assertEquals(0, CallDuration.from(base, base + 6 * 60 * minute + minute))
        assertEquals(360, CallDuration.from(base, base + 360 * minute))
    }

    @Test
    fun `이미 적어 둔 운행 시간은 덮어쓰지 않는다`() {
        assertEquals(41, CallDuration.fill(existingMinutes = 41, computedMinutes = 30))
        assertEquals(30, CallDuration.fill(existingMinutes = 0, computedMinutes = 30))
        assertEquals(0, CallDuration.fill(existingMinutes = 0, computedMinutes = 0))
    }
}
