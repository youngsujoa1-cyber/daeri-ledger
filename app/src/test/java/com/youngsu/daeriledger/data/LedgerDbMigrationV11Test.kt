package com.youngsu.daeriledger.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.util.BizTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/**
 * **DB v10 → v11 마이그레이션** — 떴던 콜에 콜 고유 번호(`external_key`) 칸이 생겨도
 * 기존 운행·떴던 콜 기록이 한 줄도 바뀌지 않는지 (v1.1.44).
 *
 * 사용자는 5년 7개월치 운행 기록과 어젯밤 떴던 콜을 들고 있다. `ALTER TABLE ADD COLUMN DEFAULT ''`
 * 이므로 기존 값은 그대로이고, 번호를 못 읽는 예전 줄은 `''`(번호 모름)로 남아야 한다.
 * 이미 모아 둔 원문(`raw_snippet`)에 번호가 보이는 줄만 그 번호로 채운다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LedgerDbMigrationV11Test {

    private lateinit var context: Context
    private val day = LocalDate.of(2026, 12, 26)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(LedgerDb.DB_NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LedgerDb.DB_NAME)
    }

    /** v10 스키마 그대로 DB 를 만들고 기록 몇 건을 넣는다 (v1.1.44 설치 직전 상태) */
    private fun buildV10Database() {
        val file = context.getDatabasePath(LedgerDb.DB_NAME)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            """
            CREATE TABLE rides (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                business_day TEXT NOT NULL,
                time_ms INTEGER NOT NULL,
                platform TEXT NOT NULL,
                service TEXT NOT NULL,
                payment TEXT NOT NULL,
                gross INTEGER NOT NULL DEFAULT 0,
                fee_percent REAL NOT NULL DEFAULT 0,
                fee_amount INTEGER NOT NULL DEFAULT 0,
                tip INTEGER NOT NULL DEFAULT 0,
                insurance_amount INTEGER NOT NULL DEFAULT 0,
                from_place TEXT NOT NULL DEFAULT '',
                via_place TEXT NOT NULL DEFAULT '',
                to_place TEXT NOT NULL DEFAULT '',
                memo TEXT NOT NULL DEFAULT '',
                spot TEXT NOT NULL DEFAULT '',
                settled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL DEFAULT 0,
                duration_minutes INTEGER NOT NULL DEFAULT 0,
                from_lat REAL, from_lng REAL, to_lat REAL, to_lng REAL,
                sync_id TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0,
                dirty INTEGER NOT NULL DEFAULT 0,
                origin TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_rides_day ON rides(business_day)")
        db.execSQL("CREATE INDEX idx_rides_platform ON rides(platform)")
        db.execSQL("CREATE INDEX idx_rides_sync ON rides(sync_id)")
        db.execSQL(
            """
            CREATE TABLE expenses (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                business_day TEXT NOT NULL,
                time_ms INTEGER NOT NULL,
                category TEXT NOT NULL,
                amount INTEGER NOT NULL DEFAULT 0,
                memo TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0,
                dirty INTEGER NOT NULL DEFAULT 0,
                origin TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_expenses_day ON expenses(business_day)")
        db.execSQL("CREATE INDEX idx_expenses_sync ON expenses(sync_id)")
        db.execSQL(
            """
            CREATE TABLE off_days (
                business_day TEXT PRIMARY KEY,
                created_at INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT 0,
                dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE sync_tombstones (
                sync_id TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                deleted_at INTEGER NOT NULL,
                dirty INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE my_spots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                lat REAL,
                lng REAL,
                peak TEXT NOT NULL DEFAULT '',
                memo TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0,
                service TEXT NOT NULL DEFAULT 'daeri',
                area TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        // v10 seen_calls — external_key 칸이 아직 없다
        db.execSQL(
            """
            CREATE TABLE seen_calls (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                captured_at INTEGER NOT NULL,
                program_id TEXT NOT NULL,
                program_label TEXT NOT NULL DEFAULT '',
                from_place TEXT NOT NULL DEFAULT '',
                via_place TEXT NOT NULL DEFAULT '',
                to_place TEXT NOT NULL DEFAULT '',
                amount INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'dropped',
                package_name TEXT NOT NULL DEFAULT '',
                auto_entered INTEGER NOT NULL DEFAULT 0,
                ride_id INTEGER NOT NULL DEFAULT 0,
                dismissed INTEGER NOT NULL DEFAULT 0,
                raw_snippet TEXT NOT NULL DEFAULT '',
                payment TEXT NOT NULL DEFAULT 'cash',
                via_badge INTEGER NOT NULL DEFAULT 0,
                assigned_at INTEGER NOT NULL DEFAULT 0,
                completed_at INTEGER NOT NULL DEFAULT 0,
                from_lat REAL, from_lng REAL, to_lat REAL, to_lng REAL,
                at_lat REAL, at_lng REAL, distance_m INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_seen_calls_time ON seen_calls(captured_at)")
        db.execSQL("CREATE INDEX idx_seen_calls_key ON seen_calls(program_id, from_place, to_place)")

        val dayKey = BizTime.dayKey(day)
        // 기존 운행 2건 — 값이 한 글자도 바뀌면 안 된다
        db.execSQL(
            "INSERT INTO rides (business_day, time_ms, platform, service, payment, gross, fee_percent," +
                " fee_amount, tip, insurance_amount, from_place, via_place, to_place, memo, spot," +
                " settled, created_at, duration_minutes, sync_id, updated_at, origin) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf(
                dayKey, BizTime.millisOf(day, LocalTime.of(1, 17)), "roji", "daeri", "card", 40_000, 20.0,
                8_000, 0, 1_500, "금촌동", "", "법원읍", "", "", 1, 1_700_000_000_000L, 25,
                "11111111-1111-4111-a111-111111111111", 1_700_000_000_000L, ""
            )
        )
        db.execSQL(
            "INSERT INTO rides (business_day, time_ms, platform, service, payment, gross, fee_percent," +
                " fee_amount, tip, insurance_amount, from_place, via_place, to_place, memo, spot," +
                " settled, created_at, duration_minutes, sync_id, updated_at, origin) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf(
                dayKey, BizTime.millisOf(day, LocalTime.of(2, 58)), "colmaner", "daeri", "card", 37_000, 20.0,
                7_400, 0, 1_900, "금촌동", "", "법원읍", "", "", 1, 1_700_000_100_000L, 30,
                "22222222-2222-4222-a222-222222222222", 1_700_000_100_000L, ""
            )
        )
        // 예전 떴던 콜 4건 — 마지막 두 건은 지난밤, 번호가 남은 원문을 들고 있다
        db.execSQL(
            "INSERT INTO seen_calls (captured_at, program_id, from_place, to_place, amount, status, raw_snippet)" +
                " VALUES (?,?,?,?,?,?,?)",
            arrayOf(
                1_767_000_000_000L, "kakao", "정자동", "역삼역", 45_000, "completed",
                "카카오T 대리 · 출발 정자동 · 도착 역삼역 · 예상요금 45,000원 · 배차완료"
            )
        )
        db.execSQL(
            "INSERT INTO seen_calls (captured_at, program_id, from_place, to_place, amount, status, raw_snippet)" +
                " VALUES (?,?,?,?,?,?,?)",
            arrayOf(1_767_000_100_000L, "roji", "수내동", "판교동", 32_000, "dropped", "")
        )
        db.execSQL(
            "INSERT INTO seen_calls (captured_at, program_id, from_place, to_place, amount, status, raw_snippet)" +
                " VALUES (?,?,?,?,?,?,?)",
            arrayOf(
                1_767_000_200_000L, "roji", "금촌동봉마담살롱", "경기 파주시 법원읍)파주법원읍웅담리웅담초교/",
                40_000, "completed",
                "상세완료정보 · 상황실 · 070-8949-0208 · 발주사 이용개시번호 · 92201490447 · 요금 · 40000원 · " +
                    "오더번호 · 1355900111 · 출발지 · 금촌동봉마담살롱"
            )
        )
        db.execSQL(
            "INSERT INTO seen_calls (captured_at, program_id, from_place, to_place, amount, status, raw_snippet)" +
                " VALUES (?,?,?,?,?,?,?)",
            arrayOf(
                1_767_000_300_000L, "colmaner", "금촌동", "법원읍", 37_000, "assigned",
                "콜마너 · 고객전화 · 상황실 · 운행번호 · 198050332:An(카카오 ID:507618352) · 고객위치"
            )
        )
        db.version = 10
        db.close()
    }

    @Test
    fun `v10 에서 올라와도 운행과 떴던 콜 기존 기록은 그대로이고 external_key 만 더해진다`() {
        buildV10Database()
        val opened = LedgerDb(context).writableDatabase

        assertEquals("v1.1.44 — DB v11", 11, opened.version)

        // 운행 2건 그대로
        val rides = ArrayList<Triple<Long, Int, String>>()
        opened.rawQuery("SELECT id, gross, to_place FROM rides ORDER BY id", null).use { c ->
            while (c.moveToNext()) rides.add(Triple(c.getLong(0), c.getInt(1), c.getString(2)))
        }
        assertEquals(listOf(Triple(1L, 40_000, "법원읍"), Triple(2L, 37_000, "법원읍")), rides)

        // 떴던 콜 4건 그대로 — 줄 수·상태·금액·구간이 바뀌지 않았다
        val calls = ArrayList<String>()
        opened.rawQuery(
            "SELECT program_id, status, amount, from_place, external_key FROM seen_calls ORDER BY id", null
        ).use { c ->
            while (c.moveToNext()) {
                calls.add("${c.getString(0)}/${c.getString(1)}/${c.getInt(2)}/${c.getString(3)}/${c.getString(4)}")
            }
        }
        assertEquals(4, calls.size)
        assertEquals("kakao/completed/45000/정자동/", calls[0])
        assertEquals("roji/dropped/32000/수내동/", calls[1])
        // 번호를 모르는 예전 줄은 기본값 '' 그대로다
        assertTrue("external_key 기본값은 '' 여야 해요", calls[0].endsWith("/") && calls[1].endsWith("/"))
        // 이미 모아 둔 원문에 번호가 있던 줄만 번호를 채운다
        assertEquals("roji/completed/40000/금촌동봉마담살롱/logi:launch:92201490447|logi:order:1355900111", calls[2])
        assertEquals("colmaner/assigned/37000/금촌동/cm:ride:198050332|cm:kakao:507618352", calls[3])
    }

    @Test
    fun `업그레이드 뒤 SeenCallStore 가 external_key 를 읽고 고유 번호 중복 차단을 한다`() {
        buildV10Database()
        LedgerDb(context).writableDatabase // v10 → v11
        val store = SeenCallStore(context)
        val all = store.recent(10)
        assertEquals(4, all.size)
        assertEquals("", all.firstOrNull { it.programId == "kakao" }!!.externalKey)
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            all.first { it.fromPlace == "금촌동봉마담살롱" }.externalKey
        )

        // 01:17 콜을 훨씬 뒤에 다시 열어도 발주사 이용개시번호로 같은 콜을 찾는다
        val later = 1_767_000_200_000L + 4 * 60 * 60_000L + 5 * 60_000L
        val twin = store.findRecentDuplicate(
            "roji", "금촌동 다른 표기", "법원읍 다른 표기", 45_000, later,
            newStatus = CallStatus.COMPLETED, newExternalKey = "logi:launch:92201490447"
        )
        assertEquals("금촌동봉마담살롱", twin!!.fromPlace)

        // 업그레이드된 DB 에 새 콜을 넣으면 번호도 저장된다
        val id = store.insert(
            SeenCall(
                capturedAt = later, programId = "roji", fromPlace = "정자동", toPlace = "역삼동",
                amount = 50_000, status = CallStatus.ASSIGNED, externalKey = "logi:launch:92201491111"
            )
        )
        assertEquals("logi:launch:92201491111", store.byId(id)!!.externalKey)
    }
}
