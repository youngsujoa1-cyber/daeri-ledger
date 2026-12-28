package com.youngsu.daeriledger.data

import com.youngsu.daeriledger.util.AppShare
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * **이달의 추천왕** — 무로그인 초대 코드 (v1.1.45).
 *
 * - 내 초대 코드: 기기 해시(`SpotCloud.deviceHash`)에서 결정적으로 만드는 6자리.
 *   `0·O·1·I` 처럼 눈으로 헷갈리는 글자는 뺀 32글자(대문자·숫자)만 쓴다 — 5비트 × 6 = 30비트.
 * - 닉네임: 최대 12자, 기본은 `기사님_XXXX`(코드 뒤 4자리).
 * - 월 기준: KST(Asia/Seoul) `YYYY-MM`.
 */
object ReferralCode {

    const val LENGTH = 6
    const val MAX_NICKNAME = 12

    /** 0·O·1·I 를 뺀 32글자 — 읽고 입력하기 쉬운 영문 대문자 + 숫자 */
    const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    /** 코드에 실제로 쓸 수 있는 6자리 — `[2-9A-HJ-NP-Z]`(0·1·I·O 제외) */
    private val PATTERN = Regex("^[2-9A-HJ-NP-Z]{6}$")

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")

    /**
     * 기기 해시에서 결정적으로 6자리 코드를 만든다 — 같은 기기면 앱을 다시 깔아도 같은 코드.
     * 해시를 한 번 더 섞어(도메인 분리) 공용 콜밭 기기 해시가 그대로 드러나지 않게 한다.
     */
    fun generate(deviceHash: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("daeri-ledger-referral|$deviceHash".toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(LENGTH)
        var acc = 0
        var bits = 0
        for (b in digest) {
            acc = (acc shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5 && sb.length < LENGTH) {
                bits -= 5
                sb.append(ALPHABET[(acc shr bits) and 0x1F])
            }
            acc = acc and ((1 shl bits) - 1)
            if (sb.length >= LENGTH) break
        }
        return sb.toString()
    }

    /** 입력값 정리 — 앞뒤 공백·가운데 공백·하이픈·밑줄을 떼고 대문자로 */
    fun normalize(raw: String): String =
        raw.trim().uppercase(Locale.ROOT).filterNot { it.isWhitespace() || it == '-' || it == '_' }

    fun isValid(code: String): Boolean = PATTERN.matches(code)

    /** 닉네임을 안 정했을 때 보여 줄 이름 — 코드 뒤 4자리 */
    fun defaultNickname(code: String): String = "기사님_" + code.takeLast(4)

    /**
     * 닉네임 정리 — 제어문자 제거, 앞뒤 공백 제거, 가운데 연속 공백은 한 칸으로.
     * 비었거나 12자를 넘으면 null (저장하지 않는다).
     */
    fun normalizeNickname(raw: String): String? {
        val cleaned = raw.filterNot { it.isISOControl() }
            .trim()
            .replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty() || cleaned.length > MAX_NICKNAME) return null
        return cleaned
    }

    /** 이 시각이 속한 달 — KST 기준 `YYYY-MM` */
    fun monthKey(millis: Long, zone: ZoneId = KST): String {
        val z = Instant.ofEpochMilli(millis).atZone(zone)
        return String.format(Locale.ROOT, "%04d-%02d", z.year, z.monthValue)
    }

    /**
     * **이벤트 기간 키** (v1.1.46) — 순위표·인정 이벤트가 쓰는 `month` 값.
     *
     * 오픈 기념 1차 이벤트는 `2026-12-01 00:00:00 KST ~ 2027-01-30 23:59:59 KST` 를
     * 하나의 기간으로 묶는다. 그래서 **2026년 12월** 기록은 자연 월(`2026-12`) 대신
     * 이벤트 키 `2027-01` 로 합산한다(Firestore 규칙 `^[0-9]{4}-[0-9]{2}$` 그대로 통과).
     * 2027년 2월부터는 다시 자연 월(`2027-02`, …) 그대로다.
     */
    fun eventPeriodKey(millis: Long, zone: ZoneId = KST): String {
        val natural = monthKey(millis, zone)
        return if (natural == ReferralEvent.DEC_2026_MONTH) ReferralEvent.KEY else natural
    }

