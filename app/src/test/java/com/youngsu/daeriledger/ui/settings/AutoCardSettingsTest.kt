package com.youngsu.daeriledger.ui.settings

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 설정 화면의 `자동 콜카드` · `어플 스티커` 구역.
 *
 * 사용자가 `"어플스티커도 너무어려워"` 라고 해서 v1.0.34 에 **카드 한 장 + 큰 단추 세 개**로 줄였다.
 * 그 화면이 실제로 그려지고, 단추·토글이 저장값을 바꾸는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class AutoCardSettingsTest {

    private fun openSettings(): Pair<MainActivity, SettingsScreen> {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        val screen = SettingsScreen(activity)
        screen.refresh()
        return activity to screen
    }

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) {
                v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun switches(root: View): List<MaterialSwitch> {
        val out = ArrayList<MaterialSwitch>()
        fun walk(v: View) {
            if (v is MaterialSwitch && v.visibility == View.VISIBLE) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun buttons(root: View): List<MaterialButton> {
        val out = ArrayList<MaterialButton>()
        fun walk(v: View) {
            if (v is MaterialButton) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun column(screen: SettingsScreen): LinearLayout =
        screen.view.findViewById(R.id.settingsColumn)

    /** 설정 목록에서 이 글자가 들어 있는 **누를 수 있는** 줄(카드·단추) 하나 */
    private fun rowWith(screen: SettingsScreen, keyword: String): View? {
        val column = column(screen)
        for (i in 0 until column.childCount) {
            val child = column.getChildAt(i)
            if (!child.isClickable) continue
            if (texts(child).any { it.contains(keyword) }) return child
        }
        return null
    }

    @Test
    fun `자동 콜카드는 핵심 세 가지만 보여 준다`() {
        val (_, screen) = openSettings()
        val all = texts(screen.view)
        assertTrue(all.any { it == "자동 콜카드" })
        assertTrue(all.any { it == "어플 스티커" })
        // 핵심 — 접근성 상태 / 떴던 콜 목록 / 배차되면 자동 입력
        assertTrue(all.any { it.contains("접근성 서비스") })
        assertTrue(all.any { it.contains("떴던 콜 목록 보기") })
        assertTrue(all.any { it.contains("배차되면 자동 입력") })
        // 예전에 길게 늘어서 있던 항목은 접혀 있다
        assertFalse(all.any { it.contains("제한된 설정 허용") })
        assertFalse(all.any { it.contains("아이콘 크기") })
        assertFalse(all.any { it.contains("떴던 콜 기록") })
        // `모든 앱에서 인식` 은 아예 없다 — 실수로 켜면 홈·카톡까지 읽히기 때문
        assertFalse(all.any { it.contains("모든 앱에서 인식") })
    }

    @Test
    fun `어플 스티커는 카드 한 장과 큰 단추 다섯 개다`() {
        val (_, screen) = openSettings()
        val all = texts(screen.view)
        assertTrue(all.any { it.startsWith("스티커 앱 고르기") })
        assertTrue(all.any { it == "위치 고정 ON" || it == "위치 고정 OFF" })
        assertTrue(all.any { it == "어플 스티커 시작" || it == "어플 스티커 끄기" })
        // 큰 단추는 모두 눌러야 하므로 MaterialButton 으로 그려진다
        val labels = buttons(screen.view).map { it.text.toString() }
        assertTrue(labels.any { it.startsWith("스티커 앱 고르기") })
        assertTrue(labels.any { it == "위치 고정 ON" || it == "위치 고정 OFF" })
        assertTrue(labels.any { it == "어플 스티커 시작" || it == "어플 스티커 끄기" })
        // 크기·투명도도 접힌 세부 설정이 아니라 바로 누를 수 있는 큰 단추다 (v1.0.35)
        assertTrue(labels.any { it.startsWith("크기 · 투명도") })
        // v1.0.37 — 몰린 스티커를 한 번에 다시 세우는 단추
        assertTrue(labels.any { it == "스티커 줄 맞추기" })
    }

    @Test
    fun `자동 콜카드에는 콜 감지 앱 고르기가 없고 스티커 앱 고르기만 남는다`() {
        val (_, screen) = openSettings()
        val labels = buttons(screen.view).map { it.text.toString() }
        // v1.0.44 — 대리 앱은 알아서 찾으므로 고르기 단추를 없앴다
        assertFalse(labels.any { it.startsWith("콜 감지 앱 고르기") })
        assertTrue(labels.any { it.startsWith("스티커 앱 고르기") })

        // `스티커 앱 고르기` 는 어플 스티커 구역에 그대로 있다
        val column = column(screen)
        val rows = (0 until column.childCount).map { texts(column.getChildAt(it)).joinToString(" ") }
        val stickerAt = rows.indexOfFirst { it.startsWith("스티커 앱 고르기") }
        val stickerSectionAt = rows.indexOfFirst { it == "어플 스티커" }
        assertTrue(stickerAt >= 0)
        assertTrue(stickerSectionAt >= 0)
        assertTrue("스티커 앱 고르기가 어플 스티커 구역에 있어야 한다", stickerSectionAt < stickerAt)
    }

    @Test
    fun `스티커 줄 맞추기 단추가 세로·가로 스티커 자리를 지운다`() {
        val (activity, screen) = openSettings()
        val settings = AppSettings.get(activity)
        val pkg = "com.mydriver.roji"
        settings.setFloatStickerPosition(pkg, 400, 1600)
        settings.setFloatStickerPosition(pkg, 900, 200, landscape = true)

        val row = rowWith(screen, "스티커 줄 맞추기")!!
        buttons(row).first().performClick()

        assertNull(settings.floatStickerPosition(pkg))
        assertNull(settings.floatStickerPosition(pkg, landscape = true))
    }

    @Test
    fun `세부 설정을 펼치면 예전 항목이 다시 보인다 (크기·투명도는 위 큰 단추로 이동)`() {
        val (_, screen) = openSettings()
        val toggle = rowWith(screen, "세부 설정")!!
        toggle.performClick()
        val all = texts(screen.view)
        assertTrue(all.any { it.contains("떴던 콜 기록") })
        assertTrue(all.any { it.contains("제한된 설정 허용") })
        // 아이콘 크기는 `크기 · 투명도` 큰 단추로 옮겨서 접힌 곳에는 더 없다
        assertFalse(all.any { it.contains("아이콘 크기") })
        // 접어 두었던 항목에도 `모든 앱에서 인식` 은 없다
        assertFalse(all.any { it.contains("모든 앱에서 인식") })
    }

    @Test
    fun `떴던 콜 기록 스위치가 저장값을 바꾼다`() {
        val (activity, screen) = openSettings()
        val settings = AppSettings.get(activity)
        settings.seenCallsEnabled = true
        rowWith(screen, "세부 설정")!!.performClick()

        val target = rowWith(screen, "떴던 콜 기록")!!
        val sw = switches(target).first()
        assertTrue(sw.isChecked)
        sw.isChecked = false
        assertFalse(settings.seenCallsEnabled)
    }

    @Test
    fun `자동 입력은 기본으로 꺼져 있다`() {
        val (activity, _) = openSettings()
        val settings = AppSettings.get(activity)
        // 확인 후 등록이 기본 — 자동 입력은 사용자가 켤 때만
        assertFalse(settings.autoEntryEnabled)
        assertTrue(settings.seenCallsEnabled)
        assertTrue(settings.callCaptureEnabled)
        assertFalse(settings.floatIconEnabled)
        assertFalse(settings.floatIconLocked)
        // 모든 앱 읽기는 기본 꺼짐
        assertFalse(settings.watchAllCallApps)
    }

    @Test
    fun `위치 고정 단추를 누르면 아이콘이 고정된다`() {
        val (activity, screen) = openSettings()
        val settings = AppSettings.get(activity)
        settings.floatIconLocked = false
        val toggle = rowWith(screen, "위치 고정")!!
        val button = buttons(toggle).first()
        assertEquals("위치 고정 OFF", button.text.toString())
        button.performClick()
        assertTrue(settings.floatIconLocked)
    }

    @Test
    fun `스티커 앱을 고르지 않았으면 시작 대신 고르기 화면을 연다`() {
        val (activity, screen) = openSettings()
        val settings = AppSettings.get(activity)
        settings.stickerApps = emptySet()
        settings.floatIconEnabled = false
        screen.refresh()

        val start = buttons(screen.view).first { it.text.toString() == "어플 스티커 시작" }
        start.performClick()

        // 고른 앱이 없으면 서비스가 바로 내려가므로 켜지 않고 고르기 화면으로 보낸다 (v1.0.44)
        assertFalse(settings.floatIconEnabled)
        assertEquals("스티커로 띄울 앱을 먼저 골라 주세요", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        val started = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        assertEquals(WatchAppsActivity::class.java.name, started?.component?.className)
    }

    @Test
    fun `앱 표시 언어와 무관하게 한국어 문구를 쓴다`() {
        val (_, screen) = openSettings()
        val all = texts(screen.view)
        assertEquals(1, all.count { it == "자동 콜카드" })
        assertTrue(all.count { it == "어플 스티커" } >= 1) // 구역 제목 + 카드 제목
    }
}
