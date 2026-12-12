package com.youngsu.daeriledger.ui.settings

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * **`스티커 앱 고르기` 화면** (v1.0.44).
 *
 * `콜 감지 앱 고르기` 는 없어졌고, 이 화면 하나만 남아 스티커 목록(`stickerApps`)만 다룬다.
 * 콜 감지 목록을 고르는 스위치(이름·패키지 자동 찾기)도 함께 사라졌다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class StickerAppsActivityTest {

    private fun open(intent: android.content.Intent): WatchAppsActivity =
        Robolectric.buildActivity(WatchAppsActivity::class.java, intent).create().start().resume().get()

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) {
                v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    @Test
    fun `스티커 앱 고르기는 스티커 제목과 안내를 보여 준다`() {
        val activity = open(WatchAppsActivity.stickerIntent(context()))
        assertEquals(
            "스티커 앱 고르기",
            activity.findViewById<TextView>(R.id.screenTitle).text.toString()
        )
        assertTrue(
            activity.findViewById<TextView>(R.id.screenSubtitle).text.toString().contains("콜 감지와 따로")
        )
        assertTrue(
            activity.findViewById<TextView>(R.id.summaryText).text.toString().startsWith("스티커 앱")
        )
        // 처음 열면 예전 스티커 목록을 새 키로 한 번 옮긴다
        assertTrue(AppSettings.get(activity).stickerAppsMigrated)
    }

    @Test
    fun `콜 감지 앱 고르기 스위치는 남아 있지 않다`() {
        val activity = open(WatchAppsActivity.stickerIntent(context()))
        // 레이아웃에서 `이름·패키지로 대리 앱 자동 찾기` 줄을 없앴다 (v1.0.44)
        val all = texts(activity.findViewById(android.R.id.content))
        assertFalse(all.any { it.contains("자동 찾기") })
        assertFalse(all.any { it.contains("콜 감지 앱") })
    }

    @Test
    fun `스티커로 고른 앱만 세고 콜 감지 목록은 건드리지 않는다`() {
        val settings = AppSettings.get(context())
        settings.stickerApps = setOf("com.music.app", "com.kakao.talk")
        val activity = open(WatchAppsActivity.stickerIntent(context()))

        assertEquals(setOf("com.music.app", "com.kakao.talk"), settings.stickerApps)
        // 일반 앱도 스티커 목록에는 들어간다 (콜 감지와 무관)
        assertTrue(settings.isStickerApp("com.music.app", "음악"))
        assertFalse(settings.isWatchedApp("com.music.app", "음악"))
        assertTrue(
            activity.findViewById<TextView>(R.id.summaryText).text.toString().startsWith("스티커 앱")
        )
    }
}
