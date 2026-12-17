package com.youngsu.daeriledger.ui

import android.app.Activity
import com.youngsu.daeriledger.overlay.FloatingIconService
import com.youngsu.daeriledger.settings.AppSettings

/**
 * **운행 중 ↔ 퇴근 (정지)** — 홈(`오늘`) 화면 맨 위 스위치 (v1.1.25).
 *
 * 사용자 요청(2026-12-18): 퇴근할 때 자동 콜 감지와 어플 스티커를 **한 번에** 멈추고,
 * 다시 나갈 때 한 번에 켠다. 지금까지는 스티커를 따로 끄고, 콜 감지는 설정에서 꺼야 했다.
 *
 * 규칙:
 * - **퇴근 (정지)**: 지금 스티커가 떠 있었는지([stickerOn])를 [AppSettings.stickerWasOnBeforePause] 에
 *   기억해 두고, 떠 있었다면 스티커를 끈다(오버레이 서비스 종료). 접근성 서비스는
 *   [AppSettings.workPaused] 를 보고 창 트리를 **전혀 읽지 않는다** — 백그라운드 CPU·배터리 0.
 * - **운행 중**: [AppSettings.workPaused] 를 풀고, **원래 스티커를 쓰던 사람만** 스티커를 다시 켠다.
 *   스티커를 안 쓰던 기사님은 `운행 중` 을 눌러도 스티커가 켜지지 않는다.
 * - **앱을 새로 실행**하면 [resumeIfPaused] 가 `운행 중` 으로 되돌린다 — 앱을 켜 둔 채
 *   다른 앱에 잠깐 갔다 오는 `onResume` 에서는 풀지 않는다(`MainActivity.onCreate` 의 `savedInstanceState == null`).
 *
 * 켜고 끄는 실제 동작(서비스 시작·종료)은 부르는 쪽이 넘기는 함수로 둔다 —
 * [pauseState]·[resumeState] 는 설정과 기억만 다루어 단위 테스트로 그대로 확인한다.
 */
object WorkPause {

    /**
     * **퇴근 (정지)** — 스티커가 켜져 있었는지 기억하고, 켜져 있었으면 끈 뒤 정지 상태로 둔다.
     *
     * @param stickerOn 지금 어플 스티커가 실제로 떠 있는지 ([StickerToggle.isOn])
     * @param stopSticker 스티커를 내리는 함수 (앱에서는 [FloatingIconService.stop])
     * @return 뒤집은 뒤의 `정지` 상태 (항상 true)
     */
    fun pauseState(
        settings: AppSettings,
        stickerOn: Boolean,
        stopSticker: () -> Unit = {}
    ): Boolean {
        settings.stickerWasOnBeforePause = stickerOn
        if (stickerOn) {
            settings.floatIconEnabled = false
            stopSticker()
        }
        settings.workPaused = true
        return true
    }

    /**
     * **운행 중** — 정지를 풀고, 퇴근할 때 스티커가 켜져 있었던 사람만 스티커를 다시 켠다.
     *
     * @param startSticker 스티커를 띄우는 함수 (앱에서는 [FloatingIconService.start])
     * @return 뒤집은 뒤의 `정지` 상태 (항상 false)
     */
    fun resumeState(settings: AppSettings, startSticker: () -> Unit = {}): Boolean {
        val restoreSticker = settings.stickerWasOnBeforePause
        settings.stickerWasOnBeforePause = false
        settings.workPaused = false
        if (restoreSticker) {
            settings.floatIconEnabled = true
            startSticker()
        }
        return false
    }

    /**
     * **앱을 새로 실행했을 때** 정지 상태면 `운행 중` 으로 되돌린다.
     *
     * @return 실제로 되돌렸으면 true — 부르는 쪽이 안내 문구를 띄울지 정한다
     */
    fun resumeIfPaused(settings: AppSettings, startSticker: () -> Unit = {}): Boolean {
        if (!settings.workPaused) return false
        resumeState(settings, startSticker)
        return true
    }

    /**
     * **앱을 새로 실행했을 때만** 정지 상태를 푼다 (v1.1.25).
     *
     * 앱을 켜 둔 채 다른 앱에 잠깐 갔다 오는 `onResume` 에서는 풀리면 안 된다 —
     * `savedInstanceState == null` 은 `새로 실행`(프로세스 재시작 포함)일 때만 참이다.
     *
     * @param savedStateMissing `onCreate` 에서 `savedInstanceState == null` 인지
     * @return 정지 상태를 실제로 풀었으면 true
     */
    fun resumeOnLaunch(
        savedStateMissing: Boolean,
        settings: AppSettings,
        startSticker: () -> Unit = {}
    ): Boolean = savedStateMissing && resumeIfPaused(settings, startSticker)

    // ---------------------------------------------------------- 화면(Activity)용

    /** 퇴근 (정지) — 홈 화면 스위치가 부른다 */
    fun pauseWork(activity: Activity, settings: AppSettings, stickerOn: Boolean): Boolean =
        pauseState(settings, stickerOn) { FloatingIconService.stop(activity) }

    /** 운행 중 — 홈 화면 스위치가 부른다 */
    fun resumeWork(activity: Activity, settings: AppSettings): Boolean =
        resumeState(settings) { FloatingIconService.start(activity) }

    /** 앱을 새로 열었을 때 정지 상태를 풀고 `운행 중` 으로 돌린다 */
    fun resumeIfPaused(activity: Activity, settings: AppSettings): Boolean =
        resumeIfPaused(settings) { FloatingIconService.start(activity) }

    /** 앱을 새로 열었을 때만 정지 상태를 풀고 `운행 중` 으로 돌린다 */
    fun resumeOnLaunch(savedStateMissing: Boolean, activity: Activity, settings: AppSettings): Boolean =
        resumeOnLaunch(savedStateMissing, settings) { FloatingIconService.start(activity) }
}
