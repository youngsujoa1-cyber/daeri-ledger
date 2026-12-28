package com.youngsu.daeriledger.ui.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.ReferralCode
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.ReferralReward
import com.youngsu.daeriledger.data.ReferralStore
import com.youngsu.daeriledger.ui.referral.ReferralActivity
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
        assertTrue(all.any { it.contains("이번 달 인정") })
        assertTrue(all.any { it.contains("현재 순위") })
        assertTrue(all.any { it.contains("공유하기") })
        assertTrue(all.any { it.contains("친구 초대 코드") })
        assertTrue(all.any { it == "등록" })
        assertTrue(all.any { it.contains("실시간 TOP 10") })
        assertTrue(all.any { it.contains("새로고침") })

        // 보상 표 — 최대 월 49,000원
        assertTrue(all.any { it.contains("최대 월 49,000원") })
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
