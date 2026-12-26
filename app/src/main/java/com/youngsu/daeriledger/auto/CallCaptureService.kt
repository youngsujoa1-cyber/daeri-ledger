package com.youngsu.daeriledger.auto

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.content.Context
import android.os.PowerManager
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.youngsu.daeriledger.BuildConfig
import com.youngsu.daeriledger.overlay.FloatingIconService
import com.youngsu.daeriledger.settings.AppSettings

/**
 * 콜 앱 화면을 읽는 접근성 서비스.
 *
 * 카카오T 대리·티맵 대리·로지 1/2/3(D1~D4)·콜마너 1/2/3·아이콘 같은 앱이 화면에 콜 카드를 띄우면,
 * 그 화면의 글자를 읽어 [CallIntake] 에 넘긴다. 판단·저장·자동 입력은 모두 [CallIntake] 가 한다 —
 * 여기서는 "언제·어느 앱 화면을 읽을지"만 정한다.
 *
 * **v1.0.44 — `콜 감지 앱 고르기` 를 없애면서 감시 대상은 이름·패키지로 모두 자동 감지한다**
 * ([CallPrograms.looksLikeCallApp]). 사용자가 고른 목록은 보지 않으므로, 아래 두 문은
 * "대리 앱처럼 보이는가"만 확인한다 — 홈·메신저·브라우저·일반 내비는 여기서 걸러진다.
 *
 * **v1.0.45 — 창을 앱별로 묶어 모두 읽고, 창마다 따로 디바운스한다.**
 * 사용자 제보: `"로지도 3개인데 다 인식이 안 되는 느낌"`. 예전에는 **이벤트가 난 앱의 창만** 읽었고,
 * 화면 서명도 하나만 들고 있어서 세 앱을 번갈아 볼 때 한쪽이 묻혔다. 이제는
 *
 * 1. `windows` 목록을 **앱(패키지)별로 묶어** 그 순간 화면에 떠 있는 대리 앱 창을 모두 읽고,
 * 2. 창(`패키지 + 창 id`)마다 [ScreenDebounce] 로 따로 최근 서명을 들고 있어 서로를 막지 않는다.
 *
 * 읽은 글자는 **창 단위로 따로** [CallIntake] 에 넘긴다 (v1.0.39) — 로지 3단 분할은 한 창은 `배차` 탭,
 * 다른 창은 `오더` 탭이라, 합쳤다면 `탐색`·`자동배차` 가 `배차` 표를 떴던 콜로 덮어 썼다.
 *
 * **핸들포유(`com.handle4u.driver`)는 읽지 않는다** (v1.0.45 사용자 지시) — `FLAG_SECURE` 로 콜 목록
 * 글자를 내주지 않아 메뉴 글자만 읽힌다. ([CallPrograms.isNoCaptureApp])
 *
 * **v1.1.19 — `떴던 콜` 거리용 내 위치.** 콜을 저장할 때 그 순간의 마지막 알려진 위치를
 * [com.youngsu.daeriledger.auto.CallIntake] 가 함께 남겨, `떴던 콜` 카드에 `내 위치 450m` 처럼 보여 준다.
 *
 * **v1.1.23 — 배터리 소모 제보(`"배터리가 너무 빨리 단다"`) 수정.** 대리 앱을 띄워 두고 대기하면
 * 시계·오더 목록이 몇 초에 한 번 다시 그려지고, 그때마다 [onAccessibilityEvent] 가 왔다. 예전에는
 * 디바운스로 버릴 화면도 **먼저 `windows` IPC 와 전체 트리 탐색을 다 돌린 뒤에야** 버려서, 화면이
 * 그대로여도 CPU 가 1초에 수십 번 깼다. 지금은
 *
 * 1. 화면이 꺼져 있으면([PowerManager.isInteractive] `false`) 이벤트 초입에서 바로 돌아간다 —
 *    주머니 속에서 시계·목록 갱신을 훑지 않는다.
 * 2. **트리 탐색 전 스로틀**([ScreenScanThrottle]) — 같은 앱의 `content-changed`·`scrolled` 는
 *    250ms([CONTENT_THROTTLE_MS])에 한 번만 훑는다. 창이 뜨고 사라지는 순간
 *    (`window-state-changed`·`windows-changed`)은 스로틀 없이 **바로** 읽는다 — 0.1~0.2초 콜 팝업을
 *    놓치지 않기 위해서다.
 * 3. 같은 창 서명의 재파싱 간격을 0.12초([SCREEN_DEBOUNCE_MS])·상한 0.45초([SCREEN_MAX_WAIT_MS])로
 *    조정하고, 글자 정규화는 [normalizeWhitespace] 로 바꿔 노드마다 생기던 정규식 할당을 없앴다.
 *
 * **v1.1.32 — 순삭 콜 포착 개선.** 사용자: `"다른어플들은 떳던콜이 순삭돼도잘잡히는데우리거는왜그러지?"`
 * 0.1~0.2초 만에 떴다 사라지는 콜 팝업 카드를 놓치지 않도록:
 *
 * 1. 접근성 설정 `notificationTimeout` 100ms → **25ms**, `typeNotificationStateChanged` 추가.
 * 2. **`event.source` 빠른 읽기** — 내용 갱신 이벤트가 오면 무거운 `windows` IPC·전체 창 탐색을
 *    하기 **전에** 바뀐 부분 트리만 먼저 훑는다. 스스로 완전한 떴던 콜 카드면( [CallFastRead] )
 *    스로틀을 기다리지 않고 바로 [CallIntake] 로 넘긴다. 부분 트리로는 배차·운행 완료를 확정하지
 *    않는다 — 3단 분할 `배차` 탭 표가 `떴던 콜` 로 덮이지 않게.
 * 3. 같은 앱의 내용 갱신 전체 창 스캔 [CONTENT_THROTTLE_MS] 250ms → **60ms**,
 *    [SCREEN_DEBOUNCE_MS] 120ms → **60ms**, [SCREEN_MAX_WAIT_MS] 450ms → **250ms**.
 *    화면 꺼짐·퇴근 정지·자체/차단 앱 제외·서명 디바운스 같은 배터리 보호는 그대로 둔다.
 * 4. **알림·토스트 읽기** — `TYPE_NOTIFICATION_STATE_CHANGED` 의 `event.text` 와 알림 제목·본문
 *    (`Notification` extras)을 모아 콜 카드로 읽히면 [CallIntake] 로 넘긴다. 같은 글자가 2초 안에
 *    다시 오면 [NotificationTextDedup] 이 한 번만 통과시킨다.
 *
 * 이 서비스는 화면 글자를 **읽기만** 한다 — 누르거나 입력하지 않는다.
 */
