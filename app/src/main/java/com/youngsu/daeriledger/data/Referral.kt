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

    /** `2026-12` → `2026년 12월` */
    fun monthLabel(month: String): String {
        val parts = month.split('-')
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return month
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return month
        return "${y}년 ${m}월"
    }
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
