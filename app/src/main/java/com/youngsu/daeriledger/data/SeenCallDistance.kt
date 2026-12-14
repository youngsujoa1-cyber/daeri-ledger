package com.youngsu.daeriledger.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.youngsu.daeriledger.report.PlacePick
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * **콜이 떴던 순간 내 위치 → 그 콜 출발지까지 거리** (v1.1.19).
 *
 * 사용자 요청(2026-12-15): `\"우리 떴던 콜 보여주는 거 있잖아. 이거 내가 있는 데서 몇 킬로에 떴는지,
 * 몇백 미터에 떴는지 그것도 표시가 가능한가?\"` → `\"2번이고 내가있던위치\"`
 * (지금 내 위치가 아니라 **콜이 떴던 그 순간**의 내 위치가 기준).
 *
 * 계산에 **돈이 드는 지도·지오코딩 API 는 쓰지 않는다** — 리포트([com.youngsu.daeriledger.report.ReportPlaceResolver])와
 * 같은 무료 재료만 쓴다:
 *  1. 내가 저장한 콜밭(`my_spots`, 좌표 포함)
 *  2. 앱에 내장된 콜밭 1,500곳(`callspots.tsv`) — 이름이 같은 곳, 이름이 서로를 담는 곳
 *  3. 기기 `Geocoder` (앱 개발자에게 과금되지 않는 안드로이드 기본 기능) — **내 위치 주변 박스**를 먼저 본다
 *
 * 동명이인(`중동`·`화정동`)은 **내가 있던 자리에서 가장 가까운 후보**를 고른다 — 거리를 재는 기준이
 * 바로 그 자리이기 때문이다. 그래도 후보가 [MAX_KM] 보다 멀면(다른 지방 동명이인) 거리를 지어내지 않고
 * `null` 을 돌려준다.
 *
 * 계산은 **워커 스레드에서만** 한다(`Geocoder` 는 네트워크를 탄다). 화면은 [SeenCall.distanceM] 에
 * 저장된 값만 읽는다.
 */
