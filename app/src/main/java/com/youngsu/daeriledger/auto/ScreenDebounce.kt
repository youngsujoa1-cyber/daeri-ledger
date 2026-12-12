package com.youngsu.daeriledger.auto

/**
 * **창마다** 마지막으로 읽은 화면 글자 서명과 시각을 들고 있는 곳 (v1.0.45).
 *
 * 실기기 제보(2026-12-02): 사용자가 로지 D1·D2·D3 세 앱(와 콜마너 1/2/3)을 번갈아 보는데
 * `"로지도 3개인데 다 인식이 안 되는 느낌"` 이었다. 예전 [CallCaptureService] 는 서명을 **하나만**
 * 들고 있어서, 로지 D1 창 → 로지 D2 창 → 다시 D1 창처럼 창을 번갈아 보면 마지막으로 본 창의 서명과
 * 견주게 된다. 같은 글이 다시 떠도 창이 다르면 통과하지만, 반대로 **같은 창을 다시 보는데 다른 창의
 * 서명 때문에 서명 비교가 어긋나** 쓰지 않아도 될 때 다시 읽고, 무엇보다 창 하나가 다른 창의 갱신에
 * 묻혀 늦게 읽히는 일이 생겼다.
 *
 * 그래서 서명·시각을 **`앱 패키지 + 창 id` 별로 따로** 둔다. 창마다 자기 글자가 그대로면
 * [windowMs] 안에서는 건너뛰고, 창이 바뀌거나 글이 바뀌면 바로 읽는다.
 *
 * **v1.0.61 — 2초 안에 반드시 읽는다.** 사용자가 `"더빠르겨는안대?"` 라고 해(2026-12-06) 간격을 줄였다.
 * 대리 앱 콜 화면은 배차 시계·남은 시간·오더 목록이 0.5~1초마다 바뀌어 **글자 서명이 계속 달라진다**.
 * 그때 화면 글자를 읽는 일이 잦아지도록
 *
 * - 화면이 조용해지면 **[windowMs] = 0.5초** 만에 다시 읽고,
 * - 화면이 계속 바뀌어도 **[maxWaitMs] = 1초** 가 지나면 무조건 한 번은 읽는다 (하드 상한).
 *
 * [maxWaitMs] 는 창마다 **마지막으로 읽은 시각**부터 잰다. 그래서 같은 창을 계속 보고 있어도
 * 읽기 사이가 1초를 넘지 않는다 — "2초 내 즉시 인식" 이 이 클래스가 보장하는 부분이다.
 *
 * **v1.0.71 — 0.25초로 더 좁혔다.** 2026-12-09 떴던 콜 누락 대화에서 "화면이 잠깐 멈춘 순간만 읽어서
 * 빠르게 사라지는 콜을 놓친다"가 원인으로 꼽혀(`"떳던콜보관도 40개정도가자"` 로 보관 확장까지 함께 결정),
 * 조용해지면 **0.25초**, 계속 바뀌어도 **0.5초** 안에 한 번 읽도록 기본값을 내렸다 (같은 2배 비율).
 * 바뀐 글자는 원래도 바로 읽으므로, 이 값은 **같은 화면이 0.5초 안에 다시 떠도 다시 읽는지**를 정한다.
 *
 * 순수 클래스라서 단위 테스트로 규칙을 고정한다 ([ScreenDebounceTest]).
 */
class ScreenDebounce(
    private val windowMs: Long = 250L,
    private val maxWaitMs: Long = 500L,
    private val maxEntries: Int = 24
) {

    private data class Entry(val signature: Int, val at: Long)

    private val entries = HashMap<String, Entry>()

    /**
     * 이 창(this [key])을 지금 읽어야 하는지.
     *
     * - 같은 서명을 [windowMs] 안에 다시 보면 `false` — 스크롤·깜빡임으로 같은 화면을 여러 번 파싱하지 않는다.
     * - 서명이 다르면(콜이 바뀌었거나 창이 바뀌었거나) 시각과 상관없이 `true`.
     * - 서명이 같아도 **마지막으로 읽은 지 [maxWaitMs] 가 지났으면** `true` — 화면이 계속 움직여도
     *   0.5초 안에는 한 번 읽는다 (v1.0.71).
     */
    fun shouldParse(key: String, signature: Int, now: Long): Boolean {
        val last = entries[key]
        if (last == null) {
            read(key, signature, now)
            return true
        }
        if (last.signature != signature || now - last.at >= windowMs || now - last.at >= maxWaitMs) {
            read(key, signature, now)
            return true
        }
        prune(now)
        return false
    }

    /** 이번에 읽었다고 적어 둔다 — 다음 읽기 간격은 여기서부터 잰다 */
    private fun read(key: String, signature: Int, now: Long) {
        entries[key] = Entry(signature, now)
        prune(now)
    }

    /** 앱이 닫힌 창까지 계속 들고 있지 않게 오래된 창을 버린다 */
    private fun prune(now: Long) {
        if (entries.size <= maxEntries) return
        val stale = entries.filterValues { now - it.at > STALE_MS }.keys.toList()
        stale.forEach { entries.remove(it) }
        if (entries.size > maxEntries) {
            entries.entries.sortedBy { it.value.at }
                .take(entries.size - maxEntries)
                .forEach { entries.remove(it.key) }
        }
    }

    /** 서비스가 다시 붙을 때 — 이전 창 기억을 지운다 */
    fun clear() = entries.clear()

    companion object {
        /** 이만큼 지난 창 기억은 버린다 (10분) */
        private const val STALE_MS = 10 * 60_000L
    }
}
