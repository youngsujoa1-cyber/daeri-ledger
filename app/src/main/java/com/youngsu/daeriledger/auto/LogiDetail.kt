package com.youngsu.daeriledger.auto

import com.youngsu.daeriledger.data.PlaceNormalizer

/**
 * **로지(`로지`·`로지분할`·`로지D1~D4`) `상세배차정보`·`상세완료정보` 화면 전용 규칙** (v1.1.15).
 *
 * 사용자 지시(2026-12-14 22:26, 캡처 `52845`·`52852`·`52856`·`52858`·`52860`):
 * `"아무리생각해도 이화면은다여니까 로지는여기만보면될듯해"` — 기사는 콜을 잡으면 반드시 이 화면을 열고,
 * 화면에는 지명이 **`출발지` / `도착지` 칸에만** 있다. 그러니 다른 화면(오더 목록·과도기 팝업)에서
 * 설레발치지 말고 이 화면을 기준으로 장부에 넣고, 그 안에서도 동그라미 친 곳만 읽는다:
 *
 * - **읽는다** — `출발지`·`도착지` 칸 값, `요금`, `고객`·`메모`·`적요`(결제 표기 판정용)
 * - **읽지 않는다** — `출발지 도착(19분 46초)`·`출발지 도착 연기`·`출발지 지도`·`완료 처리`·`배차 취소`
 *   같은 **단추**, 그리고 `메모`(`[회사]분당정자동 25-1 …`)·`적요`(`[굿서비스 … 21:11] …`)의 **지명**
 *
 * 실기기 2026-12-14 21:15 제보: `출발지 도착 연기` 단추가 `출발지` 이름표 + `도착 연기` 값으로 읽혀
 * 장부에 `21:12 연기 → 별내동` 이라는 가짜 콜이 들어갔다. `메모`·`적요` 의 `[회사]분당정자동 …`·
 * `[자택]남양주별내동 …` 도 지명 후보가 되어 `정자동 → 주별내동` 이라는 다른 이름을 만들었다.
 *
 * ---
 * **위아래 스크롤 통합** — 이 화면은 길어서 위쪽에 `요금`·`고객`·`메모`, 아래쪽에 `출발지`·`도착지`·`오더번호` 가
 * 있다. 접근성은 **보이는 만큼만** 읽으므로 상단을 읽은 화면에는 지명이 없고, 하단을 읽은 화면에는 요금이 없다.
 * [LogiDetailHold] 가 앱·시간으로 이어 붙여 **온전한 콜 1건**으로 만들어 낸다
 * ([CallIntake] 가 화면마다 [LogiDetailHold.resolve] 를 부른다).
 *
 * ---
 * **결제 수단은 `메모`·`적요` 에 있다** (사용자 지시 2026-12-14 `"메모나 적요 가면 후불인지 현금인지 나와"`).
 * 지명 후보에서는 빼지만, 결제 판정에는 `고객`·`메모`·`적요` **전체**를 넘긴다 —
 * `■법인후불/`(52845) · `법인`(52860·52858) 을 `후불`([com.youngsu.daeriledger.data.PaymentType.CARD])로 읽는다.
 */
enum class LogiDetailKind(val rank: Int) {
    /** `상세배차정보` — 잡아서 달려가는 중 */
    DISPATCH(0),

    /** `상세완료정보` — 운행을 마친 콜 */
    COMPLETE(1)
}

/**
 * `상세배차정보`·`상세완료정보` 화면에서 읽은 칸.
 *
 * 지명([fromPlace]·[toPlace])은 **`출발지`·`도착지` 칸의 값만** 담는다 — `메모`·`적요`·단추 글자는 들어오지 않는다.
 * 결제 판정에 쓰는 글자는 [paymentTexts] 에 따로 모은다.
 */
