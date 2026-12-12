package com.youngsu.daeriledger.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 동선 지도 뷰어의 확대·이동 계산 — 화면에 보이는 배율과 타일 줌이 어긋나지 않는지 */
class RouteMapMathTest {

    @Test
    fun `배율은 1배에서 8배 사이로 자른다`() {
        assertEquals(1f, RouteMapMath.clampZoom(0.2f))
        assertEquals(8f, RouteMapMath.clampZoom(20f))
        assertEquals(2.5f, RouteMapMath.clampZoom(2.5f))
    }

    @Test
    fun `확대할수록 더 자세한 타일을 받는다`() {
        val base = 12
        assertEquals(12, RouteMapMath.tileZoom(base, 1f))
        assertEquals(13, RouteMapMath.tileZoom(base, 2f))
        assertEquals(15, RouteMapMath.tileZoom(base, 8f))
        // OSM 타일 범위를 넘지 않는다
        assertEquals(RouteMapMath.TILE_MAX_ZOOM, RouteMapMath.tileZoom(18, 8f))
    }

    @Test
    fun `정수 줌과 실제 배율의 차이를 배율로 메운다`() {
        assertEquals(1f, RouteMapMath.tileScale(12, 1f, 12), 0.0001f)
        assertEquals(1f, RouteMapMath.tileScale(12, 2f, 13), 0.0001f)
        val half = RouteMapMath.tileScale(12, 1.5f, 13)
        assertTrue("1.5배 중간 배율은 타일을 줄여 그린다 ($half)", half in 0.6f..0.8f)
    }

    @Test
    fun `이동은 확대한 만큼만 허용한다`() {
        assertEquals(0f, RouteMapMath.clampPan(500f, 1000f, 1f), 0.001f)
        assertEquals(500f, RouteMapMath.clampPan(500f, 1000f, 2f), 0.001f)
        assertEquals(500f, RouteMapMath.clampPan(9_000f, 1000f, 2f), 0.001f)
        assertEquals(-500f, RouteMapMath.clampPan(-9_000f, 1000f, 2f), 0.001f)
    }

    @Test
    fun `배율 표시는 퍼센트`() {
        assertEquals("100%", RouteMapMath.zoomLabel(1f))
        assertEquals("250%", RouteMapMath.zoomLabel(2.5f))
        assertEquals("800%", RouteMapMath.zoomLabel(99f))
    }
}