class CallCaptureService : AccessibilityService() {

    companion object {
        /**
         * 같은 창을 다시 읽는 최소 간격 — 화면이 조용해지면 이만큼 뒤에 읽는다.
         * v1.0.61: 1.2초 → 0.5초 · v1.0.71: 0.5초 → 0.25초 · v1.1.19: 0.25초 → 0.08초 ·
         * **v1.1.23: 0.12초** — 배터리 제보를 잡으면서 트리 탐색 전 스로틀([CONTENT_THROTTLE_MS])이
         * 내용 갱신을 먼저 거르게 됐다. 서명이 **바뀐** 새 콜은 서명 비교에서 바로 통과하므로
         * 콜 인식 지연은 없다(같은 글자를 다시 파싱하는 간격만 조금 넓혔다).
         * **v1.1.32: 0.06초** — 순삭 콜 제보("순삭돼도 다른 앱들은 잡히는데")로 다시 좁혔다.
         */
        internal const val SCREEN_DEBOUNCE_MS = 60L

        /**
         * 화면이 계속 바뀌어도(시계·오더 목록 갱신) 이만큼 지나면 무조건 한 번 읽는다.
         * v1.0.61: 1초 · v1.0.71: 0.5초 · v1.1.19: 0.2초 · v1.1.23: 0.45초 · **v1.1.32: 0.25초**.
         *
         * 배차가 걸리면 콜 팝업이 0.1~0.2초 만에 사라지는 앱이 있어, 예전 간격으로는 읽기 전에
         * 화면이 없어졌다. 같은 화면은 [ScreenDebounce] 가 서명으로 막아 주므로, 간격을 좁혀도
         * 같은 글자를 다시 파싱하지는 않는다. 창이 뜨고 사라지는 순간(`windows-changed`)은
         * 이 값과 상관없이 바로 읽는다.
         */
        internal const val SCREEN_MAX_WAIT_MS = 250L

        /**
         * 같은 앱의 **내용 갱신**(`content-changed`·`scrolled`)을 훑는 최소 간격.
         *
         * 이 시간 안에 들어온 내용 갱신 이벤트는 `windows` IPC·트리 탐색을 **시작조차 하지 않고** 돌아간다.
         * v1.1.23 에서 0.25초로 두었으나, 0.1~0.2초 만에 사라지는 순삭 콜 팝업을 놓쳐 **v1.1.32 에서 0.06초**로 좁혔다.
         * 순삭 콜은 그 전에 `event.source` 빠른 읽기([CallFastRead])가 먼저 잡는다.
         */
        internal const val CONTENT_THROTTLE_MS = 60L

        /** `event.source` 빠른 읽기 결과를 같은 글자로 다시 파싱하지 않는 간격 (v1.1.32) */
        internal const val FAST_DEBOUNCE_MS = 120L

        /** `event.source` 빠른 읽기 상한 — 같은 부분 트리 글자라도 이만큼 지나면 한 번 다시 본다 (v1.1.32) */
        internal const val FAST_MAX_WAIT_MS = 600L

        /** 알림·토스트로 같은 글자가 이 시간 안에 다시 오면 한 번만 [CallIntake] 로 넘긴다 (v1.1.32) */
        internal const val NOTIFICATION_DEDUP_MS = 2_000L

        /** `event.source` 부분 트리에서 모으는 최대 줄 수 — 전체 창(240)보다 훨씬 작게 (v1.1.32) */
        private const val FAST_MAX_TEXTS = 48

        /** `event.source` 부분 트리에서 내려가는 최대 깊이 (v1.1.32) */
        private const val FAST_MAX_DEPTH = 12

        /** 한 창에서 읽는 글자 최대 개수 — 큰 화면에서도 부담 없게 */
        private const val MAX_TEXTS = 240

        /** 화면 글자를 훑는 최대 깊이 */
        private const val MAX_DEPTH = 40

        /** 창 하나를 콜 화면으로 보는 최소 글자 수 — 작은 분할 창도 읽는다 (v1.0.45: 3 → 2) */
        private const val MIN_WINDOW_TEXTS = 2

        /**
         * 지금 살아 있는 접근성 서비스 (v1.0.45).
         *
         * 통화 화면(`InCallUI`)은 일반 `TYPE_APPLICATION_OVERLAY` 창을 가리지만,
         * **`TYPE_ACCESSIBILITY_OVERLAY`** 창은 가리지 않는다
         * (사용자: `"그냥바꿔주면안될까"` — 통화 중에도 어플 스티커가 보여야 한다).
         * 그래서 [FloatingIconService] 가 이 서비스의 `WindowManager` 를 빌려 스티커를 띄운다.
         * 접근성이 꺼져 있으면 `null` 이고, 그때는 예전처럼 앱 오버레이로 뜬다.
         */
        @Volatile
        private var active: CallCaptureService? = null

        /** 접근성 오버레이 창을 빌려 줄 서비스 — 없으면 앱 오버레이로 폴백한다 */
        fun overlayHost(): CallCaptureService? = active

        /** 접근성 서비스가 켜져 있는지 (설정 화면 표시용) */
        fun isRunning(service: CallCaptureService?): Boolean = service != null
    }

