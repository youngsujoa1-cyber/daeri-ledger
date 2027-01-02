package com.youngsu.daeriledger.data

/**
 * 장소 글자에서 **동 단위 이름만** 뽑아 두 콜이 같은 동네인지 견주는 곳 (v1.0.40).
 *
 * 실기기 제보(2026-12-02 01:13): 카카오T 잡은 콜이 `오늘 운행` 에 1분 차이로 두 건 들어갔다.
 * 콜 앱 화면에 따라 같은 콜의 도착지가 `신현동` 으로도, `경기 광주시 신현동 504-13` 으로도 읽혀
 * `떴던 콜` 에 두 줄이 생겼고, 사용자가 두 줄을 모두 장부에 넣으면서 기록이 두 건이 된 것이다.
 * 주소 상세도만 다른 같은 콜을 알아보려면 **동 단위 이름**까지 줄여 견줘야 한다.
 *
 * - `경기 광주시 신현동 504-13` → `신현동`
 * - `경기 하남시 덕풍동 카/하남덕풍동하남양꼬치` → `덕풍동`
 * - `서울 강남구 청담동` → `청담동`
 * - `을지로3가` → `을지로3가` · `용인시 처인구 백암면 박곡리` → `백암면` (앞에서 처음 만난 동네 이름)
 * - 동을 못 찾으면(도로명만·건물명만) **빈 글자** — 부르는 쪽이 `빈 글자는 견주지 않는다` 로 쓴다
 *
 * `리` 는 `카카오T 대리` 처럼 프로그램 이름 끝에도 붙어서, 앞 글자가 두 자 이상일 때만 동으로 본다
 * (`태평리` ○ · `대리` ✗). `RideListLabel.shortPlace` 와 같은 규칙을 쓰므로 목록에 보이는 이름과
 * 중복 판정이 어긋나지 않는다.
 *
 * 실기기 제보(2026-12-02 02:07~02:10): 도착지가 `경기 용인시 처인구 ...` 처럼 **말줄임(`...`)으로 잘려**
 * 읽히면 동 이름(`처인구` 는 `구` 라 동이 아니다)을 못 찾아 빈 글자가 되고, 부르는 쪽이 `빈 글자는 견주지
 * 않는다` 로 넘겨 같은 콜이 네 건까지 장부에 들어갔다. 그래서 동을 못 찾는 글자는 [samePlace] 가
 * **말줄임을 떼고 남은 글자**로 견준다 (v1.0.41).
 */
object PlaceNormalizer {

    /** 행정동·법정동 꼬리표 — `정자동`·`덕풍동`·`성내3동`·`송도동` */
    private val DONG_TOKEN = Regex("""^[가-힣]+\d*(?:동|읍|면)$""")

    /** `리` 는 앞 글자가 두 자 이상이어야 한다 — `대리`(프로그램 이름)를 동으로 읽지 않기 위해 */
    private val RI_TOKEN = Regex("""^[가-힣]{2,}\d*리$""")

    /** `가` 는 번지가 붙은 자리 이름만 — `종로1가`·`을지로3가` (`국가` 같은 낱말 방지) */
    private val GA_TOKEN = Regex("""^[가-힣]+\d+가$""")

    /**
     * **로지·콜마너 카드의 생활권 약칭 — `동` 을 빼고 적는 짧은 지역 이름** (v1.1.48).
     *
     * 실기기 제보(2026-12-28 19:31·21:35): `정자동 → 운중동`(로지 상세)으로 잡은 `30,000원` 콜을
     * 2시간 4분 뒤 같은 앱 카드가 **`분당정자 → 분당운중동.산운1단…`** 으로 다시 보여 줬다. 카드에는
     * 고유 번호(발주사 이용개시번호·오더번호)가 없어 [SeenCallStore.findDrivenTwin] 의 24시간 fallback
     * (상세 주소 대신 동 이름으로 견주는 규칙)으로 넘어갔는데, [dongOf] 가 `분당정자` 를 동으로
     * 읽지 못해 `정자동` ↔ `분당정자` 가 다른 곳이 되어 같은 콜이 장부에 한 건 더 들어갔다.
     *
     * 그래서 **견주기([dongOf])에서만** 이 약칭을 동 이름으로 풀어 준다 — [shortArea] 의 표시 글자는
     * 종전처럼 `분당정자` 그대로 둔다(장부 카드·기존 표시 규칙 보존).
     *
     * 분당권에서 같은 꼴(`분당`+동 이름 두 글자)으로 헷갈림 없이 풀리는 것만 넣는다.
     */
    private val AREA_ALIASES = mapOf(
        "분당정자" to "정자동",
        "분당운중" to "운중동",
        "분당서현" to "서현동",
        "분당수내" to "수내동",
        "분당야탑" to "야탑동",
        "분당이매" to "이매동",
        "분당백현" to "백현동",
        "분당금곡" to "금곡동",
        "분당구미" to "구미동",
        "분당삼평" to "삼평동",
        "분당판교" to "판교동",
        "분당동판교" to "판교동"
    )

    /**
     * 낱말을 끊는 글자 — 띄어쓰기·가운데점·슬래시·쉼표·괄호·화살표·`>` (v1.1.41).
     *
     * 로지 `상세배차정보` 출발지 칸은 경유지를 `>` 로 이어 보낸다 — `정자동백궁프라자1차지하1층>이매동106-6>`.
     * `>` 를 끊는 글자로 넣어야 앞 구간(출발지)에서 동네 이름을 꺼낸다.
     */
    private val SPLIT = Regex("""[\s/·,()\[\]{}→~>]+""")

    /**
     * 한 장소에서 동 단위 이름을 뽑는다. 못 찾으면 빈 글자.
     * 앞에서부터 처음 나오는 동네 이름을 쓴다 (`청담동 → 신현동` 처럼 구간이 통째로 들어와도 출발지가 먼저).
     */
    fun dongOf(place: String?): String {
        // 앞에 붙은 콜 조건 꼬리표(`즉후/^`·`상담/`)와 표시 기호를 먼저 뗀다 (v1.0.62)
        val text = stripLeadNoise(place?.trim().orEmpty())
        if (text.isEmpty()) return ""
        // 건물 이름은 가운뎃점으로 이어 붙는다(`남양주별내동.남광하우스토리`) — 점에서도 끊는다 (v1.1.14)
        for (raw in text.split(SPLIT_WITH_DOT)) {
            val token = raw.trim('.', ':', '-', '|', '\'', '"', '*', '#', '^', '[', ']', '(', ')')
            if (token.length < 2) continue
            // 시·생활권 이름이 붙어 읽힌 동(`남양주별내동`·`분당정자동`)은 **동 이름만** 남긴다 (v1.1.14)
            if (DONG_TOKEN.matches(token)) return dongPart(token)
            // `분당정자`·`분당운중` 처럼 `동` 을 빼고 적은 생활권 약칭은 동 이름으로 풀어 준다 (v1.1.48)
            AREA_ALIASES[token]?.let { return it }
            if (RI_TOKEN.matches(token) || GA_TOKEN.matches(token)) return token
        }
        return ""
    }

    /**
     * 붙어 읽힌 동네 이름에서 **동 이름만** 떼어 낸다 — `남양주별내동` → `별내동`, `분당정자동` → `정자동` (v1.1.14).
     *
     * 실기기 제보(2026-12-14 21:12·21:15 로지D1): 배차 상세의 도착지 칸이 `[자택]남양주별내동.남광하우스토리` 로
     * 읽혀 장부에 `주별내동` 이 들어갔고, 같은 콜이 `정자동 → 별내동` 으로 다시 읽히자 [samePlace] 가
     * `분당정자동` ↔ `정자동`·`남양주별내동` ↔ `별내동` 을 **다른 곳**으로 보아 중복 등록을 막지 못했다.
     * 시 이름이 붙은 글자는 지금까지도 [shortArea] 가 떼어 냈지만, 견주기에 쓰는 [dongOf] 는 통째로 돌려주고 있었다.
     */
    private fun dongPart(token: String): String {
        trimAreaPrefix(token).let { if (it.isNotEmpty()) return it }
        adminTail(token).let { if (it.isNotEmpty()) return it }
        return token
    }

    /**
     * 두 장소가 **같은 동네**인지. 한쪽이라도 동을 못 찾으면 `false` —
     * 동네를 모르는 글자끼리 묶어 서로 다른 콜을 지우지 않기 위해서다.
     */
    fun sameDong(a: String?, b: String?): Boolean {
        val left = dongOf(a)
        if (left.isEmpty()) return false
        return sameTown(left, dongOf(b))
    }

