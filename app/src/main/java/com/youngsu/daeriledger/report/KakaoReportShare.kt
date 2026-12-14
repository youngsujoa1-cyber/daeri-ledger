package com.youngsu.daeriledger.report

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.kakao.sdk.share.ShareClient
import com.kakao.sdk.template.model.Button
import com.kakao.sdk.template.model.Content
import com.kakao.sdk.template.model.FeedTemplate
import com.kakao.sdk.template.model.Link
import com.youngsu.daeriledger.BuildConfig
import com.youngsu.daeriledger.util.AppShare
import com.youngsu.daeriledger.util.BizTime
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * 하루 운행 리포트를 **카카오톡 공식 공유**(피드 템플릿)로 보낸다 (v1.1.10).
 *
 * 사용자: `"난 그냥자동으로가길원하는데"` — `공유하기` 를 누르면 카톡 친구·단톡방 고르기가 바로 열리고,
 * 말풍선 하나에 **리포트 그림 + 노란 `대리장부 다운받기` 버튼**이 함께 가는 쪽을 골랐다.
 *
 * 흐름:
 *  1. 카톡이 깔려 있는지 확인 ([ShareClient.isKakaoTalkSharingAvailable]) — 없으면 부른 쪽이 공유 시트로 물러난다
 *  2. 리포트 그림을 카카오에 올려 주소를 받고 (`uploadImage`, 5MB 넘으면 살짝 줄여 JPEG 로)
 *  3. [FeedTemplate] (제목·설명·그림·다운받기 버튼)을 만들어 카톡 공유 창을 연다 (`shareDefault`)
 *
 * 어느 단계든 실패하면 [share] 에 넘긴 `onFallback` 이 불려 **지금까지 쓰던 안드로이드 공유 시트**로 간다 —
 * 카톡이 없거나, 카카오 앱 키가 없는 오픈소스 빌드이거나, 지하에서 업로드가 막힌 때도 공유는 그대로 된다.
 */
object KakaoReportShare {

    /** 카카오 이미지 업로드 상한 — 넘으면 카카오가 거부한다 */
    const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

    /** 템플릿에 적는 그림의 기준 폭 — 카톡은 **비율만** 보므로 실제 카드 크기를 그대로 적지 않는다 */
    const val RATIO_WIDTH = 800

    /** 템플릿 설명 줄 */
    const val DESCRIPTION = "총수입 · 동선 지도 한눈에 보기"

    /** 말풍선 아래 버튼 이름 */
    const val DOWNLOAD_BUTTON = "대리장부 다운받기"

