package com.youngsu.daeriledger.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.util.BizTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * **투폰·쓰리폰 묶기 저장 계층** (DB v10 · v1.1.26) — v9 → v10 마이그레이션이 기존 기록을 건드리지 않는지,
 * dirty 올리기·tombstone 삭제 전파·다른 폰 기록 반영·교차 기기 중복 정리를 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LedgerSyncDbTest {

    private lateinit var context: Context
    private val day = LocalDate.of(2026, 12, 18)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(LedgerDb.DB_NAME)
        LedgerSyncStore(context).clearAllForTest()
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LedgerDb.DB_NAME)
    }

    // ------------------------------------------------------------ v9 → v10 마이그레이션

    /** v9 스키마 그대로 DB 를 만든다 (v1.1.25 실기기 상태) */
    private fun buildV9Database() {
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
                from_lat REAL,
                from_lng REAL,
                to_lat REAL,
                to_lng REAL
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
                name TEXT NOT NULL, lat REAL, lng REAL,
                peak TEXT NOT NULL DEFAULT '', memo TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0,
                service TEXT NOT NULL DEFAULT 'daeri', area TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE seen_calls (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                captured_at INTEGER NOT NULL, program_id TEXT NOT NULL, program_label TEXT NOT NULL DEFAULT '',
                from_place TEXT NOT NULL DEFAULT '', via_place TEXT NOT NULL DEFAULT '',
                to_place TEXT NOT NULL DEFAULT '', amount INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'dropped', package_name TEXT NOT NULL DEFAULT '',
                auto_entered INTEGER NOT NULL DEFAULT 0, ride_id INTEGER NOT NULL DEFAULT 0,
                dismissed INTEGER NOT NULL DEFAULT 0, raw_snippet TEXT NOT NULL DEFAULT '',
                payment TEXT NOT NULL DEFAULT 'cash', via_badge INTEGER NOT NULL DEFAULT 0,
                assigned_at INTEGER NOT NULL DEFAULT 0, completed_at INTEGER NOT NULL DEFAULT 0,
                from_lat REAL, from_lng REAL, to_lat REAL, to_lng REAL,
                at_lat REAL, at_lng REAL, distance_m INTEGER
            )
            """.trimIndent()
        )
        val dayKey = BizTime.dayKey(day)
        for (i in 0 until 3) {
            db.execSQL(
                "INSERT INTO rides (business_day, time_ms, platform, service, payment, gross, fee_percent," +
                    " fee_amount, tip, insurance_amount, from_place, via_place, to_place, memo, spot," +
                    " settled, created_at, duration_minutes) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(
                    dayKey, BizTime.millisOf(day, LocalTime.of(19 + i, 5)), "kakao", "daeri", "cash",
                    28_000 + i * 1000, 20.0, 7_000, 0, 1_500, "사우동", "", "야탑동", "", "",
                    1, 1_700_000_000_000L + i, 30
                )
            )
        }
        db.execSQL(
            "INSERT INTO expenses (business_day, time_ms, category, amount, memo, created_at) VALUES (?,?,?,?,?,?)",
            arrayOf(dayKey, 1_700_000_500_000L, "주유", 70_000, "LPG", 1_700_000_500_001L)
        )
        db.execSQL("INSERT INTO off_days (business_day, created_at) VALUES (?, ?)", arrayOf("2026-12-15", 1_700_000_600_000L))
        db.execSQL(
            "INSERT INTO seen_calls (captured_at, program_id, from_place, to_place, amount, status, ride_id)" +
                " VALUES (?,?,?,?,?,?,?)",
            arrayOf(1_700_000_000_000L, "kakao", "사우동", "야탑동", 28_000, "completed", 1)
        )
        db.version = 9
        db.close()
    }

    @Test
    fun `v9 에서 올라와도 기존 기록은 그대로이고 sync 칸만 채워진다`() {
        buildV9Database()
        val repo = LedgerRepository(context)

        val rides = repo.ridesForDay(day).sortedBy { it.createdAt }
        assertEquals(3, rides.size)
        assertEquals(listOf(28_000, 29_000, 30_000), rides.map { it.gross })
        assertEquals(listOf("사우동", "사우동", "사우동"), rides.map { it.fromPlace })
        assertEquals(listOf(30, 30, 30), rides.map { it.durationMinutes })

        val opened = LedgerDb(context).readableDatabase
        assertEquals(10, opened.version)
        // sync_id 는 줄마다 다른 UUID 모양으로 채워진다
        val ids = ArrayList<String>()
        val updated = ArrayList<Long>()
        val dirty = ArrayList<Int>()
        opened.rawQuery("SELECT sync_id, updated_at, dirty, origin FROM rides ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                ids.add(c.getString(0))
                updated.add(c.getLong(1))
                dirty.add(c.getInt(2))
                assertEquals("", c.getString(3))
            }
        }
        assertEquals(3, ids.toSet().size)
        assertTrue(ids.all { Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-a[0-9a-f]{3}-[0-9a-f]{12}").matches(it) })
        // updated_at 은 예전 created_at 그대로, dirty=0 이라 묶기 전에는 아무것도 올라가지 않는다
        assertEquals(listOf(1_700_000_000_000L, 1_700_000_000_001L, 1_700_000_000_002L), updated)
        assertEquals(listOf(0, 0, 0), dirty)
        assertTrue(repo.pendingRides().isEmpty())

        // 지출도 sync_id·updated_at 이 채워지고 값은 그대로
        val expenses = repo.allExpenses()
        assertEquals(1, expenses.size)
        assertEquals(70_000, expenses[0].amount)
        assertTrue(repo.pendingExpenses().isEmpty())

        // 휴무일은 updated_at 만 채워지고 dirty=0
        assertTrue(repo.isOffDay(LocalDate.of(2026, 12, 15)))
        assertTrue(repo.pendingOffDays().isEmpty())

        // tombstone 테이블이 생겼다
        opened.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='sync_tombstones'", null).use { c ->
            assertTrue(c.moveToFirst())
        }
    }

    @Test
    fun `묶기 전에 적은 기록은 묶는 순간 올릴 목록에 들어간다`() {
        buildV9Database()
        val repo = LedgerRepository(context)
        val now = BizTime.millisOf(day, LocalTime.of(22, 0))
        repo.markAllDirty(now = now)
        val pending = repo.pendingRides().sortedBy { it.updatedAt }
        assertEquals(3, pending.size)
        // clean 이던 오늘 기록은 지금 시각(+id)으로 올라간다
        assertTrue(pending.all { it.updatedAt >= now && it.updatedAt < now + 100L })
        assertTrue(pending.all { it.origin.isNotBlank() })
        assertEquals(1, repo.pendingExpenses().size)
        // 휴무일은 2026-12-15(옛날 영업일)라 오늘 범위 밖 — 올리지 않는다 (v1.1.28)
        assertTrue(repo.pendingOffDays().isEmpty())
        assertEquals(
            0,
            intQuery("SELECT dirty FROM off_days WHERE business_day = '2026-12-15'")
        )
    }

    // ------------------------------------------------------------ v1.1.28 오늘만 올리기 · 429 분산

    private fun intQuery(sql: String): Int =
        LedgerDb(context).readableDatabase.rawQuery(sql, null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else -1
        }

    private fun rideOn(rideDay: LocalDate, at: LocalTime, gross: Int = 30_000) = Ride(
        id = 0L,
        businessDay = rideDay,
        timeMillis = BizTime.millisOf(rideDay, at),
        platformId = "roji",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = gross,
        feePercent = 20.0,
        feeAmount = gross / 5,
        tip = 0,
        insuranceAmount = 3_315,
        fromPlace = "정자동",
        toPlace = "야탑동",
        createdAt = BizTime.millisOf(rideDay, at)
    )

    private fun markAllSynced(repo: LedgerRepository) {
        repo.pendingRides(limit = 1000).forEach { repo.markRideSynced(it.syncId, it.updatedAt) }
        repo.pendingExpenses(limit = 1000).forEach { repo.markExpenseSynced(it.syncId, it.updatedAt) }
        repo.pendingOffDays(limit = 1000).forEach { repo.markOffDaySynced(it.day, it.updatedAt) }
    }

    @Test
    fun `묶을 때 오늘 영업일 기록만 dirty 로 올리고 옛날 기록은 그대로 둔다`() {
        val repo = LedgerRepository(context)
        val yesterday = day.minusDays(1)
        val old = LocalDate.of(2025, 1, 10)

        val today19 = repo.insertRideReturning(rideOn(day, LocalTime.of(19, 0)))
        val today21 = repo.insertRideReturning(rideOn(day, LocalTime.of(21, 0)))
        val yesterdayRide = repo.insertRideReturning(rideOn(yesterday, LocalTime.of(23, 0)))
        val oldRide = repo.insertRideReturning(rideOn(old, LocalTime.of(20, 0)))
        repo.saveExpense(Expense(businessDay = day, timeMillis = BizTime.millisOf(day, LocalTime.of(20, 0)), category = "주유", amount = 70_000))
        repo.saveExpense(Expense(businessDay = yesterday, timeMillis = BizTime.millisOf(yesterday, LocalTime.of(20, 0)), category = "세차", amount = 15_000))
        repo.setOffDay(day, true)
        repo.setOffDay(yesterday, true)

        // 묶기 전(clean) 상태로 만든다 — 단, 옛날 운행 하나는 v1.1.27 처럼 dirty=1 로 남겨 둔다
        markAllSynced(repo)
        LedgerDb(context).writableDatabase.execSQL("UPDATE rides SET dirty = 1 WHERE id = ?", arrayOf(oldRide.id))
        assertTrue(repo.pendingRides().any { it.ride.id == oldRide.id })

        val now = BizTime.millisOf(day, LocalTime.of(22, 0))
        repo.markAllDirty(now = now)

        // 오늘 영업일 기록만 올리고 — 최신 먼저
        val pending = repo.pendingRides()
        assertEquals(listOf(today21.id, today19.id), pending.map { it.ride.id })
        assertTrue(pending.all { it.updatedAt >= now && it.updatedAt < now + 100L })
        assertEquals(listOf(day), repo.pendingExpenses().map { it.expense.businessDay })
        assertEquals(listOf(day), repo.pendingOffDays().map { it.day })

        // 옛날 기록은 dirty=0 — clean 이던 것도, v1.1.27 이 남긴 dirty 줄도 올리지 않는다
        assertEquals(0, intQuery("SELECT COUNT(*) FROM rides WHERE business_day < '2026-12-18' AND dirty = 1"))
        assertEquals(0, intQuery("SELECT COUNT(*) FROM expenses WHERE business_day < '2026-12-18' AND dirty = 1"))
        assertEquals(0, intQuery("SELECT COUNT(*) FROM off_days WHERE business_day < '2026-12-18' AND dirty = 1"))
        assertTrue(repo.rideSyncRowBySyncId(repo.pendingRides().first { it.ride.id == today19.id }.syncId)!!.dirty)
        assertEquals(4, repo.pendingCount()) // 오늘 운행 2 + 지출 1 + 휴무일 1
        assertTrue(yesterdayRide.id > 0 && oldRide.id > 0 && today21.id > 0)
    }

    @Test
    fun `v1-1-27 이 5년치를 dirty 로 만들어 둔 줄은 옛날 것부터 정리된다`() {
        val repo = LedgerRepository(context)
        val yesterday = day.minusDays(1)
        val old = LocalDate.of(2023, 5, 3)

        val todayRide = repo.insertRideReturning(rideOn(day, LocalTime.of(20, 0)))
        repo.insertRideReturning(rideOn(yesterday, LocalTime.of(23, 0)))
        repo.insertRideReturning(rideOn(old, LocalTime.of(19, 30)))
        repo.saveExpense(Expense(businessDay = old, timeMillis = BizTime.millisOf(old, LocalTime.of(20, 0)), category = "주유", amount = 70_000))
        repo.setOffDay(old, true)

        // v1.1.27 처럼 전부 dirty=1 로 쌓여 있는 상태
        assertEquals(5, repo.pendingCount())

        val cleared = repo.clearDirtyBefore(BizTime.dayKey(day))
        assertEquals(4, cleared) // 옛날 운행 2 + 지출 1 + 휴무일 1
        assertEquals(listOf(todayRide.id), repo.pendingRides().map { it.ride.id })
        assertTrue(repo.pendingExpenses().isEmpty())
        assertTrue(repo.pendingOffDays().isEmpty())
        assertEquals(1, repo.pendingCount())
        assertEquals(0, intQuery("SELECT COUNT(*) FROM rides WHERE business_day < '2026-12-18' AND dirty = 1"))
    }

    @Test
    fun `올릴 목록은 영업일과 시간 내림차순 — 최신 먼저 돌려준다`() {
        val repo = LedgerRepository(context)
        val twoDaysAgo = day.minusDays(2)
        val yesterday = day.minusDays(1)

        val r = mapOf(
            "a" to repo.insertRideReturning(rideOn(twoDaysAgo, LocalTime.of(23, 0))),
            "b" to repo.insertRideReturning(rideOn(day, LocalTime.of(19, 0))),
            "c" to repo.insertRideReturning(rideOn(day, LocalTime.of(21, 30))),
            "d" to repo.insertRideReturning(rideOn(day, LocalTime.of(20, 0))),
            "e" to repo.insertRideReturning(rideOn(yesterday, LocalTime.of(22, 0)))
        )
        // 영업일이 먼저, 같은 날이면 늦은 시각이 먼저 — updated_at(입력 순서)과 상관없이
        assertEquals(
            listOf(r["c"]!!.id, r["d"]!!.id, r["b"]!!.id, r["e"]!!.id, r["a"]!!.id),
            repo.pendingRides().map { it.ride.id }
        )
        // limit 은 최신 쪽부터 잘라 준다
        assertEquals(
            listOf(r["c"]!!.id, r["d"]!!.id),
            repo.pendingRides(limit = 2).map { it.ride.id }
        )

        val e1 = repo.saveExpense(Expense(businessDay = day, timeMillis = BizTime.millisOf(day, LocalTime.of(10, 0)), category = "주유", amount = 60_000))
        val e2 = repo.saveExpense(Expense(businessDay = day, timeMillis = BizTime.millisOf(day, LocalTime.of(22, 0)), category = "세차", amount = 15_000))
        val e3 = repo.saveExpense(Expense(businessDay = yesterday, timeMillis = BizTime.millisOf(yesterday, LocalTime.of(12, 0)), category = "식비", amount = 8_000))
        assertEquals(
            listOf(e2, e1, e3),
            repo.pendingExpenses().map { it.expense.id }
        )
    }

    // ------------------------------------------------------------ 새 기록 · dirty · tombstone

    private fun newRide(id: Long = 0L, at: LocalTime = LocalTime.of(22, 30), gross: Int = 55_000, to: String = "별내동") = Ride(
        id = id,
        businessDay = day,
        timeMillis = BizTime.millisOf(day, at),
        platformId = "roji",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = gross,
        feePercent = 20.0,
        feeAmount = gross / 5,
        tip = 0,
        insuranceAmount = 3_315,
        fromPlace = "정자동",
        toPlace = to,
        createdAt = BizTime.millisOf(day, at)
    )

    @Test
    fun `새 운행은 sync_id 가 생기고 dirty 로 올라갔다가 올리면 빠진다`() {
        val repo = LedgerRepository(context)
        val saved = repo.insertRideReturning(newRide())
        assertTrue(saved.id > 0)
        val pending = repo.pendingRides()
        assertEquals(1, pending.size)
        val p = pending[0]
        assertTrue(p.syncId.isNotBlank())
        assertEquals(p.ride.id, saved.id)
        assertTrue(p.origin.isNotBlank())
        assertEquals(10, LedgerDb(context).readableDatabase.version)

        repo.markRideSynced(p.syncId, p.updatedAt)
        assertTrue(repo.pendingRides().isEmpty())
        // 올린 줄을 다시 읽으면 dirty=0 이고 sync_id 는 그대로다
        val row = repo.rideSyncRowBySyncId(p.syncId)!!
        assertFalse(row.dirty)
        assertEquals(saved.id, row.ride.id)
    }

    @Test
    fun `기록을 고치면 sync_id 는 그대로이고 updated_at 만 새로워진다`() {
        val repo = LedgerRepository(context)
        val saved = repo.insertRideReturning(newRide())
        val first = repo.pendingRides()[0]
        repo.markRideSynced(first.syncId, first.updatedAt)

        val edited = repo.rideById(saved.id)!!.copy(memo = "고침")
        // 시계가 같을 수 있으니 잠깐 기다린다
        Thread.sleep(5)
        repo.saveRide(edited)
        val again = repo.pendingRides()
        assertEquals(1, again.size)
        assertEquals(first.syncId, again[0].syncId)
        assertTrue(again[0].updatedAt > first.updatedAt)
        assertEquals("고침", again[0].ride.memo)
    }

    @Test
    fun `운행을 지우면 줄은 사라지고 지운 표시(tombstone)가 올릴 목록에 남는다`() {
        val repo = LedgerRepository(context)
        val saved = repo.insertRideReturning(newRide())
        val p = repo.pendingRides()[0]
        repo.markRideSynced(p.syncId, p.updatedAt)

        repo.deleteRide(saved.id)
        assertNull(repo.rideById(saved.id))
        val tombs = repo.pendingTombstones()
        assertEquals(1, tombs.size)
        assertEquals(p.syncId, tombs[0].syncId)
        assertEquals("ride", tombs[0].kind)
        val entry = LedgerSync.tombstoneEntry(tombs[0])
        assertTrue(entry.deleted)
        repo.markTombstoneSynced(tombs[0].syncId, tombs[0].deletedAt)
        assertTrue(repo.pendingTombstones().isEmpty())
    }

    @Test
    fun `지출을 고치고 지워도 같은 규칙으로 올라간다`() {
        val repo = LedgerRepository(context)
        val id = repo.saveExpense(
            Expense(businessDay = day, timeMillis = 1_800_000_000_000L, category = "주유", amount = 70_000)
        )
        val p = repo.pendingExpenses()[0]
        repo.markExpenseSynced(p.syncId, p.updatedAt)
        repo.saveExpense(repo.expenseById(id)!!.copy(amount = 80_000))
        val again = repo.pendingExpenses()
        assertEquals(1, again.size)
        assertEquals(p.syncId, again[0].syncId)
        assertEquals(80_000, again[0].expense.amount)

        repo.deleteExpense(id)
        val tombs = repo.pendingTombstones()
        assertEquals(1, tombs.size)
        assertEquals("expense", tombs[0].kind)
        assertEquals(p.syncId, tombs[0].syncId)
    }

    @Test
    fun `휴무일을 켜고 끄면 올릴 목록과 지운 표시로 나뉜다`() {
        val repo = LedgerRepository(context)
        repo.setOffDay(day, true)
        val pending = repo.pendingOffDays()
        assertEquals(1, pending.size)
        assertEquals(day, pending[0].day)
        assertEquals("off_2026-12-18", LedgerSync.offDaySyncId(pending[0].day))
        assertTrue(repo.pendingTombstones().isEmpty()) // 켜는 것은 tombstone 이 아니다
        repo.markOffDaySynced(day, pending[0].updatedAt)
        assertTrue(repo.pendingOffDays().isEmpty())

        repo.setOffDay(day, false)
        assertFalse(repo.isOffDay(day))
        val tombs = repo.pendingTombstones()
        assertEquals(1, tombs.size)
        assertEquals("off_2026-12-18", tombs[0].syncId)
        assertEquals("off_day", tombs[0].kind)
    }

    // ------------------------------------------------------------ 다른 폰 기록 반영

    @Test
    fun `다른 폰이 새로 적은 운행을 장부에 넣고 더 오래된 것은 무시한다`() {
        val repo = LedgerRepository(context)
        val remote = newRide(gross = 42_000)
        val applied = repo.applyRemoteRide("remote-1", "dB", 1_000L, remote)
        assertEquals(ApplyResult.APPLIED, applied)
        val row = repo.rideSyncRowBySyncId("remote-1")!!
        assertEquals("dB", row.origin)
        assertFalse(row.dirty)
        assertEquals(42_000, row.ride.gross)
        // 장부 조회에도 그대로 보인다
        assertEquals(1, repo.ridesForDay(day).size)

        // 더 오래된(updatedAt 이 작은) 다른 내용은 무시한다
        val older = repo.applyRemoteRide("remote-1", "dB", 900L, remote.copy(gross = 1))
        assertEquals(ApplyResult.SKIPPED_OLDER, older)
        assertEquals(42_000, repo.rideSyncRowBySyncId("remote-1")!!.ride.gross)

        // 더 새 내용은 덮어쓴다
        val newer = repo.applyRemoteRide("remote-1", "dB", 2_000L, remote.copy(memo = "고침"))
        assertEquals(ApplyResult.APPLIED, newer)
        assertEquals("고침", repo.rideSyncRowBySyncId("remote-1")!!.ride.memo)

        // 같은 내용을 다시 받으면 SAME (다시 쓰지 않는다)
        assertEquals(ApplyResult.SAME, repo.applyRemoteRide("remote-1", "dB", 2_000L, remote.copy(memo = "고침")))
    }

    @Test
    fun `이 폰에서 더 새로 고친 기록은 다른 폰 기록이 덮지 않는다`() {
        val repo = LedgerRepository(context)
        val saved = repo.insertRideReturning(newRide())
        val mine = repo.pendingRides()[0]
        // 이 폰 updated_at 이 지금(크다) — 더 작은 시각의 다른 폰 기록은 무시
        val result = repo.applyRemoteRide(mine.syncId, "dB", mine.updatedAt - 10L, newRide(gross = 1))
        assertEquals(ApplyResult.SKIPPED_OLDER, result)
        assertEquals(55_000, repo.rideById(saved.id)!!.gross)
        // 더 큰 시각이면 다른 폰 기록으로 맞춘다
        val result2 = repo.applyRemoteRide(mine.syncId, "dB", mine.updatedAt + 10L, newRide(gross = 60_000))
        assertEquals(ApplyResult.APPLIED, result2)
        assertEquals(60_000, repo.rideById(saved.id)!!.gross)
        assertFalse(repo.rideSyncRowBySyncId(mine.syncId)!!.dirty)
    }

    @Test
    fun `다른 폰에서 지운 기록은 이 폰에서도 지워지고 다시 받아도 되살아나지 않는다`() {
        val repo = LedgerRepository(context)
        repo.applyRemoteRide("r-2", "dB", 1_000L, newRide())
        assertEquals(1, repo.ridesForDay(day).size)

        val applied = repo.applyRemoteTombstone("r-2", "ride", 1_500L)
        assertEquals(ApplyResult.APPLIED, applied)
        assertTrue(repo.ridesForDay(day).isEmpty())
        // 같은 기록이 더 오래된 시각으로 다시 내려와도 되살아나지 않는다
        assertEquals(ApplyResult.SKIPPED_TOMBSTONE, repo.applyRemoteRide("r-2", "dB", 1_200L, newRide()))
        assertTrue(repo.ridesForDay(day).isEmpty())
        // tombstone 이 생겼고 dirty=0 이라 다시 올리지 않는다
        assertNotNull(repo.tombstoneFor("r-2"))
        assertTrue(repo.pendingTombstones().isEmpty())
    }

    @Test
    fun `이 폰에서 지운 기록이 더 새면 다른 폰의 되살리기를 막는다`() {
        val repo = LedgerRepository(context)
        val saved = repo.insertRideReturning(newRide())
        val p = repo.pendingRides()[0]
        repo.markRideSynced(p.syncId, p.updatedAt)
        repo.deleteRide(saved.id) // tombstone deleted_at = now > p.updatedAt
        // tombstone 보다 오래된 시각의 기록이 내려온다
        val r = repo.applyRemoteRide(p.syncId, "dB", p.updatedAt, newRide(gross = 77_000))
        assertEquals(ApplyResult.SKIPPED_TOMBSTONE, r)
        assertTrue(repo.ridesForDay(day).isEmpty())
    }

    @Test
    fun `다른 폰의 지출과 휴무일도 같은 규칙으로 반영된다`() {
        val repo = LedgerRepository(context)
        val expense = Expense(
            businessDay = day, timeMillis = 1_800_000_000_000L, category = "세차", amount = 15_000, memo = ""
        )
        assertEquals(ApplyResult.APPLIED, repo.applyRemoteExpense("e-1", "dB", 2_000L, expense))
        assertEquals(1, repo.expensesForDay(day).size)
        assertEquals(15_000, repo.expensesForDay(day)[0].amount)
        assertEquals(ApplyResult.SKIPPED_OLDER, repo.applyRemoteExpense("e-1", "dB", 1_000L, expense.copy(amount = 1)))
        assertEquals(ApplyResult.APPLIED, repo.applyRemoteTombstone("e-1", "expense", 3_000L))
        assertTrue(repo.expensesForDay(day).isEmpty())

        assertEquals(ApplyResult.APPLIED, repo.applyRemoteOffDay(day, 1_800_000_000_000L, 4_000L))
        assertTrue(repo.isOffDay(day))
        // 다른 폰이 더 새 시각으로 '휴무 아님'을 보내면 지워진다
        assertEquals(ApplyResult.APPLIED, repo.applyRemoteTombstone("off_2026-12-18", "off_day", 5_000L))
        assertFalse(repo.isOffDay(day))
        // 더 오래된 '휴무' 기록은 되살리지 않는다
        assertEquals(ApplyResult.SKIPPED_TOMBSTONE, repo.applyRemoteOffDay(day, 1_800_000_000_000L, 4_500L))
        assertFalse(repo.isOffDay(day))
    }

    // ------------------------------------------------------------ 교차 기기 중복 정리

    @Test
    fun `두 폰이 같은 콜을 동시에 잡으면 진 쪽을 tombstone 으로 지우고 떴던 콜을 이어 준다`() {
        val repo = LedgerRepository(context)
        // 이 폰이 22:30:10 에 적은 기록(먼저 적힘), 다른 폰이 22:30:40 에 적은 같은 콜(나중)
        val at = BizTime.millisOf(day, LocalTime.of(22, 30))
        val mine = repo.insertRideReturning(newRide(at = LocalTime.of(22, 30), gross = 55_000).copy(timeMillis = at + 10_000L))
        val mineRow = repo.pendingRides()[0]
        repo.markRideSynced(mineRow.syncId, mineRow.updatedAt)
        // 내 기록의 updated_at 을 조금 앞서게 해 '먼저 적힘'이 되게 (다른 폰 기록 시각을 더 크게)
        repo.applyRemoteRide(
            "remote-dup", "dB", mineRow.updatedAt + 1_000L,
            newRide(at = LocalTime.of(22, 30), gross = 55_000).copy(timeMillis = at + 40_000L, toPlace = "경기 남양주시 별내동")
        )
        // 떴던 콜이 내 기록을 가리키도록 (중복 정리 때 이긴 기록으로 이어지는지 확인)
        val seenStore = SeenCallStore(context)
        val seenId = seenStore.insert(
            SeenCall(
                capturedAt = at, programId = "roji", programLabel = "로지",
                fromPlace = "정자동", toPlace = "별내동", amount = 55_000, status = CallStatus.COMPLETED
            )
        )
        seenStore.markAutoEntered(seenId, mine.id)

        val rows = repo.recentRideSyncRows(0L)
        assertEquals(2, rows.size)
        val candidates = rows.map { LedgerSync.DedupRide(it.syncId, it.origin, it.updatedAt, it.ride) }
        val a = candidates.first { it.syncId == mineRow.syncId }
        val b = candidates.first { it.syncId == "remote-dup" }
        assertTrue(LedgerSync.crossDeviceDuplicate(a, b))
        val loser = LedgerSync.dedupLoser(a, b)
        val winner = LedgerSync.dedupWinner(a, b)
        assertEquals(mineRow.syncId, winner.syncId) // 먼저 적힌 이 폰 기록이 이긴다
        assertEquals("remote-dup", loser.syncId)

        val loserRow = repo.rideSyncRowBySyncId(loser.syncId)!!
        val winnerRow = repo.rideSyncRowBySyncId(winner.syncId)!!
        repo.dropDuplicateRide(loser.syncId, loserRow.ride.id, LedgerSync.loserTombstoneAt(loser), winnerRow.ride.id)

        // 진 기록은 장부에서 사라지고 한 건만 남는다
        assertEquals(1, repo.ridesForDay(day).size)
        assertEquals(mine.id, repo.ridesForDay(day)[0].id)
        // 지운 표시가 올라갈 목록에 있고 진 기록 시각보다 1ms 뒤라 다른 폰에서도 지운다
        val tomb = repo.pendingTombstones().first { it.syncId == "remote-dup" }
        assertEquals(loser.updatedAt + 1L, tomb.deletedAt)
        // 진 기록에 묶여 있던 떴던 콜은 이긴 기록으로 이어진다
        assertEquals(mine.id, seenStore.byId(seenId)!!.rideId)
    }

    @Test
    fun `이미 올린 오래된 tombstone 은 정리된다`() {
        val repo = LedgerRepository(context)
        repo.recordTombstone("old-1", "ride", 100L, dirty = false)
        repo.recordTombstone("old-2", "ride", 200L, dirty = true)
        repo.purgeSyncedTombstones(before = 1_000L)
        assertNull(repo.tombstoneFor("old-1"))
        assertNotNull(repo.tombstoneFor("old-2"))
        assertEquals(1, repo.pendingTombstones().size)
    }
}
