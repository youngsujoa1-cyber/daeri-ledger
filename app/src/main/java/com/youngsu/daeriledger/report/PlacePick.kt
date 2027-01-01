package com.youngsu.daeriledger.report

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 동/읍/면 이름만 있는 지명(`남사`, `역북동`)을 좌표로 바꿀 때 **후보 고르기** (v1.1.1).
 *
 * 사용자 제보: `역북동 → 남사`(용인 남사읍) 콜에서 `남사` 를 기기 Geocoder 로 찾았더니
 * **경상남도 남사** 같은 동명이인 좌표가 잡혀 지도가 한반도 전체로 축소됐다.
 *
 * 그래서 후보를 여러 개 받아 **이미 알고 있는 좌표(같은 콜의 출발지·같은 날 다른 콜)에 가장 가까운 것**을
 * 고르고, 그래도 [MAX_REACH_KM] 보다 멀면 그 지명은 그리지 않는다(엉뚱한 점 하나로 지도가 망가지지 않게).
 * 안드로이드에 기대지 않는 순수 계산이라 `tools/logic-check` 에서 그대로 확인한다.
 */
object PlacePick {

    /** 기준점에서 이보다 먼 후보는 '다른 지방의 동명이인'으로 본다 (km) */
    const val MAX_REACH_KM = 120.0

    /** 이만큼 비싼 콜이면 장거리 운행이라 먼 좌표도 사실일 수 있다 (원) */
    const val LONG_FARE_WON = 100_000

    /** 장거리 콜에서 허용하는 거리 (km) — 서울→부산도 들어온다 */
    const val LONG_REACH_KM = 400.0

    /** 이만큼 비싼 콜이면 중거리 운행으로 본다 (원) — 3.5만 원 이상 */
    const val MID_FARE_WON = 35_000

    /** 출발지에서 이 안쪽이면 '근거리 후보' — 비싼 콜에서 뒤로 미룬다 (km) */
    const val NEAR_KM = 12.0

    /** 다음 콜 출발지 힌트가 후보를 "훨씬" 가깝다고 말하려면 이만큼 앞서야 한다 (km) */
    const val HINT_MARGIN_KM = 5.0

    /**
     * 다음 콜 출발지 힌트가 [byHint] 편이라고 말하는지 (v1.1.37).
     *
     * 두 견주기를 본다:
     *  1. 기준점 쪽 후보([byRef])가 기준점에 얼마나 가까운가보다 [byHint] 의 힌트 거리가 여유
     *     [HINT_MARGIN_KM] 만큼 짧은가 — 지금까지의 규칙.
     *  2. **같은 자로 견주기** — [byHint] 가 [byRef] 보다 힌트에 여유 [HINT_MARGIN_KM] 만큼 더 가까운가.
     *     실기기 제보(2026-12-22 `장호원` → 서수원 사업장): 기준점(분당 정자동)에서 사업장은 18.3km,
     *     진짜 장호원읍은 52km 라 1번 견주기(14.8+5 < 18.3)가 1.5km 모자라 힌트를 버렸다. 그런데
     *     다음 콜 출발지 `이천사동` 까지는 장호원읍 14.8km ↔ 사업장 49.1km 로 34km 차이다 —
     *     힌트 거리끼리 견주면 명백히 장호원읍이다.
     */
    private fun hintPrefers(
        byHint: Candidate,
        byRef: Candidate,
        hintLat: Double,
        hintLng: Double,
        refLat: Double,
        refLng: Double
    ): Boolean {
        val hintDistance = distanceKm(byHint.lat, byHint.lng, hintLat, hintLng)
        val refDistance = distanceKm(byRef.lat, byRef.lng, refLat, refLng)
        if (hintDistance + HINT_MARGIN_KM < refDistance) return true
        if (byHint.lat == byRef.lat && byHint.lng == byRef.lng) return false
        val refPickHintKm = distanceKm(byRef.lat, byRef.lng, hintLat, hintLng)
        return hintDistance + HINT_MARGIN_KM < refPickHintKm
    }

    data class Candidate(val lat: Double, val lng: Double)

    /** 두 좌표 사이 거리 (km) — 하버사인 */
    fun distanceKm(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(bLat - aLat)
        val dLng = Math.toRadians(bLng - aLng)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLng / 2).pow(2)
        return 2 * r * Math.asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /**
     * 후보 중 기준점에 가장 가까운 것.
     * 기준점이 없으면 먼저 온 후보(Geocoder 는 관련도 순으로 준다)를 그대로 쓴다.
     * 후보가 비었으면 null.
     */
    fun nearest(candidates: List<Candidate>, refLat: Double?, refLng: Double?): Candidate? {
        if (candidates.isEmpty()) return null
        if (refLat == null || refLng == null) return candidates.first()
        return candidates.minByOrNull { distanceKm(it.lat, it.lng, refLat, refLng) }
    }

    /** 이 콜에서 허용하는 거리 — 요금이 크면 장거리 운행으로 보고 넓힌다 */
    fun reachKm(fareWon: Int): Double =
        if (fareWon >= LONG_FARE_WON) LONG_REACH_KM else MAX_REACH_KM

