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

    // ============================================================ v1.1.22 — 출발지 가까운 후보
    // 실기기 제보(2026-12-17): 판교 `시흥동 → 비전동`(평택) 출발지가 서울 금천구 `시흥동` 에 찍혔다.
    // 출발지는 요금과 상관없이 **내가 그때 있는 자리**이므로 비싼 콜 규칙(12km 안 후보 미루기)을 쓰지 않는다.

    @Test
    fun `출발지 칸은 비싼 콜이어도 가까운 후보를 쓴다`() {
        val picked = PlacePick.choose(
            candidates = listOf(용인중동, 부천중동),
            refLat = 정자동.lat,
            refLng = 정자동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 42_400,
            preferNearby = true
        )
        assertEquals("출발지는 내가 있는 자리(용인 중동)여야 한다", 용인중동, picked)
    }

    @Test
    fun `도착지 칸은 지금처럼 비싼 콜에서 중거리 후보를 먼저 본다`() {
        val picked = PlacePick.choose(
            candidates = listOf(용인중동, 부천중동),
            refLat = 정자동.lat,
            refLng = 정자동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 42_400,
            preferNearby = false
        )
        assertEquals(부천중동, picked)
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
    fun `붙여 쓴 시군+읍면동 지명을 앞뒤로 나눈다`() {
        // 사용자 제보(2026-12-12): `여주가남 → 서초` 콜의 여주가남 이 충청·전라 남부로 튀었다
        assertEquals(
            listOf(PlacePick.RegionSplit("여주", "가남")),
            PlacePick.regionSplits("여주가남")
        )
        assertEquals(
            listOf("여주 가남", "여주 가남읍", "여주 가남면", "여주 가남동"),
            PlacePick.splitQueries(PlacePick.RegionSplit("여주", "가남"))
        )
        // 이미 읍·면·동 이름인 조각은 더 붙이지 않는다
        assertEquals(
            listOf("용인 남사읍"),
            PlacePick.splitQueries(PlacePick.RegionSplit("용인", "남사읍"))
        )
        // 앞 조각이 이미 동이면(동네 이름 하나) 나누지 않는다 · 3글자 이하는 나누지 않는다
        assertTrue(PlacePick.regionSplits("정자동먹자골목").none { it.head == "정자동" })
        assertTrue(PlacePick.regionSplits("사우동").isEmpty())
        assertTrue(PlacePick.regionSplits("가남읍").isEmpty())
    }

    @Test
    fun `여주가남 후보 중 내 위치 가까운 가남읍을 고르고 남쪽 엉뚱한 후보는 버린다`() {
        // 성남에서 출발한 날 — 여주 가남읍(약 55km)과 충남/전남 어딘가(200km+)
        val 성남 = PlacePick.Candidate(37.4200, 127.1260)
        val 여주가남읍 = PlacePick.Candidate(37.2049, 127.5440)
        val 전남가남 = PlacePick.Candidate(34.7600, 126.9800)
        val picked = PlacePick.choose(
            candidates = listOf(전남가남, 여주가남읍),
            refLat = 성남.lat,
            refLng = 성남.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 40_000
        )
        assertEquals(여주가남읍, picked)
        val km = PlacePick.distanceKm(성남.lat, 성남.lng, 여주가남읍.lat, 여주가남읍.lng)
        assertTrue("여주 가남읍은 성남에서 100km 안쪽 ($km)", km < 100.0)
    }

    @Test
    fun `혼자 멀리 떨어진 좌표는 지도 배율에서 뺀다`() {
        val points = listOf(정자동, 부천중동, 용인중동, 경남남사)
        val core = PlacePick.coreIndices(points).map { points[it] }
        assertEquals(3, core.size)
        assertTrue(경남남사 !in core)
    }

    // ============================================================ v1.1.31 — 대장동이 강북으로 (실기기 2026-12-19)
    // `양재동 → 대장동`(카카오T · 46,000원 · 다음 콜 출발지 판교동)의 도착지가 성남 분당구 대장동(양재동 11km)이
    // 아니라 강북에 찍혔다 (`"대장동이 강북으로잡혔데"`). 3.5만 원 이상이면 출발지 12km 안 후보를 지우는 규칙이
    // 다음 콜 힌트를 보기도 전에 진짜 대장동을 지웠다.

    private val 양재동 = PlacePick.Candidate(37.4690, 127.0388)          // ② 콜 출발지
    private val 판교동 = PlacePick.Candidate(37.3899, 127.0986)          // ③ 콜 출발지 (다음 콜 힌트)
    private val 성남대장동 = PlacePick.Candidate(37.3713, 127.0693)      // 진짜 도착지 · 양재동 11km
    private val 부천대장동 = PlacePick.Candidate(37.5445, 126.7761)      // 양재동 25km
    private val 고양대장동 = PlacePick.Candidate(37.6414, 126.8188)      // 양재동 30km

    @Test
    fun `양재동에서 대장동 - 46000원이어도 다음 콜 판교동 힌트면 성남 대장동을 고른다`() {
        val picked = PlacePick.choose(
            candidates = listOf(부천대장동, 고양대장동, 성남대장동),
            refLat = 양재동.lat,
            refLng = 양재동.lng,
            hintLat = 판교동.lat,
            hintLng = 판교동.lng,
            fareWon = 46_000,
            preferNearby = false
        )
        assertEquals("성남 분당구 대장동이어야 한다 (강북·부천이 아니라)", 성남대장동, picked)
        val fromYangjae = PlacePick.distanceKm(양재동.lat, 양재동.lng, 성남대장동.lat, 성남대장동.lng)
        assertTrue("성남 대장동은 양재동에서 12km 안쪽이라 예전 12km 규칙에 지워지던 자리 ($fromYangjae km)", fromYangjae < PlacePick.NEAR_KM)
    }

    @Test
    fun `힌트가 없으면 예전처럼 3만5천 이상 콜은 중거리 후보를 먼저 본다`() {
        val picked = PlacePick.choose(
            candidates = listOf(성남대장동, 부천대장동, 고양대장동),
            refLat = 양재동.lat,
            refLng = 양재동.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 46_000,
            preferNearby = false
        )
        assertEquals("힌트가 없을 때는 기존 규칙 그대로 — 12km 밖 부천 대장동", 부천대장동, picked)
    }

    // v1.1.34 — `내정로107번길`(성남 분당 정자동) 이 충남 아산으로 찍힌 제보. 도로명은 동 이름이 없어
    // 주소에 그 도로 이름이 있는지로만 가릴 수 있다.

    @Test
    fun `도로명 지명을 가른다 - 내정로107번길은 도로명이고 정자동은 아니다`() {
        assertTrue(PlacePick.isRoadName("내정로107번길"))
        assertTrue(PlacePick.isRoadName("수레실길"))
        assertTrue(PlacePick.isRoadName("중부대로"))
        assertEquals(true, PlacePick.isRoadName("내정로107번길 "))
        assertTrue(!PlacePick.isRoadName("정자동"))
        assertTrue(!PlacePick.isRoadName("설화고등학교"))
        assertTrue(!PlacePick.isRoadName(""))
        assertTrue(!PlacePick.isRoadName(null))
        assertTrue(!PlacePick.isRoadName("로"))
    }

    // v1.1.35 — 도로명 지명의 도로 이름 토막을 뽑아 역변환 주소와 견준다 (12/22 `내정로107번길` 이천 오인)

    @Test
    fun `도로명 토막은 도로 이름만 뽑고 주소에 그 도로가 있는지 견준다`() {
        assertEquals("내정로107번길", PlacePick.roadToken("내정로107번길"))
        assertEquals("내정로107번길", PlacePick.roadToken("경기 성남시 분당구 내정로107번길"))
        assertEquals("내정로107번길", PlacePick.roadToken("내정로107번길(정자동)"))
        assertEquals("수레실길", PlacePick.roadToken("경기 광주시 수레실길"))
        assertEquals("중부대로", PlacePick.roadToken("중부대로"))
        // 도로명주소 역변환 결과에 그 도로 이름이 있으면 그 자리다
        assertTrue(PlacePick.roadInAddress("내정로107번길", "경기도 성남시 분당구 내정로107번길 5 (정자동)"))
        assertTrue(PlacePick.roadInAddress("경기 성남시 분당구 내정로107번길", "경기도 성남시 분당구 내정로107번길 5"))
        assertTrue(PlacePick.roadInAddress("수레실길", "경기도 광주시 수레실길 12"))
        // 주소를 읽었는데 그 도로 이름이 없다 — 다른 시의 fuzzy 다 (이천시 중리동에 내정로107번길은 없다)
        assertTrue(!PlacePick.roadInAddress("내정로107번길", "경기도 이천시 중리동 100"))
        assertTrue(!PlacePick.roadInAddress("내정로107번길", "충청남도 아산시 권곡동 123-4"))
        assertTrue(!PlacePick.roadInAddress("내정로107번길", ""))
        assertTrue(!PlacePick.roadInAddress("내정로107번길", null))
    }

    // v1.1.36 — 접미사 없이 쓴 동네 이름(`장호원` = 장호원읍)은 주소의 동네 이름으로 견준다
    // (12/22 01:11 `장호원` 이 수원 구운동 사업장 `장호원숯불갈비` 로 잡힘)

    @Test
    fun `접미사 없이 쓴 동네 이름을 가른다 - 장호원은 동네 이름이고 설화고등학교는 아니다`() {
        assertTrue(PlacePick.isBareTownName("장호원"))
        assertTrue(PlacePick.isBareTownName("원시"))
        assertTrue(PlacePick.isBareTownName("남사"))
        assertTrue(PlacePick.isBareTownName("여주가남"))
        assertTrue(PlacePick.isBareTownName("판교"))
        // 접미사가 있는 동·읍·면·리·역 이름과 도로명은 아니다
        assertTrue(!PlacePick.isBareTownName("정자동"))
        assertTrue(!PlacePick.isBareTownName("포곡읍"))
        assertTrue(!PlacePick.isBareTownName("백현동"))
        assertTrue(!PlacePick.isBareTownName("정자역"))
        assertTrue(!PlacePick.isBareTownName("수원시"))
        assertTrue(!PlacePick.isBareTownName("내정로107번길"))
        assertTrue(!PlacePick.isBareTownName("설화고등학교"))
        assertTrue(!PlacePick.isBareTownName("가락동2주차장"))
        assertTrue(PlacePick.isBareTownName("가남"))
    }

    @Test
    fun `접미사 없는 동네 이름은 역변환 주소의 동네 이름과 견준다`() {
        // 장호원 ↔ 장호원읍 ✓, 수원 구운동(사업장 `장호원숯불갈비`) ✗
        assertTrue(PlacePick.townMatchesName("장호원", "장호원읍"))
        assertTrue(!PlacePick.townMatchesName("장호원", "구운동"))
        assertTrue(PlacePick.townMatchesName("판교", "판교동"))
        assertTrue(PlacePick.townMatchesName("원시", "원시동"))
        assertTrue(PlacePick.townMatchesName("여주가남", "가남읍"))
        assertTrue(PlacePick.townMatchesName("이천사동", "사동리"))
        assertTrue(!PlacePick.townMatchesName("남사", "원시동"))
        assertTrue(!PlacePick.townMatchesName("", "장호원읍"))
        assertTrue(!PlacePick.townMatchesName("장호원", null))
        // 주소 토막 안에 그 동네가 들어 있는지 — `… 대월면 사동리 1` ↔ `사동`
        assertTrue(PlacePick.addressHasTown("경기도 이천시 대월면 사동리 1", "사동"))
        assertTrue(PlacePick.addressHasTown("경기도 이천시 장호원읍 장호원리 1", "장호원읍"))
        assertTrue(!PlacePick.addressHasTown("경기도 수원시 권선구 구운동 14", "사동"))
        assertTrue(!PlacePick.addressHasTown("경기도 이천시 사동로 10", "사동"))
    }

    @Test
    fun `v1_1_42 - 이름 앞머리에 박힌 동네 이름을 꺼낸다`() {
        // 동+건물명 견줌 (`정자동백궁프라자1차지하1층` → 정자동) · 동+번지 (`이매동106-6` → 이매동)
        assertEquals("정자동", PlacePick.leadingTown("정자동백궁프라자1차지하1층"))
        assertEquals("이매동", PlacePick.leadingTown("이매동106-6"))
        assertEquals("역삼동", PlacePick.leadingTown("역삼동 역삼아이파크207동"))
        assertEquals("정자동", PlacePick.leadingTown("정자동먹자골목"))
        // 동네 이름 하나뿐이거나 동네가 아닌 이름은 빈 글자
        assertEquals("", PlacePick.leadingTown("정자동"))
        assertEquals("", PlacePick.leadingTown("분당정자동"))
        assertEquals("가락동", PlacePick.leadingTown("가락동2주차장"))
        assertEquals("", PlacePick.leadingTown("역삼아이파크207동"))
        assertEquals("", PlacePick.leadingTown("내정로107번길"))
        assertEquals("", PlacePick.leadingTown("설화고등학교"))
        assertEquals("", PlacePick.leadingTown("경기 성남시 분당구 정자동 159-1"))
        assertEquals("", PlacePick.leadingTown(""))
        assertEquals("", PlacePick.leadingTown(null))
    }

    // ============================================================ v1.1.50 — 주소의 시·군·구 단서
    // 실기기 2026-12-29 04:34: ⑥ `창곡동 → 다산동`(카카오T · 14.6km · 44,000원) 이 서울 중구 다산동으로 찍혔다.
    // 콜카드에 `경기 남양주시 다산동` 주소가 있었는데도 동 이름(다산동)만 견줘 서울 후보를 통과시켰다.

    @Test
    fun `v1_1_50 - 주소에 적힌 시·도·시·군·구를 단서로 빼낸다`() {
        assertEquals(listOf("경기", "남양주시"), PlacePick.adminHints("경기 남양주시 다산동 4152-1"))
        assertEquals(listOf("서울", "강남구"), PlacePick.adminHints("서울 강남구 역삼동)역삼아이파크207동"))
        assertEquals(listOf("경기도", "성남시", "분당구"), PlacePick.adminHints("경기도 성남시 분당구 정자동 159-1"))
        // 동·읍·면 이름만 있으면 시·군·구 단서는 없다
        assertEquals(emptyList<String>(), PlacePick.adminHints("다산동"))
        assertEquals(emptyList<String>(), PlacePick.adminHints("정자동백궁프라자1차지하1층"))
        assertEquals(emptyList<String>(), PlacePick.adminHints("내정로107번길"))
        assertEquals(emptyList<String>(), PlacePick.adminHints(null))
    }

    @Test
    fun `v1_1_50 - 역변환 주소가 이름에 적힌 시·군·구와 같은 지역인지 본다`() {
        val hints = PlacePick.adminHints("경기 남양주시 다산동 4152-1")
        assertTrue(PlacePick.regionMatchesHint("경기도 남양주시 다산동 4152-1", hints))
        // 서울 중구 다산동은 동 이름만 같을 뿐 다른 지역이다
        assertTrue(!PlacePick.regionMatchesHint("서울특별시 중구 다산동 100", hints))
        assertTrue(!PlacePick.regionMatchesHint("", hints))
        // 끝 행정 글자가 달라도 뿌리가 같으면 같은 지역 (`경기도` ↔ `경기`, `남양주시` ↔ `남양주`)
        assertTrue(PlacePick.regionMatchesHint("경기 남양주 다산동", hints))
        // 주소 꼴 이름에는 다른 시를 앞에 붙이지 않는다
        assertNull(PlacePick.qualified("성남시 수정구", "경기 남양주시 다산동 4152-1"))
        assertEquals("성남시 시흥동", PlacePick.qualified("성남시", "시흥동"))
    }

    // ============================================================ v1.1.51 — 붙여 쓴 시·군·구 접두어
    // 실기기 2026-12-29 05:19: ③ `용인구갈동 → 고산동`(콜마너 · 50,000원). 콜마너 `고객정보` 원문은
    //  `광주고산동.오포자이디오브4블록405동|` — 시·군 `광주` 가 띄어쓰기·`시` 없이 붙어 있어
    //  v1.1.50 의 `adminHints` 가 `[]` 를 돌려주었고, 의정부시 고산동이 확인됨으로 통과됐다.

    @Test
    fun `v1_1_51 - 붙여 쓴 시·군·구 접두어를 단서로 꺼낸다`() {
        assertEquals(listOf("광주"), PlacePick.adminHints("광주고산동.오포자이디오브4블록405동|"))
        assertEquals(listOf("용인"), PlacePick.adminHints("용인구갈동.기흥ICT밸리A동||"))
        assertEquals(listOf("남양주"), PlacePick.adminHints("남양주별내동"))
        assertEquals(listOf("의정부"), PlacePick.adminHints("의정부민락동"))
        assertEquals(listOf("성남"), PlacePick.adminHints("성남정자동"))
        assertEquals(listOf("수원"), PlacePick.adminHints("수원영통동"))
        assertEquals(listOf("화성"), PlacePick.adminHints("화성반송동"))
        assertEquals(listOf("고양"), PlacePick.adminHints("고양일산동"))
        assertEquals(listOf("구리"), PlacePick.adminHints("구리인창동"))
    }

    @Test
    fun `v1_1_51 - 붙여 쓴 접두어가 아닌 이름에서는 단서를 지어내지 않는다`() {
        // 동 이름이 앞에 있고 숫자가 붙은 긴 건물 이름 · 시설 이름은 시·군·구 접두어가 아니다
        assertEquals(emptyList<String>(), PlacePick.adminHints("정자동백궁프라자1차지하1층"))
        assertEquals(emptyList<String>(), PlacePick.adminHints("이매동106-6"))
        assertEquals(emptyList<String>(), PlacePick.adminHints("힐튼호텔서울판교"))
        // `광주고`·`용인구` 같은 꼬리 일부가 아니라 가장 긴 뿌리를 고른다
        assertEquals(listOf("남양주"), PlacePick.gluedHints("남양주별내동"))
        assertEquals(listOf("구리"), PlacePick.gluedHints("구리인창동"))
        assertEquals(emptyList<String>(), PlacePick.gluedHints("별내동"))
        assertEquals(emptyList<String>(), PlacePick.gluedHints(null))
    }

    @Test
    fun `v1_1_51 - 붙여 쓴 단서로 의정부 고산동을 거르고 광주 고산동을 받는다`() {
        val hints = PlacePick.adminHints("광주고산동.오포자이디오브4블록405동|")
        assertTrue(PlacePick.regionMatchesHint("경기도 광주시 고산동 705", hints))
        assertTrue(!PlacePick.regionMatchesHint("경기도 의정부시 고산동 987-5", hints))
        // 붙여 쓴 주소에도 다른 시를 앞에 붙이지 않는다
        assertNull(PlacePick.qualified("용인시 기흥구", "광주고산동.오포자이디오브4블록405동|"))
    }

    @Test
    fun `v1_1_51 - 단서와 동 이름을 붙여 다시 물어볼 질의를 만든다`() {
        // v1.1.52 — `광주` 는 광주광역시와 이름이 겹치는 시·군이라 도까지 붙인 질의(`경기 광주시 고산동`·
        //  `경기도 광주시 고산동`)도 함께 만든다
        assertEquals(
            listOf("광주 고산동", "광주시 고산동", "경기 광주시 고산동", "경기도 광주시 고산동"),
            PlacePick.hintTownQueries("광주고산동.오포자이디오브4블록405동|", "고산동")
        )
        assertEquals(
            listOf("용인 구갈동", "용인시 구갈동"),
            PlacePick.hintTownQueries("용인구갈동.기흥ICT밸리A동||", "구갈동")
        )
        // 띄어 쓴 주소 꼴은 준 꼴 그대로 만든다
        assertEquals(
            listOf("남양주 다산동", "남양주시 다산동"),
            PlacePick.hintTownQueries("경기 남양주시 다산동 4152-1", "다산동")
        )
        assertEquals(
            listOf("서울 역삼동", "서울시 역삼동", "강남 역삼동", "강남구 역삼동"),
            PlacePick.hintTownQueries("서울 강남구 역삼동)역삼아이파크207동", "역삼동")
        )
        // 도 단위 뿌리(경기)만 있는 이름과 단서 없는 이름은 질의를 만들지 않는다
        assertEquals(emptyList<String>(), PlacePick.hintTownQueries("경기 고산동", "고산동"))
        assertEquals(emptyList<String>(), PlacePick.hintTownQueries("정자동", "정자동"))
        assertEquals(emptyList<String>(), PlacePick.hintTownQueries("광주고산동", ""))
    }

    // ============================================================ v1.1.52 — 광역시 이름과 겹치는 `광주`
    // v1.1.51 의 `광주 고산동`·`광주시 고산동` 질의는 기기 Geocoder 가 광주광역시로 해석해 120km 컷에 걸려 버릴 수 있다.

    @Test
    fun `v1_1_52 - 광역시와 겹치는 광주는 도까지 붙인 질의를 함께 만들고 광주광역시를 적은 이름에는 안 붙인다`() {
        assertEquals(
            listOf("광주 고산동", "광주시 고산동", "경기 광주시 고산동", "경기도 광주시 고산동"),
            PlacePick.hintTownQueries("광주고산동.오포자이디오브4블록405동|", "고산동")
        )
        // 띄어 쓴 `광주시 고산동` 도 같은 도 질의를 함께 묻고, 자기 자신은 뺀다
        assertEquals(
            listOf("광주 고산동", "경기 광주시 고산동", "경기도 광주시 고산동"),
            PlacePick.hintTownQueries("광주시 고산동", "고산동")
        )
        // 광역시를 분명히 적은 이름에는 경기도 광주시 질의를 더하지 않는다
        assertEquals(
            listOf("광주 고산동"),
            PlacePick.hintTownQueries("광주광역시 고산동", "고산동")
        )
        // 겹치지 않는 시·군(용인·남양주)은 종전 그대로
        assertEquals(
            listOf("용인 구갈동", "용인시 구갈동"),
            PlacePick.hintTownQueries("용인구갈동.기흥ICT밸리A동||", "구갈동")
        )
        assertEquals(
            listOf("남양주 다산동", "남양주시 다산동"),
            PlacePick.hintTownQueries("경기 남양주시 다산동 4152-1", "다산동")
        )
    }

    // ============================================================ v1.1.58 — 시·군 접두어가 붙은 도로명
    // 1/1 동선 지도 ① `정자동 → 광주탄벌길`(로지) · ② `송정동 → 용인양지로63번길`(콜마너) 도착지가 사라졌다.
    // 콜 앱이 시·군 이름을 도로명 앞에 붙여 보낸 글자 — 진짜 도로는 `탄벌길`(광주시 탄벌동) · `양지로63번길`(용인시 처인구 양지읍).

    @Test
    fun `v1_1_58 - 도로명 앞 시·군·생활권 접두어를 떼어 단서와 도로 이름으로 나눈다`() {
        assertEquals(PlacePick.RoadSplit("광주", "탄벌길"), PlacePick.roadSplit("광주탄벌길"))
        assertEquals(PlacePick.RoadSplit("용인", "양지로63번길"), PlacePick.roadSplit("용인양지로63번길"))
        // 다른 비슷한 도로명도 같이 살린다
        assertEquals(PlacePick.RoadSplit("성남", "판교로"), PlacePick.roadSplit("성남판교로"))
        assertEquals(PlacePick.RoadSplit("용인", "수지로"), PlacePick.roadSplit("용인수지로"))
        assertEquals(PlacePick.RoadSplit("수원", "광교로"), PlacePick.roadSplit("수원광교로"))
        assertEquals(PlacePick.RoadSplit("화성", "반월로"), PlacePick.roadSplit("화성반월로"))
        assertEquals(PlacePick.RoadSplit("성남", "판교로"), PlacePick.roadSplit("성남시판교로"))
        // 띄어 쓴 꼴도 같은 조각으로
        assertEquals(PlacePick.RoadSplit("용인", "양지로63번길"), PlacePick.roadSplit("용인 양지로63번길"))
        assertEquals(PlacePick.RoadSplit("성남", "판교로"), PlacePick.roadSplit("성남시 판교로"))
        assertEquals(PlacePick.RoadSplit("용인", "양지로63번길"), PlacePick.roadSplit("경기도 용인시 처인구 양지로63번길"))
        // 생활권 접두어 (`분당수서로` → 분당 + 수서로)
        assertEquals(PlacePick.RoadSplit("분당", "수서로"), PlacePick.roadSplit("분당수서로"))
        // 접두어가 없거나, 떼고 나면 도로 이름 꼴이 아니면 떼지 않는다 — 오매칭 방지
        assertNull("접두어가 없는 도로명", PlacePick.roadSplit("내정로107번길"))
        assertNull("수레실길", PlacePick.roadSplit("수레실길"))
        assertNull("중부대로", PlacePick.roadSplit("중부대로"))
        assertNull("성남대로 → 떼면 `대로` (도로가 아니다)", PlacePick.roadSplit("성남대로"))
        assertNull("광주대로 → 떼면 `대로`", PlacePick.roadSplit("광주대로"))
        assertNull("의정부대로 → 떼면 `대로`", PlacePick.roadSplit("의정부대로"))
        assertNull("성남로 → 떼면 `로`", PlacePick.roadSplit("성남로"))
        assertNull("도로명이 아닌 이름", PlacePick.roadSplit("정자동"))
        assertNull(PlacePick.roadSplit(""))
        assertNull(PlacePick.roadSplit(null))
    }

    @Test
    fun `v1_1_58 - 뗀 도로 이름으로 주소를 견주고 접두어는 지역 단서로 쓴다`() {
        // 도로 토막 — 접두어를 뗀 진짜 도로 이름
        assertEquals("탄벌길", PlacePick.roadToken("광주탄벌길"))
        assertEquals("양지로63번길", PlacePick.roadToken("용인양지로63번길"))
        // 기존 도로명은 그대로
        assertEquals("내정로107번길", PlacePick.roadToken("내정로107번길"))
        // 진짜 주소(`경기도 광주시 탄벌길 12`)에 그 도로가 있다 — 예전에는 `광주탄벌길` 통째로 견줘 REJECTED 됐다
        assertTrue(PlacePick.roadInAddress("광주탄벌길", "경기도 광주시 탄벌길 12 (탄벌동)"))
        assertTrue(PlacePick.roadInAddress("용인양지로63번길", "경기도 용인시 처인구 양지읍 양지로63번길 14 (양지리)"))
        assertTrue(PlacePick.roadInAddress("성남판교로", "경기도 성남시 분당구 판교로 242 (삼평동)"))
        // 다른 도로·다른 동네 주소는 아니다
        assertTrue(!PlacePick.roadInAddress("광주탄벌길", "경기도 광주시 송정동 12"))
        assertTrue(!PlacePick.roadInAddress("광주탄벌길", "광주광역시 북구 용봉동 12"))
        // 다른 시에 같은 이름의 도로가 있어도 시·군 단서가 다르면 버린다 (`용인` ↔ 안산시 주소)
        assertTrue(
            !PlacePick.regionMatchesHint(
                "경기도 안산시 단원구 양지로63번길 5 (고잔동)",
                PlacePick.adminHints("용인양지로63번길")
            )
        )
        assertTrue(
            PlacePick.regionMatchesHint(
                "경기도 용인시 처인구 양지읍 양지로63번길 14 (양지리)",
                PlacePick.adminHints("용인양지로63번길")
            )
        )
        // 시·군 접두어는 지역 단서로도 쓰인다
        assertEquals(listOf("광주"), PlacePick.adminHints("광주탄벌길"))
        assertEquals(listOf("용인"), PlacePick.adminHints("용인양지로63번길"))
        assertEquals(emptyList<String>(), PlacePick.adminHints("내정로107번길"))
        assertEquals(emptyList<String>(), PlacePick.adminHints("성남대로"))
        // 진짜 `성남대로` 주소는 전체 이름 그대로 견줘야 한다
        assertTrue(PlacePick.roadInAddress("성남대로", "경기도 성남시 수정구 성남대로 1234 (태평동)"))
    }

    @Test
    fun `v1_1_58 - 도로 뿌리는 숫자·번길 앞 토막이고 도로 조각만 있는 꼬리는 분리하지 않는다`() {
        assertEquals("탄벌", PlacePick.roadStem("탄벌길"))
        assertEquals("양지", PlacePick.roadStem("양지로63번길"))
        assertEquals("내정", PlacePick.roadStem("내정로107번길"))
        assertEquals("대왕판교", PlacePick.roadStem("대왕판교로"))
        // `광주`+`탄벌길` 만 남기고 `광주탄`+`벌길` 같은 도로 조각은 만들지 않는다
        assertEquals(listOf(PlacePick.RegionSplit("광주", "탄벌길")), PlacePick.regionSplits("광주탄벌길"))
        assertEquals(listOf("광주 탄벌길"), PlacePick.splitQueries(PlacePick.RegionSplit("광주", "탄벌길")))
        // `성남대로` 는 `성남 대로` 로 나누지 않는다
        assertTrue(PlacePick.regionSplits("성남대로").isEmpty())
    }
}