class CallDistanceFinder(
    private val mySpots: List<MySpot>,
    private val spots: List<Hotspot>,
    /** 지명 → 후보 좌표. 기본은 비어 있다 — 앱은 기기 Geocoder 로 채워 넣는다([SeenCallDistance]) */
    private val lookup: (query: String, refLat: Double, refLng: Double) -> List<Pair<Double, Double>> =
        { _, _, _ -> emptyList() }
) {

    companion object {
        /**
         * 이보다 먼 후보는 다른 지방의 동명이인으로 보고 거리를 표시하지 않는다 (km).
         * 대리 콜은 같은 권역에서 뜨므로, 내 위치에서 120km 넘는 출발지는 오인식이다.
         */
        const val MAX_KM = 120.0
    }

    /** 한 지명의 후보 좌표 — 같은 지명을 콜마다 다시 묻지 않게 기억한다 */
    private val candidatesByName = HashMap<String, List<PlacePick.Candidate>>()

    /**
     * @param fromPlace 콜 화면에서 읽은 **출발지 지명** (`구갈동`, `경기 용인시 기흥구 구갈동`)
     * @param atLat·atLng 콜이 떴던 순간의 내 위치
     * @param network `false` 면 내 콜밭·내장 콜밭만 뒤진다 (네트워크 없이 바로 — 미니 팝업용)
     * @return 출발지까지 거리(미터). 위치·지명을 못 믿으면 `null`
     */
    fun meters(fromPlace: String, atLat: Double, atLng: Double, network: Boolean = true): Int? {
        val name = fromPlace.trim()
        if (name.isEmpty()) return null
        if (!PlacePick.plausible(atLat, atLng)) return null
        mySpotPoint(name)?.let { return metersTo(it, atLat, atLng) }
        builtInPoint(name, atLat, atLng)?.let { return metersTo(it, atLat, atLng) }
        if (!network) return null
        val picked = PlacePick.choose(candidatesOf(name, atLat, atLng), atLat, atLng, null, null)
            ?: return null
        return metersTo(picked, atLat, atLng)
    }

    /** 두 좌표 사이 미터 — 너무 멀면 null (동명이인 후보를 거른다) */
    private fun metersTo(point: PlacePick.Candidate, atLat: Double, atLng: Double): Int? {
        val km = PlacePick.distanceKm(atLat, atLng, point.lat, point.lng)
        if (km.isNaN() || km > MAX_KM) return null
        return (km * 1000).roundToInt()
    }

    /** 내가 저장한 콜밭 — 이름이 같은 곳, 없으면 이름이 서로를 담는 곳 (동 이름 하나뿐인 지명은 그 동만) */
    private fun mySpotPoint(name: String): PlacePick.Candidate? {
        val exact = mySpots.firstOrNull { it.hasLocation && PlaceNormalizer.samePlace(it.name, name) }
        exact?.lat?.let { lat -> exact.lng?.let { lng -> return PlacePick.Candidate(lat, lng) } }
        val tight = name.replace(" ", "")
        val loose = mySpots.firstOrNull { spot ->
            if (!spot.hasLocation) return@firstOrNull false
            val saved = spot.name.replace(" ", "")
            if (saved.isEmpty() || tight.isEmpty()) return@firstOrNull false
            if (!(saved.contains(tight) || tight.contains(saved))) return@firstOrNull false
            // `삼성동` 처럼 동 이름 하나뿐인 지명은 그 동을 담은 저장 이름만 쓴다 (v1.1.11 규칙과 같다)
            if (PlaceNormalizer.isBareAreaName(name)) {
                saved.contains(tight) || PlaceNormalizer.dongOf(spot.name) == PlaceNormalizer.dongOf(name)
            } else {
                true
            }
        }
        val lat = loose?.lat ?: return null
        val lng = loose.lng ?: return null
        return PlacePick.Candidate(lat, lng)
    }

    /**
     * 내장 콜밭에서 찾기 — ① 이름이 같은 곳 ② 이름이 서로를 담는 곳 중 **내 위치에 가장 가까운 곳**
     * ③ 붙여 쓴 `시·군+읍·면·동`(`여주가남`)을 나눠 주소 글자에 두 조각이 함께 있는 곳.
     */
    private fun builtInPoint(name: String, atLat: Double, atLng: Double): PlacePick.Candidate? {
        SpotLocator.exactSpot(spots, name)?.let { return PlacePick.Candidate(it.lat, it.lng) }
        val byName = spots.filter { SpotLocator.looseNameMatch(it, name) }
        if (byName.isNotEmpty()) {
            PlacePick.choose(
                candidates = byName.map { PlacePick.Candidate(it.lat, it.lng) },
                refLat = atLat,
                refLng = atLng,
                hintLat = null,
                hintLng = null
            )?.let { return it }
        }
        val tight = PlacePick.squeeze(name)
        PlacePick.regionSplits(name).forEach { split ->
            val hits = spots.filter { spot ->
                val text = PlacePick.squeeze("${spot.name} ${spot.area} ${spot.city} ${spot.tip}")
                text.contains(split.head) && text.contains(split.tail)
            }
            if (hits.isEmpty()) return@forEach
            PlacePick.choose(
                candidates = hits.map { PlacePick.Candidate(it.lat, it.lng) },
                refLat = atLat,
                refLng = atLng,
                hintLat = null,
                hintLng = null
            )?.let { return it }
        }
        // 내장 목록의 **주소 글자**가 지명을 담고 있는 줄 (`구갈동` ⊂ `경기 용인시 기흥구 구갈동 …`)
        if (tight.isNotEmpty() && PlaceNormalizer.dongOf(name).isNotEmpty()) {
            val hits = spots.filter { spot ->
                PlacePick.squeeze("${spot.name} ${spot.area}") .contains(tight)
            }
            if (hits.isNotEmpty()) {
                PlacePick.choose(
                    candidates = hits.map { PlacePick.Candidate(it.lat, it.lng) },
                    refLat = atLat,
                    refLng = atLng,
                    hintLat = null,
                    hintLng = null
                )?.let { return it }
            }
        }
        return null
    }

    /**
     * 기기 Geocoder 후보 — 접미사를 붙여 본 이름([PlacePick.nameVariants])과 붙여 쓴 지명을 나눈 이름까지.
     * 내 위치 주변 박스를 먼저 보고, 없으면 전국 후보를 받는다. 같은 지명은 한 번만 묻는다.
     */
    private fun candidatesOf(name: String, atLat: Double, atLng: Double): List<PlacePick.Candidate> {
        val key = "$name@${String.format(java.util.Locale.US, "%.1f,%.1f", atLat, atLng)}"
        candidatesByName[key]?.let { return it }
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(list: List<Pair<Double, Double>>) {
            list.forEach { (lat, lng) ->
                if (PlacePick.plausible(lat, lng)) out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
            }
        }
        val queries = ArrayList<String>(PlacePick.nameVariants(name))
        PlacePick.regionSplits(name).forEach { split -> queries.addAll(PlacePick.splitQueries(split)) }
        queries.distinct().forEach { query ->
            add(lookup(query, atLat, atLng))
            if (out.isNotEmpty()) return@forEach
        }
        val list = out.values.toList()
        // 못 찾은 지명도 기억한다 — 목록을 열 때마다 같은 이름으로 지오코딩을 다시 타지 않게
        candidatesByName[key] = list
        return list
    }
}

/**
 * [CallDistanceFinder] 를 앱에서 쓰는 창구 — **워커 스레드로 계산을 넘기고 결과를 DB 에 캐시**한다 (v1.1.19).
 *
 * `떴던 콜` 은 한 화면에 최대 12건, 보관 100건이라 목록을 열 때마다 지명을 새로 찾으면 느려진다.
 * 그래서
 *  - 콜을 저장하는 순간([schedule]) 워커에서 한 번 계산해 `distance_m` 에 넣어 두고,
 *  - 목록을 열 때 아직 비어 있는 줄만 [fillAsync] 로 채운다.
 *
 * 내가 저장한 콜밭·내장 콜밭이 대부분의 동 이름을 담고 있어 지오코딩 없이 끝나는 줄이 많다.
 *
 * **v1.1.19 — 표시는 `떴던 콜` 화면만.** 사용자 지시(2026-12-15): `"미니팝업이뭔지모르겠는데
 * 그런거까진필요없지않을까"` — 미니 아이콘 팝업에는 거리를 넣지 않는다.
 */
