package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 떴던 콜 자동 집계가 쓰는 이름 → 좌표 찾기 (v1.0.51) */
class SpotLocatorTest {

    private fun spot(name: String, area: String = "", lat: Double = 37.36, lng: Double = 127.10) = Hotspot(
        id = name,
        name = name,
        area = area,
        city = "경기",
        lat = lat,
        lng = lng,
        peak = "",
        tip = ""
    )

    @Test
    fun `콜밭 목록에서 같은 이름의 자리를 찾는다`() {
        val spots = listOf(spot("정자동먹자골목"), spot("강남역 2번출구"))

        assertEquals("정자동먹자골목", SpotLocator.fromKnownSpots(spots, "정자동")?.name)
        assertNull("없는 지명은 좌표를 만들지 않는다", SpotLocator.fromKnownSpots(spots, "서현역"))
        assertNull("빈 이름은 찾지 않는다", SpotLocator.fromKnownSpots(spots, ""))
    }

    @Test
    fun `공백이 달라도 같은 자리를 찾는다`() {
        val spots = listOf(spot("금곡동 청솔마을"))

        assertNotNull(SpotLocator.fromKnownSpots(spots, "금곡동청솔마을"))
        assertNotNull(SpotLocator.fromKnownSpots(spots, "금곡동"))
    }

    @Test
    fun `찾은 자리의 좌표를 그대로 돌려준다`() {
        val spots = listOf(spot("정자동먹자골목", lat = 37.360356, lng = 127.113860))

        val found = SpotLocator.fromKnownSpots(spots, "정자동")
        assertEquals(37.360356, found!!.lat, 0.000001)
        assertEquals(127.113860, found.lng, 0.000001)
    }
}