    /**
     * 후보 고르기 — **가장 가까운 후보를 무조건 고르지 않는다** (사용자 지적, v1.1.1).
     *
     * 1. **비현실적인 초장거리만 제외** — 요금이 장거리([LONG_FARE_WON])가 아닌데 출발지·당일 중심에서
     *    [MAX_REACH_KM] 를 넘는 후보는 버린다 (`남사` → 경남 300km)
     * 2. **다음 콜 출발지 힌트 우선** — 남은 후보 중 다음 콜의 출발지에 가장 가까운 것을 고른다
     *    (`정자동 → 중동` 다음 콜이 부천 `상동`이면 용인 중동(10km)이 아니라 부천 중동).
     *    v1.1.31 부터는 **아래 3.5만 원 규칙보다 먼저** 견준다 — 힌트가 "훨씬" 가깝다고 하면 12km 안쪽
     *    후보라도 지우지 않는다(`양재동 → 대장동` 46,000원 · 다음 콜 `판교동` → 성남 분당구 대장동 11km).
     * 3. 힌트가 없으면 기준점(출발지·당일 중심)에 가장 가까운 후보 — 단 같은 권역 안에서만
     *
     * 후보가 모두 권역 밖이면 `null` — 부른 쪽이 시·군·읍/면을 붙여 다시 찾는다.
     *
     * @param preferNearby **출발지**처럼 "내가 지금 있는 자리"를 묻는 칸이면 `true` (v1.1.22).
     *   그러면 아래 3.5만 원 규칙(비싼 콜이면 12km 안 후보를 일부러 미룬다)을 쓰지 않고 **가장 가까운
     *   후보**를 쓴다 — 출발지는 요금과 상관없이 이미 그 자리에 있기 때문이다. 실기기 제보(2026-12-17):
     *   판교 `시흥동` 출발지가 요금 때문에 서울 금천구 `시흥동` 으로 밀려 하루 동선이 서쪽으로 튀었다.
     */
    fun choose(
        candidates: List<Candidate>,
        refLat: Double?,
        refLng: Double?,
        hintLat: Double?,
        hintLng: Double?,
        fareWon: Int = 0,
        preferNearby: Boolean = false
    ): Candidate? {
        val usable = candidates.filter { plausible(it.lat, it.lng) }
        if (usable.isEmpty()) return null
        if (refLat == null || refLng == null) return usable.first()
        val reach = reachKm(fareWon)
        val near = usable.filter { distanceKm(it.lat, it.lng, refLat, refLng) <= reach }
        if (near.isEmpty()) return null
        // v1.1.31 — **다음 콜 출발지 힌트를 12km 규칙보다 먼저 본다** (실기기 제보 2026-12-19
        //  `"대장동이 강북으로잡혔데"`). `양재동 → 대장동`(46,000원 · 다음 콜 출발지 판교동)은 실제 도착지인
        //  성남시 분당구 대장동이 양재동에서 11km(<= [NEAR_KM])라, 아래 3.5만 원 규칙이 힌트와 견주기도 전에
        //  지워 버려 엉뚱한 동명이인·지명(강북)이 잡혔다. 힌트가 "훨씬" 가까운 후보를 가리키면 그것을 믿는다.
        if (hintLat != null && hintLng != null) {
            val byHint = near.minByOrNull { distanceKm(it.lat, it.lng, hintLat, hintLng) }!!
            val byRef = near.minByOrNull { distanceKm(it.lat, it.lng, refLat, refLng) }!!
            if (hintPrefers(byHint, byRef, hintLat, hintLng, refLat, refLng)) return byHint
        }
        // 3.5만 원 이상 콜이면 출발지에서 12km 안쪽 동명이인(예: 용인 중동)보다 20~60km 중거리(부천 중동)를 먼저 본다
        var pool = near
        if (!preferNearby && fareWon >= MID_FARE_WON) {
            val farther = near.filter { distanceKm(it.lat, it.lng, refLat, refLng) >= NEAR_KM }
            if (farther.isNotEmpty()) pool = farther
        }
        if (hintLat != null && hintLng != null) {
            // 다음 콜 출발지와 "훨씬" 가까운 후보가 있으면 그것 — 1km 차이로 뒤집히지 않게 5km 여유
            val byHint = pool.minByOrNull { distanceKm(it.lat, it.lng, hintLat, hintLng) }!!
            val byRef = pool.minByOrNull { distanceKm(it.lat, it.lng, refLat, refLng) }!!
            if (hintPrefers(byHint, byRef, hintLat, hintLng, refLat, refLng)) return byHint
            return byRef
        }
        return pool.minByOrNull { distanceKm(it.lat, it.lng, refLat, refLng) }
    }

    /**
     * 붙여 쓴 **`시·군 + 읍·면·동`** 을 앞 조각(시·군)·뒤 조각(읍·면·동)으로 나눈 것 (v1.1.5).
     * 예) `여주가남` → `여주` + `가남` (사용자 제보: 여주 **가남읍 태평리** 콜이 충청/전라 남부로 튐)
     */
    data class RegionSplit(val head: String, val tail: String)

    /** 읍·면·동·리·가 로 끝나는 꼬리인지 */
    private fun endsWithArea(text: String): Boolean =
        listOf("읍", "면", "동", "리", "가").any { text.endsWith(it) }

    /**
     * 띄어쓰기 없이 붙은 `시·군 + 읍·면·동` 을 나눠 본다 — **순수 계산**이라 테스트에서 그대로 확인한다.
     *
     * `여주가남`(4글자) → `여주` + `가남`, `수원영통` → `수원` + `영통`, `고양일산` → `고양` + `일산`.
     * 앞 조각이 이미 읍·면·동으로 끝나면(`정자동먹자골목`) 나누지 않는다 — 동네 이름 하나일 수 있다.
     */
    fun regionSplits(name: String): List<RegionSplit> {
        val text = squeeze(name)
        if (text.length !in 4..8) return emptyList()
        if (text.any { it.isDigit() }) return emptyList()
        val out = ArrayList<RegionSplit>(2)
        for (cut in 2..3) {
            if (text.length - cut !in 2..4) continue
            val head = text.substring(0, cut)
            val tail = text.substring(cut)
            if (endsWithArea(head)) continue
            // v1.1.58 — 뒤 조각이 도로명 조각(`광주탄`+`벌길`)이면 버린다 — 뿌리가 한 글자인 꼬리는 도로 이름이 아니다
            if ((tail.endsWith("로") || tail.endsWith("길")) && roadStem(tail).length < 2) continue
            out.add(RegionSplit(head, tail))
        }
        return out
    }

