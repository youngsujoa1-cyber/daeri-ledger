package com.youngsu.daeriledger.overlay

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.auto.CallCaptureService
import com.youngsu.daeriledger.auto.CallNotifier
import com.youngsu.daeriledger.auto.SeenCallBus
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.dp

/**
 * **어플 스티커** — 다른 앱(콜 앱) 화면 위에 작게 떠 있는 아이콘들.
 *
 * v1.0.36 — **대리장부 Pro 동그라미 스티커를 없앴다.** 사용자가 실기기 캡처에 그 동그라미를
 * 파랗게 칠해 `"이거없애줘파란부분"` 이라고 했다. 이제 화면에는 **사용자가 고른 앱 아이콘만**
 * 뜬다 — 로지분할·콜마너분할·카카오T 대리·핸들포유·TMAP 대리 기사님처럼 `스티커 앱 고르기` 에서
 * 고른 앱들의 실제 아이콘이다. 잡은 콜·떴던 콜은 **상단 알림**이나 앱을 열어서 확인한다.
 *
 * v1.0.43 — 스티커 목록을 콜 감지 목록에서 **떼어 냈다**. 내비·음악·카톡처럼 콜 감지와 상관없는 앱도
 * `스티커 앱 고르기` 에서 자유롭게 넣고 뺄 수 있고, 콜 감지 대상은 그대로 둔다([AppSettings.isStickerApp]).
 *
 * - 아이콘마다 **자기 창**이라 하나씩 끌어 옮길 수 있고, 자리를 따로 기억한다
 * - 탭하면 그 앱으로 바로 전환, **꾹 눌러 400ms 지난 뒤에만 끌린다**, 꾹 눌렀다 그대로 떼면 설정 (v1.0.48)
 * - v1.0.38 — 콜이 잡혀도 화면 위에 **아무 글씨도 띄우지 않는다**. 예전에는 가장 위 스티커 위로
 *   3초짜리 칩(`자동 입력 19:44 정자동 → 역삼역 · 45,000원`)이 떠서 오더 목록을 가렸다.
 *   사용자: "이런 글씨 안 뜨게 해달라고 했는데"
 * - 화면 밖으로는 나가지 않고, `위치 고정` 을 켜면 끌기가 막히고 탭만 받는다
 * - 크기(32~68dp)·투명도(25~100%)는 설정의 `크기 · 투명도` 에서 바로 바꾸고, 떠 있는 스티커에 즉시 반영된다
 *
 * 안드로이드가 서비스를 살려 두도록 아주 조용한 상시 알림을 함께 띄운다.
 */
class FloatingIconService : Service(), SeenCallBus.Listener {

