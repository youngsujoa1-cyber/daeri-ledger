package com.youngsu.daeriledger.auto

/**
 * **최근 읽은 콜 화면** — 진단용 (v1.0.36).
 *
 * 특정 대리 앱에서 콜 카드가 잡히지 않을 때, 사용자가 설정 화면의
 * `최근 읽은 콜 화면 보기` 를 눌러 방금 접근성 서비스가 읽은 앱 이름·패키지·글자를 그대로 보고
 * 캡처해 보낼 수 있게 한다.
 *
 * - **메모리에만** 들고 있는다 (파일·DB·서버 어디에도 남기지 않는다). 앱을 끄면 사라진다.
 * - 마지막 한 화면만 남긴다 — 운행 중 계속 읽는 글자를 쌓아 두지 않는다.
 */
object CallScreenLog {

    /** 화면에서 보관하는 글자 줄 수 — 캡처 한 장에 들어갈 만큼만 */
    const val MAX_LINES = 30

    /** 마지막으로 읽은 화면 한 장 */
    data class LastScreen(
        val packageName: String,
        val appLabel: String,
        val at: Long,
        val lines: List<String>
    ) {
        /** 화면에 보여 줄 한 줄 요약 — `로지분할 (com.logisoft.Logi4)` */
        val title: String
            get() = if (appLabel.isBlank()) packageName else "$appLabel ($packageName)"
    }

    @Volatile
    var last: LastScreen? = null
        private set

    /** 접근성 서비스가 화면을 읽을 때마다 부른다 — 마지막 한 장만 남긴다 */
    fun record(
        packageName: String,
        appLabel: String,
        lines: List<String>,
        at: Long = System.currentTimeMillis()
    ) {
        last = LastScreen(
            packageName = packageName,
            appLabel = appLabel,
            at = at,
            lines = lines.take(MAX_LINES)
        )
    }

    /** `전체 비우기` 처럼 사용자가 지웠을 때 */
    fun clear() {
        last = null
    }
}
