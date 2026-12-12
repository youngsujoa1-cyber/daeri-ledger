package com.youngsu.daeriledger.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 앱 공유하기 문구 — Play 스토어 링크가 그대로 들어가는지 (v1.0.51) */
class AppShareTest {

    @Test
    fun `공유 문구에 고른 패키지의 Play 스토어 링크가 들어간다`() {
        val message = AppShare.message("com.youngsu.daeriledger")

        assertTrue(
            "Play 스토어 링크가 빠졌어요",
            message.contains("https://play.google.com/store/apps/details?id=com.youngsu.daeriledger")
        )
        assertTrue("앱 이름이 빠졌어요", message.contains("대리장부"))
        assertTrue("수수료·보험 안내가 빠졌어요", message.contains("보험"))
    }

    @Test
    fun `링크는 넘긴 패키지를 그대로 쓴다`() {
        val message = AppShare.message("com.youngsu.daeriledger.pro")

        assertTrue(
            message.contains("https://play.google.com/store/apps/details?id=com.youngsu.daeriledger.pro")
        )
        assertEquals("https://play.google.com/store/apps/details?id=com.youngsu.daeriledger", AppShare.playStoreUrl())
    }
}
