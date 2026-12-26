package com.youngsu.daeriledger.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 로컬 SQLite 저장소. 운행(rides)·지출(expenses)·휴무일(off_days)·내 콜밭(my_spots)과
 * 접근성 서비스가 모은 떴던 콜(seen_calls) 다섯 테이블.
 * business_day 는 'yyyy-MM-dd' 문자열로 저장해 정렬·범위 조회가 쉽다.
 */
class LedgerDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        const val DB_NAME = "daeri_ledger.db"

        /**
         * v2: 휴무일(off_days) 테이블 추가 — 기존 v1 데이터는 그대로 둔다.
         * v3: 운행에 경유지(via_place) 칸 추가 — 기존 기록은 빈 문자열로 남는다.
         * v4: 내 콜밭(my_spots)에 구분(service)·지역(area) 칸 추가 — 예전에 저장한 콜밭은
         *     `대리`·빈 지역으로 남고 이름·좌표·피크·메모는 그대로다.
         * v5: 떴던 콜(seen_calls) 테이블 추가 — Pro 판의 콜 화면 인식 목록. 기존 기록은 그대로.
         * v6: 떴던 콜에 결제 수단(payment) 칸 추가 — 화면의 `후불`/`현금` 표시를 장부까지 넘긴다.
         *     예전에 모은 콜은 `cash`(현금)로 남는다 (v1.0.55).
         * v7: 떴던 콜에 경유콜 표시(via_badge) 칸 추가 — 300자로 잘린 원문 밖에 있던 `경)` 배지도 남긴다 (v1.0.70).
         *     예전에 모은 콜은 `0`(표시 없음)으로 남는다.
         * v8: 운행에 운행 시간(duration_minutes) 칸 추가 — 하루 운행 리포트가 `운행 41분 · 대기 12분` 처럼
         *     콜마다 쓴 시간과 기다린 시간을 나눠 보여 준다 (v1.1.1). 예전 11,876건은 `0`(안 적음)으로 남고,
         *     떴던 콜에는 배차 시각(assigned_at)·운행 완료 시각(completed_at)을 남겨 자동 운행 시간 계산에 쓴다.
         * v9: 떴던 콜에 **콜이 떴던 순간의 내 위치(at_lat·at_lng)** 와 **출발지까지 거리(distance_m)** 칸 추가 (v1.1.19).
         *     예전에 모은 콜은 위치·거리가 NULL(모름)로 남고, 새로 잡히는 콜부터 채워진다.
         * v10: **투폰·쓰리폰 묶기** — 운행(rides)·지출(expenses)에 sync_id(기기 사이에서 같은 기록을 알아보는 UUID)·
         *     updated_at(마지막 수정 시각, 마지막에 쓴 쪽이 이긴다)·dirty(아직 서버에 안 올린 변경)·origin(적은 기기) 칸,
         *     휴무일(off_days)에 updated_at·dirty 칸을 더하고, 지운 기록을 전파할 sync_tombstones 테이블을 만든다 (v1.1.26).
         *     예전 기록은 값이 하나도 바뀌지 않고 sync_id 만 새로 만들어 채운다 — 묶기 전까지 dirty=0 이다.
         * v11: 떴던 콜(seen_calls)에 **콜 고유 번호(external_key)** 칸 추가 (v1.1.44) —
         *     로지 `발주사 이용개시번호`·`오더번호`, 콜마너 `운행번호` 로 같은 콜을 시간 창과 무관하게 차단한다.
         *     예전 줄은 `''`(번호 모름)로 남고, 이미 모아 둔 원문에서 번호를 읽을 수 있으면 그 값으로 채운다.
         *     기존 seen_calls·rides 행은 하나도 지우거나 고치지 않는다.
         */
        const val DB_VERSION = 11

        const val T_RIDES = "rides"
        const val T_EXPENSES = "expenses"
        const val T_OFF_DAYS = "off_days"

        const val C_ID = "id"
        const val C_BUSINESS_DAY = "business_day"
        const val C_TIME = "time_ms"
        const val C_PLATFORM = "platform"
        const val C_SERVICE = "service"
        const val C_PAYMENT = "payment"
        const val C_GROSS = "gross"
        const val C_FEE_PERCENT = "fee_percent"
        const val C_FEE_AMOUNT = "fee_amount"
        const val C_TIP = "tip"
        const val C_INSURANCE = "insurance_amount"
        const val C_FROM = "from_place"
        const val C_VIA = "via_place"
        const val C_TO = "to_place"
        const val C_MEMO = "memo"
        const val C_SPOT = "spot"
        const val T_SPOTS = "my_spots"
        const val C_LAT = "lat"
        const val C_LNG = "lng"
        const val C_PEAK = "peak"
        const val C_AREA = "area"
        const val C_SETTLED = "settled"
        const val C_CREATED = "created_at"

        /** 운행 시간(분) — v8. 0 이면 안 적은 기록 */
        const val C_DURATION = "duration_minutes"

        /** 운행의 실제 GPS 좌표 — v8. 자동 콜카드가 남긴 값이 없으면 NULL */
        const val C_FROM_LAT = "from_lat"
        const val C_FROM_LNG = "from_lng"
        const val C_TO_LAT = "to_lat"
        const val C_TO_LNG = "to_lng"
        const val C_CATEGORY = "category"
        const val C_AMOUNT = "amount"

        // ---- 떴던 콜 (seen_calls) — 접근성 서비스가 콜 앱 화면에서 읽어 모은 콜
        const val T_SEEN_CALLS = "seen_calls"
        const val C_CAPTURED_AT = "captured_at"
        const val C_PROGRAM_ID = "program_id"
        const val C_PROGRAM_LABEL = "program_label"
        const val C_STATUS = "status"
        const val C_PACKAGE = "package_name"
        const val C_AUTO_ENTERED = "auto_entered"
        const val C_RIDE_ID = "ride_id"
        const val C_DISMISSED = "dismissed"
        const val C_RAW = "raw_snippet"
        const val C_SEEN_PAYMENT = "payment"
        const val C_SEEN_VIA_BADGE = "via_badge"

        /** 떴던 콜 — 배차된 시각·운행을 마친 시각 (v8). 자동 운행 시간 계산의 근거 */
        const val C_ASSIGNED_AT = "assigned_at"
        const val C_COMPLETED_AT = "completed_at"

        /** 떴던 콜 — **콜이 떴던 순간의 내 위치**와 **출발지까지 거리(미터)** (v9 · v1.1.19) */
        const val C_AT_LAT = "at_lat"
        const val C_AT_LNG = "at_lng"
        const val C_DISTANCE_M = "distance_m"

        /** 떴던 콜 — **콜 고유 번호 토큰** (`logi:launch:…|logi:order:…`, `cm:ride:…`) (v11 · v1.1.44) */
        const val C_EXTERNAL_KEY = "external_key"

        // ---- 투폰·쓰리폰 묶기 (v10 · v1.1.26)
        /** 기기 사이에서 같은 기록을 알아보는 고정 UUID — 한 번 만들면 바뀌지 않는다 */
        const val C_SYNC_ID = "sync_id"

        /** 마지막으로 고친 시각(ms) — 기기마다 다른 시계를 넘어 마지막 수정이 이긴다 */
        const val C_UPDATED_AT = "updated_at"

        /** 아직 서버(일지)에 올리지 못한 변경인지 — 1 이면 다음 동기화에 올린다 */
        const val C_DIRTY = "dirty"

        /** 이 기록을 적은 기기 id — 다른 폰에서 온 기록인지 가르고, 교차 기기 중복을 걸러낼 때 쓴다 */
        const val C_ORIGIN = "origin"

        /** 지운 기록(삭제 전파용 tombstone) 테이블 — sync_id·kind·deleted_at·dirty */
        const val T_TOMBSTONES = "sync_tombstones"
        const val C_DELETED_AT = "deleted_at"
        const val C_KIND = "kind"
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $T_RIDES (
                $C_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $C_BUSINESS_DAY TEXT NOT NULL,
                $C_TIME INTEGER NOT NULL,
                $C_PLATFORM TEXT NOT NULL,
                $C_SERVICE TEXT NOT NULL,
                $C_PAYMENT TEXT NOT NULL,
                $C_GROSS INTEGER NOT NULL DEFAULT 0,
                $C_FEE_PERCENT REAL NOT NULL DEFAULT 0,
                $C_FEE_AMOUNT INTEGER NOT NULL DEFAULT 0,
                $C_TIP INTEGER NOT NULL DEFAULT 0,
                $C_INSURANCE INTEGER NOT NULL DEFAULT 0,
                $C_FROM TEXT NOT NULL DEFAULT '',
                $C_VIA TEXT NOT NULL DEFAULT '',
                $C_TO TEXT NOT NULL DEFAULT '',
                $C_MEMO TEXT NOT NULL DEFAULT '',
                $C_SPOT TEXT NOT NULL DEFAULT '',
                $C_SETTLED INTEGER NOT NULL DEFAULT 1,
                $C_CREATED INTEGER NOT NULL DEFAULT 0,
                $C_DURATION INTEGER NOT NULL DEFAULT 0,
                $C_FROM_LAT REAL,
                $C_FROM_LNG REAL,
                $C_TO_LAT REAL,
                $C_TO_LNG REAL,
                $C_SYNC_ID TEXT NOT NULL DEFAULT '',
                $C_UPDATED_AT INTEGER NOT NULL DEFAULT 0,
                $C_DIRTY INTEGER NOT NULL DEFAULT 0,
                $C_ORIGIN TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_rides_day ON $T_RIDES($C_BUSINESS_DAY)")
        db.execSQL("CREATE INDEX idx_rides_platform ON $T_RIDES($C_PLATFORM)")
        db.execSQL("CREATE INDEX idx_rides_sync ON $T_RIDES($C_SYNC_ID)")
        db.execSQL(
            """
            CREATE TABLE $T_EXPENSES (
                $C_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $C_BUSINESS_DAY TEXT NOT NULL,
                $C_TIME INTEGER NOT NULL,
                $C_CATEGORY TEXT NOT NULL,
                $C_AMOUNT INTEGER NOT NULL DEFAULT 0,
                $C_MEMO TEXT NOT NULL DEFAULT '',
                $C_CREATED INTEGER NOT NULL DEFAULT 0,
                $C_SYNC_ID TEXT NOT NULL DEFAULT '',
                $C_UPDATED_AT INTEGER NOT NULL DEFAULT 0,
                $C_DIRTY INTEGER NOT NULL DEFAULT 0,
                $C_ORIGIN TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_expenses_day ON $T_EXPENSES($C_BUSINESS_DAY)")
        db.execSQL("CREATE INDEX idx_expenses_sync ON $T_EXPENSES($C_SYNC_ID)")
        createSyncTombstones(db)
        createOffDays(db)
        createSeenCalls(db)
        db.execSQL(
            """
            CREATE TABLE $T_SPOTS (
                $C_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                $C_LAT REAL,
                $C_LNG REAL,
                $C_PEAK TEXT NOT NULL DEFAULT '',
                $C_MEMO TEXT NOT NULL DEFAULT '',
                $C_CREATED INTEGER NOT NULL DEFAULT 0,
                $C_SERVICE TEXT NOT NULL DEFAULT 'daeri',
                $C_AREA TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 → v2: 휴무일 테이블만 더한다. 기존 운행·지출 기록은 건드리지 않는다.
        // (CREATE TABLE IF NOT EXISTS 라, 이미 만들어져 있어도 안전하다)
        if (oldVersion < 2) createOffDays(db)
        // v2 → v3: 운행에 경유지 칸만 더한다. ALTER TABLE ADD COLUMN 이라 기존 행은
        // 다시 쓰지 않고, 11,876건이 그대로 남은 채 새 칸만 빈 문자열로 채워진다.
        if (oldVersion < 3) addViaColumn(db)
        // v3 → v4: 내 콜밭에 구분·지역 칸만 더한다. 저장해 둔 콜밭 이름·좌표·피크·메모는 그대로.
        if (oldVersion < 4) addSpotColumns(db)
        // v4 → v5: 떴던 콜 테이블만 더한다. 운행·지출·콜밭 기록은 건드리지 않는다.
        if (oldVersion < 5) createSeenCalls(db)
        // v5 → v6: 떴던 콜에 결제 수단 칸만 더한다. 예전 줄은 `cash`(현금)로 남는다.
        if (oldVersion < 6) addSeenCallPaymentColumn(db)
        // v6 → v7: 떴던 콜에 경유콜 표시 칸만 더한다. 예전 줄은 `0`(표시 없음)으로 남는다 (v1.0.70).
        if (oldVersion < 7) addSeenCallViaBadgeColumn(db)
        // v7 → v8: 운행에 운행 시간(분) 칸, 떴던 콜에 배차·운행 완료 시각 칸만 더한다 (v1.1.1).
        //  ALTER TABLE ADD COLUMN 이라 기존 11,876건은 다시 쓰지 않고 새 칸만 `0` 으로 채워진다.
        if (oldVersion < 8) addDurationColumns(db)
        // v8 → v9: 떴던 콜에 콜이 떴던 순간의 내 위치·출발지까지 거리 칸만 더한다 (v1.1.19).
        //  예전에 모은 콜은 NULL(모름)로 남고, 목록·미니 팝업은 그 줄만 거리 없이 보여 준다.
        if (oldVersion < 9) addSeenCallDistanceColumns(db)
        // v9 → v10: 투폰·쓰리폰 묶기 — 운행·지출·휴무일에 sync 칸을 더하고 지운 기록 테이블을 만든다 (v1.1.26).
        //  값은 그대로, sync_id·updated_at 만 새로 채운다. dirty=0 이라 묶기 전에는 아무것도 올라가지 않는다.
        if (oldVersion < 10) addSyncColumns(db)
        // v10 → v11: 떴던 콜에 콜 고유 번호(external_key) 칸만 더한다 (v1.1.44).
        //  ALTER TABLE ADD COLUMN 이라 기존 행은 그대로 남고, 새 칸만 `''` 로 채워진다.
        if (oldVersion < 11) addSeenCallExternalKeyColumn(db)
    }

    /**
     * v10 — **투폰·쓰리폰 묶기** 저장 칸 (v1.1.26).
     *  - rides / expenses: sync_id·updated_at·dirty·origin
     *  - off_days: updated_at·dirty
     *  - 새 테이블 sync_tombstones (지운 기록을 다른 폰에 알려 주는 tombstone)
     *
     * 기존 11,876건은 금액·날짜 같은 값이 하나도 바뀌지 않는다 — sync_id 만 UUID 모양으로 새로 만들어 채운다.
     * 이미 있는 칸은 건너뛰어, 같은 업그레이드를 두 번 올려도 안전하다.
     */
    private fun addSyncColumns(db: SQLiteDatabase) {
        for (table in listOf(T_RIDES, T_EXPENSES)) {
            if (!hasTable(db, table)) continue
            if (!hasColumn(db, table, C_SYNC_ID)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $C_SYNC_ID TEXT NOT NULL DEFAULT ''")
            }
            if (!hasColumn(db, table, C_UPDATED_AT)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $C_UPDATED_AT INTEGER NOT NULL DEFAULT 0")
            }
            if (!hasColumn(db, table, C_DIRTY)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $C_DIRTY INTEGER NOT NULL DEFAULT 0")
            }
            if (!hasColumn(db, table, C_ORIGIN)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $C_ORIGIN TEXT NOT NULL DEFAULT ''")
            }
        }
        if (hasTable(db, T_OFF_DAYS)) {
            if (!hasColumn(db, T_OFF_DAYS, C_UPDATED_AT)) {
                db.execSQL("ALTER TABLE $T_OFF_DAYS ADD COLUMN $C_UPDATED_AT INTEGER NOT NULL DEFAULT 0")
            }
            if (!hasColumn(db, T_OFF_DAYS, C_DIRTY)) {
                db.execSQL("ALTER TABLE $T_OFF_DAYS ADD COLUMN $C_DIRTY INTEGER NOT NULL DEFAULT 0")
            }
        }
        createSyncTombstones(db)
        if (hasTable(db, T_RIDES)) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rides_sync ON $T_RIDES($C_SYNC_ID)")
        }
        if (hasTable(db, T_EXPENSES)) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_expenses_sync ON $T_EXPENSES($C_SYNC_ID)")
        }
        // 예전 기록에 고정 UUID(sync_id) 를 채운다 — 한 줄마다 randomblob 이 새로 뽑힌다
        val uuidExpr = "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || " +
            "substr(lower(hex(randomblob(2))), 2) || '-a' || substr(lower(hex(randomblob(2))), 2) || '-' || " +
            "lower(hex(randomblob(6)))"
        if (hasTable(db, T_RIDES)) {
            db.execSQL("UPDATE $T_RIDES SET $C_SYNC_ID = $uuidExpr WHERE $C_SYNC_ID = ''")
            db.execSQL(
                "UPDATE $T_RIDES SET $C_UPDATED_AT = CASE WHEN $C_CREATED > 0 THEN $C_CREATED ELSE $C_TIME END " +
                    "WHERE $C_UPDATED_AT = 0"
            )
        }
        if (hasTable(db, T_EXPENSES)) {
            db.execSQL("UPDATE $T_EXPENSES SET $C_SYNC_ID = $uuidExpr WHERE $C_SYNC_ID = ''")
            db.execSQL(
                "UPDATE $T_EXPENSES SET $C_UPDATED_AT = CASE WHEN $C_CREATED > 0 THEN $C_CREATED ELSE $C_TIME END " +
                    "WHERE $C_UPDATED_AT = 0"
            )
        }
        if (hasTable(db, T_OFF_DAYS)) {
            db.execSQL("UPDATE $T_OFF_DAYS SET $C_UPDATED_AT = $C_CREATED WHERE $C_UPDATED_AT = 0")
        }
    }

    /** 지운 기록(삭제 전파용 tombstone) 테이블 — v10 */
    private fun createSyncTombstones(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $T_TOMBSTONES (
                $C_SYNC_ID TEXT PRIMARY KEY,
                $C_KIND TEXT NOT NULL,
                $C_DELETED_AT INTEGER NOT NULL,
                $C_DIRTY INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
    }

    /**
     * v9 — 떴던 콜의 **내 위치(at_lat·at_lng)** 와 **출발지까지 거리(distance_m)** 칸.
     * 이미 있으면 건너뛰어, 같은 업그레이드를 두 번 올려도 안전하다.
     */
    private fun addSeenCallDistanceColumns(db: SQLiteDatabase) {
        if (!hasColumn(db, T_SEEN_CALLS, C_AT_LAT)) {
            db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_AT_LAT REAL")
        }
        if (!hasColumn(db, T_SEEN_CALLS, C_AT_LNG)) {
            db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_AT_LNG REAL")
        }
        if (!hasColumn(db, T_SEEN_CALLS, C_DISTANCE_M)) {
            db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_DISTANCE_M INTEGER")
        }
    }

    /**
     * v8 — 운행 시간(분) 칸과 떴던 콜의 배차·완료 시각 칸.
     * 이미 있으면 건너뛰어, 같은 업그레이드를 두 번 올려도 안전하다.
     */
    private fun addDurationColumns(db: SQLiteDatabase) {
        if (!hasColumn(db, T_RIDES, C_DURATION)) {
            db.execSQL("ALTER TABLE $T_RIDES ADD COLUMN $C_DURATION INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, T_SEEN_CALLS, C_ASSIGNED_AT)) {
            db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_ASSIGNED_AT INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, T_SEEN_CALLS, C_COMPLETED_AT)) {
            db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_COMPLETED_AT INTEGER NOT NULL DEFAULT 0")
        }
        // 실제 GPS 좌표 — 자동 콜카드가 남기면 지도가 지오코딩 없이 정확히 찍힌다
        for (column in listOf(C_FROM_LAT, C_FROM_LNG, C_TO_LAT, C_TO_LNG)) {
            if (!hasColumn(db, T_RIDES, column)) {
                db.execSQL("ALTER TABLE $T_RIDES ADD COLUMN $column REAL")
            }
            if (!hasColumn(db, T_SEEN_CALLS, column)) {
                db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $column REAL")
            }
        }
    }

    /**
     * 떴던 콜 — 접근성 서비스가 읽은 콜 한 건에 한 줄.
     * 같은 콜이 몇 초 간격으로 다시 잡히면 `captured_at` 만 새로 쓰지 않고,
     * 상태(떴던 콜 → 배차 → 운행 완료)만 앞으로 옮긴다 (SeenCallStore 가 판단).
     */
    private fun createSeenCalls(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $T_SEEN_CALLS (
                $C_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $C_CAPTURED_AT INTEGER NOT NULL,
                $C_PROGRAM_ID TEXT NOT NULL,
                $C_PROGRAM_LABEL TEXT NOT NULL DEFAULT '',
                $C_FROM TEXT NOT NULL DEFAULT '',
                $C_VIA TEXT NOT NULL DEFAULT '',
                $C_TO TEXT NOT NULL DEFAULT '',
                $C_AMOUNT INTEGER NOT NULL DEFAULT 0,
                $C_STATUS TEXT NOT NULL DEFAULT 'dropped',
                $C_PACKAGE TEXT NOT NULL DEFAULT '',
                $C_AUTO_ENTERED INTEGER NOT NULL DEFAULT 0,
                $C_RIDE_ID INTEGER NOT NULL DEFAULT 0,
                $C_DISMISSED INTEGER NOT NULL DEFAULT 0,
                $C_RAW TEXT NOT NULL DEFAULT '',
                $C_SEEN_PAYMENT TEXT NOT NULL DEFAULT 'cash',
                $C_SEEN_VIA_BADGE INTEGER NOT NULL DEFAULT 0,
                $C_ASSIGNED_AT INTEGER NOT NULL DEFAULT 0,
                $C_COMPLETED_AT INTEGER NOT NULL DEFAULT 0,
                $C_FROM_LAT REAL,
                $C_FROM_LNG REAL,
                $C_TO_LAT REAL,
                $C_TO_LNG REAL,
                $C_AT_LAT REAL,
                $C_AT_LNG REAL,
                $C_DISTANCE_M INTEGER,
                $C_EXTERNAL_KEY TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_seen_calls_time ON $T_SEEN_CALLS($C_CAPTURED_AT)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_seen_calls_key ON $T_SEEN_CALLS($C_PROGRAM_ID, $C_FROM, $C_TO)"
        )
    }

    /** `raw_snippet`(`… · 항목 · 항목`)에서 로지 `오더번호` · `발주사 이용개시번호` 를 찾는 규칙 (v1.1.44) */
    private val SNIPPET_LOGI_ORDER = Regex("""오더번호\s*[·:：\s]*(\d{5,})""")
    private val SNIPPET_LOGI_LAUNCH = Regex("""발주사\s*(?:·\s*)?이용\s*개시번호\s*[·:：\s]*(\d{5,})""")

    /** `raw_snippet` 에서 콜마너 `운행번호` 앞자리 숫자와 `카카오 ID` 를 찾는 규칙 (v1.1.44) */
    private val SNIPPET_CM_RIDE = Regex("""운행번호\s*[·:：\s]*(\d{5,})""")
    private val SNIPPET_CM_KAKAO = Regex("""카카오\s*ID\s*[:：]?\s*(\d{4,})""", RegexOption.IGNORE_CASE)

    /**
     * v11 — 떴던 콜의 **콜 고유 번호(external_key)** 칸 (v1.1.44).
     *
     * `ALTER TABLE ADD COLUMN … DEFAULT ''` 라 기존 `seen_calls` 행은 하나도 지우거나 다시 쓰지 않고
     * 새 칸만 번호 모름(`''`)으로 채워진다. 이미 모아 둔 원문(`raw_snippet`, 300자)에 번호가 보이면
     * 그 번호로 채워 둔다 — 업데이트 직후 바로 이전 콜에도 번호 차단이 듣게 (못 읽으면 `''` 그대로).
     */
    private fun addSeenCallExternalKeyColumn(db: SQLiteDatabase) {
        if (!hasTable(db, T_SEEN_CALLS)) return
        if (!hasColumn(db, T_SEEN_CALLS, C_EXTERNAL_KEY)) {
            db.execSQL("ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_EXTERNAL_KEY TEXT NOT NULL DEFAULT ''")
        }
        backfillSeenCallExternalKeys(db)
    }

    /** 예전 `seen_calls.raw_snippet` 에서 고유 번호를 읽어 `external_key` 를 채운다 (v1.1.44) */
    private fun backfillSeenCallExternalKeys(db: SQLiteDatabase) {
        class Row(val id: Long, val program: String, val raw: String)
        val rows = ArrayList<Row>()
        db.rawQuery(
            "SELECT $C_ID, $C_PROGRAM_ID, $C_RAW FROM $T_SEEN_CALLS " +
                "WHERE $C_EXTERNAL_KEY = '' AND $C_RAW != ''",
            null
        ).use { c ->
            val idAt = c.getColumnIndexOrThrow(C_ID)
            val programAt = c.getColumnIndexOrThrow(C_PROGRAM_ID)
            val rawAt = c.getColumnIndexOrThrow(C_RAW)
            while (c.moveToNext()) {
                rows.add(Row(c.getLong(idAt), c.getString(programAt).orEmpty(), c.getString(rawAt).orEmpty()))
            }
        }
        for (row in rows) {
            val tokens = when (row.program) {
                "roji" -> listOfNotNull(
                    SNIPPET_LOGI_LAUNCH.find(row.raw)?.groupValues?.get(1)?.let { CallExternalKey.logiLaunch(it) },
                    SNIPPET_LOGI_ORDER.find(row.raw)?.groupValues?.get(1)?.let { CallExternalKey.logiOrder(it) }
                )
                "colmaner" -> listOfNotNull(
                    SNIPPET_CM_RIDE.find(row.raw)?.groupValues?.get(1)?.let { CallExternalKey.colmanerRide(it) },
                    SNIPPET_CM_KAKAO.find(row.raw)?.groupValues?.get(1)?.let { CallExternalKey.colmanerKakao(it) }
                )
                else -> emptyList()
            }
            val key = CallExternalKey.join(tokens)
            if (key.isEmpty()) continue
            db.execSQL(
                "UPDATE $T_SEEN_CALLS SET $C_EXTERNAL_KEY = ? WHERE $C_ID = ?",
                arrayOf(key, row.id.toString())
            )
        }
    }

    /** 떴던 콜에 결제 수단 칸 — 이미 있으면 건너뛴다 (v1.0.55) */
    private fun addSeenCallPaymentColumn(db: SQLiteDatabase) {
        if (hasColumn(db, T_SEEN_CALLS, C_SEEN_PAYMENT)) return
        db.execSQL(
            "ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_SEEN_PAYMENT TEXT NOT NULL DEFAULT 'cash'"
        )
    }

    /** 떴던 콜에 경유콜 표시 칸 — 이미 있으면 건너뛴다 (v1.0.70) */
    private fun addSeenCallViaBadgeColumn(db: SQLiteDatabase) {
        if (hasColumn(db, T_SEEN_CALLS, C_SEEN_VIA_BADGE)) return
        db.execSQL(
            "ALTER TABLE $T_SEEN_CALLS ADD COLUMN $C_SEEN_VIA_BADGE INTEGER NOT NULL DEFAULT 0"
        )
    }

    /** 내 콜밭에 구분(service)·지역(area) 칸 — 이미 있으면 건너뛴다 */
    private fun addSpotColumns(db: SQLiteDatabase) {
        if (!hasColumn(db, T_SPOTS, C_SERVICE)) {
            db.execSQL("ALTER TABLE $T_SPOTS ADD COLUMN $C_SERVICE TEXT NOT NULL DEFAULT 'daeri'")
        }
        if (!hasColumn(db, T_SPOTS, C_AREA)) {
            db.execSQL("ALTER TABLE $T_SPOTS ADD COLUMN $C_AREA TEXT NOT NULL DEFAULT ''")
        }
    }

    /** 경유지 칸 — 이미 있으면 건너뛴다(새로 만든 DB나 다시 올린 경우에도 안전) */
    private fun addViaColumn(db: SQLiteDatabase) {
        if (hasColumn(db, T_RIDES, C_VIA)) return
        db.execSQL("ALTER TABLE $T_RIDES ADD COLUMN $C_VIA TEXT NOT NULL DEFAULT ''")
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
            arrayOf(table)
        ).use { it.moveToFirst() }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIndex = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIndex >= 0 && c.getString(nameIndex) == column) return true
            }
            false
        }

    /** 휴무일 — 하루에 한 줄. business_day 가 기본키라 두 번 표시해도 한 줄만 남는다. */
    private fun createOffDays(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $T_OFF_DAYS (
                $C_BUSINESS_DAY TEXT PRIMARY KEY,
                $C_CREATED INTEGER NOT NULL DEFAULT 0,
                $C_UPDATED_AT INTEGER NOT NULL DEFAULT 0,
                $C_DIRTY INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }
}