data class LogiDetailFields(
    val kind: LogiDetailKind = LogiDetailKind.DISPATCH,
    /** `요금` 칸 — 못 읽으면 0. `요금 0원`(법인 후불)은 [fareRead] 로 가른다 */
    val amount: Int = 0,
    /**
     * `요금` 칸을 화면에서 **실제로 읽었는가** (v1.1.16).
     *
     * 법인 후불·월정액 콜은 `요금` 칸에 **`0원` 이 그대로 적혀** 온다(사용자 2026-12-14: `"0원콜잡혀야하는데"`).
     * 그런데 [amount] 만 보면 `요금 0원`(읽혔다)과 `요금` 줄이 아예 안 읽힌 화면(위로 스크롤돼 없음)이
     * 둘 다 0 이라 구별되지 않는다. 이 값이 그 둘을 가른다 — 앞엣것은 **온전한 0원 콜**이고,
     * 뒤엣것은 아직 반쪽이라 [LogiDetailHold] 가 상단을 기다린다.
     */
    val fareRead: Boolean = false,
    /** `입금액` 칸 — 요금이 아니다(미터에 찍힌 입금액). 요금으로 쓰지 않는다 */
    val deposit: Int = 0,
    /** `출발지` 칸의 원문 — 예: `분당정자동.SKU타워` */
    val fromPlace: String = "",
    /**
     * `출발지` 칸 안의 **경유지들** — 로지가 `출발지>경유지1>경유지2>` 처럼 `>` 로 이어 보내거나
     * `경유지` 칸에 따로 적은 곳 (v1.1.41). 여러 곳이면 ` · ` 로 잇는다.
     *
     * 실기기 2026-12-26 20:07 로지D2: `경유/` / `정자동백궁프라자1차지하1층>이매동106-6>`
     * → 출발지 `정자동백궁프라자1차지하1층`, 경유지 `이매동106-6`.
     */
    val viaPlace: String = "",
    /** `도착지` 칸의 원문 — 예: `별내동)남양주별내동.남광하우스토리` */
    val toPlace: String = "",
    /** `오더번호` — 같은 콜인지 잇는 열쇠 (화면 아래쪽, 스크롤해야 보이는 자리) */
    val orderNo: String = "",
    /**
     * **`발주사 이용개시번호`** — 화면 위쪽(상황실·요금 옆)에 바로 보이는 콜 고유 번호 (v1.1.44).
     *
     * 실기기 캡처 `55088`(2026-12-27 05:31, 로지 `상세완료정보`): `발주사 이용개시번호` / `92201490447`.
     * `오더번호` 는 아래쪽에 있어 스크롤 전에는 안 보이지만 이 번호는 상단에 있어 늘 읽힌다 —
     * 같은 콜을 시간 창과 무관하게 가리는 열쇠가 된다 ([com.youngsu.daeriledger.data.CallExternalKey]).
     */
    val clientOrderNo: String = "",
    /** `고객ID` — 오더번호가 없을 때 보조 열쇠 */
    val customerId: String = "",
    /** 결제 판정에 넘길 글자 — `고객`·`메모`·`적요` 의 값 줄들 */
    val paymentTexts: List<String> = emptyList(),
    /** 이 화면에서 읽은 글자들 — 저장·디버깅용 */
    val rawLines: List<String> = emptyList()
) {
    /** 지명 두 칸을 다 읽었는가 */
    val hasRoute: Boolean get() = fromPlace.isNotBlank() && toPlace.isNotBlank()

    /**
     * `요금` 을 읽었는가 — **`요금 0원`(법인 후불 콜)도 읽은 것**이다 (v1.1.16).
     * 예전에는 `amount > 0` 만 보아 0원 콜이 `요금 미독` 으로 남아 3분 홀드에 걸린 뒤 사라졌다.
     */
    val hasFare: Boolean get() = fareRead || amount > 0
}

object LogiDetailParser {

    /** 배차 중 상세 창의 제목 */
    const val TITLE_DISPATCH = "상세배차정보"

    /** 운행을 마친 상세 창의 제목 */
    const val TITLE_COMPLETE = "상세완료정보"

    /**
     * 이 화면의 **칸 이름** — 이 글자 하나짜리 줄이 나오면 앞 칸의 값은 끝났다.
     * `전화` 는 이름표이자 오른쪽 단추이기도 해서, 값(번호) 다음에 다시 `전화` 가 오면 거기서 멈춘다.
     */
    private val SECTION_LABELS = setOf(
        "상황실", "발주사 이용개시번호", "발주사", "요금", "서명", "입금액", "고객",
        "메모", "적요", "전화", "전화2", "출발지", "도착지", "경유지", "고객ID", "오더번호"
    )

    /**
     * **단추 글자** — 절대 지명으로 읽지 않는다 (사용자 캡처의 빨간 동그라미).
     * `출발지 도착(19분 46초)`·`출발지 도착 연기`·`출발지 지도`·`완료 처리`·`배차 취소`·`특이사항입력`·`경로 안내`.
     */
    private val BUTTON_WORDS = listOf(
        "출발지 도착", "도착 연기", "도착연기", "운행시작연기", "운행 시작 연기",
        "출발지 지도", "완료 처리", "완료처리", "배차 취소", "배차취소",
        "특이사항입력", "특이사항 입력", "경로 안내", "경로안내", "갱신", "닫기", "전화 걸기"
    )

    private fun isButtonLine(text: String): Boolean = BUTTON_WORDS.any { text.contains(it) }

    /** 줄 하나를 화면 글자로 다듬는다 — 중복 공백·줄바꿈만 정리 */
    private fun norm(text: String): String = text
        .replace('\u00A0', ' ')
        .replace("\u200B", "")
        .replace(Regex("""\s+"""), " ")
        .trim()

