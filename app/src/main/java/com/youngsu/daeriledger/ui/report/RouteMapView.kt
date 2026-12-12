package com.youngsu.daeriledger.ui.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.youngsu.daeriledger.report.DayReportCalc
import com.youngsu.daeriledger.report.OsmTileSource
import com.youngsu.daeriledger.report.ReportRenderer
import com.youngsu.daeriledger.report.RouteMapMath
import java.util.concurrent.Executors

/**
 * **전체화면 동선 지도** — 리포트의 지도 칸을 탭하면 이 화면이 열린다 (v1.1.1).
 *
 * - 두 손가락 핀치: 1x ~ [RouteMapMath.MAX_ZOOM]x 확대
 * - 한 손가락 드래그: 동선 따라 이동 (확대한 만큼만)
 * - 두 번 탭: 확대 ↔ 전체 보기
 *
 * 확대할 때마다 [ReportRenderer.visibleTiles] 가 알려 주는 **정수 줌 타일** 을 워커 스레드에서
 * 다시 받아 와, 확대해도 지도 글자·도로가 뭉개지지 않는다. 지도 위 경로선·번호 마커·동네 이름은
 * 매 프레임 새로 그리므로 벡터처럼 선명하다.
 *
 * v1.1.2 (실기기 녹화 제보:
 * ① 화면을 열면 2초 넘게 새까맣다 → 계산된 리포트를 [com.youngsu.daeriledger.report.RouteMapStore]
 *    로 바로 받고, 받은 타일은 [OsmTileSource.peek] 로 첫 프레임부터 깐다,
 * ② 확대하면 새 타일이 올 때까지 까맣다 → 아직 없는 타일은 이미 받아 둔 상위 줌 타일을 잘라
 *    확대해 그린다([ReportRenderer.drawRouteMap]), 타일 워커도 3 → 6 으로 늘렸다.
 */
