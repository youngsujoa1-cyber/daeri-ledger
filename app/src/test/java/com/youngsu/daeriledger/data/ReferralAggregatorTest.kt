package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **이달의 추천왕 순위 집계** (`ReferralAggregator`, v1.1.45).
 *
 *  - 1순위: 이번 달 인정 인원 수 내림차순
 *  - 2순위(동점): 그 인원 수를 먼저 달성한 순 — 마지막 인정 시각 오름차순
 *  - 같은 기기(refereeHash)는 그 달 한 번만 · 다른 달 이벤트는 빼고 · TOP 10 은 앞 10명
 */
class ReferralAggregatorTest {

    private val month = "2026-12"
    private fun e(inviter: String, referee: String, at: Long, m: String = month) =
        ReferralAggregator.Event(inviter, referee, m, at)

    private fun hash(n: Int): String = String.format("%032x", n)

    @Test
    fun `초대 코드별 인정 인원을 세서 많은 순으로 세운다`() {
        val events = listOf(
            e("AAAAAA", hash(1), 100),
            e("AAAAAA", hash(2), 200),
            e("BBBBBB", hash(3), 150),
            e("CCCCCC", hash(4), 120),
            e("CCCCCC", hash(5), 130),
            e("CCCCCC", hash(6), 140)
        )
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(listOf("CCCCCC", "AAAAAA", "BBBBBB"), ranked.map { it.code })
        assertEquals(listOf(3, 2, 1), ranked.map { it.qualifiedCount })
        assertEquals(listOf(1, 2, 3), ranked.map { it.rank })
    }

    @Test
    fun `동점이면 그 인원 수를 먼저 달성한 사람이 위다`() {
        // 둘 다 2명 — A 는 2명째를 12/03(300) 에, B 는 12/10(900) 에 채웠다 → A 가 위
        val events = listOf(
            e("AAAAAA", hash(1), 100),
            e("AAAAAA", hash(2), 300),
            e("BBBBBB", hash(3), 500),
            e("BBBBBB", hash(4), 900)
        )
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(listOf("AAAAAA", "BBBBBB"), ranked.map { it.code })
        assertEquals(listOf(300L, 900L), ranked.map { it.lastQualifiedAt })

        // 입력 순서가 뒤바뀌어도 결과가 같다
        val shuffled = ReferralAggregator.aggregate(month, events.reversed())
        assertEquals(listOf("AAAAAA", "BBBBBB"), shuffled.map { it.code })
    }

    @Test
    fun `동점에서 먼저 3명을 채운 사람이 100명보다 아래가 아니다`() {
        // B 가 더 일찍 첫 인정을 받았어도, A 가 3명을 빠르게 채웠으면 A 가 위 (인원 수 우선)
        val events = listOf(
            e("BBBBBB", hash(1), 10),
            e("AAAAAA", hash(2), 100),
            e("AAAAAA", hash(3), 110),
            e("AAAAAA", hash(4), 120)
        )
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(listOf("AAAAAA", "BBBBBB"), ranked.map { it.code })
        assertEquals(listOf(3, 1), ranked.map { it.qualifiedCount })
    }

    @Test
    fun `같은 기기 refereeHash 는 그 달 한 번만 인정한다`() {
        val sameReferee = hash(7)
        val events = listOf(
            e("AAAAAA", sameReferee, 100),
            e("AAAAAA", sameReferee, 200),   // 같은 기기의 두 번째 줄 — 무시
            e("AAAAAA", sameReferee, 300)
        )
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(1, ranked.size)
        assertEquals(1, ranked[0].qualifiedCount)
        // 가장 이른 시각(100)을 쓴다
        assertEquals(100L, ranked[0].lastQualifiedAt)
    }

    @Test
    fun `같은 refereeHash 가 두 초대 코드에 겹쳐도 한 번만 센다 — 가장 이른 줄`() {
        val shared = hash(9)
        val events = listOf(
            e("AAAAAA", shared, 500),
            e("BBBBBB", shared, 200)   // 더 이른 쪽이 이긴다
        )
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(1, ranked.size)
        assertEquals("BBBBBB", ranked[0].code)
        assertEquals(1, ranked[0].qualifiedCount)
    }

