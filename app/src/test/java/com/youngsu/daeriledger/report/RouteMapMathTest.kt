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

    @Test
    fun `아직 없는 타일은 상위 줌 타일에서 같은 자리를 잘라 쓴다`() {
        // z13 의 (100, 50) 은 z12 의 (50, 25) 안 왼쪽 위 칸
        val one = RouteMapMath.parentTiles(13, 100, 50, levels = 1)
        assertEquals(1, one.size)
        assertEquals(12, one[0].z)
        assertEquals(50, one[0].x)
        assertEquals(25, one[0].y)
        assertEquals(128, one[0].srcSize)
        assertEquals(0, one[0].srcLeft)
        assertEquals(0, one[0].srcTop)

        // 홀수 칸은 상위 타일의 오른쪽 아래 반쪽
        val odd = RouteMapMath.parentTiles(13, 101, 51, 1)[0]
        assertEquals(50, odd.x)
        assertEquals(25, odd.y)
        assertEquals(128, odd.srcLeft)
        assertEquals(128, odd.srcTop)

        // 네 칸 모두 다른 자리를 잘라 낸다 (겹치지 않음)
        val corners = listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1).map { (dx, dy) ->
            RouteMapMath.parentTiles(13, dx, dy, 1)[0].let { it.srcLeft to it.srcTop }
        }
        assertEquals(4, corners.toSet().size)

        // 가까운 단계부터 3단계 (128 → 64 → 32)
        val three = RouteMapMath.parentTiles(13, 100, 50)
        assertEquals(listOf(12, 11, 10), three.map { it.z })
        assertEquals(listOf(128, 64, 32), three.map { it.srcSize })
        three.forEach {
            assertTrue("잘라 낼 영역이 타일 밖으로 나가면 안 된다", it.srcLeft + it.srcSize <= 256)
            assertTrue(it.srcTop + it.srcSize <= 256)
        }
    }

    @Test
    fun `상위 줌 타일은 지도 끝에서 돈다`() {
        // x = -1 은 세계의 마지막 칸 — 상위 타일의 오른쪽 반쪽
        val p = RouteMapMath.parentTiles(13, -1, 10, 1)[0]
        assertEquals(4095, p.x)
        assertEquals(128, p.srcLeft)
        assertEquals(0, p.srcTop)
    }

    @Test
    fun `타일 줌이 바닥이면 상위 타일이 없다`() {
        assertTrue(RouteMapMath.parentTiles(RouteMapMath.TILE_MIN_ZOOM, 0, 0).isEmpty())
        // z3 에서 4단계를 거슬러 올라가도 OSM 최저 줌(2) 아래로는 가지 않는다
        val from3 = RouteMapMath.parentTiles(3, 0, 0, levels = 4)
        assertEquals(listOf(2), from3.map { it.z })
    }
}