    /** `2026-12` → `2026년 12월` */
    fun monthLabel(month: String): String {
        val parts = month.split('-')
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return month
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return month
        return "${y}년 ${m}월"
    }
}

/**
 * **오픈 기념 1차 이벤트 기간** (v1.1.46).
 *
 * - 기간: `2026-12-01 00:00:00 KST ~ 2027-01-30 23:59:59 KST` (2027년 1월 30일 토요일 밤 12시 마감)
 * - 집계 키: [KEY] `2027-01` — 2026년 12월 + 2027년 1월을 하나로 합산한다([ReferralCode.eventPeriodKey]).
 * - 마감 뒤(`2027-01-31 00:00:00 KST` 부터)에는 홈 이벤트 배너·안내 팝업을 숨긴다.
 * - 안내 팝업은 `다시 보지 않기` 를 누르기 전까지 **하루에 한 번**(KST 날짜 기준) 띄운다.
 */
object ReferralEvent {

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")

    /** Firestore `referral_events.month` 에 넣는 이벤트 키 */
    const val KEY = "2027-01"

    /** 이벤트에 합산하는 달 — 2026년 12월 */
    const val DEC_2026_MONTH = "2026-12"

    /** 2026-12-01 00:00:00 KST (= 2026-11-30 15:00:00 UTC) */
    val STARTS_AT: Long = Instant.parse("2026-11-30T15:00:00Z").toEpochMilli()

    /** 2027-01-30 23:59:59.999 KST (= 2027-01-30 14:59:59.999 UTC) — 이 순간까지 활성 */
    val ENDS_AT: Long = Instant.parse("2027-01-30T14:59:59.999Z").toEpochMilli()

    /** 화면에 쓰는 안내 문구 (모든 화면이 같은 글자를 쓴다) */
    const val PERIOD_TEXT = "이벤트 기간: ~ 2027-01-30 23:59 (밤 12시) 마감"
    const val SHORT_DEADLINE = "1/30 마감"
    const val BANNER_TEXT = "이달의 추천왕 · 1등 2만 원권 (1/30 마감)"
    const val POPUP_TITLE = "이달의 추천왕 이벤트 (오픈 기념)"
    const val POPUP_MESSAGE =
        "친구 초대하고 운행 3건 기록되면 인정! 1등 GS25/CU 2만 원권 등 총 10명 증정 (~2027년 1월 30일 24:00 마감)"
    const val POPUP_CLOSE = "닫기"
    const val POPUP_VIEW = "추천왕 보기"
    const val POPUP_HIDE_FOREVER = "다시 보지 않기"

    // ---------------------------------------------------------------- 홈 배너 2줄째 · 버튼 (v1.1.47)

    /** 홈 이벤트 배너 `순위 보기` 보조 버튼 */
    const val BANNER_SHOW_RANK = "순위 보기"

    /** 홈 이벤트 배너 `초대하기` 앰버 채움 버튼 */
    const val BANNER_INVITE = "초대하기"

    /** 아직 참여·인정 0명이거나 오프라인일 때 2줄째 문구 */
    const val BANNER_RANK_NONE = "내 순위 · 아직 없음 (순위 확인해 보세요)"

    /**
     * 홈 이벤트 배너 2줄째 — 실시간 내 순위 문구 (v1.1.47).
     *  - 인정 인원 ≥ 1명이고 순위가 있으면 `내 순위 3위 · 2명 인정`
     *  - 아직 참여·인정 0명이거나 순위가 없으면 [BANNER_RANK_NONE]
     */
    fun bannerRankText(rank: Int?, qualifiedCount: Int): String =
        if (rank != null && rank >= 1 && qualifiedCount >= 1) "내 순위 ${rank}위 · ${qualifiedCount}명 인정"
        else BANNER_RANK_NONE

    /**
     * 현재 시각 공급자 — 운영에서는 기기 시계, 테스트에서만 고정 시각을 넣는다.
     * (마감 경계는 실제 날짜에 따라 달라지므로 테스트가 벽시계에 기대지 않게 한다)
     */
    internal var clock: () -> Long = { System.currentTimeMillis() }

