package com.youngsu.daeriledger.report

import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.CallSpots
import com.youngsu.daeriledger.data.MySpot
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.RideCallPlaces
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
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

    // ============================================================ v1.1.11
    // 실기기 제보(2026-12-14) — 12/13 동선 지도에서 같은 `학암동` 이 두 군데(하남 **미사** · 하남 **학암동/위례**)에
    // 찍혔다 (`"이제발견했네학암동이 틀리네"`). 저장해 둔 콜밭·지오코딩으로 찾은 좌표와, 그날 실제 GPS 가
    // 서로 달랐는데 한 리포트 안에서 둘을 맞추는 규칙이 없었다.

    /** 경기 하남시 학암동(위례동) — 실제 학암동 */
    private val hakam = GeoPoint(37.4785, 127.1607)

    /** 하남 미사동 일대 — 이름으로 찾으면 튀던 자리 */
    private val misa = GeoPoint(37.5650, 127.1900)

    /** 양재동 — ⑤ 콜의 출발지 */
    private val yangjae = GeoPoint(37.4843, 127.0340)

    private fun ride(
        id: Long,
        minute: Long,
        from: String,
        to: String,
        gross: Int,
        fromGps: GeoPoint? = null,
        toGps: GeoPoint? = null
    ) = Ride(
        id = id,
        businessDay = LocalDate.of(2026, 12, 13),
        timeMillis = 1_766_000_000_000L + minute * 60_000L,
        platformId = "kakao",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = gross,
        feePercent = 20.0,
        feeAmount = gross / 5,
        tip = 0,
        insuranceAmount = 0,
        fromPlace = from,
        toPlace = to,
        fromLat = fromGps?.lat,
        fromLng = fromGps?.lng,
        toLat = toGps?.lat,
        toLng = toGps?.lng
    )

    @Test
    fun `같은 지명은 그날 실제 GPS 한 자리로 그린다`() {
        // ⑤ 양재동 → 학암동: 도착 GPS 가 없다. 이름으로 찾으면 미사동에 찍힌다(저장해 둔 콜밭 `학암동`).
        // ⑥ 학암동 → 행당동: 배차 화면 GPS 가 진짜 학암동(위례)에 있다.
        val savedWrongSpot = MySpot(id = 9, name = "학암동", lat = misa.lat, lng = misa.lng)
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = listOf(savedWrongSpot),
            deviceFix = yangjae,
            lookup = { query, _ -> if (query.contains("학암동")) listOf(misa.lat to misa.lng) else emptyList() }
        )
        val toHakam = ride(5L, 16, from = "양재동", to = "학암동", gross = 40_000)
        val fromHakam = ride(6L, 48, from = "학암동", to = "행당동", gross = 36_000, fromGps = hakam)
        resolver.prime(listOf(toHakam, fromHakam), cutoffHour = 12)

        val point = resolver.resolve("학암동")
        assertNotNull(point)
        assertEquals("이름으로 찾은 미사가 아니라 실제 GPS(학암동) 쪽이어야 한다", hakam.lat, point!!.lat, 0.01)
        assertEquals(hakam.lng, point.lng, 0.01)

        // 리포트도 같은 자리 — ⑤ 의 도착과 ⑥ 의 출발이 같은 점이다
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(toHakam, fromHakam),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val fifth = report.rows[0]
        val sixth = report.rows[1]
        assertEquals(hakam.lat, fifth.toPoint!!.lat, 0.01)
        assertEquals(hakam.lng, fifth.toPoint!!.lng, 0.01)
        assertEquals(fifth.toPoint!!.lat, sixth.fromPoint!!.lat, 0.0001)
        assertEquals(fifth.toPoint!!.lng, sixth.fromPoint!!.lng, 0.0001)
        assertEquals("두 자리 사이 공차 이동은 0km", 0.0, sixth.emptyKm, 0.05)
    }

    @Test
    fun `저장한 콜밭 삼성 이 강남 삼성동을 가로채지 않는다`() {
        // 실기기 제보(2026-12-14) — 저장한 콜밭 `삼성`(서울 강동구 상일동, 메모 `삼성콜밭`)이
        // 글자 일부(`삼성`)를 담고 있다고 강남 `삼성동` 으로 쓰여 지도가 상일동 쪽으로 튀었다
        val sangil = MySpot(id = 10, name = "삼성", lat = 37.548874, lng = 127.175426, memo = "삼성콜밭")
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = listOf(sangil),
            deviceFix = GeoPoint(37.5130, 127.1000)
        )
        val point = resolver.resolve("삼성동")
        assertNotNull("내장 콜밭(`카카오T 삼성동주차장`)에서 강남 삼성동을 찾아야 한다", point)
        val km = PlacePick.distanceKm(point!!.lat, point.lng, sangil.lat!!, sangil.lng!!)
        assertTrue("상일동 콜밭이 아니라 강남 삼성동이어야 한다 (상일동에서 ${km}km)", km > 5.0)
        assertEquals(37.5121, point.lat, 0.02)
        assertEquals(127.0561, point.lng, 0.02)
        // 저장한 콜밭 이름을 그대로 부르면 그 콜밭 자리 그대로다
        assertEquals(37.548874, resolver.resolve("삼성")!!.lat, 0.0001)
    }

    @Test
    fun `동 이름 하나뿐인 지명은 동이 같은 콜밭만 같은 곳으로 본다`() {
        val spot = com.youngsu.daeriledger.data.Hotspot(
            id = "t1", name = "삼성", area = "서울 강동구", city = "서울",
            lat = 37.548874, lng = 127.175426, peak = "", tip = "삼성콜밭", source = "기사 추천"
        )
        assertFalse(com.youngsu.daeriledger.data.SpotLocator.looseNameMatch(spot, "삼성동"))
        assertTrue(com.youngsu.daeriledger.data.SpotLocator.looseNameMatch(spot, "삼성"))
        // 동이 같은 콜밭 이름(`카카오T 삼성동주차장`)은 그대로 같은 곳으로 본다
        val inDong = com.youngsu.daeriledger.data.Hotspot(
            id = "t2", name = "카카오T 삼성동주차장", area = "서울 강남구", city = "서울",
            lat = 37.512124, lng = 127.056147, peak = "", tip = "", source = "기사 추천"
        )
        assertTrue(com.youngsu.daeriledger.data.SpotLocator.looseNameMatch(inDong, "삼성동"))
    }

    // ============================================================ v1.1.17 — 출발지 GPS 오저장
    // 실기기 제보(2026-12-14 동선 지도, `attachments/2026-12-15/52895`) — `정자동 → 별내동` 콜의
    // ① `정자동` 이 **별내동** 자리에 찍혔다. 배차 화면을 거치지 않고 운행 완료 화면을 처음 읽어
    // `fromGps` 에 **도착지 GPS** 가 저장된 기록이다 (장부는 고치지 않고 리포트만 바로잡는다).

    /** 경기 성남시 분당구 정자동 — 진짜 출발지 */
    private val jeongja = GeoPoint(37.3665, 127.1085)

    /** 경기 남양주시 별내동 — 도착지 (잘못 저장된 GPS 자리) */
    private val byeolnae = GeoPoint(37.6420, 127.1260)

    @Test
    fun `잘못 저장된 출발지 GPS 는 지명 자리로 바로잡는다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = listOf(
                MySpot(id = 1, name = "정자동", lat = jeongja.lat, lng = jeongja.lng),
                MySpot(id = 2, name = "별내동", lat = byeolnae.lat, lng = byeolnae.lng)
            ),
            deviceFix = byeolnae,
            lookup = { query, _ ->
                when {
                    query.contains("정자") -> listOf(jeongja.lat to jeongja.lng)
                    query.contains("별내") -> listOf(byeolnae.lat to byeolnae.lng)
                    else -> emptyList()
                }
            }
        )
        // fromGps 에 도착지(별내동) 좌표가 잘못 저장된 오늘 기록
        val bad = ride(
            id = 11L, minute = 0, from = "정자동", to = "별내동", gross = 55_000,
            fromGps = byeolnae, toGps = byeolnae
        )
        resolver.prime(listOf(bad), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(bad),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val row = report.rows[0]
        assertNotNull("출발지 좌표를 못 찾았다", row.fromPoint)
        assertEquals("분당 정자동이어야 한다", jeongja.lat, row.fromPoint!!.lat, 0.01)
        assertEquals(jeongja.lng, row.fromPoint!!.lng, 0.01)
        val km = PlacePick.distanceKm(row.fromPoint!!.lat, row.fromPoint!!.lng, byeolnae.lat, byeolnae.lng)
        assertTrue("출발지가 별내동 GPS 로 오염됐다 ($km km)", km > 20.0)
        // 도착지는 저장된 GPS 그대로
        assertEquals(byeolnae.lat, row.toPoint!!.lat, 0.01)
        assertEquals(byeolnae.lng, row.toPoint!!.lng, 0.01)
    }

    @Test
    fun `지명 후보를 하나도 못 찾으면 저장된 GPS 를 그대로 쓴다`() {
        // 오프라인·미등록 지명 — 견줄 후보가 없으면 그 자리에 그리던 지금까지 동작을 지킨다
        val onlyGps = GeoPoint(37.5000, 127.0000)
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = null,
            lookup = { _, _ -> emptyList() }
        )
        val one = ride(
            id = 12L, minute = 0, from = "없는지명테스트동", to = "", gross = 30_000, fromGps = onlyGps
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        val point = resolver.coordsOf(one, DayReportCalc.Slot.FROM)
        assertNotNull("저장된 GPS 를 버리면 안 된다", point)
        assertEquals(onlyGps.lat, point!!.lat, 0.0001)
        assertEquals(onlyGps.lng, point.lng, 0.0001)
    }

    // ============================================================ v1.1.18 — 넓은 읍·면의 도착지 GPS
    // 실기기 제보(2026-12-15 03:48, `④ 구갈동 → 포곡읍` 카카오T 01:31 · 5.0km · 28,000원) — 사용자:
    // `"포곡이 에버랜드쪽인데이상하게나와서"`. 진짜 포곡읍은 구갈동 동쪽 9km(내장 콜밭 `둔전사거리`
    // 37.269953/127.218429, 에버랜드 37.294100/127.202500)인데, 도착지 핀이 구갈동 바로 북쪽
    // (기흥구 보정동·수지 방향 37.31/127.11)에 찍혔다. 손님을 내려 준 뒤 북쪽으로 달린 자리에서 읽은
    // 도착지 GPS 가 포곡읍 후보에서 10km 안이라 v1.1.17 의 거리 기준을 그대로 통과한 것이다.

    /** ④ 콜 출발지 — 경기 용인시 기흥구 구갈동 (내장 콜밭 `구갈공원사거리`) */
    private val gugal = GeoPoint(37.280765, 127.113735)

    /** 도착지로 **잘못** 저장된 자리 — 구갈동 북쪽 보정동·수지 방향 (구갈동에서 4.2km) */
    private val bogjeongWrong = GeoPoint(37.3120, 127.1100)

    /** 진짜 포곡읍 후보 — 둔전리(내장 콜밭) · 에버랜드 */
    private val dungeon = GeoPoint(37.269953, 127.218429)
    private val everland = GeoPoint(37.294100, 127.202500)

    /** 포곡읍 안쪽 북동 `전대리` — 후보에서 5.7km 떨어져 있어도 진짜 그 읍이다 */
    private val jeondae = GeoPoint(37.320000, 127.230000)

    /** 실기기 역변환처럼 좌표 자리의 주소를 돌려준다 (포곡읍 밖은 `기흥구 보정동`) */
    private fun fakeReverse(lat: Double, lng: Double): String = when {
        PlacePick.distanceKm(lat, lng, gugal.lat, gugal.lng) < 1.0 -> "경기도 용인시 기흥구 구갈동 280"
        PlacePick.distanceKm(lat, lng, bogjeongWrong.lat, bogjeongWrong.lng) < 1.0 -> "경기도 용인시 기흥구 보정동 123-4"
        else -> "경기도 용인시 처인구 포곡읍 전대리 1"
    }

    private fun pogokResolver(reverseOrNull: Boolean = true) = ReportPlaceResolver(
        context = context,
        mySpots = emptyList(),
        deviceFix = gugal,
        lookup = { query, _ ->
            if (query.replace(" ", "").startsWith("포곡")) {
                listOf(dungeon.lat to dungeon.lng, everland.lat to everland.lng)
            } else {
                emptyList()
            }
        },
        reverse = { lat, lng -> if (reverseOrNull) fakeReverse(lat, lng) else null }
    )

    @Test
    fun `구갈동에서 포곡읍은 에버랜드쪽 포곡읍으로 찍힌다`() {
        val resolver = pogokResolver()
        // 배차 화면에서 읽은 출발지 GPS(구갈동)는 그대로, 도착지 GPS 는 손님을 내린 뒤 북쪽 자리
        val call = ride(
            id = 4L, minute = 0, from = "구갈동", to = "포곡읍", gross = 28_000,
            fromGps = gugal, toGps = bogjeongWrong
        )
        resolver.prime(listOf(call), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(call),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val row = report.rows[0]
        assertNotNull("포곡읍 좌표를 못 찾았다", row.toPoint)
        val to = row.toPoint!!
        val awayFromWrong = PlacePick.distanceKm(to.lat, to.lng, bogjeongWrong.lat, bogjeongWrong.lng)
        assertTrue("구갈동 북쪽(보정동) 자리에 찍혔다 (${awayFromWrong}km)", awayFromWrong > 5.0)
        val fromPogok = PlacePick.distanceKm(to.lat, to.lng, everland.lat, everland.lng)
        assertTrue("에버랜드쪽 포곡읍이어야 한다 (에버랜드에서 ${fromPogok}km)", fromPogok < 3.0)
        // 출발지 GPS 는 진짜 구갈동 자리 그대로
        assertEquals(gugal.lat, row.fromPoint!!.lat, 0.01)
        assertEquals(gugal.lng, row.fromPoint!!.lng, 0.01)
    }

    @Test
    fun `포곡읍 안쪽 GPS 는 후보에서 멀어도 그대로 쓴다`() {
        // 넓은 읍·면은 콜밭이 읍 한쪽에만 있어 5km 넘게 떨어질 수 있다 — 주소가 같으면 그 자리를 지킨다
        val resolver = pogokResolver()
        val call = ride(
            id = 5L, minute = 0, from = "구갈동", to = "포곡읍", gross = 28_000,
            fromGps = gugal, toGps = jeondae
        )
        resolver.prime(listOf(call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.TO)
        assertNotNull(point)
        assertEquals("읍 안쪽 실제 GPS 를 버리면 안 된다", jeondae.lat, point!!.lat, 0.0001)
        assertEquals(jeondae.lng, point.lng, 0.0001)
    }

    // ============================================================ v1.1.22 — 판교 시흥동
    // 실기기 제보(2026-12-17 05:16, `attachments/2026-12-17/53410`) — 12/16 동선 지도 ③ `시흥동 → 비전동`(평택)의
    // 출발지가 **서울 금천구 시흥동**(독산동 옆)에 찍혔다 (`"시흥동이판교시흥동인데 독산동옆시흥동으로잡혔아"`,
    // `"출발지가잘못된거였잖아"`, `"판교족에서 평택간건데"`). 진짜는 **성남시 수정구 시흥동(판교)** 이고
    // 카카오T 콜이라 배차 순간의 출발지 GPS 도 있었다 (`"카카온데 비었을리가없지않나"`).
    //  · 내장 콜밭에는 `시흥동` 이라는 콜밭이 **하나도 없다** (금천·성남 모두)
    //  · 기기 Geocoder 후보 5건을 금천구 결과가 다 채워 **성남 수정구 후보가 목록에 없다**
    //  · 역변환 주소 확인이 앞 지오코딩과 같은 예산을 나눠 써서 굶으면 거리 기준(10km)으로 떨어져 GPS 가 버려진다

    /** 경기 성남시 수정구 시흥동(판교) — 진짜 출발지 */
    private val pangyoSiheung = GeoPoint(37.4439, 127.0863)

    /** 서울 금천구 시흥동(독산동 옆) — Geocoder 후보를 채우던 동명이인 */
    private val geumcheonSiheung = GeoPoint(37.4520, 126.8950)

    /** ② 콜의 도착지 `경기 광주시 수레실길` — 다음 콜 출발지의 기준점 (판교 시흥동 동쪽 14km) */
    private val gwangju = GeoPoint(37.4380, 127.2400)

    @Test
    fun `판교 시흥동 출발지 GPS 는 거리보다 주소를 먼저 확인해 지킨다`() {
        val calls = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = gwangju,
            // 실제 Geocoder 처럼 `시흥동` 후보는 금천구 것만 돌려준다 (성남 후보는 목록에 없다)
            lookup = { query, _ ->
                calls.add("lookup:$query")
                if (query.replace(" ", "").startsWith("시흥")) {
                    listOf(
                        geumcheonSiheung.lat to geumcheonSiheung.lng,
                        geumcheonSiheung.lat + 0.004 to geumcheonSiheung.lng + 0.003,
                        geumcheonSiheung.lat - 0.003 to geumcheonSiheung.lng - 0.002
                    )
                } else {
                    emptyList()
                }
            },
            reverse = { lat, lng ->
                calls.add("reverse")
                if (PlacePick.distanceKm(lat, lng, pangyoSiheung.lat, pangyoSiheung.lng) < 2.0) {
                    "경기도 성남시 수정구 시흥동 100-1"
                } else {
                    "서울특별시 금천구 시흥동 1-1"
                }
            },
            regionOf = { _, _ -> "성남시" }
        )
        val call = ride(
            id = 31L, minute = 0, from = "시흥동", to = "비전동", gross = 38_000,
            fromGps = pangyoSiheung
        )
        resolver.prime(listOf(call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.FROM)
        assertNotNull("출발지 좌표를 못 찾았다", point)
        val fromPangyo = PlacePick.distanceKm(point!!.lat, point.lng, pangyoSiheung.lat, pangyoSiheung.lng)
        assertTrue("판교 시흥동 GPS 를 지켜야 한다 (판교에서 ${fromPangyo}km)", fromPangyo < 1.0)
        // 주소 확인이 후보 거리보다 **먼저** — 후보에 성남 시흥동이 없어도 GPS 를 살린다
        val firstLookup = calls.indexOfFirst { it.startsWith("lookup:") }
        assertTrue("역변환 주소를 먼저 봐야 한다 — 호출 순서: $calls", calls.indexOf("reverse") >= 0)
        if (firstLookup >= 0) {
            assertTrue(
                "주소 확인이 지오코딩보다 먼저여야 한다 — 호출 순서: $calls",
                calls.indexOf("reverse") < firstLookup
            )
        }
    }

    @Test
    fun `출발지 시흥동 은 이웃 정류지의 시·군을 붙여 판교로 찾는다`() {
        // GPS 가 없는 출발지 — 후보에 금천구만 오더라도 직전 콜 도착지(광주)의 시·군으로 다시 물어 고른다
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = gwangju,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    tight.startsWith("성남시시흥") -> listOf(pangyoSiheung.lat to pangyoSiheung.lng)
                    tight.startsWith("시흥") -> listOf(
                        geumcheonSiheung.lat to geumcheonSiheung.lng,
                        geumcheonSiheung.lat + 0.004 to geumcheonSiheung.lng + 0.003
                    )
                    else -> emptyList()
                }
            },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> "성남시" }
        )
        val call = ride(id = 32L, minute = 0, from = "시흥동", to = "비전동", gross = 38_000)
        resolver.prime(listOf(call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.FROM)
        assertNotNull("출발지 좌표를 못 찾았다 — 물어본 글자: $queries", point)
        val fromPangyo = PlacePick.distanceKm(point!!.lat, point.lng, pangyoSiheung.lat, pangyoSiheung.lng)
        assertTrue(
            "금천 시흥동이 아니라 판교 시흥동이어야 한다 (판교에서 ${fromPangyo}km, 물어본 글자: $queries)",
            fromPangyo < 2.0
        )
        assertTrue("이웃 시·군을 붙여 다시 물어야 한다 — 물어본 글자: $queries",
            queries.any { it.replace(" ", "").startsWith("성남시") })
    }

    @Test
    fun `주소를 못 읽는 오프라인에서는 저장 GPS 를 거리 기준으로 지킨다`() {
        // 네트워크가 없으면 지금까지 동작(후보에서 10km 안이면 그 자리)을 그대로 지킨다
        val resolver = pogokResolver(reverseOrNull = false)
        val call = ride(
            id = 6L, minute = 0, from = "구갈동", to = "포곡읍", gross = 28_000,
            fromGps = gugal, toGps = jeondae
        )
        resolver.prime(listOf(call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.TO)
        assertNotNull(point)
        assertEquals(jeondae.lat, point!!.lat, 0.0001)
        assertEquals(jeondae.lng, point.lng, 0.0001)
    }

    // ============================================================ v1.1.31 — 12/18 리포트 지도 좌표
    // 실기기 제보(2026-12-19 12:07, `"대장동이 강북으로잡혔데"`, `attachments/2026-12-19/53887`):
    //  ② `양재동 → 대장동`(카카오T · 22:00 · 46,000원 · 다음 콜 판교동)의 도착지가 성남 분당구 대장동이 아니라
    //     서울 도심 쪽(강북)에 찍혔다.
    //  ④ `문정동 → 죽전동`(00:07 · 44,000원)의 출발지 문정동이 송파구가 아니라 하남시 쪽에 찍혔다.

    /** ② 콜 출발지 — 서울 서초구 양재동 */
    private val yangjaeRd = GeoPoint(37.4690, 127.0388)

    /** ③ 콜 출발지 — 경기 성남시 분당구 판교동 (② 콜의 다음 콜 힌트) */
    private val pangyoRd = GeoPoint(37.3899, 127.0986)

    /** ② 콜 진짜 도착지 — 경기 성남시 분당구 대장동 (양재동 11km · 판교동 3.4km) */
    private val seongnamDaejang = GeoPoint(37.3713, 127.0693)

    /** 동명이인 — 경기 부천시 대장동 (양재동 25km) · 경기 고양시 덕양구 대장동 (양재동 30km) */
    private val bucheonDaejang = GeoPoint(37.5445, 126.7761)
    private val goyangDaejang = GeoPoint(37.6414, 126.8188)

    @Test
    fun `양재동에서 대장동 - 다음 콜 판교동 힌트로 성남 대장동에 찍힌다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = yangjaeRd,
            lookup = { query, _ ->
                when {
                    query.contains("대장동") -> listOf(
                        bucheonDaejang.lat to bucheonDaejang.lng,
                        goyangDaejang.lat to goyangDaejang.lng,
                        seongnamDaejang.lat to seongnamDaejang.lng
                    )
                    query.contains("양재동") -> listOf(yangjaeRd.lat to yangjaeRd.lng)
                    query.contains("판교동") -> listOf(pangyoRd.lat to pangyoRd.lng)
                    query.contains("죽전동") -> listOf(37.3292 to 127.1163)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng ->
                when {
                    PlacePick.distanceKm(lat, lng, seongnamDaejang.lat, seongnamDaejang.lng) < 2.0 ->
                        "경기도 성남시 분당구 대장동 1"
                    PlacePick.distanceKm(lat, lng, bucheonDaejang.lat, bucheonDaejang.lng) < 2.0 ->
                        "경기도 부천시 대장동 1"
                    PlacePick.distanceKm(lat, lng, goyangDaejang.lat, goyangDaejang.lng) < 2.0 ->
                        "경기도 고양시 덕양구 대장동 1"
                    PlacePick.distanceKm(lat, lng, pangyoRd.lat, pangyoRd.lng) < 2.0 ->
                        "경기도 성남시 분당구 판교동 601-2"
                    PlacePick.distanceKm(lat, lng, yangjaeRd.lat, yangjaeRd.lng) < 2.0 ->
                        "서울특별시 서초구 양재동 1"
                    else -> null
                }
            }
        )
        val first = ride(1L, 16, from = "양재동", to = "대장동", gross = 46_000)
        // 다음 콜 출발지 판교동 — 배차 순간 GPS 가 있다
        val next = ride(2L, 60, from = "판교동", to = "죽전동", gross = 45_000, fromGps = pangyoRd)
        resolver.prime(listOf(first, next), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(first, next),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val toPoint = report.rows[0].toPoint
        assertNotNull("대장동 좌표를 못 찾았다", toPoint)
        val km = PlacePick.distanceKm(toPoint!!.lat, toPoint.lng, seongnamDaejang.lat, seongnamDaejang.lng)
        assertTrue("성남 분당구 대장동이어야 한다 (강북·부천이 아니라 — 성남에서 ${km}km)", km < 1.0)
        assertEquals(seongnamDaejang.lat, toPoint.lat, 0.001)
        assertEquals(seongnamDaejang.lng, toPoint.lng, 0.001)
    }

    /** ④ 문정동(서울 송파구) — 직전 도착지 학암동(하남 위례)에서 3.7km */
    private val songpaMunjeong = GeoPoint(37.4851, 127.1193)

    /** 시·군을 붙여 물었을 때 기기 Geocoder 가 돌려주던 하남시의 아무 자리(덕풍동·풍산지구) */
    private val hanamFuzzy = GeoPoint(37.5550, 127.2091)

    @Test
    fun `문정동 - 없는 하남시 문정동 fuzzy 결과는 버린다`() {
        // 12/18 리포트 ④: 직전 도착지 학암동이 하남시라 `하남시 문정동` 을 물었고 기기 Geocoder 가
        // 하남시 덕풍동 일대를 돌려줬다. 그 자리를 그대로 쓰면 출발지가 하남으로 가고 거리도 25.7km 로 부푼다.
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = pangyoRd,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight.startsWith("하남시문정동") -> listOf(hanamFuzzy.lat to hanamFuzzy.lng)
                    tight.startsWith("문정동") -> emptyList()   // 기본 후보가 비어 시·군 보완으로 넘어간 경우
                    tight.startsWith("판교동") -> listOf(pangyoRd.lat to pangyoRd.lng)
                    tight.startsWith("죽전동") -> listOf(37.3292 to 127.1163)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng ->
                when {
                    PlacePick.distanceKm(lat, lng, hanamFuzzy.lat, hanamFuzzy.lng) < 2.0 ->
                        "경기도 하남시 덕풍동 100"
                    PlacePick.distanceKm(lat, lng, hakam.lat, hakam.lng) < 1.0 ->
                        "경기도 하남시 위례동 학암동 1"
                    PlacePick.distanceKm(lat, lng, pangyoRd.lat, pangyoRd.lng) < 2.0 ->
                        "경기도 성남시 분당구 판교동 601-2"
                    else -> null
                }
            },
            regionOf = { _, _ -> "하남시" }
        )
        val prev = ride(3L, 0, from = "판교동", to = "학암동", gross = 45_000, fromGps = pangyoRd, toGps = hakam)
        val call = ride(4L, 40, from = "문정동", to = "죽전동", gross = 44_000)
        resolver.prime(listOf(prev, call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.FROM)
        if (point != null) {
            val toHanam = PlacePick.distanceKm(point.lat, point.lng, hanamFuzzy.lat, hanamFuzzy.lng)
            assertTrue("하남시 fuzzy 자리를 버려야 한다 (하남에서 ${toHanam}km)", toHanam > 3.0)
        }
        assertNull("주소가 다른 동네로 확인된 결과는 그리지 않는다", point)
    }

    @Test
    fun `문정동 - 기본 후보가 있으면 직전 도착지 학암동 근처 송파 문정동으로 찍힌다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = pangyoRd,
            lookup = { query, _ ->
                when {
                    query.contains("문정동") -> listOf(songpaMunjeong.lat to songpaMunjeong.lng)
                    query.contains("판교동") -> listOf(pangyoRd.lat to pangyoRd.lng)
                    else -> emptyList()
                }
            },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> "하남시" }
        )
        val prev = ride(3L, 0, from = "판교동", to = "학암동", gross = 45_000, fromGps = pangyoRd, toGps = hakam)
        val call = ride(4L, 40, from = "문정동", to = "죽전동", gross = 44_000)
        resolver.prime(listOf(prev, call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.FROM)
        assertNotNull(point)
        assertEquals(songpaMunjeong.lat, point!!.lat, 0.001)
        assertEquals(songpaMunjeong.lng, point.lng, 0.001)
    }

    // ============================================================ v1.1.34 — 12/21 동선 지도 ① `내정로107번길`
    // 실기기 제보(2026-12-21 23:57, `attachments/2026-12-21/54385`):
    // `"내가 분당 정자동에서 장호원갔다가 장호원안에서 여기 아산을 왔는데 이렇게 되어 있네"`.
    // 12월 21일 동선 지도에서 ① `내정로107번길`(성남시 분당구 정자동 = 첫 콜 출발지)이 **충남 아산**에 찍혀
    // 경유지 `정자동` → `장호원` 으로 선이 꺾였고 운행 거리가 178.4km 로 부풀었다.
    //  · 원인 1: 리포트를 볼 때(23:57) 기기의 마지막 위치가 이미 도착지인 아산이어서, 첫 콜 기준점(anchor)이
    //    그날 기록의 GPS 보다 기기 위치를 우선했다.
    //  · 원인 2: `내정로107번길` 은 동 이름이 없어 주소 판정이 null 로 미뤄졌고, 시·군을 붙여 물은
    //    `아산시 내정로107번길`(없는 도로)에 대해 Geocoder 가 돌려준 아산 어딘가(fuzzy)가 통과했다.

    /** 경기 성남시 분당구 내정로107번길 2 (정자동) — 진짜 ① */
    private val jeongjaRoad = GeoPoint(37.3696, 127.1145)

    /** 충남 아산시 배방읍 설화고등학교 — ② 의 도착지 (① 이 잘못 찍히던 동네) */
    private val asanSeolhwa = GeoPoint(36.7880, 127.0923)

    /** 기기 Geocoder 가 `아산시 내정로107번길` → 없는 도로라 돌려주던 아산 어딘가 (fuzzy) */
    private val asanFuzzy = GeoPoint(36.7760, 126.9860)

    /** 기기 Geocoder 가 `이천시 내정로107번길` 에 돌려주던 이천 어딘가 (fuzzy) */
    private val icheonFuzzy = GeoPoint(37.2720, 127.4400)

    /** 경기 이천시 장호원읍 — 첫 콜 도착지 */
    private val janghowon = GeoPoint(37.1190, 127.6200)

    /** 경기 이천시 대월면 사동리 — 둘째 콜 출발지 (`이천사동`) */
    private val icheonSadong = GeoPoint(37.2310, 127.5290)

    /** 실기기 reverse 와 비슷한 주소 — `아산시 내정로107번길` fuzzy 는 도로 이름이 없는 주소다 */
    private fun roadReverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, asanFuzzy.lat, asanFuzzy.lng) < 1.0 -> "충청남도 아산시 권곡동 123-4"
        PlacePick.distanceKm(lat, lng, icheonFuzzy.lat, icheonFuzzy.lng) < 1.0 -> "경기도 이천시 중리동 100"
        PlacePick.distanceKm(lat, lng, jeongjaRoad.lat, jeongjaRoad.lng) < 1.0 ->
            "경기도 성남시 분당구 내정로107번길 5 (정자동)"
        PlacePick.distanceKm(lat, lng, janghowon.lat, janghowon.lng) < 1.0 -> "경기도 이천시 장호원읍 장호원리 1"
        PlacePick.distanceKm(lat, lng, icheonSadong.lat, icheonSadong.lng) < 1.0 ->
            "경기도 이천시 대월면 사동리 1"
        PlacePick.distanceKm(lat, lng, asanSeolhwa.lat, asanSeolhwa.lng) < 1.0 ->
            "충청남도 아산시 배방읍 용연로 111 (장재리)"
        else -> null
    }

    @Test
    fun `내정로107번길 - 지금 기기가 아산에 있어도 분당 정자동으로 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            // 23:57 리포트를 볼 때 기기의 마지막 위치 = 하루를 다 돌고 도착한 아산
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    // 시·군을 붙여 물으면 Geocoder 는 없는 도로라도 그 시 어딘가를 돌려준다
                    tight.contains("내정로") && tight.contains("아산") -> listOf(asanFuzzy.lat to asanFuzzy.lng)
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> roadReverse(lat, lng) },
            regionOf = { lat, lng ->
                if (PlacePick.distanceKm(lat, lng, asanSeolhwa.lat, asanSeolhwa.lng) < 5.0) "아산시" else "이천시"
            }
        )
        val first = ride(21L, 0, from = "내정로107번길", to = "장호원", gross = 55_000)
        // 둘째 콜은 배차 순간 GPS 가 있다 (이천 사동리) — 그날 기록의 가장 이른 GPS
        val second = ride(22L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(first, second),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val from = report.rows[0].fromPoint
        assertNotNull("① 내정로107번길 좌표를 못 찾았다 — 물어본 글자: $queries", from)
        val fromJeongja = PlacePick.distanceKm(from!!.lat, from.lng, jeongjaRoad.lat, jeongjaRoad.lng)
        assertTrue(
            "분당 정자동 내정로107번길이어야 한다 (아산 fuzzy 가 아니라 — 분당에서 ${fromJeongja}km)",
            fromJeongja < 1.0
        )
        val fromAsan = PlacePick.distanceKm(from.lat, from.lng, asanFuzzy.lat, asanFuzzy.lng)
        assertTrue("아산 fuzzy 자리가 찍히면 안 된다 (아산에서 ${fromAsan}km)", fromAsan > 20.0)
        // 둘째 콜의 도착지 설화고등학교(아산)는 그대로
        assertEquals(asanSeolhwa.lat, report.rows[1].toPoint!!.lat, 0.01)
        assertEquals(asanSeolhwa.lng, report.rows[1].toPoint!!.lng, 0.01)
    }

    @Test
    fun `내정로107번길 - 아산 기준으로 다시 물은 도로명 fuzzy 결과는 버린다`() {
        // 그날 GPS 가 하나도 없으면 예전처럼 기기 위치(아산)가 기준점이다 — 그래도 아산 fuzzy 를 받으면 안 된다
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    tight.contains("내정로") && tight.contains("아산") -> listOf(asanFuzzy.lat to asanFuzzy.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> roadReverse(lat, lng) },
            regionOf = { _, _ -> "아산시" }
        )
        val call = ride(23L, 0, from = "내정로107번길", to = "장호원", gross = 55_000)
        resolver.prime(listOf(call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.FROM)
        assertNotNull("① 내정로107번길 좌표를 못 찾았다 — 물어본 글자: $queries", point)
        val fromJeongja = PlacePick.distanceKm(point!!.lat, point.lng, jeongjaRoad.lat, jeongjaRoad.lng)
        assertTrue("분당 정자동이어야 한다 (분당에서 ${fromJeongja}km)", fromJeongja < 1.0)
        val fromAsan = PlacePick.distanceKm(point.lat, point.lng, asanFuzzy.lat, asanFuzzy.lng)
        assertTrue("아산 fuzzy 자리가 찍히면 안 된다 (아산에서 ${fromAsan}km)", fromAsan > 20.0)
        assertTrue(
            "시·군을 붙여 다시 물은 결과를 주소(도로명)로 걸러야 한다 — 물어본 글자: $queries",
            queries.any { it.replace(" ", "").contains("아산시내정로") }
        )
    }

    @Test
    fun `도로명 지명은 도로 이름이 없는 주소의 시·군 보완 후보를 받지 않는다`() {
        // 기본(전국) 조회로 진짜 도로를 못 찾았을 때, 시·군을 붙여 물은 fuzzy(그 도로가 아닌 주소)를 그리지 않는다
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                if (tight.contains("내정로") && tight.contains("아산시")) {
                    listOf(asanFuzzy.lat to asanFuzzy.lng)
                } else {
                    emptyList()
                }
            },
            reverse = { lat, lng -> roadReverse(lat, lng) },
            regionOf = { _, _ -> "아산시" }
        )
        val call = ride(24L, 0, from = "내정로107번길", to = "장호원", gross = 55_000)
        resolver.prime(listOf(call), cutoffHour = 12)
        val point = resolver.coordsOf(call, DayReportCalc.Slot.FROM)
        if (point != null) {
            val fromAsan = PlacePick.distanceKm(point.lat, point.lng, asanFuzzy.lat, asanFuzzy.lng)
            assertTrue("도로 이름이 없는 아산 fuzzy 자리는 버려야 한다 (아산에서 ${fromAsan}km)", fromAsan > 20.0)
        }
        assertNull("주소가 그 도로가 아니라고 확인된 결과는 그리지 않는다", point)
    }

    @Test
    fun `첫 콜 기준점은 지금 기기 위치보다 그날 기록의 GPS 를 먼저 쓴다`() {
        val refs = ArrayList<GeoPoint>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,   // 지금 기기 위치 = 도착지 아산
            lookup = { query, ref ->
                val tight = query.replace(" ", "")
                if (tight == "내정로107번길" && ref != null) refs.add(ref)
                when {
                    tight.contains("내정로") && tight.contains("아산") -> listOf(asanFuzzy.lat to asanFuzzy.lng)
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> roadReverse(lat, lng) },
            regionOf = { lat, lng ->
                if (PlacePick.distanceKm(lat, lng, asanSeolhwa.lat, asanSeolhwa.lng) < 5.0) "아산시" else "이천시"
            }
        )
        val first = ride(25L, 0, from = "내정로107번길", to = "장호원", gross = 55_000)
        val second = ride(26L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        assertTrue("기준점과 함께 지명을 물어야 한다", refs.isNotEmpty())
        val ref = refs.first()
        val toDayGps = PlacePick.distanceKm(ref.lat, ref.lng, icheonSadong.lat, icheonSadong.lng)
        val toDevice = PlacePick.distanceKm(ref.lat, ref.lng, asanSeolhwa.lat, asanSeolhwa.lng)
        assertTrue("첫 콜 기준점은 그날 기록의 GPS(이천 사동) 근처여야 한다 — 기기 위치까지 ${toDevice}km", toDayGps < 5.0)
    }

    // ============================================================ v1.1.35 — 12/22 `내정로107번길` 이천 오인
    // 실기기 제보(2026-12-22 00:30, `attachments/2026-12-22/54391`):
    // `"내정로는 분당 정자동인데, 백현동은 판교였고. 그런데 이렇게 돼 있네, 또."`
    // 12/21 ① 은 `내정로107번길 → 백현동(판교) → 장호원` 콜이었고, 출발지 GPS 가 없어 v1.1.34 의
    // firstValidDayGps 가 도착지(장호원)·다음 콜 GPS(이천사동) — 둘 다 이천 — 을 첫 기준점으로 잡았다.
    // 그 기준점으로 `이천시 내정로107번길`(없는 도로)을 물어 나온 이천 fuzzy 가 ① 에 찍혔다.

    /** 경기 성남시 분당구 백현동(판교) — ① 의 경유지 */
    private val baekhyeon = GeoPoint(37.3890, 127.1110)

    /** v1.1.35 reverse — 백현동 주소까지 돌려준다 */
    private fun v1135Reverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, baekhyeon.lat, baekhyeon.lng) < 1.0 ->
            "경기도 성남시 분당구 동판교로 21 (백현동)"
        else -> roadReverse(lat, lng)
    }

    /** v1.1.35 regionOf — 분당(성남시 분당구) · 아산시 · 그 외 이천시 */
    private fun v1135Region(lat: Double, lng: Double): String = when {
        PlacePick.distanceKm(lat, lng, baekhyeon.lat, baekhyeon.lng) < 5.0 -> "성남시 분당구"
        PlacePick.distanceKm(lat, lng, jeongjaRoad.lat, jeongjaRoad.lng) < 5.0 -> "성남시 분당구"
        PlacePick.distanceKm(lat, lng, asanSeolhwa.lat, asanSeolhwa.lng) < 10.0 -> "아산시"
        else -> "이천시"
    }

    @Test
    fun `경유지 백현동을 먼저 찾아 - 내정로107번길이 이천이 아니라 분당 정자동으로 찍힌다`() {
        // 12/21 ①: 내정로107번길 → 백현동(경유, 판교) → 장호원. 출발지 GPS 없음.
        // ②: 이천사동(GPS) → 설화고등학교. 그날 이른 GPS 가 이천사동(이천)이고, 주소 확인도 못 읽는 상황.
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    // 경유지 백현동 — 판교 한 곳 (동판교로 21 일대)
                    tight.contains("백현동") && tight.contains("이천") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("백현동") -> listOf(
                        baekhyeon.lat to baekhyeon.lng,
                        baekhyeon.lat + 0.002 to baekhyeon.lng - 0.001
                    )
                    // 내정로107번길 — 시·군을 붙인 이천 질의만 이천 fuzzy 를 돌려준다 (없는 도로)
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") && tight.contains("성남시") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            // v1.1.34 실기기에서 역변환 예산이 떨어졌던 상황 — 주소를 아예 못 읽어도 도로명 fuzzy 가 통과하면 안 된다
            reverse = { _, _ -> null },
            regionOf = { lat, lng -> v1135Region(lat, lng) }
        )
        val first = ride(41L, 0, from = "내정로107번길", to = "장호원", gross = 55_000).copy(viaPlace = "백현동")
        val second = ride(42L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(first, second),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val row = report.rows[0]
        val from = row.fromPoint
        assertNotNull("① 내정로107번길 좌표를 못 찾았다", from)
        assertEquals("분당 정자동 내정로107번길이어야 한다", jeongjaRoad.lat, from!!.lat, 0.01)
        assertEquals(jeongjaRoad.lng, from.lng, 0.01)
        val fromIcheon = PlacePick.distanceKm(from.lat, from.lng, icheonFuzzy.lat, icheonFuzzy.lng)
        assertTrue("이천 fuzzy 자리가 찍히면 안 된다 (이천에서 ${fromIcheon}km)", fromIcheon > 20.0)
        // 경유지 백현동 은 판교
        val via = row.viaPoint
        assertNotNull("경유지 백현동 좌표를 못 찾았다", via)
        val viaFromPangyo = PlacePick.distanceKm(via!!.lat, via.lng, baekhyeon.lat, baekhyeon.lng)
        assertTrue("경유지 백현동 은 판교여야 한다 (판교에서 ${viaFromPangyo}km)", viaFromPangyo < 2.0)
        // 도착지 장호원 그대로
        assertEquals(janghowon.lat, row.toPoint!!.lat, 0.01)
        assertEquals(janghowon.lng, row.toPoint!!.lng, 0.01)
        // 첫 콜 유료 구간은 정자동 → 백현동(판교) → 장호원 — 약 57km (이천을 돌던 80km 대가 아니다)
        assertTrue("첫 콜 유료 거리가 분당→판교→장호원 이어야 한다 (${row.paidKm}km)", row.paidKm in 50.0..65.0)
    }

    @Test
    fun `경유지 백현동 은 이천 기준점에서도 판교로 찍힌다`() {
        // 출발지 GPS 가 있으면 경유지를 먼저 찾는 길을 안 탄다 — 기존 순서로 찾아도 백현동은 판교다
        val jeongjaGps = GeoPoint(37.3665, 127.1085)
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight.contains("백현동") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("백현동") -> listOf(
                        baekhyeon.lat to baekhyeon.lng,
                        baekhyeon.lat + 0.002 to baekhyeon.lng
                    )
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("정자동") -> listOf(jeongjaGps.lat to jeongjaGps.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> v1135Reverse(lat, lng) },
            regionOf = { lat, lng -> v1135Region(lat, lng) }
        )
        val one = ride(43L, 0, from = "정자동", to = "장호원", gross = 55_000, fromGps = jeongjaGps)
            .copy(viaPlace = "백현동")
        resolver.prime(listOf(one), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(one),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val via = report.rows[0].viaPoint
        assertNotNull("경유지 백현동 좌표를 못 찾았다", via)
        val km = PlacePick.distanceKm(via!!.lat, via.lng, baekhyeon.lat, baekhyeon.lng)
        assertTrue("백현동은 판교여야 한다 (판교에서 ${km}km)", km < 2.0)
    }

    @Test
    fun `도로명 기본 후보도 주소로 확인한다 - 도로 이름 없는 이천 fuzzy 는 버리고 분당 도로를 쓴다`() {
        // 경유지가 없는 콜 — 기본(전국) 조회가 이천 fuzzy 를 먼저 돌려줘도 기준점(이천)에 가깝다고 고르면 안 된다
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.endsWith("읍") -> emptyList()
                    tight.contains("내정로") -> listOf(
                        icheonFuzzy.lat to icheonFuzzy.lng,
                        jeongjaRoad.lat to jeongjaRoad.lng
                    )
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> v1135Reverse(lat, lng) },
            regionOf = { lat, lng -> v1135Region(lat, lng) }
        )
        val first = ride(51L, 0, from = "내정로107번길", to = "장호원", gross = 55_000)
        val second = ride(52L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val point = resolver.coordsOf(first, DayReportCalc.Slot.FROM)
        assertNotNull("① 내정로107번길 좌표를 못 찾았다", point)
        assertEquals("주소에 도로 이름이 있는 분당 도로여야 한다", jeongjaRoad.lat, point!!.lat, 0.01)
        assertEquals(jeongjaRoad.lng, point.lng, 0.01)
    }

    @Test
    fun `주소를 못 읽는 이천 fuzzy 가 주소로 확인된 분당 도로를 밀어내지 못한다`() {
        // v1.1.34 실기기 경로: 기본 후보(분당 도로)는 맞았는데, 주소를 못 읽는 이천 fuzzy 가
        // 기준점에 가깝다는 이유로 보완 후보로 들어와 진짜 후보를 밀어냈다 → 이제는 밀어내지 못한다
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.endsWith("읍") -> emptyList()
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            // 이천 fuzzy 자리만 주소를 못 읽는다 (역변환 실패·예산 소진을 흉내)
            reverse = { lat, lng ->
                if (PlacePick.distanceKm(lat, lng, icheonFuzzy.lat, icheonFuzzy.lng) < 1.0) null
                else v1135Reverse(lat, lng)
            },
            regionOf = { lat, lng -> v1135Region(lat, lng) }
        )
        val first = ride(53L, 0, from = "내정로107번길", to = "장호원", gross = 55_000)
        val second = ride(54L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val point = resolver.coordsOf(first, DayReportCalc.Slot.FROM)
        assertNotNull("① 내정로107번길 좌표를 못 찾았다", point)
        val fromJeongja = PlacePick.distanceKm(point!!.lat, point.lng, jeongjaRoad.lat, jeongjaRoad.lng)
        assertTrue("분당 정자동이어야 한다 (분당에서 ${fromJeongja}km)", fromJeongja < 1.0)
        val fromIcheon = PlacePick.distanceKm(point.lat, point.lng, icheonFuzzy.lat, icheonFuzzy.lng)
        assertTrue("주소를 못 읽는 이천 fuzzy 가 밀어내면 안 된다 (이천에서 ${fromIcheon}km)", fromIcheon > 20.0)
    }

    @Test
    fun `내정로107번길 - 기본 검색이 비어도 경유지의 시·구로 다시 물어 분당 도로를 찾는다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    tight.contains("백현동") && tight.contains("이천") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("백현동") -> listOf(baekhyeon.lat to baekhyeon.lng)
                    tight.contains("내정로") && tight.contains("성남시") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") -> emptyList()   // 기본(전국) 검색이 못 찾은 상황
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> v1135Reverse(lat, lng) },
            regionOf = { lat, lng -> v1135Region(lat, lng) }
        )
        val first = ride(55L, 0, from = "내정로107번길", to = "장호원", gross = 55_000).copy(viaPlace = "백현동")
        val second = ride(56L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val point = resolver.coordsOf(first, DayReportCalc.Slot.FROM)
        assertNotNull("① 내정로107번길 좌표를 못 찾았다 — 물어본 글자: $queries", point)
        assertEquals(jeongjaRoad.lat, point!!.lat, 0.01)
        assertEquals(jeongjaRoad.lng, point.lng, 0.01)
        assertTrue(
            "경유지의 시·구(`성남시 분당구 내정로107번길`)로 다시 물어야 한다 — 물어본 글자: $queries",
            queries.any { it.replace(" ", "").contains("성남시분당구내정로") }
        )
    }

    @Test
    fun `캐시에 남은 잘못된 도로명 좌표는 주소 확인에 실패하면 버리고 다시 찾는다`() {
        // v1.1.34 이전에 잘못 굳은 저장 콜밭 좌표가 캐시에 들어간 상황
        val spots = mutableListOf(
            MySpot(id = 90, name = "내정로107번길", lat = icheonFuzzy.lat, lng = icheonFuzzy.lng)
        )
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = spots,
            deviceFix = GeoPoint(jeongjaRoad.lat, jeongjaRoad.lng),
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> v1135Reverse(lat, lng) },
            regionOf = { lat, lng -> v1135Region(lat, lng) }
        )
        val stale = resolver.resolve("내정로107번길")
        assertNotNull("처음에는 저장 콜밭 좌표를 돌려준다", stale)
        assertEquals(icheonFuzzy.lat, stale!!.lat, 0.001)
        spots.clear()
        // 이제 주소 확인이 된다 — 캐시에 남은 이천 좌표는 주소에 그 도로가 없으므로 버리고 다시 찾는다 (Rule C)
        val fixed = resolver.resolve("내정로107번길")
        assertNotNull("다시 찾은 좌표가 있어야 한다", fixed)
        assertEquals("분당 정자동 내정로107번길로 다시 찾아야 한다", jeongjaRoad.lat, fixed!!.lat, 0.01)
        assertEquals(jeongjaRoad.lng, fixed.lng, 0.01)
    }

    // ============================================================ v1.1.36 — 12/22 01:11 `장호원` 이 수원 구운동(서수원)으로
    // 실기기 제보(2026-12-22 01:11, `attachments/2026-12-22/54396`): v1.1.35 덜어 설치 후 12/21 동선 지도에서
    //  ① `내정로107번길`(분당 정자동) · 경유 `백현동`(판교) · ② `이천사동 → 설화고등학교` 는 모두 제자리로
    //  돌아왔는데, 콜 ① 도착지 `장호원` 이 **경기 수원시 권선구 구운동(서수원)** 에 찍혀 거기서
    //  ② 이천사동까지 공차 `46.2km` 가 그려졌다 (운행 81.1km · 공차 46.2km · 총 127.4km).
    //  · 기기 Geocoder 가 `장호원` 에 같은 글자가 든 **사업장**(`장호원숯불갈비` · 구운동)을 후보로 돌려줬고,
    //    기준점이 분당 정자동으로 옮겨지자(약 18km) 진짜 장호원읍(약 52km)보다 가깝다고 골랐다.
    //  · `장호원` 은 동 글자가 없어(`dongOf` = 빈 글자) v1.1.35 주소 확인이 `UNKNOWN` 으로 미뤘고,
    //    역변환 첫 줄에는 사업장 이름 `장호원숯불갈비` 가 들어 있어 글자 포함 검사도 통과했다.
    //  · 이제 접미사 없는 동네 이름은 주소의 **동네 이름**(구운동 ≠ 장호원, 장호원읍 = 장호원)과 견준다.

    /** 기기 Geocoder 가 `장호원` 질의에 먼저 돌려주는 사업장 fuzzy — `장호원숯불갈비` · 수원시 권선구 구운동(서수원 ~37.2675, 126.9759) */
    private val suwonJanghowonGogi = GeoPoint(37.2675, 126.9759)

    /** v1.1.36 reverse — 사업장 fuzzy 의 첫 줄에는 `장호원숯불갈비` 가 들어 있다 (글자 포함만으로는 못 거른다) */
    private fun v1136Reverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, suwonJanghowonGogi.lat, suwonJanghowonGogi.lng) < 1.0 ->
            "장호원숯불갈비, 14, 구운동, 권선구, 수원시, 경기도"
        else -> v1135Reverse(lat, lng)
    }

    /** v1.1.36 regionOf — 수원 구운동은 수원시 */
    private fun v1136Region(lat: Double, lng: Double): String = when {
        PlacePick.distanceKm(lat, lng, suwonJanghowonGogi.lat, suwonJanghowonGogi.lng) < 5.0 -> "수원시"
        else -> v1135Region(lat, lng)
    }

    @Test
    fun `12월 21일 동선 다섯 좌표 - 내정로107번길·백현동·장호원·이천사동·설화고등학교가 모두 제자리다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            // 01:11 리포트를 볼 때 기기의 마지막 위치 = 하루를 다 돌고 도착한 아산
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    // 경유지 백현동 — 판교 한 곳
                    tight.contains("백현동") && tight.contains("이천") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("백현동") -> listOf(
                        baekhyeon.lat to baekhyeon.lng,
                        baekhyeon.lat + 0.002 to baekhyeon.lng - 0.001
                    )
                    // 출발지 내정로107번길 — 시·군을 붙인 이천 질의만 이천 fuzzy (없는 도로)
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") && tight.contains("성남시") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    // 도착지 장호원 — 기기 Geocoder 는 `장호원` 에 사업장(수원 구운동 `장호원숯불갈비`)을 먼저,
                    // `장호원읍`·`이천시 장호원` 질의에 진짜 읍을 돌려준다
                    tight.contains("장호원") && tight.contains("성남시") ->
                        listOf(suwonJanghowonGogi.lat to suwonJanghowonGogi.lng)
                    tight.contains("장호원") && tight.contains("이천시") -> listOf(janghowon.lat to janghowon.lng)
                    tight == "장호원" || tight == "장호원동" || tight == "장호원면" ->
                        listOf(suwonJanghowonGogi.lat to suwonJanghowonGogi.lng)
                    tight.contains("장호원") -> listOf(janghowon.lat to janghowon.lng)
                    // 둘째 콜
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> v1136Reverse(lat, lng) },
            regionOf = { lat, lng -> v1136Region(lat, lng) }
        )
        val first = ride(61L, 0, from = "내정로107번길", to = "장호원", gross = 55_000).copy(viaPlace = "백현동")
        val second = ride(62L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(first, second),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val row1 = report.rows[0]
        val row2 = report.rows[1]
        // 1) ① 내정로107번길 → 성남시 분당구 정자동
        val from = row1.fromPoint ?: error("① 내정로107번길 좌표를 못 찾았다 — 물어본 글자: $queries")
        assertTrue(
            "① 은 분당 정자동이어야 한다 (${from.lat}/${from.lng})",
            PlacePick.distanceKm(from.lat, from.lng, jeongjaRoad.lat, jeongjaRoad.lng) < 1.0
        )
        assertEquals(jeongjaRoad.lat, from.lat, 0.01)
        assertEquals(jeongjaRoad.lng, from.lng, 0.01)
        // 2) 경유지 백현동 → 판교
        val via = row1.viaPoint ?: error("경유지 백현동 좌표를 못 찾았다")
        assertTrue(
            "경유지 백현동 은 판교여야 한다 (${via.lat}/${via.lng})",
            PlacePick.distanceKm(via.lat, via.lng, baekhyeon.lat, baekhyeon.lng) < 1.0
        )
        assertEquals(baekhyeon.lat, via.lat, 0.01)
        assertEquals(baekhyeon.lng, via.lng, 0.01)
        // 3) 도착지 장호원 → 이천시 장호원읍. 수원 구운동 사업장 fuzzy 는 버려야 한다
        val to = row1.toPoint ?: error("도착지 장호원 좌표를 못 찾았다 — 물어본 글자: $queries")
        assertEquals("장호원은 이천시 장호원읍이어야 한다", janghowon.lat, to.lat, 0.01)
        assertEquals(janghowon.lng, to.lng, 0.01)
        val toSuwon = PlacePick.distanceKm(to.lat, to.lng, suwonJanghowonGogi.lat, suwonJanghowonGogi.lng)
        assertTrue("서수원 구운동 사업장(`장호원숯불갈비`) fuzzy 가 찍히면 안 된다 (수원에서 ${toSuwon}km)", toSuwon > 30.0)
        // 4) ② 이천사동 → 이천시 사동리
        val secondFrom = row2.fromPoint ?: error("② 이천사동 좌표를 못 찾았다")
        assertEquals(icheonSadong.lat, secondFrom.lat, 0.01)
        assertEquals(icheonSadong.lng, secondFrom.lng, 0.01)
        // 5) ② 설화고등학교 → 아산시 배방읍
        val secondTo = row2.toPoint ?: error("설화고등학교 좌표를 못 찾았다")
        assertEquals(asanSeolhwa.lat, secondTo.lat, 0.01)
        assertEquals(asanSeolhwa.lng, secondTo.lng, 0.01)
        // 거리 — 운행 약 119km · 공차 약 15km(46km 가 아니다!) · 총 약 134km
        assertTrue("운행 거리가 113~122km 여야 한다 (${report.paidKm}km)", report.paidKm in 113.0..122.0)
        assertTrue("공차 거리가 11~16km 여야 한다 (${report.emptyKm}km — 서수원으로 튀면 46km)", report.emptyKm in 11.0..16.0)
        assertTrue("총 거리가 126~137km 여야 한다 (${report.totalKm}km)", report.totalKm in 126.0..137.0)
        assertTrue("첫 콜 유료 구간(정자동→판교→장호원)이 50~65km 여야 한다 (${row1.paidKm}km)", row1.paidKm in 50.0..65.0)
        assertTrue("둘째 콜 유료 구간(이천사동→설화고등학교)이 55~65km 여야 한다 (${row2.paidKm}km)", row2.paidKm in 55.0..65.0)
    }

    @Test
    fun `접미사 없는 다른 동네 이름도 사업장 fuzzy 를 버린다 - 남사 는 용인 남사읍이다`() {
        // 장호원만의 특별 규칙이 아니다 — 접미사 없이 쓴 다른 동네 이름(`남사` = 남사읍)도
        // 같은 글자가 든 사업장(`남사골식당` · 분당 수내동)이 기준점 바로 옆이라도 주소의 동네 이름으로 걸러진다.
        val 용인남사읍 = GeoPoint(37.1410, 127.1560)
        val 남사골식당 = GeoPoint(37.3950, 127.1130)
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = GeoPoint(37.3696, 127.1145),
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight.contains("남사") && tight.contains("용인시") -> listOf(용인남사읍.lat to 용인남사읍.lng)
                    tight == "남사" || tight == "남사동" || tight == "남사면" ->
                        listOf(남사골식당.lat to 남사골식당.lng, 용인남사읍.lat to 용인남사읍.lng)
                    tight.contains("남사") -> listOf(용인남사읍.lat to 용인남사읍.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng ->
                when {
                    PlacePick.distanceKm(lat, lng, 남사골식당.lat, 남사골식당.lng) < 1.0 ->
                        "남사골식당, 10, 수내동, 분당구, 성남시, 경기도"
                    PlacePick.distanceKm(lat, lng, 용인남사읍.lat, 용인남사읍.lng) < 1.0 ->
                        "경기도 용인시 처인구 남사읍 봉무리 1"
                    else -> null
                }
            },
            regionOf = { _, _ -> "성남시 분당구" }
        )
        val point = resolver.resolve("남사")
        assertNotNull("남사 좌표를 못 찾았다", point)
        val fromTown = PlacePick.distanceKm(point!!.lat, point.lng, 용인남사읍.lat, 용인남사읍.lng)
        assertTrue("용인 남사읍이어야 한다 (남사읍에서 ${fromTown}km)", fromTown < 1.0)
        val fromShop = PlacePick.distanceKm(point.lat, point.lng, 남사골식당.lat, 남사골식당.lng)
        assertTrue("성남 수내동 사업장 fuzzy 가 찍히면 안 된다 (사업장에서 ${fromShop}km)", fromShop > 20.0)
    }

    // ============================================================ v1.1.37 — 12/22 01:52 v1.1.36(77) 뒤에도 장호원이 서수원 그대로
    // 실기기 제보(`attachments/2026-12-22/54407`): v1.1.36 덮어 설치 뒤에도 12/21 동선 지도가
    // v1.1.35 와 소수점까지 같았다 (`콜 2건 · 운행 81.1km · 공차 46.2km · 총 127.4km`).
    //  · 앱에 디스크 지오코드 캐시는 없었다 — 게다가 기기 역변환은 도로명·시만 주거나 예산(4초)이 바닥나
    //    `checkCandidate` 가 UNKNOWN 을 돌려 REJECTED 가 되지 않았다. 그러면 이름 그대로의 질의(`장호원`)에
    //    섞인 사업장 fuzzy(`장호원숯불갈비` · 구운동 18km)가 진짜 장호원읍(52km)을 거리로 이겼다.
    //  · 기본 후보가 모두 REJECTED 여도 마지막 후보를 그대로 쓰는 pickedRejected 폴백이 남아 있었다.

    @Test
    fun `역변환이 안 되는 기기에서도 12월 21일 장호원은 이천 장호원읍이다 - 이천시 장호원이 실패해도 장호원읍`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = asanSeolhwa,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    tight.contains("백현동") && tight.contains("이천") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("백현동") -> listOf(
                        baekhyeon.lat to baekhyeon.lng,
                        baekhyeon.lat + 0.002 to baekhyeon.lng - 0.001
                    )
                    tight.contains("내정로") && tight.contains("이천시") -> listOf(icheonFuzzy.lat to icheonFuzzy.lng)
                    tight.contains("내정로") -> listOf(jeongjaRoad.lat to jeongjaRoad.lng)
                    // 보완 질의 `이천시 장호원` 은 실패한다 (기기 검색이 엉뚱한 결과만 주거나 비어 있는 날)
                    tight.contains("장호원") && tight.contains("이천시") -> emptyList()
                    // `성남시 분당구 장호원` 은 사업장 fuzzy(서수원)
                    tight.contains("장호원") && tight.contains("성남시") ->
                        listOf(suwonJanghowonGogi.lat to suwonJanghowonGogi.lng)
                    // 이름 그대로·동·면 질의는 사업장 fuzzy — `장호원읍` 질의만 진짜 읍을 돌려준다
                    tight == "장호원" || tight == "장호원동" || tight == "장호원면" ->
                        listOf(suwonJanghowonGogi.lat to suwonJanghowonGogi.lng)
                    tight == "장호원읍" -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("이천사동") -> listOf(icheonSadong.lat to icheonSadong.lng)
                    tight.contains("설화") -> listOf(asanSeolhwa.lat to asanSeolhwa.lng)
                    else -> emptyList()
                }
            },
            // v1.1.34 실기기처럼 역변환 예산이 바닥나 주소를 하나도 못 읽는 상황 — 전부 UNKNOWN
            reverse = { _, _ -> null },
            regionOf = { lat, lng -> v1136Region(lat, lng) }
        )
        val first = ride(71L, 0, from = "내정로107번길", to = "장호원", gross = 55_000).copy(viaPlace = "백현동")
        val second = ride(72L, 90, from = "이천사동", to = "설화고등학교", gross = 60_000, fromGps = icheonSadong)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(first, second),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val row1 = report.rows[0]
        val row2 = report.rows[1]
        // ① 내정로107번길 → 분당 정자동, 경유 백현동 → 판교
        val from = row1.fromPoint ?: error("① 내정로107번길 좌표를 못 찾았다 — 물어본 글자: $queries")
        assertEquals(jeongjaRoad.lat, from.lat, 0.01)
        assertEquals(jeongjaRoad.lng, from.lng, 0.01)
        val via = row1.viaPoint ?: error("경유지 백현동 좌표를 못 찾았다")
        assertEquals(baekhyeon.lat, via.lat, 0.01)
        assertEquals(baekhyeon.lng, via.lng, 0.01)
        // 도착지 장호원 → 이천시 장호원읍 (서수원 사업장 fuzzy 가 아니라)
        val to = row1.toPoint ?: error("도착지 장호원 좌표를 못 찾았다 — 물어본 글자: $queries")
        assertEquals("장호원은 이천시 장호원읍이어야 한다", janghowon.lat, to.lat, 0.01)
        assertEquals(janghowon.lng, to.lng, 0.01)
        val toSuwon = PlacePick.distanceKm(to.lat, to.lng, suwonJanghowonGogi.lat, suwonJanghowonGogi.lng)
        assertTrue("서수원 구운동 사업장 fuzzy 가 찍히면 안 된다 (수원에서 ${toSuwon}km)", toSuwon > 30.0)
        // ② 이천사동 → 설화고등학교
        assertEquals(icheonSadong.lat, row2.fromPoint!!.lat, 0.01)
        assertEquals(icheonSadong.lng, row2.fromPoint!!.lng, 0.01)
        assertEquals(asanSeolhwa.lat, row2.toPoint!!.lat, 0.01)
        assertEquals(asanSeolhwa.lng, row2.toPoint!!.lng, 0.01)
        // 거리 — 운행 약 119km · 공차 약 15km · 총 약 134km (81.1 / 46.2 / 127.4 가 아니다)
        assertTrue("운행 거리가 113~122km 여야 한다 (${report.paidKm}km)", report.paidKm in 113.0..122.0)
        assertTrue("공차 거리가 11~16km 여야 한다 (${report.emptyKm}km — 서수원으로 튀면 46km)", report.emptyKm in 11.0..16.0)
        assertTrue("총 거리가 126~137km 여야 한다 (${report.totalKm}km)", report.totalKm in 126.0..137.0)
        assertTrue(
            "행정 이름 꼴 질의(`장호원읍`)를 해야 한다 — 물어본 글자: $queries",
            queries.any { it.replace(" ", "") == "장호원읍" }
        )
    }

    @Test
    fun `주소가 다른 동네로 확인된 후보는 마지막 후보여도 그리지 않는다`() {
        // 기기 검색이 `장호원` 의 어떤 질의에도 서수원 사업장만 돌려주고, 역변환 주소가 구운동이라 확인되면
        // v1.1.36 은 pickedRejected 로 그 좌표를 그대로 썼다 — 이제는 그리지 않는다 (null)
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = jeongjaRoad,
            lookup = { _, _ -> listOf(suwonJanghowonGogi.lat to suwonJanghowonGogi.lng) },
            reverse = { lat, lng ->
                if (PlacePick.distanceKm(lat, lng, suwonJanghowonGogi.lat, suwonJanghowonGogi.lng) < 1.0) {
                    "장호원숯불갈비, 14, 구운동, 권선구, 수원시, 경기도"
                } else {
                    v1135Reverse(lat, lng)
                }
            },
            regionOf = { _, _ -> "성남시 분당구" }
        )
        assertNull("구운동 사업장 fuzzy 는 그리지 않는다", resolver.resolve("장호원"))
    }

    @Test
    fun `캐시에 남은 잘못된 장호원 좌표는 주소가 구운동이라 확인되면 버리고 장호원읍으로 다시 찾는다`() {
        // v1.1.35 에서 잘못 굳은 저장 콜밭 좌표(서수원)가 캐시에 들어간 상황
        val spots = mutableListOf(
            MySpot(id = 91, name = "장호원", lat = suwonJanghowonGogi.lat, lng = suwonJanghowonGogi.lng)
        )
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = spots,
            deviceFix = jeongjaRoad,
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight == "장호원읍" -> listOf(janghowon.lat to janghowon.lng)
                    tight.contains("장호원") -> listOf(suwonJanghowonGogi.lat to suwonJanghowonGogi.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> v1136Reverse(lat, lng) },
            regionOf = { lat, lng -> v1136Region(lat, lng) }
        )
        val stale = resolver.resolve("장호원")
        assertNotNull("처음에는 저장 콜밭 좌표를 돌려준다", stale)
        assertEquals(suwonJanghowonGogi.lat, stale!!.lat, 0.001)
        assertEquals(suwonJanghowonGogi.lng, stale.lng, 0.001)
        spots.clear()
        // 이제 주소 확인이 된다 — 캐시에 남은 구운동 좌표는 버리고 `장호원읍` 질의로 다시 찾는다 (Rule C)
        val fixed = resolver.resolve("장호원")
        assertNotNull("다시 찾은 좌표가 있어야 한다", fixed)
        assertEquals("장호원읍이어야 한다", janghowon.lat, fixed!!.lat, 0.01)
        assertEquals(janghowon.lng, fixed.lng, 0.01)
    }

    // ============================================================ v1.1.42 — 12/26 20:04 `정자동 → 역삼` 이 서울 도심으로
    // 실기기 제보(2026-12-27 02:43, `"분당정자시작이었는데"`): 12/26 하루 운행 리포트·동선 지도에서 ① `정자동 → 역삼`
    // (로지 · 20:04 · 40,000원 + 팁 12,500) 의 `1 정자동` 핀이 성남시 분당구 정자동이 아니라 **서울 도심**에 찍혔다.
    //  · `seen_calls` 에 v1.1.40 이전 원문
    //    `경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차`
    //    가 남아 있었고, callPlaceOf 가 그대로 지오코딩에 넘겼다.
    //  · `정자동백궁프라자1차지하1층` 은 동 이름이 앞에 박혀 있는데도 dongOf 가 빈 글자라 주소 확인이 UNKNOWN 으로 미뤄졌고,
    //    기기 Geocoder 가 돌려준 서울 도심 fuzzy 가 기준점(역삼)에 가깝다는 이유로 그대로 채택됐다.
    //  · 그리고 `remember(alias = "정자동")` 가 그 서울 좌표를 `정자동` 이름으로 캐시해 리포트가 서울에 그렸다.

    /** 기기 Geocoder 가 `정자동백궁프라자1차지하1층` 같은 긴 질의에 돌려준 서울 도심 fuzzy (역삼 북서쪽) */
    private val seoulWrong = GeoPoint(37.5400, 126.9750)

    /** 경기 성남시 분당구 정자동 — callspots.tsv `정자동먹자골목` (37.360356 / 127.113860) */
    private val bundangJeongja = GeoPoint(37.360356, 127.113860)

    /** 원문 `상세:` 주소가 가리키는 백궁프라자1차 일대 (분당 정자동) */
    private val baekgung = GeoPoint(37.3612, 127.1129)

    /** 역삼동 — ① 의 도착지. 그날 첫 GPS 로 기준점이 된다 */
    private val yeoksam = GeoPoint(37.5006, 127.0364)

    /** v1.1.42 reverse — 서울 도심은 동 이름이 없는 주소, 분당·역삼은 동 이름이 있는 주소 */
    private fun v1142Reverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, seoulWrong.lat, seoulWrong.lng) < 1.0 ->
            "대한민국 서울특별시 용산구 한강대로 405"
        PlacePick.distanceKm(lat, lng, baekgung.lat, baekgung.lng) < 1.0 ->
            "경기도 성남시 분당구 정자동 159-1 백궁프라자1차"
        PlacePick.distanceKm(lat, lng, bundangJeongja.lat, bundangJeongja.lng) < 1.0 ->
            "경기도 성남시 분당구 정자동 189-7"
        PlacePick.distanceKm(lat, lng, yeoksam.lat, yeoksam.lng) < 1.0 ->
            "서울특별시 강남구 역삼동 123"
        else -> null
    }

    /** 12/26 20:04 ① `정자동 → 역삼`. 장부에는 짧게 `정자동` / `역삼` 만, 도착지 GPS 는 역삼 */
    private fun jeongjaRide() = ride(
        id = 81L, minute = 0, from = "정자동", to = "역삼", gross = 40_000,
        toGps = yeoksam
    )

    @Test
    fun `정자동백궁프라자1차지하1층 만 있어도 서울 도심이 아니라 분당 정자동으로 찾는다`() {
        // 장부에는 `정자동` 만 있고 콜카드 원문이 v1.1.41 이후처럼 `정자동백궁프라자1차지하1층` 으로 정제돼 있는 경우
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = yeoksam,
            callPlaces = mapOf(
                81L to RideCallPlaces(
                    from = "정자동백궁프라자1차지하1층",
                    to = "서울 강남구 역삼동)역삼아이파크207동"
                )
            ),
            // 긴 건물 이름 질의에 기기 Geocoder 가 서울 도심 fuzzy 만 돌려준다
            lookup = { query, _ ->
                queries.add(query)
                listOf(seoulWrong.lat to seoulWrong.lng)
            },
            reverse = { lat, lng -> v1142Reverse(lat, lng) },
            regionOf = { _, _ -> "서울특별시 강남구" }
        )
        val one = jeongjaRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(one),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val from = report.rows[0].fromPoint ?: error("① 정자동 좌표를 못 찾았다 — 물어본 글자: $queries")
        val toBundang = PlacePick.distanceKm(from.lat, from.lng, bundangJeongja.lat, bundangJeongja.lng)
        assertTrue("분당 정자동이어야 한다 (분당 정자동에서 ${toBundang}km · ${from.lat}/${from.lng})", toBundang < 1.0)
        val toSeoul = PlacePick.distanceKm(from.lat, from.lng, seoulWrong.lat, seoulWrong.lng)
        assertTrue("서울 도심 fuzzy 가 채택되면 안 된다 (서울 도심에서 ${toSeoul}km)", toSeoul > 15.0)
        // `정자동` 이름으로 캐시된 좌표도 분당이어야 한다 — 예전에는 alias 로 서울 좌표가 캐시를 덮었다
        val byName = resolver.resolve("정자동") ?: error("정자동 이름으로 좌표를 못 찾았다")
        assertEquals(bundangJeongja.lat, byName.lat, 0.01)
        assertEquals(bundangJeongja.lng, byName.lng, 0.01)
    }

    @Test
    fun `과거 seen_calls 원문 경유 사슬과 상세 주소가 있어도 서울 도심이 아니라 분당 정자동으로 풀린다`() {
        // v1.1.40 이전에 저장된 원문이 그대로 남아 있는 경우 (실기기 12/26 20:04 콜 — ① 정자동 핀이 서울 도심에 찍혔다)
        val raw = "경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차"
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = yeoksam,
            callPlaces = mapOf(
                81L to RideCallPlaces(from = raw, to = "서울 강남구 역삼동)역삼아이파크207동")
            ),
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    // 원문에 붙어 있던 `상세:` 공식 주소 — 기기 Geocoder 가 분당 정자동으로 정확히 찾아 준다
                    tight.contains("성남시") && tight.contains("정자동") && tight.contains("159-1") ->
                        listOf(baekgung.lat to baekgung.lng)
                    // 그 밖의 긴 이름·경유 사슬 질의는 서울 도심 fuzzy
                    else -> listOf(seoulWrong.lat to seoulWrong.lng)
                }
            },
            reverse = { lat, lng -> v1142Reverse(lat, lng) },
            regionOf = { _, _ -> "서울특별시 강남구" }
        )
        val one = jeongjaRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 13),
            rides = listOf(one),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        // 1) 원문 통째가 아니라 다듬은 한 곳 이름으로 물어야 한다
        assertTrue(
            "`경유/`·`>` 사슬·`상세:`·`,` 꼬리를 정리한 `정자동백궁프라자1차지하1층` 으로 물어야 한다 — 물어본 글자: $queries",
            queries.any { it == "정자동백궁프라자1차지하1층" }
        )
        assertTrue(
            "원문 통째로는 묻지 않아야 한다 — 물어본 글자: $queries",
            queries.none { it.contains("경유/") || it.contains("이매동106-6") || it.contains("상세:") }
        )
        // 2) 긴 이름은 서울 도심 fuzzy 라 버리고, `상세:` 공식 주소로 찾은 분당 정자동에 찍힌다
        val from = report.rows[0].fromPoint ?: error("① 정자동 좌표를 못 찾았다 — 물어본 글자: $queries")
        assertEquals("상세 주소가 가리키는 분당 정자동 백궁프라자1차여야 한다", baekgung.lat, from.lat, 0.01)
        assertEquals(baekgung.lng, from.lng, 0.01)
        val toSeoul = PlacePick.distanceKm(from.lat, from.lng, seoulWrong.lat, seoulWrong.lng)
        assertTrue("서울 도심 fuzzy 가 채택되면 안 된다 (서울 도심에서 ${toSeoul}km)", toSeoul > 15.0)
        // 3) 장부의 짧은 지명 `정자동` 도 분당 정자동으로 풀려야 한다
        val byName = resolver.resolve("정자동") ?: error("정자동 이름으로 좌표를 못 찾았다")
        assertTrue(
            "정자동 이름도 분당 정자동이어야 한다 (${byName.lat}/${byName.lng})",
            PlacePick.distanceKm(byName.lat, byName.lng, bundangJeongja.lat, bundangJeongja.lng) < 1.0
        )
        // 4) 도착지 역삼은 그대로
        val to = report.rows[0].toPoint ?: error("역삼 좌표를 못 찾았다")
        assertTrue(
            "도착지 역삼은 서울 강남 역삼동 그대로여야 한다",
            PlacePick.distanceKm(to.lat, to.lng, yeoksam.lat, yeoksam.lng) < 1.0
        )
    }

    @Test
    fun `과거 원문의 상세 주소도 못 찾아도 동네 이름 정자동의 내장 콜밭으로 떨어진다`() {
        // 기기 Geocoder 가 어떤 질의에든 서울 도심 fuzzy 만 돌려주는 상황 — 그래도 `정자동` 은 내장 콜밭으로 분당
        val raw = "경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차"
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = yeoksam,
            callPlaces = mapOf(
                81L to RideCallPlaces(from = raw, to = "서울 강남구 역삼동)역삼아이파크207동")
            ),
            lookup = { _, _ -> listOf(seoulWrong.lat to seoulWrong.lng) },
            reverse = { lat, lng -> v1142Reverse(lat, lng) },
            regionOf = { _, _ -> "서울특별시 강남구" }
        )
        val one = jeongjaRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val from = resolver.coordsOf(one, DayReportCalc.Slot.FROM) ?: error("① 정자동 좌표를 못 찾았다")
        val toBundang = PlacePick.distanceKm(from.lat, from.lng, bundangJeongja.lat, bundangJeongja.lng)
        assertTrue("내장 콜밭 `정자동먹자골목`(분당 정자동)이어야 한다 (${toBundang}km)", toBundang < 1.0)
        val toSeoul = PlacePick.distanceKm(from.lat, from.lng, seoulWrong.lat, seoulWrong.lng)
        assertTrue("서울 도심 fuzzy 가 채택되면 안 된다 (서울 도심에서 ${toSeoul}km)", toSeoul > 15.0)
    }

    @Test
    fun `정자동백궁프라자1차지하1층 - 주소가 다른 동네로 읽히면 그 후보를 버리고 정자동으로 간다`() {
        // 역변환이 동 이름이 있는 **딴 동네**( 서울 용산동 )를 돌려주는 경우 — UNKNOWN 이 아니라 REJECTED 로 걸러야 한다
        val 용산동 = GeoPoint(37.5300, 126.9800)
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = yeoksam,
            lookup = { _, _ -> listOf(용산동.lat to 용산동.lng) },
            reverse = { lat, lng ->
                if (PlacePick.distanceKm(lat, lng, 용산동.lat, 용산동.lng) < 1.0) "서울특별시 용산구 용산동3가 1"
                else v1142Reverse(lat, lng)
            },
            regionOf = { _, _ -> "서울특별시 용산구" }
        )
        val point = resolver.resolve("정자동백궁프라자1차지하1층") ?: error("좌표를 못 찾았다")
        val toBundang = PlacePick.distanceKm(point.lat, point.lng, bundangJeongja.lat, bundangJeongja.lng)
        assertTrue("분당 정자동이어야 한다 (${toBundang}km · ${point.lat}/${point.lng})", toBundang < 1.0)
        val toYongsan = PlacePick.distanceKm(point.lat, point.lng, 용산동.lat, 용산동.lng)
        assertTrue("용산동 후보는 버려야 한다 (용산동에서 ${toYongsan}km)", toYongsan > 15.0)
    }

    @Test
    fun `지명 규칙 버전이 바뀌면 저장된 동선 리포트 캐시를 한 번 비운다`() {
        val day = LocalDate.of(2026, 12, 21)
        val report = DayReportCalc.build(
            day = day,
            rides = emptyList(),
            cutoffHour = 12,
            coordsOf = { _, _ -> null },
            pointOf = { null }
        )
        RouteMapStore.put(day, report)
        assertNotNull("방금 만든 리포트는 저장돼 있다", RouteMapStore.get(day))
        val settings = AppSettings.get(context)
        settings.geocodeCacheVersion = 0   // 예전 버전에서 올라온 기기
        ReportPlaceResolver.invalidateStaleCaches(context)
        assertNull("규칙 버전이 바뀌면 예전 규칙 리포트 캐시는 버린다", RouteMapStore.get(day))
        assertEquals(ReportPlaceResolver.GEOCODE_CACHE_VERSION, settings.geocodeCacheVersion)
        // 같은 버전에서는 이미 만든 리포트를 그대로 쓴다
        RouteMapStore.put(day, report)
        ReportPlaceResolver.invalidateStaleCaches(context)
        assertNotNull(RouteMapStore.get(day))
    }

    // ============================================================ v1.1.43 — 12/26 6콜 뒤쪽 도착지가 사라지고 `공차 71.2km`
    // 실기기 제보(2026-12-27 04:12, `attachments/2026-12-27/55075`): v1.1.42 덮어 설치 뒤 12/26 동선 지도가
    // `콜 6건 · 운행 39.1km · 공차 71.2km · 총 110.3km`. ① 정자동은 분당으로 갔는데 ③~⑥번 도착지가 통째로 사라졌다.
    //  · 출발지(쌍령동·길동·금촌동·문산읍)는 콜카드 GPS 로 바로 풀리고, GPS 가 없는 도착지(명일동·파주읍·법원읍…)는
    //    지오코딩을 타는데 v1.1.42 의 동 이름 확인·`상세:` 폴백이 앞쪽 콜에서 조회를 늘려 6초 예산이 먼저 바닥났다.
    //  · 예산에 막혀 시도조차 못 한 `null` 을 `remember(key, null)` 로 캐시에 확정했다.
    //  · 역변환 4초 예산이 바닥나면 checkCandidate 가 UNKNOWN 을 돌려주고 strictTown 이 그 정상 후보까지 REJECTED 로 버렸다.

    /** 12/26 콜의 각 자리 (동선 지도 핀 기준) */
    private val ssangnyeong = GeoPoint(37.4090, 127.2570)   // 경기 광주시 쌍령동
    private val myeongil = GeoPoint(37.5510, 127.1450)      // 서울 강동구 명일동
    private val gildong = GeoPoint(37.5380, 127.1400)       // 서울 강동구 길동
    private val pajuEup = GeoPoint(37.832530, 126.817290)   // 경기 파주시 파주읍
    private val geumchon = GeoPoint(37.7600, 126.7800)      // 경기 파주시 금촌동
    private val beobwon = GeoPoint(37.8830, 126.8770)       // 경기 파주시 법원읍
    private val munsan = GeoPoint(37.8550, 126.7850)        // 경기 파주시 문산읍
    private val ilsan = GeoPoint(37.6580, 126.7700)         // 경기 고양시 일산동 (6번째 콜 도착지)

    private fun v1143Reverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, seoulWrong.lat, seoulWrong.lng) < 1.0 ->
            "대한민국 서울특별시 용산구 한강대로 405"
        PlacePick.distanceKm(lat, lng, baekgung.lat, baekgung.lng) < 1.0 ->
            "경기도 성남시 분당구 정자동 159-1 백궁프라자1차"
        PlacePick.distanceKm(lat, lng, yeoksam.lat, yeoksam.lng) < 1.5 -> "서울특별시 강남구 역삼동 123"
        PlacePick.distanceKm(lat, lng, ssangnyeong.lat, ssangnyeong.lng) < 1.5 -> "경기도 광주시 쌍령동 1"
        PlacePick.distanceKm(lat, lng, myeongil.lat, myeongil.lng) < 1.5 -> "서울특별시 강동구 명일동 1"
        PlacePick.distanceKm(lat, lng, gildong.lat, gildong.lng) < 1.5 -> "서울특별시 강동구 길동 1"
        PlacePick.distanceKm(lat, lng, pajuEup.lat, pajuEup.lng) < 1.5 -> "경기도 파주시 파주읍 파주리 1"
        PlacePick.distanceKm(lat, lng, geumchon.lat, geumchon.lng) < 1.5 -> "경기도 파주시 금촌동 1"
        PlacePick.distanceKm(lat, lng, beobwon.lat, beobwon.lng) < 1.5 -> "경기도 파주시 법원읍 1"
        PlacePick.distanceKm(lat, lng, munsan.lat, munsan.lng) < 1.5 -> "경기도 파주시 문산읍 1"
        PlacePick.distanceKm(lat, lng, ilsan.lat, ilsan.lng) < 1.5 -> "경기도 고양시 일산동구 일산동 1"
        else -> null
    }

    private fun v1143Region(lat: Double, lng: Double): String = when {
        PlacePick.distanceKm(lat, lng, yeoksam.lat, yeoksam.lng) < 5.0 -> "서울특별시 강남구"
        PlacePick.distanceKm(lat, lng, gildong.lat, gildong.lng) < 5.0 -> "서울특별시 강동구"
        PlacePick.distanceKm(lat, lng, ssangnyeong.lat, ssangnyeong.lng) < 5.0 -> "광주시"
        PlacePick.distanceKm(lat, lng, baekgung.lat, baekgung.lng) < 5.0 -> "성남시 분당구"
        PlacePick.distanceKm(lat, lng, geumchon.lat, geumchon.lng) < 10.0 -> "파주시"
        PlacePick.distanceKm(lat, lng, munsan.lat, munsan.lng) < 10.0 -> "파주시"
        PlacePick.distanceKm(lat, lng, beobwon.lat, beobwon.lng) < 5.0 -> "파주시"
        PlacePick.distanceKm(lat, lng, pajuEup.lat, pajuEup.lng) < 5.0 -> "파주시"
        PlacePick.distanceKm(lat, lng, ilsan.lat, ilsan.lng) < 5.0 -> "고양시 일산동구"
        else -> "서울특별시"
    }

    @Test
    fun `12월 26일 6콜 - 지오코딩이 6초 넘게 느려도 뒤쪽 도착지까지 모두 채워지고 공차로 오인되지 않는다`() {
        // 가짜 시계 — lookup·reverse·regionOf 한 번에 350ms 씩 흐른다 (옛 6초 예산이면 뒤쪽 콜이 끊긴다)
        var now = 0L
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = ilsan,
            callPlaces = mapOf(
                101L to RideCallPlaces(
                    from = "경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차",
                    to = "서울 강남구 역삼동)역삼아이파크207동"
                )
            ),
            lookup = { query, _ ->
                now += 350
                val tight = query.replace(" ", "")
                when {
                    // 긴 건물 이름은 기기 Geocoder 가 서울 도심 fuzzy 를 돌려준다 (v1.1.42 에서 고친 것)
                    tight.contains("백궁") -> listOf(seoulWrong.lat to seoulWrong.lng)
                    tight.contains("성남시") && tight.contains("정자동") && tight.contains("159-1") ->
                        listOf(baekgung.lat to baekgung.lng)
                    tight.contains("역삼") -> listOf(yeoksam.lat to yeoksam.lng)
                    tight.contains("쌍령") -> listOf(ssangnyeong.lat to ssangnyeong.lng)
                    tight.contains("명일") -> listOf(myeongil.lat to myeongil.lng)
                    tight.contains("길동") -> listOf(gildong.lat to gildong.lng)
                    tight.contains("파주읍") || tight == "파주" -> listOf(pajuEup.lat to pajuEup.lng)
                    tight.contains("금촌") -> listOf(geumchon.lat to geumchon.lng)
                    tight.contains("법원") -> listOf(beobwon.lat to beobwon.lng)
                    tight.contains("문산") -> listOf(munsan.lat to munsan.lng)
                    tight.contains("일산") -> listOf(ilsan.lat to ilsan.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng ->
                now += 350
                v1143Reverse(lat, lng)
            },
            regionOf = { lat, lng ->
                now += 350
                v1143Region(lat, lng)
            },
            clock = { now }
        )
        val rides = listOf(
            ride(101L, 0, from = "정자동", to = "역삼", gross = 40_000, toGps = yeoksam),
            // ② 역삼동 — 티맵 콜이라 배차 순간 GPS 가 있다 (콜밭 `용인 역삼동주민센터` 가 가로채지 않도록도)
            ride(102L, 40, from = "역삼동", to = "쌍령동", gross = 55_000, fromGps = yeoksam),
            ride(103L, 80, from = "쌍령동", to = "명일동", gross = 43_000),
            ride(104L, 140, from = "길동", to = "파주읍", gross = 83_000, fromGps = gildong),
            ride(105L, 250, from = "금촌동", to = "법원읍", gross = 40_000, fromGps = geumchon),
            ride(106L, 310, from = "문산읍", to = "일산동", gross = 45_000, fromGps = munsan)
        )
        resolver.prime(rides, cutoffHour = 12)
        assertTrue(
            "이 시나리오는 옛 6초 예산을 넘겨야 의미가 있다 — 흐른 시간 ${now}ms",
            now >= 6_000L
        )

        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 26),
            rides = rides,
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        assertEquals(6, report.rows.size)
        report.rows.forEachIndexed { i, row ->
            assertNotNull("${i + 1}번 콜(${row.from})의 출발지 좌표가 없다", row.fromPoint)
            assertNotNull("${i + 1}번 콜(${row.from} → ${row.to})의 도착지 좌표가 없다", row.toPoint)
            assertTrue("${i + 1}번 콜의 운행 거리가 잡혀야 한다 (${row.paidKm}km)", row.paidKm > 10.0)
        }
        // 뒤쪽 도착지들이 실제 자리에 찍혔는지 — 하나라도 null 이면 핀·유료 실선이 사라진다
        val to1 = report.rows[1].toPoint!!   // 쌍령동
        val to2 = report.rows[2].toPoint!!   // 명일동
        val to3 = report.rows[3].toPoint!!   // 파주읍
        val to4 = report.rows[4].toPoint!!   // 법원읍
        val to5 = report.rows[5].toPoint!!   // 일산동
        assertTrue("② 도착지 쌍령동", PlacePick.distanceKm(to1.lat, to1.lng, ssangnyeong.lat, ssangnyeong.lng) < 1.5)
        assertTrue("③ 도착지 명일동", PlacePick.distanceKm(to2.lat, to2.lng, myeongil.lat, myeongil.lng) < 1.5)
        assertTrue("④ 도착지 파주읍", PlacePick.distanceKm(to3.lat, to3.lng, pajuEup.lat, pajuEup.lng) < 1.5)
        assertTrue("⑤ 도착지 법원읍", PlacePick.distanceKm(to4.lat, to4.lng, beobwon.lat, beobwon.lng) < 1.5)
        assertTrue("⑥ 도착지 일산동", PlacePick.distanceKm(to5.lat, to5.lng, ilsan.lat, ilsan.lng) < 1.5)
        // 운행 합계 — 뒤쪽 도착지가 빠지면 39.1km 에서 끊긴다
        assertTrue("운행 거리가 6콜 모두 합친 값이어야 한다 (${report.paidKm}km)", report.paidKm > 120.0)
        // 공차는 '직전 콜 도착지 → 이 콜 출발지' 로만 잰다 — 출발지→다음 출발지가 아니다
        assertEquals("② 도착(쌍령동) → ③ 출발(쌍령동) 은 같은 자리", 0.0, report.rows[2].emptyKm, 0.05)
        val emptyMyeongilToGildong = PlacePick.distanceKm(myeongil.lat, myeongil.lng, gildong.lat, gildong.lng)
        assertEquals(
            "③ 도착(명일동) → ④ 출발(길동) 공차",
            emptyMyeongilToGildong, report.rows[3].emptyKm, 0.5
        )
        assertTrue(
            "공차 합계가 71.2km 처럼 부풀면 안 된다 (${report.emptyKm}km)",
            report.emptyKm < 30.0
        )
    }

    @Test
    fun `지오코딩 예산에 막혀 못 찾은 null 은 캐시에 확정하지 않는다`() {
        var now = 0L
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            geocodeBudgetMillis = 1_000L,
            deviceFix = yeoksam,
            lookup = { query, _ ->
                now += 600L
                when {
                    query.contains("쌍령") -> listOf(ssangnyeong.lat to ssangnyeong.lng)
                    query.contains("명일") -> listOf(myeongil.lat to myeongil.lng)
                    query.contains("법원") -> listOf(beobwon.lat to beobwon.lng)
                    query.contains("금촌") -> listOf(geumchon.lat to geumchon.lng)
                    else -> emptyList()
                }
            },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> null },
            clock = { now }
        )
        // 첫 지명 — 예산 안에서 찾는다 (600ms)
        assertNotNull(resolver.resolve("쌍령동"))
        assertTrue(resolver.isCachedForTest("쌍령동"))
        // 둘째 지명 — 찾기는 하지만 이 조회로 예산을 다 쓴다 (600ms + 600ms ≥ 1,000ms)
        assertNotNull(resolver.resolve("명일동"))
        // 셋째 지명 — 예산이 바닥나 시도조차 못 하므로 null 이지만 "없는 지명"으로 캐시에 박지 않는다
        assertNull("흐른 시간 ${now}ms — 셋째 지명은 예산 밖이어야 한다", resolver.resolve("법원읍"))
        assertFalse("예산에 막혀 못 찾은 실패를 캐시에 박으면 안 된다", resolver.isCachedForTest("법원읍"))
        // prime(resolveFor) 길도 같다 — 출발지·도착지 모두 실패를 확정하지 않는다
        val one = ride(201L, 0, from = "법원읍", to = "금촌동", gross = 40_000)
        resolver.prime(listOf(one), cutoffHour = 12)
        assertFalse("prime 출발지 실패도 캐시에 박지 않는다", resolver.isCachedForTest("법원읍"))
        assertFalse("prime 도착지 실패도 캐시에 박지 않는다", resolver.isCachedForTest("금촌동"))

        // 반대로 실제로 찾아 봤는데 없었던 지명은 예전처럼 기억해 다시 묻지 않는다
        var misses = 0
        val fresh = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = yeoksam,
            lookup = { _, _ -> misses++; emptyList() },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> null }
        )
        assertNull(fresh.resolve("없는지명테스트동"))
        assertTrue("실제로 찾아 봤는데 없었던 지명은 기억한다", fresh.isCachedForTest("없는지명테스트동"))
        val before = misses
        assertNull(fresh.resolve("없는지명테스트동"))
        assertEquals("캐시된 실패는 다시 묻지 않는다", before, misses)
    }

    @Test
    fun `역변환 예산이 바닥나도 동 이름이 박힌 긴 지명의 정상 후보를 버리지 않는다`() {
        // v1.1.42 는 역변환 예산이 바닥나면 checkCandidate 가 UNKNOWN 을 돌려 strictTown 이 REJECTED 로 바꿨다 —
        // 이제는 PlaceCheck.UNAVAILABLE 로 따로 표시해 "읽지 못했다"와 "다른 동네"를 가른다.
        var now = 0L
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = seoulWrong,
            lookup = { query, _ ->
                if (query.trim() == "명일동106-6") {
                    // 기준점(서울 도심)에 가까운 엉뚱한 후보를 먼저, 진짜 명일동을 뒤에
                    listOf(seoulWrong.lat to seoulWrong.lng, myeongil.lat to myeongil.lng)
                } else {
                    emptyList()
                }
            },
            reverse = { lat, lng ->
                now += 400   // 역변환 한 번이 예산(300ms)을 넘겨 버린다
                v1143Reverse(lat, lng)
            },
            regionOf = { _, _ ->
                now += 400
                null
            },
            addressBudgetMillis = 300L,
            clock = { now }
        )
        val point = resolver.resolve("명일동106-6") ?: error("정상 후보 명일동을 버리면 안 된다")
        val toRight = PlacePick.distanceKm(point.lat, point.lng, myeongil.lat, myeongil.lng)
        assertTrue("명일동이어야 한다 (${toRight}km · ${point.lat}/${point.lng})", toRight < 1.5)
        val toWrong = PlacePick.distanceKm(point.lat, point.lng, seoulWrong.lat, seoulWrong.lng)
        assertTrue("서울 도심 fuzzy 가 찍히면 안 된다 (${toWrong}km)", toWrong > 15.0)
    }

    @Test
    fun `v1_1_43 - 지오코딩 예산은 25초 이상, 캐시 버전은 올리지 않는다`() {
        assertTrue(ReportPlaceResolver.GEOCODE_BUDGET_MILLIS >= 25_000L)
        assertTrue(ReportPlaceResolver.ADDRESS_BUDGET_MILLIS >= 10_000L)
        // v1.1.50 — 주소에 적힌 시·군·구 단서로 후보를 가리는 규칙이 바뀌어 버전을 올렸다 (3 → 4)
        // v1.1.51 — 붙여 쓴 시·군·구 접두어(`광주고산동…`)도 단서로 꺼내 `광주 고산동` 질의로 찾는다 (4 → 5)
        // v1.1.52 — 시·군·구 단서가 있는 이름은 역변환 예산 소진(UNAVAILABLE)을 통과시키지 않고,
        //  `광주`(광역시와 겹치는 시)는 도를 붙인 `경기 광주시 고산동` 질의도 함께 묻는다 (5 → 6)
        // v1.1.53 — 지오코딩 앞에 전국 법정동 좌표표(towns.tsv)를 먼저 보는 규칙이 바뀌었다 (6 → 7)
        // v1.1.58 — 도로명 앞 시·군 접두어(`광주탄벌길` → `광주` + `탄벌길`)를 떼어 주소와 견주고 시·군 질의·내장표 조회를 붙였다 (7 → 8)
        assertEquals("시·군·구 단서 규칙(v1.1.50~52)·내장 좌표표(v1.1.53)·도로명 접두어(v1.1.58)로 버전을 올렸다", 8, ReportPlaceResolver.GEOCODE_CACHE_VERSION)
    }

    // ============================================================ v1.1.50 — `창곡동 → 다산동` 서울 중구 오매칭
    // 실기기 제보(2026-12-29 04:34, `55559`): 하루 운행 리포트 ⑥ `창곡동 → 다산동`(카카오T · 02:18 ·
    // 14.6km · 44,000원) 이 **남양주시 다산동**이 아니라 **서울 중구 다산동** 쪽에 찍혔다.
    // 사용자: `"창곡에서다산이 남양주다"` · `"주소도있었는데"` · `"주소있는건주소로매치안돼?"`.
    // `다산동` 은 경기 남양주시(다산신도시)와 서울 중구에 둘 다 있고, 콜카드 주소의 `경기 남양주시` 를
    // 보지 않고 동 이름만 견줘 서울 후보를 통과시켰다.

    /** 경기 남양주시 다산동 4152-1 — callspots.tsv `다산동 셔틀` (37.605791 / 127.156949) */
    private val namyangjuDasan = GeoPoint(37.605791, 127.156949)

    /** 서울 중구 다산동 — 동 이름만 같은 다른 동네 (숙대입구·용산 쪽) */
    private val seoulJungguDasan = GeoPoint(37.5540, 127.0080)

    /** 성남 수정구 창곡동(위례) — ⑥ 의 출발지, 주소 대신 배차 때 저장된 GPS */
    private val changgok = GeoPoint(37.4640, 127.1460)

    /** ⑥ `창곡동 → 다산동` 카카오T 44,000원 — 장부에는 짧게, 콜카드 원문에는 `경기 남양주시` 주소가 있었다 */
    private fun dasanRide(rawTo: String? = "경기 남양주시 다산동 4152-1") = ride(
        id = 66L, minute = 138, from = "창곡동", to = "다산동", gross = 44_000,
        fromGps = changgok
    )

    private fun dasanReverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, seoulJungguDasan.lat, seoulJungguDasan.lng) < 2.0 ->
            "서울특별시 중구 다산동 100"
        PlacePick.distanceKm(lat, lng, namyangjuDasan.lat, namyangjuDasan.lng) < 2.0 ->
            "경기도 남양주시 다산동 4152-1"
        PlacePick.distanceKm(lat, lng, changgok.lat, changgok.lng) < 2.0 ->
            "경기도 성남시 수정구 창곡동 123"
        else -> null
    }

    @Test
    fun `v1_1_50 - 창곡동에서 다산동은 콜카드 원문의 경기 남양주시 주소로 찾아 남양주 다산동에 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = changgok,
            callPlaces = mapOf(
                66L to RideCallPlaces(from = "경기 성남시 수정구 창곡동", to = "경기 남양주시 다산동 4152-1")
            ),
            // 기기 Geocoder 처럼 `다산동` 이 들어간 질의에는 서울과 남양주 후보를 함께 돌려준다 (서울이 먼저)
            lookup = { query, _ ->
                queries.add(query)
                if (query.contains("다산")) {
                    listOf(seoulJungguDasan.lat to seoulJungguDasan.lng, namyangjuDasan.lat to namyangjuDasan.lng)
                } else emptyList()
            },
            reverse = { lat, lng -> dasanReverse(lat, lng) },
            regionOf = { _, _ -> "성남시 수정구" }
        )
        val one = dasanRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("⑥ 다산동 좌표를 못 찾았다 — 물어본 글자: $queries")
        val toNamyangju = PlacePick.distanceKm(to.lat, to.lng, namyangjuDasan.lat, namyangjuDasan.lng)
        val toSeoul = PlacePick.distanceKm(to.lat, to.lng, seoulJungguDasan.lat, seoulJungguDasan.lng)
        assertTrue("남양주 다산동이어야 한다 (남양주까지 ${toNamyangju}km · 서울까지 ${toSeoul}km · ${to.lat}/${to.lng})", toNamyangju < 1.0)
        assertTrue("서울 중구 다산동이 채택되면 안 된다", toSeoul > 10.0)
        // 주소의 `남양주시` 를 버리고 `다산동` 만으로 묻지 않는다
        assertTrue("콜카드 원문 주소에 남양주가 들어간 질의여야 한다 — $queries", queries.any { it.contains("남양주") })
        // 출발지 창곡동은 저장 GPS 그대로
        val from = resolver.coordsOf(one, DayReportCalc.Slot.FROM)!!
        assertEquals(changgok.lat, from.lat, 0.001)
    }

    @Test
    fun `v1_1_50 - 주소 꼴 이름 경기 남양주시 다산동 은 서울 중구 후보를 걸러 남양주 다산동으로 찍힌다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = changgok,
            // 기기 Geocoder 가 서울 중구 후보를 먼저 돌려준다
            lookup = { _, _ -> listOf(seoulJungguDasan.lat to seoulJungguDasan.lng, namyangjuDasan.lat to namyangjuDasan.lng) },
            reverse = { lat, lng -> dasanReverse(lat, lng) },
            regionOf = { _, _ -> "성남시 수정구" }
        )
        val point = resolver.resolve("경기 남양주시 다산동 4152-1") ?: error("다산동 좌표를 못 찾았다")
        val toNamyangju = PlacePick.distanceKm(point.lat, point.lng, namyangjuDasan.lat, namyangjuDasan.lng)
        val toSeoul = PlacePick.distanceKm(point.lat, point.lng, seoulJungguDasan.lat, seoulJungguDasan.lng)
        assertTrue("남양주 다산동이어야 한다 (남양주 ${toNamyangju}km · 서울 ${toSeoul}km)", toNamyangju < 1.0)
    }

    @Test
    fun `v1_1_50 - 지오코더가 서울 중구 다산동만 돌려줘도 주소 확인으로 버리고 남양주 다산동으로 떨어진다`() {
        // 기기 Geocoder 가 `경기 남양주시 다산동 …` 질의에도 서울 중구 다산동만 돌려주는 상황
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = changgok,
            callPlaces = mapOf(
                66L to RideCallPlaces(from = "경기 성남시 수정구 창곡동", to = "경기 남양주시 다산동 4152-1")
            ),
            lookup = { query, _ ->
                if (query.contains("다산")) listOf(seoulJungguDasan.lat to seoulJungguDasan.lng) else emptyList()
            },
            reverse = { lat, lng -> dasanReverse(lat, lng) },
            regionOf = { _, _ -> "성남시 수정구" }
        )
        val one = dasanRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("⑥ 다산동 좌표를 못 찾았다")
        val toNamyangju = PlacePick.distanceKm(to.lat, to.lng, namyangjuDasan.lat, namyangjuDasan.lng)
        val toSeoul = PlacePick.distanceKm(to.lat, to.lng, seoulJungguDasan.lat, seoulJungguDasan.lng)
        assertTrue("서울 중구 다산동은 버리고 남양주 다산동으로 가야 한다 (남양주 ${toNamyangju}km · 서울 ${toSeoul}km)", toNamyangju < 4.0 && toSeoul > 10.0)
    }

    // ============================================================ v1.1.51 — `용인구갈동 → 고산동` 의정부 고산동 오매칭
    // 실기기 제보(2026-12-29 05:19, `55566`): ③ `용인구갈동 → 고산동`(콜마너 · 23:25 · 48.3km · 50,000원)이
    //  경기도 광주시 고산동이 아니라 **의정부시 고산동(고산지구)** 으로 찍혔다. 사용자: `"고산동도주소가있잖아"` · `"광주고산동인데"`.
    //  콜마너 `고객정보` 원문은 `[회사]용인구갈동.기흥ICT밸리A동||` · `광주고산동.오포자이디오브4블록405동|` —
    //  시·군 `광주` 가 띄어쓰기·`시` 없이 동 이름에 붙어 있고 끝에 `|` 가 남았다.

    /** 용인시 기흥구 구갈동 — callspots.tsv `구갈공원사거리` (37.280765 / 127.113735), ③ 의 출발지 GPS */
    private val gugalGps = GeoPoint(37.280765, 127.113735)

    /** 경기도 광주시 고산동 — 오포자이디오브4단지 (37.3728 / 127.2224) */
    private val gwangjuGosan = GeoPoint(37.3728, 127.2224)

    /** 경기도 의정부시 고산동(고산지구) — 동 이름만 같은 다른 동네 (37.7316 / 127.1082) */
    private val uijeongbuGosan = GeoPoint(37.7316, 127.1082)

    /** ③ `용인구갈동 → 고산동` 콜마너 50,000원 — 장부에는 짧게, 콜카드 원문에는 붙여 쓴 주소가 있었다 */
    private fun gosanRide() = ride(
        id = 67L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
        fromGps = gugalGps
    )

    private fun gosanReverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, gwangjuGosan.lat, gwangjuGosan.lng) < 2.0 ->
            "경기도 광주시 고산동 705"
        PlacePick.distanceKm(lat, lng, uijeongbuGosan.lat, uijeongbuGosan.lng) < 2.0 ->
            "경기도 의정부시 고산동 987-5"
        PlacePick.distanceKm(lat, lng, gugalGps.lat, gugalGps.lng) < 2.0 ->
            "경기도 용인시 기흥구 구갈동 280"
        else -> null
    }

    @Test
    fun `v1_1_51 - 용인구갈동에서 고산동은 광주 고산동 질의로 찾아 경기 광주시 고산동에 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = gugalGps,
            callPlaces = mapOf(
                67L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            // 실기기 기기 Geocoder 재현 — 원문 `광주고산동…` 질의에는 의정부 고산동만 돌려준다.
            //  `광주 고산동` 처럼 시·군을 띄어 물으면 광주 고산동을 돌려준다
            lookup = { query, _ ->
                queries.add(query)
                when {
                    query.contains("광주 고산동") || query.contains("광주시 고산동") ->
                        listOf(gwangjuGosan.lat to gwangjuGosan.lng)
                    query.contains("고산동") ->
                        listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                    query.contains("구갈동") ->
                        listOf(gugalGps.lat to gugalGps.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val one = gosanRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("③ 고산동 좌표를 못 찾았다 — 물어본 글자: $queries")
        val toGwangju = PlacePick.distanceKm(to.lat, to.lng, gwangjuGosan.lat, gwangjuGosan.lng)
        val toUijeongbu = PlacePick.distanceKm(to.lat, to.lng, uijeongbuGosan.lat, uijeongbuGosan.lng)
        assertTrue("경기도 광주시 고산동이어야 한다 (광주까지 ${toGwangju}km · 의정부까지 ${toUijeongbu}km · ${to.lat}/${to.lng})", toGwangju < 1.0)
        assertTrue("의정부시 고산동이 채택되면 안 된다", toUijeongbu > 20.0)
        // 붙여 쓴 주소에서 꺼낸 `광주` 로 시·군을 붙여 다시 물어야 한다
        assertTrue("`광주 고산동` 질의가 있어야 한다 — $queries", queries.any { it == "광주 고산동" })
        // 출발지 구갈동은 저장 GPS 그대로
        val from = resolver.coordsOf(one, DayReportCalc.Slot.FROM)!!
        assertEquals(gugalGps.lat, from.lat, 0.001)
        assertTrue("구갈동 영어 GPS 가 버려지면 안 된다", PlacePick.distanceKm(from.lat, from.lng, gugalGps.lat, gugalGps.lng) < 1.0)
    }

    @Test
    fun `v1_1_51 - 붙여 쓴 주소 꼴 이름 광주고산동 은 의정부 후보를 버리고 광주 고산동으로 찍힌다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = gugalGps,
            lookup = { query, _ ->
                when {
                    query.contains("광주 고산동") || query.contains("광주시 고산동") ->
                        listOf(gwangjuGosan.lat to gwangjuGosan.lng)
                    query.contains("고산동") ->
                        listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                    query.contains("구갈동") ->
                        listOf(gugalGps.lat to gugalGps.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val point = resolver.resolve("광주고산동.오포자이디오브4블록405동|") ?: error("고산동 좌표를 못 찾았다")
        val toGwangju = PlacePick.distanceKm(point.lat, point.lng, gwangjuGosan.lat, gwangjuGosan.lng)
        assertTrue("광주 고산동이어야 한다 (광주 ${toGwangju}km · ${point.lat}/${point.lng})", toGwangju < 1.0)
    }

    @Test
    fun `v1_1_51 - 광주 고산동 질의마저 없으면 의정부 고산동을 지어내지 않는다`() {
        // 붙여 쓴 주소에 `광주` 단서가 있는데 시·군을 붙여 찾지 못했으면 동 이름만으로(의정부) 떨어지지 않는다
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = gugalGps,
            callPlaces = mapOf(
                67L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            lookup = { query, _ ->
                // `광주 고산동` 질의에는 아무것도 못 찾고 원문·동 이름 질의에는 의정부만 돌려준다
                if (query.contains("고산동") && !query.contains("광주 고산동") && !query.contains("광주시 고산동")) {
                    listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                } else if (query.contains("구갈동")) {
                    listOf(gugalGps.lat to gugalGps.lng)
                } else emptyList()
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val one = gosanRide()
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO)
        assertTrue(
            "의정부 고산동으로 찍히면 안 된다 (${to?.lat}/${to?.lng})",
            to == null || PlacePick.distanceKm(to.lat, to.lng, uijeongbuGosan.lat, uijeongbuGosan.lng) > 20.0
        )
    }

    @Test
    fun `v1_1_51 - 내장 콜밭의 모든 시·군·구 뿌리가 붙여 쓴 접두어 집합에 들어 있다`() {
        fun stemsOf(text: String): List<String> = text.split(Regex("\\s+")).mapNotNull { tok ->
            val cut = when {
                tok.endsWith("특별자치시") || tok.endsWith("특별자치도") -> tok.dropLast(5)
                tok.endsWith("특별시") || tok.endsWith("광역시") -> tok.dropLast(3)
                tok.endsWith("시") || tok.endsWith("군") || tok.endsWith("구") || tok.endsWith("도") -> tok.dropLast(1)
                else -> null
            } ?: return@mapNotNull null
            cut.takeIf { it.length in 2..4 && it.all { c -> c in '가'..'힣' } && !it.endsWith("동") && !it.endsWith("읍") && !it.endsWith("면") }
        }
        val stems = LinkedHashSet<String>()
        CallSpots.all(context).forEach { spot ->
            stems.addAll(stemsOf(spot.city))
            stems.addAll(stemsOf(spot.area))
        }
        val missing = stems.filter { it !in PlacePick.AREA_STEMS }
        assertTrue("붙여 쓴 접두어 집합에 빠진 시·군·구 뿌리: $missing", missing.isEmpty())
        listOf("광주", "용인", "남양주", "의정부", "성남", "수원", "화성", "고양", "구리").forEach {
            assertTrue("$it 이 붙여 쓴 접두어 집합에 없다", it in PlacePick.AREA_STEMS)
        }
    }

    // ============================================================ v1.1.51 — GPS 우선
    // 사용자 승인(2026-12-29 05:49): `"그래그럼gps우선으로하자"`. 운행 시작·첫 완료 때 저장한 GPS 가 있으면
    //  지명을 지오코딩하지 않고 그 좌표를 1순위로 쓰고, GPS 가 없는 기록만 주소 매칭(v1.1.51)으로 찾는다.

    @Test
    fun `v1_1_51 - 저장 GPS 가 있으면 지명을 지오코딩하지 않고 그 좌표를 1순위로 쓴다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = gugalGps,
            callPlaces = mapOf(
                68L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            // 기기 Geocoder 가 아무것도 못 돌려주는 상황 — GPS 가 있으면 지명을 물을 이유가 없다
            lookup = { query, _ -> queries.add(query); emptyList() },
            // 역변환 주소도 못 읽는다 (오프라인) — 그래도 저장 GPS 를 믿는다
            reverse = { _, _ -> null },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val one = ride(
            id = 68L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
            fromGps = gugalGps, toGps = gwangjuGosan
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        val from = resolver.coordsOf(one, DayReportCalc.Slot.FROM) ?: error("출발지 GPS 를 못 찾았다")
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("도착지 GPS 를 못 찾았다")
        assertEquals(gugalGps.lat, from.lat, 0.0001)
        assertEquals(gugalGps.lng, from.lng, 0.0001)
        assertEquals(gwangjuGosan.lat, to.lat, 0.0001)
        assertEquals(gwangjuGosan.lng, to.lng, 0.0001)
        assertTrue("GPS 가 있는데 지명을 지오코딩했다 — $queries", queries.isEmpty())
    }

    @Test
    fun `v1_1_51 - GPS 가 있는 콜은 지명이 딴 동네 후보를 줘도 GPS 를 그대로 쓴다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = gugalGps,
            callPlaces = mapOf(
                69L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            // 기기 Geocoder 가 고산동을 의정부 고산동만 돌려주는 상황
            lookup = { query, _ ->
                if (query.contains("고산동")) listOf(uijeongbuGosan.lat to uijeongbuGosan.lng) else emptyList()
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val one = ride(
            id = 69L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
            fromGps = gugalGps, toGps = gwangjuGosan
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("도착지 GPS 를 못 찾았다")
        val toGwangju = PlacePick.distanceKm(to.lat, to.lng, gwangjuGosan.lat, gwangjuGosan.lng)
        val toUijeongbu = PlacePick.distanceKm(to.lat, to.lng, uijeongbuGosan.lat, uijeongbuGosan.lng)
        assertTrue("도착지 GPS 를 그대로 써야 한다 (광주 ${toGwangju}km · 의정부 ${toUijeongbu}km)", toGwangju < 0.5)
        assertTrue("의정부 고산동으로 옮기면 안 된다", toUijeongbu > 20.0)
    }

    @Test
    fun `v1_1_51 - GPS 가 없는 옛 기록은 주소 매칭으로 폴백한다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = gugalGps,
            callPlaces = mapOf(
                70L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            lookup = { query, _ ->
                queries.add(query)
                when {
                    query.contains("광주 고산동") || query.contains("광주시 고산동") ->
                        listOf(gwangjuGosan.lat to gwangjuGosan.lng)
                    query.contains("고산동") -> listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                    query.contains("구갈동") -> listOf(gugalGps.lat to gugalGps.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        // GPS 가 하나도 없는 옛 기록 (fromGps·toGps 없음)
        val one = ride(id = 70L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000)
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("폴백으로 고산동을 못 찾았다 — $queries")
        val toGwangju = PlacePick.distanceKm(to.lat, to.lng, gwangjuGosan.lat, gwangjuGosan.lng)
        assertTrue("GPS 가 없으면 주소 매칭으로 광주 고산동이어야 한다 (${toGwangju}km)", toGwangju < 1.0)
        assertTrue("`광주 고산동` 질의가 있어야 한다 — $queries", queries.any { it == "광주 고산동" })
    }

    // ============================================================ v1.1.52 — 고산동 2차 폴백·UNAVAILABLE 오매칭 차단
    // v1.1.51 뒤에도 12/28 ③ `용인구갈동 → 고산동` 은 의정부시 고산동(48.3km)으로 남았다:
    //  `resolveFor("광주고산동…")` 는 의정부를 단서로 잘 막아 null 을 돌려줬는데, 직후 `DayReportCalc.build` 가
    //  `coordsOf == null` 이라며 장부의 짧은 지명 `고산동` 으로 `pointOf` 를 한 번 더 불렀다.
    //  또 역변환 예산이 바닥나 `PlaceCheck.UNAVAILABLE` 이 오면 단서 있는 이름도 후보를 통과시줬다.

    @Test
    fun `v1_1_52 - DayReportCalc build 는 확인 못 한 광주고산동 칸을 고산동으로 2차 폴백하지 않는다`() {
        val asked = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = gugalGps,
            callPlaces = mapOf(
                71L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            // 기기 Geocoder 가 경기 광주시 고산동은 못 주고 의정부 고산동만 돌려주는 상황
            lookup = { query, _ ->
                when {
                    query.contains("구갈동") -> listOf(gugalGps.lat to gugalGps.lng)
                    query.contains("고산동") -> listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val one = ride(
            id = 71L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
            fromGps = gugalGps
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        assertNull("원문으로 확인된 자리를 못 얻으면 비워 둬야 한다", resolver.coordsOf(one, DayReportCalc.Slot.TO))
        assertTrue("일부러 비운 칸으로 표시돼야 한다", resolver.isBlocked(one, DayReportCalc.Slot.TO))
        assertFalse("출발지 구갈동은 막힌 칸이 아니다", resolver.isBlocked(one, DayReportCalc.Slot.FROM))

        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 28),
            rides = listOf(one),
            coordsOf = resolver::coordsOf,
            pointOf = { name -> asked.add(name); resolver.resolve(name) },
            blockedOf = resolver::isBlocked
        )
        val row = report.rows.single()
        assertNull("의정부 고산동(48.3km)이 다시 채택되면 안 된다 (${row.toPoint})", row.toPoint)
        assertTrue("장부의 짧은 이름 `고산동` 으로 2차 폴백을 다시 묻으면 안 된다 — $asked", asked.none { it == "고산동" })
        // 출발지 구갈동은 저장 GPS 그대로
        assertEquals(gugalGps.lat, row.fromPoint!!.lat, 0.001)
    }

    @Test
    fun `v1_1_52 - 경기 광주시 고산동 질의로만 광주 고산동을 돌려주면 build 에서 경기도 광주시 고산동이 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = gugalGps,
            callPlaces = mapOf(
                72L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            // 실기기 재현 — 원문·`광주 고산동`·`광주시 고산동` 질의는 광주광역시로 해석돼 버리고(엉뚱한 결과),
            //  도까지 붙인 `경기 광주시 고산동`·`경기도 광주시 고산동` 질의에만 경기도 광주시 고산동을 돌려준다
            lookup = { query, _ ->
                queries.add(query)
                when {
                    query.contains("경기 광주시 고산동") || query.contains("경기도 광주시 고산동") ->
                        listOf(gwangjuGosan.lat to gwangjuGosan.lng)
                    query.contains("구갈동") -> listOf(gugalGps.lat to gugalGps.lng)
                    query.contains("고산동") -> listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" }
        )
        val one = ride(
            id = 72L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
            fromGps = gugalGps
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 28),
            rides = listOf(one),
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve,
            blockedOf = resolver::isBlocked
        )
        val to = report.rows.single().toPoint ?: error("경기도 광주시 고산동 좌표를 못 찾았다 — 질의: $queries")
        val toGwangju = PlacePick.distanceKm(to.lat, to.lng, gwangjuGosan.lat, gwangjuGosan.lng)
        val toUijeongbu = PlacePick.distanceKm(to.lat, to.lng, uijeongbuGosan.lat, uijeongbuGosan.lng)
        assertTrue("경기도 광주시 고산동이어야 한다 (광주까지 ${toGwangju}km · 의정부까지 ${toUijeongbu}km)", toGwangju < 1.0)
        assertTrue("의정부 고산동이 채택되면 안 된다", toUijeongbu > 20.0)
        assertTrue(
            "도까지 붙인 `경기 광주시 고산동` 질의가 있어야 한다 — $queries",
            queries.any { it.contains("경기 광주시 고산동") || it.contains("경기도 광주시 고산동") }
        )
    }

    @Test
    fun `v1_1_52 - 역변환 예산이 바닥나 UNAVAILABLE 이어도 단서 있는 이름의 의정부 후보를 통과시키지 않는다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            towns = emptyList(), // v1.1.53 — 내장 법정동 표와 겹치는 지오코딩 규칙만 본다
            deviceFix = gugalGps,
            callPlaces = mapOf(
                73L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            lookup = { query, _ ->
                when {
                    query.contains("구갈동") -> listOf(gugalGps.lat to gugalGps.lng)
                    query.contains("고산동") -> listOf(uijeongbuGosan.lat to uijeongbuGosan.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> gosanReverse(lat, lng) },
            regionOf = { _, _ -> "용인시 기흥구" },
            // 역변환 예산 0 — checkCandidate 가 항상 PlaceCheck.UNAVAILABLE 을 돌려주는 상황
            addressBudgetMillis = 0L
        )
        val one = ride(
            id = 73L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
            fromGps = gugalGps
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        assertNull("UNAVAILABLE 이어도 단서(`광주`) 있는 이름은 의정부 고산동을 쓰면 안 된다", resolver.coordsOf(one, DayReportCalc.Slot.TO))
        assertNull("띄어 쓴 `광주시 고산동` 도 같다", resolver.resolve("광주시 고산동"))
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 28),
            rides = listOf(one),
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve,
            blockedOf = resolver::isBlocked
        )
        assertNull("리포트에도 의정부 고산동 핀이 나오면 안 된다 (${report.rows.single().toPoint})", report.rows.single().toPoint)
    }

    // ============================================================ v1.1.53 — 전국 법정동·읍·면 5,070곳 좌표 내장
    // 실기기 제보(2026-12-29): 12/28 하루 리포트 ③ `용인구갈동 → 고산동`(콜마너 50,000원)이 의정부 고산동(48.3km)으로
    // 찍혔다. v1.1.51·52 가 단서(`광주`)로 의정부 후보를 막았지만, 기기 Geocoder 가 아무것도 못 주면(지하·오프라인)
    // 핀은 비었다. 이제 `res/raw/towns.tsv`(dongnae-kr 2026.11.2, MIT) 5,070곳을 지오코딩 앞에서 먼저 본다.

    /** 내장표의 경기도 광주시 고산동 — towns.tsv `경기 / 광주시 / 고산동 / 37.37344 / 127.22186` */
    private val tableGwangjuGosan = GeoPoint(37.37344, 127.22186)

    /** 내장표의 경기 의정부시 고산동 — `경기 / 의정부시 / 고산동 / 37.73049 / 127.10371` */
    private val tableUijeongbuGosan = GeoPoint(37.73049, 127.10371)

    /** 내장표의 경기 남양주시 다산동 — `경기 / 남양주시 / 다산동 / 37.61302 / 127.16028` */
    private val tableNamyangjuDasan = GeoPoint(37.61302, 127.16028)

    @Test
    fun `v1_1_53 - 용인구갈동에서 고산동은 지오코더가 완전히 실패해도 내장표로 경기 광주시 고산동에 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = gugalGps,
            callPlaces = mapOf(
                91L to RideCallPlaces(
                    from = "용인구갈동.기흥ICT밸리A동||",
                    to = "광주고산동.오포자이디오브4블록405동|"
                )
            ),
            // 기기 Geocoder 가 완전히 실패하는 상황 — 빈 결과만 돌려준다
            lookup = { query, _ ->
                queries.add(query)
                emptyList()
            },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> null }
        )
        val one = ride(
            id = 91L, minute = 82, from = "용인구갈동", to = "고산동", gross = 50_000,
            fromGps = gugalGps
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2026, 12, 28),
            rides = listOf(one),
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve,
            blockedOf = resolver::isBlocked
        )
        val to = report.rows.single().toPoint ?: error("내장표로 경기 광주시 고산동을 못 찾았다")
        val toGwangju = PlacePick.distanceKm(to.lat, to.lng, tableGwangjuGosan.lat, tableGwangjuGosan.lng)
        val toUijeongbu = PlacePick.distanceKm(to.lat, to.lng, tableUijeongbuGosan.lat, tableUijeongbuGosan.lng)
        assertTrue(
            "내장표의 경기 광주시 고산동(37.37344/127.22186)이어야 한다 (${to.lat}/${to.lng} · 광주까지 ${toGwangju}km)",
            toGwangju < 0.3
        )
        assertTrue("의정부시 고산동(48km)이 채택되면 안 된다", toUijeongbu > 20.0)
        assertEquals("내장표로 바로 찾으므로 지오코딩을 부르지 않아야 한다 — $queries", 0, queries.size)
        // 출발지 구갈동은 저장 GPS 그대로
        val from = report.rows.single().fromPoint!!
        assertTrue("출발지 구갈동 GPS 유지", PlacePick.distanceKm(from.lat, from.lng, gugalGps.lat, gugalGps.lng) < 0.3)
    }

    @Test
    fun `v1_1_53 - 창곡동에서 다산동은 지오코더가 실패해도 내장표로 남양주 다산동에 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = changgok,
            callPlaces = mapOf(
                92L to RideCallPlaces(from = "경기 성남시 수정구 창곡동", to = "경기 남양주시 다산동 4152-1")
            ),
            lookup = { query, _ ->
                queries.add(query)
                emptyList()
            },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> null }
        )
        val one = ride(
            id = 92L, minute = 138, from = "창곡동", to = "다산동", gross = 44_000,
            fromGps = changgok
        )
        resolver.prime(listOf(one), cutoffHour = 12)
        val to = resolver.coordsOf(one, DayReportCalc.Slot.TO) ?: error("내장표로 남양주 다산동을 못 찾았다")
        val toNamyangju = PlacePick.distanceKm(to.lat, to.lng, tableNamyangjuDasan.lat, tableNamyangjuDasan.lng)
        val toSeoul = PlacePick.distanceKm(to.lat, to.lng, seoulJungguDasan.lat, seoulJungguDasan.lng)
        assertTrue(
            "내장표의 경기 남양주시 다산동이어야 한다 (${to.lat}/${to.lng} · 남양주까지 ${toNamyangju}km)",
            toNamyangju < 0.3
        )
        assertTrue("서울 중구 다산동이면 안 된다", toSeoul > 10.0)
        assertEquals("내장표로 바로 찾으므로 지오코딩을 부르지 않아야 한다 — $queries", 0, queries.size)
    }

    @Test
    fun `v1_1_53 - 동명이인 화정동·정자동·시흥동은 내장표에서도 기준점이 가까운 자리를 고른다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = null
        )
        fun near(name: String, lat: Double, lng: Double): GeoPoint =
            resolver.townPoint(name, GeoPoint(lat, lng), hint = null, fareWon = 0, preferNearby = false)
                ?: error("$name 좌표를 못 찾았다")
        // 화정동 — 고양 덕양구 / 안산 단원구 / 시흥시 / 광주 서구 / 울산 동구 / 남원시
        val goyangHwajeong = near("화정동", 37.6300, 126.8300)
        assertEquals(37.63737, goyangHwajeong.lat, 0.002)
        assertEquals(126.83468, goyangHwajeong.lng, 0.002)
        val ansanHwajeong = near("화정동", 37.3500, 126.8300)
        assertEquals(37.35613, ansanHwajeong.lat, 0.002)
        assertEquals(126.82828, ansanHwajeong.lng, 0.002)
        // 정자동 — 성남 분당구 / 수원 장안구 / 울산 북구
        val bundangJeongja = near("정자동", 37.3600, 127.1150)
        assertEquals(37.36441, bundangJeongja.lat, 0.002)
        assertEquals(127.11550, bundangJeongja.lng, 0.002)
        val suwonJeongja = near("정자동", 37.3000, 127.0000)
        assertEquals(37.29762, suwonJeongja.lat, 0.002)
        assertEquals(126.99254, suwonJeongja.lng, 0.002)
        // 시흥동 — 성남 수정구(판교) / 서울 금천구
        val pangyoSiheung = near("시흥동", 37.4180, 127.1020)
        assertEquals(37.41876, pangyoSiheung.lat, 0.002)
        assertEquals(127.10204, pangyoSiheung.lng, 0.002)
        val geumcheonSiheung = near("시흥동", 37.4500, 126.9100)
        assertEquals(37.44953, geumcheonSiheung.lat, 0.002)
        assertEquals(126.90929, geumcheonSiheung.lng, 0.002)
    }

    @Test
    fun `v1_1_53 - 도로명 지명에는 내장 법정동 표가 끼어들지 않는다`() {
        val resolver = ReportPlaceResolver(context = context, mySpots = emptyList(), deviceFix = null)
        assertNull(
            "언남로29번길 은 도로명이라 내장표 대상이 아니다",
            resolver.townPoint("언남로29번길", GeoPoint(37.37, 127.11), hint = null, fareWon = 0, preferNearby = false)
        )
        assertNull(
            "동 이름이 앞에 붙어도 도로명(`정자동내정로107번길`)이면 내장표를 쓰지 않는다",
            resolver.townPoint("정자동내정로107번길", GeoPoint(37.37, 127.11), hint = null, fareWon = 0, preferNearby = false)
        )
    }

    @Test
    fun `v1_1_53 - 표에 없는 시·군 조합은 null 을 돌려 다른 동네로 지어내지 않는다`() {
        val resolver = ReportPlaceResolver(context = context, mySpots = emptyList(), deviceFix = null)
        val ref = GeoPoint(37.37, 127.22)
        assertNull(
            "부산시 고산동 — 고산동은 경기 광주시·의정부시에만 있다",
            resolver.townPoint("부산시 고산동", ref, hint = null, fareWon = 50_000, preferNearby = false)
        )
        assertNull(
            "광주광역시 고산동 — 표에 없는 조합",
            resolver.townPoint("광주광역시 고산동", ref, hint = null, fareWon = 50_000, preferNearby = false)
        )
        // 단서가 맞으면 경기 광주시 고산동 — 붙여 쓴 단서(`광주`), 도까지 붙인 질의 모두
        val glued = resolver.townPoint("광주고산동.오포자이디오브4블록405동|", ref, hint = null, fareWon = 50_000, preferNearby = false)
            ?: error("광주고산동 원문을 내장표에서 못 찾았다")
        assertEquals(37.37344, glued.lat, 0.001)
        assertEquals(127.22186, glued.lng, 0.001)
        val withProvince = resolver.townPoint("경기 광주시 고산동", ref, hint = null, fareWon = 50_000, preferNearby = false)
            ?: error("경기 광주시 고산동을 내장표에서 못 찾았다")
        assertEquals(37.37344, withProvince.lat, 0.001)
        assertEquals(127.22186, withProvince.lng, 0.001)
    }

    @Test
    fun `v1_1_53 - ~가 로 갈린 동은 접두 이름 성수동으로 성수동1가·2가를 찾는다`() {
        val resolver = ReportPlaceResolver(context = context, mySpots = emptyList(), deviceFix = null)
        // 서울 성동구 성수동2가 중심에 가까운 기준점 → 성수동2가
        val second = resolver.townPoint("성수동", GeoPoint(37.54069, 127.05663), hint = null, fareWon = 0, preferNearby = false)
            ?: error("성수동 을 성수동1가/2가로 못 찾았다")
        assertEquals(37.54069, second.lat, 0.002)
        assertEquals(127.05663, second.lng, 0.002)
        // 성수동1가 쪽 기준점 → 성수동1가
        val first = resolver.townPoint("성수동", GeoPoint(37.54361, 127.04282), hint = null, fareWon = 0, preferNearby = false)
            ?: error("성수동 을 성수동1가로 못 찾았다")
        assertEquals(37.54361, first.lat, 0.002)
        assertEquals(127.04282, first.lng, 0.002)
        // 시·군·구 단서와 함께
        val withHint = resolver.townPoint("서울 성동구 성수동", GeoPoint(37.54069, 127.05663), hint = null, fareWon = 0, preferNearby = false)
            ?: error("서울 성동구 성수동 을 못 찾았다")
        assertTrue(
            "성수동1가/2가 안이어야 한다 (${withHint.lat}/${withHint.lng})",
            PlacePick.distanceKm(withHint.lat, withHint.lng, 37.5420, 127.0500) < 1.5
        )
    }

    // ============================================================ v1.1.58 — 시·군 접두어가 붙은 도로명
    // 실기기 제보(2027-01-02 02:00, `attachments/2027-01-02/56089`·`56091`): 1월 1일 동선 지도 7건 중
    //  ① `정자동 → 광주탄벌길`(로지 · 20:29 · 40,000원) 은 핀·선이 하나도 없고
    //  ② `송정동 → 용인양지로63번길`(콜마너 · 21:12 · 40,000원) 은 `② 송정동` 점만 찍히고 도착지·선이 없었다.
    // 진짜 도로는 `탄벌길`(경기도 광주시 탄벌동) · `양지로63번길`(경기도 용인시 처인구 양지읍) 인데
    // 콜 앱이 시·군 이름을 도로명 앞에 붙여(`광주`+`탄벌길`, `용인`+`양지로63번길`) 보낸 글자에는 그 도로가 없다.

    /** 경기도 광주시 탄벌길 12 (탄벌동) — ① 의 진짜 도착지 (탄벌동 중심 37.41730 / 127.23640 근처) */
    private val tanbeolRoad = GeoPoint(37.4170, 127.2360)

    /** 경기도 용인시 처인구 양지읍 양지로63번길 14 (양지리) — ② 의 진짜 도착지 (양지로63번길 37.2337 / 127.2750 근처) */
    private val yangjiRoad = GeoPoint(37.2337, 127.2750)

    /** 광주시 송정동 — ② 의 출발지 GPS (탄벌동에서 ~2.7km) */
    private val songjeongGps = GeoPoint(37.4251, 127.2626)

    /** Geocoder 가 `광주탄벌길` 질의에 돌려주던 광주시 안의 fuzzy — 주소에 탄벌길이 없다 */
    private val gwangjuFuzzy = GeoPoint(37.4290, 127.2550)

    /** `광주 탄벌길` 질의가 광주광역시로 해석돼 돌아올 때의 fuzzy — 도로 이름이 없다 */
    private val metroGwangjuFuzzy = GeoPoint(35.1600, 126.8500)

    /** 다른 시에 같은 이름의 도로가 있다면 — 용인 단서가 없으면 버려야 한다 (`안산시 … 양지로63번길`) */
    private val ansanSameRoad = GeoPoint(37.3200, 126.8000)

    /** 성남대로 — 진짜 도로 이름 자체가 `성남대로` (접두어 `성남` 이 아니다) */
    private val seongnamDaero = GeoPoint(37.4900, 127.1200)

    private fun roadV1158Reverse(lat: Double, lng: Double): String? = when {
        PlacePick.distanceKm(lat, lng, tanbeolRoad.lat, tanbeolRoad.lng) < 0.8 ->
            "경기도 광주시 탄벌길 12 (탄벌동)"
        PlacePick.distanceKm(lat, lng, yangjiRoad.lat, yangjiRoad.lng) < 0.8 ->
            "경기도 용인시 처인구 양지읍 양지로63번길 14 (양지리)"
        PlacePick.distanceKm(lat, lng, songjeongGps.lat, songjeongGps.lng) < 1.0 ->
            "경기도 광주시 송정동 100 (송정동)"
        PlacePick.distanceKm(lat, lng, gwangjuFuzzy.lat, gwangjuFuzzy.lng) < 0.8 ->
            "경기도 광주시 송정동 12 (송정동)"
        PlacePick.distanceKm(lat, lng, metroGwangjuFuzzy.lat, metroGwangjuFuzzy.lng) < 3.0 ->
            "광주광역시 북구 용봉동 12 (용봉동)"
        PlacePick.distanceKm(lat, lng, ansanSameRoad.lat, ansanSameRoad.lng) < 0.8 ->
            "경기도 안산시 단원구 양지로63번길 5 (고잔동)"
        PlacePick.distanceKm(lat, lng, seongnamDaero.lat, seongnamDaero.lng) < 0.8 ->
            "경기도 성남시 수정구 성남대로 1234 (태평동)"
        else -> null
    }

    @Test
    fun `v1_1_58 - 1월 1일 ① 정자동 → 광주탄벌길 은 광주시 탄벌동으로 ② 송정동 → 용인양지로63번길 은 용인 양지로63번길로 찍힌다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = null,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    // 붙여 보낸 이름 그대로(`광주탄벌길`·`용인양지로63번길`)는 기기 Geocoder 가 못 찾는다
                    tight == "광주탄벌길" || tight == "용인양지로63번길" -> emptyList()
                    // 시·군을 붙인 질의는 진짜 도로를 돌려준다
                    tight.contains("탄벌길") && tight.contains("광주") -> listOf(tanbeolRoad.lat to tanbeolRoad.lng)
                    tight.contains("양지로63번길") && tight.contains("용인") -> listOf(yangjiRoad.lat to yangjiRoad.lng)
                    tight.contains("탄벌길") -> listOf(gwangjuFuzzy.lat to gwangjuFuzzy.lng)
                    tight.contains("양지로63번길") -> listOf(ansanSameRoad.lat to ansanSameRoad.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> roadV1158Reverse(lat, lng) },
            regionOf = { lat, lng ->
                when {
                    PlacePick.distanceKm(lat, lng, yangjiRoad.lat, yangjiRoad.lng) < 5.0 -> "용인시 처인구"
                    PlacePick.distanceKm(lat, lng, songjeongGps.lat, songjeongGps.lng) < 5.0 -> "광주시"
                    PlacePick.distanceKm(lat, lng, tanbeolRoad.lat, tanbeolRoad.lng) < 5.0 -> "광주시"
                    else -> null
                }
            }
        )
        // ① 로지 20:29 정자동 → 광주탄벌길 40,000원 · GPS 없음
        val first = ride(101L, 0, from = "정자동", to = "광주탄벌길", gross = 40_000)
        // ② 콜마너 21:12 송정동 → 용인양지로63번길 40,000원 · 배차 GPS = 송정동 (그날 가장 이른 GPS → 첫 기준점)
        val second = ride(102L, 43, from = "송정동", to = "용인양지로63번길", gross = 40_000, fromGps = songjeongGps)
        resolver.prime(listOf(first, second), cutoffHour = 12)
        val report = DayReportCalc.build(
            day = LocalDate.of(2027, 1, 1),
            rides = listOf(first, second),
            cutoffHour = 12,
            coordsOf = resolver::coordsOf,
            pointOf = resolver::resolve
        )
        val row1 = report.rows[0]
        // ① 출발지 정자동 — 분당 정자동(내장 콜밭 `정자동먹자골목` 37.360356 / 127.113860)으로 이미 찾아졌다
        assertNotNull("① 출발지 정자동 이 없다 — 물어본 글자: $queries", row1.fromPoint)
        assertTrue(
            "① 출발지가 분당 정자동이어야 한다 (${row1.fromPoint!!.lat}/${row1.fromPoint!!.lng})",
            PlacePick.distanceKm(row1.fromPoint!!.lat, row1.fromPoint!!.lng, 37.360356, 127.113860) < 1.0
        )
        // ① 도착지 광주탄벌길 — 광주시 탄벌동의 탄벌길
        assertNotNull("① 도착지 광주탄벌길 좌표를 못 찾았다 — 물어본 글자: $queries", row1.toPoint)
        val to1 = PlacePick.distanceKm(row1.toPoint!!.lat, row1.toPoint!!.lng, tanbeolRoad.lat, tanbeolRoad.lng)
        assertTrue("① 도착지가 광주시 탄벌길 자리여야 한다 (탄벌길에서 ${to1}km)", to1 < 1.0)
        assertTrue("① 선에 길이가 있어야 한다 (paidKm ${row1.paidKm})", row1.paidKm > 8.0)
        assertTrue("① 은 이제 지도에 그릴 수 있어야 한다", row1.drawable)

        // ② 출발지 송정동 — 저장 GPS 그대로
        assertNotNull(row1.toPoint)
        val row2 = report.rows[1]
        assertNotNull("② 출발지 송정동 이 없다", row2.fromPoint)
        assertTrue(
            "② 출발지가 광주 송정동이어야 한다",
            PlacePick.distanceKm(row2.fromPoint!!.lat, row2.fromPoint!!.lng, songjeongGps.lat, songjeongGps.lng) < 1.0
        )
        // ② 도착지 용인양지로63번길 — 용인시 처인구 양지읍 양지로63번길
        assertNotNull("② 도착지 용인양지로63번길 좌표를 못 찾았다 — 물어본 글자: $queries", row2.toPoint)
        val to2 = PlacePick.distanceKm(row2.toPoint!!.lat, row2.toPoint!!.lng, yangjiRoad.lat, yangjiRoad.lng)
        assertTrue("② 도착지가 용인 양지로63번길 자리여야 한다 (양지로63번길에서 ${to2}km)", to2 < 1.0)
        assertTrue("② 선에 길이가 있어야 한다 (paidKm ${row2.paidKm})", row2.paidKm > 15.0)

        // 접두어를 뗀 도로 이름에 시·군을 붙인 질의가 나갔는지
        assertTrue(
            "`광주시 탄벌길`·`경기 광주시 탄벌길` 같은 질의가 나가야 한다: $queries",
            queries.any { q ->
                val t = q.replace(" ", "")
                t.endsWith("탄벌길") && (t.contains("광주시탄벌길") || t.contains("광주탄벌길"))
            }
        )
        assertTrue(
            "`용인시 처인구 양지로63번길` 같은 질의가 나가야 한다: $queries",
            queries.any { q ->
                val t = q.replace(" ", "")
                t.endsWith("양지로63번길") && t.contains("용인") && t != "용인양지로63번길"
            }
        )
    }

    @Test
    fun `v1_1_58 - 용인양지로63번길 은 다른 시의 같은 도로 이름 후보를 지역 단서로 버리고 용인 양지로63번길을 쓴다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = songjeongGps,
            // 붙여 쓴 원래 이름으로는 안산의 같은 이름 도로가 먼저 돌아온다 (기기 Geocoder 의 fuzzy)
            lookup = { query, _ ->
                val tight = query.replace(" ", "")
                when {
                    tight == "용인양지로63번길" -> listOf(ansanSameRoad.lat to ansanSameRoad.lng)
                    tight.contains("양지로63번길") && tight.contains("용인") ->
                        listOf(yangjiRoad.lat to yangjiRoad.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> roadV1158Reverse(lat, lng) },
            regionOf = { _, _ -> "광주시" }
        )
        val point = resolver.resolve("용인양지로63번길")
        assertNotNull("용인양지로63번길 좌표를 못 찾았다", point)
        val nearYangji = PlacePick.distanceKm(point!!.lat, point.lng, yangjiRoad.lat, yangjiRoad.lng)
        assertTrue("용인 양지로63번길이어야 한다 (양지로63번길에서 ${nearYangji}km)", nearYangji < 1.0)
        val nearAnsan = PlacePick.distanceKm(point.lat, point.lng, ansanSameRoad.lat, ansanSameRoad.lng)
        assertTrue("안산의 같은 이름 도로는 버려야 한다 (안산에서 ${nearAnsan}km)", nearAnsan > 30.0)
    }

    @Test
    fun `v1_1_58 - 광주광역시 fuzzy 는 도로 이름이 없어 버리고 경기 광주시 탄벌길 질의로 찾는다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = songjeongGps,
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                when {
                    // `경기 광주시 탄벌길` 질의만 진짜 도로를 준다 — 나머지 질의는 광주광역시 fuzzy
                    tight.contains("경기광주시탄벌길") -> listOf(tanbeolRoad.lat to tanbeolRoad.lng)
                    tight.contains("탄벌길") -> listOf(metroGwangjuFuzzy.lat to metroGwangjuFuzzy.lng)
                    else -> emptyList()
                }
            },
            reverse = { lat, lng -> roadV1158Reverse(lat, lng) },
            regionOf = { _, _ -> "광주시" }
        )
        val point = resolver.resolve("광주탄벌길")
        assertNotNull("광주탄벌길 좌표를 못 찾았다 — 물어본 글자: $queries", point)
        val nearTanbeol = PlacePick.distanceKm(point!!.lat, point.lng, tanbeolRoad.lat, tanbeolRoad.lng)
        assertTrue("경기 광주시 탄벌길이어야 한다 (탄벌길에서 ${nearTanbeol}km)", nearTanbeol < 1.0)
        val nearMetro = PlacePick.distanceKm(point.lat, point.lng, metroGwangjuFuzzy.lat, metroGwangjuFuzzy.lng)
        assertTrue("광주광역시 fuzzy 를 그리면 안 된다 (광주광역시에서 ${nearMetro}km)", nearMetro > 100.0)
        assertTrue(
            "`경기 광주시 탄벌길` 질의가 나가야 한다: $queries",
            queries.any { it.replace(" ", "").contains("경기광주시탄벌길") }
        )
    }

    @Test
    fun `v1_1_58 - 지오코더가 아무것도 못 줘도 광주탄벌길 은 광주시 탄벌동, 용인양지로63번길 은 용인시 양지면으로 그린다`() {
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = songjeongGps,
            lookup = { _, _ -> emptyList() },
            reverse = { _, _ -> null },
            regionOf = { _, _ -> null }
        )
        // 광주시 탄벌동 (towns.tsv 37.41730 / 127.23640)
        val tanbeol = resolver.resolve("광주탄벌길")
        assertNotNull("광주탄벌길 을 도로 뿌리와 같은 이름의 동(탄벌동)으로라도 찾아야 한다", tanbeol)
        assertEquals(37.41730, tanbeol!!.lat, 0.001)
        assertEquals(127.23640, tanbeol.lng, 0.001)
        // 용인시 처인구 양지면 (towns.tsv 37.24195 / 127.28867)
        val yangji = resolver.resolve("용인양지로63번길")
        assertNotNull("용인양지로63번길 을 양지면으로라도 찾아야 한다", yangji)
        assertEquals(37.24195, yangji!!.lat, 0.001)
        assertEquals(127.28867, yangji.lng, 0.001)
        // 접두어 없는 도로명(`내정로107번길`)은 그대로 null — 표에 없는 도로 뿌리(`내정`)로 동네를 지어내지 않는다
        assertNull("없는 도로를 내장표로 지어내면 안 된다", resolver.resolve("내정로107번길"))
        // 접두어가 있어도 도로 뿌리와 같은 동 이름이 없으면 null (`광주내정로107번길` → 광주시에 내정동 없음)
        assertNull("광주시에 없는 동 이름을 지어내면 안 된다", resolver.resolve("광주내정로107번길"))
    }

    @Test
    fun `v1_1_58 - 성남대로 처럼 진짜 도로 이름은 접두어로 떼지 않고 그대로 찾는다`() {
        val queries = ArrayList<String>()
        val resolver = ReportPlaceResolver(
            context = context,
            mySpots = emptyList(),
            deviceFix = GeoPoint(37.4500, 127.1200),
            lookup = { query, _ ->
                queries.add(query)
                val tight = query.replace(" ", "")
                if (tight == "성남대로" || tight == "성남대로대한민국") {
                    listOf(seongnamDaero.lat to seongnamDaero.lng)
                } else emptyList()
            },
            reverse = { lat, lng -> roadV1158Reverse(lat, lng) },
            regionOf = { _, _ -> "성남시" }
        )
        val point = resolver.resolve("성남대로")
        assertNotNull("성남대로 좌표를 못 찾았다 — 물어본 글자: $queries", point)
        assertEquals(seongnamDaero.lat, point!!.lat, 0.001)
        assertEquals(seongnamDaero.lng, point.lng, 0.001)
        assertTrue(
            "`성남 대로`·`대로읍` 같은 질의를 만들면 안 된다: $queries",
            queries.none { q -> q.replace(" ", "") == "대로" || q.startsWith("성남 대로") }
        )
    }
}
