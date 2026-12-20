package com.youngsu.daeriledger.data

import com.youngsu.daeriledger.auto.AutoRideBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * v1.0.67 — `떴던 콜`·`잡은 콜` 카드·알림에 **역산한 원금**을 보여 준다.
 *
 * 사용자 2026-12-08 캡처(`51590`): `티맵 대리 · 정자동 → 서현동 · 19,200원` 이 목록에 그대로 떠 있었고
 * 장부에는 24,000원으로 들어간다. 사용자: `"그리고 카카오나 티맵 여기 뜰 때도 역산해서 띄워줘"`.
 *
 * 핵심은 **이중 역산이 없다는 것** — 저장값(화면 금액)은 그대로 두고 보여 줄 때만 역산하므로,
 * 카드에 보이는 금액과 `장부 등록` 으로 만들어진 기록의 총매출이 같은 값이어야 한다.
 */
class CallAmountsTest {

    private fun call(
        platformId: String,
        amount: Int,
        payment: PaymentType = PaymentType.CASH
    ): SeenCall = SeenCall(
        id = 1L,
        capturedAt = 1_000L,
        programId = platformId,
        programLabel = Platforms.label(platformId),
        fromPlace = "정자동",
        toPlace = "서현동",
        amount = amount,
        payment = payment,
        status = CallStatus.DROPPED
    )

    /** 그 플랫폼의 기본 설정 — 수수료율과 차감 후 금액 표시 여부 */
    private fun def(platformId: String): PlatformDef = Platforms.byId(platformId)

    private fun shown(call: SeenCall, feePercent: Double = def(call.programId).defaultFeePercent): Int =
        CallAmounts.shown(call, feePercent, def(call.programId).defaultNetShown)

    @Test
    fun `티맵 19,200원은 후불이라 24,000원으로 보여 준다`() {
        // `실수익 19,200P` 처럼 수수료를 뗀 금액을 보여 주는 티맵 콜은 후불이다
        assertEquals(24_000, shown(call("tmap", 19_200, PaymentType.CARD)))
    }

    @Test
    fun `카카오T 후불 금액은 역산하고 현금 콜은 그대로 보여 준다`() {
        // v1.0.65 규칙 그대로 — 후불만 화면 금액이 수수료 차감 후 금액이다
        assertEquals(26_375, shown(call("kakao", 21_100, PaymentType.CARD)))
        assertEquals(26_375, shown(call("kakao", 21_100, PaymentType.UNPAID)))
        // 현금 50,000원은 손님에게 그대로 받는 총 요금 — 역산하면 62,500원이 되어 버린다
        assertEquals(50_000, shown(call("kakao", 50_000, PaymentType.CASH)))
    }

    @Test
    fun `티맵은 현금 콜을 역산하지 않고 후불만 역산한다`() {
        // v1.1.33 — 티맵 현금 콜의 `고객에게 받을 현금 29,000원` 은 손님에게 그대로 받는 총 요금이다
        assertEquals(29_000, shown(call("tmap", 29_000, PaymentType.CASH)))
        // 티맵 후불과 핸들은 결제 수단과 상관없이 기존 규칙(÷0.8) 그대로다 (v1.0.65)
        assertEquals(30_000, shown(call("tmap", 24_000, PaymentType.CARD)))
        assertEquals(24_000, shown(call("handle", 19_200, PaymentType.CASH)))
    }

    @Test
    fun `로지·콜마너·아이콘·개인콜은 화면 금액이 이미 총매출이라 그대로 보여 준다`() {
        listOf("roji", "colmaner", "icon", "personal", "daegusarang").forEach { id ->
            assertEquals(id, 50_000, shown(call(id, 50_000)))
        }
    }

    @Test
    fun `금액 0원 콜과 수수료율 0퍼센트는 그대로 둔다`() {
        assertEquals(0, shown(call("tmap", 0, PaymentType.CARD)))
        assertEquals(19_200, shown(call("tmap", 19_200, PaymentType.CARD), feePercent = 0.0))
    }

