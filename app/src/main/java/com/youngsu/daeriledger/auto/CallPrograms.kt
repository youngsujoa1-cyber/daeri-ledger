package com.youngsu.daeriledger.auto

/**
 * 콜 화면을 읽을 대리기사 앱 목록.
 *
 * `programId` 는 대리장부의 플랫폼 id 라서, 자동 입력으로 기록을 만들면 그 프로그램의
 * 수수료율·보험·세금 규칙이 그대로 적용된다 (Payout 이 계산).
 *
 * **v1.0.44 — `콜 감지 앱 고르기` 를 없앴다.** 사용자가 앱을 하나하나 고르지 않아도
 * 지원하는 대리 앱(카카오T 대리·티맵 대리·로지 1/2/3/D1~D4/분할·콜마너 1/2/3/분할·아이콘·
 * 핸들포유·호출앱)을 모두 알아서 찾는다. 그래서 감시 판정은 저장된 선택 목록
 * (`watched_call_apps`·`excluded_call_apps`)을 **보지 않는다** — 예전에 [제거] 해 둔 앱도
 * 다시 읽는다.
 *
 * 앱마다 콜 화면이 비슷해도 패키지 이름은 버전·배포판마다 다르다. 그래서 두 길로 찾는다.
 * 1. **패키지 이름 키워드** — `kakao`·`tmap`·`logisoft`·`callmaner` …
 * 2. **앱 표시 이름** — `카카오T 대리`, `티맵 대리`, `로지분할`, `콜마너분할`, `TMAP 대리 기사님`, `아이콘` …
 *
 * 반대로 **일반 내비·지도·브라우저·메신저**는 브랜드가 같아도 콜 앱으로 보지 않는다
 * (카카오내비·티맵·네이버지도·카카오톡 …). 이 판정은 [AppSettings.isWatchedApp] 이 그대로 쓴다.
 */
data class WatchedApp(
    val packageName: String,
    val programId: String,
    val label: String
)

object CallPrograms {

    /** 스토어에서 확인한 실제 패키지 — 프로그램 이름을 붙여 주는 기본 목록 */
    val KNOWN: List<WatchedApp> = listOf(
        WatchedApp("com.kakao.wheel.driver", "kakao", "카카오T 대리"),
        WatchedApp("com.tmapmobility.drive.driver", "tmap", "티맵 대리"),
        WatchedApp("com.logisoft.Logi4", "roji", "로지D1"),
        // 실기기 진단 캡처(2026-12-02 17:45~17:46)로 확인한 로지 D2·D3 (v1.0.45)
        WatchedApp("com.logisoft.Logi5", "roji", "로지D2"),
        WatchedApp("com.logisoft.Logi6", "roji", "로지D3"),
        WatchedApp("com.callmanerdriver2sharp1", "colmaner", "콜마너"),
        WatchedApp("com.callmanerdriver2sharp2", "colmaner", "콜마너2"),
        WatchedApp("com.callmanerdriver2sharp3", "colmaner", "콜마너3"),
        // 콜마너분할 — 실기기 진단 캡처(2026-12-02 17:41)로 확인 (v1.0.45)
        WatchedApp("com.jway.partition", "colmaner", "콜마너분할"),
        // ---- v1.0.56 — 플레이스토어에서 확인한 지역 대리 앱 (2026-12-04)
        //  대구사랑 기사앱 · 대구시민 기사용앱은 개발사(큐텍)의 같은 계열 패키지를 쓴다 — 꼬리로 가른다
        WatchedApp("ddriver.qtec.com.dsarang", "daegusarang", "대구사랑 기사앱"),
        WatchedApp("ddriver.qtec.com.ddiver", "daegucitizen", "대구시민 기사용앱"),
        // 예전 대구시민 기사앱 (2018년 판) — 아직 이 패키지로 깔린 기기가 있다
        WatchedApp("com.qtech.activity", "daegucitizen", "대구시민대리운전(기사앱)"),
        WatchedApp("com.threecall.tmobile", "trincall", "트리콜 드라이버"),
        WatchedApp("net.roads.roadwork", "openmile", "오픈마일 탁송기사")
        // 슈퍼드라이버·대구세종은 스토어 패키지를 확인하지 못했다 — 이름·패키지 낱말로만 잡는다
    )