    /**
     * 두 동네 이름이 같은 곳인지 — 읍·면 아래 `리` 표기가 붙었다 빠졌다 해도 같은 곳 (v1.0.57).
     *
     * `마장면오천리` ↔ `마장면` ○ (한쪽이 읍·면만 적혔다)
     * `모현읍왕산리` ↔ `모현읍구수리` ✗ (같은 읍이어도 다른 리끼리는 다른 곳)
     */
    private fun sameTown(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val rootA = eupMyeonRoot(a)
        val rootB = eupMyeonRoot(b)
        if (rootA != rootB) return false
        return a.length == rootA.length || b.length == rootB.length
    }

    /**
     * 동네 이름을 **읍/면 단위**로 줄인다 — `마장면오천리` → `마장면`, `백암면박곡리` → `백암면` (v1.0.57).
     *
     * 실기기 제보(2026-12-05 00:11~00:12): 콜마너에서 같은 콜의 출발지가 `마장면오천리` 로도,
     * `마장면` 으로도 읽혀 1분 만에 두 건이 등록됐다. 화면(목록 ↔ 상세)에 따라 읍·면 아래의
     * `리` 가 붙었다 빠졌다 하므로, **읍·면이 같으면 같은 동네**로 본다.
     * 리 이름만 있는 글자(`오천리`·`태평리`)는 그대로 둔다 — 어느 읍·면인지 알 수 없다.
     */
    private fun eupMyeonRoot(token: String): String {
        if (!token.endsWith("리")) return token
        val cut = token.indexOfLast { it == '읍' || it == '면' }
        // `대리`·`미리` 처럼 두 글자 낱말의 끝 `리` 는 동네 이름이 아니다 — 앞에 읍·면이 있어야 한다
        if (cut < 1 || cut == token.length - 1) return token
        return token.substring(0, cut + 1)
    }

    // ============================================================ v1.0.45 — 짧은 지역명
    //
    // 사용자(2026-12-02 17:37): "나중에 운행기록 등록할 때는 지역만 짧게 등록하자".
    // 실기기 `떴던 콜` 카드에는 `24ⓚ■\이의동 1379 → 김량장동 286` 처럼 콜 앱 표기 기호와 번지가
    // 그대로 붙어 있었다. 장부(운행 기록)에는 **동/읍/면/리(또는 역·건물) 이름만** 넣는다.

    /** `[2:53]` · `(2:53)` — 표 칸 앞에 붙는 시각 배지 */
    private val BRACKET_TIME_TAG = Regex("""^\s*[\[\(（]\s*\d{1,2}\s*:\s*\d{1,2}\s*[\]\)）]\s*""")

    /** `20:20출/` · `9:00출` — 오더 목록 줄 앞에 붙는 출발 시각 */
    private val TIME_OUT_TAG = Regex("""^\s*\d{1,2}\s*:\s*\d{2}\s*출\s*[/·]?\s*""")

    /** 주소 끝 번지 — `이의동 1379`, `김량장동 286`, `분당야탑동490` */
    private val JIBUN_TAIL = Regex("""\s*\d{1,4}(?:\s*-\s*\d{1,4})?\s*$""")

    /** 주요 역·건물 이름 — 동을 못 찾을 때 이 낱말로 끝나면 그 이름을 지역명으로 쓴다 */
    private val LANDMARK_TOKEN = Regex(
        """^[가-힣]{2,}(?:역|빌딩|아파트|타워|병원|사거리|시장|학교|대학|호텔|프라자|센터|마을|단지|백화점|공항|터미널|정문|후문|출구)$"""
    )

    /**
     * 띄어쓰기 없이 붙은 지역 이름 — `남사읍완장리이편한세` → `남사읍`, `역북동명돈` → `역북동`.
     * `리` 는 넣지 않는다 (`콜마너대리` 같은 프로그램 이름이 `…리` 로 잘릴 수 있다).
     */
    private val DONG_INSIDE = Regex("""^[가-힣]{2,}?(?:동|읍|면)""")

    /**
     * 동 이름 앞에 붙은 생활권·시 이름 — `분당백현동` → `백현동`, `수지신봉동` → `신봉동`,
     * `구리인창동…` → `인창동` (v1.0.45). 시·구·군 글자가 섞인 머리는였다면(`성남시분당구정자동`) 떼지 않는다.
     */
    private const val AREA_HEAD_MAX = 4

    /** 동네 이름 뒤에 붙은 건물 이름 — `광교에일린의뜰` → `광교`, `위례신도시…` → `위례` */
    private val AREA_WORDS = listOf(
        "광교", "위례", "판교", "분당", "일산", "동탄", "영통", "수지", "기흥", "죽전",
        "구성", "운정", "별내", "다산", "미사", "송도", "청라", "마곡", "잠실", "목동", "상암"
    )

    /** 앞에 붙은 라틴 글자·불릿 배지 — `IG보라동남부cc` · `A●분당운중…` */
    private val LEAD_LATIN = Regex("""^[A-Za-z]{1,3}[●○◎•·■□▣◆★☆\s]*(?=[가-힣])""")

    /**
     * 장소 앞에 붙는 콜 종류 괄호 태그 — `즉후)` · `즉시]` · `예약)` (v1.0.48).
     * 파서([CallScreenParser])도 같은 규칙으로 떼어 내지만, 예전에 저장된 줄이나 직접 입력에서도
     * 같은 곳이 되도록 여기서 한 번 더 뗀다.
     */
    private val CALL_TAG = Regex("""^\s*(?:즉시후불|즉후|즉시|즉콜|예약|지정|왕복|편도|급구|바로)\s*[)）\]】]\s*""")

    /**
     * **청소·후불 두 갈래 표시가 장소 앞에 괄호로 붙은 것** — `(청/후)` · `(카/현)` · `청/후)` (v1.1.21).
     *
     * 콜마너 상세의 출발지 칸은 `(청/후)경기 성남시 분당구 삼평동 740 …` 처럼 **청소(현장 결제냐 후불이냐)를
     * 가르는 두 갈래 표시**를 지명 앞에 붙여 보낸다. 앞의 `(청` 만 떼고 `후)` 가 남으면 같은 곳이
     * `후)경기 성남시 …` 라는 다른 글자가 되어, 목록에서 먼저 읽은 `삼평동 → 도곡동 35,000원` 과
     * 견주지 못해 **같은 콜이 장부에 한 건 더** 들어간다 (실기기 2026-12-16 01:13 제보).
     * 괄호가 붙은 두 갈래 표시만 떼고, `청`·`후` 한 글자만 있는 지명은 건드리지 않는다.
     */
    private val PAY_WAY_TAG = Regex(
        """^\s*[（(]?\s*(?:청|카|현|후|선|법|계)\s*/\s*(?:청|카|현|후|선|법|계)\s*[)）]\s*"""
    )

    /** 괄호 없이 `후)` · `청)` 만 붙은 표시 — `(청/후)` 를 앞에서 한 번 떼고 남은 조각 (v1.1.21) */
    private val PAY_WAY_TAIL = Regex("""^\s*[（(]?\s*(?:청|후)\s*[)）]\s*(?=[가-힣])""")

    /**
     * 장소 앞에 붙는 **결제·복장·옵션 괄호 태그** — `카드]` · `현금]` · `정장)` (v1.0.52).
     *
     * 실기기 2026-12-03 19:58 콜마너 제보: 운행 기록 카드에 `카드]정장)분당정자 → 알파리…` 가 그대로
     * 남았다. 결제 수단(`카드]`)·복장 지정(`정장)`)은 장소가 아니라 콜의 조건이다.
     * 파서([CallScreenParser])도 화면에서 같은 규칙으로 떼어 내지만, 예전에 저장된 글자나 직접 입력,
     * 목록 카드 글자에서도 한 번 더 떼어 `분당정자` 처럼 지명만 남는다.
     */
    private val BADGE_TAG = Regex("""^\s*([가-힣A-Za-z]{1,6})\s*[)）\]】]\s*""")

    /**
     * 결제 수단·복장·옵션 낱말 — 괄호가 붙어 있으면 장소가 아니다.
     * 콜 종류 배지(`탁송)`·`대리)`)는 넣지 않는다 — [CALL_TAG] 가 따로 다룬다.
     */
    private val BADGE_TAG_WORDS = setOf(
        "카드", "현금", "후불", "선불", "계좌", "계좌이체", "포인트", "쿠폰", "상품권",
        "법", "법인", "개인", "현장결제", "카드결제", "현금결제", "확정", "미확정",
        "정장", "반정장", "세미", "세미정장", "평상복", "자유복", "간편", "자유", "복장", "지정복장",
        // v1.1.61 — 콜마너2 새 콜리스트 출발지 앞의 차량 조건 태그 (`스틱)문형동참숯구이아리아리` → `문형동참숯구이아리아리`)
        "스틱", "오토"
    )