    /**
     * 이 화면이 로지 `상세배차정보`·`상세완료정보` 인지.
     *
     * 제목을 못 읽은 창(스크롤로 제목이 잘린 경우)은 **칸 이름 조합**으로 알아본다.
     * 이 화면은 길어서 위·아래로 나뉘어 읽히므로, **반쪽만 보이는 화면도** 로지 상세로 알아보아야
     * [LogiDetailHold] 가 두 반쪽을 이어 붙일 수 있다 (v1.1.50):
     *
     * - **상단만** — `발주사 이용개시번호`(또는 두 줄로 접힌 `이용개시번호`)와 `요금` 칸
     *   (`92201484897`·`요금 0원`만 보이고 `출발지`·`도착지`는 아직 화면 밖)
     * - **하단만** — `출발지`·`도착지` 칸과 로지 상세에만 있는 `오더번호` 또는 `고객ID`
     *   (다른 앱에는 이 조합이 없다 — 콜마너는 `지사명`·`고객명`·`운행번호`·`적요`)
     * - 예전 규칙 — `오더번호` + `출발지` + `도착지` + (`고객ID`·`입금액`·`상황실`·`발주사 이용개시번호`)
     *
     * 실기기 2026-12-29 00:04 제보(㎠`55524`·`55526`): `상세완료정보`를 위·아래로 나눠 열었을 때
     * 상단에는 `발주사 이용개시번호 92201484897`·`요금 0원`, 하단에는 `출발지`·`도착지`·`오더번호 1355993101` 이
     * 보였다. 제목이 잘린 화면에서도 두 반쪽이 버려지지 않아야 오더 번호를 놓치지 않는다.
     */
    fun isDetailScreen(texts: List<String>): Boolean {
        val lines = texts.map { norm(it) }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return false
        if (lines.any { it == TITLE_DISPATCH || it == TITLE_COMPLETE }) return true
        val labels = lines.toHashSet()
        // ① 상단만 — 로지 상세에만 있는 `발주사 이용개시번호` 칸과 `요금` 칸
        val hasLaunch = "발주사 이용개시번호" in labels || "이용개시번호" in labels ||
            lines.any { LAUNCH_INLINE.containsMatchIn(it) }
        val hasFareLabel = "요금" in labels || lines.any { it.startsWith("요금") && it.length > 2 }
        if (hasLaunch && hasFareLabel) return true
        // ② 하단만 — `출발지`·`도착지` 칸과 로지 상세에만 있는 `오더번호`(또는 `고객ID`+`차량번호`)
        if ("출발지" in labels && "도착지" in labels &&
            ("오더번호" in labels || ("고객ID" in labels && "차량번호" in labels))
        ) return true
        // ③ 예전 규칙 — 오더번호 + 출발지 + 도착지 + 로지 상세에만 있는 칸 하나
        if ("오더번호" !in labels || "출발지" !in labels || "도착지" !in labels) return false
        return labels.any { it == "고객ID" || it == "입금액" || it == "상황실" || it == "발주사 이용개시번호" }
    }

    /**
     * **칸 이름표가 없이 `구간 + 요금` 만 적힌 상세 화면**을 위한 줄 — 지명 후보가 될 수 없는 칸(메모·적요·고객·
     * 상황실·전화·단추·제목)을 덜어 내고, **구간 줄·금액 줄·상태 낱말**만 남긴다 (v1.1.15).
     *
     * 실기기 `51655`(로지D3 `상세배차정보`)는 `석촌동 → 안산원시동` 화살표와 `65,000원` 만 있고
     * `출발지`·`도착지` 칸이 없다. 이런 화면은 칸이 없으니 예전 규칙으로 읽되, 메모·적요가 지명으로 새지 않게 한다.
     */
    fun fallbackLines(texts: List<String>): List<String> = texts.map { norm(it) }
        .filter { it.isNotEmpty() }
        .filterNot { it == TITLE_DISPATCH || it == TITLE_COMPLETE }
        .filterNot { it in SECTION_LABELS }
        .filterNot { isButtonLine(it) }
        .filterNot { isMemoLine(it) }
        .filter { line ->
            ROUTE_MARK.any { line.contains(it) } ||
                AMOUNT_WON.containsMatchIn(line) ||
                STATUS_WORDS.any { line.contains(it) }
        }

    /** 메모·적요 칸에서 흘러내린 글자 — 괄호·중괄호가 섞인 사무실 메모다 (`[회사]분당정자동 …` · `{후불30K]…`) */
    private fun isMemoLine(text: String): Boolean =
        (text.startsWith("[") || text.startsWith("{") || text.startsWith("★") || text.startsWith("■")) &&
            text.length > 6

    /** 상세 화면의 구간 표시 — 화살표·물결표 */
    private val ROUTE_MARK = listOf("→", "←", "↔", "⇒", "▶", "▸", "~", "∼", "～")

    /** 이 화면이 이미 잡은 콜인지 알려 주는 낱말 */
    private val STATUS_WORDS = listOf(
        "운행 중", "운행중", "운행 시작", "운행시작", "배차완료", "배차 완료", "운행완료", "운행 완료",
        "수락", "거절"
    )

