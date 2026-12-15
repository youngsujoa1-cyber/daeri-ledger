package com.youngsu.daeriledger.update

import android.app.Activity
import android.util.Log
import android.view.View
import com.google.android.material.snackbar.Snackbar
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * **Google Play 인앱 업데이트** (v1.1.21).
 *
 * 사용자가 새 판을 올려 두면, 폰에서 앱을 열 때 Play 스토어의 **업데이트 창**이 그대로 뜨고
 * 확인을 누르면 뒤에서 새 판을 내려받는다. 다 받으면 아래에 `지금 재시작` 단추가 뜬다
 * (`FLEXIBLE`) — 운행 중에 앱이 갑자기 닫히지 않게 하려고 즉시 설치(`IMMEDIATE`)보다 이쪽을 쓴다.
 *
 * 플레이 스토어가 없는 환경(에뮬레이터·직접 설치한 APK·테스트)에서는 Play Core 가 예외를 던지거나
 * `UPDATE_NOT_AVAILABLE` 을 돌려준다. 그래서 모든 호출을 [runCatching] 으로 감싸 **절대 앱을 죽이지 않는다**
 * — 업데이트는 있으면 좋은 것이고, 없으면 그냥 지나간다. 로그만 남긴다.
 */
object AppUpdate {

    private const val TAG = "DaeriLedgerUpdate"

    /** `지금 재시작` 안내를 두 번 띄우지 않기 위한 표시 */
    private var promptShown = false

    /**
     * 화면이 처음 열릴 때 한 번 부른다 — 새 판이 있으면 Play 업데이트 창을 띄운다.
     *
     * @param root 안내 문구를 붙일 화면의 맨 위 뷰 (스낵바)
     */
    fun check(activity: Activity, root: View) {
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.registerListener(listener(manager, activity, root))
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    if (!task.isSuccessful) {
                        Log.d(TAG, "업데이트 정보를 못 받았어요: ${task.exception?.message}")
                        return@addOnCompleteListener
                    }
                    val info = task.result ?: return@addOnCompleteListener
                    Log.d(
                        TAG,
                        "업데이트 상태 ${info.updateAvailability()} · 설치 ${info.installStatus()}"
                    )
                    // 이미 내려받아 둔 새 판이 있으면 재시작만 권한다
                    if (info.installStatus() == InstallStatus.DOWNLOADED) {
                        askRestart(manager, root)
                        return@addOnCompleteListener
                    }
                    if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) {
                        return@addOnCompleteListener
                    }
                    val type = when {
                        info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                        info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                        else -> {
                            Log.d(TAG, "이 기기에서는 인앱 업데이트를 쓸 수 없어요")
                            return@addOnCompleteListener
                        }
                    }
                    val options = AppUpdateOptions.newBuilder(type).build()
                    manager.startUpdateFlow(info, activity, options).addOnFailureListener { e ->
                        Log.d(TAG, "업데이트 창을 열지 못했어요: ${e.message}")
                    }
                }.onFailure { Log.d(TAG, "업데이트 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "인앱 업데이트를 쓸 수 없습니다: ${it.message}") }
    }

    /**
     * 화면이 다시 보일 때 부른다 — 지난번에 받아 둔 새 판이 있으면 `지금 재시작` 단추를 다시 보여 준다.
     * (사용자가 업데이트 창을 그냥 닫았거나, 앱이 백그라운드에서 다시 열린 경우)
     */
    fun resume(activity: Activity, root: View) {
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    val info = task.result ?: return@addOnCompleteListener
                    val inProgress = info.updateAvailability() ==
                        UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
                    if (info.installStatus() == InstallStatus.DOWNLOADED ||
                        (inProgress && info.installStatus() == InstallStatus.DOWNLOADED)
                    ) {
                        askRestart(manager, root)
                    }
                }.onFailure { Log.d(TAG, "업데이트 상태 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "인앱 업데이트를 쓸 수 없습니다: ${it.message}") }
    }

    /** 내려받은 새 판을 설치하도록 `지금 재시작` 안내를 띄운다 */
    private fun askRestart(manager: AppUpdateManager, root: View) {
        if (promptShown) return
        promptShown = true
        runCatching {
            Snackbar.make(root, "새 판 준비됐어요 · 지금 재시작하면 적용됩니다", Snackbar.LENGTH_INDEFINITE)
                .setAction("지금 재시작") {
                    runCatching { manager.completeUpdate() }
                    promptShown = false
                }
                .show()
        }.onFailure { Log.d(TAG, "재시작 안내를 띄우지 못했어요: ${it.message}") }
    }

    /** 내려받기가 끝나면 바로 재시작을 권한다 (FLEXIBLE 업데이트) */
    private fun listener(manager: AppUpdateManager, activity: Activity, root: View) =
        InstallStateUpdatedListener { state ->
            runCatching {
                if (state.installStatus() == InstallStatus.DOWNLOADED) {
                    promptShown = false
                    askRestart(manager, root)
                } else if (state.installStatus() == InstallStatus.FAILED) {
                    Log.d(TAG, "업데이트 내려받기 실패: ${state.installErrorCode()}")
                } else if (state.installStatus() == InstallStatus.CANCELED) {
                    Log.d(TAG, "업데이트 내려받기를 취소했어요")
                }
            }.onFailure { Log.d(TAG, "업데이트 상태 처리 실패: ${it.message}") }
        }
}
