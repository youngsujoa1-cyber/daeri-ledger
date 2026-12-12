package com.youngsu.daeriledger.auto

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat

/**
 * Pro 판이 쓰는 시스템 권한 상태와 바로가기.
 *
 * - **접근성 서비스**: 콜 앱 화면을 읽으려면 필요. 앱이 대신 켤 수 없어 설정 화면으로 보낸다
 * - **다른 앱 위에 표시**: 미니 플로팅 아이콘을 띄우려면 필요
 * - **알림**: 자동 입력 알림 (Android 13+)
 * - **제한된 설정 허용**: Android 13~15 에서 APK 로 직접 설치한 앱은 접근성을 사용자가
 *   `앱 정보 → 제한된 설정 허용` 으로 풀어야 켤 수 있다
 */
object AutoPermissions {

    /**
     * 테스트에서만 쓰는 자리 — 접근성 서비스가 켜진/꺼진 상태를 그대로 흉내 낸다.
     * 배포 빌드에서는 `null` 이라 영향이 없다.
     */
    @Volatile
    var accessibilityOverrideForTest: Boolean? = null

    /** 접근성 서비스가 지금 켜져 있는지 */
    fun isAccessibilityOn(context: Context): Boolean {
        accessibilityOverrideForTest?.let { return it }
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        val services = runCatching {
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrDefault(emptyList())
        val target = "${context.packageName}/${CallCaptureService::class.java.name}"
        return services.any { info ->
            val id = info.id ?: ""
            id.equals(target, ignoreCase = true) ||
                id.startsWith("${context.packageName}/", ignoreCase = true) &&
                id.contains("CallCaptureService", ignoreCase = true)
        }
    }

    /** 다른 앱 위에 표시(오버레이) 권한 */
    fun canDrawOverlays(context: Context): Boolean =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    /** 알림을 띄울 수 있는지 */
    fun canNotify(context: Context): Boolean =
        runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)

    fun openAccessibilitySettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openOverlaySettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 앱 정보 화면 — `제한된 설정 허용` 은 여기서 연다 */
    fun openAppDetails(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openNotificationSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