    /**
     * 화면 한 장을 칸 값으로 읽는다. `상세배차정보`·`상세완료정보` 가 아니면 `null`.
     *
     * 상단만 보이는 화면이면 [LogiDetailFields.hasRoute] 가 `false`, 하단만 보이는 화면이면
     * [LogiDetailFields.hasFare] 가 `false` 다 — 이어 붙이는 일은 [LogiDetailHold] 가 한다.
     */
    fun read(texts: List<String>): LogiDetailFields? {
        if (!isDetailScreen(texts)) return null
        val lines = texts.map { norm(it) }.filter { it.isNotEmpty() }

        val kind = when {
            lines.any { it == TITLE_COMPLETE } -> LogiDetailKind.COMPLETE
            lines.any { it == TITLE_DISPATCH } -> LogiDetailKind.DISPATCH
            // 제목을 못 읽은 창 — 운행을 마친 콜의 단추(`완료 처리`)만으로는 가르지 않는다.
            //  이어 붙이는 [LogiDetailHold] 가 앞서 읽은 상태를 지키므로 기본은 배차로 둔다
            else -> LogiDetailKind.DISPATCH
        }

        val paymentTexts = ArrayList<String>()
        // `발주사`·`상황실` 칸 — `굿서비스 굿서비스` · `07089490500`
        //  사용자(2026-12-14): `"굿서비스는 현금없으면 무조건후불이좋겠다"` — 발주사가 굿서비스인 콜은
        //  현금 표시가 없으면 후불로 본다 ([CallScreenParser.logiDetailCall]). 그래서 이 칸도 결제 판정 글자에 넣는다
        paymentTexts.addAll(valueLines(lines, "상황실", 2))
        // `고객` 칸 — `법인` · `법인명:…` (법인 콜은 후불, v1.0.58)
        paymentTexts.addAll(valueLines(lines, "고객", 3))
        // `메모` 칸 — `[회사]…` · `[자택]남양주별내동.남광하우스토리 ■법인후불/` · `[차량]…`
        paymentTexts.addAll(valueLines(lines, "메모", 8))
        // `적요` 칸 — `[굿서비스 … 21:11] 고객1.0/ …` · `(후불65,000/업체수동입금)자택: …`
        paymentTexts.addAll(valueLines(lines, "적요", 8))

        val fare = fareOf(lines)
        val route = routeAfter(lines, "출발지")
        return LogiDetailFields(
            kind = kind,
            amount = fare ?: 0,
            fareRead = fare != null,
            deposit = amountOf(lines, "입금액"),
            fromPlace = route.place,
            viaPlace = route.via,
            toPlace = placeAfter(lines, "도착지"),
            orderNo = numberAfter(lines, "오더번호"),
            clientOrderNo = launchNumberAfter(lines),
            customerId = numberAfter(lines, "고객ID"),
            paymentTexts = paymentTexts.filter { it.isNotBlank() }.distinct(),
            rawLines = lines.take(60)
        )
    }

    /**
     * `label` 칸의 값 줄들 — 이름표 바로 다음부터, 다음 칸 이름표나 단추가 나오기 전까지.
     * 한 칸에 여러 줄이 오는 곳이 있다: `출발지` 는 `분당정자동.SKU타워` + `상세:경기 성남시 …`,
     * `도착지` 는 `경기 남양주시` + `별내동)남양주별내동.남광하우스토리`.
     */
    private fun valueLines(lines: List<String>, label: String, max: Int): List<String> {
        val start = lines.indexOfFirst { it == label }
        if (start < 0) return emptyList()
        val out = ArrayList<String>()
        var i = start + 1
        while (i < lines.size && out.size < max) {
            val line = lines[i]
            if (line in SECTION_LABELS) break
            if (isButtonLine(line)) break
            out.add(line)
            i++
        }
        return out
    }

    /**
     * `출발지`·`도착지` 칸 값 고르기 — **장부에 넣을 이름(동·읍·면·리)이 제대로 나오는 줄**을 쓴다.
     *
     * 이 칸은 두 줄로 오는 일이 많고, 첫 줄이 늘 좋은 이름은 아니다:
     * - `도착지`: `경기 남양주시`(시·도만) + `별내동)남양주별내동.남광하우스토리`(동) → 둘째 줄
     * - `출발지`: `분당정자역환승주차장`(건물만, 줄이면 `분당`) + `상세:경기 성남시 분당구 정자동 26-0`(동) → 둘째 줄
     *   (실기기 `52864` — 사용자는 `정자동` 으로 기록되기를 바랐다)
     *
     * `상세:` 접두어는 값에서 떼고 본다. 어떤 줄도 동 이름을 못 내면 첫 장소 꼴 줄을 쓴다.
     */
    private fun placeAfter(lines: List<String>, label: String): String {
        val values = placeValues(lines, label, 3)
        if (values.isEmpty()) return ""
        return pickPlaceValue(values)
    }

    /** 칸 값 줄을 장소 후보로 다듬는다 — `상세:` 떼기, `경유/` 뿐인 줄 빼기 (v1.1.41) */
    private fun placeValues(lines: List<String>, label: String, max: Int): List<String> =
        valueLines(lines, label, max)
            .map { stripAddressDetail(it) }
            .filter { it.isNotEmpty() && !isViaOnlyLine(it) }

