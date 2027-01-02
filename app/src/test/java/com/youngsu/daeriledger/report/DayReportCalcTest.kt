package com.youngsu.daeriledger.report

import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * 하루 운행 리포트의 **숫자 규칙** — 사용자가 카드에서 보는 값이 기록과 맞는지.
 *
 * · 총 운행시간 = 첫 콜 → 마지막 콜 (v1.1.5 부터는 화면에 적지 않는 내부 값)
 * · 대기 = 콜 사이 20분 이상 빈 시간의 합 (내부 값)
 * · 거리 = 손님 태운 구간(paidKm) + 콜 사이 공차 이동(emptyKm) — v1.1.5 카드의 한 줄
 * · 시간당 수입 = 실수익 ÷ 운행시간(최소 1시간)
 * · 어제 비교 = 총수입 기준, 오늘이면 '어제 같은 시각'까지만
 */
class DayReportCalcTest {

    private val day = LocalDate.of(2026, 12, 11)

    private fun ride(
        at: LocalTime,
        gross: Int,
        net: Int = gross,
        tip: Int = 0,
        duration: Int = 0,
        platform: String = "kakao",
        from: String = "사우동",
        via: String = "",
        to: String = "야탑동",
        onDay: LocalDate = day,
        fromGps: Pair<Double, Double>? = null,
        toGps: Pair<Double, Double>? = null
    ) = Ride(
        businessDay = onDay,
        timeMillis = BizTime.millisOf(onDay, at),
        platformId = platform,
        service = ServiceType.DAERI,
        payment = PaymentType.CASH,
        gross = gross,
        feePercent = 20.0,
        feeAmount = if (net == gross) 0 else gross - net,
        tip = tip,
        insuranceAmount = 0,
        fromPlace = from,
        viaPlace = via,
        toPlace = to,
        createdAt = 0L,
        durationMinutes = duration,
        fromLat = fromGps?.first,
        fromLng = fromGps?.second,
        toLat = toGps?.first,
        toLng = toGps?.second
    )

