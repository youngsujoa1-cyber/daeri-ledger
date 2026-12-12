package com.youngsu.daeriledger.overlay

import android.app.NotificationManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.auto.CallNotifier
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.MainActivity
import com.youngsu.daeriledger.ui.settings.StickerStyleDialog
import com.youngsu.daeriledger.util.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 어플 스티커 — v1.0.35 에서 잡은 문제와 v1.0.36 에서 없앤 것을 함께 고정한다.
 *
 * 1. **대리장부 스티커를 누르면 스티커가 전부 사라짐** — 서비스에는 테마가 없어
 *    `?attr/selectableItemBackground` 를 쓰는 미니 팝업 레이아웃 인플레이트가 죽었다.
 * 2. **스티커가 위아래로 찌그러진 타원** — 창 크기와 아이콘 여백이 정사각형이 아니었다.
 * 3. **크기·투명도 조절** — 슬라이더를 움직이면 저장되고 미리보기·떠 있는 스티커에 반영된다.
 * 4. **v1.0.36 대리장부 Pro 동그라미 스티커 제거** — 사용자 `"이거없애줘파란부분"`.
 *    이제 화면에는 `앱 고르기` 에서 고른 대리 앱 아이콘만 뜬다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class FloatingStickerTest {

    private fun service(): FloatingIconService =
        Robolectric.buildService(FloatingIconService::class.java).create().get()

    private fun iconParams(wm: WindowManager, x: Int = 900, y: Int = 800): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            120,
            120,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }

    private fun sampleCall(): SeenCall = SeenCall(
        id = 1L,
        capturedAt = System.currentTimeMillis(),
        programId = "kakao",
        programLabel = "카카오T 대리",
        fromPlace = "정자동",
        toPlace = "역삼역",
        amount = 45_000,
        status = CallStatus.ASSIGNED
    )

    // ---------------------------------------------------- 1. 서비스에서 팝업

    @Test
    fun `서비스 컨텍스트에서도 미니 팝업이 크래시 없이 뜬다`() {
        val service = service()
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val icon = View(service)

        val popup = MiniCallPopup(
            context = service, // 서비스에는 테마가 없다 — 여기서 예전엔 InflateException 으로 죽었다
            windowManager = wm,
            calls = listOf(sampleCall()),
            summary = "잡은 콜 1 · 떴던 콜 0 (오늘)",
            onOpenList = {},
            onCallClick = {},
            onEnter = {},
            onDismiss = {},
            locked = false,
            onToggleLock = { false }
        )

        val shown = popup.show(icon, iconParams(wm), service.dp(8f))

        assertTrue("팝업이 떠야 해요", shown)
        assertTrue(popup.isShowing)
        popup.dismiss()
        assertFalse(popup.isShowing)
    }

    @Test
    fun `미니 팝업 안에 잡은 콜의 경로와 금액이 보인다`() {
        val service = service()
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val popup = MiniCallPopup(
            context = service,
            windowManager = wm,
            calls = listOf(sampleCall()),
            summary = "잡은 콜 1 · 떴던 콜 0 (오늘)",
            onOpenList = {},
            onCallClick = {}
        )
        assertTrue(popup.show(View(service), iconParams(wm), service.dp(8f)))

        val texts = Strings.of(popup.shownView)
        // 경로는 지명마다 칸을 나눠 그린다 (v1.0.54) — 화살표와 함께 이어 붙여 확인한다
        assertTrue("정자동 → 역삼역 이 보여야 해요: $texts", texts.joinToString(" ").contains("정자동 → 역삼역"))
        assertTrue("45,000원 이 보여야 해요", texts.any { it.contains("45,000") })
        popup.dismiss()
    }

    // ------------------------------- 2. v1.0.36 — 대리장부 동그라미 제거

    @Test
    fun `대리장부 Pro 동그라미 스티커는 코드에서 사라졌다`() {
        // 사용자: 실기기 캡처의 파란 동그라미(숫자 배지)를 `"이거없애줘파란부분"` 이라고 했다
        // 화면에 뜨는 스티커는 **고른 앱 아이콘뿐** — 대리장부 스티커·배지·미니 팝업의 흔적이 없어야 한다
        val fields = FloatingIconService::class.java.declaredFields.map { it.name }
        assertFalse("숫자 배지(badgeView)가 남아 있으면 안 돼요", fields.contains("badgeView"))
        assertFalse("대리장부 스티커 키(PRO_KEY)가 남아 있으면 안 돼요", fields.contains("PRO_KEY"))
        assertFalse("동그라미를 누르면 열리던 팝업(popup)이 남아 있으면 안 돼요", fields.contains("popup"))

        // 앱 스티커는 설정한 크기 그대로 뜬다 (예전 86% 축소 없음)
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        settings.floatIconSizeDp = 52
        val root = StickerStyleDialog(activity, settings) {}.build()
        val stack = root.findViewById<LinearLayout>(R.id.stylePreviewStack)
        assertEquals("미리보기는 앱 스티커 하나", 1, stack.childCount)
        assertEquals(activity.dp(52f), stack.getChildAt(0).layoutParams.width)
    }

    // ---------------------------------------------- 3. 스티커는 정사각형

    @Test
    fun `앱 스티커는 정사각형으로 뜬다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val inflater = LayoutInflater.from(activity)

        val size = activity.dp(44f)
        val view = inflater.inflate(R.layout.view_float_app, null)
        val exact = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        view.measure(exact, exact)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        assertEquals("너비", size, view.measuredWidth)
        assertEquals("높이", size, view.measuredHeight)
        val icon = view.findViewById<ImageView>(R.id.appStickerIcon)
        // 아이콘도 정사각형으로 앉는다 (찌그러진 타원 금지)
        assertEquals(icon.measuredWidth, icon.measuredHeight)
    }

    @Test
    fun `앱 스티커의 아이콘 여백은 사방이 같다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        settings.floatIconSizeDp = 52
        val root = StickerStyleDialog(activity, settings) {}.build()
        val stack = root.findViewById<LinearLayout>(R.id.stylePreviewStack)
        val app = stack.getChildAt(0)

        assertEquals(app.paddingLeft, app.paddingRight)
        assertEquals(app.paddingTop, app.paddingBottom)
        assertEquals(app.paddingLeft, app.paddingTop)
        assertTrue(app.paddingLeft > 0)

        val lp = app.layoutParams as LinearLayout.LayoutParams
        assertEquals("미리보기 너비/높이", lp.width, lp.height)
    }

    // ------------------------------------------- 4. 슬라이더 = 바로 저장

    @Test
    fun `크기 슬라이더를 움직이면 바로 저장되고 미리보기가 커진다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        settings.floatIconSizeDp = 40
        var changed = 0
        val root = StickerStyleDialog(activity, settings) { changed++ }.build()

        val slider = root.findViewById<com.google.android.material.slider.Slider>(R.id.styleSizeSlider)
        slider.value = 60f

        assertEquals(60, settings.floatIconSizeDp)
        assertEquals(1, changed) // 떠 있는 스티커에 바로 반영하라고 알렸다
        val stack = root.findViewById<LinearLayout>(R.id.stylePreviewStack)
        val appLp = stack.getChildAt(0).layoutParams
        assertEquals(activity.dp(60f), appLp.width)
        assertEquals("너비와 높이가 같아야 한다 (찌그러짐 금지)", appLp.width, appLp.height)
    }

    @Test
    fun `투명도 슬라이더를 움직이면 바로 저장되고 미리보기가 옅어진다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        val root = StickerStyleDialog(activity, settings) {}.build()

        root.findViewById<com.google.android.material.slider.Slider>(R.id.styleAlphaSlider).value = 50f

        assertEquals(0.5f, settings.floatIconAlpha, 0.001f)
        val stack = root.findViewById<LinearLayout>(R.id.stylePreviewStack)
        assertEquals(0.5f, stack.getChildAt(0).alpha, 0.01f)
        val summary = root.findViewById<TextView>(R.id.styleSummary).text.toString()
        assertTrue("미리보기 설명에 투명도가 보여야 해요: $summary", summary.contains("50%"))
    }

    @Test
    fun `저장된 크기와 투명도로 창을 열면 슬라이더가 그 값에서 시작한다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        settings.floatIconSizeDp = 54
        settings.floatIconAlpha = 0.75f

        val root = StickerStyleDialog(activity, settings) {}.build()

        assertEquals(54f, root.findViewById<com.google.android.material.slider.Slider>(R.id.styleSizeSlider).value, 0.01f)
        assertEquals(75f, root.findViewById<com.google.android.material.slider.Slider>(R.id.styleAlphaSlider).value, 0.01f)
        assertEquals(settings.floatIconAlpha, 0.75f, 0.001f)
    }

    // ------------------------------------------ 스티커 자리 · 값 범위 저장

    @Test
    fun `스티커마다 자리를 따로 저장한다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        settings.clearFloatStickerPositions()

        assertNull(settings.floatStickerPosition("com.kakao.wheel.driver"))
        settings.setFloatStickerPosition("com.kakao.wheel.driver", 300, 400)
        settings.setFloatStickerPosition("com.callmanerdriver2sharp1", 310, 500)
        settings.setFloatStickerPosition("com.mydriver.roji", 42, 84)

        assertEquals(300 to 400, settings.floatStickerPosition("com.kakao.wheel.driver"))
        assertEquals(310 to 500, settings.floatStickerPosition("com.callmanerdriver2sharp1"))
        assertEquals(42 to 84, settings.floatStickerPosition("com.mydriver.roji"))
        assertNull(settings.floatStickerPosition("com.not.installed"))

        settings.clearFloatStickerPositions()
        assertNull(settings.floatStickerPosition("com.kakao.wheel.driver"))
    }

    @Test
    fun `세로에서 둔 자리는 가로에서 옮겨도 망가지지 않는다`() {
        // 사용자: "세로로있다가 옆으로해다가다시오면그러더라고"
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        settings.clearFloatStickerPositions()
        val pkg = "com.mydriver.roji"

        settings.setFloatStickerPosition(pkg, 900, 800) // 세로
        settings.setFloatStickerPosition(pkg, 1400, 300, landscape = true) // 가로

        assertEquals(900 to 800, settings.floatStickerPosition(pkg))
        assertEquals(1400 to 300, settings.floatStickerPosition(pkg, landscape = true))

        // 가로에서 한 번 더 옮겨도 세로로 돌아왔을 때 자리는 그대로다
        settings.setFloatStickerPosition(pkg, 1500, 500, landscape = true)
        assertEquals(900 to 800, settings.floatStickerPosition(pkg))
        assertEquals(1500 to 500, settings.floatStickerPosition(pkg, landscape = true))

        settings.clearFloatStickerPositions()
    }

    @Test
    fun `스티커 줄 맞추기는 세로·가로 자리를 모두 지운다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)
        val pkg = "com.kakao.wheel.driver"

        settings.setFloatStickerPosition(pkg, 10, 20)
        settings.setFloatStickerPosition(pkg, 30, 40, landscape = true)
        settings.setFloatStickerPosition(AppSettings.FLOAT_KEY_PRO, 50, 60)
        settings.setFloatStickerPosition(AppSettings.FLOAT_KEY_PRO, 70, 80, landscape = true)

        settings.clearFloatStickerPositions()

        assertNull(settings.floatStickerPosition(pkg))
        assertNull(settings.floatStickerPosition(pkg, landscape = true))
        assertNull(settings.floatStickerPosition(AppSettings.FLOAT_KEY_PRO))
        assertNull(settings.floatStickerPosition(AppSettings.FLOAT_KEY_PRO, landscape = true))
    }

    @Test
    fun `크기와 투명도는 정한 범위 안에서만 저장된다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val settings = AppSettings.get(activity)

        settings.floatIconSizeDp = 200
        assertEquals(AppSettings.FLOAT_SIZE_MAX, settings.floatIconSizeDp)
        settings.floatIconSizeDp = 10
        assertEquals(AppSettings.FLOAT_SIZE_MIN, settings.floatIconSizeDp)

        settings.floatIconAlpha = 3f
        assertEquals(1.0f, settings.floatIconAlpha, 0.001f)
        settings.floatIconAlpha = 0.05f
        assertEquals(0.25f, settings.floatIconAlpha, 0.001f)
    }

    // ------------------------------------------------ 알림 채널 (서비스 생존)

    @Test
    fun `어플 스티커 알림 채널은 포그라운드에 안전한 중요도로 만들어진다`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        CallNotifier.ensureChannels(context)
        CallNotifier.ensureFloatChannelUsable(context)

        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel(CallNotifier.CHANNEL_FLOAT)
        assertNotNull("미니 아이콘 채널이 있어야 해요", channel)
        // MIN 은 포그라운드 알림으로 인정받지 못하는 기기가 있어 LOW 로 둔다
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)

        val notification = CallNotifier.buildFloatNotification(context)
        assertNotNull(notification)
        assertEquals(CallNotifier.CHANNEL_FLOAT, notification.channelId)
    }

    // ------------------- v1.0.64 — 홈 화면 아이콘 숫자 배지

    @Test
    fun `v1_0_64 - 자동 입력 채널은 아이콘 숫자 배지를 켜지 않는다`() {
        // 실기기 캡처 `51332` — `대리장부 Pro` 아이콘 위에 주황색 `4` 가 떴다
        val context = ApplicationProvider.getApplicationContext<Context>()
        CallNotifier.ensureChannels(context)

        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel(CallNotifier.CHANNEL_AUTO)
        assertNotNull("자동 입력 채널이 있어야 해요", channel)
        assertFalse("자동 입력 채널이 아이콘 배지를 켜 둡니다", channel.canShowBadge())
        // 알림 자체는 그대로 (단추 달린 기본 중요도 알림)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertFalse("미니 아이콘 채널도 배지를 켜지 않아요", nm.getNotificationChannel(CallNotifier.CHANNEL_FLOAT).canShowBadge())
        // 덮어 설치한 폰에 남아 있던 예전 채널(배지 켜짐)은 지운다
        assertNull("예전 자동 입력 채널이 남아 있어요", nm.getNotificationChannel("auto_entry"))
    }

    // ------------------- 5. v1.0.38 — 화면을 가리는 3초 칩을 아예 없앤다

    @Test
    fun `콜이 잡혀도 스티커 위에 칩을 띄우지 않는다`() {
        // v1.0.37: 떴던 콜만 안 띄웠다  ->  v1.0.38: 어떤 콜도 안 띄운다
        // 사용자: "이런 글씨 안 뜨게 해달라고 했는데" - 로지/콜마너 분할 `오더` 목록 위로
        // `자동 입력 20:20출 / 금곡동 식구 -> 정자동 동...` 칩이 떠서 콜 목록을 가렸다
        val service = service()
        AppSettings.get(service).floatIconEnabled = true

        assertFalse(
            "떴던 콜은 칩 대상이 아니에요",
            service.shouldShowChip(sampleCall().copy(status = CallStatus.DROPPED), null)
        )
        assertFalse("잡은 콜도 칩을 띄우지 않아요", service.shouldShowChip(sampleCall(), null))
        assertFalse(
            "운행 완료 콜도 칩을 띄우지 않아요",
            service.shouldShowChip(sampleCall().copy(status = CallStatus.COMPLETED), null)
        )

        // 어떤 콜을 알려도 화면에 창을 하나도 보태지 않는다
        service.onSeenCall(sampleCall(), null)
        service.onSeenCall(sampleCall().copy(status = CallStatus.COMPLETED), null)
        val chipFields = FloatingIconService::class.java.declaredFields
            .map { it.name }
            .filter { it.contains("chip", ignoreCase = true) }
        assertTrue("칩 창을 다시 만들면 안 돼요: $chipFields", chipFields.isEmpty())
    }

    // --------------------- 6. v1.0.37 — 회전해도 저장된 자리를 덮어쓰지 않는다

    @Test
    fun `회전 정리는 저장된 스티커 자리를 덮어쓰지 않는다`() {
        // 사용자: "세로로있다가 옆으로해다가다시오면그러더라고" — 예전에는 refitToScreen 이 save=true 로
        // 당겨진 좌표를 저장해 세로 자리까지 망가뜨렸다. 이제 화면 안으로만 당기고 저장은 하지 않는다
        val service = service()
        val settings = AppSettings.get(service)
        settings.clearFloatStickerPositions()
        val pkg = "com.mydriver.roji"
        settings.setFloatStickerPosition(pkg, 5000, 9000) // 화면 밖에 저장된(예전에 밀린) 자리

        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = injectSticker(service, pkg, wm, 5000, 9000)
        injectSticker(service, "com.kakao.wheel.driver", wm, 900, 900)

        FloatingIconService::class.java.getDeclaredMethod("refitToScreen")
            .apply { isAccessible = true }
            .invoke(service)

        // 정리는 실제로 돌았다 — 화면 안으로 당겨졌다
        assertTrue("화면 안으로 당겨져야 해요: x=${params.x}", params.x < 5000)
        // 그렇다고 세로 화면 자리를 저장해 덮어쓰지는 않는다
        assertEquals("세로 자리는 그대로여야 해요", 5000 to 9000, settings.floatStickerPosition(pkg))
        settings.clearFloatStickerPositions()
    }

    @Test
    fun `스티커 앱 목록이 비면 예외 없이 떠 있던 창만 내린다`() {
        // 고른 앱이 하나도 없는 상태에서 `스티커 앱 고르기` 를 닫으면 refresh 가 rebuild 를 부른다.
        // 그때 예외가 나면 서비스가 죽어 '계속 중단됨' 창이 뜼다 (v1.0.44 확인)
        val service = service()
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        injectSticker(service, "com.mydriver.roji", wm, 120, 240)

        FloatingIconService::class.java.getDeclaredMethod("rebuildAppStickers")
            .apply { isAccessible = true }
            .invoke(service)

        val field = FloatingIconService::class.java.getDeclaredField("stickers")
            .apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stickers = field.get(service) as Map<Any, Any>
        assertTrue("고른 앱이 없으면 떠 있는 창도 없어야 해요", stickers.isEmpty())
    }

    // -------------------------------------- v1.0.48 꾹 눌러야 끌린다 (실기기 제보)

    /** 스티커 하나를 실제 터치 리스너까지 붙여서 만든다 — 손가락 이벤트를 그대로 넣어 보기 위해 */
    private fun touchableSticker(
        service: FloatingIconService,
        key: String = "com.mydriver.roji",
        x: Int = 300,
        y: Int = 400,
        onTap: () -> Unit
    ): Pair<FloatingIconService.Sticker, WindowManager.LayoutParams> {
        val context = ContextThemeWrapper(service, R.style.Theme_DaeriLedger)
        val view = LayoutInflater.from(context).inflate(R.layout.view_float_app, null)
        val params = iconParams(
            service.getSystemService(Context.WINDOW_SERVICE) as WindowManager,
            x,
            y
        )
        val sticker = FloatingIconService.Sticker(key, view, params, 120)
        service.attachTouch(sticker, onTap)
        return sticker to params
    }

    private fun touch(action: Int, x: Float, y: Float): MotionEvent =
        MotionEvent.obtain(0L, 0L, action, x, y, 0)

    @Test
    fun `v1_0_48 - 살짝 흔들어도 꾹 누르기 전에는 스티커가 움직이지 않고 탭으로 열린다`() {
        val service = service()
        val settings = AppSettings.get(service)
        settings.clearFloatStickerPositions()
        settings.floatIconLocked = false
        var taps = 0
        val (sticker, params) = touchableSticker(service) { taps++ }
        val view = sticker.view

        view.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, 300f, 400f))
        // 손가락이 몇 px 흔들렸다 — 예전에는 이 순간 스티커가 따라 움직였다
        view.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, 306f, 404f))
        assertEquals("꾹 누르기 전에는 x 가 그대로", 300, params.x)
        assertEquals("꾹 누르기 전에는 y 가 그대로", 400, params.y)

        view.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, 306f, 404f))
        assertEquals("짧은 누르기는 그 앱을 연다", 1, taps)
        assertEquals(300, params.x)
    }

    @Test
    fun `v1_0_48 - 꾹 누르지 않고 크게 미끄러지면 앱이 열리지도 스티커가 움직이지도 않는다`() {
        val service = service()
        AppSettings.get(service).floatIconLocked = false
        var taps = 0
        val (sticker, params) = touchableSticker(service) { taps++ }
        val view = sticker.view

        view.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, 300f, 400f))
        view.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, 380f, 440f))
        assertEquals(300, params.x)
        // 타이머가 끝나도 이미 미끄러진 손가락은 꾹 누르기로 확정되지 않는다
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(StickerPress.LONG_PRESS_MS + 100L))
        view.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, 390f, 450f))
        assertEquals(300, params.x)

        view.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, 390f, 450f))
        assertEquals("미끄러진 손은 탭으로 치지 않는다", 0, taps)
        assertEquals(300, params.x)
    }

    @Test
    fun `v1_0_48 - 꾹 누른 뒤에만 손가락을 따라 움직이고 손을 떼면 자리를 저장한다`() {
        val service = service()
        val settings = AppSettings.get(service)
        settings.clearFloatStickerPositions()
        settings.floatIconLocked = false
        var taps = 0
        val (sticker, params) = touchableSticker(service) { taps++ }
        val view = sticker.view

        view.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, 300f, 400f))
        // 400ms 꾹 누르기
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(StickerPress.LONG_PRESS_MS + 50L))
        view.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, 360f, 440f))
        assertEquals("꾹 누른 뒤에는 따라온다", 360, params.x)
        assertEquals(440, params.y)

        view.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, 360f, 440f))
        assertEquals("끌기는 앱을 열지 않는다", 0, taps)
        assertEquals("손을 떼면 그 자리를 기억한다", 360 to 440, settings.floatStickerPosition("com.mydriver.roji"))
        settings.clearFloatStickerPositions()
    }

    /** 서비스의 스티커 목록에 창 하나를 끼워 넣는다 (화면에 실제로 붙이지 않고 자리만 확인) */
    private fun injectSticker(
        service: FloatingIconService,
        key: String,
        wm: WindowManager,
        x: Int,
        y: Int
    ): WindowManager.LayoutParams {
        val stickerClass = FloatingIconService::class.java.declaredClasses
            .first { it.simpleName == "Sticker" }
        val ctor = stickerClass.getDeclaredConstructor(
            String::class.java,
            View::class.java,
            WindowManager.LayoutParams::class.java,
            Int::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val params = iconParams(wm, x, y)
        val sticker = ctor.newInstance(key, View(service), params, 120)

        val field = FloatingIconService::class.java.getDeclaredField("stickers")
            .apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val map = field.get(service) as MutableMap<Any, Any>
        map[key] = sticker
        return params
    }

    /** 화면에 붙은 뷰의 글자를 모아 본다 — 팝업이 실제로 그려졌는지 확인용 */
    private object Strings {
        fun of(root: View?): List<String> {
            val out = ArrayList<String>()
            fun walk(v: View) {
                if (v is TextView) v.text?.toString()?.let { out.add(it) }
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            root?.let { walk(it) }
            return out
        }
    }
}