    @Test
    fun `다른 달 이벤트와 형식이 틀린 이벤트는 빼고 센다`() {
        val events = listOf(
            e("AAAAAA", hash(1), 100),
            e("AAAAAA", hash(2), 100, m = "2026-11"),   // 지난달 — 이번 달 아님
            e("AAAAAA", hash(3), 100, m = "2027-01"),   // 다음 달
            e("BAD", hash(4), 100),                     // 코드 형식 오류
            e("AAAAAA", "", 100),                       // 빈 기기 해시
            e("AAAAAA", hash(5), 0)                     // 시각 없음
        )
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(1, ranked.size)
        assertEquals(1, ranked[0].qualifiedCount)
    }

    @Test
    fun `같은 인원에 같은 시각이면 코드 오름차순으로 결정적으로 세운다`() {
        val events = listOf(
            e("ZZZZZZ", hash(1), 100),
            e("AAAAAA", hash(2), 100)
        )
        val a = ReferralAggregator.aggregate(month, events)
        val b = ReferralAggregator.aggregate(month, events.reversed())
        assertEquals(listOf("AAAAAA", "ZZZZZZ"), a.map { it.code })
        assertEquals(a.map { it.code }, b.map { it.code })
    }

    @Test
    fun `닉네임이 있으면 쓰고 없으면 기본 닉네임으로 채운다`() {
        val events = listOf(
            e("AAAAAA", hash(1), 100),
            e("BBBBBB", hash(2), 100)
        )
        val ranked = ReferralAggregator.aggregate(
            month, events,
            nicknames = mapOf("AAAAAA" to "  밤길기사  ", "BBBBBB" to "가나다라마바사아자차카타파")
        )
        assertEquals("밤길기사", ranked[0].nickname)
        // 13자(12자 초과)인 이상한 닉네임은 기본값으로
        assertEquals("기사님_BBBB", ranked[1].nickname)
    }

    @Test
    fun `TOP 10 은 앞 10명만 자르고 내 순위는 전체에서 찾는다`() {
        val events = ArrayList<ReferralAggregator.Event>()
        for (i in 1..12) {
            val validCode = validCode(i)
            // i 번째가 i명을 받게 (i가 클수록 위)
            for (j in 1..i) events.add(e(validCode, hash(i * 100 + j), 1000L + j))
        }
        val ranked = ReferralAggregator.aggregate(month, events)
        assertEquals(12, ranked.size)
        val top = ranked.take(ReferralAggregator.TOP_SIZE)
        assertEquals(10, top.size)
        assertEquals(12, top[0].qualifiedCount)
        assertEquals(3, top[9].qualifiedCount)
        // 12번째(1명)는 TOP 10 밖이지만 내 순위 찾기로는 잡힌다
        val eleventh = ranked[10]
        assertEquals(2, eleventh.qualifiedCount)
        val last = ranked[11]
        assertEquals(1, last.qualifiedCount)
        assertEquals(12, last.rank)
        assertEquals(last, ReferralAggregator.myEntry(ranked, last.code))
        assertNull(ReferralAggregator.myEntry(ranked, "NOPE22"))
    }

    private fun validCode(i: Int): String {
        val alphabet = ReferralCode.ALPHABET
        val sb = StringBuilder("K")
        var n = i
        repeat(5) {
            sb.append(alphabet[n % 32])
            n /= 32
        }
        return sb.toString()
    }

    @Test
    fun `이벤트가 없으면 빈 순위표다`() {
        assertTrue(ReferralAggregator.aggregate(month, emptyList()).isEmpty())
        assertEquals(3, ReferralAggregator.MIN_QUALIFIED_RIDES)
        assertEquals(10, ReferralAggregator.TOP_SIZE)
    }
}