object SeenCallDistance {

    /** 목록을 채울 때 지오코딩에 쓰는 전체 시간 (밀리초) — 넘으면 남은 줄은 다음에 채운다 */
    private const val BUDGET_MS = 6_000L

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "seen-call-distance").apply { isDaemon = true }
    }

    /**
     * 결과를 화면으로 돌려줄 핸들러 — **처음 쓸 때** 만든다.
     * `label` 같은 순수 글자 함수는 안드로이드 `Looper` 없이도 돌아가야 해서(단위 테스트) 늦게 초기화한다.
     */
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var cachedFinder: CallDistanceFinder? = null

    /** 화면에 보여 줄 거리 글자 — `450m` · `1.8km` (모르면 빈 글자) */
    fun label(meters: Int?): String {
        val m = meters ?: return ""
        if (m <= 0) return ""
        return Hotspots.formatDistance(m / 1000.0)
    }

    /**
     * 카드 메타 줄에 **이어 붙이는** 거리 — `· 450m` · `· 1.8km` (v1.1.19).
     * 사용자 지정 위치(2026-12-15 캡처 `53108`): `카카오T 대리 · 대리` 바로 옆 빈 공간에 붙는다.
     */
    fun inlineLabel(meters: Int?): String {
        val text = label(meters)
        return if (text.isEmpty()) "" else "· $text"
    }

    /**
     * **콜을 저장한 순간** 거리 계산을 워커에 맡긴다 — 다음에 목록·미니 팝업을 열 때 바로 보인다.
     * 위치를 모르는 콜은 아무것도 하지 않는다.
     */
    fun schedule(context: Context, store: SeenCallStore, call: SeenCall) {
        if (call.id <= 0L) return
        val lat = call.atLat ?: return
        val lng = call.atLng ?: return
        if (!call.needsDistance) return
        val appContext = context.applicationContext
        val fromPlace = call.fromPlace
        val id = call.id
        worker.execute {
            val meters = runCatching { finderFor(appContext).meters(fromPlace, lat, lng) }.getOrNull() ?: 0
            runCatching { store.updateDistanceM(id, meters) }
        }
    }

    /**
     * 목록에 보여 줄 콜들 중 거리가 비어 있는 줄을 워커에서 채워 DB 에 캐시하고, 채운 목록을 돌려준다.
     * 화면(메인 스레드)에서는 부르지 않는다 — 결과는 [onDone] 으로 메인 스레드에 돌아온다.
     */
    fun fillAsync(context: Context, calls: List<SeenCall>, onDone: (List<SeenCall>) -> Unit) {
        val pending = calls.filter { it.needsDistance }
        if (pending.isEmpty()) return
        val appContext = context.applicationContext
        val store = SeenCallStore(appContext)
        worker.execute {
            val finder = runCatching { finderFor(appContext) }.getOrNull() ?: return@execute
            val started = System.currentTimeMillis()
            val filled = HashMap<Long, Int>(pending.size)
            pending.forEach { call ->
                val lat = call.atLat ?: return@forEach
                val lng = call.atLng ?: return@forEach
                val network = System.currentTimeMillis() - started < BUDGET_MS
                val meters = runCatching { finder.meters(call.fromPlace, lat, lng, network) }.getOrNull() ?: 0
                runCatching { store.updateDistanceM(call.id, meters) }
                if (meters > 0) filled[call.id] = meters
            }
            if (filled.isEmpty()) return@execute
            mainHandler.post {
                onDone(calls.map { call -> filled[call.id]?.let { call.copy(distanceM = it) } ?: call })
            }
        }
    }

    /** 앱 창구용 계산기 — 내 콜밭·내장 콜밭은 한 번만 읽고, 지오코딩은 기기 `Geocoder` 로 한다 */
    private fun finderFor(context: Context): CallDistanceFinder {
        cachedFinder?.let { return it }
        synchronized(this) {
            cachedFinder?.let { return it }
            val builtIn = CallSpots.all(context)
            val mine = runCatching { LedgerRepository(context).allSpots() }.getOrDefault(emptyList())
            val finder = CallDistanceFinder(
                mySpots = mine,
                spots = builtIn,
                lookup = { query, refLat, refLng ->
                    val out = ArrayList<Pair<Double, Double>>(6)
                    out.addAll(SpotLocator.geocodeBox(context, query, refLat, refLng, PlacePick.BOX_DEGREES))
                    if (out.isEmpty()) out.addAll(SpotLocator.geocodeCandidates(context, query, 5))
                    out
                }
            )
            cachedFinder = finder
            return finder
        }
    }

    /** 테스트·백업 복원 뒤 캐시를 비운다 */
    fun clear() {
        cachedFinder = null
    }
}
