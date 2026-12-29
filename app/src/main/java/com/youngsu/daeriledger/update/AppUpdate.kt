package com.youngsu.daeriledger.update

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.youngsu.daeriledger.BuildConfig
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.util.AppShare
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * **Google Play 인앱 업데이트** (v1.1.21 → v1.1.48 → v1.1.54).
 *
 * 사용자가 새 판을 올려 두면, 폰에서 앱을 열 때 Google Play 의 공식 **업데이트 시트**가 뜬다.
 *
 * **v1.1.48 — 한 번 탭으로 끝내는 `IMMEDIATE` 를 먼저 쓴다.**
 * 지금까지는 `FLEXIBLE` 부터 써서 시트의 `업데이트` → 뒤에서 내려받기 → 앱이 띄우는
 * `새 판 준비됐어요 · 지금 재시작` 안내를 또 눌러야 했다. 사용자(2026-12-28):
 * `"업데이트를 두 번 눌러야 되잖아 · 바로 그렇게 하죠 · 그거를 좀 티 나게 올려주면 되잖아"`.
 * 그래서 새 판이 있으면 **우리 앱이 따로 묻지 않고** 곧바로 Play 의 `IMMEDIATE` 시트를 띄운다 —
 * 기사님이 `업데이트` 를 **한 번** 누르면 내려받기·설치·재시작을 Play 가 한 번에 마쳐 준다.
 * `IMMEDIATE` 가 막힌 기기에서만 종전 `FLEXIBLE`(내려받은 뒤 `지금 재시작`)로 물러난다.
 *
 * **v1.1.54 — 인앱 업데이트 API 가 놓치는 판을 스토어 페이지로 직접 확인하는 안전망 · 3시간 재알림.**
 * 2026-12-29 사용자 제보: `1.1.52`(APK 덮어 설치)와 `1.1.30`(Play 설치) 두 폰 모두 Play 스토어엔
 * `업데이트` 버튼이 보이는데 앱을 열어도 인앱 업데이트 팝업이 뜨지 않았다. 원인은 `v1.1.48` 의
 * `IMMEDIATE` 가 아니라 **Play 인앱 업데이트 API(`appUpdateInfo`) 자체의 캐시 시차·조용한 실패**다.
 * 사용자 요청: `"일정 시간 지났다가 들어가면 다시 알려주는 기능으로 해 줘."`,
 * `"그 버튼을 좀 진하게 해 가지고 확실하게 보이게끔 해 줘."`.
 *  - **3시간 쿨다운**: 안내(시트·다이얼로그)를 띄우거나 닫은 시각을 `SharedPreferences` 에 남기고
 *    ([markPrompt]), 화면이 다시 보일 때(onResume) 그 뒤 3시간([COOLDOWN_MS])이 지났으면
 *    새 판을 다시 확인해 다시 안내한다 ([recheckDue]). 방금 닫고 돌아온 직후에는 다시 묻지 않는다.
 *  - **스토어 버전 직접 확인 안전망**: Play Core 가 실패하거나 `UPDATE_NOT_AVAILABLE`·`UNKNOWN`,
 *    또는 `IMMEDIATE`·`FLEXIBLE` 둘 다 막혀 시트를 못 띄우면, 3시간 쿨다운 조건에서
 *    [STORE_PAGE_URL] 페이지를 백그라운드 스레드로 가볍게 읽어(5초 타임아웃 · `runCatching`)
 *    게시된 `versionName` 을 [parseStoreVersion] 으로 뽑고 [isNewerVersion] 으로 지금 판과
 *    숫자 비교한다. 더 새 판이면 [showStoreUpdateDialog] 로 **불투명 앰버 채움 `업데이트` 버튼**이
 *    있는 안내 창을 띄운다 — 누르면 [openPlayStore], `닫기` 는 3시간 숨김.
 *    단위 테스트(`daeri.unitTests=true`)에서는 네트워크를 건드리지 않는다.
 *  - **Play 공식 `IMMEDIATE` 우선 흐름은 그대로**다. 안전망은 Play 가 놓쳤을 때만 뒤에서 돈다.
 *
 * - 시트를 닫아 취소해도(`RESULT_CANCELED`) 앱을 막거나 다시 띄우지 않는다 — 하단 탭 바 위에
 *   한 줄 안내(`새 버전이 나왔어요 · 한 번 누르면 바로 업데이트돼요` + `업데이트`)를 **세션에 한 번만**
 *   띄워 다시 해 볼 길만 남긴다.
 * - 이미 시작한 즉시 업데이트가 `DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS` 로 돌아오면 그 시트를 이어 붙인다.
 * - 인앱 업데이트 자체를 쓸 수 없는 기기(유형이 모두 막힘)면 Play 스토어 링크 안내를 세션에 한 번만 띄운다.
 *
 * 플레이 스토어가 없는 환경(에뮬레이터·직접 설치한 APK·테스트)에서는 Play Core 가 예외를 던지거나
 * `UPDATE_NOT_AVAILABLE` 을 돌려준다. 그래서 모든 호출을 [runCatching] 으로 감싸 **절대 앱을 죽이지 않는다**
 * — 업데이트는 있으면 좋은 것이고, 없으면 그냥 지나간다. 로그만 남긴다.
 */
