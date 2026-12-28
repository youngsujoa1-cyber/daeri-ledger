package com.youngsu.daeriledger.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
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

/** 떴던 콜 저장소 — 중복 방지·상태 올리기·자동 입력 표시·두 갈래 조회 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SeenCallStoreTest {

    private lateinit var context: Context
    private lateinit var store: SeenCallStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(LedgerDb.DB_NAME)
        store = SeenCallStore(context)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LedgerDb.DB_NAME)
    }

    private fun call(
        now: Long,
        from: String = "정자동",
        to: String = "역삼역",
        amount: Int = 45_000,
        status: CallStatus = CallStatus.DROPPED,
        program: String = "kakao"
    ) = SeenCall(
        capturedAt = now,
        programId = program,
        programLabel = Platforms.label(program),
        fromPlace = from,
        toPlace = to,
        amount = amount,
        status = status
    )

    @Test
    fun `넣은 콜을 그대로 읽는다`() {
        val id = store.insert(call(1_000L, status = CallStatus.COMPLETED))
        val saved = store.byId(id)!!
        assertEquals("정자동", saved.fromPlace)
        assertEquals("역삼역", saved.toPlace)
        assertEquals(45_000, saved.amount)
        assertEquals(CallStatus.COMPLETED, saved.status)
        assertEquals("카카오T", saved.programLabel)
        assertEquals(false, saved.autoEntered)
    }

    @Test
    fun `60초 안 같은 콜은 중복으로 찾는다`() {
        store.insert(call(1_000L))
        assertNotNull(store.findRecentDuplicate("kakao", "정자동", "역삼역", 45_000, 30_000L))
        assertNotNull(store.findRecentDuplicate("kakao", "정자동", "역삼역", 45_000, 60_500L))
        // 구간이 다르면 새 콜
        assertNull(store.findRecentDuplicate("kakao", "정자동", "수내역", 45_000, 30_000L))
    }

    @Test
    fun `1분 뒤 분할 앱이 같은 콜을 다시 읽어도 한 건으로 유지된다`() {
        // 사용자: `05:01` 에 뜬 `송도동 → 경기 수원 영통구 원천동 38,400원` 이 `05:02` 에 또 쌓였다
        val t1 = 1_000_000L
        store.insert(call(t1, from = "송도동", to = "경기 수원 영통구 원천동", amount = 38_400, program = "colmaner"))

        // 60초 창을 넘긴 1분 뒤, 같은 콜을 **다른 프로그램**(콜마너 두 번째 앱)이 다시 읽었다
        assertNotNull(
            store.findRecentDuplicate(
                "colmaner2", "송도동", "경기 수원 영통구 원천동", 38_400, t1 + 61_000L
            )
        )
        // 10분 뒤 같은 프로그램이 다시 읽어도 그대로 한 건
        assertNotNull(
            store.findRecentDuplicate(
                "colmaner", "송도동", "경기 수원 영통구 원천동", 38_400, t1 + 10 * 60_000L
            )
        )
        // 30분을 넘기면 새 콜
        assertNull(
            store.findRecentDuplicate(
                "colmaner", "송도동", "경기 수원 영통구 원천동", 38_400, t1 + 31 * 60_000L
            )
        )
        // 다른 프로그램에서 금액이 다르면 다른 콜
        assertNull(
            store.findRecentDuplicate(
                "colmaner2", "송도동", "경기 수원 영통구 원천동", 24_800, t1 + 61_000L
            )
        )
    }

    @Test
    fun `장부에 이미 넣은 콜은 30분 창에서 같은 구간을 묶지 않는다`() {
        val t1 = 1_000_000L
        val id = store.insert(call(t1, from = "송도동", to = "원천동", amount = 38_400))
        store.markAutoEntered(id, 9L)
        assertNull(store.findRecentDuplicate("colmaner", "송도동", "원천동", 38_400, t1 + 61_000L))
    }

    @Test
    fun `요금이 화면에 없던 콜은 금액을 따지지 않고 중복으로 본다`() {
        store.insert(call(1_000L, amount = 0))
        assertNotNull(store.findRecentDuplicate("kakao", "정자동", "역삼역", 0, 10_000L))
        assertNotNull(store.findRecentDuplicate("kakao", "정자동", "역삼역", 30_000, 10_000L))
    }

    @Test
    fun `상태만 올리고 자동 입력 표시를 남긴다`() {
        val id = store.insert(call(1_000L))
        store.updateStatus(id, CallStatus.COMPLETED, 50_000)
        val saved = store.byId(id)!!
        assertEquals(CallStatus.COMPLETED, saved.status)
        assertEquals(50_000, saved.amount)

        store.markAutoEntered(id, 77L)
        val marked = store.byId(id)!!
        assertTrue(marked.autoEntered)
        assertEquals(77L, marked.rideId)
        assertTrue(!marked.pending)
    }

    @Test
    fun `대기 목록에는 아직 장부에 넣지 않은 배차 콜만 들어간다`() {
        val pendingId = store.insert(call(1_000L, status = CallStatus.ASSIGNED))
        store.insert(call(2_000L, status = CallStatus.DROPPED, from = "A", to = "B"))
        val enteredId = store.insert(call(3_000L, status = CallStatus.COMPLETED, from = "C", to = "D"))
        store.markAutoEntered(enteredId, 5L)

        val pending = store.pending()
        assertEquals(1, pending.size)
        assertEquals(pendingId, pending.first().id)
        assertEquals(1, store.pendingCount())

        store.markDismissed(pendingId, true)
        assertEquals(0, store.pendingCount())
        assertEquals(3, store.count())
    }

    @Test
    fun `두 갈래 조회 - 잡은 콜과 떴던 콜`() {
        store.insert(call(1_000L, status = CallStatus.ASSIGNED))
        store.insert(call(2_000L, status = CallStatus.COMPLETED, from = "A", to = "B"))
        store.insert(call(3_000L, status = CallStatus.DROPPED, from = "C", to = "D"))
        assertEquals(2, store.search("", 0L, SeenCallStore.Kind.DRIVEN).size)
        assertEquals(1, store.search("", 0L, SeenCallStore.Kind.DROPPED).size)
        assertEquals(3, store.search("", 0L, SeenCallStore.Kind.ALL).size)
    }

    @Test
    fun `기간과 검색어로 거른다`() {
        store.insert(call(1_000L))
        store.insert(call(100_000L, from = "수내역", to = "판교역"))
        assertEquals(1, store.search("수내", 0L).size)
        assertEquals(1, store.search("", 50_000L).size)
        assertEquals(2, store.search("", 0L).size)
    }

    @Test
    fun `전체 비우기`() {
        store.insert(call(1_000L))
        store.insert(call(2_000L))
        store.clear()
        assertEquals(0, store.count())
    }

    @Test
    fun `v1_0_46 - 떴던 콜 100개·잡은 콜 10개만 남기고 오래된 것부터 지운다`() {
        // 사용자: `"그리고떳던콜 한25개정도돼면 순착적으로지우면서입력해줘 잡은콜은 10개정도"`
        //        (v1.1.19 에서 떴던 콜 상한을 100건으로 늘렸다 — 오더 목록 콜까지 남기기로 했다)
        repeat(SeenCallStore.MAX_DROPPED_ROWS + 7) { index ->
            store.insert(call(1_000L + index, from = padded("뜬", index), to = "도착$index", status = CallStatus.DROPPED))
        }
        repeat(SeenCallStore.MAX_DRIVEN_ROWS + 5) { index ->
            store.insert(
                call(500_000L + index, from = padded("잡은", index), to = "도착$index", status = CallStatus.ASSIGNED)
            )
        }
        assertEquals("떴던 콜은 100건까지", SeenCallStore.MAX_DROPPED_ROWS, store.search("", 0L, SeenCallStore.Kind.DROPPED).size)
        assertEquals("잡은 콜은 10건만", SeenCallStore.MAX_DRIVEN_ROWS, store.search("", 0L, SeenCallStore.Kind.DRIVEN).size)
        // 가장 오래된 떴던 콜·잡은 콜은 사라지고 최근 것은 남는다
        assertNull(store.search(padded("뜬", 0), 0L).firstOrNull())
        assertNull(store.search(padded("잡은", 0), 0L).firstOrNull())
        assertNotNull(store.search(padded("뜬", SeenCallStore.MAX_DROPPED_ROWS + 6), 0L).firstOrNull())
        assertNotNull(store.search(padded("잡은", SeenCallStore.MAX_DRIVEN_ROWS + 4), 0L).firstOrNull())
    }

    @Test
    fun `v1_1_19 - 떴던 콜은 100건까지 보관하고 목록에 보여 준다`() {
        // 사용자: `"떳던콜보관도 40개정도가자"`(2026-12-09) → `"다른 어플들이 그래서"`·`"좋아보여서"`(2026-12-15)
        // 오더 목록 콜까지 다 남기면 40건은 목록 한두 번에 차서 진짜 놓친 콜이 밀려난다
        assertEquals("떴던 콜 상한은 100건", 100, SeenCallStore.MAX_DROPPED_ROWS)

        repeat(107) { index ->
            store.insert(call(1_000L + index, from = padded("뜬", index), to = "도착$index", status = CallStatus.DROPPED))
        }

        val dropped = store.search("", 0L, SeenCallStore.Kind.DROPPED)
        assertEquals("100건까지 남는다", 100, dropped.size)
        assertEquals("보관 줄 수도 100", 100, store.count())
        // 최신 100건만 — 가장 오래된 7건은 지워지고, 8번째부터 남는다
        assertNull("뜬000 은 지워져야 해요", store.search(padded("뜬", 0), 0L).firstOrNull())
        assertNull("뜬006 은 지워져야 해요", store.search(padded("뜬", 6), 0L).firstOrNull())
        assertNotNull("뜬007 은 남아야 해요", store.search(padded("뜬", 7), 0L).firstOrNull())
        assertNotNull("가장 최근 콜", store.search(padded("뜬", 106), 0L).firstOrNull())
        // 목록은 최신 순 — 100번째 줄은 뜬007
        assertEquals(padded("뜬", 7), dropped.last().fromPlace)
    }

    /** 이름이 서로를 담지 않게 세 자리로 맞춘다 — `뜬6` 이 `뜬69` 를 찾아 버리지 않게 */
    private fun padded(prefix: String, index: Int): String =
        prefix + index.toString().padStart(3, '0')

    @Test
    fun `v1_0_46 - 떴던 콜이 배차로 올라가면 잡은 콜 칸 상한을 지킨다`() {
        // 떴던 콜로 들어온 줄이 배차로 올라가면 잡은 콜 칸으로 자리를 옮긴다 — updateStatus 에서도 상한을 지킨다
        val ids = (0 until SeenCallStore.MAX_DRIVEN_ROWS + 3).map { index ->
            store.insert(call(1_000L + index, from = "콜$index", to = "도착$index"))
        }
        ids.forEach { id -> store.updateStatus(id, CallStatus.ASSIGNED) }
        assertEquals(SeenCallStore.MAX_DRIVEN_ROWS, store.search("", 0L, SeenCallStore.Kind.DRIVEN).size)
        assertNull("가장 오래된 콜은 지워져야 해요", store.byId(ids.first()))
        assertNotNull(store.byId(ids.last()))
    }

    @Test
    fun `v1_0_46 - 자동 등록된 배차 콜은 61초 뒤 다시 읽어도 한 건이다`() {
        // 사용자: `"자동 등록을 켜 놓으면 같은 콜이 1분 뒤에 두 번 등록된다"`
        val t = 1_000_000L
        val id = store.insert(call(t, from = "상일동", to = "고덕자이아파트", amount = 39_200, status = CallStatus.ASSIGNED))
        store.markAutoEntered(id, 5L)

        // 61초 뒤 같은 배차 화면을 다시 읽었다 — 장부에 이미 넣은 콜이어도 같은 콜이다
        val again = store.findRecentDuplicate(
            "kakao", "상일동", "고덕자이아파트", 39_200, t + 61_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜인데 새 줄이 생겼어요", again)
        assertEquals(id, again!!.id)
        // 주소 글자만 달라도 같은 곳이면 같은 콜
        assertNotNull(
            store.findRecentDuplicate(
                "kakao", "경기 하남시 상일동 123", "고덕자이아파트", 39_200, t + 5 * 60_000L,
                newStatus = CallStatus.COMPLETED
            )
        )
        // 24시간을 넘기면 실제로 같은 구간을 또 운행한 것이다 — 새 콜 (v1.0.47 60분 → v1.0.51 24시간)
        assertNull(
            store.findRecentDuplicate(
                "kakao", "상일동", "고덕자이아파트", 39_200,
                t + 24 * 60 * 60_000L + 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
        // 요금만 다르면 같은 콜이다 — 법인콜처럼 요금이 나중에 바뀐다 (v1.0.51 · 새 줄을 만들지 않는다)
        val fareChanged = store.findRecentDuplicate(
            "kakao", "상일동", "고덕자이아파트", 44_000, t + 61_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("요금만 바뀌었는데 새 줄이 생겼어요", fareChanged)
        assertEquals(id, fareChanged!!.id)
    }

    @Test
    fun `v1_0_46 - 잡은 콜 상한을 넘겨 지워도 운행 기록은 그대로다`() {
        val repo = LedgerRepository(context)
        store.insert(call(1_000L, status = CallStatus.COMPLETED, from = "첫콜", to = "첫도착"))
        val ride = repo.insertRideReturning(
            Ride(
                businessDay = LocalDate.of(2026, 12, 2), timeMillis = 1_000L, platformId = "kakao",
                service = ServiceType.DAERI, payment = PaymentType.CASH, gross = 56_250,
                feePercent = 20.0, feeAmount = 11_250, tip = 0, insuranceAmount = 0,
                fromPlace = "정자동", toPlace = "역삼역"
            )
        )
        repeat(SeenCallStore.MAX_DRIVEN_ROWS + 3) { index ->
            store.insert(call(2_000L + index, status = CallStatus.COMPLETED, from = "콜$index", to = "도착$index"))
        }
        assertTrue(ride.id > 0L)
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `영업일 기준 오늘 잡힌 콜 수`() {
        val now = System.currentTimeMillis()
        store.insert(call(now))
        assertEquals(1, store.countSinceBusinessDay(12, now))
        // 하루 전 콜은 오늘로 세지 않는다
        store.insert(call(now - 2L * 24 * 60 * 60 * 1000, from = "옛날", to = "옛곳"))
        assertEquals(1, store.countSinceBusinessDay(12, now))
    }

    @Test
    fun `v1_0_48 - 오늘 콜 수는 떴던 콜과 잡은 콜을 따로 센다`() {
        // 실기기 제보(2026-12-03 01:59): 오늘 탭 카드가 `떴던 콜 35건` — 25 + 10 을 합친 수였다 (v1.0.71 부터 40 + 10)
        val now = System.currentTimeMillis()
        repeat(SeenCallStore.MAX_DROPPED_ROWS + 5) { index ->
            store.insert(call(now - 60_000L + index, from = "뜬$index", to = "도착$index"))
        }
        repeat(SeenCallStore.MAX_DRIVEN_ROWS + 3) { index ->
            store.insert(
                call(now + 60_000L + index, from = "잡은$index", to = "도착$index", status = CallStatus.ASSIGNED)
            )
        }
        assertEquals(
            "떴던 콜 칸은 상한 100건까지만",
            SeenCallStore.MAX_DROPPED_ROWS,
            store.countSinceBusinessDay(12, now, SeenCallStore.Kind.DROPPED)
        )
        assertEquals(
            "잡은 콜 칸은 상한 10건까지만",
            SeenCallStore.MAX_DRIVEN_ROWS,
            store.countSinceBusinessDay(12, now, SeenCallStore.Kind.DRIVEN)
        )
        // 합친 수를 카드에 쓰면 상한을 넘은 것처럼 보인다 — 이제 칸마다 따로 샌다
        assertEquals(
            SeenCallStore.MAX_DROPPED_ROWS + SeenCallStore.MAX_DRIVEN_ROWS,
            store.countSinceBusinessDay(12, now)
        )
    }

    @Test
    fun `v1_0_48 - 상한이 없던 때 쌓인 줄도 목록을 열 때 정리한다`() {
        // 예전 버전에서 올라온 기기처럼 상한을 넘게 들어 있는 상태를 만든다
        val db = LedgerDb(context).writableDatabase
        repeat(SeenCallStore.MAX_DROPPED_ROWS + 12) { index ->
            val values = ContentValues().apply {
                put(LedgerDb.C_CAPTURED_AT, 1_000L + index)
                put(LedgerDb.C_PROGRAM_ID, "colmaner")
                put(LedgerDb.C_PROGRAM_LABEL, "콜마너")
                put(LedgerDb.C_FROM, "옛$index")
                put(LedgerDb.C_TO, "도착$index")
                put(LedgerDb.C_AMOUNT, 45_000)
                put(LedgerDb.C_STATUS, CallStatus.DROPPED.id)
                put(LedgerDb.C_PACKAGE, "com.callmanerdriver")
                put(LedgerDb.C_AUTO_ENTERED, 0)
                put(LedgerDb.C_RIDE_ID, 0L)
                put(LedgerDb.C_DISMISSED, 0)
                put(LedgerDb.C_RAW, "")
            }
            db.insert(LedgerDb.T_SEEN_CALLS, null, values)
        }
        assertEquals(SeenCallStore.MAX_DROPPED_ROWS + 12, store.count())

        // 목록을 여는 순간(조회)에도 상한을 맞춘다
        val listed = store.search("", 0L, SeenCallStore.Kind.DROPPED)
        assertEquals(SeenCallStore.MAX_DROPPED_ROWS, listed.size)
        assertEquals(SeenCallStore.MAX_DROPPED_ROWS, store.count())
        // 가장 오래된 줄이 먼저 지워지고 최근 줄은 남는다
        assertNull(store.search("옛0", 0L).firstOrNull())
        assertNotNull(store.search("옛${SeenCallStore.MAX_DROPPED_ROWS + 11}", 0L).firstOrNull())
    }

    @Test
    fun `v1_0_40 - 주소 상세도만 다른 같은 콜은 3분 안에서 한 줄로 본다`() {
        // 실기기 01:13 — 같은 콜의 도착지가 `신현동` / `경기 광주시 신현동 504-13` 으로 다르게 읽혔다
        val t = 1_000_000L
        store.insert(call(t, from = "청담동", to = "신현동", amount = 35_200))

        val twin = store.findRecentDuplicate("kakao", "청담동", "경기 광주시 신현동 504-13", 35_200, t + 61_000L)
        assertNotNull("같은 콜인데 새 줄이 생겼어요", twin)
        assertEquals("신현동", twin!!.toPlace)

        // 3분을 넘기면 새 콜 — 같은 동에서 같은 요금의 다른 콜이 연달아 올 수 있다
        assertNull(store.findRecentDuplicate("kakao", "청담동", "경기 광주시 신현동 504-13", 35_200, t + 4 * 60_000L))
        // 요금이 다르면 새 콜
        assertNull(store.findRecentDuplicate("kakao", "청담동", "경기 광주시 신현동 504-13", 44_000, t + 61_000L))
        // 동이 다르면 새 콜
        assertNull(store.findRecentDuplicate("kakao", "청담동", "관악구 신림동 12-3", 35_200, t + 61_000L))
    }

    @Test
    fun `v1_0_41 - 말줄임으로 잘린 도착지도 같은 콜로 본다`() {
        // 실기기 02:07~02:10 — 도착지가 `경기 용인시 처인구 ...` 로 잘려 동을 못 찾던 콜
        val t = 1_000_000L
        val truncated = "경기 용인시 처인구 ..."
        store.insert(call(t, from = "분당동", to = truncated, amount = 35_500))

        // 30초 뒤 같은 화면이 다시 읽혔다 — 같은 글자
        assertNotNull(
            "같은 글자인데 새 줄이 생겼어요",
            store.findRecentDuplicate("kakao", "분당동", truncated, 35_500, t + 30_000L)
        )
        // 번지까지 나온 화면 — 글자는 달라도 같은 곳이다
        assertNotNull(
            store.findRecentDuplicate("kakao", "분당동", "경기 용인시 처인구 역북동 123", 35_500, t + 61_000L)
        )
        // 다른 구로 잘린 주소는 다른 콜
        assertNull(
            store.findRecentDuplicate("kakao", "분당동", "경기 용인시 수지구 ...", 35_500, t + 30_000L)
        )
        // 주소 글자가 다른 짝은 3분을 넘기면 새 콜 (같은 구간·같은 글자는 30분 창이 따로 잡는다)
        assertNull(
            store.findRecentDuplicate("kakao", "분당동", "경기 용인시 처인구 역북동 123", 35_500, t + 4 * 60_000L)
        )
    }

    // ============================================================ v1.0.51
    // 사용자: 중복 방지 창을 24시간으로 늘리되, 그 콜을 잡은 뒤에 다른 콜을 새로 잡았으면 이전 콜 차단을 풀어 달라

    @Test
    fun `v1_0_51 - 2시간 뒤 같은 콜을 다시 읽어도 24시간 창에서는 한 건으로 본다`() {
        val t = 1_000_000L
        val id = store.insert(call(t, from = "정자동", to = "역삼역", amount = 45_000, status = CallStatus.ASSIGNED))

        // (a) 120분 뒤 같은 콜을 다시 읽었다 — 24시간 창 안이므로 중복으로 막힌다
        val after2h = store.findRecentDuplicate(
            "kakao", "정자동", "역삼역", 45_000, t + 120 * 60_000L, newStatus = CallStatus.COMPLETED
        )
        assertNotNull("2시간 뒤 같은 콜인데 새 줄이 생겼어요", after2h)
        assertEquals(id, after2h!!.id)

        // 24시간을 넘기면 실제로 같은 구간을 또 운행한 것이다 — 새 콜
        assertNull(
            store.findRecentDuplicate(
                "kakao", "정자동", "역삼역", 45_000,
                t + 24 * 60 * 60_000L + 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_57 - 그 사이 다른 콜을 잡았어도 같은 콜은 계속 차단한다`() {
        // v1.0.51 은 다른 콜을 잡으면 이전 콜의 차단을 풀었는데, 그 바람에 콜 앱 화면을 번갈아 다시 열면
        // 이전 콜이 연쇄로 중복 입력됐다 (실기기 2026-12-04 21:51~22:52). 이제는 풀리지 않는다.
        val t = 1_000_000L
        val first = store.insert(call(t, from = "정자동", to = "역삼역", amount = 45_000, status = CallStatus.ASSIGNED))
        // 30분 뒤 도착지가 다른 콜을 새로 잡았다 — 앞 콜과는 다른 콜이다
        store.insert(
            call(t + 30 * 60_000L, from = "정자동", to = "수내역", amount = 38_000, status = CallStatus.ASSIGNED)
        )

        // 1시간 뒤 이전과 같은 조건의 콜이 다시 읽혔다 — 다른 콜을 잡았어도 같은 콜이라 차단된다
        val twin = store.findRecentDuplicate(
            "kakao", "정자동", "역삼역", 45_000, t + 60 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜인데 중복 차단이 풀렸어요", twin)
        assertEquals(first, twin!!.id)
    }

    @Test
    fun `v1_0_57 - 마장면오천리와 마장면은 같은 곳으로 본다`() {
        // 실기기 제보(2026-12-05 00:11~00:12): `마장면오천리 → 갈산동 30,000원` 뒤 1분 만에
        // `마장면 → 갈산동 30,000원` 이 다시 읽혔다 — 같은 콜이다
        val t = 1_000_000L
        val id = store.insert(
            call(t, from = "마장면오천리", to = "갈산동", amount = 30_000, status = CallStatus.DROPPED, program = "colmaner")
        )
        val twin = store.findRecentDuplicate(
            "colmaner", "마장면", "갈산동", 30_000, t + 60_000L, newStatus = CallStatus.DROPPED
        )
        assertNotNull("같은 콜인데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)
    }

    @Test
    fun `v1_0_57 - 오늘 연쇄 중복 네 건 중 뒤 두 건은 무시된다`() {
        // 실기기 2026-12-04 — 21:51 논현→동천동(50,000) → 22:40 고기동→마장면(73,250)
        // → 22:51 논현→동천동 재인식 → 22:52 고기동→마장면 재인식. 뒤 두 건은 이전 콜을 다시 읽은 것이다.
        val t = 1_622_000_000_000L
        fun at(minute: Int, hour: Int) = t + ((hour - 21) * 60 + (minute - 51)) * 60_000L

        val first = store.insert(
            call(at(51, 21), from = "논현동", to = "동천동", amount = 50_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        store.insert(
            call(at(40, 22), from = "고기동", to = "마장면", amount = 73_250, status = CallStatus.ASSIGNED, program = "tmap")
        )

        // 같은 콜이 다시 잡혔다 — 다른 콜을 잡은 뒤여도 그대로 차단된다
        val againA = store.findRecentDuplicate(
            "colmaner", "논현동", "동천동", 50_000, at(51, 22), newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("논현→동천동이 다시 들어와요", againA)
        assertEquals(first, againA!!.id)
        val againB = store.findRecentDuplicate(
            "tmap", "고기동", "마장면", 73_250, at(52, 22), newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("고기동→마장면이 다시 들어와요", againB)

        // 실제로 새 줄이 생긴 것은 처음 두 건뿐이다
        assertEquals(2, store.count())
    }

    @Test
    fun `v1_0_51 - 요금만 바뀐 같은 콜은 새 줄을 만들지 않는다`() {
        // 이미 요금이 있던 잡은 콜에서 요금만 달라졌다 — 새 줄도 새 금액도 만들지 않는다
        val t = 1_000_000L
        val id = store.insert(call(t, amount = 45_000, status = CallStatus.ASSIGNED))

        val twin = store.findRecentDuplicate(
            "kakao", "정자동", "역삼역", 52_000, t + 60 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("요금만 바뀌었는데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)
        assertEquals("저장된 요금은 처음 값 그대로", 45_000, twin.amount)
    }

    @Test
    fun `v1_0_51 - 법인콜 0원은 같은 구간의 요금이 읽히면 그 줄을 돌려준다`() {
        // 사용자: `"법인콜 같은 경우는 처음에는 0원이었다가 나중에 요금 바뀌거든. 글자도 일부 바뀔 텐데."`
        val t = 1_000_000L
        val id = store.insert(
            call(t, from = "성남시 분당구 정자동", to = "역삼역", amount = 0, status = CallStatus.ASSIGNED)
        )

        val twin = store.findRecentDuplicate(
            "kakao", "정자동", "역삼역 3번출구", 35_000, t + 60 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("주소 글자가 조금 달라도 같은 콜이어야 해요", twin)
        assertEquals(id, twin!!.id)
        assertEquals(0, twin.amount)

        // 그 사이 다른 콜을 새로 잡았으면 차단이 풀린다
        store.insert(
            call(t + 70 * 60_000L, from = "정자동", to = "수내역", amount = 38_000, status = CallStatus.ASSIGNED)
        )
        assertNull(
            store.findRecentDuplicate(
                "kakao", "정자동", "역삼역", 35_000, t + 80 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_51 - 같은 콜을 한 번 더 읽은 것으로는 차단이 풀리지 않는다`() {
        val t = 1_000_000L
        store.insert(call(t, status = CallStatus.DROPPED))
        // 배차 화면에서 같은 콜을 다시 읽어 생긴 줄 — 같은 콜이므로 `다른 콜` 이 아니다
        store.insert(call(t + 5 * 60_000L, status = CallStatus.ASSIGNED))

        val twin = store.findRecentDuplicate(
            "kakao", "정자동", "역삼역", 45_000, t + 120 * 60_000L, newStatus = CallStatus.COMPLETED
        )
        assertNotNull("같은 콜을 다시 읽은 것뿐인데 차단이 풀렸어요", twin)
    }

    // ============================================================ v1.0.58
    // 실기기 제보(2026-12-05) — 같은 날 `정자동 젤존빌딩 → 수내동` 뒤 `정자동 백궁빌딩 → 수내동`.
    // 동 단위가 같아 두 번째 콜이 자동 입력되지 않았고, 1시간 뒤 콜마너 조회 화면에서는 같은 콜이 또 들어갔다.

    @Test
    fun `v1_0_58 - 상세 주소가 다른 같은 동·같은 요금 콜은 2시간이 지나야 새 콜이다`() {
        val t = 1_622_000_000_000L
        val first = store.insert(
            call(t, from = "정자동 젤존빌딩", to = "수내동", amount = 15_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        // 2시간(120분) 안 — 출발지 표기가 살짝 달라도(같은 동·다른 건물) 한 건으로 본다 (v1.0.64)
        val near = store.findRecentDuplicate(
            "colmaner", "정자동 백궁빌딩", "수내동", 15_000, t + 30 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("2시간 안 같은 도착지·같은 금액인데 새 줄이 생겼어요", near)
        assertEquals(first, near!!.id)
        // 2시간이 지나면 상세 주소가 다른 콜은 새 콜이다
        assertNull(
            "2시간이 지났는데 상세 주소가 다른 콜을 중복으로 막았어요",
            store.findRecentDuplicate(
                "colmaner", "정자동 백궁빌딩", "수내동", 15_000, t + 121 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
        // 첫 콜을 다시 읽은 것은 그대로 중복이다
        val twin = store.findRecentDuplicate(
            "colmaner", "정자동 젤존빌딩", "수내동", 15_000, t + 121 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull(twin)
        assertEquals(first, twin!!.id)
    }

    @Test
    fun `v1_0_58 - 2시간 안 목록과 상세 전환은 동·면만 같아도 같은 콜이다`() {
        // 00:11 `마장면오천리 → 갈산동` 뒤 00:12 `마장면 → 갈산동` — 화면 전환일 뿐이다
        val t = 1_622_000_000_000L
        val id = store.insert(
            call(t, from = "마장면오천리", to = "갈산동", amount = 30_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        val twin = store.findRecentDuplicate(
            "colmaner", "마장면", "갈산동", 30_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜인데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)
        // 상세 주소가 달라도 20분 안이면 화면 전환으로 본다
        assertNotNull(
            store.findRecentDuplicate(
                "colmaner", "마장면오천리 12", "갈산동", 30_000, t + 5 * 60_000L, newStatus = CallStatus.COMPLETED
            )
        )
    }

    @Test
    fun `v1_0_58 - 1시간 뒤 같은 상세 주소는 여전히 같은 콜이다`() {
        // 21:51 `논현.서울황태본점 → 용인동천동14` 를 22:51 에 옛 화면으로 다시 열었다
        val t = 1_622_000_000_000L
        val id = store.insert(
            call(
                t, from = "논현.서울황태본점(논현로…", to = "용인동천동14", amount = 50_000,
                status = CallStatus.ASSIGNED, program = "colmaner"
            )
        )
        val twin = store.findRecentDuplicate(
            "colmaner", "●정장)논현.서울황태본점(논현로…", "법]용인동천동14", 50_000,
            t + 60 * 60_000L, newStatus = CallStatus.COMPLETED
        )
        assertNotNull("같은 콜을 다시 읽었는데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)
        // 2시간 안에는 출발지 표기가 달라도 한 건으로 본다 — 목록·상세 화면 번갈아 읽기는 막는다 (v1.0.64)
        assertNotNull(
            store.findRecentDuplicate(
                "colmaner", "논현.서울황태본점 2번출구", "용인동천동14", 50_000,
                t + 60 * 60_000L, newStatus = CallStatus.COMPLETED
            )
        )
        // 2시간이 지나면 상세 주소(번출구)가 다른 콜은 새 콜이다
        assertNull(
            store.findRecentDuplicate(
                "colmaner", "논현.서울황태본점 2번출구", "용인동천동14", 50_000,
                t + 3 * 60 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_58 - 같은 동이어도 다른 건물에서 떠난 콜은 2시간이 지나면 따로 세운다`() {
        // 장부에는 동 이름만 들으나, `떴던 콜` 판단은 상세 주소로 한다
        val t = 1_622_000_000_000L
        store.insert(
            call(t, from = "정자동 젤존빌딩", to = "수내동", amount = 15_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        // 2시간이 지나면 다른 건물에서 떠난 새 운행이다 (v1.0.64)
        assertTrue(
            "다른 건물 콜인데 장부 중복 검사를 건너뛰지 않아요",
            store.hasDifferentDetailDriven("colmaner", "정자동 백궁빌딩", "수내동", 15_000, t + 121 * 60_000L)
        )
        // 2시간 안이면 출발지 표기가 살짝 달라진 같은 콜로 본다 (v1.0.64)
        assertFalse(store.hasDifferentDetailDriven("colmaner", "정자동 백궁빌딩", "수내동", 15_000, t + 30 * 60_000L))
        // 같은 건물이면 언제든 새 운행이 아니다
        assertFalse(store.hasDifferentDetailDriven("colmaner", "정자동 젤존빌딩", "수내동", 15_000, t + 121 * 60_000L))
        assertFalse(store.hasDifferentDetailDriven("colmaner", "정자동 백궁빌딩", "수내동", 15_000, t + 5 * 60_000L))
    }

    @Test
    fun `v1_0_58 - 출발지가 지사명으로 들어와도 같은 도착지·같은 금액이면 같은 콜이다`() {
        // 캡처 `51000` — 01:04 `증포동 → 세곡동 55,000` 뒤 01:58 `지사명 → 세곡동 55,000`
        val t = 1_622_000_000_000L
        val id = store.insert(
            call(t, from = "증포동", to = "세곡동", amount = 55_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        val twin = store.findRecentDuplicate(
            "colmaner", "지사명", "세곡동", 55_000, t + 54 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜인데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)

        // 출발지가 제대로 읽힌 콜끼리는 같은 목적지·같은 요금이라도 다른 콜이다 (실제로 같은 길을 두 번 갈 수 있다)
        assertNull(
            store.findRecentDuplicate(
                "colmaner", "논현동", "세곡동", 55_000, t + 54 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v4 DB 를 열면 seen_calls 만 더하고 운행 기록은 그대로 둔다`() {
        val file = context.getDatabasePath(LedgerDb.DB_NAME)
        file.parentFile?.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(file, null)
        old.execSQL(
            """
            CREATE TABLE rides (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                business_day TEXT NOT NULL, time_ms INTEGER NOT NULL, platform TEXT NOT NULL,
                service TEXT NOT NULL, payment TEXT NOT NULL, gross INTEGER NOT NULL DEFAULT 0,
                fee_percent REAL NOT NULL DEFAULT 0, fee_amount INTEGER NOT NULL DEFAULT 0,
                tip INTEGER NOT NULL DEFAULT 0, insurance_amount INTEGER NOT NULL DEFAULT 0,
                from_place TEXT NOT NULL DEFAULT '', via_place TEXT NOT NULL DEFAULT '',
                to_place TEXT NOT NULL DEFAULT '', memo TEXT NOT NULL DEFAULT '',
                spot TEXT NOT NULL DEFAULT '', settled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        old.execSQL(
            "INSERT INTO rides (business_day, time_ms, platform, service, payment, gross," +
                " fee_percent, fee_amount, tip, insurance_amount, from_place, via_place, to_place," +
                " memo, spot, settled, created_at) " +
                "VALUES ('2026-11-30', 1000, 'kakao', 'daeri', 'cash', 25000, 20, 5000, 0, 0," +
                " '정자동', '', '역삼역', '', '', 1, 1000)"
        )
        old.version = 4
        old.close()

        // v5 로 열면 떴던 콜 테이블만 더해진다
        val repo = LedgerRepository(context)
        val rides = repo.ridesForDay(LocalDate.of(2026, 11, 30))
        assertEquals(1, rides.size)
        assertEquals("정자동", rides.first().fromPlace)

        val opened = SeenCallStore(context)
        opened.insert(call(5_000L))
        assertEquals(1, opened.count())
    }

    // ============================================================ v1.0.62
    // 실기기 제보(2026-12-06 00:45·00:50 로지D1) — `송도 → 송정동 65,000원` 을 잡은 5분 뒤
    // 배차 표에서 같은 콜이 `즉후/^송도프렌즈스크린 → 광주송정동우림필` 로 읽혀 한 건 더 등록됐다.

    @Test
    fun `v1_0_62 - 5분 뒤 상세 지명으로 다시 읽은 같은 콜은 잡은 콜로 찾는다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "송도", to = "송정동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        // 00:50 — 표의 상세 지명은 짧은 지명을 담고 있다. 같은 콜이다
        val dup = store.findRecentDuplicate(
            "roji", "송도프렌즈스크린", "송정동", 65_000, t + 5 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜인데 새 줄로 잡혔어요", dup)
        assertEquals(1, store.count())

        // 꼬리표가 붙은 채로 남은 옛 글자도 같은 콜로 본다 (`즉후/^` 를 떼지 못한 v1.0.61 화면)
        assertNotNull(
            store.findRecentDuplicate(
                "roji", "즉후/^송도프렌즈스크린", "송정동", 65_000, t + 6 * 60_000L,
                newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_62 - 2시간이 지나면 같은 구간을 또 탈 새 콜로 남긴다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "송도", to = "송정동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        // 2시간 안에서는 출발지 표기가 달라도 한 건이다 (v1.0.64 — 20분 → 2시간)
        assertNotNull(
            "2시간 안 같은 콜인데 새 줄이 생겼어요",
            store.findRecentDuplicate(
                "roji", "송도프렌즈스크린", "송정동", 65_000, t + 31 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
        assertNull(
            "2시간이 지난 콜을 중복으로 막았어요",
            store.findRecentDuplicate(
                "roji", "송도프렌즈스크린", "송정동", 65_000, t + 121 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    // ============================================================ v1.0.64
    // 실기기 제보(2026-12-06 캡처 `51330`) — 티맵 `정자동 → 대장동 31,000원` 이
    // 22:35 에 잡힌 뒤 22:39 에 출발지를 `등록된 차량정보가…` 로 잘못 읽은 채 한 번,
    // 22:56 에 또 한 번(21분 뒤) 들어와 하루에 세 건이 됐다.

    @Test
    fun `v1_0_64 - 21분 뒤 표기가 달라진 같은 콜은 한 건으로 막는다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "정자동", to = "대장동", amount = 31_000, status = CallStatus.ASSIGNED, program = "tmap")
        )
        // 22:39 — 출발지가 차량 안내문으로 잘못 읽힌 같은 콜 (4분 뒤)
        val noise = store.findRecentDuplicate(
            "tmap", "등록된 차량정보가…", "대장동", 31_000, t + 4 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("안내문으로 읽힌 같은 콜을 새 줄로 만들었어요", noise)
        assertEquals(id, noise!!.id)

        // 22:56 — 같은 프로그램·같은 도착지·같은 금액이 21분 뒤에 또 들어왔다
        val again = store.findRecentDuplicate(
            "tmap", "정자동", "대장동", 31_000, t + 21 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("21분 뒤 같은 콜인데 새 줄이 생겼어요", again)
        assertEquals(id, again!!.id)
        assertEquals("같은 콜이 여러 건으로 쌓였어요", 1, store.count())
    }

    @Test
    fun `v1_0_64 - 2시간 안에 출발지 표기가 살짝 달라도 같은 콜이다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "정자동", to = "대장동", amount = 31_000, status = CallStatus.ASSIGNED, program = "tmap")
        )
        val twin = store.findRecentDuplicate(
            "tmap", "정자동 OO빌딩", "대장동", 31_000, t + 90 * 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("2시간 안 표기만 달라진 같은 콜인데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)
    }

    @Test
    fun `v1_0_64 - 2시간~24시간은 상세 주소가 같을 때만 막는다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "정자동 GS", to = "대장동", amount = 31_000, status = CallStatus.ASSIGNED, program = "tmap")
        )
        // 상세 주소까지 같은 옛 화면을 다시 열었다 — 여전히 같은 콜
        val same = store.findRecentDuplicate(
            "tmap", "정자동 GS", "대장동", 31_000, t + 3 * 60 * 60_000L, newStatus = CallStatus.COMPLETED
        )
        assertNotNull("같은 상세 주소의 콜을 새 줄로 만들었어요", same)
        assertEquals(id, same!!.id)
        // 상세 주소가 분명히 다르면 같은 동·같은 요금이어도 새 콜이다
        assertNull(
            "상세 주소가 다른데 중복으로 막혔어요",
            store.findRecentDuplicate(
                "tmap", "정자동 현대", "대장동", 31_000, t + 3 * 60 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_64 - 2시간 안이라도 출발지가 다른 동이면 새 콜이다`() {
        // 같은 목적지로 같은 요금을 받고 다른 동에서 손님을 또 태우는 일은 실제로 있다
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "증포동", to = "세곡동", amount = 55_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        assertNull(
            "출발지가 다른 동인데 중복으로 막혔어요",
            store.findRecentDuplicate(
                "colmaner", "논현동", "세곡동", 55_000, t + 54 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_62 - 구간이 다른 새 콜은 20분 안이어도 새 콜이다`() {        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "송도", to = "송정동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        assertNull(
            "구간이 다른 새 콜인데 중복으로 막혔어요",
            store.findRecentDuplicate(
                "roji", "죽전동", "수내동", 65_000, t + 5 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
        assertNull(
            "도착지가 다른 새 콜인데 중복으로 막혔어요",
            store.findRecentDuplicate(
                "roji", "송도프렌즈스크린", "수내동", 65_000, t + 5 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    // 실기기 제보(2026-12-09 01:45~01:47, 로지D1~D3) — `65,000원` 경유콜 하나가 세 화면에서
    // `경)석촌동[노랑… → 안산원시동` · `석촌동 → 성곡동` · `석촌동 → 안산원시동` 으로 읽혔다.

    @Test
    fun `v1_0_68 - 경유 표시가 있으면 도착지가 다르게 읽혀도 한 줄로 합치고 경유지를 채운다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "경)석촌동[노랑...", to = "안산원시동", amount = 65_000, program = "roji")
                .copy(rawSnippet = "로지D1 · 경)석촌동[노랑... → 안산원시동 · 65,000원 · 수락")
        )
        // 배차 표가 `석촌동 → 성곡동`(경유지가 도착지 칸에) 으로 읽혔다
        val merged = store.findRecentDuplicate(
            "roji", "석촌동", "성곡동", 65_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("경유콜을 새 콜로 받았어요", merged)
        assertEquals(id, merged!!.id)
        // 경유 표시가 있는 쪽의 도착지가 최종 도착지 — 다른 쪽 도착지는 경유지로 보탠다
        assertEquals("석촌동", merged.fromPlace)
        assertEquals("안산원시동", merged.toPlace)
        assertEquals("성곡동", merged.viaPlace)
    }

    @Test
    fun `v1_0_68 - 새로 읽힌 화면에만 경유 표시가 있어도 한 줄로 합친다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "석촌동", to = "성곡동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
                .copy(rawSnippet = "로지D2 · 석촌동 → 성곡동 · 65,000원 · 배차완료")
        )
        val merged = store.findRecentDuplicate(
            "roji", "석촌동", "안산원시동", 65_000, t + 120_000L,
            newStatus = CallStatus.ASSIGNED, newRaw = "로지D3 · 경)석촌동[노랑... → 안산원시동 · 65,000원"
        )
        assertNotNull("경유콜을 새 콜로 받았어요", merged)
        assertEquals(id, merged!!.id)
        assertEquals("안산원시동", merged.toPlace)
        assertEquals("성곡동", merged.viaPlace)
    }

    @Test
    fun `v1_0_68 - 경유 표시가 없는 다른 구간은 5분 안이어도 새 콜이다`() {
        val t = 1_767_000_000_000L
        store.insert(call(t, from = "정자동", to = "수내역", amount = 45_000, program = "kakao"))
        assertNull(
            "경유콜이 아닌데 중복으로 막혔어요",
            store.findRecentDuplicate("kakao", "정자동", "역삼역", 45_000, t + 60_000L)
        )
    }

    @Test
    fun `v1_0_68 - 경유콜이 아니라면 5분이 지난 같은 출발지·같은 요금도 따로 남긴다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "석촌동", to = "성곡동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
                .copy(rawSnippet = "로지D2 · 경)석촌동 → 성곡동 · 65,000원")
        )
        assertNull(
            "5분이 지났으면 새 콜이에요",
            store.findRecentDuplicate(
                "roji", "석촌동", "안산원시동", 65_000, t + 6 * 60_000L,
                newStatus = CallStatus.ASSIGNED, newRaw = "로지D3 · 경)석촌동 → 안산원시동"
            )
        )
    }

    @Test
    fun `v1_0_68 - 줄의 경로만 고치는 함수는 바뀐 것이 없으면 쓰지 않는다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(call(t, from = "석촌동", to = "성곡동", amount = 65_000, program = "roji"))
        assertFalse(store.updateRouteIfChanged(id, "석촌동", "", "성곡동"))
        assertTrue(store.updateRouteIfChanged(id, "석촌동", "성곡동", "안산원시동"))
        val saved = store.byId(id)!!
        assertEquals("성곡동", saved.viaPlace)
        assertEquals("안산원시동", saved.toPlace)
        assertEquals(65_000, saved.amount)
    }

    // ---------------------------------------------------------------- v1.0.70

    @Test
    fun `v1_0_70 - 경유 배지는 원문이 잘려도 저장되고 경유콜 병합에 쓰인다`() {
        val t = 1_767_000_000_000L
        // 화면 원문(300자)에는 `경)` 이 남지 않았지만, 파서가 미리 판정한 표시를 함께 저장한다
        val id = store.insert(
            call(t, from = "석촌동", to = "안산원시동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
                .copy(rawSnippet = "석촌동 → 안산원시동 · 65,000원", hasViaBadge = true)
        )
        val saved = store.byId(id)!!
        assertTrue("경유 배지가 저장되지 않았어요", saved.hasViaBadge)
        assertFalse("이 테스트는 원문에서 배지가 잘린 상황이다", PlaceNormalizer.hasViaBadge(saved.rawSnippet))

        val twin = store.findRecentDuplicate(
            "roji", "석촌동", "성곡동", 65_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("잘린 원문 때문에 경유콜을 놓쳤어요", twin)
        assertEquals("성곡동", twin!!.viaPlace)
        assertEquals("안산원시동", twin.toPlace)
    }

    @Test
    fun `v1_0_70 - 새로 읽힌 콜의 경유 배지도 병합 판정에 쓰인다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "석촌동", to = "성곡동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
                .copy(rawSnippet = "석촌동 → 성곡동 · 65,000원")
        )
        val twin = store.findRecentDuplicate(
            "roji", "석촌동", "안산원시동", 65_000, t + 60_000L,
            newStatus = CallStatus.ASSIGNED, newRaw = "석촌동 → 안산원시동 · 65,000원", newViaBadge = true
        )
        assertNotNull("새 화면의 경유 배지를 못 봤어요", twin)
        assertEquals("안산원시동", twin!!.toPlace)
        assertEquals("성곡동", twin.viaPlace)
    }

    @Test
    fun `v1_1_21 - 경유 표시가 없어도 같은 출발지·같은 요금이면 5분 안의 다른 도착지를 경유지로 합친다`() {
        // 실기기 2026-12-16 01:21·01:22 티맵 — `청담동 → 기안동 65,000원` · `청담동 → 갈현동 65,000원`
        // 이 1분 사이에 두 건으로 장부에 들어갔다. 실제로는 `청담동 → (갈현동 경유) → 기안동` 한 건이었다
        // (사용자: `"청담에서 갈현경유 기안동인데 이렇게로잡힘"`).
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "청담동", to = "기안동", amount = 65_000, status = CallStatus.ASSIGNED, program = "tmap")
        )
        val twin = store.findRecentDuplicate(
            "tmap", "청담동", "갈현동", 65_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("경유지로 읽힌 같은 콜을 새 콜로 받았어요", twin)
        assertEquals(id, twin!!.id)
        assertEquals("기안동", twin.toPlace)
        assertEquals("갈현동", twin.viaPlace)
    }

    @Test
    fun `v1_1_21 - 경유 합치기는 5분이 지나거나 요금이 다르면 하지 않는다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "청담동", to = "기안동", amount = 65_000, status = CallStatus.ASSIGNED, program = "tmap")
        )
        // 6분 뒤 다른 도착지 — 다른 운행이다
        assertNull(
            "5분이 지났는데 합쳤어요",
            store.findRecentDuplicate(
                "tmap", "청담동", "갈현동", 65_000, t + 6 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
        // 1분 뒤라도 요금이 다르면 다른 콜이다
        assertNull(
            "요금이 다른데 합쳤어요",
            store.findRecentDuplicate(
                "tmap", "청담동", "갈현동", 55_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
        // 출발지가 다르면 다른 콜이다
        assertNull(
            "출발지가 다른데 합쳤어요",
            store.findRecentDuplicate(
                "tmap", "삼성동", "갈현동", 65_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_0_70 - 경유 표시가 어느 쪽에도 없으면 잘린 원문만으로는 합치지 않는다`() {
        // v1.1.21 — 5분 안의 같은 출발지·같은 요금은 이제 경유지로 합친다([findSameOriginFareTwin]).
        // 이 테스트는 그 바깥(5분을 넘긴 같은 출발지·같은 요금)에서 합치지 않는 것을 고정한다.
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "석촌동", to = "성곡동", amount = 65_000, status = CallStatus.ASSIGNED, program = "roji")
                .copy(rawSnippet = "석촌동 → 성곡동 · 65,000원")
        )
        assertNull(
            "경유콜이 아닌 두 콜을 합쳤어요",
            store.findRecentDuplicate(
                "roji", "석촌동", "안산원시동", 65_000, t + 6 * 60_000L, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    // ============================================================ v1.1.6
    // 실기기: 2026-12-13 16:45·16:46 — 로지 조건 칩이 구간으로 읽혀 95,000원 콜이 두 건이 됐다

    /** 조건 칩만 남은 줄 — `퀵보드… → 법인후… → 정장필…` 95,000원 */
    private fun optionChipRow(at: Long) = SeenCall(
        capturedAt = at,
        programId = "roji",
        programLabel = "로지",
        fromPlace = "퀵보드…",
        viaPlace = "법인후…",
        toPlace = "정장필…",
        amount = 95_000,
        status = CallStatus.ASSIGNED
    )

    @Test
    fun `v1_1_6 - 조건 칩으로 저장된 줄은 제대로 읽힌 구간으로 고친다`() {
        val t = 1_767_000_000_000L
        val garbageId = store.insert(optionChipRow(t))

        // 1분 뒤 같은 콜이 `여주삼군 → 잠실` 로 제대로 읽혔다
        val twin = store.findRecentDuplicate(
            "roji", "여주삼군", "잠실", 95_000, t + 60_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜이 새 줄로 쌓였어요", twin)
        assertEquals("같은 줄을 돌려줘야 해요", garbageId, twin!!.id)
        assertEquals("여주삼군", twin.fromPlace)
        assertEquals("잠실", twin.toPlace)
        assertEquals("", twin.viaPlace)

        // 5분이 지나면 새 콜 — 조건 칩 줄과 견주는 규칙은 짧은 시간만 본다
        assertNull(
            "시간 창을 넘겼는데도 합쳤어요",
            store.findRecentDuplicate("roji", "여주삼군", "잠실", 95_000, t + 6 * 60_000L, newStatus = CallStatus.ASSIGNED)
        )
    }

    @Test
    fun `v1_1_6 - 둘 다 제대로 읽힌 다른 콜은 같은 요금이어도 합치지 않는다`() {
        val t = 1_767_000_000_000L
        store.insert(call(t, from = "정자동", to = "역삼역", amount = 95_000, status = CallStatus.ASSIGNED, program = "roji"))
        assertNull(
            "다른 콜을 하나로 묶었어요",
            store.findRecentDuplicate("roji", "여주삼군", "잠실", 95_000, t + 60_000L, newStatus = CallStatus.ASSIGNED)
        )
    }

    // ============================================================ v1.1.8
    // 사용자 제보(2026-12-14 04:26) — 장부에는 `화정동` 짧게, 지도는 콜카드 원문(`경기 고양 덕양구 화정동`)으로.
    //  장부 표는 그대로 두고 이미 남아 있는 콜카드 글자만 `ride_id` 로 이어 찾는다.

    @Test
    fun `v1_1_8 - 콜카드 원문 지명을 장부 기록 id 로 찾는다`() {
        val repo = LedgerRepository(context)
        val ride = repo.insertRideReturning(
            Ride(
                businessDay = LocalDate.of(2026, 12, 13), timeMillis = 1_000L, platformId = "kakao",
                service = ServiceType.DAERI, payment = PaymentType.CARD, gross = 45_000,
                feePercent = 20.0, feeAmount = 9_000, tip = 0, insuranceAmount = 0,
                fromPlace = "청담동", toPlace = "화정동"
            )
        )
        val seenId = store.insert(
            call(1_000L, from = "서울 강남 청담동", to = "경기 고양 덕양구 화정동", status = CallStatus.COMPLETED)
        )
        store.markAutoEntered(seenId, ride.id)

        val places = repo.callPlacesForRides(listOf(ride.id))
        assertEquals("콜카드 원문 도착지", "경기 고양 덕양구 화정동", places[ride.id]?.to)
        assertEquals("콜카드 원문 출발지", "서울 강남 청담동", places[ride.id]?.from)

        assertTrue("없는 기록 id 는 빈 결과", repo.callPlacesForRides(listOf(ride.id + 999L)).isEmpty())
        assertTrue(repo.callPlacesForRides(emptyList()).isEmpty())
    }

    // ============================================================ v1.1.14
    // 실기기 제보(2026-12-14 21:12 로지D1 `52843`·`52845`) — `55,000원` 법인 후불 콜 하나가
    //  `21:12 정자동 → 주별내동` · `21:12 연기 → 별내동` 으로 같은 시각 두 건이 장부에 들어갔다.

    @Test
    fun `v1_1_14 - 같은 순간에 같은 요금·같은 도착지면 출발지가 다르게 읽혀도 같은 콜이다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(
                t, from = "분당정자동 25-1 에스케이유타워", to = "[자택]남양주별내동.남광하우스토리 ■법인후불/",
                amount = 55_000, status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        val twin = store.findRecentDuplicate(
            "roji", "연기", "별내동", 55_000, t + 40_000L, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 시각 같은 콜이 두 줄로 쌓였어요", twin)
        assertEquals(id, twin!!.id)
        assertEquals("같은 콜이 여러 건으로 쌓였어요", 1, store.count())
    }

    @Test
    fun `v1_1_14 - 2분이 지나면 출발지가 다른 같은 요금·같은 도착지는 새 콜이다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "분당정자동", to = "별내동", amount = 55_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        assertNull(
            "같은 순간이 아닌 콜을 하나로 묶었어요",
            store.findRecentDuplicate("roji", "증포동", "별내동", 55_000, t + 5 * 60_000L, newStatus = CallStatus.ASSIGNED)
        )
    }

    @Test
    fun `v1_1_14 - 같은 순간이라도 도착지가 다르면 새 콜이다`() {
        val t = 1_767_000_000_000L
        store.insert(
            call(t, from = "정자동", to = "별내동", amount = 55_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        assertNull(
            "도착지가 다른 콜을 하나로 묶었어요",
            store.findRecentDuplicate("roji", "연기", "수내동", 55_000, t + 40_000L, newStatus = CallStatus.ASSIGNED)
        )
    }

    // ------------------------------------------------ v1.1.19 — 콜이 떴던 순간의 내 위치·출발지까지 거리

    @Test
    fun `v1_1_19 - 콜이 떴던 순간의 내 위치와 거리를 그대로 저장하고 읽는다`() {
        val id = store.insert(
            call(1_000L).copy(atLat = 37.30, atLng = 127.10, distanceM = 450)
        )
        val saved = store.byId(id)!!
        assertEquals(37.30, saved.atLat!!, 0.0000001)
        assertEquals(127.10, saved.atLng!!, 0.0000001)
        assertEquals(450, saved.distanceM)
    }

    @Test
    fun `v1_1_19 - 예전에 모은 콜은 위치와 거리가 비어 있다`() {
        // DB 를 v9 로 올려도 예전 줄은 NULL(모름) — 목록은 거리 칸만 숨기고 그대로 보여 준다
        val id = store.insert(call(1_000L))
        val saved = store.byId(id)!!
        assertNull(saved.atLat)
        assertNull(saved.atLng)
        assertNull(saved.distanceM)
        assertFalse("거리를 계산할 것도 없다", saved.needsDistance)
    }

    @Test
    fun `v1_1_19 - 내 위치와 거리를 따로 고쳐 쓴다`() {
        val id = store.insert(call(1_000L))
        store.updateAtLocation(id, 37.55, 126.92)
        store.updateDistanceM(id, 1_800)
        val saved = store.byId(id)!!
        assertEquals(37.55, saved.atLat!!, 0.0000001)
        assertEquals(1_800, saved.distanceM)
        // 계산해 봤지만 출발지를 못 찾은 줄은 0 — 다시 지오코딩하지 않도록 "계산함"으로 남는다
        store.updateDistanceM(id, -5)
        assertEquals(0, store.byId(id)!!.distanceM)
    }

    // ============================================================ v1.1.25
    // 실기기 제보(2026-12-18 02:20 로지분할) — 20:46 `대치동 → 언남동 55,000원` 을 탄 뒤 다른 콜들을 거쳐
    // 2시간 넘게 지난 뒤 같은 콜을 다시 읽었는데, 한쪽은 `대치동`(동 이름뿐), 다른 쪽은 `대치동 은마아파트`
    // (상세 주소)로 읽혀 `sameDetailPlace` 가 false 가 되었고, 그 때문에 "같은 동·다른 건물의 새 운행"으로
    // 판정돼 장부 중복 검사가 건너뛰어져 한 건이 더 들어갔다.

    @Test
    fun `v1_1_25 - 중간에 다른 콜을 탔고 2시간이 지나도 동 이름뿐인 같은 콜은 중복으로 막는다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(t, from = "대치동", to = "언남동", amount = 55_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        // 그 사이 다른 콜을 한 건 잡았다 — 그래도 같은 콜의 차단은 풀리지 않는다 (v1.0.57)
        store.insert(
            call(
                t + 20 * 60_000L, from = "삼성동", to = "역삼동", amount = 45_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        val later = t + 154 * 60_000L // 20:46 → 02:20
        // 동 이름뿐인 칸은 어느 건물인지 알 수 없다 — "다른 건물"로 단정하지 않고 장부 중복 검사를 타게 한다
        assertFalse(
            "동 이름뿐인 상대를 다른 건물로 단정해 장부 중복 검사를 건너뛰었어요",
            store.hasDifferentDetailDriven("roji", "대치동 은마아파트", "언남동", 55_000, later)
        )
        val twin = store.findRecentDuplicate(
            "roji", "대치동 은마아파트", "언남동", 55_000, later, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜인데 새 줄이 생겼어요", twin)
        assertEquals(id, twin!!.id)
        assertEquals("같은 콜이 여러 건으로 쌓겼어요", 2, store.count())
    }

    @Test
    fun `v1_1_25 - 동 이름뿐인 쪽이 나중에 읽혀도 상세 주소가 같으면 같은 콜이다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            call(
                t, from = "대치동 은마아파트", to = "언남동", amount = 55_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        val later = t + 154 * 60_000L
        assertFalse(
            store.hasDifferentDetailDriven("roji", "대치동", "언남동", 55_000, later)
        )
        val twin = store.findRecentDuplicate(
            "roji", "대치동", "언남동", 55_000, later, newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("동 이름만 적힌 옛 화면을 새 콜로 읽었어요", twin)
        assertEquals(id, twin!!.id)
    }

    @Test
    fun `v1_1_25 - 양쪽 다 건물까지 적힌 콜은 지금처럼 따로 세운다`() {
        val t = 1_622_000_000_000L
        store.insert(
            call(t, from = "정자동 젤존빌딩", to = "수내동", amount = 15_000, status = CallStatus.ASSIGNED, program = "colmaner")
        )
        val later = t + 121 * 60_000L
        // 건물이 다르면 새 운행이다 (v1.0.58 그대로)
        assertTrue(
            "건물까지 다른 새 콜인데 장부 중복 검사를 건너뛰지 않았어요",
            store.hasDifferentDetailDriven("colmaner", "정자동 백궁빌딩", "수내동", 15_000, later)
        )
        assertNull(
            "건물이 다른 새 콜을 중복으로 막았어요",
            store.findRecentDuplicate(
                "colmaner", "정자동 백궁빌딩", "수내동", 15_000, later, newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_1_19 - 거리를 아직 못 채운 줄만 골라낸다`() {
        val pending = store.insert(call(3_000L, from = "구갈동").copy(atLat = 37.30, atLng = 127.10))
        // 이미 계산한 줄(0 포함)과 내 위치가 없는 줄은 다시 계산하지 않는다
        store.insert(call(2_000L, from = "정자동").copy(atLat = 37.30, atLng = 127.10, distanceM = 450))
        store.insert(call(1_000L, from = "수내역").copy(atLat = 37.30, atLng = 127.10, distanceM = 0))
        store.insert(call(500L, from = "판교역"))

        val needing = store.needingDistance()
        assertEquals("거리를 채울 줄은 하나뿐이어야 해요", 1, needing.size)
        assertEquals(pending, needing.first().id)
    }

    // ============================================================ v1.1.44 — 고유 번호(external_key)

    @Test
    fun `v1_1_44 - 같은 프로그램의 같은 고유 번호는 시간 창 없이 같은 콜로 찾는다`() {
        val t = 1_767_000_000_000L
        val id = store.insert(
            SeenCall(
                capturedAt = t, programId = "roji", programLabel = "로지D2",
                fromPlace = "금촌동봉마담살롱", toPlace = "경기 파주시 법원읍)파주법원읍웅담리웅담초교/",
                amount = 40_000, status = CallStatus.COMPLETED,
                externalKey = "logi:launch:92201490447|logi:order:1355900111"
            )
        )
        // 4시간 5분 뒤 — 글자·주소·요금이 모두 달라도 번호가 겹치면 같은 콜이다
        val later = t + 4 * 60 * 60_000L + 5 * 60_000L
        assertNull(
            "고유 번호가 없는 규칙(기존 24시간·2시간)으로는 못 잡아야 이 테스트가 의미 있다",
            store.findRecentDuplicate(
                "roji", "금촌동 다른집", "법원읍 다른곳", 45_000, later, newStatus = CallStatus.COMPLETED
            )
        )
        val twin = store.findRecentDuplicate(
            "roji", "금촌동 다른집", "법원읍 다른곳", 45_000, later,
            newStatus = CallStatus.COMPLETED, newExternalKey = "logi:launch:92201490447"
        )
        assertNotNull("같은 발주사 이용개시번호인데 못 찾았어요", twin)
        assertEquals(id, twin!!.id)
        assertEquals("logi:launch:92201490447|logi:order:1355900111", twin.externalKey)

        // 다른 프로그램이면 같은 토큰이라도 다른 콜이다
        assertNull(
            store.findRecentDuplicate(
                "kakao", "금촌동 다른집", "법원읍 다른곳", 45_000, later,
                newStatus = CallStatus.COMPLETED, newExternalKey = "logi:launch:92201490447"
            )
        )
        // 다른 번호면 이 규칙으로는 잡지 않는다
        assertNull(
            store.findRecentDuplicate(
                "roji", "금촌동 다른집", "법원읍 다른곳", 45_000, later,
                newStatus = CallStatus.COMPLETED, newExternalKey = "logi:launch:92201499999"
            )
        )
    }

    @Test
    fun `v1_1_44 - 오더번호 토큰 하나만 겹쳐도 30일 뒤라도 같은 콜로 찾는다`() {
        val t = 1_767_100_000_000L
        val roji = store.insert(
            SeenCall(
                capturedAt = t, programId = "roji", fromPlace = "금촌동봉마담살롱",
                toPlace = "법원읍", amount = 40_000, status = CallStatus.COMPLETED,
                externalKey = "logi:launch:92201490447|logi:order:1355900111"
            )
        )
        // 캡처 30일 뒤 — 새 화면에는 오더번호 한 토큰만 보인다
        val later = t + 30L * 24 * 60 * 60_000L
        val byOrder = store.findRecentDuplicate(
            "roji", "다른동", "다른읍", 50_000, later,
            newStatus = CallStatus.COMPLETED, newExternalKey = "logi:order:1355900111"
        )
        assertNotNull("오더번호가 겹치는데 못 찾았어요", byOrder)
        assertEquals(roji, byOrder!!.id)

        // 콜마너 운행번호 · 카카오 ID 도 같은 규칙이다
        val cm = store.insert(
            SeenCall(
                capturedAt = t, programId = "colmaner", fromPlace = "금촌동", toPlace = "법원읍",
                amount = 37_000, status = CallStatus.ASSIGNED,
                externalKey = "cm:ride:198050332|cm:kakao:507618352"
            )
        )
        val byKakao = store.findRecentDuplicate(
            "colmaner", "다른동", "다른읍", 20_000, t + 6 * 60 * 60_000L,
            newStatus = CallStatus.COMPLETED, newExternalKey = "cm:kakao:507618352"
        )
        assertEquals(cm, byKakao!!.id)
        val byRide = store.findRecentDuplicate(
            "colmaner", "다른동", "다른읍", 20_000, t + 6 * 60 * 60_000L,
            newStatus = CallStatus.COMPLETED, newExternalKey = "cm:ride:198050332"
        )
        assertEquals(cm, byRide!!.id)
        // 번지 같은 짧은 숫자·다른 번호는 매칭하지 않는다
        assertNull(
            store.findRecentDuplicate(
                "colmaner", "다른동", "다른읍", 20_000, t + 6 * 60 * 60_000L,
                newStatus = CallStatus.COMPLETED, newExternalKey = "cm:ride:198050333"
            )
        )
    }

    @Test
    fun `v1_1_44 - 번호가 하나만 저장된 줄도 그 번호가 다시 오면 같은 콜로 찾는다`() {
        val t = 1_767_200_000_000L
        val later = t + 6 * 60 * 60_000L
        val launchOnly = store.insert(
            SeenCall(
                capturedAt = t, programId = "roji", fromPlace = "금촌동", toPlace = "법원읍",
                amount = 40_000, status = CallStatus.COMPLETED, externalKey = "logi:launch:92201490447"
            )
        )
        val byLaunch = store.findRecentDuplicate(
            "roji", "다른동", "다른읍", 10_000, later,
            newStatus = CallStatus.COMPLETED, newExternalKey = "logi:launch:92201490447"
        )
        assertEquals(launchOnly, byLaunch!!.id)

        val kakaoOnly = store.insert(
            SeenCall(
                capturedAt = t, programId = "colmaner", fromPlace = "금촌동", toPlace = "법원읍",
                amount = 37_000, status = CallStatus.ASSIGNED, externalKey = "cm:kakao:507618352"
            )
        )
        assertEquals(
            kakaoOnly,
            store.findRecentDuplicate(
                "colmaner", "다른동", "다른읍", 10_000, later,
                newStatus = CallStatus.COMPLETED, newExternalKey = "cm:kakao:507618352"
            )!!.id
        )
        val rideOnly = store.insert(
            SeenCall(
                capturedAt = t, programId = "colmaner", fromPlace = "수내동", toPlace = "판교동",
                amount = 25_000, status = CallStatus.ASSIGNED, externalKey = "cm:ride:198050999"
            )
        )
        assertEquals(
            rideOnly,
            store.findRecentDuplicate(
                "colmaner", "다른동", "다른읍", 10_000, later,
                newStatus = CallStatus.COMPLETED, newExternalKey = "cm:ride:198050999"
            )!!.id
        )
    }

    @Test
    fun `v1_1_44 - 빈 값이 들어와도 기존 고유 번호를 덮지 않고 새 토큰만 보탠다`() {
        val id = store.insert(
            SeenCall(
                capturedAt = 1_000L, programId = "roji", fromPlace = "금촌동", toPlace = "법원읍",
                amount = 40_000, status = CallStatus.ASSIGNED, externalKey = "logi:launch:92201490447"
            )
        )
        // 빈 값으로 씻어도 번호는 그대로
        assertEquals("logi:launch:92201490447", store.mergeExternalKey(id, ""))
        assertEquals("logi:launch:92201490447", store.byId(id)!!.externalKey)
        // 새 토큰은 기존 토큰 뒤에 보탠다
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            store.mergeExternalKey(id, "logi:order:1355900111")
        )
        // 상태를 올려도 번호는 그대로 남는다
        store.updateStatus(id, CallStatus.COMPLETED, atMillis = 2_000L)
        val saved = store.byId(id)!!
        assertEquals(CallStatus.COMPLETED, saved.status)
        assertEquals("logi:launch:92201490447|logi:order:1355900111", saved.externalKey)
        // 같은 번호를 다시 보태도 중복 토큰이 생기지 않는다
        assertEquals(
            "logi:launch:92201490447|logi:order:1355900111",
            store.mergeExternalKey(id, "logi:launch:92201490447")
        )
    }

    // ============================================================ v1.1.48 — 로지 2시간 4분 뒤 약칭 카드 · 0원 요금 수정
    // 실기기 제보(2026-12-28 19:31·21:35): `정자동 → 운중동` 30,000원 콜을 탄 뒤 2시간 4분 뒤 같은 앱 카드가
    // `분당정자 → 분당운중동.산운1단…` 으로 다시 보여 주었고(번호 없음), 그 사이 요금을 고치는 동안 `0원` 으로도 보였다.

    @Test
    fun `v1_1_48 - 2시간 4분 뒤 약칭 카드로 다시 읽혀도 24시간 안의 같은 잡은 콜로 찾는다`() {
        val t = 1_767_300_000_000L
        val id = store.insert(
            call(
                t, from = "분당정자동.SKU타워", to = "분당운중동.산운1단지아파트", amount = 30_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        val later = t + 124 * 60_000L
        // 번호 없는 카드 — `분당정자 → 분당운중동.산운1단…`, 같은 30,000원
        val twin = store.findRecentDuplicate(
            "roji", "분당정자", "분당운중동.산운1단...", 30_000, later,
            newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("같은 콜을 2시간 4분 뒤 약칭 카드로 다시 읽었는데 못 찾았어요", twin)
        assertEquals(id, twin!!.id)
        // 다른 동네·다른 프로그램이면 그대로 새 콜이다
        assertNull(
            store.findRecentDuplicate(
                "roji", "분당정자", "수내동", 30_000, later, newStatus = CallStatus.ASSIGNED
            )
        )
        assertNull(
            store.findRecentDuplicate(
                "kakao", "분당정자", "분당운중동.산운1단...", 30_000, later,
                newStatus = CallStatus.ASSIGNED
            )
        )
    }

    @Test
    fun `v1_1_48 - 요금 수정 중 잠긴 0원 화면은 금액을 견주지 않고 같은 구간 잡은 콜을 돌려준다`() {
        val t = 1_767_300_000_000L
        val id = store.insert(
            call(
                t, from = "분당정자동.SKU타워", to = "분당운중동.산운1단지아파트", amount = 30_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        // 2시간 4분 뒤 `0원` 카드 (번호 없음)
        val zero = store.findRecentDuplicate(
            "roji", "분당정자", "분당운중동.산운1단...", 0, t + 124 * 60_000L,
            newStatus = CallStatus.ASSIGNED
        )
        assertNotNull("0원으로 보인 같은 콜을 새 줄로 받았어요", zero)
        assertEquals(id, zero!!.id)
        // 24시간이 지나면 같은 구간이라도 새 콜이다
        assertNull(
            store.findRecentDuplicate(
                "roji", "분당정자", "분당운중동.산운1단...", 0, t + 25 * 60 * 60_000L,
                newStatus = CallStatus.ASSIGNED
            )
        )
        // 구간이 다르면 0원이라도 다른 콜이다
        assertNull(
            store.findRecentDuplicate(
                "roji", "분당정자", "수내동", 0, t + 124 * 60_000L,
                newStatus = CallStatus.ASSIGNED
            )
        )
    }

    // ============================================================ v1.1.49 — 0원 완료된 오더창은 중간에 다른 콜이 끼어도 차단
    // 실기기 제보(2026-12-28 22:43): 22:03 로지 `정자동 → 운중동` 50,000원 → 22:36 카카오T `삼평동 → 기흥구` 50,000원
    // → 22:43 로지 **완료된 오더창** `정자동 → 운중동` `0원`(요금 수정 중)이 `오늘 운행` 세 번째 0원 건으로 들어갔다.

    @Test
    fun `v1_1_49 - 0원 화면은 그 사이 다른 콜을 새로 잡았어도 24시간 안의 같은 구간 잡은 콜을 돌려준다`() {
        val t = 1_767_300_000_000L
        val rojiId = store.insert(
            call(
                t, from = "분당정자동.SKU타워", to = "분당운중동.산운1단지아파트", amount = 50_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        // 22:36 — 다른 프로그램(카카오T)에서 다른 구간의 콜을 실제로 잡았다
        store.insert(
            call(
                t + 33 * 60_000L, from = "삼평동", to = "경기 용인시 기흥구 보정동", amount = 50_000,
                status = CallStatus.ASSIGNED, program = "kakao"
            )
        )
        // 22:43 — 로지 완료된 오더창. 요금을 고치는 동안 `0원` 으로 보이고 번호가 없다
        val zero = store.findRecentDuplicate(
            "roji", "분당정자", "분당운중동.산운1단...", 0, t + 40 * 60_000L,
            newStatus = CallStatus.COMPLETED
        )
        assertNotNull("중간에 다른 콜이 끼어도 0원 화면은 같은 구간 잡은 콜로 막아야 해요", zero)
        assertEquals(rojiId, zero!!.id)
        assertEquals("돌려받은 줄의 기존 50,000원을 지킨다", 50_000, zero.amount)

        // 같은 프로그램이라도 구간이 다르면 새 콜이다
        assertNull(
            store.findRecentDuplicate(
                "roji", "분당정자", "수내동", 0, t + 40 * 60_000L,
                newStatus = CallStatus.COMPLETED
            )
        )
        // 다른 프로그램이면 이 규칙으로 묶지 않는다
        assertNull(
            store.findRecentDuplicate(
                "kakao", "분당정자", "분당운중동.산운1단...", 0, t + 40 * 60_000L,
                newStatus = CallStatus.COMPLETED
            )
        )
        // 24시간이 지난 옛 콜은 막지 않는다
        assertNull(
            store.findRecentDuplicate(
                "roji", "분당정자", "분당운중동.산운1단...", 0, t + 25 * 60 * 60_000L,
                newStatus = CallStatus.COMPLETED
            )
        )
    }

    @Test
    fun `v1_1_49 - 같은 프로그램에서 같은 구간 잡은 콜이 둘이면 0원 화면은 가장 최근 줄로 간다`() {
        val t = 1_767_300_000_000L
        store.insert(
            call(
                t, from = "분당정자동.SKU타워", to = "분당운중동.산운1단지아파트", amount = 30_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        // 3시간 뒤 같은 구간을 다시 탔다 — 다른 콜을 거쳐 새 줄이 됐고, 이번엔 50,000원
        val newerId = store.insert(
            call(
                t + 3 * 60 * 60_000L, from = "정자동", to = "운중동", amount = 50_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        store.insert(
            call(
                t + 3 * 60 * 60_000L + 10 * 60_000L, from = "삼평동", to = "기흥구 보정동", amount = 50_000,
                status = CallStatus.ASSIGNED, program = "kakao"
            )
        )
        val zero = store.findRecentDuplicate(
            "roji", "분당정자", "분당운중동.산운1단...", 0, t + 3 * 60 * 60_000L + 20 * 60_000L,
            newStatus = CallStatus.COMPLETED
        )
        assertNotNull(zero)
        assertEquals("가장 최근 같은 구간 줄(50,000원)에 이어야 해요", newerId, zero!!.id)
        assertEquals(50_000, zero.amount)
    }

    // ============================================================ v1.1.50 — 번호가 한쪽에만 있는 같은 오더 · 서로 다른 번호 다툼
    // 실기기 제보(2026-12-29 01:18): 22:03 로지 `정자동 → 운중동` 50,000원 →(다른 콜 4건)→ 01:18 같은 오더 57,000원.

    @Test
    fun `v1_1_50 - 번호 없는 22시03분 줄은 24시간 안 같은 구간 완료 화면의 오더번호를 받아들인다`() {
        val t = 1_767_400_000_000L
        val rojiId = store.insert(
            call(
                t, from = "분당정자", to = "분당운중동.산운1단...", amount = 50_000,
                status = CallStatus.ASSIGNED, program = "roji"
            )
        )
        // 그 사이 다른 콜 네 건을 실제로 잡았다
        store.insert(call(t + 33 * 60_000L, from = "삼평동", to = "경기 용인시 기흥구 보정동", amount = 50_000, status = CallStatus.ASSIGNED, program = "kakao"))
        store.insert(call(t + 82 * 60_000L, from = "용인구갈동", to = "고산동", amount = 50_000, status = CallStatus.ASSIGNED, program = "colmaner"))
        store.insert(call(t + 151 * 60_000L, from = "야탑동", to = "언남동", amount = 35_000, status = CallStatus.ASSIGNED, program = "kakao"))
        store.insert(call(t + 195 * 60_000L, from = "신갈동", to = "서울)송파위례중앙...", amount = 45_000, status = CallStatus.ASSIGNED, program = "roji"))

        val twin = store.findRecentDuplicate(
            "roji", "분당정자동.우텐더정자점", "운중동)분당운중동.산운1단지월든힐스", 57_000,
            t + 195 * 60_000L + 10_000L,
            newStatus = CallStatus.COMPLETED,
            newExternalKey = "logi:launch:92201484897|logi:order:1355993101"
        )
        assertNotNull("같은 오더의 요금 정정인데 찾지 못했어요", twin)
        assertEquals(rojiId, twin!!.id)
        assertEquals("기존 50,000원을 그대로 돌려준다", 50_000, twin.amount)

        // 같은 구간이어도 **다른 종류의 번호가 다투면** 받아들이지 않는다 (오더번호 A ↔ B = 다른 오더)
        // 번호 없는 22:03 줄에도 이번에 읽은 번호를 보태 두고 본다
        store.mergeExternalKey(rojiId, "logi:launch:92201484897|logi:order:1355993101")
        val stored = store.insert(
            SeenCall(
                capturedAt = t + 10 * 60 * 60_000L, programId = "roji", fromPlace = "정자동", toPlace = "운중동",
                amount = 40_000, status = CallStatus.COMPLETED,
                externalKey = "logi:launch:92201490447|logi:order:1355900111"
            )
        )
        assertNull(
            "서로 다른 오더번호의 새 콜을 같은 콜로 받아들이면 안 돼요",
            store.findRecentDuplicate(
                "roji", "정자동", "운중동", 48_000, t + 12 * 60 * 60_000L,
                newStatus = CallStatus.COMPLETED,
                newExternalKey = "logi:launch:92201490555|logi:order:1355900222"
            )
        )
        assertEquals(stored, store.findRecentDuplicate(
            "roji", "정자동", "운중동", 48_000, t + 12 * 60 * 60_000L,
            newStatus = CallStatus.COMPLETED, newExternalKey = "logi:order:1355900111"
        )!!.id)
    }

    @Test
    fun `v1_1_50 - 오더 번호를 아는 줄은 그 사이 다른 콜을 잡았어도 같은 구간 요금 변경 화면을 새 줄로 갈라내지 않는다`() {
        val t = 1_767_400_000_000L
        val rojiId = store.insert(
            SeenCall(
                capturedAt = t, programId = "roji", fromPlace = "분당정자", toPlace = "분당운중동.산운1단...",
                amount = 50_000, status = CallStatus.COMPLETED,
                externalKey = "logi:launch:92201484897|logi:order:1355993101"
            )
        )
        // 그 사이 다른 콜 네 건
        store.insert(call(t + 33 * 60_000L, from = "삼평동", to = "경기 용인시 기흥구 보정동", amount = 50_000, status = CallStatus.ASSIGNED, program = "kakao"))
        store.insert(call(t + 82 * 60_000L, from = "용인구갈동", to = "고산동", amount = 50_000, status = CallStatus.ASSIGNED, program = "colmaner"))
        store.insert(call(t + 151 * 60_000L, from = "야탑동", to = "언남동", amount = 35_000, status = CallStatus.ASSIGNED, program = "kakao"))
        store.insert(call(t + 195 * 60_000L, from = "신갈동", to = "서울)송파위례중앙...", amount = 45_000, status = CallStatus.ASSIGNED, program = "roji"))

        // 01:18 — 번호가 없는 완료 카드 `정자동 → 운중동 57,000원`
        val twin = store.findRecentDuplicate(
            "roji", "정자동", "운중동", 57_000, t + 195 * 60_000L + 10_000L,
            newStatus = CallStatus.COMPLETED
        )
        assertNotNull("오더 번호를 아는 줄의 요금 정정을 새 콜으로 갈라냈어요", twin)
        assertEquals(rojiId, twin!!.id)

        // 번호가 없는 줄은 종전처럼 다른 콜을 잡았으면 차단을 푼다 (v1.0.51)
        val keyless = store.insert(
            call(t + 24 * 60 * 60_000L - 60 * 60_000L, from = "수내동", to = "판교동", amount = 30_000, status = CallStatus.ASSIGNED, program = "roji")
        )
        store.insert(call(t + 24 * 60 * 60_000L - 30 * 60_000L, from = "정자동", to = "역삼역", amount = 40_000, status = CallStatus.ASSIGNED, program = "roji"))
        assertNull(
            "번호 없는 줄은 다른 콜 뒤에 다른 요금이면 새 콜이다",
            store.findRecentDuplicate(
                "roji", "수내동", "판교동", 36_000, t + 24 * 60 * 60_000L,
                newStatus = CallStatus.ASSIGNED
            )
        )
        assertEquals(keyless, store.findRecentDuplicate(
            "roji", "수내동", "판교동", 30_000, t + 24 * 60 * 60_000L,
            newStatus = CallStatus.ASSIGNED
        )!!.id)
    }

    @Test
    fun `v1_1_50 - 같은 종류의 오더번호가 다른 줄은 같은 구간·같은 요금이어도 새 콜로 통과한다`() {
        val t = 1_767_400_000_000L
        val first = store.insert(
            SeenCall(
                capturedAt = t, programId = "roji", fromPlace = "정자동", toPlace = "운중동",
                amount = 30_000, status = CallStatus.COMPLETED,
                externalKey = "logi:launch:92201490001|logi:order:1355900001"
            )
        )
        // 30분 뒤 같은 구간·같은 30,000원이지만 오더번호가 다른 새 콜 (종전에는 2시간 안 같은 요금이라 묶였다)
        assertNull(
            store.findRecentDuplicate(
                "roji", "정자동", "운중동", 30_000, t + 30 * 60_000L,
                newStatus = CallStatus.COMPLETED,
                newExternalKey = "logi:launch:92201490002|logi:order:1355900002"
            )
        )
        // 같은 오더번호면 30분 뒤에도 같은 줄이다
        assertEquals(first, store.findRecentDuplicate(
            "roji", "정자동", "운중동", 30_000, t + 30 * 60_000L,
            newStatus = CallStatus.COMPLETED, newExternalKey = "logi:order:1355900001"
        )!!.id)
    }
}
