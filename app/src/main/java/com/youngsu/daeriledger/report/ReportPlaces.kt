package com.youngsu.daeriledger.report

import android.content.Context
import com.youngsu.daeriledger.data.CallSpots
import com.youngsu.daeriledger.data.MySpot
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.SpotLocator

/**
 * 콜에 적힌 지명(`사우동`, `정자동먹자골목`)을 지도 좌표로 바꾼다.
 *
 * **추가 비용이 드는 지도·지오코딩 API 는 쓰지 않는다.** 앱이 이미 들고 있는 것만 쓴다:
 *  1. **장부에 저장된 실제 GPS 좌표** — 자동 콜카드가 배차·완료 순간의 마지막 위치로 남긴 값 (v1.1.1).
 *     있으면 지오코딩을 아예 건너뛰고 그 자리에 그린다.
 *  2. 내가 저장한 콜밭(`my_spots`, 좌표 포함)
 *  3. 앱에 내장된 콜밭 목록 1,500곳 (`callspots.tsv`)
 *  4. 그래도 없으면 기기 `Geocoder` (앱 개발자에게 과금되지 않는 안드로이드 기본 기능)
 *
 * ## 동명이인 문제 (사용자 제보, v1.1.1)
 * `역북동 → 남사`(용인 남사읍) 콜의 `남사` 를 Geocoder 로 찾았더니 **경상남도 남사**가 잡혀 지도가
 * 한반도 전체로 축소됐다. `정자동 → 중동` 은 용인 중동이 출발지에 더 가깝다고 부천 중동을 건너뛰었다.
 * 그래서
 *  - 기준점(그 콜의 출발지 · 같은 날 먼저 찾은 좌표들의 중심) 주변 **±1도 박스를 1차로** 찾고,
 *  - 후보를 **최대 5개** 받아 [PlacePick.choose] 로 고른다 —
 *    요금이 크지 않은데 120km 넘게 떨어진 후보는 버리고, **다음 콜 출발지 힌트**에 가까운 후보를 우선하며,
 *    3.5만 원 이상 콜이면 출발지 12km 안쪽 근거리 후보보다 20km 밖 중거리 후보를 먼저 본다.
 *  - 그래도 못 찾으면 `용인시 남사` · `남사읍` 처럼 시·군·접미사를 붙여 한 번 더 찾는다.
 *
 * 같은 지명은 한 번만 찾도록 캐시한다. 네트워크(Geocoder)를 타므로 **워커 스레드에서만** 부른다.
 */
