package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.youngsu.daeriledger.data.Platforms
import com.youngsu.daeriledger.util.BizTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * 하루 운행 리포트를 **한 장의 PNG** 로 그린다 (나이트로그 스타일).
 *
 * 화면 캡처가 아니라 처음부터 비트맵에 직접 그리기 때문에, 카카오맵/뷰 캡처에서 흔한
 * '지도가 빈칸으로 나오는' 문제가 없다. 지도는 앱이 이미 쓰는 OpenStreetMap 타일을
 * [TileSource] 로 받아 깔고, 그 위에 콜 순서 번호 마커와 색 경로선을 그린다.
 * 인터넷이 없어 타일을 못 받으면 격자 바탕 위에 경로·마커만 그려 지도 칸이 비지 않는다.
 *
 * 모든 크기는 가로 1080px 기준으로 설계하고 `scale = widthPx / 1080` 로 곱해 쓴다.
 */
object ReportRenderer {

    /** 설계 기준 가로 폭 */
    const val BASE_WIDTH = 1080

    // ---- 색 (다크 카드)
    private const val BG_TOP = 0xFF0C1118.toInt()
    private const val BG_BOTTOM = 0xFF070A0F.toInt()
    private const val TEXT_MAIN = 0xFFF3F7FB.toInt()
    private const val TEXT_SUB = 0xFF9AA8B8.toInt()
    private const val TEXT_FAINT = 0xFF61707F.toInt()
    private const val PROFIT = 0xFF46D98A.toInt()
    private const val LOSS = 0xFFFF6B6B.toInt()
    private const val MAP_BACKDROP = 0xFF121A23.toInt()
    private const val MAP_GRID = 0xFF1D2937.toInt()
    private const val MAP_EDGE = 0xFF243040.toInt()
    private const val DIVIDER = 0xFF1E2836.toInt()

    // ---- 레이아웃 (1080 기준 px)
    private const val PAD = 40f
    private const val MAP_HEIGHT = 640f
    private const val ROW_HEIGHT = 118f
    private const val MAP_RADIUS = 26f

    /** 리포트 한 장의 높이 — 화면이 미리 자리를 잡을 때 쓴다 */
    fun heightFor(report: DayReportCalc.Report, widthPx: Int): Int {
        val s = widthPx.toFloat() / BASE_WIDTH
        val rows = if (report.isEmpty) 1 else report.rows.size
        val body = 372f + MAP_HEIGHT + 34f + 56f + rows * ROW_HEIGHT + 104f + 96f
        return (body * s).roundToInt().coerceAtLeast((400 * s).roundToInt())
    }

    /** 리포트 그림 안에서 **지도 칸이 차지하는 영역**(그림 좌표) — 탭한 곳이 지도인지 판단할 때 쓴다 */
    fun mapBounds(widthPx: Int): RectF {
        val s = widthPx.toFloat() / BASE_WIDTH
        return RectF(PAD * s, 372f * s, (BASE_WIDTH - PAD) * s, (372f + MAP_HEIGHT) * s)
    }

    /**
     * 리포트를 비트맵으로 그린다. 네트워크(타일)를 타므로 워커 스레드에서 부른다.
     * @param exportScale 1.0 이면 가로 [widthPx], 2.0 이면 두 배 해상도(공유용 고해상도)
     */
    fun render(
        report: DayReportCalc.Report,
        widthPx: Int = BASE_WIDTH,
        tiles: TileSource = NoTiles,
        exportScale: Float = 1f
    ): Bitmap {
        val w = (widthPx * exportScale).roundToInt()
        val h = (heightFor(report, widthPx) * exportScale).roundToInt()
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = w.toFloat() / BASE_WIDTH
        draw(canvas, report, s, tiles)
        return bitmap
    }

    // ------------------------------------------------------------------ 그리기

