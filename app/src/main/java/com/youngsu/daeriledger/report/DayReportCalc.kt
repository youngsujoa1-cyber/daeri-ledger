package com.youngsu.daeriledger.report

import com.youngsu.daeriledger.data.Platforms
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.util.BizTime
import java.time.LocalDate

/** 위경도 한 점 — 지도에 그릴 좌표. 지도 SDK 없이 쓰는 값이라 값 객체로만 둔다. */
data class GeoPoint(val lat: Double, val lng: Double)

/**
 * 하루 운행 리포트(요약 카드)에 필요한 값 — **계산만** 하는 순수 모델.
 *
 * 화면·지도·이미지는 [ReportRenderer] 가 그리고, 이 파일은 숫자와 순서만 정한다
 * (`tools/logic-check` 에서 안드로이드 없이 그대로 돌려 확인한다).
 *
 * ## 순서
 * 콜은 **영업일 안에서의 시각 순서**로 줄 세운다 — 장부가 새벽 콜을 그 영업일 날짜로 저장하기 때문에
 * (영업일 12/11 의 02:10 콜 = 12/11 02:10) 그냥 시각으로 정렬하면 자정을 넘긴 새벽 콜이 맨 앞으로 온다.
 * 낮 12시(cutoff)를 하루의 시작으로 옮겨 세고, 지도 마커 번호·표 순번이 이 순서를 따른다.
 *
 * ## 시간 계산 규칙 (사용자에게 카드에 그대로 보이는 값)
 * - **총 운행시간** = 그 영업일 **첫 콜 시각 → 마지막 콜 시각** (일한 시간)
 * - **대기시간** = 연속한 콜 사이가 [WAIT_GAP_MINUTES]분 이상 벌어진 구간의 합
 *   (콜이 없어 길에서 기다린 시간. 앱에는 콜별 운행 소요시간이 없어 이렇게 센다)
 * - **운행시간(콜에 매달린 시간)** = 총 운행시간 − 대기시간 — 카드에서는 두 값만 보여 준다
 * - **시간당 수입** = 실수익 ÷ (총 운행시간, 최소 1시간)
 */
object DayReportCalc {

    /** 이만큼 벌어지면 '기다린 시간'으로 센다 — 20분 (짧은 틈은 다음 콜 준비로 본다) */
    const val WAIT_GAP_MINUTES = 20L

    /** 리포트 카드에 그대로 들어가는 한 줄 */
    data class Row(
        /** 1부터 — 지도 마커 번호와 표 번호가 같다 */
        val number: Int,
        val platformId: String,
        val platformLabel: String,
        val from: String,
        val via: String,
        val to: String,
        /** 출발 → 도착 (경유가 있으면 사이에) */
        val route: String,
        val gross: Int,
        val net: Int,
        val timeMillis: Long,
        /** 직전 콜이 끝난 뒤 이 콜까지 기다린 시간(분). 첫 콜은 0 */
        val waitMinutes: Long,
        /** 지도에 그릴 색 — 번호마다 고정(같은 날 다시 열어도 같은 색) */
        val color: Int,
        val fromPoint: GeoPoint? = null,
        val toPoint: GeoPoint? = null,
        val viaPoint: GeoPoint? = null
    ) {
        /** 지도에 이 콜을 그릴 수 있는지 — 출발·도착 중 하나라도 좌표가 있으면 */
        val drawable: Boolean get() = fromPoint != null || toPoint != null
    }

    data class Report(
        val day: LocalDate,
        val rows: List<Row>,
        /** 총매출 (수수료 떼기 전, 팁 제외) */
        val gross: Int,
        val tips: Int,
        val net: Int,
        /** 첫 콜 → 마지막 콜 (분) */
        val spanMinutes: Long,
        /** 콜 사이 20분 이상 빈 시간의 합 (분) */
        val waitMinutes: Long,
        /** 실수익 기준 시간당 수입 */
        val hourlyNet: Int,
        /** 어제와의 차이(총수입 기준). 어제 기록이 없으면 null → 카드에 비교 줄을 그리지 않는다 */
        val deltaVsYesterday: Int?,
        /** 오늘이라 '같은 시각'까지 비교했는지 — 카드 문구가 달라진다 */
        val comparedSameClock: Boolean
    ) {
        val calls: Int get() = rows.size
        val isEmpty: Boolean get() = rows.isEmpty()
        /** 콜에 매달린 시간 = 총 운행시간 − 대기시간 */
        val driveMinutes: Long get() = (spanMinutes - waitMinutes).coerceAtLeast(0L)

        /** 어제 비교 줄 — 예) `어제 같은 시각보다 +122,500원` */
        fun deltaLabel(): String? {
            val delta = deltaVsYesterday ?: return null
            val sign = if (delta >= 0) "+" else "−"
            val head = if (comparedSameClock) "어제 같은 시각보다 " else "어제보다 "
            val body = head + sign + String.format(java.util.Locale.KOREA, "%,d", kotlin.math.abs(delta)) + "원"
            return body
        }
    }

