package com.youngsu.daeriledger.report

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.R
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 하루 운행 리포트 화면 배치 (v1.1.42) — **`합계` 줄과 안내 문구가 겹쳐 보이지 않는다.**
 *
 * 실기기 제보(2026-12-27 02:43): 하루 운행 리포트 화면에서 리포트 그림이 화면 끝에서 잘릴 때
 * 잘린 `합계` 줄 바로 아래에 고정 안내 문구(`총수입 = 총매출 + 팁 …`)가 붙어 위아래로 겹쳐 보였다.
 * 그림은 세로로 길어 화면보다 크므로 스크롤 끝에서 어느 줄이든 잘릴 수 있다 — 그래서 안내 문구를
 * 고정 영역에서 꺼내 **스크롤 안, 그림 아래**로 옮겼다. 그러면 잘린 그림 위에 다른 글자가 붙지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DayReportLayoutTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun inflate(): View {
        val themed = ContextThemeWrapper(context, R.style.Theme_DaeriLedger)
        return LayoutInflater.from(themed).inflate(R.layout.activity_day_report, null)
    }

    @Test
    fun `안내 문구는 고정 영역이 아니라 리포트 그림을 따라 스크롤된다`() {
        val root = inflate()
        val scroll = root.findViewById<ScrollView>(R.id.reportScroll)
        val image = root.findViewById<View>(R.id.reportImage)
        val definition = root.findViewById<TextView>(R.id.definitionText)
        assertNotNull("reportScroll 를 찾지 못했어요", scroll)
        assertNotNull("reportImage 를 찾지 못했어요", image)
        assertNotNull("definitionText 를 찾지 못했어요", definition)

        // ① 안내 문구가 ScrollView 안에 있어야 한다 — 고정 영역에 있으면 잘린 그림 줄과 붙어 겹쳐 보인다
        var parent: Any? = definition.parent
        var insideScroll = false
        while (parent != null) {
            if (parent === scroll) {
                insideScroll = true
                break
            }
            parent = (parent as? View)?.parent
        }
        assertTrue("안내 문구가 스크롤 밖(고정 영역)에 있어 잘린 그림과 겹쳐 보입니다", insideScroll)

        // ② 그림 바로 아래에 와야 한다
        val container = definition.parent as ViewGroup
        val imageIndex = container.indexOfChild(image)
        val definitionIndex = container.indexOfChild(definition)
        assertTrue("그림과 안내 문구가 같은 칸에 있어야 해요", imageIndex >= 0 && definitionIndex >= 0)
        assertTrue("안내 문구는 리포트 그림 아래에 있어야 합니다", definitionIndex > imageIndex)

        // ③ 그림 밑변과 안내 문구 사이에 여백이 있어야 한다
        val topMargin = (definition.layoutParams as ViewGroup.MarginLayoutParams).topMargin
        assertTrue("안내 문구 위 여백이 있어야 합니다 (topMargin=${topMargin}px)", topMargin > 0)

        // ④ 안내 문구가 화면의 고정 영역(버튼 칸) 바로 위에 남아 있지 않아야 한다 — 루트의 직계 자식이 아니다
        assertTrue("안내 문구가 아직 루트 고정 영역의 직계 자식입니다", definition.parent !== root)
    }
}
