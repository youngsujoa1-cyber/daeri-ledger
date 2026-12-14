package com.youngsu.daeriledger.report

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.kakao.sdk.common.KakaoSdk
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
 * 하루 운행 리포트를 **카카오톡 공식 공유**(피드 템플릿)로 보낸다 (v1.1.10 → v1.1.11).
 *
 * 사용자: `"난 그냥자동으로가길원하는데"` — `공유하기` 를 누르면 카톡 친구·단톡방 고르기가 바로 열리고,
 * 말풍선 하나에 **리포트 그림 + 노란 `대리장부 다운받기` 버튼**이 함께 가는 쪽을 골랐다.
 *
 * ## v1.1.11 — 조용히 물러나던 이유를 남긴다
 *
 * v1.1.10 은 어느 단계든 실패하면 **아무 말 없이** 안드로이드 공유 시트로 넘어갔다. 실기기 제보
 * (2026-12-14, 사용자 `"노란버튼이어딨어?"`)처럼 노란 버튼이 안 나오는 때에 **왜** 그런지 알 수 없어
 * 디버깅이 안 됐다. 그래서
 *  - 초기화·카톡 확인·그림 업로드·전송 실패를 [lastError] 에 **짧은 한국어 사유**로 남기고 (`Log.w` 도 함께),
 *  - 카톡이 깔려 있는지 미리 보고(`isAvailable`) **아니라고 나와도 한 번은 그대로 시도**한다 —
 *    그 검사는 카톡 서명·해석까지 따져서, 카톡이 멀쩡한데도 `false` 가 나올 수 있다,
 *  - **그림 업로드가 실패해도 공유를 접지 않는다** — 그림 없이 글·노란 버튼만 담아 보낸다.
 *
 * 흐름:
 *  1. 리포트 그림을 카카오에 올려 주소를 받고 (`uploadImage`, 5MB 넘으면 살짝 줄여 JPEG 로)
 *  2. [FeedTemplate] (제목·설명·그림·다운받기 버튼)을 만들어 카톡 공유 창을 연다 (`shareDefault`)
 *  3. 카톡이 없거나 전송이 실패하면 [share] 에 넘긴 `onFallback` 이 **사유와 함께** 불려
 *     지금까지 쓰던 안드로이드 공유 시트로 간다 — 공유가 막히는 경우는 없다.
 */
object KakaoReportShare {

    /** 로그 태그 — 사용자가 보내 준 화면 녹화와 함께 보는 자리 */
    const val TAG = "DaeriLedger"

    /** 카카오 이미지 업로드 상한 — 넘으면 카카오가 거부한다 */
    const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

    /** 템플릿에 적는 그림의 기준 폭 — 카톡은 **비율만** 보므로 실제 카드 크기를 그대로 적지 않는다 */
    const val RATIO_WIDTH = 800

    /** 템플릿 설명 줄 */
    const val DESCRIPTION = "총수입 · 동선 지도 한눈에 보기"

    /** 말풍선 아래 버튼 이름 */
    const val DOWNLOAD_BUTTON = "대리장부 다운받기"

    /** 앱을 켤 때 `KakaoSdk.init` 이 실패한 이유 — 실패해도 앱은 그대로 뜬다 (v1.1.11) */
    @Volatile
    var initError: String? = null
        private set

    /** 마지막으로 카카오톡 공유를 못 한 이유 — 공유 시트로 물러날 때 화면에 한 줄로 보여 준다 */
    @Volatile
    var lastError: String? = null
        private set

