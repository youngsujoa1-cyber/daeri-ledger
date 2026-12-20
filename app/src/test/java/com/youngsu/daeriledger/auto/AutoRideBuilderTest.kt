package com.youngsu.daeriledger.auto

import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Payout
import com.youngsu.daeriledger.data.Platforms
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * 콜 금액 → 운행 기록. 기존 `대리장부` v1.0.33 의 계산 규칙이 **그대로** 쓰이는지 확인한다.
 * (화면에서 읽은 금액이 플랫폼에 따라 총매출일 수도, 수수료 차감 후 금액일 수도 있다)
 */
class AutoRideBuilderTest {

    private val late = BizTime.millisOf(LocalDate.of(2026, 11, 30), LocalTime.of(23, 10))
    private val early = BizTime.millisOf(LocalDate.of(2026, 12, 1), LocalTime.of(2, 30))

    private fun terms(platformId: String, tipPercent: Double = 20.0) = AutoRideBuilder.Terms(
        programId = platformId,
        feePercent = 20.0,
        tipFeePercent = tipPercent,
        insurancePerCall = 1_500,
        employmentPercent = 0.0,
        netShown = Platforms.byId(platformId).defaultNetShown
    )

    @Test
    fun `v1_0_52 - 카카오T 배정 화면의 30,400 P 는 총매출 38,000원 기록이 된다`() {
        // 실기기 2026-12-03 20:33 — `배정 완료` 화면 `카드 | 확정 | 30,400 P | 법인`
        // v1.0.65 — 금액 뒤 `P` 는 후불 표시라 그대로 ÷0.8 역산한다
        val ride = AutoRideBuilder.build(
            terms = terms("kakao"),
            amount = 30_400,
            capturedAt = late,
            fromPlace = "백현동",
            viaPlace = "",
            toPlace = "경기 용인 기흥구 언남동",
            cutoffHour = 12,
            payment = PaymentType.CARD
        )
        assertEquals(38_000, ride.gross)
        assertEquals(7_600, ride.feeAmount)
        assertEquals(30_400, ride.net)
        assertEquals("백현동", ride.fromPlace)
        assertEquals("언남동", ride.toPlace)
    }