    /**
     * 장소 앞에 붙은 결제·복장·옵션 태그를 떼어 낸다 — `카드]정장)분당정자` → `분당정자` (v1.0.52).
     * 결제·복장·옵션 낱말 목록에 있는 태그만 떼고, 콜 종류 배지(`탁송)`)나 지명(`정자동)`)은 건드리지 않는다.
     * v1.1.61 — 차량 조건 태그 `스틱)`·`오토)` 도 같은 꼴로 떼어 낸다 (콜마너2 새 콜리스트 캡처 `56140`).
     */
    fun stripBadgeTags(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 4) {
            val match = BADGE_TAG.find(value) ?: break
            val tag = match.groupValues[1]
            val rest = value.substring(match.range.last + 1).trim()
            // 태그를 떼고 남는 글자가 장소 꼴(글자 두 자 이상)이어야 한다 — 장소 하나짜리 글자를 지우지 않게
            if (rest.count { it.isLetter() } < 2) break
            if (!isBadgeTagWord(tag)) break
            value = rest
        }
        return value
    }

    private fun isBadgeTagWord(tag: String): Boolean = tag in BADGE_TAG_WORDS

    // ============================================================ v1.0.54 — 앞 기호·`법/` 태그
    //
    // 실기기 제보 2026-12-03 23:15 (`50546`·`50544`) — 오늘 운행·떴던 콜 카드에 콜 앱 표기 기호와
    // 결제 접두어가 지명 앞에 그대로 남았다.
    //  · `♥법/화성월문리산장어전복한우` → `화성월문리산장어전복한우`
    //  · `법]분당백현.판교알파리움205동` → `분당백현.판교알파리움205동`
    //  · `ⓥ\만세구 향남읍 행정리` → `만세구 향남읍 행정리`
    //  · `●카드]정장)분당정자` → `분당정자`

    /**
     * 장소 앞머리에 붙는 장식·원문자·결제 기호.
     *
     * 괄호(`(`·`[`)는 넣지 않는다 — 괄호 꼬리표(`(제휴)`·`[2:53]`)는 각자의 규칙이 다루고,
     * 여는 괄호만 떼면 `제휴)세진종합주방` 처럼 닫는 괄호가 남아 다른 규칙이 깨진다.
     * 숫자도 넣지 않는다 — `2번출구` 의 출구 번호는 지역 이름의 일부다.
     */
    private const val LEAD_DECORATION = "♥♡❤●○◎◯◇◆■□▣▤▥▲▼△▽▶▷▸►•∙·ㆍ\\/|*=~-_:,;^"

    private fun isLeadDecoration(c: Char): Boolean = when {
        c in 'ⓐ'..'ⓩ' || c in 'Ⓐ'..'Ⓩ' -> true          // ⓥ · ⓓ 같은 원문자
        c in '①'..'⑳' || c in '❶'..'➓' -> true          // ① · ❶ 같은 원숫자
        c == '\uFE0E' || c == '\uFE0F' -> true            // 이모지에 붙는 변형 선택자
        c.isWhitespace() -> true
        c in LEAD_DECORATION -> true
        else -> false
    }

    /** 장소 앞머리의 장식 기호만 떼어 낸다 — `ⓥ\만세구 향남읍 행정리` → `만세구 향남읍 행정리` (v1.0.54) */
    fun stripLeadSymbols(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 8 && value.isNotEmpty() && isLeadDecoration(value[0])) {
            value = value.substring(1).trimStart()
        }
        return value
    }

    /**
     * 결제·옵션 **슬래시 접두어** — `법/` · `법인/` · `카/` · `카드/` · `후/` · `후불/` ·
     * `현/` · `현금/` · `선/` · `선불/` · `계/` · `계좌/` (v1.0.54).
     *
     * 콜 앱은 결제 수단을 지명 앞에 슬래시로 붙여 보낸다 (실기기 `♥법/화성월문리산장어전복한우`).
     * 접두어를 떼고 남는 글자가 장소 꼴(글자 두 자 이상)일 때만 뗀다 — 빈 칸을 만들지 않는다.
     */
    private val PAYMENT_SLASH_WORDS = setOf(
        "법", "법인", "카", "카드", "후", "후불", "현", "현금", "선", "선불", "계", "계좌", "착", "착불"
    )

    fun stripPaymentSlash(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 4 && value.contains('/')) {
            val parts = value.split('/')
            if (parts.size < 2) break
            if (parts[0].trim() !in PAYMENT_SLASH_WORDS) break
            val rest = parts.drop(1).joinToString("/").trim()
            if (rest.count { it.isLetter() } < 2) break
            value = rest
        }
        return value
    }

    /**
     * 장소 앞머리에 붙은 **장식 기호 · 결제/복장 태그 · 결제 슬래시 접두어**를 차례로 떼어 낸다 (v1.0.54).
     *
     * 하나씩 떼고 다시 처음부터 보므로 `●카드]정장)분당정자` 처럼 기호와 태그가 겹쳐 붙어도
     * `분당정자` 까지 정리된다. 남는 글자가 장소 꼴이 아니면 각 규칙이 스스로 멈춘다.
     */
    fun stripLeadNoise(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 8) {
            val before = value
            value = stripLeadSymbols(value)
            value = stripBadgeTags(value)
            value = stripPaymentSlash(value)
            // 콜 조건 슬래시 꼬리표(`즉후/^`·`즉현/`·`상담/`·`신용/`)를 떼고 그 뒤 기호까지 뗀다 (v1.0.62)
            value = stripCallSlashTag(value)
            // 청소·후불 두 갈래 표시(`(청/후)경기 성남시 …`)를 뗀다 (v1.1.21)
            value = PAY_WAY_TAG.replace(value, "")
            value = PAY_WAY_TAIL.replace(value, "")
            // 경유 표시 배지(`경)`)와 대괄호 부가정보(`[노랑…`)를 뗀다 (v1.0.68)
            value = stripViaBadge(value)
            value = stripBrackets(value)
            // 경유 표시 슬래시(`경유/`·`경유/경유/`)와 이름표(`경유1:`·`경유지:`)를 뗀다 (v1.1.41)
            value = stripViaSlashPrefix(value)
            value = stripViaLabelPrefix(value)
            value = stripLeadSymbols(value)
            if (value == before) break
        }
        return value
    }

    // ============================================================ v1.0.68 — 경유콜 표시·대괄호 부가정보
    //
    // 실기기 제보(2026-12-09 01:45~01:47, 로지D1~D3): 같은 `석촌동 → 안산원시동 65,000원` 경유콜이
    // 세 화면에서 이렇게 다르게 읽혀 장부에 세 건이 들어갔다.
    //  · `경)석촌동[노랑… → 안산원시동` (오더 목록)
    //  · `석촌동 → 성곡동` (배차 표 — 경유지가 도착지 칸에 왔다)
    //  · `석촌동 → 안산원시동` (배차 상세)
    // `경)`(경유 콜 표시)와 `[노랑…`(등급 배지, 잘려서 닫히지 않은 대괄호)이 남아 있으면 같은 곳이
    // 다른 글자가 되어 `석촌동` 끼리도 견줄 수 없다. 그래서 앞 배지와 대괄호 부가정보를 여기서 뗀다.

    /**
     * 장소 앞에 붙는 **경유 표시 배지** — `경)` · `경유)` · `경]` · `경유]` (v1.0.68).
     *
     * 로지 목록 셀은 경유콜의 출발지 칸 앞에 `경)` 을 붙여 보낸다. 뒤에 장소 글자가 올 때만 뗀다 —
     * `경)` 하나뿐인 칸은 건드리지 않는다. `경기`·`경남` 처럼 지명 앞 글자는 괄호가 없으므로 걸리지 않는다.
     */
    private val VIA_BADGE = Regex("""^\s*(?:경유|경)\s*[)）\]】]\s*(?=[가-힣A-Za-z0-9])""")

    /**
     * 줄 어딘가에 붙은 경유 표시 배지 — `rawSnippet` 에서 경유콜인지 알아볼 때 쓴다.
     * v1.1.41 — 로지 `경유/` 슬래시 표시도 경유콜 표시로 본다 (`경유/정자동…`).
     */
    private val VIA_BADGE_ANYWHERE = Regex("""(?:^|[\s/·,])?(?:(?:경유|경)\s*[)）\]】]|경유지?\s*/)\s*[가-힣A-Za-z0-9]""")

    /** 장소 앞 경유 표시 배지를 뗀다 — `경)석촌동[노랑…` → `석촌동[노랑…` (v1.0.68) */
    fun stripViaBadge(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 3) {
            val match = VIA_BADGE.find(value) ?: break
            value = value.substring(match.range.last + 1).trim()
        }
        return value
    }

    /** 글자 어딘가에 경유콜 표시(`경)`·`경유)`)가 있는지 — 저장된 화면 글자로도 알아본다 (v1.0.68) */
    fun hasViaBadge(text: String?): Boolean = VIA_BADGE_ANYWHERE.containsMatchIn(text.orEmpty())

    // ============================================================ v1.1.41 — 로지 `경유/` 머리표
    //
    // 실기기 제보(2026-12-26 20:07 로지D2 `상세배차정보`): 출발지 칸이 `경유/` 줄과
    // `정자동백궁프라자1차지하1층>이매동106-6>` 줄로 와서, 장소 앞에 `경유/` 가 그대로 남았다.
    // 두 번 붙기도 해(`경유/경유/정자동…`) 잡은 콜 카드에 `경유/경유/정…` 이 보였다.

    /** 장소 앞에 **슬래시로** 붙는 경유 표시 — `경유/` · `경유지/` · `경유1/` (반복 포함) */
    private val VIA_SLASH_PREFIX = Regex("""^\s*(?:경유지?\s*\d*\s*/\s*)+(?=[가-힣A-Za-z0-9])""")

    /** 장소 앞에 **이름표**로 붙는 경유 표시 — `경유1:` · `경유지:` · `경유지1:` · `경유)` */
    private val VIA_LABEL_PREFIX = Regex("""^\s*(?:경유지?)\s*\d*\s*[:：)]\s*(?=[가-힣A-Za-z0-9])""")

    /**
     * 장소 앞에 붙은 `경유/`(반복 포함)를 떼어 낸다 — `경유/경유/정자동…` → `정자동…` (v1.1.41).
     * 떼고 남는 글자가 장소 꼴(글자 두 자 이상)일 때만 뗀다 — `경유/` 하나뿐인 칸은 건드리지 않는다.
     */
    fun stripViaSlashPrefix(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 5) {
            val match = VIA_SLASH_PREFIX.find(value) ?: break
            val rest = value.substring(match.range.last + 1).trim()
            if (rest.count { it.isLetter() } < 2) break
            value = rest
        }
        return value
    }

    /**
     * 장소 앞에 붙은 `경유1:`·`경유지:`·`경유)` 이름표를 뗀다 (v1.1.41).
     * 예) `경유1: 구갈동 엘리트빌` → `구갈동 엘리트빌` — 남는 글자가 장소 꼴일 때만.
     */
    fun stripViaLabelPrefix(place: String?): String {
        val value = place?.trim().orEmpty()
        val match = VIA_LABEL_PREFIX.find(value) ?: return value
        val rest = value.substring(match.range.last + 1).trim()
        if (rest.count { it.isLetter() } < 2) return value
        return rest
    }

    // ============================================================ v1.1.42 — 콜카드 원문 → 지도 조회 이름
    //
    // 실기기 제보(2026-12-27 02:43, `"분당정자시작이었는데"`): 12/26 20:04 로지D2 콜
    // `경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차`
    // 가 `seen_calls` 에 그대로 남아, 하루 운행 리포트가 `1 정자동` 핀을 **서울 도심**에 찍었다.
    // 리포트 지도는 콜카드 원문을 그대로 지오코딩에 넘기지 않고 아래 규칙으로 한 곳 이름만 남긴다.

    /** 콜카드 원문 안의 `상세:` 표시 — 이 뒤에 공식 도로명 주소가 이어 붙는다 */
    private val DETAIL_COLON = Regex("""상세\s*[:：]""")

    /**
     * 콜카드 원문(자동 콜카드가 읽힌 줄)에서 **지도에서 찾을 한 곳 이름**만 남긴다 (v1.1.42).
     *
     * - 같은 줄 끝에 붙은 `상세:` 공식 주소는 뗀다 (그 주소는 [callDetailAddress] 로 따로 쓴다)
     * - 앞머리의 `경유/`·`경유/경유/`·`경유1:` 표시를 뗀다
     * - `정자동백궁프라자1차지하1층>이매동106-6>` 처럼 `>` 로 이은 경유 사슬은 **첫 구간**만 쓴다
     * - `역삼동)역삼아이파크207동` 처럼 동 이름 뒤 `)` 로 붙은 구분 기호는 칸으로 바꾼다
     *
     * 예) `경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차`
     *     → `정자동백궁프라자1차지하1층`
     */
    fun callQueryPlace(raw: String?): String {
        var value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        // ① 같은 줄 뒤에 붙은 `상세:경기 성남시 …` 는 지도 조회 이름에서 뗀다
        val detailAt = DETAIL_COLON.find(value)?.range?.first
        if (detailAt != null && detailAt > 0) value = value.substring(0, detailAt).trim()
        value = value.removePrefix("상세:").removePrefix("상세 :").removePrefix("상세").trim()
        // ② 경유/ · 경유1: 머리표
        var guard = 0
        while (guard++ < 6) {
            val before = value
            value = stripViaSlashPrefix(value)
            value = stripViaLabelPrefix(value)
            if (value == before) break
        }
        // ③ `A>B>` 경유 사슬 — 첫 구간이 출발지다 (로지 상세 출발지 칸)
        if (value.contains('>')) {
            val head = value.split('>')
                .map { it.trim().trim(',', '·', '-', ' ') }
                .firstOrNull { it.isNotEmpty() }
            if (head != null) value = head
        }
        // ④ `역삼동)역삼아이파크207동` — 동 이름 뒤 `)` 는 칸으로
        value = DONG_PAREN.replace(value, " ")
        value = SPACES.replace(value, " ").trim()
        // v1.1.51 — 콜마너 `고객정보` 꼬리에 붙는 칸 구분 기호 `|` 를 뗀다 (`광주고산동.오포자이디오브4블록405동|`)
        return value.trim('|', ',', '·', '-').trim()
    }

    /** 동·읍·면·리 이름 바로 뒤에 붙은 `)` 구분 기호 — `역삼동)…` → `역삼동 …` (v1.1.42) */
    private val DONG_PAREN = Regex("""(?<=[동읍면리])\s*[)）]\s*""")

    /**
     * 콜카드 원문에 같은 줄로 붙어 있던 `상세:` **공식 주소** — 없으면 빈 글자 (v1.1.42).
     *
     * 예) `… > 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차` → `경기 성남시 분당구 정자동 159-1 백궁프라자1차`.
     * 지도는 긴 건물 이름으로 못 찾을 때 이 주소로 한 번 더 찾는다.
     */
    fun callDetailAddress(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        val match = DETAIL_COLON.find(text) ?: return ""
        return text.substring(match.range.last + 1).trim().trim(')', ' ', ',', '·', '-')
    }

    /**
     * 장소에 붙은 **대괄호 부가정보** — `석촌동[노랑…` · `정자동[제휴]` · `[출발] 신천역4` (v1.0.68).
     *
     * 콜 앱은 등급·칸 이름표를 대괄호로 붙여 보내고, 긴 글자는 대괄호가 닫히기 전에 잘리기도 한다
     * (`[노랑…`). 장소 이름에는 대괄호가 쓰이지 않으므로 통째로 뗀다. 괄호 안 글자만 지우고
     * 바깥 글자는 그대로 둔다 — `석촌동[노랑…` → `석촌동`.
     */
    private val BRACKET_NOISE = Regex("""\s*[\[【][^\]】]*[\]】]?\s*""")

    /** 장소에 붙은 대괄호 부가정보를 뗀다 — `석촌동[노랑…` → `석촌동` (v1.0.68) */
    fun stripBrackets(place: String?): String {
        val value = BRACKET_NOISE.replace(place.orEmpty(), " ").trim()
        // 대괄호만 떼고 남은 빈 칸·중복 공백을 하나로
        return SPACES.replace(value, " ").trim()
    }

    // ============================================================ v1.0.62 — 콜 조건 슬래시 꼬리표
    //
    // 실기기 제보(2026-12-06 00:45·00:50 로지D1): 배차 표의 출발지 칸이 `즉후/^송도프렌즈스크린` 으로
    // 읽혔다. 꼬리표가 남아 앞서 잡은 `송도 → 송정동 65,000원` 과 **다른 곳**으로 판정됐고, 5분 뒤
    // 같은 콜이 장부에 한 건 더 들어갔다.
    //  · `즉후/^송도프렌즈스크린` → `송도프렌즈스크린` (장부에는 다시 `송도` 로 짧게)
    //  · `상담/분당정자동.젤존타워3` → `분당정자동.젤존타워3`
    //  · `즉후/22:20출/30k` → 그대로 (요금·시각 칸이 장소 칸에 섞인 화면은 따로 읽는다)

    /**
     * 장소 앞에 **슬래시로 붙는 콜 조건 꼬리표** — `즉후/` · `즉현/` · `상담/` · `법인/` · `신용/` (v1.0.62).
     *
     * `즉후`(바로 출발)·`즉현`(현장 결제)·`상담`(상담 후 확정)·`신용`(외상)은 장소가 아니라 콜의 조건이고,
     * 그 뒤에 붙는 `^`·`*`·`=`·`~` 는 콜 앱이 칸을 표시하는 기호다. 꼬리표를 떼고 남는 글자가
     * **글자로 시작할 때만** 뗀다 — `즉후/22:20출/30k` 처럼 요금·출발 시각 칸이 장소 칸에 섞여
     * 들어온 옛 표 행은 건드리지 않는다.
     */
    private val CALL_SLASH_TAG = Regex(
        """^\s*(?:즉시후불|즉후|즉현|즉시|즉콜|예약|지정|상담|법인|신용|급구|왕복|편도)\s*/\s*[*^=~_\-·#>]*\s*(?=[가-힣A-Za-z])"""
    )

    /** 장소 앞 콜 조건 슬래시 꼬리표를 떼어 낸다 — `즉후/^송도프렌즈스크린` → `송도프렌즈스크린` (v1.0.62) */
    fun stripCallSlashTag(place: String?): String {
        var value = place?.trim().orEmpty()
        var guard = 0
        while (guard++ < 4) {
            // lookahead 라서 꼬리표 뒤 글자는 남는다 — `match.range.last` 는 꼬리표·기호의 끝이다
            val match = CALL_SLASH_TAG.find(value) ?: break
            val rest = value.substring(match.range.last + 1).trim()
            // 꼬리표를 떼고 남는 글자가 장소 꼴(글자 두 자 이상)이어야 한다 — 빈 칸을 만들지 않는다
            if (rest.count { it.isLetter() } < 2) break
            value = rest
        }
        return value
    }

    /** 앞에 붙은 `(제휴)` · `(하남시)` · `(수원시팔달구)` 같은 괄호 꼬리표 */
    private val LEAD_PAREN = Regex("""^\s*[（(][^)）]{1,20}[)）]\s*""")

    /**
     * 공용 콜밭 서버로 보낼 **상세 출발지** — 동 이름까지만 줄이지 않고 건물·상호·번지를 남긴다 (v1.0.54).
     *
     * 사용자 승인(2026-12-03): 장부 카드는 `정자동` 처럼 짧게 보이되, **공용 콜밭 서버에는**
     * `정자동 힐튼호텔서울판교` 처럼 상세한 원문을 보내야 지점(50m 정밀 핀)으로 쓸모가 있다.
     * 앞에 붙은 기호·결제 태그(`♥법/`)·시각 배지·쓰레기 숫자 머리만 떼고 나머지는 그대로 둔다.
     *
     * - `♥법/화성월문리산장어전복한우…` → `화성월문리산장어전복한우`
     * - `정자동 힐튼호텔서울판교` → 그대로 (지점 이름을 남긴다)
     * - `경기 용인 수지구 풍덕천동 ...` → `경기 용인 수지구 풍덕천동` (말줄임만 뗀다)
     * - `24ⓚ■\이의동 1379` → `이의동 1379` (앞의 요금·표 기호만 뗀다)
     */
    fun pinpointArea(place: String?): String {
        val raw = stripWaitMemo(place)
        if (raw.isEmpty()) return ""
        var value = clean(raw)
        value = BRACKET_TIME_TAG.replace(value, "").trim()
        value = TIME_OUT_TAG.replace(value, "").trim()
        // 한글 앞에 붙은 숫자·기호 머리(`24ⓚ■\`)를 뗀다 — 숫자만 붙은 `2번출구` 는 그대로 둔다
        val firstLetter = value.indexOfFirst { it.isLetter() }
        if (firstLetter > 0) {
            val head = value.substring(0, firstLetter)
            if (head.any { !it.isDigit() && !it.isWhitespace() }) value = value.substring(firstLetter)
        }
        return value.trim()
    }

    /**
     * 운행 기록에 넣을 **짧은 지역명** (v1.0.45) — 동/읍/면/리 또는 주요 역·건물 이름만.
     *
     * - `24ⓚ■\이의동 1379` → `이의동` (앞의 요금·표 기호와 뒤 번지를 뗀다)
     * - `김량장동 286` → `김량장동`
     * - `경기 하남시 덕풍동 카/하남덕풍동하남양꼬치` → `덕풍동`
     * - `[2:53]남사읍완장리이편한세` → `남사읍` (붙어 있는 이름에서도) 동네 이름을 찾는다)
     * - `분당백현동` · `수지신봉동` → `백현동` · `신봉동` (생활권·시 이름을 뗀다)
     * - `강남역 2번출구` → `강남역` (동을 못 찾으면 역·건물 이름)
     * - 동네도 역도 못 찾으면(도로명·프로그램 이름) 기호·번지만 뗀 글자를 그대로 둔다 — 빈 칸을 만들지 않는다
     */
    fun shortArea(place: String?): String {
        // 사무실이 붙여 둔 대기·정산 메모(`32분대기-잠실`)는 지명이 아니다 — 떼고 지역 이름만 쓴다 (v1.1.7)
        val raw = stripWaitMemo(place)
        if (raw.isEmpty()) return ""
        var value = clean(raw)
        value = BRACKET_TIME_TAG.replace(value, "").trim()
        value = TIME_OUT_TAG.replace(value, "").trim()
        // 괄호 꼬리표((제휴)·(하남시))를 먼저 뗀다 — 나중에 떼면 숫자·기호 머리 규칙이 괄호만 떼어 낸다
        value = LEAD_PAREN.replace(value, "")
        value = LEAD_LATIN.replace(value, "")
        // 콜 종류 괄호 태그(`즉후)`)도 뗀다 (v1.0.48) — `즉후)금천구가산동디지털엠파이` → `금천구가산동디지털엠파이`
        value = CALL_TAG.replace(value, "").trim()
        // 결제·복장·옵션 괄호 태그(`카드]` · `정장)`)도 뗀다 (v1.0.52) — `카드]정장)분당정자` → `분당정자`
        // 앞 기호와 `법/` 접두어까지 뗀다 (v1.0.54) — `♥법/화성월문리산장어전복한우` → `화성월문리산장어전복한우`
        value = stripLeadNoise(value)
        // 한글 앞에 붙은 숫자·기호 머리(`24ⓚ■\`)를 뗀다.
        // 숫자만 붙은 `2번출구` 는 그대로 둔다 — 출구 번호는 지역 이름의 일부다.
        val firstLetter = value.indexOfFirst { it.isLetter() }
        if (firstLetter > 0) {
            val head = value.substring(0, firstLetter)
            if (head.any { !it.isDigit() && !it.isWhitespace() }) value = value.substring(firstLetter)
        }
        value = value.trimStart('=', '▶', '▸', '›', '>', '*', '-', '·', ' ', '\t', '\\', '|', '/')
        value = JIBUN_TAIL.replace(value, "").trim()
        if (value.isEmpty()) return ""
        for (raw in value.split(SPLIT_WITH_DOT)) {
            val area = areaOfToken(raw.trim('.', ':', '-', '|', '\'', '"', '*', '#', ',', '@', '^'))
            if (area.isNotEmpty()) return area
        }
        for (raw in value.split(SPLIT_WITH_DOT)) {
            val token = raw.trim('.', ':', '-', '|', '\'', '"', '*', '#', ',', '@', '^')
            if (token.length >= 3 && LANDMARK_TOKEN.matches(token)) return token
        }
        for (raw in value.split(SPLIT_WITH_DOT)) {
            val token = raw.trim('.', ':', '-', '|', '\'', '"', '*', '#', ',', '@', '^')
            val area = AREA_WORDS.firstOrNull { token.length > it.length + 2 && token.startsWith(it) }
            if (area != null) return area
        }
        // v1.1.62 — 도로명 앞에 시·리 이름이 붙어 읽힌 글자(`광주삼리평촌길12-81` → `삼리`).
        //  번지를 떼면 `광주삼리평촌길` 이 되는데, 도로명(`…길`/`…로`)은 동네 이름이 아니라며 그대로 두면
        //  장부에 도로명이 지역명처럼 들어간다. 도로명 안에 `리` 이름이 **도로 이름 앞에** 붙어 있을 때만 꺼낸다 —
        //  `수원평동로100` 처럼 `리` 가 없는 도로명은 종전처럼 도로명을 그대로 둔다.
        for (raw in value.split(SPLIT_WITH_DOT)) {
            val token = raw.trim('.', ':', '-', '|', '\'', '"', '*', '#', ',', '@', '^')
            ROAD_EMBEDDED_RI.matchEntire(token)?.let { return it.groupValues[1] }
        }
        // 기호만 뗀 글자 — `A●분당운중.전주장작불곰탕` → `분당운중`
        val head = value.substringBefore('.').trim()
        return if (head.length >= 2 && head.any { it.isLetter() } && !head.contains('/')) head else value
    }

    /**
     * **도로명 앞에 붙어 읽힌 리 이름** — `광주삼리평촌길` → `삼리` (v1.1.62).
     *
     * 실기기 제보(2027-01-02 `56155` 콜마너 운행 목록): `도착지 = 광주삼리평촌길12-81`.
     * 이 글자는 배차 상세 `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}` 의 **둘째 줄 별칭**이다
     * (`광주` + `삼리` + `평촌길` + 번지). 앞 2~4자(시·생활권 이름) 뒤에 1~2자+`리` 이름이 오고,
     * 그 뒤 1~3자 도로 이름이 `로`·`길` 로 끝나는 꼴만 꺼낸다.
     *
     * - `광주삼리평촌길` → `삼리` (앞 `광주` + `삼리` + `평촌길`)
     * - `광주오천리평촌길` → `오천리` (앞 `광주` + `오천리` + `평촌길`)
     * - `수원평동로` ✗ (`리` 가 없다) — 종전처럼 도로명을 그대로 둔다
     */
    private val ROAD_EMBEDDED_RI = Regex("""^[가-힣]{2,4}?([가-힣]{1,2}리)[가-힣]{1,3}(?:로|길)$""")

    /**
     * `>` 로 이은 **경유 구간 사슬**을 끊는다 (v1.1.41) — 로지 출발지 칸
     * `정자동백궁프라자1차지하1층>이매동106-6>` → `[정자동백궁프라자1차지하1층, 이매동106-6]`.
     * 사슬이 아니면(구간이 하나거나 `>` 가 없으면) 빈 목록.
     */
    fun splitWaypointChain(place: String?): List<String> {
        val text = place.orEmpty()
        if (!text.contains('>')) return emptyList()
        val parts = text.split('>')
            .map { stripViaSlashPrefix(it).trim().trim(',', '·', '-') }
            .filter { it.isNotEmpty() }
        return if (parts.size >= 2) parts else emptyList()
    }

    /**
     * ` · ` 로 이은 **여러 경유지**를 각각 짧은 지역명으로 줄인다 (v1.1.41).
     * `이매동106-6 · 수내동도촌마을` → `이매동 · 수내동` — 첫 경유지만 남기지 않는다.
     */
    fun shortViaList(place: String?): String =
        place.orEmpty().split(" · ")
            .map { shortArea(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" · ")

    /** 한 낱말에서 동네 이름만 — `분당백현동` → `백현동`, `보라동남부cc2` → `보라동` */
    private fun areaOfToken(token: String): String {
        if (token.length < 2) return ""
        trimAreaPrefix(token).let { if (it.isNotEmpty()) return it }
        // 행정 머리(`금천구`·`용인시수지구`)를 떼고 동네 이름만 — `금천구가산동` → `가산동` (v1.0.48)
        adminTail(token).let { if (it.isNotEmpty()) return it }
        // `마장면오천리` 는 읍·면까지만 — 화면마다 리 표기가 붙었다 빠져 같은 콜이 갈라진다 (v1.0.57)
        if (RI_TOKEN.matches(token)) return eupMyeonRoot(token)
        if (DONG_TOKEN.matches(token) || GA_TOKEN.matches(token)) return token
        // 도로명(`수원평동로` · `중부대로106번길`)은 동네 이름이 아니다 — 안쪽 동 이름을 찾지 않는다
        if (token.endsWith("로") || token.endsWith("길")) return ""
        val inside = insideDong(token)
        if (inside.isEmpty()) return ""
        adminTail(inside).let { if (it.isNotEmpty()) return it }
        val trimmed = trimAreaPrefix(inside)
        return trimmed.ifEmpty { inside }
    }

    /**
     * 행정 구역 글자(`시`·`군`·`구`) **뒤에 남는 동네 이름**을 꺼낸다 (v1.0.48).
     *
     * `금천구가산동` → `가산동`, `용인시수지구풍덕천동` → `풍덕천동`, `성남시분당구정자동` → `정자동`.
     * 사용자는 운행 기록에 `가산동 → 풍덕천동` 처럼 **지역만 짧게** 들어가는 것을 원한다
     * (v1.0.45 `지난에 운행기록 등록할 때는 지역만 짧게 등록하자`). 오른쪽에서부터 가장 가까운
     * 시·군·구 뒤 토막을 쓴다 — 단어 끝에 붙은 `구`(`구로동`·`신구동`)는 떼지 않는다.
     */
    private fun adminTail(token: String): String {
        if (token.length < 5) return ""
        for (i in token.length - 4 downTo 1) {
            if (token[i] !in "시군구") continue
            val tail = token.substring(i + 1)
            if (tail.length !in 3..8) continue
            // v1.1.51 — `구갈동` 처럼 동네 이름 첫 글자가 `구`·`군` 일 수 있다. `시` 로 시작하거나
            //  꼬리 안쪽에 행정 글자가 든 경우(`성남시분당구정자동`)만 막는다
            if (tail.first() == '시' || tail.drop(1).any { it in "시군구" }) continue
            // 건물 동 호수(`강남구아이파크207동`·`…래미안101동`)는 동네 이름이 아니다 (v1.1.41)
            val digitRun = DIGITS_IN.find(tail)?.value
            if (digitRun != null && digitRun.length >= 2) continue
            if (AREA_SUFFIX_DONG.matches(tail)) return tail
        }
        return ""
    }

    /**
     * 동네 이름 앞에 붙은 생활권·시 이름을 뗀다 — `분당백현동` → `백현동`.
     * 시·군·구 글자가 머리나 꼬리에 섞여 있으면(`성남시분당구정자동`) 그대로 둔다.
     */
    private fun trimAreaPrefix(token: String): String {
        if (token.length < 5) return ""
        // **긴 머리부터** 본다 (v1.1.14) — `남양주별내동` 은 `남양`+`주별내동` 으로도 잘리는데,
        //  진짜 시 이름은 `남양주` 이고 동은 `별내동` 이다. 짧은 머리부터 보면 `주별내동` 이라는
        //  없는 동네가 만들어진다 (실기기 2026-12-14 21:12 로지D1 `21:12 정자동 → 주별내동`).
        for (start in token.length - 3 downTo 1) {
            val tail = token.substring(start)
            if (!AREA_SUFFIX_DONG.matches(tail)) continue
            // 건물 동 번호(`아이파크207동`·`래미안101동`)는 동네 이름이 아니다 (v1.1.41)
            //  두 자리 이상 숫자+동 은 아파트 동 호수 — `역삼아이파크207동` 이 `파크207동` 으로 잘렸다.
            //  행정동 번호(`성내3동`·`광교2동`·`상계10동`)는 통째로 두고 여기서만 막는다
            val digitRun = DIGITS_IN.find(tail)?.value
            if (digitRun != null && digitRun.length >= 2) continue
            val head = token.substring(0, start)
            if (head.length < 2 || head.length > AREA_HEAD_MAX) continue
            if (head.any { it !in '가'..'힣' }) continue
            // `성남시분당`·`하남시` 처럼 행정 단위로 끝나는 머리는 생활권 이름이 아니다
            if (head.endsWith("시") || head.endsWith("군") || head.endsWith("구") || head.endsWith("도")) continue
            // v1.1.51 — `구갈동`·`구서동` 처럼 동네 이름 첫 글자가 `구`·`군` 일 수 있다 (`용인구갈동` → `구갈동`).
            //  꼬리가 `시` 로 시작하거나(`금천시흥동` — 금천구 시흥동) 안쪽에 행정 글자가 섞인 경우만 막는다
            if (tail.first() == '시' || tail.drop(1).any { it in "시군구" }) continue
            return tail
        }
        return ""
    }

    /** 떨어진 뒤 꼬리표 — `백현동`·`신봉동`·`남사읍`·`성내3동` */
    private val AREA_SUFFIX_DONG = Regex("""^[가-힣]{2,}\d*(?:동|읍|면)$""")

    /** 낱말 안의 숫자 토막 — 건물 동 번호(두 자리 이상)를 가려낸다 (v1.1.41) */
    private val DIGITS_IN = Regex("""\d+""")

    /** 장소 글자를 끊는 글자 — 띄어쓰기·가운데점·슬래시·쉼표·괄호·화살표·점·`>` (v1.1.41) */
    private val SPLIT_WITH_DOT = Regex("""[\s/·,()\[\]{}→~\.>]+""")

    /** 띄어쓰기 없이 붙은 낱말 안에서 동네 이름을 찾는다 — `남사읍완장리이편한세` → `남사읍` */
    private fun insideDong(text: String): String {
        for (raw in text.split(SPLIT)) {
            val token = raw.trim('.', ':', '-', '|', '\'', '"', '*', '#', '^', '[', ']', '(', ')')
            if (token.length <= 3) continue
            var start = 0
            while (start < token.length) {
                val found = DONG_INSIDE.find(token.substring(start)) ?: break
                val match = found.value
                val end = start + found.range.last + 1
                // `보개농업협동조합` 의 `협동`·`공동`·`운동` 처럼 동네가 아닌 낱말 속 `동` 은 건넌다 (v1.1.41)
                val tailWord = if (end >= 2) token.substring(end - 2, end) else match
                if (match.endsWith("동") && tailWord in NON_PLACE_DONG) {
                    start = end
                    continue
                }
                if (match.length >= 3) return match
                start = end
            }
        }
        return ""
    }

    /**
     * `동` 으로 끝나지만 동네 이름이 아닌 낱말 — 상호·일반 명사에 흔히 붙는 `협동`·`공동`·`운동` 등 (v1.1.41).
     * 실기기 2026-12-26 로지D2 콜마너 `(제휴)보개농업협동조합` 이 `업협동` 으로 잘렸다.
     */
    private val NON_PLACE_DONG = setOf(
        "협동", "공동", "운동", "활동", "노동", "합동", "충동", "감동", "유동", "제동", "변동", "진동"
    )

    /** 말줄임 꼬리 — `...`·`…`·`....` (콜 앱이 긴 주소를 잘라 보여 줄 때 붙는다) */
    private val ELLIPSIS = Regex("""\.{2,}|…""")

    /** 여러 칸 띄어쓰기를 한 칸으로 */
    private val SPACES = Regex("""\s+""")

    /**
     * 말줄임 없이 접두사만 겹칠 때 같은 곳으로 보는 최소 길이 —
     * `경기 용인시 처인구` ↔ `경기 용인시 처인구 역북동` 처럼 앞부분이 넉넉히 같아야 한다.
     */
    private const val MIN_PREFIX = 4

    /** 말줄임 기호를 떼고 앞뒤·중복 공백을 하나로 줄인 글자 — 견주기용 (결제·복장 태그도 뗀다, v1.0.52) */
    fun clean(place: String?): String {
        val base = stripLeadNoise(SPACES.replace(ELLIPSIS.replace(place.orEmpty(), " "), " ").trim())
        // v1.1.51 — 콜마너 `고객정보` 칸 끝에 붙는 구분 기호 `|` 를 뗀다 (`용인구갈동.기흥ICT밸리A동||` · `…405동|`)
        return base.trim().trim('|').trim()
    }

    /** 이 글자가 말줄임으로 잘렸는가 — `경기 용인시 처인구 ...` ○ · `경기 용인시 처인구` ✗ */
    fun isTruncated(place: String?): Boolean = ELLIPSIS.containsMatchIn(place.orEmpty())

    /**
     * **콜의 조건·옵션 낱말** — 지명이 아니다 (v1.1.6 — 실기기 제보 `52727`, 2026-12-13 로지 배차 상세).
     *
     * 로지 배차/오더 상세의 조건 칩 `퀵보드`(전동킥보드로 이동) · `법인후불` · `정장필수` 가 한 줄에
     * 화살표로 이어져 내려와 `퀵보드… → 법인후… → 정장필…` 이라는 가짜 구간이 만들어졌고,
     * 같은 `95,000원` 콜이 1분 뒤 제대로(`여주삼군 → 잠실`) 읽혀 장부에 두 건으로 들어갔다.
     * 앱이 좁은 칩에 조건을 그려 `…` 로 잘라 보내므로, 잘린 꼬리·괄호 설명은 떼고 견준다.
     */
    private val CALL_OPTION_WORDS = setOf(
        // 이동·차량 조건
        "퀵보드", "킥보드", "전동킥보드", "전기킥보드", "자전거", "도보", "대중교통",
        // 결제 조건
        "법인후불", "법인후", "법인카드", "법인", "후불", "현금", "선불", "계좌", "계좌이체",
        "카드", "포인트", "상품권", "쿠폰", "현장결제",
        // 복장 조건
        "정장필수", "정장필", "정장", "반정장", "세미정장", "평상복", "자유복", "복장",
        // 운행 조건
        "왕복", "편도", "왕복운행", "지정", "예약", "급구", "신차", "수입차", "국산차", "렌트"
    )

    /**
     * 칸 전체가 콜 조건·옵션 낱말뿐인지 — `퀵보드…` · `법인후…` · `정장필수` · `정장필수,왕복` (v1.1.6).
     *
     * 좁은 칩에서 잘린 꼬리(`…`·`...`)와 설명 괄호(`퀵보드(전동킥보드)`)는 떼고 본다.
     * `퀵보드수리점`·`정장동` 처럼 낱말 뒤에 지명 글자가 더 붙은 칸은 조건으로 보지 않는다.
     */
    fun isCallOptionOnly(place: String?): Boolean {
        var value = place.orEmpty().trim()
        if (value.isEmpty()) return false
        value = value.replace(Regex("""\s*\([^)]*$"""), "").trim()
        value = value.replace(Regex("""\s*\([^)]*\)"""), "").trim()
        value = value.trimEnd('.', '·', '…', ',', '!', '?', ']', '】', ')', '）').trim()
        if (value.isEmpty()) return false
        val compact = value.replace(" ", "")
        if (compact in CALL_OPTION_WORDS) return true
        // `정장필수,왕복` · `퀵보드/왕복` 처럼 조건 낱말만 이어 붙은 칸
        val parts = value.split('/', ',', '·', '+', '|')
            .map { it.replace(" ", "") }
            .filter { it.isNotEmpty() }
        return parts.size >= 2 && parts.all { it in CALL_OPTION_WORDS }
    }

    // ============================================================ v1.1.7 — 대기·정산 메모 접두사
    //
    // 실기기 제보 2026-12-13 (캡처 `52736`, 로지): 16:46 에 잡은 `여주삼군 → 잠실` 콜을 19:26 에 다시 보니
    // 사무실이 정산 금액을 고치고 도착지를 `32분대기-잠실...` 으로 바꿔 두었다. 대리장부는 그 줄을 **새 콜로**
    // 읽어 장부에 한 건 더 넣었다 (사용자: `"이거안읽게해줘야지"`).
    //
    // `32분대기-` 는 지명이 아니라 사무실이 손님을 기다린 시간을 적어 둔 **메모**다 — 떼고 나면 앞서 잡은 콜과
    // 같은 `잠실` 이다. 그래서 견주기 전에 이 메모를 떼고, 저장할 지역 이름에서도 뺀다.
    // **메모가 붙은 칸에만** 적용되므로, 메모 없이 정상 배차된 같은 구간 콜은 지금까지처럼 따로 기록된다.

    /**
     * 장소 앞에 사무실이 붙여 둔 **대기 메모** — `32분대기-잠실` · `[30분대기]잠실` · `대기-잠실` · `32분-잠실` (v1.1.7).
     *
     * 떼고 남는 글자가 지명 꼴(글자 두 자 이상)일 때만 뗀다 — `20분대기` 처럼 메모만 있는 칸은 건드리지 않는다.
     */
    private val WAIT_MEMO_HEADS = listOf(
        Regex("""^\s*[\[(（]?\s*\d{1,3}\s*분\s*대기\s*(?:\d{1,3}\s*분)?\s*[\])）]?\s*[-–—:：·,]?\s*(?=[가-힣A-Za-z])"""),
        Regex("""^\s*[\[(（]?\s*대기\s*\d{1,3}\s*분\s*[\])）]?\s*[-–—:：·,]?\s*(?=[가-힣A-Za-z])"""),
        Regex("""^\s*[\[(（]\s*대기\s*[\])）]\s*[-–—:：·,]?\s*(?=[가-힣A-Za-z])"""),
        Regex("""^\s*대기\s*[-–—:：·,]\s*(?=[가-힣A-Za-z])"""),
        Regex("""^\s*\d{1,3}\s*분\s*[-–—]\s*(?=[가-힣A-Za-z])""")
    )

    /** 장소 뒤에 붙은 대기 메모 — `잠실-32분대기` · `잠실(30분대기)` (v1.1.7) */
    private val WAIT_MEMO_TAIL = Regex("""\s*[-–—:：·,]?\s*[\[(（]?\s*\d{1,3}\s*분\s*대기\s*[\])）]?\s*$""")

    /**
     * 장소 칸에 붙은 **대기·정산 메모를 떼어 낸다** (v1.1.7) — `32분대기-잠실...` → `잠실...`.
     *
     * 메모가 없으면 넣은 글자를 그대로 돌려준다 (앞뒤 공백만 정리).
     */
    fun stripWaitMemo(place: String?): String {
        var value = place?.trim().orEmpty()
        if (value.isEmpty()) return ""
        var guard = 0
        while (guard++ < 3) {
            val head = WAIT_MEMO_HEADS.firstNotNullOfOrNull { it.find(value) } ?: break
            val rest = value.substring(head.range.last + 1).trim()
            if (rest.count { it.isLetter() } < 2) break
            value = rest
        }
        WAIT_MEMO_TAIL.find(value)?.let { match ->
            val rest = value.substring(0, match.range.first).trim()
            if (rest.count { it.isLetter() } >= 2) value = rest
        }
        return value
    }

    /** 이 칸에 대기·정산 메모가 붙어 있는지 — 메모를 떼기 전과 후가 다르면 메모가 있다 (v1.1.7) */
    fun hasWaitMemo(place: String?): Boolean {
        val raw = place?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return stripWaitMemo(raw) != raw
    }

    /**
     * **한쪽에 대기·정산 메모가 붙은 같은 곳**인지 (v1.1.7) — 메모를 떼고 [samePlace] 로 견준다.
     *
     * 어느 쪽에도 메모가 없으면 `false` 다 — 메모 없는 정상 재운행을 같은 콜로 묶지 않는다.
     */
    fun sameWaitMemoPlace(a: String?, b: String?): Boolean {
        if (!hasWaitMemo(a) && !hasWaitMemo(b)) return false
        return samePlace(stripWaitMemo(a), stripWaitMemo(b))
    }

    /**
     * 두 장소의 **상세 주소(건물명·지번까지)가 같은지** — 동 이름만 같은 다른 콜과 가른다 (v1.0.58).
     *
     * 실기기 제보(2026-12-05): 같은 날 `정자동 젤존빌딩 → 수내동`(15,000원)을 탄 뒤
     * `정자동 백궁빌딩 → 수내동`(15,000원)을 탔는데, 동 단위(`정자동→수내동`)가 같아 두 번째 콜이
     * 자동 입력되지 않았다. 반대로 1시간 뒤 **같은 콜의 옛 화면**을 다시 열었을 때는 새 콜로 들어가면 안 된다.
     * 그래서 [samePlace](동 단위)와 별도로, 이 함수는 **앞 기호·결제 태그·말줄임만 떼고 남은 글자**로 견준다.
     *
     * - `정자동 젤존빌딩` ↔ `정자동 백궁빌딩` → 다르다 (건물이 다르면 다른 콜)
     * - `정자동 젤존빌딩` ↔ `정자동젤존빌딩` → 같다 (띄어쓰기만 다르다)
     * - `정장)논현.서울황태본점(논현로…` ↔ `●정장)논현.서울황태본점(논현로…` → 같다 (앞 기호·결제 태그만 다르다)
     * - 한쪽이 말줄임(`…`·`...`)으로 잘렸고 앞부분이 [MIN_PREFIX] 자 이상 겹치면 같다
     *
     * 빈 글자끼리는 `false` — 모르는 글자로 서로 다른 콜을 묶지 않는다.
     */
    fun sameDetailPlace(a: String?, b: String?): Boolean {
        val left = clean(a)
        val right = clean(b)
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true
        val tightLeft = left.replace(" ", "")
        val tightRight = right.replace(" ", "")
        if (tightLeft == tightRight) return true
        if (tightLeft.isEmpty() || tightRight.isEmpty()) return false
        // 말줄임으로 잘린 쪽이 있으면 남은 앞부분으로 견준다 — 목록과 상세가 같은 지점에서 잘린다
        val shared = when {
            tightLeft.startsWith(tightRight) -> tightRight.length
            tightRight.startsWith(tightLeft) -> tightLeft.length
            else -> 0
        }
        if (shared < MIN_PREFIX) return false
        return isTruncated(a) || isTruncated(b)
    }

    /**
     * 이름이 **동·읍·면 하나뿐**인가 — `삼성동` · `학암동` (v1.1.11).
     *
     * 이런 이름은 그 동네 전체를 가리키므로, **저장한 콜밭 이름이 글자 일부만 담고 있다고**
     * 그 자리로 정하면 안 된다. 실기기 제보(2026-12-14): 강남 `삼성동` 이 저장한 콜밭 `삼성`
     * (서울 강동구 상일동, 메모 `삼성콜밭`)의 좌표로 그려져 하루 동선 지도에서 삼성동이
     * 상일동 쪽에 찍혔다. 부르는 쪽([com.youngsu.daeriledger.data.SpotLocator.looseNameMatch] ·
     * [com.youngsu.daeriledger.report.ReportPlaceResolver])이 이 물음으로 **동이 같은지**를 함께 본다.
     */
    fun isBareAreaName(name: String?): Boolean {
        val text = name?.replace(" ", "")?.trim().orEmpty()
        if (text.isEmpty()) return false
        // `분당정자`·`분당운중` 같은 생활권 약칭도 동네 전체를 가리키는 이름이다 (v1.1.48)
        //  앞 표시기호·결제 태그(`카드]정장)분당정자`)를 뗀 글자가 약칭 그대로면 동네 이름만 있는 칸이다
        if (AREA_ALIASES.containsKey(clean(name).replace(" ", ""))) return true
        return dongOf(text) == text
    }

    /**
     * 두 장소가 **같은 곳**인지 — 같은 콜이 주소 표기만 달리해 두 번 등록되는 것을 막는 기준 (v1.0.41).
     *
     * 1. 둘 다 동 이름을 찾을 수 있으면 **동 이름**으로 견준다 (`신현동` ↔ `경기 광주시 신현동 504-13` ○).
     *    읍·면 아래 `리` 표기는 떼고 견준다 (`마장면오천리` ↔ `마장면` ○, v1.0.57).
     * 2. 한쪽이라도 동을 못 찾으면(도로명·건물명·**말줄임으로 잘린 주소**) 말줄임 기호와 중복 공백을 뗀
     *    글자로 견준다.
     *    - 글자가 완전히 같으면 같은 곳 (`경기 용인시 처인구 ...` ↔ `경기 용인시 처인구 ...` ○)
     *    - 한쪽이 말줄임으로 잘렸거나 앞부분이 [MIN_PREFIX] 자 이상 겹치면 같은 곳
     *      (`경기 용인시 처인구 ...` ↔ `경기 용인시 처인구 역북동 123` ○)
     *
     * 동도 못 찾고 글자도 비어 있으면 `false` — 모르는 글자끼리 묶어 서로 다른 콜을 지우지 않는다.
     */
    fun samePlace(a: String?, b: String?): Boolean {
        val left = a?.trim().orEmpty()
        val right = b?.trim().orEmpty()
        if (left.isEmpty() || right.isEmpty()) return false

        val leftDong = dongOf(left)
        val rightDong = dongOf(right)
        // 읍·면 아래 `리` 표기는 화면마다 다르다 — `마장면오천리` ↔ `마장면` 은 같은 동네 (v1.0.57)
        if (leftDong.isNotEmpty() && rightDong.isNotEmpty()) {
            return sameTown(leftDong, rightDong)
        }

        val cleanLeft = clean(left)
        val cleanRight = clean(right)
        if (cleanLeft.isEmpty() || cleanRight.isEmpty()) return false
        if (cleanLeft == cleanRight) return true

        val shared = when {
            cleanLeft.startsWith(cleanRight) -> cleanRight.length
            cleanRight.startsWith(cleanLeft) -> cleanLeft.length
            else -> 0
        }
        if (shared == 0) return false
        // 잘린 주소는 남은 앞부분을 믿고, 말줄임이 없으면 넉넉히(4자 이상) 겹칠 때만 같은 곳으로 본다
        return isTruncated(left) || isTruncated(right) || shared >= MIN_PREFIX
    }
}
