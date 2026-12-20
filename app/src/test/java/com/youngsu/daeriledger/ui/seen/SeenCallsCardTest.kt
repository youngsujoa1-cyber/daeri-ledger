package com.youngsu.daeriledger.ui.seen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.data.SeenCallStore
import com.youngsu.daeriledger.databinding.ItemSeenCallBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `떴던 콜` 화면의 카드 — 잡은 콜은 `장부 등록`, 등록한 콜은 `등록됨 ✓`, 그리고 `삭제`.
 * 사용자가 누를 때만 장부에 들어간다는 규칙이 화면에서도 그대로 보이는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class SeenCallsCardTest {

    private fun activity(): SeenCallsActivity =
        Robolectric.buildActivity(SeenCallsActivity::class.java).create().start().resume().get()

    private fun bind(
        activity: SeenCallsActivity,
        call: SeenCall,
        entered: MutableList<Long>,
        deleted: MutableList<Long>,
        amountOf: (SeenCall) -> Int = { it.amount }
    ): ItemSeenCallBinding {
        val adapter = SeenCallsAdapter(
            onEnter = { entered.add(it.id) },
            onDelete = { deleted.add(it.id) },
            amountOf = amountOf
        )
        adapter.submit(listOf(call))
        val parent = FrameLayout(activity)
        val holder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(holder, 0)
        return ItemSeenCallBinding.bind(holder.itemView)
    }

    @Test
    fun `잡은 콜 카드는 장부 등록 단추를 보여 준다`() {
        val activity = activity()
        val entered = mutableListOf<Long>()
        val b = bind(
            activity,
            SeenCall(
                id = 7L, capturedAt = 1_000L, programId = "kakao", programLabel = "카카오T 대리",
                fromPlace = "정자동", toPlace = "역삼역", amount = 45_000, status = CallStatus.ASSIGNED
            ),
            entered, mutableListOf()
        )
        assertEquals("장부 등록", b.enterButton.text.toString())
        b.enterButton.performClick()
        assertEquals(listOf(7L), entered)
    }

    @Test
    fun `이미 등록한 콜은 등록됨으로 보이고 다시 등록되지 않는다`() {
        val activity = activity()
        val entered = mutableListOf<Long>()
        val b = bind(
            activity,
            SeenCall(
                id = 8L, capturedAt = 1_000L, programId = "roji", programLabel = "로지D1",
                fromPlace = "정자동", toPlace = "역삼역", amount = 45_000,
                status = CallStatus.COMPLETED, autoEntered = true, rideId = 3L
            ),
            entered, mutableListOf()
        )
        assertTrue(b.enterButton.text.toString().startsWith("등록됨"))
        b.enterButton.performClick()
        assertTrue(entered.isEmpty())
        assertEquals(View.VISIBLE, b.autoBadge.visibility)
    }

    @Test
    fun `삭제 단추로 취소한 콜을 넘긴다`() {
        val activity = activity()
        val deleted = mutableListOf<Long>()
        val b = bind(
            activity,
            SeenCall(
                id = 9L, capturedAt = 1_000L, programId = "roji", programLabel = "로지분할",
                fromPlace = "수내역", toPlace = "판교역", amount = 20_000, status = CallStatus.ASSIGNED
            ),
            mutableListOf(), deleted
        )
        b.deleteButton.performClick()
        assertEquals(listOf(9L), deleted)
        // 화면에 읽어 낸 정보가 그대로 보인다 — 경로는 지명마다 칸을 나눠 그린다 (v1.0.54)
        assertEquals("수내역 → 판교역", b.routeRow.routeLabel())
        assertEquals("20,000원", b.amountText.text.toString())
        assertEquals("배차", b.statusBadge.text.toString())
    }

    // ---------------------------------------------------------------- 역산 표시 (v1.0.67)

    /** 화면에 찍힌 19,200원(티맵 실수령) 이 카드에서는 원금 24,000원으로 보인다 */
    @Test
    fun `v1_0_67 - 티맵 콜 금액은 역산한 원금으로 보여 준다`() {
        val activity = activity()
        val tmapCall = SeenCall(
            id = 11L, capturedAt = 1_000L, programId = "tmap", programLabel = "티맵 대리",
            fromPlace = "정자동", toPlace = "서현동", amount = 19_200,
            // v1.1.33 — 티맵 현금 콜은 역산하지 않으므로, 19,200원처럼 실수령액을 찍는 콜은 후불이다
            payment = com.youngsu.daeriledger.data.PaymentType.CARD,
            status = CallStatus.DROPPED
        )
        val settings = com.youngsu.daeriledger.settings.AppSettings.get(activity)
        val b = bind(activity, tmapCall, mutableListOf(), mutableListOf()) { settings.shownCallAmount(it) }
        assertEquals("24,000원", b.amountText.text.toString())
        // 저장값은 화면 그대로 — 장부 등록 때 한 번만 역산된다
        assertEquals(19_200, tmapCall.amount)
    }

    /** 콜마너분할 50,000원처럼 이미 총매출인 콜은 그대로 보인다 */
    @Test
    fun `v1_0_67 - 총매출 앱 콜 금액은 그대로 보여 준다`() {
        val activity = activity()
        val settings = com.youngsu.daeriledger.settings.AppSettings.get(activity)
        val b = bind(
            activity,
            SeenCall(
                id = 12L, capturedAt = 1_000L, programId = "colmaner", programLabel = "콜마너분할",
                fromPlace = "서현동", toPlace = "고잔동", amount = 50_000, status = CallStatus.DROPPED
            ),
            mutableListOf(), mutableListOf()
        ) { settings.shownCallAmount(it) }
        assertEquals("50,000원", b.amountText.text.toString())
    }

    // ------------------------------------------------ v1.1.19 — 콜이 떴던 순간 내 위치에서 출발지까지 거리

    @Test
    fun `v1_1_19 - 떴던 콜 카드에 내 위치에서 출발지까지 거리를 보여 준다`() {
        val activity = activity()
        val b = bind(
            activity,
            SeenCall(
                id = 21L, capturedAt = 1_000L, programId = "kakao", programLabel = "카카오T 대리",
                fromPlace = "구갈동", toPlace = "포곡읍", amount = 28_000, status = CallStatus.DROPPED,
                atLat = 37.30, atLng = 127.10, distanceM = 450
            ),
            mutableListOf(), mutableListOf()
        )
        assertEquals(View.VISIBLE, b.distanceText.visibility)
        assertEquals("· 450m", b.distanceText.text.toString())
        // 메타 줄(`카카오T 대리 · 대리`) 바로 앞에 붙는다 — 장부 등록 버튼 왼쪽 빈 공간이다
        assertEquals("카카오T 대리 · 대리", b.programText.text.toString())
    }

    @Test
    fun `v1_1_19 - 거리를 모르는 콜은 거리 칸을 숨긴다`() {
        // 예전에 모은 콜(내 위치가 없다)은 거리 없이 그대로 보인다 — 빈 칸만 남기지 않는다
        val activity = activity()
        val b = bind(
            activity,
            SeenCall(
                id = 22L, capturedAt = 1_000L, programId = "roji", programLabel = "로지D1",
                fromPlace = "정자동", toPlace = "역삼역", amount = 45_000, status = CallStatus.DROPPED
            ),
            mutableListOf(), mutableListOf()
        )
        assertEquals(View.GONE, b.distanceText.visibility)
    }

    @Test
    fun `화면이 열리면 두 탭과 건수를 보여 준다`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(com.youngsu.daeriledger.data.LedgerDb.DB_NAME)
        val store = SeenCallStore(context)
        store.insert(
            SeenCall(
                capturedAt = System.currentTimeMillis(), programId = "kakao", programLabel = "카카오T 대리",
                fromPlace = "정자동", toPlace = "역삼역", amount = 45_000, status = CallStatus.ASSIGNED
            )
        )
        store.insert(
            SeenCall(
                capturedAt = System.currentTimeMillis() - 1_000, programId = "roji", programLabel = "로지D1",
                fromPlace = "수내역", toPlace = "판교역", amount = 20_000, status = CallStatus.DROPPED
            )
        )
        val activity = activity()
        val tabs = activity.findViewById<com.google.android.material.tabs.TabLayout>(R.id.kindTabs)
        assertEquals(2, tabs.tabCount)
        assertEquals("잡은 콜 1", tabs.getTabAt(0)?.text.toString())
        assertEquals("떴던 콜 1", tabs.getTabAt(1)?.text.toString())
        val summary = activity.findViewById<TextView>(R.id.summaryText)
        assertTrue(summary.text.toString().contains("장부에 넣을 콜 1건"))
    }

    // ---------------------------------------------------------------- 빈 화면 (v1.0.34)

    /** 접근성 서비스의 켜짐/꺼짐을 흉내 낸다 (AutoPermissions 의 테스트 자리) */
    private fun setAccessibilityOn(on: Boolean) {
        com.youngsu.daeriledger.auto.AutoPermissions.accessibilityOverrideForTest = on
    }

    @org.junit.After
    fun clearAccessibilityOverride() {
        com.youngsu.daeriledger.auto.AutoPermissions.accessibilityOverrideForTest = null
    }

    @Test
    fun `접근성이 꺼져 있으면 빈 화면에 접근성 켜기 단추를 보여 준다`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(com.youngsu.daeriledger.data.LedgerDb.DB_NAME)
        setAccessibilityOn(false)
        val activity = activity()
        val button = activity.findViewById<View>(R.id.emptyAccessButton)
        assertEquals(View.VISIBLE, button.visibility)
    }

    @Test
    fun `접근성이 켜져 있으면 접근성 켜기 단추를 숨기고 안내만 남긴다`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(com.youngsu.daeriledger.data.LedgerDb.DB_NAME)
        setAccessibilityOn(true)
        val activity = activity()
        val button = activity.findViewById<View>(R.id.emptyAccessButton)
        assertEquals(View.GONE, button.visibility)
        val message = activity.findViewById<TextView>(R.id.emptyMessage)
        assertEquals("접근성 켜짐 · 콜 앱을 열면 바로 읽어요", message.text.toString())
    }
}
