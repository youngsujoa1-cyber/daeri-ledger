package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

/**
 * 리포트 이미지가 **지도 칸을 비우지 않는지** 확인한다.
 *
 * 이 환경의 Robolectric 에는 네이티브 그래픽(.so)이 없어 캔버스가 실제 픽셀을 그리지 않는다.
 * 그래서 '무엇을 어디에 그리는가'를 직접 확인한다:
 *  · 지도 타일을 실제로 요청하는가 (요청한 줌·타일 범위가 맞는가)
 *  · 콜 좌표가 지도 칸 **안**에 들어오는가 (마커가 잘리지 않는가)
 *  · 점이 멀수록 줌이 낮아지는가
 *  · 기록이 없는 날·좌표가 없는 날에도 그리기를 끝까지 수행하는가
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportRendererTest {

    private val day = LocalDate.of(2026, 12, 11)

    private fun ride(at: LocalTime, amount: Int, from: String, to: String) = Ride(
        businessDay = day,
        timeMillis = BizTime.millisOf(day, at),
        platformId = "kakao",
        service = ServiceType.DAERI,
        payment = PaymentType.CASH,
        gross = amount,
        feePercent = 20.0,
        feeAmount = amount / 5,
        tip = 0,
        insuranceAmount = 0,
        fromPlace = from,
        toPlace = to
    )

    private fun pointOf(name: String): GeoPoint? = when (name) {
        "사우동" -> GeoPoint(37.4520, 126.9900)
        "야탑동" -> GeoPoint(37.4113, 127.1280)
        "율목동" -> GeoPoint(37.4720, 126.9930)
        "복가좌동" -> GeoPoint(37.4890, 126.8890)
        "동곡동" -> GeoPoint(37.5030, 127.0450)
        "정릉동" -> GeoPoint(37.6030, 127.0100)
        else -> null
    }

    private fun sampleReport() = DayReportCalc.build(
        day = day,
        rides = listOf(
            ride(LocalTime.of(19, 5), 28_000, "사우동", "야탑동"),
            ride(LocalTime.of(19, 46), 39_200, "율목동", "복가좌동"),
            ride(LocalTime.of(21, 21), 24_800, "동곡동", "정릉동")
        ),
        pointOf = ::pointOf
    )

    /** 요청만 기록하는 가짜 타일 — 네트워크 없이 '어느 타일을 달라고 했는지' 본다 */
    private class RecordingTiles : TileSource {
        val requests = ArrayList<Triple<Int, Int, Int>>()
        override fun tile(z: Int, x: Int, y: Int): Bitmap? {
            requests.add(Triple(z, x, y))
            return null
        }
    }

    @Test
    fun `지도 칸 크기와 좌표들이 지도 안에 들어온다`() {
        val report = sampleReport()
        val rect = RectF(40f, 400f, 1040f, 1040f)
        val points = report.rows.flatMap { listOfNotNull(it.fromPoint, it.viaPoint, it.toPoint) }
        val fit = ReportRenderer.fit(points, rect.width(), rect.height())

        assertTrue("줌이 범위를 벗어났다: ${fit.zoom}", fit.zoom in 4..16)
        points.forEach { p ->
            val x = ReportRenderer.screenX(p, fit, rect)
            val y = ReportRenderer.screenY(p, fit, rect)
            assertTrue("마커 x 가 지도 밖: $x", x >= rect.left - 1f && x <= rect.right + 1f)
            assertTrue("마커 y 가 지도 밖: $y", y >= rect.top - 1f && y <= rect.bottom + 1f)
        }
    }

    @Test
    fun `점이 멀리 흩어질수록 줌이 낮아진다`() {
        val close = listOf(GeoPoint(37.45, 126.99), GeoPoint(37.46, 127.00))
        val far = listOf(GeoPoint(37.45, 126.99), GeoPoint(37.60, 127.10))
        val closeFit = ReportRenderer.fit(close, 1000f, 640f)
        val farFit = ReportRenderer.fit(far, 1000f, 640f)
        assertTrue("가까운 점들(${closeFit.zoom})이 먼 점들(${farFit.zoom})보다 확대돼야 한다", closeFit.zoom >= farFit.zoom)
        assertTrue(farFit.zoom in 4..16)
    }

    @Test
    fun `한 점만 있으면 그 점이 지도 가운데 온다`() {
        val p = GeoPoint(37.45, 126.99)
        val rect = RectF(0f, 0f, 1000f, 640f)
        val fit = ReportRenderer.fit(listOf(p), rect.width(), rect.height())
        assertEquals(rect.centerX(), ReportRenderer.screenX(p, fit, rect), 1f)
        assertEquals(rect.centerY(), ReportRenderer.screenY(p, fit, rect), 1f)
    }

    @Test
    fun `지도 타일을 실제로 요청하고 요청 범위가 타일 격자 안이다`() {
        val tiles = RecordingTiles()
        val report = sampleReport()
        val bitmap = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, tiles)

        assertEquals(ReportRenderer.BASE_WIDTH, bitmap.width)
        assertEquals(ReportRenderer.heightFor(report, ReportRenderer.BASE_WIDTH), bitmap.height)
        assertTrue("타일을 한 장도 요청하지 않았다 — 지도가 빈칸이 된다", tiles.requests.isNotEmpty())

        val zoom = tiles.requests.first().first
        val limit = 1 shl zoom
        tiles.requests.forEach { (z, x, y) ->
            assertEquals(zoom, z)
            assertTrue("타일 x 범위 밖: $x", x in 0 until limit)
            assertTrue("타일 y 범위 밖: $y", y in 0 until limit)
        }
    }

    @Test
    fun `좌표가 없는 날은 타일을 요청하지 않고 안내 카드를 그린다`() {
        val tiles = RecordingTiles()
        val report = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 28_000, "모르는곳", "역시모르는곳")))
        val bitmap = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, tiles)
        assertTrue(tiles.requests.isEmpty())
        assertNotNull(bitmap)
        assertTrue(bitmap.height > 0)
    }

    @Test
    fun `기록이 없는 날도 그리기가 끝난다`() {
        val report = DayReportCalc.build(day, emptyList())
        val bitmap = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, RecordingTiles())
        assertEquals(ReportRenderer.BASE_WIDTH, bitmap.width)
        assertEquals(ReportRenderer.heightFor(report, ReportRenderer.BASE_WIDTH), bitmap.height)
    }

    @Test
    fun `높이는 콜 수에 따라 늘어난다`() {
        val short = DayReportCalc.build(day, listOf(ride(LocalTime.of(19, 5), 28_000, "사우동", "야탑동")), pointOf = ::pointOf)
        val long = DayReportCalc.build(
            day,
            (1..10).map { i -> ride(LocalTime.of(19 + i % 4, 0), 10_000 + i, "사우동", "야탑동") },
            pointOf = ::pointOf
        )
        assertTrue(ReportRenderer.heightFor(long, 1080) > ReportRenderer.heightFor(short, 1080))
        // 가로가 두 배면 세로도 두 배 (같은 비율)
        assertEquals(
            ReportRenderer.heightFor(long, 1080) * 2,
            ReportRenderer.heightFor(long, 2160)
        )
    }

    @Test
    fun `PNG 로 저장된다`() {
        val bitmap = ReportRenderer.render(sampleReport(), ReportRenderer.BASE_WIDTH, RecordingTiles())
        val out = java.io.ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        assertTrue(out.size() > 0)
    }

    @Test
    fun `고해상도로도 같은 비율로 그려진다`() {
        val report = sampleReport()
        val normal = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, RecordingTiles())
        val big = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, RecordingTiles(), exportScale = 2f)
        assertEquals(normal.width * 2, big.width)
        assertEquals(normal.height * 2, big.height)
    }
}

