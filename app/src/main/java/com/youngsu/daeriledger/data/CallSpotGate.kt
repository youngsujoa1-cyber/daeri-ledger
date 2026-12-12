package com.youngsu.daeriledger.data

/**
 * 떴던 콜 자동 집계의 **중복 전송 안전장치** — 순수 로직 (v1.0.51).
 *
 * 사용자: `\"같은 기기에서 최근 2시간 이내에 동일한 정규화 출발지(동일 장소)를 다시 올리는 것만 막아 달라\"`.
 * 하루 건수 상한은 두지 않는다 — 하루에 뜨는 콜이 30건보다 훨씬 많아서다. 서로 다른 장소는 횟수 제한 없이 올라간다.
 *
 * 중복 판정은 **정규화한 출발지 이름**으로 한다:
 *  - 공백만 다른 같은 이름(`정자동 힐튼호텔` ↔ `정자동힐튼호텔`)
 *  - 같은 동네로 보이는 이름([PlaceNormalizer.samePlace])
 *
 * 기기 하나 안에서만 쓰는 값이라 DB·설정에 남기지 않는다 (앱을 다시 켜면 초기화된다).
 */
class CallSpotGate(private val windowMs: Long = SAME_PLACE_WINDOW_MS) {

    /** 최근에 올린 자리 — (출발지 이름, 올린 시각) */
    private val sent = ArrayList<Pair<String, Long>>()

    /**
     * 이번 콜을 집계로 보내도 되는지. 보내기로 하면 그 자리를 기록해 둔다.
     *
     * @return true = 보낸다, false = 최근 [windowMs] 안에 같은 자리를 이미 올렸다
     */
    fun shouldSend(name: String, now: Long): Boolean {
        val key = name.trim()
        if (key.isEmpty()) return false
        sent.removeAll { now - it.second > windowMs }
        if (sent.any { sameSpot(it.first, key) }) return false
        sent.add(key to now)
        return true
    }

    /** 지금까지 기록한 자리 수 (진단·테스트용) */
    fun size(): Int = sent.size

    /** 앱을 다시 켜거나 테스트에서 부를 때 초기화 */
    fun reset() = sent.clear()

    companion object {
        /** 같은 자리를 다시 올리지 않는 시간 — 2시간 */
        const val SAME_PLACE_WINDOW_MS = 2 * 60 * 60_000L

        /** 이름 비교용 — 공백을 빼고 소문자로 */
        fun normalize(name: String): String =
            name.replace(Regex("\\s+"), "").trim().lowercase()

        /** 같은 자리로 볼지 — 글자(공백 무시)가 같거나, 같은 동네로 보이면 같은 자리 */
        fun sameSpot(a: String, b: String): Boolean {
            val left = a.trim()
            val right = b.trim()
            if (left.isEmpty() || right.isEmpty()) return false
            if (normalize(left) == normalize(right)) return true
            // 동 이름을 찾으려면 공백을 살린 원문으로 견줘야 한다 (`성남시 분당구 정자동`)
            return PlaceNormalizer.samePlace(left, right)
        }
    }
}
