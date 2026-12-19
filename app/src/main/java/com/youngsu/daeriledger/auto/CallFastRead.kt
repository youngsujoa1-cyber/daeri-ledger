package com.youngsu.daeriledger.auto

/**
 * **순삭 콜 빠른 읽기 규칙 (v1.1.32)** — 안드로이드에 기대지 않는 순수 계산만 모아 둔다.
 *
 * 실사용자 제보(2026-12-19): `"다른어플들은 떳던콜이 순삭돼도잘잡히는데우리거는왜그러지?"`
 * v1.1.23 의 배터리 최적화 뒤로 같은 앱의 내용 갱신(`TYPE_WINDOW_CONTENT_CHANGED`)은
 * 250ms 에 한 번만 훑었고, `notificationTimeout` 은 100ms 라 시스템이 이벤트를 모아 보냈다.
 * 그 사이 0.1~0.2초 만에 떴다 사라지는 콜 팝업 카드는 `windows` IPC·전체 창 탐색을 하기도 전에
 * 없어졌다.
 *
 * 이제 [CallCaptureService] 는 내용 갱신 이벤트가 오면 **본 탐색 전에** `event.source` 가 가리키는
 * 바뀐 부분 트리만 빠르게 읽어 [accept] 로 거른 뒤 [CallIntake] 로 넘긴다.
 * 부분 트리는 화면 전체 글이 아니므로 아래를 **모두** 만족하는 카드만 받는다.
 *
 * 1. 부분 트리에서 콜 카드가 실제로 읽힌다 ([CallScreenParser.parseAll]).
 * 2. 그 카드가 **스스로 완전한 콜 카드**다 — 한 줄 구간(→·~·-), `출발/도착` 이름표, `수락/받기`
 *    같은 단서가 같은 부분 트리 안에 있다 ([CallScreenParser.hasStandaloneCallCue]).
 *    로지 3단 분할 `배차` 탭의 표 행 조각처럼 이름표·탭 글자가 부분 트리 밖에 있는 조각은 버린다.
 * 3. 읽힌 카드가 **잡은 콜(배차·운행 완료)이 아니다** — 부분 트리만으로는 `오더` 탭인지 `배차` 탭인지
 *    가리는 화면 전체 낱말(`탐색`·`자동배차` 등)을 못 볼 수 있다. 부분 읽기로 배차를 확정하면
 *    `오더` 카드가 잡은 콜로 올라가거나 `배차` 표가 `떴던 콜` 로 덮일 수 있어, 배차·운행 완료는
 *    창 상태 변경 이벤트와 60ms 스로틀의 전체 창 읽기가 맡는다.
 *
 * 순수 로직이라서 단위 테스트([CallFastReadTest])로 규칙을 고정한다.
 */
object CallFastRead {

    /** 부분 트리에서 받는 최소 줄 수 — 장소 두 줄만 있는 조각은 콜 카드가 아니다 */
    internal const val MIN_TEXTS = 3

    /**
     * `event.source` 부분 트리의 글자가 빠른 읽기로 [CallIntake] 에 넘어가도 되는지.
     * `false` 면 전체 창 읽기(60ms 스로틀)가 맡는다.
     */
    fun accept(texts: List<String>): Boolean {
        if (texts.size < MIN_TEXTS) return false
        val parsed = CallScreenParser.parseAll(texts)
        if (parsed.isEmpty()) return false
        // 부분 트리만으로 배차·운행 완료를 확정하지 않는다 — 전체 창 읽기가 맡는다
        if (parsed.any { it.status.isDriven }) return false
        // 스스로 완전한 콜 카드인지 — 구간·이름표·수락 단서가 같은 부분 트리 안에 있어야 한다
        return CallScreenParser.hasStandaloneCallCue(texts)
    }
}

/**
 * 알림·토스트(`TYPE_NOTIFICATION_STATE_CHANGED`)에서 모은 글자를 **화면 읽기와 같은 모양**으로 다듬는다 (v1.1.32).
 *
 * - [normalizeWhitespace] 로 연속 공백·줄바꿈을 한 칸으로 줄인다 (화면 글자와 같은 규칙)
 * - 한 줄에 구간과 요금이 붙은 알림·토스트(`정자동 → 역삼역 45,000원 콜`)는 구간 줄과 요금 줄로 나눈다 —
 *   화면과 달리 알림은 한 줄에 모두 적혀 와서, 그대로 두면 도착지가 `역삼역 45,000원 콜` 이 된다
 * - 빈 줄·위젯 클래스 이름 줄(`TextView` 등)은 뺀다
 * - 같은 줄이 제목·본문에 두 번 오면 한 번만 남긴다
 * - 너무 많은 줄은 자른다 — 알림 하나에 긴 목록이 붙어도 부담 없게
 */
