package com.youngsu.daeriledger.data

/**
 * **이달의 추천왕 순위표 집계** (v1.1.45) — 순수 계산만 한다(네트워크·안드로이드 없음).
 *
 * 서버(`referral_events`)에는 초대 코드를 넣은 친구가 **운행 3건을 채운 순간** 한 줄이 생긴다.
 * 그 한 줄의 시각(`qualifiedAt`)은 서버가 붙인 문서 `createTime` 을 쓴다.
 *
 * 규칙(사용자 확정)
 *  - 기기 해시(`refereeHash`) 당 그 달 한 번만 인정 — 같은 기기의 여러 줄은 가장 이른 것만
 *  - 1순위: 이번 달 인정 인원 수 (`qualifiedCount` 내림차순)
 *  - 2순위(동점): 그 인원 수를 **먼저 달성한 순** — 마지막 인정 시각(`lastQualifiedAt`) 오름차순
 *    (예: 3명을 12/03 에 채운 사람이 12/10 에 채운 사람보다 위)
 *  - 그래도 같으면 초대 코드 오름차순(결정적)
 */
object ReferralAggregator {

    /** 친구의 추천 1명으로 인정되려면 실제 운행 기록이 이만큼 있어야 한다 */
    const val MIN_QUALIFIED_RIDES = 3

    /** 화면에 보여 주는 순위표 크기 */
    const val TOP_SIZE = 10

    data class Event(
        val inviterCode: String,
        val refereeHash: String,
        val month: String,
        val qualifiedAt: Long
    )

    data class RankEntry(
        val rank: Int,
        val code: String,
        val nickname: String,
        val qualifiedCount: Int,
        val lastQualifiedAt: Long
    )

    /**
     * 한 달([month], KST `YYYY-MM`)의 이벤트를 모아 전체 순위를 돌려준다(자르지 않는다 — 내 순위를 찾아야 하므로).
     * [nicknames] 에 없는 코드는 기본 닉네임 `기사님_XXXX` 로 채운다.
     */
    fun aggregate(
        month: String,
        events: List<Event>,
        nicknames: Map<String, String> = emptyMap()
    ): List<RankEntry> {
        // 1) 같은 기기(refereeHash)는 그 달 한 번만 — 여러 줄이면 가장 이른 것(같은 시각이면 코드가 작은 쪽)
        val earliestByReferee = HashMap<String, Event>()
        for (e in events) {
            if (e.month != month) continue
            if (!ReferralCode.isValid(e.inviterCode)) continue
            val hash = e.refereeHash.trim()
            if (hash.isEmpty() || e.qualifiedAt <= 0L) continue
            val prev = earliestByReferee[hash]
            if (prev == null || e.qualifiedAt < prev.qualifiedAt ||
                (e.qualifiedAt == prev.qualifiedAt && e.inviterCode < prev.inviterCode)
            ) {
                earliestByReferee[hash] = e.copy(refereeHash = hash)
            }
        }

        // 2) 초대 코드별 인원 수와 마지막 인정 시각(그 인원 수에 도달한 순간)
        class Tally(var count: Int = 0, var last: Long = 0L)
        val tallies = HashMap<String, Tally>()
        for (e in earliestByReferee.values) {
            val t = tallies.getOrPut(e.inviterCode) { Tally() }
            t.count++
            if (e.qualifiedAt > t.last) t.last = e.qualifiedAt
        }

        // 3) 인원 수 내림차순 → 먼저 달성한 순(오름차순) → 코드 오름차순
        return tallies.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Tally>> { it.value.count }
                    .thenBy { it.value.last }
                    .thenBy { it.key }
            )
            .mapIndexed { index, entry ->
                val code = entry.key
                val nick = nicknames[code]?.let { ReferralCode.normalizeNickname(it) }
                    ?: ReferralCode.defaultNickname(code)
                RankEntry(
                    rank = index + 1,
                    code = code,
                    nickname = nick,
                    qualifiedCount = entry.value.count,
                    lastQualifiedAt = entry.value.last
                )
            }
    }

    /** 전체 순위에서 내 코드줄 — 아직 인정 0명이면 null */
    fun myEntry(full: List<RankEntry>, myCode: String): RankEntry? =
        full.firstOrNull { it.code == myCode }
}