    /**
     * 값 줄 하나에서 장소 부분만 남긴다 (v1.1.41):
     * - 앞 `상세:` 떼기 — `상세:경기 성남시…` → `경기 성남시…`
     * - 줄 안에 `상세:` 가 이어 붙어 오면 그 앞까지만 — `경유/ 정자동…>이매동106-6> 상세:경기…`
     * - 장소 앞 `경유/`·`경유/경유/`·`경유1:` 머리표 떼기
     */
    private fun stripAddressDetail(raw: String): String {
        var value = raw.trim()
        value = value.removePrefix("상세:").removePrefix("상세 :").removePrefix("상세").trim()
        val detailAt = value.indexOf("상세:")
        if (detailAt > 0) value = value.substring(0, detailAt).trim()
        value = PlaceNormalizer.stripViaSlashPrefix(value)
        value = PlaceNormalizer.stripViaLabelPrefix(value)
        return value.trim()
    }

    /** 값이 경유 표시뿐인 줄 — `경유/` · `경유` · `경유지` (v1.1.41) */
    private fun isViaOnlyLine(text: String): Boolean =
        VIA_ONLY.matches(text.trim())

    private val VIA_ONLY = Regex("""^\s*경유지?\s*\d*\s*/?\s*$""")

    /**
     * `출발지` 칸을 출발지와 경유지들로 나눈다 (v1.1.41).
     *
     * 로지 `상세배차정보` 출발지 칸은 경유콜에서 `경유/` 머리표와 `>` 로 이은 구간을 함께 그린다:
     * `경유/` / `정자동백궁프라자1차지하1층>이매동106-6>`. 첫 구간이 출발지, 나머지가 경유지다.
     * `>` 가 없으면 지금까지처럼 [pickPlaceValue] 로 고르고, `경유지` 칸이 따로 있으면 그 값을 쓴다.
     */
    private fun routeAfter(lines: List<String>, label: String): PlaceVia {
        val values = placeValues(lines, label, 4)
        val chainLine = values.firstOrNull { chainSegments(it).size >= 2 }
        if (chainLine != null) {
            val segments = chainSegments(chainLine)
            val place = segments.first()
            val vias = segments.drop(1).filter { it != place }.distinct()
            return PlaceVia(place, vias.joinToString(" · "))
        }
        val place = if (values.isEmpty()) "" else pickPlaceValue(values)
        val via = placeValues(lines, "경유지", 2).firstOrNull { looksLikePlace(it) }.orEmpty()
        return PlaceVia(place, via)
    }

    /** `>` 로 이어진 구간을 끊는다 — `정자동백궁프라자1차지하1층>이매동106-6>` → [정자동…, 이매동106-6] (v1.1.41) */
    private fun chainSegments(text: String): List<String> =
        text.split('>').map { it.trim().trim(',', '·', '-', ' ') }.filter { it.isNotEmpty() && looksLikePlace(it) }

    private data class PlaceVia(val place: String, val via: String)

    /** 장소 후보 줄들에서 동·역·건물 이름이 나오는 줄을 고른다 */
    private fun pickPlaceValue(values: List<String>): String {
        // ① 줄여서 동·읍·면·리(또는 역·건물 이름)가 나오는 줄
        values.firstOrNull { AREA_NAME.matches(PlaceNormalizer.shortArea(it)) ||
            LANDMARK_NAME.matches(PlaceNormalizer.shortArea(it)) }?.let { return it }
        // ② 동 이름만 읽히는 줄
        values.firstOrNull { PlaceNormalizer.dongOf(it).isNotEmpty() }?.let { return it }
        // ③ 그래도 없으면 장소 꼴 첫 줄
        return values.firstOrNull { looksLikePlace(it) }.orEmpty()
    }

    /** 줄여서 동·읍·면·리 이름이 되는 글자 — `정자동`·`남사읍`·`백암면`·`박곡리` */
    private val AREA_NAME = Regex("""^[가-힣]{2,}\d*(?:동|읍|면|리)$""")

    /** 줄여서 역·건물 이름이 되는 글자 — `강남역`·`SKU타워` */
    private val LANDMARK_NAME = Regex(
        """^[가-힣]{2,}(?:역|빌딩|아파트|타워|병원|사거리|시장|학교|대학|호텔|프라자|센터|마을|단지|백화점|공항|터미널)$"""
    )

    /** 지명 꼴인지 — 글자가 있고 지명 길이이며, 칸 이름표·단추·숫자뿐인 줄이 아닌지 */
    private fun looksLikePlace(text: String): Boolean {
        val value = text.trim()
        if (value.length !in 2..40) return false
        if (value in SECTION_LABELS) return false
        if (isButtonLine(value)) return false
        if (value.none { it.isLetter() }) return false
        return true
    }

    /** `요금`·`입금액` 칸의 금액 — `55000원` · `55,000원` · `55000` */
    private fun amountOf(lines: List<String>, label: String): Int {
        valueLines(lines, label, 2).firstNotNullOfOrNull { wonOf(it) }?.let { return it }
        // `요금 55000원` 처럼 한 줄에 붙어 오는 화면
        val inline = lines.firstOrNull { it.startsWith(label) && it.length > label.length }
            ?: return 0
        return wonOf(inline) ?: 0
    }

