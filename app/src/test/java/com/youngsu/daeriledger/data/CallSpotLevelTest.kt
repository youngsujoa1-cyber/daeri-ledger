package com.youngsu.daeriledger.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 떴던 콜 출발지가 지점인지 동네 이름만인지 (v1.0.51) */
class CallSpotLevelTest {

    @Test
    fun `건물·상호·번지가 있는 출발지는 지점이다`() {
        assertTrue(CallSpotLevel.isPrecise("정자동 힐튼호텔서울판교"))
        assertTrue(CallSpotLevel.isPrecise("풍덕천동 미가훠궈양"))
        assertTrue(CallSpotLevel.isPrecise("조선서울판교호텔"))
        assertTrue(CallSpotLevel.isPrecise("정자동 504-13"))
        assertTrue(CallSpotLevel.isPrecise("금곡동청솔20"))
        assertTrue(CallSpotLevel.isPrecise("수내역 2번출구"))
    }

    @Test
    fun `동 이름만 있으면 동네로 본다`() {
        assertFalse(CallSpotLevel.isPrecise("정자동"))
        assertFalse(CallSpotLevel.isPrecise("서현동"))
        assertFalse(CallSpotLevel.isPrecise("성남시 분당구 정자동"))
        assertFalse(CallSpotLevel.isPrecise("대한민국 경기도 성남시 분당구 정자동"))
        // v1.0.54 — 시도 약칭(`경기`·`서울`)이 붙어도 동 이름만이면 동네다
        assertFalse(CallSpotLevel.isPrecise("경기 성남시 분당구 정자동"))
        assertFalse(CallSpotLevel.isPrecise("서울 강남구 청담동"))
        // 건물·상호가 섞이면 그대로 지점
        assertTrue(CallSpotLevel.isPrecise("경기 성남시 분당구 정자동 힐튼호텔서울판교"))

        assertTrue(CallSpotLevel.isAreaOnly("정자동"))
        assertFalse(CallSpotLevel.isAreaOnly("정자동 힐튼호텔"))
        assertFalse("빈 글자는 동네가 아니라 '모름'", CallSpotLevel.isAreaOnly(""))
    }
}
