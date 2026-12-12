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

    /** 새 타일이 없을 때 대신 잘라 쓸 상위 줌 타일 단계 (v1.1.2) */
    const val PARENT_LEVELS = 3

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

    /**
     * 아직 받지 못한 타일 한 칸을 **이미 받아 둔 상위(낮은) 줌 타일**로 대신 그릴 때 쓰는 자리 (v1.1.2).
     *
     * OSM 타일은 2배수로 겹쳐 있어서, `z+1` 의 한 칸은 `z` 의 한 칸을 1/2 로 줄인 넷 중 하나와 똑같다.
     * 그래서 상위 타일 한 장에서 [srcSize] 크기의 정사각형([srcLeft], [srcTop])을 잘라 확대하면
     * 새 타일을 받는 동안에도 지도가 까맣게 비지 않는다(살짝 뭉개질 뿐 같은 지도다).
     */
    data class ParentTile(
        val z: Int,
        val x: Int,
        val y: Int,
        val srcLeft: Int,
        val srcTop: Int,
        val srcSize: Int
    )

    /**
     * [z]/[x]/[y] 타일이 아직 없을 때 대신 그릴 상위 줌 타일들 — **가까운 단계부터** 돌려준다.
     *
     * `x` 는 세계를 넘어가도 되게 감싸서 계산한다(지도의 왼쪽·오른쪽 끝). `y` 는 부른 쪽이
     * 범위를 확인한다. 상위 줌이 [TILE_MIN_ZOOM] 아래로 내려가면 거기서 멈춘다.
     */
    fun parentTiles(z: Int, x: Int, y: Int, levels: Int = PARENT_LEVELS): List<ParentTile> {
        val out = ArrayList<ParentTile>(levels.coerceAtLeast(0))
        if (levels <= 0 || z <= TILE_MIN_ZOOM) return out
        val n = 1 shl z
        val wrapped = ((x % n) + n) % n
        for (dz in 1..levels) {
            val pz = z - dz
            if (pz < TILE_MIN_ZOOM) break
            val cell = 1 shl dz              // 상위 타일 한 장이 덮는 하위 타일 수
            val srcSize = 256 shr dz         // 잘라 낼 정사각 크기(px)
            out.add(
                ParentTile(
                    z = pz,
                    x = wrapped shr dz,
                    y = y shr dz,
                    srcLeft = (wrapped and (cell - 1)) * srcSize,
                    srcTop = (y and (cell - 1)) * srcSize,
                    srcSize = srcSize
                )
            )
        }
        return out
    }
}
