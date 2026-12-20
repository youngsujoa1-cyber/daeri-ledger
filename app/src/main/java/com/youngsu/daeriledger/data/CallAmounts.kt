package com.youngsu.daeriledger.data

/**
 * `떴던 콜` · `잡은 콜` 카드와 알림에 **보여 줄 금액** — 저장된 화면 금액은 그대로 두고 보여 줄 때만 원금으로 되돌린다 (v1.0.67).
 *
 * 카카오T(후불)·티맵·핸들은 콜 앱에 **수수료 20%를 뗀 금액**(실수령액)이 찍힌다. 장부에 넣을 때는
 * [Payout.fromNet] 이 `÷ (1 − 수수료율)` 로 총매출(원금)을 역산하는데, 목록에는 화면에 찍힌 금액이
 * 그대로 보여서 장부에 들어간 금액과 달라 보였다 — 사용자 2026-12-08 캡처(`51590`):
 * `티맵 대리 · 정자동 → 서현동 · 19,200원` 인데 장부에는 24,000원으로 들어간다. 사용자: `"그리고 카카오나 티맵 여기 뜰 때도 역산해서 띄워줘"`.
 *
 * **저장값([SeenCall.amount])은 화면 그대로 둔다 — 이중 역산이 없다.**
 *  · 목록에 원금을 저장하면 `장부 등록` 때 [AutoRideBuilder] 가 그 값을 다시 `÷ 0.8` 해 30,000원이 된다.
 *  · 중복 판정([SeenCallStore.findRecentDuplicate] 등)은 화면 금액을 견주므로, 저장값을 바꾸면 같은 콜이 두 줄로 갈라진다.
 * 그래서 **보여 줄 때만** 역산하고, 등록은 지금처럼 저장값에서 한 번만 역산한다 —
 * 화면에 보이는 금액(이 함수)과 장부에 들어가는 총매출([Ride.gross])이 같은 값이 된다.
 *
 * 역산 여부는 장부 등록과 **같은 규칙**([Payout.netShownFor])을 쓴다 — 카카오T·티맵 현금 콜은 화면 금액이
 * 손님에게 그대로 받는 총 요금이라 역산하지 않고(v1.0.65 · v1.1.33), 로지·콜마너·아이콘·개인콜은 원래 총매출이라 그대로 둔다.
 */
object CallAmounts {

    /**
     * 이 콜을 화면에 보여 줄 금액.
     * @param feePercent 그 플랫폼의 설정 수수료율([com.youngsu.daeriledger.settings.AppSettings.effectiveFeePercent])
     * @param netShown 그 플랫폼이 수수료 차감 후 금액을 보여 주는지([com.youngsu.daeriledger.settings.AppSettings.platformNetShown])
     */
    fun shown(call: SeenCall, feePercent: Double, netShown: Boolean): Int = shown(
        amount = call.amount,
        platformId = call.programId,
        feePercent = feePercent,
        netShown = netShown,
        payment = call.payment
    )

    /** 금액만으로 계산하는 형태 — 테스트와 알림에서 그대로 쓴다 */
    fun shown(
        amount: Int,
        platformId: String,
        feePercent: Double,
        netShown: Boolean,
        payment: PaymentType = PaymentType.CASH
    ): Int {
        if (amount <= 0) return amount
        if (!Payout.netShownFor(platformId, netShown, payment)) return amount
        return Payout.grossFromNet(amount, feePercent)
    }
}
