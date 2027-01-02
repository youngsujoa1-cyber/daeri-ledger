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
 * ## 시간 계산 규칙 (내부 값 — v1.1.5 부터 리포트 화면에는 적지 않는다)
 * 사용자가 2026-12-12 `"대리장부 대기나운행시간빼자"` 라고 해 **대기·운행 시간은 화면에서 뺐다**.
 * 계산은 남겨 둔다(옛 기록·백업 호환, 테스트). 리포트는 대신 **거리(km)** 를 보여 준다 —
 * 손님을 태운 구간([Row.paidKm])과 콜과 콜 사이 공차 이동([Row.emptyKm]).
 * - **총 운행시간** = 콜마다 적어 둔 운행 시간(`durationMinutes`)의 합, 없으면 첫 콜 → 마지막 콜
 * - **대기시간** = 앞 콜이 끝난 뒤부터 다음 콜까지 빈 시간의 합 (내부 값만)
 * - **시간당 수입** = 실수익 ÷ (첫 콜 → 마지막 콜, 최소 1시간)
 */
object DayReportCalc {

    /** 운행 시간을 안 적은 기록에서, 이만큼 벌어지면 '기다린 시간'으로 센다 — 20분 */
    const val WAIT_GAP_MINUTES = 20L

    /** 지도에서 어느 칸의 좌표인지 — 장부에 저장된 실제 GPS 를 고를 때 쓴다 (v1.1.1) */
    enum class Slot { FROM, VIA, TO }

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
        /** 팁·경유비 (수수료 떼기 전 총액) — 그날 합계가 아니라 이 콜의 팁 */
        val tip: Int = 0,
        val net: Int,
        val timeMillis: Long,
        /** 이 콜의 운행 시간(분) — 0 이면 안 적은 콜 */
        val durationMinutes: Int = 0,
        /**
         * 직전 콜이 끝난 뒤 이 콜까지 기다린 시간(분).
         * 앞 콜에 운행 시간이 적혀 있을 때만 [waitComputed] 가 true 이고, 그때가 진짜 빈 시간이다.
         */
        val waitMinutes: Long,
        /** 이 줄의 대기가 앞 콜의 운행 시간으로 계산된 실제 빈 시간인지 (화면에는 안 적는다) */
        val waitComputed: Boolean = false,
        /** 지도에 그릴 색 — 번호마다 고정(같은 날 다시 열어도 같은 색) */
        val color: Int,
        val fromPoint: GeoPoint? = null,
        val toPoint: GeoPoint? = null,
        val viaPoint: GeoPoint? = null,
        /** 손님을 태운 구간 거리(km) — 출발 → (경유) → 도착 (v1.1.5) */
        val paidKm: Double = 0.0,
        /** 직전 콜 도착지에서 이 콜 출발지까지 **공차 이동** 거리(km) — 첫 콜은 0 (v1.1.5) */
        val emptyKm: Double = 0.0
    ) {
        /** 지도에 이 콜을 그릴 수 있는지 — 출발·도착 중 하나라도 좌표가 있으면 */
        val drawable: Boolean get() = fromPoint != null || toPoint != null

        /** 표의 금액 아래에 붙일 `+팁 10,000` — 팁이 있는 콜만 (v1.1.1) */
        val tipLabel: String?
            get() = if (tip > 0) "+팁 " + String.format(java.util.Locale.KOREA, "%,d", tip) else null

        /** 표 보조 줄의 구간 거리 — `12.4km`, 좌표가 없으면 null */
        val distanceLabel: String?
            get() = if (paidKm >= 0.05) kmText(paidKm) else null
    }

    data class Report(
        val day: LocalDate,
        val rows: List<Row>,
        /** 총매출 (수수료 떼기 전, 팁 제외) */
        val gross: Int,
        val tips: Int,
        val net: Int,
        /** 그 영업일 지출 합계 — 오늘 화면과 같은 기준 (v1.1.1) */
        val expenses: Int = 0,
        /** 첫 콜 → 마지막 콜 (분) */
        val spanMinutes: Long,
        /**
         * 실제 대기 (분).
         * 운행 시간을 적은 콜이 있으면 `총 운행시간 − (마지막 콜을 뺀) 운행 시간 합계`,
         * 없으면 예전처럼 콜 사이 20분 이상 빈 시간의 합.
         */
        val waitMinutes: Long,
        /** 콜마다 적어 둔 운행 시간의 합 (분) — 안 적은 콜은 0 */
        val recordedDriveMinutes: Long = 0L,
        /** 운행 시간을 적은 콜이 하나라도 있는지 — 카드 문구가 이 값으로 갈린다 */
        val hasDurations: Boolean = false,
        /** 실수익 기준 시간당 수입 */
        val hourlyNet: Int,
        /** 어제와의 차이(총수입 기준). 어제 기록이 없으면 null → 카드에 비교 줄을 그리지 않는다 */
        val deltaVsYesterday: Int?,
        /** 오늘이라 '같은 시각'까지 비교했는지 — 카드 문구가 달라진다 */
        val comparedSameClock: Boolean,
        /** 손님을 태운 구간 합계(km) — v1.1.5 */
        val paidKm: Double = 0.0,
        /** 콜과 콜 사이 공차 이동 합계(km) — v1.1.5 */
        val emptyKm: Double = 0.0
    ) {
        val calls: Int get() = rows.size
        val isEmpty: Boolean get() = rows.isEmpty()

        /** 총수입 = 총매출 + 팁·경유비 — 오늘 화면·기록 카드의 큰 숫자와 같은 기준 */
        val income: Int get() = gross + tips

        /** 지출까지 뺀 순수익 — 오늘 화면의 `순수익 − 지출` 과 같은 값 */
        val takeHome: Int get() = net - expenses

        /** 하루 전체 거리(km) = 손님 태운 구간 + 공차 이동 — v1.1.5 */
        val totalKm: Double get() = paidKm + emptyKm

        /**
         * 카드 위쪽 한 줄 요약 — v1.1.5 부터 대기·운행 시간 대신 **거리**를 적는다.
         * v1.1.59 부터 하단 `합계` 줄이 사라져 운행/공차 거리 내역을 이 줄의 괄호 안에 합친다.
         * 예) `콜 4건  ·  총 105.8km (운행 94.1 · 공차 11.6)  ·  시간당 40,563원`
         * (좌표가 없어 거리를 못 재면 거리 칸을 뺀다)
         */
        fun statsLine(): String {
            val head = "콜 ${calls}건"
            val pay = "시간당 " + String.format(java.util.Locale.KOREA, "%,d", hourlyNet) + "원"
            val distance = if (totalKm >= 0.05) "총 " + kmText(totalKm) + distanceBreakdown() else null
            return listOfNotNull(head, distance, pay).joinToString("  ·  ")
        }

        /** 요약 줄의 거리 괄호 내역 — ` (운행 94.1 · 공차 11.6)`. 잰 거리가 없으면 빈 문자열 */
        private fun distanceBreakdown(): String {
            val parts = ArrayList<String>(2)
            if (paidKm >= 0.05) parts.add("운행 " + kmNumber(paidKm))
            if (emptyKm >= 0.05) parts.add("공차 " + kmNumber(emptyKm))
            return if (parts.isEmpty()) "" else " (" + parts.joinToString(" · ") + ")"
        }

        /** 거리 내역 — `운행 46.1km · 공차 12.1km` (재 본 거리가 없으면 null) */
        fun distanceLine(): String? {
            if (totalKm < 0.05) return null
            val parts = ArrayList<String>(2)
            if (paidKm >= 0.05) parts.add("운행 " + kmText(paidKm))
            if (emptyKm >= 0.05) parts.add("공차 " + kmText(emptyKm))
            return parts.joinToString(" · ")
        }

        /**
         * 금액 아래 보조 줄 — `실수익 274,946원 · 팁 10,000원 · 지출 8,000원`.
         * 팁·지출이 0 이면 그 항목은 빼고, 숫자는 오늘 화면(총수입·순수익·지출)과 같은 기준이다.
         */
        fun incomeLine(): String {
            val won = { value: Int ->
                String.format(java.util.Locale.KOREA, "%,d", value) + "원"
            }
            val parts = ArrayList<String>(3)
            parts.add("실수익 " + won(net))
            if (tips > 0) parts.add("팁 " + won(tips))
            if (expenses > 0) parts.add("지출 " + won(expenses))
            return parts.joinToString(" · ")
        }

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
     * @param expenses 그 영업일 지출 합계 (앱 화면 보조 줄에 쓴다)
     * @param coordsOf 장부에 저장된 **실제 GPS 좌표** — 있으면 지명 지오코딩보다 먼저 쓴다 (v1.1.1)
     * @param pointOf 이름 → 좌표 (지도에 그릴 좌표). 없으면 null
     * @param blockedOf `coordsOf` 가 **일부러 비운 칸**인지 (v1.1.52) — true 인 칸은 단서 없는 짧은 지명으로
     *   [pointOf] 2차 폴백을 다시 묻지 않는다. `광주고산동…` 원문을 단서(`광주`)로 가렸는데 확인된 자리가
     *   없어 비운 칸을 `고산동` 만으로 다시 찾으면 의정부시 고산동 같은 동명이인이 찍히기 때문이다.
     *   원문 자체가 없는 일반·수동 콜은 false 그대로다
     */
    fun build(
        day: LocalDate,
        rides: List<Ride>,
        yesterday: List<Ride> = emptyList(),
        compareUntilMillis: Long? = null,
        cutoffHour: Int = 12,
        expenses: Int = 0,
        coordsOf: ((Ride, Slot) -> GeoPoint?)? = null,
        pointOf: (String) -> GeoPoint? = { null },
        blockedOf: ((Ride, Slot) -> Boolean)? = null
    ): Report {
        // 정렬은 '영업일 안에서의 시각' 기준 — 장부는 새벽 콜을 그 영업일 날짜로 저장하기 때문에
        // (예: 영업일 12/11 의 02:10 콜 = 12/11 02:10) 그냥 시각으로 줄 세우면 자정을 넘긴 새벽 콜이
        // 맨 앞으로 온다. 낮 12시(cutoff)를 하루의 시작으로 옮겨 놓고 줄 세운다.
        val sorted = rides.sortedBy { shiftMinutes(it.timeMillis, cutoffHour) }
        val palette = ReportPalette.COLORS

        var legacyWaitTotal = 0L
        var recordedDrive = 0L
        var driveBeforeLast = 0L
        var paidKmTotal = 0.0
        var emptyKmTotal = 0.0
        val rows = ArrayList<Row>(sorted.size)
        var previousMinute = 0L
        /** 직전 콜이 **도착한 자리** — 직전 콜의 도착지 좌표([Row.toPoint])를 알 때만 다음 콜까지 공차 이동 거리를 잰다 (v1.1.5 · v1.1.43) */
        var previousEnd: GeoPoint? = null
        sorted.forEachIndexed { index, ride ->
            val minute = shiftMinutes(ride.timeMillis, cutoffHour)
            val gap = if (index == 0) 0L else (minute - previousMinute).coerceAtLeast(0L)
            // v1.1.1 — 앞 콜에 운행 시간이 적혀 있으면 '앞 콜이 끝난 뒤'부터 빈 시간을 센다.
            //  적혀 있지 않으면 예전처럼 콜 사이 간격을 그대로 쓴다(표 보조 줄에는 안 보인다).
            val previousDuration = if (index == 0) 0 else sorted[index - 1].durationMinutes
            val waitComputed = index > 0 && previousDuration > 0
            val wait = if (waitComputed) (gap - previousDuration).coerceAtLeast(0L) else gap
            if (index > 0 && !waitComputed && gap >= WAIT_GAP_MINUTES) legacyWaitTotal += gap
            recordedDrive += ride.durationMinutes.toLong()
            if (index < sorted.size - 1) driveBeforeLast += ride.durationMinutes.toLong()
            // v1.1.52 — coordsOf 가 단서 있는 원문으로 찾다가 일부러 비운 칸(blockedOf)은 장부의 짧은 지명
            //  (`고산동`)으로 pointOf 2차 폴백을 다시 묻지 않는다 — 단서가 빠진 이름은 동명이인(의정부 고산동)에 찍힌다
            val fromPoint = coordsOf?.invoke(ride, Slot.FROM)
                ?: ride.fromPlace.takeIf { it.isNotBlank() && blockedOf?.invoke(ride, Slot.FROM) != true }?.let(pointOf)
            val viaPoint = coordsOf?.invoke(ride, Slot.VIA)
                ?: ride.viaPlace.takeIf { it.isNotBlank() && blockedOf?.invoke(ride, Slot.VIA) != true }?.let(pointOf)
            val toPoint = coordsOf?.invoke(ride, Slot.TO)
                ?: ride.toPlace.takeIf { it.isNotBlank() && blockedOf?.invoke(ride, Slot.TO) != true }?.let(pointOf)
            // v1.1.5 — 거리: 손님 태운 구간(출발→경유→도착) 과 직전 콜 뒤 공차 이동
            val paidKm = kmAlong(listOfNotNull(fromPoint, viaPoint, toPoint))
            // v1.1.43 — 공차 이동은 **직전 콜의 도착지 좌표를 아는 경우에만** 잰다.
            //  도착지를 못 찾았을 때(v1.1.42 12/26 실기기 `운행 39.1km · 공차 71.2km`) 출발지 핀을 '콜이 끝난 자리'로
            //  삼으면 다음 콜 출발지까지의 먼 거리가 공차로 둔갑한다 — 모르는 구간은 지어내지 않고 0 으로 둔다.
            val emptyStart = fromPoint ?: viaPoint ?: toPoint
            val emptyKm = if (previousEnd != null && emptyStart != null) {
                PlacePick.distanceKm(previousEnd!!.lat, previousEnd!!.lng, emptyStart.lat, emptyStart.lng)
            } else 0.0
            paidKmTotal += paidKm
            emptyKmTotal += emptyKm
            // 도착지 좌표가 없으면 이 콜이 어디서 끝났는지 모른다 — 다음 콜의 공차 기준으로 삼지 않는다 (v1.1.43)
            previousEnd = toPoint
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
                    tip = ride.tip,
                    net = ride.net,
                    timeMillis = ride.timeMillis,
                    durationMinutes = ride.durationMinutes,
                    waitMinutes = if (index == 0) 0L else wait,
                    waitComputed = waitComputed,
                    color = palette[index % palette.size],
                    fromPoint = fromPoint,
                    toPoint = toPoint,
                    viaPoint = viaPoint,
                    paidKm = paidKm,
                    emptyKm = emptyKm
                )
            )
            previousMinute = minute
        }

        val span = if (sorted.size < 2) 0L else {
            val first = shiftMinutes(sorted.first().timeMillis, cutoffHour)
            val last = shiftMinutes(sorted.last().timeMillis, cutoffHour)
            (last - first).coerceAtLeast(0L)
        }
        // 운행 시간을 적은 콜이 있으면 실제 대기 = 첫 콜~마지막 콜 − (마지막 콜을 뺀) 운행 시간 합계.
        //  적은 콜이 하나도 없으면 예전처럼 20분 이상 빈 구간의 합이다.
        val hasDurations = sorted.any { it.durationMinutes > 0 }
        val waitTotal = if (hasDurations) {
            (span - driveBeforeLast).coerceAtLeast(0L)
        } else {
            legacyWaitTotal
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
            expenses = expenses.coerceAtLeast(0),
            spanMinutes = span,
            waitMinutes = waitTotal,
            recordedDriveMinutes = recordedDrive,
            hasDurations = hasDurations,
            hourlyNet = hourlyNet.toInt(),
            deltaVsYesterday = delta,
            comparedSameClock = compareUntilMillis != null,
            paidKm = paidKmTotal,
            emptyKm = emptyKmTotal
        )
    }

    /** 좌표들을 차례로 이은 거리(km) — 같은 점이면 0 */
    private fun kmAlong(points: List<GeoPoint>): Double {
        var sum = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            if (a.lat == b.lat && a.lng == b.lng) continue
            sum += PlacePick.distanceKm(a.lat, a.lng, b.lat, b.lng)
        }
        return sum
    }

    /** 거리 숫자만 — `12.4` (소수 첫째 자리, 단위 없음) */
    fun kmNumber(km: Double): String = String.format(java.util.Locale.KOREA, "%.1f", km)

    /** 거리 표기 — `12.4km` (소수 첫째 자리) */
    fun kmText(km: Double): String = kmNumber(km) + "km"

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
