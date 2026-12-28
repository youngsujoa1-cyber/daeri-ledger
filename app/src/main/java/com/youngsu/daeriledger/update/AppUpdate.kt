package com.youngsu.daeriledger.update

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import com.google.android.material.snackbar.Snackbar
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.youngsu.daeriledger.util.AppShare

/**
 * **Google Play 인앱 업데이트** (v1.1.21 → v1.1.48).
 *
 * 사용자가 새 판을 올려 두면, 폰에서 앱을 열 때 Google Play 의 공식 **업데이트 시트**가 뜬다.
 *
 * **v1.1.48 — 한 번 탭으로 끝내는 `IMMEDIATE` 를 먼저 쓴다.**
 * 지금까지는 `FLEXIBLE` 부터 써서 시트의 `업데이트` → 뒤에서 내려받기 → 앱이 띄우는
 * `새 판 준비됐어요 · 지금 재시작` 안내를 또 눌러야 했다. 사용자(2026-12-28):
 * `"업데이트를 두 번 눌러야 되잖아 · 바로 그렇게 하죠 · 그거를 좀 티 나게 올려주면 되잖아"`.
 * 그래서 새 판이 있으면 **우리 앱이 따로 묻지 않고** 곧바로 Play 의 `IMMEDIATE` 시트를 띄운다 —
 * 기사님이 `업데이트` 를 **한 번** 누르면 내려받기·설치·재시작을 Play 가 한 번에 마쳐 준다.
 * `IMMEDIATE` 가 막힌 기기에서만 종전 `FLEXIBLE`(내려받은 뒤 `지금 재시작`)로 물러난다.
 *
 * - 시트를 닫아 취소해도(`RESULT_CANCELED`) 앱을 막거나 다시 띄우지 않는다 — 하단 탭 바 위에
 *   한 줄 안내(`새 버전이 나왔어요 · 한 번 누르면 바로 업데이트돼요` + `업데이트`)를 **세션에 한 번만**
 *   띄워 다시 해 볼 길만 남긴다.
 * - 이미 시작한 즉시 업데이트가 `DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS` 로 돌아오면 그 시트를 이어 붙인다.
 * - 인앱 업데이트 자체를 쓸 수 없는 기기(유형이 모두 막힘)면 Play 스토어 링크 안내를 세션에 한 번만 띄운다.
 *
 * 플레이 스토어가 없는 환경(에뮬레이터·직접 설치한 APK·테스트)에서는 Play Core 가 예외를 던지거나
 * `UPDATE_NOT_AVAILABLE` 을 돌려준다. 그래서 모든 호출을 [runCatching] 으로 감싸 **절대 앱을 죽이지 않는다**
 * — 업데이트는 있으면 좋은 것이고, 없으면 그냥 지나간다. 로그만 남긴다.
 */
object AppUpdate {

    private const val TAG = "DaeriLedgerUpdate"

    /** `지금 재시작` 안내를 두 번 띄우지 않기 위한 표시 */
    private var promptShown = false

    /** 취소·미지원 한 줄 안내를 세션(프로세스)에 한 번만 띄우기 위한 표시 (v1.1.48) */
    private var nudgeShown = false

    /** 인앱 업데이트 흐름 — Google Play 공식 시트를 한 번 탭으로 끝내는 IMMEDIATE 를 먼저 쓴다 (v1.1.48) */
    enum class Flow { IMMEDIATE, FLEXIBLE, NONE }

    /**
     * **새 판이 있을 때 어느 인앱 업데이트 시트를 띄울지 고른다** (v1.1.48).
     *
     * 순수 함수라 단위 테스트로 규칙을 고정한다 — 우리 앱이 따로 묻는 창을 띄우지 않고
     * 곧바로 Play 의 `IMMEDIATE`(한 번 탭 → 내려받기·설치·재시작)로 가는 것이 핵심이다.
     * - 새 판이 없으면 [Flow.NONE]
     * - `IMMEDIATE` 가 허용되면 언제나 [Flow.IMMEDIATE] (`FLEXIBLE` 도 허용돼도 먼저 고른다)
     * - `IMMEDIATE` 만 막힌 기기면 [Flow.FLEXIBLE]
     * - 둘 다 막히면 [Flow.NONE] — 부르는 쪽이 Play 스토어 링크로 한 번 안내한다
     */
    fun chooseFlow(updateAvailable: Boolean, immediateAllowed: Boolean, flexibleAllowed: Boolean): Flow {
        if (!updateAvailable) return Flow.NONE
        if (immediateAllowed) return Flow.IMMEDIATE
        if (flexibleAllowed) return Flow.FLEXIBLE
        return Flow.NONE
    }

