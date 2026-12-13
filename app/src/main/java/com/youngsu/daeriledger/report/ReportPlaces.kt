package com.youngsu.daeriledger.report

import android.content.Context
import com.youngsu.daeriledger.data.CallSpots
import com.youngsu.daeriledger.data.MySpot
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.SpotLocator
import com.youngsu.daeriledger.location.LastKnownGps

/**
 * 콜에 적힌 지명(`사우동`, `정자동먹자골목`)을 지도 좌표로 바꾼다.
 *
 * **추가 비용이 드는 지도·지오코딩 API 는 쓰지 않는다.** 앱이 이미 들고 있는 것만 쓴다:
 *  1. **장부에 저장된 실제 GPS 좌표** — 자동 콜카드가 배차·완료 순간의 마지막 위치로 남긴 값 (v1.1.1).
 *     있으면 지오코딩을 아예 건너뛰고 그 자리에 그린다.
 *  2. 내가 저장한 콜밭(`my_spots`, 좌표 포함)
 *  3. 앱에 내장된 콜밭 목록 1,500곳 (`callspots.tsv`) — 이름뿐 아니라 **주소 글자**로도 찾는다 (v1.1.5)
 *  4. 그래도 없으면 기기 `Geocoder` (앱 개발자에게 과금되지 않는 안드로이드 기본 기능)
 *
 * ## 동명이인 문제 (사용자 제보, v1.1.1)
 * `역북동 → 남사`(용인 남사읍) 콜의 `남사` 를 Geocoder 로 찾았더니 **경상남도 남사**가 잡혀 지도가
 * 한반도 전체로 축소됐다. `정자동 → 중동` 은 용인 중동이 출발지에 더 가깝다고 부천 중동을 건너뛰었다.
 * 그래서
 *  - 기준점(그 콜의 출발지 · 같은 날 먼저 찾은 좌표들의 중심) 주변 **±1도 박스를 1차로** 찾고,
 *  - 후보를 **최대 5개** 받아 [PlacePick.choose] 로 고른다 —
 *    요금이 크지 않은데 120km 넘게 떨어진 후보는 버리고, **다음 콜 출발지 힌트**에 가까운 후보를 우선한다.
 *
 * ## 기준점 규칙 (사용자 지시, 2026-12-12 · v1.1.5)
 * `"그렇지 출발은 내위치기준 도착지는다음콜기준ㅎ"`
 *  - **출발지**는 내가 그때 있는 자리(직전 콜의 도착지, 첫 콜이면 기기의 마지막 위치)에서 가장 가까운 후보.
 *  - **도착지**는 같은 날 **다음 콜의 출발지**(그 좌표가 있으면 그 좌표)에 가까운 후보.
 *    `정자동 → 중동` 다음 콜이 부천 `상동`이면 부천 중동을 고른다. 마지막 콜은 이 콜의 출발지를 기준으로.
 *
 * ## 붙여 쓴 지명 (사용자 제보, 2026-12-12 · v1.1.5)
 * `여주가남 → 서초` 콜의 `여주가남` 이 충청/전라 남부로 튀었다(`"여주태평리였느레ㅎㅎ"`).
 * `시·군 + 읍·면·동` 이 붙어 있으면 [PlacePick.regionSplits] 로 나눠 `여주 가남`·`여주 가남읍` 처럼
 * 다시 찾고, 내장 콜밭의 **주소 글자**(`경기 여주시 가남읍 태평로`)에서 두 조각이 함께 나오는 자리를
 * 먼저 쓴다 — 그러면 네트워크 없이도 여주 가남읍에 찍힌다.
 *
 * 같은 지명은 한 번만 찾도록 캐시한다. 네트워크(Geocoder)를 타므로 **워커 스레드에서만** 부른다.
 */
