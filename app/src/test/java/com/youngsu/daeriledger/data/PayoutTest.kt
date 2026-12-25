package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 순수익 계산기 — 역산 여부를 **결제 수단까지** 보고 정하는 규칙(v1.0.65)을 고정한다.
 *
 * 사용자 2026-12-07 제보: 02:44 정자동 → 배곧동 카카오T `현금` 콜에서 손님에게 그대로 받는
 * 50,000원이 `50,000 ÷ 0.8 = 62,500원` 으로 역산돼 장부에 들어갔다.
 * 카카오T 는 **후불(자동결제·카드)** 일 때만 화면 금액이 수수료 차감 후 금액이고,
 * **현금** 콜은 화면 금액이 손님에게 받는 총 요금이다.
 */
class PayoutTest {

    @Test
    fun `v1_0_65 - 카카오T 현금은 역산하지 않고 후불만 역산한다`() {
        assertFalse(Payout.netShownFor("kakao", true, PaymentType.CASH))
        assertTrue(Payout.netShownFor("kakao", true, PaymentType.CARD))
        // 미수금은 현장에서 받지 못한 후불이라 역산 대상 그대로 둔다
        assertTrue(Payout.netShownFor("kakao", true, PaymentType.UNPAID))
    }

    @Test
    fun `v1_1_33 - 티맵 현금은 역산하지 않고 후불만 역산한다`() {
        // 사용자 2026-12-21 제보: 00:38 정자동 → 이매동 티맵 대리 현금 `고객에게 받을 현금 29,000원`
        //  — 29,000 ÷ 0.8 = 36,250 으로 잘못 역산되던 버그의 회귀 시험
        assertFalse(Payout.netShownFor("tmap", true, PaymentType.CASH))
        assertTrue(Payout.netShownFor("tmap", true, PaymentType.CARD))
        assertTrue(Payout.netShownFor("tmap", true, PaymentType.UNPAID))
        // 핸들은 결제 수단과 상관없이 기존 규칙 그대로 ÷0.8 역산한다
        assertTrue(Payout.netShownFor("handle", true, PaymentType.CASH))
        // 총매출 플랫폼(로지·콜마너·아이콘·개인콜)은 결제 수단과 상관없이 역산하지 않는다
        assertFalse(Payout.netShownFor("roji", false, PaymentType.CARD))
        assertFalse(Payout.netShownFor("personal", false, PaymentType.CARD))
    }

    @Test
    fun `v1_1_33 - 티맵 현금 29,000원은 총매출 29,000원이고 수수료 5,800원 순수익 23,200원이다`() {
        // 실제 운행 화면: `고객에게 받을 현금 29,000원` / `실수익 23,200P`
        val cash = Payout.calculate(
            input = 29_000,
            tip = 0,
            feePercent = 20.0,
            tipFeePercent = 20.0,
            insurancePerCall = 0,
            employmentInsurancePercent = 0.0,
            netShown = Payout.netShownFor("tmap", true, PaymentType.CASH)
        )
        assertEquals(29_000, cash.gross)
        assertEquals(5_800, cash.fee)
        assertEquals(23_200, cash.net)
        // 역산하던 예전 값(36,250원)이 되지 않는다
        assertTrue(cash.gross != Payout.grossFromNet(29_000, 20.0))
    }

    @Test
    fun `v1_0_65 - 카카오T 현금 50,000원은 총매출 50,000원으로 남는다`() {
        // 62,500원으로 역산되던 버그의 회귀 시험 — 수수료 10,000(20%) · 세금은 설정값대로
        val cash = Payout.calculate(
            input = 50_000,
            tip = 0,
            feePercent = 20.0,
            tipFeePercent = 20.0,
            insurancePerCall = 0,
            employmentInsurancePercent = 3.3,
            netShown = Payout.netShownFor("kakao", true, PaymentType.CASH)
        )
        assertEquals(50_000, cash.gross)
        assertEquals(10_000, cash.fee)
        assertEquals(1_650, cash.insurance)
        assertEquals(38_350, cash.net)

        val card = Payout.calculate(
            input = 21_100,
            tip = 0,
            feePercent = 20.0,
            tipFeePercent = 20.0,
            insurancePerCall = 0,
            employmentInsurancePercent = 0.0,
            netShown = Payout.netShownFor("kakao", true, PaymentType.CARD)
        )
        assertEquals(26_375, card.gross)
        assertEquals(5_275, card.fee)
        assertEquals(21_100, card.net)
    }

    @Test
    fun `v1_0_65 - 티맵 실수익 24,000P 는 후불이라 총매출 30,000원이다`() {
        val ride = Payout.calculate(
            input = 24_000,
            tip = 0,
            feePercent = 20.0,
            tipFeePercent = 20.0,
            insurancePerCall = 0,
            employmentInsurancePercent = 0.0,
            netShown = Payout.netShownFor("tmap", true, PaymentType.CARD)
        )
        assertEquals(30_000, ride.gross)
        assertEquals(6_000, ride.fee)
        assertEquals(24_000, ride.net)
    }

    @Test
    fun `v1_1_40 - 티맵 보너스 실수익 42,400원은 총매출 53,000원 · 보험 전 순수익 42,400원이다`() {
        // 2026-12-26 00:41 제보 — `고객에게 받을 현금 48,000원` / `실수익 42,400P (보너스 포함)`.
        //  화면의 현금 48,000원을 그대로 총매출로 잡으면 티맵 지원금 4,000원이 사라진다.
        //  실수익 42,400원을 수수료 차감 후 금액으로 보면 42,400 ÷ 0.8 = 53,000원이다.
        val bonus = Payout.calculate(
            input = 42_400,
            tip = 0,
            feePercent = 20.0,
            tipFeePercent = 20.0,
            insurancePerCall = 0,
            employmentInsurancePercent = 0.0,
            netShown = Payout.netShownFor("tmap", true, PaymentType.CARD)
        )
        assertEquals(53_000, bonus.gross)
        assertEquals(10_600, bonus.fee)
        assertEquals(42_400, bonus.net)
        // 현금 48,000원이 그대로 총매출이 되던 예전 저장값이 아니다
        assertTrue(bonus.gross != 48_000)
        // 보험 3.3% 를 떼면 총매출·수수료는 그대로고 보험 1,749원 · 순수익 40,651원
        val taxed = Payout.calculate(
            input = 42_400,
            tip = 0,
            feePercent = 20.0,
            tipFeePercent = 20.0,
            insurancePerCall = 0,
            employmentInsurancePercent = 3.3,
            netShown = Payout.netShownFor("tmap", true, PaymentType.CARD)
        )
        assertEquals(53_000, taxed.gross)
        assertEquals(10_600, taxed.fee)
        assertEquals(1_749, taxed.insurance)
        assertEquals(40_651, taxed.net)
    }
}