fun cleanNotificationLines(raw: List<String>): List<String> {
    val out = ArrayList<String>(raw.size.coerceAtMost(MAX_NOTIFICATION_LINES))
    val seen = HashSet<String>()
    for (line in raw) {
        val text = normalizeWhitespace(line)
        if (text.isEmpty()) continue
        if (CallPrograms.isViewClassName(text)) continue
        for (piece in splitInlineFare(text)) {
            if (piece.isEmpty()) continue
            if (!seen.add(piece)) continue
            out.add(piece)
            if (out.size >= MAX_NOTIFICATION_LINES) return out
        }
    }
    return out
}

/** 한 줄 알림에서 구간 표시 — 화살표·물결표만 본다 (하이픈 구간은 요금이 같은 줄에 있으면 파서가 거른다) */
private val INLINE_ROUTE_CUE = Regex("""→|➜|➔|▶|▸|⇒|->|=>|»|~|∼|〜|～""")

/** 구간 뒤에 붙은 요금 토큰 — 앞에 공백이 있어야 한다 (`45,000원` · `4.5만원` · `30K` · `36,000P`) */
private val INLINE_FARE = Regex(
    """\s+(?=\d{1,3}(?:,\d{3})*\s*(?:원|P|p|포인트|[ⓚⓀkK])(?:[\s.,!~]|$)|\d+(?:\.\d+)?\s*만\s*원?|\d+(?:\.\d+)?\s*[Kk](?:[\s.,!~]|$))"""
)

/** `정자동 → 역삼역 45,000원 콜` 을 `정자동 → 역삼역` · `45,000원 콜` 두 줄로 나눈다 (v1.1.32) */
private fun splitInlineFare(text: String): List<String> {
    if (!INLINE_ROUTE_CUE.containsMatchIn(text)) return listOf(text)
    val match = INLINE_FARE.find(text) ?: return listOf(text)
    val cut = match.range.first
    val route = text.substring(0, cut).trimEnd(' ', ',', '·')
    val fare = text.substring(match.range.last + 1).trim()
    if (route.isEmpty() || fare.isEmpty()) return listOf(text)
    return listOf(route, fare)
}

/** 알림 하나에서 읽는 최대 줄 수 — 제목·본문·bigText·textLines 를 합쳐도 넉넉하다 */
private const val MAX_NOTIFICATION_LINES = 16

/**
 * **같은 알림 글자의 반복을 짧은 시간 안에 한 번만** 통과시킨다 (v1.1.32).
 *
 * 대리 앱은 같은 콜 알림을 울림·재게시로 잇달아 보내거나, 지워지지 않은 알림을 계속 다시 올린다.
 * 같은 글자가 [windowMs] 안에 다시 오면 [allow] 가 `false` — [CallIntake] 를 반복해서 부르지 않는다.
 * 글자가 다르면(새 콜) 시각과 상관없이 바로 통과시킨다.
 */
class NotificationTextDedup(
    private val windowMs: Long = 2_000L,
    private val maxEntries: Int = 24
) {

    private data class Entry(val signature: Int, val at: Long)

    /** 패키지마다 마지막 알림 글자 서명과 시각 */
    private val recent = HashMap<String, Entry>()

    fun allow(packageName: String, lines: List<String>, now: Long): Boolean {
        if (lines.isEmpty()) return false
        val signature = lines.joinToString("\u001F").hashCode()
        val last = recent[packageName]
        if (last != null && last.signature == signature && now >= last.at && now - last.at < windowMs) {
            return false
        }
        recent[packageName] = Entry(signature, now)
        prune(now)
        return true
    }

    fun clear() = recent.clear()

    /** 닫힌 앱까지 계속 들고 있지 않게 오래된 기억을 버린다 */
    private fun prune(now: Long) {
        if (recent.size <= maxEntries) return
        recent.entries
            .filter { now >= it.value.at && now - it.value.at > STALE_MS }
            .map { it.key }
            .forEach { recent.remove(it) }
        if (recent.size > maxEntries) {
            recent.entries.sortedBy { it.value.at }
                .take(recent.size - maxEntries)
                .forEach { recent.remove(it.key) }
        }
    }

    companion object {
        /** 이만큼 지난 기억은 버린다 (10분) */
        private const val STALE_MS = 10 * 60_000L
    }
}
