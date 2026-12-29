package com.youngsu.daeriledger.update

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * **대리장부 v1.1.54 — 인앱 업데이트 안전망 · 3시간 쿨다운 · 버튼 시인성**
 *
 * 2026-12-29 사용자 제보: Play 스토어엔 `업데이트` 버튼이 보이는데 앱을 열어도 인앱 업데이트 팝업이
 * 뜨지 않았다(Play 인앱 업데이트 API 의 캐시 시차·조용한 실패). 그래서
 * - 안내를 띄우거나 닫은 뒤 **3시간**이 지났으면 화면이 다시 보일 때 다시 확인하고,
 * - Play 가 새 판을 놓치면 **Play 스토어 페이지를 직접 읽어** 게시된 `versionName` 을 지금 판과
 *   숫자로 비교해 새 판이면 **불투명 앰버 `업데이트` 버튼**이 있는 안내 창을 띄우며,
 * - 홈 이벤트 배너의 `순위 보기` 버튼도 투명이 아닌 불투명 채움으로 바꿨다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class AppUpdateSafetyNetTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AppUpdate.resetForTest()
        // 단위 테스트에서는 순위표를 서버로 읽지 않는다 (ReferralManager 의 daeri.unitTests 가드)
        ReferralManager.resetBoardFetcherForTest()
        AppSettings.get(context).accessibilityGuideShown = true
    }

    @After
    fun tearDown() {
        AppUpdate.resetForTest()
        ReferralManager.resetBoardFetcherForTest()
        ShadowDialog.reset()
    }

    // ------------------------------------------------------------ 순수 함수

    @Test
    fun `v1_1_54 - 게시된 판이 지금 판보다 새것인지 숫자 자리로 비교한다`() {
        assertTrue(AppUpdate.isNewerVersion("1.1.54", "1.1.53"))
        // debug 빌드 이름은 `1.1.54-debug` — 꼬리는 무시하고 숫자만 본다 (같은 판이면 새것이 아니다)
        assertFalse(AppUpdate.isNewerVersion("1.1.54", "1.1.54-debug"))
        assertTrue(AppUpdate.isNewerVersion("1.1.55", "1.1.54-debug"))
        assertTrue(AppUpdate.isNewerVersion("1.2", "1.1.53"))
        assertTrue(AppUpdate.isNewerVersion("1.1.53.1", "1.1.53"))
        // 같은 판이면 새것이 아니다
        assertFalse(AppUpdate.isNewerVersion("1.1.53", "1.1.53"))
        // 문자열 비교면 `9` > `1` 로 틀리지만 숫자 비교면 1.1.9 < 1.1.10
        assertFalse(AppUpdate.isNewerVersion("1.1.9", "1.1.10"))
        assertFalse(AppUpdate.isNewerVersion("1.1.53", "1.1.54"))
        // 읽을 수 없는 값이면 안내하지 않는다
        assertFalse(AppUpdate.isNewerVersion(null, "1.1.53"))
        assertFalse(AppUpdate.isNewerVersion("", "1.1.53"))
        assertFalse(AppUpdate.isNewerVersion("최신", "1.1.53"))
        assertFalse(AppUpdate.isNewerVersion("1.1.x", "1.1.53"))
        assertFalse(AppUpdate.isNewerVersion("1.1.54", null))
    }

    @Test
    fun `v1_1_54 - 3시간 쿨다운이 지나야 다시 확인한다`() {
        val now = 1_800_000_000_000L
        val hour = 60 * 60 * 1000L
        assertEquals("쿨다운은 3시간이어야 해요", 3 * hour, AppUpdate.COOLDOWN_MS)
        // 한 번도 안내·확인하지 않았으면(0) 언제나 다시 한다
        assertTrue(AppUpdate.shouldRecheck(now, 0L))
        // 방금 띄웠거나 닫은 직후엔 다시 하지 않는다
        assertFalse(AppUpdate.shouldRecheck(now, now))
        assertFalse(AppUpdate.shouldRecheck(now + 2 * hour, now))
        assertFalse(AppUpdate.shouldRecheck(now + 3 * hour - 1, now))
        // 꼭 3시간이 지나면 다시 한다
        assertTrue(AppUpdate.shouldRecheck(now + 3 * hour, now))
        assertTrue(AppUpdate.shouldRecheck(now + 3 * hour + 1, now))
        // 쿨다운 0 이면 언제나
        assertTrue(AppUpdate.shouldRecheck(now, now, 0L))
    }

    /** 실제 Play 스토어 페이지(2026-12-29)에서 본 모양 — 버전 칸 `"141":[[["1.1.53"]],...]` */
    private val playHtml =
        """...데이터를 삭제할 수 없음"]],1],"141":[[["1.1.53"]],[[[36]],[[[26,"8.0"]]]]],"145":[null,[null,"- 하루 운행 리포트: v1.1.99 기능"]]"""

    @Test
    fun `v1_1_54 - Play 스토어 HTML 에서 게시된 버전만 읽는다`() {
        assertEquals("1.1.53", AppUpdate.parseStoreVersion(playHtml))
        // 출시 노트에 적힌 버전 숫자(v1.1.99)를 게시 버전으로 착각하지 않는다
        assertEquals("1.1.53", AppUpdate.parseStoreVersion(playHtml + " [[[[\"1.1.99\"]]]]"))
        // 버전 칸이 없거나 비면 null
        assertNull(AppUpdate.parseStoreVersion(""))
        assertNull(AppUpdate.parseStoreVersion(null))
        assertNull(AppUpdate.parseStoreVersion("<html>업데이트 없음</html>"))
        assertNull(AppUpdate.parseStoreVersion("\"141\":[[[\"버전없음\"]]]"))
        // 칸 사이 공백이 있어도 읽는다
        assertEquals("2.0.1", AppUpdate.parseStoreVersion("\"141\" : [[[ \"2.0.1\" ]]]"))
        assertEquals("1.1.54", AppUpdate.parseStoreVersion("\"141\":[[[\"1.1.54\"]],[[[37]]]]"))
    }

    // ------------------------------------------------------------ 3시간 쿨다운 (SharedPreferences)

    @Test
    fun `v1_1_54 - 안내를 띄우거나 닫은 뒤 3시간 동안은 화면 복귀 때 다시 묻지 않는다`() {
        val t = 1_800_000_000_000L
        // 아직 한 번도 안내하지 않았으면 복귀 때 다시 확인한다
        assertTrue(AppUpdate.recheckDue(context, t))
        AppUpdate.markPrompt(context, t)
        assertEquals(t, AppUpdate.lastPromptAt(context))
        // 방금 닫았으면 다시 묻지 않는다
        assertFalse(AppUpdate.recheckDue(context, t))
        assertFalse(AppUpdate.recheckDue(context, t + AppUpdate.COOLDOWN_MS - 1))
        // 3시간이 지났으면 다시 확인한다
        assertTrue(AppUpdate.recheckDue(context, t + AppUpdate.COOLDOWN_MS))
        assertTrue(AppUpdate.recheckDue(context, t + AppUpdate.COOLDOWN_MS + 1))
    }

    @Test
    fun `v1_1_54 - 화면이 다시 보이면(onResume) 3시간 지난 안내만 다시 확인한다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val root = activity.window.decorView
        val now = System.currentTimeMillis()

        // 방금 안내를 띄우고 닫은 상태 — onResume 이 다시 묻지 않아야 한다
        AppUpdate.markPrompt(activity, now)
        AppUpdate.resume(activity, root, activity.findViewById(R.id.bottomNav))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(AppUpdate.lastPromptAt(activity) == now)

        // 3시간 넘게 지난 상태 — 복귀하면 다시 확인할 때다
        AppUpdate.markPrompt(activity, now - AppUpdate.COOLDOWN_MS - 1_000L)
        assertTrue(AppUpdate.recheckDue(activity))
        // 스토어 페이지는 단위 테스트에서 읽지 않는다(네트워크 없음) — 복귀 호출이 앱을 죽이지 않는다
        AppUpdate.resume(activity, root, activity.findViewById(R.id.bottomNav))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNotNull(activity.binding)
    }

    // ------------------------------------------------------------ 스토어 안내 창 (앰버 버튼)

    @Test
    fun `v1_1_54 - 스토어 안내 창의 업데이트 버튼은 불투명 앰버 채움 + bg 글자이고 닫기도 투명이 아니다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val dialog = AppUpdate.showStoreUpdateDialog(activity, "1.1.54", now = 1_000L)
        assertNotNull("스토어 안내 창이 떠야 해요", dialog)
        assertTrue(dialog!!.isShowing)
        assertEquals(1_000L, AppUpdate.lastPromptAt(activity))

        val go = dialog.findViewById<MaterialButton>(R.id.storeUpdateGo)!!
        val close = dialog.findViewById<MaterialButton>(R.id.storeUpdateClose)!!
        // 업데이트 — 불투명 앰버 채움 + 진한(@color/bg) 글자
        assertEquals(activity.getColor(R.color.accent), go.backgroundTintList?.defaultColor)
        assertEquals(Color.alpha(activity.getColor(R.color.accent)), 255)
        assertEquals(activity.getColor(R.color.bg), go.currentTextColor)
        assertEquals(AppUpdate.STORE_DIALOG_GO, go.text.toString())
        // 닫기 — 투명이 아닌 surface_high 채움 + 앰버 테두리 + 크게 읽히는 글자
        val closeBg = close.backgroundTintList?.defaultColor
        assertNotNull(closeBg)
        assertNotEquals("닫기 버튼이 투명하면 안 돼요", 0, Color.alpha(closeBg!!))
        assertEquals(activity.getColor(R.color.surface_high), closeBg)
        assertEquals(activity.getColor(R.color.text_primary), close.currentTextColor)
        assertEquals(activity.getColor(R.color.accent), close.strokeColor?.defaultColor)
        assertTrue("닫기 테두리가 1dp 보다 굵어야 해요", close.strokeWidth > 1f)
        assertEquals(AppUpdate.STORE_DIALOG_CLOSE, close.text.toString())
        // 본문에 게시된 버전이 보인다
        val msg = dialog.findViewById<TextView>(R.id.storeUpdateMessage)!!.text.toString()
        assertTrue(msg.contains("1.1.54"))
        assertEquals(AppUpdate.STORE_DIALOG_TITLE, dialog.findViewById<TextView>(R.id.storeUpdateTitle)!!.text.toString())
        // 안내 창이 떠 있는 동안 또 띄우지 않는다
        assertNull(AppUpdate.showStoreUpdateDialog(activity, "1.1.54"))
    }

    @Test
    fun `v1_1_54 - 업데이트 버튼을 누르면 Play 스토어로 가고 닫기는 3시간 숨긴다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val dialog = AppUpdate.showStoreUpdateDialog(activity, "1.1.54", now = 1_000L)!!
        dialog.findViewById<MaterialButton>(R.id.storeUpdateGo)!!.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val started: Intent? = shadowOf(activity).nextStartedActivity
        assertNotNull("Play 스토어로 가는 인텐트가 없어요", started)
        assertEquals("market://details?id=com.youngsu.daeriledger", started!!.data.toString())
        assertFalse(dialog.isShowing)
        // 닫은 시각(지금)부터 다시 3시간 — 방금 닫았으니 지금은 다시 확인할 때가 아니다
        assertTrue(AppUpdate.lastPromptAt(activity) > 1_000L)
        assertFalse(AppUpdate.recheckDue(activity))

        // 다시 띄웠다가 닫기 → 닫힌다
        val again = AppUpdate.showStoreUpdateDialog(activity, "1.1.54", now = 2_000L)
        assertNotNull(again)
        again!!.findViewById<MaterialButton>(R.id.storeUpdateClose)!!.performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(again.isShowing)
        assertTrue(AppUpdate.lastPromptAt(activity) > 2_000L)
    }

    @Test
    fun `v1_1_54 - 스토어 페이지가 새 판이면 안내 창을 띄우고 같은 판이거나 못 읽으면 아무것도 띄우지 않는다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val root = activity.window.decorView

        // 못 읽음 — 안내 없음, 확인 시각도 남기지 않아 다음 복귀에 다시 해 본다
        assertFalse(AppUpdate.onStoreVersion(activity, root, null, remote = null, nudgeIfNotNewer = false))
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals(0L, AppUpdate.lastCheckAt(activity))

        // 지금 판(debug 이름 `1.1.54-debug`)보다 낮음 — 안내 없음, 확인 시각은 남긴다
        assertFalse(AppUpdate.onStoreVersion(activity, root, null, remote = "1.0.0", nudgeIfNotNewer = false))
        assertNull(ShadowDialog.getLatestDialog())
        assertTrue(AppUpdate.lastCheckAt(activity) > 0L)

        // 더 새 판 — 확실히 보이는 앰버 안내 창이 뜬다
        assertTrue(AppUpdate.onStoreVersion(activity, root, null, remote = "9.9.9", nudgeIfNotNewer = false))
        val shown = ShadowDialog.getLatestDialog()
        assertNotNull(shown)
        assertTrue(shown.isShowing)
        assertTrue(shown.findViewById<TextView>(R.id.storeUpdateMessage)!!.text.toString().contains("9.9.9"))
    }

    // ------------------------------------------------------------ 홈 이벤트 배너 `순위 보기` 버튼 시인성

    @Test
    fun `v1_1_54 - 홈 이벤트 배너의 순위 보기 버튼은 투명이 아닌 불투명 앰버 톤 채움이다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val showRank = activity.findViewById<MaterialButton>(R.id.eventBannerShowRank)
        val invite = activity.findViewById<MaterialButton>(R.id.eventBannerInvite)
        assertNotNull(showRank)
        assertNotNull(invite)

        val bg = showRank.backgroundTintList?.defaultColor
        assertNotNull("순위 보기 버튼에 채움 색이 없어요", bg)
        assertNotEquals("순위 보기 버튼이 투명하면 안 돼요", 0, Color.alpha(bg!!))
        assertEquals(activity.getColor(R.color.accent_dim), bg)
        // 앰버 테두리도 더 또렷하게 (1dp → 1.5dp)
        assertEquals(activity.getColor(R.color.accent), showRank.strokeColor?.defaultColor)
        assertTrue("순위 보기 테두리가 1dp 보다 굵어야 해요", showRank.strokeWidth > 1f)
        assertEquals(activity.getColor(R.color.accent), showRank.currentTextColor)
        // 옆의 `초대하기` 앰버 채움 버튼은 그대로
        assertEquals(activity.getColor(R.color.accent), invite.backgroundTintList?.defaultColor)
    }
}
