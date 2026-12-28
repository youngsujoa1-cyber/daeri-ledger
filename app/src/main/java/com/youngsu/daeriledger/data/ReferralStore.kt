package com.youngsu.daeriledger.data

import android.content.Context
import android.content.SharedPreferences

/**
 * **이달의 추천왕** 이 기기 상태 (v1.1.45) — SharedPreferences `referral`.
 *
 * - `nickname`: 정한 닉네임(비어 있으면 기본 `기사님_XXXX`)
 * - `enteredCode`: 친구 초대 코드 — **기기당 평생 1회**만 저장한다 (비어 있으면 아직 안 넣음)
 * - `eventSent`: 운행 3건이 차서 인정 이벤트를 서버에 보냈는지 (한 번만)
 * - `referrerChecked` · `referrerAttempts`: 설치 리퍼러(install referrer) 확인은 첫 실행에 한 번만
 * - `profile*`: 내 코드의 닉네임을 서버(`referral_profiles`)에 마지막으로 올린 상태
 */
class ReferralStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        const val PREFS = "referral"
        private const val KEY_NICKNAME = "nickname"
        private const val KEY_ENTERED_CODE = "entered_code"
        private const val KEY_EVENT_SENT = "event_sent"
        private const val KEY_SENT_MONTH = "sent_month"
        private const val KEY_SENT_AT = "sent_at"
        private const val KEY_PROFILE_CODE = "profile_code"
        private const val KEY_PROFILE_NICKNAME = "profile_nickname"
        private const val KEY_PROFILE_SYNCED_AT = "profile_synced_at"
        private const val KEY_REFERRER_CHECKED = "referrer_checked"
        private const val KEY_REFERRER_ATTEMPTS = "referrer_attempts"
        private const val KEY_REFERRER_APPLIED = "referrer_applied"
    }

    var nickname: String
        get() = prefs.getString(KEY_NICKNAME, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_NICKNAME, value).apply()

    /** 친구 초대 코드 — 넣은 순간부터 평생 바뀌지 않는다 (기기당 1회) */
    var enteredCode: String
        get() = prefs.getString(KEY_ENTERED_CODE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_ENTERED_CODE, value).apply()

    /** 운행 3건을 채워 인정 이벤트를 서버에 보냈는지 */
    var eventSent: Boolean
        get() = prefs.getBoolean(KEY_EVENT_SENT, false)
        set(value) = prefs.edit().putBoolean(KEY_EVENT_SENT, value).apply()

    var sentMonth: String
        get() = prefs.getString(KEY_SENT_MONTH, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_SENT_MONTH, value).apply()

    var sentAt: Long
        get() = prefs.getLong(KEY_SENT_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_SENT_AT, value).apply()

    var profileCode: String
        get() = prefs.getString(KEY_PROFILE_CODE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PROFILE_CODE, value).apply()

    var profileNickname: String
        get() = prefs.getString(KEY_PROFILE_NICKNAME, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PROFILE_NICKNAME, value).apply()

    var profileSyncedAt: Long
        get() = prefs.getLong(KEY_PROFILE_SYNCED_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_PROFILE_SYNCED_AT, value).apply()

    /** 설치 리퍼러 확인을 끝냈는지 (첫 실행 1회) */
    var referrerChecked: Boolean
        get() = prefs.getBoolean(KEY_REFERRER_CHECKED, false)
        set(value) = prefs.edit().putBoolean(KEY_REFERRER_CHECKED, value).apply()

    /** 설치 리퍼러 확인을 시도한 횟수 — 시간 초과로 실패하면 다음 실행에 몇 번 더 해 본다 */
    var referrerAttempts: Int
        get() = prefs.getInt(KEY_REFERRER_ATTEMPTS, 0)
        set(value) = prefs.edit().putInt(KEY_REFERRER_ATTEMPTS, value).apply()

    /** 설치 링크로 자동 적용한 코드 — 같은 안내를 두 번 띄우지 않기 위해 남긴다 */
    var referrerApplied: String
        get() = prefs.getString(KEY_REFERRER_APPLIED, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_REFERRER_APPLIED, value).apply()

    /** 초대 코드를 넣었는지 (인정 전·후 모두) */
    val hasEntered: Boolean get() = enteredCode.isNotBlank()

    /** 초대 코드는 넣었지만 아직 운행 3건이 안 차서 인정 이벤트를 보내지 않은 상태 */
    val isPending: Boolean get() = hasEntered && !eventSent

    fun clearAllForTest() {
        prefs.edit().clear().commit()
    }
}
