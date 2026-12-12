package com.youngsu.daeriledger.report

import java.time.LocalDate

/**
 * **하루 리포트 → 동선 지도** 로 이미 계산한 리포트를 그대로 넘기는 자리 (v1.1.2).
 *
 * 동선 지도는 원래 열릴 때마다 같은 날 운행을 DB 에서 다시 읽고, 지명 → 좌표 변환
 * ([ReportPlaceResolver.prime])을 처음부터 다시 돌렸다. 그 1~2초 동안 그릴 것이 없어
 * 화면이 새까맣게 비었다(실기기 녹화 제보).
 *
 * [com.youngsu.daeriledger.ui.report.DayReportActivity] 가 리포트를 만들면 여기에 한 벌 남기고,
 * [com.youngsu.daeriledger.ui.report.RouteMapActivity] 는 같은 날짜의 것이 있으면
 * **아무 계산 없이 바로** 지도를 띄운다. 날짜가 다르면 없는 것으로 친다(다른 날 지도에
 * 어제 동선이 나오는 일이 없다).
 *
 * · 마지막 한 벌만 들고 있다 (메모리)
 * · 운행을 고치면 하루 리포트 화면이 다시 열릴 때 새 리포트로 덮어쓴다
 */
object RouteMapStore {

    private var day: LocalDate? = null
    private var report: DayReportCalc.Report? = null

    /** 리포트 한 벌을 남긴다 — 같은 날짜로 다시 부르면 마지막 것이 남는다 */
    @Synchronized
    fun put(day: LocalDate, report: DayReportCalc.Report) {
        this.day = day
        this.report = report
    }

    /** [day] 의 계산된 리포트 — 없거나 다른 날짜면 null */
    @Synchronized
    fun get(day: LocalDate): DayReportCalc.Report? =
        if (this.day == day) report else null

    /** 버린다 (메모리를 비우거나, 다시 계산하게 만들 때) */
    @Synchronized
    fun clear() {
        day = null
        report = null
    }
}
