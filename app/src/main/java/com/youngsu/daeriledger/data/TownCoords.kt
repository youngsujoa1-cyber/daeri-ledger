package com.youngsu.daeriledger.data

import android.content.Context
import com.youngsu.daeriledger.R

/**
 * 전국 **법정동·읍·면 5,070곳**의 중심 좌표표 (v1.1.53).
 *
 * 하루 운행 리포트(`ReportPlaceResolver.townPoint`)가 지명을 좌표로 바꿀 때, 기기 `Geocoder` 를 타기
 * **전에** 이 표로 먼저 찾는다 — 지하·비행기모드·지오코딩 실패에서도 `경기 광주시 고산동` 처럼 정확히 찍는다.
 *
 * - 파일: `res/raw/towns.tsv` — 6열 탭 구분, 헤더 없음, 5,070행
 *   `시도short \t 시군구 \t 읍면동 \t 위도 \t 경도 \t 반경km`
 *   예) `경기\t광주시\t고산동\t37.37344\t127.22186\t2.559`
 * - 자료: **dongnae-kr 2026.11.2** (PyPI, MIT) 의 `dongnaeKR_261102.csv` 에서 리(`…리`) 행을 빼고
 *   시도를 짧은 이름(`경기`·`서울`…)으로 맞춘 것. 라이선스 고지는 `docs/THIRD_PARTY_NOTICES.md`.
 * - `callspots.tsv` 와 같은 방식이다 — 처음 한 번만 읽어 두고(약 271KB, 수 ms) 같은 목록을 돌려준다.
 */
object TownCoords {

    /** 법정동 한 곳 — `경기 / 광주시 / 고산동 / 37.37344 / 127.22186 / 2.559km` */
    data class Town(
        val sido: String,
        val sgg: String,
        val town: String,
        val lat: Double,
        val lng: Double,
        val radiusKm: Double
    )

    /**
     * 이름별 조회표 — 한 벌의 [Town] 목록에서 한 번만 만든다.
     *
     * @property byTown `squeeze(동)` → 그 이름의 행들 (`고산동` → 경기 광주시·경기 의정부시 2행)
     * @property byKey `squeeze(시도 + 시군구 + 동)` → 그 한 곳 (`경기광주시고산동`)
     * @property byGroup `~가` 로 갈린 동의 접두 이름 → 행들 (`성수동` → 성수동1가·성수동2가)
     */
    class Index(
        val towns: List<Town>,
        val byTown: Map<String, List<Town>>,
        val byKey: Map<String, Town>,
        val byGroup: Map<String, List<Town>>
    ) {
        val isEmpty: Boolean get() = byKey.isEmpty()

        /** 동 이름 하나로 찾기 — 같은 이름 그대로, 없으면 `~가` 접두 그룹(`성수동` → 성수동1가/2가) */
        fun find(town: String): List<Town> {
            val key = squeeze(town)
            if (key.isEmpty()) return emptyList()
            byTown[key]?.let { return it }
            byGroup[key]?.let { return it }
            return emptyList()
        }

        /** 시·도·시·군·구·동을 띄어 쓰지 않고 붙여 쓴 전체 이름(`경기광주시고산동`) */
        fun exact(name: String): Town? {
            val key = squeeze(name)
            if (key.isEmpty()) return null
            return byKey[key]
        }
    }

    @Volatile
    private var cache: List<Town>? = null

    @Volatile
    private var indexCache: Index? = null

    /** `~가` 로 갈린 법정동 — `성수동1가` → `성수동`, `중앙로2가` → `중앙로` */
    private val GA_TAIL = Regex("""^(.+?)(\d+)가$""")

