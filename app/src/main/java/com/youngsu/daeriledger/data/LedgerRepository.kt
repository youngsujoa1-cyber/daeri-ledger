package com.youngsu.daeriledger.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.BizTime
import java.time.LocalDate

/** 운행·지출 저장과 집계를 담당하는 저장소 */
class LedgerRepository(context: Context) {

    private val appContext: Context = context.applicationContext
    private val helper = LedgerDb(appContext)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    /**
     * 이 기기에서 기록을 바꿨다고 알린다 (v1.1.26) — `투폰·쓰리폰 묶기` 가 켜져 있으면
     * [LedgerSyncManager] 가 잠시 뒤 바뀐 줄(dirty=1)을 일지에 올린다.
     * 서버에서 받아 온 기록을 넣는 [applyRemoteRide]·[applyRemoteExpense]·[applyRemoteOffDay] 는 부르지 않는다.
     */
    private fun notifyLocalChange() {
        LedgerSyncManager.onLocalChanged(appContext)
    }

    /** 이 기기가 적은 기록에 남기는 origin — 교차 기기 중복을 가릴 때 쓴다 */
    private fun originDevice(): String = LedgerSyncStore(appContext).deviceId

    // ---------------------------------------------------------------- rides

    /**
     * 운행 기록을 저장하고 돌려주는 id (v1.1.26).
     * 새로 넣으면 고정 `sync_id`(UUID)와 `updated_at`(지금)·`dirty=1`·`origin`(이 기기)을 함께 남기고,
     * 고치면 기존 `sync_id` 는 그대로 둔 채 `updated_at`·`dirty=1` 만 새로 쓴다.
     */
    fun saveRide(ride: Ride): Long {
        val now = System.currentTimeMillis()
        val values = rideValues(ride)
        if (ride.id == 0L) {
            values.put(LedgerDb.C_SYNC_ID, LedgerSync.newSyncId())
            values.put(LedgerDb.C_UPDATED_AT, now)
            values.put(LedgerDb.C_DIRTY, 1)
            values.put(LedgerDb.C_ORIGIN, originDevice())
            val id = db.insert(LedgerDb.T_RIDES, null, values)
            notifyLocalChange()
            return id
        }
        val existing = syncMeta(LedgerDb.T_RIDES, ride.id)
        values.put(LedgerDb.C_SYNC_ID, existing?.first?.takeIf { it.isNotBlank() } ?: LedgerSync.newSyncId())
        values.put(LedgerDb.C_UPDATED_AT, now)
        values.put(LedgerDb.C_DIRTY, 1)
        values.put(LedgerDb.C_ORIGIN, existing?.second?.takeIf { it.isNotBlank() } ?: originDevice())
        db.update(LedgerDb.T_RIDES, values, "id = ?", arrayOf(ride.id.toString()))
        notifyLocalChange()
        return ride.id
    }

    fun insertRideReturning(ride: Ride): Ride {
        val values = rideValues(ride).apply {
            put(LedgerDb.C_SYNC_ID, LedgerSync.newSyncId())
            put(LedgerDb.C_UPDATED_AT, System.currentTimeMillis())
            put(LedgerDb.C_DIRTY, 1)
            put(LedgerDb.C_ORIGIN, originDevice())
        }
        val id = db.insert(LedgerDb.T_RIDES, null, values)
        notifyLocalChange()
        return ride.copy(id = id)
    }