    private fun draw(canvas: Canvas, report: DayReportCalc.Report, s: Float, tiles: TileSource) {
        val w = BASE_WIDTH * s
        val h = heightFor(report, BASE_WIDTH) * s

        canvas.drawPaint(
            Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h,
                    BG_TOP, BG_BOTTOM, Shader.TileMode.CLAMP
                )
            }
        )

        val bold = Typeface.create("sans-serif", Typeface.BOLD)
        val normal = Typeface.create("sans-serif", Typeface.NORMAL)
        val pad = PAD * s

        // ---- 상단 요약
        val y = headerBlock(canvas, report, s, pad, bold, normal)

        // ---- 지도
        val mapRect = RectF(pad, y, w - pad, y + MAP_HEIGHT * s)
        drawMap(canvas, report, mapRect, s, tiles, bold)
        var cursor = mapRect.bottom + 34f * s

        // ---- 콜 목록 표
        cursor = table(canvas, report, s, pad, cursor, bold, normal)

        // ---- 꼬리말
        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_FAINT
            textSize = 22f * s
        }
        canvas.drawText(
            "대리장부 자동 기록 · 지도 © OpenStreetMap",
            pad,
            min(cursor + 34f * s, h - 28f * s),
            footer
        )
    }

    /** 제목·큰 금액·실수익·요약 줄·어제 비교 — 다음에 그릴 y 를 돌려준다 */
    private fun headerBlock(
        canvas: Canvas,
        report: DayReportCalc.Report,
        s: Float,
        pad: Float,
        bold: Typeface,
        normal: Typeface
    ): Float {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 30f * s
            typeface = normal
            letterSpacing = 0.01f
        }
        canvas.drawText(
            "${BizTime.dayTitle(report.day)} · 대리장부",
            pad, 66f * s, titlePaint
        )

        // 오른쪽 위 — 큰 숫자가 오늘 화면의 `총수입` 과 같은 기준(총매출 + 팁)이라는 걸 밝혀 둔다 (v1.1.1)
        val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_FAINT
            textSize = 24f * s
            typeface = normal
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(
            if (report.tips > 0) "총수입 · 팁 포함" else "총수입",
            BASE_WIDTH * s - pad, 66f * s, captionPaint
        )

        // 큰 숫자 = 총수입 (총매출 + 팁·경유비) — 오늘 화면 `오늘 총수입` 과 같은 값
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 92f * s
            typeface = bold
            fontFeatureSettings = "tnum"
        }
        val amountText = String.format(Locale.KOREA, "%,d", report.income)
        val amountBaseline = 168f * s
        canvas.drawText(amountText, pad, amountBaseline, amountPaint)
        val amountWidth = amountPaint.measureText(amountText)
        val wonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 48f * s
            typeface = bold
        }
        canvas.drawText("원", pad + amountWidth + 8f * s, amountBaseline, wonPaint)

        // 실수익 (작은 글씨) — 팁·지출이 있으면 같은 줄에 붙여 오늘 화면과 같은 기준으로
        val netPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (report.net < 0) LOSS else PROFIT
            textSize = 32f * s
            typeface = bold
            fontFeatureSettings = "tnum"
        }
        drawFitted(canvas, report.incomeLine(), pad, 214f * s, netPaint, (BASE_WIDTH - 2 * PAD) * s, 22f * s)

        // 콜 건수 · 운행시간 · 시간당 수입 · 대기 (운행 시간을 적은 날과 아닌 날 문구가 다르다)
        val statPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 27f * s
            typeface = normal
            fontFeatureSettings = "tnum"
        }
        drawFitted(canvas, report.statsLine(), pad, 268f * s, statPaint, (BASE_WIDTH - 2 * PAD) * s, 19f * s)

        // 어제 대비
        val deltaLabel = report.deltaLabel()
        if (deltaLabel != null) {
            val delta = report.deltaVsYesterday ?: 0
            val arrow = if (delta >= 0) " ▲" else " ▼"
            val deltaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (delta >= 0) PROFIT else LOSS
                textSize = 29f * s
                typeface = bold
                fontFeatureSettings = "tnum"
            }
            canvas.drawText(deltaLabel + arrow, pad, 314f * s, deltaPaint)
        } else {
            val quiet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_FAINT
                textSize = 27f * s
                typeface = normal
            }
            canvas.drawText("어제 기록이 없어 비교는 생략했어요", pad, 314f * s, quiet)
        }
        return 372f * s
    }

    // -------------------------------------------------------------------- 지도

    private fun drawMap(
        canvas: Canvas,
        report: DayReportCalc.Report,
        rect: RectF,
        s: Float,
        tiles: TileSource,
        bold: Typeface
    ) {
        val rounded = Path().apply { addRoundRect(rect, MAP_RADIUS * s, MAP_RADIUS * s, Path.Direction.CW) }

        canvas.save()
        canvas.clipPath(rounded)

        canvas.drawRect(rect, Paint().apply { color = MAP_BACKDROP })

        val points = ArrayList<GeoPoint>(report.rows.size * 3)
        report.rows.forEach { row ->
            row.fromPoint?.let { points.add(it) }
            row.viaPoint?.let { points.add(it) }
            row.toPoint?.let { points.add(it) }
        }

        var tileHits = 0
        if (points.isNotEmpty()) {
            val fit = fit(points, rect.width(), rect.height())
            tileHits = drawTiles(canvas, rect, fit, s, tiles)
            drawRoutes(canvas, report, rect, fit, s)
            drawMarkers(canvas, report, rect, fit, s, bold)
        } else {
            drawGrid(canvas, rect, s)
            val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 28f * s
                typeface = bold
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                "이 날은 지도에 표시할 좌표가 없어요",
                rect.centerX(), rect.centerY() + 10f * s, empty
            )
            val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_FAINT
                textSize = 22f * s
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                "출발지·도착지를 콜밭 이름으로 적으면 다음부터 지도에 그려져요",
                rect.centerX(), rect.centerY() + 48f * s, hint
            )
        }

        // 지도 출처·상태 (OSM 이용 정책상 표기)
        val credit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (tileHits > 0) 0xCCFFFFFF.toInt() else TEXT_FAINT
            textSize = 20f * s
            textAlign = Paint.Align.RIGHT
        }
        if (tileHits > 0) {
            val label = "© OpenStreetMap"
            val tw = credit.measureText(label)
            canvas.drawRoundRect(
                RectF(rect.right - tw - 24f * s, rect.bottom - 34f * s, rect.right - 8f * s, rect.bottom - 6f * s),
                6f * s, 6f * s, Paint().apply { color = 0x8C0C1118.toInt() }
            )
            canvas.drawText(label, rect.right - 16f * s, rect.bottom - 13f * s, credit)
        } else if (points.isNotEmpty()) {
            val offline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_FAINT
                textSize = 20f * s
                textAlign = Paint.Align.LEFT
            }
            canvas.drawText(
                "지도는 인터넷이 연결되면 함께 표시돼요",
                rect.left + 16f * s, rect.bottom - 14f * s, offline
            )
        }

        canvas.restore()
        canvas.drawRoundRect(rect, MAP_RADIUS * s, MAP_RADIUS * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * s
            color = MAP_EDGE
        })
    }

    /**
     * 지도 배율 — 화면에 보이는 영역의 중심(정규 좌표)과 타일 줌.
     *
     * v1.1.2 부터 [RouteMapView][com.youngsu.daeriledger.ui.report.RouteMapView] 가 리포트·화면 크기가
     * 바뀔 때 한 번만 계산해 두고([frameOf]) 매 프레임 그대로 넘긴다 — 확대·이동할 때마다
     * 좌표 전체를 다시 훑지 않아도 된다.
     */
    data class Fit(val zoom: Int, val centerX: Double, val centerY: Double)

    /** 리포트와 화면 크기로 지도 틀을 잡는다 — 매 프레임 같은 계산을 되풀이하지 않게 밖에서 한 번만 */
    fun frameOf(report: DayReportCalc.Report, width: Float, height: Float): Fit =
        fit(pointsOf(report), width, height)

    /** 좌표들이 지도 칸 안에 다 들어오는 줌·중심을 고른다 (테스트에서 직접 확인한다) */
    internal fun fit(points: List<GeoPoint>, w: Float, h: Float): Fit {
        // 혼자 아주 멀리 떨어진 좌표(오인식)는 배율에서 뺀다 — 한 점 때문에 지도가 한반도 전체로 축소되던 문제 (v1.1.1)
        val core = PlacePick.coreIndices(
            points.map { PlacePick.Candidate(it.lat, it.lng) },
            maxKm = 300.0
        ).map { points[it] }.ifEmpty { points }
        val xs = core.map { lonToWorldX(it.lng) }
        val ys = core.map { latToWorldY(it.lat) }
        val minX = xs.min(); val maxX = xs.max()
        val minY = ys.min(); val maxY = ys.max()
        val cx = (minX + maxX) / 2.0
        val cy = (minY + maxY) / 2.0

        // 마커(반지름 22px)·여백이 잘리지 않게 84% 안에 맞춘다
        val usableW = w * 0.84
        val usableH = h * 0.80
        val margin = 70f
        for (z in 16 downTo 4) {
            val world = 256.0 * Math.pow(2.0, z.toDouble())
            val spanX = (maxX - minX) * world
            val spanY = (maxY - minY) * world
            if (spanX <= (usableW - margin) && spanY <= (usableH - margin)) {
                return Fit(z, cx, cy)
            }
        }
        return Fit(4, cx, cy)
    }

    internal fun worldPixelSize(zoom: Int): Double = 256.0 * Math.pow(2.0, zoom.toDouble())

    // ------------------------------------------------- 전체화면 동선 지도 (뷰어)

    /** 지도에 깔 타일 한 장의 좌표 */
    data class TileRef(val z: Int, val x: Int, val y: Int)

    /** 리포트의 모든 좌표 — 출발·경유·도착 */
    private fun pointsOf(report: DayReportCalc.Report): List<GeoPoint> {
        val points = ArrayList<GeoPoint>(report.rows.size * 3)
        report.rows.forEach { row ->
            row.fromPoint?.let { points.add(it) }
            row.viaPoint?.let { points.add(it) }
            row.toPoint?.let { points.add(it) }
        }
        return points
    }

    /**
     * 동선 지도 뷰어가 지금 화면에 보여 줄 **타일 목록** — 미리 받아 두는 데 쓴다.
     * [drawRouteMap] 과 같은 계산을 쓰기 때문에 받은 타일이 그대로 깔린다.
     */
    fun visibleTiles(
        report: DayReportCalc.Report,
        width: Float,
        height: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
        frame: Fit? = null
    ): List<TileRef> {
        if (width <= 0f || height <= 0f) return emptyList()
        val points = pointsOf(report)
        if (points.isEmpty()) return emptyList()
        val base = frame ?: fit(points, width, height)
        val z = RouteMapMath.clampZoom(zoom)
        val tileZoom = RouteMapMath.tileZoom(base.zoom, z)
        val f = RouteMapMath.tileScale(base.zoom, z, tileZoom)
        val world = 256.0 * Math.pow(2.0, tileZoom.toDouble())
        val n = 1 shl tileZoom
        val centerX = base.centerX * world - panX / f
        val centerY = base.centerY * world - panY / f
        val originX = centerX - width / 2.0 / f
        val originY = centerY - height / 2.0 / f
        val step = 256.0 * f
        val x0 = floor(originX / 256.0).toInt()
        val x1 = floor((originX + width / f) / 256.0).toInt()
        val y0 = floor(originY / 256.0).toInt()
        val y1 = floor((originY + height / f) / 256.0).toInt()
        val out = ArrayList<TileRef>()
        // 너무 넓게 잡히면 앞쪽 몇 장만 — 메모리·요청 폭주 방지
        for (tx in x0..x1) {
            for (ty in y0..y1) {
                if (ty < 0 || ty >= n) continue
                val wrapped = ((tx % n) + n) % n
                out.add(TileRef(tileZoom, wrapped, ty))
                if (out.size >= 60) return out
            }
        }
        return out
    }

    /**
     * **전체화면 동선 지도** 한 판 — 확대 배율에 맞춰 타일을 다시 깔고 경로·번호 마커·동네 이름을 그린다.
     *
     * @param zoom 1 = 동선 전체가 다 보이는 배율, [RouteMapMath.MAX_ZOOM] 까지
     * @param panX 한 손가락 이동(화면 px). 확대한 만큼만 움직인다
     * @param s 글자·선 굵기 기준 배율 (화면 폭 / 1080)
     */
    fun drawRouteMap(
        canvas: Canvas,
        report: DayReportCalc.Report,
        width: Float,
        height: Float,
        s: Float,
        tiles: TileSource,
        zoom: Float,
        panX: Float,
        panY: Float,
        frame: Fit? = null
    ) {
        val rect = RectF(0f, 0f, width, height)
        canvas.drawRect(rect, Paint().apply { color = MAP_BACKDROP })
        val points = pointsOf(report)
        if (points.isEmpty()) {
            drawGrid(canvas, rect, s)
            val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 30f * s
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("이 날은 지도에 표시할 좌표가 없어요", rect.centerX(), rect.centerY(), empty)
            return
        }

        val base = frame ?: fit(points, width, height)
        val z = RouteMapMath.clampZoom(zoom)
        val tileZoom = RouteMapMath.tileZoom(base.zoom, z)
        val f = RouteMapMath.tileScale(base.zoom, z, tileZoom)
        val world = 256.0 * Math.pow(2.0, tileZoom.toDouble())
        val n = 1 shl tileZoom
        val centerX = base.centerX * world - panX / f
        val centerY = base.centerY * world - panY / f
        fun sx(p: GeoPoint): Float = (rect.centerX() + (lonToWorldX(p.lng) * world - centerX) * f).toFloat()
        fun sy(p: GeoPoint): Float = (rect.centerY() + (latToWorldY(p.lat) * world - centerY) * f).toFloat()

        // ---- 타일 (미리 받아 둔 것만 — 뷰어가 워커 스레드에서 채운다)
        val originX = centerX - width / 2.0 / f
        val originY = centerY - height / 2.0 / f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val dst = RectF()
        val src = Rect()
        var drawn = 0
        val x0 = floor(originX / 256.0).toInt()
        val x1 = floor((originX + width / f) / 256.0).toInt()
        val y0 = floor(originY / 256.0).toInt()
        val y1 = floor((originY + height / f) / 256.0).toInt()
        for (tx in x0..x1) {
            for (ty in y0..y1) {
                if (ty < 0 || ty >= n) continue
                val left = ((tx * 256.0 - originX) * f).toFloat()
                val top = ((ty * 256.0 - originY) * f).toFloat()
                dst.set(left, top, left + 256f * f + 1f, top + 256f * f + 1f)
                val wrapped = ((tx % n) + n) % n
                val bmp = tiles.tile(tileZoom, wrapped, ty)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, dst, paint)
                    drawn++
                    continue
                }
                // v1.1.2 — 이 배율의 타일이 아직 없으면, 이미 받아 둔 상위 줌 타일에서 같은 자리를 잘라
                //  확대해 그린다. 확대하는 순간 네트워크로 새 타일을 받는 1~2초 동안 지도가
                //  까맣게 비던 문제(실기기 녹화 제보)를 막는다. 뭉개질 뿐 같은 지도다.
                for (p in RouteMapMath.parentTiles(tileZoom, wrapped, ty)) {
                    val parent = tiles.tile(p.z, p.x, p.y) ?: continue
                    src.set(p.srcLeft, p.srcTop, p.srcLeft + p.srcSize, p.srcTop + p.srcSize)
                    canvas.drawBitmap(parent, src, dst, paint)
                    drawn++
                    break
                }
            }
        }
        if (drawn == 0) drawGrid(canvas, rect, s)

        // ---- 경로선 — 확대해도 선이 묽지 않게 조금씩 두껍게
        val strokeBase = 9f * s * (1f + (z - RouteMapMath.MIN_ZOOM) * 0.18f)
        report.rows.forEach { row ->
            val pts = ArrayList<Pair<Float, Float>>(3)
            row.fromPoint?.let { pts.add(sx(it) to sy(it)) }
            row.viaPoint?.let { pts.add(sx(it) to sy(it)) }
            row.toPoint?.let { pts.add(sx(it) to sy(it)) }
            if (pts.size < 2) return@forEach
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = strokeBase
                color = row.color
                alpha = 230
            }
            val shadow = Paint(line).apply {
                color = 0xFF0B1118.toInt()
                alpha = 130
                strokeWidth = strokeBase * 1.7f
            }
            val path = Path()
            path.moveTo(pts[0].first, pts[0].second)
            for (i in 1 until pts.size) {
                val (px, py) = pts[i - 1]
                val (qx, qy) = pts[i]
                path.lineTo(qx, qy)
                // 경유가 있으면 점으로 표시
                if (i == 1 && pts.size == 3) {
                    canvas.drawCircle(qx, qy, strokeBase * 0.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = row.color })
                }
                if (px == qx && py == qy) continue
            }
            canvas.drawPath(path, shadow)
            canvas.drawPath(path, line)
        }

        // ---- 번호 마커 · 동네 이름
        val bold = Typeface.create("sans-serif", Typeface.BOLD)
        val radius = 22f * s * (1f + (z - RouteMapMath.MIN_ZOOM) * 0.10f)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * s
            color = Color.WHITE
        }
        val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (25f * s * (1f + (z - RouteMapMath.MIN_ZOOM) * 0.10f))
            typeface = bold
            textAlign = Paint.Align.CENTER
            fontFeatureSettings = "tnum"
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF3F7FB.toInt()
            textSize = 24f * s
            typeface = bold
        }
        val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB30C1118.toInt() }
        report.rows.forEach { row ->
            val anchor = row.fromPoint ?: row.toPoint ?: return@forEach
            val cx = sx(anchor)
            val cy = sy(anchor)
            canvas.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = row.color })
            canvas.drawCircle(cx, cy, radius, ring)
            canvas.drawText(row.number.toString(), cx, cy + number.textSize * 0.36f, number)
            // 동네 이름 — 확대했을 때만, 마커 오른쪽에 어두운 반투명 바탕으로
            val name = row.from.ifBlank { row.to }
            if (z >= 1.6f && name.isNotBlank()) {
                val text = name
                val tw = labelPaint.measureText(text)
                val left = cx + radius + 8f * s
                val top = cy - 18f * s
                canvas.drawRoundRect(
                    RectF(left - 6f * s, top, left + tw + 6f * s, top + 30f * s),
                    8f * s, 8f * s, labelBg
                )
                canvas.drawText(text, left, top + 22f * s, labelPaint)
            }
            // 도착지 점
            row.toPoint?.let { to ->
                if (to != row.fromPoint) {
                    val tx = sx(to)
                    val ty = sy(to)
                    canvas.drawCircle(tx, ty, 7f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = row.color })
                    canvas.drawCircle(tx, ty, 7f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 2.5f * s
                        color = Color.WHITE
                    })
                }
            }
        }

        // 출처 표기 (OSM 이용 정책) — 상위 타일을 잘라 그린 경우에도 지도는 OSM 이다
        if (drawn > 0) {
            val credit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xCCFFFFFF.toInt()
                textSize = 20f * s
                textAlign = Paint.Align.RIGHT
            }
            val label = "© OpenStreetMap"
            val tw = credit.measureText(label)
            canvas.drawRoundRect(
                RectF(width - tw - 24f * s, height - 38f * s, width - 8f * s, height - 6f * s),
                6f * s, 6f * s, Paint().apply { color = 0x8C0C1118.toInt() }
            )
            canvas.drawText(label, width - 16f * s, height - 13f * s, credit)
        }
    }

    /**
     * 리포트 계산이 끝나기 전, 동선 지도 자리를 **미리** 보여 준다 (v1.1.2).
     *
     * 예전에는 리포트가 나올 때까지 아무것도 그리지 않아 화면이 새까맣게 비어 있었다.
     * 같은 어두운 바탕 + 격자를 깔고 한 줄만 적어, 기다리는 중인지 알 수 있게 한다.
     */
    fun drawRouteMapWaiting(canvas: Canvas, width: Float, height: Float, s: Float) {
        val rect = RectF(0f, 0f, width, height)
        canvas.drawRect(rect, Paint().apply { color = MAP_BACKDROP })
        drawGrid(canvas, rect, s)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 26f * s
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("동선 지도를 준비하는 중…", rect.centerX(), rect.centerY(), paint)
    }

    /** 타일을 깔고 실제로 그린 장수를 돌려준다 */
    private fun drawTiles(canvas: Canvas, rect: RectF, fit: Fit, s: Float, tiles: TileSource): Int {
        val world = 256.0 * Math.pow(2.0, fit.zoom.toDouble())
        val n = 1 shl fit.zoom
        val originX = fit.centerX * world - rect.width() / 2.0
        val originY = fit.centerY * world - rect.height() / 2.0

        val x0 = floor(originX / 256.0).toInt()
        val x1 = floor((originX + rect.width()) / 256.0).toInt()
        val y0 = floor(originY / 256.0).toInt()
        val y1 = floor((originY + rect.height()) / 256.0).toInt()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        var hits = 0
        val rectF = RectF()
        for (tx in x0..x1) {
            for (ty in y0..y1) {
                if (ty < 0 || ty >= n) continue
                val left = rect.left + (tx * 256.0 - originX).toFloat()
                val top = rect.top + (ty * 256.0 - originY).toFloat()
                rectF.set(left, top, left + 256f + 1f, top + 256f + 1f)
                val wrapped = ((tx % n) + n) % n
                val bmp = tiles.tile(fit.zoom, wrapped, ty)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, rectF, paint)
                    hits++
                } else {
                    canvas.drawRect(rectF, Paint().apply { color = MAP_BACKDROP })
                }
            }
        }
        if (hits == 0) drawGrid(canvas, rect, s)
        return hits
    }

    private fun drawGrid(canvas: Canvas, rect: RectF, s: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MAP_GRID
            strokeWidth = 1.5f * s
        }
        val step = 72f * s
        var x = rect.left + step
        while (x < rect.right) {
            canvas.drawLine(x, rect.top, x, rect.bottom, paint)
            x += step
        }
        var y = rect.top + step
        while (y < rect.bottom) {
            canvas.drawLine(rect.left, y, rect.right, y, paint)
            y += step
        }
    }

    internal fun screenX(p: GeoPoint, fit: Fit, rect: RectF): Float {
        val world = 256.0 * Math.pow(2.0, fit.zoom.toDouble())
        return (rect.left + rect.width() / 2.0 + (lonToWorldX(p.lng) - fit.centerX) * world).toFloat()
    }

    internal fun screenY(p: GeoPoint, fit: Fit, rect: RectF): Float {
        val world = 256.0 * Math.pow(2.0, fit.zoom.toDouble())
        return (rect.top + rect.height() / 2.0 + (latToWorldY(p.lat) - fit.centerY) * world).toFloat()
    }

    /** 콜마다 출발 → (경유) → 도착 색 경로선 — 가운데를 살짝 휘어 겹쳐도 구분되게 */
    private fun drawRoutes(
        canvas: Canvas,
        report: DayReportCalc.Report,
        rect: RectF,
        fit: Fit,
        s: Float
    ) {
        report.rows.forEach { row ->
            val pts = ArrayList<Pair<Float, Float>>(3)
            row.fromPoint?.let { pts.add(screenX(it, fit, rect) to screenY(it, fit, rect)) }
            row.viaPoint?.let { pts.add(screenX(it, fit, rect) to screenY(it, fit, rect)) }
            row.toPoint?.let { pts.add(screenX(it, fit, rect) to screenY(it, fit, rect)) }
            if (pts.size < 2) return@forEach

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 9f * s
                color = row.color
                alpha = 225
            }
            // 바깥에 어두운 테두리를 한 겹 둬 밝은 지도 위에서도 선이 또렷하게
            val shadow = Paint(paint).apply {
                color = 0xFF0B1118.toInt()
                alpha = 120
                strokeWidth = 15f * s
            }
            val path = Path()
            path.moveTo(pts[0].first, pts[0].second)
            for (i in 1 until pts.size) {
                val (px, py) = pts[i - 1]
                val (qx, qy) = pts[i]
                val mx = (px + qx) / 2f
                val my = (py + qy) / 2f
                val dx = qx - px
                val dy = qy - py
                val len = max(1f, kotlin.math.sqrt(dx * dx + dy * dy))
                // 진행 방향의 수직으로 8% 만큼 휘게
                val offX = -dy / len * len * 0.08f
                val offY = dx / len * len * 0.08f
                path.quadTo(mx + offX, my + offY, qx, qy)
            }
            canvas.drawPath(path, shadow)
            canvas.drawPath(path, paint)
        }
    }

    /** 번호 마커 — 출발지(없으면 도착지)에 세운다 */
    private fun drawMarkers(
        canvas: Canvas,
        report: DayReportCalc.Report,
        rect: RectF,
        fit: Fit,
        s: Float,
        bold: Typeface
    ) {
        val radius = 22f * s
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * s
            color = Color.WHITE
        }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 25f * s
            typeface = bold
            textAlign = Paint.Align.CENTER
            fontFeatureSettings = "tnum"
        }

        report.rows.forEach { row ->
            val anchor = row.fromPoint ?: row.toPoint ?: return@forEach
            val cx = screenX(anchor, fit, rect)
            val cy = screenY(anchor, fit, rect)

            // 도착지 쪽에 작은 점 — 선이 어디서 끝나는지 보이게
            row.toPoint?.let { to ->
                if (row.toPoint != row.fromPoint) {
                    val tx = screenX(to, fit, rect)
                    val ty = screenY(to, fit, rect)
                    canvas.drawCircle(tx, ty, 7f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = row.color })
                    canvas.drawCircle(tx, ty, 7f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 2.5f * s
                        color = Color.WHITE
                    })
                }
            }

            canvas.drawCircle(cx, cy + 2f * s, radius + 2f * s, shadow)
            fill.color = row.color
            canvas.drawCircle(cx, cy, radius, fill)
            canvas.drawCircle(cx, cy, radius, ring)
            // 숫자는 원 중심보다 살짝 위로 — 글자 기준선 보정
            canvas.drawText(row.number.toString(), cx, cy + 9f * s, number)
        }
    }

    // -------------------------------------------------------------------- 표

    private fun table(
        canvas: Canvas,
        report: DayReportCalc.Report,
        s: Float,
        pad: Float,
        top: Float,
        bold: Typeface,
        normal: Typeface
    ): Float {
        val w = BASE_WIDTH * s
        val right = w - pad

        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_FAINT
            textSize = 24f * s
            typeface = normal
            letterSpacing = 0.02f
        }
        var y = top + 22f * s
        canvas.drawText("출발 → 도착", pad + 72f * s, y, headPaint)
        headPaint.textAlign = Paint.Align.RIGHT
        // v1.1.1 — 가운데 열은 이제 콜마다 적은 운행 시간이다 (예전에는 콜 사이 간격을 `대기` 로 썼다)
        canvas.drawText("운행", right - 190f * s, y, headPaint)
        canvas.drawText("금액", right, y, headPaint)
        headPaint.textAlign = Paint.Align.LEFT

        var rowTop = top + 56f * s

        if (report.isEmpty) {
            val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 28f * s
                typeface = normal
            }
            canvas.drawText("이 날은 운행 기록이 없어요", pad, rowTop + 52f * s, empty)
            rowTop += ROW_HEIGHT * s
        }

        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 31f * s
            typeface = bold
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 23f * s
            typeface = normal
            fontFeatureSettings = "tnum"
        }
        val memoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 27f * s
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.RIGHT
        }
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 31f * s
            typeface = bold
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.RIGHT
        }
        val circle = Paint(Paint.ANTI_ALIAS_FLAG)
        val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f * s
            typeface = bold
            textAlign = Paint.Align.CENTER
        }

        val routeLeft = pad + 72f * s
        // 경로 칸은 대기 칸(오른쪽 -190)까지 — 넘치면 말줄임
        val routeRight = right - 210f * s

        report.rows.forEachIndexed { index, row ->
            val base = rowTop + 46f * s

            // 번호 원 (지도 마커와 같은 색)
            val cx = pad + 22f * s
            circle.color = row.color
            canvas.drawCircle(cx, base - 10f * s, 21f * s, circle)
            canvas.drawText(row.number.toString(), cx, base - 2f * s, numberPaint)

            // 경로 — 한 줄, 길면 말줄임
            val route = if (row.route.isBlank()) "(경로 없음)" else row.route
            val shown = ellipsize(route, routePaint, routeRight - routeLeft)
            canvas.drawText(shown, routeLeft, base, routePaint)

            // 프로그램 뱃지 · 시각 · 대기
            var metaX = routeLeft
            val badge = if (row.platformLabel.isBlank()) "" else row.platformLabel
            if (badge.isNotEmpty()) {
                val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = lighten(platformColor(row.platformId), 0.25f)
                    textSize = 21f * s
                    typeface = bold
                }
                val tw = badgeText.measureText(badge)
                val br = RectF(metaX, base + 14f * s, metaX + tw + 20f * s, base + 52f * s)
                canvas.drawRoundRect(br, 8f * s, 8f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(platformColor(row.platformId), 46)
                })
                canvas.drawText(badge, br.left + 10f * s, br.bottom - 12f * s, badgeText)
                metaX = br.right + 10f * s
            }
            canvas.drawText(
                "· ${BizTime.clockLabel(row.timeMillis)}",
                metaX, base + 44f * s, metaPaint
            )
            // 앞 콜의 운행 시간으로 실제 빈 시간이 계산됐을 때만 `· 대기 12분` (v1.1.1)
            row.waitLabel?.let { label ->
                val timeWidth = metaPaint.measureText("· ${BizTime.clockLabel(row.timeMillis)}")
                canvas.drawText("· $label", metaX + timeWidth + 6f * s, base + 44f * s, metaPaint)
            }

            // 운행 · 금액 — 운행은 적어 둔 콜만 `41분`, 아니면 `—`
            canvas.drawText(row.driveLabel, right - 190f * s, base, memoPaint)
            canvas.drawText(String.format(Locale.KOREA, "%,d", row.gross), right, base, amountPaint)
            // 팁은 금액 아래 작은 줄로 — `+팁 10,000` (팁이 있는 콜만)
            row.tipLabel?.let { label ->
                canvas.drawText(label, right, base + 44f * s, Paint(metaPaint).apply {
                    textAlign = Paint.Align.RIGHT
                    color = PROFIT
                })
            }

            rowTop += ROW_HEIGHT * s
        }

        // 합계 줄
        canvas.drawLine(pad, rowTop + 8f * s, right, rowTop + 8f * s, Paint().apply {
            color = DIVIDER
            strokeWidth = 1.5f * s
        })
        val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 32f * s
            typeface = bold
        }
        val totalBase = rowTop + 62f * s
        canvas.drawText("합계", pad, totalBase, totalPaint)
        // 합계 옆 — 콜 수 · 운행 시간 (적은 콜이 있으면 합계, 없으면 운행활동) · 지출
        val totalParts = StringBuilder()
        totalParts.append("콜 ${report.calls}건 · ")
        totalParts.append(
            if (report.hasDurations) "총 운행 ${BizTime.formatDuration(report.recordedDriveMinutes)}"
            else "운행활동 ${BizTime.formatDuration(report.spanMinutes)}"
        )
        if (report.expenses > 0) totalParts.append(" · 지출 ${won(report.expenses)}")
        canvas.drawText(
            totalParts.toString(),
            pad + 84f * s, totalBase, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 24f * s
                typeface = normal
                fontFeatureSettings = "tnum"
            }
        )
        // 합계의 운행 칸 — 운행 시간을 적은 콜이 없으면 `—`
        canvas.drawText(
            if (report.hasDurations) BizTime.formatDuration(report.recordedDriveMinutes) else "—",
            right - 190f * s, totalBase, Paint(memoPaint).apply { color = TEXT_MAIN; typeface = bold }
        )
        // 금액 칸 = 총매출 합계 (행 금액과 같은 기준) — 팁은 아래 줄에 따로
        canvas.drawText(
            String.format(Locale.KOREA, "%,d", report.gross),
            right, totalBase, Paint(amountPaint).apply { color = 0xFFFFC24B.toInt() }
        )
        if (report.tips > 0) {
            canvas.drawText(
                "+팁 " + String.format(Locale.KOREA, "%,d", report.tips),
                right, totalBase + 34f * s, Paint(metaPaint).apply {
                    textAlign = Paint.Align.RIGHT
                    color = PROFIT
                }
            )
        }

        return rowTop + 100f * s
    }

    // ------------------------------------------------------------ 작은 도구들

    private fun won(value: Int): String = String.format(Locale.KOREA, "%,d원", value)

    /**
     * 한 줄이 카드 폭을 넘치면 글자 크기를 줄여 그린다 — 요약 줄이 길어져도 잘리지 않게 (v1.1.1).
     * @param minSize 이보다 작게는 줄이지 않는다 (그래도 넘치면 그대로 그린다)
     */
    private fun drawFitted(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        maxWidth: Float,
        minSize: Float
    ) {
        val original = paint.textSize
        if (maxWidth > 0f && original > minSize) {
            var size = original
            while (size > minSize && paint.measureText(text) > maxWidth) {
                size -= 1f
                paint.textSize = size
            }
        }
        canvas.drawText(text, x, y, paint)
        paint.textSize = original
    }

    private fun platformColor(platformId: String): Int = Platforms.byId(platformId).brandColor.toInt()

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    /** 색을 흰색 쪽으로 섞어 어두운 뱃지 위에서도 읽히게 */
    private fun lighten(color: Int, ratio: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(color) + (255 - Color.green(color)) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) + (255 - Color.blue(color)) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val tp = TextPaint()
        tp.set(paint)
        return TextUtils.ellipsize(text, tp, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    // -------------------------------------------------------------- 좌표 변환

    private fun lonToWorldX(lng: Double): Double = (lng + 180.0) / 360.0

    private fun latToWorldY(lat: Double): Double {
        val clamped = lat.coerceIn(-85.05112878, 85.05112878)
        val rad = clamped * PI / 180.0
        return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0
    }
}
