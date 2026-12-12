package com.youngsu.daeriledger.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.youngsu.daeriledger.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 기사님들이 같이 만드는 공용 콜밭 (Firebase Firestore REST).
 *
 * - 외부 SDK 없이 `HttpURLConnection` 으로 Firestore REST API 만 부른다(오프라인 Gradle 환경 대응).
 * - 제보 1건 = `spot_reports` 문서 1건. 서버는 읽기만 열려 있고 수정·삭제는 규칙으로 막혀 있다.
 * - **3명 기준 (v1.0.30)**: 같은 자리에 서로 다른 기기 3명 이상이 `콜밭` 제보하면 공용 콜밭(🟡 노란 핀)으로 노출하고,
 *   같은 자리에 2명 이상이 `삭제`(없어진 곳) 신고하면 모든 기사님 화면에서 숨긴다.
 *   운행 기록 GPS는 반경 500m 로 묶어 3명 이상 + 지금 시간대 입력이 있으면 🔴 핫스팟 핀으로 보여 준다.
 *   Spark 무료 플랜에는 Cloud Functions 가 없어 집계는 앱에서 한다([SpotAggregator]).
 *
 * 서버 프로젝트·키는 Firebase 콘솔 > 프로젝트 설정에서 확인할 수 있다.
 */
object SpotCloud {

    // ---------------------------------------------------------------- 서버 설정
    private const val PROJECT_ID = "daeri-ledger-spots"

    /**
     * Firebase 웹 API 키 — **저장소에 올리지 않는다**.
     * `local.properties` 의 `FIREBASE_API_KEY` 값을 `app/build.gradle.kts` 가 BuildConfig 로 넣는다.
     * 저장소는 공개라 키를 소스에 적으면 GitHub Secret Scanning 에 걸리고, 노출된 키는
     * Google Cloud 콘솔에서 Cloud Firestore API 전용으로 제한해 두어야 한다.
     */
    private val API_KEY: String = BuildConfig.FIREBASE_API_KEY

    /** 키가 없는 빌드(예: 새로 받은 소스)에서는 서버 호출을 건너뛰고 로컬 목록만 쓴다 */
    private val enabled: Boolean get() = API_KEY.isNotBlank()

    /** 이 빌드가 공용 제보 서버를 쓸 수 있는지 (키가 들어 있으면 true) */
    val isAvailable: Boolean get() = enabled

    /**
     * 운영자(관리자) 제보를 알아보는 기기 해시 — `BuildConfig.ADMIN_PASS` 로만 만들어진다.
     * 암호가 없는 오픈소스 빌드에서는 null 이라 운영자 제보를 만들지도, 알아보지도 못한다.
     */
    val adminHash: String?
        get() = BuildConfig.ADMIN_PASS.takeIf { it.isNotBlank() }
            ?.let { SpotAggregator.adminDeviceHash(it) }

    private const val COLLECTION = "spot_reports"
    private const val BASE =
        "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents"

    // ---------------------------------------------------------------- 정책 값
    /** 한 번에 받아 오는 최근 제보 수 (무료 한도: 읽기 5만/일 · 등록·삭제 제보가 섞여 온다) */
    private const val FETCH_LIMIT = 500
    /** 이 기간 안의 제보만 집계에 쓴다 (일) */
    private const val RECENT_DAYS = 30
    private const val TIMEOUT_MS = 8_000
    /** 같은 결과를 다시 받지 않는 시간 (ms) */
    private const val CACHE_MS = 5 * 60 * 1000L

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var cache: SpotPublicState = SpotPublicState()
    @Volatile private var cacheAt = 0L
    @Volatile private var lastError: String? = null

    /** 마지막 실패 사유 (화면에 안내 문구로 쓸 수 있다). 성공하면 null. */
    val errorMessage: String? get() = lastError

    // ---------------------------------------------------------------- 제보 보내기

