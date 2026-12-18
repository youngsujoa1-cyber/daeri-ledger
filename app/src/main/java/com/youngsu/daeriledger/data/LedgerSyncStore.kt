package com.youngsu.daeriledger.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * **투폰·쓰리폰 묶기** 상태 저장 (v1.1.26) — SharedPreferences `ledger_sync`.
 *
 * 묶은 일지 id(groupId), 이 기기 id, Firebase 로그인 토큰(익명 또는 구글), 구글 계정,
 * 마지막으로 맞춘 시각과 기기 목록 캐시를 담는다. init/show 에서 매번 새로 읽어
 * 설정 화면·동기화 워커·서비스가 같은 값을 본다.
 */
class LedgerSyncStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("ledger_sync", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_GROUP_ID = "group_id"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_UID = "uid"
        private const val KEY_ID_TOKEN = "id_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_TOKEN_EXPIRES_AT = "token_expires_at"
        private const val KEY_GOOGLE_UID = "google_uid"
        private const val KEY_GOOGLE_EMAIL = "google_email"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_WALL_AT = "last_sync_wall_at"
        private const val KEY_LAST_ERROR = "last_error"
        private const val KEY_GROUP_META = "group_meta"
        private const val KEY_LAST_PING_AT = "last_device_ping_at"
        private const val KEY_LAST_RESULT = "last_result"
        private const val KEY_OLD_DIRTY_PURGED = "old_dirty_purged_v1128"
        private const val KEY_AUTO_JOIN_SKIP_GROUP = "auto_join_skip_group"
    }

    /**
     * 이 기기를 가리키는 id — 앱을 지웠다 다시 깔아도(같은 서명 키) 같은 값이라
     * 다시 묶을 때 새 자리를 차지하지 않고 원래 자리로 돌아온다. 공용 콜밭의 기기 해시와 같은 값.
     */
    val deviceId: String
        get() {
            val saved = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
            if (saved.isNotBlank()) return saved
            val made = "d" + SpotCloud.deviceHash(appContext)
            prefs.edit().putString(KEY_DEVICE_ID, made).apply()
            return made
        }

    /** 묶인 일지 id — 비어 있으면 아직 묶지 않은(이 폰만 쓰는) 상태 */
    var groupId: String
        get() = prefs.getString(KEY_GROUP_ID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GROUP_ID, value).apply()

    val isLinked: Boolean get() = groupId.isNotBlank()

    var uid: String
        get() = prefs.getString(KEY_UID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_UID, value).apply()

    var idToken: String
        get() = prefs.getString(KEY_ID_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_ID_TOKEN, value).apply()

    var refreshToken: String
        get() = prefs.getString(KEY_REFRESH_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_REFRESH_TOKEN, value).apply()

    var tokenExpiresAt: Long
        get() = prefs.getLong(KEY_TOKEN_EXPIRES_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_TOKEN_EXPIRES_AT, value).apply()

    /** 구글 로그인으로 얻은 Firebase uid (구글 계정마다 하나) — 재설치 복구의 열쇠 */
    var googleUid: String
        get() = prefs.getString(KEY_GOOGLE_UID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GOOGLE_UID, value).apply()

    var googleEmail: String
        get() = prefs.getString(KEY_GOOGLE_EMAIL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GOOGLE_EMAIL, value).apply()

    /** 마지막으로 일지와 맞춘 서버 시각(항목 updated_at 최댓값) — 다음 조회는 이 뒤만 받는다 */
    var lastSyncAt: Long
        get() = prefs.getLong(KEY_LAST_SYNC_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC_AT, value).apply()

    /** 마지막으로 맞춘 벽시계(이 기기 기준) — 화면에 `지금 맞춤` 표시 */
    var lastSyncWallAt: Long
        get() = prefs.getLong(KEY_LAST_SYNC_WALL_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC_WALL_AT, value).apply()

    var lastError: String
        get() = prefs.getString(KEY_LAST_ERROR, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_ERROR, value).apply()

    /** 마지막으로 기기 `lastSyncAt` 을 일지에 알린 시각 — 1분에 한 번만 쓴다 */
    var lastDevicePingAt: Long
        get() = prefs.getLong(KEY_LAST_PING_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_PING_AT, value).apply()

    /** 마지막 동기화 결과 한 줄 — 화면 안내용 */
    var lastResult: String
        get() = prefs.getString(KEY_LAST_RESULT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_RESULT, value).apply()

    /**
     * v1.1.28 — v1.1.27 이 12,038건 전체를 dirty=1 로 만들어 둔 것을 한 번만 정리했는지.
     * 업데이트 뒤 첫 동기화에서 오늘 이전(dirty=1) 줄을 dirty=0 으로 되돌리고 true 로 남긴다.
     */
    var oldDirtyPurged: Boolean
        get() = prefs.getBoolean(KEY_OLD_DIRTY_PURGED, false)
        set(value) = prefs.edit().putBoolean(KEY_OLD_DIRTY_PURGED, value).apply()

    /**
     * 같은 구글 계정 자동 합류를 건너뛸 일지 id (v1.1.30).
     * `이 폰 묶기 해제`를 눌렀거나 다른 폰에서 이 폰을 뺀 직후에는, 구글 계정이 그대로 남아 있어도
     * 묶기 화면에 들어올 때마다 그 일지로 다시 합류하지 않는다. `saveLinked` 로 새로 묶으면 지워진다.
     */
    var autoJoinSkipGroupId: String
        get() = prefs.getString(KEY_AUTO_JOIN_SKIP_GROUP, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_AUTO_JOIN_SKIP_GROUP, value).apply()

    // ---------------------------------------------------------------- 기기 목록 캐시

    data class DeviceInfo(
        val deviceId: String,
        val uid: String,
        val model: String,
        val joinedAt: Long,
        val lastSyncAt: Long,
        val googleUid: String = ""
    )

    /** 일지 문서의 `devices` 를 마지막으로 읽은 모습 — 화면 카드(메인폰·보조폰·3번 폰)의 근거 */
    var devices: List<DeviceInfo>
        get() = parseDevices(prefs.getString(KEY_GROUP_META, "").orEmpty())
        set(value) = prefs.edit().putString(KEY_GROUP_META, encodeDevices(value)).apply()

    /** 기기 목록 JSON — Firestore 문서를 받은 그대로의 모양과 같다 */
    fun encodeDevices(list: List<DeviceInfo>): String = JSONObject().apply {
        put("devices", JSONArray().apply {
            list.forEach { d ->
                put(JSONObject().apply {
                    put("deviceId", d.deviceId)
                    put("uid", d.uid)
                    put("model", d.model)
                    put("joinedAt", d.joinedAt)
                    put("lastSyncAt", d.lastSyncAt)
                    put("googleUid", d.googleUid)
                })
            }
        })
    }.toString()

    fun parseDevices(json: String): List<DeviceInfo> {
        if (json.isBlank()) return emptyList()
        return try {
            val arr = JSONObject(json).optJSONArray("devices") ?: return emptyList()
            val out = ArrayList<DeviceInfo>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("deviceId").takeIf { it.isNotBlank() } ?: continue
                out.add(
                    DeviceInfo(
                        deviceId = id,
                        uid = o.optString("uid"),
                        model = o.optString("model"),
                        joinedAt = o.optLong("joinedAt"),
                        lastSyncAt = o.optLong("lastSyncAt"),
                        googleUid = o.optString("googleUid")
                    )
                )
            }
            out.sortedWith(compareBy({ it.joinedAt }, { it.deviceId }))
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 이 폰의 기기 카드에 쓸 모델 이름 (예: SM-S936N) */
    var deviceModel: String
        get() = prefs.getString("device_model", "").orEmpty()
        set(value) = prefs.edit().putString("device_model", value).apply()

    // ---------------------------------------------------------------- 묶기/풀기

    /** 묶은 일지에 필요한 값만 한 번에 저장한다 */
    fun saveLinked(
        groupId: String,
        devices: List<DeviceInfo>,
        lastSyncAt: Long = 0L
    ) {
        prefs.edit()
            .putString(KEY_GROUP_ID, groupId)
            .putString(KEY_GROUP_META, encodeDevices(devices))
            .putLong(KEY_LAST_SYNC_AT, lastSyncAt)
            .putLong(KEY_LAST_SYNC_WALL_AT, 0L)
            .putString(KEY_LAST_ERROR, "")
            .putString(KEY_LAST_RESULT, "")
            .putLong(KEY_LAST_PING_AT, 0L)
            .putString(KEY_AUTO_JOIN_SKIP_GROUP, "")
            .apply()
    }

    /** 이 폰 묶기 해제 — 로그인 토큰은 남긴다(다시 묶을 때 그대로 쓴다) */
    fun clearLink() {
        prefs.edit()
            .remove(KEY_GROUP_ID)
            .remove(KEY_GROUP_META)
            .putLong(KEY_LAST_SYNC_AT, 0L)
            .putLong(KEY_LAST_SYNC_WALL_AT, 0L)
            .putString(KEY_LAST_ERROR, "")
            .putString(KEY_LAST_RESULT, "")
            .putLong(KEY_LAST_PING_AT, 0L)
            .apply()
    }

    /** 로그인 세션을 통째로 — 계정을 바꾸거나 로그아웃할 때 */
    fun saveSession(uid: String, idToken: String, refreshToken: String, expiresAt: Long) {
        prefs.edit()
            .putString(KEY_UID, uid)
            .putString(KEY_ID_TOKEN, idToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .putLong(KEY_TOKEN_EXPIRES_AT, expiresAt)
            .apply()
    }

    /** 테스트가 깨끗한 상태에서 시작하도록 */
    fun clearAllForTest() {
        prefs.edit().clear().apply()
    }
}
