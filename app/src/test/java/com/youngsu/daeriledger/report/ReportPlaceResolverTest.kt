package com.youngsu.daeriledger.report

import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.MySpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 지명 → 좌표 — **추가 비용 없이** 앱이 이미 가진 자료만 쓰는지 확인한다.
 *
 * 1) 내가 저장한 콜밭(my_spots, 좌표 포함)이 가장 먼저
 * 2) 앱에 내장된 콜밭 목록(callspots.tsv)이 다음
 * 3) 없으면 null (기기 Geocoder 는 테스트 환경에서 결과가 없고, 실제 기기에서만 채워진다)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReportPlaceResolverTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val mySpots = listOf(
        MySpot(id = 1, name = "정자역 4번 출구", lat = 37.3665, lng = 127.1085),
        MySpot(id = 2, name = "집 앞", lat = 37.3600, lng = 127.1000)
    )

    @Test
    fun `내 콜밭이 있으면 그 좌표를 쓴다`() {
        val resolver = ReportPlaceResolver(context, mySpots)
        val point = resolver.resolve("정자역 4번 출구")
        assertNotNull(point)
        assertEquals(37.3665, point!!.lat, 0.0001)
        assertEquals(127.1085, point.lng, 0.0001)
    }

    @Test
    fun `이름이 서로를 담고 있어도 같은 곳으로 본다`() {
        val resolver = ReportPlaceResolver(context, mySpots)
        val point = resolver.resolve("정자역")
        assertNotNull("정자역 4번 출구 로 잡혀야 한다", point)
        assertEquals(37.3665, point!!.lat, 0.0001)
    }

    @Test
    fun `앱에 내장된 콜밭 이름도 찾는다`() {
        // res/raw/callspots.tsv 에 있는 실제 이름 — 네트워크 없이 좌표가 나와야 한다
        val resolver = ReportPlaceResolver(context, emptyList())
        val point = resolver.resolve("가락동2주차장")
        assertNotNull("내장 콜밭 좌표를 못 찾았다", point)
        assertEquals(37.494385, point!!.lat, 0.01)
        assertEquals(127.118803, point.lng, 0.01)
    }

    @Test
    fun `모르는 이름은 좌표를 지어내지 않는다`() {
        val resolver = ReportPlaceResolver(context, mySpots)
        assertNull(resolver.resolve("없는지명테스트동"))
        assertNull(resolver.resolve(""))
        assertNull(resolver.resolve(null))
    }

    @Test
    fun `같은 지명은 한 번만 찾는다`() {
        val spot = MySpot(id = 3, name = "수지구청역", lat = 37.3222, lng = 127.0956)
        val resolver = ReportPlaceResolver(context, listOf(spot))
        repeat(5) {
            assertEquals(37.3222, resolver.resolve("수지구청역")!!.lat, 0.0001)
        }
    }

    @Test
    fun `붙여 쓴 여주가남 은 내장 콜밭 주소로 여주 가남읍에 붙는다`() {
        // 사용자 제보(2026-12-12): `여주가남 → 서초` 콜이 충청/전라 남부로 튀었다 (`"여주태평리였느레ㅎㅎ"`)
        // 내장 콜밭 `태평버스정류소` 의 주소가 `경기 여주시 가남읍 태평로 … (가남읍 태평리)` 다 — 네트워크 없이 찾는다
        val resolver = ReportPlaceResolver(context, emptyList())
        val point = resolver.resolve("여주가남")
        assertNotNull("여주가남 을 여주 가남읍으로 찾아야 한다", point)
        // 여주시 가남읍 태평리 일대 (±0.05도 ≈ 5km)
        assertEquals(37.2049, point!!.lat, 0.05)
        assertEquals(127.5440, point.lng, 0.05)
        // 서초(서울)에서 100km 안쪽 — 충청/전라 남부로 튀지 않았다
        val km = PlacePick.distanceKm(point.lat, point.lng, 37.4837, 127.0324)
        assertTrue("여주 가남읍은 서초에서 100km 안쪽 ($km)", km < 100.0)
    }

    @Test
    fun `출발지는 내 위치 기준 - 첫 콜 지명이 기기 위치에서 가까운 후보로 풀린다`() {
        // 기기 마지막 위치를 성남으로 알려 주면, 첫 콜 출발지 `가남` 의 후보 중 성남에서 먼 쪽은 버린다
        val 성남 = GeoPoint(37.4200, 127.1260)
        val resolver = ReportPlaceResolver(context, emptyList(), deviceFix = 성남)
        val point = resolver.resolve("태평버스정류소")
        assertNotNull(point)
        assertTrue(PlacePick.distanceKm(point!!.lat, point.lng, 성남.lat, 성남.lng) < 100.0)
    }
}
