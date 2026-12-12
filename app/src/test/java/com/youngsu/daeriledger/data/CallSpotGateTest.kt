package com.youngsu.daeriledger.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 떴던 콜 자동 집계 안전장치 — 2시간 같은 자리 중복 차단 (v1.0.51) */
class CallSpotGateTest {

    private val hour = 60 * 60_000L

    @Test
    fun `같은 자리는 2시간 안에 다시 보내지 않는다`() {
        val gate = CallSpotGate()
        val t = 1_000_000_000L

        assertTrue(gate.shouldSend("정자동", t))
        assertFalse("1시간 뒤 같은 동네는 다시 보내지 않는다", gate.shouldSend("정자동", t + hour))
        assertFalse("2시간 안쪽이면 그대로 막힌다", gate.shouldSend("정자동", t + 2 * hour - 1))
        assertTrue("2시간을 넘기면 다시 보낸다", gate.shouldSend("정자동", t + 2 * hour + 1))
    }

    @Test
    fun `공백·표기만 다른 같은 자리도 막는다`() {
        val gate = CallSpotGate()
        val t = 1_000_000_000L

        assertTrue(gate.shouldSend("정자동 힐튼호텔", t))
        assertFalse(gate.shouldSend("정자동힐튼호텔", t + 10 * 60_000L))
        // 같은 동네로 보이는 이름도 같은 자리다
        assertFalse(gate.shouldSend("성남시 분당구 정자동", t + 20 * 60_000L))
    }

    @Test
    fun `서로 다른 장소는 횟수 제한 없이 모두 보낸다`() {
        val gate = CallSpotGate()
        val t = 1_000_000_000L

        // 하루 건수 상한 없음 — 40곳을 연달아 보내도 모두 통과한다
        val names = (1..40).map { "동네$it" }
        names.forEachIndexed { index, name ->
            assertTrue("$name 은 처음이라 보내야 해요", gate.shouldSend(name, t + index * 60_000L))
        }
        // 다시 같은 자리만 막힌다
        assertFalse(gate.shouldSend("동네1", t + 41 * 60_000L))
        assertTrue("빈 이름은 집계하지 않는다", !gate.shouldSend("", t + 42 * 60_000L))
    }

    @Test
    fun `2시간이 지난 기록은 잊는다`() {
        val gate = CallSpotGate()
        val t = 1_000_000_000L

        assertTrue(gate.shouldSend("서현동", t))
        assertTrue(gate.shouldSend("수내동", t + hour))
        // 앞 기록이 지나면 같은 자리도 다시 보낼 수 있다
        assertTrue(gate.shouldSend("서현동", t + 2 * hour + 1))
    }
}
