package com.youngsu.daeriledger.data

import android.content.Context
import android.location.Geocoder
import java.util.Locale

/**
 * 출발지 **이름 → 좌표** — 잡은 콜 자동 집계([CallSpotPing])가 쓰는 변환기 (v1.0.51 · v1.0.53 부터는 잡은 콜만).
 *
 * 순서:
 *  1. 앱이 이미 들고 있는 콜밭 목록([CallSpots.all], 1,500곳 남짓)에서 같은 이름의 자리를 찾는다 — 네트워크 없이 바로.
 *     (`정자동` ↔ `정자동먹자골목` 처럼 한쪽이 다른 쪽을 담고 있어도 같은 곳으로 본다)
 *  2. 못 찾으면 기기 `Geocoder` 로 지명을 찾는다 — 네트워크가 필요하고, 실패해도 조용히 null.
 *
 * 이름만으로는 자리를 특정할 수 없으면 **보내지 않는다** — 엉뚱한 좌표로 콜밭 통계를 오염시키지 않는다.
 * [geocode] 는 네트워크를 타므로 반드시 워커 스레드에서 부른다.
 */
object SpotLocator {

    /** 이름 비교용 — 공백을 뺀 글자 */
    private fun norm(text: String?): String = text?.replace(" ", "")?.trim().orEmpty()

    /**
     * 로컬 콜밭 목록에서 같은 이름의 자리를 찾는다.
     *
     * 1) 이름·지역이 **같은 곳**([PlaceNormalizer.samePlace]) → 2) 공백을 뺀 글자가 **서로를 담고 있는 곳**.
     * 둘 다 없으면 null.
     */
    fun fromKnownSpots(spots: List<Hotspot>, name: String): Hotspot? {
        val needle = norm(name)
        if (needle.isEmpty()) return null
        spots.firstOrNull { spot ->
            PlaceNormalizer.samePlace(spot.name, name) || PlaceNormalizer.samePlace(spot.area, name)
        }?.let { return it }
        return spots.firstOrNull { spot ->
            val spotName = norm(spot.name)
            spotName.isNotEmpty() && (spotName.contains(needle) || needle.contains(spotName))
        }
    }

    /** 이름 → 좌표 (위 → 경도). 로컬 목록에서 먼저, 없으면 Geocoder. 못 찾으면 null */
    fun resolve(context: Context, name: String): Pair<Double, Double>? {
        fromKnownSpots(CallSpots.all(context), name)?.let { return it.lat to it.lng }
        return geocode(context, name)
    }

    /** 기기 `Geocoder` 로 지명 찾기 — 실패하면 null (예외는 밖으로 내보내지 않는다) */
    fun geocode(context: Context, name: String): Pair<Double, Double>? {
        if (!Geocoder.isPresent()) return null
        val geocoder = runCatching { Geocoder(context, Locale.KOREA) }.getOrNull() ?: return null
        for (query in listOf(name, "$name 대한민국")) {
            val found = runCatching { geocoder.getFromLocationName(query, 1) }.getOrNull()
            val first = found?.firstOrNull() ?: continue
            return first.latitude to first.longitude
        }
        return null
    }

    /**
     * 후보를 **여러 개** 받는다 (v1.1.1) — `남사` 처럼 동/읍/면 이름만 있으면 전국의 동명이인이
     * 줄줄이 나오기 때문에, 부르는 쪽([com.youngsu.daeriledger.report.ReportPlaceResolver])이
     * 출발지·다음 콜 힌트와 견줘 **맞는 후보**를 고른다.
     */
    fun geocodeCandidates(context: Context, name: String, limit: Int = 5): List<Pair<Double, Double>> {
        if (name.trim().isEmpty() || !Geocoder.isPresent()) return emptyList()
        val geocoder = runCatching { Geocoder(context, Locale.KOREA) }.getOrNull() ?: return emptyList()
        for (query in listOf(name, "$name 대한민국")) {
            val found = runCatching { geocoder.getFromLocationName(query, limit) }.getOrNull()
            if (found.isNullOrEmpty()) continue
            return found.map { it.latitude to it.longitude }
        }
        return emptyList()
    }

    /**
     * 기준점 주변 **바운딩 박스 안만** 찾는다 (v1.1.1) — 1차 검색.
     * ±1.0도면 남북 약 111km·동서 약 88km 라서 같은 시·군의 동/읍/면은 거의 들어온다.
     */
    fun geocodeBox(
        context: Context,
        name: String,
        refLat: Double,
        refLng: Double,
        boxDegrees: Double = 1.0,
        limit: Int = 5
    ): List<Pair<Double, Double>> {
        if (name.trim().isEmpty() || !Geocoder.isPresent()) return emptyList()
        val geocoder = runCatching { Geocoder(context, Locale.KOREA) }.getOrNull() ?: return emptyList()
        val lat1 = (refLat - boxDegrees).coerceIn(-90.0, 90.0)
        val lat2 = (refLat + boxDegrees).coerceIn(-90.0, 90.0)
        val lng1 = (refLng - boxDegrees).coerceIn(-180.0, 180.0)
        val lng2 = (refLng + boxDegrees).coerceIn(-180.0, 180.0)
        val found = runCatching {
            geocoder.getFromLocationName(name, limit, lat1, lng1, lat2, lng2)
        }.getOrNull() ?: return emptyList()
        return found.map { it.latitude to it.longitude }
    }

    /**
     * 좌표의 **시·군 이름** (`용인시`) — 권역을 벗어난 지명을 `용인시 남사` 처럼 다시 찾을 때 쓴다 (v1.1.1).
     * 실패하면 null (그때는 접미사 재검색만 한다).
     */
    fun geocodeRegion(context: Context, lat: Double, lng: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = runCatching { Geocoder(context, Locale.KOREA) }.getOrNull() ?: return null
        val found = runCatching { geocoder.getFromLocation(lat, lng, 1) }.getOrNull()
        val address = found?.firstOrNull() ?: return null
        return listOfNotNull(address.subAdminArea, address.locality, address.adminArea)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
    }
}