    private lateinit var settings: AppSettings
    private lateinit var intake: CallIntake

    /**
     * 설정을 아직 안 읽었으면 지금 읽어 온다 (v1.1.25).
     *
     * `퇴근 (정지)` 판단은 화면이 꺼졌는지·이벤트 종류보다 **먼저** 해야 해서 함수로 둔다 —
     * `::settings` 초기화 검사를 여기저기 반복하지 않게.
     */
    private fun settingsOrNow(): AppSettings {
        if (!::settings.isInitialized) settings = AppSettings.get(this)
        return settings
    }

    private val labelCache = HashMap<String, String>()

    /** 창(패키지+창 id)마다 따로 — 세 앱을 번갈아 봐도 서로의 갱신을 막지 않는다 (v1.0.45) */
    private val debounce = ScreenDebounce(SCREEN_DEBOUNCE_MS, SCREEN_MAX_WAIT_MS)

    /** 앱마다 내용 갱신 스캔 간격 — 트리 탐색 전에 거른다 (v1.1.23) */
    private val contentThrottle = ScreenScanThrottle(CONTENT_THROTTLE_MS)

    /** `event.source` 부분 트리 빠른 읽기 서명 — 같은 부분 트리를 연달아 다시 파싱하지 않는다 (v1.1.32) */
    private val fastDebounce = ScreenDebounce(FAST_DEBOUNCE_MS, FAST_MAX_WAIT_MS)