    /** 내장표 한 벌 — 처음 한 번만 파일을 읽는다 */
    fun all(context: Context): List<Town> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val loaded = loadRaw(context)
            cache = loaded
            return loaded
        }
    }

    /** 내장표의 조회표 — 앱 전체에서 한 벌만 만들어 돌려준다 */
    fun index(context: Context): Index {
        val towns = all(context)
        indexCache?.let { if (it.towns === towns) return it }
        synchronized(this) {
            indexCache?.let { if (it.towns === towns) return it }
            val built = build(towns)
            indexCache = built
            return built
        }
    }

    /** 목록 한 벌로 조회표를 만든다 — 테스트가 주입한 표에도 같은 규칙을 쓴다 */
    fun build(towns: List<Town>): Index {
        val byTown = HashMap<String, ArrayList<Town>>(towns.size * 2)
        val byKey = HashMap<String, Town>(towns.size * 2)
        val byGroup = HashMap<String, ArrayList<Town>>(256)
        towns.forEach { t ->
            val name = squeeze(t.town)
            if (name.isEmpty()) return@forEach
            byTown.getOrPut(name) { ArrayList(2) }.add(t)
            byKey[squeeze(t.sido + t.sgg + name)] = t
            val ga = GA_TAIL.matchEntire(name)
            if (ga != null) {
                val base = ga.groupValues[1]
                byGroup.getOrPut(base) { ArrayList(4) }.add(t)
            }
        }
        return Index(towns, byTown, byKey, byGroup)
    }

    /** 도 이름의 줄인 꼴 — `전라북도` → `전북` (towns.tsv 의 시도short 와 같은 이름) */
    private val PROVINCE_SHORT: Map<String, String> = mapOf(
        "경기도" to "경기", "강원도" to "강원", "충청북도" to "충북", "충청남도" to "충남",
        "전라북도" to "전북", "전라남도" to "전남", "경상북도" to "경북", "경상남도" to "경남",
        "제주도" to "제주"
    )

    /**
     * 이 법정동 행이 이름에 적힌 **시·도·시·군·구 단서** [hint] 와 맞는 자리인지 (v1.1.53).
     *
     * `경기`·`광주`·`광주시`·`남양주시`·`성남시`·`분당구` 같은 토막을 시·도(`sido`)와 시·군·구(`sgg`)에
     * 견준다.
     * - `광주광역시`·`서울특별시` 같은 **광역시·특별시는 시·도에만** 견준다 — 이걸 시·군·구 글자로도 보면
     *   `광주광역시` 가 경기 광주시(sgg `광주시`)에 맞아 버린다
     * - `경기도` 같은 도 이름은 시·도에만 (`전라북도` → `전북` 처럼 줄인 꼴도 함께 본다)
     * - 끝 행정 글자가 붙은 시·군·구(`광주시`·`남양주시`·`분당구`)는 뗀 뿌리로 시·군·구에 견주고, 시 이름이면
     *   시·도에도 견준다(`서울시`) — `중구`·`동구` 처럼 두 글자 단서는 뿌리가 한 글자가 되므로 단서 그대로 본다
     * - 접미사 없는 단서(`광주`·`용인`·`경기`)는 시·도·시·군·구에 견준다 — `광주` 는 경기 광주시(sgg `광주시`)에
     *   맞고 경기 의정부시(sgg `의정부시`)에는 맞지 않는다
     */
    fun matchesHint(town: Town, hint: String): Boolean {
        val h = squeeze(hint)
        if (h.isEmpty()) return false
        val sido = squeeze(town.sido)
        val sgg = squeeze(town.sgg)
        if (h.endsWith("특별시") || h.endsWith("광역시")) {
            val root = h.dropLast(3)
            return sido == h || sido == root
        }
        if (h.endsWith("도")) {
            val root = h.dropLast(1)
            val short = PROVINCE_SHORT[h]
            return sido == h || sido == root || (short != null && sido == short)
        }
        if (h.endsWith("시") || h.endsWith("군") || h.endsWith("구")) {
            val root = h.dropLast(1)
            val stem = if (root.length >= 2) root else h
            if (sgg == h || sgg == stem || sgg.startsWith(stem) || sgg.contains(stem)) return true
            // `서울시`·`부산시` 처럼 시·도 이름에 `시` 를 붙여 쓴 경우
            return h.endsWith("시") && sido == stem
        }
        return sido == h || sgg == h || sgg.startsWith(h) || sgg.contains(h)
    }

    private fun squeeze(text: String?): String = text?.replace(" ", "")?.trim().orEmpty()

    /** towns.tsv 한 줄: 시도short · 시군구 · 읍면동 · 위도 · 경도 · 반경km */
    private fun loadRaw(context: Context): List<Town> {
        val out = ArrayList<Town>(5200)
        runCatching {
            context.applicationContext.resources.openRawResource(R.raw.towns)
                .bufferedReader()
                .useLines { lines ->
                    for (line in lines) {
                        if (line.isBlank()) continue
                        val p = line.split('\t')
                        if (p.size < 6) continue
                        val sido = p[0].trim()
                        val sgg = p[1].trim()
                        val town = p[2].trim()
                        val lat = p[3].toDoubleOrNull() ?: continue
                        val lng = p[4].toDoubleOrNull() ?: continue
                        val radius = p[5].toDoubleOrNull() ?: 0.0
                        if (sido.isEmpty() || town.isEmpty()) continue
                        out.add(Town(sido, sgg, town, lat, lng, radius))
                    }
                }
        }
        return out
    }
}
