package com.youngsu.daeriledger.ui.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.LedgerSyncStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * **투폰·쓰리폰 묶기 화면** (`LedgerLinkActivity`, v1.1.27).
 *
 * v1.1.26 에서 `이 폰` 카드에 `roundedCard(this, accentColor(), accentColor())` 처럼
 * 해석된 색(int)을 넘겨 `Context.color()` 가 `Resources.NotFoundException` 으로 죽었다.
 * 이 화면은 설정에서 누르면 열리자마자 죽었으므로, 여기서 `onCreate` 가 끝까지 도는지와
 * 이 폰 카드에 앰버 테두리가 실제로 걸리는지를 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class LedgerLinkActivityTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun open(): LedgerLinkActivity =
        Robolectric.buildActivity(LedgerLinkActivity::class.java).setup().get()

    /** 화면 안의 기기 카드들 (item_link_device.xml 의 deviceCard) */
    private fun deviceCards(activity: LedgerLinkActivity): List<View> {
        val out = ArrayList<View>()
        fun walk(v: View) {
            if (v.id == R.id.deviceCard) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(activity.findViewById(android.R.id.content))
        return out
    }

    /**
     * 카드 배경(GradientDrawable)의 테두리 색.
     * `GradientDrawable` 에는 테두리 색을 읽는 공개 메서드가 없어, 안쪽 `GradientState.mStrokeColors` 를 읽는다.
     */
    private fun strokeColor(view: View): Int? {
        val bg = view.background as? GradientDrawable ?: return null
        return runCatching {
            val stateField = GradientDrawable::class.java.getDeclaredField("mGradientState")
            stateField.isAccessible = true
            val state = stateField.get(bg) ?: return null
            val strokeField = state.javaClass.getDeclaredField("mStrokeColors")
            strokeField.isAccessible = true
            (strokeField.get(state) as? ColorStateList)?.defaultColor
        }.getOrNull()
    }

    /** 카드 배경의 채움색 — 공개 getter 로 읽는다 */
    private fun fillColor(view: View): Int? =
        (view.background as? GradientDrawable)?.color?.defaultColor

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
    fun `묶기 전 화면이 죽지 않고 열리고 이 폰 카드에 앰버 테두리가 걸린다`() {
        val activity = open()

        val cards = deviceCards(activity)
        assertEquals(1, cards.size)
        // 이 폰 카드는 surface_high 로 칠하고 앰버(accent) 테두리를 두른다 (예전엔 해석된 색을 리소스 id 로 넘겨 죽었다)
        assertEquals(ContextCompat.getColor(context(), R.color.surface_high), fillColor(cards[0]))
        assertEquals(
            "이 폰 카드는 accent 색 테두리",
            ContextCompat.getColor(context(), R.color.accent),
            strokeColor(cards[0])
        )
        // 이 폰 표시 배지는 그대로 보인다
        assertEquals(View.VISIBLE, activity.findViewById<TextView>(R.id.deviceBadge).visibility)
    }

    @Test
    fun `묶기 전 화면은 6자리 코드 안내와 사용법 카드를 보여 준다`() {
        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))

        assertTrue(all.any { it.contains("폰 1대") })
        assertTrue(all.any { it.contains("아직 묶지 않았어요") })
        assertTrue(all.any { it.contains("이렇게 하면 10초면 끝나요") })
        assertTrue(all.any { it.contains("이 폰의 일지 만들기") })
        assertTrue(all.any { it.contains("6자리 코드로 묶기") })
        // v1.1.28 — 오늘 이후만 맞춘다는 안내
        assertTrue(
            all.any {
                it.contains("오늘 탄 콜·지출과 앞으로 새로 적는 기록만 실시간으로 맞춰져요") &&
                    it.contains("JSON 백업/복원")
            }
        )
    }

    @Test
    fun `구글 계정이 연결돼 있으면 로그아웃 단추와 같은 구글 일지 찾기 단추가 보인다`() {
        val store = LedgerSyncStore(context())
        store.clearAllForTest()
        store.googleUid = "g-uid"
        store.googleEmail = "youngsu@gmail.com"
        // uid 는 비워 둠 — 자동 합류 확인이 네트워크를 타지 않고 바로 할 일 없음으로 끝난다

        val activity = open()
        val all = texts(activity.findViewById(android.R.id.content))

        // v1.1.30 — 한 번 구글 로그인하면 로그아웃할 곳이 없었다 → 로그아웃 단추 추가
        assertTrue(all.any { it == "로그아웃" })
        assertTrue(all.any { it.contains("youngsu@gmail.com 연결돼 있어요") })
        assertTrue(all.any { it == "사용 중" })
        // 아직 안 묶인 폰이라면 직접 같은 구글 계정의 일지를 다시 찾아볼 수 있다
        assertTrue(all.any { it.contains("같은 구글 계정의 일지 찾기") })
        // 연결 전에는 `연결하기` 단추가 보이지 않는다
        assertTrue(all.none { it == "연결하기" })
    }

    @Test
    fun `두 폰이 묶인 상태에서는 카드 두 장에 이 폰만 앰버 테두리다`() {
        val store = LedgerSyncStore(context())
        val now = 1_766_000_000_000L
        store.groupId = "group_test"
        store.uid = "uid_test"
        store.devices = listOf(
            LedgerSyncStore.DeviceInfo(store.deviceId, "uid_test", "SM-S936N", now, now),
            LedgerSyncStore.DeviceInfo("d_other_phone", "uid_test", "SM-G991N", now, now)
        )

        val activity = open()

        val cards = deviceCards(activity)
        assertEquals(2, cards.size)
        val accent = ContextCompat.getColor(context(), R.color.accent)
        val amber = cards.filter { strokeColor(it) == accent }
        assertEquals(1, amber.size)
        // 다른 폰 카드는 기본 카드 테두리(outline) 그대로다
        assertEquals(
            ContextCompat.getColor(context(), R.color.outline),
            strokeColor(cards.first { strokeColor(it) != accent })
        )

        val all = texts(activity.findViewById(android.R.id.content))
        assertTrue(all.any { it.contains("폰 2대") })
        assertTrue(all.any { it.contains("SM-G991N") })
        // 한 대 더 묶을 자리가 남아 있으므로 `+ 한 대 더` 카드가 있다
        assertTrue(all.any { it == "한 대 더" })
    }
}
