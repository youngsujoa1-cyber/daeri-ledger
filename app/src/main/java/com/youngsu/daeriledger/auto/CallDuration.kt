package com.youngsu.daeriledger.auto

/**
 * 콜 화면에서 읽은 **배차 시각 → 운행 완료 시각** 으로 운행 시간(분)을 계산한다 (v1.1.1).
 *
 * 사용자는 리포트에서 `운행 41분 · 대기 12분` 처럼 콜에 쓴 시간과 기다린 시간을 나눠 보고 싶어 한다.
 * 수동 입력 화면에는 `운행 시간(분)` 칸을 두었고, 자동 콜카드는 **완료 화면을 실제로 읽었을 때만**
 * 이 값으로 채운다.
 *
 * **오인식·가짜 콜 금지 원칙**
 * - 배차 시각과 완료 시각이 **둘 다 있을 때만** 계산한다 — 한쪽만 있으면 0 (모르면 안 적는다)
 * - [MIN_MINUTES] 미만(같은 화면을 두 번 읽은 것 같은 경우)과 [MAX_MINUTES] 초과(시계가 바뀌었거나
 *   다른 날 화면을 다시 연 경우)는 0 — 이상한 값은 기록에 남기지 않는다
 * - 이미 운행 시간을 적어 둔 기록은 **덮어쓰지 않는다** ([fill])
 *
 * 안드로이드에 기대지 않는 순수 함수라 `tools/logic-check` 에서 그대로 확인한다.
 */
object CallDuration {

    /** 이보다 짧으면 오인식으로 본다 (분) */
    const val MIN_MINUTES = 1

    /** 이보다 길면 시계 오차·다른 날 화면으로 본다 (분) — 6시간 */
    const val MAX_MINUTES = 360

    /**
     * @param assignedAt 배차로 확인된 시각(밀리초). 0 이면 모름
     * @param completedAt 운행 완료로 확인된 시각(밀리초). 0 이면 모름
     * @return 운행 시간(분). 계산할 수 없으면 0
     */
    fun from(assignedAt: Long, completedAt: Long): Int {
        if (assignedAt <= 0L || completedAt <= 0L) return 0
        if (completedAt <= assignedAt) return 0
        val minutes = (completedAt - assignedAt) / 60_000L
        if (minutes < MIN_MINUTES || minutes > MAX_MINUTES) return 0
        return minutes.toInt()
    }

    /**
     * 기록에 넣을 운행 시간 — **이미 적어 둔 값이 있으면 그대로 둔다.**
     * 자동으로 계산한 값은 빈 칸을 채우는 데까지만 쓴다.
     */
    fun fill(existingMinutes: Int, computedMinutes: Int): Int = when {
        existingMinutes > 0 -> existingMinutes
        computedMinutes > 0 -> computedMinutes
        else -> 0
    }
}
