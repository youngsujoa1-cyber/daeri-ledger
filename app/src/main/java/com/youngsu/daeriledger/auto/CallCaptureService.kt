package com.youngsu.daeriledger.auto

import android.accessibilityservice.AccessibilityService
import android.content.Context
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
 * 이 서비스는 화면 글자를 **읽기만** 한다 — 누르거나 입력하지 않는다.
 */
class CallCaptureService : AccessibilityService() {

    companion object {
        /**
         * 같은 창을 다시 읽는 최소 간격 — 화면이 조용해지면 이만큼 뒤에 읽는다.
         * v1.0.61: 1.2초 → 0.5초 · v1.0.71: 0.5초 → 0.25초 · **v1.1.19: 0.25초 → 0.08초** (사용자: `"들어오다사라지는것들못읽더라고"`)
         */
        internal const val SCREEN_DEBOUNCE_MS = 80L

        /**
         * 화면이 계속 바뀌어도(시계·오더 목록 갱신) 이만큼 지나면 무조건 한 번 읽는다.
         * v1.0.61: 1초 · v1.0.71: 0.5초 · **v1.1.19: 0.5초 → 0.2초** — 디바운스와 같은 2.5배 비율이다.
         *
         * 배차가 걸리면 콜 팝업이 0.1~0.2초 만에 사라지는 앱이 있어, 예전 간격으로는 읽기 전에
         * 화면이 없어졌다. 같은 화면은 [ScreenDebounce] 가 서명으로 막아 주므로, 간격을 좁혀도
         * 같은 글자를 다시 파싱하지는 않는다.
         */
        internal const val SCREEN_MAX_WAIT_MS = 200L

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

    private val labelCache = HashMap<String, String>()

    /** 창(패키지+창 id)마다 따로 — 세 앱을 번갈아 봐도 서로의 갱신을 막지 않는다 (v1.0.45) */
    private val debounce = ScreenDebounce(SCREEN_DEBOUNCE_MS, SCREEN_MAX_WAIT_MS)

    override fun onServiceConnected() {
        super.onServiceConnected()
        settings = AppSettings.get(this)
        // `모든 앱에서 인식` 이 켜져 있던 기기는 한 번 꺼 둔다 — 홈·카톡까지 읽히던 문제 (v1.0.34)
        settings.turnOffWatchAllOnce()
        // `배차되면 자동 입력` 이 켜져 있던 기기도 한 번 꺼 둔다 — 서비스만 켜 둔 폰에서도 바로 적용 (v1.0.38)
        settings.turnOffAutoEntryOnce()
        intake = CallIntake(this)
        debounce.clear()
        CallNotifier.ensureChannels(this)
        // 스티커는 이제 접근성 오버레이 창으로 떠 **통화 중에도 보인다** — 떠 있던 스티커를 그 창으로 옮긴다
        active = this
        if (settings.floatIconEnabled) {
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
            //  같은 화면은 ScreenDebounce(250ms)가 막아 주므로 바뀐 새 콜만 더 빨리 읽힌다
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> Unit
            else -> return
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

            // 진단용 — 마지막으로 읽은 화면 한 장만 메모리에 남긴다 (설정 화면 `최근 읽은 콜 화면 보기`)
            runCatching { CallScreenLog.record(group.packageName, label, group.texts, now) }

            // **창마다 따로** 파싱한다 (v1.0.39) — 로지 3단 분할은 `오더` 창과 `배차` 창이 함께 떠 있다.
            // 창 글자를 한 줄로 합쳐 넘기면 `오더` 창의 `탐색`·`자동배차` 가 `배차` 창의 표 행을
            // `떴던 콜` 로 덮어 버린다 (실기기: 잡은 콜이 `잡은 콜` 에 안 들어옴).
            runCatching { intake.handleScreen(group.packageName, group.texts, now, label) }
        }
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

    /** 화면 트리 하나의 글자를 위에서 아래로 모은다 */
    private fun collectFrom(root: AccessibilityNodeInfo, out: MutableList<String>) {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty() && out.size < MAX_TEXTS) {
            val (node, depth) = queue.removeFirst()
            if (depth > MAX_DEPTH) continue
            node.text?.toString()?.let { raw ->
                val text = raw.replace(Regex("\\s+"), " ").trim()
                // `TextView`·`android.widget.ImageView` 처럼 위젯 클래스 이름만 적힌 줄은 콜 화면 글자가 아니다 (v1.0.68)
                if (text.isNotEmpty() && !CallPrograms.isViewClassName(text)) out.add(text)
            }
            node.contentDescription?.toString()?.let { raw ->
                val text = raw.replace(Regex("\\s+"), " ").trim()
                if (text.isNotEmpty() && text.length <= 60 && !CallPrograms.isViewClassName(text)) out.add(text)
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it to depth + 1) }
            }
        }
    }
}
