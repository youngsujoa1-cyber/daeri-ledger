package com.youngsu.daeriledger.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **동명이인 지명 고르기** — 사용자 제보 두 건이 그대로 재현되는지.
 *
 * · `정자동 → 중동` 인데 출발지에 가깝다고 **용인 중동**을 찍고 **부천 중동**을 안 찍으면 안 된다
 * · `역북동 → 남사`(용인 남사읍) 에서 **경남 300km** 후보가 잡혀 지도가 한반도로 축소되면 안 된다
 */
class PlacePickTest {

    private val 정자동 = PlacePick.Candidate(37.3661, 127.1086)
    private val 용인중동 = PlacePick.Candidate(37.2795, 127.1880)   // 성남 정자동에서 약 10km
    private val 부천중동 = PlacePick.Candidate(37.5035, 126.7660)   // 정자동에서 약 35km
    private val 부천상동 = PlacePick.Candidate(37.5050, 126.7520)   // 부천 중동 바로 옆

    private val 역북동 = PlacePick.Candidate(37.2340, 127.1900)     // 용인 처인구
    private val 용인남사 = PlacePick.Candidate(37.1410, 127.1560)   // 용인 남사읍 (약 15km)
    private val 경남남사 = PlacePick.Candidate(35.4200, 127.8800)   // 경남 산청 남사리 (약 210km)

    @Test
    fun `다음 콜 출발지 힌트가 있으면 부천 중동을 고른다`() {
        val picked = PlacePick.choose(
            candidates = listOf(용인중동, 부천중동),
            refLat = 정자동.lat,
            refLng = 정자동.lng,
            hintLat = 부천상동.lat,
            hintLng = 부천상동.lng,
            fareWon = 35_000
        )
        assertEquals(부천중동, picked)
    }

    @Test
    fun `요금이 3만5천 이상이면 12km 안쪽 동명이인보다 중거리 후보를 먼저 본다`() {
        // 힌트가 없어도, 값이 큰 콜이면 출발지 바로 옆 용인 중동을 먼저 찍지 않는다
        val picked = PlacePick.choose(
            candidates = listOf(용인중동, 부천중동),
            refLat = 정자동.lat,
            refLng = 정자동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 42_400
        )
        assertEquals(부천중동, picked)
    }

    @Test
    fun `값이 싼 콜이면 가까운 후보 그대로 - 근거리 동명이인이 틀린 것은 아니다`() {
        val picked = PlacePick.choose(
            candidates = listOf(용인중동, 부천중동),
            refLat = 정자동.lat,
            refLng = 정자동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 18_000
        )
        assertEquals(용인중동, picked)
    }

    @Test
    fun `경남 300km 후보는 버리고 용인 남사를 고른다`() {
        val picked = PlacePick.choose(
            candidates = listOf(경남남사, 용인남사),
            refLat = 역북동.lat,
            refLng = 역북동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 31_000
        )
        assertEquals(용인남사, picked)
    }

    @Test
    fun `권역 밖 후보만 있으면 null - 지도에 엉뚱한 점을 찍지 않는다`() {
        val picked = PlacePick.choose(
            candidates = listOf(경남남사),
            refLat = 역북동.lat,
            refLng = 역북동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 25_000
        )
        assertNull(picked)
    }

    @Test
    fun `장거리 요금이면 먼 후보도 쓴다`() {
        val picked = PlacePick.choose(
            candidates = listOf(경남남사),
            refLat = 역북동.lat,
            refLng = 역북동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 180_000
        )
        assertEquals(경남남사, picked)
    }

    @Test
    fun `0 좌표는 후보에서 뺀다`() {
        val picked = PlacePick.choose(
            candidates = listOf(PlacePick.Candidate(0.0, 0.0), 용인남사),
            refLat = 역북동.lat,
            refLng = 역북동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 30_000
        )
        assertEquals(용인남사, picked)
    }

    @Test
    fun `거리 계산과 시군 붙이기`() {
        val km = PlacePick.distanceKm(정자동.lat, 정자동.lng, 부천중동.lat, 부천중동.lng)
        assertTrue("정자동→부천 중동은 30~40km ($km)", km in 30.0..40.0)
        assertEquals("용인시 남사", PlacePick.qualified("용인시", "남사"))
        assertNull(PlacePick.qualified(null, "남사"))
        assertEquals("남사읍", PlacePick.withAreaSuffix("남사"))
        assertNull(PlacePick.withAreaSuffix("남사읍"))
    }

    @Test
    fun `경유지와 도착지가 같은 시로 묶이는 짝을 고른다`() {
        // 석촌동(송파) → 원시 → 성곡동, 실제는 안산 단원구 원시동·성곡동
        val 석촌동 = PlacePick.Candidate(37.5050, 127.1120)
        val 안산원시동 = PlacePick.Candidate(37.3180, 126.8100)
        val 안산성곡동 = PlacePick.Candidate(37.3300, 126.7900)
        val 수원원시 = PlacePick.Candidate(37.2600, 127.0300)   // 엉뚱한 후보
        val 부천성곡동 = PlacePick.Candidate(37.5100, 126.7800) // 엉뚱한 후보

        // 따로 고르면 출발지에 더 가까운 수원·부천이 잡힌다
        assertNotEquals(
            안산원시동,
            PlacePick.choose(
                candidates = listOf(안산원시동, 수원원시),
                refLat = 석촌동.lat, refLng = 석촌동.lng,
                hintLat = null, hintLng = null, fareWon = 65_000
            )
        )

        // 같은 콜의 경유지–도착지는 가까이 묶이는 짝을 먼저 쓴다
        val pair = PlacePick.choosePair(
            viaCandidates = listOf(수원원시, 안산원시동),
            toCandidates = listOf(부천성곡동, 안산성곡동),
            refLat = 석촌동.lat,
            refLng = 석촌동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 65_000
        )
        assertEquals(안산원시동, pair?.first)
        assertEquals(안산성곡동, pair?.second)
    }

    @Test
    fun `접미사가 생략된 지명은 동읍면을 붙여도 후보로 본다`() {
        assertEquals(listOf("원시", "원시동", "원시읍", "원시면"), PlacePick.nameVariants("원시"))
        assertEquals(listOf("남사", "남사동", "남사읍", "남사면"), PlacePick.nameVariants("남사"))
        // 이미 접미사가 있으면 원문만
        assertEquals(listOf("성곡동"), PlacePick.nameVariants("성곡동"))
        assertEquals(listOf("역삼역"), PlacePick.nameVariants("역삼역"))
    }

    @Test
    fun `혼자 멀리 떨어진 좌표는 지도 배율에서 뺀다`() {
        val points = listOf(정자동, 부천중동, 용인중동, 경남남사)
        val core = PlacePick.coreIndices(points).map { points[it] }
        assertEquals(3, core.size)
        assertTrue(경남남사 !in core)
    }
}
