package com.youngsu.daeriledger.ui.today

import android.widget.FrameLayout
import android.widget.LinearLayout
import com.youngsu.daeriledger.data.DaySummary
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.databinding.ItemSeenCallsBannerBinding
import com.youngsu.daeriledger.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 오늘 탭 위쪽 `떴던 콜 / 잡은 콜` 배너 (v1.0.50).
 *
 * 한 줄이던 배너를 가로 반반 두 칸으로 나누고, 왼쪽은 떴던 콜 탭, 오른쪽은 잡은 콜 탭으로
 * 바로 열린다. 한쪽이 0건이어도 두 칸과 누를 곳은 그대로 남아야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class TodayBannerTest {

    @Test
    fun `배너는 떴던 콜·잡은 콜을 반반으로 나누고 칸마다 그 탭으로 연다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val clicked = mutableListOf<String>()
        val adapter = TodayAdapter(
            onRideClick = {},
            onExpenseClick = {},
            onUnpaidClick = {},
            onAddExpense = {},
            onToggleOffDay = {},
            onDroppedCallsClick = { clicked.add("dropped") },
            onDrivenCallsClick = { clicked.add("driven") }
        )
        val day = LocalDate.of(2026, 12, 3)
        val dropped = SeenCall(
            capturedAt = 1L,
            programId = "kakao",
            fromPlace = "금곡동",
            toPlace = "신봉동",
            amount = 20_000
        )
        // 왼쪽 3건 · 오른쪽 0건 — 한쪽이 비어도 두 칸이 그대로 있어야 한다
        adapter.submit(
            day, DaySummary(day), emptyList(), emptyList(), 150_000, 12, false,
            seenCallDropped = 3,
            seenCallDriven = 0,
            seenCallDroppedNewest = dropped,
            seenCallDrivenNewest = null
        )

        val holder = adapter.createViewHolder(FrameLayout(activity), adapter.getItemViewType(1))
        adapter.bindViewHolder(holder, 1)
        val b = ItemSeenCallsBannerBinding.bind(holder.itemView)

        assertEquals("떴던 콜 3건", b.droppedTitle.text.toString())
        assertEquals("잡은 콜 0건", b.drivenTitle.text.toString())
        // 배너 경로도 지명마다 칸을 나눠 그린다 (v1.0.54)
        assertEquals("금곡동 → 신봉동", b.droppedRouteRow.routeLabel())
        assertEquals("아직 없어요", b.drivenRouteRow.routeLabel())

        // 가로 1:1 — 두 칸의 weight 가 같다
        val droppedParams = b.bannerDroppedCard.layoutParams as LinearLayout.LayoutParams
        val drivenParams = b.bannerDrivenCard.layoutParams as LinearLayout.LayoutParams
        assertEquals(1f, droppedParams.weight, 0.001f)
        assertEquals(1f, drivenParams.weight, 0.001f)

        b.bannerDroppedCard.performClick()
        b.bannerDrivenCard.performClick()
        assertEquals(listOf("dropped", "driven"), clicked)
    }
}
