package com.youngsu.daeriledger.ui.stats

import java.time.LocalDate
import java.time.YearMonth

/**
 * 통계 화면 기간 계산 — 화면(`StatsScreen`)에서 떼어낸 순수 함수 (v1.1.55).
 *
 * 칩 하나를 고르면 그 칩 id(`period`)와 오늘 영업일(`today`)만으로 조회할 `(from, to)` 가 정해진다.
 * `기간 설정` 은 사용자가 고른 두 날짜(`customFrom`, `customTo`)를 쓰고, 아직 고른 적이 없으면
 * 직전 해 1/1 ~ 12/31 을 쓴다. 날짜가 거꾸로 들어오면 조용히 바꿔 준다.
 */

/** 칩 id — `이번 달` */
internal const val STATS_PERIOD_THIS_MONTH = 0

/** 칩 id — `지난 달` */
internal const val STATS_PERIOD_LAST_MONTH = 1

/** 칩 id — `최근 3개월` */
internal const val STATS_PERIOD_RECENT_3M = 2

/** 칩 id — `전체` */
internal const val STATS_PERIOD_ALL = 3

/** 칩 id — `올해` */
internal const val STATS_PERIOD_THIS_YEAR = 4

/** 칩 id — `작년` */
internal const val STATS_PERIOD_LAST_YEAR = 5

/** 칩 id — `기간 설정` (사용자 지정 시작일~종료일) */
internal const val STATS_PERIOD_CUSTOM = 6

/** 기간 설정의 기본값 — 직전 해 1월 1일 ~ 12월 31일 */
internal fun defaultStatsCustomRange(today: LocalDate): Pair<LocalDate, LocalDate> {
    val year = today.year - 1
    return LocalDate.of(year, 1, 1) to LocalDate.of(year, 12, 31)
}

/** 시작일이 종료일보다 뒤면 두 날짜를 바꿔 앞→뒤 순서로 만든다 */
internal fun orderedStatsRange(from: LocalDate, to: LocalDate): Pair<LocalDate, LocalDate> =
    if (from > to) to to from else from to to

/**
 * 통계 기간을 정한다.
 *
 * @param period 칩 id — 모르는 값이면 `이번 달` 로 본다
 * @param today 오늘 영업일 (영업일 기준시각 반영)
 * @param firstDay 전체 기간의 시작 — 첫 기록 영업일, 없으면 오늘
 * @param customFrom 기간 설정 시작일 (없으면 기본값)
 * @param customTo 기간 설정 종료일 (없으면 기본값)
 */
internal fun resolveStatsRange(
    period: Int,
    today: LocalDate,
    firstDay: LocalDate? = null,
    customFrom: LocalDate? = null,
    customTo: LocalDate? = null
): Pair<LocalDate, LocalDate> {
    val year = today.year
    return when (period) {
        STATS_PERIOD_LAST_MONTH -> {
            val last = YearMonth.from(today).minusMonths(1)
            last.atDay(1) to last.atEndOfMonth()
        }
        STATS_PERIOD_RECENT_3M -> today.minusMonths(2).withDayOfMonth(1) to today
        STATS_PERIOD_ALL -> (firstDay ?: today) to today
        STATS_PERIOD_THIS_YEAR -> LocalDate.of(year, 1, 1) to LocalDate.of(year, 12, 31)
        STATS_PERIOD_LAST_YEAR -> LocalDate.of(year - 1, 1, 1) to LocalDate.of(year - 1, 12, 31)
        STATS_PERIOD_CUSTOM ->
            if (customFrom != null && customTo != null) orderedStatsRange(customFrom, customTo)
            else defaultStatsCustomRange(today)
        else -> {
            val thisMonth = YearMonth.from(today)
            thisMonth.atDay(1) to thisMonth.atEndOfMonth()
        }
    }
}

/**
 * 기간 텍스트에 연도를 보여 줄지.
 *
 * 해가 걸쳐 있거나(`작년 12월 ~ 올해 1월`), `전체`·`올해`·`작년`·`기간 설정` 처럼 연도가 기준이 되는
 * 기간이면 보여 준다. 1월에 보는 `지난 달`(작년 12월)처럼 오늘 해와 다른 해면 역시 연도를 붙인다.
 */
internal fun statsShowsYear(period: Int, today: LocalDate, from: LocalDate, to: LocalDate): Boolean =
    from.year != to.year ||
        from.year != today.year ||
        period == STATS_PERIOD_ALL ||
        period == STATS_PERIOD_THIS_YEAR ||
        period == STATS_PERIOD_LAST_YEAR ||
        period == STATS_PERIOD_CUSTOM

/**
 * 머리말 오른쪽에 쓰는 기간 문자열.
 *
 * - 연도 없이: `1/1 ~ 1/31`
 * - 연도와 함께: `2026.1.1 ~ 2026.12.31`
 */
internal fun formatStatsRange(from: LocalDate, to: LocalDate, showYear: Boolean): String =
    if (showYear) {
        "${from.year}.${from.monthValue}.${from.dayOfMonth} ~ " +
            "${to.year}.${to.monthValue}.${to.dayOfMonth}"
    } else {
        "${from.monthValue}/${from.dayOfMonth} ~ ${to.monthValue}/${to.dayOfMonth}"
    }
