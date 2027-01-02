package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.AppShare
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

    // ------------------------------------------------------- 꼬리말 링크 (v1.1.9)

    @Test
    fun `꼬리말 링크는 정식 출시 패키지의 Play 스토어 주소를 가리킨다`() {
        assertEquals(
            "대리장부 받기 — play.google.com/store/apps/details?id=com.youngsu.daeriledger",
            ReportRenderer.footerLink()
        )
        // 그림은 눌리지 않으니 `https://` 는 뺀 채로, 글자만 읽어도 같은 곳을 가리켜야 한다
        assertTrue(ReportRenderer.footerLink().endsWith(AppShare.playStoreShortUrl()))
    }

    @Test
    fun `꼬리말 두 줄이 카드 안 아래쪽에 들어간다`() {
        val report = sampleReport()
        val (creditY, linkY) = ReportRenderer.footerBaselines(report, 1f)
        val h = ReportRenderer.heightFor(report, ReportRenderer.BASE_WIDTH).toFloat()

        assertTrue("안내 줄이 링크 줄보다 위에 있어야 해요", creditY < linkY)
        assertTrue("링크 줄이 카드 밖으로 나갔어요", linkY <= h - 8f)
        assertTrue("링크 줄이 카드 맨 아래에 붙었어요", linkY > h - 60f)
        assertTrue("안내 줄이 표와 겹칠 만큼 올라갔어요", creditY > h - 100f)
        // 콜이 늘어 카드가 길어져도 꼬리말은 늘 같은 자리(맨 아래)에 있다
        val long = DayReportCalc.build(
            day,
            (1..12).map { i -> ride(LocalTime.of(19 + i % 4, 0), 10_000 + i, "사우동", "야탑동") },
            pointOf = ::pointOf
        )
        val longH = ReportRenderer.heightFor(long, ReportRenderer.BASE_WIDTH).toFloat()
        assertEquals(linkY + (longH - h), ReportRenderer.footerBaselines(long, 1f).second, 0.01f)
    }

    // ---------------------------------------------- 하단 합계 줄 제거 (v1.1.59)

    @Test
    fun `마지막 콜 행 아래에는 합계 줄 없이 꼬리말 여백만 남는다`() {
        val report = sampleReport()
        val bottom = ReportRenderer.tableContentBottom(report, 1f)
        val (creditY, _) = ReportRenderer.footerBaselines(report, 1f)
        // 꼬리말 안내 줄은 글자 크기 20 — 밑선에서 20px 위가 글자 꼭대기
        val gap = (creditY - 20f) - bottom
        assertTrue("마지막 콜 행과 꼬리말 사이가 너무 좁다 ($gap)", gap >= 48f)
        assertTrue("마지막 콜 행과 꼬리말 사이가 너무 넓다 — 합계 줄 자리가 남았다 ($gap)", gap <= 100f)
        // 카드 높이는 마지막 콜 행 + 꼬리말 높이 뿐 — 예전 합계 줄(104px) 만큼 짧아졌다
        val h = ReportRenderer.heightFor(report, ReportRenderer.BASE_WIDTH).toFloat()
        assertTrue("카드 아래에 빈 자리가 남았다 (${h - bottom})", h - bottom < 170f)
        assertTrue("꼬리말 링크 줄이 카드 밖으로 나갔다", ReportRenderer.footerBaselines(report, 1f).second <= h - 8f)
    }

    @Test
    fun `운행·공차 거리를 합친 요약 줄이 한 줄에 다 들어간다`() {
        val report = sampleReport()
        val line = report.statsLine()
        assertTrue("요약 줄에 운행/공차 내역이 없다: $line", line.contains("(운행 ") && line.contains(" · 공차 "))
        val paint = android.graphics.Paint().apply {
            textSize = 27f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        }
        val width = paint.measureText(line)
        assertTrue("요약 줄이 카드 폭(${ReportRenderer.BASE_WIDTH - 80f})을 넘어 줄여진다: $width — $line", width <= ReportRenderer.BASE_WIDTH - 80f)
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

    /** 한 줄 구역에서 배경보다 밝은(글자) 픽셀 수 — 줄 사이에 글자가 있는지 본다 */
    private fun brightPixels(bitmap: Bitmap, top: Int, bottom: Int): Int {
        var n = 0
        for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(bitmap.height)) {
            for (x in 0 until bitmap.width) {
                val c = bitmap.getPixel(x, y)
                if ((Color.red(c) + Color.green(c) + Color.blue(c)) / 3 > 90) n++
            }
        }
        return n
    }

    @Test
    fun `카드 맨 아래에는 합계 금액이 더 그려지지 않는다`() {
        val report = report()
        val bitmap = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, NoTiles)
        val bottom = ReportRenderer.tableContentBottom(report, 1f).toInt()
        var amber = 0
        for (y in (bottom + 2).coerceAtLeast(0) until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val c = bitmap.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                // 예전 합계 금액은 호박색 0xFFFFC24B 였다 — 표 아래에는 이 색이 남으면 안 된다
                if (r >= 230 && g in 170..210 && b in 40..110) amber++
            }
        }
        assertEquals("마지막 콜 행 아래에 합계 금액(호박색)이 남았다 ($amber)", 0, amber)
        // 꼬리말 안내·링크 줄은 그대로 그려진다
        val (creditY, linkY) = ReportRenderer.footerBaselines(report, 1f)
        assertTrue("꼬리말 안내 줄이 안 보인다", brightPixels(bitmap, creditY.toInt() - 20, creditY.toInt()) > 60)
        assertTrue("꼬리말 링크 줄이 안 보인다", brightPixels(bitmap, linkY.toInt() - 20, linkY.toInt()) > 100)
    }

    @Test
    fun `카드 맨 아래에 내려받기 링크가 그려지고 잘리지 않는다`() {
        val report = report()
        val bitmap = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, NoTiles)
        val (creditY, linkY) = ReportRenderer.footerBaselines(report, 1f)

        val credit = brightPixels(bitmap, creditY.toInt() - 20, creditY.toInt())
        val link = brightPixels(bitmap, linkY.toInt() - 20, linkY.toInt())
        assertTrue("꼬리말 안내 줄이 안 보인다 ($credit)", credit > 60)
        assertTrue("꼬리말 링크 줄이 안 보인다 ($link)", link > 100)
        // 링크가 안내 줄보다 길다 = 주소가 줄여지지 않고 그대로 그려졌다
        assertTrue("링크 줄이 안내 줄보다 짧다 (credit=$credit link=$link)", link > credit)
        // 카드 아래로 글자가 삐져나가지 않는다
        assertEquals("맨 아래 여백에 글자가 남았다", 0, brightPixels(bitmap, bitmap.height - 6, bitmap.height))
    }
}