    /** 그림 만들기·파일 쓰기는 워커에서 — 공유를 눌러도 화면이 멈추지 않게 */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "kakao-report-share") }
    private val main = Handler(Looper.getMainLooper())

    /** 카카오 앱 키가 들어 있는 빌드인가 (오픈소스 빌드는 빈 값) */
    fun isConfigured(): Boolean = BuildConfig.KAKAO_NATIVE_KEY.isNotBlank()

    /** 카톡이 깔려 있고 앱 키도 있으면 카카오톡 공식 공유를 쓸 수 있다 */
    fun isAvailable(context: Context): Boolean = isConfigured() && runCatching {
        ShareClient.instance.isKakaoTalkSharingAvailable(context)
    }.getOrDefault(false)

    /** 피드 템플릿 제목 — `대리장부 — 12월 13일(토) 운행 리포트` */
    fun title(day: LocalDate): String = "대리장부 — ${BizTime.dayTitle(day)} 운행 리포트"

    /**
     * 카톡에 보낼 피드 템플릿.
     *
     * 그림이 아직 안 올라갔으면 `imageUrl` 은 null — 카톡은 그림 없이 글·버튼만 보여 준다.
     * `widthPx`·`heightPx` 는 카드 비율([ratio])을 적는다.
     */
    fun template(
        day: LocalDate,
        imageUrl: String?,
        widthPx: Int = RATIO_WIDTH,
        heightPx: Int = RATIO_WIDTH
    ): FeedTemplate {
        // 버튼·그림 모두 정식 출시판 스토어 주소로 — 디버그·Pro 빌드에서 찍은 리포트여도 같은 곳을 가리킨다
        val store = AppShare.playStoreUrl()
        val link = Link(webUrl = store, mobileWebUrl = store)
        return FeedTemplate(
            content = Content(
                title = title(day),
                imageUrl = imageUrl,
                link = link,
                description = DESCRIPTION,
                imageWidth = widthPx,
                imageHeight = heightPx
            ),
            buttons = listOf(Button(DOWNLOAD_BUTTON, link))
        )
    }

    /** 그림 비율 — 폭 800 기준으로 높이를 맞춘다 (`1080x1580` → `800x1170`) */
    fun ratio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return RATIO_WIDTH to RATIO_WIDTH
        val h = (RATIO_WIDTH.toFloat() * height / width).roundToInt().coerceAtLeast(1)
        return RATIO_WIDTH to h
    }

    /**
     * 카카오톡 공유를 시작한다. 시작하지 못했으면 **그 자리에서** `onFallback` 을 부르고,
     * 업로드·전송이 중간에 실패해도 메인 스레드에서 `onFallback` 을 부른다.
     *
     * 부른 쪽은 `onFallback` 안에서 기존 공유 시트([ReportExport.share])로 넘어가면 된다.
     */
    fun share(activity: Activity, bitmap: Bitmap, day: LocalDate, onFallback: () -> Unit) {
        if (!isAvailable(activity)) {
            onFallback()
            return
        }
        val app = activity.applicationContext
        worker.execute {
            val file = prepareFile(app, bitmap, day)
            if (file == null) {
                post(onFallback)
                return@execute
            }
            upload(file, bitmap.width, bitmap.height, activity, day, onFallback)
        }
    }

    /**
     * 카카오에 올릴 그림 파일 — 평소에는 리포트 PNG 그대로.
     * 5MB 를 넘으면 카카오가 거부하므로 조금씩 줄여 JPEG 로 다시 쓴다 (비율은 그대로).
     */
    private fun prepareFile(context: Context, bitmap: Bitmap, day: LocalDate): File? {
        val png = ReportExport.cacheFile(context, bitmap, day) ?: return null
        if (png.length() <= MAX_IMAGE_BYTES) return png

        for (scale in listOf(0.8f, 0.6f, 0.45f, 0.3f)) {
            val shrunk = runCatching { shrink(bitmap, scale) }.getOrNull() ?: continue
            val jpg = File(png.parentFile, png.nameWithoutExtension + ".jpg")
            val ok = runCatching {
                jpg.outputStream().use { out -> shrunk.compress(Bitmap.CompressFormat.JPEG, 90, out) }
            }.isSuccess
            if (ok && jpg.length() <= MAX_IMAGE_BYTES) return jpg
        }
        return null
    }

    private fun shrink(bitmap: Bitmap, scale: Float): Bitmap {
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    /** 그림을 카카오에 올리고, 받은 주소로 피드 템플릿을 만들어 카톡 공유 창을 연다 */
    private fun upload(
        file: File,
        width: Int,
        height: Int,
        activity: Activity,
        day: LocalDate,
        onFallback: () -> Unit
    ) {
        val client = runCatching { ShareClient.instance }.getOrNull()
        if (client == null) {
            post(onFallback)
            return
        }
        val uploaded = runCatching {
            client.uploadImage(file) { result, error ->
                val url = result?.infos?.original?.url
                if (error != null || url.isNullOrBlank()) {
                    post(onFallback)
                } else {
                    send(activity, day, url, width, height, onFallback)
                }
            }
        }
        if (uploaded.isFailure) post(onFallback)
    }

    private fun send(
        activity: Activity,
        day: LocalDate,
        imageUrl: String,
        width: Int,
        height: Int,
        onFallback: () -> Unit
    ) {
        val (w, h) = ratio(width, height)
        val template = template(day, imageUrl, w, h)
        val sent = runCatching {
            ShareClient.instance.shareDefault(activity, template) { result, error ->
                val intent = result?.intent
                if (error != null || intent == null) {
                    post(onFallback)
                    return@shareDefault
                }
                main.post {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        runCatching { activity.startActivity(intent) }.onFailure { onFallback() }
                    }
                }
            }
        }
        if (sent.isFailure) post(onFallback)
    }

    private fun post(block: () -> Unit) {
        main.post { runCatching(block) }
    }
}