class RouteMapView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val tiles = OsmTileSource(context)
    private val cache = LinkedHashMap<String, Bitmap>()
    private val inFlight = HashSet<String>()

    /** 타일 한 장이 네트워크를 타므로 6개를 동시에 받는다 (v1.1.2 · 예전 3개) */
    private val worker = Executors.newFixedThreadPool(6) { r ->
        Thread(r, "route-map-tiles").apply { isDaemon = true }
    }

    private var report: DayReportCalc.Report? = null

    /** 지도 틀(중심·줌) — 리포트·화면 크기가 바뀔 때만 다시 계산한다 */
    private var frame: ReportRenderer.Fit? = null

    /** 지금 배율 (1 = 동선 전체가 다 보임) */
    var zoom: Float = RouteMapMath.MIN_ZOOM
        private set

    private var panX = 0f
    private var panY = 0f

    /** 배율이 바뀔 때 화면 위 `200%` 표시를 갱신한다 */
    var onZoomChanged: ((Float) -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val next = RouteMapMath.clampZoom(zoom * detector.scaleFactor)
                if (next == zoom) return true
                val k = next / zoom
                // 손가락 아래 지점이 그대로 있도록 이동값을 같이 옮긴다
                panX = width / 2f + (detector.focusX - width / 2f + panX) * k - detector.focusX
                panY = height / 2f + (detector.focusY - height / 2f + panY) * k - detector.focusY
                zoom = next
                clampPan()
                onZoomChanged?.invoke(zoom)
                requestTiles()
                invalidate()
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (scaleDetector.isInProgress) return false
                panX -= distanceX
                panY -= distanceY
                clampPan()
                requestTiles()
                invalidate()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoom = if (zoom > 1.5f) RouteMapMath.MIN_ZOOM else 2.5f
                panX = 0f
                panY = 0f
                clampPan()
                onZoomChanged?.invoke(zoom)
                requestTiles()
                invalidate()
                return true
            }
        }
    )

    fun show(report: DayReportCalc.Report) {
        this.report = report
        this.frame = null
        zoom = RouteMapMath.MIN_ZOOM
        panX = 0f
        panY = 0f
        onZoomChanged?.invoke(zoom)
        requestTiles()
        invalidate()
    }

    /** 전체 보기로 되돌린다 */
    fun reset() {
        zoom = RouteMapMath.MIN_ZOOM
        panX = 0f
        panY = 0f
        onZoomChanged?.invoke(zoom)
        requestTiles()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        frame = null
        requestTiles()
    }

    override fun onDetachedFromWindow() {
        worker.shutdownNow()
        super.onDetachedFromWindow()
    }

    private fun clampPan() {
        panX = RouteMapMath.clampPan(panX, width.toFloat(), zoom)
        panY = RouteMapMath.clampPan(panY, height.toFloat(), zoom)
    }

    /** 지금 배율의 지도 틀 — 필요할 때 한 번만 계산해 둔다 */
    private fun frame(): ReportRenderer.Fit? {
        val day = report ?: return null
        if (width == 0 || height == 0) return null
        frame?.let { return it }
        return ReportRenderer.frameOf(day, width.toFloat(), height.toFloat()).also { frame = it }
    }

    /** 지금 화면에 필요한 타일을 워커 스레드에서 받아 둔다 — 없는 타일은 아래 겹으로 메운다 */
    private fun requestTiles() {
        val day = report ?: return
        val fit = frame() ?: return
        val needed = ReportRenderer.visibleTiles(
            day, width.toFloat(), height.toFloat(), zoom, panX, panY, fit
        )
        // 이 배율에서 아직 없는 타일만 받는다 — 방금 보던 상위 줌 타일은 cache 에 남아
        //  새 타일이 오기 전까지 그 자리를 대신 채운다(ReportRenderer.drawRouteMap 의 겹 그리기)
        needed.forEach { ref ->
            val key = "${ref.z}/${ref.x}/${ref.y}"
            synchronized(cache) {
                if (cache.containsKey(key) || !inFlight.add(key)) return@forEach
            }
            queue(ref, key)
        }
    }

    private fun queue(ref: ReportRenderer.TileRef, key: String) {
        runCatching {
            worker.execute {
                val bitmap = runCatching { tiles.tile(ref.z, ref.x, ref.y) }.getOrNull()
                synchronized(cache) {
                    if (bitmap != null) putTile(key, bitmap)
                    inFlight.remove(key)
                }
                if (bitmap != null) postInvalidateOnAnimation()
            }
        }.onFailure {
            synchronized(cache) { inFlight.remove(key) }
        }
    }

    /**
     * 받은 타일을 담는다 — 기기가 감당할 만큼만 ([MAX_TILES]). 확대·이동을 오래 해도
     * 비트맵이 끝없이 쌓여 메모리가 터지지 않게, 넘치면 **먼저 담은 것부터** 버린다(안드로이드 쪽에 돌려준다).
     */
    private fun putTile(key: String, bitmap: Bitmap) {
        if (cache.containsKey(key)) return
        while (cache.size >= MAX_TILES) {
            val oldest = cache.keys.firstOrNull() ?: break
            cache.remove(oldest)
        }
        cache[key] = bitmap
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = width / ReportRenderer.BASE_WIDTH.toFloat()
        val day = report
        if (day == null) {
            // 아직 리포트가 없어도 새까만 화면 대신 격자와 한 줄을 보여 준다 (v1.1.2)
            ReportRenderer.drawRouteMapWaiting(canvas, width.toFloat(), height.toFloat(), s)
            return
        }
        ReportRenderer.drawRouteMap(
            canvas = canvas,
            report = day,
            width = width.toFloat(),
            height = height.toFloat(),
            s = s,
            tiles = { z, x, y -> tileAt(z, x, y) },
            zoom = zoom,
            panX = panX,
            panY = panY,
            frame = frame()
        )
    }

    /**
     * 화면에 그릴 타일 한 장 — 워커가 받아 둔 것([cache])을 먼저, 없으면 **이미 메모리에 있는**
     * 타일([OsmTileSource.peek], 하루 리포트 화면이 받아 둔 것)을 바로 쓴다.
     * 디스크·네트워크는 건드리지 않으므로 그리는 중(UI 스레드)에 불러도 멈추지 않는다.
     */
    private fun tileAt(z: Int, x: Int, y: Int): Bitmap? =
        synchronized(cache) { cache["$z/$x/$y"] } ?: tiles.peek(z, x, y)

    private companion object {
        /** 한 화면에 들고 있는 타일 장수 상한 (256px 한 장 ≈ 256KB) */
        const val MAX_TILES = 120
    }
}