    /**
     * 백업 복원처럼 한꺼번에 많은 기록을 넣을 때 — 한 트랜잭션에서 준비된 구문으로 넣는다.
     * 건당 insert 는 매번 디스크 동기화를 하므로 1만 건이면 수십 초가 걸린다.
     */
    fun insertRidesBulk(rides: List<Ride>): Int {
        if (rides.isEmpty()) return 0
        val sql = """
            INSERT INTO ${LedgerDb.T_RIDES} (
                ${LedgerDb.C_BUSINESS_DAY}, ${LedgerDb.C_TIME}, ${LedgerDb.C_PLATFORM},
                ${LedgerDb.C_SERVICE}, ${LedgerDb.C_PAYMENT}, ${LedgerDb.C_GROSS},
                ${LedgerDb.C_FEE_PERCENT}, ${LedgerDb.C_FEE_AMOUNT}, ${LedgerDb.C_TIP},
                ${LedgerDb.C_INSURANCE}, ${LedgerDb.C_FROM}, ${LedgerDb.C_VIA}, ${LedgerDb.C_TO}, ${LedgerDb.C_MEMO},
                ${LedgerDb.C_SPOT}, ${LedgerDb.C_SETTLED}, ${LedgerDb.C_CREATED}, ${LedgerDb.C_DURATION},
                ${LedgerDb.C_FROM_LAT}, ${LedgerDb.C_FROM_LNG}, ${LedgerDb.C_TO_LAT}, ${LedgerDb.C_TO_LNG},
                ${LedgerDb.C_SYNC_ID}, ${LedgerDb.C_UPDATED_AT}, ${LedgerDb.C_DIRTY}, ${LedgerDb.C_ORIGIN}
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """.trimIndent()
        val database = db
        val now = System.currentTimeMillis()
        var count = 0
        database.beginTransaction()
        try {
            database.compileStatement(sql).use { st ->
                rides.forEach { ride ->
                    st.clearBindings()
                    st.bindString(1, BizTime.dayKey(ride.businessDay))
                    st.bindLong(2, ride.timeMillis)
                    st.bindString(3, ride.platformId)
                    st.bindString(4, ride.service.id)
                    st.bindString(5, ride.payment.id)
                    st.bindLong(6, ride.gross.toLong())
                    st.bindDouble(7, ride.feePercent)
                    st.bindLong(8, ride.feeAmount.toLong())
                    st.bindLong(9, ride.tip.toLong())
                    st.bindLong(10, ride.insuranceAmount.toLong())
                    st.bindString(11, ride.fromPlace)
                    st.bindString(12, ride.viaPlace)
                    st.bindString(13, ride.toPlace)
                    st.bindString(14, ride.memo)
                    st.bindString(15, ride.spot)
                    st.bindLong(16, if (ride.settled) 1L else 0L)
                    st.bindLong(17, if (ride.createdAt == 0L) now else ride.createdAt)
                    st.bindLong(18, ride.durationMinutes.toLong())
                    bindOrNull(st, 19, ride.fromLat)
                    bindOrNull(st, 20, ride.fromLng)
                    bindOrNull(st, 21, ride.toLat)
                    bindOrNull(st, 22, ride.toLng)
                    // v1.1.26 — 묶기(일지)로 올라갈 새 기록: 고정 sync_id, 지금 시각(+i 로 겹침을 줄인다), dirty=1
                    st.bindString(23, LedgerSync.newSyncId())
                    st.bindLong(24, now + 1_000L + count)
                    st.bindLong(25, 1L)
                    st.bindString(26, originDevice())
                    st.executeInsert()
                    count++
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        if (count > 0) notifyLocalChange()
        return count
    }

    private fun rideValues(ride: Ride): ContentValues = ContentValues().apply {
        put(LedgerDb.C_BUSINESS_DAY, BizTime.dayKey(ride.businessDay))
        put(LedgerDb.C_TIME, ride.timeMillis)
        put(LedgerDb.C_PLATFORM, ride.platformId)
        put(LedgerDb.C_SERVICE, ride.service.id)
        put(LedgerDb.C_PAYMENT, ride.payment.id)
        put(LedgerDb.C_GROSS, ride.gross)
        put(LedgerDb.C_FEE_PERCENT, ride.feePercent)
        put(LedgerDb.C_FEE_AMOUNT, ride.feeAmount)
        put(LedgerDb.C_TIP, ride.tip)
        put(LedgerDb.C_INSURANCE, ride.insuranceAmount)
        put(LedgerDb.C_FROM, ride.fromPlace)
        put(LedgerDb.C_VIA, ride.viaPlace)
        put(LedgerDb.C_TO, ride.toPlace)
        put(LedgerDb.C_MEMO, ride.memo)
        put(LedgerDb.C_SPOT, ride.spot)
        put(LedgerDb.C_SETTLED, if (ride.settled) 1 else 0)
        put(LedgerDb.C_CREATED, if (ride.createdAt == 0L) System.currentTimeMillis() else ride.createdAt)
        // v1.1.1 — 운행 시간(분). 0 이면 안 적은 기록이다 (DB v8)
        put(LedgerDb.C_DURATION, ride.durationMinutes.coerceAtLeast(0))
        // 실제 GPS 좌표(자동 콜카드) — 없으면 NULL 로 둔다
        putOrNull(LedgerDb.C_FROM_LAT, ride.fromLat)
        putOrNull(LedgerDb.C_FROM_LNG, ride.fromLng)
        putOrNull(LedgerDb.C_TO_LAT, ride.toLat)
        putOrNull(LedgerDb.C_TO_LNG, ride.toLng)
    }

    private fun ContentValues.putOrNull(key: String, value: Double?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private fun bindOrNull(st: android.database.sqlite.SQLiteStatement, index: Int, value: Double?) {
        if (value == null) st.bindNull(index) else st.bindDouble(index, value)
    }

    /** 여러 저장을 한 트랜잭션으로 묶는다 — 중간에 실패하면 전부 되돌린다 (중첩 호출 가능) */
    fun <T> inTransaction(block: () -> T): T {
        val database = db
        database.beginTransaction()
        return try {
            val result = block()
            database.setTransactionSuccessful()
            result
        } finally {
            database.endTransaction()
        }
    }

    /** 운행을 전부 지우고 새 목록으로 바꾼다 — 한 트랜잭션이라 실패해도 원래 기록이 남는다 */
    fun replaceAllRides(rides: List<Ride>): Int = inTransaction {
        clearRides()
        insertRidesBulk(rides)
    }

    /**
     * 운행 기록 삭제 (v1.1.26) — 묶여 있으면 다른 폰에서도 지워지도록 tombstone 을 남긴다.
     * tombstone 은 `sync_tombstones` 에 쌓였다가 다음 동기화에 `deleted=true` 로 올라간다.
     */
    fun deleteRide(id: Long) {
        val meta = syncMeta(LedgerDb.T_RIDES, id)
        val now = System.currentTimeMillis()
        db.delete(LedgerDb.T_RIDES, "id = ?", arrayOf(id.toString()))
        val syncId = meta?.first.orEmpty()
        if (syncId.isNotBlank()) recordTombstone(syncId, LedgerSync.KIND_RIDE, now)
        notifyLocalChange()
    }

    /**
     * 1.0.1 총매출 역산 도입 마이그레이션.
     * 예전에는 카카오T·티맵·핸들에 입력한 금액(이미 수수료가 빠진 실수령액)을 그대로 gross 로 저장했다.
     * 그 금액을 실수령액으로 보고 수수료율로 총매출을 역산해 gross / fee 를 다시 써 넣는다.
     * 순수익은 그대로다: gross + tip − fee = 입력했던 금액.
     */
    fun migrateNetShownGross(netShownRates: Map<String, Double>): Int {
        var changed = 0
        for ((platformId, rate) in netShownRates) {
            if (rate <= 0.0) continue
            val updates = ArrayList<Pair<Long, Pair<Int, Int>>>()
            db.rawQuery(
                "SELECT ${LedgerDb.C_ID}, ${LedgerDb.C_GROSS} FROM ${LedgerDb.T_RIDES}" +
                    " WHERE ${LedgerDb.C_PLATFORM} = ? AND ${LedgerDb.C_FEE_AMOUNT} = 0" +
                    " AND ${LedgerDb.C_FEE_PERCENT} = 0 AND ${LedgerDb.C_GROSS} > 0",
                arrayOf(platformId)
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val oldGross = c.getInt(1)
                    val newGross = Payout.grossFromNet(oldGross, rate)
                    if (newGross > oldGross) {
                        updates.add(id to (newGross to (newGross - oldGross)))
                    }
                }
            }
            for ((id, values) in updates) {
                val (newGross, fee) = values
                val v = ContentValues().apply {
                    put(LedgerDb.C_GROSS, newGross)
                    put(LedgerDb.C_FEE_AMOUNT, fee)
                    put(LedgerDb.C_FEE_PERCENT, rate)
                    put(LedgerDb.C_UPDATED_AT, System.currentTimeMillis())
                    put(LedgerDb.C_DIRTY, 1)
                }
                db.update(LedgerDb.T_RIDES, v, "id = ?", arrayOf(id.toString()))
                changed++
            }
        }
        if (changed > 0) notifyLocalChange()
        return changed
    }

    fun setRideSettled(id: Long, settled: Boolean) {
        val v = ContentValues().apply {
            put(LedgerDb.C_SETTLED, if (settled) 1 else 0)
            put(LedgerDb.C_UPDATED_AT, System.currentTimeMillis())
            put(LedgerDb.C_DIRTY, 1)
        }
        db.update(LedgerDb.T_RIDES, v, "id = ?", arrayOf(id.toString()))
        notifyLocalChange()
    }

    fun rideById(id: Long): Ride? =
        db.query(LedgerDb.T_RIDES, null, "id = ?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) c.toRide() else null
        }

    /**
     * **같은 콜이 이미 장부에 들어갔는지** — [atMs] 앞뒤 [windowMs] 안에서
     * 같은 플랫폼 · 같은 요금(총매출 또는 실수익) · 같은 출발/도착 장소의 기록을 찾는다 (v1.0.40 · v1.0.41).
     *
     * 실기기 제보: 같은 콜의 도착지가 화면에 따라 `신현동` 으로도 `경기 광주시 신현동 504-13` 으로도
     * 읽혀 `떴던 콜` 에 두 줄이 생겼고, 두 줄을 모두 장부에 넣어 `오늘 운행` 에 1분 차이로 두 건이 들어갔다.
     * 주소 글자가 달라도 같은 곳이고 플랫폼·요금이 같으면 같은 운행으로 본다.
     *
     * v1.0.41 — 도착지가 `경기 용인시 처인구 ...` 처럼 말줄임으로 잘리면 동 이름을 못 찾아
     * (`처인구` 는 동이 아니다) 중복 검사를 통째로 건너뛰어 같은 콜이 네 건까지 들어갔다.
     * 이제 동을 못 찾아도 [PlaceNormalizer.samePlace] 가 말줄임을 떼고 남은 글자로 견준다.
     *
     * 글자도 비어 있는 쪽은 견주지 않는다 — 서로 다른 운행을 지우지 않기 위해서다.
     */
    fun findDuplicateRide(
        platformId: String,
        gross: Int,
        net: Int,
        fromPlace: String,
        toPlace: String,
        atMs: Long,
        windowMs: Long
    ): Ride? {
        db.query(
            LedgerDb.T_RIDES, null,
            "${LedgerDb.C_PLATFORM} = ? AND ${LedgerDb.C_TIME} BETWEEN ? AND ?",
            arrayOf(platformId, (atMs - windowMs).toString(), (atMs + windowMs).toString()),
            null, null, "${LedgerDb.C_TIME} ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val ride = c.toRide()
                if (ride.gross != gross && ride.net != net) continue
                if (!PlaceNormalizer.samePlace(ride.fromPlace, fromPlace)) continue
                if (!PlaceNormalizer.samePlace(ride.toPlace, toPlace)) continue
                return ride
            }
        }
        return null
    }

    /**
     * **같은 순간에 같은 요금·같은 도착지로 두 번 들어온 같은 운행인지** — [windowMs](기본 2분) 안 (v1.1.14).
     *
     * 실기기 제보(2026-12-14 21:12 로지D1 `52843`): `55,000원` 법인 후불 콜 하나가 두 화면에서
     * `정자동 → 주별내동` 과 `연기 → 별내동` 으로 읽혀 장부에 두 건이 들어갔다. [findDuplicateRide] 는
     * 출발·도착을 다 견주므로, 출발지가 엉뚱하게 읽힌 이 경우를 막지 못한다.
     *
     * 2분 안에 같은 요금·같은 목적지의 운행이 둘일 수는 없으므로 **도착지만** 견준다.
     * 그보다 긴 시간은 쓰지 않는다 — 다른 동에서 떠나 같은 목적지로 같은 요금을 받는
     * 실제 재운행이 사라질 수 있다.
     */
    fun findMomentDuplicateRide(
        platformId: String,
        gross: Int,
        net: Int,
        toPlace: String,
        atMs: Long,
        windowMs: Long
    ): Ride? {
        if (toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_RIDES, null,
            "${LedgerDb.C_PLATFORM} = ? AND ${LedgerDb.C_TIME} BETWEEN ? AND ?",
            arrayOf(platformId, (atMs - windowMs).toString(), (atMs + windowMs).toString()),
            null, null, "${LedgerDb.C_TIME} ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val ride = c.toRide()
                if (ride.gross != gross && ride.net != net) continue
                if (!sameMomentPlace(ride.toPlace, toPlace)) continue
                return ride
            }
        }
        return null
    }

    /** 같은 순간의 도착지인지 — 같은 곳이거나, 짧은 이름이 서로를 담고 있으면 같은 곳 (v1.1.14) */
    private fun sameMomentPlace(a: String, b: String): Boolean {
        if (PlaceNormalizer.samePlace(a, b)) return true
        val left = PlaceNormalizer.shortArea(a).ifBlank { a }.replace(" ", "")
        val right = PlaceNormalizer.shortArea(b).ifBlank { b }.replace(" ", "")
        if (left.isEmpty() || right.isEmpty()) return false
        return left.contains(right) || right.contains(left)
    }

    /** 그 영업일의 운행 — 기록 순서대로(이른 시간이 위, 늦은 시간이 아래). */
    fun ridesForDay(day: LocalDate): List<Ride> =
        db.query(
            LedgerDb.T_RIDES, null, "${LedgerDb.C_BUSINESS_DAY} = ?",
            arrayOf(BizTime.dayKey(day)), null, null, "${LedgerDb.C_TIME} ASC, ${LedgerDb.C_ID} ASC"
        ).use { c -> c.mapRides() }

    fun ridesBetween(fromDay: LocalDate, toDay: LocalDate): List<Ride> =
        db.query(
            LedgerDb.T_RIDES, null,
            "${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?",
            arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay)),
            null, null, "${LedgerDb.C_TIME} DESC"
        ).use { c -> c.mapRides() }

    fun allRides(): List<Ride> =
        db.query(LedgerDb.T_RIDES, null, null, null, null, null, "${LedgerDb.C_TIME} DESC")
            .use { c -> c.mapRides() }

    // ---------------------------------------------------------------- 콜카드 원문 지명

    /**
     * **자동 콜카드가 읽은 원문 지명** — 장부 기록 id → 출발·경유·도착 원문 (v1.1.8).
     *
     * 장부(`rides`)에는 v1.0.45 부터 `화정동` 처럼 짧은 지역명만 들어간다(사용자: `"지역만 짧게 등록하자"`).
     * 그런데 `화정동` 은 고양시 덕양구에도, 안산시 단원구에도 있어 짧은 글자만으로는 어느 곳인지 가릴 수 없다.
     * 콜 화면에는 `경기 고양 덕양구 화정동` 이 그대로 적혀 있고 그 글자가 `seen_calls` 에 남아 있으므로,
     * **장부 표는 그대로 둔 채** `ride_id` 로 이어 찾아 리포트 지도만 정확히 찍는다.
     *
     * 떴던 콜 목록은 최근 것만 남기므로([SeenCallStore.MAX_DRIVEN_ROWS]) 오래된 기록은 원문이 없을 수 있다 —
     * 그때는 부르는 쪽이 지금까지처럼 장부 글자로 찾는다.
     */
    fun callPlacesForRides(rideIds: Collection<Long>): Map<Long, RideCallPlaces> {
        val ids = rideIds.filter { it > 0L }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Long, RideCallPlaces>(ids.size)
        val placeholders = ids.joinToString(",") { "?" }
        val sql = "SELECT ${LedgerDb.C_RIDE_ID}, ${LedgerDb.C_FROM}, ${LedgerDb.C_VIA}, ${LedgerDb.C_TO} " +
            "FROM ${LedgerDb.T_SEEN_CALLS} WHERE ${LedgerDb.C_RIDE_ID} IN ($placeholders)"
        db.rawQuery(sql, ids.map { it.toString() }.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val places = RideCallPlaces(
                    from = c.getString(1).orEmpty(),
                    via = c.getString(2).orEmpty(),
                    to = c.getString(3).orEmpty()
                )
                // 같은 기록에 줄이 여럿 이어져 있으면 **글자가 가장 많은 줄** — 상세 화면일수록 주소가 길다
                val previous = out[id]
                if (previous == null || places.textLength() > previous.textLength()) out[id] = places
            }
        }
        return out
    }

    private fun RideCallPlaces.textLength(): Int = from.length + via.length + to.length

    fun unpaidRides(): List<Ride> =
        db.query(
            LedgerDb.T_RIDES, null,
            "${LedgerDb.C_PAYMENT} = ? AND ${LedgerDb.C_SETTLED} = 0",
            arrayOf(PaymentType.UNPAID.id), null, null, "${LedgerDb.C_TIME} DESC"
        ).use { c -> c.mapRides() }

    /** 영업일별 합계를 한 번에 — 달력에서 한 달치를 그릴 때 쓴다. */
    fun daySummaries(fromDay: LocalDate, toDay: LocalDate): Map<LocalDate, DaySummary> {
        val result = LinkedHashMap<LocalDate, DaySummary>()
        val args = arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay))
        val sql = """
            SELECT ${LedgerDb.C_BUSINESS_DAY},
                   COUNT(*) AS rides,
                   SUM(${LedgerDb.C_GROSS}) AS gross,
                   SUM(${LedgerDb.C_TIP}) AS tips,
                   SUM(${LedgerDb.C_FEE_AMOUNT}) AS fees,
                   SUM(${LedgerDb.C_INSURANCE}) AS insurance,
                   SUM(${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP} - ${LedgerDb.C_FEE_AMOUNT} - ${LedgerDb.C_INSURANCE}) AS net,
                   MIN(${LedgerDb.C_TIME}) AS first_call,
                   MAX(${LedgerDb.C_TIME}) AS last_call,
                   SUM(CASE WHEN ${LedgerDb.C_PAYMENT} = '${PaymentType.UNPAID.id}' AND ${LedgerDb.C_SETTLED} = 0
                            THEN ${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP} - ${LedgerDb.C_FEE_AMOUNT} - ${LedgerDb.C_INSURANCE} ELSE 0 END) AS unpaid_net
            FROM ${LedgerDb.T_RIDES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?
            GROUP BY ${LedgerDb.C_BUSINESS_DAY}
        """.trimIndent()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val day = BizTime.parseDay(c.getString(0)) ?: continue
                result[day] = DaySummary(
                    businessDay = day,
                    rides = c.getInt(1),
                    gross = c.getInt(2),
                    tips = c.getInt(3),
                    fees = c.getInt(4),
                    insurance = c.getInt(5),
                    net = c.getInt(6),
                    firstCallMillis = c.getLong(7),
                    lastCallMillis = c.getLong(8),
                    unpaidNet = c.getInt(9)
                )
            }
        }
        // expenses by day
        val expenseSql = """
            SELECT ${LedgerDb.C_BUSINESS_DAY}, SUM(${LedgerDb.C_AMOUNT})
            FROM ${LedgerDb.T_EXPENSES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?
            GROUP BY ${LedgerDb.C_BUSINESS_DAY}
        """.trimIndent()
        db.rawQuery(expenseSql, args).use { c ->
            while (c.moveToNext()) {
                val day = BizTime.parseDay(c.getString(0)) ?: continue
                val spent = c.getInt(1)
                result[day] = (result[day] ?: DaySummary(businessDay = day)).copy(expenses = spent)
            }
        }
        return result
    }

    fun summaryForDay(day: LocalDate): DaySummary =
        summaryOf(day, ridesForDay(day), expensesForDay(day))

    /**
     * 이미 읽어 둔 목록으로 하루 합계를 계산한다.
     * 화면에서 운행·지출 목록을 어차피 읽는 경우, 같은 날을 두 번 조회하지 않도록 이걸 쓴다.
     */
    fun summaryOf(day: LocalDate, rides: List<Ride>, expenses: List<Expense>): DaySummary {
        val spent = expenses.sumOf { it.amount }
        if (rides.isEmpty()) return DaySummary(businessDay = day, expenses = spent)
        return DaySummary(
            businessDay = day,
            rides = rides.size,
            gross = rides.sumOf { it.gross },
            tips = rides.sumOf { it.tip },
            fees = rides.sumOf { it.feeAmount },
            insurance = rides.sumOf { it.insuranceAmount },
            net = rides.sumOf { it.net },
            expenses = spent,
            unpaidNet = rides.sumOf { if (it.isUnpaid) it.net else 0 },
            firstCallMillis = rides.minOf { it.timeMillis },
            lastCallMillis = rides.maxOf { it.timeMillis }
        )
    }

    /** 기간 합계 — DB 집계로 한 번에 계산한다 (모든 운행을 객체로 만들지 않는다) */
    fun summaryBetween(fromDay: LocalDate, toDay: LocalDate): DaySummary {
        val net = "(${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP} - ${LedgerDb.C_FEE_AMOUNT} - ${LedgerDb.C_INSURANCE})"
        val rideSql = """
            SELECT COUNT(*),
                   IFNULL(SUM(${LedgerDb.C_GROSS}), 0),
                   IFNULL(SUM(${LedgerDb.C_TIP}), 0),
                   IFNULL(SUM(${LedgerDb.C_FEE_AMOUNT}), 0),
                   IFNULL(SUM(${LedgerDb.C_INSURANCE}), 0),
                   IFNULL(SUM($net), 0),
                   IFNULL(MIN(${LedgerDb.C_TIME}), 0),
                   IFNULL(MAX(${LedgerDb.C_TIME}), 0),
                   IFNULL(SUM(CASE WHEN ${LedgerDb.C_PAYMENT} = '${PaymentType.UNPAID.id}'
                                        AND ${LedgerDb.C_SETTLED} = 0 THEN $net ELSE 0 END), 0)
            FROM ${LedgerDb.T_RIDES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?
        """.trimIndent()
        val args = arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay))
        var rides = 0
        var gross = 0
        var tips = 0
        var fees = 0
        var insurance = 0
        var netSum = 0
        var firstCall = 0L
        var lastCall = 0L
        var unpaidNet = 0
        db.rawQuery(rideSql, args).use { c ->
            if (c.moveToFirst()) {
                rides = c.getInt(0)
                gross = c.getInt(1)
                tips = c.getInt(2)
                fees = c.getInt(3)
                insurance = c.getInt(4)
                netSum = c.getInt(5)
                firstCall = c.getLong(6)
                lastCall = c.getLong(7)
                unpaidNet = c.getInt(8)
            }
        }
        return DaySummary(
            businessDay = fromDay,
            rides = rides,
            gross = gross,
            tips = tips,
            fees = fees,
            insurance = insurance,
            net = netSum,
            expenses = expenseTotalBetween(fromDay, toDay),
            unpaidNet = unpaidNet,
            firstCallMillis = firstCall,
            lastCallMillis = lastCall
        )
    }

    private fun expenseTotalBetween(fromDay: LocalDate, toDay: LocalDate): Int {
        val sql = """
            SELECT IFNULL(SUM(${LedgerDb.C_AMOUNT}), 0)
            FROM ${LedgerDb.T_EXPENSES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay))).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** 플랫폼별 집계 — DB 에서 GROUP BY 로 계산한다 */
    fun platformStats(fromDay: LocalDate, toDay: LocalDate): List<PlatformStat> {
        val net = "(${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP} - ${LedgerDb.C_FEE_AMOUNT} - ${LedgerDb.C_INSURANCE})"
        val sql = """
            SELECT ${LedgerDb.C_PLATFORM}, COUNT(*),
                   IFNULL(SUM(${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP}), 0),
                   IFNULL(SUM($net), 0),
                   IFNULL(SUM(${LedgerDb.C_FEE_AMOUNT}), 0)
            FROM ${LedgerDb.T_RIDES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?
            GROUP BY ${LedgerDb.C_PLATFORM}
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay))).use { c ->
            val out = ArrayList<PlatformStat>(c.count)
            while (c.moveToNext()) {
                val platformId = c.getString(0)
                out.add(
                    PlatformStat(
                        platformId = platformId,
                        label = Platforms.label(platformId),
                        rides = c.getInt(1),
                        gross = c.getInt(2),
                        net = c.getInt(3),
                        fees = c.getInt(4)
                    )
                )
            }
            out.sortedWith(compareByDescending<PlatformStat> { it.net }.thenBy { it.label })
        }
    }

    // ------------------------------------------------------------- expenses

    fun saveExpense(expense: Expense): Long {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(LedgerDb.C_BUSINESS_DAY, BizTime.dayKey(expense.businessDay))
            put(LedgerDb.C_TIME, expense.timeMillis)
            put(LedgerDb.C_CATEGORY, expense.category)
            put(LedgerDb.C_AMOUNT, expense.amount)
            put(LedgerDb.C_MEMO, expense.memo)
            put(LedgerDb.C_CREATED, if (expense.createdAt == 0L) now else expense.createdAt)
            // v1.1.26 — 묶기(일지) 동기화 칸
            put(LedgerDb.C_UPDATED_AT, now)
            put(LedgerDb.C_DIRTY, 1)
        }
        if (expense.id == 0L) {
            values.put(LedgerDb.C_SYNC_ID, LedgerSync.newSyncId())
            values.put(LedgerDb.C_ORIGIN, originDevice())
            val id = db.insert(LedgerDb.T_EXPENSES, null, values)
            notifyLocalChange()
            return id
        }
        val existing = syncMeta(LedgerDb.T_EXPENSES, expense.id)
        values.put(LedgerDb.C_SYNC_ID, existing?.first?.takeIf { it.isNotBlank() } ?: LedgerSync.newSyncId())
        values.put(LedgerDb.C_ORIGIN, existing?.second?.takeIf { it.isNotBlank() } ?: originDevice())
        db.update(LedgerDb.T_EXPENSES, values, "id = ?", arrayOf(expense.id.toString()))
        notifyLocalChange()
        return expense.id
    }

    fun deleteExpense(id: Long) {
        val meta = syncMeta(LedgerDb.T_EXPENSES, id)
        val now = System.currentTimeMillis()
        db.delete(LedgerDb.T_EXPENSES, "id = ?", arrayOf(id.toString()))
        val syncId = meta?.first.orEmpty()
        if (syncId.isNotBlank()) recordTombstone(syncId, LedgerSync.KIND_EXPENSE, now)
        notifyLocalChange()
    }

    /** 지출도 백업 복원에서는 한 트랜잭션으로 몰아서 넣는다 */
    fun insertExpensesBulk(expenses: List<Expense>): Int {
        if (expenses.isEmpty()) return 0
        val sql = """
            INSERT INTO ${LedgerDb.T_EXPENSES} (
                ${LedgerDb.C_BUSINESS_DAY}, ${LedgerDb.C_TIME}, ${LedgerDb.C_CATEGORY},
                ${LedgerDb.C_AMOUNT}, ${LedgerDb.C_MEMO}, ${LedgerDb.C_CREATED},
                ${LedgerDb.C_SYNC_ID}, ${LedgerDb.C_UPDATED_AT}, ${LedgerDb.C_DIRTY}, ${LedgerDb.C_ORIGIN}
            ) VALUES (?,?,?,?,?,?,?,?,?,?)
        """.trimIndent()
        val database = db
        val now = System.currentTimeMillis()
        var count = 0
        database.beginTransaction()
        try {
            database.compileStatement(sql).use { st ->
                expenses.forEach { expense ->
                    st.clearBindings()
                    st.bindString(1, BizTime.dayKey(expense.businessDay))
                    st.bindLong(2, expense.timeMillis)
                    st.bindString(3, expense.category)
                    st.bindLong(4, expense.amount.toLong())
                    st.bindString(5, expense.memo)
                    st.bindLong(6, if (expense.createdAt == 0L) now else expense.createdAt)
                    st.bindString(7, LedgerSync.newSyncId())
                    st.bindLong(8, now + 1_000L + count)
                    st.bindLong(9, 1L)
                    st.bindString(10, originDevice())
                    st.executeInsert()
                    count++
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        if (count > 0) notifyLocalChange()
        return count
    }

    fun expenseById(id: Long): Expense? =
        db.query(LedgerDb.T_EXPENSES, null, "id = ?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) c.toExpense() else null
        }

    /** 그 영업일의 지출 — 기록 순서대로(이른 시간이 위). */
    fun expensesForDay(day: LocalDate): List<Expense> =
        db.query(
            LedgerDb.T_EXPENSES, null, "${LedgerDb.C_BUSINESS_DAY} = ?",
            arrayOf(BizTime.dayKey(day)), null, null, "${LedgerDb.C_TIME} ASC, ${LedgerDb.C_ID} ASC"
        ).use { c -> c.mapExpenses() }

    fun expensesBetween(fromDay: LocalDate, toDay: LocalDate): List<Expense> =
        db.query(
            LedgerDb.T_EXPENSES, null,
            "${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?",
            arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay)),
            null, null, "${LedgerDb.C_TIME} DESC"
        ).use { c -> c.mapExpenses() }

    fun allExpenses(): List<Expense> =
        db.query(LedgerDb.T_EXPENSES, null, null, null, null, null, "${LedgerDb.C_TIME} DESC")
            .use { c -> c.mapExpenses() }

    fun expenseTotalsByCategory(fromDay: LocalDate, toDay: LocalDate): List<Pair<String, Int>> {
        val sql = """
            SELECT ${LedgerDb.C_CATEGORY}, SUM(${LedgerDb.C_AMOUNT}) AS total
            FROM ${LedgerDb.T_EXPENSES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?
            GROUP BY ${LedgerDb.C_CATEGORY}
            ORDER BY total DESC
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay))).use { c ->
            val out = ArrayList<Pair<String, Int>>()
            while (c.moveToNext()) out.add(c.getString(0) to c.getInt(1))
            out
        }
    }

    fun firstBusinessDay(): LocalDate? {
        db.rawQuery("SELECT MIN(${LedgerDb.C_BUSINESS_DAY}) FROM ${LedgerDb.T_RIDES}", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return BizTime.parseDay(c.getString(0))
        }
        db.rawQuery("SELECT MIN(${LedgerDb.C_BUSINESS_DAY}) FROM ${LedgerDb.T_EXPENSES}", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return BizTime.parseDay(c.getString(0))
        }
        return null
    }

    fun counts(): Pair<Int, Int> {
        val rides = db.rawQuery("SELECT COUNT(*) FROM ${LedgerDb.T_RIDES}", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        val exps = db.rawQuery("SELECT COUNT(*) FROM ${LedgerDb.T_EXPENSES}", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        return rides to exps
    }

    fun clearAll() {
        val now = System.currentTimeMillis()
        tombstoneAll(LedgerDb.T_RIDES, LedgerSync.KIND_RIDE, now)
        tombstoneAll(LedgerDb.T_EXPENSES, LedgerSync.KIND_EXPENSE, now)
        tombstoneAll(LedgerDb.T_OFF_DAYS, LedgerSync.KIND_OFF_DAY, now)
        db.delete(LedgerDb.T_RIDES, null, null)
        db.delete(LedgerDb.T_EXPENSES, null, null)
        db.delete(LedgerDb.T_OFF_DAYS, null, null)
        notifyLocalChange()
    }

    /** 운행만 지운다 (다른 앱 백업을 '교체'로 가져올 때 — 이 앱에서 적은 지출은 남긴다) */
    fun clearRides() {
        tombstoneAll(LedgerDb.T_RIDES, LedgerSync.KIND_RIDE, System.currentTimeMillis())
        db.delete(LedgerDb.T_RIDES, null, null)
        notifyLocalChange()
    }

    /**
     * 테이블의 모든 줄을 지운 것으로 알린다 (v1.1.26) — 백업을 '교체'로 복원할 때도
     * 묶인 폰들이 같은 결과가 되도록 tombstone 을 남긴다. off_days 는 sync_id 칸이 없어
     * 그 날짜에서 id(`off_yyyy-MM-dd`)를 만든다.
     */
    private fun tombstoneAll(table: String, kind: String, now: Long) {
        if (table == LedgerDb.T_OFF_DAYS) {
            db.query(LedgerDb.T_OFF_DAYS, arrayOf(LedgerDb.C_BUSINESS_DAY), null, null, null, null, null).use { c ->
                while (c.moveToNext()) {
                    recordTombstone(LedgerSync.offDaySyncId(c.getString(0)), kind, now)
                }
            }
            return
        }
        db.execSQL(
            "INSERT OR REPLACE INTO ${LedgerDb.T_TOMBSTONES} " +
                "(${LedgerDb.C_SYNC_ID}, ${LedgerDb.C_KIND}, ${LedgerDb.C_DELETED_AT}, ${LedgerDb.C_DIRTY}) " +
                "SELECT ${LedgerDb.C_SYNC_ID}, ?, ?, 1 FROM $table WHERE ${LedgerDb.C_SYNC_ID} != ''",
            arrayOf(kind, now.toString())
        )
    }

    // ------------------------------------------------------ 투폰·쓰리폰 묶기 (v1.1.26)

    /** 이 줄의 sync_id·origin — 없으면 null */
    private fun syncMeta(table: String, id: Long): Pair<String, String>? =
        db.rawQuery(
            "SELECT ${LedgerDb.C_SYNC_ID}, ${LedgerDb.C_ORIGIN} FROM $table WHERE ${LedgerDb.C_ID} = ?",
            arrayOf(id.toString())
        ).use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() to c.getString(1).orEmpty() else null }

    /** 지운 기록 tombstone 한 줄 — 같은 sync_id 가 이미 있으면 덮어쓴다 */
    fun recordTombstone(syncId: String, kind: String, deletedAt: Long, dirty: Boolean = true) {
        val values = ContentValues().apply {
            put(LedgerDb.C_SYNC_ID, syncId)
            put(LedgerDb.C_KIND, kind)
            put(LedgerDb.C_DELETED_AT, deletedAt)
            put(LedgerDb.C_DIRTY, if (dirty) 1 else 0)
        }
        db.insertWithOnConflict(LedgerDb.T_TOMBSTONES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun tombstoneFor(syncId: String): Tombstone? =
        db.query(LedgerDb.T_TOMBSTONES, null, "${LedgerDb.C_SYNC_ID} = ?", arrayOf(syncId), null, null, null).use { c ->
            if (c.moveToFirst()) Tombstone(
                syncId = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_SYNC_ID)),
                kind = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_KIND)),
                deletedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_DELETED_AT)),
                dirty = c.getInt(c.getColumnIndexOrThrow(LedgerDb.C_DIRTY)) == 1
            ) else null
        }

    /**
     * 일지로 올리지 못한 운행 — dirty=1.
     * v1.1.28 — **최신 먼저**(영업일 내림차순 · 시간 내림차순)라 오늘 탄 콜이 언제나 첫 배치에 올라간다.
     */
    fun pendingRides(limit: Int = 200): List<PendingRide> =
        db.query(
            LedgerDb.T_RIDES, null, "${LedgerDb.C_DIRTY} = 1", null, null, null,
            "${LedgerDb.C_BUSINESS_DAY} DESC, ${LedgerDb.C_TIME} DESC, ${LedgerDb.C_ID} DESC", limit.toString()
        ).use { c ->
            val out = ArrayList<PendingRide>(c.count)
            while (c.moveToNext()) {
                val syncId = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_SYNC_ID)).orEmpty()
                if (syncId.isBlank()) continue
                out.add(
                    PendingRide(
                        syncId = syncId,
                        ride = c.toRide(),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_UPDATED_AT)),
                        origin = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_ORIGIN)).orEmpty()
                    )
                )
            }
            out
        }

    /** 일지로 올리지 못한 지출 — dirty=1 (v1.1.28: 최신 먼저) */
    fun pendingExpenses(limit: Int = 200): List<PendingExpense> =
        db.query(
            LedgerDb.T_EXPENSES, null, "${LedgerDb.C_DIRTY} = 1", null, null, null,
            "${LedgerDb.C_BUSINESS_DAY} DESC, ${LedgerDb.C_TIME} DESC, ${LedgerDb.C_ID} DESC", limit.toString()
        ).use { c ->
            val out = ArrayList<PendingExpense>(c.count)
            while (c.moveToNext()) {
                val syncId = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_SYNC_ID)).orEmpty()
                if (syncId.isBlank()) continue
                out.add(
                    PendingExpense(
                        syncId = syncId,
                        expense = c.toExpense(),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_UPDATED_AT)),
                        origin = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_ORIGIN)).orEmpty()
                    )
                )
            }
            out
        }

    /** 일지로 올리지 못한 휴무일 — dirty=1 (v1.1.28: 최신 영업일 먼저) */
    fun pendingOffDays(limit: Int = 200): List<PendingOffDay> =
        db.query(
            LedgerDb.T_OFF_DAYS, null, "${LedgerDb.C_DIRTY} = 1", null, null, null,
            "${LedgerDb.C_BUSINESS_DAY} DESC", limit.toString()
        ).use { c ->
            val out = ArrayList<PendingOffDay>(c.count)
            while (c.moveToNext()) {
                val day = BizTime.parseDay(c.getString(c.getColumnIndexOrThrow(LedgerDb.C_BUSINESS_DAY))) ?: continue
                out.add(
                    PendingOffDay(
                        day = day,
                        createdAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_CREATED)),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_UPDATED_AT))
                    )
                )
            }
            out
        }

    fun pendingTombstones(limit: Int = 200): List<Tombstone> =
        db.query(
            LedgerDb.T_TOMBSTONES, null, "${LedgerDb.C_DIRTY} = 1", null, null, null,
            "${LedgerDb.C_DELETED_AT} ASC", limit.toString()
        ).use { c ->
            val out = ArrayList<Tombstone>(c.count)
            while (c.moveToNext()) {
                out.add(
                    Tombstone(
                        syncId = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_SYNC_ID)),
                        kind = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_KIND)),
                        deletedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_DELETED_AT))
                    )
                )
            }
            out
        }

    /** 올린 줄을 dirty=0 으로 — 그사이 또 고쳐 updated_at 이 달라졌으면 건드리지 않는다 */
    fun markRideSynced(syncId: String, updatedAt: Long) {
        val v = ContentValues().apply { put(LedgerDb.C_DIRTY, 0) }
        db.update(
            LedgerDb.T_RIDES, v,
            "${LedgerDb.C_SYNC_ID} = ? AND ${LedgerDb.C_UPDATED_AT} = ?",
            arrayOf(syncId, updatedAt.toString())
        )
    }

    fun markExpenseSynced(syncId: String, updatedAt: Long) {
        val v = ContentValues().apply { put(LedgerDb.C_DIRTY, 0) }
        db.update(
            LedgerDb.T_EXPENSES, v,
            "${LedgerDb.C_SYNC_ID} = ? AND ${LedgerDb.C_UPDATED_AT} = ?",
            arrayOf(syncId, updatedAt.toString())
        )
    }

    fun markOffDaySynced(day: LocalDate, updatedAt: Long) {
        val v = ContentValues().apply { put(LedgerDb.C_DIRTY, 0) }
        db.update(
            LedgerDb.T_OFF_DAYS, v,
            "${LedgerDb.C_BUSINESS_DAY} = ? AND ${LedgerDb.C_UPDATED_AT} = ?",
            arrayOf(BizTime.dayKey(day), updatedAt.toString())
        )
    }

    fun markTombstoneSynced(syncId: String, deletedAt: Long) {
        val v = ContentValues().apply { put(LedgerDb.C_DIRTY, 0) }
        db.update(
            LedgerDb.T_TOMBSTONES, v,
            "${LedgerDb.C_SYNC_ID} = ? AND ${LedgerDb.C_DELETED_AT} = ?",
            arrayOf(syncId, deletedAt.toString())
        )
    }

    /**
     * 처음 묶을 때 올릴 범위를 정한다 (v1.1.26 → v1.1.28).
     *
     * v1.1.28 부터는 **오늘 영업일 이후** 기록만 올린다 — 5년치(12,000건)를 한꺼번에 올리면
     * Firestore 무료 한도(Spark 하루 20,000 쓰기)에 429 로 걸리기 때문이다.
     * 옛날 기록은 dirty=0 으로 이 폰에만 남고, 폰을 바꿀 때는 JSON 백업/복원으로 옮긴다.
     * 앞으로 새로 적거나 고치는 기록은 [saveRide]·[saveExpense]·[setOffDay] 가 각각 dirty=1 로 남긴다.
     * 아직 안 올라간(clean) 오늘 기록의 updated_at 은 지금(+id)으로 올려 다른 폰이 변화로 읽게 하고,
     * 이미 dirty 인 줄은 손대지 않는다 — 그 줄의 시각 그대로 올라간다.
     */
    fun markAllDirty(now: Long = System.currentTimeMillis()) {
        val origin = originDevice()
        val todayKey = LedgerSync.todayBizDayKey(now, AppSettings.get(appContext).cutoffHour)
        for (table in listOf(LedgerDb.T_RIDES, LedgerDb.T_EXPENSES)) {
            db.execSQL(
                "UPDATE $table SET ${LedgerDb.C_DIRTY} = 1, ${LedgerDb.C_UPDATED_AT} = ? + ${LedgerDb.C_ID} " +
                    "WHERE ${LedgerDb.C_DIRTY} = 0 AND ${LedgerDb.C_BUSINESS_DAY} >= ?",
                arrayOf(now.toString(), todayKey)
            )
            // 예전에 dirty=1 로 남아 있던 옛날 기록은 정리한다 (오늘 것만 올린다)
            db.execSQL(
                "UPDATE $table SET ${LedgerDb.C_DIRTY} = 0 " +
                    "WHERE ${LedgerDb.C_DIRTY} = 1 AND ${LedgerDb.C_BUSINESS_DAY} < ?",
                arrayOf(todayKey)
            )
            db.execSQL(
                "UPDATE $table SET ${LedgerDb.C_ORIGIN} = ? WHERE ${LedgerDb.C_ORIGIN} = ''",
                arrayOf(origin)
            )
        }
        db.execSQL(
            "UPDATE ${LedgerDb.T_OFF_DAYS} SET ${LedgerDb.C_DIRTY} = 1, ${LedgerDb.C_UPDATED_AT} = ? " +
                "WHERE ${LedgerDb.C_DIRTY} = 0 AND ${LedgerDb.C_BUSINESS_DAY} >= ?",
            arrayOf(now.toString(), todayKey)
        )
        db.execSQL(
            "UPDATE ${LedgerDb.T_OFF_DAYS} SET ${LedgerDb.C_DIRTY} = 0 " +
                "WHERE ${LedgerDb.C_DIRTY} = 1 AND ${LedgerDb.C_BUSINESS_DAY} < ?",
            arrayOf(todayKey)
        )
    }

    /**
     * v1.1.28 — v1.1.27 이 5년치 기록 전체를 dirty=1 로 만들어 둔 것을 한 번만 정리한다.
     * `dayKey` 보다 옛날 영업일의 dirty 줄을 dirty=0 으로 되돌려 다시 올리지 않게 한다.
     * @return 정리한 줄 수 (운행 + 지출 + 휴무일)
     */
    fun clearDirtyBefore(dayKey: String): Int {
        var cleared = 0
        val clean = ContentValues().apply { put(LedgerDb.C_DIRTY, 0) }
        for (table in listOf(LedgerDb.T_RIDES, LedgerDb.T_EXPENSES, LedgerDb.T_OFF_DAYS)) {
            cleared += db.update(
                table, clean,
                "${LedgerDb.C_DIRTY} = 1 AND ${LedgerDb.C_BUSINESS_DAY} < ?",
                arrayOf(dayKey)
            )
        }
        return cleared
    }

    /** 아직 일지로 올리지 못한(dirty=1) 줄 수 — 운행 + 지출 + 휴무일 + tombstone */
    fun pendingCount(): Int {
        var total = 0
        for (table in listOf(LedgerDb.T_RIDES, LedgerDb.T_EXPENSES, LedgerDb.T_OFF_DAYS, LedgerDb.T_TOMBSTONES)) {
            db.rawQuery("SELECT COUNT(*) FROM $table WHERE ${LedgerDb.C_DIRTY} = 1", null).use { c ->
                if (c.moveToFirst()) total += c.getInt(0)
            }
        }
        return total
    }

    fun rideSyncRowBySyncId(syncId: String): RideSyncRow? =
        db.query(LedgerDb.T_RIDES, null, "${LedgerDb.C_SYNC_ID} = ?", arrayOf(syncId), null, null, null).use { c ->
            if (c.moveToFirst()) RideSyncRow(
                ride = c.toRide(),
                syncId = syncId,
                origin = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_ORIGIN)).orEmpty(),
                updatedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_UPDATED_AT)),
                dirty = c.getInt(c.getColumnIndexOrThrow(LedgerDb.C_DIRTY)) == 1
            ) else null
        }

    fun expenseSyncRowBySyncId(syncId: String): ExpenseSyncRow? =
        db.query(LedgerDb.T_EXPENSES, null, "${LedgerDb.C_SYNC_ID} = ?", arrayOf(syncId), null, null, null).use { c ->
            if (c.moveToFirst()) ExpenseSyncRow(
                expense = c.toExpense(),
                syncId = syncId,
                origin = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_ORIGIN)).orEmpty(),
                updatedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_UPDATED_AT)),
                dirty = c.getInt(c.getColumnIndexOrThrow(LedgerDb.C_DIRTY)) == 1
            ) else null
        }

    /** 최근 운행 + sync 메타 — 교차 기기 중복(두 폰이 같은 콜을 동시에 잡은 것)을 걸러낼 때 쓴다 */
    fun recentRideSyncRows(sinceTimeMs: Long): List<RideSyncRow> =
        db.query(
            LedgerDb.T_RIDES, null, "${LedgerDb.C_TIME} >= ?", arrayOf(sinceTimeMs.toString()),
            null, null, "${LedgerDb.C_TIME} ASC, ${LedgerDb.C_ID} ASC"
        ).use { c ->
            val out = ArrayList<RideSyncRow>(c.count)
            while (c.moveToNext()) {
                out.add(
                    RideSyncRow(
                        ride = c.toRide(),
                        syncId = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_SYNC_ID)).orEmpty(),
                        origin = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_ORIGIN)).orEmpty(),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_UPDATED_AT)),
                        dirty = c.getInt(c.getColumnIndexOrThrow(LedgerDb.C_DIRTY)) == 1
                    )
                )
            }
            out
        }

    /**
     * 다른 폰이 올린 기록 한 건을 이 폰 장부에 반영한다 (v1.1.26).
     * 마지막에 쓴 쪽이 이긴다(updated_at) — 이 폰이 더 새로 고쳤으면(dirty 이고 updated_at 이 더 큼) 그대로 둔다.
     * 이 폰에서 지운 tombstone 이 더 새롭거나 같으면 되살리지 않는다.
     */
    fun applyRemoteRide(syncId: String, origin: String, updatedAt: Long, ride: Ride): ApplyResult {
        if (syncId.isBlank() || updatedAt <= 0) return ApplyResult.INVALID
        val tomb = tombstoneFor(syncId)
        if (tomb != null && tomb.deletedAt >= updatedAt) return ApplyResult.SKIPPED_TOMBSTONE
        val existing = rideSyncRowBySyncId(syncId)
        if (existing == null) {
            val values = rideValues(ride).apply {
                put(LedgerDb.C_SYNC_ID, syncId)
                put(LedgerDb.C_UPDATED_AT, updatedAt)
                put(LedgerDb.C_DIRTY, 0)
                put(LedgerDb.C_ORIGIN, origin)
            }
            db.insert(LedgerDb.T_RIDES, null, values)
            if (tomb != null) db.delete(LedgerDb.T_TOMBSTONES, "${LedgerDb.C_SYNC_ID} = ?", arrayOf(syncId))
            return ApplyResult.APPLIED
        }
        if (!LedgerSync.shouldApplyRemote(existing.updatedAt, existing.dirty, updatedAt, tomb?.deletedAt)) {
            return ApplyResult.SKIPPED_OLDER
        }
        val sameContent = existing.ride.copy(id = 0L) == ride.copy(id = 0L)
        if (sameContent && existing.updatedAt == updatedAt && !existing.dirty && existing.origin == origin) {
            return ApplyResult.SAME
        }
        val values = if (sameContent) ContentValues() else rideValues(ride)
        values.put(LedgerDb.C_SYNC_ID, syncId)
        values.put(LedgerDb.C_UPDATED_AT, updatedAt)
        values.put(LedgerDb.C_DIRTY, 0)
        values.put(LedgerDb.C_ORIGIN, origin)
        db.update(LedgerDb.T_RIDES, values, "id = ?", arrayOf(existing.ride.id.toString()))
        return if (sameContent) ApplyResult.SAME else ApplyResult.APPLIED
    }

    fun applyRemoteExpense(syncId: String, origin: String, updatedAt: Long, expense: Expense): ApplyResult {
        if (syncId.isBlank() || updatedAt <= 0) return ApplyResult.INVALID
        val tomb = tombstoneFor(syncId)
        if (tomb != null && tomb.deletedAt >= updatedAt) return ApplyResult.SKIPPED_TOMBSTONE
        val existing = expenseSyncRowBySyncId(syncId)
        fun expenseValues(e: Expense) = ContentValues().apply {
            put(LedgerDb.C_BUSINESS_DAY, BizTime.dayKey(e.businessDay))
            put(LedgerDb.C_TIME, e.timeMillis)
            put(LedgerDb.C_CATEGORY, e.category)
            put(LedgerDb.C_AMOUNT, e.amount)
            put(LedgerDb.C_MEMO, e.memo)
            put(LedgerDb.C_CREATED, if (e.createdAt == 0L) updatedAt else e.createdAt)
        }
        if (existing == null) {
            val values = expenseValues(expense).apply {
                put(LedgerDb.C_SYNC_ID, syncId)
                put(LedgerDb.C_UPDATED_AT, updatedAt)
                put(LedgerDb.C_DIRTY, 0)
                put(LedgerDb.C_ORIGIN, origin)
            }
            db.insert(LedgerDb.T_EXPENSES, null, values)
            if (tomb != null) db.delete(LedgerDb.T_TOMBSTONES, "${LedgerDb.C_SYNC_ID} = ?", arrayOf(syncId))
            return ApplyResult.APPLIED
        }
        if (!LedgerSync.shouldApplyRemote(existing.updatedAt, existing.dirty, updatedAt, tomb?.deletedAt)) {
            return ApplyResult.SKIPPED_OLDER
        }
        val sameContent = existing.expense.copy(id = 0L) == expense.copy(id = 0L)
        if (sameContent && existing.updatedAt == updatedAt && !existing.dirty && existing.origin == origin) {
            return ApplyResult.SAME
        }
        val values = if (sameContent) ContentValues() else expenseValues(expense)
        values.put(LedgerDb.C_SYNC_ID, syncId)
        values.put(LedgerDb.C_UPDATED_AT, updatedAt)
        values.put(LedgerDb.C_DIRTY, 0)
        values.put(LedgerDb.C_ORIGIN, origin)
        db.update(LedgerDb.T_EXPENSES, values, "id = ?", arrayOf(existing.expense.id.toString()))
        return if (sameContent) ApplyResult.SAME else ApplyResult.APPLIED
    }

    private fun offDayRow(dayKey: String): Triple<Long, Long, Boolean>? =
        db.rawQuery(
            "SELECT ${LedgerDb.C_CREATED}, ${LedgerDb.C_UPDATED_AT}, ${LedgerDb.C_DIRTY} " +
                "FROM ${LedgerDb.T_OFF_DAYS} WHERE ${LedgerDb.C_BUSINESS_DAY} = ?",
            arrayOf(dayKey)
        ).use { c ->
            if (c.moveToFirst()) Triple(c.getLong(0), c.getLong(1), c.getInt(2) == 1) else null
        }

    /** 다른 폰의 휴무일 표시를 이 폰 달력에 반영한다 (v1.1.26) */
    fun applyRemoteOffDay(day: LocalDate, createdAt: Long, updatedAt: Long): ApplyResult {
        if (updatedAt <= 0) return ApplyResult.INVALID
        val dayKey = BizTime.dayKey(day)
        val syncId = LedgerSync.offDaySyncId(dayKey)
        val tomb = tombstoneFor(syncId)
        if (tomb != null && tomb.deletedAt >= updatedAt) return ApplyResult.SKIPPED_TOMBSTONE
        val existing = offDayRow(dayKey)
        if (existing != null) {
            val (_, localUpdatedAt, dirty) = existing
            if (!LedgerSync.shouldApplyRemote(localUpdatedAt, dirty, updatedAt, tomb?.deletedAt)) {
                return ApplyResult.SKIPPED_OLDER
            }
            if (!dirty && localUpdatedAt == updatedAt) return ApplyResult.SAME
            val v = ContentValues().apply {
                put(LedgerDb.C_UPDATED_AT, updatedAt)
                put(LedgerDb.C_DIRTY, 0)
            }
            db.update(LedgerDb.T_OFF_DAYS, v, "${LedgerDb.C_BUSINESS_DAY} = ?", arrayOf(dayKey))
            return ApplyResult.SAME
        }
        val values = ContentValues().apply {
            put(LedgerDb.C_BUSINESS_DAY, dayKey)
            put(LedgerDb.C_CREATED, if (createdAt > 0) createdAt else updatedAt)
            put(LedgerDb.C_UPDATED_AT, updatedAt)
            put(LedgerDb.C_DIRTY, 0)
        }
        db.insertWithOnConflict(LedgerDb.T_OFF_DAYS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        if (tomb != null) db.delete(LedgerDb.T_TOMBSTONES, "${LedgerDb.C_SYNC_ID} = ?", arrayOf(syncId))
        return ApplyResult.APPLIED
    }

    /** 다른 폰에서 지운 기록을 이 폰에서도 지운다 (v1.1.26) */
    fun applyRemoteTombstone(syncId: String, kind: String, deletedAt: Long): ApplyResult {
        if (syncId.isBlank() || deletedAt <= 0) return ApplyResult.INVALID
        val localTomb = tombstoneFor(syncId)
        if (localTomb != null && localTomb.deletedAt > deletedAt && localTomb.dirty) return ApplyResult.SKIPPED_OLDER
        return when (kind) {
            LedgerSync.KIND_RIDE -> {
                val row = rideSyncRowBySyncId(syncId)
                if (row != null && row.dirty && row.updatedAt > deletedAt) return ApplyResult.SKIPPED_OLDER
                if (row != null) db.delete(LedgerDb.T_RIDES, "id = ?", arrayOf(row.ride.id.toString()))
                recordTombstone(syncId, kind, deletedAt, dirty = false)
                if (row != null) ApplyResult.APPLIED else ApplyResult.SAME
            }
            LedgerSync.KIND_EXPENSE -> {
                val row = expenseSyncRowBySyncId(syncId)
                if (row != null && row.dirty && row.updatedAt > deletedAt) return ApplyResult.SKIPPED_OLDER
                if (row != null) db.delete(LedgerDb.T_EXPENSES, "id = ?", arrayOf(row.expense.id.toString()))
                recordTombstone(syncId, kind, deletedAt, dirty = false)
                if (row != null) ApplyResult.APPLIED else ApplyResult.SAME
            }
            LedgerSync.KIND_OFF_DAY -> {
                val dayKey = LedgerSync.offDayOfSyncId(syncId) ?: return ApplyResult.INVALID
                val existing = offDayRow(dayKey)
                if (existing != null && existing.third && existing.second > deletedAt) return ApplyResult.SKIPPED_OLDER
                if (existing != null) db.delete(LedgerDb.T_OFF_DAYS, "${LedgerDb.C_BUSINESS_DAY} = ?", arrayOf(dayKey))
                recordTombstone(syncId, kind, deletedAt, dirty = false)
                if (existing != null) ApplyResult.APPLIED else ApplyResult.SAME
            }
            else -> ApplyResult.INVALID
        }
    }

    /**
     * 교차 기기 중복의 진 쪽 한 건을 지운다 (v1.1.26) — tombstone(deleted_at)으로 다른 폰에도 알려
     * 두 폰 모두 같은 결론(이긴 기록만 남김)에 수렴한다. 진 줄을 가리키던 떴던 콜은 이긴 기록으로 이어 준다.
     */
    fun dropDuplicateRide(loserSyncId: String, loserId: Long, tombstoneAt: Long, winnerId: Long) {
        if (loserSyncId.isBlank()) return
        db.delete(LedgerDb.T_RIDES, "id = ?", arrayOf(loserId.toString()))
        recordTombstone(loserSyncId, LedgerSync.KIND_RIDE, tombstoneAt, dirty = true)
        if (winnerId > 0L && winnerId != loserId) {
            val v = ContentValues().apply { put(LedgerDb.C_RIDE_ID, winnerId) }
            db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_RIDE_ID} = ?", arrayOf(loserId.toString()))
        }
        notifyLocalChange()
    }

    /** 오래된 tombstone(이미 올린 것) 정리 — 테이블이 끝없이 커지지 않게 */
    fun purgeSyncedTombstones(before: Long) {
        db.delete(
            LedgerDb.T_TOMBSTONES,
            "${LedgerDb.C_DIRTY} = 0 AND ${LedgerDb.C_DELETED_AT} < ?",
            arrayOf(before.toString())
        )
    }

    // -------------------------------------------------------------- off days

    /** 그 날을 휴무로 표시했는지 */
    fun isOffDay(day: LocalDate): Boolean =
        db.rawQuery(
            "SELECT 1 FROM ${LedgerDb.T_OFF_DAYS} WHERE ${LedgerDb.C_BUSINESS_DAY} = ? LIMIT 1",
            arrayOf(BizTime.dayKey(day))
        ).use { it.moveToFirst() }

    /**
     * 휴무 표시를 켜거나 끈다 — 끄면 그 줄을 지운다.
     * v1.1.26 — 묶여 있으면 다른 폰의 달력에도 반영되도록 updated_at·dirty 를 남기고,
     * 끌 때는 tombstone(off_yyyy-MM-dd)을 남긴다.
     */
    fun setOffDay(day: LocalDate, isOff: Boolean) {
        val dayKey = BizTime.dayKey(day)
        val now = System.currentTimeMillis()
        if (isOff) {
            val v = ContentValues().apply {
                put(LedgerDb.C_UPDATED_AT, now)
                put(LedgerDb.C_DIRTY, 1)
            }
            val updated = db.update(LedgerDb.T_OFF_DAYS, v, "${LedgerDb.C_BUSINESS_DAY} = ?", arrayOf(dayKey))
            if (updated == 0) {
                val values = ContentValues().apply {
                    put(LedgerDb.C_BUSINESS_DAY, dayKey)
                    put(LedgerDb.C_CREATED, now)
                    put(LedgerDb.C_UPDATED_AT, now)
                    put(LedgerDb.C_DIRTY, 1)
                }
                db.insertWithOnConflict(LedgerDb.T_OFF_DAYS, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
        } else {
            db.delete(
                LedgerDb.T_OFF_DAYS, "${LedgerDb.C_BUSINESS_DAY} = ?", arrayOf(dayKey)
            )
            recordTombstone(LedgerSync.offDaySyncId(dayKey), LedgerSync.KIND_OFF_DAY, now)
        }
        notifyLocalChange()
    }

    /** 켜져 있으면 끄고, 꺼져 있으면 켜다. 바뀐 뒤 상태(휴무 = true)를 돌려준다. */
    fun toggleOffDay(day: LocalDate): Boolean {
        val next = !isOffDay(day)
        setOffDay(day, next)
        return next
    }

    fun offDaysBetween(fromDay: LocalDate, toDay: LocalDate): Set<LocalDate> {
        val out = LinkedHashSet<LocalDate>()
        db.query(
            LedgerDb.T_OFF_DAYS, arrayOf(LedgerDb.C_BUSINESS_DAY),
            "${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ?",
            arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay)),
            null, null, "${LedgerDb.C_BUSINESS_DAY} ASC"
        ).use { c ->
            while (c.moveToNext()) {
                BizTime.parseDay(c.getString(0))?.let { out.add(it) }
            }
        }
        return out
    }

    fun allOffDays(): List<LocalDate> =
        db.query(
            LedgerDb.T_OFF_DAYS, arrayOf(LedgerDb.C_BUSINESS_DAY),
            null, null, null, null, "${LedgerDb.C_BUSINESS_DAY} ASC"
        ).use { c ->
            val out = ArrayList<LocalDate>(c.count)
            while (c.moveToNext()) BizTime.parseDay(c.getString(0))?.let { out.add(it) }
            out
        }

    /** 백업 복원·타 앱 가져오기처럼 한꺼번에 넣을 때 — 이미 있는 날짜는 건건이 건너뛰다 */
    fun insertOffDaysBulk(days: Collection<LocalDate>): Int {
        if (days.isEmpty()) return 0
        val sql = "INSERT OR IGNORE INTO ${LedgerDb.T_OFF_DAYS} " +
            "(${LedgerDb.C_BUSINESS_DAY}, ${LedgerDb.C_CREATED}, ${LedgerDb.C_UPDATED_AT}, ${LedgerDb.C_DIRTY}) VALUES (?, ?, ?, 1)"
        val database = db
        val now = System.currentTimeMillis()
        var count = 0
        database.beginTransaction()
        try {
            database.compileStatement(sql).use { st ->
                days.distinct().forEach { day ->
                    st.clearBindings()
                    st.bindString(1, BizTime.dayKey(day))
                    st.bindLong(2, now)
                    st.bindLong(3, now + 1_000L + count)
                    count += st.executeInsert().let { if (it == -1L) 0 else 1 }
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        if (count > 0) notifyLocalChange()
        return count
    }

    fun clearOffDays() {
        val now = System.currentTimeMillis()
        tombstoneAll(LedgerDb.T_OFF_DAYS, LedgerSync.KIND_OFF_DAY, now)
        db.delete(LedgerDb.T_OFF_DAYS, null, null)
        notifyLocalChange()
    }

    // ---------------------------------------------------------------- spots

    fun saveSpot(spot: MySpot): Long {
        val values = ContentValues().apply {
            put("name", spot.name)
            if (spot.lat != null) put(LedgerDb.C_LAT, spot.lat) else putNull(LedgerDb.C_LAT)
            if (spot.lng != null) put(LedgerDb.C_LNG, spot.lng) else putNull(LedgerDb.C_LNG)
            put(LedgerDb.C_PEAK, spot.peak)
            put(LedgerDb.C_MEMO, spot.memo)
            put(LedgerDb.C_SERVICE, spot.service.id)
            put(LedgerDb.C_AREA, spot.area)
            put(LedgerDb.C_CREATED, if (spot.createdAt == 0L) System.currentTimeMillis() else spot.createdAt)
        }
        return if (spot.id == 0L) {
            db.insert(LedgerDb.T_SPOTS, null, values)
        } else {
            db.update(LedgerDb.T_SPOTS, values, "id = ?", arrayOf(spot.id.toString()))
            spot.id
        }
    }

    fun deleteSpot(id: Long) {
        db.delete(LedgerDb.T_SPOTS, "id = ?", arrayOf(id.toString()))
    }

    fun allSpots(): List<MySpot> =
        db.query(LedgerDb.T_SPOTS, null, null, null, null, null, "name ASC").use { c ->
            val out = ArrayList<MySpot>(c.count)
            while (c.moveToNext()) {
                out.add(
                    MySpot(
                        id = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_ID)),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        lat = if (c.isNull(c.getColumnIndexOrThrow(LedgerDb.C_LAT))) null
                        else c.getDouble(c.getColumnIndexOrThrow(LedgerDb.C_LAT)),
                        lng = if (c.isNull(c.getColumnIndexOrThrow(LedgerDb.C_LNG))) null
                        else c.getDouble(c.getColumnIndexOrThrow(LedgerDb.C_LNG)),
                        peak = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_PEAK)),
                        memo = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_MEMO)),
                        createdAt = c.getLong(c.getColumnIndexOrThrow(LedgerDb.C_CREATED)),
                        service = ServiceType.from(c.getString(c.getColumnIndexOrThrow(LedgerDb.C_SERVICE))),
                        area = c.getString(c.getColumnIndexOrThrow(LedgerDb.C_AREA))
                    )
                )
            }
            out
        }

    /** 기록에 남은 콜밭 태그를 콜 수·순수익 순으로 집계 */
    fun spotStats(fromDay: LocalDate, toDay: LocalDate, limit: Int = 10): List<SpotStat> {
        val sql = """
            SELECT TRIM(${LedgerDb.C_SPOT}) AS spot,
                   COUNT(*) AS rides,
                   SUM(${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP} - ${LedgerDb.C_FEE_AMOUNT} - ${LedgerDb.C_INSURANCE}) AS net,
                   SUM(${LedgerDb.C_GROSS} + ${LedgerDb.C_TIP}) AS fares
            FROM ${LedgerDb.T_RIDES}
            WHERE ${LedgerDb.C_BUSINESS_DAY} BETWEEN ? AND ? AND TRIM(${LedgerDb.C_SPOT}) != ''
            GROUP BY TRIM(${LedgerDb.C_SPOT})
            ORDER BY net DESC, rides DESC
            LIMIT ?
        """.trimIndent()
        return db.rawQuery(
            sql,
            arrayOf(BizTime.dayKey(fromDay), BizTime.dayKey(toDay), limit.toString())
        ).use { c ->
            val out = ArrayList<SpotStat>()
            while (c.moveToNext()) {
                out.add(SpotStat(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3)))
            }
            out
        }
    }

    /** 최근 기록에 쓴 콜밭 태그 (입력 화면 추천 칩) */
    fun recentSpotTags(limit: Int = 8): List<String> {
        val sql = """
            SELECT TRIM(${LedgerDb.C_SPOT}) AS spot, COUNT(*) AS c, MAX(${LedgerDb.C_CREATED}) AS last_used
            FROM ${LedgerDb.T_RIDES}
            WHERE TRIM(${LedgerDb.C_SPOT}) != ''
            GROUP BY TRIM(${LedgerDb.C_SPOT})
            ORDER BY last_used DESC
            LIMIT ?
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            val out = ArrayList<String>()
            while (c.moveToNext()) out.add(c.getString(0))
            out
        }
    }

    fun ridesForSpot(spot: String): List<Ride> =
        db.query(
            LedgerDb.T_RIDES, null, "TRIM(${LedgerDb.C_SPOT}) = ?",
            arrayOf(spot.trim()), null, null, "${LedgerDb.C_TIME} DESC"
        ).use { c -> c.mapRides() }

    // -------------------------------------------------------------- mapping

    private fun Cursor.mapRides(): List<Ride> {
        val out = ArrayList<Ride>(count)
        while (moveToNext()) out.add(toRide())
        return out
    }

    private fun Cursor.mapExpenses(): List<Expense> {
        val out = ArrayList<Expense>(count)
        while (moveToNext()) out.add(toExpense())
        return out
    }

    private fun Cursor.toRide(): Ride = Ride(
        id = getLong(getColumnIndexOrThrow(LedgerDb.C_ID)),
        businessDay = BizTime.parseDay(getString(getColumnIndexOrThrow(LedgerDb.C_BUSINESS_DAY)))
            ?: LocalDate.now(),
        timeMillis = getLong(getColumnIndexOrThrow(LedgerDb.C_TIME)),
        platformId = getString(getColumnIndexOrThrow(LedgerDb.C_PLATFORM)),
        service = ServiceType.from(getString(getColumnIndexOrThrow(LedgerDb.C_SERVICE))),
        payment = PaymentType.from(getString(getColumnIndexOrThrow(LedgerDb.C_PAYMENT))),
        gross = getInt(getColumnIndexOrThrow(LedgerDb.C_GROSS)),
        feePercent = getDouble(getColumnIndexOrThrow(LedgerDb.C_FEE_PERCENT)),
        feeAmount = getInt(getColumnIndexOrThrow(LedgerDb.C_FEE_AMOUNT)),
        tip = getInt(getColumnIndexOrThrow(LedgerDb.C_TIP)),
        insuranceAmount = getInt(getColumnIndexOrThrow(LedgerDb.C_INSURANCE)),
        fromPlace = getString(getColumnIndexOrThrow(LedgerDb.C_FROM)),
        viaPlace = getString(getColumnIndexOrThrow(LedgerDb.C_VIA)).orEmpty(),
        toPlace = getString(getColumnIndexOrThrow(LedgerDb.C_TO)),
        memo = getString(getColumnIndexOrThrow(LedgerDb.C_MEMO)),
        spot = getString(getColumnIndexOrThrow(LedgerDb.C_SPOT)),
        settled = getInt(getColumnIndexOrThrow(LedgerDb.C_SETTLED)) == 1,
        createdAt = getLong(getColumnIndexOrThrow(LedgerDb.C_CREATED)),
        // v1.1.1 — 운행 시간(분). v7 이하에서 올라온 기록은 0 으로 읽힌다
        durationMinutes = getInt(getColumnIndexOrThrow(LedgerDb.C_DURATION)),
        // 실제 GPS 좌표 — 없으면 NULL(0.0 이 아닌 null 로 읽어야 지도가 엉던 자리에 찍지 않는다)
        fromLat = getDoubleOrNull(LedgerDb.C_FROM_LAT),
        fromLng = getDoubleOrNull(LedgerDb.C_FROM_LNG),
        toLat = getDoubleOrNull(LedgerDb.C_TO_LAT),
        toLng = getDoubleOrNull(LedgerDb.C_TO_LNG)
    )

    private fun Cursor.getDoubleOrNull(column: String): Double? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getDouble(index)
    }

    private fun Cursor.toExpense(): Expense = Expense(
        id = getLong(getColumnIndexOrThrow(LedgerDb.C_ID)),
        businessDay = BizTime.parseDay(getString(getColumnIndexOrThrow(LedgerDb.C_BUSINESS_DAY)))
            ?: LocalDate.now(),
        timeMillis = getLong(getColumnIndexOrThrow(LedgerDb.C_TIME)),
        category = getString(getColumnIndexOrThrow(LedgerDb.C_CATEGORY)),
        amount = getInt(getColumnIndexOrThrow(LedgerDb.C_AMOUNT)),
        memo = getString(getColumnIndexOrThrow(LedgerDb.C_MEMO)),
        createdAt = getLong(getColumnIndexOrThrow(LedgerDb.C_CREATED))
    )
}

