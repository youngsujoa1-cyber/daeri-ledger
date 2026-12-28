package com.youngsu.daeriledger.update

import com.youngsu.daeriledger.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * **인앱 업데이트가 앱을 죽이지 않는지** (v1.1.21).
 *
 * Play 스토어가 없는 기기(에뮬레이터·직접 설치한 APK)·스토어 응답이 없는 순간에도
 * `AppUpdate.check`·`AppUpdate.resume` 은 조용히 지나가야 한다. 이 테스트 환경에는 스토어가 없어
 * Play Core 가 실패하는데, 그때도 화면은 그대로 떠 있어야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class AppUpdateTest {

    @Before
    fun setUp() {
        AppUpdate.resetForTest()
    }

    @Test
    fun `스토어가 없는 환경에서도 업데이트 확인이 앱을 죽이지 않는다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        AppUpdate.check(activity, activity.window.decorView)
        AppUpdate.resume(activity, activity.window.decorView)
        assertNotNull(activity)
        assertNotNull(activity.binding)
    }

    /**
     * v1.1.24 — 폴드7 커버 화면 제보: `새 판 준비됐어요` 안내 막대가 하단 탭 바 글자와
     * 광고 배너를 덮었다. 막대를 하단 탭 바(bottomNav)에 앵커해 두면 Material 이
     * 앵커의 화면상 top 과 부모 바닥 사이만큼 아래 여백을 주므로 탭 바 **바로 위**에 뜬다.
     */
    @Test
    fun `재시작 안내 막대는 하단 탭 바 위에 뜬다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val bar = AppUpdate.restartBar(activity.binding.root, activity.binding.bottomNav) {}
        assertSame(activity.binding.bottomNav, bar.anchorView)
    }

    // ============================================================ v1.1.48 — 한 번 탭으로 끝내는 IMMEDIATE 인앱 업데이트
    // 사용자(2026-12-28): `"업데이트를 두 번 눌러야 되잖아 · 바로 그렇게 하죠 · 그거를 좀 티 나게 올려주면 되잖아"`

    @Test
    fun `v1_1_48 - 새 판이 있으면 FLEXIBLE 도 허용돼도 IMMEDIATE 시트를 먼저 고른다`() {
        // 우리 앱이 따로 묻는 창 없이 곧바로 Google Play 공식 IMMEDIATE 시트로 간다 (한 번 탭)
        assertEquals(
            AppUpdate.Flow.IMMEDIATE,
            AppUpdate.chooseFlow(updateAvailable = true, immediateAllowed = true, flexibleAllowed = true)
        )
        assertEquals(
            AppUpdate.Flow.IMMEDIATE,
            AppUpdate.chooseFlow(updateAvailable = true, immediateAllowed = true, flexibleAllowed = false)
        )
    }

    @Test
    fun `v1_1_48 - IMMEDIATE 가 막힌 기기면 FLEXIBLE 로 물러나고 둘 다 막히면 NONE 이다`() {
        assertEquals(
            AppUpdate.Flow.FLEXIBLE,
            AppUpdate.chooseFlow(updateAvailable = true, immediateAllowed = false, flexibleAllowed = true)
        )
        assertEquals(
            AppUpdate.Flow.NONE,
            AppUpdate.chooseFlow(updateAvailable = true, immediateAllowed = false, flexibleAllowed = false)
        )
        // 새 판이 없으면 아무 시트도 띄우지 않는다
        assertEquals(
            AppUpdate.Flow.NONE,
            AppUpdate.chooseFlow(updateAvailable = false, immediateAllowed = true, flexibleAllowed = true)
        )
    }

    @Test
    fun `v1_1_48 - 진행 중인 즉시 업데이트는 같은 시트를 이어 붙이고 취소 뒤 복귀에는 다시 묻지 않는다`() {
        // DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS — IMMEDIATE 로 이어 붙인다
        assertEquals(
            AppUpdate.Flow.IMMEDIATE,
            AppUpdate.chooseResumeFlow(inProgress = true, downloaded = false, immediateAllowed = true, flexibleAllowed = true)
        )
        assertEquals(
            AppUpdate.Flow.FLEXIBLE,
            AppUpdate.chooseResumeFlow(inProgress = true, downloaded = false, immediateAllowed = false, flexibleAllowed = true)
        )
        // 내려받기 끝난 FLEXIBLE 이면 종전처럼 `지금 재시작`
        assertEquals(
            AppUpdate.Flow.FLEXIBLE,
            AppUpdate.chooseResumeFlow(inProgress = false, downloaded = true, immediateAllowed = true, flexibleAllowed = true)
        )
        // 시트를 닫고 돌아온 것뿐이면 다시 띄우지 않는다 — 사용자를 가두지 않는다
        assertEquals(
            AppUpdate.Flow.NONE,
            AppUpdate.chooseResumeFlow(inProgress = false, downloaded = false, immediateAllowed = true, flexibleAllowed = true)
        )
    }

    @Test
    fun `v1_1_48 - 시트를 닫은 것은 취소로 보고 앱을 막지 않는다`() {
        assertTrue(AppUpdate.isCanceled(android.app.Activity.RESULT_CANCELED))
        assertFalse(AppUpdate.isCanceled(android.app.Activity.RESULT_OK))
        // 안내 문구·단추가 비어 있지 않다
        assertTrue(AppUpdate.UPDATE_MESSAGE.isNotBlank())
        assertTrue(AppUpdate.UPDATE_ACTION.isNotBlank())
        assertTrue(AppUpdate.STORE_MESSAGE.isNotBlank())
        assertTrue(AppUpdate.STORE_ACTION.isNotBlank())
    }

    @Test
    fun `v1_1_48 - 스토어 열기는 이 앱의 Play 스토어 주소로 간다`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        AppUpdate.openPlayStore(activity)
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Play 스토어로 가는 인텐트가 없어요", started)
        assertTrue(
            "스토어 주소가 아니에요: ${started.data}",
            started.data.toString() == "market://details?id=com.youngsu.daeriledger" ||
                started.data.toString() == "https://play.google.com/store/apps/details?id=com.youngsu.daeriledger"
        )
    }
}