    /**
     * 제보를 서버에 올린다. 네트워크·JSON 작업이라 워커 스레드에서 돈다.
     * 결과 콜백은 메인 스레드에서 온다.
     *
     * @param kind [SpotAggregator.KIND_SPOT] `콜밭`(등록) 또는 [SpotAggregator.KIND_REMOVED] `삭제`(없어진 곳)
     */
    fun submit(
        context: Context,
        name: String,
        lat: Double,
        lng: Double,
        address: String = "",
        note: String = "",
        kind: String = SpotAggregator.KIND_SPOT,
        admin: Boolean = false,
        onDone: (Boolean, String) -> Unit
    ) {
        val app = context.applicationContext
        if (!enabled) {
            main.post { onDone(false, "공용 제보 설정이 없는 빌드예요. 최신 앱으로 다시 설치해 주세요.") }
            return
        }
        // 운영자 제보는 기기 해시 자리에 운영자 해시를 넣는다 (암호가 없는 빌드는 운영자 제보 불가)
        val reporter = if (admin) adminHash else deviceHash(app)
        if (reporter.isNullOrBlank()) {
            main.post { onDone(false, "이 빌드에는 운영자 암호가 없어요.") }
            return
        }
        Thread {
            var ok = false
            var msg: String
            try {
                val body = JSONObject().apply {
                    put("fields", JSONObject().apply {
                        put("name", str(trimTo(name, 60)))
                        put("kind", str(trimTo(kind, 20)))
                        put("lat", num(lat))
                        put("lng", num(lng))
                        put("address", str(trimTo(address, 200)))
                        put("note", str(trimTo(note, 300)))
                        put("deviceHash", str(reporter))
                        put("createdAt", ts(System.currentTimeMillis()))
                    })
                }
                val code = request("$BASE/$COLLECTION?key=$API_KEY", "POST", body.toString())
                when {
                    code in 200..299 -> {
                        ok = true
                        msg = when {
                            kind == SpotAggregator.KIND_REMOVED && admin ->
                                "👑 운영자 삭제 — 3명 대기 없이 모든 기사님 앱에서 바로 사라져요."
                            kind == SpotAggregator.KIND_REMOVED ->
                                "없어진 곳으로 신고했어요. 2명 이상 모이면 모든 기사님 화면에서 숨겨져요."
                            admin ->
                                "👑 운영자 공개 — 3명 대기 없이 모든 기사님 앱에 바로 올렸어요."
                            else ->
                                "제보를 올렸어요. 같은 자리에서 3명 이상 모이면 모든 기사님께 노란 핀 콜밭으로 보여요."
                        }
                        cacheAt = 0L                     // 다음 조회 때 새로 받는다
                    }
                    code == 403 -> msg = "제보 형식이 서버 규칙에 맞지 않아 거절됐어요."
                    else -> msg = "제보를 못 올렸어요 (오류 $code). 잠시 뒤 다시 시도해 주세요."
                }
            } catch (e: Exception) {
                msg = "인터넷 연결을 확인해 주세요. (${e.javaClass.simpleName})"
            }
            main.post { onDone(ok, msg) }
        }.start()
    }

    /** 없어진 곳 신고 — 같은 스키마에 `kind = "삭제"` 로 보낸다 (보안 규칙 수정 불필요) */
    fun reportRemoved(
        context: Context,
        name: String,
        lat: Double,
        lng: Double,
        address: String = "",
        onDone: (Boolean, String) -> Unit
    ) = submit(
        context = context,
        name = name,
        lat = lat,
        lng = lng,
        address = address,
        kind = SpotAggregator.KIND_REMOVED,
        onDone = onDone
    )

    /**
     * **운행 기록 저장 시 익명 GPS 집계 (v1.0.26)** — 좌표·출발지 요약명·운행 시간대만 올린다.
     *
     * 서버 규칙이 `spot_reports` 의 8칸만 받으므로 시간대는 `note` 첫머리의 `#t:22` 표식으로 싣는다
     * ([SpotTimeBands]). 이름·좌표·시간대 밖에 보내는 값은 없다 — 도착지·요금·메모는 보내지 않는다.
     */
    fun submitRidePing(
        context: Context,
        fromPlace: String,
        lat: Double,
        lng: Double,
        rideTimeMillis: Long,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) = submit(
        context = context,
        name = fromPlace,
        lat = lat,
        lng = lng,
        address = "",
        note = SpotTimeBands.encodeNote("", SpotTimeBands.hourOf(rideTimeMillis)),
        kind = SpotAggregator.KIND_SPOT,
        admin = false,
        onDone = onDone
    )

