package com.youngsu.daeriledger.auto

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.entry.AddRideActivity
import com.youngsu.daeriledger.ui.seen.SeenCallsActivity
import com.youngsu.daeriledger.util.Money

/**
 * 자동 입력·미니 아이콘 알림.
 *
 * - `자동 입력됨: 정자동 → 역삼역 (45,000원)` — 누르면 그 기록의 수정 화면이 바로 열린다
 * - 미니 아이콘을 켜 두는 동안의 조용한 상시 알림 (안드로이드가 서비스를 살려 두는 표시)
 */
object CallNotifier {

    /**
     * 자동 입력·잡은 콜 알림 채널.
     *
     * **v1.0.64 — 홈 화면 앱 아이콘의 숫자 배지를 끈다** (사용자: 실기기 캡처 `51332` — 아이콘 위 주황색 `4`).
     * 알림을 채널로 묶으면 안드로이드가 채널 단위로 배지를 세는데, 기본값이 `true` 라서 남아 있는 알림 수가
     * 아이콘 위 숫자로 보였다. 채널을 만들 때 `setShowBadge(false)` 를 주면 숫자가 뜨지 않는다.
     *
     * **채널 ID 를 `auto_entry` → `auto_entry_v2` 로 올린 이유**: 이미 만들어진 채널은 안드로이드가
     * 앱의 설정 변경(배지·중요도)을 무시한다. 그래서 같은 이름의 새 채널을 만들고 예전 채널을 지운다 —
     * 덮어 설치한 폰에서도 바로 반영되고, 알림의 소리·진동·두 단추는 그대로다.
     */
    const val CHANNEL_AUTO = "auto_entry_v2"

    /** v1.0.63 까지 쓰던 자동 입력 채널 — 배지가 켜진 채로 남아 있어 새 채널을 만들고 지운다 */
    private const val CHANNEL_AUTO_LEGACY = "auto_entry"

    /**
     * 미니 아이콘(어플 스티커) 상시 알림 채널.
     *
     * v1.0.35 — 중요도 `IMPORTANCE_MIN` 이던 예전 채널(`float_icon`)은 일부 기기에서
     * 포그라운드 알림이 "보이지 않는 알림" 으로 판정돼 `RemoteServiceException: Bad notification for
     * startForeground` 로 서비스가 죽었다(스티커가 통째로 사라짐). 중요도 `LOW` 인 새 채널로 옮겼다.
     */
    const val CHANNEL_FLOAT = "float_icon_v2"

    /** v1.0.34 까지 쓰던 채널 — 새 채널을 만들고 지운다 */
    private const val CHANNEL_FLOAT_LEGACY = "float_icon"