    /** 그림 만들기·파일 쓰기는 워커에서 — 공유를 눌러도 화면이 멈추지 않게 */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "kakao-report-share") }
    private val main = Handler(Looper.getMainLooper())

    /**
     * 카카오 SDK 초기화 — 앱을 켤 때 한 번 ([com.youngsu.daeriledger.DaeriLedgerApp]).
     *
     * 실패해도 앱 실행을 막지 않는다. 다만 **이유를 남겨** 두었다가 공유가 안 될 때 화면에 보여 준다.
     */
    fun init(context: Context) {
        val key = BuildConfig.KAKAO_NATIVE_KEY
        if (key.isBlank()) return
        runCatching { KakaoSdk.init(context, key) }
            .onSuccess { initError = null }
            .onFailure {
                initError = short(it) ?: "초기화 실패"
                Log.w(TAG, "카카오 SDK 초기화 실패 — 카톡 공유를 건너뛴다", it)
            }
    }

    /** 카카오 앱 키가 들어 있는 빌드인가 (오픈소스 빌드는 빈 값) */
    fun isConfigured(): Boolean = BuildConfig.KAKAO_NATIVE_KEY.isNotBlank()

    /** 카톡이 깔려 있고 SDK 도 준비됐다고 **SDK 가 답했는지** — 못 믿을 때가 있어 시도의 참고로만 쓴다 */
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
     * 카카오톡 공유를 시작한다. 시작하지 못했거나 도중에 실패하면 `onFallback(사유)` 이 불리고,
     * 부른 쪽은 그 안에서 기존 공유 시트([ReportExport.share])로 넘어가면 된다.
     *
     * 사유가 null 이면 **알릴 것이 없는** 경우다 (앱 키가 없는 오픈소스 빌드 — 원래 조용히 공유 시트).
     */
    fun share(activity: Activity, bitmap: Bitmap, day: LocalDate, onFallback: (String?) -> Unit) {
        if (!isConfigured()) {
            onFallback(null)
            return
        }
        // SDK 가 준비되지 않았으면(초기화 실패·키 문제) 네트워크를 건드리지 않고 바로 물러난다 — v1.1.11
        val ready = runCatching { KakaoSdk.isInitialized }.getOrDefault(false)
        if (!ready) {
            val why = initError ?: "카카오 SDK 준비 실패"
            lastError = why
            Log.w(TAG, "카카오톡 공유를 시작하지 못했다: $why")
            onFallback(why)
            return
        }
        // SDK 가 "카톡 공유 가능"이라 답하지 않아도 **그대로 시도**한다 (v1.1.11) —
        //  그 검사는 카톡 앱 서명까지 따지므로, 멀쩡한 폰에서도 false 가 나와 조용히 물러나던 적이 있다
        if (!isAvailable(activity)) {
            Log.w(TAG, "카카오톡 공유 가능 검사가 false — 그래도 시도한다")
        }
        val app = activity.applicationContext
        worker.execute {
            val file = prepareFile(app, bitmap, day)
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

    /**
     * 그림을 카카오에 올리고, 받은 주소로 피드 템플릿을 만들어 카톡 공유 창을 연다.
     *
     * 그림이 안 올라가면(파일 쓰기 실패·네트워크·카카오 거부) **그림 없이** 그대로 보낸다 —
     * 사용자가 원한 것은 노란 `대리장부 다운받기` 버튼이 붙은 카톡 말풍선이고, 그림은 거들 뿐이다 (v1.1.11).
     */
    private fun upload(
        file: File?,
        width: Int,
        height: Int,
        activity: Activity,
        day: LocalDate,
        onFallback: (String?) -> Unit
    ) {
        if (file == null) {
            Log.w(TAG, "리포트 그림 파일을 만들지 못했다 — 그림 없이 보낸다")
            send(activity, day, null, width, height, onFallback)
            return
        }
        val client = runCatching { ShareClient.instance }.getOrNull()
        if (client == null) {
            post { fallback(initError ?: "카카오 SDK 초기화 실패", onFallback) }
            return
        }
        val started = runCatching {
            client.uploadImage(file) { result, error ->
                val url = result?.infos?.original?.url
                if (error != null || url.isNullOrBlank()) {
                    Log.w(TAG, "카카오 그림 업로드 실패 — 그림 없이 보낸다", error)
                    send(activity, day, null, width, height, onFallback)
                } else {
                    send(activity, day, url, width, height, onFallback)
                }
            }
        }
        started.onFailure {
            Log.w(TAG, "카카오 그림 업로드를 시작하지 못했다 — 그림 없이 보낸다", it)
            send(activity, day, null, width, height, onFallback)
        }
    }

    private fun send(
        activity: Activity,
        day: LocalDate,
        imageUrl: String?,
        width: Int,
        height: Int,
        onFallback: (String?) -> Unit
    ) {
        val (w, h) = ratio(width, height)
        val template = template(day, imageUrl, w, h)
        val sent = runCatching {
            ShareClient.instance.shareDefault(activity, template) { result, error ->
                val intent = result?.intent
                if (error != null || intent == null) {
                    val why = short(error) ?: "카톡 전송 실패"
                    post { fallback(why, onFallback) }
                    return@shareDefault
                }
                main.post {
                    if (activity.isFinishing || activity.isDestroyed) return@post
                    runCatching { activity.startActivity(intent) }
                        .onFailure { failed ->
                            Log.w(TAG, "카카오톡 공유 창을 열지 못했다", failed)
                            runCatching { onFallback("카톡을 열지 못했어요") }
                        }
                }
            }
        }
        sent.onFailure {
            val why = short(it) ?: "카톡 전송 실패"
            post { fallback(why, onFallback) }
        }
    }

    /** 공유 시트로 물러나기 전에 사유를 남기고 부른 쪽을 부른다 */
    private fun fallback(reason: String?, onFallback: (String?) -> Unit) {
        lastError = reason
        if (reason != null) Log.w(TAG, "카카오톡 공유 실패: $reason")
        runCatching { onFallback(reason) }
    }

    /** 예외 → 화면에 한 줄로 넣을 짧은 사유 (`KakaoClientException: ...` 같은 긴 글은 줄인다) */
    private fun short(error: Throwable?): String? {
        if (error == null) return null
        val message = error.message?.trim().orEmpty()
        val text = if (message.isEmpty()) error.javaClass.simpleName else message
        return text.lineSequence().firstOrNull()?.take(60)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun post(block: () -> Unit) {
        main.post { runCatching(block) }
    }
}