    /**
     * **떴던 콜 자동 집계 (v1.0.51)** — 감지한 콜의 **출발지 지명·좌표·발생 시간대**만 올린다.
     *
     * 사용자: `"떴던 콜 자료도 자동으로 콜밭 핫플레이스에 수집되게 해 줘"`.
     *
     * **어느 집계에 쓸지**는 `address` 칸의 단계 표식으로 가른다 (v1.0.51 보완):
     *  - [precise] `true` → `lvl=pin` — 건물·상호가 있는 지점이라 **50m 정밀 핀 + 500m 시간대 핫스팟** 양쪽에 쓰인다
     *  - [precise] `false` → `lvl=dong` — 동 이름만 있어 **50m 핀에는 쓰지 않고** 500m 동네 핫스팟에만 보탠다
     *
     * 시간대 표식은 운행 GPS 와 같은 `#t:22` 를 쓴다 — 예전 버전 앱이 이 제보를 직접 제보(50m 핀)로
     * 잘못 읽지 않게 하려는 것이다. 화면에 주소로 보이지도 않는다.
     *
     * 운행 GPS 제보([submitRidePing])와 같은 칸을 쓰므로 앱이 함께 세어 핫스팟을 만든다.
     * **도착지·요금·플랫폼·메모는 보내지 않는다** — 이름·좌표·시간대밖에 없다.
     */
    fun submitCallPing(
        context: Context,
        fromPlace: String,
        lat: Double,
        lng: Double,
        capturedAtMillis: Long,
        precise: Boolean,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) = submit(
        context = context,
        name = fromPlace,
        lat = lat,
        lng = lng,
        address = if (precise) SpotAggregator.LEVEL_PIN else SpotAggregator.LEVEL_DONG,
        note = SpotTimeBands.encodeNote("", SpotTimeBands.hourOf(capturedAtMillis)),
        kind = SpotAggregator.KIND_SPOT,
        admin = false,
        onDone = onDone
    )

    /**
     * 👑 운영자 즉시 삭제 — 운영자 해시를 달고 `kind = "삭제"` 한 건을 올린다.
     * 앱 집계가 이 한 건만으로 그 반경 50m 의 기본·기사 추천·공용 제보 콜밭을 모두 숨긴다.
     */
    fun reportAdminRemoved(
        context: Context,
        name: String,
        lat: Double,
        lng: Double,
        address: String = "",
        onDone: (Boolean, String) -> Unit
    ) = submit(
        context = context,
        name = name,
        lat = lat,
        lng = lng,
        address = address,
        kind = SpotAggregator.KIND_REMOVED,
        admin = true,
        onDone = onDone
    )

    // ---------------------------------------------------------------- 공용 콜밭 받기

    /**
     * 최근 제보를 모아 "서로 다른 기기 3명 이상이 제보한 자리"만 공용 콜밭(🟡 노란 핀)으로,
     * "2명 이상이 없어졌다고 신고한 자리"는 숨길 자리로 돌려준다.
     * 운행 GPS는 반경 500m 로 묶어 3명 이상 + 지금 시간대(±1시간) 입력이 있는 자리만 🔴 핫스팟으로 낸다.
     * 5분 캐시를 쓰므로 화면을 자주 열어도 서버를 계속 부르지 않는다.
     * 콜백은 메인 스레드에서 온다.
     */
    fun publicState(context: Context, force: Boolean = false, onDone: (SpotPublicState) -> Unit) {
        if (!enabled) {
            lastError = "공용 제보 설정이 없는 빌드예요"
            val cached = cache
            main.post { onDone(cached) }
            return
        }
        if (!force && cacheAt != 0L && System.currentTimeMillis() - cacheAt < CACHE_MS) {
            val cached = cache
            main.post { onDone(cached) }
            return
        }
        Thread {
            var result: SpotPublicState = cache
            try {
                result = SpotAggregator.aggregate(
                    fetchRecent(),
                    adminHash,
                    nowHour = SpotTimeBands.hourOf(System.currentTimeMillis())
                )
                cache = result
                cacheAt = System.currentTimeMillis()
                lastError = null
            } catch (e: Exception) {
                lastError = "공용 콜밭을 못 불러왔어요 (${e.javaClass.simpleName})"
            }
            main.post { onDone(result) }
        }.start()
    }