    @Test
    fun `카카오T 후불 콜은 화면 금액이 차감 후 금액이라 총매출을 역산한다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("kakao"),
            amount = 20_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "역삼역",
            cutoffHour = 12,
            payment = PaymentType.CARD
        )
        assertEquals(25_000, ride.gross)
        assertEquals(5_000, ride.feeAmount)
        // 카카오T 는 건당 보험료가 붙지 않는다
        assertEquals(0, ride.insuranceAmount)
        assertEquals(20_000, ride.net)
    }

    @Test
    fun `로지는 화면 금액이 총매출이고 건당 보험료가 빠진다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("roji"),
            amount = 45_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "역삼역",
            cutoffHour = 12
        )
        assertEquals(45_000, ride.gross)
        assertEquals(9_000, ride.feeAmount)
        assertEquals(Payout.perCallInsuranceFor("roji", 1_500), ride.insuranceAmount)
        assertEquals(45_000 - 9_000 - ride.insuranceAmount, ride.net)
    }

    @Test
    fun `개인콜은 수수료도 보험·세금도 붙지 않는다`() {
        val ride = AutoRideBuilder.build(
            terms = AutoRideBuilder.Terms(
                programId = "personal",
                feePercent = 0.0,
                tipFeePercent = 20.0,
                insurancePerCall = 1_500,
                employmentPercent = 3.3,
                netShown = false
            ),
            amount = 30_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "역삼역",
            cutoffHour = 12
        )
        assertEquals(30_000, ride.gross)
        assertEquals(0, ride.feeAmount)
        assertEquals(0, ride.insuranceAmount)
        assertEquals(30_000, ride.net)
    }

    @Test
    fun `고용·산재 세금이 설정돼 있으면 매출 기준으로 빠진다`() {
        val ride = AutoRideBuilder.build(
            terms = AutoRideBuilder.Terms(
                programId = "roji",
                feePercent = 20.0,
                tipFeePercent = 20.0,
                insurancePerCall = 0,
                employmentPercent = 3.3,
                netShown = false
            ),
            amount = 30_000,
            capturedAt = late,
            fromPlace = "A",
            viaPlace = "",
            toPlace = "B",
            cutoffHour = 12
        )
        assertEquals(990, ride.insuranceAmount) // 30,000 × 3.3%
        assertEquals(30_000 - 6_000 - 990, ride.net)
    }

    @Test
    fun `새벽 2시 30분 콜은 기준시각 12시에서 전날 영업일로 들어간다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("kakao"),
            amount = 20_000,
            capturedAt = early,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "역삼역",
            cutoffHour = 12
        )
        assertEquals(LocalDate.of(2026, 11, 30), ride.businessDay)
        assertEquals(early, ride.timeMillis)
    }

    @Test
    fun `경유지가 있으면 기록에도 남는다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("kakao"),
            amount = 20_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "서현역",
            toPlace = "수원역",
            cutoffHour = 12
        )
        assertEquals("정자동 → 서현역 → 수원역", ride.routeLabel)
    }

    // ============================================================ v1.0.45
    // 사용자: `"나중에 운행기록 등록할 때는 지역만 짧게 등록하자"`

    @Test
    fun `장부에는 지역명만 짧게 넣는다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("roji"),
            amount = 30_000,
            capturedAt = late,
            fromPlace = "24ⓚ■\\이의동 1379",
            viaPlace = "",
            toPlace = "김량장동 286",
            cutoffHour = 12
        )
        assertEquals("이의동", ride.fromPlace)
        assertEquals("김량장동", ride.toPlace)
        assertEquals(30_000, ride.gross)
    }

    @Test
    fun `콜 화면의 배지·요금 꼬리표가 붙은 도착지도 지역명만 남는다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("tmap"),
            amount = 16_000,
            capturedAt = late,
            fromPlace = "서빙고동",
            viaPlace = "",
            toPlace = "동작구 상도동 동작상도동906번지",
            cutoffHour = 12
        )
        assertEquals("서빙고동", ride.fromPlace)
        assertEquals("상도동", ride.toPlace)
    }

    // ============================================================ v1.0.55

    @Test
    fun `v1_0_55 - 화면에서 읽은 결제 수단이 운행 기록에 그대로 들어간다`() {
        val card = AutoRideBuilder.build(
            terms = terms("colmaner"),
            amount = 35_000,
            capturedAt = late,
            fromPlace = "수지구청지하주차장",
            viaPlace = "",
            toPlace = "삼동 뉴서울CC입구",
            cutoffHour = 12,
            payment = PaymentType.CARD
        )
        assertEquals(PaymentType.CARD, card.payment)
        assertEquals("후불", card.payment.label)

        // 결제 수단을 넘기지 않으면 지금까지처럼 현금
        val cash = AutoRideBuilder.build(
            terms = terms("colmaner"),
            amount = 35_000,
            capturedAt = late,
            fromPlace = "풍덕천동",
            viaPlace = "",
            toPlace = "삼동",
            cutoffHour = 12
        )
        assertEquals(PaymentType.CASH, cash.payment)
    }

    // ============================================================ v1.0.65
    // 사용자 2026-12-07: `"카카오T 현금 콜은 받는 금액 그대로가 총 요금이야"` —
    // 02:44 정자동 → 배곧동 카카오T 현금 콜의 50,000원이 62,500원으로 역산돼 저장되던 것을 고쳤다.

    @Test
    fun `v1_0_65 - 카카오T 현금 콜은 화면 금액이 총 요금이라 역산하지 않는다`() {
        val ride = AutoRideBuilder.build(
            terms = terms("kakao"),
            amount = 50_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "배곧동",
            cutoffHour = 12,
            payment = PaymentType.CASH
        )
        assertEquals(PaymentType.CASH, ride.payment)
        assertEquals(50_000, ride.gross)
        assertEquals(10_000, ride.feeAmount)
        assertEquals(0, ride.insuranceAmount)
        assertEquals(40_000, ride.net)
    }

    @Test
    fun `v1_0_65 - 카카오T 후불 콜은 기존대로 나누기 0_8 역산한다`() {
        // 실기기 02:04 울동 → 판교동 카카오T 후불 — 화면 21,100원 → 총매출 26,375원
        val ride = AutoRideBuilder.build(
            terms = terms("kakao"),
            amount = 21_100,
            capturedAt = late,
            fromPlace = "울동",
            viaPlace = "",
            toPlace = "판교동",
            cutoffHour = 12,
            payment = PaymentType.CARD
        )
        assertEquals(26_375, ride.gross)
        assertEquals(5_275, ride.feeAmount)
        assertEquals(21_100, ride.net)
    }

    @Test
    fun `v1_0_65 - 티맵 실수익 24,000P 는 P 가 후불 표시라 30,000원으로 역산한다`() {
        // 사용자 사진: 티맵콜 화면 하단 `실수익 24,000P`
        val ride = AutoRideBuilder.build(
            terms = terms("tmap"),
            amount = 24_000,
            capturedAt = late,
            fromPlace = "이의동",
            viaPlace = "",
            toPlace = "논현동",
            cutoffHour = 12,
            payment = PaymentType.CARD
        )
        assertEquals(PaymentType.CARD, ride.payment)
        assertEquals(30_000, ride.gross)
        assertEquals(6_000, ride.feeAmount)
        assertEquals(24_000, ride.net)
    }

    @Test
    fun `v1_1_33 - 티맵 현금은 역산하지 않고 핸들 현금은 기존 규칙 그대로 역산한다`() {
        // v1.1.33 — 2026-12-21 사용자 제보: 티맵 대리 현금 `고객에게 받을 현금 29,000원` 이
        //  29,000 ÷ 0.8 = 36,250원으로 저장되던 것을 고쳤다. 핸들은 기존 ÷0.8 역산 그대로다
        val tmap = AutoRideBuilder.build(
            terms = terms("tmap"),
            amount = 29_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "이매동",
            cutoffHour = 12,
            payment = PaymentType.CASH
        )
        assertEquals(29_000, tmap.gross)
        assertEquals(5_800, tmap.feeAmount)
        assertEquals(23_200, tmap.net)

        val handle = AutoRideBuilder.build(
            terms = terms("handle"),
            amount = 20_000,
            capturedAt = late,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "역삼역",
            cutoffHour = 12,
            payment = PaymentType.CASH
        )
        assertEquals(25_000, handle.gross)
    }
}
