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
 */
object LastKnownGps {

    /** 이 시간 안에 읽은 좌표는 그대로 쓴다 (밀리초) — 2분 */
    private const val CACHE_MS = 2 * 60_000L

    /**
     * **좌표를 못 얻었을 때** 이 시간 동안은 다시 묻지 않는다 (밀리초) — 15초 (v1.1.19).
     * 오더 목록을 넘기는 동안 0.25초마다 위치 제공자를 훑지 않게 한다. 그 사이 fix 가 생기면
     * 최대 15초 뒤에 잡힌다 — 콜 하나의 거리 표시가 늦어질 뿐 기록은 그대로다.
     */
    private const val MISS_CACHE_MS = 15_000L

    private data class Fix(val lat: Double, val lng: Double, val at: Long)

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
        cached?.let { fix -> if (now - fix.at <= CACHE_MS) return fix.lat to fix.lng }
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
            if (best == null || location.time > best!!.time) best = location
        }
        val found = best ?: run {
            missedAt = now
            return null
        }
        cached = Fix(found.latitude, found.longitude, now)
        missedAt = 0L
        return found.latitude to found.longitude
    }

    /** 테스트·백업 복원 뒤 캐시를 비운다 */
    fun clear() {
        cached = null
        missedAt = 0L
    }
}