    /** 자동 입력 알림 id — 새 콜마다 id 를 달리해 여러 건이 겹쳐도 각각 보인다 */
    private fun autoId(rideId: Long): Int = (100_000 + (rideId % 100_000)).toInt()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (manager.getNotificationChannel(CHANNEL_AUTO) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_AUTO,
                    "자동 입력",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "배차된 콜을 운행 기록에 자동으로 넣었을 때 알려 줍니다"
                    // 알림이 남아 있어도 홈 화면 아이콘에 숫자 배지가 뜨지 않게 (v1.0.64)
                    setShowBadge(false)
                    enableVibration(false)
                }
            )
        }
        if (manager.getNotificationChannel(CHANNEL_FLOAT) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_FLOAT,
                    "미니 아이콘",
                    // MIN 은 포그라운드 알림으로 인정받지 못하는 기기가 있어 LOW 로 둔다 (소리·진동 없음)
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "다른 앱 위에 떠 있는 작은 대리장부 아이콘"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        // 예전 채널은 지운다 — 남겨 두면 알림 설정 화면에 같은 이름이 두 줄로 보이고,
        // 그 채널의 배지 설정이 그대로 살아 숫자가 계속 뜬다
        runCatching { manager.deleteNotificationChannel(CHANNEL_FLOAT_LEGACY) }
        runCatching { manager.deleteNotificationChannel(CHANNEL_AUTO_LEGACY) }
    }

    /**
     * 어플 스티커의 상시 알림 채널이 **살아 있는지** 마지막으로 확인한다.
     *
     * 사용자가 알림을 꺼 버려 중요도가 `NONE` 이 된 채널로 `startForeground` 를 부르면
     * 안드로이드가 5초 뒤 서비스를 죽인다(`Bad notification for startForeground`).
     * 그때는 채널을 지우고 다시 만들어 스티커가 살아 있게 한다.
     */
    fun ensureFloatChannelUsable(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = runCatching { manager.getNotificationChannel(CHANNEL_FLOAT) }.getOrNull()
        if (channel != null && channel.importance != NotificationManager.IMPORTANCE_NONE) return
        runCatching { manager.deleteNotificationChannel(CHANNEL_FLOAT) }
        runCatching {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_FLOAT,
                    "미니 아이콘",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "다른 앱 위에 떠 있는 작은 대리장부 아이콘"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    /**
     * 알림을 띄울 수 있는지 — Android 13+ 는 `POST_NOTIFICATIONS` 를 사용자가 허용해야 하고,
     * 앱 알림 자체가 꺼져 있으면 띄우지 않는다 (권한 확인을 여기서 한 번에 한다).
     */
    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** 자동 입력 알림 — 누르면 그 기록의 수정 화면이 열린다 */
    // canNotify() 에서 POST_NOTIFICATIONS 권한과 앱 알림 설정을 먼저 확인한다
    @SuppressLint("MissingPermission")
    fun notifyAutoEntry(context: Context, call: SeenCall, ride: Ride) {
        ensureChannels(context)
        if (!canNotify(context)) return
        val route = call.routeLabel.ifBlank { "콜" }
        val title = "자동 입력됨 · ${Money.won(ride.net)} 순수익"
        // 콜 금액도 떴던 콜과 같은 기준(카카오T 후불·티맵·핸들은 역산한 원금)으로 보여 준다 (v1.0.67)
        val shown = AppSettings.get(context).shownCallAmount(call)
        val text = "$route (${Money.won(shown)})"

        val intent = Intent(context, AddRideActivity::class.java).apply {
            putExtra(AddRideActivity.EXTRA_RIDE_ID, ride.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            context,
            autoId(ride.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_AUTO)
            .setSmallIcon(R.drawable.ic_wallet)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$route (${Money.won(shown)}) · 탭하면 고칠 수 있어요"))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

        runCatching { NotificationManagerCompat.from(context).notify(autoId(ride.id), builder.build()) }
    }

    /** 잡은 콜 (대기) 알림 id — 콜마다 따로 */
    private fun pendingId(callId: Long): Int = (200_000 + (callId % 100_000)).toInt()

    /**
     * **잡은 콜 (대기)** 알림 — 기본 `확인 후 등록` 모드에서 배차·운행 완료 화면을 읽었을 때.
     *
     * 잡았다가 취소하는 콜이 장부에 섞이지 않도록 **바로 넣지 않고**, 알림의 두 단추로 정하게 한다.
     * `[장부 등록]` 을 눌러야만 운행 기록이 되고, `[취소됨·무시]` 를 누르면 장부에 들어가지 않는다.
     */
    // canNotify() 에서 POST_NOTIFICATIONS 권한과 앱 알림 설정을 먼저 확인한다
    @SuppressLint("MissingPermission")
    fun notifyPending(context: Context, call: SeenCall) {
        ensureChannels(context)
        if (!canNotify(context)) return
        val route = call.routeLabel.ifBlank { "콜" }
        val shown = AppSettings.get(context).shownCallAmount(call)
        val price = if (shown > 0) " (${Money.won(shown)})" else ""

        val enter = PendingCallActionReceiver.intent(
            context,
            PendingCallActionReceiver.ACTION_ENTER,
            call.id
        )
        val mine = PendingIntent.getBroadcast(
            context, pendingId(call.id) * 10 + 1, enter,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissIntent = PendingCallActionReceiver.intent(
            context,
            PendingCallActionReceiver.ACTION_DISMISS,
            call.id
        )
        val dismissed = PendingIntent.getBroadcast(
            context, pendingId(call.id) * 10 + 2, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openList = Intent(context, SeenCallsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openPending = PendingIntent.getActivity(
            context, pendingId(call.id) * 10 + 3, openList,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_AUTO)
            .setSmallIcon(R.drawable.ic_wallet)
            .setContentTitle("잡은 콜 · $route$price")
            .setContentText("장부에 넣을까요? 등록을 누르기 전에는 기록되지 않아요")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$route$price\n${call.programLabel.ifBlank { "대리 앱" }} · ${call.status.label}\n" +
                        "`장부 등록` 을 눌러야 운행 기록이 됩니다. 취소된 콜은 `무시` 로 빼세요."
                )
            )
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .addAction(R.drawable.ic_check, "장부 등록", mine)
            .addAction(R.drawable.ic_close, "취소됨 · 무시", dismissed)

        runCatching { NotificationManagerCompat.from(context).notify(pendingId(call.id), builder.build()) }
    }

    /** 잡은 콜 알림을 정리한다 (등록·무시를 눌렀을 때) */
    fun cancelPending(context: Context, callId: Long) {
        runCatching { NotificationManagerCompat.from(context).cancel(pendingId(callId)) }
    }

    /** 새로 잡힌 콜만 알리는 조용한 알림 (자동 입력을 꺼 두었을 때의 목록 알림) */
    // canNotify() 에서 POST_NOTIFICATIONS 권한과 앱 알림 설정을 먼저 확인한다
    @SuppressLint("MissingPermission")
    fun notifySeenCall(context: Context, call: SeenCall) {
        ensureChannels(context)
        if (!canNotify(context)) return
        val intent = Intent(context, SeenCallsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            context,
            900,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_AUTO)
            .setSmallIcon(R.drawable.ic_clock)
            .setContentTitle("떴던 콜 · ${call.programLabel.ifBlank { "대리 앱" }}")
            .setContentText(
                call.routeLabel + AppSettings.get(context).shownCallAmount(call)
                    .let { if (it > 0) " · ${Money.won(it)}" else "" }
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

        runCatching { NotificationManagerCompat.from(context).notify(901, builder.build()) }
    }

    /** 미니 아이콘을 켜 두는 동안의 상시 알림 (IMPORTANCE_MIN — 소리·진동 없음) */
    fun buildFloatNotification(context: Context): android.app.Notification {
        ensureChannels(context)
        val intent = Intent(context, SeenCallsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            context,
            902,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_FLOAT)
            .setSmallIcon(R.drawable.ic_wallet)
            .setContentTitle("대리장부 미니 아이콘")
            .setContentText("콜 앱 화면 위에 작게 떠 있어요 · 탭하면 떴던 콜")
            .setContentIntent(pending)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    const val FLOAT_NOTIFICATION_ID = 903
}