    /**
     * **`요금` 칸의 금액 — `0원` 도 "읽은 값"으로 돌려준다** (v1.1.16).
     *
     * [amountOf] 는 `원` 앞 숫자를 `1..9,999,999` 만 받아 `0원` 을 못 읽은 것과 같이 보았다.
     * 입금액에는 0 이 뜻이 없지만 **요금에는 0원이 실제 값**이다(법인 후불·월정액).
     * 그래서 요금만 따로 읽어, `요금` 칸이 화면에 없으면 `null`, **`요금 0원` 이면 `0`** 을 돌려준다.
     */
    private fun fareOf(lines: List<String>): Int? {
        valueLines(lines, "요금", 2).firstNotNullOfOrNull { fareWonOf(it) }?.let { return it }
        // `요금 0원`·`요금0` 처럼 이름표와 값이 한 줄에 붙어 오는 화면
        val inline = lines.firstOrNull { it.startsWith("요금") && it.length > "요금".length }
            ?: return null
        return fareWonOf(inline)
    }

    /** 요금 한 줄 — `0원` → 0, `55000원` → 55000, `0` → 0. 그 밖의 글자는 읽지 않는다 */
    private fun fareWonOf(line: String): Int? {
        FARE_WON.find(line)?.let { return digitsOrZero(it.groupValues[1]) }
        // `원` 없이 숫자만 있는 칸 (법인 후불 콜의 `요금` 칸은 `0` 하나로 오기도 한다)
        if (FARE_BARE.matches(line.trim())) return digitsOrZero(line.trim())
        return null
    }

    /** 0 을 포함한 원 단위 숫자 — 요금 칸 전용 */
    private fun digitsOrZero(raw: String): Int? =
        raw.replace(",", "").replace(" ", "").toIntOrNull()?.takeIf { it in 0..9_999_999 }

    /** 한 줄에서 원 단위 금액을 꺼낸다 — `55000원` → 55000, `25-1` 같은 번지는 읽지 않는다 */
    private fun wonOf(line: String): Int? {
        val withWon = AMOUNT_WON.find(line)
        if (withWon != null) return digitsToInt(withWon.groupValues[1])
        // `원` 없이 숫자만 있는 칸 — 금액 칸이므로 그대로 읽는다 (번호·전화번호는 여기 오지 않는다)
        if (BARE_NUMBER.matches(line.trim())) return digitsToInt(line.trim())
        return null
    }

    private fun digitsToInt(raw: String): Int? =
        raw.replace(",", "").replace(" ", "").toIntOrNull()?.takeIf { it in 1..9_999_999 }

    /** `오더번호`·`고객ID` 칸의 숫자 */
    private fun numberAfter(lines: List<String>, label: String): String =
        valueLines(lines, label, 1)
            .firstOrNull()
            ?.filter { it.isDigit() }
            ?.ifBlank { "" }
            .orEmpty()

    /**
     * **`발주사 이용개시번호` 칸의 숫자** (v1.1.44) — `92201490447` 같은 긴 숫자.
     *
     * 이 칸은 이름표가 좁아 두 줄로 그려질 수 있고, 접근성 글자도 화면 모양에 따라 세 가지로 온다:
     * 1. 한 줄 이름표: `발주사 이용개시번호` / `92201490447`
     * 2. 이름표와 값이 붙은 한 줄: `발주사 이용개시번호 92201490447` · `발주사 이용개시번호: 92201490447`
     * 3. 두 줄 이름표: `발주사` / `이용개시번호` / `92201490447`
     *
     * 어느 모양이든 번호(숫자)만 돌려주고, 없으면 빈 글자다. `요금`·`상황실` 번호처럼 짧은 숫자는
     * 이 칸 이름표 바로 뒤에 오는 값에서만 읽으므로 섞이지 않는다.
     */
    private fun launchNumberAfter(lines: List<String>): String {
        // ① 한 줄 이름표 + 다음 줄 값
        numberAfter(lines, "발주사 이용개시번호").takeIf { it.length >= LAUNCH_MIN_DIGITS }?.let { return it }
        // ② 이름표와 값이 붙은 한 줄 — `발주사 이용개시번호 92201490447` · `발주사 이용개시번호: 92201490447`
        lines.firstOrNull { LAUNCH_INLINE.containsMatchIn(it) }?.let { line ->
            LAUNCH_INLINE.find(line)?.groupValues?.get(1)?.takeIf { it.length >= LAUNCH_MIN_DIGITS }?.let { return it }
        }
        // ③ 두 줄로 갈라진 이름표 — `발주사` / `이용개시번호` / `92201490447`
        val splitAt = lines.indexOfFirst { it == "발주사" }
        if (splitAt >= 0 && lines.getOrNull(splitAt + 1)?.replace(" ", "") == "이용개시번호") {
            digitsOfLine(lines.getOrNull(splitAt + 2)).takeIf { it.length >= LAUNCH_MIN_DIGITS }?.let { return it }
        }
        // ④ `이용개시번호` 만 이름표로 온 경우
        val labelAt = lines.indexOfFirst { it.replace(" ", "") == "이용개시번호" }
        if (labelAt >= 0) {
            val inline = lines[labelAt].substringAfter("이용개시번호").filter { it.isDigit() }
            if (inline.length >= LAUNCH_MIN_DIGITS) return inline
            digitsOfLine(lines.getOrNull(labelAt + 1)).takeIf { it.length >= LAUNCH_MIN_DIGITS }?.let { return it }
        }
        return ""
    }

