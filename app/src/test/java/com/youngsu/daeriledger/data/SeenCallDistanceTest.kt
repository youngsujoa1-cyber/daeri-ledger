package com.youngsu.daeriledger.data

import com.youngsu.daeriledger.report.PlacePick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `떴던 콜` 거리 — **콜이 떴던 순간 내 위치**에서 출발지까지 몇 m/km 인지 (v1.1.19).
 *
 * 사용자 요청(2026-12-15): `"내가 있는 데서 몇 킬로에 떴는지, 몇백 미터에 떴는지"`
 * — `2번(콜이 떴던 순간의 내 위치)` 기준. 계산은 무료 재료(내 콜밭 → 내장 콜밭 → 기기 Geocoder)만 쓴다.
 */
class SeenCallDistanceTest {

    /** 내가 서 있던 자리 — 수원 인계동 쪽 (위경도 차이를 재기 쉽게 37.30 / 127.10) */
    private val atLat = 37.30
    private val atLng = 127.10

    /** 내 위치에서 동쪽으로 약 0.44km — `450m` 정도로 읽혀야 한다 */
    private val nearLat = 37.30
    private val nearLng = 127.105

    private fun spot(
        name: String,
        lat: Double,
        lng: Double,
        area: String = "경기 용인시",
        city: String = "경기"
    ): Hotspot = Hotspot(
        id = "test-$name",
        name = name,
        area = area,
        city = city,
        lat = lat,
        lng = lng,
        peak = "",
        tip = ""
    )

    private fun mySpot(name: String, lat: Double, lng: Double): MySpot =
        MySpot(id = 1L, name = name, lat = lat, lng = lng)

    // ------------------------------------------------------------- 글자 표시

    @Test
    fun `거리는 1km 미만이면 미터로 1km 이상이면 킬로로 보여 준다`() {
        assertEquals("450m", SeenCallDistance.label(450))
        assertEquals("1.8km", SeenCallDistance.label(1_800))
        assertEquals("45m", SeenCallDistance.label(45))
        // 모르거나 계산해 봤지만 못 찾은 줄(0)은 빈 글자 — 화면에서 칸을 숨긴다
        assertEquals("", SeenCallDistance.label(null))
        assertEquals("", SeenCallDistance.label(0))
    }

    @Test
    fun `카드에는 메타 줄에 이어 붙일 거리를 만든다`() {
        assertEquals("· 450m", SeenCallDistance.inlineLabel(450))
        assertEquals("· 1.8km", SeenCallDistance.inlineLabel(1_800))
        assertEquals("", SeenCallDistance.inlineLabel(null))
    }

    // ------------------------------------------------------------- 출발지 찾기

    @Test
    fun `내가 저장한 콜밭의 좌표로 거리를 잰다`() {
        val finder = CallDistanceFinder(
            mySpots = listOf(mySpot("구갈동", nearLat, nearLng)),
            spots = emptyList()
        )
        val meters = finder.meters("구갈동", atLat, atLng)
        assertTrue("450m 근처여야 해요: $meters", meters != null && meters in 400..500)
    }

    @Test
    fun `내장 콜밭의 같은 이름 자리로 거리를 잰다`() {
        val finder = CallDistanceFinder(mySpots = emptyList(), spots = listOf(spot("수내역", nearLat, nearLng)))
        val meters = finder.meters("수내역", atLat, atLng)
        assertTrue("450m 근처여야 해요: $meters", meters != null && meters in 400..500)
    }

    @Test
    fun `이름이 서로를 담는 콜밭도 같은 곳으로 본다`() {
        // 콜 카드는 `정자동`, 내장 콜밭은 `정자동먹자골목` — 한쪽이 다른 쪽을 담고 있으면 같은 자리
        val finder = CallDistanceFinder(
            mySpots = emptyList(),
            spots = listOf(spot("정자동먹자골목", nearLat, nearLng))
        )
        val meters = finder.meters("정자동", atLat, atLng)
        assertTrue("정자동먹자골목으로 잡혀야 해요: $meters", meters != null && meters in 400..500)
    }

    @Test
    fun `동명이인은 내가 있던 자리에서 가까운 후보를 고른다`() {
        // `중동` 이 두 곳 — 부천 중동(멀다)과 내 옆 동네(가깝다). 거리 기준이 내 위치이므로 가까운 쪽이다
        val finder = CallDistanceFinder(
            mySpots = emptyList(),
            spots = emptyList(),
            lookup = { _, _, _ -> listOf(37.503 to 126.763, nearLat to nearLng) }
        )
        val meters = finder.meters("중동", atLat, atLng)
        assertTrue("가까운 후보(450m)여야 해요: $meters", meters != null && meters in 400..500)
    }

    @Test
    fun `너무 먼 후보는 다른 지방 동명이인이라 거리를 지어내지 않는다`() {
        // 부산 쪽 후보만 있으면 `450km` 같은 엉뚱한 숫자 대신 표시하지 않는다 (최대 120km)
        val finder = CallDistanceFinder(
            mySpots = emptyList(),
            spots = emptyList(),
            lookup = { _, _, _ -> listOf(35.10 to 129.04) }
        )
        assertNull(finder.meters("중동", atLat, atLng))
    }

    @Test
    fun `네트워크 없이 부를 때는 내 콜밭과 내장 콜밭만 본다`() {
        var asked = 0
        val finder = CallDistanceFinder(
            mySpots = emptyList(),
            spots = emptyList(),
            lookup = { _, _, _ -> asked++; listOf(nearLat to nearLng) }
        )
        // 네트워크 없이(미니 팝업) — 지명을 못 찾으면 그냥 모른다고 하고 지오코딩을 타지 않는다
        assertNull(finder.meters("구갈동", atLat, atLng, network = false))
        assertEquals(0, asked)
        // 네트워크를 허용하면 그때 찾는다
        val meters = finder.meters("구갈동", atLat, atLng, network = true)
        assertTrue(meters != null && meters in 400..500)
        assertEquals(1, asked)
    }

    @Test
    fun `출발지가 비었거나 내 위치가 없으면 거리를 만들지 않는다`() {
        val finder = CallDistanceFinder(mySpots = listOf(mySpot("구갈동", nearLat, nearLng)), spots = emptyList())
        assertNull(finder.meters("", atLat, atLng))
        assertNull(finder.meters("   ", atLat, atLng))
        // Geocoder 가 (0,0) 을 주는 경우·범위 밖 좌표는 위치로 보지 않는다
        assertNull(finder.meters("구갈동", 0.0, 0.0))
        assertNull(finder.meters("구갈동", 200.0, 127.10))
    }

    @Test
    fun `계산한 거리는 하버사인 기준으로 미터 단위까지 맞다`() {
        val finder = CallDistanceFinder(mySpots = listOf(mySpot("구갈동", nearLat, nearLng)), spots = emptyList())
        val meters = finder.meters("구갈동", atLat, atLng)!!
        val expected = (PlacePick.distanceKm(atLat, atLng, nearLat, nearLng) * 1000).toInt()
        assertTrue("계산값 $meters · 기대 $expected", kotlin.math.abs(meters - expected) <= 1)
    }
}
