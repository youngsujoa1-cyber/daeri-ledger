package com.youngsu.daeriledger.ui

import android.app.Activity
import com.youngsu.daeriledger.auto.AutoPermissions
import com.youngsu.daeriledger.auto.CallCaptureService
import com.youngsu.daeriledger.overlay.FloatingIconService
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.settings.WatchAppsActivity
import com.youngsu.daeriledger.util.toast

/**
 * **어플 스티커 켜기/끄기** — 설정 화면과 홈(`오늘`) 화면이 **같은 규칙**을 쓴다 (v1.0.45).
 *
 * 사용자(2026-12-02): `"어플스티커 처음에장부켜면 쓰는버튼나오게해줘 매번설정가서켜려니힘드네"`.
 * 그래서 홈 화면 맨 위에 스티커 칩을 두고, 설정 화면의 `어플 스티커 시작/끄기` 단추도 이 함수를 부른다 —
 * 두 곳에서 켜고 끄는 조건·안내 문구가 어긋나지 않게.
 */
object StickerToggle {

    /** 지금 스티커가 떠 있는 상태인지 — 켬 설정 + (`다른 앱 위에 표시` 권한 또는 접근성 오버레이) */
    fun isOn(activity: Activity, settings: AppSettings): Boolean =
        settings.floatIconEnabled && canShow(activity)

    /** 스티커를 띄울 수 있는 상황인지 — 접근성 서비스가 살아 있으면 권한 없이도 접근성 오버레이로 뜬다 */
    fun canShow(activity: Activity): Boolean =
        AutoPermissions.canDrawOverlays(activity) || CallCaptureService.overlayHost() != null

    /**
     * 켜져 있으면 끄고, 꺼져 있으면 켠다.
     *
     * - 끌 때: 설정을 끄고 서비스를 내린다
     * - 켤 때: 스티커로 띄울 앱이 없으면 먼저 고르게 하고([WatchAppsActivity]),
     *   `다른 앱 위에 표시` 가 없으면 권한 화면을 연다
     *
     * @return 뒤집은 뒤의 `켜짐` 상태 (권한이 없어 아직 안 떠 있으면 false)
     */
    fun toggle(activity: Activity, settings: AppSettings, stickerCount: Int): Boolean {
        if (isOn(activity, settings)) {
            settings.floatIconEnabled = false
            FloatingIconService.stop(activity)
            activity.toast("어플 스티커를 껐어요")
            return false
        }
        if (stickerCount == 0) {
            // 고른 앱이 없으면 서비스가 띄울 창이 없어 바로 내려간다 — 먼저 고르게 한다 (v1.0.44)
            activity.toast("스티커로 띄울 앱을 먼저 골라 주세요")
            activity.startActivity(WatchAppsActivity.stickerIntent(activity))
            return false
        }
        settings.floatIconEnabled = true
        if (!canShow(activity)) {
            activity.toast("`다른 앱 위에 표시` 를 허용하면 스티커가 떠요")
            AutoPermissions.openOverlaySettings(activity)
            return false
        }
        FloatingIconService.start(activity)
        activity.toast("어플 스티커를 켰어요 · 탭하면 그 앱으로 바로 넘어가요")
        return true
    }
}
