package com.youngsu.daeriledger.ui.today

import android.view.View
import androidx.core.view.doOnLayout
import androidx.recyclerview.widget.LinearLayoutManager
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.SeenCallStore
import com.youngsu.daeriledger.databinding.ScreenTodayBinding
import com.youngsu.daeriledger.ui.MainActivity
import com.youngsu.daeriledger.ui.Screen
import com.youngsu.daeriledger.ui.StickerToggle
import com.youngsu.daeriledger.ui.dialog.ExpenseDialog
import com.youngsu.daeriledger.ui.seen.SeenCallsActivity
import com.youngsu.daeriledger.util.BizTime
import com.youngsu.daeriledger.util.color
import com.youngsu.daeriledger.util.dp
import com.youngsu.daeriledger.util.toast

/** 오늘(영업일) 요약 화면 */
class TodayScreen(private val activity: MainActivity) : Screen {

    private val binding = ScreenTodayBinding.inflate(activity.layoutInflater)
    override val view: View get() = binding.root

    private val adapter = TodayAdapter(
        onRideClick = { ride -> activity.openAddRide(rideId = ride.id) },
        onExpenseClick = { expense ->
            ExpenseDialog.show(activity, activity.repo, expense.businessDay, expense) { activity.refreshAll() }
        },
        onUnpaidClick = { activity.openUnpaid() },
        onAddExpense = { showExpenseDialog() },
        onToggleOffDay = { toggleTheOffDay() },
        onDroppedCallsClick = { activity.openSeenCalls(SeenCallsActivity.TAB_DROPPED) },
        onDrivenCallsClick = { activity.openSeenCalls(SeenCallsActivity.TAB_DRIVEN) }
    )

    init {
        binding.recyclerToday.layoutManager = LinearLayoutManager(activity)
        binding.recyclerToday.adapter = adapter
        binding.fabAddRide.setOnClickListener { activity.openAddRide() }
        // 오늘 운행 리포트 — 하루 콜을 지도 경로·표로 묶은 한 장 (v1.1.0)
        binding.reportButton.setOnClickListener {
            val day = BizTime.businessDayOfNow(activity.settings.cutoffHour)
            if (activity.repo.ridesForDay(day).isEmpty()) {
                activity.toast("아직 오늘 운행 기록이 없어요")
            } else {
                activity.openDayReport(day)
            }
        }
        // 홈 맨 위 스티커 칩 — 설정 화면과 같은 규칙으로 켜고 끈다 (v1.0.45)
        binding.stickerToggle.setOnClickListener {
            StickerToggle.toggle(activity, activity.settings, stickerCount())
            refreshStickerChip()
        }
        refreshStickerChip()
        // v1.1.24 — 폴드7 커버처럼 화면이 짧으면 `오늘 운행 0건` 아래 안내 글자가 오른쪽 아래
        //  `+ 운행 기록` 버튼과 겹쳤다. 버튼 폭 + 오른쪽 여백을 재서 안내 칸이 그만큼 비우게 한다.
        binding.fabAddRide.doOnLayout { fab ->
            val clearance = fab.width + activity.dp(18f) + activity.dp(12f)
            binding.recyclerToday.post { adapter.fabClearance = clearance }
        }
    }

    /** 스티커 칩의 글자·색 — 켜져 있으면 노란 알약, 꺼져 있으면 회색 알약 */
    private fun refreshStickerChip() {
        val on = StickerToggle.isOn(activity, activity.settings)
        binding.stickerToggle.text = if (on) "어플 스티커 켜짐" else "어플 스티커 꺼짐"
        binding.stickerToggle.setTextColor(activity.color(if (on) R.color.accent else R.color.text_secondary))
        binding.stickerToggle.setBackgroundResource(if (on) R.drawable.bg_pill_accent else R.drawable.bg_pill)
    }

    /** 스티커로 뜰 앱 수 — 새 목록으로 옮겼으면 저장값만 세고, 아니면 설치 앱을 한 번 흘어본다 */
    private fun stickerCount(): Int {
        val settings = activity.settings
        if (settings.stickerAppsMigrated) return settings.stickerApps.size
        val pm = activity.packageManager
        // v1.1.4 — QUERY_ALL_PACKAGES 를 없애서 돌아오는 목록은 매니페스트 `<queries>` 에 적은 앱뿐이다
        return runCatching {
            pm.getInstalledApplications(0).count { info ->
                info.packageName != activity.packageName &&
                    pm.getLaunchIntentForPackage(info.packageName) != null &&
                    settings.isStickerApp(info.packageName, pm.getApplicationLabel(info).toString())
            }
        }.getOrDefault(0)
    }

    override fun refresh() {
        val cutoff = activity.settings.cutoffHour
        val day = BizTime.businessDayOfNow(cutoff)
        // 목록을 한 번만 읽고 합계도 그 목록에서 계산한다
        val rides = activity.repo.ridesForDay(day)
        val expenses = activity.repo.expensesForDay(day)
        val summary = activity.repo.summaryOf(day, rides, expenses)
        val offDay = activity.repo.isOffDay(day)
        // Pro: 오늘 콜 앱 화면에서 잡힌 콜이 있으면 위쪽에 한 줄 배너로 알린다
        //  `떴던 콜`·`잡은 콜` 칸을 **따로** 센다 (v1.0.48) — 두 칸을 합치면 상한(25+10)을 넘는 35건이 보인다
        val settings = activity.settings
        val seenStore = if (settings.seenCallsEnabled) SeenCallStore(activity) else null
        val seenDropped = seenStore?.countSinceBusinessDay(cutoff, kind = SeenCallStore.Kind.DROPPED)
        val seenDriven = seenStore?.countSinceBusinessDay(cutoff, kind = SeenCallStore.Kind.DRIVEN)
        val newestDropped = if (seenStore != null && (seenDropped ?: 0) > 0) {
            seenStore.latest(SeenCallStore.Kind.DROPPED)
        } else {
            null
        }
        val newestDriven = if (seenStore != null && (seenDriven ?: 0) > 0) {
            seenStore.latest(SeenCallStore.Kind.DRIVEN)
        } else {
            null
        }
        adapter.submit(
            day, summary, rides, expenses, settings.dailyGoal, cutoff, offDay,
            seenCallDropped = seenDropped,
            seenCallDriven = seenDriven,
            seenCallDroppedNewest = newestDropped,
            seenCallDrivenNewest = newestDriven
        )
        refreshStickerChip()
    }

    /** 오늘(영업일)을 휴무로 표시하거나 해제한다 */
    private fun toggleTheOffDay() {
        val day = BizTime.businessDayOfNow(activity.settings.cutoffHour)
        val nowOff = activity.repo.toggleOffDay(day)
        activity.refreshAll()
        if (nowOff) activity.toast("오늘을 휴무로 표시했어요") else activity.toast("휴무를 해제했어요")
    }

    private fun showExpenseDialog() {
        val day = BizTime.businessDayOfNow(activity.settings.cutoffHour)
        ExpenseDialog.show(activity, activity.repo, day) { activity.refreshAll() }
    }
}
