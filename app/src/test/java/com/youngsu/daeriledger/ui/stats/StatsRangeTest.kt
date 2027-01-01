package com.youngsu.daeriledger.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 통계 기간 계산·표시 (v1.1.55) — `올해`·`작년`·`기간 설정` 과 연도 표시를 고정한다.
 *
 * 사용자 요청: `작년` 을 누르면 `2026-01-01 ~ 2026-12-31` 을 한 번에 조회하고,
 * `기간 설정` 으로 시작일·종료일을 직접 골라 조회한다.
 */
class StatsRangeTest {

    // ------------------------------------------------------------ 이번 달·지난 달·최근 3개월

    @Test
    fun `이번 달 - 1월 1일이면 1월 1일부터 1월 31일까지`() {
        val range = resolveStatsRange(STATS_PERIOD_THIS_MONTH, LocalDate.of(2027, 1, 1))
        assertEquals(LocalDate.of(2027, 1, 1) to LocalDate.of(2027, 1, 31), range)
    }

    @Test
    fun `이번 달 - 윤년 2월은 29일까지`() {
        val range = resolveStatsRange(STATS_PERIOD_THIS_MONTH, LocalDate.of(2024, 2, 10))
        assertEquals(LocalDate.of(2024, 2, 1) to LocalDate.of(2024, 2, 29), range)
    }

    @Test
    fun `모르는 칩 값은 이번 달로 본다`() {
        val today = LocalDate.of(2027, 1, 15)
        assertEquals(
            resolveStatsRange(STATS_PERIOD_THIS_MONTH, today),
            resolveStatsRange(99, today)
        )
    }

