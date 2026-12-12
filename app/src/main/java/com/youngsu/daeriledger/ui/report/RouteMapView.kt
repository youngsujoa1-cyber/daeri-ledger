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
 */
class RouteMapView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val tiles = OsmTileSource(context)
    private val cache = HashMap<String, Bitmap>()
    private val inFlight = HashSet<String>()
    private val worker = Executors.newFixedThreadPool(3) { r -> Thread(r, "route-map-tiles").apply { isDaemon = true } }

    private var report: DayReportCalc.Report? = null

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

    /** 지금 화면에 필요한 타일을 워커 스레드에서 받아 둔다 — 없는 타일은 격자로 보인다 */
    private fun requestTiles() {
        val day = report ?: return
        if (width == 0 || height == 0) return
        val needed = ReportRenderer.visibleTiles(day, width.toFloat(), height.toFloat(), zoom, panX, panY)
        needed.forEach { ref ->
            val key = "${ref.z}/${ref.x}/${ref.y}"
            synchronized(cache) {
                if (cache.containsKey(key) || !inFlight.add(key)) return@forEach
            }
            runCatching {
                worker.execute {
                    val bitmap = runCatching { tiles.tile(ref.z, ref.x, ref.y) }.getOrNull()
                    synchronized(cache) {
                        if (bitmap != null) cache[key] = bitmap
                        inFlight.remove(key)
                    }
                    if (bitmap != null) postInvalidateOnAnimation()
                }
            }.onFailure {
                synchronized(cache) { inFlight.remove(key) }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val day = report ?: return
        val s = width / ReportRenderer.BASE_WIDTH.toFloat()
        ReportRenderer.drawRouteMap(
            canvas = canvas,
            report = day,
            width = width.toFloat(),
            height = height.toFloat(),
            s = s,
            tiles = { z, x, y -> synchronized(cache) { cache["$z/$x/$y"] } },
            zoom = zoom,
            panX = panX,
            panY = panY
        )
    }
}
