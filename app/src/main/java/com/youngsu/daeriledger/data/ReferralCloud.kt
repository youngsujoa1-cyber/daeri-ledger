package com.youngsu.daeriledger.data

import com.youngsu.daeriledger.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * **이달의 추천왕** 서버 통신 (v1.1.45) — 로그인 없이 Firestore REST 만 쓴다(새 SDK 없음).
 *
 * - 기존 공용 콜밭·투폰 묶기와 같은 Firebase 프로젝트(`daeri-ledger-spots`, Spark 무료 한도)를 쓴다.
 * - 컬렉션 2개
 *   - `referral_profiles/{6자리 코드}` — 내 초대 코드의 닉네임·기기 해시(ownerHash). 누구나 get, 만들기·닉네임 바꾸기만.
 *   - `referral_events/{32자리 기기해시}` — 친구가 운행 3건을 채운 순간 한 줄. 문서 id 가 **친구 기기 해시**라서
 *     같은 기기는 달을 바꿔 올려도 **평생 한 줄만** 생긴다(두 번째는 409). 그 달 집계는 `month` 필드(KST YYYY-MM)로 한다.
 * - 동점 처리 시각은 이 문서의 **`createTime`(서버가 붙인 기록 시각)** 을 쓴다 — 클라이언트 시계를 믿지 않는다.
 * - 보안 규칙: `docs/referral-firestore-rules.md`.
 *
 * 네트워크 호출은 워커 스레드에서만 부른다([ReferralManager] 가 그렇게 한다).
 */