    /**
     * **이미 시작한 업데이트를 이어 붙일 때** 고르는 흐름 (v1.1.48).
     *
     * - 내려받기가 끝났으면(`downloaded`) `지금 재시작` 안내(`FLEXIBLE` · completeUpdate)
     * - `DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS`(`inProgress`)면 같은 시트를 다시 띄워 이어서 마친다 —
     *   `IMMEDIATE` 를 먼저 고른다 ([chooseFlow])
     * - 그 밖(새 판이 그냥 떠 있는 상태)면 `NONE` — 취소한 사용자를 다시 가두지 않는다
     */
    fun chooseResumeFlow(
        inProgress: Boolean,
        downloaded: Boolean,
        immediateAllowed: Boolean,
        flexibleAllowed: Boolean
    ): Flow {
        if (downloaded) return Flow.FLEXIBLE
        if (!inProgress) return Flow.NONE
        return chooseFlow(true, immediateAllowed, flexibleAllowed)
    }

    /** Play 업데이트 시트의 결과가 **사용자 취소**인지 — `Activity.RESULT_CANCELED`(0) (v1.1.48) */
    fun isCanceled(resultCode: Int): Boolean = resultCode == Activity.RESULT_CANCELED

    /** 시트를 닫은 사용자에게 세션에 한 번만 띄우는 한 줄 안내 (v1.1.48) */
    const val UPDATE_MESSAGE = "새 버전이 나왔어요 · 한 번 누르면 바로 업데이트돼요"
    const val UPDATE_ACTION = "업데이트"

    /** 인앱 업데이트 자체를 쓸 수 없는 기기에서 Play 스토어 링크로 안내하는 한 줄 (v1.1.48) */
    const val STORE_MESSAGE = "새 버전이 나왔어요 · Play 스토어에서 업데이트할 수 있어요"
    const val STORE_ACTION = "스토어 열기"