    @Test
    fun `총 운행시간은 첫 콜부터 마지막 콜까지`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 28_000),
                ride(LocalTime.of(19, 46), 39_200),
                ride(LocalTime.of(21, 10), 24_800)
            )
        )
        assertEquals(3, report.calls)
        assertEquals(125L, report.spanMinutes)
        assertEquals(2 * 60 + 5, report.spanMinutes.toInt())
    }

    @Test
    fun `콜 사이 20분 이상만 대기로 센다`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 28_000),
                ride(LocalTime.of(19, 26), 39_200), // 21분 → 대기
                ride(LocalTime.of(19, 40), 24_800), // 14분 → 대기 아님
                ride(LocalTime.of(20, 55), 40_000)  // 75분 → 대기
            )
        )
        assertEquals(21L + 75L, report.waitMinutes)
        assertEquals(96L, report.waitMinutes)
    }

    @Test
    fun `자정을 넘긴 새벽 콜은 그 영업일의 마지막 순서로 센다`() {
        // 장부는 영업일 12/11 의 02:10 콜을 `12/11 02:10` 으로 저장한다 — 시각만 보면 맨 앞이 된다
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(2, 10), 40_000, from = "중동"),
                ride(LocalTime.of(19, 5), 28_000, from = "사우동"),
                ride(LocalTime.of(0, 53), 42_400, from = "고잔동")
            ),
            cutoffHour = 12
        )
        assertEquals(listOf("사우동", "고잔동", "중동"), report.rows.map { it.from })
        assertEquals(listOf(1, 2, 3), report.rows.map { it.number })
        // 19:05 → 00:53 은 5시간 48분, 00:53 → 02:10 은 1시간 17분
        assertEquals(348L, report.rows[1].waitMinutes)
        assertEquals(77L, report.rows[2].waitMinutes)
        // 첫 콜 ~ 마지막 콜 = 19:05 → 02:10 = 7시간 5분
        assertEquals(425L, report.spanMinutes)
    }

    @Test
    fun `영업일 시각은 낮 12시를 0분으로 센다`() {
        assertEquals(0L, DayReportCalc.shiftMinutes(BizTime.millisOf(day, LocalTime.of(12, 0)), 12))
        assertEquals(425L, DayReportCalc.shiftMinutes(BizTime.millisOf(day, LocalTime.of(19, 5)), 12))
        assertEquals(773L, DayReportCalc.shiftMinutes(BizTime.millisOf(day, LocalTime.of(0, 53)), 12))
        assertEquals(1033L, DayReportCalc.shiftMinutes(BizTime.millisOf(day, LocalTime.of(5, 13)), 12))
    }

    @Test
    fun `첫 콜은 대기가 없고 표의 순번은 시각 순서`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(21, 10), 24_800, from = "동곡동"),
                ride(LocalTime.of(19, 5), 28_000, from = "사우동")
            )
        )
        assertEquals(listOf("사우동", "동곡동"), report.rows.map { it.from })
        assertEquals(listOf(1, 2), report.rows.map { it.number })
        assertEquals(0L, report.rows.first().waitMinutes)
        assertEquals(125L, report.rows.last().waitMinutes)
    }

    @Test
    fun `시간당 수입은 실수익 나누기 운행시간 최소 한 시간`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 0), 50_000, net = 40_000),
                ride(LocalTime.of(21, 0), 50_000, net = 40_000)
            )
        )
        assertEquals(80_000, report.net)
        assertEquals(40_000, report.hourlyNet)

        // 30분짜리 하루는 최소 1시간으로 나눈다
        val short = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 0), 30_000, net = 24_000),
                ride(LocalTime.of(19, 30), 30_000, net = 24_000)
            )
        )
        assertEquals(48_000, short.hourlyNet)
    }

    @Test
    fun `콜이 한 건이면 운행시간 0분이고 대기는 없다`() {
        val report = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 28_000)))
        assertEquals(1, report.calls)
        assertEquals(0L, report.spanMinutes)
        assertEquals(0L, report.waitMinutes)
        assertEquals(28_000, report.gross)
    }

    @Test
    fun `빈 날은 0으로 두고 지도 좌표도 없다`() {
        val report = DayReportCalc.build(day, emptyList())
        assertTrue(report.isEmpty)
        assertEquals(0, report.gross)
        assertEquals(0, report.net)
        assertEquals(0, report.hourlyNet)
        assertNull(report.deltaVsYesterday)
        assertNull(report.deltaLabel())
    }

    @Test
    fun `총매출과 팁을 따로 세고 실수익은 기록값 그대로`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 50_000, net = 46_000, tip = 10_000),
                ride(LocalTime.of(20, 5), 30_000, net = 24_000)
            )
        )
        assertEquals(80_000, report.gross)
        assertEquals(10_000, report.tips)
        // Ride.net = 총매출 + 팁 − 수수료 − 보험 이라, 팁은 수수료 없이 그대로 더해진다
        assertEquals(56_000 + 24_000, report.net)
    }

    @Test
    fun `어제 기록이 없으면 비교 줄을 만들지 않는다`() {
        val report = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 28_000)))
        assertNull(report.deltaVsYesterday)
        assertNull(report.deltaLabel())
    }

    @Test
    fun `지난 날은 어제 하루 전체와 비교한다`() {
        val yesterday = listOf(
            ride(LocalTime.of(19, 5), 100_000, onDay = day.minusDays(1)),
            ride(LocalTime.of(23, 30), 22_500, onDay = day.minusDays(1))
        )
        val report = DayReportCalc.build(
            day,
            listOf(ride(LocalTime.of(19, 5), 344_900)),
            yesterday
        )
        assertEquals(344_900 - 122_500, report.deltaVsYesterday)
        assertEquals("어제보다 +222,400원", report.deltaLabel())
        assertTrue(!report.comparedSameClock)
    }

    @Test
    fun `오늘은 어제 같은 시각까지만 비교한다`() {
        val yesterday = listOf(
            ride(LocalTime.of(19, 5), 100_000, onDay = day.minusDays(1)),
            ride(LocalTime.of(23, 30), 50_000, onDay = day.minusDays(1))
        )
        // 오늘 21:00 에 연 리포트 — 어제 23:30 콜은 아직 안 온 시각이라 빼고 센다
        val now = BizTime.millisOf(day, LocalTime.of(21, 0))
        val report = DayReportCalc.build(
            day,
            listOf(ride(LocalTime.of(19, 5), 120_000)),
            yesterday,
            compareUntilMillis = now
        )
        assertEquals(20_000, report.deltaVsYesterday)
        assertEquals("어제 같은 시각보다 +20,000원", report.deltaLabel())
        assertTrue(report.comparedSameClock)
    }

    @Test
    fun `줄어든 날은 음수로 표시한다`() {
        val yesterday = listOf(ride(LocalTime.of(19, 5), 200_000, onDay = day.minusDays(1)))
        val report = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 80_000)), yesterday)
        assertEquals(-120_000, report.deltaVsYesterday)
        assertEquals("어제보다 −120,000원", report.deltaLabel())
    }

    @Test
    fun `지명이 있을 때만 좌표를 찾고 경유지도 함께 그린다`() {
        val asked = ArrayList<String>()
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 28_000, from = "사우동", via = "정자동", to = "야탑동"),
                ride(LocalTime.of(20, 0), 20_000, from = "", via = "", to = "모란")
            ),
            pointOf = { name ->
                asked.add(name)
                when (name) {
                    "사우동" -> GeoPoint(37.4520, 126.9900)
                    "정자동" -> GeoPoint(37.3661, 127.1086)
                    "야탑동" -> GeoPoint(37.4113, 127.1280)
                    "모란" -> GeoPoint(37.4320, 127.1290)
                    else -> null
                }
            }
        )
        assertEquals(listOf("사우동", "정자동", "야탑동"), asked.take(3))
        assertNotNull(report.rows[0].fromPoint)
        assertNotNull(report.rows[0].viaPoint)
        assertTrue(report.rows[0].drawable)
        assertNull(report.rows[1].fromPoint) // 비어 있는 지명은 찾지 않는다
        assertNotNull(report.rows[1].toPoint)
        assertEquals("사우동 → 정자동 → 야탑동", report.rows[0].route)
    }

    @Test
    fun `좌표를 못 찾아도 콜은 표에 남는다`() {
        val report = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 28_000)))
        assertEquals(1, report.calls)
        assertTrue(!report.rows[0].drawable)
    }

    @Test
    fun `운행 시간을 적은 콜이 있으면 대기는 앞 콜이 끝난 뒤부터 센다`() {
        // 19:00 콜 41분 → 19:41 종료, 19:50 다음 콜 → 9분 대기 (19:41~19:50)
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 0), 28_000, duration = 41),
                ride(LocalTime.of(19, 50), 39_200, duration = 40),
                ride(LocalTime.of(20, 45), 40_000, duration = 30)
            )
        )
        assertTrue(report.hasDurations)
        assertEquals(111L, report.recordedDriveMinutes)
        // 첫 콜 19:00 → 마지막 콜 20:45 = 105분, 마지막 콜을 뺀 운행 81분 → 실제 대기 24분 (9 + 15)
        assertEquals(105L, report.spanMinutes)
        assertEquals(24L, report.waitMinutes)
    }

    @Test
    fun `운행 시간이 없으면 예전처럼 콜 사이 간격으로 대기를 세고 보조 줄은 비운다`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 28_000),
                ride(LocalTime.of(19, 46), 39_200),
                ride(LocalTime.of(21, 10), 24_800)
            )
        )
        assertFalse(report.hasDurations)
        assertEquals(0L, report.recordedDriveMinutes)
        assertEquals(125L, report.waitMinutes)
        assertEquals("2시간 5분", BizTime.formatDuration(report.waitMinutes))
    }

    @Test
    fun `상단 요약 줄에는 대기·운행 시간을 적지 않고 거리와 시간당 수입만 적는다`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 28_000),
                ride(LocalTime.of(21, 10), 24_800)
            )
        )
        val line = report.statsLine()
        // 좌표가 없어 거리를 못 쟀으면 거리 칸도 빠진다
        assertEquals(
            "콜 2건  ·  시간당 " + String.format(java.util.Locale.KOREA, "%,d", report.hourlyNet) + "원",
            line
        )
        assertTrue(line, !line.contains("대기"))
        assertTrue(line, !line.contains("운행"))
    }

    @Test
    fun `거리는 손님 태운 구간과 공차 이동을 나눠 센다`() {
        // 사우동(성남) → 야탑동 · 율목동 → 복가좌동(서울) 두 콜
        val points = mapOf(
            "사우동" to GeoPoint(37.4520, 126.9900),
            "야탑동" to GeoPoint(37.4113, 127.1280),
            "율목동" to GeoPoint(37.4720, 126.9930),
            "복가좌동" to GeoPoint(37.4890, 126.8890)
        )
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 28_000, from = "사우동", to = "야탑동"),
                ride(LocalTime.of(19, 56), 39_200, from = "율목동", to = "복가좌동")
            ),
            pointOf = { points[it] }
        )
        val paid0 = PlacePick.distanceKm(37.4520, 126.9900, 37.4113, 127.1280)
        val empty1 = PlacePick.distanceKm(37.4113, 127.1280, 37.4720, 126.9930)
        val paid1 = PlacePick.distanceKm(37.4720, 126.9930, 37.4890, 126.8890)
        assertEquals(0.0, report.rows[0].emptyKm, 0.001)
        assertEquals(paid0, report.rows[0].paidKm, 0.001)
        assertEquals(empty1, report.rows[1].emptyKm, 0.001)
        assertEquals(paid1, report.rows[1].paidKm, 0.001)
        assertEquals(paid0 + paid1, report.paidKm, 0.001)
        assertEquals(empty1, report.emptyKm, 0.001)
        assertEquals(paid0 + paid1 + empty1, report.totalKm, 0.001)
        assertEquals("운행 ${DayReportCalc.kmText(paid0 + paid1)} · 공차 ${DayReportCalc.kmText(empty1)}", report.distanceLine())
        assertTrue(report.statsLine().contains("총 " + DayReportCalc.kmText(report.totalKm)))
        // v1.1.59 — 하단 합계 줄이 없어져 운행/공차 거리 내역이 위쪽 요약 줄 괄호 안에 들어간다
        assertEquals(
            "콜 2건  ·  총 ${DayReportCalc.kmText(report.totalKm)} " +
                "(운행 ${DayReportCalc.kmNumber(report.paidKm)} · 공차 ${DayReportCalc.kmNumber(report.emptyKm)})  ·  " +
                "시간당 " + String.format(java.util.Locale.KOREA, "%,d", report.hourlyNet) + "원",
            report.statsLine()
        )
        assertTrue("첫 콜은 공차 없음", report.rows[0].distanceLabel != null)
    }

    @Test
    fun `도착지 좌표를 모르는 콜은 다음 콜까지 공차를 지어내지 않는다`() {
        // v1.1.43 — 12/26 실기기(v1.1.42)에서 뒤쪽 콜의 도착지가 null 이 되자, 그 다음 콜 출발지까지의 먼 거리가
        // `공차 이동` 으로 둔갑했다 (`콜 6건 · 운행 39.1km · 공차 71.2km`). 도착지를 모르면 공차도 모른다.
        val points = mapOf(
            "쌍령동" to GeoPoint(37.4090, 127.2570),
            "길동" to GeoPoint(37.5380, 127.1400),
            "금촌동" to GeoPoint(37.7600, 126.7800)
        )
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(22, 21), 43_000, from = "쌍령동", to = "모르는도착지"),
                ride(LocalTime.of(23, 11), 83_000, from = "길동", to = "금촌동")
            ),
            pointOf = { points[it] }
        )
        val first = report.rows[0]
        val second = report.rows[1]
        assertNull("도착지 좌표가 없다", first.toPoint)
        assertEquals("출발지 한 점뿐이라 운행 거리는 0", 0.0, first.paidKm, 0.001)
        assertEquals("도착지를 모르는 콜 뒤의 공차는 0", 0.0, second.emptyKm, 0.001)
        assertEquals("공차 합계도 0", 0.0, report.emptyKm, 0.001)
        // 둘째 콜 자신의 출발→도착 운행은 그대로 센다
        val paid = PlacePick.distanceKm(37.5380, 127.1400, 37.7600, 126.7800)
        assertEquals(paid, second.paidKm, 0.001)
        assertEquals(paid, report.paidKm, 0.001)
        assertEquals("운행만 있고 공차 칸은 빠진다", "운행 " + DayReportCalc.kmText(paid), report.distanceLine())
        // 요약 줄 괄호에도 공차 없이 운행 거리만 들어간다
        assertTrue(
            report.statsLine(),
            report.statsLine().contains("(운행 ${DayReportCalc.kmNumber(paid)})  ·  시간당")
        )
        assertTrue(report.statsLine(), !report.statsLine().contains("공차"))
    }

    @Test
    fun `좌표가 없으면 거리를 지어내지 않는다`() {
        val report = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 28_000)))
        assertEquals(0.0, report.totalKm, 0.0)
        assertNull(report.distanceLine())
        assertNull(report.rows[0].distanceLabel)
    }

    @Test
    fun `총수입은 팁을 포함하고 팁 줄이 따로 보인다`() {
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(LocalTime.of(19, 5), 50_000, net = 46_000, tip = 10_000),
                ride(LocalTime.of(20, 5), 30_000, net = 24_000)
            )
        )
        // 오늘 화면과 같은 기준 — 큰 숫자는 총매출 + 팁
        assertEquals(90_000, report.income)
        assertEquals(10_000, report.tips)
        assertEquals("실수익 80,000원 · 팁 10,000원", report.incomeLine())
        // 표의 금액은 총매출, 팁은 아래 줄에 따로
        assertEquals(50_000, report.rows[0].gross)
        assertEquals("+팁 10,000", report.rows[0].tipLabel)
        assertNull(report.rows[1].tipLabel)
    }

    @Test
    fun `지출이 있으면 보조 줄에 지출까지 적고 순수익에서 뺀다`() {
        val report = DayReportCalc.build(
            day,
            listOf(ride(LocalTime.of(19, 5), 50_000, net = 46_000, tip = 10_000)),
            expenses = 8_000
        )
        assertEquals(8_000, report.expenses)
        assertEquals(56_000, report.net)
        assertEquals(48_000, report.takeHome)
        assertEquals("실수익 56,000원 · 팁 10,000원 · 지출 8,000원", report.incomeLine())
    }

    @Test
    fun `장부에 저장된 GPS 는 지명 지오코딩보다 먼저 쓴다`() {
        val asked = ArrayList<String>()
        val report = DayReportCalc.build(
            day,
            listOf(
                ride(
                    LocalTime.of(19, 5), 28_000,
                    fromGps = 37.4520 to 126.9900,
                    toGps = 37.4113 to 127.1280
                ),
                ride(LocalTime.of(20, 0), 20_000, from = "모란", to = "정자동")
            ),
            coordsOf = { r, slot ->
                when (slot) {
                    DayReportCalc.Slot.FROM -> r.fromGps?.let { GeoPoint(it.first, it.second) }
                    DayReportCalc.Slot.TO -> r.toGps?.let { GeoPoint(it.first, it.second) }
                    DayReportCalc.Slot.VIA -> null
                }
            },
            pointOf = { name -> asked.add(name); null }
        )
        assertEquals(37.4520, report.rows[0].fromPoint!!.lat, 0.00001)
        assertEquals(127.1280, report.rows[0].toPoint!!.lng, 0.00001)
        // GPS 가 없는 콜만 지명으로 찾는다
        assertEquals(listOf("모란", "정자동"), asked)
    }

    @Test
    fun `v1_1_52 - 일부러 비운 칸은 짧은 지명 pointOf 2차 폴백을 다시 묻지 않는다`() {
        // v1.1.52 — `광주고산동…` 원문이 의정부 고산동이라며 비워진 칸(blockedOf)을
        //  짧은 지명 `고산동` 으로 다시 묻으면 의정부 고산동이 다시 채택된다.
        //  비운 칸만 건너뛰고, 원문이 없는 일반 칸은 종전처럼 pointOf 를 묻는다.
        val asked = ArrayList<String>()
        val report = DayReportCalc.build(
            day,
            listOf(ride(LocalTime.of(19, 5), 50_000)),
            coordsOf = { _, _ -> null },
            pointOf = { name -> asked.add(name); null },
            blockedOf = { _, slot -> slot == DayReportCalc.Slot.TO }
        )
        assertEquals(listOf("사우동"), asked)
        assertNull(report.rows[0].toPoint)
    }

    @Test
    fun `색은 번호마다 고정이고 열두 번째 다음은 처음 색으로 돌아온다`() {
        assertEquals(ReportPalette.colorFor(1), ReportPalette.colorFor(13))
        assertEquals(ReportPalette.colorFor(2), ReportPalette.colorFor(14))
        assertEquals(ReportPalette.COLORS.size, ReportPalette.COLORS.toSet().size)
        val report = DayReportCalc.build(
            day,
            (1..3).map { ride(LocalTime.of(19 + it, 0), 10_000) }
        )
        assertEquals(
            listOf(ReportPalette.colorFor(1), ReportPalette.colorFor(2), ReportPalette.colorFor(3)),
            report.rows.map { it.color }
        )
    }
}