    /** 한 줄의 숫자만 남긴다 — 번호 칸 값 전용 */
    private fun digitsOfLine(line: String?): String = line.orEmpty().filter { it.isDigit() }

    /** 발주사 이용개시번호의 최소 자릿수 — 두 자리 약어·시각은 번호가 아니다 */
    private const val LAUNCH_MIN_DIGITS = 5

    /** `발주사 이용개시번호 92201490447` · `발주사 이용개시번호: 92201490447` */
    private val LAUNCH_INLINE = Regex("""^\s*발주사\s*이용\s*개시번호\s*[:：]?\s*(\d{5,})\s*$""")

    /** `55000원` · `55,000원` */
    private val AMOUNT_WON = Regex("""(\d{1,3}(?:,\d{3})+|\d{4,7})\s*원""")

    /** `0원`·`55000원`·`55,000원` — **0 을 포함**한 요금 표기 (v1.1.16) */
    private val FARE_WON = Regex("""(\d{1,3}(?:,\d{3})+|\d{1,7})\s*원""")

    /** `원` 없이 숫자 하나로 오는 요금 칸 — `0`·`55000` */
    private val FARE_BARE = Regex("""\d{1,3}(?:,\d{3})+|\d{1,7}""")

    /** `원` 없이 숫자만 있는 칸 */
    private val BARE_NUMBER = Regex("""\d{1,3}(?:,\d{3})+|\d{4,7}""")
}

/**
 * **`상세배차정보` 상단과 하단을 이어 붙이는 기억** (v1.1.15).
 *
 * 상단(`요금`·`고객`·`메모`) → 스크롤 → 하단(`출발지`·`도착지`·`오더번호`) 은 **서로 다른 화면 읽기**다.
 * 접근성은 보이는 만큼만 넘기므로 어느 한 장은 반드시 반쪽이다. 그래서 앱별로 마지막 반쪽을 들고 있다가
 * 두 쪽이 다 모이면 [LogiDetailFields] 하나로 합쳐 돌려준다.
 *
 * - [windowMs](기본 3분) — 상·하단을 잇는 창. 이보다 오래되면 다른 콜로 본다
 *   (사용자가 상세를 열고 잠시 뒤 스크롤하는 정도는 넉넉히 덮는다).
 * - [completeKeepMs](기본 30분) — **이미 내보낸 콜**의 요금·결제 표기를 들고 있는 창.
 *   `상세완료정보` 로 넘어갔을 때 상단을 못 읽어도(요금이 비어도) 같은 콜의 금액을 채워
 *   `운행 완료` 로 올릴 수 있게 한다.
 *
 * 같은 콜인지 가르는 순서: ① `오더번호` ② `출발지`·`도착지`(동 단위) ③ 상단만 읽은 새 화면의 `요금`.
 * `메모`·`적요` 는 지명이 아니므로 이 판정에 쓰지 않는다.
 */