    /**
     * @param rides 그 영업일 기록 (순서는 상관없다 — 시각으로 정렬한다)
     * @param yesterday 전날 기록
     * @param compareUntilMillis 오늘을 볼 때 **지금 시각** — 어제도 그 시각까지만 세어 비교한다.
     *   지난 날을 볼 때는 null (어제 하루 전체와 비교)
     * @param pointOf 이름 → 좌표 (지도에 그릴 좌표). 없으면 null
     */
    fun build(
        day: LocalDate,
        rides: List<Ride>,
        yesterday: List<Ride> = emptyList(),
        compareUntilMillis: Long? = null,
        cutoffHour: Int = 12,
        pointOf: (String) -> GeoPoint? = { null }
    ): Report {
        // 정렬은 '영업일 안에서의 시각' 기준 — 장부는 새벽 콜을 그 영업일 날짜로 저장하기 때문에
        // (예: 영업일 12/11 의 02:10 콜 = 12/11 02:10) 그냥 시각으로 줄 세우면 자정을 넘긴 새벽 콜이
        // 맨 앞으로 온다. 낮 12시(cutoff)를 하루의 시작으로 옮겨 놓고 줄 세운다.
        val sorted = rides.sortedBy { shiftMinutes(it.timeMillis, cutoffHour) }
        val palette = ReportPalette.COLORS

        var waitTotal = 0L
        val rows = ArrayList<Row>(sorted.size)
        var previousMinute = 0L
        sorted.forEachIndexed { index, ride ->
            val minute = shiftMinutes(ride.timeMillis, cutoffHour)
            val gap = if (index == 0) 0L else (minute - previousMinute).coerceAtLeast(0L)
            if (index > 0 && gap >= WAIT_GAP_MINUTES) waitTotal += gap
            val fromPoint = ride.fromPlace.takeIf { it.isNotBlank() }?.let(pointOf)
            val viaPoint = ride.viaPlace.takeIf { it.isNotBlank() }?.let(pointOf)
            val toPoint = ride.toPlace.takeIf { it.isNotBlank() }?.let(pointOf)
            rows.add(
                Row(
                    number = index + 1,
                    platformId = ride.platformId,
                    platformLabel = Platforms.label(ride.platformId),
                    from = ride.fromPlace,
                    via = ride.viaPlace,
                    to = ride.toPlace,
                    route = ride.routeLabel,
                    gross = ride.gross,
                    net = ride.net,
                    timeMillis = ride.timeMillis,
                    waitMinutes = if (index == 0) 0L else gap,
                    color = palette[index % palette.size],
                    fromPoint = fromPoint,
                    toPoint = toPoint,
                    viaPoint = viaPoint
                )
            )
            previousMinute = minute
        }

        val span = if (sorted.size < 2) 0L else {
            val first = shiftMinutes(sorted.first().timeMillis, cutoffHour)
            val last = shiftMinutes(sorted.last().timeMillis, cutoffHour)
            (last - first).coerceAtLeast(0L)
        }
        val gross = sorted.sumOf { it.gross.toLong() }
        val tips = sorted.sumOf { it.tip.toLong() }
        val net = sorted.sumOf { it.net.toLong() }
        val hours = (span / 60.0).coerceAtLeast(1.0)
        val hourlyNet = (net / hours).toLong()

        // 어제 비교 — 오늘이면 지금 시각까지만, 지난 날이면 어제 하루 전체
        val income = gross + tips
        val untilYesterday = compareUntilMillis?.let { it - MILLIS_PER_DAY }
        val yesterdayIncome = yesterday
            .filter { ride -> untilYesterday == null || ride.timeMillis <= untilYesterday }
            .sumOf { (it.gross + it.tip).toLong() }
        // 어제 기록이 아예 없으면 '어제보다 +전액' 같은 줄은 의미가 없어 그리지 않는다
        val delta = if (yesterday.isEmpty()) null else (income - yesterdayIncome).toInt()

        return Report(
            day = day,
            rows = rows,
            gross = gross.toInt(),
            tips = tips.toInt(),
            net = net.toInt(),
            spanMinutes = span,
            waitMinutes = waitTotal,
            hourlyNet = hourlyNet.toInt(),
            deltaVsYesterday = delta,
            comparedSameClock = compareUntilMillis != null
        )
    }

    /**
     * 영업일 안에서의 '지난 분' — 낮 12시(cutoff)를 0분으로 두고 자정을 넘겨 이어 센다.
     * 영업일 12/11 의 19:05 → 425분, 00:53 → 773분, 05:13 → 1033분 (차례대로 늘어난다)
     */
    fun shiftMinutes(millis: Long, cutoffHour: Int): Long {
        val time = BizTime.timeOf(millis)
        val minutes = time.hour * 60L + time.minute
        val start = cutoffHour.coerceIn(0, 23) * 60L
        return ((minutes - start) % MINUTES_PER_DAY + MINUTES_PER_DAY) % MINUTES_PER_DAY
    }

    /** 하루 = 24시간 (분). 영업일 시각을 자정 너머로 이어 세는 데 쓴다 */
    private const val MINUTES_PER_DAY = 24L * 60L

    /** 하루 = 24시간 (밀리초). `어제 같은 시각` 은 지금에서 이만큼 빼서 구한다 */
    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
}

/** 카드·지도 마커 색 — 어두운 배경에서 서로 잘 구분되는 12색. 번호 순서대로 돌아가며 쓴다. */
object ReportPalette {
    val COLORS: List<Int> = listOf(
        0xFF6C5CE7.toInt(), // 보라
        0xFF2ED573.toInt(), // 초록
        0xFFFF8A3D.toInt(), // 주황
        0xFF3D9BFF.toInt(), // 파랑
        0xFFFFC048.toInt(), // 노랑
        0xFFFF5C8A.toInt(), // 분홍
        0xFF22C3B2.toInt(), // 청록
        0xFFA55BFF.toInt(), // 라벤더
        0xFF7BD13B.toInt(), // 라임
        0xFFFF6B5B.toInt(), // 산호
        0xFF4FC3F7.toInt(), // 하늘
        0xFFE0A0FF.toInt()  // 연보라
    )

    fun colorFor(number: Int): Int = COLORS[((number - 1) % COLORS.size + COLORS.size) % COLORS.size]
}
