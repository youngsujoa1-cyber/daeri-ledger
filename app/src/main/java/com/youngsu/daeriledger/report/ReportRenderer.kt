package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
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
import com.youngsu.daeriledger.util.AppShare
import com.youngsu.daeriledger.util.BizTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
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

    /**
     * 지도 칸 높이 — 대기·운행 시간이 빠진 자리를 지도로 넘겨 640 → 820 (v1.1.5).
     * 사용자: `"번호 출지 도착은 좀 작게 만들고 지도를 좀 더 키우면 되지 않을까"`
     */
    private const val MAP_HEIGHT = 820f
    private const val ROW_HEIGHT = 104f
    private const val MAP_RADIUS = 26f

    /** 꼬리말 두 줄(앱·지도 안내 + 내려받기 링크)이 들어갈 아래 여백 (v1.1.9) */
    private const val FOOTER_HEIGHT = 132f

    /** 꼬리말 첫째 줄 — 앱이 자동으로 기록했다는 안내와 지도 출처(OSM 정책상 표기) */
    internal const val FOOTER_CREDIT = "대리장부 자동 기록 · 지도 © OpenStreetMap"

    /**
     * 꼬리말 둘째 줄 — **내려받기 링크** (v1.1.9).
     *
     * 사용자: `"대리장부 리포트공유할때 플레이스토어링크도같이가면안돼?"`
     * 공유 시트로 글(EXTRA_TEXT)을 같이 넘겨도 카카오톡처럼 **그림만** 보내는 앱이 있어,
     * 그림 한 장만 받은 사람도 링크를 볼 수 있게 카드 안에 넣는다. 그림은 눌리지 않으니 스킴은 뺀다.
     */
    fun footerLink(packageName: String = AppShare.PACKAGE): String =
        "대리장부 받기 — ${AppShare.playStoreShortUrl(packageName)}"

    /**
     * 꼬리말 두 줄이 그려지는 y (안내 줄, 링크 줄) — 카드 높이 안에 들어오는지 테스트가 확인한다
     */
    internal fun footerBaselines(report: DayReportCalc.Report, scale: Float): Pair<Float, Float> {
        val h = heightFor(report, BASE_WIDTH) * scale
        return (h - 62f * scale) to (h - 30f * scale)
    }

    /** 리포트 한 장의 높이 — 화면이 미리 자리를 잡을 때 쓴다 */
    fun heightFor(report: DayReportCalc.Report, widthPx: Int): Int {
        val s = widthPx.toFloat() / BASE_WIDTH
        val rows = if (report.isEmpty) 1 else report.rows.size
        val body = 372f + MAP_HEIGHT + 34f + 56f + rows * ROW_HEIGHT + 104f + FOOTER_HEIGHT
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
        drawMap(canvas, report, mapRect, s, tiles)
        val tableTop = mapRect.bottom + 34f * s

        // ---- 콜 목록 표
        table(canvas, report, s, pad, tableTop, bold, normal)

        // ---- 꼬리말 — 앱·지도 안내 + 내려받기 링크 (v1.1.9)
        footer(canvas, report, s, pad)
    }

    /**
     * 꼬리말 (v1.1.9) — 가장 아래에 가장 흐린 글씨로 두 줄.
     *
     * 1) `대리장부 자동 기록 · 지도 © OpenStreetMap` — 앱 안내 · 지도 출처
     * 2) `대리장부 받기 — play.google.com/store/apps/details?id=…` — 그림만 전달돼도 남는 링크
     *
     * 링크가 카드 폭을 넘치면 글자 크기를 줄여 그린다([drawFitted]) — 잘린 주소는 쓸모가 없기 때문.
     * 눈에 거슬리지 않게, 링크만 안내 줄보다 아주 조금 밝은 색으로 둔다.
     */
    private fun footer(canvas: Canvas, report: DayReportCalc.Report, s: Float, pad: Float) {
        val (creditY, linkY) = footerBaselines(report, s)

        val credit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_FAINT
            textSize = 20f * s
        }
        drawFitted(
            canvas, FOOTER_CREDIT, pad, creditY, credit,
            (BASE_WIDTH - 2 * PAD) * s, 16f * s
        )

        val link = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 21f * s
        }
        drawFitted(
            canvas, footerLink(), pad, linkY, link,
            (BASE_WIDTH - 2 * PAD) * s, 15f * s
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

        // 콜 건수 · 총 거리 · 시간당 수입 (v1.1.5 — 대기·운행 시간은 뺐다)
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
        tiles: TileSource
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
            // v1.1.5 — 유료 운행(실선·화살표) / 공차 이동(점선·화살표) 을 나눠 그리고,
            //  번호 핀·지명은 작게 줄여 지도가 주인공이 되게 한다
            drawRouteDetail(canvas, report, s, zoom = 1f, width = rect.right) { p ->
                Pt(screenX(p, fit, rect), screenY(p, fit, rect))
            }
            drawLegend(canvas, rect.left + 14f * s, rect.top + 14f * s, s)
        } else {
            drawGrid(canvas, rect, s)
            val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 28f * s
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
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

        // 마커·이름표가 잘리지 않게 88% 안에 맞춘다 (v1.1.5 — 지도를 넓게 쓰게)
        val usableW = w * 0.90
        val usableH = h * 0.86
        val margin = 74f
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

        // ---- 동선 — 유료 운행(실선·화살표) / 공차 이동(점선·화살표) / 콤팩트 번호 핀 (v1.1.5)
        drawRouteDetail(canvas, report, s, zoom = z, width = width) { p -> Pt(sx(p), sy(p)) }
        drawLegend(canvas, 16f * s, height - 34f * s, s)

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

    // ---------------------------------------------------------- 동선 상세 그리기

    /** 화면 위의 한 점 */
    private data class Pt(val x: Float, val y: Float)

    /**
     * **동선 상세** (v1.1.5) — 리포트 지도 칸과 전체화면 동선 지도가 같은 규칙으로 그린다.
     *
     * 1. **공차 이동**(콜과 콜 사이 빈차) — 연한 **점선** + 진행 방향 화살표
     * 2. **유료 운행**(손님 태운 구간) — 콜 색 **실선**(경유가 있으면 살짝 휘어) + 화살표
     * 3. **이름표** — 작고 콤팩트하게, 서로 겹치면 뒤엣것을 건너뛴다 (번호를 가리지 않게)
     * 4. **번호 핀** — 작게(반지름 15), 출발지에. 도착지는 작은 점
     *
     * @param zoom 1 = 동선 전체(리포트 카드), 클수록 전체화면에서 확대한 것 — 선·핀을 조금씩 키운다
     * @param project 좌표 → 화면 점 (지도 틀·확대 배율이 반영된 함수)
     */
    private fun drawRouteDetail(
        canvas: Canvas,
        report: DayReportCalc.Report,
        s: Float,
        zoom: Float,
        width: Float,
        project: (GeoPoint) -> Pt
    ) {
        val grow = 1f + (zoom - RouteMapMath.MIN_ZOOM) * 0.10f

        // ---- 1) 공차 이동 — 콜과 콜 사이 빈차 구간 (연한 점선 + 화살표)
        val emptyLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4.5f * s * grow
            color = 0xFFA8BACC.toInt()
            alpha = 165
            pathEffect = DashPathEffect(floatArrayOf(13f * s * grow, 11f * s * grow), 0f)
        }
        val emptyShadow = Paint(emptyLine).apply {
            color = 0xFF0B1118.toInt()
            alpha = 90
            strokeWidth = emptyLine.strokeWidth * 1.9f
            pathEffect = null
        }
        val emptyArrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD2E0EE.toInt()
            alpha = 220
        }
        var previousEnd: GeoPoint? = null
        report.rows.forEach { row ->
            val start = row.fromPoint ?: row.viaPoint ?: row.toPoint
            val end = previousEnd
            if (end != null && start != null) {
                val a = project(end)
                val b = project(start)
                if (hypot(b.x - a.x, b.y - a.y) > 12f * s) {
                    val path = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y) }
                    canvas.drawPath(path, emptyShadow)
                    canvas.drawPath(path, emptyLine)
                    drawArrowHead(canvas, a, b, 0.55f, 11f * s * grow, emptyArrow)
                }
            }
            // v1.1.43 — 도착지 좌표를 모르는 콜은 "여기서 끝났다"고 말할 수 없다 —
            //  출발지 핀을 끝으로 삼아 다음 콜까지 긴 회색 점선을 그리면 운행이 공차로 둔갑한다 (12/26 실기기)
            previousEnd = row.toPoint
        }

        // ---- 2) 유료 운행 — 손님 태운 구간 (콜 색 실선 + 화살표)
        report.rows.forEach { row ->
            val pts = listOfNotNull(row.fromPoint, row.viaPoint, row.toPoint).map(project)
            if (pts.size < 2) return@forEach
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 8f * s * grow
                color = row.color
                alpha = 235
            }
            val shadow = Paint(line).apply {
                color = 0xFF0B1118.toInt()
                alpha = 120
                strokeWidth = line.strokeWidth * 1.7f
            }
            val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = row.color
                alpha = 240
            }
            val path = Path()
            path.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p = pts[i - 1]
                val q = pts[i]
                val mx = (p.x + q.x) / 2f
                val my = (p.y + q.y) / 2f
                val dx = q.x - p.x
                val dy = q.y - p.y
                val len = max(1f, kotlin.math.sqrt(dx * dx + dy * dy))
                // 진행 방향의 수직으로 6% 만큼 휘게 — 겹치는 구간도 구분되게
                val offX = -dy / len * len * 0.06f
                val offY = dx / len * len * 0.06f
                if (len > 14f * s) path.quadTo(mx + offX, my + offY, q.x, q.y) else path.lineTo(q.x, q.y)
            }
            canvas.drawPath(path, shadow)
            canvas.drawPath(path, line)
            // 진행 방향 화살표 — 구간마다 가운데쯤
            for (i in 1 until pts.size) {
                drawArrowHead(canvas, pts[i - 1], pts[i], 0.52f, 10f * s * grow, arrow)
            }
            // 경유지 점
            if (pts.size == 3) {
                canvas.drawCircle(pts[1].x, pts[1].y, 4f * s * grow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = row.color })
            }
        }

        // ---- 3) 이름표 — 작게, 겹치면 건너뛴다
        val radius = 14f * s * grow
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF3F7FB.toInt()
            textSize = 17f * s
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0C1118.toInt() }
        // 이름표끼리만 겹치지 않게 한다 — 번호 핀은 이름표 **위에** 그리므로 가려지지 않는다
        val occupied = ArrayList<RectF>(report.rows.size * 2 + 4)
        val labels = ArrayList<Triple<String, RectF, Boolean>>(report.rows.size * 2)
        fun placeLabel(text: String, c: Pt, kindFrom: Boolean) {
            if (text.isBlank() || labels.size >= 24) return
            val shown = ellipsize(text, labelPaint, 150f * s)
            val tw = labelPaint.measureText(shown)
            val height = 23f * s
            val gap = radius + 5f * s
            // 핀 둘레 여섯 자리를 차례로 — 오른쪽 → 왼쪽 → 위 · 아래 (겹치면 다음 자리로)
            val spots = listOf(
                c.x + gap to c.y,
                c.x - gap - tw - 10f * s to c.y,
                c.x + gap * 0.6f to c.y - height - 2f * s,
                c.x + gap * 0.6f to c.y + height + 2f * s,
                c.x - gap * 0.6f - tw - 10f * s to c.y - height - 2f * s,
                c.x - gap * 0.6f - tw - 10f * s to c.y + height + 2f * s
            )
            for ((left, cy) in spots) {
                if (left < 4f * s || left + tw + 5f * s > width - 4f * s) continue
                val rect = RectF(left - 5f * s, cy - height / 2f, left + tw + 5f * s, cy + height / 2f)
                if (occupied.any { RectF.intersects(it, rect) }) continue
                occupied.add(rect)
                labels.add(Triple(shown, rect, kindFrom))
                return
            }
        }
        report.rows.forEachIndexed { index, row ->
            // 출발지 이름 — 늘 보여 준다 (작게)
            val from = row.fromPoint
            if (from != null && row.from.isNotBlank()) placeLabel(row.from, project(from), kindFrom = true)
            // 도착지 이름 — 확대했거나 마지막 콜일 때만 (지도가 빽빽해지지 않게)
            val to = row.toPoint
            if (to != null && row.to.isNotBlank() && row.to != row.from &&
                (zoom >= 2.2f || index == report.rows.lastIndex)
            ) {
                placeLabel(row.to, project(to), kindFrom = false)
            }
        }
        labels.forEach { (text, rect, isFrom) ->
            canvas.drawRoundRect(rect, 5f * s, 5f * s, labelBg)
            canvas.drawText(
                text,
                rect.left + 5f * s,
                rect.centerY() + labelPaint.textSize * 0.36f,
                Paint(labelPaint).apply { alpha = if (isFrom) 255 else 215 }
            )
        }

        // ---- 4) 번호 핀 — 작게, 출발지(없으면 도착지)에. 도착지는 작은 점
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * s
            color = Color.WHITE
        }
        val pinShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 17f * s * grow
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            fontFeatureSettings = "tnum"
        }
        report.rows.forEach { row ->
            // 도착 점 먼저 (핀이 그 위에 선다)
            val to = row.toPoint
            if (to != null && to != row.fromPoint) {
                val t = project(to)
                canvas.drawCircle(t.x, t.y, 5f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = row.color })
                canvas.drawCircle(t.x, t.y, 5f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f * s
                    color = Color.WHITE
                })
            }
            val anchor = row.fromPoint ?: row.toPoint ?: return@forEach
            val c = project(anchor)
            canvas.drawCircle(c.x, c.y + 1.5f * s, radius + 1.5f * s, pinShadow)
            fill.color = row.color
            canvas.drawCircle(c.x, c.y, radius, fill)
            canvas.drawCircle(c.x, c.y, radius, ring)
            canvas.drawText(row.number.toString(), c.x, c.y + number.textSize * 0.36f, number)
        }
    }

    /** 진행 방향 화살표 — [at] 위치(0~1)에 [size] 길이의 삼각형을 [from] → [to] 방향으로 */
    private fun drawArrowHead(canvas: Canvas, from: Pt, to: Pt, at: Float, size: Float, paint: Paint) {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val len = hypot(dx, dy)
        if (len < 1e-3f) return
        val ux = dx / len
        val uy = dy / len
        val cx = from.x + dx * at
        val cy = from.y + dy * at
        val tipX = cx + ux * size * 0.6f
        val tipY = cy + uy * size * 0.6f
        val backX = cx - ux * size * 0.45f
        val backY = cy - uy * size * 0.45f
        val side = size * 0.42f
        val path = Path().apply {
            moveTo(tipX, tipY)
            lineTo(backX - uy * side, backY + ux * side)
            lineTo(backX + uy * side, backY - ux * side)
            close()
        }
        canvas.drawPath(path, Paint(paint).apply { style = Paint.Style.FILL })
    }

    /** 지도 위 범례 — 실선 `유료 운행`, 점선 `공차 이동` */
    private fun drawLegend(canvas: Canvas, x: Float, y: Float, s: Float) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE7EEF6.toInt()
            textSize = 17f * s
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val lineLen = 26f * s
        val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 5f * s
            color = 0xFF2ED573.toInt()
        }
        val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4f * s
            color = 0xFFA8BACC.toInt()
            pathEffect = DashPathEffect(floatArrayOf(6f * s, 5f * s), 0f)
        }
        val first = "유료 운행"
        val second = "공차 이동"
        val gap = 8f * s
        val w1 = lineLen + 6f * s + text.measureText(first)
        val w2 = lineLen + 6f * s + text.measureText(second)
        val total = w1 + 16f * s + w2
        val h = 30f * s
        canvas.drawRoundRect(
            RectF(x, y, x + total + 18f * s, y + h),
            8f * s, 8f * s,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xC40C1118.toInt() }
        )
        val mid = y + h / 2f
        canvas.drawLine(x + 9f * s, mid, x + 9f * s + lineLen, mid, solid)
        canvas.drawText(first, x + 9f * s + lineLen + 6f * s, mid + text.textSize * 0.36f, text)
        val x2 = x + 9f * s + w1 + 16f * s
        canvas.drawLine(x2, mid, x2 + lineLen, mid, dashed)
        canvas.drawText(second, x2 + lineLen + 6f * s, mid + text.textSize * 0.36f, text)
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
            textSize = 22f * s
            typeface = normal
            letterSpacing = 0.02f
        }
        var y = top + 20f * s
        canvas.drawText("출발 → 도착", pad + 62f * s, y, headPaint)
        headPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("금액", right, y, headPaint)
        headPaint.textAlign = Paint.Align.LEFT

        var rowTop = top + 52f * s

        if (report.isEmpty) {
            val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 28f * s
                typeface = normal
            }
            canvas.drawText("이 날은 운행 기록이 없어요", pad, rowTop + 52f * s, empty)
            rowTop += ROW_HEIGHT * s
        }

        // v1.1.5 — 표 글자를 한 단계 줄여 지도가 주인공이 되게 (사용자: `번호 출지 도착은 좀 작게`)
        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 28f * s
            typeface = bold
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SUB
            textSize = 21f * s
            typeface = normal
            fontFeatureSettings = "tnum"
        }
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_MAIN
            textSize = 28f * s
            typeface = bold
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.RIGHT
        }
        val circle = Paint(Paint.ANTI_ALIAS_FLAG)
        val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 21f * s
            typeface = bold
            textAlign = Paint.Align.CENTER
        }

        val routeLeft = pad + 62f * s
        // 경로 칸 — 금액 칸(오른쪽)까지. 넘치면 말줄임
        val routeRight = right - 130f * s

        report.rows.forEach { row ->
            val base = rowTop + 40f * s

            // 번호 원 (지도 마커와 같은 색) — 작게
            val cx = pad + 18f * s
            circle.color = row.color
            canvas.drawCircle(cx, base - 9f * s, 18f * s, circle)
            canvas.drawText(row.number.toString(), cx, base - 1f * s, numberPaint)

            // 경로 — 한 줄, 길면 말줄임
            val route = if (row.route.isBlank()) "(경로 없음)" else row.route
            val shown = ellipsize(route, routePaint, routeRight - routeLeft)
            canvas.drawText(shown, routeLeft, base, routePaint)

            // 프로그램 뱃지 · 시각 · 거리
            var metaX = routeLeft
            val badge = if (row.platformLabel.isBlank()) "" else row.platformLabel
            if (badge.isNotEmpty()) {
                val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = lighten(platformColor(row.platformId), 0.25f)
                    textSize = 19f * s
                    typeface = bold
                }
                val tw = badgeText.measureText(badge)
                val br = RectF(metaX, base + 12f * s, metaX + tw + 18f * s, base + 42f * s)
                canvas.drawRoundRect(br, 7f * s, 7f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(platformColor(row.platformId), 46)
                })
                canvas.drawText(badge, br.left + 9f * s, br.bottom - 7f * s, badgeText)
                metaX = br.right + 8f * s
            }
            val clock = "· ${BizTime.clockLabel(row.timeMillis)}"
            canvas.drawText(clock, metaX, base + 38f * s, metaPaint)
            // 구간 거리 `· 12.4km` — 좌표가 있어 잰 콜만 (v1.1.5)
            row.distanceLabel?.let { label ->
                val clockWidth = metaPaint.measureText(clock)
                canvas.drawText("· $label", metaX + clockWidth + 5f * s, base + 38f * s, metaPaint)
            }

            // 금액 — 팁은 아래 작은 줄로
            canvas.drawText(String.format(Locale.KOREA, "%,d", row.gross), right, base, amountPaint)
            row.tipLabel?.let { label ->
                canvas.drawText(label, right, base + 38f * s, Paint(metaPaint).apply {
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
            textSize = 30f * s
            typeface = bold
        }
        val totalBase = rowTop + 58f * s
        canvas.drawText("합계", pad, totalBase, totalPaint)
        // 합계 옆 — 콜 수 · 거리(운행/공차) · 지출
        val totalParts = StringBuilder()
        totalParts.append("콜 ${report.calls}건")
        report.distanceLine()?.let { totalParts.append(" · ").append(it) }
        if (report.expenses > 0) totalParts.append(" · 지출 ${won(report.expenses)}")
        canvas.drawText(
            totalParts.toString(),
            pad + 76f * s, totalBase, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SUB
                textSize = 22f * s
                typeface = normal
                fontFeatureSettings = "tnum"
            }
        )
        // 금액 칸 = 총매출 합계 (행 금액과 같은 기준) — 팁은 아래 줄에 따로
        canvas.drawText(
            String.format(Locale.KOREA, "%,d", report.gross),
            right, totalBase, Paint(amountPaint).apply { color = 0xFFFFC24B.toInt() }
        )
        if (report.tips > 0) {
            canvas.drawText(
                "+팁 " + String.format(Locale.KOREA, "%,d", report.tips),
                right, totalBase + 32f * s, Paint(metaPaint).apply {
                    textAlign = Paint.Align.RIGHT
                    color = PROFIT
                }
            )
        }

        return rowTop + 96f * s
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