    fun now(): Long = clock()

    /** 이 시각이 오픈 기념 1차 이벤트 기간 안인가 — 2026-12-01 00:00:00 KST ~ 2027-01-30 23:59:59 KST */
    fun isActive(millis: Long): Boolean = millis in STARTS_AT..ENDS_AT

    /** 홈 이벤트 배너를 보여 줄지 — 마감 뒤(`2027-01-31 00:00:00 KST` 부터)에는 숨긴다 */
    fun bannerVisible(millis: Long): Boolean = isActive(millis)

    /**
     * 안내 팝업을 오늘 띄울지 (v1.1.46).
     *  - 이벤트 기간 밖(마감 뒤)이면 무조건 안 띄운다
     *  - `다시 보지 않기`([hiddenForever])를 눌렀으면 영구히 안 띄운다
     *  - 오늘(KST `YYYY-MM-DD`) 이미 닫았으면([snoozedDay]) 오늘만 건너뛴다 — 다음 날 다시 1회
     */
    fun popupDue(millis: Long, hiddenForever: Boolean, snoozedDay: String, zone: ZoneId = KST): Boolean {
        if (!isActive(millis)) return false
        if (hiddenForever) return false
        return snoozedDay != dayKey(millis, zone)
    }

    /** KST 기준 날짜 키 `YYYY-MM-DD` — 팝업 `하루 한 번` 판단에 쓴다 */
    fun dayKey(millis: Long, zone: ZoneId = KST): String {
        val d = Instant.ofEpochMilli(millis).atZone(zone)
        return String.format(Locale.ROOT, "%04d-%02d-%02d", d.year, d.monthValue, d.dayOfMonth)
    }

    /** 순위표 머리·집계 문구에 쓰는 기간 이름 — 이벤트 키면 `오픈 기념 1차 이벤트`, 그 밖은 `2027년 2월` 처럼 */
    fun shortLabel(month: String): String =
        if (month == KEY) "오픈 기념 1차 이벤트" else ReferralCode.monthLabel(month)
}

/**
 * **보상 안내** — 최대 월 49,000원 (20,000 + 10,000 + 5,000 + 7×2,000).
 *
 * 1등 GS25/CU 2만 원권(최소 10명) · 2등 1만 원권(최소 5명) · 3등 5천 원권(최소 3명) ·
 * 4~10등 메가커피 아메리카노 1잔(최소 1명). 인원이 최소 기준에 못 미치면 그 등수는 보상이 없다.
 */
object ReferralReward {

    const val NOTICE =
        "※ 친구 운행 3건 완료 시 인정 · 동점 시 해당 인원을 먼저 달성한 순 · 당첨 시 내 코드 화면 캡처로 수령"

    data class Tier(
        val rankFrom: Int,
        val rankTo: Int,
        val reward: String,
        val minQualified: Int,
        val valueWon: Int
    ) {
        val rankLabel: String get() = if (rankFrom == rankTo) "${rankFrom}등" else "${rankFrom}~${rankTo}등"
    }

    val TIERS: List<Tier> = listOf(
        Tier(1, 1, "GS25/CU 2만 원권", 10, 20_000),
        Tier(2, 2, "GS25/CU 1만 원권", 5, 10_000),
        Tier(3, 3, "GS25/CU 5천 원권", 3, 5_000),
        Tier(4, 10, "메가커피 아메리카노 1잔", 1, 2_000)
    )

    /** 한 달 최대 상금 합계 — 20,000 + 10,000 + 5,000 + 7×2,000 = 49,000원 */
    val maxMonthlyWon: Int get() = TIERS.sumOf { (it.rankTo - it.rankFrom + 1) * it.valueWon }

    /** [rank] 등 · 이번 달 인정 인원 [qualifiedCount] 명일 때 받는 보상 단계 (최소 인원 미달이면 null) */
    fun tierFor(rank: Int, qualifiedCount: Int): Tier? {
        if (rank < 1 || qualifiedCount < 1) return null
        val tier = TIERS.firstOrNull { rank in it.rankFrom..it.rankTo } ?: return null
        return if (qualifiedCount >= tier.minQualified) tier else null
    }