    /**
     * 나눈 조각으로 지도에 물어볼 이름들 — `여주 가남`, `여주 가남읍`, `여주 가남면`, `여주 가남동`.
     * 뒤 조각이 이미 읍·면·동이면 붙여 쓴 하나만 만든다.
     */
    fun splitQueries(split: RegionSplit): List<String> {
        val base = "${split.head} ${split.tail}"
        if (endsWithArea(split.tail)) return listOf(base)
        // v1.1.58 — 뒤 조각이 도로명(`광주`+`탄벌길`)이면 도로 이름을 붙인 그대로만 묻는다 (`광주 탄벌길`)
        if (split.tail.endsWith("로") || split.tail.endsWith("길")) return listOf(base)
        return listOf(base, "${split.head} ${split.tail}읍", "${split.head} ${split.tail}면", "${split.head} ${split.tail}동")
    }

    /** `남사` → `남사읍` 처럼 접미사를 붙여 다시 찾을 이름 — 이미 붙어 있으면 null */
    fun withAreaSuffix(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val suffixes = listOf("읍", "면", "동", "리", "가")
        if (suffixes.any { trimmed.endsWith(it) }) return null
        return trimmed + "읍"
    }

    /**
     * 행정 접미사가 생략된 2~4글자 지명(`원시`, `남사`)에 붙여 볼 접미사들 —
     * `원시` 를 Geocoder 가 수원으로 잡는 경우가 있어 `원시동`·`원시읍`·`원시면` 도 함께 찾는다.
     */
    fun nameVariants(name: String): List<String> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return emptyList()
        val suffixes = listOf("동", "읍", "면", "리", "역", "가")
        // `원시` 처럼 짧은 지명이 `시` 로 끝나도 시(市)가 아닐 수 있다 — 3글자 이상일 때만 시·구로 본다
        val hasSuffix = suffixes.any { trimmed.endsWith(it) } ||
            (trimmed.length >= 3 && (trimmed.endsWith("시") || trimmed.endsWith("구")))
        if (hasSuffix || trimmed.length !in 2..4) return listOf(trimmed)
        return listOf(trimmed, trimmed + "동", trimmed + "읍", trimmed + "면")
    }

    /**
     * **한 콜 안의 경유지–도착지 함께 고르기** (v1.1.1).
     *
     * `석촌동 → 원시 → 성곡동` 은 실제로 안산 단원구 원시동·성곡동인데, 후보를 따로 고르면
     * `수원 원시` + `부천 성곡동` 처럼 서로 다른 시로 쪼개질 수 있다. 두 후보가 **가까이 묶이는**
     * 짝이 있으면(예: 둘 다 안산, 3km) 그 짝을 먼저 쓴다.
     *
     * @return (경유, 도착) 짝. 조건에 맞는 짝이 없으면 null — 부른 쪽이 하나씩 고른다
     */
    fun choosePair(
        viaCandidates: List<Candidate>,
        toCandidates: List<Candidate>,
        refLat: Double?,
        refLng: Double?,
        hintLat: Double?,
        hintLng: Double?,
        fareWon: Int = 0,
        maxPairKm: Double = 40.0
    ): Pair<Candidate, Candidate>? {
        val vias = viaCandidates.filter { plausible(it.lat, it.lng) }
        val tos = toCandidates.filter { plausible(it.lat, it.lng) }
        if (vias.isEmpty() || tos.isEmpty()) return null
        val reach = reachKm(fareWon)
        fun withinReach(c: Candidate) = refLat == null || refLng == null ||
            distanceKm(c.lat, c.lng, refLat, refLng) <= reach
        var best: Pair<Candidate, Candidate>? = null
        var bestScore = Double.MAX_VALUE
        vias.forEach { via ->
            if (!withinReach(via)) return@forEach
            tos.forEach { to ->
                if (!withinReach(to)) return@forEach
                val pairKm = distanceKm(via.lat, via.lng, to.lat, to.lng)
                if (pairKm > maxPairKm) return@forEach
                // 짝이 가까울수록 좋고, 같으면 다음 콜 출발지·기준점에 가까운 쪽
                val hintKm = if (hintLat != null && hintLng != null) {
                    distanceKm(to.lat, to.lng, hintLat, hintLng) / 100.0
                } else 0.0
                val score = pairKm + hintKm
                if (score < bestScore) {
                    bestScore = score
                    best = via to to
                }
            }
        }
        return best
    }

    /**
     * 기준점 주변만 훑는 **1차 검색 범위**(위·경도 ±도). ±1.0도면 남북 약 111km·동서 약 88km —
     * 같은 시·군 안의 동/읍/면은 거의 들어온다.
     */
    const val BOX_DEGREES = 1.0

    /**
     * 같은 날 좌표들의 **중심(기준점)** — 이미 찾은 좌표가 여럿이면 그 평균을 쓴다.
     * 하나도 없으면 null.
     */
    fun center(points: List<Candidate>): Candidate? {
        if (points.isEmpty()) return null
        return Candidate(points.sumOf { it.lat } / points.size, points.sumOf { it.lng } / points.size)
    }

    /**
     * 지도 배율을 정할 때 **혼자 멀리 떨어진 좌표(오인식)를 뺀 나머지**의 위치 목록.
     *
     * 점이 3개 이상이고, 중앙값에서 [MAX_REACH_KM] 넘게 떨어진 점이 있으면 그 점만 빼고 배율을 정한다.
     * 그래야 동명이인으로 한 점이 튀어도 지도가 한반도 전체로 축소되지 않는다. 남는 점이 2개 미만이면
     * 원래 목록을 그대로 돌려준다(그 점들만 있는 날일 수 있다).
     */
    fun coreIndices(points: List<Candidate>, maxKm: Double = MAX_REACH_KM): List<Int> {
        if (points.size < 3) return points.indices.toList()
        val lat = median(points.map { it.lat })
        val lng = median(points.map { it.lng })
        val kept = points.indices.filter { i ->
            distanceKm(points[i].lat, points[i].lng, lat, lng) <= maxKm
        }
        return if (kept.size >= 2) kept else points.indices.toList()
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
    }

    /** 두 이름이 같은 동네인지 견줄 때 쓰는 글자 — 공백 제거 */
    fun squeeze(text: String?): String = text?.replace(" ", "")?.trim().orEmpty()

    /**
     * **도로명 지명**인지 — `내정로107번길` · `수레실길` · `중부대로` (v1.1.34).
     *
     * 도로명주소에는 이 이름이 **그대로** 나오므로, 역변환 주소에 없으면 다른 자리다. 동·읍·면 이름이
     * 없는 지명이라 동으로 견주는 규칙(`PlaceNormalizer.dongOf`)으로는 가릴 수 없다 — 실기기 제보
     * (2026-12-21 동선 지도 ① `내정로107번길` 이 충남 아산): 시·군을 붙여 물은 `아산시 내정로107번길`
     * 이 없는 도로라 기기 Geocoder 가 아산 어딘가를 돌려줬는데, 동이 없다는 이유로 그대로 받아들였다.
     */
    fun isRoadName(name: String?): Boolean {
        val text = squeeze(name)
        if (text.length < 2) return false
        return text.endsWith("길") || text.endsWith("로")
    }

    /**
     * 도로명 지명에서 **도로 이름 토막**만 뽑는다 — `경기 성남시 분당구 내정로107번길` → `내정로107번길` (v1.1.35).
     *
     * 시·도를 붙여 읽힌 지명(`경기 성남시 …`)은 역변환 주소(`경기도 성남시 …`)와 `경기`/`경기도` 글자가
     * 달라 통째로 비교하면 어긋난다. 도로명주소는 도로 이름이 끝에 오므로 뒤에서부터 `…길`·`…로` 토막을 고른다.
     * 괄호 안 동 표기(`내정로107번길(정자동)`)는 떼고 본다.
     */
    fun roadToken(name: String?): String {
        val text = name?.trim().orEmpty()
        if (text.isEmpty()) return ""
        val cleaned = text
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\[[^\]]*\]"""), " ")
        val tokens = cleaned.split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
        for (i in tokens.indices.reversed()) {
            val token = squeeze(tokens[i])
            if (token.length >= 2 && (token.endsWith("길") || token.endsWith("로"))) {
                // v1.1.58 — `광주탄벌길` 처럼 앞에 시·군 이름이 붙어 있으면 뗀 **도로 이름**(`탄벌길`)으로 견준다
                return gluedRoad(token, AREA_STEMS)?.road ?: token
            }
        }
        return squeeze(text)
    }

    /**
     * 지명의 도로 이름([roadToken])이 역변환 주소 [area] 안에 **그대로** 있는지 (v1.1.35).
     *
     * `내정로107번길` ↔ `경기도 이천시 중리동 100` → false, ↔ `경기도 성남시 분당구 내정로107번길 5 (정자동)` → true.
     */
    fun roadInAddress(name: String?, area: String?): Boolean {
        val token = squeeze(roadToken(name))
        val tightArea = squeeze(area)
        if (token.isEmpty() || tightArea.isEmpty()) return false
        return tightArea.contains(token)
    }

    // ============================================================ v1.1.58 — 시·군 접두어가 붙은 도로명
    // 실기기 제보(2027-01-02 02:00, 1/1 동선 지도): ① `정자동 → 광주탄벌길`(로지) · ② `송정동 → 용인양지로63번길`(콜마너)의
    // 도착지 핀·선이 사라졌다. 진짜 주소는 `경기도 광주시 탄벌길 …`(탄벌동) · `경기도 용인시 처인구 양지읍 양지로63번길 …` 인데,
    // 콜 앱이 시·군 이름을 도로명 앞에 붙여 보낸 글자(`광주` + `탄벌길`, `용인` + `양지로63번길`)를 그대로 도로 이름으로 보니
    // 정상 주소(`경기도 광주시 탄벌길 …`)에도 `광주탄벌길` 이 없어 [roadInAddress] 가 **진짜 도로 주소를 REJECTED** 했다.

    /** 도로명 앞에 붙여 쓴 지역 접두어를 뗀 조각 — `광주탄벌길` → 단서 `광주` · 도로 `탄벌길` (v1.1.58) */
    data class RoadSplit(val hint: String, val road: String)

    /**
     * 시·군 뿌리([AREA_STEMS]) 말고도 콜 앱이 도로명 앞에 붙여 보내는 **생활권 이름** (v1.1.58).
     *
     * `분당`·`판교`·`수지`·`동탄` 처럼 시·군·구가 아닌 이름이라 [AREA_STEMS] 에는 넣지 않는다 —
     * 도로명 접두어를 떼어 볼 때([roadSplit])만 본다.
     */
    val LIVING_STEMS: Set<String> = setOf(
        "광교", "위례", "판교", "분당", "일산", "동탄", "영통", "수지", "기흥", "죽전",
        "구성", "운정", "별내", "다산", "미사", "송도", "청라", "마곡", "잠실", "목동", "상암"
    )

    /**
     * 도로명 지명에서 **앞에 붙여 쓴 지역 접두어**를 떼어 낸다 (v1.1.58) — 없으면 null.
     *
     * - `광주탄벌길` → `광주` + `탄벌길` · `용인양지로63번길` → `용인` + `양지로63번길`
     * - 띄어 쓴 `용인 양지로63번길` · `성남시 판교로` → 앞 토막의 시·군 이름 + 도로 토막
     * - `성남대로`·`광주대로`(→ `대로`) · `성남로`(→ `로`) 처럼 떼고 나면 도로 이름 꼴이 아닌 것은 떼지 않는다
     * - `내정로107번길`·`수레실길`·`중부대로` 처럼 접두어가 없으면 null
     */
    fun roadSplit(name: String?, stems: Set<String> = AREA_STEMS): RoadSplit? {
        val text = name?.trim().orEmpty()
        if (text.isEmpty()) return null
        val cleaned = text
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\[[^\]]*\]"""), " ")
        val tokens = cleaned.split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
        val idx = tokens.indexOfLast { raw ->
            val t = squeeze(raw)
            t.length >= 2 && (t.endsWith("길") || t.endsWith("로"))
        }
        if (idx < 0) return null
        val token = squeeze(tokens[idx])
        gluedRoad(token, stems)?.let { return it }
        // 앞 토막에 적힌 시·군·생활권 — `용인 양지로63번길` · `성남시 판교로` · `경기 성남시 분당구 판교로`
        for (j in idx - 1 downTo 0) {
            val s = squeeze(tokens[j])
            val stem = when {
                s in stems || s in LIVING_STEMS -> s
                s.length >= 3 && (s.endsWith("시") || s.endsWith("군") || s.endsWith("구")) &&
                    (s.dropLast(1) in stems || s.dropLast(1) in LIVING_STEMS) -> s.dropLast(1)
                else -> null
            }
            if (stem != null) return RoadSplit(stem, token)
        }
        return null
    }

    /**
     * 도로명 뿌리 — 숫자·`번길`을 뗀 도로 이름의 앞 토막 (v1.1.58).
     * `탄벌길` → `탄벌` · `양지로63번길` → `양지` · `내정로107번길` → `내정` · `대왕판교로` → `대왕판교`
     */
    fun roadStem(road: String?): String {
        var s = squeeze(road)
        if (s.endsWith("번길")) s = s.dropLast(2)
        val cut = s.indexOfFirst { it.isDigit() }
        if (cut > 0) s = s.substring(0, cut)
        return when {
            s.endsWith("길") -> s.dropLast(1)
            s.endsWith("로") -> s.dropLast(1)
            else -> s
        }
    }

    /** 붙여 쓴 도로명 토막(`광주탄벌길`)의 앞에서 시·군·생활권 접두어를 뗀다 — 아니면 null */
    private fun gluedRoad(token: String, stems: Set<String>): RoadSplit? {
        if (token.length < 5) return null
        for (cut in 3 downTo 2) {
            if (token.length - cut < 3) continue
            val head = token.substring(0, cut)
            if (head !in stems && head !in LIVING_STEMS) continue
            // `용인시양지로63번길` 처럼 시·군 글자가 끼어 있으면 함께 뗀다
            var start = cut
            if (token[start] == '시' || token[start] == '군') start += 1
            val rest = token.substring(start)
            if (!isRoadShaped(rest)) continue
            return RoadSplit(head, rest)
        }
        return null
    }

    /** 접두어를 떼고 남은 것이 **도로 이름 꼴**인지 — `탄벌길`·`양지로63번길` ✓, `대로`·`로` ✗ */
    private fun isRoadShaped(rest: String): Boolean {
        if (rest.length < 3) return false
        if (!(rest.endsWith("로") || rest.endsWith("길"))) return false
        if (rest.first() !in '가'..'힣') return false
        if (rest.any { (it !in '가'..'힣') && (it !in '0'..'9') }) return false
        // `대로`·`로`·`길` 처럼 꼬리만 남은 것은 도로 이름이 아니다 — 숫자·번길 앞 뿌리가 두 글자 이상
        return roadStem(rest).length >= 2
    }

    /**
     * **접미사 없이 쓴 동네 이름**인지 — `장호원`(= 장호원읍) · `원시`(= 원시동) · `여주가남`(= 여주 가남읍) (v1.1.36).
     *
     * 2~4글자 한글이고 `동·읍·면·리·가·역` 으로 끝나지 않으며(3글자 이상은 `시·구·군·도` 도 제외),
     * 도로명([isRoadName])도 아니면 접미사가 생략된 동네 이름으로 본다. [nameVariants] 가
     * `동·읍·면` 을 붙여 다시 물어보는 이름들과 같은 범위다.
     *
     * 실기기 제보(2026-12-22 01:11): 도착지 `장호원`(경기 이천시 장호원읍)을 찾을 때 기기 Geocoder 가
     * 같은 글자가 들어간 **사업장**(`장호원숯불갈비` · 경기 수원시 권선구 구운동)을 후보로 돌려줬고,
     * 역변환 주소(`… 구운동 …`)에 `장호원` 이 없는데도 동 이름이 없다는 이유로 걸러지지 않았다.
     * 이런 이름은 역변환 주소의 **동네 이름**([townMatchesName])과 견준다.
     */
    fun isBareTownName(name: String?): Boolean {
        val text = squeeze(name)
        if (text.length !in 2..4) return false
        if (text.any { it !in '가'..'힣' }) return false
        if (isRoadName(text)) return false
        if (text.endsWith("동") || text.endsWith("읍") || text.endsWith("면") ||
            text.endsWith("리") || text.endsWith("가") || text.endsWith("역")
        ) return false
        if (text.length >= 3 && (text.endsWith("시") || text.endsWith("구") ||
                text.endsWith("군") || text.endsWith("도"))
        ) return false
        return true
    }

    /**
     * 질의가 **주소 꼴**인지 — `경기 성남시 분당구 정자동 159-1 백궁프라자1차` · `경기 고양 덕양구 화정동` (v1.1.42).
     *
     * 주소 꼴 질의를 내장 콜밭 이름 맞춤에 넣으면 `samePlace(spot.area, 이름)` 의 앞머리 겹침이
     * 그 시의 아무 콜밭이나 같은 이름으로 만들어 버린다(실기기 12/26 `정자동` 이 판교역으로 끌려갔다).
     * 주소는 지오코딩으로 찾는다.
     */
    fun isAddressQuery(name: String?): Boolean {
        val tokens = name?.trim().orEmpty().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.size < 3) return false
        val admin = tokens.any { t ->
            t.length in 2..6 && (t.endsWith("시") || t.endsWith("군") || t.endsWith("구"))
        }
        if (!admin) return false
        return tokens.any { TOWN_TOKEN.matches(it) }
    }

    /** 주소 안의 동·읍·면·리 토막 — `정자동`·`159-1` 은 아니다 */
    private val TOWN_TOKEN = Regex("""^[가-힣]+\d*(?:동|읍|면|리|가)$""")

    /**
     * 이름 **앞머리에 박힌 동네 이름** — `정자동백궁프라자1차지하1층` → `정자동` · `이매동106-6` → `이매동` (v1.1.42).
     *
     * 실기기 제보(2026-12-27 02:43): 12/26 로지D2 콜 출발지 `정자동백궁프라자1차지하1층` 을 그대로
     * 지오코딩에 넘겼더니 기기 Geocoder 가 **서울 도심**을 돌려줘 `정자동` 핀이 서울에 찍혔다.
     * 동·읍·면 이름이 앞에 들어 있는 긴 이름은 그 동네 이름과 견줘야(주소 확인) 다른 동네를 걸러낼 수 있다.
     *
     * 이름 전체가 동네 이름 하나뿐이면(`정자동`) 빈 글자 — 그런 이름은 [isBareTownName]·`dongOf` 가 다룬다.
     */
    fun leadingTown(name: String?): String {
        val text = squeeze(name)
        if (text.length < 4) return ""
        val match = LEADING_TOWN.find(text) ?: return ""
        val town = match.groupValues[1]
        if (town.length < 2 || town.length >= text.length) return ""
        return town
    }

    /** 이름 앞머리의 `동·읍·면` 토막 — `정자동백궁…` → `정자동`, `이매동106-6` → `이매동` */
    private val LEADING_TOWN = Regex("""^([가-힣]{1,5}(?:동|읍|면))""")

    /**
     * 접미사 없는 동네 이름 [name] 이 역변환 주소에서 뽑은 동네 이름 [town] 과 같은 곳인지 (v1.1.36).
     *
     * - `장호원` ↔ `장호원읍` · `판교` ↔ `판교동` · `원시` ↔ `원시동` → town 이 name 으로 시작
     * - `여주가남` ↔ `가남읍` — name 이 동네 뿌리(`가남`)로 끝남 (붙여 쓴 `시·군 + 읍·면`)
     * - `장호원` ↔ `구운동` → false (사업장 이름에 `장호원` 이 있어도 그 동네가 아니다)
     */
    fun townMatchesName(name: String?, town: String?): Boolean {
        val a = squeeze(name)
        val t = squeeze(town)
        if (a.isEmpty() || t.isEmpty()) return false
        if (t == a || t.startsWith(a)) return true
        // 동네 이름 꼬리표 한 글자만 떼어 본다 — `사동리` → `사동`(trimEnd 로는 `사` 까지 지워진다)
        val hasTail = t.endsWith("동") || t.endsWith("읍") || t.endsWith("면") || t.endsWith("리")
        val root = if (hasTail) t.dropLast(1) else t
        return root.length >= 2 && root != t && a.endsWith(root)
    }

    /**
     * 역변환 주소 [area] 안에 [town] 과 같은 이름의 동네 토막이 들어 있는지 (v1.1.36).
     *
     * `… 경기도 이천시 대월면 사동리 1` ↔ `사동` → true (`사동리`). 도로 이름(`사동로`)은 동네가 아니다.
     * [PlaceNormalizer.dongOf] 는 주소에서 **처음 만난** 동·읍·면만 돌려주므로(`대월면`), 읍·면 아래
     * `리` 이름(`사동리`)으로 견주는 이름은 주소 토막 전체를 본다.
     */
    fun addressHasTown(area: String?, town: String?): Boolean {
        val t = squeeze(town)
        if (t.isEmpty()) return false
        val tokens = area.orEmpty().split(Regex("""[\s,()\[\]{}·/]+"""))
        return tokens.any { raw ->
            val tok = squeeze(raw)
            if (tok.length < 2) return@any false
            if (tok.endsWith("로") || tok.endsWith("길")) return@any false
            tok == t || (tok.startsWith(t) && tok.length <= t.length + 1)
        }
    }

    /** `용인시` + `남사` → `용인시 남사` (이미 들어 있으면 그대로) */
    fun qualified(region: String?, name: String): String? {
        val r = squeeze(region)
        val n = squeeze(name)
        if (n.isEmpty()) return null
        if (r.isEmpty()) return null
        // v1.1.50 — 이미 시·군·구가 적힌 주소 꼴 이름(`경기 남양주시 다산동`)에 다른 시를 앞에 붙이지 않는다
        if (adminHints(name).isNotEmpty()) return null
        if (n.contains(r) || r.contains(n)) return name
        return "$region $name"
    }

    // ============================================================ v1.1.50 — 주소의 시·군·구 단서
    // 실기기 제보(2026-12-29 04:34, 하루 운행 리포트 ⑥ `창곡동 → 다산동` 카카오T 14.6km 44,000원):
    //  `다산동` 은 경기 남양주시 다산동과 서울 중구 다산동이 같은 이름이다. 콜카드에 `경기 남양주시`
    //  주소가 있었는데도 역변환 주소 확인([ReportPlaceResolver.checkCandidate])이 **동 이름(다산동)만**
    //  견주어 서울 중구 다산동 후보를 "확인됨"으로 통과 시켰고, 출발지(창곡동)에 살짝 더 가까운 서울이 그려졌다
    //  (사용자: `"창곡에서다산이 남양주다"` · `"주소있는건주소로매치안돼?"`).
    //  이제 이름에 시·도·시·군·구가 적혀 있으면 그 행정 지역이 맞는지 먼저 견준다.

    /** 시·도 단신 이름 — `경기`·`서울`·`충남` 처럼 짧게 적은 머리 */
    private val PROVINCES = setOf(
        "서울", "경기", "인천", "부산", "대구", "광주", "대전", "울산", "세종",
        "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주"
    )

    /**
     * **도 단위 시·도 뿌리** — `경기 고산동` 처럼 시·군을 가리지 못하는 질의를 만들지 않으려고 쓴다 (v1.1.51).
     * `서울`·`부산`·`광주` 같은 광역시 단신 이름은 시 이름이기도 해서 넣지 않는다.
     */
    private val DO_PROVINCES = setOf("경기", "강원", "충북", "충남", "전북", "전남", "경북", "경남")

    /**
     * 광역시 이름과 겹치는 시·군 뿌리 → 그 시·군이 실제로 있는 도 (v1.1.52).
     *
     * `광주` 는 **광주광역시**와 **경기도 광주시**가 같은 이름이다. `광주 고산동`·`광주시 고산동` 만 물으면
     * 기기 Geocoder 가 광주광역시로 해석해 120km 컷([MAX_REACH_KM])에 걸려 버릴 수 있어, 도까지 붙인 질의
     * (`경기 광주시 고산동`·`경기도 광주시 고산동`)를 함께 묻는다. 지금은 겹치는 뿌리가 `광주` 하나뿐이다.
     */
    private val PROVINCE_OF_AMBIGUOUS: Map<String, String> = mapOf("광주" to "경기")

    /**
     * 붙여 쓴 시·군·구 접두어를 알아볼 때 쓰는 **시·군·구 뿌리 집합** (v1.1.51).
     *
     * 앱 내장 콜밭(`res/raw/callspots.tsv`)의 `city`/`area` 값(`경기 광주시`·`서울 강남구`·`경기 가평군`)에서
     * 끝 행정 글자를 뗀 뿌리와 시·도 단신 이름을 모은 것이다. 콜마너 `고객정보` 주소처럼
     * `광주고산동`·`용인구갈동`·`남양주별내동` 처럼 띄어쓰기·`시` 없이 붙어 온 이름에서 시·군·구 단서를 꺼내는 데 쓴다.
     * 내장 콜밭 목록에 새 시·군이 생기면 이 목록에도 넣어야 한다 — ReportPlaceResolverTest 가 검사한다.
     */
    val AREA_STEMS: Set<String> = setOf(
        "가평", "강남", "강서", "강북", "강원", "강화", "강릉", "계룡", "계양", "경기",
        "경남", "경북", "경주", "고양", "공주", "과천", "관악", "광명", "광산", "광주",
        "광진", "구리", "구로", "구미", "군산", "군포", "금천", "기장", "김제", "김천",
        "김포", "김해", "나주", "남동", "남양주", "남해", "노원", "논산", "달서", "당진",
        "대구", "대덕", "대전", "도봉", "동대문", "동두천", "동래", "동작", "마포", "미추홀",
        "목포", "무안", "밀양", "보령", "부산", "부산진", "부여", "부천", "부평", "사상",
        "사하", "서귀포", "서대문", "서산", "서울", "서초", "서해", "성남", "성북", "세종",
        "속초", "송파", "수성", "수영", "수원", "순천", "시흥", "아산", "안산", "안성",
        "안양", "양산", "양양", "양주", "양천", "양평", "여수", "여주", "연수", "연제",
        "영등포", "영양", "예산", "오산", "용산", "용인", "울산", "원주", "유성", "은평",
        "음성", "의왕", "의정부", "이천", "익산", "인천", "전남", "전북", "전주", "제주",
        "제천", "종로", "중랑", "증평", "진주", "진천", "창원", "천안", "청양", "청주",
        "춘천", "충남", "충북", "충주", "태안", "파주", "평창", "평택", "포천", "포항",
        "하남", "합천", "해운대", "홍성", "홍천", "화성", "횡성"
    )

    /**
     * 공백·`.`으로 나눈 토막이 4~8글자·숫자 없음·`동|읍|면` 으로 끝나면 꼬리 앞 머리(2~3글자) 중
     * [stems] 에 있는 **가장 긴 것**을 시·군·구 단서로 꺼낸다 (v1.1.51).
     *
     * 실기기 제보(2026-12-29 05:19 콜마너 `용인구갈동 → 고산동`, 사용자 `"광주고산동인데"`):
     * `고객정보` 주소가 `광주고산동.오포자이디오브4블록405동|` 처럼 시·군과 동 이름이 붙어 오면
     * 공백 토막은 `동` 으로 끝나 [adminHints] 가 단서를 하나도 못 잡았고, 동 이름(`고산동`)만 견준
     * 주소 확인이 의정부시 고산동(고산지구)을 "확인됨"으로 통과시켰다.
     *
     * - `광주고산동` → `광주` (`광주고` ✗) · `용인구갈동` → `용인` · `남양주별내동` → `남양주` · `의정부민락동` → `의정부`
     * - `구리인창동` → `구리` · `성남정자동` → `성남` · `수원영통동` → `수원` · `화성반송동` → `화성` · `고양일산동` → `고양`
     * - `정자동백궁프라자1차지하1층`·`이매동106-6`(숫자) → 없음 · `힐튼호텔서울판교`(동으로 안 끝남) → 없음
     */
    fun gluedHints(name: String?, stems: Set<String> = AREA_STEMS): List<String> {
        val text = name?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        text.split(Regex("""[\s.\[\]()·,/>]+""")).forEach { raw ->
            val token = raw.trim('|', '\'', '"', '*', '#', '^', '-', ':', ';')
            if (token.length !in 4..8) return@forEach
            if (token.any { it.isDigit() } || token.any { it !in '가'..'힣' }) return@forEach
            if (!token.endsWith("동") && !token.endsWith("읍") && !token.endsWith("면")) return@forEach
            // 꼬리(동네) 앞 머리 — 3글자(남양주·의정부)부터 보고, 없으면 2글자(광주·용인·구리)
            for (cut in 3 downTo 2) {
                if (token.length - cut < 2) continue
                val head = token.substring(0, cut)
                if (head in stems) {
                    out.add(head)
                    break
                }
            }
        }
        return out.toList()
    }

    /**
     * 이름에 적힌 **시·도·시·군·구 토막** — `경기 남양주시 다산동 4152-1` → [`경기`, `남양주시`] (v1.1.50).
     *
     * 띄어 쓴 토막 중 행정 단위로 끝나는 것만 모은다 (`시`·`군`·`구`·`도`·`특별시`·`광역시`).
     * 동·읍·면 이름 토막(`다산동`)은 넣지 않는다 — 동명이인을 가르는 단서가 바로 이 시·군·구다.
     * v1.1.51 — 띄어쓰기·`시` 없이 붙어 온 시·군·구 접두어([gluedHints], `광주고산동` → `광주`)도 함께 돌려준다.
     */
    fun adminHints(name: String?, stems: Set<String> = AREA_STEMS): List<String> {
        val text = name?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val tokens = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val out = ArrayList<String>(4)
        tokens.forEach { raw ->
            val token = squeeze(raw).trim(',', '.', '(', ')')
            if (token.length < 2) return@forEach
            val admin = token.length in 2..7 && (
                token.endsWith("시") || token.endsWith("군") || token.endsWith("구") ||
                    token.endsWith("도") || token.endsWith("특별시") || token.endsWith("광역시")
                )
            if (admin || token in PROVINCES) out.add(token)
        }
        gluedHints(text, stems).forEach { hint -> if (hint !in out) out.add(hint) }
        // v1.1.58 — 도로명 앞에 붙여 쓴 시·군 접두어(`광주탄벌길` → `광주`)도 단서다
        roadSplit(name, stems)?.let { split ->
            if (adminStems(out).none { it == split.hint }) out.add(split.hint)
        }
        return out.distinct()
    }

    /**
     * 이름에 적힌 시·군·구 단서([adminHints])와 동네 이름 [town] 을 합쳐 지오코더에 다시 물어볼 질의를 만든다 (v1.1.51).
     *
     * `광주고산동.오포자이디오브4블록405동` + `고산동` → [`광주 고산동`, `광주시 고산동`].
     * 붙여 쓴 접두어에서 꺼낸 단서(`광주`)에는 `시` 가 빠져 있어 기기 Geocoder 가 `광주고산동…` 원문만으로는
     * 의정부 고산동만 돌려준다. 시·군을 띄어 쓴 꼴과 행정 접미사를 붙인 꼴을 함께 만들어 후보를 확보한다.
     * 도 단위 뿌리(`경기`)만 있는 이름은 시·군을 가리지 못하므로 건너뛴다.
     *
     * v1.1.52 — `광주` 처럼 광역시와 이름이 겹치는 시·군은 도까지 붙인 질의(`경기 광주시 고산동`·
     * `경기도 광주시 고산동`)도 함께 만든다 — `광주 고산동` 이 광주광역시로 해석돼 120km 컷에 걸려 버릴 수 있다.
     * 이름에 `광주광역시` 처럼 광역시를 분명히 적은 이름은 도를 붙이지 않는다.
     */
    fun hintTownQueries(name: String?, town: String): List<String> {
        val t = town.trim()
        if (t.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        adminHints(name).forEach { hint ->
            val h = squeeze(hint)
            val stem = adminStems(listOf(h)).firstOrNull() ?: return@forEach
            if (stem in DO_PROVINCES) return@forEach
            out.add("$stem $t")
            when {
                h.endsWith("시") || h.endsWith("군") || h.endsWith("구") ||
                    h.endsWith("특별시") || h.endsWith("광역시") -> out.add("$h $t")
                else -> out.add("${stem}시 $t")
            }
            // v1.1.52 — 광역시 이름과 겹치는 시·군(`광주` = 광주광역시 ↔ 경기도 광주시)은 도까지 붙여 함께 묻는다
            val province = PROVINCE_OF_AMBIGUOUS[stem]
            if (province != null && h != "${stem}광역시") {
                out.add("$province ${stem}시 $t")
                out.add("${province}도 ${stem}시 $t")
            }
        }
        out.removeAll { squeeze(it) == squeeze(name) || it == t }
        return out.toList()
    }

    /** 역변환 주소에 시·도·시·군·구가 적혀 있는지 — 견줄 기준이 있는지 */
    fun areaHasAdmin(area: String?): Boolean = adminHints(area).isNotEmpty()

    /** 시·도·시·군·구 힌트에서 끝 행정 글자를 뗀 뿌리 — `남양주시` → `남양주`, `경기도` → `경기` (v1.1.50) */
    fun adminStems(hints: List<String>): List<String> = hints.map { raw ->
        val h = squeeze(raw)
        when {
            h.endsWith("특별시") || h.endsWith("광역시") -> h.dropLast(3)
            h.endsWith("도") || h.endsWith("시") || h.endsWith("군") || h.endsWith("구") -> h.dropLast(1)
            else -> h
        }
    }.filter { it.length >= 2 }.distinct()

    /**
     * 역변환 주소가 이름에 적힌 시·도·시·군·구와 맞는지 (v1.1.50).
     *
     * `경기도` ↔ `경기`, `남양주시` ↔ `남양주` 처럼 끝 행정 글자 한둘을 뺀 뿌리로도 견준다.
     * `경기도 남양주시 다산동` 은 [`경기`, `남양주시`] 와 `true`, `서울특별시 중구 다산동` 은 `false` 다.
     */
    fun regionMatchesHint(area: String?, hints: List<String>): Boolean {
        val tight = squeeze(area)
        if (tight.isEmpty() || hints.isEmpty()) return false
        return hints.all { hint ->
            val h = squeeze(hint)
            if (tight.contains(h)) return@all true
            val stem = when {
                h.endsWith("특별시") || h.endsWith("광역시") -> h.dropLast(3)
                h.endsWith("도") || h.endsWith("시") || h.endsWith("군") || h.endsWith("구") -> h.dropLast(1)
                else -> h
            }
            stem.length >= 2 && tight.contains(stem)
        }
    }

    /** 위경도가 정상 범위인지 — Geocoder 가 0,0 을 줄 때가 있다 */
    fun plausible(lat: Double, lng: Double): Boolean =
        !lat.isNaN() && !lng.isNaN() && abs(lat) <= 90.0 && abs(lng) <= 180.0 && !(lat == 0.0 && lng == 0.0)

    /** 각도(라디안) — 테스트·디버그용 최소 계산 (현재는 안 쓴다) */
    @Suppress("unused")
    fun bearingDegrees(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val dLng = Math.toRadians(bLng - aLng)
        val y = sin(dLng) * cos(Math.toRadians(bLat))
        val x = cos(Math.toRadians(aLat)) * sin(Math.toRadians(bLat)) -
            sin(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }
}