class LogiDetailHold(
    private val windowMs: Long = 3 * 60_000L,
    private val completeKeepMs: Long = 30 * 60_000L
) {

    private data class Held(
        val packageName: String,
        val fields: LogiDetailFields,
        val at: Long
    )

    /** 지금 이어 붙이는 중인 반쪽 */
    private var session: Held? = null

    /** 마지막으로 **온전히 내보낸** 콜 — `상세완료정보` 가 금액 없이 와도 잇는다 */
    private var completed: Held? = null

    /** 마지막으로 읽은 **상단**(요금만 있는 화면) — 새 콜의 하단이 먼저 와도 금액을 채운다 */
    private var lastTop: Held? = null

    /**
     * 이번 화면을 기억과 합쳐 온전한 콜로 돌려준다.
     *
     * @return 지명과 요금이 모두 모였으면 합쳐진 칸, 아직 반쪽이면 `null`
     */
    fun resolve(packageName: String, fields: LogiDetailFields, now: Long): LogiDetailFields? {
        expire(now)
        // 요금만 읽은 화면은 "마지막 상단"으로 남겨 둔다 — 새 콜의 하단이 먼저 읽혀도 이어 붙이기 위해
        if (fields.hasFare && !fields.hasRoute) lastTop = Held(packageName, fields, now)

        val base = session
            ?.takeIf { it.packageName == packageName && sameCall(it.fields, fields) }
            ?.fields

        var merged = when {
            base != null -> merge(base, fields)
            // 상단이 먼저 읽혀 둔 새 콜의 요금이 있으면 붙인다
            !fields.hasFare && lastTop != null && lastTop!!.packageName == packageName ->
                merge(lastTop!!.fields, fields)
            else -> fields
        }

        // `상세완료정보` 가 상단을 못 읽어 요금이 비었으면, 방금 내보낸 같은 콜의 금액을 채운다
        if (!merged.hasFare) {
            completed?.takeIf {
                it.packageName == packageName && sameRoute(it.fields, merged) && sameOrder(it.fields, merged)
            }?.let { merged = merge(it.fields, merged) }
        }

        session = Held(packageName, merged, now)
        if (!merged.hasRoute || !merged.hasFare) return null
        // 내보낸 콜의 요금은 [completed] 가 들고 있으므로 `마지막 상단` 은 비운다 —
        //  다음 콜의 하단에 앞 콜의 요금을 다시 물려주지 않게 (v1.1.15)
        lastTop = null
        completed = Held(packageName, merged, now)
        return merged
    }

    /** 화면 읽기 설정이 바뀌거나 서비스가 다시 붙을 때 — 기억을 비운다 */
    fun clear() {
        session = null
        completed = null
        lastTop = null
    }

    private fun expire(now: Long) {
        if (session != null && now - session!!.at > windowMs) session = null
        if (lastTop != null && now - lastTop!!.at > windowMs) lastTop = null
        if (completed != null && now - completed!!.at > completeKeepMs) completed = null
    }

    /** 두 화면이 **같은 콜**인지 */
    private fun sameCall(a: LogiDetailFields, b: LogiDetailFields): Boolean {
        // ⓪ `발주사 이용개시번호`(상단)가 둘 다 있으면 그것으로 가른다 (v1.1.44) —
        //   이 번호는 화면 위쪽에 늘 보이고 콜 하나에 한 번만 붙으므로 지명·요금보다 먼저 믿는다
        if (a.clientOrderNo.isNotEmpty() && b.clientOrderNo.isNotEmpty()) {
            return a.clientOrderNo == b.clientOrderNo
        }
        // ① 오더번호가 둘 다 있으면 그것으로 가른다
        if (a.orderNo.isNotEmpty() && b.orderNo.isNotEmpty()) return a.orderNo == b.orderNo
        // ② 지명이 둘 다 있으면 동 단위로 견준다 — 다르면 다른 콜
        if (a.hasRoute && b.hasRoute) return sameRoute(a, b)
        // ③ 상단만 읽은 새 화면의 요금이 다르면 다른 콜 (같은 가격 콜이면 그대로 잇는다)
        //   **v1.1.16** — `0원` 콜은 금액으로 콜을 가를 수 없다(법인 후불은 다 0원이다).
        //   두 쪽 다 0 이면 "같은 값"이 아니라 "아직 모름"이므로 새 콜로 두고, 지명·오더번호가 모이면 잇는다
        if (a.hasRoute && !b.hasRoute && a.hasFare && b.hasFare && a.amount > 0 && b.amount > 0) {
            return a.amount == b.amount
        }
        return true
    }

    /**
     * 번호가 둘 다 있으면 같아야 같은 콜 — 한쪽만 있으면 보지 않는다.
     * `발주사 이용개시번호`(v1.1.44)도 같은 규칙으로 본다.
     */
    private fun sameOrder(a: LogiDetailFields, b: LogiDetailFields): Boolean {
        if (a.clientOrderNo.isNotEmpty() && b.clientOrderNo.isNotEmpty() && a.clientOrderNo != b.clientOrderNo) {
            return false
        }
        if (a.orderNo.isEmpty() || b.orderNo.isEmpty()) return true
        return a.orderNo == b.orderNo
    }

    /** 두 칸의 지명이 같은 곳인지 — `분당정자동.SKU타워` ↔ `정자동` 도 같은 곳 */
    private fun sameRoute(a: LogiDetailFields, b: LogiDetailFields): Boolean =
        PlaceNormalizer.samePlace(a.fromPlace, b.fromPlace) &&
            PlaceNormalizer.samePlace(a.toPlace, b.toPlace)

    /** 빈 칸만 새 화면 값으로 채운다 — 먼저 읽은 요금·결제 표기를 지우지 않는다 */
    private fun merge(base: LogiDetailFields, next: LogiDetailFields): LogiDetailFields =
        LogiDetailFields(
            // 상태는 앞으로만 (배차 → 운행 완료)
            kind = if (next.kind.rank > base.kind.rank) next.kind else base.kind,
            // 요금은 **이번 화면이 실제로 읽었을 때** 새 값을 쓴다 — `요금 0원`(법인 후불)도 읽은 값이다 (v1.1.16).
            //  요금 칸이 없는 하단 화면(next.fareRead = false)은 앞서 읽은 상단의 금액·"읽음" 표시를 그대로 둔다
            amount = if (next.fareRead) next.amount else base.amount,
            fareRead = next.fareRead || base.fareRead,
            deposit = if (next.deposit > 0) next.deposit else base.deposit,
            fromPlace = next.fromPlace.ifBlank { base.fromPlace },
            viaPlace = next.viaPlace.ifBlank { base.viaPlace },
            toPlace = next.toPlace.ifBlank { base.toPlace },
            orderNo = next.orderNo.ifBlank { base.orderNo },
            clientOrderNo = next.clientOrderNo.ifBlank { base.clientOrderNo },
            customerId = next.customerId.ifBlank { base.customerId },
            paymentTexts = (base.paymentTexts + next.paymentTexts).distinct(),
            rawLines = (base.rawLines + next.rawLines).distinct().take(60)
        )
}
