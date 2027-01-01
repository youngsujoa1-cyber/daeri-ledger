package com.youngsu.daeriledger.ui.stats

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.ReferralEvent
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.ReferralStore
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.MainActivity
import com.youngsu.daeriledger.util.BizTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * 통계 화면 기간 선택 UI (v1.1.55) — 칩 7개, `올해`·`작년` 원탭 조회, `기간 설정` 창(시작일→종료일),
 * 취소 시 직전 기간 유지, 역순 날짜 스왑, 화면을 새로 만들어도 고른 기간이 남는지.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class StatsScreenPeriodTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.getSharedPreferences("stats_period", Context.MODE_PRIVATE).edit().clear().commit()
        AppSettings.get(context).accessibilityGuideShown = true
        ReferralStore(context).clearAllForTest()
        ReferralManager.invalidate()
        ReferralManager.resetBoardFetcherForTest()
        ReferralManager.boardFetcherForTest = { _, _ ->
            ReferralManager.BoardState(
                month = "",
                entries = emptyList(),
                myRank = null,
                participantCount = 0,
                error = null,
                available = false,
                fetchedAt = 0L
            )
        }
        // 추천왕 이벤트가 끝난 뒤로 시각을 고정 — 홈 배너·안내 팝업이 통계 창 테스트를 가리지 않게
        ReferralEvent.clock = { Instant.parse("2027-02-01T00:00:00Z").toEpochMilli() }
    }

    @After
    fun tearDown() {
        ReferralEvent.clock = { System.currentTimeMillis() }
        ReferralManager.resetBoardFetcherForTest()
        ShadowDialog.getLatestDialog()?.dismiss()
        ShadowDialog.reset()
    }

    private fun launch(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        ShadowDialog.reset()
        return activity
    }

    private fun today(activity: MainActivity): LocalDate =
        BizTime.businessDayOfNow(activity.settings.cutoffHour)

    private fun chip(screen: StatsScreen, label: String): Chip {
        val group = screen.view.findViewById<ChipGroup>(R.id.periodChips)
        for (i in 0 until group.childCount) {
            val chip = group.getChildAt(i) as Chip
            if (chip.text.toString() == label) return chip
        }
        throw AssertionError("칩이 없어요: $label")
    }

    private fun rangeText(screen: StatsScreen): String =
        screen.view.findViewById<TextView>(R.id.periodRangeText).text.toString()

    private fun dialogTexts(dialog: android.app.Dialog): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView) {
                v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        dialog.window?.decorView?.let { walk(it) }
        return out
    }

    private fun dialogButton(dialog: android.app.Dialog, label: String): TextView {
        val root = dialog.window?.decorView ?: throw AssertionError("창이 없어요")
        val found = ArrayList<TextView>()
        fun walk(v: View) {
            if (v is TextView && v.text?.toString() == label) found.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found.firstOrNull() ?: throw AssertionError("버튼이 없어요: $label")
    }

    /** 기간 설정 창에서 날짜 줄을 눌러 [year]-[month]-[day] 로 고른다 (month 는 1~12) */
    private fun pickDate(rangeDialog: android.app.Dialog, rowId: Int, year: Int, month: Int, day: Int) {
        rangeDialog.findViewById<View>(rowId).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val picker = ShadowDialog.getLatestDialog() as DatePickerDialog
        picker.updateDate(year, month - 1, day)
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** 지금 보이는 기간 설정 창 — onShow 리스너(확인 버튼 처리)가 돌 수 있게 메인 루퍼를 비운 뒤 돌려준다 */
    private fun shownRangeDialog(): android.app.Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
            ?: throw AssertionError("기간 설정 창이 열리지 않았어요")
    }

    @Test
    fun `칩은 이번 달부터 기간 설정까지 일곱 개가 순서대로 있다`() {
        val activity = launch()
        val screen = StatsScreen(activity)
        val group = screen.view.findViewById<ChipGroup>(R.id.periodChips)
        val labels = (0 until group.childCount).map { (group.getChildAt(it) as Chip).text.toString() }
        val tags = (0 until group.childCount).map { (group.getChildAt(it) as Chip).tag as String }

        assertEquals(
            listOf("이번 달", "지난 달", "최근 3개월", "올해", "작년", "전체", "기간 설정"),
            labels
        )
        // 기존 칩 id(이번 달 0·지난 달 1·최근 3개월 2·전체 3)는 그대로 두고 올해 4·작년 5·기간 설정 6을 더했다
        assertEquals(listOf("0", "1", "2", "4", "5", "3", "6"), tags)
        assertTrue("처음에는 이번 달이 켜져 있어야 해요", chip(screen, "이번 달").isChecked)
    }

    @Test
    fun `작년 칩을 누르면 지난해 1월 1일부터 12월 31일을 연도와 함께 보여 준다`() {
        val activity = launch()
        val lastYear = today(activity).year - 1
        val screen = StatsScreen(activity)
        screen.refresh()

        chip(screen, "작년").performClick()

        assertEquals("$lastYear.1.1 ~ $lastYear.12.31 ▾", rangeText(screen))
        assertTrue(chip(screen, "작년").isChecked)
        assertFalse("다른 칩은 꺼져야 해요", chip(screen, "이번 달").isChecked)
    }

    @Test
    fun `올해 칩은 1월 1일부터 12월 31일까지를 보여 준다`() {
        val activity = launch()
        val year = today(activity).year
        val screen = StatsScreen(activity)
        screen.refresh()

        chip(screen, "올해").performClick()

        assertEquals("$year.1.1 ~ $year.12.31 ▾", rangeText(screen))
        assertTrue(chip(screen, "올해").isChecked)
    }

    @Test
    fun `이번 달은 예전처럼 연도 없이 보여 준다`() {
        val activity = launch()
        val t = today(activity)
        val lastDay = YearMonth.from(t).lengthOfMonth()
        val screen = StatsScreen(activity)
        screen.refresh()

        assertEquals("${t.monthValue}/1 ~ ${t.monthValue}/$lastDay ▾", rangeText(screen))
        assertFalse(rangeText(screen).contains("${t.year}."))
    }

    @Test
    fun `기간 설정 칩을 누르면 시작일 종료일 창이 열리고 취소하면 직전 기간이 그대로다`() {
        val activity = launch()
        val year = today(activity).year
        val screen = StatsScreen(activity)
        screen.refresh()
        chip(screen, "올해").performClick()
        val before = rangeText(screen)
        assertEquals("$year.1.1 ~ $year.12.31 ▾", before)

        chip(screen, "기간 설정").performClick()

        val dialog = shownRangeDialog()
        assertTrue("창이 보여야 해요", dialog.isShowing)
        val texts = dialogTexts(dialog)
        assertTrue(texts.contains("기간 설정"))
        assertTrue(texts.contains("시작일"))
        assertTrue(texts.contains("종료일"))
        // 기본값은 작년 한 해
        val lastYear = year - 1
        assertTrue("기본 시작일이 작년 1월 1일이어야 해요: $texts", texts.any { it.contains("${lastYear}년 1월 1일") })
        assertTrue("기본 종료일이 작년 12월 31일이어야 해요: $texts", texts.any { it.contains("${lastYear}년 12월 31일") })

        dialogButton(dialog, "취소").performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("취소하면 보던 기간이 그대로여야 해요", before, rangeText(screen))
        assertTrue("취소하면 원래 칩이 켜져 있어야 해요", chip(screen, "올해").isChecked)
        assertFalse(chip(screen, "기간 설정").isChecked)
    }

    @Test
    fun `기간 설정 창에서 확인만 누르면 작년 한 해를 기간 설정으로 조회한다`() {
        val activity = launch()
        val lastYear = today(activity).year - 1
        val screen = StatsScreen(activity)
        screen.refresh()

        chip(screen, "기간 설정").performClick()
        val dialog = shownRangeDialog()
        dialogButton(dialog, "확인").performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("$lastYear.1.1 ~ $lastYear.12.31 ▾", rangeText(screen))
        assertTrue(chip(screen, "기간 설정").isChecked)
    }

    @Test
    fun `시작일과 종료일을 골라 조회하고 거꾸로 골라도 바꿔서 보여 준다`() {
        val activity = launch()
        val screen = StatsScreen(activity)
        screen.refresh()

        chip(screen, "기간 설정").performClick()
        val dialog = shownRangeDialog()

        // 시작일은 2025-12-20, 종료일은 그보다 이른 2025-01-05 — 자동으로 바꿔야 한다
        pickDate(dialog, R.id.rangeStartRow, 2025, 12, 20)
        pickDate(dialog, R.id.rangeEndRow, 2025, 1, 5)

        dialogButton(dialog, "확인").performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("2025.1.5 ~ 2025.12.20 ▾", rangeText(screen))
        assertTrue(chip(screen, "기간 설정").isChecked)
    }

    @Test
    fun `기간 설정으로 고른 날짜는 화면을 새로 만들어도 유지된다`() {
        val activity = launch()
        val screen = StatsScreen(activity)
        screen.refresh()
        chip(screen, "기간 설정").performClick()
        val dialog = shownRangeDialog()
        pickDate(dialog, R.id.rangeStartRow, 2026, 3, 5)
        pickDate(dialog, R.id.rangeEndRow, 2026, 6, 20)
        dialogButton(dialog, "확인").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("2026.3.5 ~ 2026.6.20 ▾", rangeText(screen))

        // 앱을 다시 켜서 통계 화면을 새로 만든 것처럼
        val again = StatsScreen(activity)
        again.refresh()
        assertEquals("2026.3.5 ~ 2026.6.20 ▾", rangeText(again))
        assertTrue(chip(again, "기간 설정").isChecked)
    }

    @Test
    fun `기간 텍스트를 눌러도 기간 설정 창이 열린다`() {
        val activity = launch()
        val screen = StatsScreen(activity)
        screen.refresh()

        screen.view.findViewById<View>(R.id.periodRangeText).performClick()

        val dialog = shownRangeDialog()
        val texts = dialogTexts(dialog)
        assertTrue(texts.contains("시작일"))
        assertTrue(texts.contains("종료일"))
        dialogButton(dialog, "취소").performClick()
    }
}
