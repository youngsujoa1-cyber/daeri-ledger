package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 콜 고유 번호 토큰 (v1.1.44) — 만들어 저장하고 겹침을 견주는 순수 규칙.
 *
 * 실기기에서 사용자가 동그라미 친 두 번호:
 * - 로지 `발주사 이용개시번호 92201490447` · `오더번호 1355900111`
 * - 콜마너 `운행번호 198050332:An(카카오 ID:507618352)`
 */
class CallExternalKeyTest {

    @Test
    fun `로지 번호는 둘 다 있으면 두 토큰으로 묶고 숫자만 남긴다`() {
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            CallExternalKey.logi("1355900111", "92201490447")
        )
        // 공백·하이픈이 섞여 와도 숫자만
        assertEquals("logi:launch:92201490447", CallExternalKey.logiLaunch("92201490447 "))
        assertEquals("logi:launch:92201490447", CallExternalKey.logiLaunch("92-201-490-447"))
        // 한쪽만 있으면 그 토큰만
        assertEquals("logi:launch:92201490447", CallExternalKey.logi("", "92201490447"))
        assertEquals("logi:order:1355900111", CallExternalKey.logi("1355900111", null))
        // 너무 짧은 숫자·빈 값은 번호가 아니다
        assertEquals("", CallExternalKey.logi(null, ""))
        assertEquals("", CallExternalKey.logiLaunch("5569"))
        assertEquals("", CallExternalKey.logiOrder("12"))
    }

    @Test
    fun `콜마너 운행번호는 앞자리 숫자와 카카오 ID 를 토큰으로 묶는다`() {
        assertEquals(
            "cm:ride:198050332|cm:kakao:507618352",
            CallExternalKey.colmaner("198050332", "507618352")
        )
        assertEquals("cm:ride:198050332", CallExternalKey.colmaner("198050332:An", null))
        assertEquals("", CallExternalKey.colmaner(null, ""))
    }

    @Test
    fun `토큰이 하나라도 겹치면 같은 콜이다`() {
        val stored = CallExternalKey.logi("1355900111", "92201490447")
        assertTrue(CallExternalKey.overlaps(stored, "logi:launch:92201490447"))
        assertTrue(CallExternalKey.overlaps(stored, "logi:order:1355900111"))
        assertTrue(CallExternalKey.overlaps("logi:order:1355900111", stored))
        assertTrue(CallExternalKey.overlaps(stored, stored))
        assertFalse(CallExternalKey.overlaps(stored, "logi:launch:92201490555"))
        assertFalse(CallExternalKey.overlaps(stored, "cm:ride:198050332"))
        assertFalse(CallExternalKey.overlaps(stored, ""))
        assertFalse(CallExternalKey.overlaps("", stored))
        // 번호 일부만 같은 토큰은 다른 번호
        assertFalse(CallExternalKey.overlaps(stored, "logi:order:135590011"))
    }

    @Test
    fun `merge 는 기존 번호를 지키며 새 토큰만 보태고 빈 값은 무시한다`() {
        val launch = "logi:launch:92201490447"
        val order = "logi:order:1355900111"
        assertEquals(launch, CallExternalKey.merge(launch, ""))
        assertEquals(launch, CallExternalKey.merge(launch, null))
        assertEquals(launch, CallExternalKey.merge(launch, launch))
        assertEquals("$launch|$order", CallExternalKey.merge(launch, order))
        assertEquals("$launch|$order", CallExternalKey.merge("$launch|$order", ""))
        assertEquals(order, CallExternalKey.merge("", order))
        assertEquals(listOf(launch, order), CallExternalKey.tokens("$launch|$order"))
        assertEquals(emptyList<String>(), CallExternalKey.tokens(null))
    }

    // ============================================================ v1.1.50 — 번호 다툼(서로 다른 오더)

    @Test
    fun `같은 종류의 번호가 다른 값이면 서로 다른 오더로본다`() {
        val stored = "logi:launch:92201484897|logi:order:1355993101"
        // 같은 종류(오더번호·발주사 이용개시번호)의 값이 다르면 다른 오더다
        assertTrue(CallExternalKey.conflicts(stored, "logi:order:1355900222"))
        assertTrue(CallExternalKey.conflicts(stored, "logi:launch:92201490555"))
        assertTrue(CallExternalKey.conflicts("logi:order:1355993101", "logi:order:1355900222"))
        // 종류가 다르면 다툼이 아니다 — 상단·하단에서 서로 다른 종류의 번호만 본 경우
        assertFalse(CallExternalKey.conflicts("logi:launch:92201484897", "logi:order:1355993101"))
        // 같은 값이면 다툼이 아니라 겹침이다
        assertFalse(CallExternalKey.conflicts(stored, "logi:order:1355993101"))
        assertFalse(CallExternalKey.conflicts(stored, "logi:launch:92201484897"))
        // 한쪽이 비어 있으면 다툼이 없다
        assertFalse(CallExternalKey.conflicts("", "logi:order:1355900222"))
        assertFalse(CallExternalKey.conflicts(stored, ""))
        assertFalse(CallExternalKey.conflicts(null, null))
        // 종류가 다르면 같은 숫자여도 다툼이 아니다 (다른 칸의 번호)
        assertFalse(CallExternalKey.conflicts("logi:launch:92201484897", "logi:order:92201484897"))
        // 콜마너 운행번호·카카오 ID 도 같다
        assertTrue(CallExternalKey.conflicts("cm:ride:198050332", "cm:ride:198050999"))
        assertFalse(CallExternalKey.conflicts("cm:ride:198050332", "cm:kakao:507618352"))
        assertEquals("logi:order:", CallExternalKey.family("logi:order:1355993101"))
    }
}
