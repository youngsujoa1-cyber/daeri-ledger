package com.youngsu.daeriledger.report

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import com.youngsu.daeriledger.util.AppShare
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 하루 운행 리포트 **공유** — 사용자 요청 (v1.1.9)
 * `"대리장부 리포트공유할때 플레이스토어링크도같이가면안돼?"`
 *
 * 확인하는 것:
 *  · 공유 글이 대리장부 소개 + **플레이 스토어 링크**를 담는가 (링크는 한 줄에 혼자)
 *  · 공유 시트로 나가는 인텐트가 그림과 **같은 글**을 함께 넘기는가
 *  · 그림만 받는 앱(카카오톡 등)을 위해 **카드 꼬리말**에도 같은 링크가 남는가
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReportExportTest {

    private val day = LocalDate.of(2026, 12, 13)

    @Test
    fun `공유 글에 플레이 스토어 링크가 한 줄에 혼자 들어간다`() {
        val text = ReportExport.shareText(day)
        val lines = text.lines()

        assertEquals("링크는 마지막 줄에 혼자 있어야 카톡에서 눌린다", ReportExport.PLAY_STORE_URL, lines.last())
        assertTrue("리포트 날짜가 빠졌어요: $text", text.contains(BizTime.dayTitle(day)))
        assertTrue("앱 이름이 빠졌어요: $text", text.contains("대리장부"))
        assertTrue("내려받기 안내가 빠졌어요: $text", text.contains("플레이 스토어에서 받기"))
    }

    @Test
    fun `링크는 설치된 빌드가 아니라 정식 출시 패키지를 가리킨다`() {
        // 디버그·Pro 빌드에서 찍은 리포트라도 링크는 스토어에 올라간 대리장부를 가리켜야 한다
        assertEquals("com.youngsu.daeriledger", AppShare.PACKAGE)
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.youngsu.daeriledger",
            ReportExport.PLAY_STORE_URL
        )
    }

    @Test
    fun `공유 인텐트가 그림과 글을 함께 넘긴다`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        assertTrue("공유 시트를 열지 못했어요", ReportExport.share(activity, bitmap, day))

        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull("공유 인텐트가 없어요", chooser)
        // createChooser 는 고른 인텐트를 EXTRA_INTENT 로 감싼다
        val send = if (chooser.action == Intent.ACTION_CHOOSER) {
            @Suppress("DEPRECATION")
            chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        } else {
            chooser
        }
        assertNotNull("공유 인텐트가 없어요", send)
        send!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertNotNull("리포트 그림이 빠졌어요", send.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
        assertNotNull("그림을 읽을 권한이 빠졌어요", send.clipData)
        assertEquals(
            "공유 글에 링크가 빠졌어요",
            ReportExport.shareText(day),
            send.getStringExtra(Intent.EXTRA_TEXT)
        )
        assertTrue(
            "공유 글이 플레이 스토어 링크를 담지 않았어요",
            send.getStringExtra(Intent.EXTRA_TEXT)!!.contains(ReportExport.PLAY_STORE_URL)
        )
        // 그림(uri)과 글(text)이 clipData 에 함께 있어야 앱 따라 글이 사라지지 않는다
        assertEquals(2, send.clipData!!.itemCount)
    }
}
