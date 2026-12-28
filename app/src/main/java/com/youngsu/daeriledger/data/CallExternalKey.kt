package com.youngsu.daeriledger.data

/**
 * **콜 화면에 박혀 있는 고유 번호** — 같은 콜을 시간 창과 상관없이 가려내는 열쇠 (v1.1.44).
 *
 * 실기기 제보(2026-12-27 05:24~05:31): `01:17` 에 탄 로지 `금촌동 → 법원읍`(40,000원) `상세완료정보` 창을
 * `05:22` 에 다시 열었더니, 2시간 창(`DETAIL_WINDOW_MS`)과 다른 콜(`02:58`)이 지난 뒤라 주소 글자 비교로
 * 넘어갔고 원문이 조금 달라 같은 콜이 `05:22` 로 한 번 더 장부에 들어갔다.
 *
 * 그런데 그 화면에는 콜마다 다른 번호가 적혀 있다 — 사용자가 직접 동그라미 친 두 곳:
 * - 로지 `상세완료정보`: **`발주사 이용개시번호`**(`92201490447`, 상단) 와 **`오더번호`**(하단, 스크롤 후)
 * - 콜마너 상세: **`운행번호`**(`198050332:An(카카오 ID:507618352)`)
 *
 * 이 번호들은 콜 하나에 한 번만 붙으므로, 같은 프로그램의 이미 잡은 콜에 같은 번호가 보이면
 * 시간이 얼마나 지났든 · 주소·요금 글자가 어떻게 바뀌었든 **같은 콜**이다.
 *
 * `seen_calls.external_key` 에는 이 토큰들을 `|` 로 이어 저장한다 (`logi:launch:92201490447|logi:order:1355…`).
 * 둘 중 하나만 겹쳐도 같은 콜로 본다.
 */
object CallExternalKey {

    /** 토큰 구분자 — 토큰 안에는 콜론(`:`)과 숫자만 쓴다 */
    const val SEPARATOR = "|"

    /** 로지 `오더번호` — 화면 아래쪽 `오더번호` 칸 */
    const val LOGI_ORDER_PREFIX = "logi:order:"

    /** 로지 `발주사 이용개시번호` — 화면 위쪽 `발주사 이용개시번호` 칸 */
    const val LOGI_LAUNCH_PREFIX = "logi:launch:"

    /** 콜마너 `운행번호` 의 앞자리 숫자 — `198050332:An(…)` → `198050332` */
    const val COLMANER_RIDE_PREFIX = "cm:ride:"

    /** 콜마너 `운행번호` 괄호 안 `카카오 ID` — 보조 열쇠 */
    const val COLMANER_KAKAO_PREFIX = "cm:kakao:"

    /** 고유 번호로 쓸 수 있는 가장 짧은 자릿수 — 고객ID(`5569`)·번지·시각 같은 짧은 숫자를 번호로 오인하지 않게 */
    private const val MIN_DIGITS = 5

    /** 번호 글자에서 숫자만 남겨 토큰을 만든다 — 숫자가 모자라면 빈 글자 */
    private fun token(prefix: String, raw: String?): String {
        val digits = raw.orEmpty().filter { it.isDigit() }
        if (digits.length < MIN_DIGITS) return ""
        return prefix + digits
    }

    fun logiOrder(orderNo: String?): String = token(LOGI_ORDER_PREFIX, orderNo)

    fun logiLaunch(launchNo: String?): String = token(LOGI_LAUNCH_PREFIX, launchNo)

    fun colmanerRide(rideNo: String?): String = token(COLMANER_RIDE_PREFIX, rideNo)

    fun colmanerKakao(kakaoId: String?): String = token(COLMANER_KAKAO_PREFIX, kakaoId)

    /** 로지 상세 화면의 두 번호를 한 키로 묶는다 — 둘 다 있으면 둘 다 남긴다 (화면 위쪽의 발주사 이용개시번호가 먼저) */
    fun logi(orderNo: String?, launchNo: String?): String =
        join(listOf(logiLaunch(launchNo), logiOrder(orderNo)))

    /** 콜마너 `운행번호` 값의 두 번호를 한 키로 묶는다 — 운행번호가 먼저, 카카오 ID 가 보조 */
    fun colmaner(rideNo: String?, kakaoId: String?): String =
        join(listOf(colmanerRide(rideNo), colmanerKakao(kakaoId)))

    /** 토큰들을 다듬어 `|` 로 잇는다 — 빈 토큰은 빼고, 차례는 처음 나온 대로 (중복은 한 번만) */
    fun join(tokens: Collection<String>): String =
        tokens.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(SEPARATOR)

    /** 저장된 키를 토큰 목록으로 — 빈 글자면 빈 목록 */
    fun tokens(key: String?): List<String> =
        key.orEmpty().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    /** 두 키에 **같은 토큰**이 하나라도 있는지 — 고유 번호 겹침 판정의 핵심 */
    fun overlaps(a: String?, b: String?): Boolean {
        val left = tokens(a).toSet()
        if (left.isEmpty()) return false
        return tokens(b).any { it in left }
    }

    /**
     * 토큰의 **종류**(번호 칸) — 마지막 `:` 앞까지 (`logi:order:1355…` → `logi:order:`).
     *
     * 한 콜에는 같은 종류의 번호가 하나뿐이다 — `오더번호`가 두 개, `운행번호`가 두 개 붙지 않는다.
     * 그래서 같은 종류인데 값이 다르면 **서로 다른 콜**이다 (v1.1.50).
     */
    fun family(token: String): String {
        val at = token.lastIndexOf(':')
        return if (at > 0) token.substring(0, at + 1) else token
    }

    /**
     * 두 키가 **서로 다른 콜을 가리키는지** — 같은 종류의 번호(예: `logi:order:`)가 둘 다 있는데 값이 다를 때 (v1.1.50).
     *
     * `logi:launch:A` ↔ `logi:order:B` 처럼 종류가 다르면 다툼이 아니다(같은 오더의 위·아래 번호일 수 있다).
     * 같은 종류인데 값이 다르면(오더번호 A ↔ B) 두 콜은 절대 같은 오더가 아니다 —
     * 같은 구간·같은 요금이어도 새 콜로 받아야 한다.
     */
    fun conflicts(a: String?, b: String?): Boolean {
        val left = tokens(a)
        if (left.isEmpty()) return false
        val right = tokens(b)
        if (right.isEmpty()) return false
        return left.any { l -> right.any { r -> l != r && family(l) == family(r) } }
    }

    /**
     * 기존 키를 지키며 새 토큰을 보탠다 — **빈 값이 기존 번호를 덮어쓰지 않는다**.
     *
     * 한 화면(상단: `발주사 이용개시번호`)에서 먼저 잡힌 콜에 다른 화면(하단: `오더번호`)의 번호를
     * 합칠 때, 차례는 기존 토큰 → 새 토큰 순서다.
     */
    fun merge(existing: String?, incoming: String?): String =
        join(tokens(existing) + tokens(incoming))
}
