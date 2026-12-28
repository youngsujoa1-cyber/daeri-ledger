package com.youngsu.daeriledger.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Build

/**
 * **마지막 알려진 위치**만 읽는다 (v1.1.1) — 자동 콜카드가 배차·완료 순간의 자리를 장부에 남길 때 쓴다.
 *
 * - **추가 권한 요청 없음**: 이미 허용된 위치 권한이 없으면 아무것도 하지 않는다
 * - **배터리 부담 없음**: `requestLocationUpdates`·`getCurrentLocation` 을 쓰지 않고
 *   기기가 이미 들고 있는 마지막 좌표(`getLastKnownLocation`)만 읽는다
 * - 자주 부르지 않도록 결과를 [CACHE_MS] 동안 재사용한다 (콜 화면은 초 단위로 여러 번 읽힌다)
 *
 * **v1.1.19 — `떴던 콜` 거리의 기준점.** 오더 목록의 콜마다 "그 순간 내가 있던 자리"를 남겨야 해서
 * 화면을 읽을 때마다 이 함수를 부른다. 그래서 **좌표를 못 얻은 경우도 잠깐 기억**한다 —
 * 권한이 없거나 fix 가 없을 때 매번 위치 제공자 네 곳을 다시 묻지 않게 ([MISS_CACHE_MS]).
 *
 * 권한·위치가 없으면 `null` — 그래도 리포트는 지명 지오코딩으로 계속 동작한다.
 *
 * **v1.1.51 — GPS 우선.** 장부에 남는 출발지·도착지 GPS 는 **최근 5분 안**의 위치만 쓴다
 * ([MAX_AGE_MS]). 몇 시간 전 집에서 잡힌 위치를 `운행 완료` 위치로 저장하면 지도가 집으로 찍히기 때문이다.
 * 정확도도 [MAX_ACCURACY_M] 200m 안만 쓴다 — 네트워크 위치(1~3km 오차)가 찍히면 다른 동네로 그려진다.
 * 지하주차장 등으로 방금 측정한 fix 가 없어도 5분 안의 마지막 위치가 있으면 그것을 쓴다.
 */
object LastKnownGps {

    /** 이 시간 안에 읽은 좌표는 그대로 쓴다 (밀리초) — 2분 */
    private const val CACHE_MS = 2 * 60_000L

    /** 장부·리포트에 남길 GPS 로 믿는 위치의 최대 나이 (밀리초) — 5분 (v1.1.51) */
    const val MAX_AGE_MS = 5 * 60_000L

    /** 장부·리포트에 남길 GPS 로 믿는 최대 오차 (m) — 200m (v1.1.51) */
    const val MAX_ACCURACY_M = 200f

    /**
     * **좌표를 못 얻었을 때** 이 시간 동안은 다시 묻지 않는다 (밀리초) — 15초 (v1.1.19).
     * 오더 목록을 넘기는 동안 0.25초마다 위치 제공자를 훑지 않게 한다. 그 사이 fix 가 생기면
     * 최대 15초 뒤에 잡힌다 — 콜 하나의 거리 표시가 늦어질 뿐 기록은 그대로다.
     */
    private const val MISS_CACHE_MS = 15_000L

    private data class Fix(val lat: Double, val lng: Double, val at: Long, val fixTime: Long = at)

    @Volatile
    private var cached: Fix? = null

    /** 마지막으로 "없음"을 확인한 시각 — 이 뒤 [MISS_CACHE_MS] 동안은 다시 묻지 않는다 */
    @Volatile
    private var missedAt = 0L

    /**
     * 단위 테스트가 좌표를 흉내 낼 때 쓴다 (`null` 이면 실제 기기 위치를 읽는다).
     * [com.youngsu.daeriledger.auto.AutoPermissions.accessibilityOverrideForTest] 와 같은 방식이다.
     */
    @Volatile
    var overrideForTest: Pair<Double, Double>? = null

    /** 마지막으로 읽은 위치 — 좌표가 없거나 권한이 없으면 null */
    @SuppressLint("MissingPermission")  // 바로 위에서 LocationHelper.hasPermission 으로 확인한다
    fun read(context: Context): Pair<Double, Double>? {
        overrideForTest?.let { return it }
        val now = System.currentTimeMillis()
        cached?.let { fix ->
            if (now - fix.at <= CACHE_MS && now - fix.fixTime <= MAX_AGE_MS) return fix.lat to fix.lng
        }
        // 방금 확인했는데 좌표가 없었다 — 위치 제공자를 다시 훑지 않는다 (v1.1.19)
        if (missedAt > 0L && now - missedAt <= MISS_CACHE_MS) return null
        if (!LocationHelper.hasPermission(context)) {
            missedAt = now
            return null
        }
        val manager = runCatching {
            context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        }.getOrNull() ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: android.location.Location? = null
        providers.distinct().forEach { provider ->
            val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
                ?: return@forEach
            // v1.1.51 — 오래됐거나 부정확한 위치는 버린다 (오프라인·권한 꺼짐이면 null → 주소 매칭으로 폴백)
            if (!isUsable(location, now)) return@forEach
            val prev = best
            if (prev == null || location.time > prev.time ||
                (location.time == prev.time && accuracyOf(location) < accuracyOf(prev))
            ) best = location
        }
        val found = best ?: run {
            missedAt = now
            return null
        }
        cached = Fix(found.latitude, found.longitude, now, found.time)
        missedAt = 0L
        return found.latitude to found.longitude
    }

    /** 저장 GPS 로 쓸 만한 마지막 위치인지 — 최근 [MAX_AGE_MS] 5분 안이고 정확도 [MAX_ACCURACY_M] 200m 안 (v1.1.51) */
    private fun isUsable(location: android.location.Location, now: Long): Boolean {
        if (!LocationPolicy.isFresh(location.time, now, MAX_AGE_MS)) return false
        val accuracy = location.accuracy
        return !(accuracy > MAX_ACCURACY_M)   // NaN·모름(0 이하)도 받는다
    }

    private fun accuracyOf(location: android.location.Location): Float {
        val accuracy = location.accuracy
        return if (accuracy.isNaN() || accuracy <= 0f) MAX_ACCURACY_M else accuracy
    }

    /** 테스트·백업 복원 뒤 캐시를 비운다 */
    fun clear() {
        cached = null
        missedAt = 0L
    }
}
