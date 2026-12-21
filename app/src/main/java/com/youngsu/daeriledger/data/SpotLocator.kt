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

    private val WHITESPACE = Regex("""\s+""")

    /** 시·도 이름 — 주소 꼴 콜밭 이름의 머리 */
    private val PROVINCES = setOf(
        "서울", "경기", "인천", "부산", "대구", "광주", "대전", "울산", "세종",
        "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주"
    )

    /** 주소 안의 동·읍·면·리 토막 — `경기 안산시 단원구 화정동 316-2` 의 `화정동` */
    private val AREA_TOKEN = Regex("""^[가-힣]+\d*(?:동|읍|면|리)$""")

    /**
     * 콜밭 이름이 **주소**인지 — `경기 안산시 단원구 화정동 316-2` (v1.1.8).
     *
     * `callspots.tsv` 의 `기사 추천` 목록은 이름 칸에 주소를 그대로 담은 줄이 절반 가까이 된다.
     * 주소는 **동 이름 하나로 견주면 안 된다** — `화정동` 은 고양시 덕양구에도, 안산시 단원구에도 있어서
     * 실기기 제보(2026-12-14 04:26)의 `청담동 → 화정동`(경기 고양 덕양구) 콜이 이 줄에 끌려가
     * **안산 화정동**에 찍혔다 (사용자: `"여기화정이 고양시화정이거든"`).
     */
    fun isAddressName(name: String): Boolean {
        val tokens = name.trim().let { if (it.isEmpty()) emptyList() else it.split(WHITESPACE) }
        if (tokens.isEmpty()) return false
        // `경기 …`·`서울 …` 로 시작하는 주소
        if (tokens.first() in PROVINCES) return true
        // 시·도를 빼고 적은 주소 — `안산시 단원구 화정동 316-2`
        val admin = tokens.any { it.endsWith("시") || it.endsWith("군") || it.endsWith("구") }
        val area = tokens.any { AREA_TOKEN.matches(it) }
        val jibeon = tokens.last().lastOrNull()?.isDigit() == true
        return admin && area && jibeon
    }

    /**
     * 콜밭 이름이 지명과 **같은 곳**인지 — 주소 꼴 이름은 글자 그대로 같을 때만 같은 곳으로 본다 (v1.1.8).
     *
     * 주소를 [PlaceNormalizer.samePlace] (동 단위 견주기)로 보면 `경기 안산시 단원구 화정동 316-2` 와
     * `화정동` 이 "같은 곳"이 되어 다른 시의 동명이인에 붙는다.
     */
    private fun sameSpotName(spot: Hotspot, name: String): Boolean {
        if (isAddressName(spot.name)) return norm(spot.name) == norm(name)
        return PlaceNormalizer.samePlace(spot.name, name) || PlaceNormalizer.samePlace(spot.area, name)
    }

    /**
     * 이름이 **서로를 담고 있어** 같은 곳으로 볼 수 있는지 — 주소 꼴 콜밭 이름은 쓰지 않는다 (v1.1.8).
     *
     * 이름 칸에 주소가 들어 있는 줄은 `이화정육식당`·`고양 화정` 처럼 **지명 이름**이 아니므로
     * 글자 일부가 겹친다고 그 자리로 정하지 않는다. 부르는 쪽이 후보로 모아 기준점과 견줄 때 쓴다.
     */
    fun looseNameMatch(spot: Hotspot, name: String): Boolean {
        val needle = norm(name)
        if (needle.isEmpty()) return false
        if (isAddressName(spot.name)) return false
        val spotName = norm(spot.name)
        if (spotName.isEmpty() || !(spotName.contains(needle) || needle.contains(spotName))) return false
        // 동 이름 하나뿐인 지명(`삼성동`)은 **그 이름을 담고 있는 콜밭**(`카카오T 삼성동주차장`)만 같은 곳으로
        //  본다 — `삼성`(강동 상일동 콜밭) 같은 짧은 저장 이름이 강남 `삼성동` 을 가로채지 않게 (v1.1.11)
        if (PlaceNormalizer.isBareAreaName(name)) {
            return spotName.contains(needle) || PlaceNormalizer.dongOf(spot.name) == needle
        }
        return true
    }

    /**
     * 로컬 콜밭 목록에서 **이름이 같은** 자리만 찾는다 — 주소 꼴 이름은 글자가 같을 때만 (v1.1.8).
     * 여러 곳이 이름을 담고 있으면 첫 줄을 돌려준다(부르는 쪽이 [looseNameMatch] 로 후보를 모아 고른다).
     */
    fun exactSpot(spots: List<Hotspot>, name: String): Hotspot? {
        if (norm(name).isEmpty()) return null
        return spots.firstOrNull { spot -> sameSpotName(spot, name) }
    }

    /**
     * 로컬 콜밭 목록에서 같은 이름의 자리를 찾는다.
     *
     * 1) 이름·지역이 **같은 곳**(v1.1.8 — 주소 꼴 이름은 글자가 같을 때만) → 2) 공백을 뺀 글자가 **서로를 담고 있는 곳**
     * (주소 꼴 이름은 제외). 둘 다 없으면 null.
     */
    fun fromKnownSpots(spots: List<Hotspot>, name: String): Hotspot? {
        exactSpot(spots, name)?.let { return it }
        return spots.firstOrNull { spot -> looseNameMatch(spot, name) }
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
     * 좌표의 **주소 글자** (`경기도 용인시 처인구 포곡읍 전대리 …`) — 좌표가 어느 동네인지 확인할 때 쓴다 (v1.1.18).
     *
     * 저장된 GPS 가 그 칸의 지명 자리에 있는지 견주려면 **거리만으로는 부족하다** — 실기기 제보
     * (2026-12-15 03:48, `구갈동 → 포곡읍`)에서 손님을 내려 준 뒤 북쪽으로 달린 자리(기흥구 보정동 쪽)가
     * 넓은 읍(`포곡읍`)의 후보에서 10km 안이라는 이유로 통과했다. 좌표의 실제 주소를 읽어 그 지명의
     * 동·읍·면과 견주면 거리와 상관없이 가려낼 수 있다. 기기 `Geocoder`(무료)만 쓰고, 실패하면 null.
     * 네트워크를 타므로 워커 스레드에서만 부른다.
     */
    fun addressOf(context: Context, lat: Double, lng: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = runCatching { Geocoder(context, Locale.KOREA) }.getOrNull() ?: return null
        val found = runCatching { geocoder.getFromLocation(lat, lng, 1) }.getOrNull()
        val address = found?.firstOrNull() ?: return null
        val parts = listOfNotNull(
            address.getAddressLine(0),
            address.adminArea,
            address.locality,
            address.subAdminArea,
            address.subLocality,
            address.thoroughfare
        ).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.joinToString(" ").ifEmpty { null }
    }

    /**
     * 좌표의 **시·군(·구) 이름** (`용인시` · `성남시 분당구`) — 권역을 벗어난 지명을 `용인시 남사` 처럼
     * 다시 찾을 때 쓴다 (v1.1.1). 과벙하면 null.
     *
     * v1.1.35 — 예전에는 subAdminArea(구)만 있으면 구만 돌려줘 `분당구 내정로107번길` 처럼 물었다.
     *  시·군과 구를 함께(`성남시 분당구`) 돌려 도로명 재질의가 실제 주소와 맞게 한다.
     */
    fun geocodeRegion(context: Context, lat: Double, lng: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = runCatching { Geocoder(context, Locale.KOREA) }.getOrNull() ?: return null
        val found = runCatching { geocoder.getFromLocation(lat, lng, 1) }.getOrNull()
        val address = found?.firstOrNull() ?: return null
        val sub = address.subAdminArea?.trim().orEmpty()
        val loc = address.locality?.trim().orEmpty()
        val admin = address.adminArea?.trim().orEmpty()
        val parts = ArrayList<String>(2)
        when {
            loc.isNotEmpty() && loc != admin -> parts.add(loc)
            admin.isNotEmpty() -> parts.add(admin)
        }
        if (sub.isNotEmpty() && parts.none { it.contains(sub) }) parts.add(sub)
        if (parts.isNotEmpty()) return parts.joinToString(" ")
        // 시·군·구 칸이 비어 있으면 예전처럼 아무 행정 이름이나 있는 것부터
        return listOf(sub, loc, admin).firstOrNull { it.isNotEmpty() }
    }
}
