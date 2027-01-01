package com.youngsu.daeriledger.ui.stats

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.util.BizTime
import com.youngsu.daeriledger.util.color
import java.time.LocalDate

/**
 * 통계 `기간 설정` 다이얼로그 (v1.1.55).
 *
 * `시작일` → `종료일` 순으로 각각 날짜 선택 창([DatePickerDialog])을 열어 연도·월·일을 고른다.
 * 확인을 누르면 고른 두 날짜를 그대로 넘기고(거꾸로면 부르는 쪽에서 바꿔 준다),
 * 취소·뒤로가기·바깥 터치로 닫으면 [onCancel] 만 부르고 아무것도 바꾸지 않는다.
 */
object StatsRangeDialog {

    fun show(
        activity: Activity,
        initialFrom: LocalDate,
        initialTo: LocalDate,
        onCancel: () -> Unit,
        onConfirm: (LocalDate, LocalDate) -> Unit
    ) {
        val container = LayoutInflater.from(activity).inflate(R.layout.dialog_stats_range, null)
        val startValue = container.findViewById<TextView>(R.id.rangeStartValue)
        val endValue = container.findViewById<TextView>(R.id.rangeEndValue)
        var from = initialFrom
        var to = initialTo

        fun render() {
            startValue.text = BizTime.fullDayTitle(from)
            endValue.text = BizTime.fullDayTitle(to)
        }
        render()

        fun pick(current: LocalDate, onPicked: (LocalDate) -> Unit) {
            DatePickerDialog(
                activity,
                { _, year, month, dayOfMonth -> onPicked(LocalDate.of(year, month + 1, dayOfMonth)) },
                current.year,
                current.monthValue - 1,
                current.dayOfMonth
            ).show()
        }

        container.findViewById<View>(R.id.rangeStartRow).setOnClickListener {
            pick(from) { picked ->
                from = picked
                render()
            }
        }
        container.findViewById<View>(R.id.rangeEndRow).setOnClickListener {
            pick(to) { picked ->
                to = picked
                render()
            }
        }

        var confirmed = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("기간 설정")
            .setView(container)
            .setNegativeButton("취소") { _, _ -> onCancel() }
            .setPositiveButton("확인", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(activity.color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                confirmed = true
                dialog.dismiss()
                onConfirm(from, to)
            }
        }
        dialog.setOnCancelListener {
            if (!confirmed) onCancel()
        }
        dialog.show()
    }
}
