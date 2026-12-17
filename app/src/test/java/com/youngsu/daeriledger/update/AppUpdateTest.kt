package com.youngsu.daeriledger.update

import com.youngsu.daeriledger.ui.MainActivity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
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
}
