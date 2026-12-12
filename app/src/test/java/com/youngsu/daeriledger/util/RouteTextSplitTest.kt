package com.youngsu.daeriledger.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `출발지 → 도착지` 한 줄의 폭 배분 (v1.0.54).
 *
 * 실기기 2026-12-03 23:15 (`50544`): 출발지가 길면 도착지가 아예 보이지 않았다.
 * 이제 짧은 지명은 끝까지 보이고, 긴 쪽만 말줄임된다.
 */
class RouteTextSplitTest {

    @Test
    fun `두 곳 다 짧으면 원래 폭 그대로 나란히 붙는다`() {
        val widths = RouteTextSplit.allocate(intArrayOf(120, 90), 400)
        assertEquals(120, widths[0])
        assertEquals(90, widths[1])
        assertFalse(RouteTextSplit.isCut(120, widths[0]))
        assertFalse(RouteTextSplit.isCut(90, widths[1]))
    }

    @Test
    fun `출발지가 길어도 도착지는 끝까지 보인다`() {
        // `화성월문리산장어전복한우 → 수지성복자이2차`
        val from = 520
        val to = 210
        val widths = RouteTextSplit.allocate(intArrayOf(from, to), 430)
        assertEquals("도착지는 잘리면 안 된다", to, widths[1])
        assertEquals("남은 폭은 출발지가 쓴다", 430 - to, widths[0])
        assertTrue(RouteTextSplit.isCut(from, widths[0]))
        assertFalse(RouteTextSplit.isCut(to, widths[1]))
    }

    @Test
    fun `둘 다 길면 양쪽 모두 보인다`() {
        val widths = RouteTextSplit.allocate(intArrayOf(600, 560), 400)
        assertEquals(400, widths.sum())
        assertTrue("왼쪽도 보여야 한다", widths[0] > 0)
        assertTrue("오른쪽도 보여야 한다", widths[1] > 0)
    }

    @Test
    fun `경유지가 있어도 짧은 칸은 지킨다`() {
        // `출발지 → 판교역 → 도착지` — 판교역은 다 보이고 긴 쪽만 줄어든다
        val widths = RouteTextSplit.allocate(intArrayOf(600, 120, 640), 500)
        assertEquals(500, widths.sum())
        assertEquals("경유지는 잘리면 안 된다", 120, widths[1])
        assertTrue(widths[0] > 0 && widths[2] > 0)
    }

    @Test
    fun `폭이 없거나 지명이 없으면 빈 결과`() {
        assertEquals(0, RouteTextSplit.allocate(intArrayOf(), 300).size)
        val none = RouteTextSplit.allocate(intArrayOf(100, 200), 0)
        assertEquals(0, none[0])
        assertEquals(0, none[1])
    }

    @Test
    fun `말줄임 판정`() {
        assertTrue(RouteTextSplit.isCut(300, 120))
        assertFalse(RouteTextSplit.isCut(300, 300))
        assertFalse("빈 글자는 잘린 것으로 보지 않는다", RouteTextSplit.isCut(0, 0))
    }
}
