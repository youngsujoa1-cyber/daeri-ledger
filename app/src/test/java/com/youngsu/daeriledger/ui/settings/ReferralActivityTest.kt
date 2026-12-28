package com.youngsu.daeriledger.ui.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.ReferralCode
import com.youngsu.daeriledger.data.ReferralEvent
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.ReferralReward
import com.youngsu.daeriledger.data.ReferralStore
import com.youngsu.daeriledger.ui.referral.ReferralActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * **이달의 추천왕 화면** (`ReferralActivity`, v1.1.45) — 화면이 죽지 않고 열리는지, 내 코드·닉네임·보상 안내·필수 고지·
 * 친구 코드 상태(미입력 / pending / 인정 완료)가 보이는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class ReferralActivityTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ReferralStore(context()).clearAllForTest()
        ReferralManager.invalidate()
        // v1.1.46 — 이벤트 기간 안의 고정 시각 (2026-12-28 15:00 KST)
        ReferralEvent.clock = { java.time.Instant.parse("2026-12-28T06:00:00Z").toEpochMilli() }
    }

    @org.junit.After
    fun tearDown() {
        ReferralEvent.clock = { System.currentTimeMillis() }
    }

    private fun open(): ReferralActivity =
        Robolectric.buildActivity(ReferralActivity::class.java).setup().get()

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

    @Test
    fun `화면이 죽지 않고 열리고 내 코드 기본 닉네임 보상 안내가 보인다`() {
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))

        val myCode = ReferralManager.myCode(activity)
        assertTrue("내 코드 $myCode 가 보여야 한다", all.any { it == myCode })
        assertTrue(all.any { it.contains("내 초대 코드") })
        assertTrue(all.any { it.contains("기사님_${myCode.takeLast(4)}") })
        // v1.1.46 — 오픈 기념 1차 이벤트 기간에는 `이벤트 인정` 으로 보여 준다
        assertTrue(all.any { it.contains("이벤트 인정") })
        assertTrue(all.none { it.contains("이번 달 인정") })
        assertTrue(all.any { it.contains("현재 순위") })
        assertTrue(all.any { it.contains("공유하기") })
        assertTrue(all.any { it.contains("친구 초대 코드") })
        assertTrue(all.any { it == "등록" })
        assertTrue(all.any { it.contains("실시간 TOP 10") })
        assertTrue(all.any { it.contains("새로고침") })

        // v1.1.46 실기기 피드백 — 보상 카드 제목은 `보상 안내`만, 금액 총합 문구(최대 월 49,000원)는 화면에서 뺄다
        assertTrue(all.any { it == "보상 안내" })
        assertTrue("금액 총합 문구 제거", all.none { it.contains("49,000") || it.contains("49000") || it.contains("최대 월") })
        assertTrue(all.any { it.contains("GS25/CU 2만 원권") })
        assertTrue(all.any { it.contains("GS25/CU 1만 원권") })
        assertTrue(all.any { it.contains("GS25/CU 5천 원권") })
        assertTrue(all.any { it.contains("메가커피 아메리카노 1잔") })
        assertTrue(all.any { it.contains("최소 10명") })
        assertTrue(all.any { it.contains("최소 5명") })
        assertTrue(all.any { it.contains("최소 3명") })
        assertTrue(all.any { it.contains("최소 1명") })
        // 필수 고지 문구 그대로
        assertTrue(all.any { it == ReferralReward.NOTICE })
    }

    @Test
    fun `이벤트 기간 문구가 화면 맨 위와 보상 안내 카드에 보이고 1차 이벤트로 표시된다`() {
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))
        // 맨 위 이벤트 카드 + 보상 안내 카드 — 같은 문구가 두 번 이상 보여야 한다
        assertTrue("이벤트 기간 문구 개수", all.count { it == ReferralEvent.PERIOD_TEXT } >= 2)
        assertEquals("이벤트 기간: ~ 2027-01-30 23:59 (밤 12시) 마감", ReferralEvent.PERIOD_TEXT)
        assertTrue(all.any { it.contains("오픈 기념 1차 이벤트") })
        assertTrue(all.any { it.contains("실시간 TOP 10 · 오픈 기념 1차 이벤트") })
        assertTrue(all.none { it.contains("1/31") })
        // v1.1.46 — 이벤트 기간과 모순되는 달 기준 문구(`매달 1일(KST) 새로 시작`, `이번 달(KST)`)는 안 보인다
        assertTrue(all.none { it.contains("매달 1일") })
        assertTrue(all.none { it.contains("이번 달(KST)") })
        assertTrue(
            all.any { it.contains("순위표는 오픈 기념 1차 이벤트 기간(2026-12-01 ~ 2027-01-30 23:59 KST)에 인정된 친구 수로 매겨요") }
        )
    }

    @Test
    fun `이벤트 기간이 아닌 달에는 달 기준 문구를 보여 준다`() {
        // 2027-02-05 12:00 KST — 오픈 기념 1차 이벤트가 끝난 다음 달
        ReferralEvent.clock = { java.time.Instant.parse("2027-02-05T03:00:00Z").toEpochMilli() }
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))
        assertTrue(all.any { it.contains("실시간 TOP 10 · 2027년 2월") })
        assertTrue(all.any { it.contains("이번 달 인정") })
        assertTrue(all.any { it.contains("순위표는 이번 달(KST)에 인정된 친구 수로 매겨요") })
        assertTrue(all.none { it.contains("순위표는 오픈 기념 1차 이벤트 기간") })
        // 금액 총합 문구는 이 달에도 나오지 않는다
        assertTrue(all.none { it.contains("49,000") || it.contains("최대 월") })
        assertTrue(all.any { it.contains("이 이벤트는 마감됐어요") })
    }

    @Test
    fun `마감 뒤에 열면 마감 안내가 보인다`() {
        // 2027-01-31 00:00:00 KST — 마감 이후
        ReferralEvent.clock = { java.time.Instant.parse("2027-01-30T15:00:00Z").toEpochMilli() }
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))
        assertTrue(all.any { it == ReferralEvent.PERIOD_TEXT })
        assertTrue(all.any { it.contains("이 이벤트는 마감됐어요") })
    }

    @Test
    fun `초대 코드를 넣고 운행 3건 전이면 pending 상태를 보여 준다`() {
        val store = ReferralStore(context())
        store.enteredCode = "AB23CD"
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))
        assertTrue(all.any { it.contains("친구 코드 AB23CD · 등록됨") })
        assertTrue(all.any { it.contains("0/3건") })
        assertTrue(all.any { it.contains("3건이 쌓이면 자동으로 인정돼요") })
        // 입력 칸은 더 이상 없다 (기기당 평생 1회)
        assertTrue(all.none { it == "6자리 코드" })
    }

    @Test
    fun `인정 완료된 기기는 인정 완료 문구를 보여 주고 다시 입력 칸을 보여 주지 않는다`() {
        val store = ReferralStore(context())
        store.enteredCode = "AB23CD"
        store.eventSent = true
        store.sentMonth = "2026-12"
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))
        assertTrue(all.any { it.contains("친구 코드 AB23CD · 인정 완료") })
        assertTrue(all.any { it.contains("2026년 12월 추천 인원으로 집계됐어요") })
        assertTrue(all.none { it == "6자리 코드" })
    }

    @Test
    fun `닉네임을 바꿔 두면 화면에 그 닉네임이 보인다`() {
        ReferralStore(context()).nickname = "밤길기사"
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))
        assertTrue(all.any { it.contains("닉네임 · 밤길기사") })
    }

    @Test
    fun `내 코드 형식은 화면의 코드와 같다`() {
        val activity = open()
        val myCode = ReferralManager.myCode(activity)
        assertTrue(ReferralCode.isValid(myCode))
    }
}
