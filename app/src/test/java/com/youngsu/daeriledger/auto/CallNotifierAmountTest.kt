package com.youngsu.daeriledger.auto

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.SeenCall
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * v1.0.67 — `잡은 콜`·`떴던 콜` 알림도 떴던 콜 카드와 같은 **역산한 원금**을 보여 준다.
 *
 * 사용자 2026-12-08: `"그리고 카카오나 티맵 여기 뜰 때도 역산해서 띄워줘"`.
 * 티맵 화면의 19,200원(수수료 뗀 실수령)이 알림에서 24,000원으로 보여야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CallNotifierAmountTest {

    private fun app(): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        return context
    }

    // v1.1.33 — 티맵 현금 콜은 역산하지 않으므로, 19,200원처럼 실수령액을 찍는 티맵 콜은 후불(CARD)이다
    private fun tmapCall(amount: Int = 19_200, payment: PaymentType = PaymentType.CARD) = SeenCall(
        id = 21L,
        capturedAt = 1_000L,
        programId = "tmap",
        programLabel = "티맵 대리",
        fromPlace = "정자동",
        toPlace = "서현동",
        amount = amount,
        payment = payment,
        status = CallStatus.ASSIGNED
    )

    private fun notifications(context: Context): List<Notification> =
        shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    @Test
    fun `티맵 잡은 콜 알림은 역산한 24,000원을 보여 준다`() {
        val context = app()
        CallNotifier.notifyPending(context, tmapCall())

        val title = notifications(context)
            .mapNotNull { it.extras.getString(Notification.EXTRA_TITLE) }
            .firstOrNull { it.contains("잡은 콜") }
            ?: error("잡은 콜 알림이 떠야 해요")
        assertTrue("24,000원 이 보여야 해요: $title", title.contains("24,000"))
        assertTrue("화면 금액 19,200원 이 그대로 보이면 안 돼요: $title", !title.contains("19,200"))
    }

    @Test
    fun `카카오T 현금 콜 알림은 화면 금액 그대로 보여 준다`() {
        val context = app()
        CallNotifier.notifyPending(
            context,
            tmapCall(amount = 50_000, payment = PaymentType.CASH)
                .copy(programId = "kakao", programLabel = "카카오T 대리")
        )

        val title = notifications(context)
            .mapNotNull { it.extras.getString(Notification.EXTRA_TITLE) }
            .firstOrNull { it.contains("잡은 콜") }
            ?: error("잡은 콜 알림이 떠야 해요")
        assertTrue("50,000원 이 보여야 해요: $title", title.contains("50,000"))
        assertTrue("62,500원 으로 역산되면 안 돼요: $title", !title.contains("62,500"))
    }
}
