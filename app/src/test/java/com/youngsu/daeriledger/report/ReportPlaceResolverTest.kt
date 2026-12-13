package com.youngsu.daeriledger.report

import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.MySpot
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.RideCallPlaces
import com.youngsu.daeriledger.data.ServiceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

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

    // ============================================================ v1.1.8
    // 실기기 제보(2026-12-14 04:26) — `청담동 → 화정동`(카카오T 카드에 `경기 고양 덕양구 화정동`) 콜이
    // **안산 화정동**에 찍혔다 (`"여기화정이 고양시화정이거든"`). 콜카드 원문에는 시·구가 남아 있다.

    /** 경기 고양시 덕양구 화정동 (사용자가 말한 자리) */
    private val goyang = 37.6350 to 126.8330

    /** 경기 안산시 단원구 화정동 316-2 — callspots.tsv 163번 줄 (가로채 오던 자리) */
    private val ansan = 37.349303 to 126.820937

    /** 청담동 — 이 콜의 출발지 */
    private val cheongdam = GeoPoint(37.5250, 127.0490)

    private fun hwajeongRide(id: Long = 7L) = Ride(
        id = id,
        businessDay = LocalDate.of(2026, 12, 13),
        timeMillis = 1_766_000_000_000L,
        platformId = "kakao",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = 45_000,
        feePercent = 20.0,
        feeAmount = 9_000,
        tip = 0,
        insuranceAmount = 0,
        // 장부에는 짧은 지역명만 (`"지역만 짧게 등록하자"`, 2026-12-02)
        fromPlace = "청담동",
        toPlace = "화정동",
        fromLat = cheongdam.lat,
        fromLng = cheongdam.lng
    )

    @Test
    fun `콜카드 원문이 있으면 고양 화정동으로 찾는다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = cheongdam,
            // 장부 기록 id 7 → 콜카드가 읽힌 원문
            callPlaces = mapOf(7L to RideCallPlaces(from = "서울 강남 청담동", to = "경기 고양 덕양구 화정동")),
            // 실제 Geocoder 처럼 `고양` 이 적힌 물음에는 고양 화정동을 돌려준다
            lookup = { query, _ ->
                queries.add(query)
                when {
                    query.contains("고양") -> listOf(goyang)
                    query.contains("화정") -> listOf(ansan, goyang)
                    else -> emptyList()
                }
            }
        )
        val ride = hwajeongRide()
        resolver.prime(listOf(ride))

        assertTrue("콜카드 원문(`경기 고양 덕양구 화정동`)으로 물어봐야 한다 — 물어본 글자: $queries",
            queries.any { it.contains("고양") })
        val point = resolver.resolve("화정동")
        assertNotNull(point)
        assertEquals("고양 화정동에 찍혀야 한다", goyang.first, point!!.lat, 0.01)
        assertEquals(goyang.second, point.lng, 0.01)
        // 장부 카드에 보이는 이름은 그대로 짧다
        assertEquals("청담동 → 화정동", ride.routeLabel)
    }

    @Test
    fun `콜카드 원문이 없어도 안산 화정동 주소가 화정동을 가로채지 않는다`() {
        // 예전에는 내장 콜밭 `경기 안산시 단원구 화정동 316-2` 가 동 이름만 같다고 먼저 집혔다
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = cheongdam,
            lookup = { query, _ -> if (query.contains("화정")) listOf(ansan, goyang) else emptyList() }
        )
        val point = resolver.resolve("화정동")
        assertNotNull("후보 중 출발지(청담동)에 가까운 쪽으로 찾아야 한다", point)
        assertEquals("안산이 아니라 고양 화정동", goyang.first, point!!.lat, 0.01)
        assertEquals(goyang.second, point.lng, 0.01)
    }

    @Test
    fun `짧은 지명을 담지 않은 콜카드 원문으로는 점을 옮기지 않는다`() {
        // 원문이 다른 콜의 글자면(장부 `화정동` 을 담고 있지 않으면) 장부 글자로 찾는다
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = cheongdam,
            callPlaces = mapOf(7L to RideCallPlaces(from = "경기 수원시 팔달구", to = "경기 수원시 영통구 매탄동")),
            lookup = { query, _ ->
                when {
                    query.contains("매탄") -> listOf(37.2620 to 127.0450)
                    query.contains("화정") -> listOf(ansan, goyang)
                    else -> emptyList()
                }
            }
        )
        resolver.prime(listOf(hwajeongRide()))

        val point = resolver.resolve("화정동")
        assertNotNull(point)
        assertEquals("고양 화정동 그대로", goyang.first, point!!.lat, 0.01)
        assertEquals(goyang.second, point.lng, 0.01)
    }
}
