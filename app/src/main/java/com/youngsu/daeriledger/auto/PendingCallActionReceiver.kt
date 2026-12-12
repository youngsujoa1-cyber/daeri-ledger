package com.youngsu.daeriledger.auto

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.youngsu.daeriledger.data.SeenCallStore

/**
 * `잡은 콜` 알림의 두 단추 — **장부 등록** / **취소됨 · 무시**.
 *
 * 잡았다가 취소하는 콜이 장부에 섞이지 않도록, 등록은 언제나 사용자가 누른 단추로만 일어난다.
 * 알림을 누르지 않고 지나가도 콜은 `잡은 콜 (대기)` 로 목록에 남아 있어 나중에 정할 수 있다.
 */
class PendingCallActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ENTER = "com.youngsu.daeriledger.auto.ACTION_ENTER_PENDING"
        const val ACTION_DISMISS = "com.youngsu.daeriledger.auto.ACTION_DISMISS_PENDING"
        const val EXTRA_CALL_ID = "seen_call_id"

        fun intent(context: Context, action: String, callId: Long): Intent =
            Intent(context, PendingCallActionReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_CALL_ID, callId)
            }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val callId = intent.getLongExtra(EXTRA_CALL_ID, 0L)
        if (callId <= 0L) return
        val store = SeenCallStore(context)
        val call = store.byId(callId) ?: return

        when (intent.action) {
            ACTION_ENTER -> {
                CallIntake(context).addToRide(call)
                CallNotifier.cancelPending(context, callId)
            }
            ACTION_DISMISS -> {
                CallIntake(context).dismiss(call)
                CallNotifier.cancelPending(context, callId)
            }
        }
    }
}
