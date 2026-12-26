package com.youngsu.daeriledger.auto

import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Payout
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.BizTime

/**
 * 콜 화면에서 읽은 금액으로 **운행 기록 한 건**을 만든다.
 *
 * 기존 `대리장부` v1.0.33 의 계산 규칙을 그대로 쓴다 (`Payout.calculate`).
 * - 카카오T·티맵·핸들: 화면의 금액이 수수료 차감 후 금액 → 총매출을 ÷(1−수수료율) 로 역산
 *   단 **카카오T·티맵 현금** 콜은 화면 금액이 손님에게 받는 총 요금이라 역산하지 않는다 (v1.0.65 · v1.1.33)
 * - 로지·콜마너·아이콘·개인콜: 화면의 금액이 총매출
 * - 카카오T·티맵은 건당 보험료 0원, 개인콜은 보험료·세금 0원
 * - 영업일은 설정한 기준시각(기본 낮 12시)으로 갈린다
 *
 * 순수 함수라서 단위 테스트에서 규칙을 그대로 확인한다.
 *
 * **v1.0.45 — 장부에는 지역명만 짧게 넣는다.** 사용자(2026-12-02): `"나중에 운행기록 등록할 때는
 * 지역만 짧게 등록하자"`. 콜 화면의 `24Ⓚ■\이의동 1379` · `과1)수원시)고)광교에일린의뜰` 같은 글자를
 * [PlaceNormalizer.shortArea] 로 동/읍/면/리(또는 역·건물) 이름만 남겨 기록한다.
 * 같은 동네인지 견주는 중복 판정([PlaceNormalizer.samePlace])도 동 단위라 그대로 호환된다.
 */
object AutoRideBuilder {

    /** 한 플랫폼에 적용할 계산 조건 — 설정값에서 뽑아 넘긴다 */
    data class Terms(
        val programId: String,
        val feePercent: Double,
        val tipFeePercent: Double,
        val insurancePerCall: Int,
        val employmentPercent: Double,
        val netShown: Boolean
    )

    /**
     * @param amount 콜 화면에 적힌 금액(원)
     * @param capturedAt 콜이 잡힌 시각 — 운행 시각이자 영업일을 가르는 기준
     * @param cutoffHour 영업일 기준시각(0~23)
     * @param payment 화면에서 읽은 결제 수단 — `후불`·`카드`·`포인트`·`P` 표시나 `법인`·`법/`·`법]` 표시가 있으면
     *   [PaymentType.CARD](후불), `현금`·`선불`·`계좌` 이거나 표시가 없으면 [PaymentType.CASH] (v1.0.55 · v1.0.58 · v1.0.65).
     *   기본값은 지금까지처럼 [PaymentType.CASH] 라서 예전 테스트·호출과 그대로 호환된다.
     *   카카오T·티맵은 이 값이 [PaymentType.CASH] 면 역산하지 않는다 (화면 금액이 총 요금, v1.1.33).
     * @param durationMinutes 자동으로 계산한 운행 시간(분, v1.1.1). 모르면 0 — [CallDuration] 이 정한다
     */
    fun build(
        terms: Terms,
        amount: Int,
        capturedAt: Long,
        fromPlace: String,
        viaPlace: String,
        toPlace: String,
        cutoffHour: Int,
        memo: String = "",
        payment: PaymentType = PaymentType.CASH,
        durationMinutes: Int = 0,
        fromLat: Double? = null,
        fromLng: Double? = null,
        toLat: Double? = null,
        toLng: Double? = null
    ): Ride {
        val rule = Payout.insuranceRuleFor(
            platformId = terms.programId,
            configuredPerCall = terms.insurancePerCall,
            configuredEmploymentPercent = terms.employmentPercent
        )
        val breakdown = Payout.calculate(
            input = amount,
            tip = 0,
            feePercent = terms.feePercent,
            tipFeePercent = terms.tipFeePercent,
            insurancePerCall = rule.perCall,
            employmentInsurancePercent = rule.employmentPercent,
            // v1.0.65 — 결제 수단까지 보고 역산 여부를 정한다 (카카오T 현금은 역산하지 않는다)
            netShown = Payout.netShownFor(terms.programId, terms.netShown, payment)
        )
        return Ride(
            id = 0L,
            businessDay = BizTime.businessDayOf(capturedAt, cutoffHour),
            timeMillis = capturedAt,
            platformId = terms.programId,
            service = ServiceType.DAERI,
            payment = payment,
            gross = breakdown.gross,
            feePercent = terms.feePercent,
            feeAmount = breakdown.fee,
            tip = breakdown.tipGross,
            // v1.1.1 — 요금 0(법인 후불)인 콜은 보험료도 떼지 않는다 — 금액 없는 기록이 마이너스 순수익이 되지 않게
            insuranceAmount = if (amount <= 0) 0 else breakdown.insurance,
            fromPlace = PlaceNormalizer.shortArea(fromPlace),
            // v1.1.41 — 경유지가 여러 곳(`이매동106-6 · 수내동도촌마을`)이면 곳곳을 따로 줄여 잃지 않는다
            viaPlace = PlaceNormalizer.shortViaList(viaPlace),
            toPlace = PlaceNormalizer.shortArea(toPlace),
            memo = memo,
            settled = true,
            createdAt = 0L,
            durationMinutes = durationMinutes.coerceAtLeast(0),
            fromLat = fromLat,
            fromLng = fromLng,
            toLat = toLat,
            toLng = toLng
        )
    }
}