    @Test
    fun `지난 달 - 1월이면 지난해 12월`() {
        val range = resolveStatsRange(STATS_PERIOD_LAST_MONTH, LocalDate.of(2027, 1, 15))
        assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 31), range)
    }

    @Test
    fun `지난 달 - 3월이면 2월 말까지`() {
        val range = resolveStatsRange(STATS_PERIOD_LAST_MONTH, LocalDate.of(2026, 3, 31))
        assertEquals(LocalDate.of(2026, 2, 1) to LocalDate.of(2026, 2, 28), range)
    }

    @Test
    fun `최근 3개월 - 두 달 전 1일부터 오늘까지`() {
        val range = resolveStatsRange(STATS_PERIOD_RECENT_3M, LocalDate.of(2027, 1, 15))
        assertEquals(LocalDate.of(2026, 11, 1) to LocalDate.of(2027, 1, 15), range)
    }

    // ------------------------------------------------------------ 올해·작년

    @Test
    fun `올해 - 1월 1일부터 12월 31일까지`() {
        val range = resolveStatsRange(STATS_PERIOD_THIS_YEAR, LocalDate.of(2027, 1, 1))
        assertEquals(LocalDate.of(2027, 1, 1) to LocalDate.of(2027, 12, 31), range)
    }

    @Test
    fun `작년 - 2027년 1월 1일이면 2026년 한 해 전체`() {
        val range = resolveStatsRange(STATS_PERIOD_LAST_YEAR, LocalDate.of(2027, 1, 1))
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31), range)
    }

    @Test
    fun `작년 - 올해 중간에 봐도 지난해 한 해 전체`() {
        val range = resolveStatsRange(STATS_PERIOD_LAST_YEAR, LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2025, 1, 1) to LocalDate.of(2025, 12, 31), range)
    }

    @Test
    fun `작년 - 윤년인 지난해는 366일을 모두 포함한다`() {
        val range = resolveStatsRange(STATS_PERIOD_LAST_YEAR, LocalDate.of(2025, 6, 1))
        assertEquals(LocalDate.of(2024, 1, 1) to LocalDate.of(2024, 12, 31), range)
        assertEquals(366L, ChronoUnit.DAYS.between(range.first, range.second) + 1)
    }

    // ------------------------------------------------------------ 전체

    @Test
    fun `전체 - 첫 기록이 있으면 그날부터 오늘까지`() {
        val range = resolveStatsRange(
            STATS_PERIOD_ALL,
            LocalDate.of(2027, 1, 1),
            firstDay = LocalDate.of(2022, 5, 3)
        )
        assertEquals(LocalDate.of(2022, 5, 3) to LocalDate.of(2027, 1, 1), range)
    }

    @Test
    fun `전체 - 기록이 없으면 오늘 하루만`() {
        val today = LocalDate.of(2027, 1, 1)
        val range = resolveStatsRange(STATS_PERIOD_ALL, today, firstDay = null)
        assertEquals(today to today, range)
    }

    // ------------------------------------------------------------ 기간 설정

    @Test
    fun `기간 설정 - 고른 날짜가 없으면 작년 1월 1일부터 12월 31일까지`() {
        val today = LocalDate.of(2027, 1, 1)
        val range = resolveStatsRange(STATS_PERIOD_CUSTOM, today)
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31), range)
    }

    @Test
    fun `기간 설정 - 고른 두 날짜를 그대로 쓴다`() {
        val range = resolveStatsRange(
            STATS_PERIOD_CUSTOM,
            LocalDate.of(2027, 1, 1),
            customFrom = LocalDate.of(2026, 3, 5),
            customTo = LocalDate.of(2026, 6, 20)
        )
        assertEquals(LocalDate.of(2026, 3, 5) to LocalDate.of(2026, 6, 20), range)
    }

    @Test
    fun `기간 설정 - 시작일이 종료일보다 뒤면 자동으로 바꿔 준다`() {
        val range = resolveStatsRange(
            STATS_PERIOD_CUSTOM,
            LocalDate.of(2027, 1, 1),
            customFrom = LocalDate.of(2026, 12, 31),
            customTo = LocalDate.of(2026, 1, 1)
        )
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31), range)
    }

    @Test
    fun `기간 설정 - 해가 걸친 두 날짜도 순서대로 유지한다`() {
        val from = LocalDate.of(2025, 11, 15)
        val to = LocalDate.of(2026, 2, 3)
        val range = resolveStatsRange(STATS_PERIOD_CUSTOM, LocalDate.of(2027, 1, 1), customFrom = from, customTo = to)
        assertEquals(from to to, range)
        // 거꾸로 넣어도 같다
        assertEquals(
            from to to,
            resolveStatsRange(STATS_PERIOD_CUSTOM, LocalDate.of(2027, 1, 1), customFrom = to, customTo = from)
        )
    }

    @Test
    fun `기간 설정 - 하루만 고르면 그 하루`() {
        val day = LocalDate.of(2026, 7, 7)
        val range = resolveStatsRange(STATS_PERIOD_CUSTOM, LocalDate.of(2027, 1, 1), customFrom = day, customTo = day)
        assertEquals(day to day, range)
    }

    @Test
    fun `기간 설정 - 두 날짜 중 하나만 있으면 기본값을 쓴다`() {
        val today = LocalDate.of(2027, 1, 1)
        val expected = LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31)
        assertEquals(expected, resolveStatsRange(STATS_PERIOD_CUSTOM, today, customFrom = LocalDate.of(2023, 4, 1)))
        assertEquals(expected, resolveStatsRange(STATS_PERIOD_CUSTOM, today, customTo = LocalDate.of(2023, 4, 1)))
    }

    // ------------------------------------------------------------ 연도 표시·문자열

    @Test
    fun `연도 표시 - 해가 다르면 보여 준다`() {
        val today = LocalDate.of(2027, 1, 15)
        val range = resolveStatsRange(STATS_PERIOD_RECENT_3M, today)
        assertTrue(statsShowsYear(STATS_PERIOD_RECENT_3M, today, range.first, range.second))
    }

    @Test
    fun `연도 표시 - 올해 작년 전체 기간 설정은 늘 보여 준다`() {
        val today = LocalDate.of(2027, 1, 15)
        val sameYearFrom = LocalDate.of(2027, 1, 1)
        val sameYearTo = LocalDate.of(2027, 1, 31)
        listOf(
            STATS_PERIOD_THIS_YEAR,
            STATS_PERIOD_LAST_YEAR,
            STATS_PERIOD_ALL,
            STATS_PERIOD_CUSTOM
        ).forEach { period ->
            assertTrue(
                "period=$period 는 연도를 보여 줘야 한다",
                statsShowsYear(period, today, sameYearFrom, sameYearTo)
            )
        }
    }

    @Test
    fun `연도 표시 - 이번 달과 같은 해 최근 3개월은 표시하지 않는다`() {
        val today = LocalDate.of(2027, 3, 15)
        val month = resolveStatsRange(STATS_PERIOD_THIS_MONTH, today)
        assertFalse(statsShowsYear(STATS_PERIOD_THIS_MONTH, today, month.first, month.second))

        val recent = resolveStatsRange(STATS_PERIOD_RECENT_3M, today)
        assertFalse(statsShowsYear(STATS_PERIOD_RECENT_3M, today, recent.first, recent.second))
    }

    @Test
    fun `연도 표시 - 1월에 보는 지난 달은 지난해 12월이라 연도를 보여 준다`() {
        val today = LocalDate.of(2027, 1, 15)
        val lastMonth = resolveStatsRange(STATS_PERIOD_LAST_MONTH, today)
        assertTrue(statsShowsYear(STATS_PERIOD_LAST_MONTH, today, lastMonth.first, lastMonth.second))
        assertEquals("2026.12.1 ~ 2026.12.31", formatStatsRange(lastMonth.first, lastMonth.second, true))
    }

    @Test
    fun `기간 문자열 - 연도 없이 월 나누기 일`() {
        assertEquals(
            "1/1 ~ 1/31",
            formatStatsRange(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), showYear = false)
        )
    }

    @Test
    fun `기간 문자열 - 연도와 함께 2026점1점1 물결 2026점12점31`() {
        assertEquals(
            "2026.1.1 ~ 2026.12.31",
            formatStatsRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), showYear = true)
        )
        assertEquals(
            "2025.11.1 ~ 2026.2.3",
            formatStatsRange(LocalDate.of(2025, 11, 1), LocalDate.of(2026, 2, 3), showYear = true)
        )
    }

    @Test
    fun `기간 문자열 - 0을 붙이지 않는다`() {
        assertEquals(
            "2026.9.5 ~ 2026.10.4",
            formatStatsRange(LocalDate.of(2026, 9, 5), LocalDate.of(2026, 10, 4), showYear = true)
        )
    }

    @Test
    fun `순서 바꾸기 - 앞이 뒤보다 늦으면 뒤집는다`() {
        val earlier = LocalDate.of(2026, 1, 1)
        val later = LocalDate.of(2026, 12, 31)
        assertEquals(earlier to later, orderedStatsRange(later, earlier))
        assertEquals(earlier to later, orderedStatsRange(earlier, later))
    }
}