    /** 캐시만 비운다 (제보 직후·수동 새로고침) */
    fun invalidate() {
        cacheAt = 0L
    }

    private fun fetchRecent(): List<SpotReport> {
        val since = iso(System.currentTimeMillis() - RECENT_DAYS * 24L * 60L * 60L * 1000L)
        val query = JSONObject().apply {
            put("structuredQuery", JSONObject().apply {
                put("from", JSONArray().put(JSONObject().put("collectionId", COLLECTION)))
                put("where", JSONObject().put("fieldFilter", JSONObject().apply {
                    put("field", JSONObject().put("fieldPath", "createdAt"))
                    put("op", "GREATER_THAN")
                    put("value", JSONObject().put("timestampValue", since))
                }))
                put("orderBy", JSONArray().put(JSONObject().apply {
                    put("field", JSONObject().put("fieldPath", "createdAt"))
                    put("direction", "DESCENDING")
                }))
                put("limit", FETCH_LIMIT)
            })
        }
        val text = requestForText("$BASE:runQuery?key=$API_KEY", "POST", query.toString())
        val out = ArrayList<SpotReport>()
        val rows = JSONArray(text)
        for (i in 0 until rows.length()) {
            val doc = rows.optJSONObject(i)?.optJSONObject("document") ?: continue
            val f = doc.optJSONObject("fields") ?: continue
            val lat = f.optJSONObject("lat")?.optDouble("doubleValue", Double.NaN) ?: Double.NaN
            val lng = f.optJSONObject("lng")?.optDouble("doubleValue", Double.NaN) ?: Double.NaN
            if (lat.isNaN() || lng.isNaN()) continue
            out.add(
                SpotReport(
                    name = f.optJSONObject("name")?.optString("stringValue").orEmpty(),
                    lat = lat,
                    lng = lng,
                    address = f.optJSONObject("address")?.optString("stringValue").orEmpty(),
                    note = f.optJSONObject("note")?.optString("stringValue").orEmpty(),
                    deviceHash = f.optJSONObject("deviceHash")?.optString("stringValue").orEmpty(),
                    createdAt = parseIso(f.optJSONObject("createdAt")?.optString("timestampValue")),
                    kind = f.optJSONObject("kind")?.optString("stringValue").orEmpty()
                        .ifBlank { SpotAggregator.KIND_SPOT }
                )
            )
        }
        return out
    }

    // ---------------------------------------------------------------- 기기 식별

    /**
     * 같은 사람이 여러 번 눌러도 1명으로 세기 위한 기기 해시.
     * ANDROID_ID 를 SHA-256 으로 돌린 값이라 개인정보가 아니고, 앱을 지우면 값이 바뀐다.
     * 서버 규칙이 deviceHash 를 8~64자 문자열로만 받으므로 32자로 잘라 쓴다.
     */
    fun deviceHash(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "no-android-id" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("daeri-ledger|$androidId").toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(32)
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.substring(0, 32)
    }

    // ---------------------------------------------------------------- HTTP / JSON 도우미

    private fun request(url: String, method: String, body: String): Int {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { os: OutputStream -> os.write(bytes) }
            val code = conn.responseCode
            runCatching {
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                stream?.use { it.readBytes() }
            }
            return code
        } finally {
            conn.disconnect()
        }
    }

    private fun requestForText(url: String, method: String, body: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { os -> os.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).use { r -> r.readText() }
            }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun str(value: String) = JSONObject().put("stringValue", value)
    private fun num(value: Double) = JSONObject().put("doubleValue", value)
    private fun ts(millis: Long) = JSONObject().put("timestampValue", iso(millis))

    private fun trimTo(value: String, max: Int): String {
        val v = value.trim()
        return if (v.length <= max) v else v.substring(0, max)
    }

    private fun iso(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(millis))

    private fun parseIso(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        // Firestore 는 소수점 이하 초를 붙여 준다: 2026-11-25T04:01:10.260314Z
        val core = text.substringBefore('.').removeSuffix("Z")
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(core)?.time ?: 0L
        }.getOrDefault(0L)
    }
}
