package com.youngsu.daeriledger.overlay

/**
 * 미니 플로팅 아이콘의 자리 계산 — 화면 밖으로 나가지 않고, 손을 떼면 가까운 가장자리에 붙는다.
 *
 * 좌표는 화면 왼쪽 위(0,0)부터 픽셀 단위다. 아이콘 크기·화면 크기·가장자리 여백을 받아
 * 붙일 자리를 돌려주는 순수 함수라서 단위 테스트로 확인할 수 있다.
 */
object EdgeSnap {

    /** 화면 가장자리에서 띄우는 기본 여백(dp 아님, 픽셀) */
    fun snap(
        x: Int,
        y: Int,
        iconSize: Int,
        screenWidth: Int,
        screenHeight: Int,
        margin: Int = 0,
        statusBarInset: Int = 0,
        navigationInset: Int = 0
    ): Pair<Int, Int> {
        val maxX = (screenWidth - iconSize - margin).coerceAtLeast(margin)
        val minY = margin + statusBarInset
        val maxY = (screenHeight - iconSize - margin - navigationInset).coerceAtLeast(minY)
        val clampedY = y.coerceIn(minY, maxY)
        val center = x + iconSize / 2
        val snappedX = if (center <= screenWidth / 2) margin else maxX
        return snappedX to clampedY
    }

    /** 화면 크기가 줄어들었을 때(회전·멀티윈도우) 아이콘이 밖에 남지 않게 다시 앉힌다 */
    fun refit(
        x: Int,
        y: Int,
        iconSize: Int,
        screenWidth: Int,
        screenHeight: Int,
        margin: Int = 0,
        statusBarInset: Int = 0,
        navigationInset: Int = 0
    ): Pair<Int, Int> {
        val maxX = (screenWidth - iconSize - margin).coerceAtLeast(margin)
        val minY = margin + statusBarInset
        val maxY = (screenHeight - iconSize - margin - navigationInset).coerceAtLeast(minY)
        return x.coerceIn(margin, maxX) to y.coerceIn(minY, maxY)
    }

    /**
     * **낱개 스티커의 자유 배치** — 가장자리로 강제로 붙이지 않고 화면 안에만 머물게 한다 (v1.0.35).
     *
     * 사용자가 `"한개한개 낮개로움직일수있어야해"` 라고 해서 스티커 하나하나를 원하는 자리에
     * 둘 수 있게 바꿨다. 대신 화면 밖으로 끌려 나가 콜 화면에서 사라지면 안 되므로 경계만 잡아 준다.
     */
    fun clamp(
        x: Int,
        y: Int,
        iconSize: Int,
        screenWidth: Int,
        screenHeight: Int,
        margin: Int = 0,
        statusBarInset: Int = 0,
        navigationInset: Int = 0
    ): Pair<Int, Int> {
        val maxX = (screenWidth - iconSize - margin).coerceAtLeast(margin)
        val minY = margin + statusBarInset
        val maxY = (screenHeight - iconSize - margin - navigationInset).coerceAtLeast(minY)
        return x.coerceIn(margin, maxX) to y.coerceIn(minY, maxY)
    }

    /**
     * **처음 켰을 때** 겹치지 않게 놓을 자리를 찾는다.
     *
     * 오른쪽 가장자리에서 시작해 `step` 간격으로 아래로 내려가며 빈 곳을 찾고,
     * 아래가 다 차면 위로 올라가고, 그래도 없으면 한 칸 왼쪽 열로 물러난다.
     *
     * @param occupied 이미 놓인 스티커들의 `[x, y, 너비, 높이]` — 이것들과 겹치지 않는 자리를 고른다
     * @param startY 첫 후보의 y (보통 대리장부 스티커 바로 아래)
     */
    fun landingSlot(
        occupied: List<IntArray>,
        iconSize: Int,
        screenWidth: Int,
        screenHeight: Int,
        startY: Int,
        step: Int,
        margin: Int = 0,
        statusBarInset: Int = 0,
        navigationInset: Int = 0,
        minGap: Int = 0
    ): Pair<Int, Int> {
        val gap = maxOf(step - iconSize, minGap, 2)
        val maxX = (screenWidth - iconSize - margin).coerceAtLeast(margin)
        val minY = margin + statusBarInset
        val maxY = (screenHeight - iconSize - margin - navigationInset).coerceAtLeast(minY)
        val top = startY.coerceIn(minY, maxY)

        for (column in 0 until 8) {
            val x = (maxX - column * (iconSize + gap)).coerceAtLeast(margin)
            val rows = (0..40).map { top + it * step } + (1..40).map { top - it * step }
            for (y in rows) {
                if (y !in minY..maxY) continue
                if (occupied.none { overlaps(it, x, y, iconSize, gap) }) return x to y
            }
            if (x <= margin) break
        }
        // 자리를 못 찾으면 오른쪽 위 첫 자리에 겹쳐 놓는다 — 스티커는 그래도 떠 있어야 한다
        return clamp(maxX, top, iconSize, screenWidth, screenHeight, margin, statusBarInset, navigationInset)
    }

    private fun overlaps(rect: IntArray, x: Int, y: Int, size: Int, gap: Int): Boolean =
        x < rect[0] + rect[2] + gap && x + size + gap > rect[0] &&
            y < rect[1] + rect[3] + gap && y + size + gap > rect[1]

