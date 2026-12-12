package com.youngsu.daeriledger.util

import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 운행 기록 **목록**은 동 단위로 짧게, **상세**는 원문 그대로 (v1.0.38 사용자 요청).
 *
 * 사용자: `"목록에는 동만 보이게, 안으로 들어가면 전체가 다 보이게"`.
 * 실기기에서 자동으로 잡은 콜이 `경기 하남시 덕풍동 카/하남덕풍동하남양꼬치` 처럼 길게 찍혀
 * 목록 카드가 넘쳤다.
 */
class RideListLabelTest {

    private fun ride(from: String, to: String, via: String = "") = Ride(
        businessDay = java.time.LocalDate.of(2026, 12, 1),
        timeMillis = 0L,
        platformId = "roji",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = 25_000,
        feePercent = 20.0,
        feeAmount = 5_000,
        tip = 0,
        insuranceAmount = 1_500,
        fromPlace = from,
        viaPlace = via,
        toPlace = to
    )

    @Test
    fun `목록 카드는 동 단위로 줄인다`() {
        assertEquals("덕풍동", RideListLabel.shortPlace("경기 하남시 덕풍동 카/하남덕풍동하남양꼬치"))
        assertEquals("성내동", RideListLabel.shortPlace("서울 강동구 성내동 성내동 404-24"))
        assertEquals("개포동", RideListLabel.shortPlace("서울 강남구 개포동"))
        assertEquals("송정동", RideListLabel.shortPlace("이천시 송정동 340-3"))
        assertEquals("진리동", RideListLabel.shortPlace("이천시 진리동 26-2"))
        assertEquals("정자동", RideListLabel.shortPlace("성남시 분당구 정자동 96-1 준코뮤직타운 정자점"))
    }

    @Test
    fun `경로는 동끼리 이어 준다`() {
        val label = RideListLabel.route(
            ride("경기 하남시 덕풍동 카/하남덕풍동하남양꼬치", "서울 강동구 성내동 성내동 404-24")
        )
        assertEquals("덕풍동 → 성내동", label)
    }

    @Test
    fun `경유지가 있으면 순서대로 보여 준다`() {
        val label = RideListLabel.route(
            ride("경기 하남시 덕풍동", "서울 강동구 성내동", via = "성남시 분당구 정자동")
        )
        assertEquals("덕풍동 → 정자동 → 성내동", label)
    }

    @Test
    fun `동을 못 찾으면 원문을 그대로 둔다`() {
        // 프로그램 이름만 있거나 도로명만 있는 기록 — 빈 줄을 만들지 않는다
        assertEquals("탁송)ⓓ탁/전기/대구", RideListLabel.shortPlace("탁송)ⓓ탁/전기/대구"))
        assertEquals("카카오T 대리", RideListLabel.shortPlace("카카오T 대리"))
        assertEquals("", RideListLabel.shortPlace("   "))
        assertEquals("탁송)ⓓ탁/전기/대구 → 수원평동로100", RideListLabel.route(ride("탁송)ⓓ탁/전기/대구", "수원평동로100")))
    }

    @Test
    fun `리 로 끝나는 사람 이름은 동으로 줄이지 않는다`() {
        // 예전에 `카카오T 대리` 가 `대리` 로 줄어드는 실수를 막는다
        assertEquals("태평리", RideListLabel.shortPlace("태평리"))
        assertEquals("카카오T 대리", RideListLabel.shortPlace("카카오T 대리"))
    }

    @Test
    fun `기록에는 전체 주소가 그대로 남는다`() {
        // 목록만 줄이고 Ride 데이터는 원문을 보존한다 — 상세(수정) 화면이 이 값을 그대로 쓴다
        val saved = ride("경기 하남시 덕풍동 카/하남덕풍동하남양꼬치", "서울 강동구 성내동 성내동 404-24")
        assertEquals("경기 하남시 덕풍동 카/하남덕풍동하남양꼬치", saved.fromPlace)
        assertEquals("서울 강동구 성내동 성내동 404-24", saved.toPlace)
        assertEquals(
            "경기 하남시 덕풍동 카/하남덕풍동하남양꼬치 → 서울 강동구 성내동 성내동 404-24",
            saved.routeLabel
        )
        assertEquals("덕풍동 → 성내동", RideListLabel.route(saved))
    }
}
