package com.youngsu.daeriledger.data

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
 * **이달의 추천왕** 기기 상태 (`ReferralStore`, v1.1.45) — SharedPreferences `referral`.
 * 초대 코드는 기기당 평생 1회(한 번 넣으면 지우지 않는 한 그대로), pending/인정 상태·설치 리퍼러 확인 횟수를 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReferralStoreTest {

    private lateinit var context: Context
    private lateinit var store: ReferralStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = ReferralStore(context)
        store.clearAllForTest()
        ReferralManager.invalidate()
    }

    @Test
    fun `처음에는 아무 코드도 없고 닉네임도 비어 있다`() {
        assertEquals("", store.nickname)
        assertEquals("", store.enteredCode)
        assertFalse(store.hasEntered)
        assertFalse(store.isPending)
        assertFalse(store.eventSent)
        // 기본 닉네임은 기사님_ + 내 코드 뒤 4자리
        val myCode = ReferralManager.myCode(context)
        assertEquals("기사님_" + myCode.takeLast(4), ReferralManager.myNickname(context))
    }

    @Test
    fun `초대 코드를 넣으면 pending 이고 인정 이벤트를 보내면 pending 이 아니다`() {
        store.enteredCode = "4K8M9P"
        assertTrue(store.hasEntered)
        assertTrue(store.isPending)

        // 같은 저장소를 다시 읽어도 그대로 — 기기당 평생 1회
        val again = ReferralStore(context)
        assertEquals("4K8M9P", again.enteredCode)
        assertTrue(again.isPending)

        again.eventSent = true
        again.sentMonth = "2026-12"
        again.sentAt = 1_800_000_000_000L
        assertTrue(again.hasEntered)
        assertFalse(again.isPending)
        assertEquals("2026-12", store.sentMonth)
        assertEquals(1_800_000_000_000L, store.sentAt)
    }

    @Test
    fun `닉네임과 프로필 동기화 상태를 기억한다`() {
        store.nickname = "밤길기사"
        assertEquals("밤길기사", ReferralManager.myNickname(context))

        store.profileCode = ReferralManager.myCode(context)
        store.profileNickname = "밤길기사"
        store.profileSyncedAt = 1234L
        assertEquals(1234L, ReferralStore(context).profileSyncedAt)
        assertEquals("밤길기사", ReferralStore(context).profileNickname)
    }

    @Test
    fun `설치 리퍼러 확인 횟수와 완료 여부를 기억한다`() {
        assertFalse(store.referrerChecked)
        assertEquals(0, store.referrerAttempts)
        store.referrerAttempts = 1
        store.referrerChecked = true
        store.referrerApplied = "4K8M9P"
        val again = ReferralStore(context)
        assertTrue(again.referrerChecked)
        assertEquals(1, again.referrerAttempts)
        assertEquals("4K8M9P", again.referrerApplied)
    }

    @Test
    fun `이벤트 안내 팝업의 하루 숨김과 다시 보지 않기를 기억한다`() {
        // 처음에는 숨김 없음 → 팝업 가능
        assertFalse(store.eventPopupHideForever)
        assertEquals("", store.eventPopupSnoozedDay)

        // 닫기 → 오늘 하루만 숨김 (날짜만 기억)
        store.eventPopupSnoozedDay = "2026-12-28"
        val again = ReferralStore(context)
        assertFalse(again.eventPopupHideForever)
        assertEquals("2026-12-28", again.eventPopupSnoozedDay)

        // 다시 보지 않기 → 영구 숨김
        store.eventPopupHideForever = true
        assertTrue(ReferralStore(context).eventPopupHideForever)

        // clearAllForTest 뒤에는 둘 다 지워진다
        store.clearAllForTest()
        val clean = ReferralStore(context)
        assertFalse(clean.eventPopupHideForever)
        assertEquals("", clean.eventPopupSnoozedDay)
    }

    @Test
    fun `내 코드는 같은 기기에서 항상 같다`() {
        val a = ReferralManager.myCode(context)
        val b = ReferralManager.myCode(context)
        assertEquals(a, b)
        assertEquals(6, a.length)
        assertTrue(ReferralCode.isValid(a))
    }
}
