package com.youngsu.daeriledger.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **어플 스티커 처음 켜기** — 신규 기사님은 기본 꺼짐에서 시작하고, 처음 켤 때 앱을 먼저 고른다 (v1.1.1).
 */
class StickerSetupTest {

    @Test
    fun `처음 켤 때는 앱 고르기를 먼저 연다`() {
        assertEquals(StickerSetup.Step.OPEN_PICKER, StickerSetup.step(onboarded = false, stickerCount = 0))
        // 이미 스티커 목록이 있어도(업데이트 기기) 한 번은 고르게 한다
        assertEquals(StickerSetup.Step.OPEN_PICKER, StickerSetup.step(onboarded = false, stickerCount = 3))
    }

    @Test
    fun `안내를 마쳤는데 고른 앱이 없으면 다시 고르게 한다`() {
        assertEquals(StickerSetup.Step.NEED_APPS, StickerSetup.step(onboarded = true, stickerCount = 0))
    }

    @Test
    fun `안내를 마치고 앱이 있으면 바로 켠다`() {
        assertEquals(StickerSetup.Step.TURN_ON, StickerSetup.step(onboarded = true, stickerCount = 2))
    }

    @Test
    fun `고른 앱이 없으면 켜지 않는다`() {
        assertFalse(StickerSetup.canTurnOn(0))
        assertTrue(StickerSetup.canTurnOn(1))
        assertEquals("스티커 켜기 · 3개", StickerSetup.confirmLabel(3))
        assertEquals("스티커로 띄울 앱을 골라 주세요", StickerSetup.confirmLabel(0))
    }
}
