package com.youngsu.daeriledger.util

/**
 * `출발지 → 도착지` 한 줄에 **두 지명이 함께 보이도록** 폭을 나누는 순수 계산 (v1.0.54).
 *
 * 실기기 제보 2026-12-03 23:15 (`50544`): 출발지가 길면 오늘 운행 카드의 한 줄이
 * `23:15 법/화성월문리산장어전복한우...` 처럼 출발지에서 잘려 **도착지(`수지성복자이2차`)가
 * 아예 보이지 않았다**. 두 지명을 하나의 긴 글자로 합쳐 말줄임하지 않고, 칸을 나눠
 * **짧은 쪽은 원래 폭 그대로, 긴 쪽만 줄어들게** 한다.
 *
 * 규칙:
 *  1. 모든 지명의 자연 폭 합이 들어가면 그대로 — 두 곳 다 짧으면 예전처럼 나란히 붙는다.
 *  2. 넘치면 **짧은 칸부터 자기 폭을 다 받고**, 남은 폭을 긴 칸들이 나눠 갖는다.
 *     그래서 `화성월문리산장어전복한우`(김) 옆의 `수지성복자이2차`(짧음)는 잘리지 않고 다 보인다.
 *  3. 둘 다 길면 폭을 고르게 나눠 **양쪽 모두 일부가 보인다** — 한쪽이 통째로 사라지지 않는다.
 *
 * Android 와 무관한 순수 함수라 단위 테스트로 규칙을 고정한다.
 */
object RouteTextSplit {

    /**
     * @param natural 지명마다 말줄임 없이 그렸을 때의 폭(px)
     * @param available 지명들에 쓸 수 있는 폭(px) — 화살표·여백·패딩을 뺀 값
     * @return 지명마다 실제로 그릴 폭(px)
     */
    fun allocate(natural: IntArray, available: Int): IntArray {
        if (natural.isEmpty()) return IntArray(0)
        if (available <= 0) return IntArray(natural.size)
        val total = natural.sumOf { maxOf(0, it) }
        if (total <= available) return natural.copyOf()

        val out = IntArray(natural.size)
        // 짧은 칸부터 차례로 — 자기 폭이 남은 폭의 1/n 이하면 다 받고, 아니면 남은 폭을 똑같이 나눠 갖는다
        val order = natural.indices.sortedBy { natural[it] }
        var remaining = available
        var left = natural.size
        for (index in order) {
            val share = if (left > 0) remaining / left else 0
            val width = minOf(natural[index], share).coerceAtLeast(0)
            out[index] = width
            remaining -= width
            left--
        }
        return out
    }

    /** 글자가 잘렸는지 — 그릴 폭이 자연 폭보다 좁으면 말줄임이 생긴다 */
    fun isCut(natural: Int, width: Int): Boolean = natural > 0 && width < natural
}
