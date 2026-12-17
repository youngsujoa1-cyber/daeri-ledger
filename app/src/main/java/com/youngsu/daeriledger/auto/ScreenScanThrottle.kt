package com.youngsu.daeriledger.auto

/**
 * **화면 스캔 예산 (v1.1.23)** — 안드로이드에 기대지 않는 순수 계산만 모아 둔다.
 *
 * 실사용자 제보(2026-12-17): `"배터리가 너무 빨리 단다"`. 대리 앱을 띄워 두고 대기하면
 * 콜 목록·배차 시계가 몇 초에 한 번씩 다시 그려지고, 그때마다 `TYPE_WINDOW_CONTENT_CHANGED` 가 온다.
 * 예전 [CallCaptureService] 는 그 이벤트마다 **창 목록 IPC(`windows`)와 전체 화면 트리 탐색(BFS)** 을
 * 먼저 다 돌린 뒤에야 디바운스로 버렸다 — 버릴 화면을 읽느라 CPU 를 계속 깨우고 있었다.
 *
 * 그래서 트리를 훑기 **전에** 두 가지로 먼저 거른다.
 *
 *  - [ScreenScanThrottle] — 같은 앱의 **내용 갱신**(`content-changed`·`scrolled`)은 앱마다
 *    [minIntervalMs](기본 250ms)에 한 번만 훑는다. 창이 새로 뜨거나 사라지는 순간
 *    (`window-state-changed`·`windows-changed`)은 이 스로틀과 상관없이 **바로** 읽는다 —
 *    0.1~0.2초 만에 사라지는 콜 팝업을 놓치지 않기 위해서다.
 *  - [normalizeWhitespace] — 화면 글자의 연속 공백·줄바꿈을 한 칸으로 줄일 때 노드마다
 *    `Regex("\\s+")` 를 새로 만들지 않는다. 한 번 훑을 때 최대 240개 노드를 지나므로
 *    정규식 객체·Matcher 할당이 그대로 GC 부담이 됐다.
 *
 * 둘 다 안드로이드 클래스가 없어 단위 테스트([ScreenScanThrottleTest])와
 * `tools/logic-check` 가 그대로 검사한다.
 */

/**
 * 글자에서 연속된 공백(스페이스·탭·줄바꿈)을 한 칸으로 줄이고 앞뒤를 다듬는다.
 *
 * `raw.replace(Regex("\\s+"), " ").trim()` 과 결과가 **글자 단위로 같아야** 한다 —
 * 콜 인식 규칙이 이 문자열에 기대고 있어서다. 그래서 `\s` 와 같은 여섯 글자만 공백으로 본다
 * (`Character.isSpaceChar` 까지 보는 [Char.isWhitespace] 를 쓰면 줄바꿈 없는 공백(NBSP)까지 지워져
 * 예전 결과와 달라진다). 정규식 엔진·Matcher 를 만들지 않고 문자열을 한 번만 훑는다 (v1.1.23).
 */
internal fun normalizeWhitespace(raw: String): String {
    if (raw.isEmpty()) return ""
    // 공백이 없으면 그대로 — 가장 흔한 경우(짧은 지명·금액)를 그대로 돌려준다
    var hasSpace = false
    for (ch in raw) {
        if (isRegexSpace(ch)) {
            hasSpace = true
            break
        }
    }
    if (!hasSpace) return raw
    val out = StringBuilder(raw.length)
    var pendingSpace = false
    for (ch in raw) {
        if (isRegexSpace(ch)) {
            // 앞에 글자가 있을 때만 한 칸 — 앞쪽 공백은 버린다
            if (out.isNotEmpty()) pendingSpace = true
        } else {
            if (pendingSpace) {
                out.append(' ')
                pendingSpace = false
            }
            out.append(ch)
        }
    }
    return out.toString()
}

/** Java 정규식 `\s` 와 같은 공백 — 스페이스·탭·줄바꿈·수직탭·폼피드·캐리지리턴 */
private fun isRegexSpace(ch: Char): Boolean =
    ch == ' ' || ch == '\t' || ch == '\n' || ch == '\u000B' || ch == '\u000C' || ch == '\r'

/**
 * 같은 앱의 내용 갱신 스캔을 [minIntervalMs] 에 한 번으로 제한한다 ([CallCaptureService] 가 쓴다).
 *
 * - 앱(패키지)마다 마지막으로 **훑은** 시각을 따로 들고 있다 — 로지 D1·D2·D3 를 함께 띄워도
 *   한 앱의 갱신 폭주가 다른 앱의 읽기를 막지 않는다.
 * - 거른 이벤트는 시각을 갱신하지 않는다 — 다음에 통과한 스캔부터 다시 [minIntervalMs] 를 센다.
 * - 기기 시계가 뒤로 가도(음수 차이) 막지 않는다 — 시계가 돌아갔다고 화면을 영영 못 읽으면 안 된다.
 */
class ScreenScanThrottle(
    private val minIntervalMs: Long = 250L,
    private val maxEntries: Int = 24
) {

    private val lastScanAt = HashMap<String, Long>()

    /** 이 패키지의 화면을 지금 훑어도 되는가 — 훑기로 했으면 시각을 적어 둔다 */
    fun allow(packageName: String, now: Long): Boolean {
        val last = lastScanAt[packageName]
        if (last != null && now >= last && now - last < minIntervalMs) return false
        lastScanAt[packageName] = now
        prune(now)
        return true
    }

    /** 서비스가 다시 붙을 때 — 이전 기억을 지운다 */
    fun clear() = lastScanAt.clear()

    /** 닫힌 앱까지 계속 들고 있지 않게 오래된 기억을 버린다 */
    private fun prune(now: Long) {
        if (lastScanAt.size <= maxEntries) return
        lastScanAt.entries
            .filter { now >= it.value && now - it.value > STALE_MS }
            .map { it.key }
            .forEach { lastScanAt.remove(it) }
        if (lastScanAt.size > maxEntries) {
            lastScanAt.entries.sortedBy { it.value }
                .take(lastScanAt.size - maxEntries)
                .forEach { lastScanAt.remove(it.key) }
        }
    }

    companion object {
        /** 이만큼 지난 기억은 버린다 (10분) */
        private const val STALE_MS = 10 * 60_000L
    }
}