/**
 * 실제 픽셀 검사 — 네이티브 그래픽 모드에서만 가능하다.
 * 지도가 **빈칸이 되지 않는지**가 이 기능의 핵심 요구라 픽셀로 직접 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportRendererPixelTest {

    private val day = LocalDate.of(2026, 12, 11)

    private fun ride(at: LocalTime, amount: Int, from: String, to: String) = Ride(
        businessDay = day,
        timeMillis = BizTime.millisOf(day, at),
        platformId = "kakao",
        service = ServiceType.DAERI,
        payment = PaymentType.CASH,
        gross = amount,
        feePercent = 20.0,
        feeAmount = amount / 5,
        tip = 0,
        insuranceAmount = 0,
        fromPlace = from,
        toPlace = to
    )

    private fun report() = DayReportCalc.build(
        day = day,
        rides = listOf(
            ride(LocalTime.of(19, 5), 28_000, "사우동", "야탑동"),
            ride(LocalTime.of(19, 46), 39_200, "율목동", "복가좌동"),
            ride(LocalTime.of(21, 21), 24_800, "동곡동", "정릉동")
        ),
        pointOf = { name ->
            when (name) {
                "사우동" -> GeoPoint(37.4520, 126.9900)
                "야탑동" -> GeoPoint(37.4113, 127.1280)
                "율목동" -> GeoPoint(37.4720, 126.9930)
                "복가좌동" -> GeoPoint(37.4890, 126.8890)
                "동곡동" -> GeoPoint(37.5030, 127.0450)
                "정릉동" -> GeoPoint(37.6030, 127.0100)
                else -> null
            }
        }
    )

    private class SolidTiles(private val color: Int) : TileSource {
        val tile: Bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        override fun tile(z: Int, x: Int, y: Int): Bitmap = tile
    }

    private fun count(bitmap: Bitmap, color: Int): Int {
        var n = 0
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 2) {
                if (bitmap.getPixel(x, y) == color) n++
            }
        }
        return n
    }

    @Test
    fun `타일이 지도 칸을 채운다`() {
        val tileColor = Color.rgb(232, 224, 208)
        val bitmap = ReportRenderer.render(report(), ReportRenderer.BASE_WIDTH, SolidTiles(tileColor))
        val tiles = count(bitmap, tileColor)
        assertTrue("지도가 타일로 채워지지 않았다 ($tiles)", tiles > 20_000)
    }

    @Test
    fun `타일이 없어도 경로와 번호 마커가 보인다`() {
        val bitmap = ReportRenderer.render(report(), ReportRenderer.BASE_WIDTH, NoTiles)
        report().rows.forEach { row ->
            val pixels = count(bitmap, row.color)
            assertTrue("${row.number}번 마커·경로 색이 안 보인다 ($pixels)", pixels > 60)
        }
    }

    @Test
    fun `어두운 배경 위에 밝은 글자가 그려진다`() {
        val bitmap = ReportRenderer.render(report(), ReportRenderer.BASE_WIDTH, NoTiles)
        var light = 0
        var dark = 0
        for (y in 0 until 360) {
            for (x in 0 until bitmap.width step 3) {
                val c = bitmap.getPixel(x, y)
                val l = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
                if (l > 200) light++ else if (l < 40) dark++
            }
        }
        assertTrue("상단 요약에 밝은 글자가 없다 (light=$light)", light > 150)
        assertTrue("배경이 어둡지 않다 (dark=$dark)", dark > 1_000)
    }
}