    @Test
    fun `설정에서 수수료율을 바꾸면 보이는 금액도 그 율로 역산한다`() {
        // 설정 → 플랫폼 수수료에서 티맵을 30%로 바꾼 기기
        assertEquals(27_429, shown(call("tmap", 19_200, PaymentType.CARD), feePercent = 30.0))
    }

    @Test
    fun `설정에서 차감 후 금액 표시를 끄면 역산하지 않는다`() {
        val tmap = call("tmap", 19_200, PaymentType.CARD)
        assertEquals(19_200, CallAmounts.shown(tmap, feePercent = 20.0, netShown = false))
    }

    // ------------------------------------------------------------ 이중 역산 없음

    /**
     * 카드에 보이는 금액 = 장부에 들어가는 총매출.
     * 보이는 값을 다시 역산하면(이중 역산) 30,000원이 되므로 그 값이 아니어야 한다.
     */
    @Test
    fun `카드에 보이는 금액과 장부에 들어가는 총매출이 같다`() {
        val tmapCall = call("tmap", 19_200, PaymentType.CARD)
        val shown = shown(tmapCall)
        val ride = AutoRideBuilder.build(
            terms = AutoRideBuilder.Terms(
                programId = tmapCall.programId,
                feePercent = def("tmap").defaultFeePercent,
                tipFeePercent = 20.0,
                insurancePerCall = 1_168,
                employmentPercent = 3.3,
                netShown = def("tmap").defaultNetShown
            ),
            amount = tmapCall.amount,
            capturedAt = tmapCall.capturedAt,
            fromPlace = tmapCall.fromPlace,
            viaPlace = tmapCall.viaPlace,
            toPlace = tmapCall.toPlace,
            cutoffHour = 12,
            payment = tmapCall.payment
        )
        assertEquals(shown, ride.gross)
        assertEquals(24_000, ride.gross)
        // 저장값을 원금으로 바꿔 다시 역산하는 사고(이중 역산)가 나면 30,000원이 된다
        assertNotEquals(Payout.grossFromNet(shown, 20.0), ride.gross)
    }

    @Test
    fun `카카오T 현금 콜은 보이는 금액도 장부 총매출도 50,000원 그대로다`() {
        val cash = call("kakao", 50_000, PaymentType.CASH)
        val ride = AutoRideBuilder.build(
            terms = AutoRideBuilder.Terms(
                programId = cash.programId,
                feePercent = 20.0,
                tipFeePercent = 20.0,
                insurancePerCall = 0,
                employmentPercent = 3.3,
                netShown = def("kakao").defaultNetShown
            ),
            amount = cash.amount,
            capturedAt = cash.capturedAt,
            fromPlace = cash.fromPlace,
            viaPlace = cash.viaPlace,
            toPlace = cash.toPlace,
            cutoffHour = 12,
            payment = cash.payment
        )
        assertEquals(shown(cash), ride.gross)
        assertEquals(50_000, ride.gross)
    }

    @Test
    fun `티맵 현금 콜은 보이는 금액도 장부 총매출도 29,000원 그대로다`() {
        // 사용자 2026-12-21 제보 — 00:38 정자동 → 이매동, `고객에게 받을 현금 29,000원`
        val cash = call("tmap", 29_000, PaymentType.CASH)
        val ride = AutoRideBuilder.build(
            terms = AutoRideBuilder.Terms(
                programId = cash.programId,
                feePercent = 20.0,
                tipFeePercent = 20.0,
                insurancePerCall = 0,
                employmentPercent = 0.0,
                netShown = def("tmap").defaultNetShown
            ),
            amount = cash.amount,
            capturedAt = cash.capturedAt,
            fromPlace = cash.fromPlace,
            viaPlace = cash.viaPlace,
            toPlace = cash.toPlace,
            cutoffHour = 12,
            payment = cash.payment
        )
        assertEquals(shown(cash), ride.gross)
        assertEquals(29_000, ride.gross)
        assertEquals(5_800, ride.feeAmount)
        assertEquals(23_200, ride.net)
    }
}