object AppUpdate {

    private const val TAG = "DaeriLedgerUpdate"

    /** `지금 재시작` 안내를 두 번 띄우지 않기 위한 표시 */
    private var promptShown = false

    /** 취소·미지원 한 줄 안내를 세션(프로세스)에 한 번만 띄우기 위한 표시 (v1.1.48) */
    private var nudgeShown = false

    /** 인앱 업데이트 흐름 — Google Play 공식 시트를 한 번 탭으로 끝내는 IMMEDIATE 를 먼저 쓴다 (v1.1.48) */
    enum class Flow { IMMEDIATE, FLEXIBLE, NONE }

    // ============================================================ v1.1.54 — 3시간 재알림 · 스토어 버전 직접 확인 안전망

    /** 새 판 안내를 다시 띄우기까지의 쿨다운 — 3시간 (v1.1.54) */
    const val COOLDOWN_MS = 3 * 60 * 60 * 1000L

    /** Play 스토어 웹 페이지 — 게시된 `versionName` 을 직접 확인하는 안전망 주소 (v1.1.54) */
    const val STORE_PAGE_URL = "https://play.google.com/store/apps/details?id=com.youngsu.daeriledger&hl=ko"

    /** 안내 창(스토어 버전 안내)이 떠 있는 동안 또 띄우지 않기 위한 표시 (v1.1.54) */
    private var storeDialogShowing = false

    /** 스토어 페이지를 읽는 중인지 — 같은 확인을 겹쳐 쏘지 않는다 (v1.1.54) */
    @Volatile private var storeChecking = false

    /** 마지막으로 인앱 업데이트 확인을 시작한 시각(elapsedRealtime) (v1.1.54) */
    @Volatile private var lastCheckStartedAt = 0L

    /** 같은 확인을 두 번 하지 않는 최소 간격 — onCreate 의 check 와 바로 뒤 onResume 의 재확인이 겹친다 (v1.1.54) */
    private const val CHECK_GAP_MS = 10_000L

    /** 스토어 페이지를 읽는 최대 시간 — 이 시간이 지나면 포기한다 (v1.1.54) */
    private const val STORE_TIMEOUT_MS = 5_000

    /** 스토어 페이지에서 읽는 최대 글자 수 — 넘으면 거기서 끊는다 (v1.1.54) */
    private const val STORE_READ_LIMIT_CHARS = 2_000_000

    private const val PREFS = "app_update"
    private const val KEY_LAST_PROMPT_AT = "last_prompt_at"
    private const val KEY_LAST_CHECK_AT = "last_check_at"

    /** 안내 제목 — Play 인앱 업데이트가 놓쳤을 때 스토어 페이지로 확인한 새 판 안내 (v1.1.54) */
    const val STORE_DIALOG_TITLE = "새 버전이 나왔어요"

    /** 안내 본문 — `%s` 에 게시된 버전이 들어간다 (v1.1.54) */
    const val STORE_DIALOG_MESSAGE = "Play 스토어에 새 버전(v%s)이 올라와 있어요.\n지금 업데이트하면 최신 수정 사항이 바로 적용돼요."

    /** 스토어 버전 안내 창의 앰버 채움 버튼 (v1.1.54) */
    const val STORE_DIALOG_GO = "업데이트"

    /** 스토어 버전 안내 창의 닫기 버튼 — 3시간 숨김 (v1.1.54) */
    const val STORE_DIALOG_CLOSE = "닫기"

    /** 테스트 전용 — null 이 아니면 실제 Play 페이지 대신 이 함수가 게시된 버전을 돌려준다 (v1.1.54) */
    internal var storeVersionFetcherForTest: (() -> String?)? = null

    private val main: Handler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * **`lastAt` 에서 [cooldownMs] 가 지났는지** (v1.1.54).
     *
     * `lastAt <= 0`(한 번도 안내·확인한 적 없음)이면 언제나 다시 한다.
     * 같은 시각(`now - lastAt == 0`)이면 아직 안 지난 것으로 본다.
     */
    fun shouldRecheck(now: Long, lastAt: Long, cooldownMs: Long = COOLDOWN_MS): Boolean {
        if (lastAt <= 0L) return true
        return now - lastAt >= cooldownMs
    }

