package com.youngsu.daeriledger.ui

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.ReferralAggregator
import com.youngsu.daeriledger.data.ReferralEvent
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.ReferralShare
import com.youngsu.daeriledger.data.ReferralStore
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.referral.ReferralActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Instant

/**
 * **오픈 기념 1차 이벤트 배너·초대하기·안내 팝업** (`MainActivity`, v1.1.46).
 *
 * - 홈(오늘) 탭 맨 위에 `이달의 추천왕 · 1등 2만 원권 (1/30 마감)` 배너 + `초대하기` 버튼이 보인다.
 * - 본문(텍스트 영역)을 탭하면 ReferralActivity 로 가고, `초대하기` 를 누르면 공유 시트를 바로 띄운다.
 * - 다른 탭에서는 배너가 숨는다.
 * - 안내 팝업은 `다시 보지 않기` 를 누르기 전까지 하루(KST) 한 번:
 *   `닫기`·뒤로가기·바깥 터치·`추천왕 보기` → 오늘 하루 숨김 → 다음 날 다시 1회,
 *   `다시 보지 않기` → 영구 숨김.
 * - 마감(2027-01-30 23:59:59 KST) 뒤에는 배너도 팝업도 나오지 않는다 (2027-01-31 00:00:00 KST 부터).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class ReferralEventBannerTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** 2026-12-28 15:00:00 KST — 이벤트 기간 한복판 */
    private val during = Instant.parse("2026-12-28T06:00:00Z").toEpochMilli()

    /** 2026-12-29 00:00:00 KST — 다음 날 첫 초 */
    private val nextDay = Instant.parse("2026-12-28T15:00:00Z").toEpochMilli()

    /** 2027-01-30 23:59:59 KST — 마감 직전 마지막 초 (활성) */
    private val lastSecond = Instant.parse("2027-01-30T14:59:59Z").toEpochMilli()

    /** 2027-01-31 00:00:00 KST — 마감 이후 (종료) */
    private val ended = Instant.parse("2027-01-30T15:00:00Z").toEpochMilli()

    @Before
    fun setUp() {
        ReferralStore(context).clearAllForTest()
        ReferralManager.invalidate()
        // 첫 실행 접근성 안내가 먼저 뜨지 않게 (팝업 테스트에 집중)
        AppSettings.get(context).accessibilityGuideShown = true
        ReferralEvent.clock = { during }
        // v1.1.47 — 테스트는 실제 Firestore 대신 가짜 순위표를 쓴다 (테스트 프로필이 새로 생기지 않게)
        ReferralManager.resetBoardFetcherForTest()
        ReferralManager.boardFetcherForTest = { month, _ -> board(month) }
    }

    @After
    fun tearDown() {
        ReferralEvent.clock = { System.currentTimeMillis() }
        ReferralManager.resetBoardFetcherForTest()
        ShadowDialog.reset()
    }

    /** 테스트용 순위표 — [rank] 가 null 이면 `내 순위 없음(인정 0명)` */
    private fun board(
        month: String,
        rank: Int? = null,
        count: Int = 0,
        myCode: String = "4K8M9P",
        available: Boolean = true
    ): ReferralManager.BoardState = ReferralManager.BoardState(
        month = month,
        entries = emptyList(),
        myRank = if (rank != null) ReferralAggregator.RankEntry(rank, myCode, "나", count, 0L) else null,
        participantCount = if (rank != null) 1 else 0,
        error = null,
        available = available,
        fetchedAt = if (available) System.currentTimeMillis() else 0L
    )

    private fun isDescendant(parent: View, child: View): Boolean {
        var v = child.parent
        while (v is View) {
            if (v === parent) return true
            v = v.parent
        }
        return false
    }

    private fun launch(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        return activity
    }

    private fun relaunch(): MainActivity {
        ShadowDialog.reset()
        return launch()
    }

    private fun bannerTexts(activity: MainActivity): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) {
                v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(activity.findViewById(R.id.eventBanner))
        return out
    }

    private fun dialogTexts(): List<String> {
        val dialog = ShadowDialog.getLatestDialog() ?: return emptyList()
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView) {
                v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        dialog.window?.decorView?.let { walk(it) }
        return out
    }

    private fun findDialogButton(label: String): TextView? {
        val dialog = ShadowDialog.getLatestDialog() ?: return null
        val root = dialog.window?.decorView ?: return null
        val out = ArrayList<TextView>()
        fun walk(v: View) {
            if (v is TextView && v.text?.toString() == label) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out.firstOrNull()
    }

    // ------------------------------------------------------------ 배너

    @Test
    fun `홈 탭 맨 위에 이벤트 배너와 초대하기 버튼이 보이고 다른 탭에서는 숨는다`() {
        val activity = launch()
        val banner = activity.findViewById<View>(R.id.eventBanner)
        assertEquals(View.VISIBLE, banner.visibility)
        assertTrue(bannerTexts(activity).contains(ReferralEvent.BANNER_TEXT))
        assertTrue(ReferralEvent.BANNER_TEXT.contains("1/30 마감"))
        assertEquals("이달의 추천왕 · 1등 2만 원권 (1/30 마감)", ReferralEvent.BANNER_TEXT)
        assertTrue(bannerTexts(activity).contains("이벤트"))

        // 오른쪽 `초대하기` 버튼이 배너 안에 눈에 띄게 있다
        val invite = activity.findViewById<TextView>(R.id.eventBannerInvite)
        assertEquals(View.VISIBLE, invite.visibility)
        assertEquals("초대하기", invite.text.toString())
        assertTrue("버튼은 배너 안에 있어야 해요", isDescendant(banner, invite))
        assertTrue("초대하기 버튼은 누를 수 있어야 해요", invite.isClickable)

        // 설정 탭으로 가면 배너와 버튼이 함께 숨고, 홈으로 돌아오면 다시 보인다
        activity.binding.bottomNav.selectedItemId = R.id.nav_settings
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, banner.visibility)
        activity.binding.bottomNav.selectedItemId = R.id.nav_today
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals(View.VISIBLE, invite.visibility)
    }

    @Test
    fun `배너 본문을 탭하면 이달의 추천왕 화면이 열린다`() {
        val activity = launch()
        // 안내 팝업이 떠 있으면 먼저 닫는다
        ShadowDialog.getLatestDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        activity.findViewById<View>(R.id.eventBannerArea).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val next = shadowOf(activity).nextStartedActivity
        assertNotNull("배너 본문을 누르면 새 화면이 열려야 해요", next)
        assertEquals(ReferralActivity::class.java.name, next.component?.className)
    }

    @Test
    fun `초대하기 버튼은 바로 공유 시트를 띄우고 프로필 업로드를 시도한다`() {
        val activity = launch()
        ShadowDialog.getLatestDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        ReferralManager.profileEnsureAttempts.set(0)

        activity.findViewById<View>(R.id.eventBannerInvite).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull("초대하기를 누르면 공유 시트가 열려야 해요", chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull("공유할 내용이 들어 있어야 해요", send)
        val code = ReferralManager.myCode(activity)
        assertEquals(Intent.ACTION_SEND, send!!.action)
        assertEquals("text/plain", send.type)
        assertEquals("대리장부 초대 코드 $code", send.getStringExtra(Intent.EXTRA_SUBJECT))
        val text = send.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue("수동 코드 포함: $text", text.contains("내 초대 코드: $code"))
        // Play 설치 링크 — referrer=ref%3D<코드> 로 설치하면 자동 적용
        assertTrue("설치 링크 포함: $text", text.contains(ReferralShare.link(code, activity.packageName)))
        assertTrue(text.contains("referrer=ref%3D$code"))
        // 로컬 결정적 6자리 코드로 바로 공유 + 백그라운드 프로필 업로드 시도
        assertEquals(6, code.length)
        assertEquals(1, ReferralManager.profileEnsureAttempts.get())
    }

    // ------------------------------------------------------------ 안내 팝업 — 하루 1번

    @Test
    fun `첫 실행에 안내 팝업이 제목·내용·버튼 세 개와 함께 뜨고 닫기는 오늘 하루만 숨긴다`() {
        val activity = launch()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("첫 실행에는 안내 팝업이 떠야 해요", dialog)
        assertTrue(dialog.isShowing)

        val texts = dialogTexts()
        assertTrue("제목: $texts", texts.any { it == "이달의 추천왕 이벤트 (오픈 기념)" })
        assertTrue(
            "내용: $texts",
            texts.any {
                it == "친구 초대하고 운행 3건 기록되면 인정! 1등 GS25/CU 2만 원권 등 총 10명 증정 (~2027년 1월 30일 24:00 마감)"
            }
        )
        assertNotNull("다시 보지 않기 버튼", findDialogButton("다시 보지 않기"))
        assertNotNull("닫기 버튼", findDialogButton("닫기"))
        assertNotNull("추천왕 보기 버튼", findDialogButton("추천왕 보기"))

        // 닫기 → 오늘 하루만 숨김 (영구 숨김 아님)
        findDialogButton("닫기")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        val store = ReferralStore(context)
        assertEquals("2026-12-28", store.eventPopupSnoozedDay)
        assertFalse("닫기는 영구 숨김이 아니다", store.eventPopupHideForever)

        // 같은 날 다시 실행 → 팝업 미표시, 배너는 그대로
        val sameDay = relaunch()
        assertEquals(null, ShadowDialog.getLatestDialog())
        assertEquals(View.VISIBLE, sameDay.findViewById<View>(R.id.eventBanner).visibility)

        // 다음 날(KST 2026-12-29 00:00) 다시 실행 → 다시 1회 표시
        ReferralEvent.clock = { nextDay }
        val tomorrow = relaunch()
        val again = ShadowDialog.getLatestDialog()
        assertNotNull("다음 날에는 다시 떠야 해요", again)
        assertTrue(again.isShowing)
        assertEquals(View.VISIBLE, tomorrow.findViewById<View>(R.id.eventBanner).visibility)
    }

    @Test
    fun `다시 보지 않기를 누르면 같은 날도 다음 날도 영구히 뜨지 않는다`() {
        val activity = launch()
        assertNotNull(ShadowDialog.getLatestDialog())
        findDialogButton("다시 보지 않기")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val store = ReferralStore(context)
        assertTrue("영구 숨김 플래그", store.eventPopupHideForever)
        assertFalse(ShadowDialog.getLatestDialog()?.isShowing ?: false)

        // 같은 날 재실행 → 미표시
        val sameDay = relaunch()
        assertEquals(null, ShadowDialog.getLatestDialog())
        assertEquals(View.VISIBLE, sameDay.findViewById<View>(R.id.eventBanner).visibility)

        // 다음 날 · 몇 주 뒤에도 미표시 (배너는 보임)
        ReferralEvent.clock = { nextDay }
        relaunch()
        assertEquals(null, ShadowDialog.getLatestDialog())
        ReferralEvent.clock = { Instant.parse("2027-01-15T03:00:00Z").toEpochMilli() }
        val later = relaunch()
        assertEquals(null, ShadowDialog.getLatestDialog())
        assertEquals(View.VISIBLE, later.findViewById<View>(R.id.eventBanner).visibility)
    }

    @Test
    fun `추천왕 보기를 누르면 이달의 추천왕 화면으로 가고 오늘 하루 숨는다`() {
        val activity = launch()
        findDialogButton("추천왕 보기")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val next = shadowOf(activity).nextStartedActivity
        assertNotNull(next)
        assertEquals(ReferralActivity::class.java.name, next.component?.className)
        val store = ReferralStore(context)
        assertEquals("2026-12-28", store.eventPopupSnoozedDay)
        assertFalse(store.eventPopupHideForever)
        // 같은 날 재실행 → 미표시
        assertEquals(null, relaunch().let { ShadowDialog.getLatestDialog() })
        // 다음 날 → 다시 표시
        ReferralEvent.clock = { nextDay }
        relaunch()
        assertNotNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun `뒤로가기나 바깥 터치로 닫아도 오늘 하루만 숨는다`() {
        launch()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        // 뒤로가기·바깥 터치는 다이얼로그 cancel 로 들어온다
        dialog.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        val store = ReferralStore(context)
        assertEquals("2026-12-28", store.eventPopupSnoozedDay)
        assertFalse(store.eventPopupHideForever)

        assertEquals(null, relaunch().let { ShadowDialog.getLatestDialog() })
        ReferralEvent.clock = { nextDay }
        relaunch()
        assertNotNull(ShadowDialog.getLatestDialog())
    }

    // ------------------------------------------------------------ 마감 경계

    @Test
    fun `마감 직전 마지막 초에는 배너와 팝업이 모두 살아 있다`() {
        ReferralEvent.clock = { lastSecond }
        val activity = launch()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.eventBanner).visibility)
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("2027-01-30 23:59:59 KST 에는 팝업이 떠야 해요", dialog)
        assertTrue(dialog.isShowing)
        // 마감일에도 `닫기` 는 그날 밤 12시까지 숨김
        findDialogButton("닫기")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("2027-01-30", ReferralStore(context).eventPopupSnoozedDay)
    }

    @Test
    fun `마감 뒤 2027년 1월 31일 0시부터는 배너도 팝업도 나오지 않는다`() {
        ReferralEvent.clock = { ended }
        val activity = launch()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals(null, ShadowDialog.getLatestDialog())
        val store = ReferralStore(context)
        assertFalse(store.eventPopupHideForever)
        assertEquals("", store.eventPopupSnoozedDay)

        // 다음 날(2월 1일)에도 당연히 미표시
        ReferralEvent.clock = { Instant.parse("2027-01-31T15:00:00Z").toEpochMilli() }
        val feb = relaunch()
        assertEquals(View.GONE, feb.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals(null, ShadowDialog.getLatestDialog())
    }

    // ------------------------------------------------------------ 2줄째 실시간 내 순위 · 순위 보기 (v1.1.47)

    @Test
    fun `인정 인원과 순위가 있으면 배너 2줄째에 내 순위와 인정 인원이 보인다`() {
        val code = ReferralManager.myCode(context)
        ReferralManager.boardFetcherForTest = { month, _ -> board(month, rank = 3, count = 2, myCode = code) }
        val activity = launch()
        val rank = activity.findViewById<TextView>(R.id.eventBannerRank)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals(View.VISIBLE, rank.visibility)
        assertEquals("내 순위 3위 · 2명 인정", rank.text.toString())
        assertEquals("순위가 있으면 앰버로 강조", activity.getColor(R.color.accent), rank.currentTextColor)
        assertTrue(bannerTexts(activity).contains("내 순위 3위 · 2명 인정"))
    }

    @Test
    fun `아직 참여나 인정이 0명이면 배너 2줄째에 순위 없음 안내가 보인다`() {
        val activity = launch()
        val rank = activity.findViewById<TextView>(R.id.eventBannerRank)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals("내 순위 · 아직 없음 (순위 확인해 보세요)", rank.text.toString())
        assertEquals(ReferralEvent.BANNER_RANK_NONE, rank.text.toString())
        assertEquals(activity.getColor(R.color.text_secondary), rank.currentTextColor)
    }

    @Test
    fun `오프라인이면 배너 2줄째에 순위 없음 안내가 보이고 순위 보기와 초대하기는 그대로 동작한다`() {
        ReferralManager.boardFetcherForTest = { month, _ -> board(month, available = false) }
        val activity = launch()
        ShadowDialog.getLatestDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        val rank = activity.findViewById<TextView>(R.id.eventBannerRank)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals(ReferralEvent.BANNER_RANK_NONE, rank.text.toString())

        // 순위 보기 → 이달의 추천왕 화면
        activity.findViewById<View>(R.id.eventBannerShowRank).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val next = shadowOf(activity).nextStartedActivity
        assertNotNull(next)
        assertEquals(ReferralActivity::class.java.name, next.component?.className)

        // 초대하기 → 공유 시트
        activity.findViewById<View>(R.id.eventBannerInvite).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull(chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
    }

    @Test
    fun `순위 보기와 초대하기 버튼이 배너 2줄째에 나란히 있고 순위 보기는 이달의 추천왕 화면을 연다`() {
        val activity = launch()
        ShadowDialog.getLatestDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        val banner = activity.findViewById<View>(R.id.eventBanner)
        val show = activity.findViewById<TextView>(R.id.eventBannerShowRank)
        val invite = activity.findViewById<TextView>(R.id.eventBannerInvite)
        assertEquals(ReferralEvent.BANNER_SHOW_RANK, show.text.toString())
        assertEquals("순위 보기", show.text.toString())
        assertEquals(ReferralEvent.BANNER_INVITE, invite.text.toString())
        assertEquals("초대하기", invite.text.toString())
        assertEquals(View.VISIBLE, show.visibility)
        assertEquals(View.VISIBLE, invite.visibility)
        // 두 버튼은 같은 줄(2줄째)에 나란히, 배너 안에 있다
        assertEquals(show.parent, invite.parent)
        assertTrue("보조 버튼은 배너 안에 있어야 해요", isDescendant(banner, show))
        assertTrue(show.isClickable)
        // 2줄째 순위 글자가 같은 줄 왼쪽에 있다
        assertEquals(show.parent, activity.findViewById<View>(R.id.eventBannerRank).parent)

        show.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val next = shadowOf(activity).nextStartedActivity
        assertNotNull(next)
        assertEquals(ReferralActivity::class.java.name, next.component?.className)
    }

    @Test
    fun `2줄째 순위는 5분 캐시를 써서 홈 탭을 다시 열어도 5분 안에는 다시 부르지 않는다`() {
        var calls = 0
        ReferralManager.boardFetcherForTest = { month, _ ->
            calls++
            board(month, rank = 2, count = 1, myCode = ReferralManager.myCode(context))
        }
        val activity = launch()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("처음 한 번만 부른다", 1, calls)
        val rank = activity.findViewById<TextView>(R.id.eventBannerRank)
        assertEquals("내 순위 2위 · 1명 인정", rank.text.toString())

        // 다른 탭에 갔다가 홈으로 돌아와도 5분 캐시가 살아 있으면 서버를 다시 부르지 않는다
        activity.binding.bottomNav.selectedItemId = R.id.nav_settings
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals(1, calls)
        activity.binding.bottomNav.selectedItemId = R.id.nav_today
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals("5분 캐시로 다시 그린다", 1, calls)
        assertEquals("내 순위 2위 · 1명 인정", rank.text.toString())

        // 캐시를 비우면(5분 지난 것처럼) 다시 부른다
        ReferralManager.invalidate()
        activity.binding.bottomNav.selectedItemId = R.id.nav_settings
        shadowOf(Looper.getMainLooper()).idle()
        activity.binding.bottomNav.selectedItemId = R.id.nav_today
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, calls)
    }

    @Test
    fun `마감 뒤에는 배너와 버튼이 숨고 순위도 부르지 않는다`() {
        var calls = 0
        ReferralManager.boardFetcherForTest = { month, _ ->
            calls++
            board(month, rank = 1, count = 3)
        }
        ReferralEvent.clock = { ended }
        val activity = launch()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.eventBanner).visibility)
        assertEquals("마감 뒤에는 순위표를 부르지 않는다", 0, calls)
        assertEquals(null, ShadowDialog.getLatestDialog())
    }
}
