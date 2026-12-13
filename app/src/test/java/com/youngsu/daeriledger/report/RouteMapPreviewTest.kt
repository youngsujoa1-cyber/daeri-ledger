package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Canvas
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * **전체화면 동선 지도** 미리보기 — v1.1.5 의 유료 운행(실선)·공차 이동(점선)·방향 화살표·
 * 콤팩트 번호 핀이 실제로 어떻게 보이는지 파일로 남긴다.
 *
 * 결과: `app/build/report-previews/route-map-1x.png`, `route-map-25x.png`
 * (인터넷이 없으면 타일 없이 격자 위에 동선만 그려지고, 그 경우에도 파일은 만들어진다)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RouteMapPreviewTest {

    private val day = LocalDate.of(2026, 12, 11)
    private val width = 1080
    private val height = 1920

    private val points = mapOf(
        "사우동" to GeoPoint(37.4520, 126.9900),
        "야탑동" to GeoPoint(37.4113, 127.1280),
        "율목동" to GeoPoint(37.4720, 126.9930),
        "복가좌동" to GeoPoint(37.4890, 126.8890),
        "동곡동" to GeoPoint(37.5030, 127.0450),
        "정릉동" to GeoPoint(37.6030, 127.0100),
        "운이동" to GeoPoint(37.3950, 127.1120),
        "백현동" to GeoPoint(37.3860, 127.1180),
        "고잔동" to GeoPoint(37.3940, 126.9400),
        "일산동" to GeoPoint(37.6600, 126.7700),
        "중동" to GeoPoint(37.5040, 126.7700),
        "사동" to GeoPoint(37.4450, 126.7350),
        "계산동" to GeoPoint(37.4530, 126.7280),
        "중산동" to GeoPoint(37.3720, 126.7600),
        "주엽동" to GeoPoint(37.6800, 126.7600),
        "원당동" to GeoPoint(37.5900, 126.7400)
    )

    private val samples = listOf(
        LocalTime.of(19, 5) to ("사우동" to "야탑동"),
        LocalTime.of(19, 56) to ("율목동" to "복가좌동"),
        LocalTime.of(21, 21) to ("동곡동" to "정릉동"),
        LocalTime.of(22, 37) to ("운이동" to "백현동"),
        LocalTime.of(23, 47) to ("백현동" to "고잔동"),
        LocalTime.of(0, 53) to ("고잔동" to "일산동"),
        LocalTime.of(2, 10) to ("중동" to "사동"),
        LocalTime.of(3, 14) to ("사동" to "계산동"),
        LocalTime.of(4, 25) to ("계산동" to "중산동"),
        LocalTime.of(5, 13) to ("주엽동" to "원당동")
    )

    private fun report(): DayReportCalc.Report {
        val rides = samples.map { (at, pair) ->
            Ride(
                businessDay = day,
                timeMillis = BizTime.millisOf(day, at),
                platformId = "kakao",
                service = ServiceType.DAERI,
                payment = PaymentType.CARD,
                gross = 30_000,
                feePercent = 20.0,
                feeAmount = 6_000,
                tip = 0,
                insuranceAmount = 0,
                fromPlace = pair.first,
                viaPlace = "",
                toPlace = pair.second
            )
        }
        return DayReportCalc.build(day = day, rides = rides, pointOf = { points[it] })
    }

    private fun draw(zoom: Float, report: DayReportCalc.Report): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        ReportRenderer.drawRouteMap(
            canvas = Canvas(bitmap),
            report = report,
            width = width.toFloat(),
            height = height.toFloat(),
            s = 1f,
            tiles = NoTiles,
            zoom = zoom,
            panX = 0f,
            panY = 0f
        )
        return bitmap
    }

    @Test
    fun `동선 지도 미리보기를 만든다`() {
        val dir = File("build/report-previews").apply { mkdirs() }
        val report = report()
        // 유료 구간 합계와 공차 합계가 모두 0 보다 커야 미리보기가 의미 있다
        assertTrue("유료 구간 거리가 없다", report.paidKm > 0.0)
        assertTrue("공차 이동 거리가 없다", report.emptyKm > 0.0)

        listOf(1f to "route-map-1x", 2.5f to "route-map-25x").forEach { (zoom, name) ->
            val out = ByteArrayOutputStream()
            draw(zoom, report).compress(Bitmap.CompressFormat.PNG, 100, out)
            File(dir, "$name.png").writeBytes(out.toByteArray())
        }
        assertEquals(10, report.calls)
        println("preview: " + dir.listFiles().orEmpty().joinToString { "${it.name} (${it.length()} bytes)" })
    }
}
