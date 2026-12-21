package com.youngsu.daeriledger.settings

import android.content.Context
import android.content.SharedPreferences
import com.youngsu.daeriledger.data.CallAmounts
import com.youngsu.daeriledger.data.Platforms
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.data.ServiceType

/**
 * 앱 설정. 플랫폼별 수수료율·건당 보험료·영업일 기준시각·목표액·테마를 담는다.
 */
class AppSettings private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("daeri_settings", Context.MODE_PRIVATE)

    companion object {
        const val THEME_DARK = 0
        const val THEME_LIGHT = 1
        const val THEME_SYSTEM = 2

        private const val KEY_CUTOFF = "cutoff_hour"
        private const val KEY_GOAL = "daily_goal"
        private const val KEY_INS_DAERI = "insurance_daeri"
        private const val KEY_INS_TAKSONG = "insurance_taksong"
        private const val KEY_EMP_PCT = "employment_insurance_pct"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_REVIEW_ASKED = "review_asked"
        /** 지명→좌표 규칙 버전 (v1.1.37) — 올리면 앱이 들고 있던 리포트·지명 캐시를 한 번 비운다 */
        private const val KEY_GEOCODE_CACHE_VERSION = "geocode_cache_version"
        private const val KEY_ACCESSIBILITY_GUIDE = "accessibility_guide_shown"
        private const val KEY_LAST_PLATFORM = "last_platform"
        private const val KEY_LAST_SERVICE = "last_service"
        private const val KEY_TIP_PCT = "fee_pct_tip"
        private const val KEY_HIDDEN_SPOTS = "hidden_spot_ids"
        private const val KEY_ADMIN_MODE = "admin_mode"
        private const val KEY_SHARE_RIDE_STATS = "share_ride_stats"
        private const val KEY_ENABLED_PLATFORMS = "enabled_platforms"
        private const val KEY_PING_ATTEMPT = "spot_ping_attempt_at"
        private const val KEY_PING_AT = "spot_ping_at"
        private const val KEY_PING_LAT = "spot_ping_lat"
        private const val KEY_PING_LNG = "spot_ping_lng"

        // ---- 자동 콜카드 · 떴던 콜 (Pro)
        private const val KEY_CALL_CAPTURE = "call_capture_enabled"
        private const val KEY_SEEN_CALLS = "seen_calls_enabled"
        private const val KEY_AUTO_ENTRY = "auto_entry_enabled"
        private const val KEY_AUTO_ENTRY_RESET = "auto_entry_off_v1038"
        // v1.0.44 — `콜 감지 앱 고르기` 를 없애면서 감시 판정은 이 두 목록을 보지 않는다.
        // 값은 예전 기기에 남아 있을 수 있어 **읽기만** 한다 — 업데이트 직후 스티커 목록을 한 번 옮길 때 쓴다.
        private const val KEY_WATCHED_APPS = "watched_call_apps"
        private const val KEY_EXCLUDED_APPS = "excluded_call_apps"
        private const val KEY_WATCH_ALL = "watch_all_call_apps"
        private const val KEY_WATCH_ALL_RESET = "watch_all_off_v1034"
        private const val KEY_SEEN_AT = "seen_calls_seen_at"

        // ---- 어플 스티커에 띄울 앱 (v1.0.43 — 콜 감지 목록과 완전히 분리)
        private const val KEY_STICKER_APPS = "sticker_apps"
        private const val KEY_STICKER_APPS_READY = "sticker_apps_v1043"

        // ---- 미니 플로팅 아이콘 (다른 앱 위에 표시)
        private const val KEY_FLOAT_ON = "float_icon_enabled"

        /** 어플 스티커를 처음 켜는 안내(앱 고르기)를 마쳤는지 — v1.1.1 */
        private const val KEY_STICKER_ONBOARDED = "sticker_onboarding_done"

        // ---- 운행 중 / 퇴근 정지 (v1.1.25)
        private const val KEY_WORK_PAUSED = "work_paused"
        private const val KEY_STICKER_WAS_ON = "sticker_was_on_before_pause"
        private const val KEY_FLOAT_SIZE = "float_icon_size_dp"
        private const val KEY_FLOAT_ALPHA = "float_icon_alpha"
        private const val KEY_FLOAT_X = "float_icon_x"
        private const val KEY_FLOAT_Y = "float_icon_y"
        private const val KEY_FLOAT_X_LAND = "float_icon_x_land"
        private const val KEY_FLOAT_Y_LAND = "float_icon_y_land"
        private const val KEY_FLOAT_LOCK = "float_icon_locked"

        /**
         * 가로 화면 스티커 자리에 붙이는 꼬리표 (v1.0.37).
         * 세로·가로 자리를 따로 기억해서, 가로로 돌렸다 돌아와도 세로 때 놓아둔 자리가 망가지지 않는다.
         */
        private const val STICKER_LANDSCAPE_SUFFIX = "_land"

        /** 대리장부 Pro 스티커의 키 — 앱 스티커는 패키지 이름을 키로 쓴다 */
        const val FLOAT_KEY_PRO = "pro"

        /** 스티커 크기 범위(dp) — 크기 슬라이더와 같은 값 */
        const val FLOAT_SIZE_MIN = 32
        const val FLOAT_SIZE_MAX = 68

        /** 스티커 투명도 범위 — 25% ~ 100% (운행 중 콜 화면을 덜 가리게) */
        const val FLOAT_ALPHA_MIN = 0.25f
        const val FLOAT_ALPHA_MAX = 1.0f

        private fun stickerXKey(key: String, landscape: Boolean = false) =
            "float_sticker_x_$key" + if (landscape) STICKER_LANDSCAPE_SUFFIX else ""
        private fun stickerYKey(key: String, landscape: Boolean = false) =
            "float_sticker_y_$key" + if (landscape) STICKER_LANDSCAPE_SUFFIX else ""

        @Volatile private var instance: AppSettings? = null
        @Volatile private var instanceContext: Context? = null

        /**
         * 앱 전체가 쓰는 설정 — 앱 컨텍스트에 묶어 둔다.
         * 컨텍스트가 바뀌면(백업 복원·테스트) 새로 만들어 예전 저장값을 붙들고 있지 않게 한다.
         */
        fun get(context: Context): AppSettings {
            val app = context.applicationContext
            instance?.let { if (instanceContext === app) return it }
            synchronized(this) {
                instance?.let { if (instanceContext === app) return it }
                return AppSettings(context).also {
                    instance = it
                    instanceContext = app
                }
            }
        }
    }

    /** 영업일이 바뀌는 시각(0~23). 기본 낮 12시 → 새벽 2시 콜도 전날 영업일로 잡힌다. */
    var cutoffHour: Int
        get() = prefs.getInt(KEY_CUTOFF, 12).coerceIn(0, 23)
        set(value) = prefs.edit().putInt(KEY_CUTOFF, value.coerceIn(0, 23)).apply()

    /** 하루 목표 순수익 */
    var dailyGoal: Int
        get() = prefs.getInt(KEY_GOAL, 150_000)
        set(value) = prefs.edit().putInt(KEY_GOAL, value.coerceAtLeast(0)).apply()

    /** 대리 건당 보험료 기본값 */
    var insuranceDaeri: Int
        get() = prefs.getInt(KEY_INS_DAERI, 1_500)
        set(value) = prefs.edit().putInt(KEY_INS_DAERI, value.coerceAtLeast(0)).apply()

    /** 탁송 건당 보험료 기본값 */
    var insuranceTaksong: Int
        get() = prefs.getInt(KEY_INS_TAKSONG, 2_500)
        set(value) = prefs.edit().putInt(KEY_INS_TAKSONG, value.coerceAtLeast(0)).apply()

    /** 고용·산재보험료율(%) — 매출 기준 */
    var employmentInsurancePercent: Double
        get() = prefs.getFloat(KEY_EMP_PCT, 0f).toDouble()
        set(value) = prefs.edit().putFloat(KEY_EMP_PCT, value.coerceIn(0.0, 20.0).toFloat()).apply()

    var themeMode: Int
        get() = prefs.getInt(KEY_THEME, THEME_DARK)
        set(value) = prefs.edit().putInt(KEY_THEME, value).apply()

    /** 마지막으로 쓴 플랫폼 — 입력 화면에서 기본 선택 */
    /** 접근성 권한 첫 실행 안내를 이미 보여 줬는지 (v1.1.0 — Pro 기능 병합 때 한 번) */
    var accessibilityGuideShown: Boolean
        get() = prefs.getBoolean(KEY_ACCESSIBILITY_GUIDE, false)
        set(value) = prefs.edit().putBoolean(KEY_ACCESSIBILITY_GUIDE, value).apply()

    /** Google Play 인앱 리뷰를 이미 물어봤는지 — 저장 3건째 한 번만 묻는다 (v1.0.34) */
    var reviewAsked: Boolean
        get() = prefs.getBoolean(KEY_REVIEW_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_REVIEW_ASKED, value).apply()

    /**
     * 마지막으로 돌린 지명→좌표 규칙 버전 ([com.youngsu.daeriledger.report.ReportPlaceResolver.GEOCODE_CACHE_VERSION]).
     * 앱을 덮어 설치해 이 값이 달라지면 남아 있던 동선 리포트 캐시를 한 번 비운다 (v1.1.37).
     */
    var geocodeCacheVersion: Int
        get() = prefs.getInt(KEY_GEOCODE_CACHE_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_GEOCODE_CACHE_VERSION, value).apply()

    var lastPlatformId: String
        get() = prefs.getString(KEY_LAST_PLATFORM, "kakao") ?: "kakao"
        set(value) = prefs.edit().putString(KEY_LAST_PLATFORM, value).apply()

    var lastServiceType: String
        get() = prefs.getString(KEY_LAST_SERVICE, ServiceType.DAERI.id) ?: ServiceType.DAERI.id
        set(value) = prefs.edit().putString(KEY_LAST_SERVICE, value).apply()

    /**
     * 팁·경유비 수수료율(%). 플랫폼과 상관없이 받은 팁을 이 율로 역산한다.
     * 기본 20% — 0% 로 두면 팁에는 수수료를 떼지 않는다.
     */
    var tipFeePercent: Double
        get() = prefs.getFloat(KEY_TIP_PCT, 20f).toDouble()
        set(value) = prefs.edit().putFloat(KEY_TIP_PCT, value.coerceIn(0.0, 60.0).toFloat()).apply()

    fun platformFeePercent(platformId: String): Double {
        val def = Platforms.byId(platformId)
        return prefs.getFloat("fee_pct_$platformId", def.defaultFeePercent.toFloat()).toDouble()
    }

    fun setPlatformFeePercent(platformId: String, percent: Double) =
        prefs.edit().putFloat("fee_pct_$platformId", percent.coerceIn(0.0, 60.0).toFloat()).apply()

    /** true = 이 플랫폼은 이미 수수료가 차감된 금액이 보이는 곳 → 입력값이 실수령액, 총매출은 역산 */
    fun platformNetShown(platformId: String): Boolean {
        val def = Platforms.byId(platformId)
        return prefs.getBoolean("fee_net_$platformId", def.defaultNetShown)
    }

    fun setPlatformNetShown(platformId: String, netShown: Boolean) =
        prefs.edit().putBoolean("fee_net_$platformId", netShown).apply()

    fun insuranceFor(service: ServiceType): Int =
        if (service == ServiceType.DAERI) insuranceDaeri else insuranceTaksong

    /**
     * `설정 → 사용할 프로그램 선택` 에서 체크한 프로그램 (v1.0.32).
     *
     * 체크한 프로그램만 설정의 수수료 목록과 운행 기록 화면의 플랫폼 칩에 보인다.
     * 저장값이 없는 기기는 처음부터 있던 7종(`카카오T`·`티맵`·`핸들`·`로지`·`콜마너`·`아이콘`·`개인콜`)이
     * 체크된 상태로 시작하고, 새로 넣은 7종(`대구사랑`~`별대리`)은 미체크다.
     * 체크를 꺼도 과거 운행 기록·통계·달력 집계는 그대로 남는다 — 보이는 곳만 달라진다.
     */
    var enabledPlatformIds: Set<String>
        get() = Platforms.normalizeEnabled(prefs.getStringSet(KEY_ENABLED_PLATFORMS, null))
        set(value) = prefs.edit()
            .putStringSet(
                KEY_ENABLED_PLATFORMS,
                HashSet(Platforms.normalizeEnabled(value))
            )
            .apply()

    /** 이 프로그램을 체크했는지 — 운행 기록 칩·설정 목록이 이 값으로 걸러진다 */
    fun isPlatformEnabled(platformId: String): Boolean = platformId in enabledPlatformIds

    /**
     * 이 플랫폼에 적용하는 수수료율(%).
     * 총매출 모드에서는 총매출 × 율, 차감 후 금액 모드에서는 총매출 = 입력값 ÷ (1 − 율) 로 쓴다.
     */
    fun effectiveFeePercent(platformId: String): Double = platformFeePercent(platformId)

    /**
     * `떴던 콜`·`잡은 콜` 카드와 알림에 보여 줄 금액 (v1.0.67).
     *
     * 콜 앱에 수수료 차감 후 금액이 찍히는 플랫폼(카카오T 후불·티맵·핸들)은 보여 줄 때만 `÷ (1 − 수수료율)`
     * 로 원금을 되돌린다 — 저장값([com.youngsu.daeriledger.data.SeenCall.amount])은 화면 그대로 두어
     * 장부 등록 때 한 번만 역산된다(이중 역산 없음). 규칙은 [com.youngsu.daeriledger.data.CallAmounts].
     */
    fun shownCallAmount(call: SeenCall): Int =
        CallAmounts.shown(
            call = call,
            feePercent = effectiveFeePercent(call.programId),
            netShown = platformNetShown(call.programId)
        )

    /** 1.0.1 총매출 역산 도입 때 기존 기록을 한 번만 고쳤는지 */
    var netGrossMigrationDone: Boolean
        get() = prefs.getBoolean("migrated_net_gross_v2", false)
        set(value) = prefs.edit().putBoolean("migrated_net_gross_v2", value).apply()

    /**
     * 콜밭 화면에서 숨긴 콜밭 id — 현장에 가 보니 없어진 곳을 길게 눌러 숨기면 여기에 남는다.
     * 되돌리기로 언제든 싹 비울 수 있다.
     */
    var hiddenSpotIds: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN_SPOTS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_HIDDEN_SPOTS, HashSet(value)).apply()

    /**
     * 운영자(관리자) 모드 — 설정 화면 맨 아래 버전을 5번 누르고 암호를 맞히면 켜진다(v1.0.23).
     *
     * 켜져 있으면 `+ 콜밭 추가` 로 올린 콜밭이 3명 대기 없이 모든 기사님 앱에 바로 공개되고,
     * 콜밭 카드를 길게 눌러 `전체에서 바로 삭제` 를 할 수 있다. 다시 5번 누르거나 설정의
     * `운영자 모드` 줄에서 끕니다. 암호(`BuildConfig.ADMIN_PASS`)는 local.properties 에만 있다.
     */
    var isAdminMode: Boolean
        get() = prefs.getBoolean(KEY_ADMIN_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_ADMIN_MODE, value).apply()

    /**
     * **운행 기록 저장 시 현재 위치를 익명 콜밭 통계에 보태는 토글 (v1.0.26)** — 기본 켜짐.
     *
     * 켜져 있으면 새 운행을 저장할 때 현재 GPS 좌표·출발지 요약명·운행 시간대만 공용 집계로 보낸다.
     * 도착지·요금·플랫폼·메모는 보내지 않는다. 위치 권한이 없으면 아무것도 보내지 않는다.
     * **v1.0.53** — 콜 자동 집계도 이 스위치를 따르되 **잡은 콜만** 보낸다 (`떴던 콜` 은 폰 안에만).
     */
    var shareRideStats: Boolean
        get() = prefs.getBoolean(KEY_SHARE_RIDE_STATS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHARE_RIDE_STATS, value).apply()

    // ================================================== 자동 콜카드 · 떴던 콜 (Pro)

    /**
     * 접근성 서비스로 콜 앱 화면을 읽는 기능 자체의 스위치 (기본 켜짐).
     * 꺼 두면 서비스가 켜져 있어도 아무것도 저장하지 않는다 — 잠깐 쉬고 싶을 때.
     */
    var callCaptureEnabled: Boolean
        get() = prefs.getBoolean(KEY_CALL_CAPTURE, true)
        set(value) = prefs.edit().putBoolean(KEY_CALL_CAPTURE, value).apply()

    /** 화면에 떴던 콜을 `떴던 콜` 목록에 기록할지 (기본 켜짐) */
    var seenCallsEnabled: Boolean
        get() = prefs.getBoolean(KEY_SEEN_CALLS, true)
        set(value) = prefs.edit().putBoolean(KEY_SEEN_CALLS, value).apply()

    /**
     * 배차·운행 완료 화면을 읽으면 오늘 운행 기록에 **자동으로 넣을지** (기본 꺼짐).
     * 꺼져 있으면 떴던 콜 목록에만 쌓이고, 목록에서 한 번 눌러 기록으로 넣는다.
     */
    var autoEntryEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_ENTRY, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_ENTRY, value).apply()

    /**
     * **v1.0.38 — `배차되면 자동 입력` 을 한 번 강제로 끈다.**
     *
     * 사용자: "이게 또 등록이 알아서 됐네. 그냥 잡은 콜에만 떠주면 등록을 할지 말지는 내가 결정하는 거야".
     * 실기기에는 예전에 켜 둔 `auto_entry_enabled = true` 가 남아 있었고, 로지 오더 목록이 콜로 잘못
     * 읽혀 `오늘 운행 1건` 이 저절로 생겼다. 기본값을 꺼 두는 것만으로는 이미 켜진 폰이 바뀌지 않으므로,
     * **한 번만** 강제로 꺼서 `잡은 콜` 목록에만 올라가게 한다. 사용자가 설정에서 다시 켜면 그때부터 동작한다.
     */
    fun turnOffAutoEntryOnce() {
        if (prefs.getBoolean(KEY_AUTO_ENTRY_RESET, false)) return
        prefs.edit()
            .putBoolean(KEY_AUTO_ENTRY, false)
            .putBoolean(KEY_AUTO_ENTRY_RESET, true)
            .apply()
    }

    /**
     * **예전 설정값 (v1.0.43 이전)** — `콜 감지 앱 고르기` 에서 직접 [추가] 한 앱.
     *
     * v1.0.44 부터 감시 판정([isWatchedApp])은 이 목록을 **보지 않는다**. 대리 앱은 이름·패키지로
     * 모두 자동 감지하기 때문이다. 이 값은 업데이트 직후 예전 스티커 목록을 한 번 옮길 때만
     * ([legacyWatchedForSticker]) 읽는다.
     */
    val addedCallApps: Set<String>
        get() = prefs.getStringSet(KEY_WATCHED_APPS, emptySet())?.toSet() ?: emptySet()

    /** **예전 설정값 (v1.0.43 이전)** — `콜 감지 앱 고르기` 에서 [제거] 한 앱. 감시 판정에는 쓰지 않는다 */
    val excludedCallApps: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED_APPS, emptySet())?.toSet() ?: emptySet()

    /**
     * v1.0.43 이전 방식의 감시 판정 — 예전 스티커 목록을 새 키로 넘겨받을 때만 쓴다.
     * 그때는 스티커 목록이 곧 `콜 감지 앱 고르기` 목록(추가·제외 포함)이었다.
     */
    fun legacyWatchedForSticker(packageName: String?, appLabel: String? = null): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg in excludedCallApps) return false
        if (pkg in addedCallApps) return true
        // 핸들포유처럼 콜 감지에서는 뺐지만 스티커로는 쓰는 앱 — 업데이트로 스티커가 사라지지 않게 (v1.0.45)
        if (com.youngsu.daeriledger.auto.CallPrograms.isStickerOnlyApp(pkg, appLabel)) return true
        return com.youngsu.daeriledger.auto.CallPrograms.looksLikeCallApp(pkg, appLabel) ||
            com.youngsu.daeriledger.auto.CallPrograms.known(pkg) != null
    }

    /**
     * 앱을 가리지 않고 모든 앱의 화면을 읽는 옛 스위치 — **v1.0.34 부터 쓰지 않는다**.
     * 값은 예전 기기에서 남아 있을 수 있어 읽기/쓰기만 열어 두고, 감시 판정(`isWatchedApp`)에서는
     * **보지 않는다**. 실수로 켜지면 홈·카톡·문자 알림까지 콜로 잡혔기 때문이다.
     */
    var watchAllCallApps: Boolean
        get() = prefs.getBoolean(KEY_WATCH_ALL, false)
        set(value) = prefs.edit().putBoolean(KEY_WATCH_ALL, value).apply()

    /**
     * v1.0.34 — `모든 앱에서 인식` 이 켜져 있던 기기의 저장값도 **한 번** 꺼 둔다.
     * `isWatchedApp` 은 이미 이 값을 무시하지만, 설정 파일에 남은 켜짐 표시를 지워
     * 예전 버전으로 되돌렸을 때 다시 켜지지 않게 한다.
     */
    fun turnOffWatchAllOnce() {
        if (prefs.getBoolean(KEY_WATCH_ALL_RESET, false)) return
        prefs.edit()
            .putBoolean(KEY_WATCH_ALL, false)
            .putBoolean(KEY_WATCH_ALL_RESET, true)
            .apply()
    }

    /**
     * 이 앱의 콜 화면을 읽을지 — **v1.0.44 부터 사용자 선택 목록 없이 자동 감지한다.**
     *
     * `배차되면 자동 입력` 이 켜져 있든 꺼져 있든(감지는 `떴던 콜` 목록에도 쓰인다) 판정은 같다.
     * 통과하는 길은 하나뿐이다 — 이름·패키지가 대리 앱처럼 보이거나([looksLikeCallApp])
     * 기본 목록에 있는 앱([CallPrograms.known]).
     *
     * 예전 `콜 감지 앱 고르기` 의 저장값(`watched_call_apps`·`excluded_call_apps`)은 **보지 않는다**:
     * 목록에서 [제거] 해 둔 앱도 다시 읽고, 일반 내비를 [추가] 해 두었어도 읽지 않는다.
     *
     * 이 판정은 **콜 감지에만** 쓴다. 스티커는 [isStickerApp] 이 따로 본다 (v1.0.43).
     *
     * 반대로 **절대 읽지 않는** 것:
     * - 대리장부 자신·가족 앱(`com.youngsu.*`) — 원본 `대리장부` 매출이 콜로 잡히던 문제
     * - 홈(런처)·시스템 UI·설정·메신저·브라우저·일반 내비 — 문자·카톡 알림 미리보기가 콜로 잡히던 문제
     * - `watchAllCallApps` — v1.0.33 에서 이 스위치를 켜 둔 기기의 저장값이 그대로 남아
     *   시스템 UI 문자까지 읽히던 문제 때문에 **분기 자체를 없앴다**. 저장값이 살아 있어도 무시한다.
     */
    fun isWatchedApp(packageName: String?, appLabel: String? = null): Boolean {
        if (packageName.isNullOrBlank()) return false
        if (com.youngsu.daeriledger.auto.CallPrograms.isOwnApp(packageName)) return false
        if (com.youngsu.daeriledger.auto.CallPrograms.isBlockedApp(packageName)) return false
        // 핸들포유 — FLAG_SECURE 로 콜 글자를 안 내줘 읽을 것이 없다 (2026-12-02 사용자 지시, v1.0.45)
        if (com.youngsu.daeriledger.auto.CallPrograms.isNoCaptureApp(packageName, appLabel)) return false
        return com.youngsu.daeriledger.auto.CallPrograms.looksLikeCallApp(packageName, appLabel) ||
            com.youngsu.daeriledger.auto.CallPrograms.known(packageName) != null
    }

    // ============================================ 어플 스티커에 띄울 앱 (v1.0.43)

    /**
     * **스티커로 띄울 앱 목록** — 콜 감지 목록(`addedCallApps`·`excludedCallApps`)과 **완전히 다른 키**다.
     *
     * 사용자: 콜 감지와 상관없이 내비·음악·카톡 같은 앱도 스티커로 띄우고 싶다. 예전에는 `앱 고르기` 한 곳이
     * 콜 감지(`isWatchedApp`)와 스티커(`FloatingIconService`)에 같이 묶여 있어서, 일반 앱을 스티커에 넣으면
     * 콜 감지 대상이 되고 콜 감지를 빼면 스티커에서도 사라졌다. 이제 스티커는 이 목록만 본다 (v1.0.43).
     *
     * 값을 쓰면 [stickerAppsMigrated] 도 함께 켜진다 — 이때부터 콜 감지 목록은 스티커에 영향을 주지 않는다.
     */
    var stickerApps: Set<String>
        get() = prefs.getStringSet(KEY_STICKER_APPS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit()
            .putStringSet(KEY_STICKER_APPS, HashSet(value))
            .putBoolean(KEY_STICKER_APPS_READY, true)
            .apply()

    /**
     * 스티커 목록을 새 키로 옮겼는지.
     * false 면(업데이트 직후, 스티커 앱 고르기를 아직 열지 않았을 때) 예전 버전처럼 콜 감지 목록을 그대로 쓴다.
     */
    val stickerAppsMigrated: Boolean
        get() = prefs.getBoolean(KEY_STICKER_APPS_READY, false)

    /**
     * v1.0.43 이전 버전의 스티커 목록을 새 키로 **한 번만** 옮긴다.
     * 그때는 스티커 목록이 곧 콜 감지 목록이었으므로, 지금 스티커로 떠 있던 앱들을 그대로 넘겨받는다.
     * 이미 옮겼으면 아무것도 하지 않는다 — 나중에 콜 감지를 바꿔도 스티커 목록은 그대로다.
     */
    fun migrateStickerAppsOnce(legacyStickerApps: Set<String>) {
        if (stickerAppsMigrated) return
        stickerApps = legacyStickerApps
    }

    /**
     * 이 앱을 스티커로 띄울지 — 스티커는 콜 감지와 무관하다 (v1.0.43).
     *
     * - 새 목록으로 옮긴 뒤: `스티커 앱 고르기` 에서 고른 앱만 (`stickerApps`)
     * - 아직 옮기기 전: 예전 `콜 감지 앱 고르기` 목록 그대로 ([legacyWatchedForSticker]) — 업데이트해도 떠 있던 스티커가 사라지지 않게
     *
     * 대리장부 가족 앱(`com.youngsu.*`)은 예전과 같이 스티커로도 띄우지 않는다.
     */
    fun isStickerApp(packageName: String?, appLabel: String? = null): Boolean {
        if (packageName.isNullOrBlank()) return false
        if (com.youngsu.daeriledger.auto.CallPrograms.isOwnApp(packageName)) return false
        if (!stickerAppsMigrated) return legacyWatchedForSticker(packageName, appLabel)
        return packageName in stickerApps
    }

    /** 미니 아이콘 자리를 고정할지 — 켜면 끌어도 움직이지 않는다 (실수 방지) */
    var floatIconLocked: Boolean
        get() = prefs.getBoolean(KEY_FLOAT_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_FLOAT_LOCK, value).apply()

    /** 마지막으로 `떴던 콜` 목록을 연 시각 — 이 뒤에 잡힌 콜이 배지 숫자가 된다 */
    var seenCallsSeenAt: Long
        get() = prefs.getLong(KEY_SEEN_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_SEEN_AT, value).apply()

    // ============================================ 운행 중 / 퇴근 정지 (v1.1.25)

    /**
     * **`퇴근 (정지)` 상태인지** (v1.1.25) — true 면 접근성 서비스가 창 트리를 **전혀 읽지 않는다**.
     *
     * 사용자 요청(2026-12-18): 홈 상단 `운행 중 / 퇴근 (정지)` 스위치로 퇴근할 때 자동 콜 감지와
     * 어플 스티커를 한 번에 멈춘다. 앱을 켜 둔 채 다른 앱에 잠깐 갔다 오는 것(`onResume`)으로는
     * 풀리지 않고, **앱을 새로 실행**했을 때만 `운행 중` 으로 돌아간다 ([com.youngsu.daeriledger.ui.WorkPause]).
     */
    var workPaused: Boolean
        get() = prefs.getBoolean(KEY_WORK_PAUSED, false)
        set(value) = prefs.edit().putBoolean(KEY_WORK_PAUSED, value).apply()

    /**
     * **퇴근으로 멈출 때 어플 스티커가 켜져 있었는지** (v1.1.25).
     *
     * `운행 중` 으로 돌아올 때 이 값이 true 인 사람만 스티커를 다시 켠다 —
     * 원래 스티커를 안 쓰던 사람은 `운행 중` 을 눌러도 스티커가 켜지지 않는다.
     */
    var stickerWasOnBeforePause: Boolean
        get() = prefs.getBoolean(KEY_STICKER_WAS_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_STICKER_WAS_ON, value).apply()

    // ============================================ 미니 플로팅 아이콘 (다른 앱 위에 표시)

    /** 미니 아이콘을 띄울지 — 켜면 다른 앱 위에 작게 떠 있는다. **신규 기기는 기본 꺼짐** */
    var floatIconEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOAT_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_FLOAT_ON, value).apply()

    /**
     * **어플 스티커를 처음 켜는 안내를 마쳤는지** (v1.1.1).
     *
     * false 면 `오늘` 탭 칩이나 설정에서 스티커를 처음 켜는 순간
     * `스티커 앱 고르기` 화면을 한 번 띄워, 원하는 콜 앱만 골라 체크한 뒤 켜진다
     * ([com.youngsu.daeriledger.ui.StickerSetup]). 안내를 띄우는 즉시 true 로 남겨
     * 두 번 다시 가로막지 않는다 — 이후에는 설정 → 어플 스티커 → 스티커 앱 고르기에서 고친다.
     */
    var stickerOnboardingDone: Boolean
        get() = prefs.getBoolean(KEY_STICKER_ONBOARDED, false)
        set(value) = prefs.edit().putBoolean(KEY_STICKER_ONBOARDED, value).apply()

    /**
     * 이미 스티커를 켜 쓰고 있던 기기(업데이트)는 안내를 다시 받지 않는다.
     * 앱이 시작될 때 한 번 불러, 새로 생긴 안내 플래그가 비어 있어도 이미 고른 목록을 그대로 쓴다.
     */
    fun markStickerOnboardingDoneForExistingUser() {
        if (floatIconEnabled && !stickerOnboardingDone) stickerOnboardingDone = true
    }

    /**
     * 스티커 지름(dp) — 기본 40dp. 32~68dp 사이를 슬라이더로 정한다 (v1.0.35).
     * 앱 스티커는 이 값의 86% 크기로 함께 커지고 작아진다.
     */
    var floatIconSizeDp: Int
        get() = prefs.getInt(KEY_FLOAT_SIZE, 40).coerceIn(FLOAT_SIZE_MIN, FLOAT_SIZE_MAX)
        set(value) = prefs.edit().putInt(KEY_FLOAT_SIZE, value.coerceIn(FLOAT_SIZE_MIN, FLOAT_SIZE_MAX)).apply()

    /**
     * 스티커 투명도 — 0.25(25%) ~ 1.0(100%). 기본 100%.
     * 운행 중 콜 카드의 요금·버튼을 덜 가리고 싶을 때 낮춘다.
     */
    var floatIconAlpha: Float
        get() = prefs.getFloat(KEY_FLOAT_ALPHA, FLOAT_ALPHA_MAX)
            .coerceIn(FLOAT_ALPHA_MIN, FLOAT_ALPHA_MAX)
        set(value) = prefs.edit()
            .putFloat(KEY_FLOAT_ALPHA, value.coerceIn(FLOAT_ALPHA_MIN, FLOAT_ALPHA_MAX))
            .apply()

    /** 대리장부 Pro 스티커를 마지막으로 두고 간 자리 — 앱을 다시 켜도 그 자리에 뜬다 */
    var floatIconX: Int
        get() = prefs.getInt(KEY_FLOAT_X, -1)
        set(value) = prefs.edit().putInt(KEY_FLOAT_X, value).apply()

    var floatIconY: Int
        get() = prefs.getInt(KEY_FLOAT_Y, -1)
        set(value) = prefs.edit().putInt(KEY_FLOAT_Y, value).apply()

    /**
     * **낱개 스티커 하나의 자리** — 키는 `pro`(대리장부) 또는 그 앱의 패키지 이름 (v1.0.35).
     *
     * 스티커마다 창이 따로 떠 있어 하나씩 끌어 옮길 수 있고, 옮긴 자리를 여기에 남겨
     * 앱을 껐다 켜거나 목록을 바꿔도 원래 있던 자리에 다시 뜬다. 저장값이 없으면 null.
     *
     * **v1.0.37 — 세로·가로 자리를 따로 저장한다.** `landscape = true` 면 가로 화면에서 둔 자리.
     * 예전에는 한 칸에 덮어써서 가로로 돌렸다 오면 세로 화면 자리가 뭉개졌다.
     */
    fun floatStickerPosition(key: String, landscape: Boolean = false): Pair<Int, Int>? {
        // 대리장부 스티커는 예전에 저장해 둔 자리(float_icon_x·y)를 그대로 쓴다
        if (key == FLOAT_KEY_PRO) {
            val x = prefs.getInt(if (landscape) KEY_FLOAT_X_LAND else KEY_FLOAT_X, -1)
            val y = prefs.getInt(if (landscape) KEY_FLOAT_Y_LAND else KEY_FLOAT_Y, -1)
            return if (x >= 0 && y >= 0) x to y else null
        }
        val x = prefs.getInt(stickerXKey(key, landscape), -1)
        val y = prefs.getInt(stickerYKey(key, landscape), -1)
        return if (x >= 0 && y >= 0) x to y else null
    }

    /** 스티커 자리를 저장한다 — [landscape] 로 세로/가로 칸을 고른다 (v1.0.37) */
    fun setFloatStickerPosition(key: String, x: Int, y: Int, landscape: Boolean = false) {
        if (key == FLOAT_KEY_PRO) {
            prefs.edit()
                .putInt(if (landscape) KEY_FLOAT_X_LAND else KEY_FLOAT_X, x)
                .putInt(if (landscape) KEY_FLOAT_Y_LAND else KEY_FLOAT_Y, y)
                .apply()
            return
        }
        prefs.edit()
            .putInt(stickerXKey(key, landscape), x)
            .putInt(stickerYKey(key, landscape), y)
            .apply()
    }

    /** 앱 스티커의 키 — 패키지 이름 */
    fun floatStickerKey(packageName: String): String = packageName

    /** 스티커 자리를 모두(세로·가로) 지워 처음 배치로 되돌린다 — 설정의 `스티커 줄 맞추기` (v1.0.37) */
    fun clearFloatStickerPositions() {
        val edit = prefs.edit()
            .remove(KEY_FLOAT_X).remove(KEY_FLOAT_Y)
            .remove(KEY_FLOAT_X_LAND).remove(KEY_FLOAT_Y_LAND)
        prefs.all.keys
            .filter { it.startsWith("float_sticker_x_") || it.startsWith("float_sticker_y_") }
            .forEach { edit.remove(it) }
        edit.apply()
    }

    /** 마지막으로 익명 GPS 집계를 **시도**한 시각 — 몰아 올리기(연속 입력) 판정에 쓴다 */
    var spotPingLastAttemptAt: Long
        get() = prefs.getLong(KEY_PING_ATTEMPT, 0L)
        set(value) = prefs.edit().putLong(KEY_PING_ATTEMPT, value).apply()

    /** 마지막으로 익명 GPS 집계를 **보낸** 자리 — 같은 자리 반복 입력 판정에 쓴다 */
    var spotPingLastPing: com.youngsu.daeriledger.data.RideSpotGate.LastPing?
        get() {
            val at = prefs.getLong(KEY_PING_AT, 0L)
            if (at <= 0L) return null
            return com.youngsu.daeriledger.data.RideSpotGate.LastPing(
                at = at,
                lat = prefs.getFloat(KEY_PING_LAT, 0f).toDouble(),
                lng = prefs.getFloat(KEY_PING_LNG, 0f).toDouble()
            )
        }
        set(value) = prefs.edit().apply {
            putLong(KEY_PING_AT, value?.at ?: 0L)
            putFloat(KEY_PING_LAT, (value?.lat ?: 0.0).toFloat())
            putFloat(KEY_PING_LNG, (value?.lng ?: 0.0).toFloat())
        }.apply()
}