    /**
     * **기본 배치 간격** — 고정 52dp 만 쓰면 아이콘을 68dp 로 키웠을 때 한 칸 간격이 아이콘보다 작아진다 (v1.0.37).
     * 어떤 크기에서도 `아이콘 + 최소 여백` 이상이 되게 잡는다.
     */
    fun landingStep(iconSize: Int, spacing: Int, minGap: Int): Int =
        maxOf(spacing, iconSize + minGap)

    /**
     * **겹친 스티커 떼어 놓기** — 회전·크기 변경으로 두 스티커가 같은 자리에 몰렸을 때 쓴다 (v1.0.37).
     *
     * 들어온 자리를 그대로 화면 안으로 당긴 뒤, 앞 스티커와 겹치는 것만 **가장 가까운 빈 자리**로 민다.
     * 저장은 하지 않는다 — 세로/가로 자리를 따로 기억하므로 이 정리가 원래 자리를 덮어쓰면 안 된다.
     *
     * @return 들어온 순서 그대로의 새 자리 목록
     */
    fun separate(
        positions: List<Pair<Int, Int>>,
        iconSize: Int,
        screenWidth: Int,
        screenHeight: Int,
        step: Int,
        margin: Int = 0,
        statusBarInset: Int = 0,
        navigationInset: Int = 0
    ): List<Pair<Int, Int>> {
        val rects = ArrayList<IntArray>(positions.size)
        val out = ArrayList<Pair<Int, Int>>(positions.size)
        for ((rawX, rawY) in positions) {
            val (cx, cy) = clamp(
                rawX, rawY, iconSize, screenWidth, screenHeight, margin, statusBarInset, navigationInset
            )
            val spot = if (rects.any { overlaps(it, cx, cy, iconSize, 0) }) {
                nearestFree(
                    rects, cx, cy, iconSize, screenWidth, screenHeight, step,
                    margin, statusBarInset, navigationInset
                )
            } else {
                cx to cy
            }
            rects.add(intArrayOf(spot.first, spot.second, iconSize, iconSize))
            out.add(spot)
        }
        return out
    }

    /** [x]·[y] 에서 가장 가까운, 이미 놓인 스티커와 겹치지 않는 자리 — 한 칸씩 옆·위아래로 넓혀 가며 찾는다 */
    private fun nearestFree(
        rects: List<IntArray>,
        x: Int,
        y: Int,
        iconSize: Int,
        screenWidth: Int,
        screenHeight: Int,
        step: Int,
        margin: Int,
        statusBarInset: Int,
        navigationInset: Int
    ): Pair<Int, Int> {
        val maxX = (screenWidth - iconSize - margin).coerceAtLeast(margin)
        val minY = margin + statusBarInset
        val maxY = (screenHeight - iconSize - margin - navigationInset).coerceAtLeast(minY)
        for (d in 1..MAX_SEARCH_STEPS) {
            val near = listOf(
                x to y + d * step,
                x to y - d * step,
                x - d * step to y,
                x + d * step to y
            )
            for ((nx, ny) in near) {
                if (nx !in margin..maxX || ny !in minY..maxY) continue
                if (rects.none { overlaps(it, nx, ny, iconSize, 0) }) return nx to ny
            }
        }
        // 위·아래로 다 찼으면 오른쪽 열부터 빈 자리를 다시 찾는다
        return landingSlot(
            occupied = rects,
            iconSize = iconSize,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            startY = y,
            step = step,
            margin = margin,
            statusBarInset = statusBarInset,
            navigationInset = navigationInset
        )
    }

    /** [separate] 가 빈 자리를 찾을 때 살펴보는 칸 수 — 8개 스티커·큰 화면에도 넉넉하다 */
    private const val MAX_SEARCH_STEPS = 40

    /** 아이콘이 화면 오른쪽에 붙어 있는지 — 미니 팝업을 어느 쪽으로 펼칠지 정한다 */
    fun isOnRight(x: Int, iconSize: Int, screenWidth: Int): Boolean =
        x + iconSize / 2 > screenWidth / 2

    /** 미니 팝업 자리 — 아이콘 반대쪽으로 펼쳐 콜 화면을 덜 가린다 */
    fun popupPosition(
        iconX: Int,
        iconY: Int,
        iconSize: Int,
        popupWidth: Int,
        popupHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        margin: Int = 0,
        statusBarInset: Int = 0,
        navigationInset: Int = 0
    ): Pair<Int, Int> {
        val onRight = isOnRight(iconX, iconSize, screenWidth)
        val rawX = if (onRight) iconX - popupWidth - margin else iconX + iconSize + margin
        val maxX = (screenWidth - popupWidth - margin).coerceAtLeast(margin)
        val minY = margin + statusBarInset
        val maxY = (screenHeight - popupHeight - margin - navigationInset).coerceAtLeast(minY)
        val x = rawX.coerceIn(margin, maxX)
        // 아이콘 높이에 팝업 가운데를 맞추되 화면 밖으로 넘치지 않게
        val y = (iconY + iconSize / 2 - popupHeight / 2).coerceIn(minY, maxY)
        return x to y
    }
}
