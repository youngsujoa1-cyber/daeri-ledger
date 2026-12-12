package com.youngsu.daeriledger.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * **콜 감지는 사용자 목록 없이 자동, 스티커는 고른 앱만** (v1.0.43 → v1.0.44).
 *
 * v1.0.43 에서 `콜 감지 앱 고르기` 와 `스티커 앱 고르기` 를 갈랐고, v1.0.44 에서 콜 감지 앱 고르기를
 * 없애면서 감시 판정은 저장된 목록(`watched_call_apps`·`excluded_call_apps`)을 보지 않는다.
 * 스티커는 그대로 `sticker_apps` 만 본다 — 두 목록은 서로 영향을 주지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppPickerSeparationTest {

    private lateinit var context: Context
    private lateinit var settings: AppSettings

    private val nav = "com.nav.app"
    private val music = "com.music.app"
    private val kakao = "com.kakao.talk"
    private val roji = "com.logisoft.Logi4"

    /** 예전 `콜 감지 앱 고르기` 저장값 — 업데이트한 폰에는 이 값이 그대로 남아 있다 */
    private fun saveLegacyCallLists(added: Set<String>, excluded: Set<String>) {
        context.getSharedPreferences("daeri_settings", Context.MODE_PRIVATE).edit()
            .putStringSet("watched_call_apps", HashSet(added))
            .putStringSet("excluded_call_apps", HashSet(excluded))
            .commit()
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("daeri_settings", Context.MODE_PRIVATE).edit().clear().commit()
        settings = AppSettings.get(context)
    }

    @Test
    fun `스티커 목록은 콜 감지와 따로 저장된다`() {
        settings.stickerApps = setOf(music, kakao)

        // 콜 감지 — 대리 앱은 자동으로 읽고, 스티커용 일반 앱은 읽지 않는다
        assertTrue(settings.isWatchedApp(roji, "로지D1"))
        assertFalse(settings.isWatchedApp(music, "음악"))
        assertFalse(settings.isWatchedApp(kakao, "카카오톡"))
        assertFalse(settings.isWatchedApp(nav, "내비"))

        // 스티커 — 고른 일반 앱만 뜨고, 대리 앱은 뜨지 않는다
        assertTrue(settings.isStickerApp(music, "음악"))
        assertTrue(settings.isStickerApp(kakao, "카카오톡"))
        assertFalse(settings.isStickerApp(roji, "로지D1"))
        assertFalse(settings.isStickerApp(nav, "내비"))
    }

    @Test
    fun `예전에 콜 감지에서 제거해 둔 앱도 이제는 자동으로 읽는다`() {
        // v1.0.43 에서 사용자가 로지를 목록에서 [제거] 한 폰
        saveLegacyCallLists(added = emptySet(), excluded = setOf(roji))
        assertTrue(settings.excludedCallApps.contains(roji))

        // v1.0.44 — 목록을 보지 않으므로 다시 읽는다
        assertTrue(settings.isWatchedApp(roji, "로지D1"))
    }

    @Test
    fun `예전에 콜 감지 목록에 넣어 둔 일반 내비는 이제 읽지 않는다`() {
        // v1.0.43 에서 사용자가 내비 앱을 [추가] 한 폰 — 그때는 콜 감지 대상이었다
        saveLegacyCallLists(added = setOf(nav), excluded = emptySet())
        assertTrue(settings.addedCallApps.contains(nav))

        // v1.0.44 — 자동 감지 규칙만 따르므로 일반 내비는 콜 앱이 아니다
        assertFalse(settings.isWatchedApp(nav, "내비"))
    }

    @Test
    fun `배차되면 자동 입력이 켜져 있어도 주요 대리 앱을 모두 읽는다`() {
        settings.autoEntryEnabled = true
        listOf(
            "com.kakao.wheel.driver" to "카카오T 대리",
            "com.tmapmobility.drive.driver" to "티맵 대리",
            "com.logisoft.Logi1" to "로지1",
            "com.logisoft.Logi2" to "로지2",
            "com.logisoft.Logi3" to "로지3",
            "com.logisoft.LogiD4" to "로지D4",
            "com.logisoft.dual" to "로지분할",
            "com.callmanerdriver2sharp1" to "콜마너1",
            "com.callmanerdriver2sharp2" to "콜마너2",
            "com.callmanerdriver2sharp3" to "콜마너3",
            "com.cmnp.dual" to "콜마너분할",
            "com.icondriver.app" to "아이콘"
        ).forEach { (pkg, label) ->
            assertTrue("$label 은 읽어야 해요", settings.isWatchedApp(pkg, label))
        }
        // v1.0.45 — 핸들포유는 FLAG_SECURE 로 글자를 안 내줘 읽지 않는다 (사용자: "핸들은 그럼 앱 감지에서 빼자")
        assertFalse(settings.isWatchedApp("com.handleforyou.driver", "핸들포유"))
        assertFalse(settings.isWatchedApp("com.handle4u.driver", "핸들포유 기사용"))
        // 일반 내비·브라우저·메신저는 읽지 않는다
        listOf(
            "com.locnall.KimGiSa" to "카카오내비",
            "com.skt.tmap.ku" to "티맵",
            "com.nhn.android.nmap" to "네이버지도",
            "com.android.chrome" to "Chrome",
            "com.kakao.talk" to "카카오톡"
        ).forEach { (pkg, label) ->
            assertFalse("$label 은 읽으면 안 돼요", settings.isWatchedApp(pkg, label))
        }
    }

    @Test
    fun `스티커에서 빼도 콜 감지는 그대로다`() {
        settings.stickerApps = setOf(roji)

        settings.stickerApps = settings.stickerApps - roji

        assertFalse(settings.isStickerApp(roji, "로지D1"))
        assertTrue(settings.isWatchedApp(roji, "로지D1"))
    }

    @Test
    fun `업데이트 직후에는 예전 스티커 목록(콜 감지 목록)을 그대로 쓴다`() {
        // 아직 `스티커 앱 고르기` 를 열지 않아 새 키가 없다 — 떠 있던 스티커가 사라지면 안 된다
        assertFalse(settings.stickerAppsMigrated)
        assertTrue(settings.isStickerApp(roji, "로지D1"))

        settings.migrateStickerAppsOnce(setOf(roji))
        assertTrue(settings.stickerAppsMigrated)
        assertEquals(setOf(roji), settings.stickerApps)
    }

    @Test
    fun `스티커 목록을 한 번 옮긴 뒤에는 콜 감지 목록을 바꿔도 스티커가 바뀌지 않는다`() {
        settings.migrateStickerAppsOnce(setOf(roji))
        assertEquals(setOf(roji), settings.stickerApps)

        // 콜 감지 목록에 음악 앱을 넣고 로지를 뺀 예전 설정이 남아 있어도 스티커 목록은 그대로여야 한다
        saveLegacyCallLists(added = setOf(music), excluded = setOf(roji))

        assertFalse(settings.isStickerApp(music, "음악"))
        assertTrue(settings.isStickerApp(roji, "로지D1"))
        assertEquals(setOf(roji), settings.stickerApps)
    }

    @Test
    fun `이미 옮긴 스티커 목록은 다시 옮겨도 덮어쓰지 않는다`() {
        settings.stickerApps = setOf(music)

        settings.migrateStickerAppsOnce(setOf(roji))

        assertEquals(setOf(music), settings.stickerApps)
    }

    @Test
    fun `스티커에서는 대리장부 가족 앱을 띄우지 않는다`() {
        settings.stickerApps = setOf("com.youngsu.daeriledger", "com.youngsu.daeriledger.pro", music)

        assertFalse(settings.isStickerApp("com.youngsu.daeriledger", "대리장부"))
        assertFalse(settings.isStickerApp("com.youngsu.daeriledger.pro", "대리장부 Pro"))
        assertTrue(settings.isStickerApp(music, "음악"))
    }
}
