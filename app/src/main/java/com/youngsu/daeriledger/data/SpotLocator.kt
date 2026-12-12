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
}
