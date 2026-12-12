package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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

        // 큰 숫자 = 총매출 (수수료 떼기 전)
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 92f * s
            typeface = bold
            fontFeatureSettings = "tnum"
        }
        val amountText = String.format(Locale.KOREA, "%,d", report.gross)
        val amountBaseline = 168f * s
        canvas.drawText(amountText, pad, amountBaseline, amountPaint)
        val amountWidth = amountPaint.measureText(amountText)
        val wonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 48f * s
            typeface = bold
        }
        canvas.drawText("원", pad + amountWidth + 8f * s, amountBaseline, wonPaint)

        // 실수익 (작은 글씨)
        val netPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (report.net < 0) LOSS else PROFIT
            textSize = 32f * s
            typeface = bold
            fontFeatureSettings = "tnum"
        }
        canvas.drawText("실수익 ${won(report.net)}", pad, 214f * s, netPaint)

        // 콜 건수 · 총 운행시간 · 시간당 수입 · 대기
        val statPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 27f * s
            typeface = normal
            fontFeatureSettings = "tnum"
        }
        val stats = StringBuilder()
        stats.append("콜 ${report.calls}건")
        stats.append("  ·  운행 ${BizTime.formatDuration(report.spanMinutes)}")
        stats.append("  ·  시간당 ${won(report.hourlyNet)}")
        stats.append("  ·  대기 ${BizTime.formatDuration(report.waitMinutes)}")
        canvas.drawText(stats.toString(), pad, 268f * s, statPaint)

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

    /** 지도 배율 — 화면에 보이는 영역의 중심(정규 좌표)과 타일 줌 */
    internal data class Fit(val zoom: Int, val centerX: Double, val centerY: Double)

    /** 좌표들이 지도 칸 안에 다 들어오는 줌·중심을 고른다 (테스트에서 직접 확인한다) */
    internal fun fit(points: List<GeoPoint>, w: Float, h: Float): Fit {
        val xs = points.map { lonToWorldX(it.lng) }
        val ys = points.map { latToWorldY(it.lat) }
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
        canvas.drawText("대기", right - 190f * s, y, headPaint)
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
            if (index > 0) {
                val wait = "· 대기 ${BizTime.formatDuration(row.waitMinutes)}"
                val timeWidth = metaPaint.measureText("· ${BizTime.clockLabel(row.timeMillis)}")
                canvas.drawText(wait, metaX + timeWidth + 6f * s, base + 44f * s, metaPaint)
            }

            // 대기 · 금액
            canvas.drawText(
                if (index == 0) "—" else BizTime.formatDuration(row.waitMinutes),
                right - 190f * s, base, memoPaint
            )
            canvas.drawText(String.format(Locale.KOREA, "%,d", row.gross), right, base, amountPaint)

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
        canvas.drawText(
            "콜 ${report.calls}건 · ${BizTime.formatDuration(report.spanMinutes)}",
            pad + 84f * s, totalBase, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 24f * s
                typeface = normal
                fontFeatureSettings = "tnum"
            }
        )
        canvas.drawText(
            if (report.calls == 0) "—" else BizTime.formatDuration(report.waitMinutes),
            right - 190f * s, totalBase, Paint(memoPaint).apply { color = TEXT_MAIN; typeface = bold }
        )
        canvas.drawText(
            String.format(Locale.KOREA, "%,d", report.gross),
            right, totalBase, Paint(amountPaint).apply { color = 0xFFFFC24B.toInt() }
        )

        return rowTop + 100f * s
    }

    // ------------------------------------------------------------ 작은 도구들

    private fun won(value: Int): String = String.format(Locale.KOREA, "%,d원", value)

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
