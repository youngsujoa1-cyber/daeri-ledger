package com.youngsu.daeriledger.report

import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * **동선 지도 뷰어**의 확대·이동 계산만 모은 순수 로직 (v1.1.1).
 *
 * `하루 운행 리포트` 의 지도 칸을 탭하면 전체화면 지도가 열리고, 두 손가락 핀치로 확대(1x~[MAX_ZOOM]x),
 * 한 손가락 드래그로 이동한다. 이 파일은 "그 배율에서 타일을 몇 단계 줌으로 다시 받아야 선명한가"와
 * "화면 이동을 어디까지 허용할까"만 정한다 — 안드로이드에 기대지 않아 `tools/logic-check` 에서 확인한다.
 */
object RouteMapMath {

    /** 가장 작게 (동선 전체가 다 보이는 배율) */
    const val MIN_ZOOM = 1f

    /** 가장 크게 — 이보다 더 키워도 타일이 더 선명해지지 않는다 (OSM 타일 최대 줌 19) */
    const val MAX_ZOOM = 8f

    /** OSM 타일이 있는 가장 높은 줌 */
    const val TILE_MAX_ZOOM = 19

    /** OSM 타일이 있는 가장 낮은 줌 */
    const val TILE_MIN_ZOOM = 2

    fun clampZoom(zoom: Float): Float = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

    /**
     * 지금 배율에서 **타일을 다시 받을 정수 줌**. 기준 줌(동선 전체가 보이는 줌)에 배율의 log2 를 더해
     * 반올림하고, OSM 타일 범위로 자른다. 확대할수록 더 자세한 타일을 받아 글자·도로가 선명해진다.
     */
    fun tileZoom(baseZoom: Int, zoom: Float): Int {
        val effective = baseZoom + log2(clampZoom(zoom).toDouble())
        return effective.roundToInt().coerceIn(TILE_MIN_ZOOM, TILE_MAX_ZOOM)
    }

    /** 타일 한 픽셀이 화면에서 몇 픽셀로 그려지는지 — 정수 줌과 실제 배율의 차이를 메운다 */
    fun tileScale(baseZoom: Int, zoom: Float, tileZoom: Int): Float {
        val effective = baseZoom + log2(clampZoom(zoom).toDouble())
        return 2.0.pow(effective - tileZoom).toFloat()
    }

    /** 한 손가락 이동의 한계 — 확대한 만큼만 밀 수 있게 (1x 에서는 움직이지 않는다) */
    fun clampPan(pan: Float, viewSize: Float, zoom: Float): Float {
        if (viewSize <= 0f) return 0f
        val limit = viewSize * (clampZoom(zoom) - MIN_ZOOM) / 2f
        return pan.coerceIn(-limit, limit)
    }

    /** 화면에 보이는 배율을 `200%` 처럼 보여 준다 */
    fun zoomLabel(zoom: Float): String = "${(clampZoom(zoom) * 100).roundToInt()}%"
}
