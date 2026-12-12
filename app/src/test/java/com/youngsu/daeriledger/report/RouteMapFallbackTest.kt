package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Canvas
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

/**
 * v1.1.2 — **확대해도 지도가 까맣게 비지 않는지** 실제 픽셀로 확인한다.
 *
 * 새 타일(이 배율의 줌)이 아직 오지 않은 상태에서 [ReportRenderer.drawRouteMap] 를 그려,
 * 화면이 어두운 바탕색으로 남는 면적이 얼마인지 센다. 상위 줌 타일을 잘라 채우는 수정 덕분에
 * 타일이 모자라도 화면은 지도 색으로 덮여야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RouteMapFallbackTest {

    private val width = 1080
    private val height = 1500

    /** 지도 바탕색 ([ReportRenderer] 의 MAP_BACKDROP) — 이 색이 남아 있으면 '빈 지도'다 */
    private val backdrop = 0xFF121A23.toInt()

    /** 상위 줌 타일에 칠하는 밝은 색 — 지도가 깔렸는지 눈으로도 구분된다 */
    private val parentColor = 0xFFDCE6EF.toInt()

    private val points = mapOf(
        "사우동" to GeoPoint(37.4520, 126.9900),
        "야탑동" to GeoPoint(37.4113, 127.1280),
        "율목동" to GeoPoint(37.4720, 126.9930),
        "정릉동" to GeoPoint(37.6030, 127.0100)
    )

    private val day = LocalDate.of(2026, 12, 11)

    private fun report(): DayReportCalc.Report {
        val pairs = listOf(
            LocalTime.of(19, 5) to ("사우동" to "야탑동"),
            LocalTime.of(20, 30) to ("율목동" to "정릉동")
        )
        val rides = pairs.map { (at, pair) ->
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
                toPlace = pair.second,
                durationMinutes = 40
            )
        }
        return DayReportCalc.build(day = day, rides = rides, pointOf = { points[it] })
    }

    private fun solidTile(color: Int): Bitmap =
        Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { Canvas(it).drawColor(color) }

    private fun render(tiles: TileSource, zoom: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        ReportRenderer.drawRouteMap(
            canvas = Canvas(bitmap),
            report = report(),
            width = width.toFloat(),
            height = height.toFloat(),
            s = 1f,
            tiles = tiles,
            zoom = zoom,
            panX = 0f,
            panY = 0f
        )
        return bitmap
    }

    /** 어두운 바탕색이 남은 비율 */
    private fun backdropShare(bitmap: Bitmap): Double {
        var dark = 0
        var total = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                total++
                if (bitmap.getPixel(x, y) == backdrop) dark++
                x += 4
            }
            y += 4
        }
        return dark.toDouble() / total
    }

    @Test
    fun `타일이 모자라도 상위 줌 타일로 화면을 채운다`() {
        val base = ReportRenderer.frameOf(report(), width.toFloat(), height.toFloat()).zoom
        val onlyParents = object : TileSource {
            private val tile = solidTile(parentColor)
            override fun tile(z: Int, x: Int, y: Int): Bitmap? = if (z <= base) tile else null
        }

        val zoomed = render(onlyParents, RouteMapMath.MAX_ZOOM)
        val share = backdropShare(zoomed)
        assertTrue("상위 줌 타일로 채워졌어야 한다 (빈 바탕 ${(share * 100).toInt()}%)", share < 0.05)

        val empty = backdropShare(render(NoTiles, RouteMapMath.MAX_ZOOM))
        assertTrue("타일이 하나도 없으면 어두운 바탕이 남는다", empty > 0.3)

        save("route-map-parent-only", zoomed)
        save("route-map-parent-only-2x", render(onlyParents, 2.5f))
        save("route-map-no-tiles", render(NoTiles, RouteMapMath.MAX_ZOOM))
    }

    /** 확인용 그림 — `app/build/report-previews/` 에 남긴다 */
    private fun save(name: String, bitmap: Bitmap) {
        runCatching {
            val dir = java.io.File("build/report-previews").apply { mkdirs() }
            java.io.File(dir, "$name.png").outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    @Test
    fun `그 배율의 타일이 오면 상위 타일 대신 그 타일을 그린다`() {
        val exact = 0xFF3366CC.toInt()
        val onlyParents = object : TileSource {
            private val parent = solidTile(parentColor)
            private val own = solidTile(exact)
            override fun tile(z: Int, x: Int, y: Int): Bitmap? =
                if (z >= RouteMapMath.TILE_MAX_ZOOM - 6) own else parent
        }
        val bitmap = render(onlyParents, RouteMapMath.MAX_ZOOM)
        var found = false
        var y = 200
        while (y < bitmap.height - 200 && !found) {
            var x = 200
            while (x < bitmap.width - 200) {
                if (bitmap.getPixel(x, y) == exact) {
                    found = true
                    break
                }
                x += 3
            }
            y += 3
        }
        assertTrue("새 타일이 오면 그 타일 색이 보여야 한다", found)
    }
}
