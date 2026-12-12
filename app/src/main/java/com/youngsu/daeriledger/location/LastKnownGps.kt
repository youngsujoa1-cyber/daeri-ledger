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
 * 권한·위치가 없으면 `null` — 그래도 리포트는 지명 지오코딩으로 계속 동작한다.
 */
object LastKnownGps {

    /** 이 시간 안에 읽은 좌표는 그대로 쓴다 (밀리초) — 2분 */
    private const val CACHE_MS = 2 * 60_000L

    private data class Fix(val lat: Double, val lng: Double, val at: Long)

    @Volatile
    private var cached: Fix? = null

    /** 마지막으로 읽은 위치 — 좌표가 없거나 권한이 없으면 null */
    @SuppressLint("MissingPermission")  // 바로 위에서 LocationHelper.hasPermission 으로 확인한다
    fun read(context: Context): Pair<Double, Double>? {
        val now = System.currentTimeMillis()
        cached?.let { fix -> if (now - fix.at <= CACHE_MS) return fix.lat to fix.lng }
        if (!LocationHelper.hasPermission(context)) return null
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
        val found = best ?: return null
        cached = Fix(found.latitude, found.longitude, now)
        return found.latitude to found.longitude
    }

    /** 테스트·백업 복원 뒤 캐시를 비운다 */
    fun clear() {
        cached = null
    }
}
