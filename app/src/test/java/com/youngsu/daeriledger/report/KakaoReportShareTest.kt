package com.youngsu.daeriledger.report

import android.app.Activity
import android.graphics.Bitmap
import com.kakao.sdk.common.KakaoSdk
import com.kakao.sdk.template.model.FeedTemplate
import com.youngsu.daeriledger.BuildConfig
import com.youngsu.daeriledger.util.AppShare
import kotlinx.serialization.json.Json
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 하루 운행 리포트 **카카오톡 공식 공유** (v1.1.10)
 * 사용자 요청: `"난 그냥자동으로가길원하는데"`
 *
 * 확인하는 것:
 *  · 카톡 말풍선에 들어갈 **피드 템플릿** — 제목·설명·그림·`대리장부 다운받기` 버튼·스토어 링크
 *  · 그림 비율이 리포트 카드 비율 그대로인가 (`1080x1580` → `800x1170`)
 *  · 카톡이 없는 폰/키가 없는 빌드에서는 **공유가 막히지 않고** 공유 시트로 물러나는가
 *  · 공유용 PNG 파일이 캐시에 실제로 써지는가 (카카오 업로드에 쓰는 파일)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KakaoReportShareTest {

    private val day = LocalDate.of(2026, 12, 13)

    @Test
    fun `피드 템플릿에 그림과 제목과 다운받기 버튼이 들어간다`() {
        val template = KakaoReportShare.template(
            day = day,
            imageUrl = "https://t1.kakaocdn.net/report.png",
            widthPx = 800,
            heightPx = 1170
        )

        val content = template.content
        assertNotNull("그림 칸이 없어요", content)
        assertEquals("https://t1.kakaocdn.net/report.png", content.imageUrl)
        val title = content.title ?: ""
        assertEquals(KakaoReportShare.title(day), title)
        assertTrue(
            "제목에 날짜가 빠졌어요: $title",
            title.contains(BizTime.dayTitle(day))
        )
        assertTrue("제목에 앱 이름이 빠졌어요: $title", title.contains("대리장부"))
        assertEquals(KakaoReportShare.DESCRIPTION, content.description)
        assertEquals(800, content.imageWidth)
        assertEquals(1170, content.imageHeight)

        // 그림·버튼 모두 정식 출시판 스토어를 가리켜야 한다
        val store = "https://play.google.com/store/apps/details?id=com.youngsu.daeriledger"
        assertEquals(store, AppShare.playStoreUrl())
        assertEquals(store, content.link?.webUrl)
        assertEquals(store, content.link?.mobileWebUrl)

        val buttons = template.buttons
        assertNotNull("버튼이 없어요", buttons)
        assertEquals(1, buttons!!.size)
        assertEquals(KakaoReportShare.DOWNLOAD_BUTTON, buttons[0].title)
        assertEquals("대리장부 다운받기", buttons[0].title)
        assertEquals(store, buttons[0].link?.webUrl)
    }

    @Test
    fun `그림 비율은 리포트 카드 비율을 그대로 지킨다`() {
        assertEquals(800 to 1170, KakaoReportShare.ratio(1080, 1580))
        // 가로로 긴 카드, 정사각형, 잘못된 크기
        assertEquals(800 to 400, KakaoReportShare.ratio(2000, 1000))
        assertEquals(800 to 800, KakaoReportShare.ratio(1080, 1080))
        assertEquals(KakaoReportShare.RATIO_WIDTH to KakaoReportShare.RATIO_WIDTH, KakaoReportShare.ratio(0, 0))
    }

    @Test
    fun `카톡이 없으면 공유가 막히지 않고 공유 시트로 물러난다`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        var fellBack = false
        KakaoReportShare.share(activity, bitmap, day) { fellBack = true }

        // 이 테스트 환경에는 카카오톡이 없다 → 카카오 공유 대신 공유 시트로 가야 한다
        assertTrue("카톡이 없는데 공유가 멈췄어요", fellBack)
    }

    @Test
    fun `카톡으로 나가는 피드 템플릿 JSON 이 카카오 규격과 맞는다`() {
        val template = KakaoReportShare.template(
            day = day,
            imageUrl = "https://mud-kage.kakao.com/report.png",
            widthPx = 800,
            heightPx = 1170
        )
        val json = Json { encodeDefaults = true }.encodeToString(FeedTemplate.serializer(), template)

        // 카카오 문서(메시지 템플릿 > 기본 템플릿 > 피드)의 칸 이름 그대로여야 카톡이 읽는다
        assertTrue("object_type 이 feed 가 아니에요: $json", json.contains("\"object_type\":\"feed\""))
        assertTrue("그림 주소 칸이 없어요: $json", json.contains("\"image_url\":\"https://mud-kage.kakao.com/report.png\""))
        assertTrue("그림 비율이 빠졌어요: $json", json.contains("\"image_width\":800") && json.contains("\"image_height\":1170"))
        assertTrue("버튼이 없어요: $json", json.contains("\"title\":\"대리장부 다운받기\""))
        assertTrue(
            "버튼·그림 링크가 스토어가 아니에요: $json",
            json.contains("\"mobile_web_url\":\"https://play.google.com/store/apps/details?id=com.youngsu.daeriledger\"")
        )
    }

    @Test
    fun `카카오 초기화가 안 돼도 앱과 공유가 멈추지 않는다`() {
        // 실제 폰에서는 서명 인증서가 있어 초기화가 그대로 되지만, 이 테스트 환경(서명 없는 JVM)처럼
        // 초기화가 실패하는 때에도 공유를 누르면 공유 시트로 물러나야 한다 — DaeriLedgerApp.initKakaoShare 의 runCatching
        val app = RuntimeEnvironment.getApplication()
        runCatching { KakaoSdk.init(app, "test-native-key") }

        assertFalse("카톡이 없는데 카카오 공유를 쓴다고 답했어요", KakaoReportShare.isAvailable(app))
    }

    @Test
    fun `카카오에 올릴 PNG 파일이 캐시에 써진다`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bitmap = Bitmap.createBitmap(120, 180, Bitmap.Config.ARGB_8888)

        val file = ReportExport.cacheFile(activity, bitmap, day)
        assertNotNull("공유용 파일을 쓰지 못했어요", file)
        assertTrue("파일이 비어 있어요", file!!.length() > 0)
        assertTrue("파일 이름에 날짜가 빠졌어요: ${file.name}", file.name.contains(BizTime.dayKey(day)))
        assertTrue(
            "카카오 업로드 상한(5MB)을 넘었어요: ${file.length()}",
            file.length() <= KakaoReportShare.MAX_IMAGE_BYTES
        )
    }
}