    /**
     * 화면이 처음 열릴 때 한 번 부른다 — 새 판이 있으면 **곧바로** Play 업데이트 시트를 띄운다.
     *
     * @param root 안내 문구를 붙일 화면의 맨 위 뷰 (스낵바)
     * @param anchor 안내 문구를 **그 위에** 띄울 뷰 — 하단 탭 바를 주면 탭 글자·광고 배너를
     *   가리지 않고 탭 바 바로 위에 뜬다 (v1.1.24, 폴드7 커버 화면 제보)
     */
    fun check(activity: Activity, root: View, anchor: View? = null) {
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.registerListener(listener(manager, root, anchor))
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    if (!task.isSuccessful) {
                        Log.d(TAG, "업데이트 정보를 못 받았어요: ${task.exception?.message}")
                        return@addOnCompleteListener
                    }
                    val info = task.result ?: return@addOnCompleteListener
                    Log.d(TAG, "업데이트 상태 ${info.updateAvailability()} · 설치 ${info.installStatus()}")
                    handleInfo(manager, activity, root, anchor, info, resumeOnly = false, allowNudge = true)
                }.onFailure { Log.d(TAG, "업데이트 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "인앱 업데이트를 쓸 수 없습니다: ${it.message}") }
    }

    /**
     * 화면이 다시 보일 때 부른다 — 내려받아 둔 새 판이 있으면 `지금 재시작` 단추를 다시 보여 주고,
     * **진행 중인 즉시 업데이트**(`DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS`)면 그 시트를 이어 붙인다.
     *
     * 새 판이 그냥 떠 있는 상태(`UPDATE_AVAILABLE`)에서는 아무것도 하지 않는다 — 방금 시트를 닫고 돌아온
     * 사용자를 같은 시트로 다시 가두지 않기 위해서다 (v1.1.48).
     */
    fun resume(activity: Activity, root: View, anchor: View? = null) {
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    if (!task.isSuccessful) return@addOnCompleteListener
                    val info = task.result ?: return@addOnCompleteListener
                    handleInfo(manager, activity, root, anchor, info, resumeOnly = true, allowNudge = false)
                }.onFailure { Log.d(TAG, "업데이트 상태 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "인앱 업데이트를 쓸 수 없습니다: ${it.message}") }
    }

    /**
     * 받아 온 [AppUpdateInfo] 로 할 일을 정한다 (v1.1.48).
     *
     * | 상태 | 할 일 |
     * |---|---|
     * | 내려받기 끝(`DOWNLOADED`) | `지금 재시작` 안내([askRestart]) — 종전 FLEXIBLE 2단계 |
     * | 진행 중(`DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS`) | [chooseResumeFlow] 로 시트를 이어 붙인다 (`IMMEDIATE` 우선) |
     * | 새 판 있음(`UPDATE_AVAILABLE`) · 첫 확인 | [chooseFlow] 로 **곧바로** 시트를 띄운다 (`IMMEDIATE` 우선) |
     * | 새 판 있음 · [resumeOnly] (화면 복귀) | 아무것도 하지 않는다 — 취소한 사용자를 가두지 않는다 |
     * | 인앱 업데이트 불가([Flow.NONE]) · 첫 확인 | Play 스토어 링크 안내를 세션에 한 번만 |
     */
    private fun handleInfo(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?,
        info: AppUpdateInfo,
        resumeOnly: Boolean,
        allowNudge: Boolean
    ) {
        val availability = info.updateAvailability()
        val downloaded = info.installStatus() == InstallStatus.DOWNLOADED
        val inProgress = availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        if (downloaded) {
            // 이미 내려받아 둔 새 판이 있으면 재시작만 권한다
            askRestart(manager, root, anchor)
            return
        }
        val available = availability == UpdateAvailability.UPDATE_AVAILABLE
        if (!available && !inProgress) return
        if (resumeOnly && available && !inProgress) return
        val immediate = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
        val flexible = info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
        val flow = if (inProgress) {
            chooseResumeFlow(inProgress = true, downloaded = false, immediateAllowed = immediate, flexibleAllowed = flexible)
        } else {
            chooseFlow(updateAvailable = true, immediateAllowed = immediate, flexibleAllowed = flexible)
        }
        when (flow) {
            Flow.IMMEDIATE, Flow.FLEXIBLE -> startFlow(manager, activity, root, anchor, info, flow, allowNudge)
            Flow.NONE -> {
                Log.d(TAG, "이 기기에서는 인앱 업데이트를 쓸 수 없어요")
                if (allowNudge) showStoreNudge(activity, root, anchor)
            }
        }
    }

    /** Play 업데이트 시트를 띄운다 — `IMMEDIATE` 면 우리 창 없이 곧바로 공식 시트다 (v1.1.48) */
    private fun startFlow(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?,
        info: AppUpdateInfo,
        flow: Flow,
        allowNudge: Boolean
    ) {
        val type = if (flow == Flow.IMMEDIATE) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val options = AppUpdateOptions.newBuilder(type).build()
        manager.startUpdateFlow(info, activity, options)
            .addOnSuccessListener { result ->
                // 사용자가 시트를 닫았으면(취소) 앱을 막지 않는다 — 한 줄 안내를 세션에 한 번만 (v1.1.48)
                if (isCanceled(result)) {
                    Log.d(TAG, "업데이트 시트를 닫았어요 ($flow)")
                    if (allowNudge) showUpdateNudge(manager, activity, root, anchor)
                }
            }
            .addOnFailureListener { e ->
                Log.d(TAG, "업데이트 창을 열지 못했어요: ${e.message}")
                if (allowNudge) showStoreNudge(activity, root, anchor)
            }
    }

    /** 안내 막대의 `업데이트` — 새 정보를 다시 받아 시트를 한 번 더 띄워 본다 (v1.1.48) */
    private fun recheck(manager: AppUpdateManager, activity: Activity, root: View, anchor: View?) {
        runCatching {
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    if (!task.isSuccessful) return@addOnCompleteListener
                    val info = task.result ?: return@addOnCompleteListener
                    handleInfo(manager, activity, root, anchor, info, resumeOnly = false, allowNudge = false)
                }.onFailure { Log.d(TAG, "업데이트 다시 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "업데이트 정보를 다시 못 받았어요: ${it.message}") }
    }

    /**
     * 시트를 닫은 사용자에게 **세션에 한 번만** `업데이트` 한 줄 안내를 띄운다 (v1.1.48).
     * 하단 탭 바 위([anchor])에 뜨고, 누르지 않아도 그냥 앱을 계속 쓸 수 있다.
     */
    private fun showUpdateNudge(manager: AppUpdateManager, activity: Activity, root: View, anchor: View?) {
        if (nudgeShown) return
        nudgeShown = true
        runCatching {
            val bar = Snackbar.make(root, UPDATE_MESSAGE, Snackbar.LENGTH_LONG)
                .setAction(UPDATE_ACTION) { recheck(manager, activity, root, anchor) }
            if (anchor != null) bar.setAnchorView(anchor)
            bar.show()
        }.onFailure { Log.d(TAG, "업데이트 안내를 띄우지 못했어요: ${it.message}") }
    }

    /**
     * 인앱 업데이트 자체를 쓸 수 없는 기기에서 **세션에 한 번만** Play 스토어 링크 안내를 띄운다 (v1.1.48).
     * `스토어 열기` 를 누르면 Play 스토어 앱의 이 앱 페이지(없으면 웹 주소)로 간다.
     */
    private fun showStoreNudge(activity: Activity, root: View, anchor: View?) {
        if (nudgeShown) return
        nudgeShown = true
        runCatching {
            val bar = Snackbar.make(root, STORE_MESSAGE, Snackbar.LENGTH_LONG)
                .setAction(STORE_ACTION) { openPlayStore(activity) }
            if (anchor != null) bar.setAnchorView(anchor)
            bar.show()
        }.onFailure { Log.d(TAG, "스토어 안내를 띄우지 못했어요: ${it.message}") }
    }

    /** Play 스토어 앱의 이 앱 페이지를 연다 — 스토어가 없으면 웹 주소로 (v1.1.48) */
    internal fun openPlayStore(activity: Activity) {
        // debug 빌드는 `.debug` 가 붙는다 — 정식 앱 페이지는 접미사를 뗀 패키지다
        val pkg = activity.packageName.removeSuffix(".debug")
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(AppShare.playStoreUrl(pkg)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { activity.startActivity(market) }.onFailure {
            runCatching { activity.startActivity(web) }
                .onFailure { e -> Log.d(TAG, "Play 스토어를 열지 못했어요: ${e.message}") }
        }
    }

    /** 테스트 사이에 세션 표시를 비운다 (v1.1.48) */
    internal fun resetForTest() {
        promptShown = false
        nudgeShown = false
    }

    /** 안내 막대 문구 — 화면 아래 탭 바 위에 한 줄로 뜬다 */
    const val RESTART_MESSAGE = "새 판 준비됐어요 · 지금 재시작하면 적용됩니다"

    /**
     * `지금 재시작` 안내 막대를 만든다.
     *
     * [anchor] 를 주면 `Snackbar` 가 그 뷰의 **위쪽**에 뜬다 — Material 은 앵커의 화면상 top 과
     * 부모(CoordinatorLayout)의 바닥 사이만큼 아래 여백을 주므로, 하단 탭 바를 앵커로 주면
     * 탭 바 글자와 그 아래 광고 배너를 절대 가리지 않는다 (v1.1.24).
     */
    internal fun restartBar(root: View, anchor: View?, onRestart: () -> Unit): Snackbar {
        val bar = Snackbar.make(root, RESTART_MESSAGE, Snackbar.LENGTH_INDEFINITE)
            .setAction("지금 재시작") { onRestart() }
        if (anchor != null) bar.setAnchorView(anchor)
        return bar
    }

    /** 내려받은 새 판을 설치하도록 `지금 재시작` 안내를 띄운다 */
    private fun askRestart(manager: AppUpdateManager, root: View, anchor: View?) {
        if (promptShown) return
        promptShown = true
        runCatching {
            restartBar(root, anchor) {
                runCatching { manager.completeUpdate() }
                promptShown = false
            }.show()
        }.onFailure { Log.d(TAG, "재시작 안내를 띄우지 못했어요: ${it.message}") }
    }

    /** 내려받기가 끝나면 바로 재시작을 권한다 (FLEXIBLE 업데이트) */
    private fun listener(
        manager: AppUpdateManager,
        root: View,
        anchor: View?
    ) = InstallStateUpdatedListener { state ->
        runCatching {
            if (state.installStatus() == InstallStatus.DOWNLOADED) {
                promptShown = false
                askRestart(manager, root, anchor)
            } else if (state.installStatus() == InstallStatus.FAILED) {
                Log.d(TAG, "업데이트 내려받기 실패: ${state.installErrorCode()}")
            } else if (state.installStatus() == InstallStatus.CANCELED) {
                Log.d(TAG, "업데이트 내려받기를 취소했어요")
            }
        }.onFailure { Log.d(TAG, "업데이트 상태 처리 실패: ${it.message}") }
    }
}