class ReferralCloud(
    private val apiKey: String = BuildConfig.FIREBASE_API_KEY,
    private val http: LedgerHttp = DefaultHttp
) {

    companion object {
        const val PROJECT_ID = "daeri-ledger-spots"
        private const val BASE =
            "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents"
        private const val PROFILES = "referral_profiles"
        private const val EVENTS = "referral_events"
        private const val CONTENT = "application/json; charset=utf-8"

        /** 한 달 순위표를 만들 때 읽는 이벤트 상한 (무료 읽기 한도 보호) */
        const val FETCH_LIMIT = 1000

        /** 이 빌드가 순위표 서버를 쓸 수 있는지 (키가 들어 있으면 true) */
        val isAvailable: Boolean get() = BuildConfig.FIREBASE_API_KEY.isNotBlank()

        /** 이벤트 문서 id = 친구 기기 해시 — 기기당 평생 한 줄만 생기게 하는 열쇠 (월 구분은 `month` 필드) */
        fun eventDocId(refereeHash: String): String = refereeHash

        private fun iso(millis: Long): String =
            DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(millis))

        private fun parseIso(text: String?): Long {
            if (text.isNullOrBlank()) return 0L
            return runCatching { Instant.parse(text).toEpochMilli() }.getOrDefault(0L)
        }

        private fun str(value: String): JSONObject = JSONObject().put("stringValue", value)
        private fun ts(text: String): JSONObject = JSONObject().put("timestampValue", text)

        /** `referral_events` 문서 하나 → [ReferralAggregator.Event]. 시각은 서버 `createTime` 우선 */
        fun parseEventDoc(doc: JSONObject): ReferralAggregator.Event? {
            val f = doc.optJSONObject("fields") ?: return null
            val inviter = f.optJSONObject("inviterCode")?.optString("stringValue").orEmpty()
            val referee = f.optJSONObject("refereeHash")?.optString("stringValue").orEmpty()
            val month = f.optJSONObject("month")?.optString("stringValue").orEmpty()
            val created = parseIso(doc.optString("createTime"))
            val fieldAt = parseIso(f.optJSONObject("qualifiedAt")?.optString("timestampValue"))
            val at = if (created > 0L) created else fieldAt
            return ReferralAggregator.Event(
                inviterCode = inviter,
                refereeHash = referee,
                month = month,
                qualifiedAt = at
            )
        }

        /** `runQuery` 응답(문서 배열) → 이벤트 목록 */
        fun parseEventsResponse(text: String): List<ReferralAggregator.Event> {
            val out = ArrayList<ReferralAggregator.Event>()
            val rows = JSONArray(text)
            for (i in 0 until rows.length()) {
                val doc = rows.optJSONObject(i)?.optJSONObject("document") ?: continue
                parseEventDoc(doc)?.let { out.add(it) }
            }
            return out
        }

        /** `referral_profiles` 문서 하나 → [Profile] */
        fun parseProfileDoc(doc: JSONObject): Profile? {
            val f = doc.optJSONObject("fields") ?: return null
            val code = f.optJSONObject("code")?.optString("stringValue").orEmpty()
            if (code.isBlank()) return null
            val nickname = f.optJSONObject("nickname")?.optString("stringValue").orEmpty()
            val owner = f.optJSONObject("ownerHash")?.optString("stringValue").orEmpty()
            val createdText = f.optJSONObject("createdAt")?.optString("timestampValue").orEmpty()
            return Profile(code, nickname, owner, parseIso(createdText), createdText)
        }
    }

    /** 기본 HTTP 길 — 매번 새 연결을 열고 끝낸다 (로그인 토큰 없음) */
    private object DefaultHttp : LedgerHttp {
        private const val TIMEOUT_MS = 8_000

        override fun call(
            method: String,
            url: String,
            token: String?,
            body: String?,
            contentType: String
        ): LedgerHttpResponse {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", contentType)
                }
            }
            try {
                if (body != null) {
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { os: OutputStream -> os.write(bytes) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.let {
                    BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).use { r -> r.readText() }
                }.orEmpty()
                return LedgerHttpResponse(code, text)
            } finally {
                conn.disconnect()
            }
        }
    }

    val enabled: Boolean get() = apiKey.isNotBlank()

    data class Profile(
        val code: String,
        val nickname: String,
        val ownerHash: String,
        val createdAt: Long,
        /** 서버에 적힌 createdAt 원문 — 닉네임을 고칠 때 그대로 돌려 보내야 규칙(`createdAt` 불변)을 통과한다 */
        val createdAtText: String
    )

    sealed class EnsureResult {
        /** [created] true = 새로 만듦, false = 이미 내 프로필(그대로 두거나 닉네임만 고침) */
        data class Ok(val created: Boolean) : EnsureResult()
        /** 같은 6자리 코드를 다른 기기가 먼저 썼다 (1/10억 확률) */
        data class CodeTaken(val message: String) : EnsureResult()
        data class Error(val code: Int, val message: String) : EnsureResult()
    }

    sealed class SubmitResult {
        object Created : SubmitResult()
        /** 같은 기기가 이미 그 달에 인정됐다 (문서 id 중복 — 409) */
        object AlreadyExists : SubmitResult()
        data class Error(val code: Int, val message: String) : SubmitResult()
    }

    /** `referral_profiles/{code}` 읽기 — 없으면 null, 그 밖의 오류는 예외 */
    fun getProfile(code: String): Profile? {
        val res = http.call("GET", "$BASE/$PROFILES/$code?key=$apiKey", null, null, CONTENT)
        if (res.code == 404) return null
        if (res.code !in 200..299) throw LedgerCloudException(res.code, "프로필을 확인하지 못했어요 (오류 ${res.code})")
        return parseProfileDoc(JSONObject(res.body))
            ?: throw LedgerCloudException(res.code, "프로필 형식이 올바르지 않아요")
    }

    /**
     * 내 프로필을 서버에 맞춘다 — 없으면 만들고, 내 것이면 닉네임이 다를 때만 고친다.
     * 규칙: create 는 `code`·`nickname`·`ownerHash`·`createdAt`·`updatedAt`, update 는 ownerHash·createdAt 불변.
     */
    fun ensureProfile(code: String, nickname: String, ownerHash: String): EnsureResult {
        val cleanNick = ReferralCode.normalizeNickname(nickname) ?: ReferralCode.defaultNickname(code)
        val existing = getProfile(code)
        val nowText = iso(System.currentTimeMillis())
        if (existing == null) {
            val fields = JSONObject().apply {
                put("code", str(code))
                put("nickname", str(cleanNick))
                put("ownerHash", str(ownerHash))
                put("createdAt", ts(nowText))
                put("updatedAt", ts(nowText))
            }
            val body = JSONObject().put("fields", fields).toString()
            val res = http.call("POST", "$BASE/$PROFILES?documentId=$code&key=$apiKey", null, body, CONTENT)
            return when (res.code) {
                in 200..299 -> EnsureResult.Ok(created = true)
                409 -> {
                    // 같은 순간 다른 요청이 먼저 만들었다 — 다시 읽어 내 것이면 통과
                    val again = getProfile(code)
                    if (again != null && again.ownerHash == ownerHash) EnsureResult.Ok(created = false)
                    else EnsureResult.CodeTaken("이 초대 코드는 다른 기기가 먼저 썼어요")
                }
                403 -> EnsureResult.Error(403, "프로필 형식이 서버 규칙에 맞지 않아 거절됐어요")
                else -> EnsureResult.Error(res.code, "프로필을 올리지 못했어요 (오류 ${res.code})")
            }
        }
        if (existing.ownerHash != ownerHash) {
            return EnsureResult.CodeTaken("이 초대 코드는 다른 기기가 먼저 썼어요")
        }
        if (existing.nickname == cleanNick) return EnsureResult.Ok(created = false)
        val fields = JSONObject().apply {
            put("code", str(code))
            put("nickname", str(cleanNick))
            put("ownerHash", str(ownerHash))
            put("createdAt", ts(existing.createdAtText.ifBlank { nowText }))
            put("updatedAt", ts(nowText))
        }
        val body = JSONObject().put("fields", fields).toString()
        val res = http.call("PATCH", "$BASE/$PROFILES/$code?key=$apiKey", null, body, CONTENT)
        return when (res.code) {
            in 200..299 -> EnsureResult.Ok(created = false)
            403 -> EnsureResult.Error(403, "닉네임이 서버 규칙에 맞지 않아 거절됐어요")
            else -> EnsureResult.Error(res.code, "닉네임을 올리지 못했어요 (오류 ${res.code})")
        }
    }

    /**
     * 인정 이벤트 한 줄 보내기 — 친구가 초대 코드를 넣고 운행 3건을 채웠을 때 한 번.
     * 문서 id 가 기기 해시라 두 번 불러도 · 달을 바꿔 불러도 409(AlreadyExists)로 평생 한 줄만 남는다.
     */
    fun createEvent(
        month: String,
        inviterCode: String,
        refereeHash: String,
        nowMillis: Long = System.currentTimeMillis()
    ): SubmitResult {
        val docId = eventDocId(refereeHash)
        val fields = JSONObject().apply {
            put("month", str(month))
            put("inviterCode", str(inviterCode))
            put("refereeHash", str(refereeHash))
            put("qualifiedAt", ts(iso(nowMillis)))
        }
        val body = JSONObject().put("fields", fields).toString()
        val res = http.call("POST", "$BASE/$EVENTS?documentId=$docId&key=$apiKey", null, body, CONTENT)
        return when (res.code) {
            in 200..299 -> SubmitResult.Created
            409 -> SubmitResult.AlreadyExists
            403 -> SubmitResult.Error(403, "초대 인정 형식이 서버 규칙에 맞지 않아 거절됐어요")
            else -> SubmitResult.Error(res.code, "초대 인정을 올리지 못했어요 (오류 ${res.code})")
        }
    }

    /** 그 달(`YYYY-MM`)의 인정 이벤트를 모두 읽는다 — 한 번에 [limit] 건까지 */
    fun fetchEvents(month: String, limit: Int = FETCH_LIMIT): List<ReferralAggregator.Event> {
        val query = JSONObject().apply {
            put("structuredQuery", JSONObject().apply {
                put("from", JSONArray().put(JSONObject().put("collectionId", EVENTS)))
                put("where", JSONObject().put("fieldFilter", JSONObject().apply {
                    put("field", JSONObject().put("fieldPath", "month"))
                    put("op", "EQUAL")
                    put("value", JSONObject().put("stringValue", month))
                }))
                put("limit", limit)
            })
        }
        val res = http.call("POST", "$BASE:runQuery?key=$apiKey", null, query.toString(), CONTENT)
        if (res.code !in 200..299) {
            throw LedgerCloudException(res.code, "순위표를 못 불러왔어요 (오류 ${res.code})")
        }
        return parseEventsResponse(res.body)
    }
}
