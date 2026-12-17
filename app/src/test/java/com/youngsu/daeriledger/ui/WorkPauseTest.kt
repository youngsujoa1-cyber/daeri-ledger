package com.youngsu.daeriledger.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * **운행 중 ↔ 퇴근 (정지)** (v1.1.25) — 사용자 요청(2026-12-18).
 *
 * 확인하는 것:
 * 1. 퇴근할 때 어플 스티커가 켜져 있었는지 기억하고, 켜져 있었으면 끈다
 * 2. `운행 중` 으로 돌아오면 **원래 스티커를 쓰던 사람만** 스티커가 다시 켜진다
 * 3. 스티커를 안 쓰던 기사님은 `운행 중` 을 눌러도 스티커가 켜지지 않는다
 * 4. 앱을 **새로 실행**했을 때만 정지가 풀리고, 다른 앱에 갔다 돌아온 경우(저장 상태가 있는 경우)는 그대로다
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WorkPauseTest {

    private lateinit var context: Context
    private lateinit var settings: AppSettings

    /** 스티커를 실제로 켜고 끈 횟수 — 서비스 대신 세는 함수 */
    private var stickerStarted = 0
    private var stickerStopped = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("daeri_settings", Context.MODE_PRIVATE).edit().clear().commit()
        settings = AppSettings.get(context)
        stickerStarted = 0
        stickerStopped = 0
    }

    private fun stopSticker() { stickerStopped++ }
    private fun startSticker() { stickerStarted++ }

    @Test
    fun `v1_1_25 - 퇴근을 누르면 스티커가 켜져 있던 것을 기억하고 스티커를 끈다`() {
        settings.floatIconEnabled = true

        assertTrue(WorkPause.pauseState(settings, stickerOn = true, stopSticker = ::stopSticker))

        assertTrue("퇴근인데 정지 상태가 아니에요", settings.workPaused)
        assertTrue("스티커가 켜져 있었는데 기억하지 못했어요", settings.stickerWasOnBeforePause)
        assertFalse("스티커를 끄지 않았어요", settings.floatIconEnabled)
        assertEquals("오버레이 서비스를 내리지 않았어요", 1, stickerStopped)
    }

    @Test
    fun `v1_1_25 - 스티커를 안 쓰던 사람이 퇴근하면 켬 설정은 건드리지 않는다`() {
        settings.floatIconEnabled = false

        WorkPause.pauseState(settings, stickerOn = false, stopSticker = ::stopSticker)

        assertTrue(settings.workPaused)
        assertFalse("안 쓰던 스티커를 기억해 뒀어요", settings.stickerWasOnBeforePause)
        assertEquals("안 쓰던 스티커를 내리려 했어요", 0, stickerStopped)
    }

    @Test
    fun `v1_1_25 - 스티커를 쓰던 사람은 운행 중으로 돌아오면 스티커가 다시 켜진다`() {
        settings.floatIconEnabled = true
        WorkPause.pauseState(settings, stickerOn = true, stopSticker = ::stopSticker)

        assertFalse(WorkPause.resumeState(settings, startSticker = ::startSticker))

        assertFalse("운행 중인데 정지 상태가 남아 있어요", settings.workPaused)
        assertTrue("쓰던 스티커가 다시 켜지지 않았어요", settings.floatIconEnabled)
        assertEquals("스티커를 다시 띄우지 않았어요", 1, stickerStarted)
    }

    @Test
    fun `v1_1_25 - 스티커를 안 쓰던 사람은 운행 중을 눌러도 스티커가 켜지지 않는다`() {
        settings.floatIconEnabled = false
        WorkPause.pauseState(settings, stickerOn = false, stopSticker = ::stopSticker)

        WorkPause.resumeState(settings, startSticker = ::startSticker)

        assertFalse(settings.workPaused)
        assertFalse("안 쓰던 스티커가 켜졌어요", settings.floatIconEnabled)
        assertEquals("안 쓰던 스티커를 띄웠어요", 0, stickerStarted)
    }

    @Test
    fun `v1_1_25 - 앱을 새로 실행하면 퇴근 상태가 풀리고 스티커가 되살아난다`() {
        settings.floatIconEnabled = true
        WorkPause.pauseState(settings, stickerOn = true, stopSticker = ::stopSticker)

        // 앱을 다시 켰다 (savedInstanceState == null)
        assertTrue(WorkPause.resumeOnLaunch(savedStateMissing = true, settings, ::startSticker))

        assertFalse("앱을 다시 켰는데 퇴근 상태가 남아 있어요", settings.workPaused)
        assertTrue("쓰던 스티커가 앱을 다시 켰을 때 안 돌아왔어요", settings.floatIconEnabled)
        assertEquals(1, stickerStarted)
    }

    @Test
    fun `v1_1_25 - 앱을 새로 켜도 스티커를 안 쓰던 사람은 스티커가 꺼진 채 운행 중이 된다`() {
        settings.floatIconEnabled = false
        WorkPause.pauseState(settings, stickerOn = false, stopSticker = ::stopSticker)

        assertTrue(WorkPause.resumeOnLaunch(savedStateMissing = true, settings, ::startSticker))

        assertFalse(settings.workPaused)
        assertFalse("안 쓰던 스티커가 앱을 켤 때 켜졌어요", settings.floatIconEnabled)
        assertEquals(0, stickerStarted)
    }

    @Test
    fun `v1_1_25 - 다른 앱에 잠깐 갔다 돌아온 경우에는 퇴근 상태가 풀리지 않는다`() {
        settings.floatIconEnabled = true
        WorkPause.pauseState(settings, stickerOn = true, stopSticker = ::stopSticker)

        // 화면 회전·백그라운드 복귀처럼 저장 상태가 있는 onCreate (savedInstanceState != null)
        assertFalse(WorkPause.resumeOnLaunch(savedStateMissing = false, settings, ::startSticker))
        // onResume 은 정지 상태를 건드리지 않는다 — 아무것도 부르지 않는다
        assertTrue("돌아왔다는 것만으로 퇴근 상태가 풀렸어요", settings.workPaused)
        assertFalse(settings.floatIconEnabled)
        assertEquals(0, stickerStarted)
    }

    @Test
    fun `v1_1_25 - 퇴근하지 않았으면 앱을 새로 켜도 아무것도 바꾸지 않는다`() {
        settings.floatIconEnabled = false

        assertFalse(WorkPause.resumeOnLaunch(savedStateMissing = true, settings, ::startSticker))

        assertFalse(settings.workPaused)
        assertFalse("안 쓰던 스티커를 켰어요", settings.floatIconEnabled)
        assertEquals(0, stickerStarted)
    }

    @Test
    fun `v1_1_25 - 퇴근 상태는 앱을 껐다 켜도 설정에 남아 있다`() {
        WorkPause.pauseState(settings, stickerOn = false, stopSticker = ::stopSticker)
        // AppSettings 는 같은 SharedPreferences 를 보므로 새로 읽어도 그대로다
        assertTrue(AppSettings.get(context).workPaused)
        assertFalse(AppSettings.get(context).stickerWasOnBeforePause)
    }
}
