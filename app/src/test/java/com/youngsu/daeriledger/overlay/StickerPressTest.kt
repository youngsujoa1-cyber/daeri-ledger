package com.youngsu.daeriledger.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 어플 스티커를 누르고 있을 때의 규칙 — **꾹 눌러야 끌린다** (v1.0.48).
 *
 * 사용자: `"대리 아이콘들이 지금은 살짝만 움직여도 따라 움직여 버린다.
 * 원래 앱 스티커처럼 꾹 누르고 있어야 움직일 수 있도록 바꿔 달라"`.
 */
class StickerPressTest {

    private val slop = 16f

    private fun press() = StickerPress(slop = slop)

    @Test
    fun `꾹 누르기 전에는 살짝 흔들려도 끌리지 않고 탭으로 남는다`() {
        val p = press()
        p.down()
        assertFalse(p.move(6f, 4f))
        assertFalse(p.move(-9f, 2f))
        assertFalse("슬롭 안에서는 미끄러짐도 아니다", p.slipped)
        assertEquals(StickerPress.Release.LAUNCH, p.release())
    }

    @Test
    fun `꾹 누르기 전에 슬롭을 넘겨 미끄러지면 아무 일도 하지 않는다`() {
        val p = press()
        p.down()
        assertFalse(p.move(60f, 3f))
        assertTrue(p.slipped)
        // 손가락이 이미 미끄러졌으면 타이머가 끝나도 꾹 누르기로 확정되지 않는다
        assertFalse(p.arm())
        assertFalse(p.armed)
        assertFalse(p.move(3f, 3f))
        assertEquals(StickerPress.Release.NOTHING, p.release())
    }

    @Test
    fun `꾹 누른 뒤에만 움직이고 손을 떼면 이동으로 끝난다`() {
        val p = press()
        p.down()
        assertFalse(p.move(6f, 4f))
        assertTrue(p.arm())
        assertTrue(p.move(80f, 40f))
        assertTrue(p.dragging)
        assertEquals(StickerPress.Release.MOVE, p.release())
    }

    @Test
    fun `꾹 눌렀다가 움직이지 않고 떼면 설정이다`() {
        val p = press()
        p.down()
        assertTrue(p.arm())
        assertFalse(p.dragging)
        assertEquals(StickerPress.Release.SETTINGS, p.release())
    }

    @Test
    fun `취소된 누르기는 상태를 비우고 다음 누르기는 정상 동작한다`() {
        val p = press()
        p.down()
        p.arm()
        p.move(50f, 50f)
        p.cancel()
        assertFalse(p.armed)
        assertFalse(p.dragging)
        assertFalse(p.slipped)

        p.down()
        assertTrue(p.arm())
        assertEquals(StickerPress.Release.SETTINGS, p.release())
    }

    @Test
    fun `꾹 누르는 시간은 요청한 350~400ms 안이다`() {
        assertTrue(
            "꾹 누르기 시간이 ${StickerPress.LONG_PRESS_MS}ms",
            StickerPress.LONG_PRESS_MS in 350..400
        )
    }
}