/** 일지로 아직 안 올라간 운행 한 줄 (v1.1.26) */
data class PendingRide(val syncId: String, val ride: Ride, val updatedAt: Long, val origin: String)

/** 일지로 아직 안 올라간 지출 한 줄 (v1.1.26) */
data class PendingExpense(val syncId: String, val expense: Expense, val updatedAt: Long, val origin: String)

/** 일지로 아직 안 올라간 휴무일 한 줄 (v1.1.26) */
data class PendingOffDay(val day: LocalDate, val createdAt: Long, val updatedAt: Long)

/** 지운 기록 표시 한 줄 (v1.1.26) */
data class Tombstone(
    val syncId: String,
    val kind: String,
    val deletedAt: Long,
    val dirty: Boolean = true
)

/** 이 폰 장부의 운행 한 줄 + 묶기 메타 (v1.1.26) */
data class RideSyncRow(
    val ride: Ride,
    val syncId: String,
    val origin: String,
    val updatedAt: Long,
    val dirty: Boolean
)

/** 이 폰 장부의 지출 한 줄 + 묶기 메타 (v1.1.26) */
data class ExpenseSyncRow(
    val expense: Expense,
    val syncId: String,
    val origin: String,
    val updatedAt: Long,
    val dirty: Boolean
)

/** 다른 폰의 기록을 이 폰 장부에 반영한 결과 (v1.1.26) */
enum class ApplyResult {
    /** 실제로 넣거나 고쳤다 */
    APPLIED,
    /** 내용이 이미 같다 */
    SAME,
    /** 이 폰 기록이 더 새로워 그대로 둔다 */
    SKIPPED_OLDER,
    /** 이 폰에서 지운 기록이라 되살리지 않는다 */
    SKIPPED_TOMBSTONE,
    /** 형식이 잘못됐다 */
    INVALID
}
