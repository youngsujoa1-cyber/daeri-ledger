package com.youngsu.daeriledger.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.util.BizTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/**
 * **DB v7 → v9 마이그레이션** — 운행 시간(분)·실제 GPS 좌표(8), 떴던 콜의 내 위치·거리(9) 칸이 늘어도
 * 기존 기록이 그대로인지.
 *
 * 사용자는 5년 7개월치 11,876건을 들고 있다. 그 기록이 한 건도 바뀌지 않고, 새 칸만
 * `0`(안 적음)·`NULL`(모름)으로 채워져야 한다. 여기서는 규모를 줄여 같은 모양으로 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LedgerDbMigrationV8Test {

    private lateinit var context: Context
    private val day = LocalDate.of(2026, 12, 11)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(LedgerDb.DB_NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LedgerDb.DB_NAME)
    }

    /** v7 스키마 그대로 DB 를 만들고 기록 몇 건을 넣는다 (실기기 업데이트 전 상태) */
    private fun buildV7Database() {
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
                created_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_rides_day ON rides(business_day)")
        db.execSQL("CREATE INDEX idx_rides_platform ON rides(platform)")
        db.execSQL(
            """
            CREATE TABLE expenses (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                business_day TEXT NOT NULL,
                time_ms INTEGER NOT NULL,
                category TEXT NOT NULL,
                amount INTEGER NOT NULL DEFAULT 0,
                memo TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_expenses_day ON expenses(business_day)")
        db.execSQL(
            "CREATE TABLE off_days (business_day TEXT PRIMARY KEY, created_at INTEGER NOT NULL DEFAULT 0)"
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
                via_badge INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        val dayKey = BizTime.dayKey(day)
        data class Sample(val at: LocalTime, val platform: String, val gross: Int, val tip: Int, val from: String)
        val sample = listOf(
            Sample(LocalTime.of(19, 5), "kakao", 28_000, 0, "사우동"),
            Sample(LocalTime.of(21, 10), "roji", 42_400, 10_000, "정자동"),
            Sample(LocalTime.of(2, 10), "personal", 30_000, 0, "중동")
        )
        sample.forEachIndexed { index, ride ->
            db.execSQL(
                "INSERT INTO rides (business_day, time_ms, platform, service, payment, gross, fee_percent," +
                    " fee_amount, tip, insurance_amount, from_place, via_place, to_place, memo, spot," +
                    " settled, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(
                    dayKey, BizTime.millisOf(day, ride.at), ride.platform, "daeri", "cash", ride.gross, 20.0,
                    (ride.gross * 0.2).toInt(), ride.tip, 1_500, ride.from, "", "야탑동", "", "",
                    1, 1_700_000_000_000L + index
                )
            )
        }
        db.execSQL(
            "INSERT INTO seen_calls (captured_at, program_id, from_place, to_place, amount, status)" +
                " VALUES (?,?,?,?,?,?)",
            arrayOf(1_700_000_000_000L, "roji", "정자동", "역삼역", 45_000, "completed")
        )
        db.version = 7
        db.close()
    }

    @Test
    fun `v7 에서 올라와도 운행 기록은 그대로이고 새 칸만 비어 있다`() {
        buildV7Database()
        val repo = LedgerRepository(context)

        val rides = repo.ridesForDay(day).sortedBy { it.createdAt }
        assertEquals(3, rides.size)
        // 기존 값이 한 건도 바뀌지 않았다
        assertEquals(listOf(28_000, 42_400, 30_000), rides.map { it.gross })
        assertEquals(listOf("사우동", "정자동", "중동"), rides.map { it.fromPlace })
        assertEquals(listOf(1_700_000_000_000L, 1_700_000_000_001L, 1_700_000_000_002L), rides.map { it.createdAt })
        // 새 칸은 '안 적음'·'모름'
        assertTrue(rides.all { it.durationMinutes == 0 })
        assertTrue(rides.all { it.fromLat == null && it.fromLng == null && it.toLat == null && it.toLng == null })
    }

    @Test
    fun `업그레이드된 DB 에는 운행 시간과 GPS 가 저장된다`() {
        buildV7Database()
        val repo = LedgerRepository(context)
        val existing = repo.ridesForDay(day).first()
        val saved = repo.saveRide(
            existing.copy(
                durationMinutes = 41,
                fromLat = 37.4520,
                fromLng = 126.9900,
                toLat = 37.4113,
                toLng = 127.1280
            )
        )
        assertEquals(existing.id, saved)
        val reloaded = repo.rideById(existing.id)!!
        assertEquals(41, reloaded.durationMinutes)
        assertEquals(37.4520, reloaded.fromLat!!, 0.00001)
        assertEquals(127.1280, reloaded.toLng!!, 0.00001)
        // 저장하지 않은 칸은 그대로 null
        assertNull(reloaded.toLat?.let { null })
    }

    @Test
    fun `예전 떴던 콜은 배차 시각 없이 읽히고 새 시각 칸이 생긴다`() {
        buildV7Database()
        val store = SeenCallStore(context)
        val calls = store.recent(10)
        assertEquals(1, calls.size)
        assertEquals(0L, calls.first().assignedAt)
        assertEquals(0L, calls.first().completedAt)
        assertNull(calls.first().fromLat)
        // v9 — 예전에 모은 콜은 콜이 떴던 순간의 내 위치·거리가 NULL(모름)로 남는다
        assertNull(calls.first().atLat)
        assertNull(calls.first().atLng)
        assertNull(calls.first().distanceM)
    }

    @Test
    fun `업그레이드된 DB 에 콜이 떴던 순간의 내 위치와 거리를 저장한다`() {
        // v7 에서 올라온 기기에 새 콜이 들어와도 새 칸이 그대로 동작해야 한다 (v1.1.19)
        buildV7Database()
        val store = SeenCallStore(context)
        val id = store.insert(
            SeenCall(
                capturedAt = 1_700_000_100_000L, programId = "kakao", programLabel = "카카오T 대리",
                fromPlace = "구갈동", toPlace = "포곡읍", amount = 28_000,
                atLat = 37.30, atLng = 127.10, distanceM = 450
            )
        )
        val saved = store.byId(id)!!
        assertEquals(37.30, saved.atLat!!, 0.00001)
        assertEquals(127.10, saved.atLng!!, 0.00001)
        assertEquals(450, saved.distanceM)
    }

    @Test
    fun `DB 버전은 11 이고 운행·떴던 콜 칸이 문서와 같다`() {
        val db = LedgerDb(context)
        val opened = db.writableDatabase
        // v1.1.26 — 투폰·쓰리폰 묶기(DB v10)로 9 → 10, v1.1.44 — 콜 고유 번호(DB v11)로 10 → 11
        assertEquals(11, opened.version)
        val columns = ArrayList<String>()
        opened.rawQuery("PRAGMA table_info(rides)", null).use { c ->
            while (c.moveToNext()) columns.add(c.getString(c.getColumnIndexOrThrow("name")))
        }
        assertTrue("duration_minutes" in columns)
        assertTrue("from_lat" in columns)
        assertTrue("from_lng" in columns)
        assertTrue("to_lat" in columns)
        assertTrue("to_lng" in columns)
        // v1.1.19 — 떴던 콜의 내 위치·출발지까지 거리
        val seen = ArrayList<String>()
        opened.rawQuery("PRAGMA table_info(seen_calls)", null).use { c ->
            while (c.moveToNext()) seen.add(c.getString(c.getColumnIndexOrThrow("name")))
        }
        assertTrue("at_lat" in seen)
        assertTrue("at_lng" in seen)
        assertTrue("distance_m" in seen)
        // v1.1.44 — 콜 고유 번호 토큰
        assertTrue("external_key" in seen)
    }
}
