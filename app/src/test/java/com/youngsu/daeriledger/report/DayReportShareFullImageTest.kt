package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * 하루 운행 리포트 공유 (v1.1.13) — **전체 그림이 잘리지 않고 보인다.**
 *
 * 사용자 제보: 카카오톡 피드 카드(v1.1.10~1.1.12)는 세로로 긴 리포트를 미리보기에서 잘라
 * 아래 줄이 가려졌다. `"다보이는게중요하거든"`, `"그럼차라리없애자"`
 *
 * 확인하는 것:
 *  · 공유 파일이 그림을 **자르지 않고** 원본 크기 그대로 담는가 (세로로 긴 리포트)
 *  · `DayReportActivity.share()` 가 카카오 피드 공유를 거치지 않고 **공유 시트로 바로** 가는가
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DayReportShareFullImageTest {

    private val day = LocalDate.of(2026, 12, 13)

    @Test
    fun `공유 파일이 세로로 긴 리포트를 자르지 않고 그대로 담는다`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // 실제 리포트와 같은 세로로 긴 비율 (1080 x 2400)
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)

        val file = ReportExport.cacheFile(context, bitmap, day)
        assertNotNull("공유용 PNG 를 만들지 못했어요", file)
        assertTrue("공유용 PNG 가 없어요: ${file!!.absolutePath}", file.isFile && file.length() > 0)

        val shared = BitmapFactory.decodeFile(file.absolutePath)
        assertNotNull("공유용 PNG 를 읽지 못했어요", shared)
        assertEquals("공유 그림의 가로가 잘렸어요", bitmap.width, shared!!.width)
        assertEquals("공유 그림의 세로가 잘렸어요 — 아래 줄이 가려집니다", bitmap.height, shared.height)
        assertEquals("공유 파일 이름이 바뀌었어요", ReportExport.fileName(day), file.name)
    }

    @Test
    fun `공유는 카카오 피드 카드를 거치지 않고 공유 시트로 바로 간다`() {
        // v1.1.13 — 피드 카드 미리보기에서 잘리던 문제로 카톡 공식 공유를 뺐다.
        //  코드가 다시 카카오 피드로 돌아가면 이 테스트가 먼저 알려 준다.
        val source = activitySource()
        assertTrue("DayReportActivity 소스를 찾지 못했어요: ${source.absolutePath}", source.isFile)
        val text = source.readText()

        assertFalse(
            "DayReportActivity 가 다시 카카오 피드 공유를 씁니다 — 카톡 미리보기에서 리포트가 잘립니다",
            text.contains("KakaoReportShare.share(")
        )
        val shareBody = text.substringAfter("private fun share()", "").substringBefore("private fun save()")
        assertTrue("share() 를 찾지 못했어요", shareBody.isNotEmpty())
        assertTrue("share() 가 공유 시트로 보내지 않아요", shareBody.contains("shareSheet(image)"))
    }

    /** 테스트는 `app/` 에서 도니, 어디서 돌아도 찾도록 두 자리를 본다 */
    private fun activitySource(): File {
        val relative = "src/main/java/com/youngsu/daeriledger/ui/report/DayReportActivity.kt"
        return listOf(File(relative), File("app/$relative"))
            .firstOrNull { it.isFile }
            ?: File(relative)
    }
}