class ReportPlaceResolver(
    private val context: Context,
    private val mySpots: List<MySpot>,
    private val geocodeBudgetMillis: Long = 6_000L
) {
    private val cache = HashMap<String, GeoPoint?>()
    private val builtIn by lazy { CallSpots.all(context) }
    private var geocodeSpent = 0L

    /** 지금까지 찾은 좌표들 — 다음 지명의 기준점(중심)이 된다 */
    private val resolved = ArrayList<PlacePick.Candidate>()

    /** 이름 → 좌표 (캐시 우선) */
    fun resolve(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) return cache[key]
        val point = fromMySpots(key) ?: fromBuiltIn(key) ?: geocodeSmart(key, fareWon = 0, hint = null)
        return remember(key, point)
    }

    /**
     * 장부 기록의 좌표 — **저장된 실제 GPS 를 최우선**으로 쓴다 (v1.1.1).
     * GPS 가 없는 칸(수동 입력·옛 기록)만 지명으로 찾는다.
     */
    fun coordsOf(ride: Ride, slot: DayReportCalc.Slot): GeoPoint? = when (slot) {
        DayReportCalc.Slot.FROM -> ride.fromGps?.let { GeoPoint(it.first, it.second) }
        DayReportCalc.Slot.TO -> ride.toGps?.let { GeoPoint(it.first, it.second) }
        // 경유지는 GPS 를 저장하지 않는다 — 지명으로만 찾는다
        DayReportCalc.Slot.VIA -> null
    }

    /**
     * 하루 기록을 **콜 순서대로 미리 풀어** 캐시에 채운다 (v1.1.1).
     *
     * 출발지를 먼저 모두 찾아 기준점을 잡고, 도착지는 **다음 콜의 출발지**를 힌트로 넘긴다 —
     * `정자동 → 중동` 다음 콜이 부천 `상동`이면 부천 중동을 고르기 위해서다.
     */
    fun prime(rides: List<Ride>, cutoffHour: Int = 12) {
        val ordered = rides.sortedBy { DayReportCalc.shiftMinutes(it.timeMillis, cutoffHour) }
        // 1) 출발지 먼저 — 기준점과 다음 콜 힌트의 뿌리가 된다
        ordered.forEach { ride ->
            if (ride.fromGps == null) resolveFor(ride.fromPlace, ride.gross, hint = null)
        }
        // 2) 도착지·경유 — 다음 콜 출발지를 힌트로
        ordered.forEachIndexed { index, ride ->
            val nextFrom = ordered.getOrNull(index + 1)
                ?.let { next -> cachedPoint(next.fromPlace) ?: next.fromGps?.let { GeoPoint(it.first, it.second) } }
            // 경유지와 도착지가 한 콜에 같이 있으면 **같은 시로 묶이는 짝**을 먼저 본다 (`원시 → 성곡동`)
            if (ride.viaPlace.isNotBlank() && !cache.containsKey(ride.toPlace.trim()) &&
                !cache.containsKey(ride.viaPlace.trim())
            ) {
                val pair = pairFor(ride, nextFrom)
                if (pair != null) {
                    remember(ride.viaPlace.trim(), GeoPoint(pair.first.lat, pair.first.lng))
                    remember(ride.toPlace.trim(), GeoPoint(pair.second.lat, pair.second.lng))
                }
            }
            if (ride.toGps == null) resolveFor(ride.toPlace, ride.gross, nextFrom)
            resolveFor(ride.viaPlace, ride.gross, cachedPoint(ride.toPlace) ?: cachedPoint(ride.fromPlace))
        }
    }

    /** 한 콜의 경유지–도착지가 같은 권역으로 묶이는 짝 — 없으면 null */
    private fun pairFor(ride: Ride, hint: GeoPoint?): Pair<PlacePick.Candidate, PlacePick.Candidate>? {
        if (geocodeSpent >= geocodeBudgetMillis) return null
        val started = System.currentTimeMillis()
        val pair = runCatching {
            val ref = referencePoint() ?: return@runCatching null
            val viaCandidates = candidatesOf(ride.viaPlace)
            val toCandidates = candidatesOf(ride.toPlace)
            PlacePick.choosePair(
                viaCandidates = viaCandidates,
                toCandidates = toCandidates,
                refLat = ref.lat,
                refLng = ref.lng,
                hintLat = hint?.lat,
                hintLng = hint?.lng,
                fareWon = ride.gross
            )
        }.getOrNull()
        geocodeSpent += System.currentTimeMillis() - started
        return pair
    }

    /**
     * 이름의 후보들 — 기준점 박스 + 전국, 행정 접미사가 생략된 지명은 `원시동`·`원시읍`·`원시면` 도 함께.
     * Geocoder 를 여러 번 부르므로 워커 스레드에서만 쓴다.
     */
    private fun candidatesOf(name: String): List<PlacePick.Candidate> {
        val ref = referencePoint()
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(list: List<Pair<Double, Double>>) {
            list.forEach { (lat, lng) ->
                if (PlacePick.plausible(lat, lng)) out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
            }
        }
        PlacePick.nameVariants(name).forEach { variant ->
            if (ref != null) add(SpotLocator.geocodeBox(context, variant, ref.lat, ref.lng, PlacePick.BOX_DEGREES))
            add(SpotLocator.geocodeCandidates(context, variant, 5))
        }
        return out.values.toList()
    }

    private fun resolveFor(name: String?, fareWon: Int, hint: GeoPoint?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) return cache[key]
        val point = fromMySpots(key) ?: fromBuiltIn(key)
            ?: geocodeSmart(key, fareWon, hint)
        return remember(key, point)
    }

    private fun remember(key: String, point: GeoPoint?): GeoPoint? {
        cache[key] = point
        if (point != null && resolved.none { it.lat == point.lat && it.lng == point.lng }) {
            resolved.add(PlacePick.Candidate(point.lat, point.lng))
        }
        return point
    }

    private fun cachedPoint(name: String?): GeoPoint? = cache[name?.trim().orEmpty()]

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

    /** 지금까지 찾은 좌표들의 중심 — 아직 없으면 null */
    private fun referencePoint(): GeoPoint? =
        PlacePick.center(resolved)?.let { GeoPoint(it.lat, it.lng) }

    /**
     * 기기 Geocoder — 무료지만 느릴 수 있어 전체 시간을 [geocodeBudgetMillis] 로 묶는다.
     * 시간을 다 쓰면 그 뒤로는 시도하지 않는다(리포트가 지오코딩 때문에 늘어지지 않게).
     */
    private fun geocodeSmart(name: String, fareWon: Int, hint: GeoPoint?): GeoPoint? {
        if (geocodeSpent >= geocodeBudgetMillis) return null
        val started = System.currentTimeMillis()
        val point = runCatching { doGeocode(name, fareWon, hint) }.getOrNull()
        geocodeSpent += System.currentTimeMillis() - started
        return point
    }

    private fun doGeocode(name: String, fareWon: Int, hint: GeoPoint?): GeoPoint? {
        val ref = referencePoint()
        fun pick(candidates: List<PlacePick.Candidate>): GeoPoint? = PlacePick.choose(
            candidates = candidates,
            refLat = ref?.lat,
            refLng = ref?.lng,
            hintLat = hint?.lat,
            hintLng = hint?.lng,
            fareWon = fareWon
        )?.let { GeoPoint(it.lat, it.lng) }

        if (ref == null) {
            // 기준점이 없을 때(그날 첫 지명)는 Geocoder 관련도 순 첫 후보 — 튀는 값만 피한다
            val first = SpotLocator.geocodeCandidates(context, name, 5).firstOrNull() ?: return null
            return if (PlacePick.plausible(first.first, first.second)) GeoPoint(first.first, first.second) else null
        }

        // 1·2차 — 기준점 박스 + 전국 후보 5개 (접미사 생략 지명은 원시동·원시읍도 함께)
        pick(candidatesOf(name))?.let { return it }

        // 3차 — 시·군 / 읍·면 접미사를 붙여 다시 (남사 → 용인시 남사 / 남사읍)
        val region = runCatching { SpotLocator.geocodeRegion(context, ref.lat, ref.lng) }.getOrNull()
        val retries = listOfNotNull(PlacePick.qualified(region, name), PlacePick.withAreaSuffix(name))
        for (query in retries.distinct()) {
            if (query == name) continue
            pick(candidatesOf(query))?.let { return it }
        }
        // 그래도 권역 밖뿐이면 그리지 않는다 — 엉뚱한 점 하나로 지도가 한반도로 축소되던 문제를 막는다
        return null
    }
}