class ReportPlaceResolver(
    private val context: Context,
    private val mySpots: List<MySpot>,
    private val geocodeBudgetMillis: Long = 6_000L,
    /** 기기의 **마지막 위치** — 첫 콜 출발지의 기준점 (위치 권한이 없으면 null) */
    private val deviceFix: GeoPoint? = runCatching { LastKnownGps.read(context) }.getOrNull()
        ?.let { GeoPoint(it.first, it.second) }
) {
    private val cache = HashMap<String, GeoPoint?>()
    private val builtIn by lazy { CallSpots.all(context) }
    private var geocodeSpent = 0L

    /** 지금까지 찾은 좌표들 — 다음 지명의 기준점(중심)이 된다 */
    private val resolved = ArrayList<PlacePick.Candidate>()

    /** 지명을 모두 못 찾았을 때만 쓰는 마지막 기준점 — 기기 위치, 없으면 첫 콜의 저장 GPS */
    private var anchor: GeoPoint? = deviceFix

    /** 이름 → 좌표 (캐시 우선) */
    fun resolve(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) return cache[key]
        val point = fromMySpots(key) ?: fromBuiltIn(key) ?: geocodeSmart(key, fareWon = 0, hint = null, ref = nowPoint())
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
     * 하루 기록을 **콜 순서대로 미리 풀어** 캐시에 채운다 (v1.1.1 → v1.1.5 기준점 정리).
     *
     * 콜 순서대로 한 번만 훑으면서
     *  - **출발지**는 내가 있는 자리(직전 콜 도착지 · 첫 콜이면 기기 마지막 위치)를 기준으로,
     *  - **도착지**는 다음 콜의 출발지(저장 GPS·콜밭·이미 찾은 좌표)를 힌트로,
     * 고른다. 도착지를 찾으면 그 자리가 다음 콜의 '내 위치'가 된다 — 실제로 운행한 순서 그대로다.
     */
    fun prime(rides: List<Ride>, cutoffHour: Int = 12) {
        val ordered = rides.sortedBy { DayReportCalc.shiftMinutes(it.timeMillis, cutoffHour) }
        if (anchor == null) {
            anchor = ordered.firstNotNullOfOrNull { it.fromGps?.let { gps -> GeoPoint(gps.first, gps.second) } }
        }
        var here: GeoPoint? = anchor
        // 저장된 GPS 가 있으면 지오코딩을 아예 건너뛴다 (v1.1.1) — 이름에는 그 좌표를 기억해 둔다
        fun gpsOf(ride: Ride, slot: DayReportCalc.Slot): GeoPoint? = when (slot) {
            DayReportCalc.Slot.FROM -> ride.fromGps?.let { GeoPoint(it.first, it.second) }
            DayReportCalc.Slot.TO -> ride.toGps?.let { GeoPoint(it.first, it.second) }
            DayReportCalc.Slot.VIA -> null
        }
        fun cachedOrNull(name: String, point: GeoPoint?): GeoPoint? {
            if (point == null) return null
            if (name.isNotBlank() && !cache.containsKey(name.trim())) remember(name.trim(), point)
            return point
        }
        ordered.forEachIndexed { index, ride ->
            // 출발 — 내가 있는 자리 기준
            val from = cachedOrNull(ride.fromPlace, gpsOf(ride, DayReportCalc.Slot.FROM))
                ?: resolveFor(ride.fromPlace, ride.gross, hint = null, ref = here ?: referencePoint())
            // 도착 — 다음 콜 출발지 기준
            val next = ordered.getOrNull(index + 1)
            val nextFrom = next?.let { knownPoint(it.fromPlace) ?: it.fromGps?.let { gps -> GeoPoint(gps.first, gps.second) } }
            // 경유지와 도착지가 한 콜에 같이 있으면 **같은 시로 묶이는 짝**을 먼저 본다 (`원시 → 성곡동`)
            if (ride.viaPlace.isNotBlank() && !cache.containsKey(ride.toPlace.trim()) &&
                !cache.containsKey(ride.viaPlace.trim())
            ) {
                pairFor(ride, nextFrom)?.let { pair ->
                    remember(ride.viaPlace.trim(), GeoPoint(pair.first.lat, pair.first.lng))
                    remember(ride.toPlace.trim(), GeoPoint(pair.second.lat, pair.second.lng))
                }
            }
            val to = cachedOrNull(ride.toPlace, gpsOf(ride, DayReportCalc.Slot.TO))
                ?: resolveFor(ride.toPlace, ride.gross, hint = nextFrom, ref = from ?: here ?: referencePoint())
            resolveFor(ride.viaPlace, ride.gross, hint = to ?: from, ref = from ?: here)
            // 도착지를 찾았으면 다음 콜은 그 자리에서 시작한다
            here = to ?: ride.toGps?.let { GeoPoint(it.first, it.second) } ?: from ?: here
        }
    }

    /** 이름의 좌표를 **지오코딩 없이** 알 수 있으면 (캐시·내 콜밭·내장 콜밭) — 다음 콜 힌트로 쓴다 */
    private fun knownPoint(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        return cachedPoint(key) ?: fromMySpots(key) ?: fromBuiltIn(key)
    }

    /** 한 콜의 경유지–도착지가 같은 권역으로 묶이는 짝 — 없으면 null */
    private fun pairFor(ride: Ride, hint: GeoPoint?): Pair<PlacePick.Candidate, PlacePick.Candidate>? {
        if (geocodeSpent >= geocodeBudgetMillis) return null
        val started = System.currentTimeMillis()
        val pair = runCatching {
            val ref = referencePoint() ?: anchor
            val viaCandidates = candidatesOf(ride.viaPlace, ref)
            val toCandidates = candidatesOf(ride.toPlace, ref)
            PlacePick.choosePair(
                viaCandidates = viaCandidates,
                toCandidates = toCandidates,
                refLat = ref?.lat,
                refLng = ref?.lng,
                hintLat = hint?.lat,
                hintLng = hint?.lng,
                fareWon = ride.gross
            )
        }.getOrNull()
        geocodeSpent += System.currentTimeMillis() - started
        return pair
    }

    /**
     * 이름의 후보들 — 기준점 박스 + 전국, 행정 접미사가 생략된 지명은 `원시동`·`원시읍`·`원시면` 도 함께,
     * 붙여 쓴 `시·군+읍·면·동` 은 나눈 이름(`여주 가남읍`)도 함께 (v1.1.5).
     * Geocoder 를 여러 번 부르므로 워커 스레드에서만 쓴다.
     */
    private fun candidatesOf(name: String, ref: GeoPoint? = referencePoint() ?: anchor): List<PlacePick.Candidate> {
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(list: List<Pair<Double, Double>>) {
            list.forEach { (lat, lng) ->
                if (PlacePick.plausible(lat, lng)) out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
            }
        }
        val queries = ArrayList<String>(PlacePick.nameVariants(name))
        PlacePick.regionSplits(name).forEach { split -> queries.addAll(PlacePick.splitQueries(split)) }
        queries.forEach { variant ->
            if (ref != null) add(SpotLocator.geocodeBox(context, variant, ref.lat, ref.lng, PlacePick.BOX_DEGREES))
            add(SpotLocator.geocodeCandidates(context, variant, 5))
        }
        return out.values.toList()
    }

    private fun resolveFor(name: String?, fareWon: Int, hint: GeoPoint?, ref: GeoPoint? = null): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) return cache[key]
        val point = fromMySpots(key) ?: fromBuiltIn(key)
            ?: geocodeSmart(key, fareWon, hint, ref)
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

    /**
     * 내장 콜밭에서 찾기 — ① 이름이 같은 곳 ② **붙여 쓴 지명을 나눠 주소에서 두 조각이 함께 나오는 곳** (v1.1.5).
     *
     * ②는 네트워크 없이 끝난다: `여주가남` → `여주` + `가남` → 주소가 `경기 여주시 가남읍 태평로 …` 인
     * 콜밭(`태평버스정류소`)의 좌표를 쓴다. 그날 다른 콜이 이미 잡아 둔 권역([referencePoint])에
     * 가장 가까운 곳을 고르므로, 같은 이름이 여러 시·군에 있어도 엉뚱한 곳으로 가지 않는다.
     */
    private fun fromBuiltIn(name: String): GeoPoint? {
        SpotLocator.fromKnownSpots(builtIn, name)?.let { return GeoPoint(it.lat, it.lng) }
        val splits = PlacePick.regionSplits(name)
        if (splits.isEmpty()) return null
        val ref = referencePoint() ?: anchor
        splits.forEach { split ->
            val hits = builtIn.filter { spot ->
                val text = PlacePick.squeeze(spot.name + " " + spot.area + " " + spot.city + " " + spot.tip)
                text.contains(split.head) && text.contains(split.tail)
            }
            if (hits.isEmpty()) return@forEach
            val candidates = hits.map { PlacePick.Candidate(it.lat, it.lng) }
            val picked = PlacePick.choose(
                candidates = candidates,
                refLat = ref?.lat,
                refLng = ref?.lng,
                hintLat = null,
                hintLng = null,
                fareWon = 0
            ) ?: return@forEach
            return GeoPoint(picked.lat, picked.lng)
        }
        return null
    }

    /** 지금까지 찾은 좌표들의 중심 — 아직 없으면 null */
    private fun referencePoint(): GeoPoint? =
        PlacePick.center(resolved)?.let { GeoPoint(it.lat, it.lng) }

    /** 지금 기준으로 삼을 자리 — 같은 날 찾은 좌표들의 중심, 없으면 기기 위치 */
    private fun nowPoint(): GeoPoint? = referencePoint() ?: anchor

    /**
     * 기기 Geocoder — 무료지만 느릴 수 있어 전체 시간을 [geocodeBudgetMillis] 로 묶는다.
     * 시간을 다 쓰면 그 뒤로는 시도하지 않는다(리포트가 지오코딩 때문에 늘어지지 않게).
     */
    private fun geocodeSmart(name: String, fareWon: Int, hint: GeoPoint?, ref: GeoPoint?): GeoPoint? {
        if (geocodeSpent >= geocodeBudgetMillis) return null
        val started = System.currentTimeMillis()
        val point = runCatching { doGeocode(name, fareWon, hint, ref) }.getOrNull()
        geocodeSpent += System.currentTimeMillis() - started
        return point
    }

    private fun doGeocode(name: String, fareWon: Int, hint: GeoPoint?, refIn: GeoPoint?): GeoPoint? {
        val ref = refIn ?: nowPoint()
        fun pick(candidates: List<PlacePick.Candidate>): GeoPoint? = PlacePick.choose(
            candidates = candidates,
            refLat = ref?.lat,
            refLng = ref?.lng,
            hintLat = hint?.lat,
            hintLng = hint?.lng,
            fareWon = fareWon
        )?.let { GeoPoint(it.lat, it.lng) }

        if (ref == null) {
            // 기준점이 없을 때(위치도 콜밭도 없음)는 Geocoder 관련도 순 첫 후보 — 튀는 값만 피한다
            val first = SpotLocator.geocodeCandidates(context, name, 5).firstOrNull() ?: return null
            return if (PlacePick.plausible(first.first, first.second)) GeoPoint(first.first, first.second) else null
        }

        // 1·2차 — 기준점 박스 + 전국 후보 5개 (접미사 생략 지명·붙여 쓴 시군 지명은 나눈 이름도 함께)
        pick(candidatesOf(name, ref))?.let { return it }

        // 3차 — 시·군 / 읍·면 접미사를 붙여 다시 (남사 → 용인시 남사 / 남사읍)
        val region = runCatching { SpotLocator.geocodeRegion(context, ref.lat, ref.lng) }.getOrNull()
        val retries = listOfNotNull(PlacePick.qualified(region, name), PlacePick.withAreaSuffix(name))
        for (query in retries.distinct()) {
            if (query == name) continue
            pick(candidatesOf(query, ref))?.let { return it }
        }
        // 그래도 권역 밖뿐이면 그리지 않는다 — 엉뚱한 점 하나로 지도가 한반도로 축소되던 문제를 막는다
        return null
    }
}