    /** `1.1.54` → `[1, 1, 54]` — 앞의 `v`·뒤의 `-debug`·`+build` 꼬리는 무시한다 (v1.1.54) */
    private fun versionParts(version: String?): List<Int>? {
        if (version.isNullOrBlank()) return null
        val core = version.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+').substringBefore(' ')
        if (core.isEmpty()) return null
        val parts = core.split('.')
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /**
     * **게시된 판이 지금 판보다 새 것인가** (v1.1.54) — 자리마다 숫자로 비교한다.
     *
     * `("1.1.54", "1.1.53") == true` · `("1.1.53", "1.1.53") == false` ·
     * `("1.1.9", "1.1.10") == false` (문자열 비교가 아니라 숫자 비교다).
     * 읽을 수 없는 값이면 false — 모르면 안내하지 않는다.
     */
    fun isNewerVersion(remote: String?, local: String?): Boolean {
        val r = versionParts(remote) ?: return false
        val l = versionParts(local) ?: return false
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Play 스토어 페이지 HTML 의 버전 칸 — `"141":[[["1.1.53"]],[[[36]],[[[26,"8.0"]]]]]` (v1.1.54) */
    private val PLAY_PAGE_VERSION = Regex("\"141\"\\s*:\\s*\\[\\[\\[\\s*\"([^\"]+)\"")

    /**
     * Play 스토어 페이지 HTML 에서 **게시된 `versionName`** 을 읽는다 (v1.1.54).
     * 버전 칸(`"141"`)이 없거나 숫자로 시작하지 않으면 null.
     * 출시 노트 같은 다른 글에 적힌 버전 숫자는 건드리지 않는다.
     */
    fun parseStoreVersion(html: String?): String? {
        if (html.isNullOrBlank()) return null
        val found = PLAY_PAGE_VERSION.find(html)?.groupValues?.get(1)?.trim() ?: return null
        return if (found.isNotEmpty() && found[0].isDigit()) found else null
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 마지막으로 업데이트 안내(시트·다이얼로그)를 띄웠거나 닫은 시각 — 없으면 0 (v1.1.54) */
    internal fun lastPromptAt(context: Context): Long =
        runCatching { prefs(context).getLong(KEY_LAST_PROMPT_AT, 0L) }.getOrDefault(0L)

    /** 마지막으로 스토어 페이지를 직접 확인한 시각 — 없으면 0 (v1.1.54) */
    internal fun lastCheckAt(context: Context): Long =
        runCatching { prefs(context).getLong(KEY_LAST_CHECK_AT, 0L) }.getOrDefault(0L)

    /** 업데이트 안내를 띄우거나 닫은 시각을 남긴다 — 이 시각부터 3시간은 다시 안 띄운다 (v1.1.54) */
    internal fun markPrompt(context: Context, now: Long = System.currentTimeMillis()) {
        runCatching { prefs(context).edit().putLong(KEY_LAST_PROMPT_AT, now).apply() }
    }

    /** 스토어 페이지를 확인한 시각을 남긴다 — 이 시각부터 3시간은 페이지를 다시 읽지 않는다 (v1.1.54) */
    internal fun markChecked(context: Context, now: Long = System.currentTimeMillis()) {
        runCatching { prefs(context).edit().putLong(KEY_LAST_CHECK_AT, now).apply() }
    }

    /**
     * **화면이 다시 보일 때(onResume) 다시 확인할 때인가** (v1.1.54) —
     * 마지막으로 안내를 띄우거나 닫은 뒤 3시간([COOLDOWN_MS])이 지났으면 true.
     * 방금 시트·안내 창을 닫고 돌아온 직후에는 false 라 다시 가두지 않는다.
     */
    fun recheckDue(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        shouldRecheck(now, lastPromptAt(context), COOLDOWN_MS)

    /** 확인 한 번을 차지한다 — 10초 안에 겹쳐 부르면 false (v1.1.54) */
    private fun claimCheckSlot(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val last = lastCheckStartedAt
        if (last != 0L && now - last in 0 until CHECK_GAP_MS) return false
        lastCheckStartedAt = now
        return true
    }

    /** 단위 테스트 JVM 인가 — 테스트에서는 스토어 페이지를 읽지 않는다 (v1.1.54) */
    private val unitTestNoNetwork: Boolean
        get() = System.getProperty("daeri.unitTests") == "true"

    /**
     * Play 스토어 페이지를 읽어 **게시된 `versionName`** 을 돌려준다 (v1.1.54).
     *
     * `Accept-Encoding: gzip` 으로 받아(약 190 KB) 연결·읽기 각 5초, 전체 5초가 지나면 포기한다.
     * 무슨 일이 있어도 던지지 않는다 — 못 읽으면 null.
     */
    internal fun fetchStoreVersion(): String? {
        var conn: HttpURLConnection? = null
        return try {
            val deadline = System.currentTimeMillis() + STORE_TIMEOUT_MS
            conn = (URL(STORE_PAGE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = STORE_TIMEOUT_MS
                readTimeout = STORE_TIMEOUT_MS
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9")
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
                )
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val gz = conn.contentEncoding?.contains("gzip", ignoreCase = true) == true
            val raw = if (gz) GZIPInputStream(conn.inputStream) else conn.inputStream
            val html = raw.bufferedReader(Charsets.UTF_8).use { reader ->
                val sb = StringBuilder(64 * 1024)
                val buf = CharArray(16 * 1024)
                while (sb.length < STORE_READ_LIMIT_CHARS && System.currentTimeMillis() < deadline) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
            parseStoreVersion(html)
        } catch (t: Throwable) {
            Log.d(TAG, "스토어 버전을 읽지 못했어요: ${t.message}")
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    // ============================================================ v1.1.48 — 한 번 탭으로 끝내는 IMMEDIATE 인앱 업데이트

    /**
     * **새 판이 있을 때 어느 인앱 업데이트 시트를 띄울지 고른다** (v1.1.48).
     *
     * 순수 함수라 단위 테스트로 규칙을 고정한다 — 우리 앱이 따로 묻는 창을 띄우지 않고
     * 곧바로 Play 의 `IMMEDIATE`(한 번 탭 → 내려받기·설치·재시작)로 가는 것이 핵심이다.
     * - 새 판이 없으면 [Flow.NONE]
     * - `IMMEDIATE` 가 허용되면 언제나 [Flow.IMMEDIATE] (`FLEXIBLE` 도 허용돼도 먼저 고른다)
     * - `IMMEDIATE` 만 막힌 기기면 [Flow.FLEXIBLE]
     * - 둘 다 막히면 [Flow.NONE] — 부르는 쪽이 Play 스토어 링크로 한 번 안내한다
     */
    fun chooseFlow(updateAvailable: Boolean, immediateAllowed: Boolean, flexibleAllowed: Boolean): Flow {
        if (!updateAvailable) return Flow.NONE
        if (immediateAllowed) return Flow.IMMEDIATE
        if (flexibleAllowed) return Flow.FLEXIBLE
        return Flow.NONE
    }

    /**
     * **이미 시작한 업데이트를 이어 붙일 때** 고르는 흐름 (v1.1.48).
     *
     * - 내려받기가 끝났으면(`downloaded`) `지금 재시작` 안내(`FLEXIBLE` · completeUpdate)
     * - `DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS`(`inProgress`)면 같은 시트를 다시 띄워 이어서 마친다 —
     *   `IMMEDIATE` 를 먼저 고른다 ([chooseFlow])
     * - 그 밖(새 판이 그냥 떠 있는 상태)면 `NONE` — 취소한 사용자를 다시 가두지 않는다
     */
    fun chooseResumeFlow(
        inProgress: Boolean,
        downloaded: Boolean,
        immediateAllowed: Boolean,
        flexibleAllowed: Boolean
    ): Flow {
        if (downloaded) return Flow.FLEXIBLE
        if (!inProgress) return Flow.NONE
        return chooseFlow(true, immediateAllowed, flexibleAllowed)
    }

    /** Play 업데이트 시트의 결과가 **사용자 취소**인지 — `Activity.RESULT_CANCELED`(0) (v1.1.48) */
    fun isCanceled(resultCode: Int): Boolean = resultCode == Activity.RESULT_CANCELED

    /** 시트를 닫은 사용자에게 세션에 한 번만 띄우는 한 줄 안내 (v1.1.48) */
    const val UPDATE_MESSAGE = "새 버전이 나왔어요 · 한 번 누르면 바로 업데이트돼요"
    const val UPDATE_ACTION = "업데이트"

    /** 인앱 업데이트 자체를 쓸 수 없는 기기에서 Play 스토어 링크로 안내하는 한 줄 (v1.1.48) */
    const val STORE_MESSAGE = "새 버전이 나왔어요 · Play 스토어에서 업데이트할 수 있어요"
    const val STORE_ACTION = "스토어 열기"

    /**
     * 화면이 처음 열릴 때 한 번 부른다 — 새 판이 있으면 **곧바로** Play 업데이트 시트를 띄운다.
     * Play 가 실패하거나 새 판을 모르면 스토어 페이지로 직접 확인하는 안전망([storeFallback])이 뒤를 받친다 (v1.1.54).
     *
     * @param root 안내 문구를 붙일 화면의 맨 위 뷰 (스낵바)
     * @param anchor 안내 문구를 **그 위에** 띄울 뷰 — 하단 탭 바를 주면 탭 글자·광고 배너를
     *   가리지 않고 탭 바 바로 위에 뜬다 (v1.1.24, 폴드7 커버 화면 제보)
     */
    fun check(activity: Activity, root: View, anchor: View? = null) {
        if (!claimCheckSlot()) return
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.registerListener(listener(manager, activity, root, anchor))
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    if (!task.isSuccessful) {
                        Log.d(TAG, "업데이트 정보를 못 받았어요: ${task.exception?.message}")
                        // v1.1.54 — Play 가 답하지 못하면 스토어 페이지로 직접 확인한다
                        storeFallback(activity, root, anchor, nudgeIfNotNewer = false)
                        return@addOnCompleteListener
                    }
                    val info = task.result
                    if (info == null) {
                        storeFallback(activity, root, anchor, nudgeIfNotNewer = false)
                        return@addOnCompleteListener
                    }
                    Log.d(TAG, "업데이트 상태 ${info.updateAvailability()} · 설치 ${info.installStatus()}")
                    afterPlayInfo(manager, activity, root, anchor, info)
                }.onFailure { Log.d(TAG, "업데이트 확인 실패: ${it.message}") }
            }
        }.onFailure {
            Log.d(TAG, "인앱 업데이트를 쓸 수 없습니다: ${it.message}")
            storeFallback(activity, root, anchor, nudgeIfNotNewer = false)
        }
    }

    /**
     * 화면이 다시 보일 때 부른다 — 두 가지를 한다.
     *
     * 1. 내려받아 둔 새 판이 있으면 `지금 재시작` 단추를 다시 보여 주고,
     *    **진행 중인 즉시 업데이트**(`DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS`)면 그 시트를 이어 붙인다 (v1.1.21 → v1.1.48).
     * 2. **v1.1.54** — 마지막 안내(또는 그 닫기) 뒤 **3시간이 지났으면** 새 판을 다시 확인해,
     *    `UPDATE_AVAILABLE` 이어도 다시 안내한다(`afterPlayInfo`). 방금 시트·안내 창을 닫고 돌아온
     *    직후에는 3시간이 안 돼 같은 시트로 사용자를 다시 가두지 않는다.
     */
    fun resume(activity: Activity, root: View, anchor: View? = null) {
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    val info = if (task.isSuccessful) task.result else null
                    if (info != null && handleResumeState(manager, activity, root, anchor, info)) {
                        return@addOnCompleteListener
                    }
                    // v1.1.54 — 3시간이 지났을 때만 다시 확인한다 (방금 닫고 돌아온 직후엔 재프롬프트 금지)
                    if (!recheckDue(activity)) return@addOnCompleteListener
                    if (!claimCheckSlot()) return@addOnCompleteListener
                    if (info != null) {
                        afterPlayInfo(manager, activity, root, anchor, info)
                    } else {
                        storeFallback(activity, root, anchor, nudgeIfNotNewer = false)
                    }
                }.onFailure { Log.d(TAG, "업데이트 상태 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "인앱 업데이트를 쓸 수 없습니다: ${it.message}") }
    }

    /**
     * 화면이 다시 보일 때 **이어 붙이기만** 하는 상태 (v1.1.48 → v1.1.54).
     * 내려받은 판의 `지금 재시작` 안내, 진행 중인 즉시 업데이트의 시트만 맡는다.
     * 새 판이 그냥 떠 있는 `UPDATE_AVAILABLE` 은 여기서 하지 않는다 — 3시간 쿨다운을 거쳐 [resume] 이 다시 안내한다.
     *
     * @return 이어 붙일 상태였으면 true
     */
    private fun handleResumeState(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?,
        info: AppUpdateInfo
    ): Boolean {
        val availability = info.updateAvailability()
        val downloaded = info.installStatus() == InstallStatus.DOWNLOADED
        val inProgress = availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        if (downloaded) {
            askRestart(manager, activity, root, anchor)
            return true
        }
        if (!inProgress) return false
        val immediate = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
        val flexible = info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
        val flow = chooseResumeFlow(
            inProgress = true, downloaded = false, immediateAllowed = immediate, flexibleAllowed = flexible
        )
        if (flow == Flow.NONE) return false
        startFlow(manager, activity, root, anchor, info, flow, allowNudge = false)
        return true
    }

    /** Play `appUpdateInfo` 한 장으로 무엇을 했는지 (v1.1.54) */
    private enum class InfoResult {
        /** Play 시트를 띄웠거나 `지금 재시작` 안내를 띄웠다 */
        ANNOUNCED,
        /** 새 판은 있는데 이 기기에서는 `IMMEDIATE`·`FLEXIBLE` 둘 다 막혀 인앱 시트를 못 띄운다 */
        UNSUPPORTED,
        /** 새 판이 없거나 알 수 없다 */
        NONE
    }

    /**
     * Play 가 돌려준 정보로 할 일을 정한다 (v1.1.48 → v1.1.54).
     * 시트를 못 띄운 경우(`UNSUPPORTED`·`NONE`)는 부르는 쪽이 스토어 버전 직접 확인 안전망으로 넘긴다.
     */
    private fun afterPlayInfo(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?,
        info: AppUpdateInfo
    ) {
        when (handleInfo(manager, activity, root, anchor, info, allowNudge = true)) {
            InfoResult.ANNOUNCED -> Unit
            // 새 판은 있는데 인앱 시트를 못 띄운다 — 스토어 확인을 건너뛰었거나 못 읽었으면 종전 스토어 링크 한 줄 안내
            InfoResult.UNSUPPORTED ->
                if (!storeFallback(activity, root, anchor, nudgeIfNotNewer = true)) {
                    showStoreNudge(activity, root, anchor)
                }
            // Play 가 새 판을 모른다(UPDATE_NOT_AVAILABLE·UNKNOWN) — 스토어 페이지를 직접 확인한다
            InfoResult.NONE -> storeFallback(activity, root, anchor, nudgeIfNotNewer = false)
        }
    }

    /**
     * 받아 온 [AppUpdateInfo] 로 할 일을 정한다 (v1.1.48).
     *
     * | 상태 | 할 일 |
     * |---|---|
     * | 내려받기 끝(`DOWNLOADED`) | `지금 재시작` 안내([askRestart]) — 종전 FLEXIBLE 2단계 |
     * | 진행 중(`DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS`) | [chooseResumeFlow] 로 시트를 이어 붙인다 (`IMMEDIATE` 우선) |
     * | 새 판 있음(`UPDATE_AVAILABLE`) | [chooseFlow] 로 **곧바로** 시트를 띄운다 (`IMMEDIATE` 우선) |
     * | 그 밖(`UPDATE_NOT_AVAILABLE`·`UNKNOWN` 등) | `NONE` — 스토어 버전 직접 확인 안전망으로 넘긴다 (v1.1.54) |
     */
    private fun handleInfo(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?,
        info: AppUpdateInfo,
        allowNudge: Boolean
    ): InfoResult {
        val availability = info.updateAvailability()
        val downloaded = info.installStatus() == InstallStatus.DOWNLOADED
        val inProgress = availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        if (downloaded) {
            // 이미 내려받아 둔 새 판이 있으면 재시작만 권한다
            askRestart(manager, activity, root, anchor)
            return InfoResult.ANNOUNCED
        }
        val available = availability == UpdateAvailability.UPDATE_AVAILABLE
        if (!available && !inProgress) return InfoResult.NONE
        val immediate = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
        val flexible = info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
        val flow = if (inProgress) {
            chooseResumeFlow(inProgress = true, downloaded = false, immediateAllowed = immediate, flexibleAllowed = flexible)
        } else {
            chooseFlow(updateAvailable = true, immediateAllowed = immediate, flexibleAllowed = flexible)
        }
        return when (flow) {
            Flow.IMMEDIATE, Flow.FLEXIBLE -> {
                startFlow(manager, activity, root, anchor, info, flow, allowNudge)
                InfoResult.ANNOUNCED
            }
            Flow.NONE -> {
                Log.d(TAG, "이 기기에서는 인앱 업데이트를 쓸 수 없어요")
                // v1.1.54 — 스토어 버전 직접 확인을 먼저 해 보고, 그것도 안 되면 종전 스토어 링크 한 줄 안내
                InfoResult.UNSUPPORTED
            }
        }
    }

    /** Play 업데이트 시트를 띄운다 — `IMMEDIATE` 면 우리 창 없이 곧바로 공식 시트다 (v1.1.48) */
    private fun startFlow(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?,
        info: AppUpdateInfo,
        flow: Flow,
        allowNudge: Boolean
    ) {
        val type = if (flow == Flow.IMMEDIATE) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val options = AppUpdateOptions.newBuilder(type).build()
        // v1.1.54 — 시트를 띄운 시각을 남긴다: 닫고 돌아온 직후엔 다시 묻지 않고, 3시간 뒤에 다시 알린다
        markPrompt(activity)
        manager.startUpdateFlow(info, activity, options)
            .addOnSuccessListener { result ->
                // 사용자가 시트를 닫았으면(취소) 앱을 막지 않는다 — 한 줄 안내를 세션에 한 번만 (v1.1.48)
                if (isCanceled(result)) {
                    Log.d(TAG, "업데이트 시트를 닫았어요 ($flow)")
                    if (allowNudge) showUpdateNudge(manager, activity, root, anchor)
                }
            }
            .addOnFailureListener { e ->
                Log.d(TAG, "업데이트 창을 열지 못했어요: ${e.message}")
                if (allowNudge) showStoreNudge(activity, root, anchor)
            }
    }

    /** 안내 막대의 `업데이트` — 새 정보를 다시 받아 시트를 한 번 더 띄워 본다 (v1.1.48) */
    private fun recheck(manager: AppUpdateManager, activity: Activity, root: View, anchor: View?) {
        runCatching {
            manager.appUpdateInfo.addOnCompleteListener { task ->
                runCatching {
                    if (!task.isSuccessful) return@addOnCompleteListener
                    val info = task.result ?: return@addOnCompleteListener
                    afterPlayInfo(manager, activity, root, anchor, info)
                }.onFailure { Log.d(TAG, "업데이트 다시 확인 실패: ${it.message}") }
            }
        }.onFailure { Log.d(TAG, "업데이트 정보를 다시 못 받았어요: ${it.message}") }
    }

    /**
     * 시트를 닫은 사용자에게 **세션에 한 번만** `업데이트` 한 줄 안내를 띄운다 (v1.1.48).
     * 하단 탭 바 위([anchor])에 뜨고, 누르지 않아도 그냥 앱을 계속 쓸 수 있다.
     */
    private fun showUpdateNudge(manager: AppUpdateManager, activity: Activity, root: View, anchor: View?) {
        if (nudgeShown) return
        nudgeShown = true
        markPrompt(activity)
        runCatching {
            val bar = Snackbar.make(root, UPDATE_MESSAGE, Snackbar.LENGTH_LONG)
                .setAction(UPDATE_ACTION) { recheck(manager, activity, root, anchor) }
            if (anchor != null) bar.setAnchorView(anchor)
            bar.show()
        }.onFailure { Log.d(TAG, "업데이트 안내를 띄우지 못했어요: ${it.message}") }
    }

    /**
     * 인앱 업데이트 자체를 쓸 수 없는 기기에서 **세션에 한 번만** Play 스토어 링크 안내를 띄운다 (v1.1.48).
     * `스토어 열기` 를 누르면 Play 스토어 앱의 이 앱 페이지(없으면 웹 주소)로 간다.
     */
    private fun showStoreNudge(activity: Activity, root: View, anchor: View?) {
        if (nudgeShown) return
        nudgeShown = true
        markPrompt(activity)
        runCatching {
            val bar = Snackbar.make(root, STORE_MESSAGE, Snackbar.LENGTH_LONG)
                .setAction(STORE_ACTION) { openPlayStore(activity) }
            if (anchor != null) bar.setAnchorView(anchor)
            bar.show()
        }.onFailure { Log.d(TAG, "스토어 안내를 띄우지 못했어요: ${it.message}") }
    }

    // ============================================================ v1.1.54 — 스토어 버전 직접 확인 안전망

    /**
     * **Play 인앱 업데이트가 놓쳤을 때의 안전망** (v1.1.54).
     *
     * Play Core `appUpdateInfo` 가 실패했거나 `UPDATE_NOT_AVAILABLE`·`UNKNOWN`, 또는
     * `IMMEDIATE`·`FLEXIBLE` 둘 다 막혀 아무 시트도 못 띄운 경우에 부른다.
     * 마지막 안내와 마지막 스토어 확인에서 3시간([COOLDOWN_MS])이 지났을 때만, 백그라운드 스레드에서
     * [STORE_PAGE_URL] 을 읽어 게시된 `versionName` 이 [BuildConfig.VERSION_NAME] 보다 새것이면
     * [showStoreUpdateDialog] 로 확실히 보이는 안내를 띄운다. 앱을 막거나 던지지 않는다.
     *
     * @param nudgeIfNotNewer 스토어 확인으로 새 판을 못 찾았을 때 종전 스토어 링크 한 줄 안내를 띄울지
     *   (`Flow.NONE` — 새 판은 있는데 인앱 시트를 못 띄운 경우)
     * @return 이번에 스토어 페이지 확인을 시작했으면 true (쿨다운 중이거나 테스트면 false)
     */
    private fun storeFallback(
        activity: Activity,
        root: View,
        anchor: View?,
        nudgeIfNotNewer: Boolean
    ): Boolean {
        if (storeChecking) return true
        val now = System.currentTimeMillis()
        if (!shouldRecheck(now, lastPromptAt(activity), COOLDOWN_MS)) return false
        if (!shouldRecheck(now, lastCheckAt(activity), COOLDOWN_MS)) return false
        val fetcher = storeVersionFetcherForTest
        if (fetcher == null && unitTestNoNetwork) return false
        storeChecking = true
        val worker = Thread {
            val remote = runCatching { fetcher?.invoke() ?: fetchStoreVersion() }.getOrNull()
            runCatching {
                main.post {
                    storeChecking = false
                    onStoreVersion(activity, root, anchor, remote, nudgeIfNotNewer)
                }
            }.onFailure {
                storeChecking = false
                Log.d(TAG, "스토어 확인 결과를 못 보냈어요: ${it.message}")
            }
        }
        worker.isDaemon = true
        worker.name = "DaeriLedgerStoreUpdate"
        return runCatching { worker.start(); true }.onFailure {
            storeChecking = false
            Log.d(TAG, "스토어 확인 스레드를 못 띄웠어요: ${it.message}")
        }.getOrDefault(false)
    }

    /**
     * 스토어 페이지에서 읽은 버전([remote])으로 안내를 띄울지 정한다 (v1.1.54).
     * 단위 테스트에서 직접 부른다. 스레드에서 읽은 결과는 [storeFallback] 이 메인 스레드로 넘긴다.
     *
     * @return 새 판 안내 창을 띄웠으면 true
     */
    internal fun onStoreVersion(
        activity: Activity,
        root: View,
        anchor: View?,
        remote: String?,
        nudgeIfNotNewer: Boolean
    ): Boolean {
        runCatching {
            if (activity.isFinishing || activity.isDestroyed) return false
            if (remote == null) {
                // 못 읽었어요 — 확인 시각을 남기지 않아 다음 복귀 때 다시 해 본다
                if (nudgeIfNotNewer) showStoreNudge(activity, root, anchor)
                return false
            }
            markChecked(activity)
            if (isNewerVersion(remote, BuildConfig.VERSION_NAME)) {
                return showStoreUpdateDialog(activity, remote) != null
            }
            if (nudgeIfNotNewer) showStoreNudge(activity, root, anchor)
            return false
        }.onFailure { Log.d(TAG, "스토어 확인 결과 처리 실패: ${it.message}") }
        return false
    }

    /**
     * **Play 스토어에 새 판이 있다는 안내** (v1.1.54) — 인앱 업데이트 API 가 놓쳤을 때의 안전망.
     *
     * `dialog_store_update.xml` 로 띄우고, 버튼은 `업데이트`(불투명 앰버 채움 `@color/accent` +
     * `@color/bg` 글자) · `닫기`(불투명 `surface_high` 채움 + 앰버 1.5dp 테두리)라 흐리게 보이지 않는다.
     * `업데이트` → [openPlayStore] 로 Play 스토어를 열고, `닫기`·뒤로가기·바깥 터치 → 3시간 숨김([markPrompt]).
     *
     * @param now 테스트에서 고정 시각을 넣기 위한 것 — 기본은 지금 시각
     */
    internal fun showStoreUpdateDialog(
        activity: Activity,
        remoteVersion: String,
        now: Long = System.currentTimeMillis()
    ): Dialog? {
        if (activity.isFinishing || activity.isDestroyed) return null
        if (storeDialogShowing) return null
        storeDialogShowing = true
        markPrompt(activity, now)
        return runCatching<Dialog?> {
            val view = LayoutInflater.from(activity).inflate(R.layout.dialog_store_update, null)
            view.findViewById<TextView>(R.id.storeUpdateMessage).text =
                STORE_DIALOG_MESSAGE.format(remoteVersion)
            val dialog = MaterialAlertDialogBuilder(activity)
                .setView(view)
                .create()
            dialog.setCanceledOnTouchOutside(true)
            dialog.setOnDismissListener {
                storeDialogShowing = false
                // 닫은 시각부터 다시 3시간 — 방금 닫고 돌아온 직후에는 다시 묻지 않는다
                markPrompt(activity, System.currentTimeMillis())
            }
            view.findViewById<View>(R.id.storeUpdateGo).setOnClickListener {
                markPrompt(activity, System.currentTimeMillis())
                openPlayStore(activity)
                dialog.dismiss()
            }
            view.findViewById<View>(R.id.storeUpdateClose).setOnClickListener { dialog.dismiss() }
            dialog.show()
            dialog
        }.onFailure {
            storeDialogShowing = false
            Log.d(TAG, "업데이트 안내 창을 띄우지 못했어요: ${it.message}")
        }.getOrNull()
    }

    /** Play 스토어 앱의 이 앱 페이지를 연다 — 스토어가 없으면 웹 주소로 (v1.1.48) */
    internal fun openPlayStore(activity: Activity) {
        // debug 빌드는 `.debug` 가 붙는다 — 정식 앱 페이지는 접미사를 뗀 패키지다
        val pkg = activity.packageName.removeSuffix(".debug")
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(AppShare.playStoreUrl(pkg)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { activity.startActivity(market) }.onFailure {
            runCatching { activity.startActivity(web) }
                .onFailure { e -> Log.d(TAG, "Play 스토어를 열지 못했어요: ${e.message}") }
        }
    }

    /** 테스트 사이에 세션 표시와 안전망 상태를 비운다 (v1.1.48 → v1.1.54) */
    internal fun resetForTest() {
        promptShown = false
        nudgeShown = false
        storeDialogShowing = false
        storeChecking = false
        lastCheckStartedAt = 0L
        storeVersionFetcherForTest = null
    }

    /** 안내 막대 문구 — 화면 아래 탭 바 위에 한 줄로 뜬다 */
    const val RESTART_MESSAGE = "새 판 준비됐어요 · 지금 재시작하면 적용됩니다"

    /**
     * `지금 재시작` 안내 막대를 만든다.
     *
     * [anchor] 를 주면 `Snackbar` 가 그 뷰의 **위쪽**에 뜬다 — Material 은 앵커의 화면상 top 과
     * 부모(CoordinatorLayout)의 바닥 사이만큼 아래 여백을 주므로, 하단 탭 바를 앵커로 주면
     * 탭 바 글자와 그 아래 광고 배너를 절대 가리지 않는다 (v1.1.24).
     */
    internal fun restartBar(root: View, anchor: View?, onRestart: () -> Unit): Snackbar {
        val bar = Snackbar.make(root, RESTART_MESSAGE, Snackbar.LENGTH_INDEFINITE)
            .setAction("지금 재시작") { onRestart() }
        if (anchor != null) bar.setAnchorView(anchor)
        return bar
    }

    /** 내려받은 새 판을 설치하도록 `지금 재시작` 안내를 띄운다 */
    private fun askRestart(manager: AppUpdateManager, activity: Activity, root: View, anchor: View?) {
        if (promptShown) return
        promptShown = true
        markPrompt(activity)
        runCatching {
            restartBar(root, anchor) {
                runCatching { manager.completeUpdate() }
                promptShown = false
            }.show()
        }.onFailure { Log.d(TAG, "재시작 안내를 띄우지 못했어요: ${it.message}") }
    }

    /** 내려받기가 끝나면 바로 재시작을 권한다 (FLEXIBLE 업데이트) */
    private fun listener(
        manager: AppUpdateManager,
        activity: Activity,
        root: View,
        anchor: View?
    ) = InstallStateUpdatedListener { state ->
        runCatching {
            if (state.installStatus() == InstallStatus.DOWNLOADED) {
                promptShown = false
                askRestart(manager, activity, root, anchor)
            } else if (state.installStatus() == InstallStatus.FAILED) {
                Log.d(TAG, "업데이트 내려받기 실패: ${state.installErrorCode()}")
            } else if (state.installStatus() == InstallStatus.CANCELED) {
                Log.d(TAG, "업데이트 내려받기를 취소했어요")
            }
        }.onFailure { Log.d(TAG, "업데이트 상태 처리 실패: ${it.message}") }
    }
}
