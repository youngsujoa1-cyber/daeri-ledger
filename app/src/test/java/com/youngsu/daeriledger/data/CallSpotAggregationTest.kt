package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 떴던 콜 출발지 제보가 **50m 정밀 핀**과 **500m 동네 핫스팟** 중 어디에 쓰이는지 (v1.0.51).
 *
 * 사용자: 지점명이 있으면 두 집계 모두, 동 이름만 있으면 핀 뭉침을 막기 위해 동네 핫스팟에만.
 */
class CallSpotAggregationTest {

    private fun report(
        name: String,
        lat: Double,
        lng: Double,
        device: String,
        address: String,
        at: Long = 1_000_000L
    ) = SpotReport(
        name = name,
        lat = lat,
        lng = lng,
        address = address,
        // 떴던 콜도 운행 GPS 와 같은 시간대 표식을 쓴다 — 예전 앱이 직접 제보로 오해하지 않게
        note = SpotTimeBands.encodeNote("", 22),
        deviceHash = device,
        createdAt = at
    )

    @Test
    fun `단계 표식 - 지점 콜과 동네 콜을 가른다`() {
        val pin = report("정자동 힐튼호텔", 37.36, 127.11, "dev1", SpotAggregator.LEVEL_PIN)
        val dong = report("정자동", 37.36, 127.11, "dev1", SpotAggregator.LEVEL_DONG)

        assertTrue(pin.callBand)
        assertTrue(pin.callPrecise)
        assertFalse(pin.callAreaOnly)
        assertTrue(dong.callBand)
        assertFalse(dong.callPrecise)
        assertTrue(dong.callAreaOnly)
        // 단계 표식은 주소가 아니다 — 실제 주소가 있는 제보는 그대로 읽는다
        val direct = report("콜밭", 37.36, 127.11, "dev1", "경기 성남시 분당구 정자동 189-7")
        assertFalse(direct.callBand)
        assertEquals("경기 성남시 분당구 정자동 189-7", direct.address)
        // 시간대는 예전과 같이 note 에서 읽는다
        assertEquals(22, pin.band)
        assertTrue(pin.rideBand)
        assertNull(SpotTimeBands.bandOf("강남역 앞"))
    }

    @Test
    fun `지점 콜 제보 3명은 50m 핀과 동네 핫스팟 양쪽에 쓰인다`() {
        val reports = (1..3).map { i ->
            report("정자동 힐튼호텔서울판교", 37.3603 + i * 0.0001, 127.1138, "dev$i", SpotAggregator.LEVEL_PIN)
        }

        val state = SpotAggregator.aggregate(reports, nowHour = 22)

        assertTrue("지점은 50m 정밀 핀이 되어야 해요", state.added.any { it.direct && !it.hotspot })
        assertTrue("지점은 시간대 핫스팟에도 보태져야 해요", state.added.any { it.hotspot })
        assertEquals("정자동 힐튼호텔서울판교", state.added.first { it.direct }.name)
        assertEquals("단계 표식이 주소로 새어 나오면 안 돼요", "", state.added.first { it.direct }.address)
    }

    @Test
    fun `동 이름만 있는 콜 제보는 50m 핀을 만들지 않는다`() {
        val reports = (1..3).map { i ->
            report("정자동", 37.3603 + i * 0.0001, 127.1138, "dev$i", SpotAggregator.LEVEL_DONG)
        }

        val state = SpotAggregator.aggregate(reports, nowHour = 22)

        assertFalse("동 이름만으로 50m 핀을 만들면 한 점에 핀이 뭉친다", state.added.any { it.direct })
        assertTrue("동네 시간대 핫스팟으로는 쓰인다", state.added.any { it.hotspot })
    }

    @Test
    fun `운행 GPS 제보는 지금처럼 핫스팟에만 쓰인다`() {
        val reports = (1..3).map { i ->
            report("정자동", 37.3603 + i * 0.0001, 127.1138, "dev$i", "")
        }

        val state = SpotAggregator.aggregate(reports, nowHour = 22)

        assertFalse(state.added.any { it.direct })
        assertTrue(state.added.any { it.hotspot })
    }
}
