package com.youngsu.daeriledger.report

import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.MySpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}