    val DEFAULT_PACKAGES: Set<String> = KNOWN.map { it.packageName }.toSet()

    /**
     * **콜 화면을 읽지 않는 대리 앱** — 핸들포유 (v1.0.45).
     *
     * 사용자 지시(2026-12-02): `"핸들은 그럼 앱 감지에서 빼자ㅎ"`.
     * 핸들포유 기사용(`com.handle4u.driver`)은 `FLAG_SECURE` 로 콜 목록 글자를 접근성에 내주지 않아
     * `주변오더`·`공지사항` 같은 메뉴 글자만 읽힌다. 읽어 봐야 콜이 안 나오므로 감지 대상에서 뺀다.
     *
     * 대신 **어플 스티커**와 **수수료 계산(핸들 플랫폼)** 은 그대로 쓴다 — 감지는 시킨 것만 따로 본다.
     */
    private val NO_CAPTURE_PACKAGES = listOf("handle4u", "handleforyou", "handlemobile")

    private val NO_CAPTURE_LABELS = listOf("핸들포유", "핸들 포유")

    /** 화면 읽기(콜 감지)에서 빼는 앱인지 — 핸들포유처럼 글자를 안 내주는 앱 (v1.0.45) */
    fun isNoCaptureApp(packageName: String?, appLabel: String? = null): Boolean {
        val pkg = packageName.orEmpty().lowercase()
        val label = appLabel.orEmpty()
        return NO_CAPTURE_PACKAGES.any { pkg.contains(it) } || NO_CAPTURE_LABELS.any { label.contains(it) }
    }

    /**
     * 스티커로는 띄우지만 콜 화면은 읽지 않는 앱 — 핸들포유 계열 (v1.0.45).
     * 예전 콜 감지 목록을 스티커 목록으로 옮길 때, 이 앱이 스티커에서 사라지지 않게 한다.
     */
    fun isStickerOnlyApp(packageName: String?, appLabel: String? = null): Boolean =
        isNoCaptureApp(packageName, appLabel)

    /**
     * **대리장부 가족 앱** — 원본(`com.youngsu.daeriledger`)과 Pro(`…​.pro`), 그 밖에 `com.youngsu.*`.
     *
     * 이 앱들은 콜 앱이 **아니다**. 그런데 원본 앱 이름이 `대리장부` 라서 `대리` 키워드에 걸려
     * 어제 매출 화면(`태평리 → 동탄` · `총수입 348,100원`)이 `떴던 콜` 로 잡히는 일이 있었다.
     * 그래서 이름·패키지로 자동 감지하기 **전에** 이 목록으로 먼저 걸러 낸다 (v1.0.34).
     */
    val OWN_PACKAGES: Set<String> = setOf(
        "com.youngsu.daeriledger",
        "com.youngsu.daeriledger.pro"
    )