    companion object {
        @Volatile
        var running: Boolean = false
            private set

        /** 스티커를 다시 만들라는 요청 (스티커 앱 목록을 바꿨을 때) */
        const val ACTION_REFRESH = "com.youngsu.daeriledger.overlay.REFRESH_STICKERS"

        /** 오버레이를 빌려 주던 접근성 서비스가 붙거나 내려갈 때 — 스티커를 새 창으로 다시 띄운다 (v1.0.45) */
        const val ACTION_RECREATE = "com.youngsu.daeriledger.overlay.RECREATE_STICKERS"

        /**
         * 오버레이를 빌려 주는 곳이 바뀌었다 (v1.0.45).
         *
         * 접근성 서비스가 살아 있으면 스티커를 `TYPE_ACCESSIBILITY_OVERLAY` 로 띄워
         * **통화 화면 위에서도 사라지지 않게** 하고, 없으면 `TYPE_APPLICATION_OVERLAY` 로 돌아간다.
         * 붙어 있던 창은 빌려 준 쪽이 내려가면 함께 사라지므로, 다음에 다시 띄울 때 강제로 새로 만든다.
         */
        @Volatile
        private var hostChanged: Boolean = false

        fun rebuildAfterHostChange(context: Context) {
            hostChanged = true
            if (!running) return
            runCatching {
                context.startService(
                    Intent(context, FloatingIconService::class.java).setAction(ACTION_RECREATE)
                )
            }
        }

        /** 크기·투명도를 바꿨다는 요청 (설정의 슬라이더) — 다시 띄우지 않고 그 자리에서 바꾼다 */
        const val ACTION_RESIZE = "com.youngsu.daeriledger.overlay.RESIZE_STICKERS"

        /** 한 번에 띄우는 앱 스티커 최대 개수 — 화면을 너무 많이 가리지 않게 */
        private const val MAX_APP_STICKERS = 8

        /** 처음 켤 때 스티커 사이 간격(dp) — 아이콘이 이보다 커지면 아래 STEP 여백만큼 더 벌린다 */
        private const val SPACING_DP = 52f

        /** 스티커 사이 최소 여백(dp) — 어떤 크기에서도 이웃한 스티커가 붙지 않게 (v1.0.37) */
        private const val STICKER_GAP_DP = 10f

        /** 켜기 — `다른 앱 위에 표시` 권한이 없으면 아무 일도 하지 않고 false */
        fun start(context: Context): Boolean {
            // 접근성 서비스가 살아 있으면 그 오버레이 창으로도 띄울 수 있다 — 권한이 없어도 통화 중에 보인다 (v1.0.45)
            if (!Settings.canDrawOverlays(context) && CallCaptureService.overlayHost() == null) return false
            val intent = Intent(context, FloatingIconService::class.java)
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, FloatingIconService::class.java)) }
        }

        /** 앱 목록이 바뀌었을 때 — 떠 있는 스티커를 새 목록으로 다시 그린다 */
        fun refresh(context: Context) {
            if (!running) return
            runCatching {
                context.startService(
                    Intent(context, FloatingIconService::class.java).setAction(ACTION_REFRESH)
                )
            }
        }

        /**
         * 크기·투명도를 바꿨을 때 — 떠 있는 스티커를 **다시 띄우지 않고** 그 자리에서 바꾼다.
         * 슬라이더를 움직이는 즉시 불러서 손가락 밑에서 바로 커지고 옅어진다.
         */
        fun resize(context: Context) {
            if (!running) return
            runCatching {
                context.startService(
                    Intent(context, FloatingIconService::class.java).setAction(ACTION_RESIZE)
                )
            }
        }
    }

    /** 화면에 떠 있는 스티커 한 개 — 아이콘마다 자기 창을 가진다 */
    internal class Sticker(
        /** 앱 패키지 이름 (스티커의 키) */
        val key: String,
        val view: View,
        val params: WindowManager.LayoutParams,
        var size: Int
    )

    private lateinit var settings: AppSettings
    private lateinit var windowManager: WindowManager

    /** 스티커 키(패키지 이름) → 창. 화면에 뜬 순서대로 */
    private val stickers = LinkedHashMap<String, Sticker>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings.get(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        // ① 알림 채널을 **먼저** 만든다. 채널 없이(또는 꺼진 채널로) startForeground 를 부르면
        //    Android 8+ 가 `RemoteServiceException: Bad notification for startForeground` 로
        //    서비스를 죽여 스티커가 통째로 사라졌다 (v1.0.35 의 첫 번째 원인).
        CallNotifier.ensureChannels(this)
        CallNotifier.ensureFloatChannelUsable(this)
        val notification = CallNotifier.buildFloatNotification(this)

        // ② 포그라운드 승격도 실패할 수 있다 (알림 꺼짐·배터리 절약·백그라운드 시작 제한).
        //    실패하면 안드로이드가 5초 뒤 서비스를 죽이므로, 스스로 내려가 '계속 중단됨' 창을 막는다.
        val promoted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    CallNotifier.FLOAT_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(CallNotifier.FLOAT_NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!promoted) {
            running = false
            stopSelf()
            return
        }

        if (!Settings.canDrawOverlays(this) && CallCaptureService.overlayHost() == null) {
            running = false
            stopSelf()
            return
        }

        // 스티커를 하나도 못 띄우면 조용히 내려간다 — 여기서 앱이 죽으면 '계속 중단됨' 창이 뜬다
        if (!runCatching { addStickers() }.isSuccess) {
            running = false
            stopSelf()
            return
        }
        SeenCallBus.add(this)
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REFRESH -> rebuildAppStickers()
            ACTION_RECREATE -> recreateStickers()
            ACTION_RESIZE -> applyStickerStyle()
        }
        return START_STICKY
    }

    /** 오버레이를 빌려 주던 쪽이 바뀌었을 때 — 붙어 있던 창을 모두 내리고 새 창으로 다시 띄운다 (v1.0.45) */
    private fun recreateStickers() {
        stickers.values.toList().forEach { removeSticker(it) }
        stickers.clear()
        if (!runCatching { addStickers() }.isSuccess) {
            running = false
            stopSelf()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 화면을 돌리거나 창을 나눠도 낱개 스티커가 화면 밖에 남지 않게 다시 앉힌다
        refitToScreen()
    }

    override fun onDestroy() {
        SeenCallBus.remove(this)
        stickers.values.toList().forEach { removeSticker(it) }
        stickers.clear()
        running = false
        super.onDestroy()
    }

    // ------------------------------------------------------------- 스티커

    /** 서비스에는 테마가 없다 — `?attr/...` 를 쓰는 레이아웃은 앱 테마로 감싸야 인플레이트가 안 죽는다 */
    private fun themed(): ContextThemeWrapper = ContextThemeWrapper(this, R.style.Theme_DaeriLedger)

    @SuppressLint("ClickableViewAccessibility")
    private fun addStickers() {
        // v1.0.36 — 대리장부 Pro 동그라미 스티커는 띄우지 않는다. 고른 앱 스티커만.
        rebuildAppStickers()
        if (stickers.isEmpty()) error("띄울 앱 스티커가 없습니다")
    }

    /** 고른 대리 앱들의 실제 앱 아이콘으로 스티커를 다시 띄운다 */
    private fun rebuildAppStickers() {
        val apps = selectedApps()
        // 목록이 그대로면 다시 만들지 않는다 (v1.0.44) — 지웠다 다시 띄우면 스티커가 깜빡인다.
        // `스티커 앱 고르기` 를 열었다 닫기만 해도 onPause 가 refresh 를 부르므로 자주 지나간다.
        // 오버레이를 빌려 준 쪽이 바뀌었으면(hostChanged) 목록이 같아도 새로 만든다 (v1.0.45)
        if (!hostChanged && stickers.keys == apps.map { it.first }.toSet()) return
        hostChanged = false
        stickers.values.toList().forEach { removeSticker(it) }

        // 고른 앱이 없으면 창도 내린다 — 서비스는 남아 다음에 고르면 다시 띄운다 (예외 없음)
        if (apps.isEmpty()) return

        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels
        val size = stickerSize()
        val landscape = isLandscape()
        val step = landingStep(size)
        val startY = (screenH * 0.38f).toInt()

        // ① 자리부터 모두 정한다 — 이 방향(세로/가로)에 저장해 둔 자리를 쓰고,
        //    저장이 없는 스티커만 이미 놓인 자리와 겹치지 않는 빈 자리에 세운다 (v1.0.37)
        val taken = ArrayList<IntArray>(apps.size)
        val targets = apps.map { (pkg, _) ->
            val saved = settings.floatStickerPosition(pkg, landscape)
            val spot = if (saved != null) {
                EdgeSnap.clamp(saved.first, saved.second, size, screenW, screenH, margin())
            } else {
                EdgeSnap.landingSlot(
                    occupied = taken,
                    iconSize = size,
                    screenWidth = screenW,
                    screenHeight = screenH,
                    startY = startY,
                    step = step,
                    margin = margin()
                )
            }
            taken.add(intArrayOf(spot.first, spot.second, size, size))
            spot
        }
        // ② 예전에 몰려 저장된 자리가 있으면 저장값은 그대로 두고 화면에서만 떼어 놓는다
        val settled = EdgeSnap.separate(targets, size, screenW, screenH, step, margin())

        apps.forEachIndexed { index, (pkg, label) ->
            val view = LayoutInflater.from(themed()).inflate(R.layout.view_float_app, null)
            val icon = view.findViewById<ImageView>(R.id.appStickerIcon)
            runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(pkg)) }
            scaleAppSticker(view, size)
            view.contentDescription = "$label 열기"

            val (x, y) = settled[index]
            // 처음 놓은 자리는 그 방향의 자리로 기억해 둔다 — 다음에 회전해 돌아와도 같은 자리에 선다
            if (settings.floatStickerPosition(pkg, landscape) == null) {
                settings.setFloatStickerPosition(pkg, x, y, landscape)
            }
            val sticker = Sticker(pkg, view, newParams(size, x, y), size)
            attachTouch(sticker) { launchApp(pkg) }
            addSticker(sticker)
        }
    }

    /** 지금 감시 중인(=스티커로 띄울) 앱들 — 이름 사전순 */    private fun selectedApps(): List<Pair<String, String>> {
        val pm = packageManager
        // v1.1.4 — QUERY_ALL_PACKAGES 가 없어서, 돌려받는 목록은 매니페스트 `<queries>` 에 적은 앱뿐이다.
        //  목록에 없는 앱은 스티커로 뜨지 않는다 (아이콘·실행 인텐트를 읽을 수 없으므로)
        return runCatching {
            pm.getInstalledApplications(0)
                .asSequence()
                .filter { it.packageName != packageName }
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                .map { info ->
                    info.packageName to runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName)
                }
                .filter { (pkg, label) -> settings.isStickerApp(pkg, label) }
                .sortedBy { it.second }
                .take(MAX_APP_STICKERS)
                .toList()
        }.getOrDefault(emptyList())
    }

    /**
     * 스티커 하나에 **꾹 눌러 끌기 + 탭** 을 붙인다.
     *
     * v1.0.48 — **꾹 눌러야 움직인다.** 예전에는 손가락이 터치 슬롭(몇 dp)만 넘어도 곧바로 끌기로 바뀌어,
     * 그냥 누르려다 손가락이 살짝 흔들리기만 해도 스티커가 따라 움직였다
     * (사용자: `"지금은 살짝만 움직여도 따라 움직여 버린다"`).
     * 이제 [StickerPress.LONG_PRESS_MS] (400ms) 동안 꾹 누르기가 확정된 **뒤에만** 끌기가 시작되고,
     * 확정되는 순간 짧은 진동(LONG_PRESS)과 아이콘이 살짝 커지는 표시로 알려 준다.
     *
     * - 짧게 탭 → 그 앱으로 전환 (예전과 같다)
     * - 꾹 누른 뒤 끌기 → 스티커 이동, 손을 떼면 그 자리를 저장
     * - 꾹 눌렀다가 **움직이지 않고** 떼기 → 설정 (예전 `길게 누르면 설정`)
     * - 꾹 누르기 전에 손가락이 슬롭을 넘겨 미끄러지면 → 아무 일도 하지 않는다
     *   (탭으로 치지 않으므로 앱이 잘못 열리지도, 스티커가 움직이지도 않는다)
     *
     * 누르고 있는 상태 규칙은 [StickerPress] 에 있고, 여기서는 그 상태에 맞춰
     * 타이머·진동·창 이동만 한다.
     */
    @SuppressLint("ClickableViewAccessibility")
    internal fun attachTouch(sticker: Sticker, onTap: () -> Unit) {
        val view = sticker.view
        val params = sticker.params
        val icon = view.findViewById<ImageView>(R.id.appStickerIcon)
        val press = StickerPress(slop = ViewConfiguration.get(this).scaledTouchSlop.toFloat())
        val handler = Handler(Looper.getMainLooper())
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0

        /** 아이콘 크기 표시 — 꾹 누르기 확정이면 살짝 크게, 아니면 원래대로 */
        fun showArmed(on: Boolean) {
            if (icon == null || !view.isAttachedToWindow) return
            val scale = if (on) StickerPress.ARMED_SCALE else 1f
            icon.animate().scaleX(scale).scaleY(scale).setDuration(90L).start()
        }

        /** 꾹 누르기 확정 — 짧은 진동 + 살짝 커짐 */
        fun arm() {
            if (!press.arm()) return
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showArmed(true)
        }

        fun resetPress() {
            handler.removeCallbacksAndMessages(null)
            if (press.armed) showArmed(false)
            press.cancel()
        }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    press.down()
                    // 이 시간이 지나기 전에는 손가락이 움직여도 스티커가 따라오지 않는다
                    handler.postDelayed({ arm() }, StickerPress.LONG_PRESS_MS)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!press.move(dx, dy)) {
                        // 꾹 누르기 전 — 슬롭을 넘겨 미끄러지면 꾹 누르기와 탭을 모두 취소한다
                        if (press.slipped) handler.removeCallbacksAndMessages(null)
                        return@setOnTouchListener true
                    }
                    if (settings.floatIconLocked) return@setOnTouchListener true
                    val metrics = resources.displayMetrics
                    val (x, y) = EdgeSnap.clamp(
                        (startX + dx).toInt(),
                        (startY + dy).toInt(),
                        sticker.size,
                        metrics.widthPixels,
                        metrics.heightPixels,
                        margin()
                    )
                    if (x != params.x || y != params.y) moveTo(sticker, x, y, save = false)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val release = press.release()
                    resetPress()
                    when (release) {
                        StickerPress.Release.MOVE -> if (!settings.floatIconLocked) {
                            settings.setFloatStickerPosition(sticker.key, params.x, params.y, isLandscape())
                        }
                        // 꾹 눌렀다가 움직이지 않고 뗐다 — 설정 (예전 `길게 누르면 설정`)
                        StickerPress.Release.SETTINGS -> openSettings()
                        StickerPress.Release.LAUNCH -> onTap()
                        StickerPress.Release.NOTHING -> Unit
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    resetPress()
                    true
                }

                else -> false
            }
        }
    }

    private fun newParams(size: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        size,
        size,
        // 접근성 서비스가 살아 있으면 통화 화면(InCallUI) 위에도 보이는 창으로 띄운다 (v1.0.45)
        if (overlayHost != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        this.x = x
        this.y = y
    }

    /** 스티커 창을 빌려 줄 곳 — 접근성 서비스가 살아 있으면 그쪽, 아니면 앱 오버레이 (v1.0.45) */
    private val overlayHost: CallCaptureService? get() = CallCaptureService.overlayHost()

    private fun addSticker(sticker: Sticker) {
        // 창 하나가 실패해도(권한 회수·창 개수 제한) 나머지 스티커와 서비스는 그대로 둔다
        val host = overlayHost
        val added = if (host != null) {
            host.addOverlayView(sticker.view, sticker.params)
        } else {
            runCatching { windowManager.addView(sticker.view, sticker.params) }.isSuccess
        }
        if (!added) return
        sticker.view.alpha = settings.floatIconAlpha
        stickers[sticker.key] = sticker
    }

    private fun removeSticker(sticker: Sticker) {
        stickers.remove(sticker.key)
        val host = overlayHost
        if (host != null) host.removeOverlayView(sticker.view)
        else runCatching { windowManager.removeViewImmediate(sticker.view) }
    }

    private fun moveTo(sticker: Sticker, x: Int, y: Int, save: Boolean, landscape: Boolean = isLandscape()) {
        sticker.params.x = x
        sticker.params.y = y
        val host = overlayHost
        if (host != null) host.updateOverlayLayout(sticker.view, sticker.params)
        else runCatching { windowManager.updateViewLayout(sticker.view, sticker.params) }
        if (save) settings.setFloatStickerPosition(sticker.key, x, y, landscape)
    }

    /** 앱 스티커의 아이콘을 원 안에 꼭 맞게(정사각형) 앉힌다 — 여백은 사방 같은 값 */
    private fun scaleAppSticker(view: View, size: Int) {
        val pad = (size * 0.16f).toInt().coerceAtLeast(dp(2f))
        view.setPadding(pad, pad, pad, pad)
    }

    private fun stickerSize(): Int = dp(settings.floatIconSizeDp.toFloat())

    /**
     * 크기·투명도만 바꿔서 **다시 띄우지 않고** 그 자리에서 적용한다.
     * 설정의 슬라이더를 움직이는 순간마다 불린다.
     */
    private fun applyStickerStyle() {
        val metrics = resources.displayMetrics
        val alpha = settings.floatIconAlpha
        val newSize = stickerSize()
        val landscape = isLandscape()
        val list = stickers.values.toList()
        if (list.isEmpty()) return

        list.forEach { sticker ->
            sticker.view.alpha = alpha
            if (newSize != sticker.size) {
                sticker.size = newSize
                sticker.params.width = newSize
                sticker.params.height = newSize
                scaleAppSticker(sticker.view, newSize)
            }
        }
        // 커진 아이콘이 서로 붙지 않게 화면 안에서만 떼어 놓고, 지금 방향의 자리로 저장한다
        val settled = EdgeSnap.separate(
            positions = list.map { it.params.x to it.params.y },
            iconSize = newSize,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            step = landingStep(newSize),
            margin = margin()
        )
        list.forEachIndexed { index, sticker ->
            val (x, y) = settled[index]
            moveTo(sticker, x, y, save = true, landscape = landscape)
        }
    }

    /**
     * 화면 방향이 바뀌었을 때(회전·분할 화면) 모든 스티커를 다시 앉힌다 — **저장은 하지 않는다** (v1.0.37).
     *
     * 예전에는 여기서 `save = true` 로 당겨진 좌표를 그대로 저장해서, 가로 화면에서 한쪽으로 몰린 자리가
     * 세로 화면 자리까지 덮어썼다(사용자: `"세로로있다가 옆으로해다가다시오면그러더라고"`).
     * 이제 이 방향에서 마지막으로 둔 자리가 있으면 그 자리로 돌아가고, 없으면 화면 안으로만 당긴 뒤
     * 겹친 것만 서로 떼어 놓는다. 세로·가로 자리는 따로 저장되므로 서로 해치지 않는다.
     */
    private fun refitToScreen() {
        val list = stickers.values.toList()
        if (list.isEmpty()) return
        val metrics = resources.displayMetrics
        val landscape = isLandscape()
        val size = list.maxOf { it.size }
        val step = landingStep(size)
        val taken = ArrayList<IntArray>(list.size)
        val targets = list.map { sticker ->
            val saved = settings.floatStickerPosition(sticker.key, landscape)
            val spot = if (saved != null) {
                EdgeSnap.clamp(
                    saved.first, saved.second, size,
                    metrics.widthPixels, metrics.heightPixels, margin()
                )
            } else {
                // 이 방향에 자리를 아직 기억해 두지 않았으면 지금 자리 근처의 빈 곳에 세운다
                EdgeSnap.landingSlot(
                    occupied = taken,
                    iconSize = size,
                    screenWidth = metrics.widthPixels,
                    screenHeight = metrics.heightPixels,
                    startY = sticker.params.y,
                    step = step,
                    margin = margin()
                )
            }
            taken.add(intArrayOf(spot.first, spot.second, size, size))
            spot
        }
        val settled = EdgeSnap.separate(
            positions = targets,
            iconSize = size,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            step = step,
            margin = margin()
        )
        list.forEachIndexed { index, sticker ->
            val (x, y) = settled[index]
            moveTo(sticker, x, y, save = false)
        }
    }

    /** 세로·가로 어느 쪽인지 — 스티커 자리를 방향별로 나눠 기억한다 (v1.0.37) */
    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** 기본 배치 간격 — 아이콘이 52dp 보다 커지면 `아이콘 + 10dp` 로 벌려 겹치지 않게 한다 (v1.0.37) */
    private fun landingStep(size: Int): Int =
        EdgeSnap.landingStep(size, dp(SPACING_DP), dp(STICKER_GAP_DP))

    private fun launchApp(packageName: String) {
        val intent = runCatching { packageManager.getLaunchIntentForPackage(packageName) }.getOrNull()
            ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
    }

    private fun margin(): Int = dp(8f)

    // ------------------------------------------------------------- 동작

    /** 길게 누르면 설정 — 스티커가 어디 있든 설정 화면으로 간다 */
    private fun openSettings() {
        val intent = Intent(this, com.youngsu.daeriledger.ui.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(com.youngsu.daeriledger.ui.MainActivity.EXTRA_OPEN_TAB, "settings")
        runCatching { startActivity(intent) }
    }

    // ------------------------------------------------------- 콜 알림 받기

    override fun onSeenCall(call: SeenCall, ride: Ride?) {
        // v1.0.38 — 화면 위에 뜨는 3초 칩을 없앴다.
        // 사용자: "이런 글씨 안 뜨게 해달라고 했는데" — 로지/콜마너 분할 `오더` 목록 위로
        // `자동 입력 20:20출 / 금곡동 식구 → 정자동 동…` 칩이 떠서 콜 목록을 가렸다.
        // 잡은 콜은 상단 알림과 앱 안 `떴던 콜` 목록으로만 알린다. **스티커 아이콘은 그대로 둔다.**
    }

    /**
     * 스티커 위 3초 칩을 띄울지 — **v1.0.38 부터는 어떤 콜에도 띄우지 않는다** (사용자 요청).
     * 규칙만 남겨 두어 테스트가 "칩이 없다" 는 행동을 고정한다.
     */
    internal fun shouldShowChip(call: SeenCall, ride: Ride?): Boolean = false
}
