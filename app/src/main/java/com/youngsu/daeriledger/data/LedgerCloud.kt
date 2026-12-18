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

/** 뒤로 물러설 수 있는 서버 오류 — HTTP 코드와 서버가 준 글자 */
class LedgerCloudException(val code: Int, message: String) : Exception(message)

/** HTTP 한 번의 응답 — 규칙이 막은 403 등도 그대로 돌려준다 */
class LedgerHttpResponse(val code: Int, val body: String)

/**
 * HTTP 요청 한 번을 보내는 길 — 기본은 HttpURLConnection 이고,
 * 단위 테스트에서는 가짜 Firestore 서버를 끼워 실제 규칙 403 을 흉내 낸다.
 */
fun interface LedgerHttp {
    fun call(method: String, url: String, token: String?, body: String?, contentType: String): LedgerHttpResponse
}

/** 기본 HTTP 길 — 매번 새 연결을 열고 끝낸다 */
private object HttpUrlLedgerHttp : LedgerHttp {
    private const val TIMEOUT_MS = 12_000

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
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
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

/**
 * **투폰·쓰리폰 묶기** 서버 통신 (v1.1.26) — Firebase REST 만 쓴다(외부 SDK 없음).
 *
 * - 로그인: Identity Toolkit REST (`accounts:signUp` 익명, `accounts:signInWithIdp` 구글, `securetoken` 갱신)
 * - 일지: Firestore REST — `ledger_groups/{groupId}`(+ `entries`·`call_claims` 하위), `ledger_members/{uid}`,
 *   `pair_codes/{6자리}`
 * - 기존 공용 콜밭(`spot_reports`, [SpotCloud]) 과 같은 프로젝트(`daeri-ledger-spots`, Spark 무료 한도)를 쓴다.
 *
 * 이 클래스는 **워커 스레드에서만** 부른다 — 네트워크 호출이 그대로 들어 있다. 실패하면 [LedgerCloudException].
 */
class LedgerCloud(
    private val store: LedgerSyncStore,
    private val http: LedgerHttp = HttpUrlLedgerHttp
) {

    companion object {
        const val PROJECT_ID = "daeri-ledger-spots"
        private const val BASE =
            "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents"
        private const val DOC_ROOT = "projects/$PROJECT_ID/databases/(default)/documents"
        private const val IDT = "https://identitytoolkit.googleapis.com/v1"
        private const val TOKEN_URL = "https://securetoken.googleapis.com/v1/token"

        private val apiKey: String get() = BuildConfig.FIREBASE_API_KEY

        /** 구글 로그인에 쓰는 웹 클라이언트 ID — 비어 있는 오픈소스 빌드에서는 구글 로그인을 건너뛴다 */
        val googleWebClientId: String get() = BuildConfig.GOOGLE_WEB_CLIENT_ID

        val isAvailable: Boolean get() = apiKey.isNotBlank()

        val canGoogleSignIn: Boolean get() = apiKey.isNotBlank() && googleWebClientId.isNotBlank()
    }

    // ---------------------------------------------------------------- 결과 모양

    data class GroupDoc(
        val groupId: String,
        val ownerUid: String,
        val memberUids: List<String>,
        val devices: List<LedgerSyncStore.DeviceInfo>
    )

    data class PairCodeDoc(val groupId: String, val expiresAt: Long, val uid: String)

    data class PullPage(
        val entries: List<LedgerSync.SyncEntry>,
        /** 다음 쪽을 이어 읽을 위치 (마지막 항목의 updatedAt, 문서 이름) — 더 없으면 null */
        val cursor: Pair<Long, String>?,
        val hasMore: Boolean
    )

    data class GoogleIdentity(val uid: String, val email: String)

    /** 새 익명 Firebase 사용자 — 아직 저장하지 않은 값 */
    data class AnonymousIdentity(val uid: String, val idToken: String, val refreshToken: String, val expiresAt: Long)

    // ---------------------------------------------------------------- 로그인 (Identity Toolkit REST)

    /**
     * 로그인 세션 확보 — 토큰이 아직 있으면 그대로, 만료됐으면 refreshToken 으로 갱신,
     * 아예 없으면 **익명 로그인**으로 새 Firebase 사용자를 만든다. 돌려주는 값은 Bearer 로 쓸 ID 토큰.
     */
    @Synchronized
    fun ensureAuth(): String {
        if (store.idToken.isNotBlank() && store.tokenExpiresAt > System.currentTimeMillis() + 60_000L) {
            return store.idToken
        }
        val refresh = store.refreshToken
        if (refresh.isNotBlank()) {
            val renewed = runCatching { refreshTokens(refresh) }.getOrNull()
            if (renewed != null) return renewed
        }
        return signUpAnonymous()
    }

    /**
     * 새 익명 Firebase 사용자를 만든다 — **저장하지 않고** 값만 돌려준다.
     * 구글 로그아웃처럼 "먼저 서버(일지)를 새 uid 로 고친 뒤에 세션을 바꾼다" 는 흐름에서 쓴다.
     */
    fun createAnonymousIdentity(): AnonymousIdentity {
        val body = JSONObject().apply { put("returnSecureToken", true) }
        val res = postJson("$IDT/accounts:signUp?key=$apiKey", body, token = null)
        val idToken = res.optString("idToken")
        val refresh = res.optString("refreshToken")
        val uid = res.optString("localId")
        val expiresIn = res.optString("expiresIn").toLongOrNull() ?: 3600L
        if (idToken.isBlank() || uid.isBlank()) {
            throw LedgerCloudException(0, res.optJSONObject("error")?.optString("message").orEmpty())
        }
        return AnonymousIdentity(uid, idToken, refresh, System.currentTimeMillis() + expiresIn * 1000L)
    }

    private fun signUpAnonymous(): String {
        val id = createAnonymousIdentity()
        store.saveSession(id.uid, id.idToken, id.refreshToken, id.expiresAt)
        // 익명 세션으로 새로 시작하면 예전 구글 연결 표시는 뜻이 없다
        store.googleUid = ""
        store.googleEmail = ""
        return id.idToken
    }

    private fun refreshTokens(refreshToken: String): String {
        val form = "grant_type=refresh_token&refresh_token=" + java.net.URLEncoder.encode(refreshToken, "UTF-8")
        val text = requestRaw(
            "POST", "$TOKEN_URL?key=$apiKey", token = null, body = form,
            contentType = "application/x-www-form-urlencoded"
        )
        val res = JSONObject(text)
        val idToken = res.optString("id_token")
        val uid = res.optString("user_id")
        val newRefresh = res.optString("refresh_token").ifBlank { refreshToken }
        val expiresIn = res.optString("expires_in").toLongOrNull() ?: 3600L
        if (idToken.isBlank()) throw LedgerCloudException(401, "토큰 갱신 실패")
        store.saveSession(uid.ifBlank { store.uid }, idToken, newRefresh, System.currentTimeMillis() + expiresIn * 1000L)
        return idToken
    }

    /**
     * 구글 로그인으로 받은 구글 ID 토큰을 Firebase 세션으로 바꾼다.
     * 돌려주는 uid 는 구글 계정마다 하나라, 앱을 지웠다 깔아도 같은 계정이면 같은 uid 로 돌아온다.
     */
    fun signInWithGoogle(googleIdToken: String): GoogleIdentity {
        val body = JSONObject().apply {
            put("postBody", "id_token=$googleIdToken&providerId=google.com")
            put("requestUri", "http://localhost")
            put("returnIdToken", true)
            put("returnSecureToken", true)
        }
        val res = postJson("$IDT/accounts:signInWithIdp?key=$apiKey", body, token = null)
        val uid = res.optString("localId")
        val idToken = res.optString("idToken")
        val refresh = res.optString("refreshToken")
        val expiresIn = res.optString("expiresIn").toLongOrNull() ?: 3600L
        val email = res.optString("email")
        if (uid.isBlank() || idToken.isBlank()) throw LedgerCloudException(0, "구글 로그인 응답을 읽지 못했어요")
        store.saveSession(uid, idToken, refresh, System.currentTimeMillis() + expiresIn * 1000L)
        store.googleUid = uid
        store.googleEmail = email
        return GoogleIdentity(uid, email)
    }

    // ---------------------------------------------------------------- 멤버 · 일지

    /** 이 로그인(uid)이 이미 묶여 있는 일지 id — 없으면 null (재설치 복구의 열쇠) */
    fun readMemberGroupId(uid: String, token: String): String? {
        val text = try {
            requestRaw("GET", "$BASE/ledger_members/$uid?key=$apiKey", token, null)
        } catch (e: LedgerCloudException) {
            if (e.code == 404 || e.code == 403) return null
            throw e
        }
        val fields = JSONObject(text).optJSONObject("fields") ?: return null
        return optStr(fields, "groupId").takeIf { it.isNotBlank() }
    }

    fun writeMemberGroupId(uid: String, token: String, groupId: String, now: Long) {
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("groupId", str(groupId))
                put("updatedAt", integer(now))
            })
        }
        patch("ledger_members/$uid", listOf("groupId", "updatedAt"), token, body)
    }

    /** 새 일지를 만든다 — 만든 폰이 메인폰(첫 기기)이 된다 */
    fun createGroup(
        token: String,
        uid: String,
        groupId: String,
        deviceId: String,
        model: String,
        now: Long,
        googleUid: String
    ) {
        val device = deviceEntry(uid, model, now, now, googleUid)
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("ownerUid", str(uid))
                put("createdAt", integer(now))
                put("updatedAt", integer(now))
                // 구성원 — uid 를 키로 하는 map (배열과 달리 updateMask 로 한 사람씩 더하고 뺄 수 있다)
                put("memberUids", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(uid, bool(true)))))
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(deviceId, device))))
            })
        }
        patch(
            "ledger_groups/$groupId",
            listOf("ownerUid", "createdAt", "updatedAt", "memberUids", "devices"),
            token, body
        )
    }

    /**
     * 일지 문서를 읽는다 — 기기 목록(메인폰·보조폰·3번 폰)과 구성원.
     * 구성원만 읽을 수 있고, 아직 합류하지 않은 기기는 규칙에 막힌다(403).
     */
    fun readGroup(token: String, groupId: String): GroupDoc {
        val text = requestRaw("GET", "$BASE/ledger_groups/$groupId?key=$apiKey", token, null)
        val doc = JSONObject(text)
        val fields = doc.optJSONObject("fields") ?: JSONObject()
        val owner = optStr(fields, "ownerUid")
        val members = ArrayList<String>()
        fields.optJSONObject("memberUids")?.optJSONObject("mapValue")?.optJSONObject("fields")?.let { m ->
            val keys = m.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k.isNotBlank()) members.add(k)
            }
        }
        val devices = ArrayList<LedgerSyncStore.DeviceInfo>()
        val devMap = fields.optJSONObject("devices")?.optJSONObject("mapValue")?.optJSONObject("fields")
        if (devMap != null) {
            val keys = devMap.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val d = devMap.optJSONObject(id)?.optJSONObject("mapValue")?.optJSONObject("fields") ?: continue
                devices.add(
                    LedgerSyncStore.DeviceInfo(
                        deviceId = id,
                        uid = optStr(d, "uid"),
                        model = optStr(d, "model"),
                        joinedAt = optLong(d, "joinedAt"),
                        lastSyncAt = optLong(d, "lastSyncAt"),
                        googleUid = optStr(d, "googleUid")
                    )
                )
            }
        }
        devices.sortWith(compareBy({ it.joinedAt }, { it.deviceId }))
        return GroupDoc(groupId, owner, members, devices)
    }

    /**
     * 6자리 코드로 일지에 합류한다 — 일지 문서를 읽지 않고(아직 구성원이 아니다)
     * `devices.<내 기기>`·`memberUids`(배열에 추가)·`updatedAt` 만 골라 쓴다.
     * 자리가 없으면(3대) 또는 코드가 만료됐으면 서버 규칙이 403 으로 막는다.
     */
    fun joinGroup(
        token: String,
        uid: String,
        groupId: String,
        deviceId: String,
        model: String,
        now: Long,
        googleUid: String
    ) {
        val device = deviceEntry(uid, model, now, now, googleUid)
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(deviceId, device))))
                put("memberUids", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(uid, bool(true)))))
                put("updatedAt", integer(now))
            })
        }
        patch("ledger_groups/$groupId", listOf("devices.${fieldSegment(deviceId)}", "memberUids.${fieldSegment(uid)}", "updatedAt"), token, body)
    }

    /** 이 기기의 마지막 맞춤 시각만 일지에 남긴다 (기기 카드의 `9분 전 맞춤`) — 1분에 한 번 */
    fun touchDevice(token: String, groupId: String, deviceId: String, now: Long) {
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields",
                    JSONObject().put(deviceId, JSONObject().put("mapValue", JSONObject().put("fields",
                        JSONObject().put("lastSyncAt", integer(now))
                    )))
                )))
                put("updatedAt", integer(now))
            })
        }
        patch("ledger_groups/$groupId", listOf("devices.${fieldSegment(deviceId)}.lastSyncAt", "updatedAt"), token, body)
    }

    /**
     * 이 폰이 묶여 있던 일지에서 빠진다 — `devices.<내 기기>` 칸을 지우고(마스크에 있고 본문에 없으면 삭제),
     * 다른 기기가 쓰지 않는 uid 는 `memberUids` 배열에서 뺀다.
     */
    fun removeDevice(token: String, groupId: String, deviceId: String, uidsToRemove: List<String>) {
        // 마스크에 있고 본문에 없는 칸은 지워진다 — 기기 칸과 (다른 기기가 안 쓰는) 구성원 칸을 함께 뺀다
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("updatedAt", integer(System.currentTimeMillis()))
            })
        }
        val masks = ArrayList<String>()
        masks.add("devices.${fieldSegment(deviceId)}")
        uidsToRemove.forEach { masks.add("memberUids.${fieldSegment(it)}") }
        masks.add("updatedAt")
        patch("ledger_groups/$groupId", masks, token, body)
    }

    /**
     * 묶여 있던 폰이 구글 계정도 연결할 때 — 지금 세션(익명 uid, 구성원)으로
     * 구글 uid 도 구성원에 더하고 이 기기의 `googleUid` 를 남긴다.
     */
    fun addGoogleToCurrentDevice(token: String, groupId: String, deviceId: String, googleUid: String, now: Long) {
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields",
                    JSONObject().put(deviceId, JSONObject().put("mapValue", JSONObject().put("fields",
                        JSONObject().put("googleUid", str(googleUid))
                    )))
                )))
                put("memberUids", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(googleUid, bool(true)))))
                put("updatedAt", integer(now))
            })
        }
        patch("ledger_groups/$groupId", listOf("devices.${fieldSegment(deviceId)}.googleUid", "memberUids.${fieldSegment(googleUid)}", "updatedAt"), token, body)
    }

    /**
     * 구글 로그아웃(v1.1.30) — 일지 안에서 이 기기의 uid 를 새 익명 uid 로 바꾸고,
     * `googleUid` 칸은 비운다. 다른 기기가 쓰지 않는 옛 구글 uid 는 구성원에서 뺀다.
     *
     * 옛 구글 세션(구성원) 권한으로 부른다 — 규칙의 구성원 갱신(devices.size ≤ 3, memberUids.size ≤ 6)을 그대로 탄다.
     */
    fun switchDeviceToAnonymous(
        token: String,
        groupId: String,
        deviceId: String,
        newUid: String,
        oldGoogleUid: String,
        removeOldGoogle: Boolean,
        now: Long
    ) {
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields",
                    JSONObject().put(deviceId, JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().apply {
                        put("uid", str(newUid))
                        put("googleUid", str(""))
                    })))
                )))
                put("memberUids", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(newUid, bool(true)))))
                put("updatedAt", integer(now))
            })
        }
        val masks = ArrayList<String>()
        masks.add("devices.${fieldSegment(deviceId)}.uid")
        masks.add("devices.${fieldSegment(deviceId)}.googleUid")
        masks.add("memberUids.${fieldSegment(newUid)}")
        if (removeOldGoogle) masks.add("memberUids.${fieldSegment(oldGoogleUid)}")
        masks.add("updatedAt")
        patch("ledger_groups/$groupId", masks, token, body)
    }

    /**
     * 재설치한 폰이 예전 자리를 되찾는다 — 예전 기기 칸을 지우고 새 기기 칸을 같은 자리에 넣는다.
     * 구성원(같은 구글 uid)이므로 허용된다.
     */
    fun replaceDevice(
        token: String,
        uid: String,
        groupId: String,
        oldDeviceId: String,
        newDeviceId: String,
        model: String,
        now: Long,
        googleUid: String
    ) {
        val device = deviceEntry(uid, model, now, now, googleUid)
        val body = JSONObject().apply {
            put("fields", JSONObject().apply {
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields",
                    JSONObject().put(newDeviceId, device)
                )))
                put("memberUids", JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().put(uid, bool(true)))))
                put("updatedAt", integer(now))
            })
        }
        patch(
            "ledger_groups/$groupId",
            listOf("devices.${fieldSegment(newDeviceId)}", "devices.${fieldSegment(oldDeviceId)}", "memberUids.${fieldSegment(uid)}", "updatedAt"),
            token, body
        )
    }

    private fun deviceEntry(
        uid: String,
        model: String,
        joinedAt: Long,
        lastSyncAt: Long,
        googleUid: String
    ): JSONObject = JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().apply {
        put("uid", str(uid))
        put("model", str(model.take(60)))
        put("joinedAt", integer(joinedAt))
        put("lastSyncAt", integer(lastSyncAt))
        put("googleUid", str(googleUid))
    }))

    // ---------------------------------------------------------------- 6자리 코드

    fun readPairCode(token: String, code: String): PairCodeDoc? {
        val text = try {
            requestRaw("GET", "$BASE/pair_codes/$code?key=$apiKey", token, null)
        } catch (e: LedgerCloudException) {
            if (e.code == 404 || e.code == 403) return null
            throw e
        }
        val fields = JSONObject(text).optJSONObject("fields") ?: return null
        val groupId = optStr(fields, "groupId")
        if (groupId.isBlank()) return null
        return PairCodeDoc(groupId, optLong(fields, "expiresAt"), optStr(fields, "uid"))
    }

    /**
     * 6자리 코드를 만들어 `pair_codes/{code}` 에 적는다 — 다른 사람이 쓰는 코드면 다시 뽑는다.
     * 코드는 10분 뒤에 읽히지 않게 된다(규칙이 expiresAt 을 본다).
     *
     * v1.1.30 — 예전에는 쓰기 전에 `GET pair_codes/{code}` 로 비었는지 봤는데, 규칙의 `allow get` 이
     * `resource.data.expiresAt` 을 보므로 **없는 문서는 404 가 아니라 403** 이 왔다. 그 403 을 "남이 쓰는 코드"로
     * 잘못 읽어 8번을 다 건너뛰고 `"코드를 만들지 못했어요"` 로 실패했다.
     * 이제는 사전 GET 없이 바로 PATCH 로 만든다 — 없는 코드면 규칙의 `allow create` 로 새로 만들어지고,
     * 남이 쓰는 코드면 `allow update`(resource.data.uid == 내 uid)에 막혀 403 이 오므로 그때만 다음 코드로 넘어간다.
     */
    fun createPairCode(
        token: String,
        groupId: String,
        uid: String,
        deviceId: String,
        now: Long,
        random: java.util.Random = java.util.Random()
    ): String {
        var lastError: LedgerCloudException? = null
        repeat(8) {
            val code = LedgerSync.newPairCode(random)
            val body = JSONObject().apply {
                put("fields", JSONObject().apply {
                    put("groupId", str(groupId))
                    put("uid", str(uid))
                    put("deviceId", str(deviceId))
                    put("createdAt", integer(now))
                    put("expiresAt", integer(LedgerSync.pairCodeExpiresAt(now)))
                })
            }
            try {
                patch(
                    "pair_codes/$code",
                    listOf("groupId", "uid", "deviceId", "createdAt", "expiresAt"),
                    token, body
                )
                return code
            } catch (e: LedgerCloudException) {
                lastError = e
                if (e.code != 403) throw e
            }
        }
        throw lastError ?: LedgerCloudException(0, "6자리 코드를 만들지 못했어요")
    }

    // ---------------------------------------------------------------- 일지 항목 (entries)

    /**
     * 바뀐 항목들을 한 번에 올린다 (Firestore `:commit`, 최대 200개씩) — 문서 id 는 syncId.
     * 같은 syncId 를 덮어쓰므로 다시 시도해도 안전하다.
     */
    fun pushEntries(token: String, groupId: String, entries: List<LedgerSync.SyncEntry>) {
        if (entries.isEmpty()) return
        val writes = JSONArray()
        for (e in entries) {
            writes.put(JSONObject().apply {
                put("update", JSONObject().apply {
                    put("name", "$DOC_ROOT/ledger_groups/$groupId/entries/${e.syncId}")
                    put("fields", JSONObject().apply {
                        put("kind", str(e.kind))
                        put("updatedAt", integer(e.updatedAt))
                        put("deleted", bool(e.deleted))
                        put("origin", str(e.origin.take(40)))
                        put("payload", str(e.payload))
                    })
                })
                put("updateMask", JSONObject().put("fieldPaths", JSONArray(listOf("kind", "updatedAt", "deleted", "origin", "payload"))))
            })
        }
        val body = JSONObject().put("writes", writes)
        requestRaw("POST", "$BASE:commit?key=$apiKey", token, body.toString())
    }

    /**
     * `updatedAt > since` 항목만 쪽 단위로 내려받는다 (무료 한도 절약 — 전체를 다시 받지 않는다).
     * 같은 시각이 여러 건이어도 빠지지 않게 `updatedAt` 다음 `__name__` 순서로 자르고,
     * 다음 쪽은 [cursor] 부터 이어 읽는다.
     */
    fun pullEntries(
        token: String,
        groupId: String,
        since: Long,
        cursor: Pair<Long, String>?,
        limit: Int = LedgerSync.PULL_LIMIT
    ): PullPage {
        val orderBy = JSONArray()
            .put(JSONObject().put("field", JSONObject().put("fieldPath", "updatedAt")).put("direction", "ASCENDING"))
            .put(JSONObject().put("field", JSONObject().put("fieldPath", "__name__")).put("direction", "ASCENDING"))
        val query = JSONObject().apply {
            put("structuredQuery", JSONObject().apply {
                put("from", JSONArray().put(JSONObject().put("collectionId", "entries")))
                put("where", JSONObject().put("fieldFilter", JSONObject().apply {
                    put("field", JSONObject().put("fieldPath", "updatedAt"))
                    put("op", "GREATER_THAN")
                    put("value", integer(since))
                }))
                put("orderBy", orderBy)
                put("limit", limit)
                if (cursor != null) {
                    put("startAt", JSONObject().apply {
                        put("values", JSONArray().apply {
                            put(integer(cursor.first))
                            put(JSONObject().put("referenceValue", "$DOC_ROOT/ledger_groups/$groupId/entries/${cursor.second}"))
                        })
                        put("before", false)
                    })
                }
            })
        }
        val text = requestRaw("POST", "$BASE/ledger_groups/$groupId:runQuery?key=$apiKey", token, query.toString())
        val rows = JSONArray(text)
        val entries = ArrayList<LedgerSync.SyncEntry>(rows.length())
        var lastCursor: Pair<Long, String>? = null
        for (i in 0 until rows.length()) {
            val doc = rows.optJSONObject(i)?.optJSONObject("document") ?: continue
            val name = doc.optString("name")
            val syncId = name.substringAfterLast('/')
            if (syncId.isBlank()) continue
            val f = doc.optJSONObject("fields") ?: continue
            val updatedAt = optLong(f, "updatedAt")
            entries.add(
                LedgerSync.SyncEntry(
                    syncId = syncId,
                    kind = optStr(f, "kind"),
                    updatedAt = updatedAt,
                    deleted = optBool(f, "deleted"),
                    origin = optStr(f, "origin"),
                    payload = optStr(f, "payload")
                )
            )
            lastCursor = updatedAt to syncId
        }
        return PullPage(entries, lastCursor, hasMore = entries.size >= limit)
    }

    // ---------------------------------------------------------------- HTTP · JSON 도우미

    /**
     * updateMask 필드 경로 한 칸 — 영문·숫자·밑줄로만 된 이름은 그대로, 숫자로 시작하거나 특수문자가 있으면
     * 백틱으로 감싼다 (Firebase uid 가 숫자로 시작할 수 있어 `memberUids.9abc` 가 깨지지 않게).
     */
    private fun fieldSegment(name: String): String =
        if (name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) name else "`" + name.replace("`", "\\`") + "`"

    private fun patch(path: String, fieldPaths: List<String>, token: String, body: JSONObject) {
        val masks = fieldPaths.joinToString("&") { "updateMask.fieldPaths=${enc(it)}" }
        requestRaw("PATCH", "$BASE/$path?$masks&key=$apiKey", token, body.toString())
    }

    private fun postJson(url: String, body: JSONObject, token: String?): JSONObject {
        val text = requestRaw("POST", url, token, body.toString())
        return JSONObject(text)
    }

    private fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8")

    private fun requestRaw(
        method: String,
        url: String,
        token: String?,
        body: String?,
        contentType: String = "application/json; charset=utf-8"
    ): String {
        val res = http.call(method, url, token, body, contentType)
        if (res.code !in 200..299) {
            val msg = runCatching {
                JSONObject(res.body).optJSONObject("error")?.optString("message")
            }.getOrNull().orEmpty()
            throw LedgerCloudException(res.code, msg.ifBlank { "HTTP ${res.code}" })
        }
        return res.body
    }

    private fun str(v: String) = JSONObject().put("stringValue", v)
    private fun integer(v: Long) = JSONObject().put("integerValue", v.toString())
    private fun bool(v: Boolean) = JSONObject().put("booleanValue", v)

    private fun optStr(f: JSONObject?, key: String): String =
        f?.optJSONObject(key)?.optString("stringValue").orEmpty()

    private fun optLong(f: JSONObject?, key: String): Long {
        val v = f?.optJSONObject(key) ?: return 0L
        val s = v.optString("integerValue").takeIf { it.isNotBlank() }
        if (s != null) return s.toLongOrNull() ?: 0L
        return v.optDouble("doubleValue", 0.0).let { if (it.isNaN()) 0.0 else it }.toLong()
    }

    private fun optBool(f: JSONObject?, key: String): Boolean =
        f?.optJSONObject(key)?.optBoolean("booleanValue", false) ?: false
}