    /** 대리장부 가족 앱(원본·Pro·앞으로 만들 `com.youngsu.*`)인지 — 이 앱은 절대 읽지 않는다 */
    fun isOwnApp(packageName: String?): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg in OWN_PACKAGES) return true
        return pkg.startsWith("com.youngsu.", ignoreCase = true)
    }

    /**
     * **절대 읽지 않는 앱** — 홈(런처)·시스템 UI·설정·메신저·브라우저·일반 내비.
     *
     * 실기기에서 One UI 홈의 알림 미리보기(`오!! '떴던 콜 1건 (태평리 → 동탄)' 잡혔어요!!`)와
     * 카톡 화면까지 콜로 잡히던 문제, 어플 스티커에 일반 티맵(T 로고)이 같이 떠서 자리를 차지하던
     * 문제를 막는다. v1.0.44 에서 카카오내비·네이버지도·구글지도와 메신저·브라우저를 더 넣었다.
     */
    val BLOCKED_PACKAGES: Set<String> = setOf(
        // 일반 승용차 내비게이션 — 대리 콜 앱이 아니다
        "com.skt.tmap.ku",
        "com.skt.tmap",
        "com.skt.tmap.kt",
        "com.locnall.KimGiSa",          // 카카오내비
        "com.nhn.android.nmap",         // 네이버 지도
        "com.google.android.apps.maps", // 구글 지도
        // 홈·시스템 UI·설정
        "com.sec.android.app.launcher",
        "com.android.systemui",
        "com.android.settings",
        // 메신저
        "com.kakao.talk",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.samsung.android.dialer",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.contacts",
        "com.samsung.android.app.contacts",
        "com.facebook.orca",
        "com.instagram.android",
        "org.telegram.messenger",
        "com.whatsapp",
        "jp.naver.line.android",
        "com.nhn.android.band",
        // 브라우저
        "com.android.chrome",
        "com.sec.android.app.sbrowser",
        "com.naver.whale",
        "com.whale.browser",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.android.browser",
        "com.google.android.googlequicksearchbox"
    )

    /** 실행기·시스템 UI 처럼 이름으로도 걸러야 하는 앱 — `launcher`·`systemui` 가 들어가는 패키지 */
    private val BLOCKED_HINTS = listOf(
        "launcher", "systemui", "home.samsung", "oneui.home", "touchwiz",
        // 일반 티맵 내비 — 대리 콜 앱(`com.tmapmobility.drive.driver`)과 패키지가 다르다
        "skt.tmap.ku"
    )

    /** 홈·시스템·메신저·브라우저처럼 **콜 앱이 아닌** 앱인지 — 감시 대상 판정의 첫 번째 문 */
    fun isBlockedApp(packageName: String?): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg in BLOCKED_PACKAGES) return true
        val lower = pkg.lowercase()
        return BLOCKED_HINTS.any { lower.contains(it) }
    }

    /** 패키지 이름에 이 낱말이 있으면 그 프로그램으로 본다 */
    private val PACKAGE_KEYWORDS: List<Pair<String, String>> = listOf(
        "wheel.driver" to "kakao",
        "kakaomobility" to "kakao",
        "kakao" to "kakao",
        "tmapmobility" to "tmap",
        "skt.tmap" to "tmap",
        "tmap" to "tmap",
        "logisoft" to "roji",
        "logi" to "roji",
        "callmaner" to "colmaner",
        "colmaner" to "colmaner",
        "cmnp" to "colmaner",
        // 콜마너분할 — `com.jway.partition` (v1.0.45 실기기 확인)
        "jway" to "colmaner",
        // 호출앱기사 (`CALL APP DRIVER`) — 대리기사용 콜 앱 (v1.0.35)
        "callapp" to "callapp",
        "call_app" to "callapp",
        "iconsf" to "icon",
        "icondriver" to "icon",
        // 핸들포유 — 화면은 읽지 않지만(FLAG_SECURE) 수수료 계산용 프로그램 이름은 맞춰 둔다
        "handle4u" to "handle",
        "handleforyou" to "handle",
        "handleforyou.driver" to "handle",
        "handlemobile" to "handle",
        "handle" to "handle",
        // ---- v1.0.56 — 지역 대리 앱 (대구사랑·대구시민·대구세종·트리콜·수퍼드라이버·오픈마일·별대리)
        //  대구사랑 기사앱 `ddriver.qtec.com.dsarang`
        "dsarang" to "daegusarang",
        "daegusarang" to "daegusarang",
        //  대구시민 기사용앱 `ddriver.qtec.com.ddiver`
        "qtec.com.ddiver" to "daegucitizen",
        "daegucitizen" to "daegucitizen",
        "daegusejong" to "daegusejong",
        //  대구세종(`세종연합`) — 스토어 패키지를 확인하지 못했다. 화면 머리글이 `세종연합` 이라
        //  패키지에 같은 낱말이 있으면 대구세종으로 본다 (v1.0.57)
        "sejong" to "daegusejong",
        //  트리콜 드라이버 `com.threecall.tmobile`
        "threecall" to "trincall",
        "trincall" to "trincall",
        "tricall" to "trincall",
        //  수퍼드라이버 — 스토어 패키지를 확인하지 못했다. `com.driver.superdriver` 같은 게임 패키지가 있어
        //  패키지 낱말로는 잡지 않는다 — 앱 이름(`수퍼드라이버`·`SuperDriver`)으로만 잡는다
        //  오픈마일 탁송기사 `net.roads.roadwork` (구 로드윈)
        "roadwork" to "openmile",
        "openmile" to "openmile",
        //  별대리 `com.ywmobile.app.byuldaeri`
        "byuldaeri" to "byuldaeri"
    )

    /**
     * 앱 **표시 이름**에 이 낱말이 있으면 대리 콜 앱으로 본다.
     * `분할` 은 화면을 나눠 보는 보조 앱(로지분할·콜마너분할)이라 원본과 같은 프로그램으로 묶는다.
     * 숫자가 붙은 `로지 1/2/3`·`콜마너 1/2/3` 도 같은 낱말로 잡힌다.
     */
    private val LABEL_KEYWORDS: List<Pair<String, String>> = listOf(
        "카카오" to "kakao",
        "kakao" to "kakao",
        "티맵" to "tmap",
        "tmap" to "tmap",
        "로지" to "roji",
        "logi" to "roji",
        "콜마너" to "colmaner",
        "callmaner" to "colmaner",
        "colmaner" to "colmaner",
        // 호출앱기사 — 이름에 `호출앱` 이 있으면 대리 콜 앱으로 본다 (v1.0.35)
        "호출앱" to "callapp",
        "callapp" to "callapp",
        "call app" to "callapp",
        "아이콘" to "icon",
        "icon" to "icon",
        "핸들포유" to "handle",
        "핸들 포유" to "handle",
        "핸들" to "handle",
        // ---- v1.0.56 — 지역 대리 앱. 앱 이름에 `… 대리운전` 이 붙어도, 지역 이름만으로 잡는다
        "대구사랑" to "daegusarang",
        "daegusarang" to "daegusarang",
        "대구시민" to "daegucitizen",
        "daegucitizen" to "daegucitizen",
        "대구세종" to "daegusejong",
        "daegusejong" to "daegusejong",
        // v1.0.57 — 대구세종 앱의 실제 브랜드 이름은 `세종연합`(`함께하는 세종연합`)이다
        "세종연합" to "daegusejong",
        "sejong" to "daegusejong",
        "트리콜" to "trincall",
        "trincall" to "trincall",
        "tricall" to "trincall",
        "threecall" to "trincall",
        "수퍼드라이버" to "superdrive",
        "슈퍼드라이버" to "superdrive",
        "superdriver" to "superdrive",
        "오픈마일" to "openmile",
        "openmile" to "openmile",
        "별대리" to "byuldaeri",
        "byuldaeri" to "byuldaeri"
    )

    /**
     * **화면을 나눠 보는 보조 앱** — `SMART DUAL`(스마트 듀얼)처럼 두 앱을 한 화면에 띄우는 앱.
     *
     * 콜 앱은 아니지만 사용자가 이 안에서 로지·카카오T 대리를 함께 띄워 쓰기 때문에
     * 스티커로 띄우고 화면 글자도 읽을 대상에 넣는다 (v1.0.36 실기기 스티커 캡처).
     * 어느 대리 앱인지 알 수 없어 프로그램은 [CallIntake.FALLBACK_PROGRAM] 으로 둔다.
     */
    private val SPLIT_UTILITY_LABELS = listOf(
        "smart dual", "smartdual", "smart_dual", "스마트 듀얼", "스마트듀얼", "스마트 듀얼"
    )

    /** 이름에 이 낱말이 있어야 `대리 앱` 후보로 본다 — 지도·내비 앱을 잘못 잡지 않게 */
    private val CALL_HINTS = listOf("대리", "기사", "탁송", "콜", "분할", "driver")

    /**
     * **브랜드만으로도 대리 앱이라고 알아보는 이름** — 일반 앱에 쓰이지 않는 고유 이름.
     *
     * `아이콘` 처럼 이름에 `대리·기사` 가 없는 앱도 잡기 위한 길이다 (v1.0.44).
     * 카카오·티맵은 일반 내비에도 쓰이므로 여기에 넣지 않는다 — 그 둘은 [CALL_HINTS] 가 있어야 콜 앱이다.
     */
    private val DISTINCT_LABELS = listOf(
        "로지", "logi", "콜마너", "callmaner", "colmaner",
        "아이콘", "핸들포유", "핸들 포유", "핸들",
        "호출앱", "call app",
        // v1.0.56 — 지역 대리 앱. 이름에 `대리·기사` 가 없어도 이 이름만으로 대리 앱이다
        "대구사랑", "daegusarang", "대구시민", "daegucitizen", "대구세종", "daegusejong",
        // v1.0.57 — 대구세종 앱의 실제 브랜드 이름은 `세종연합` 이다(실기기 화면 머리글)
        "세종연합",
        "트리콜", "trincall", "tricall", "threecall",
        "수퍼드라이버", "슈퍼드라이버", "superdriver",
        "오픈마일", "openmile", "별대리", "byuldaeri"
    )

    /**
     * **브랜드만으로도 대리 앱이라고 알아보는 패키지** — 원본·분할·버전판이 모두 이 낱말을 쓴다.
     * `logi` 는 로지 1/2/3·D1~D4 의 패키지에 공통으로 들어간다 (v1.0.45).
     */
    private val DISTINCT_PACKAGES = listOf(
        "logisoft", "logi", "callmaner", "colmaner", "cmnp", "jway",
        "icondriver", "iconsf",
        "handleforyou", "handlemobile",
        "callappdriver",
        // v1.0.56 — 지역 대리 앱의 고유 패키지 낱말.
        // `superdrive` 는 이름에만 쓴다 — `com.driver.superdriver` 같은 게임도 있어 패키지로는 잡지 않는다
        "dsarang", "qtec.com.ddiver", "daegusarang", "daegucitizen", "daegusejong",
        "threecall", "trincall", "tricall", "roadwork", "openmile", "byuldaeri"
    )

    /**
     * **일반 내비·지도 앱 이름** — 브랜드가 같아도 콜 앱으로 보지 않는다.
     * `카카오내비`·`네이버지도`·`카카오맵`·`티맵`·`T map` 이 여기에 걸린다.
     */
    private val NAV_LABELS = listOf(
        "내비", "네비", "내비게이션", "네비게이션", "지도", "맵", "map", "navigation"
    )

    /** 콜 앱이 아닌 것이 확실한 이름 — 다른 회사의 `어플 스티커` 앱, 로지텍 같은 일반 브랜드 */
    private val NON_CALL_LABELS = listOf("어플 스티커", "어플스티커", "로지텍", "logitech")

    /** `logi` 낱말이 들어가도 콜 앱이 아닌 패키지 — 로지텍 주변기기 앱 (v1.0.45) */
    private val NON_CALL_PACKAGES = listOf("logitech", "logicool", "logibrother")

    fun known(packageName: String?): WatchedApp? =
        KNOWN.firstOrNull { it.packageName == packageName }

    /** 패키지 이름만으로 프로그램을 짐작한다 */
    fun programIdFor(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        known(packageName)?.let { return it.programId }
        val pkg = packageName.lowercase()
        return PACKAGE_KEYWORDS.firstOrNull { pkg.contains(it.first) }?.second
    }

    /** 패키지 이름 + 앱 표시 이름으로 프로그램을 짐작한다 (분할 앱은 이름으로 잡힌다) */
    fun programIdFor(packageName: String?, appLabel: String?): String? {
        programIdFor(packageName)?.let { return it }
        val label = appLabel?.lowercase().orEmpty()
        if (label.isBlank()) return null
        return LABEL_KEYWORDS.firstOrNull { label.contains(it.first) }?.second
    }

    /**
     * **화면 글자로 프로그램 알아보기** (v1.0.57) — 대구세종(`세종연합`)의 브랜드 줄.
     *
     * 스토어 패키지를 확인하지 못한 앱이라, 앱 이름만으로 프로그램을 못 정할 때 화면 머리글
     * (`세종연합 V.120`, `함께하는 세종연합`)과 아래 브랜드 줄(`SEJONG`)로 알아본다.
     * 다른 앱 화면에도 흔한 `세종`(지명)만으로는 잡지 않는다 — `세종연합` 이나 줄 전체가 `SEJONG` 일 때만.
     */
    fun programIdForScreen(texts: List<String>): String? {
        val sejong = texts.any { raw ->
            val line = raw.replace(SPACES, " ").trim()
            line.contains("세종연합") || line.equals("SEJONG", ignoreCase = true)
        }
        return if (sejong) "daegusejong" else null
    }

    /** 여러 칸 띄어쓰기를 한 칸으로 — 화면 줄을 견줄 때 쓴다 */
    private val SPACES = Regex("""\s+""")

    /**
     * 이 앱이 대리 콜 앱처럼 보이는지 (v1.0.44 — 사용자 목록 없이 이름·패키지만 본다).
     *
     * 순서:
     * 1. 대리장부 가족 앱·홈·메신저·브라우저·일반 내비는 아니다
     * 1-1. **핸들포유는 읽지 않는다** (v1.0.45) — `FLAG_SECURE` 로 콜 글자를 안 내준다
     * 2. `어플 스티커`·로지텍 같은 일반 앱은 아니다
     * 3. SMART DUAL 같은 분할 보조 앱은 그렇다
     * 4. `로지`·`콜마너`·`아이콘`·`핸들포유`·`호출앱` 처럼 고유한 이름·패키지면 그렇다
     *    (로지 1/2/3/D1~D4/분할, 콜마너 1/2/3/분할이 모두 여기로 온다) —
     *    `대구사랑`·`대구시민`·`대구세종`·`트리콜`·`수퍼드라이버`·`오픈마일`·`별대리` 도 지역 이름만으로 여기서 잡힌다 (v1.0.56)
     * 5. `카카오`·`티맵` 은 `대리·기사·탁송·콜·분할·driver` 가 함께 있어야 한다
     *    — 카카오내비·티맵 일반 내비를 잘못 잡지 않게
     */
    fun looksLikeCallApp(packageName: String?, appLabel: String?): Boolean {
        // 대리장부 자신·가족 앱, 홈·메신저·브라우저·일반 내비는 이름에 `대리` 가 있어도 콜 앱이 아니다
        if (isOwnApp(packageName) || isBlockedApp(packageName)) return false
        // 핸들포유처럼 화면 글자를 안 내주는 앱은 읽지 않는다 (v1.0.45 사용자 지시)
        if (isNoCaptureApp(packageName, appLabel)) return false
        val pkg = packageName.orEmpty().lowercase()
        val label = appLabel.orEmpty().lowercase()
        if (label.isBlank() && pkg.isBlank()) return false
        // 로지텍 같은 일반 브랜드 앱
        if (NON_CALL_PACKAGES.any { pkg.contains(it) }) return false
        // 다른 회사의 `어플 스티커` 앱·로지텍 — 스티커·주변기기 앱이지 콜 앱이 아니다
        if (NON_CALL_LABELS.any { label.contains(it) }) return false
        // SMART DUAL 같은 분할 보조 앱 — 그 안에서 대리 앱을 쓴다
        if (SPLIT_UTILITY_LABELS.any { label.contains(it) }) return true
        // 일반 내비·지도 — 이름에 대리·기사가 없으면 콜 앱이 아니다
        if (isGeneralNavApp(pkg, label)) return false
        // 브랜드만으로 확실한 대리 앱 (로지·콜마너·아이콘·핸들포유·호출앱)
        if (DISTINCT_PACKAGES.any { pkg.contains(it) }) return true
        if (DISTINCT_LABELS.any { label.contains(it) }) return true
        // 카카오·티맵은 `대리·기사` 같은 콜 낱말이 함께 있어야 한다
        val hasHint = CALL_HINTS.any { label.contains(it) || pkg.contains(it) }
        if (!hasHint) return false
        return PACKAGE_KEYWORDS.any { pkg.contains(it.first) } ||
            LABEL_KEYWORDS.any { label.contains(it.first) }
    }

    /**
     * 일반 내비·지도 앱인지 — 패키지가 알려진 내비 앱이거나, 이름에 `내비·지도·맵` 이 있고
     * `대리·기사·탁송·분할` 같은 콜 낱말이 없을 때.
     *
     * `TMAP 대리 기사님` 은 `map` 이 들어가도 `대리·기사` 가 있어 콜 앱으로 남는다.
     */
    private fun isGeneralNavApp(pkg: String, label: String): Boolean {
        if (pkg in BLOCKED_PACKAGES) return true
        if (NAV_LABELS.none { label.contains(it) }) return false
        return CALL_HINTS.none { label.contains(it) }
    }

    /** 화면·알림에 쓸 앱 이름 — 기본 목록에 없으면 넘겨받은 앱 이름, 그것도 없으면 `대리 앱` */
    fun labelFor(packageName: String?, appLabel: String? = null): String =
        known(packageName)?.label
            ?: appLabel?.takeIf { it.isNotBlank() }
            ?: "대리 앱"

    // ============================================================ v1.0.68 — 위젯 클래스 이름 줄 거르기
    //
    // 실기기 제보(2026-12-09 01:48, 로지D3 `상세배차정보`): `최근 읽은 콜 화면` 에 `TextView` 가
    // 14줄 연속으로 수집됐다. 콜 앱이 커스텀 뷰 대신 **클래스 이름을 글자로** 내주는 화면이라
    // (접근성 `text` 가 `TextView`, `android.widget.TextView` 로 오기도 한다) 사람이 읽을 글자가 아니다.
    // 이런 줄이 장소·요금 칸 사이에 끼면 표 행이 어긋나 같은 콜이 다른 구간으로 갈라진다.

    /** 화면 글자로 올 수 있는 안드로이드 위젯 클래스 이름 — 콜 화면 글자가 아니다 */
    private val VIEW_CLASS_NAMES = setOf(
        "view", "viewgroup", "textview", "imageview", "button", "imagebutton", "edittext",
        "checkbox", "radiobutton", "radio", "switch", "togglebutton", "spinner", "progressbar",
        "seekbar", "ratingbar", "webview", "surfaceview", "textureview", "videoview",
        "linearlayout", "relativelayout", "framelayout", "constraintlayout", "coordinatorlayout",
        "gridlayout", "tablelayout", "scrollview", "horizontalscrollview", "nestedscrollview",
        "listview", "gridview", "recyclerview", "viewpager", "viewpager2",
        "cardview", "materialcardview", "toolbar", "appbarlayout", "collapsingtoolbar",
        "textinputlayout", "textinputedittext", "floatingactionbutton", "swiperefreshlayout"
    )

    /**
     * 안드로이드 **위젯 클래스 이름만** 적힌 줄인지 (v1.0.68).
     *
     * `TextView` · `android.widget.TextView` · `android.widget.TextView{1a2b3 c4d5}` 처럼
     * 클래스 이름 하나(또는 그것에 객체 주소가 붙은 글자)면 화면 글자가 아니라고 본다.
     * 사람이 읽는 낱말(`주소 보기`·`정자동`)은 그대로 둔다 — 클래스 이름 집합에 없으면 통과.
     */
    fun isViewClassName(text: String?): Boolean {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return false
        // `android.widget.TextView{1a2b3 c4d5 …}` — 클래스 이름 뒤 객체 표기를 뗀다
        val head = raw.substringBefore('{').substringBefore('@').trim()
        if (head.isEmpty()) return false
        val simple = head.substringAfterLast('.').trim()
        if (simple.isEmpty()) return false
        return simple.lowercase() in VIEW_CLASS_NAMES
    }
}