    /** 알림·토스트로 같은 콜 글자가 반복되는 것을 막는다 (v1.1.32) */
    private val notificationDedup = NotificationTextDedup(NOTIFICATION_DEDUP_MS)

    /** 화면 꺼짐 판단용 — 처음 이벤트에서 한 번만 받아 둔다 (v1.1.23) */
    private var power: PowerManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        settings = AppSettings.get(this)
        // `모든 앱에서 인식` 이 켜져 있던 기기는 한 번 꺼 둔다 — 홈·카톡까지 읽히던 문제 (v1.0.34)
        settings.turnOffWatchAllOnce()
        // `배차되면 자동 입력` 이 켜져 있던 기기도 한 번 꺼 둔다 — 서비스만 켜 둔 폰에서도 바로 적용 (v1.0.38)
        settings.turnOffAutoEntryOnce()
        intake = CallIntake(this)
        debounce.clear()
        contentThrottle.clear()
        fastDebounce.clear()
        notificationDedup.clear()
        CallNotifier.ensureChannels(this)
        // 스티커는 이제 접근성 오버레이 창으로 떠 **통화 중에도 보인다** — 떠 있던 스티커를 그 창으로 옮긴다
        // v1.1.25 — `퇴근 (정지)` 상태에서는 스티커를 다시 띄우지 않는다 (정지 전에 켜 둔 설정이 남아 있어도)
        active = this
        if (settings.floatIconEnabled && !settings.workPaused) {
            FloatingIconService.start(this)
            FloatingIconService.rebuildAfterHostChange(this)
        }
    }

    // ------------------------------------------------ 접근성 오버레이 창 빌려 주기 (v1.0.45)

    /** 접근성 서비스의 창 관리자 — `TYPE_ACCESSIBILITY_OVERLAY` 창을 붙일 수 있다 */
    val overlayWindowManager: WindowManager
        get() = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /** 스티커 뷰를 접근성 오버레이 창으로 붙인다 — 통화 화면 위에도 보인다 */
    fun addOverlayView(view: View, params: WindowManager.LayoutParams): Boolean =
        runCatching { overlayWindowManager.addView(view, params) }.isSuccess

    /** 스티커를 끌거나 크기를 바꿀 때 — 붙인 창의 자리·크기를 그 자리에서 바꾼다 */
    fun updateOverlayLayout(view: View, params: WindowManager.LayoutParams) {
        runCatching { overlayWindowManager.updateViewLayout(view, params) }
    }

    /** 스티커를 내린다 */
    fun removeOverlayView(view: View) {
        runCatching { overlayWindowManager.removeViewImmediate(view) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // v1.1.25 — 홈 상단 `퇴근 (정지)` 상태면 **아무것도 읽지 않는다.** 창 목록·트리 탐색을
        //  통째로 하지 않으므로 배터리·CPU 를 쓰지 않는다 (window IPC 도 부르지 않는다)
        if (settingsOrNow().workPaused) return
        // 화면이 꺼져 있으면 아무것도 읽지 않는다 (v1.1.23) — 주머니 속에서 시계·목록 갱신을 훑던 배터리 소모
        if (!isScreenOn()) return
        if (!::settings.isInitialized) {
            settings = AppSettings.get(this)
            intake = CallIntake(this)
        }
        if (!settings.callCaptureEnabled) return

        val eventPackage = event.packageName?.toString().orEmpty()
        if (eventPackage.isBlank() || eventPackage == this.packageName) return
        // 대리장부 원본·가족 앱(`com.youngsu.*`)과 홈·시스템 UI·메신저·브라우저·일반 내비는 읽지 않는다
        if (CallPrograms.isOwnApp(eventPackage) || CallPrograms.isBlockedApp(eventPackage)) return
        // 핸들포유처럼 글자를 안 내주는 앱은 읽지 않는다 (v1.0.45)
        if (CallPrograms.isNoCaptureApp(eventPackage, appLabelOf(eventPackage))) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            // v1.1.1 — 0.1~0.2초 만에 떴다 사라지는 콜 팝업도 놓치지 않게 창 변화까지 받는다.
            //  같은 화면은 ScreenDebounce(0.06초)가, 같은 앱의 내용 갱신은 ScreenScanThrottle(0.06초)이
            //  막아 주므로 바뀐 새 콜만 더 빨리 읽힌다
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            // v1.1.32 — 화면 안 카드가 아니라 알림·토스트로만 오는 콜도 잡는다 (`typeNotificationStateChanged`)
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> Unit
            else -> return
        }

        // v1.1.32 — 알림·토스트 이벤트는 창 목록·화면 트리를 읽지 않고 알림 글자만 본다.
        //  화면 켜짐·퇴근 정지·자체 앱/차단 앱 제외·캡처 금지 앱 제외는 위에서 이미 걸렀다.
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            handleNotificationEvent(event, eventPackage, System.currentTimeMillis())
            return
        }

        // 이벤트가 난 앱이 대리 앱이 아니어도, 화면에 대리 앱 창(플로팅 콜 팝업)이 떠 있을 수 있다.
        // 그 경우는 창이 새로 생기거나 바뀔 때(상태 변경)만 살핀다 — 글자 입력마다 모든 창을 훑지 않게.
        val eventIsCallApp = settings.isWatchedApp(eventPackage, appLabelOf(eventPackage))
        if (!eventIsCallApp && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        val now = System.currentTimeMillis()
        // v1.1.32 — 순삭 콜: `windows` IPC·전체 창 탐색을 하기 **전에** 바뀐 부분 트리(event.source)만
        //  빠르게 읽는다. 내용 갱신이 60ms 스로틀에 걸려도 스스로 완전한 떴던 콜 카드면 여기서 바로 잡는다.
        //  부분 트리로 배차·운행 완료는 확정하지 않는다 — 3단 분할 `배차` 탭 보호 ([CallFastRead]).
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && eventIsCallApp) {
            readEventSourceFast(event, eventPackage, now)
        }
        // 같은 앱의 내용 갱신 전체 창 읽기는 0.06초에 한 번만 훑는다 (v1.1.32: 0.25초 → 0.06초).
        // 창이 새로 뜨거나 사라지는 순간(state·windows changed)은 여기서 막지 않는다 — 바로 읽는다.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            if (!contentThrottle.allow(eventPackage, now)) return
        }
        // 대리 앱 창을 **앱별로 묶어** 모두 읽는다 — 로지 D1·D2·D3 를 함께 띄워도 셋 다 본다 (v1.0.45)
        val groups = readWindowGroups()
        if (groups.isEmpty()) return

        groups.forEach { group ->
            if (group.texts.size < MIN_WINDOW_TEXTS) return@forEach
            val key = "${group.packageName}#${group.windowId}"
            val signature = group.texts.joinToString("\u001F").hashCode()
            // 창마다 따로 — 같은 창을 그대로 다시 보면 건너뛰고, 다른 창은 따로 읽는다
            if (!debounce.shouldParse(key, signature, now)) return@forEach

            val label = appLabelOf(group.packageName)
            if (BuildConfig.DEBUG) {
                // 개발 빌드에서만 남기는 흔적 — 배포 빌드에서는 아무것도 남기지 않는다
                android.util.Log.d("CallCapture", "${group.packageName} · 창 ${group.windowId} · ${group.texts.size}줄")
            }

            // 진단용 — 마지막으로 읽은 화면 한 창만 메모리에 남긴다 (설정 화면 `최근 읽은 콜 화면 보기`)
            // v1.1.44 — 공지사항·이벤트 안내 전용 창은 콜 화면이 아니라 이 스냅샷도 넘기지 않는다.
            //  (2026-12-27 05:26 카카오T 대리 `공지사항` / `연말 이벤트 진행 안내` 창이 마지막 화면을 덮었다)
            if (!CallScreenParser.isNoticeOnlyScreen(group.texts)) {
                runCatching { CallScreenLog.record(group.packageName, label, group.texts, now) }
            }

            // **창마다 따로** 파싱한다 (v1.0.39) — 로지 3단 분할은 `오더` 창과 `배차` 창이 함께 떠 있다.
            // 창 글자를 한 줄로 합쳐 넘기면 `오더` 창의 `탐색`·`자동배차` 가 `배차` 창의 표 행을
            // `떴던 콜` 로 덮어 버린다 (실기기: 잡은 콜이 `잡은 콜` 에 안 들어옴).
            runCatching { intake.handleScreen(group.packageName, group.texts, now, label) }
        }
    }

    /**
     * `TYPE_WINDOW_CONTENT_CHANGED` 의 `event.source` 부분 트리만 빠르게 읽어, 스스로 완전한
     * **떴던 콜** 카드면 전체 창 탐색을 기다리지 않고 바로 [CallIntake] 로 넘긴다 (v1.1.32).
     *
     * - `event.source` 가 없거나 너무 큰 트리([FAST_MAX_TEXTS] 초과·[FAST_MAX_DEPTH] 아래)면 건너뛴다
     *   — 잘린 부분 트리로 콜을 만들지 않고 전체 창 읽기(60ms 스로틀)에 맡긴다
     * - 같은 부분 트리 글자를 0.12초 안에 다시 보면 건너뛴다 ([fastDebounce])
     * - 배차·운행 완료나 표 행 조각은 [CallFastRead.accept] 가 거른다 (분할 화면 보호)
     */
    private fun readEventSourceFast(event: AccessibilityEvent, eventPackage: String, now: Long) {
        val source = runCatching { event.source }.getOrNull() ?: return
        val texts = runCatching { collectSourceTexts(source) }.getOrNull() ?: return
        if (texts.size < MIN_WINDOW_TEXTS) return
        if (!CallFastRead.accept(texts)) return
        val windowId = runCatching { source.windowId }.getOrDefault(0)
        val signature = texts.joinToString("\u001F").hashCode()
        if (!fastDebounce.shouldParse("fast:${eventPackage}#$windowId", signature, now)) return
        val label = appLabelOf(eventPackage)
        if (BuildConfig.DEBUG) {
            // 개발 빌드에서만 남기는 흔적 — 배포 빌드에서는 아무것도 남기지 않는다
            android.util.Log.d("CallCapture", "(빠른 읽기) ${eventPackage} · ${texts.size}줄")
        }
        runCatching { intake.handleScreen(eventPackage, texts, now, label) }
    }

    /**
     * `event.source` 부분 트리의 글자를 모은다 (v1.1.32).
     * 전체 창 탐색([collectFrom])과 같은 규칙이되 줄 수·깊이를 작게 묶고, 넘치면 `null` 을 돌려
     * 잘린 글로 콜을 만들지 않는다.
     */
    private fun collectSourceTexts(root: AccessibilityNodeInfo): List<String>? {
        val out = ArrayList<String>(8)
        val nodes = ArrayDeque<AccessibilityNodeInfo>()
        val depths = ArrayDeque<Int>()
        nodes.add(root)
        depths.add(0)
        while (nodes.isNotEmpty()) {
            val node = nodes.removeFirst()
            val depth = depths.removeFirst()
            if (depth > FAST_MAX_DEPTH) return null
            node.text?.toString()?.let { raw ->
                val text = normalizeWhitespace(raw)
                if (text.isNotEmpty() && !CallPrograms.isViewClassName(text)) out.add(text)
            }
            node.contentDescription?.toString()?.let { raw ->
                val text = normalizeWhitespace(raw)
                if (text.isNotEmpty() && text.length <= 60 && !CallPrograms.isViewClassName(text)) out.add(text)
            }
            if (out.size > FAST_MAX_TEXTS) return null
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                nodes.add(child)
                depths.add(depth + 1)
            }
        }
        return out
    }

    /**
     * **알림·토스트로만 오는 콜** 을 읽는다 (v1.1.32).
     *
     * 대리 앱 알림(`parcelableData` 의 [Notification])의 제목·본문·bigText·textLines 와 이벤트 글자
     * (`event.text` — 토스트 본문)를 모아 [cleanNotificationLines] 로 다듬은 뒤, 콜 카드로 읽히면
     * [CallIntake.handleScreen] 으로 넘긴다. 같은 글자가 2초 안에 다시 오면 [notificationDedup] 이 막는다.
     */
    private fun handleNotificationEvent(event: AccessibilityEvent, eventPackage: String, now: Long) {
        val label = appLabelOf(eventPackage)
        // 알림·토스트는 감시 대상 대리 앱에서 온 것만 읽는다
        if (!settings.isWatchedApp(eventPackage, label)) return
        val lines = notificationLines(event)
        if (lines.isEmpty()) return
        // 콜 카드가 아닌 알림(공지·이벤트·정산 안내)은 여기서 거른다 — CallIntake 잠금을 잡지 않게
        if (CallScreenParser.parseAll(lines).isEmpty()) return
        if (!notificationDedup.allow(eventPackage, lines, now)) return
        if (BuildConfig.DEBUG) {
            android.util.Log.d("CallCapture", "(알림) ${eventPackage} · ${lines.size}줄")
        }
        runCatching { intake.handleScreen(eventPackage, lines, now, label) }
    }

    /** 알림 이벤트에서 콜 글이 될 만한 글자를 모두 모은다 (v1.1.32) */
    private fun notificationLines(event: AccessibilityEvent): List<String> {
        val raw = ArrayList<String>(8)
        runCatching { event.text }.getOrNull()?.forEach { text -> text?.toString()?.let { raw.add(it) } }
        val notification = runCatching { event.parcelableData as? Notification }.getOrNull()
        if (notification != null) {
            runCatching {
                val extras = notification.extras
                extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.let { raw.add(it) }
                extras?.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.let { raw.add(it) }
                extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let { raw.add(it) }
                extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.let { raw.add(it) }
                extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.let { raw.add(it) }
                extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.let { raw.add(it) }
                extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.forEach { line -> line?.toString()?.let { raw.add(it) } }
                @Suppress("DEPRECATION")
                notification.tickerText?.toString()?.let { raw.add(it) }
            }
        }
        return cleanNotificationLines(raw)
    }

    /**
     * 화면이 켜져 있는가 (v1.1.23).
     *
     * 꺼져 있으면 접근성 이벤트가 와도 읽지 않는다 — 대리 앱이 화면 밖에서 시계·목록을 갱신하는 동안
     * `windows` IPC 와 트리 탐색으로 CPU 를 깨우지 않게. 판단할 수 없으면 `true` 로 두어(예전처럼 읽는다)
     * 콜을 놓치는 쪽으로 기울지 않게 한다.
     */
    private fun isScreenOn(): Boolean {
        val manager = power ?: runCatching {
            getSystemService(Context.POWER_SERVICE) as? PowerManager
        }.getOrNull()?.also { power = it }
        return manager?.isInteractive ?: true
    }

    /** 앱 표시 이름 — `로지분할`·`콜마너분할`·`TMAP 대리 기사님` 같은 분할 앱을 이름으로 알아보려고 */
    private fun appLabelOf(packageName: String): String {
        labelCache[packageName]?.let { return it }
        val label = runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault("")
        if (label.isNotEmpty()) labelCache[packageName] = label
        return label
    }

    override fun onInterrupt() {
        // 화면 읽기를 멈춰 달라는 요청 — 따로 정리할 것이 없다
    }

    override fun onDestroy() {
        debounce.clear()
        contentThrottle.clear()
        fastDebounce.clear()
        notificationDedup.clear()
        if (active === this) {
            active = null
            // 이 창에 기대어 떠 있던 스티커는 함께 사라진다 — 앱 오버레이로 다시 띄우게 한다
            runCatching { FloatingIconService.rebuildAfterHostChange(this) }
        }
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (active === this) {
            active = null
            runCatching { FloatingIconService.rebuildAfterHostChange(this) }
        }
        return super.onUnbind(intent)
    }

    /** 한 창의 글자 묶음 — 어느 앱의 몇 번 창인지 함께 들고 다닌다 */
    private data class WindowGroup(
        val packageName: String,
        val windowId: Int,
        val texts: List<String>
    )

    /**
     * 화면에 떠 있는 **대리 앱 창**을 앱별로 묶어 모두 모은다 (v1.0.45).
     *
     * - 활성 창(`rootInActiveWindow`) 하나만 보지 않고 `windows` 목록을 함께 본다
     *   (분할 화면·플로팅 콜 팝업. `flagRetrieveInteractiveWindows` 필요 — 접근성 설정에 켜 두었다)
     * - 이벤트가 난 앱이 아닌 대리 앱 창도 함께 읽는다 — 로지 D1·D2·D3 를 나란히 띄워 두고
     *   한 앱만 갱신되어도 나머지 창은 자기 이벤트가 올 때 읽힌다
     * - 홈·메신저·브라우저·핸들포유처럼 읽지 않는 앱 창은 건너뛴다
     */
    private fun readWindowGroups(): List<WindowGroup> {
        val roots = ArrayList<Pair<Int, AccessibilityNodeInfo>>()
        rootInActiveWindow?.let { roots.add(it.windowId to it) }
        runCatching { windows }.getOrNull()?.forEach { window ->
            val root = runCatching { window.root }.getOrNull() ?: return@forEach
            roots.add(window.id to root)
        }

        val out = ArrayList<WindowGroup>(2)
        val seen = HashSet<String>()
        roots.forEach { (windowId, root) ->
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg.isBlank() || pkg == this.packageName) return@forEach
            if (CallPrograms.isOwnApp(pkg) || CallPrograms.isBlockedApp(pkg)) return@forEach
            val label = appLabelOf(pkg)
            if (CallPrograms.isNoCaptureApp(pkg, label)) return@forEach
            if (!settings.isWatchedApp(pkg, label)) return@forEach
            // 같은 창을 활성 창과 windows 목록에서 두 번 읽지 않는다
            if (!seen.add("$pkg#$windowId")) return@forEach
            val texts = ArrayList<String>()
            collectFrom(root, texts)
            if (texts.isNotEmpty()) out.add(WindowGroup(pkg, windowId, texts))
        }
        return out
    }

    /**
     * 화면 트리 하나의 글자를 위에서 아래로 모은다.
     *
     * v1.1.23 — 노드마다 `Regex("\\s+")` 를 새로 만들던 것을 [normalizeWhitespace] 로 바꾸고,
     * (노드·깊이) `Pair` 를 노드 수만큼 만들던 것도 큐 두 개로 바꿨다. 한 창을 훑을 때 최대 240개
     * 노드를 지나므로 이 할당이 그대로 GC·CPU 부담이었다. 다 쓴 [AccessibilityNodeInfo] 는
     * API 33 에서 `recycle()` 이 무효가 됐고, 남은 참조는 큐가 비면 함께 사라지므로 따로 붙들지 않는다.
     */
    private fun collectFrom(root: AccessibilityNodeInfo, out: MutableList<String>) {
        val nodes = ArrayDeque<AccessibilityNodeInfo>()
        val depths = ArrayDeque<Int>()
        nodes.add(root)
        depths.add(0)
        while (nodes.isNotEmpty() && out.size < MAX_TEXTS) {
            val node = nodes.removeFirst()
            val depth = depths.removeFirst()
            if (depth > MAX_DEPTH) continue
            node.text?.toString()?.let { raw ->
                val text = normalizeWhitespace(raw)
                // `TextView`·`android.widget.ImageView` 처럼 위젯 클래스 이름만 적힌 줄은 콜 화면 글자가 아니다 (v1.0.68)
                if (text.isNotEmpty() && !CallPrograms.isViewClassName(text)) out.add(text)
            }
            node.contentDescription?.toString()?.let { raw ->
                val text = normalizeWhitespace(raw)
                if (text.isNotEmpty() && text.length <= 60 && !CallPrograms.isViewClassName(text)) out.add(text)
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                nodes.add(child)
                depths.add(depth + 1)
            }
        }
    }
}