    fun rewardFor(rank: Int, qualifiedCount: Int): String? = tierFor(rank, qualifiedCount)?.reward
}

/**
 * 초대 코드를 받아들일 수 있는지 — 수동 입력과 설치 링크 자동 적용이 **같은 규칙**을 쓴다 (v1.1.45).
 *  - 형식 오류 / 본인 코드 / 이미 입력한 기기(평생 1회)를 차단한다.
 */
object ReferralInvite {

    const val MSG_BAD_FORMAT = "초대 코드가 올바르지 않아요 · 0·O·1·I 를 뺀 영문 대문자·숫자 6자리"
    const val MSG_SELF = "내 초대 코드는 입력할 수 없어요"
    const val MSG_ALREADY = "이미 초대 코드를 입력했어요 · 기기당 1번만 넣을 수 있어요"

    /** 받아들일 수 없으면 그 이유, 받을 수 있으면 null */
    fun rejectReason(raw: String, myCode: String, hasEntered: Boolean): String? {
        val code = ReferralCode.normalize(raw)
        return when {
            !ReferralCode.isValid(code) -> MSG_BAD_FORMAT
            // 이미 코드를 넣은 기기는 평생 1회 — 다른 코드·같은 코드 모두 더는 받지 않는다
            hasEntered -> MSG_ALREADY
            code == myCode -> MSG_SELF
            else -> null
        }
    }
}

/**
 * Play 설치 리퍼러 문자열에서 초대 코드를 꺼낸다 (v1.1.45).
 *
 * 공유 링크: `https://play.google.com/store/apps/details?id=com.youngsu.daeriledger&referrer=ref%3D4K8M9P`
 * Play 스토어가 앱에 넘겨주는 `install_referrer` 문자열은 `ref=4K8M9P`(풀린 값) 이거나
 * `ref%3D4K8M9P`(인코딩이 남은 값) 일 수 있어 둘 다 읽는다. 잘못된 값이면 null (조용히 무시).
 */
object ReferralReferrer {

    const val PARAM = "ref"

    fun parse(raw: String): String? {
        if (raw.isBlank()) return null
        findRef(raw)?.let { return it }
        // 통째로 인코딩된 값(`ref%3D4K8M9P`)이면 한 번 풀어서 다시 본다
        val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        if (decoded != raw) findRef(decoded)?.let { return it }
        return null
    }

    private fun findRef(query: String): String? {
        for (part in query.split('&')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val key = part.substring(0, idx).trim()
            if (!key.equals(PARAM, ignoreCase = true)) continue
            val value = part.substring(idx + 1)
            val decoded = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            val code = ReferralCode.normalize(decoded)
            if (ReferralCode.isValid(code)) return code
        }
        return null
    }
}

/** 초대 코드 공유 — Play 스토어 설치 링크(설치하면 코드가 자동으로 들어감) + 수동 입력용 6자리 코드 */
object ReferralShare {

    /**
     * Play 스토어 설치 링크 — 공식 `referrer` 파라미터에 `ref=<코드>` 를 URL 인코딩해 붙인다.
     * 예: `https://play.google.com/store/apps/details?id=com.youngsu.daeriledger&referrer=ref%3D4K8M9P`
     */
    fun link(code: String, packageName: String = AppShare.PACKAGE): String {
        val referrer = URLEncoder.encode("${ReferralReferrer.PARAM}=$code", "UTF-8")
        return "${AppShare.playStoreUrl(packageName)}&referrer=$referrer"
    }

    /** 공유 시트에 넣는 문구 — 링크(자동 적용)와 수동 입력용 코드를 함께 적는다 */
    fun message(code: String, packageName: String = AppShare.PACKAGE): String = buildString {
        appendLine("대리운전 수입 장부 '대리장부'")
        appendLine("콜 잡으면 콜카드가 떠서 출발지·도착지·요금이 장부에 바로 들어가요.")
        appendLine("내 초대 코드: $code")
        appendLine("링크로 설치하면 초대 코드가 자동으로 들어가요 · 앱에서 설정 → 이달의 추천왕에 직접 넣어도 돼요 (내 운행 3건을 기록하면 인정)")
        append(link(code, packageName))
    }
}
