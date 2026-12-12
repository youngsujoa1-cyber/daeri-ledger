package com.youngsu.daeriledger.report

import android.content.Context
import com.youngsu.daeriledger.data.CallSpots
import com.youngsu.daeriledger.data.MySpot
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.SpotLocator

/**
 * 콜에 적힌 지명(`사우동`, `정자동먹자골목`)을 지도 좌표로 바꾼다.
 *
 * **추가 비용이 드는 지도·지오코딩 API 는 쓰지 않는다.** 앱이 이미 들고 있는 것만 쓴다:
 *  1. 내가 저장한 콜밭(`my_spots`, 좌표 포함)
 *  2. 앱에 내장된 콜밭 목록 1,500곳 (`callspots.tsv`)
 *  3. 그래도 없으면 기기 `Geocoder` (앱 개발자에게 과금되지 않는 안드로이드 기본 기능)
 *
 * 같은 지명을 여러 콜에서 써도 한 번만 찾도록 결과를 캐시한다. 네트워크(Geocoder)를 타므로
 * **워커 스레드에서만** 부른다. 못 찾으면 null — 엉뚱한 좌표를 찍지 않는다.
 */
class ReportPlaceResolver(
    private val context: Context,
    private val mySpots: List<MySpot>,
    private val geocodeBudgetMillis: Long = 6_000L
) {
    private val cache = HashMap<String, GeoPoint?>()
    private val builtIn by lazy { CallSpots.all(context) }
    private var geocodeSpent = 0L

    fun resolve(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        cache[key]?.let { return it }
        if (cache.containsKey(key)) return null

        val point = fromMySpots(key) ?: fromBuiltIn(key) ?: geocode(key)
        cache[key] = point
        return point
    }

    private fun fromMySpots(name: String): GeoPoint? {
        val exact = mySpots.firstOrNull { it.hasLocation && PlaceNormalizer.samePlace(it.name, name) }
        if (exact?.lat != null && exact.lng != null) return GeoPoint(exact.lat, exact.lng)
        // 내가 저장한 이름이 서로를 담고 있어도 같은 곳으로 본다 (`정자동` ↔ `정자동 먹자골목`)
        val loose = mySpots.firstOrNull { spot ->
            spot.hasLocation && run {
                val a = spot.name.replace(" ", "")
                val b = name.replace(" ", "")
                a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a))
            }
        }
        return if (loose?.lat != null && loose.lng != null) GeoPoint(loose.lat, loose.lng) else null
    }

    private fun fromBuiltIn(name: String): GeoPoint? =
        SpotLocator.fromKnownSpots(builtIn, name)?.let { GeoPoint(it.lat, it.lng) }

    /**
     * 기기 Geocoder — 무료지만 느릴 수 있어 전체 시간을 [geocodeBudgetMillis] 로 묶는다.
     * 시간을 다 쓰면 그 뒤로는 시도하지 않는다(리포트가 지오코딩 때문에 늘어지지 않게).
     */
    private fun geocode(name: String): GeoPoint? {
        if (geocodeSpent >= geocodeBudgetMillis) return null
        val started = System.currentTimeMillis()
        val found = runCatching { SpotLocator.geocode(context, name) }.getOrNull()
        geocodeSpent += System.currentTimeMillis() - started
        return found?.let { GeoPoint(it.first, it.second) }
    }
}
