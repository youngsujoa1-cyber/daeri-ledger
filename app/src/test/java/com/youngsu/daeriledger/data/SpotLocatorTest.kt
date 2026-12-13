package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 떴던 콜 자동 집계가 쓰는 이름 → 좌표 찾기 (v1.0.51 · 동명이인 차단 v1.1.8) */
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

    // ---------------------------------------------------------------- 동명이인 차단 (v1.1.8)

    @Test
    fun `이름 칸이 주소인 콜밭을 알아본다`() {
        // callspots.tsv 163번 줄 — `기사 추천` 목록은 이름 칸에 주소를 담은 줄이 많다
        assertTrue(SpotLocator.isAddressName("경기 안산시 단원구 화정동 316-2"))
        assertTrue("시·도를 빼고 적은 주소", SpotLocator.isAddressName("안산시 단원구 화정동 316-2"))
        assertTrue("시·도로 시작하는 주소", SpotLocator.isAddressName("경기 고양 덕양구 화정동"))

        // 지명 이름은 주소가 아니다 — 지금까지처럼 이름으로 찾는다
        assertFalse(SpotLocator.isAddressName("화정동"))
        assertFalse(SpotLocator.isAddressName("정자동먹자골목"))
        assertFalse(SpotLocator.isAddressName("가락동2주차장"))
        assertFalse(SpotLocator.isAddressName("이화정육식당"))
        assertFalse(SpotLocator.isAddressName(""))
    }

    @Test
    fun `같은 안산 화정동 주소가 짧은 화정동을 가로채지 않는다`() {
        // 사용자 제보(2026-12-14 04:26): `청담동 → 화정동`(경기 고양 덕양구) 콜이 안산 화정동에 찍혔다
        //  `경기 안산시 단원구 화정동 316-2`.contains("화정동") 이라 첫 줄이 그대로 집혔다
        val ansan = spot("경기 안산시 단원구 화정동 316-2", lat = 37.349303, lng = 126.820937)

        assertNull(
            "동 이름만 같은 주소 줄로는 좌표를 정하지 않는다",
            SpotLocator.fromKnownSpots(listOf(ansan), "화정동")
        )
        // 주소를 그대로 넣었을 때는 그 줄이 맞다 — 글자가 같을 때만 쓴다
        assertNotNull(
            SpotLocator.fromKnownSpots(listOf(ansan), "경기 안산시 단원구 화정동 316-2")
        )
        assertNull(
            "주소가 아닌 콜밭(`이화정육식당`)도 화정동을 끌어오지 않는다",
            SpotLocator.fromKnownSpots(listOf(spot("이화정육식당")), "화정동")
        )
    }

    @Test
    fun `주소 꼴 줄이 앞에 있어도 지명 이름 줄을 고른다`() {
        // 목록 순서상 주소 줄이 먼저여도, 이름이 같은 줄이 있으면 그 줄을 쓴다
        val ansan = spot("경기 안산시 단원구 화정동 316-2", lat = 37.349303, lng = 126.820937)
        val plain = spot("화정동", lat = 37.6350, lng = 126.8330)

        assertFalse(SpotLocator.looseNameMatch(ansan, "화정동"))
        assertEquals("화정동", SpotLocator.fromKnownSpots(listOf(ansan, plain), "화정동")?.name)
    }
}
