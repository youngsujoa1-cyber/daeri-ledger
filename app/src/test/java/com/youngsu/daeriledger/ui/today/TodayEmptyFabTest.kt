package com.youngsu.daeriledger.ui.today

import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

/**
 * **오늘 탭 빈 상태 글자가 `+ 운행 기록` 버튼에 가리지 않는지** (v1.1.24).
 *
 * Galaxy Z Fold 7 커버 화면(411dp 폭) 제보: `아직 오늘 기록이 없어요` 아래 안내 문구가
 * 오른쪽 아래 `+ 운행 기록` 확장 버튼과 같은 높이에 놓여 글자 끝이 버튼에 덮였다.
 * 안내 칸은 버튼이 앉은 오른쪽 폭만큼을 비우므로, 화면 높이와 상관없이
 * **안내 칸의 글자 영역(오른쪽 여백을 뺀 끝)이 버튼의 왼쪽 끝보다 왼쪽**에 있어야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h780dp-xxhdpi")
class TodayEmptyFabTest {

    @Test
    fun `좁은 화면에서도 빈 상태 안내 글자가 운행 기록 버튼을 피한다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val today = activity.binding.contentContainer.getChildAt(0)
        assertNotNull(today)

        val width = dp(activity, 411)
        val height = dp(activity, 700)
        // 한 번 그려 FAB 폭을 재고(doOnLayout → post), 다시 그려 안내 칸 여백을 반영한다
        lay(today, width, height)
        shadowOf(Looper.getMainLooper()).idle()
        lay(today, width, height)

        val recycler = today.findViewById<RecyclerView>(R.id.recyclerToday)
        val message = emptyMessage(recycler)
        assertNotNull("빈 상태 안내 문구가 보여야 해요", message)
        val text = message!!

        val fab = today.findViewById<View>(R.id.fabAddRide)
        val item = text.parent as View

        // 글자 영역의 오른쪽 끝 (안내 칸 전체 오른쪽 - 오른쪽 여백)
        val contentRight = item.left + item.width - item.paddingRight
        assertTrue(
            "안내 칸 글자 영역 오른쪽($contentRight)이 운행 기록 버튼 왼쪽(${fab.left})보다 왼쪽이어야 해요",
            contentRight <= fab.left
        )
        assertTrue("안내 칸이 버튼 폭만큼 오른쪽을 비워야 해요", item.paddingRight >= fab.width)
        assertEquals("안내 문구는 왼쪽부터 써야 해요", item.paddingLeft, text.left)
    }

    /** 오늘 목록에서 빈 상태 안내 문구(`emptyMessage`)를 찾는다 */
    private fun emptyMessage(recycler: RecyclerView): TextView? {
        val adapter = recycler.adapter ?: return null
        for (position in 0 until adapter.itemCount) {
            val holder = recycler.findViewHolderForAdapterPosition(position) ?: continue
            val message = holder.itemView.findViewById<TextView>(R.id.emptyMessage) ?: continue
            return message
        }
        return null
    }

    private fun dp(activity: MainActivity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()

    private fun lay(view: View, width: Int, height: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
    }
}
