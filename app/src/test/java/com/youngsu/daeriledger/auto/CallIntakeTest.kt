package com.youngsu.daeriledger.auto

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.youngsu.daeriledger.data.CallSpotName
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.data.LedgerDb
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.data.SeenCallStore
import com.youngsu.daeriledger.location.LastKnownGps
import com.youngsu.daeriledger.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 콜 화면 읽기 → 떴던 콜 저장 → **사용자가 눌러야 장부 등록** 까지의 흐름.
 *
 * 사용자가 강조한 조건: 잡았다가 취소하는 콜이 장부에 섞이면 안 된다.
 * 그래서 기본값(자동 등록 OFF)에서는 어떤 콜도 저절로 운행 기록이 되지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CallIntakeTest {

    private lateinit var context: Context
    private lateinit var settings: AppSettings
    private lateinit var store: SeenCallStore
    private lateinit var repo: LedgerRepository
    private lateinit var intake: CallIntake

    private val kakao = "com.kakao.wheel.driver"
    private val roji = "com.logisoft.Logi4"

    private val assignedScreen = listOf(
        // 카카오T 대리 배차 화면은 결제 정보를 함께 보여 준다 — v1.0.65 부터 현금만 역산을 건너뛰므로 후불 표시를 둔다
        "카카오T 대리", "출발", "정자동", "도착", "역삼역", "예상요금 45,000원", "카드 | 확정", "배차완료"
    )
    private val droppedScreen = listOf(
        "로지D1", "정자동 → 역삼역", "예상요금 45,000원", "수락", "거절"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(LedgerDb.DB_NAME)
        settings = AppSettings.get(context)
        settings.callCaptureEnabled = true
        settings.seenCallsEnabled = true
        settings.autoEntryEnabled = false
        settings.watchAllCallApps = false
        store = SeenCallStore(context)
        repo = LedgerRepository(context)
        // 위치 캐시는 테스트 사이에 남는다 — 앞 테스트의 좌표를 물려받지 않게 비운다 (v1.1.17)
        LastKnownGps.clear()
        // 테스트에서는 콜밭 집계를 보내지 않는다 — 집계 횟수는 전용 테스트에서 센다 (v1.0.51)
        intake = CallIntake(context) { _, _ -> }
    }

    @Test
    fun `v1_1_1 - 법인 후불 0원 배차 콜도 잡은 콜로 장부에 들어간다`() {
        // 로지 배차 탭·콜마너 운행 시작 상세 — 법인콜은 요금이 `0` 으로 보인다
        val zeroAssigned = listOf(
            "로지분할", "배차",
            "출발지", "도착지", "요금",
            "청/후)경기 광주시 삼동", "경기 용인시 수지구 성복동 성복역", "0",
            "후불", "운행 시작"
        )
        settings.autoEntryEnabled = true
        val result = intake.handleScreen(roji, zeroAssigned, now = 2_000_000L)
        assertNotNull("0원 배차 콜을 놓쳤어요", result)
        assertEquals(CallStatus.ASSIGNED, result!!.call.status)
        val ride = result.ride
        assertNotNull("0원 콜이 장부에 안 들어갔어요", ride)
        assertEquals(0, ride!!.gross)
        assertEquals(0, ride.net)
        assertEquals(PaymentType.CARD, ride.payment)
    }

    @Test
    fun `v1_1_1 - 떼던 콜 목록의 0원 콜은 여전히 잡지 않는다`() {
        val zeroDropped = listOf("로지D1", "정자동 → 역삼역", "예상요금 0원", "수락", "거절")
        assertNull(intake.handleScreen(roji, zeroDropped, now = 3_000_000L))
        assertEquals(0, store.count())
    }

    @Test
    fun `기본값은 확인 후 등록 - 배차 콜도 장부에 들어가지 않고 대기로 쌓인다`() {
        val result = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)
        assertNotNull(result)
        assertTrue(result!!.storedNew)
        assertNull(result.ride)
        assertEquals(1, store.count())
        // 운행 기록은 아직 0건 — 사용자가 `장부 등록` 을 눌러야 한다
        assertEquals(0, repo.counts().first)
        val pending = store.pending()
        assertEquals(1, pending.size)
        assertTrue(pending.first().pending)
        assertEquals("정자동", pending.first().fromPlace)
        assertEquals("역삼역", pending.first().toPlace)
        assertEquals(45_000, pending.first().amount)
        assertEquals("kakao", pending.first().programId)
        assertEquals("카카오T 대리", pending.first().programLabel)
    }

    @Test
    fun `장부 등록을 누르면 그때 계산 규칙대로 기록이 된다`() {
        val call = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!.call
        val ride = intake.addToRide(call)!!
        assertEquals(1, repo.counts().first)
        // 카카오T 45,000 받음 → 총매출 56,250 · 수수료 11,250 · 보험 0
        assertEquals(56_250, ride.gross)
        assertEquals(11_250, ride.feeAmount)
        assertEquals(45_000, ride.net)
        assertTrue(store.byId(call.id)!!.autoEntered)
        assertEquals(ride.id, store.byId(call.id)!!.rideId)
        // 두 번 눌러도 두 건이 되지 않는다
        val again = intake.addToRide(store.byId(call.id)!!)!!
        assertEquals(ride.id, again.id)
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `취소한 콜은 무시하면 장부에 들어가지 않는다`() {
        val call = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!.call
        intake.dismiss(call)
        assertFalse(store.byId(call.id)!!.pending)
        assertEquals(0, store.pendingCount())
        assertEquals(0, repo.counts().first)
        // 무시한 뒤 다시 같은 화면을 읽어도 대기로 되살아나지 않는다
        intake.handleScreen(kakao, assignedScreen, now = 1_010_000L)
        assertEquals(0, store.pendingCount())
        assertEquals(0, repo.counts().first)
    }

    @Test
    fun `같은 콜이 화면 갱신으로 다시 잡히면 한 줄만 남고 상태만 올라간다`() {
        intake.handleScreen(kakao, droppedScreen, now = 1_000_000L)
        assertEquals(1, store.count())
        val dropped = store.recent(1).first()
        assertEquals(com.youngsu.daeriledger.data.CallStatus.DROPPED, dropped.status)

        // 10초 뒤 같은 콜이 배차 화면으로 바뀌었다 (배차 화면에는 `수락` 단추가 없다)
        val assignedScreen = listOf(
            "카카오T 대리", "출발", "정자동", "도착", "역삼역", "예상요금 45,000원", "배차완료"
        )
        val second = intake.handleScreen(kakao, assignedScreen, now = 1_010_000L)!!
        assertFalse(second.storedNew)
        assertEquals(1, store.count())
        assertEquals(com.youngsu.daeriledger.data.CallStatus.ASSIGNED, store.byId(dropped.id)!!.status)
        assertEquals(1, store.pendingCount())
    }

    @Test
    fun `1분·10분 뒤 같은 콜을 다시 읽어도 한 건으로 유지된다`() {
        // 사용자: `05:01` 에 뜬 `송도동 → 원천동 38,400원` 이 `05:02` 에 또 쌓였다 — 콜마너 앱이 두 개
        intake.handleScreen(kakao, droppedScreen, now = 1_000_000L)
        assertEquals(1, store.count())

        val again = intake.handleScreen(kakao, droppedScreen, now = 1_000_000L + 61_000L)
        assertNotNull(again)
        assertFalse(again!!.storedNew)
        assertEquals(1, store.count())

        // 10분 뒤 콜마너분할(다른 패키지, 프로그램도 다름)이 같은 콜을 다시 읽어도 한 건
        intake.handleScreen(
            "com.cmnp.dual.smart", droppedScreen,
            now = 1_000_000L + 10 * 60_000L, appLabel = "콜마너분할"
        )
        assertEquals(1, store.count())
    }

    @Test
    fun `30분이 지나면 같은 구간 콜도 새 콜로 쌓인다`() {
        intake.handleScreen(kakao, droppedScreen, now = 1_000_000L)
        intake.handleScreen(kakao, droppedScreen, now = 1_000_000L + 31 * 60_000L)
        assertEquals(2, store.count())
    }

    @Test
    fun `자동 등록을 켜면 배차 콜이 바로 장부에 들어간다`() {
        settings.autoEntryEnabled = true
        val result = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!
        assertNotNull(result.ride)
        assertEquals(1, repo.counts().first)
        assertEquals(0, store.pendingCount())
        val saved = repo.rideById(result.ride!!.id)!!
        assertEquals("정자동", saved.fromPlace)
        assertEquals("역삼역", saved.toPlace)
        assertEquals(56_250, saved.gross)
        // 같은 화면을 다시 읽어도 두 건이 되지 않는다
        intake.handleScreen(kakao, assignedScreen, now = 1_001_000L)
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `자동 등록이 켜져 있어도 떼던 콜의 0원은 넣지 않는다`() {
        settings.autoEntryEnabled = true
        // v1.1.1 — 0원 콜은 **배차·운행 중 상태일 때만** 법인 후불로 살린다.
        //  떴던 콜(수락/거절)의 0원은 장부·목록 어디에도 넣지 않는다
        val screen = listOf("로지D1", "출발", "정자동", "도착", "역삼역", "예상요금 0원", "수락", "거절")
        val result = intake.handleScreen(roji, screen, now = 1_000_000L)
        assertNull(result)
        assertEquals(0, repo.counts().first)
        assertEquals(0, store.count())
    }

    @Test
    fun `감시하지 않는 앱 화면은 읽지 않는다`() {
        val result = intake.handleScreen("com.android.chrome", assignedScreen, now = 1_000_000L)
        assertNull(result)
        assertEquals(0, store.count())
    }

    @Test
    fun `화면 읽기를 끄면 아무것도 저장하지 않는다`() {
        settings.callCaptureEnabled = false
        assertNull(intake.handleScreen(kakao, assignedScreen, now = 1_000_000L))
        assertEquals(0, store.count())
    }

    @Test
    fun `이름으로 자동 감지된 분할 앱도 읽는다`() {
        // 패키지는 낯설고 이름만 `콜마너분할` 인 앱 — 이름을 먼저 얻은 뒤 감시 대상인지 본다 (v1.0.34 버그 수정)
        val pkg = "com.cmnp.dual.smart"
        val screen = listOf("콜마너분할", "출발", "정자동", "도착", "역삼역", "30,000원", "운행 중")
        val result = intake.handleScreen(pkg, screen, now = 1_000_000L, appLabel = "콜마너분할")!!
        assertEquals("정자동", result.call.fromPlace)
        assertTrue(result.call.pending)
        // 이름으로만 잡힌 앱은 프로그램도 이름으로 정해진다
        assertEquals("colmaner", result.call.programId)
        assertEquals("콜마너분할", result.call.programLabel)
    }

    @Test
    fun `이름을 못 얻으면 이름으로만 잡히는 앱은 읽지 않는다`() {
        // 감시 목록에도 없고 패키지 키워드도 없는 앱 — 이름 없이는 콜 앱인지 알 수 없다
        val pkg = "com.example.dual.smart"
        val screen = listOf("콜마너분할", "출발", "정자동", "도착", "역삼역", "30,000원")
        assertNull(intake.handleScreen(pkg, screen, now = 1_000_000L))
        assertEquals(0, store.count())
    }

    @Test
    fun `콜마너 분할 패키지는 이름을 못 읽어도 잡는다`() {
        // v1.0.44 — `cmnp` 는 콜마너 분할판이 쓰는 패키지 낱말이라 이름 없이도 콜 앱이다
        val pkg = "com.cmnp.dual.smart"
        val screen = listOf("출발", "정자동", "도착", "역삼역", "30,000원")
        val result = intake.handleScreen(pkg, screen, now = 1_000_000L)!!
        assertEquals("colmaner", result.call.programId)
        assertEquals("정자동", result.call.fromPlace)
    }

    @Test
    fun `한 화면에 콜 카드가 여러 개면 각각 따로 쌓인다`() {
        val screen = listOf(
            "로지분할",
            "정자동 → 역삼역", "45,000원", "수락",
            "수내역 → 판교역", "32,000원", "수락",
            "태평리 → 동탄", "28,000원", "수락"
        )
        val result = intake.handleScreen(roji, screen, now = 1_000_000L, appLabel = "로지분할")
        assertNotNull(result)
        assertEquals(3, store.count())
        val routes = store.recent(3).map { it.fromPlace }.toSet()
        assertEquals(setOf("정자동", "수내역", "태평리"), routes)
        // 하나도 잡은 콜이 아니다 — 모두 대기 오더 목록의 떴던 콜
        assertEquals(0, store.pendingCount())
    }

    @Test
    fun `떴던 콜 목록은 두 갈래로 나뉜다`() {
        intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)
        // v1.0.37 — 잡은 콜과 같은 구간·금액의 화면이 다시 읽히면 한 줄로 합쳐진다(중복 금지).
        // 두 갈래 조회는 **다른 구간**의 떴던 콜로 확인한다
        intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "수내역 → 판교역", "예상요금 32,000원", "수락", "거절"),
            now = 1_000_000L + 60_001
        )
        val driven = store.search("", 0L, SeenCallStore.Kind.DRIVEN)
        val dropped = store.search("", 0L, SeenCallStore.Kind.DROPPED)
        assertEquals(1, driven.size)
        assertEquals(1, dropped.size)
        assertTrue(driven.first().status.isDriven)
        assertFalse(dropped.first().status.isDriven)
    }

    @Test
    fun `전체 비우기는 목록만 지우고 운행 기록은 남긴다`() {
        val call = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!.call
        intake.addToRide(call)
        store.clear()
        assertEquals(0, store.count())
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `검색어와 기간으로 걸러진다`() {
        intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)
        intake.handleScreen(roji, listOf("로지D1", "출발", "수내역", "도착", "판교역", "20,000원", "배차완료"), now = 2_000_000L)
        val result = store.search("판교", 0L)
        assertEquals(1, result.size)
        assertEquals("수내역", result.first().fromPlace)
        // 1.5초 뒤에 잡힌 콜만 = 판교 콜 하나
        assertEquals(1, store.search("", 1_500_000L).size)
        assertEquals("수내역", store.search("", 1_500_000L).first().fromPlace)
    }

    // ============================================================
    // v1.0.36 — 로지 오더 목록 → 배차 화면 (실기기 제보)
    // ============================================================

    /** 실기기 로지분할 `오더` 탭 — 대기 오더 목록 (배차 아님) */
    private fun rojiWaiting(priceLine: String) = listOf(
        "로지분할", "오더", "배차", "완료", "화면전환", "빠른설정", "거부",
        "3.0",
        "$priceLine/분당야탑동490 → 2태강빌딩",
        "1", "근처기사님수", "거부오더", "보기"
    )

    /** 같은 콜의 배차 화면 — 요금이 제대로 나온다 */
    private fun rojiAssigned(priceLine: String) = listOf(
        "로지분할", "오더", "배차", "완료",
        "40ⓚgo후불/분당야탑동490 → 2태강빌딩", priceLine, "배차완료"
    )

    @Test
    fun `로지 오더 목록의 콜은 잡은 콜이 아니라 떴던 콜로 쌓인다`() {
        val result = intake.handleScreen(roji, rojiWaiting("40ⓚgo후불"), now = 1_000_000L, appLabel = "로지분할")!!
        assertEquals("분당야탑동490", result.call.fromPlace)
        assertEquals("2태강빌딩", result.call.toPlace)
        assertEquals(40_000, result.call.amount)
        assertEquals(com.youngsu.daeriledger.data.CallStatus.DROPPED, result.call.status)
        assertFalse(result.call.pending)
        assertEquals(0, store.pendingCount())
    }

    @Test
    fun `오더에서 잡아 배차 화면으로 넘어가면 같은 줄이 배차로 올라가고 요금이 채워진다`() {
        intake.handleScreen(roji, rojiWaiting("40ⓚgo후불"), now = 1_000_000L, appLabel = "로지분할")
        assertEquals(1, store.count())

        // 5분 뒤 실제 배차 화면 — 화면 요금은 30,000원
        val second = intake.handleScreen(
            roji, rojiAssigned("30,000원"), now = 1_000_000L + 5 * 60_000L, appLabel = "로지분할"
        )!!
        assertFalse("새 줄이 아니라 같은 줄이어야 해요", second.storedNew)
        assertEquals(1, store.count())
        val saved = store.byId(second.call.id)!!
        assertEquals(com.youngsu.daeriledger.data.CallStatus.ASSIGNED, saved.status)
        assertEquals("새로 읽힌 요금으로 덮어써야 해요", 30_000, saved.amount)
        assertEquals(1, store.pendingCount())
    }

    @Test
    fun `오더에서 금액이 비어 있었어도 배차 화면의 요금으로 채운다`() {
        // 오더 목록에 요금 표시가 없는 화면
        val noPrice = listOf(
            "로지분할", "오더", "배차", "완료",
            "분당야탑동490 → 2태강빌딩", "근처기사님수", "거부오더", "보기", "수락"
        )
        // v1.1.1 — 요금 0 인 오더 목록은 잡지 않는다 (떴던 콜에도 안 쌓임)
        assertNull(intake.handleScreen(roji, noPrice, now = 1_000_000L, appLabel = "로지분할"))

        val second = intake.handleScreen(
            roji, rojiAssigned("40,000원"), now = 1_000_000L + 20 * 60_000L, appLabel = "로지분할"
        )!!
        assertEquals(1, store.count())
        assertEquals(40_000, store.byId(second.call.id)!!.amount)
        assertEquals(com.youngsu.daeriledger.data.CallStatus.ASSIGNED, store.byId(second.call.id)!!.status)
    }

    @Test
    fun `오더에서 잡은 콜은 장부 등록 때 배차 화면의 요금으로 계산된다`() {
        intake.handleScreen(roji, rojiWaiting("40ⓚgo후불"), now = 1_000_000L, appLabel = "로지분할")
        val assigned = intake.handleScreen(
            roji, rojiAssigned("30,000원"), now = 1_000_000L + 60_000L, appLabel = "로지분할"
        )!!
        val ride = intake.addToRide(store.byId(assigned.call.id)!!)!!
        assertEquals(30_000, ride.gross)
        assertEquals(6_000, ride.feeAmount)
        assertEquals(1_500, ride.insuranceAmount)
        assertEquals(22_500, ride.net)
    }

    // ============================================================
    // 실제 쓰는 다섯 앱 — 앱 매칭 → 화면 읽기 → 저장 → 수수료·보험 계산까지 한 번에
    // ============================================================

    /** 자동 입력을 켠 뒤 그 앱 화면을 읽어 — 앱 매칭·파싱·저장·계산을 모두 통과했는지 본다 */
    private fun readAsApp(pkg: String, label: String, screen: List<String>): CallIntake.Outcome {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(pkg, screen, now = 1_000_000L, appLabel = label)
        assertNotNull("$label 화면을 읽지 못했어요", outcome)
        assertEquals("$label 콜이 목록에 쌓이지 않았어요", 1, store.count())
        assertEquals("$label 콜이 장부에 들어가지 않았어요", 1, repo.counts().first)
        return outcome!!
    }

    @Test
    fun `카카오T 대리 기사용 - 실수령 45,000원이 총매출 56,250원으로 역산된다`() {
        // 패키지가 `com.kakao.taxi.driver`(스토어 기본과 다른 실제 배포판) + 이름 `카카오 T 대리 기사용`
        val outcome = readAsApp(
            pkg = "com.kakao.taxi.driver",
            label = "카카오 T 대리 기사용",
            screen = listOf("카카오 T 대리 기사용", "출발", "정자동", "도착", "역삼역", "예상요금 45,000원", "카드 | 확정", "배차완료")
        )
        assertEquals("kakao", outcome.call.programId)
        assertEquals(45_000, outcome.call.amount)
        val ride = outcome.ride!!
        assertEquals(56_250, ride.gross)      // 총매출 = 45,000 ÷ (1 − 20%)
        assertEquals(11_250, ride.feeAmount)  // 수수료
        assertEquals(0, ride.insuranceAmount) // 카카오T는 건당 보험료 없음
        assertEquals(45_000, ride.net)        // 손에 쥐는 돈 = 실수령액
    }

    @Test
    fun `TMAP 대리 기사님 - 요금에 원이 없어도 읽고 총매출을 역산한다`() {
        val outcome = readAsApp(
            pkg = "com.skt.tmap.driver",
            label = "TMAP 대리 기사님",
            // v1.1.33 — 티맵 현금 콜은 역산하지 않으므로, 역산을 확인하는 이 후불 화면에는 `후불` 표시를 둔다
            screen = listOf("TMAP 대리 기사님", "출발지: 수내역 2번 출구", "도착지: 판교역", "요금 45,000", "후불", "운행 중")
        )
        assertEquals("tmap", outcome.call.programId)
        assertEquals(PaymentType.CARD, outcome.call.payment)
        assertEquals("수내역 2번 출구", outcome.call.fromPlace)
        assertEquals("판교역", outcome.call.toPlace)
        assertEquals(45_000, outcome.call.amount)
        val ride = outcome.ride!!
        assertEquals(56_250, ride.gross)
        assertEquals(11_250, ride.feeAmount)
        assertEquals(0, ride.insuranceAmount)
        assertEquals(45_000, ride.net)
    }

    @Test
    fun `로지 - 분할 앱 이름과 하이픈 구간도 잡는다`() {
        val outcome = readAsApp(
            pkg = "com.logisoft.Logi4",
            label = "로지분할",
            screen = listOf("로지분할", "정자동 - 역삼역", "45,000원", "배차완료")
        )
        assertEquals("roji", outcome.call.programId)
        assertEquals("정자동", outcome.call.fromPlace)
        assertEquals("역삼역", outcome.call.toPlace)
        val ride = outcome.ride!!
        // 로지는 화면 금액이 총매출 — 20% 수수료 + 건당 보험료 1,500원
        assertEquals(45_000, ride.gross)
        assertEquals(9_000, ride.feeAmount)
        assertEquals(1_500, ride.insuranceAmount)
        assertEquals(34_500, ride.net)
    }

    @Test
    fun `로지D1 - 기본 목록의 패키지도 그대로 잡는다`() {
        val outcome = readAsApp(
            pkg = "com.logisoft.Logi4",
            label = "로지D1",
            screen = listOf("로지D1", "출발", "수내역", "도착", "판교역", "20,000원", "배차완료")
        )
        assertEquals("roji", outcome.call.programId)
        assertEquals(20_000, outcome.call.amount)
        assertEquals(4_000, outcome.ride!!.feeAmount)
        assertEquals(1_500, outcome.ride!!.insuranceAmount)
        assertEquals(14_500, outcome.ride!!.net)
    }

    @Test
    fun `카카오T - 포인트로 보여 주는 36,000P 도 실수령액으로 역산한다`() {
        // 사용자: "카카오핸들티맭은 포인트로 나오잖아"
        val outcome = readAsApp(
            pkg = "com.kakao.wheel.driver",
            label = "카카오T 대리",
            screen = listOf("카카오T 대리", "출발", "정자동", "도착", "역삼역", "36,000P", "배차완료")
        )
        assertEquals("kakao", outcome.call.programId)
        assertEquals(36_000, outcome.call.amount)
        val ride = outcome.ride!!
        assertEquals(45_000, ride.gross)      // 36,000 ÷ 0.8
        assertEquals(9_000, ride.feeAmount)
        assertEquals(0, ride.insuranceAmount)
        assertEquals(36_000, ride.net)
    }

    @Test
    fun `핸들포유는 콜 화면을 읽지 않는다`() {
        // v1.0.45 — FLAG_SECURE 로 콜 목록 글자를 안 내줘 감지에서 뺐다 (사용자: "핸들은 그럼 앱 감지에서 빼자")
        val screen = listOf("기사님 핸들포유", "출발", "정자동", "도착", "역삼역", "28,000 포인트", "운행완료")
        assertFalse(settings.isWatchedApp("com.handleforyou.driver2", "기사님 핸들포유"))
        assertNull(intake.handleScreen("com.handleforyou.driver2", screen, now = 1_000_000L, appLabel = "기사님 핸들포유"))
        assertNull(intake.handleScreen("com.handle4u.driver", screen, now = 1_000_000L, appLabel = "핸들포유 기사용"))
        assertEquals(0, store.count())
    }

    @Test
    fun `티맵 - 32,000P 를 읽고 실수령액으로 역산한다`() {
        val outcome = readAsApp(
            pkg = "com.tmapmobility.drive.driver",
            label = "TMAP 대리 기사님",
            screen = listOf("TMAP 대리 기사님", "출발", "수내역", "도착", "판교역", "32,000P", "운행 중")
        )
        assertEquals("tmap", outcome.call.programId)
        assertEquals(32_000, outcome.call.amount)
        assertEquals(40_000, outcome.ride!!.gross)
        assertEquals(8_000, outcome.ride!!.feeAmount)
        assertEquals(32_000, outcome.ride!!.net)
    }

    @Test
    fun `보유 포인트 잔액은 콜 요금이 아니다`() {
        settings.autoEntryEnabled = true
        // 지갑 잔액 화면 — 요금이 없으므로 장부에 넣지 않고, 콜 카드도 아니다
        val screen = listOf("카카오T 대리", "보유 포인트 150,000P", "출금가능 120,000P")
        assertNull(intake.handleScreen(kakao, screen, now = 1_000_000L, appLabel = "카카오T 대리"))
        assertEquals(0, store.count())
        assertEquals(0, repo.counts().first)
    }

    @Test
    fun `콜마너 - 현금 요금에 원이 없어도 읽는다`() {
        val outcome = readAsApp(
            pkg = "com.callmanerdriver2sharp1",
            label = "콜마너",
            screen = listOf("콜마너", "출발 태평리", "도착 동탄", "현금 32,000", "운행 중")
        )
        assertEquals("colmaner", outcome.call.programId)
        assertEquals("태평리", outcome.call.fromPlace)
        assertEquals("동탄", outcome.call.toPlace)
        assertEquals(32_000, outcome.call.amount)
        val ride = outcome.ride!!
        assertEquals(32_000, ride.gross)
        assertEquals(6_400, ride.feeAmount)
        assertEquals(1_500, ride.insuranceAmount)
        assertEquals(24_100, ride.net)
    }

    @Test
    fun `콜마너1 2 3 새 2줄 콜리스트는 모두 콜마너 프로그램의 떴던 콜 3건으로 들어간다`() {
        // 사용자 확인(2027-01-02): `"콜마너1도업데이트됐어"` — 새 2줄 콜리스트는 콜마너1·2·3 공통 모양이다.
        // 파서는 화면 글자만 보므로 패키지·표시 이름과 상관없이 같은 3건을 읽고, 프로그램은 모두 콜마너(colmaner)로 묶인다.
        val header = "(1열) 거리 요금 출발지 (2열) 운행시간 도착지"
        val screen = listOf(
            "정자역4번출입구 | 잔액 14,000원 자동", "최신", "10km", "일반 설정", header,
            "9.7 현금20K 상대원동 왕십리곱창", "17분 (성남시수정구)위례35단지",
            "5.2 현금20K 운중동정선한우", "21분 (용인시수지구)용인신봉동.동일하",
            "9.5 현금25K 스틱)문형동참숯구이아리아리", "24분 (성남시수정구)성남태평동.탄리사",
            "예약콜^", "정자역4번출입구 | 잔액 79,247원 자동", "최신", "5km", "일반 설정", header, "조회중"
        )
        val variants = listOf(
            Triple("com.callmanerdriver2sharp1", "콜마너", "콜마너"),
            Triple("com.callmanerdriver2sharp1", "콜마너1", "콜마너"),
            Triple("com.callmanerdriver2sharp2", "콜마너2", "콜마너2"),
            Triple("com.callmanerdriver2sharp3", "콜마너3", "콜마너3"),
            Triple("com.cmnp.dual", "콜마너분할", "콜마너분할")
        )
        variants.forEach { (pkg, label, expectedLabel) ->
            store.clear()
            val outcome = intake.handleScreen(pkg, screen, now = 1_000_000L, appLabel = label)
            val stored = store.recent()
            assertEquals("$label 콜 3건이 저장돼야 해요: ${stored.map { it.fromPlace }}", 3, stored.size)
            assertTrue("$label 프로그램은 모두 콜마너여야 해요: ${stored.map { it.programId }}", stored.all { it.programId == "colmaner" })
            assertEquals("$label 프로그램 이름", expectedLabel, stored.first().programLabel)
            assertTrue("$label 콜은 모두 떴던 콜이어야 해요: ${stored.map { it.status }}", stored.all { it.status == CallStatus.DROPPED })
            assertEquals("$label 떴던 콜은 장부에 들어가면 안 돼요", 0, repo.counts().first)
            assertEquals("$label 첫 콜 출발지", "상대원동 왕십리곱창", outcome!!.call.fromPlace)
        }
    }

    @Test
    fun `콜마너분할 - 낯선 패키지도 이름으로 콜마너에 묶인다`() {
        val outcome = readAsApp(
            pkg = "com.cmnp.dual.smart",
            label = "콜마너분할",
            screen = listOf("콜마너분할", "정자동 ~ 역삼역", "4.5만원", "운행완료")
        )
        assertEquals("colmaner", outcome.call.programId)
        assertEquals("정자동", outcome.call.fromPlace)
        assertEquals("역삼역", outcome.call.toPlace)
        assertEquals(45_000, outcome.call.amount)
        assertEquals(com.youngsu.daeriledger.data.CallStatus.COMPLETED, outcome.call.status)
        assertEquals(9_000, outcome.ride!!.feeAmount)
        assertEquals(34_500, outcome.ride!!.net)
    }

    @Test
    fun `핸들 수수료 계산은 그대로 남는다`() {
        // 화면은 안 읽지만 수수료 계산(handle 플랫폼)은 예전 그대로 — 조건만 직접 넣어 확인한다
        val terms = intake.termsFor("handle")
        val ride = AutoRideBuilder.build(
            terms = terms,
            amount = 45_000,
            capturedAt = 1_000_000L,
            fromPlace = "정자동",
            viaPlace = "",
            toPlace = "역삼역",
            cutoffHour = 12
        )
        assertEquals("handle", ride.platformId)
        assertEquals(1_500, ride.insuranceAmount)
        assertEquals(56_250, ride.gross)
        assertEquals(43_500, ride.net)
    }

    // ============================================================
    // 읽으면 안 되는 화면 — 대리장부 자신·가톡 앱, 홈·메신저·브라우저
    // ============================================================

    @Test
    fun `대리장부 자신과 가톡 앱의 매출 화면은 떴던 콜로 잡지 않는다`() {
        // 실제로 일어났던 일: 대리장부의 어제 매출(`태평리 → 동탄` · `총수입 348,100원`)이 콜로 잡혔다
        val daeriToday = listOf(
            "11월 30일 (월)", "오늘 총수입", "0원", "태평리 → 동탄", "총수입 348,100원", "오늘 운행 1건"
        )
        listOf("com.youngsu.daeriledger", "com.youngsu.daeriledger.pro").forEach { pkg ->
            assertFalse(settings.isWatchedApp(pkg, "대리장부"))
            assertNull(intake.handleScreen(pkg, daeriToday, now = 1_000_000L, appLabel = "대리장부"))
        }
        assertEquals(0, store.count())
    }

    @Test
    fun `어떤 설정으로도 대리장부 가족 앱은 읽지 않는다`() {
        // v1.0.44 — 자동 감지·모든 앱 인식 어느 길로도 가족 앱은 열리지 않는다
        settings.watchAllCallApps = true
        assertFalse(settings.isWatchedApp("com.youngsu.daeriledger", "대리장부"))
        assertFalse(settings.isWatchedApp("com.youngsu.daeriledger.pro", "대리장부 Pro"))
        assertFalse(settings.isWatchedApp("com.youngsu.somefuture", "대리장부 미래"))
    }

    @Test
    fun `홈화면·시스템UI·메신저·브라우저는 모든 앱 인식을 켜도 읽지 않는다`() {
        settings.watchAllCallApps = true
        val blocked = listOf(
            "com.sec.android.app.launcher" to "One UI 홈",
            "com.android.systemui" to "시스템 UI",
            "com.kakao.talk" to "카카오톡",
            "com.android.settings" to "설정",
            "com.google.android.apps.messaging" to "Messages",
            "com.samsung.android.messaging" to "메시지"
        )
        blocked.forEach { (pkg, label) ->
            assertFalse("$label 은 읽으면 안 돼요", settings.isWatchedApp(pkg, label))
        }
        // 실제로 잡혔던 홈 화면의 알림 미리보기
        val homeScreen = listOf(
            "One UI 홈", "오!! '떴던 콜 1건 (태평리 → 동탄)' 잡혔어요!!", "348,100원", "태평리 → 동탄", "대리장부 · 대리"
        )
        assertNull(
            intake.handleScreen("com.sec.android.app.launcher", homeScreen, now = 1_000_000L, appLabel = "One UI 홈")
        )
        assertEquals(0, store.count())
    }

    @Test
    fun `모든 앱 인식을 꺼 둔 기기는 한 번만 자동으로 꺼진다`() {
        settings.watchAllCallApps = true
        settings.turnOffWatchAllOnce()
        assertFalse(settings.watchAllCallApps)
        // 두 번째는 이미 꺼 두었으니 다시 건드리지 않는다 (사용자가 코드로 다시 켈 수는 있다)
        settings.watchAllCallApps = true
        settings.turnOffWatchAllOnce()
        assertTrue(settings.watchAllCallApps)
    }

    @Test
    fun `옛 저장값에 모든 앱 인식이 켜진 채 남아 있어도 시스템 UI는 읽지 않는다`() {
        // v1.0.33 에서 스위치를 켰던 기기: SharedPreferences 에 true 가 그대로 살아 있다
        settings.watchAllCallApps = true
        assertFalse(settings.isWatchedApp("com.android.systemui", "시스템 UI"))
        assertFalse(settings.isWatchedApp("com.sec.android.app.launcher", "One UI 홈"))
        assertFalse(settings.isWatchedApp("com.example.random.app", "아무 앱"))
        assertNull(
            intake.handleScreen(
                "com.android.systemui",
                listOf(
                    "시스템 UI",
                    "[Web발신] 이영수님이름방송 → 미납금상환촉구요청 275,650원",
                    "275,650원",
                    "278,650원"
                ),
                now = 1_000_000L,
                appLabel = "시스템 UI"
            )
        )
        assertEquals(0, store.count())
    }
    // ============================================================ v1.0.38
    // 실기기: 로지 3단 분할에서 잡지 않은 오더가 `잡은 콜` + 자동 입력으로 쌓이던 문제

    @Test
    fun `예전에 켜 둔 배차되면 자동 입력은 한 번 꺼져 잡은 콜에만 쌓인다`() {
        // 실기기에는 `auto_entry_enabled = true` 가 남아 있었다 — 기본값이 꺼짐이어도 이미 켜진 폰은 그대로다
        // (업데이트 전 폰을 흉내 낸다 — 앱을 새로 켠 기기라 한 번 끄기 표시가 아직 없다)
        context.getSharedPreferences("daeri_settings", Context.MODE_PRIVATE)
            .edit().remove("auto_entry_off_v1038").apply()
        settings.autoEntryEnabled = true
        settings.turnOffAutoEntryOnce()
        assertFalse("한 번은 강제로 꺼야 해요", settings.autoEntryEnabled)

        val result = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!
        assertNull("자동 등록이 되면 안 돼요", result.ride)
        assertEquals(0, repo.counts().first)
        assertEquals("잡은 콜 (대기)에만 올라가요", 1, store.pendingCount())

        // 사용자가 설정에서 다시 켜면 그때부터는 동작한다 — 두 번째 호출은 건드리지 않는다
        settings.autoEntryEnabled = true
        settings.turnOffAutoEntryOnce()
        assertTrue("사용자가 다시 켠 값은 유지해요", settings.autoEntryEnabled)
    }

    @Test
    fun `로지 오더 목록은 잡은 콜로 올라가지 않고 자동 등록도 되지 않는다`() {
        // 사용자: "잡은 콜로 떴는데, 난 잡지 않았거든"
        // `거리 | 출발지 | 도착지` 표 머리 + `탐색`·`기본순서`·`자동배차` 가 있는 `오더` 탭
        val orderList = listOf(
            "로지분할", "정산", "메뉴", "환경설정",
            "오더", "배차", "완료", "화면전환", "빠른설정", "거부",
            "자동배차", "탐색", "기본순서", "요금/거리",
            "거리", "출발지", "도착지",
            "1.3", "20ⓚ즉후/20:20출/금곡동 식구", "정자동 동양파라곤3단지아파트"
        )
        // 예전 기기처럼 자동 입력이 켜진 채로 읽혀도 잡은 콜·기록이 되면 안 된다
        settings.autoEntryEnabled = true
        settings.turnOffAutoEntryOnce()
        settings.autoEntryEnabled = true // 사용자가 일부러 켠 상태에서도 상태가 떴던 콜이면 넣지 않는다

        val result = intake.handleScreen(roji, orderList, now = 1_000_000L)!!
        assertEquals(CallStatus.DROPPED, result.call.status)
        assertNull(result.ride)
        assertEquals(0, repo.counts().first)
        assertEquals(0, store.pendingCount())
        assertEquals(1, store.count())
    }

    @Test
    fun `같은 콜이 금액만 다르게 여러 번 읽혀도 떴던 콜 한 줄로 남는다`() {
        // 실기기: `20:20출 / 금곡동 식구 → 정자동 동양파라곤3단지아파트` 가 40,000원·45,000원으로 네 줄 쌓였다
        settings.autoEntryEnabled = false
        val fromList = listOf("로지분할", "20:20출/금곡동 식구 → 정자동 동양파라곤3단지아파트", "40,000원")
        val fromPopup = listOf("로지분할", "금곡동 식구 → 정자동 동양파라곤3단지아파트", "45,000원")

        intake.handleScreen(roji, fromList, now = 1_000_000L)
        intake.handleScreen(roji, fromPopup, now = 1_030_000L)
        intake.handleScreen(roji, fromPopup, now = 1_060_000L)

        assertEquals("같은 구간은 한 줄이어야 해요", 1, store.count())
        val only = store.recent(1).first()
        assertEquals("금곡동 식구", only.fromPlace)
        assertEquals("정자동 동양파라곤3단지아파트", only.toPlace)
        assertEquals("최근에 읽힌 요금으로 맞춰요", 45_000, only.amount)
        assertEquals(0, repo.counts().first)
    }

    // ============================================================ v1.0.39
    // 실기기: 로지 3단 분할 — `배차` 창에서 잡은 콜이 `잡은 콜` 에 들어오지 않던 문제

    /** 실기기 로지 `배차` 창 — 표 머리 `출발지 | 도착지 | 요금`, 행 `즉후/22:20출/30k` | `[21:50]신림동1730번지/` | `70` */
    private val rojiAssignedPane = listOf(
        "출발지", "도착지", "요금",
        "즉후/22:20출/30k", "[21:50]신림동1730번지/", "70"
    )

    @Test
    fun `로지 배차 창의 콜은 요금 칸 그대로 잡은 콜에 들어온다`() {
        // 사용자: "내가 지금 잡은 콜인데, 잡은 콜에 입력이 안 되네. 이거 도저히 방법이 없는 건가?"
        val result = intake.handleScreen(roji, rojiAssignedPane, now = 1_000_000L, appLabel = "로지분할")!!
        assertEquals("즉후/22:20출/30k", result.call.fromPlace)
        assertEquals("신림동1730번지/", result.call.toPlace)
        // 출발지 글자 속 `30k`(30,000원)가 아니라 요금 칸 `70` = 70,000원
        assertEquals(70_000, result.call.amount)
        assertEquals(CallStatus.ASSIGNED, result.call.status)
        assertTrue("잡은 콜 (대기)에 올라와야 해요", result.call.pending)
        assertEquals(1, store.pendingCount())
        assertEquals("자동 등록은 되지 않아요", 0, repo.counts().first)
    }

    @Test
    fun `로지 3단 분할 - 오더 창과 배차 창을 따로 읽으면 잡은 콜 한 건만 올라온다`() {
        // 창 단위로 읽으면 오더 창의 `탐색`·`자동배차` 가 배차 표를 덮어쓰지 않는다 (v1.0.39)
        val orderPane = listOf(
            "로지분할", "오더", "배차", "완료", "자동배차", "탐색", "기본순서", "요금/거리",
            "거리", "출발지", "도착지",
            "1.3", "20ⓚ즉후/20:20출/금곡동 식구", "정자동 동양파라곤3단지아파트"
        )
        intake.handleScreen(roji, orderPane, now = 1_000_000L, appLabel = "로지분할")
        intake.handleScreen(roji, rojiAssignedPane, now = 1_000_600L, appLabel = "로지분할")

        assertEquals(2, store.count())
        assertEquals("잡은 콜은 배차 표 한 건뿐이어야 해요", 1, store.pendingCount())
        val pending = store.pending().first()
        assertEquals("신림동1730번지/", pending.toPlace)
        assertEquals(70_000, pending.amount)
    }

    // ============================================================ v1.0.40
    // 실기기: 01:13 카카오T 콜이 `오늘 운행` 에 1분 차이로 두 건 들어갔다

    /** 실기기 `오늘 운행` 에 1분 차이로 두 번 들어간 그 콜 — 목록 화면에서 읽은 줄 */
    private fun cheongdamListRow(at: Long) = SeenCall(
        capturedAt = at,
        programId = "kakao",
        programLabel = "카카오T 대리",
        fromPlace = "청담동",
        toPlace = "신현동",
        amount = 35_200,
        // 화면이 `실수익 35,200원` 으로 차감 후 금액을 보여 준 카카오T 후불 콜 (v1.0.65)
        payment = PaymentType.CARD,
        status = CallStatus.ASSIGNED
    )

    /** 같은 콜 — 상세 화면에서는 도착지가 번지까지 나온다 */
    private fun cheongdamDetailRow(at: Long) = SeenCall(
        capturedAt = at,
        programId = "kakao",
        programLabel = "카카오T 대리",
        fromPlace = "청담동",
        toPlace = "경기 광주시 신현동 504-13",
        amount = 35_200,
        // 화면이 `실수익 35,200원` 으로 차감 후 금액을 보여 준 카카오T 후불 콜 (v1.0.65)
        payment = PaymentType.CARD,
        status = CallStatus.COMPLETED
    )

    @Test
    fun `실기기 제보 - 목록과 상세의 주소가 달라 두 줄이 되어도 장부에는 한 건만 들어간다`() {
        // 사용자 화면: `01:13 청담동 → 신현동` · `01:14 청담동 → 신현동` 이 똑같이 44,000원(실수익 35,200원)
        val base = 1_000_000L
        val idA = store.insert(cheongdamListRow(base))
        val idB = store.insert(cheongdamDetailRow(base + 60_000L))

        val first = intake.addToRide(store.byId(idA)!!)!!
        val second = intake.addToRide(store.byId(idB)!!)!!

        assertEquals("장부에는 한 건만 들어가야 해요", 1, repo.counts().first)
        assertEquals("같은 기록을 돌려줘야 해요", first.id, second.id)
        // 카카오T 실수령 35,200원 → 총매출 44,000 · 수수료 8,800 · 실수익 35,200 (제보 화면 그대로)
        assertEquals(44_000, first.gross)
        assertEquals(8_800, first.feeAmount)
        assertEquals(35_200, first.net)
        // 두 줄 모두 같은 기록에 걸린다 — 다시 눌러도 새 기록이 생기지 않는다
        assertEquals(first.id, store.byId(idA)!!.rideId)
        assertEquals(first.id, store.byId(idB)!!.rideId)
        assertTrue(store.byId(idB)!!.autoEntered)
        assertEquals(first.id, intake.addToRide(store.byId(idB)!!)!!.id)
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `목록과 상세에서 읽은 같은 콜은 떴던 콜에도 한 줄로 남는다`() {
        val base = 1_000_000L
        val listScreen = listOf("카카오T 대리", "출발", "청담동", "도착", "신현동", "35,200원", "배차완료")
        val detailScreen = listOf(
            "카카오T 대리", "출발", "청담동", "도착", "경기 광주시 신현동 504-13", "35,200원", "배차완료"
        )
        intake.handleScreen(kakao, listScreen, now = base)
        val second = intake.handleScreen(kakao, detailScreen, now = base + 60_000L)!!

        assertFalse("같은 콜은 새 줄이 아니어야 해요", second.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, store.pendingCount())
        assertEquals(35_200, store.byId(second.call.id)!!.amount)
    }

    @Test
    fun `같은 요금이라도 동이 다르면 따로 넣는다`() {
        val base = 1_000_000L
        val idA = store.insert(cheongdamListRow(base))
        // 같은 플랫폼·같은 요금이지만 도착지 동이 `신림동` — 다른 콜이다
        val idB = store.insert(cheongdamListRow(base + 60_000L).copy(toPlace = "관악구 신림동 12-3"))

        val first = intake.addToRide(store.byId(idA)!!)!!
        val second = intake.addToRide(store.byId(idB)!!)!!

        assertEquals(2, repo.counts().first)
        assertTrue(first.id != second.id)
    }

    @Test
    fun `같은 동·같은 요금이어도 24시간 넘게 떨어지면 두 번 운행한 것으로 넣는다`() {
        // 야간에 같은 곳으로 두 번 모셔다 주는 일은 실제로 있다 — 하루가 벌어지면 따로 남긴다
        val base = 1_000_000L
        val idA = store.insert(cheongdamListRow(base))
        val idB = store.insert(cheongdamDetailRow(base + 24 * 60 * 60_000L + 60_000L))

        intake.addToRide(store.byId(idA)!!)
        intake.addToRide(store.byId(idB)!!)

        assertEquals(2, repo.counts().first)
    }

    // ============================================================ v1.0.41
    // 실기기: 02:07~02:10 — 도착지가 `경기 용인시 처인구 ...` 로 잘려 같은 콜이 1분 간격 네 건 등록됐다

    /** 제보 화면 그대로 — 버전대리는 `분당동 → 경기 용인시 처인구 ...` 35,500원 */
    private fun yonginTruncatedRow(at: Long, toPlace: String = "경기 용인시 처인구 ...") = SeenCall(
        capturedAt = at,
        programId = "kakao",
        programLabel = "카카오T 대리",
        fromPlace = "분당동",
        toPlace = toPlace,
        amount = 35_500,
        status = CallStatus.COMPLETED
    )

    @Test
    fun `실기기 제보 - 말줄임 주소 콜을 네 번 등록해도 장부에는 한 건만 들어간다`() {
        val base = 1_000_000L
        val ids = (0..3).map { minute ->
            store.insert(yonginTruncatedRow(base + minute * 60_000L))
        }
        val rides = ids.map { id -> intake.addToRide(store.byId(id)!!)!! }

        assertEquals("1분 간격 네 번을 눌렀어도 기록은 한 건이어야 해요", 1, repo.counts().first)
        assertTrue("모두 같은 기록을 가리켜야 해요", rides.map { it.id }.toSet().size == 1)
        assertTrue(ids.all { store.byId(it)!!.rideId == rides.first().id })
    }

    @Test
    fun `말줄임 주소와 번지까지 나온 주소는 장부에서 한 건으로 합친다`() {
        val base = 1_000_000L
        val idA = store.insert(yonginTruncatedRow(base))
        val idB = store.insert(yonginTruncatedRow(base + 60_000L, toPlace = "경기 용인시 처인구 역북동 123"))

        val first = intake.addToRide(store.byId(idA)!!)!!
        val second = intake.addToRide(store.byId(idB)!!)!!

        assertEquals(1, repo.counts().first)
        assertEquals(first.id, second.id)
    }

    @Test
    fun `말줄임 주소라도 다른 곳으로 가는 콜은 따로 넣는다`() {
        val base = 1_000_000L
        val idA = store.insert(yonginTruncatedRow(base))
        val idB = store.insert(yonginTruncatedRow(base + 60_000L, toPlace = "경기 성남시 분당구 정자동 12-3"))

        intake.addToRide(store.byId(idA)!!)
        intake.addToRide(store.byId(idB)!!)

        assertEquals(2, repo.counts().first)
    }

    // ============================================================ v1.0.46
    // 사용자: `"자동 등록을 켜 놓으면 같은 콜이 1분 뒤 두 번 등록된다"`
    //        `"떴던 콜 25개 · 잡은 콜 10개 상한으로 순차적으로 지우면서 입력"`

    @Test
    fun `v1_0_46 - 자동 등록 상태에서 61초 뒤 같은 배차 화면을 다시 읽어도 한 건이다`() {
        settings.autoEntryEnabled = true
        val first = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!
        assertEquals(1, repo.counts().first)
        assertEquals(1, store.count())

        // 배차 화면에 1분 넘게 미무른 뒤 같은 화면을 다시 읽었다 — 예전에는 여기서 두 번째로 들어갔다
        val again = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L + 61_000L)!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", again.storedNew)
        assertNull("같은 콜인데 장부에 또 들어갔어요", again.ride)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)

        // 24시간이 지나 같은 구간·같은 요금 화면이 또 읽히면 새 콜로 남는다 (v1.0.51 창 확대)
        intake.handleScreen(kakao, assignedScreen, now = 1_000_000L + 24 * 60 * 60_000L + 60_000L)
        assertEquals(2, store.count())
    }

    @Test
    fun `v1_0_46 - 잡은 콜 줄을 지우고 화면을 다시 읽어도 장부에 다시 들어가지 않는다`() {
        settings.autoEntryEnabled = true
        val first = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!
        val rideId = first.ride!!.id
        assertEquals(1, repo.counts().first)

        // 사용자가 `잡은 콜` 목록에서 그 줄을 지웠다
        store.delete(first.call.id)
        assertEquals(0, store.count())

        // 화면을 다시 읽었다 — 장부에 이미 있는 콜이므로 목록에도, 장부에도 새로 넣지 않는다
        val again = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L + 120_000L)!!
        assertFalse("지운 줄이 다시 목록에 들어왔어요", again.storedNew)
        assertEquals(rideId, again.ride!!.id)
        assertEquals(0, store.count())
        assertEquals(1, repo.counts().first)
        assertTrue(again.call.autoEntered)
    }

    @Test
    fun `v1_0_46 - 자동 등록이 꺼져 있으면 지운 콜은 다시 잡은 콜로 들어온다`() {
        settings.autoEntryEnabled = false
        val first = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)!!
        store.delete(first.call.id)

        // 장부에 아직 안 들어갔다 — 사용자가 등록 여부를 정해야 하므로 다시 세워 준다
        val again = intake.handleScreen(kakao, assignedScreen, now = 1_000_000L + 120_000L)!!
        assertTrue(again.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, store.pendingCount())
        assertEquals(0, repo.counts().first)
    }

    @Test
    fun `v1_0_46 - 떴던 콜 40개·잡은 콜 10개 상한을 목록에서 지킨다`() {
        // 화면을 계속 읽어도 목록이 무한정 길어지지 않는다
        repeat(SeenCallStore.MAX_DROPPED_ROWS + 5) { index ->
            store.insert(
                SeenCall(
                    capturedAt = 1_000L + index, programId = "kakao", programLabel = "카카오T 대리",
                    fromPlace = "뜬$index", viaPlace = "", toPlace = "도착$index", amount = 20_000 + index,
                    status = CallStatus.DROPPED
                )
            )
        }
        repeat(SeenCallStore.MAX_DRIVEN_ROWS + 4) { index ->
            store.insert(
                SeenCall(
                    capturedAt = 900_000L + index, programId = "kakao", programLabel = "카카오T 대리",
                    fromPlace = "잡은$index", viaPlace = "", toPlace = "도착$index", amount = 30_000 + index,
                    status = CallStatus.COMPLETED
                )
            )
        }
        assertEquals(SeenCallStore.MAX_DROPPED_ROWS, store.search("", 0L, SeenCallStore.Kind.DROPPED).size)
        assertEquals(SeenCallStore.MAX_DRIVEN_ROWS, store.search("", 0L, SeenCallStore.Kind.DRIVEN).size)
        assertEquals(
            SeenCallStore.MAX_DROPPED_ROWS + SeenCallStore.MAX_DRIVEN_ROWS,
            store.count()
        )
    }

    // ============================================================ v1.0.47
    // 실기기: 운행 중(10분~30분 뒤) 배차 화면 재인식 시 중복 등록 방지 (60분 창)

    @Test
    fun `v1_0_47 - 운행 중 18분 뒤 배차 화면을 다시 읽어도 장부에 중복으로 들어가지 않는다`() {
        settings.autoEntryEnabled = true
        val base = 10_000_000L
        val first = intake.handleScreen(kakao, assignedScreen, now = base)!!
        assertEquals(1, repo.counts().first)
        val firstRideId = first.ride?.id

        // 18분 뒤 (22:42 -> 23:00 실기기 상황: 10분 창 시절에는 2번째로 들어갔음)
        val after18m = intake.handleScreen(kakao, assignedScreen, now = base + 18 * 60_000L)!!
        assertFalse(after18m.storedNew)
        assertEquals(1, repo.counts().first)
        // 이미 장부에 들어간 콜이라 이번 화면에서는 새 기록을 만들지 않는다 (알림도 다시 띄우지 않는다)
        assertNotNull(firstRideId)
        assertNull(after18m.ride)

        // 50분 뒤에도 여전히 같은 운행으로 인식
        val after50m = intake.handleScreen(kakao, assignedScreen, now = base + 50 * 60_000L)!!
        assertFalse(after50m.storedNew)
        assertEquals(1, repo.counts().first)
    }

    // ============================================================ v1.0.51
    // 사용자: 중복 방지 창을 24시간으로 늘리고, 그 사이 다른 콜을 잡았으면 이전 콜 차단을 풀어 달라

    // ============================================================ v1.0.51
    // 사용자: `"떴던 콜 자료도 자동으로 콜밭 핫플레이스에 수집되게 해 줘"`

    // ============================================================ v1.0.53
    // 사용자: `"떴던 콜이 너무 많아 서버 한도가 걱정된다 — 잡은 콜만 올려 줘"`

    @Test
    fun `v1_0_53 - 떴던 콜은 폰 안 목록에만 남고 서버 집계로 가지 않는다`() {
        val sent = ArrayList<SeenCall>()
        val counting = CallIntake(context) { call, _ -> sent.add(call) }

        val result = counting.handleScreen(kakao, droppedScreen, now = 1_000_000L)!!
        assertTrue("떴던 콜은 목록에 그대로 남아야 해요", result.storedNew)
        assertEquals(1, store.count())
        assertEquals("정자동", result.call.fromPlace)
        assertEquals("떴던 콜을 서버로 보냈어요", 0, sent.size)

        // 다른 떴던 콜도 마찬가지
        val otherDropped = listOf("로지D1", "정자동 → 수내역", "예상요금 38,000원", "수락", "거절")
        counting.handleScreen(kakao, otherDropped, now = 1_040_000L)
        assertEquals(2, store.count())
        assertEquals("떴던 콜을 서버로 보냈어요", 0, sent.size)
    }

    @Test
    fun `v1_0_53 - 잡은 콜만 콜밭 집계로 한 번 보낸다`() {
        val sent = ArrayList<SeenCall>()
        val counting = CallIntake(context) { call, _ -> sent.add(call) }

        counting.handleScreen(kakao, assignedScreen, now = 1_000_000L)
        assertEquals("잡은 콜은 한 번 보내야 해요", 1, sent.size)
        assertEquals("정자동", sent.first().fromPlace)

        // 같은 콜이 화면 갱신으로 다시 읽혔다 — 중복으로 걸러진 콜은 집계로 보내지 않는다
        counting.handleScreen(kakao, assignedScreen, now = 1_020_000L)
        assertEquals("같은 콜을 다시 읽었는데 또 보냈어요", 1, sent.size)

        // 다른 잡은 콜은 새로 한 번
        counting.handleScreen(kakao, otherAssignedScreen, now = 1_040_000L)
        assertEquals(2, sent.size)
    }

    @Test
    fun `v1_0_53 - 떴던 콜이 나중에 배차로 올라오면 그때 한 번 보낸다`() {
        val sent = ArrayList<SeenCall>()
        val counting = CallIntake(context) { call, _ -> sent.add(call) }

        val dropped = counting.handleScreen(kakao, droppedScreen, now = 1_000_000L)!!
        assertEquals("아직 잡지 않은 콜은 보내지 않는다", 0, sent.size)

        // 같은 콜(정자동 → 역삼역 45,000원)이 배차 화면으로 바뀌었다
        val assigned = counting.handleScreen(kakao, assignedScreen, now = 1_050_000L)!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", assigned.storedNew)
        assertEquals(dropped.call.id, assigned.call.id)
        assertEquals("잡은 순간 한 번 보내야 해요", 1, sent.size)
        assertEquals("정자동", sent.first().fromPlace)

        // 배차 → 운행 완료로만 바뀐 경우에는 다시 보내지 않는다
        listOf("카카오T 대리", "출발", "정자동", "도착", "역삼역", "요금 45,000원", "운행 완료")
            .let { done -> counting.handleScreen(kakao, done, now = 1_400_000L) }
        assertEquals("이미 잡은 콜의 상태 변화로 또 보냈어요", 1, sent.size)
    }

    @Test
    fun `v1_0_53 - 법인콜 0원이라도 잡은 콜이면 집계로 보낸다`() {
        val sent = ArrayList<SeenCall>()
        val counting = CallIntake(context) { call, _ -> sent.add(call) }

        counting.handleScreen(kakao, corporateNoFareScreen, now = 1_000_000L)
        assertEquals("요금이 아직 0원이어도 배차된 콜이면 보낸다", 1, sent.size)
        assertEquals("성남시 분당구 정자동", sent.first().fromPlace)
    }

    @Test
    fun `v1_0_54 - 집계로는 앞 기호를 뗀 상세 출발지를 보낸다`() {
        // 사용자 승인(2026-12-03): 장부 카드는 `정자동` 처럼 짧게, 서버에는 `정자동 힐튼호텔서울판교` 처럼 상세하게
        val sent = ArrayList<SeenCall>()
        val counting = CallIntake(context) { call, _ -> sent.add(call) }
        val screen = listOf(
            "카카오T 대리", "출발", "♥법/정자동 힐튼호텔서울판교", "도착", "역삼역",
            "예상요금 45,000원", "배차완료"
        )
        counting.handleScreen(kakao, screen, now = 1_000_000L)
        assertEquals("잡은 콜은 집계로 한 번 보낸다", 1, sent.size)
        // 폰 안 기록도, 서버로 넘기는 글자도 앞 기호·태그만 뗀 상세 출발지다
        assertEquals("정자동 힐튼호텔서울판교", sent.first().fromPlace)
        val name = CallSpotName.detailed(sent.first().fromPlace)!!
        assertEquals("정자동 힐튼호텔서울판교", name)
        assertEquals("건물·상호가 있으면 50m 정밀 핀", "pin", CallSpotName.levelOf(name))
    }

    /** 카카오T — 정자동 → 수내역 38,000원 배차 화면 (앞 콜과 도착지·요금이 다르다) */
    private val otherAssignedScreen = listOf(
        "카카오T 대리", "출발", "정자동", "도착", "수내역", "예상요금 38,000원", "배차완료"
    )

    /** 카카오T 법인콜 — 처음에는 요금이 없이 `0원` 으로 잡혔다 (출발지 표기도 길다) */
    private val corporateNoFareScreen = listOf(
        "카카오T 대리", "출발", "성남시 분당구 정자동", "도착", "역삼역", "배차완료"
    )

    /** 1시간 뒤 같은 콜에 요금이 붙고 출발지 표기도 짧게 바뀌었다 */
    private val corporateFareScreen = listOf(
        "카카오T 대리", "출발", "정자동", "도착", "역삼역", "예상요금 35,000원", "배차완료"
    )

    @Test
    fun `v1_0_51 - 법인콜 0원은 1시간 뒤 35,000원으로 다시 읽혀도 한 건이고 요금만 채운다`() {
        // 사용자: `"법인콜 같은 경우는 처음에는 0원이었다가 나중에 요금 바뀌거든. 글자도 일부 바뀔 텐데."`
        settings.autoEntryEnabled = false
        val base = 10_000_000L
        val first = intake.handleScreen(kakao, corporateNoFareScreen, now = base)!!
        assertTrue(first.storedNew)
        assertEquals(0, first.call.amount)
        assertEquals(1, store.count())

        val second = intake.handleScreen(kakao, corporateFareScreen, now = base + 60 * 60_000L)!!
        assertFalse("요금만 바뀐 같은 콜인데 새 줄이 생겼어요", second.storedNew)
        assertEquals("콜은 한 건만 남아야 해요", 1, store.count())
        assertEquals("0원 기록의 요금이 새 요금으로 갱신돼야 해요", 35_000, store.byId(first.call.id)!!.amount)
        assertEquals(35_000, second.call.amount)
        // 요금이 붙었으니 이제 장부 등록 대기로 올라온다 — 등록은 사용자가 정한다
        assertEquals(1, store.pendingCount())
        assertEquals(0, repo.counts().first)
    }

    @Test
    fun `v1_0_51 - 이미 요금이 있는 잡은 콜은 요금이 바뀌어도 새 줄을 만들지 않는다`() {
        settings.autoEntryEnabled = false
        val base = 10_000_000L
        intake.handleScreen(kakao, assignedScreen, now = base)!!

        val higherFare = listOf(
            "카카오T 대리", "출발", "정자동", "도착", "역삼역", "예상요금 52,000원", "배차완료"
        )
        val again = intake.handleScreen(kakao, higherFare, now = base + 60 * 60_000L)!!
        assertFalse(again.storedNew)
        assertEquals(1, store.count())
        assertEquals("저장된 요금은 처음 값 그대로", 45_000, store.recent(1).first().amount)
    }

    @Test
    fun `v1_0_51 - 2시간 뒤 배차 화면을 다시 읽어도 24시간 창에서는 장부에 중복으로 들어가지 않는다`() {
        settings.autoEntryEnabled = true
        val base = 10_000_000L
        intake.handleScreen(kakao, assignedScreen, now = base)!!
        assertEquals(1, repo.counts().first)

        val after2h = intake.handleScreen(kakao, assignedScreen, now = base + 120 * 60_000L)!!
        assertFalse("2시간 뒤 같은 콜인데 새 줄이 생겼어요", after2h.storedNew)
        assertNull(after2h.ride)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `v1_0_57 - 그 사이 다른 콜을 잡았어도 이전 콜은 다시 장부에 들어가지 않는다`() {
        // 실기기 2026-12-04 21:51~22:52 — 콜마너·티맵 콜을 번갈아 다시 열어 이전 콜이 연쇄 중복 입력됐다.
        // v1.0.51 은 다른 콜을 잡으면 차단을 풀었는데, 이제는 같은 콜이면 그대로 막는다.
        settings.autoEntryEnabled = true
        val base = 10_000_000L
        val first = intake.handleScreen(kakao, assignedScreen, now = base)!!
        assertEquals(1, repo.counts().first)

        // 30분 뒤 도착지가 다른 콜을 새로 잡았다
        intake.handleScreen(kakao, otherAssignedScreen, now = base + 30 * 60_000L)!!
        assertEquals(2, repo.counts().first)

        // 1시간 뒤 이전과 같은 조건의 배차 화면을 다시 읽었다 — 다른 콜을 잡았어도 같은 콜이다
        val again = intake.handleScreen(kakao, assignedScreen, now = base + 60 * 60_000L)!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", again.storedNew)
        assertEquals(first.call.id, again.call.id)
        assertNull("같은 콜인데 장부에 또 들어갔어요", again.ride)
        assertEquals("장부에는 두 건만", 2, repo.counts().first)
        assertEquals("목록에도 두 줄만", 2, store.count())
    }

    @Test
    fun `v1_0_57 - 오늘 연쇄 중복 네 건은 앞 두 건만 장부에 들어간다`() {
        // 실기기 2026-12-04 — 21:51 콜마너 `논현동 → 동천동(50,000)` → 22:40 티맵 `고기동 → 마장면(73,250)`
        // → 22:51 콜마너 `논현동 → 동천동` 재인식 → 22:52 티맵 `고기동 → 마장면` 재인식.
        // 이전 앱 화면을 다시 열었을 뿐인데 뒤 두 건이 장부에 또 들어갔다.
        settings.autoEntryEnabled = true
        val base = 1_622_000_000_000L
        val colmaner = "com.callmanerdriver2sharp1"
        val tmap = "com.tmapmobility.drive.driver"
        val nonhyeon = listOf("콜마너", "논현동 → 동천동", "50,000원", "운행시작", "배차 취소")
        val gogi = listOf("티맵 대리", "출발", "고기동", "도착", "마장면", "예상요금 73,250원", "배차완료")

        intake.handleScreen(colmaner, nonhyeon, now = base, appLabel = "콜마너")
        intake.handleScreen(tmap, gogi, now = base + 49 * 60_000L, appLabel = "티맵 대리")
        assertEquals(2, repo.counts().first)

        val againA = intake.handleScreen(colmaner, nonhyeon, now = base + 60 * 60_000L, appLabel = "콜마너")!!
        val againB = intake.handleScreen(tmap, gogi, now = base + 61 * 60_000L, appLabel = "티맵 대리")!!
        assertFalse("논현동 → 동천동이 다시 들어왔어요", againA.storedNew)
        assertFalse("고기동 → 마장면이 다시 들어왔어요", againB.storedNew)
        assertNull(againA.ride)
        assertNull(againB.ride)
        assertEquals("장부에는 두 건만", 2, repo.counts().first)
        assertEquals("목록에도 두 줄만", 2, store.count())
    }

    @Test
    fun `v1_0_57 - 마장면오천리 뒤 마장면은 1분 만에 와도 한 건이다`() {
        // 실기기 제보(2026-12-05 00:11~00:12): `마장면오천리 → 갈산동 30,000원` 직후
        // `마장면 → 갈산동 30,000원` — 같은 콜의 출발지 표기만 달라졌다
        val base = 1_622_000_000_000L
        val colmaner = "com.callmanerdriver2sharp1"
        val a = intake.handleScreen(
            colmaner, listOf("콜마너", "마장면오천리 → 갈산동", "30,000원", "수락"),
            now = base, appLabel = "콜마너"
        )!!
        assertTrue(a.storedNew)

        val b = intake.handleScreen(
            colmaner, listOf("콜마너", "마장면 → 갈산동", "30,000원", "수락"),
            now = base + 60_000L, appLabel = "콜마너"
        )!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", b.storedNew)
        assertEquals(a.call.id, b.call.id)
        assertEquals(1, store.count())
    }

    // ============================================================ v1.0.55
    // 같은 콜이 리스트·상세 화면에서 출발지 표기만 달라져 두 번 등록되던 문제 (실기기 `50558`·`50562`)

    @Test
    fun `v1_0_55 - 3분 안에 도착지·금액이 같으면 출발지 표기가 달라도 한 건`() {
        val base = 20_000_000L
        val listScreen = listOf("콜마너", "풍덕천동 → 삼동", "35,000원", "수락", "거절")
        val detailScreen = listOf(
            "콜마너", "즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구", "35,000원", "운행시작", "배차 취소"
        )

        val first = intake.handleScreen("com.callmanerdriver2sharp1", listScreen, now = base, appLabel = "콜마너")!!
        assertTrue(first.storedNew)
        assertEquals(1, store.count())

        // 40초 뒤 배차 상세 — 같은 콜인데 출발지 표기가 `풍덕천동` → `수지구청지하주차장` 으로 달라졌다
        val second = intake.handleScreen(
            "com.callmanerdriver2sharp1", detailScreen, now = base + 40_000L, appLabel = "콜마너"
        )!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", second.storedNew)
        assertEquals("콜 목록에는 한 건만 남아야 해요", 1, store.count())
        assertEquals(CallStatus.ASSIGNED, store.byId(first.call.id)!!.status)
        // 화면에서 본 결제 표시(`즉후)카/`)도 같이 올라온다
        assertEquals(PaymentType.CARD, store.byId(first.call.id)!!.payment)
    }

    @Test
    fun `v1_0_55 - 리스트와 상세가 같은 콜이면 장부에도 한 건만 들어간다`() {
        settings.autoEntryEnabled = true
        val base = 20_000_000L
        intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "풍덕천동 → 삼동", "35,000원", "수락", "거절"),
            now = base, appLabel = "콜마너"
        )
        assertEquals(0, repo.counts().first)

        val second = intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구", "35,000원", "운행시작"),
            now = base + 40_000L, appLabel = "콜마너"
        )!!
        assertNotNull(second.ride)
        assertEquals("장부에도 한 건만", 1, repo.counts().first)
        val saved = repo.rideById(second.ride!!.id)!!
        assertEquals(35_000, saved.gross)
        // `즉후)카/` 표시를 읽어 후불로 기록된다
        assertEquals(PaymentType.CARD, saved.payment)
    }

    @Test
    fun `v1_0_55 - 도착지나 금액이 다르면 새 콜이다`() {
        val base = 20_000_000L
        intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "풍덕천동 → 삼동", "35,000원", "수락"),
            now = base, appLabel = "콜마너"
        )
        // 도착지가 다르다 — 콜을 취소하고 다른 콜을 잡은 경우는 막지 않는다
        intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "풍덕천동 → 수지", "35,000원", "수락"),
            now = base + 30_000L, appLabel = "콜마너"
        )
        assertEquals(2, store.count())

        // 금액이 다르다
        intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "죽전동 → 삼동", "40,000원", "수락"),
            now = base + 60_000L, appLabel = "콜마너"
        )
        assertEquals(3, store.count())
    }

    @Test
    fun `v1_0_55 - 3분이 지나면 같은 도착지·금액이어도 새 콜로 쌓인다`() {
        val base = 20_000_000L
        intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "풍덕천동 → 삼동", "35,000원", "수락"),
            now = base, appLabel = "콜마너"
        )
        intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "죽전동 → 삼동", "35,000원", "수락"),
            now = base + 3 * 60_000L + 1_000L, appLabel = "콜마너"
        )
        assertEquals(2, store.count())
    }

    @Test
    fun `v1_0_55 - 후불 콜은 장부에 후불로, 현금 콜은 현금으로 기록된다`() {
        settings.autoEntryEnabled = true
        val base = 20_000_000L
        val card = intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "정자동 → 역삼역", "45,000원", "카드", "운행 중"),
            now = base, appLabel = "콜마너"
        )!!
        assertEquals(PaymentType.CARD, repo.rideById(card.ride!!.id)!!.payment)

        val cash = intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "수내역 → 판교역", "32,000원", "현금", "운행 중"),
            now = base + 5 * 60_000L, appLabel = "콜마너"
        )!!
        assertEquals(PaymentType.CASH, repo.rideById(cash.ride!!.id)!!.payment)
    }

    // ============================================================ v1.0.65
    // 사용자 2026-12-07: 카카오T `현금` 콜은 손님이 그대로 주는 금액이 총 요금이고,
    // `실수익 24,000P` 처럼 `P` 가 붙은 콜만 수수료 차감 후 금액(후불)이다.

    @Test
    fun `v1_0_65 - 카카오T 현금 콜은 화면의 50,000원을 그대로 총매출로 넣는다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "정자동", "도착", "배곧동", "현금 50,000원", "배차완료"),
            now = 40_000_000L,
            appLabel = "카카오T 대리"
        )!!
        assertEquals(PaymentType.CASH, outcome.call.payment)
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals(50_000, ride.gross)
        assertEquals(10_000, ride.feeAmount)
        assertEquals(40_000, ride.net)
    }

    @Test
    fun `v1_0_65 - 카카오T 실수익 21,100P 콜은 후불이라 26,375원으로 역산한다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "울동", "도착", "판교동", "실수익 21,100P", "배차완료"),
            now = 40_100_000L,
            appLabel = "카카오T 대리"
        )!!
        assertEquals(PaymentType.CARD, outcome.call.payment)
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals(26_375, ride.gross)
        assertEquals(5_275, ride.feeAmount)
        assertEquals(21_100, ride.net)
    }

    // ============================================================ v1.0.58
    // 실기기 제보(2026-12-05) — 같은 날 `정자동 젤존빌딩 → 수내동` 뒤 `정자동 백궁빌딩 → 수내동`.
    // 동 단위가 같아 두 번째 콜이 자동 입력되지 않았고, 1시간 뒤 옛 화면에서는 같은 콜이 또 들어갔다.

    @Test
    fun `v1_0_58 - 같은 동이어도 건물이 다른 콜은 2시간이 지나면 장부에 두 건 들어간다`() {
        settings.autoEntryEnabled = true
        val base = 30_000_000L
        val first = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "정자동 젤존빌딩", "도착", "수내동", "예상요금 15,000원", "배차완료"),
            now = base
        )!!
        assertTrue(first.storedNew)
        assertNotNull(first.ride)
        assertEquals(1, repo.counts().first)

        // 2시간이 지난 뒤 같은 동·같은 도착지·같은 요금이라도 출발 건물이 다르면 새 운행이다
        val second = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "정자동 백궁빌딩", "도착", "수내동", "예상요금 15,000원", "배차완료"),
            now = base + 121 * 60_000L
        )!!
        assertTrue("상세 주소가 다른 새 콜인데 중복으로 막혔어요", second.storedNew)
        assertNotNull("두 번째 운행이 장부에 안 들어갔어요", second.ride)
        assertEquals(2, store.count())
        assertEquals(2, repo.counts().first)
        // 두 기록 모두 지역은 짧게 들어간다
        val rides = repo.ridesForDay(com.youngsu.daeriledger.util.BizTime.businessDayOf(base, settings.cutoffHour))
        assertEquals(listOf("정자동", "정자동"), rides.map { it.fromPlace })
        assertEquals(listOf("수내동", "수내동"), rides.map { it.toPlace })
    }

    @Test
    fun `v1_0_58 - 2시간 안에 건물만 달라진 같은 콜은 한 건으로 막는다`() {
        // v1.0.64 — 2시간 안에는 출발지 표기가 살짝 달라도 같은 콜이다 (실기기 캡처 `51330`)
        settings.autoEntryEnabled = true
        val base = 30_000_000L
        val first = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "정자동 젤존빌딩", "도착", "수내동", "예상요금 15,000원", "배차완료"),
            now = base
        )!!
        assertTrue(first.storedNew)

        val second = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "정자동 백궁빌딩", "도착", "수내동", "예상요금 15,000원", "배차완료"),
            now = base + 30 * 60_000L
        )!!
        assertFalse("2시간 안 같은 콜인데 새 콜로 들어갔어요", second.storedNew)
        assertNull("두 번째 운행이 장부에 또 들어갔어요", second.ride)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `v1_0_58 - 20분 안 목록과 상세 전환은 동·면만 같아도 한 건이다`() {
        settings.autoEntryEnabled = true
        val base = 30_000_000L
        val first = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "마장면오천리", "도착", "갈산동", "예상요금 30,000원", "배차완료"),
            now = base
        )!!
        assertTrue(first.storedNew)
        val second = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "마장면", "도착", "갈산동", "예상요금 30,000원", "배차완료"),
            now = base + 60_000L
        )!!
        assertFalse("화면 전환일 뿐인데 새 줄이 생겼어요", second.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `v1_0_58 - 1시간 뒤 같은 상세 주소는 중복으로 막는다`() {
        settings.autoEntryEnabled = true
        val base = 30_000_000L
        val screen = listOf(
            "카카오T 대리", "출발", "논현.서울황태본점", "도착", "용인동천동14", "예상요금 50,000원", "배차완료"
        )
        val first = intake.handleScreen(kakao, screen, now = base)!!
        assertTrue(first.storedNew)
        // 1시간 뒤 옛 화면을 다시 열었다 — 같은 콜이다
        val again = intake.handleScreen(kakao, screen, now = base + 60 * 60_000L)!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", again.storedNew)
        assertNull("같은 콜인데 장부에 또 들어갔어요", again.ride)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `v1_0_58 - 출발지가 지사명으로 읽힌 화면은 콜로 잡지 않는다`() {
        settings.autoEntryEnabled = true
        val base = 30_000_000L
        val first = intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf("콜마너", "증포동 → 세곡동", "55,000원", "운행 중"),
            now = base, appLabel = "콜마너"
        )!!
        assertTrue(first.storedNew)

        // 01:58 — 콜마너 화면에 `지사명` 칸 이름표가 섞여 왔다. 장소를 못 읽은 화면이라 콜이 아니다
        assertNull(
            intake.handleScreen(
                "com.callmanerdriver2sharp1",
                listOf("콜마너", "지사명 → 세곡동", "55,000원", "운행 중"),
                now = base + 54 * 60_000L, appLabel = "콜마너"
            )
        )
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    // ============================================================ v1.0.62
    // 실기기 캡처(2026-12-06 00:45·00:50 로지D1) — 00:45 `송도 → 송정동 65,000원` 을 잡고 5분 뒤,
    // 배차 표에 같은 콜이 `즉후/^송도프렌즈스크린 → [0:45]광주시)**광주송정동우림필 65` 로 떴다.

    @Test
    fun `v1_0_62 - 로지 즉후 꼬리표가 붙은 같은 콜은 5분 뒤 다시 읽혀도 장부에 한 건이다`() {
        settings.autoEntryEnabled = true
        val base = 40_000_000L
        val first = intake.handleScreen(
            roji,
            listOf("로지D1", "송도 → 송정동", "65,000원", "배차완료"),
            now = base, appLabel = "로지분할"
        )!!
        assertTrue(first.storedNew)
        assertNotNull(first.ride)
        assertEquals(1, repo.counts().first)

        val second = intake.handleScreen(
            roji,
            listOf(
                "출발지", "도착지", "요금", "오더", "배차", "완료",
                "즉후/^송도프렌즈스크린", "[0:45]광주시)**광주송정동우림필", "65"
            ),
            now = base + 5 * 60_000L, appLabel = "로지분할"
        )!!
        assertFalse("같은 콜인데 새 줄이 생겼어요: ${second.call.fromPlace}", second.storedNew)
        assertNull("같은 콜인데 장부에 또 들어갔어요: ${second.call.fromPlace}", second.ride)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        // 목록 카드에 남는 출발지도 꼬리표 없는 이름이다
        assertFalse(second.call.fromPlace.contains("즉후"))
    }

    @Test
    fun `v1_0_62 - 30분 뒤 다른 곳으로 잡은 콜은 그대로 새 운행이다`() {
        settings.autoEntryEnabled = true
        val base = 40_000_000L
        intake.handleScreen(
            roji,
            listOf("로지D1", "송도 → 송정동", "65,000원", "배차완료"),
            now = base, appLabel = "로지분할"
        )
        val next = intake.handleScreen(
            roji,
            listOf("로지D1", "죽전동 → 수내동", "45,000원", "배차완료"),
            now = base + 30 * 60_000L, appLabel = "로지분할"
        )!!
        assertTrue("다른 콜인데 중복으로 막혔어요", next.storedNew)
        assertNotNull(next.ride)
        assertEquals(2, repo.counts().first)
    }

    // ============================================================ v1.0.66
    // 실기기 2026-12-08 — 카카오T 배정 완료 화면 아래 안내문 `출발지에 도착하시면 도착완료 해주세요.` 가
    // 행정구역 `면` 으로 읽혀 `도착하시면 → 정자동 110,000원` 이 잡혔고, 5분 뒤 진짜 배차
    // `정자동 → 성거읍 110,000원` 이 또 들어가 같은 후불이 두 건 등록됐다 (캡처 `51508`·`51512`).

    /** 실기기 캡처 `51512` 그대로 — 카카오T 제휴콜 배정 완료(카드 | 확정 88,000 P) */
    private val kakaoPartnerScreen = listOf(
        "카카오T 대리",
        "제휴콜 배정 완료",
        "배정취소", "메뉴",
        "배정취소 가능 잔여 시간 : 54초",
        "성남시분당구 정자동 느티로 16",
        "젤존타워1(정자동 17-1)",
        "천안시서북구 성거읍천흥리 충남예스고등학교",
        "카드 | 확정", "88,000 P",
        "고객", "상황실", "메모",
        "고객과 만날 장소 길찾기",
        "출발지에 도착하시면 도착완료 해주세요.",
        "밀어서 고객에게 도착알림"
    )

    @Test
    fun `v1_0_66 - 카카오T 안내문 오인식으로 생기던 110,000원 후불 중복이 사라진다`() {
        settings.autoEntryEnabled = true
        val base = 50_000_000L
        // 20:06 — 배정 완료 화면 아래 안내문만 보이는 화면 (예전에는 `도착하시면 → 정자동 110,000원`)
        val misread = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "정자동", "출발지에 도착하시면 도착완료 해주세요.", "밀어서 고객에게 도착알림", "110,000원"),
            now = base, appLabel = "카카오T 대리"
        )
        assertNull("안내문만 있는 화면에서 콜이 만들어졌어요", misread)
        assertEquals("안내문 화면이 목록에 쌓였어요", 0, store.count())

        // 20:11 — 진짜 제휴콜 배차 화면
        val real = intake.handleScreen(kakao, kakaoPartnerScreen, now = base + 5 * 60_000L, appLabel = "카카오T 대리")
        assertNotNull("진짜 배차 화면을 읽지 못했어요", real)
        assertEquals(PaymentType.CARD, real!!.call.payment)
        val ride = repo.rideById(real.ride!!.id)!!
        assertEquals("88,000 P 는 후불이므로 110,000원으로 역산돼요", 110_000, ride.gross)
        assertEquals(22_000, ride.feeAmount)
        assertEquals(88_000, ride.net)
        assertEquals("정자동", ride.fromPlace)
        assertEquals("성거읍", ride.toPlace)
        assertEquals("잡은 콜 줄은 한 개여야 해요", 1, store.count())
        assertEquals("장부 기록은 한 건이어야 해요", 1, repo.counts().first)

        // 배차 화면을 한 번 더 읽어도 새 줄·새 기록이 생기지 않는다
        intake.handleScreen(kakao, kakaoPartnerScreen, now = base + 6 * 60_000L, appLabel = "카카오T 대리")
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    @Test
    fun `v1_0_66 - 카카오T 현금 29,000원은 그대로 29,000원이고 수익 23,200 은 요금이 아니다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            kakao,
            listOf(
                "카카오T 대리",
                "야탑동", "운동생활PT 분당야탑점",
                "경기 용인 수지구 성복동", "성동마을엘지빌리지1차아파트",
                "현금 | 확정", "29,000원", "수익 23,200",
                "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기",
                "고객에게 위치정보가 공유됩니다.", "밀어서 고객에게 도착알림"
            ),
            now = 51_000_000L, appLabel = "카카오T 대리"
        )!!
        assertEquals("현금 표시는 현금이에요", PaymentType.CASH, outcome.call.payment)
        assertEquals(29_000, outcome.call.amount)
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("현금은 역산하지 않고 29,000원 그대로예요", 29_000, ride.gross)
        assertEquals("수익 23,200 = 29,000 의 80%", 23_200, ride.net)
    }

    @Test
    fun `v1_0_66 - 콜마너 배차 상세 현금 0원은 후불 40,000원으로 기록된다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf(
                "콜마너",
                "지사명", "청방(청방)",
                "출발지", "성/후)경기 성남시분당구 금곡동",
                "도착지", "서울 강남구 개포동",
                "적요", "[자택]분당이매동.동부코오롱 @501동604호]이매동121|",
                "요금 40,000원 (예상 수익금:31,624원)",
                "현금 0원",
                "합계 : 40,000원 예상 후불요금 : 40,000원",
                "운행 상태", "운행시작", "배차 취소", "서 명"
            ),
            now = 52_000_000L, appLabel = "콜마너"
        )!!
        assertEquals(PaymentType.CARD, outcome.call.payment)
        assertEquals(40_000, outcome.call.amount)
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("콜마너는 화면 금액이 총매출이에요", 40_000, ride.gross)
        assertEquals("금곡동", ride.fromPlace)
        assertEquals("개포동", ride.toPlace)
    }

    // 실기기 제보(2026-12-09 01:45~01:47, 로지D1~D3) — `65,000원` 경유콜 하나가
    // `경)석촌동[노랑… → 안산원시동` · `석촌동 → 성곡동` · `석촌동 → 안산원시동` 으로 세 번 읽혀
    // `떴던 콜` 과 장부에 세 건이 들어갔다.

    private val rojiOrderScreen = listOf(
        "로지D1", "오더", "경)석촌동[노랑... → 안산원시동", "65,000원", "수락", "거절"
    )
    private val rojiTableScreen = listOf("로지D2", "석촌동 → 성곡동", "65,000원", "배차완료")
    // 실기기 캡처 `51655`(로지D3 `상세배차정보`)를 그대로 흉밈한다 — `TextView` 가 14줄 연속으로 읽혔다
    private val rojiDetailScreen = listOf(
        "로지D3", "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소",
        "생신", "닫기", "운행 시작", "16분 58초 남음"
    ) + List(14) { "TextView" } + listOf("석촌동 → 안산원시동", "65,000원")

    @Test
    fun `v1_0_68 - 경유콜이 세 화면에서 다르게 읽혀도 떴던 콜은 한 줄이고 경유지가 보탠다`() {
        settings.autoEntryEnabled = true
        val t = 1_000_000L
        intake.handleScreen(roji, rojiOrderScreen, now = t, appLabel = "로지D1")
        assertEquals(1, store.count())
        intake.handleScreen(roji, rojiTableScreen, now = t + 30_000L, appLabel = "로지D2")
        intake.handleScreen(roji, rojiDetailScreen, now = t + 120_000L, appLabel = "로지D3")

        // 세 화면을 읽어도 한 줄 — 장부에도 한 건
        assertEquals("경유콜이 여러 줄로 쌓였어요", 1, store.count())
        assertEquals("장부에 여러 건이 들어갔어요", 1, repo.counts().first)
        val call = store.recent(1).first()
        assertEquals("석촌동", call.fromPlace)
        assertEquals("성곡동", call.viaPlace)
        assertEquals("안산원시동", call.toPlace)
        assertEquals(65_000, call.amount)
        // 장부 기록도 경유지를 포함한 같은 경로다
        val ride = repo.rideById(call.rideId)!!
        assertEquals("석촌동", ride.fromPlace)
        assertEquals("성곡동", ride.viaPlace)
        assertEquals("안산원시동", ride.toPlace)
        assertEquals(65_000, ride.gross)
    }

    @Test
    fun `v1_0_68 - 경유지가 도착지로 먼저 들어와도 장부 기록이 최종 도착지로 고쳐진다`() {
        settings.autoEntryEnabled = true
        val t = 1_000_000L
        // 배차 표가 먼저 읽혀 `석촌동 → 성곡동` 으로 장부에 들어간다
        val first = intake.handleScreen(roji, rojiTableScreen, now = t, appLabel = "로지D2")!!
        assertEquals(1, repo.counts().first)
        assertEquals("성곡동", repo.rideById(first.ride!!.id)!!.toPlace)

        // 1분 뒤 오더 목록이 `경)석촌동[노랑… → 안산원시동` 으로 보여 준다
        intake.handleScreen(roji, rojiOrderScreen, now = t + 60_000L, appLabel = "로지D1")
        assertEquals("같은 콜이 두 줄이 됐어요", 1, store.count())
        assertEquals("같은 콜이 장부에 두 번 들어갔어요", 1, repo.counts().first)

        val ride = repo.rideById(first.ride!!.id)!!
        assertEquals("석촌동", ride.fromPlace)
        assertEquals("성곡동", ride.viaPlace)
        assertEquals("안산원시동", ride.toPlace)
        // 금액·계산은 건드리지 않는다
        assertEquals(65_000, ride.gross)
    }

    @Test
    fun `v1_0_68 - 경유콜이 아닌 다른 구간은 5분 안이어도 따로 남긴다`() {
        settings.autoEntryEnabled = true
        val t = 1_000_000L
        intake.handleScreen(kakao, droppedScreen, now = t)
        intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "정자동 → 압구정동", "예상요금 45,000원", "수락", "거절"),
            now = t + 60_000L
        )
        assertEquals("다른 콜인데 합쳤어요", 2, store.count())
    }

    // 실기기 제보 2026-12-09 01:00 (`51643` · `51670`) — 콜마너 배차 상세는 `현금 0원` ·
    // `예상 후불요금 : 35,000원` 인데 `오늘` 카드에 `삼평동 → 신천동 35,000원 (콜마너 · 현금)` 으로 들어갔다.

    private val callmaner = "com.callmanerdriver2sharp1"

    /** 결제 칸이 **없는** 목록·배차 표 화면 — 결제 방식을 알 수 없어 기본값(현금)이 된다 */
    private val callmanerListNoPayment = listOf(
        "콜마너", "삼평동 → 신천동", "35,000원", "운행 시작", "배차 취소"
    )

    /** 캡처 `51643` 그대로 — 잡은 콜 배차 상세 (`현금 0원` · `예상 후불요금 : 35,000원`) */
    private val callmanerDetail51643 = listOf(
        "콜마너",
        "지사명", "청방(청방)",
        "고객전화", "상황실",
        "고객명", "송태정/상무",
        "출발지", "청/후)경기 성남시분당구 삼평동", "H스퀘어N동 ㏛청방㏛", "분당삼평동.H스퀘어N동",
        "도착지", "서울 송파구 신천동 더샵스타리버아파트 101동", "신천동.더샵스타리버101동",
        "출도", "경로거리 : 20.6km", "(예상소요시간 : 22분)",
        "적요", "/[자택: 송파구 올림픽로 35길 93 (더샵스타리버) 101동][차량:232버 7162]",
        "요금", "35,000원 (예상 수익금:27,671원)",
        "현금", "0원",
        "입금합계", "합계 : 35,000원", "예상 후불요금 : 35,000원",
        "고객위치", "출도경로", "길안내", "배차 취소", "서 명", "운행 시작"
    )

    @Test
    fun `v1_0_69 - 목록에서 현금으로 먼저 들어간 콜이 상세에서 후불로 고쳐진다`() {
        settings.autoEntryEnabled = true
        val t = 1_000_000L
        // 결제 칸이 없는 목록이 먼저 읽혀 기본값 `현금` 으로 장부에 들어간다
        val first = intake.handleScreen(callmaner, callmanerListNoPayment, now = t, appLabel = "콜마너")!!
        assertEquals(1, repo.counts().first)
        val started = repo.rideById(first.ride!!.id)!!
        assertEquals(PaymentType.CASH, started.payment)

        // 바로 이어진 배차 상세가 `현금 0원` · `예상 후불요금 : 35,000원` 이다
        val detail = intake.handleScreen(callmaner, callmanerDetail51643, now = t + 20_000L, appLabel = "콜마너")!!
        assertEquals("같은 콜이 두 줄이 됐어요", 1, store.count())
        assertEquals("같은 콜이 장부에 두 번 들어갔어요", 1, repo.counts().first)
        assertEquals(PaymentType.CARD, detail.call.payment)

        val ride = repo.rideById(first.ride!!.id)!!
        assertEquals("장부 기록이 현금으로 남았어요", PaymentType.CARD, ride.payment)
        assertEquals("콜마너는 화면 금액이 총매출이에요", 35_000, ride.gross)
        assertEquals("삼평동", ride.fromPlace)
        assertEquals("신천동", ride.toPlace)
    }

    @Test
    fun `v1_0_69 - 결제 칸이 없는 화면을 다시 읽어도 새로 안 후불이 현금으로 뒤집히지 않는다`() {
        settings.autoEntryEnabled = true
        val t = 1_000_000L
        val detail = intake.handleScreen(callmaner, callmanerDetail51643, now = t, appLabel = "콜마너")!!
        assertEquals(PaymentType.CARD, detail.call.payment)

        // 결제 칸이 없는 목록·배차 표가 다시 읽힌다
        intake.handleScreen(callmaner, callmanerListNoPayment, now = t + 60_000L, appLabel = "콜마너")
        assertEquals(1, store.count())
        assertEquals(PaymentType.CARD, store.recent(1).first().payment)
        assertEquals(PaymentType.CARD, repo.rideById(detail.ride!!.id)!!.payment)
    }

    @Test
    fun `v1_0_69 - 결제 방식이 바뀌면 역산 여부가 갈리는 카카오T는 금액도 다시 계산한다`() {
        settings.autoEntryEnabled = true
        val t = 1_000_000L
        val noPay = listOf("카카오T 대리", "정자동 → 역삼역", "예상요금 50,000원", "배차 취소", "운행 시작")
        val card = listOf("카카오T 대리", "정자동 → 역삼역", "예상요금 50,000원", "카드 | 확정", "배차 취소", "운행 시작")
        val first = intake.handleScreen(kakao, noPay, now = t)!!
        assertEquals("현금 콜은 화면 금액이 총 요금이에요", 50_000, repo.rideById(first.ride!!.id)!!.gross)

        val second = intake.handleScreen(kakao, card, now = t + 30_000L)!!
        assertEquals(PaymentType.CARD, second.call.payment)
        val ride = repo.rideById(first.ride!!.id)!!
        assertEquals(PaymentType.CARD, ride.payment)
        assertEquals("후불 50,000원은 20% 역산한 62,500원이에요", 62_500, ride.gross)
    }

    // ---------------------------------------------------------------- v1.0.70

    @Test
    fun `v1_0_70 - 같은 구간이라도 요금이 다른 두 콜이 모두 목록에 남는다`() {
        // 오더 목록에 같은 구간 콜이 두 건 떴다 — 예전에는 두 번째 카드를 버려 한 건만 남았다
        val screen = listOf(
            "로지D1", "오더",
            "[20:20] 정자동 → 역삼역", "45,000원", "수락", "거절",
            "[20:40] 정자동 → 역삼역", "55,000원", "수락", "거절"
        )
        intake.handleScreen(roji, screen, now = 1_000_000L, appLabel = "로지D1")
        assertEquals("같은 구간 두 콜이 한 줄로 합쳐졌어요", 2, store.count())
        assertEquals(setOf(45_000, 55_000), store.recent(10).map { it.amount }.toSet())
    }

    @Test
    fun `v1_0_70 - 같은 화면이 여러 스레드로 겹쳐 들어와도 한 줄만 저장된다`() {
        val threads = 8
        val start = java.util.concurrent.CountDownLatch(1)
        val done = java.util.concurrent.CountDownLatch(threads)
        val errors = java.util.Collections.synchronizedList(ArrayList<Throwable>())
        val workers = (1..threads).map {
            Thread {
                try {
                    start.await()
                    intake.handleScreen(kakao, assignedScreen, now = 1_000_000L)
                } catch (t: Throwable) {
                    errors.add(t)
                } finally {
                    done.countDown()
                }
            }
        }
        workers.forEach { it.start() }
        start.countDown()
        assertTrue("스레드가 끝나지 않았어요", done.await(20, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("스레드에서 오류: $errors", errors.isEmpty())
        assertEquals("같은 콜이 여러 줄로 저장됐어요", 1, store.count())
        assertEquals(0, repo.counts().first)
    }

    @Test
    fun `v1_0_70 - 경로와 결제를 고치면 화면 갱신 신호를 함께 보낸다`() {
        settings.autoEntryEnabled = true
        val seen = java.util.Collections.synchronizedList(ArrayList<Pair<SeenCall, com.youngsu.daeriledger.data.Ride?>>())
        val listener = object : SeenCallBus.Listener {
            override fun onSeenCall(call: SeenCall, ride: com.youngsu.daeriledger.data.Ride?) {
                seen.add(call to ride)
            }
        }
        SeenCallBus.add(listener)
        try {
            val t = 1_000_000L
            val first = intake.handleScreen(callmaner, callmanerListNoPayment, now = t, appLabel = "콜마너")!!
            assertEquals(PaymentType.CASH, repo.rideById(first.ride!!.id)!!.payment)
            seen.clear()

            // 바로 이어진 배차 상세가 `현금 0원` · `예상 후불요금 : 35,000원` — 장부 기록의 결제가 바뀐다
            intake.handleScreen(callmaner, callmanerDetail51643, now = t + 20_000L, appLabel = "콜마너")
            assertTrue("결제를 고친 뒤 화면 갱신 신호가 없었어요", seen.isNotEmpty())
            val (call, ride) = seen.last()
            assertEquals(PaymentType.CARD, call.payment)
            assertNotNull("고친 운행 기록을 함께 넘겨야 해요", ride)
            assertEquals(PaymentType.CARD, ride!!.payment)
        } finally {
            SeenCallBus.remove(listener)
        }
    }

    // ============================================================ v1.1.6
    // 실기기: 2026-12-13 16:45·16:46 — 로지 조건 칩이 구간으로 읽혀 95,000원 콜이 두 건이 됐다

    @Test
    fun `v1_1_6 - 조건 칩으로 장부에 들어간 콜은 제대로 읽힌 구간으로 고친다`() {
        val base = 1_767_000_000_000L
        val id = store.insert(
            SeenCall(
                capturedAt = base,
                programId = "roji",
                programLabel = "로지",
                fromPlace = "퀵보드…",
                viaPlace = "법인후…",
                toPlace = "정장필…",
                amount = 95_000,
                payment = PaymentType.CARD,
                status = CallStatus.ASSIGNED
            )
        )
        // 16:45 — 조건 칩 구간으로 장부에 들어간 기록 (제보 화면의 2건 중 첫째)
        val firstRide = intake.addToRide(store.byId(id)!!)!!

        // 16:46 — 같은 콜이 `여주삼군 → 잠실` 로 제대로 읽혔다
        val screen = listOf("로지", "배차", "16:46", "여주삼군 → 잠실", "95,000원", "후불", "배차완료")
        val result = intake.handleScreen(roji, screen, now = base + 60_000L)!!

        assertFalse("같은 콜이 새 줄로 쌓였어요", result.storedNew)
        assertEquals("잡은 콜은 한 줄이어야 해요", 1, store.count())
        val saved = store.byId(id)!!
        assertEquals("여주삼군", saved.fromPlace)
        assertEquals("잠실", saved.toPlace)
        assertEquals("", saved.viaPlace)
        // 장부에도 한 건 — 경로만 고쳐지고 금액은 그대로다
        assertEquals("운행 기록은 한 건이어야 해요", 1, repo.counts().first)
        val ride = repo.rideById(firstRide.id)!!
        assertEquals(PlaceNormalizer.shortArea("여주삼군"), ride.fromPlace)
        assertEquals(PlaceNormalizer.shortArea("잠실"), ride.toPlace)
        assertEquals(95_000, ride.gross)
    }

    // ============================================================ v1.1.7
    // 실기기: 2026-12-13 16:46 → 19:26 — 사무실이 정산 금액과 도착지를 고쳐 둔 같은 콜이 다시 읽혔다

    /** 16:46 에 잡은 `여주삼군 → 잠실엘스@동문129` 100,000원 콜 (제보 `52736` 첫째 카드) */
    private fun rojiAssignedScreen() =
        listOf("로지", "16:46", "여주삼군 → 잠실엘스@동문129", "100,000원", "후불", "배차완료")

    /** 사무실이 정산하면서 도착지를 `32분대기-잠실...` 으로 고쳐 둔 화면 (19:26) */
    private fun rojiSettledScreen() =
        listOf("로지", "19:26", "여주삼군 → 32분대기-잠실...", "100,000원", "후불", "배차완료")

    // 실기기 제보(2026-12-14 21:12 로지D1 `52843`·`52845`) — `55,000원` 법인 후불 콜 하나가
    //  `21:12 정자동 → 주별내동` · `21:12 연기 → 별내동` 으로 장부에 두 건 들어갔다.

    @Test
    fun `v1_1_14 - 같은 콜이 두 화면에서 다른 지명으로 읽혀도 장부에 한 건만 들어간다`() {
        settings.autoEntryEnabled = true
        val base = 1_766_000_000_000L
        // ① 상세배차정보 창 — 회사/자택 두 줄
        val detail = listOf(
            "상세배차정보", "경로 안내", "출발지", "[회사]분당정자동 25-1 에스케이유타워",
            "도착지", "[자택]남양주별내동.남광하우스토리 ■법인후불/", "요금", "55000원", "운행 중"
        )
        val first = intake.handleScreen(roji, detail, now = base)
        assertNotNull("배차 콜을 놓쳤어요", first)
        val ride = first!!.ride
        assertNotNull("자동 등록이 켜져 있는데 장부에 안 들어갔어요", ride)
        assertEquals("정자동", ride!!.fromPlace)
        assertEquals("별내동", ride.toPlace)
        assertEquals(55_000, ride.gross)

        // ② 같은 콜이 다른 화면에서 `연기 → 별내동` 으로 읽혔다 (40초 뒤)
        val second = intake.handleScreen(
            roji,
            listOf("로지", "출발지", "연기", "도착지", "별내동", "요금", "55000원", "운행 중"),
            now = base + 40_000L
        )
        assertNotNull(second)
        assertFalse("같은 콜이 새 줄로 쌓였어요", second!!.storedNew)
        assertEquals("같은 콜이 여러 건으로 들어갔어요", 1, store.count())
        assertEquals("같은 콜이 장부에 두 번 들어갔어요", 1, repo.counts().first)
    }

    @Test
    fun `v1_1_7 - 사무실이 정산 메모를 붙인 같은 로지 콜은 새 건으로 넣지 않는다`() {
        val base = 1_767_000_000_000L
        val first = intake.handleScreen(roji, rojiAssignedScreen(), now = base)
        assertNotNull("16:46 콜을 놓쳤어요", first)
        assertTrue(first!!.storedNew)
        assertEquals(1, store.count())

        // 2시간 40분 뒤 — 이미 2시간 상세 주소 창을 지났고 도착지 글자도 `32분대기-잠실...` 로 바뀌었다
        val result = intake.handleScreen(roji, rojiSettledScreen(), now = base + 160 * 60_000L)
        assertNotNull("19:26 화면을 통째로 놓쳤어요", result)
        assertFalse("같은 콜이 새 줄로 또 쌓였어요", result!!.storedNew)
        assertEquals("잡은 콜은 한 줄이어야 해요", 1, store.count())
    }

    @Test
    fun `v1_1_7 - 장부에 이미 들어간 콜도 정산 메모로 다시 읽히면 새 건이 생기지 않는다`() {
        val base = 1_767_000_000_000L
        settings.autoEntryEnabled = true
        val first = intake.handleScreen(roji, rojiAssignedScreen(), now = base)!!
        assertNotNull("장부에 들어가지 않았어요", first.ride)
        assertEquals(1, repo.counts().first)

        val result = intake.handleScreen(roji, rojiSettledScreen(), now = base + 160 * 60_000L)!!
        assertFalse("같은 콜이 새 줄로 또 쌓였어요", result.storedNew)
        assertNull("같은 콜이 장부에 또 들어갔어요", result.ride)
        assertEquals("운행 기록은 한 건이어야 해요", 1, repo.counts().first)
        assertEquals(1, store.count())
    }

    @Test
    fun `v1_1_7 - 메모 없이 같은 동네 다른 건물로 간 재운행은 그대로 기록한다`() {
        val base = 1_767_000_000_000L
        intake.handleScreen(roji, rojiAssignedScreen(), now = base)

        // 세 시간 뒤 `잠실` 안의 다른 건물로 정식 배차받았다 — 대기·정산 메모가 없는 깨끗한 칸
        val again = intake.handleScreen(
            roji,
            listOf("로지", "22:10", "여주삼군 → 잠실주공5단지", "100,000원", "후불", "배차완료"),
            now = base + 204 * 60_000L
        )
        assertNotNull(again)
        assertTrue("정상 재운행을 같은 콜로 묶었어요", again!!.storedNew)
        assertEquals(2, store.count())
    }

    @Test
    fun `v1_1_7 - 정산 메모는 24시간이 지나면 새 건으로 받는다`() {
        val base = 1_767_000_000_000L
        intake.handleScreen(roji, rojiAssignedScreen(), now = base)

        // 다음 날 같은 시각 — 24시간 창을 넘기면 다른 운행으로 본다 (findDrivenTwin 과 같은 기준)
        val nextDay = intake.handleScreen(roji, rojiSettledScreen(), now = base + 25 * 60 * 60_000L)
        assertNotNull(nextDay)
        assertTrue("24시간을 넘긴 콜을 같은 건으로 묶었어요", nextDay!!.storedNew)
        assertEquals(2, store.count())
    }

    @Test
    fun `v1_1_7 - 메모가 붙어도 다른 곳으로 간 콜은 새 건이다`() {
        val base = 1_767_000_000_000L
        intake.handleScreen(roji, rojiAssignedScreen(), now = base)

        val other = intake.handleScreen(
            roji,
            listOf("로지", "19:26", "여주삼군 → 32분대기-삼성동", "100,000원", "후불", "배차완료"),
            now = base + 160 * 60_000L
        )
        assertNotNull(other)
        assertTrue("다른 도착지 콜을 같은 콜로 묶었어요", other!!.storedNew)
        assertEquals(2, store.count())
    }

    @Test
    fun `v1_1_7 - 다른 플랫폼의 같은 구간 콜은 메모가 붙어도 따로 기록한다`() {
        val base = 1_767_000_000_000L
        intake.handleScreen(roji, rojiAssignedScreen(), now = base)

        val callmaner = "com.callmaner.driver"
        val other = intake.handleScreen(
            callmaner,
            listOf("콜마너", "19:26", "여주삼군 → 32분대기-잠실...", "100,000원", "후불", "운행 중"),
            now = base + 160 * 60_000L,
            appLabel = "콜마너"
        )
        assertNotNull(other)
        assertTrue("다른 플랫폼 콜을 같은 콜로 묶었어요", other!!.storedNew)
        assertEquals(2, store.count())
    }

    // ============================================================ v1.1.15 — 로지 상세배차정보

    /** `52845` — 상세배차정보 상단 (요금·고객·메모·적요만 보이는 화면) */
    private val detailTop = listOf(
        "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기",
        "운행 중 (중간 대기 시작)", "상황실", "07089490500", "굿서비스 굿서비스",
        "발주사 이용개시번호", "92201484897", "요금", "55000원", "서명", "입금액", "11000원",
        "고객", "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장", "메모",
        "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
        "[차량]125호7745", "적요",
        "[굿서비스 07089490500 21:11] 고객1.0/ 고객과의 거리: 89미터 ★대기,경유 발생시 종료후 상황실연락必★",
        "전화", "0508-5073-8340", "전화"
    )

    /** `52852` — 같은 콜의 하단 (출발지·도착지·오더번호) */
    private val detailBottom = listOf(
        "상세배차정보", "전화", "0508-5073-8340", "전화2", "전화",
        "출발지", "분당정자동.SKU타워", "상세:경기 성남시 분당구 정자동 25-1 SKU타워",
        "도착지", "경기 남양주시", "별내동)남양주별내동.남광하우스토리",
        "고객ID", "7616", "오더번호", "1354646609",
        "출발지 도착(19분 14초)", "출발지 도착 연기",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    @Test
    fun `v1_1_15 - 로지 상세배차정보 상단·하단을 한 건으로 장부에 넣는다`() {
        settings.autoEntryEnabled = true
        val base = 1_768_000_000_000L
        // 상단만으로는 아무것도 만들지 않는다 — 지명이 없다
        assertNull(intake.handleScreen(roji, detailTop, now = base))
        assertEquals(0, store.count())

        val result = intake.handleScreen(roji, detailBottom, now = base + 3_000L)
        assertNotNull("상단 요금과 하단 지명을 잇지 못했어요", result)
        assertEquals(1, store.count())
        assertEquals(CallStatus.ASSIGNED, result!!.call.status)
        assertEquals("정자동", PlaceNormalizer.shortArea(result.call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(result.call.toPlace))
        assertEquals(55_000, result.call.amount)
        assertEquals(PaymentType.CARD, result.call.payment)
        // 자동 입력이 켜져 있으면 장부에도 한 건 들어간다
        val ride = result.ride
        assertNotNull("장부에 들어가지 않았어요", ride)
        assertEquals(1, repo.counts().first)
        assertEquals("정자동", ride!!.fromPlace)
        assertEquals("별내동", ride.toPlace)
        assertEquals(55_000, ride.gross)
        assertEquals(PaymentType.CARD, ride.payment)
    }

    @Test
    fun `v1_1_15 - 상세완료정보를 열어도 같은 콜은 한 건이고 운행 완료로만 올라간다`() {
        settings.autoEntryEnabled = true
        val base = 1_768_100_000_000L
        intake.handleScreen(roji, detailTop, now = base)
        val assigned = intake.handleScreen(roji, detailBottom, now = base + 3_000L)!!
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)

        // 운행을 마치고 `상세완료정보` 를 연 화면 — 제목만 `완료` 로 바뀌고 칸은 같다
        val completeTop = detailTop.map { if (it == "상세배차정보") "상세완료정보" else it }
        val completeBottom = detailBottom.map { if (it == "상세배차정보") "상세완료정보" else it }
        intake.handleScreen(roji, completeTop, now = base + 25 * 60_000L)
        val completed = intake.handleScreen(roji, completeBottom, now = base + 25 * 60_000L + 3_000L)
        assertNotNull(completed)
        assertEquals("같은 콜이 두 줄이 됐어요", 1, store.count())
        assertEquals("같은 콜이 장부에 두 번 들어갔어요", 1, repo.counts().first)
        assertEquals(CallStatus.COMPLETED, completed!!.call.status)
        assertEquals(assigned.call.id, completed.call.id)
    }

    // ============================================================ v1.1.16 — 로지 상세 요금 0원 콜

    /**
     * 사용자 지시 2026-12-14 `"0원콜잡혀야하는데"` — 법인 후불 0원 콜의 `상세배차정보` 한 화면.
     * `요금` 칸에 **`0원` 이 그대로** 적혀 있고, 아래에 `출발지`·`도착지` 가 함께 보인다.
     */
    private val zeroDetail = listOf(
        "상세배차정보", "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기",
        "상황실", "07089490500", "굿서비스 굿서비스", "요금", "0원", "입금액", "0원",
        "고객", "법인 법인명:S/SK주식회사/AXⓐ 김광수/부문장", "메모",
        "[회사]분당정자동 25-1 에스케이유타워", "[자택]남양주별내동.남광하우스토리 ■법인후불/",
        "적요", "[굿서비스 07089490500 23:40] 고객1.0/ 고객과의 거리: 120미터",
        "전화", "0508-5073-8340", "전화2", "전화",
        "출발지", "분당정자동.SKU타워", "상세:경기 성남시 분당구 정자동 25-1 SKU타워",
        "도착지", "경기 남양주시", "별내동)남양주별내동.남광하우스토리",
        "고객ID", "7616", "오더번호", "1354646610",
        "출발지 도착(19분 14초)", "출발지 도착 연기"
    )

    @Test
    fun `v1_1_16 - 로지 상세 요금 0원 법인 콜도 잡은 콜로 장부에 들어간다`() {
        settings.autoEntryEnabled = true
        val result = intake.handleScreen(roji, zeroDetail, now = 1_769_000_000_000L)
        assertNotNull("요금 0원 콜을 놓쳤어요", result)
        assertEquals(0, result!!.call.amount)
        assertEquals(CallStatus.ASSIGNED, result.call.status)
        assertEquals("정자동", PlaceNormalizer.shortArea(result.call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(result.call.toPlace))
        assertEquals(PaymentType.CARD, result.call.payment)

        val ride = result.ride
        assertNotNull("0원 콜이 장부에 안 들어갔어요", ride)
        assertEquals(1, repo.counts().first)
        assertEquals(0, ride!!.gross)
        assertEquals(0, ride.net)
        assertEquals(PaymentType.CARD, ride.payment)
        assertEquals("정자동", ride.fromPlace)
        assertEquals("별내동", ride.toPlace)
    }

    @Test
    fun `v1_1_16 - 요금 0원 상단과 하단을 나눠 읽어도 한 건만 들어간다`() {
        settings.autoEntryEnabled = true
        val base = 1_769_100_000_000L
        // 위쪽 화면 — `요금 0원` 은 읽혔지만 지명(`출발지`·`도착지`)이 아직 없다
        val top = zeroDetail.subList(0, zeroDetail.indexOf("전화"))
        // 아래쪽 화면 — 지명·오더번호만 보이고 `요금` 칸은 화면 밖으로 나갔다
        val bottom = zeroDetail.drop(zeroDetail.indexOf("출발지"))
        assertNull(intake.handleScreen(roji, top, now = base))
        assertEquals(0, store.count())

        val result = intake.handleScreen(roji, bottom, now = base + 3_000L)
        assertNotNull("0원 상단과 하단을 잇지 못했어요", result)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        assertEquals(0, result!!.call.amount)
        assertEquals(PaymentType.CARD, result.call.payment)
        assertEquals("정자동", PlaceNormalizer.shortArea(result.call.fromPlace))
        assertEquals("별내동", PlaceNormalizer.shortArea(result.call.toPlace))
        assertNotNull(result.ride)
        assertEquals(0, result.ride!!.gross)

        // 같은 화면을 다시 읽어도 두 건이 되지 않는다
        intake.handleScreen(roji, bottom, now = base + 30_000L)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
    }

    // ============================================================ v1.1.17 — 출발지 GPS 오저장
    // 실기기 제보(2026-12-14 동선 지도, `attachments/2026-12-15/52895`): `정자동 → 별내동` 콜의 ①
    // `정자동` 이 **별내동** 자리에 찍혔다. 배차 화면을 거치지 않고 운행 완료 화면을 **처음** 읽었을 때
    // 그 순간의 위치(도착지)를 출발지 좌표에도 같이 남긴 탓이다.

    /** 기기의 마지막 위치를 정해 준다 — Robolectric 의 위치 제공자에 넣고 캐시를 비운다 */
    private fun fixGps(lat: Double, lng: Double, ageMs: Long = 0L, accuracy: Float = 5f) {
        shadowOf(context as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val location = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = lat
            longitude = lng
            time = System.currentTimeMillis() - ageMs
            this.accuracy = accuracy
        }
        shadowOf(manager).setLastKnownLocation(LocationManager.GPS_PROVIDER, location)
        LastKnownGps.clear()
    }

    /** 상세배차정보 화면을 운행 완료 화면으로 — 제목만 `완료` 로 바뀌고 칸은 같다 */
    private fun completedDetail(vararg screen: List<String>): List<List<String>> =
        screen.map { lines -> lines.map { if (it == "상세배차정보") "상세완료정보" else it } }

    @Test
    fun `v1_1_17 - 운행 완료로 처음 읽은 콜은 도착지 GPS 만 남긴다`() {
        settings.autoEntryEnabled = true
        // 그때 기기는 손님을 내려 준 **별내동**에 있었다 — 출발지가 아니다
        fixGps(37.6420, 127.1260)
        val base = 1_769_200_000_000L
        val (completeTop, completeBottom) = completedDetail(detailTop, detailBottom)
        assertNull(intake.handleScreen(roji, completeTop, now = base))
        val result = intake.handleScreen(roji, completeBottom, now = base + 3_000L)
        assertNotNull("완료 화면의 콜을 놓쳤어요", result)
        assertEquals(CallStatus.COMPLETED, result!!.call.status)
        assertNull("출발지에 도착지 GPS 가 찍혔어요", result.call.fromLat)
        assertNull(result.call.fromLng)
        assertNotNull("도착지 GPS 는 남아야 해요", result.call.toLat)
        assertEquals(37.6420, result.call.toLat!!, 0.0001)
        assertEquals(127.1260, result.call.toLng!!, 0.0001)
        // 장부에도 도착지 좌표만 들어간다
        val ride = result.ride
        assertNotNull("장부에 들어가지 않았어요", ride)
        assertNull(ride!!.fromLat)
        assertNull(ride.fromLng)
        assertEquals(37.6420, ride.toLat!!, 0.0001)
    }

    @Test
    fun `v1_1_17 - 배차 때 위치를 못 남긴 콜은 완료 위치를 출발지에 넣지 않는다`() {
        settings.autoEntryEnabled = true
        val base = 1_769_300_000_000L
        // 배차 상세 — 그때는 위치를 못 읽었다 (권한·측정 없음)
        assertNull(intake.handleScreen(roji, detailTop, now = base))
        val assigned = intake.handleScreen(roji, detailBottom, now = base + 3_000L)
        assertNotNull(assigned)
        assertEquals(CallStatus.ASSIGNED, assigned!!.call.status)
        assertNull(assigned.call.fromLat)

        // 운행을 마치고 완료 화면 — 이때 잡힌 위치는 **도착지**다
        fixGps(37.6420, 127.1260)
        val (completeTop, completeBottom) = completedDetail(detailTop, detailBottom)
        intake.handleScreen(roji, completeTop, now = base + 25 * 60_000L)
        val completed = intake.handleScreen(roji, completeBottom, now = base + 25 * 60_000L + 3_000L)
        assertNotNull(completed)
        assertEquals(1, store.count())
        assertEquals(CallStatus.COMPLETED, completed!!.call.status)
        assertNull("배차 때 없던 출발지 GPS 에 완료 위치가 들어갔어요", completed.call.fromLat)
        assertNotNull(completed.call.toLat)
        assertEquals(37.6420, completed.call.toLat!!, 0.0001)
        // 저장된 줄도 그대로여야 한다 (다시 열어도 출발지에 도착지 GPS 가 없다)
        val stored = store.byId(assigned.call.id)
        assertNotNull(stored)
        assertNull(stored!!.fromLat)
        assertEquals(37.6420, stored.toLat!!, 0.0001)
    }

    @Test
    fun `v1_1_17 - 배차 화면에서 처음 읽은 콜은 그 위치를 출발지에 남긴다`() {
        settings.autoEntryEnabled = true
        // 배차 순간 기기는 출발지(분당 정자동)에 있었다 — 이때는 출발지 GPS 가 맞다
        fixGps(37.3665, 127.1085)
        val base = 1_769_400_000_000L
        assertNull(intake.handleScreen(roji, detailTop, now = base))
        val assigned = intake.handleScreen(roji, detailBottom, now = base + 3_000L)
        assertNotNull(assigned)
        assertEquals(CallStatus.ASSIGNED, assigned!!.call.status)
        assertEquals(37.3665, assigned.call.fromLat!!, 0.0001)
        assertNull("배차만으로 도착지 GPS 를 지어내면 안 돼요", assigned.call.toLat)
    }

    // ------------------------------------------------ v1.1.19 — 떴던 콜 거리 기준점(내 위치)

    @Test
    fun `v1_1_19 - 떴던 콜도 그 순간의 내 위치를 남긴다`() {
        // 오더 목록을 읽은 순간 기기는 정자동 근처에 있었다 — `내 위치 450m` 를 잴 기준점이다
        fixGps(37.30, 127.10)
        val result = intake.handleScreen(roji, droppedScreen, now = 2_000_000L)
        assertNotNull("떴던 콜을 놓쳤어요", result)
        assertEquals(CallStatus.DROPPED, result!!.call.status)
        assertEquals(37.30, result.call.atLat!!, 0.0001)
        assertEquals(127.10, result.call.atLng!!, 0.0001)
        // 저장된 줄도 같다 — 거리(distance_m)는 워커가 채우므로 여기서는 비었거나 0 이다
        val stored = store.byId(result.call.id)!!
        assertEquals(37.30, stored.atLat!!, 0.0001)
        assertEquals(127.10, stored.atLng!!, 0.0001)
    }

    @Test
    fun `v1_1_19 - 위치 권한이 없으면 내 위치 없이 콜만 남긴다`() {
        // fixGps 를 부르지 않았다 — 권한·fix 가 없으면 거리 칸만 비고 기록은 그대로 남아야 한다
        val result = intake.handleScreen(roji, droppedScreen, now = 3_000_000L)
        assertNotNull(result)
        assertNull(result!!.call.atLat)
        assertNull(result.call.atLng)
        assertNotNull("콜은 남아야 해요", store.byId(result.call.id))
    }

    // ============================================================ v1.1.21
    // 실기기 2026-12-16 — 대구시민·대구사랑 목록이 자동 입력됐고, 콜마너 후불이 현금으로 남았고,
    // 티맵 경유콜이 두 건으로 갈라졌다.

    private val daegucitizen = "ddriver.qtec.com.ddiver"
    private val daegusarang = "ddriver.qtec.com.dsarang"
    private val tmap = "com.tmapmobility.drive.driver"

    /** 대구시민 `당일내역` 목록 — 머리 잔액 `37,431원`, 아래로 이미 끝난 운행 카드가 이어진다 (캡처 `53273`) */
    private fun daeguDailyList() = listOf(
        "대구시민",
        "메뉴", "공지", "당일내역", "GPS ON",
        "37,431원",
        "오더", "완료", "설정",
        "20:56 철곡구암 → 사월역 19,000원",
        "21:04 세번들드에르디안A → 태전동 17,000원",
        "운행 완료"
    )

    @Test
    fun `v1_1_21 - 대구 목록 화면은 잡은 콜 글자가 없으면 자동 등록하지 않는다`() {
        settings.autoEntryEnabled = true
        // 파서는 이 화면을 운행 완료로 읽는다 — 앱별 게이트가 그것을 떴던 콜로 되돌려야 한다
        val parsed = CallScreenParser.parseAll(daeguDailyList())
        assertTrue("테스트 화면이 잡은 콜로 읽히지 않아요: ${parsed.map { it.status }}", parsed.any { it.status.isDriven })
        listOf(daegucitizen to "대구시민", daegusarang to "대구사랑").forEach { (pkg, label) ->
            store.clear()
            repo.clearRides()
            val result = intake.handleScreen(pkg, daeguDailyList(), now = 5_000_000L, appLabel = label)
            assertNotNull("콜은 떴던 콜로 남아야 해요", result)
            assertFalse("목록 화면이 잡은 콜로 올라갔어요: ${result!!.call.status}", result.call.status.isDriven)
            assertNull("목록 화면이 장부에 자동 등록됐어요", result.ride)
            assertEquals("목록 화면이 장부에 자동 등록됐어요", 0, repo.counts().first)
            // 지갑 잔액이 요금으로 들어가지도 않는다
            assertTrue(
                "지갑 잔액이 요금이 됐어요",
                store.recent(10).none { it.amount == 37_431 }
            )
        }
    }

    @Test
    fun `v1_1_21 - 대구 오더상세는 잡은 콜 글자가 있어 장부에 들어간다`() {
        settings.autoEntryEnabled = true
        val detail = listOf(
            "대구시민", "오더상세",
            "출발", "성당동한일병원",
            "도착", "서변동",
            "금액", "26,000원",
            "결제", "현금결제",
            "취소요청", "완 료[587초]", "대 기",
            "닫기"
        )
        val result = intake.handleScreen(daegucitizen, detail, now = 6_000_000L, appLabel = "대구시민")
        assertNotNull(result)
        assertEquals(CallStatus.ASSIGNED, result!!.call.status)
        val ride = result.ride
        assertNotNull("배차된 콜이 장부에 안 들어갔어요", ride)
        assertEquals(26_000, ride!!.gross)
    }

    @Test
    fun `v1_1_21 - 콜마너 현금 0원 상세는 후불요금 칸이 없어도 장부에 후불로 들어간다`() {
        settings.autoEntryEnabled = true
        val t = 7_000_000L
        val first = intake.handleScreen(callmaner, callmanerListNoPayment, now = t, appLabel = "콜마너")!!.ride!!
        assertEquals(PaymentType.CASH, first.payment)
        // 상세에는 `현금` · `0원` 만 있고 `후불요금` 칸이 없다 — 현금 0원은 후불이다
        val detailNoFutureFare = listOf(
            "콜마너",
            "출발지", "청/후)경기 성남시분당구 삼평동", "분당삼평동.H스퀘어N동",
            "도착지", "서울 송파구 신천동 더샵스타리버아파트 101동",
            "요금", "35,000원 (수익금:27,671원)",
            "현금", "0원",
            "고객위치", "출도경로", "길안내", "서명", "운행 시작"
        )
        val result = intake.handleScreen(callmaner, detailNoFutureFare, now = t + 20_000L, appLabel = "콜마너")
        assertEquals("같은 콜이 두 줄이 됐어요", 1, store.count())
        assertEquals("같은 콜이 장부에 두 번 들어갔어요", 1, repo.counts().first)
        assertEquals(PaymentType.CARD, result!!.call.payment)
        assertEquals("장부 기록이 현금으로 남았어요", PaymentType.CARD, repo.rideById(first.id)!!.payment)
    }

    @Test
    fun `v1_1_21 - 티맵 경유콜은 한 건으로 들어가고 두 번째 도착지가 경유지가 된다`() {
        settings.autoEntryEnabled = true
        val t = 8_000_000L
        // 캡처 `53273` 01:21·01:22 — `청담동 → 기안동 65,000원` · `청담동 → 갈현동 65,000원`
        val firstScreen = listOf(
            "티맵 대리", "출발", "청담동", "도착", "기안동", "65,000원", "후불", "배차완료"
        )
        val secondScreen = listOf(
            "티맵 대리", "출발", "청담동", "도착", "갈현동", "65,000원", "후불", "배차완료"
        )
        val first = intake.handleScreen(tmap, firstScreen, now = t, appLabel = "티맵 대리")!!
        assertNotNull(first.ride)
        intake.handleScreen(tmap, secondScreen, now = t + 60_000L, appLabel = "티맵 대리")
        assertEquals("같은 콜이 두 줄이 됐어요", 1, store.count())
        assertEquals("경유콜이 장부에 두 번 들어갔어요", 1, repo.counts().first)
        val ride = repo.rideById(first.ride!!.id)!!
        assertEquals("기안동", ride.toPlace)
        assertEquals("갈현동", ride.viaPlace)
        // 티맵은 화면 금액이 **실수익**이라 장부에는 총매출로 역산해 들어간다 (65,000 ÷ 0.8)
        assertEquals(81_250, ride.gross)
    }

    // ============================================================ v1.1.25
    // 실기기 제보(2026-12-18 02:20 로지분할) — 20:46 `대치동 → 언남동 55,000원` 을 탄 뒤 다른 콜들을 거쳐
    // 2시간 넘게 지난 02:20 에 같은 콜이 다시 읽혔는데, 한쪽은 `대치동`, 다른 쪽은 `대치동 은마아파트` 로
    // 읽혀 장부에 한 건이 더 들어갔다.

    @Test
    fun `v1_1_25 - 다른 콜 뒤 동 이름과 상세 주소가 섞인 같은 콜은 장부에 두 번 안 들어간다`() {
        settings.autoEntryEnabled = true
        val base = 50_000_000L
        val first = intake.handleScreen(
            roji,
            listOf("로지D1", "출발", "대치동", "도착", "언남동", "예상요금 55,000원", "배차완료"),
            now = base,
            appLabel = "로지분할"
        )!!
        assertTrue(first.storedNew)
        assertNotNull("첫 콜이 장부에 안 들어갔어요", first.ride)
        assertEquals(1, repo.counts().first)

        // 그 사이 다른 콜을 한 건 잡았다 (07:00 쯔음)
        intake.handleScreen(
            roji,
            listOf("로지D1", "출발", "삼성동", "도착", "역삼동", "예상요금 45,000원", "배차완료"),
            now = base + 20 * 60_000L,
            appLabel = "로지분할"
        )
        assertEquals(2, repo.counts().first)

        // 5시간 34분 뒤 같은 콜이 상세 주소와 함께 다시 읽혔다 — 새 콜이 아니다
        val again = intake.handleScreen(
            roji,
            listOf("로지D1", "출발", "대치동 은마아파트", "도착", "언남동", "예상요금 55,000원", "배차완료"),
            now = base + 334 * 60_000L,
            appLabel = "로지분할"
        )!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", again.storedNew)
        assertNull("같은 콜이 장부에 두 번 들어갔어요", again.ride)
        assertEquals("같은 콜이 장부에 두 번 들어갔어요", 2, repo.counts().first)
    }

    // ============================================================ v1.1.33
    // 사용자 2026-12-21 제보 — 티맵·카카오 현금콜 `고객에게 받을 현금 29,000원` 이 29,000 ÷ 0.8 = 36,250 으로
    // 장부에 들어갔고, 실수익은 27,804원(보험&세금 3.3%)으로 찍혔다. 사용자: `"카카오현금콜도 이런식이야"`

    @Test
    fun `v1_1_33 - 티맵 현금 29,000원은 역산하지 않고 그대로 29,000원이다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            tmap,
            listOf(
                "고객센터", "운행중", "신고하기",
                "성남시 분당구 정자동 95-1", "몽스베이커리 정자역점",
                "성남시 분당구 이매동 132", "아름마을태영아파트",
                "티맵으로 길안내",
                "고객에게 받을 현금 29,000원", "실수익 23,200P", "운행완료"
            ),
            now = 53_000_000L,
            appLabel = "TMAP 대리 기사님"
        )!!
        assertEquals("tmap", outcome.call.programId)
        assertEquals("현금 표시는 현금이에요", PaymentType.CASH, outcome.call.payment)
        assertEquals(29_000, outcome.call.amount)
        assertTrue("출발지는 정자동이어야 해요: ${outcome.call.fromPlace}", outcome.call.fromPlace.contains("정자동"))
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("현금은 역산하지 않고 29,000원 그대로예요", 29_000, ride.gross)
        assertEquals("수수료 20% = 5,800원", 5_800, ride.feeAmount)
        assertEquals("실수익 23,200 = 29,000 − 5,800", 23_200, ride.net)
        assertEquals("이매동", ride.toPlace)
    }

    @Test
    fun `v1_1_33 - 카카오T 현금 화면도 실수익 P 가 찍혀도 29,000원 그대로다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            kakao,
            listOf(
                "카카오T 대리",
                "성남시 분당구 정자동 95-1", "몽스베이커리 정자역점",
                "성남시 분당구 이매동 132", "아름마을태영아파트",
                "고객에게 받을 현금 29,000원", "실수익 23,200P",
                "고객과 통화", "고객과 메시지", "밀어서 고객에게 도착알림"
            ),
            now = 54_000_000L,
            appLabel = "카카오T 대리"
        )!!
        assertEquals("현금 표시는 현금이에요", PaymentType.CASH, outcome.call.payment)
        assertEquals(29_000, outcome.call.amount)
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("현금은 역산하지 않고 29,000원 그대로예요", 29_000, ride.gross)
        assertEquals(5_800, ride.feeAmount)
        assertEquals(23_200, ride.net)
    }

    @Test
    fun `v1_1_33 - 티맵 후불 실수익 24,000P 는 지금처럼 30,000원으로 역산한다`() {
        val outcome = readAsApp(
            pkg = tmap,
            label = "TMAP 대리 기사님",
            screen = listOf("TMAP 대리 기사님", "출발", "수내역", "도착", "판교역", "실수익 24,000P", "운행 중")
        )
        assertEquals(PaymentType.CARD, outcome.call.payment)
        assertEquals(24_000, outcome.call.amount)
        val ride = outcome.ride!!
        assertEquals("후불은 지금처럼 ÷0.8 역산해요", 30_000, ride.gross)
        assertEquals(6_000, ride.feeAmount)
        assertEquals(24_000, ride.net)
    }

    @Test
    fun `v1_1_33 - 카카오T 후불 50,000P 는 지금처럼 역산한다`() {
        val outcome = readAsApp(
            pkg = kakao,
            label = "카카오T 대리",
            screen = listOf("카카오T 대리", "출발", "정자동", "도착", "역삼역", "카드 | 확정", "50,000 P", "배차완료")
        )
        assertEquals(PaymentType.CARD, outcome.call.payment)
        assertEquals(50_000, outcome.call.amount)
        assertEquals("후불은 지금처럼 ÷0.8 역산해요", 62_500, outcome.ride!!.gross)
    }

    // ============================================================ v1.1.38
    // 사용자 2026-12-24 23:45~23:47 제보 — 티맵 대리 `경유지1:` 콜 1건(29,000원 · 실수익 23,200P · 후불)이
    // `오늘 운행` 에 3건으로 들어갔다 (`23:41 구갈동→신갈동`, `23:41 구갈동→신갈동→구갈동`, `23:46 구갈동→신갈동`).

    /** 실기기 `최근 읽은 콜 화면` 18줄 원문 그대로 (23:45:12 · 23:47:00 두 번 같은 18줄) */
    private fun tmapWaypointCapture() = listOf(
        "고객과의 만남",
        "콜 취소",
        "BMW 5시리즈(7세대)",
        "|",
        "용인시 기흥구 구갈동 361-3",
        "오리촌",
        "경유지1: 구갈동 엘리트빌",
        "용인시 기흥구 신갈동 736",
        "신흥덕 롯데캐슬 레이시티 102동",
        "고객님과 기사님 안전 및 서비스 품질을 위한 콜 모니터링 중입니다.",
        "실수익 23,200P",
        "12******",
        "고객과의 대화",
        "받은 메시지가 없습니다.",
        "chat",
        "대화하기",
        "call",
        "전화하기"
    )

    @Test
    fun `v1_1_38 - 티맵 경유지 콜이 경유지 유무가 다른 화면으로 세 번 읽혀도 한 건이다`() {
        settings.autoEntryEnabled = true
        val full = tmapWaypointCapture()
        val noVia = full.filterNot { it.startsWith("경유지") }
        val t0 = 1_700_000_000_000L
        val label = "TMAP 대리 기사님"

        // ① 23:41 경유지 줄이 빠진 화면 — 먼저 `구갈동 → 신갈동` 으로 들어간다
        val first = intake.handleScreen(tmap, noVia, now = t0, appLabel = label)!!
        assertTrue(first.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        val rideId = first.ride!!.id
        assertEquals(29_000, first.ride!!.gross)

        // ② 20초 뒤 `경유지1:` 이 붙은 같은 화면 — 새 줄·새 기록 없이 경유지를 합친다
        val second = intake.handleScreen(tmap, full, now = t0 + 20_000L, appLabel = label)!!
        assertFalse("경유지가 붙었다고 새 줄을 만들면 안 돼요", second.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        val merged = store.byId(first.call.id)!!
        assertEquals("경유지가 기존 줄에 합쳐져야 해요", "구갈동 엘리트빌", merged.viaPlace)
        assertEquals("도착지가 신갈동이어야 해요", "용인시 기흥구 신갈동 736", merged.toPlace)
        val mergedRide = repo.rideById(rideId)!!
        assertEquals("장부 카드도 구갈동", "구갈동", mergedRide.fromPlace)
        assertEquals("장부 카드 경유지 구갈동", "구갈동", mergedRide.viaPlace)
        assertEquals("장부 카드 도착지 신갈동", "신갈동", mergedRide.toPlace)
        assertEquals(29_000, mergedRide.gross)
        assertEquals(23_200, mergedRide.net)
        assertEquals(PaymentType.CARD, mergedRide.payment)

        // ③ 5분 10초 뒤 같은 18줄이 다시 읽혀도, ④ 6분 뒤 경유지 빠진 화면이 다시 읽혀도 한 건 그대로
        val third = intake.handleScreen(tmap, full, now = t0 + 5 * 60_000L + 10_000L, appLabel = label)!!
        assertFalse(third.storedNew)
        val fourth = intake.handleScreen(tmap, noVia, now = t0 + 6 * 60_000L, appLabel = label)!!
        assertFalse("6분 뒤 재인식이 새 건을 만들면 안 돼요", fourth.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        assertEquals("경유지는 그대로 남아야 해요", "구갈동 엘리트빌", store.byId(first.call.id)!!.viaPlace)
        assertEquals(rideId, repo.rideById(rideId)!!.id)
        assertEquals("구갈동", repo.rideById(rideId)!!.viaPlace)
    }

    @Test
    fun `v1_1_38 - 경유지와 도착지가 뒤바뀌어 저장된 줄도 다시 읽으면 제경로로 고친다`() {
        val t0 = 1_700_000_000_000L
        // v1.1.37 이 23:41 에 저장했던 잘못된 줄 — via 에 신갈동, to 에 `경유지1:` 경유지가 들어갔다
        val wrongId = store.insert(
            SeenCall(
                capturedAt = t0,
                programId = "tmap",
                programLabel = "티맵 대리",
                fromPlace = "용인시 기흥구 구갈동 361-3",
                viaPlace = "용인시 기흥구 신갈동 736",
                toPlace = "경유지1: 구갈동 엘리트빌",
                amount = 23_200,
                payment = PaymentType.CARD,
                status = CallStatus.ASSIGNED
            )
        )
        val outcome = intake.handleScreen(
            tmap, tmapWaypointCapture(), now = t0 + 5 * 60_000L, appLabel = "TMAP 대리 기사님"
        )!!
        assertFalse("같은 콜인데 새 줄이 또 생겼어요", outcome.storedNew)
        assertEquals(1, store.count())
        val fixed = store.byId(wrongId)!!
        assertEquals("용인시 기흥구 구갈동 361-3", fixed.fromPlace)
        assertEquals("구갈동 엘리트빌", fixed.viaPlace)
        assertEquals("용인시 기흥구 신갈동 736", fixed.toPlace)
    }

    @Test
    fun `v1_1_38 - 티맵 경유지 콜을 두 번 저장하지 않고 경유지까지 장부에 한 번만 들어간다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_700_100_000_000L
        val label = "TMAP 대리 기사님"
        // 경유지와 도착지 순서가 바뀐 18줄 화면이 연속으로 두 번 — 한 건만 저장된다
        val a = intake.handleScreen(tmap, tmapWaypointCapture(), now = t0, appLabel = label)!!
        val b = intake.handleScreen(tmap, tmapWaypointCapture(), now = t0 + 30_000L, appLabel = label)!!
        assertTrue(a.storedNew)
        assertFalse(b.storedNew)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        val ride = repo.rideById(a.ride!!.id)!!
        assertEquals("구갈동", ride.fromPlace)
        assertEquals("구갈동", ride.viaPlace)
        assertEquals("신갈동", ride.toPlace)
        assertEquals(29_000, ride.gross)
        assertEquals(23_200, ride.net)
        assertEquals(PaymentType.CARD, ride.payment)
    }

    // ============================================================ v1.1.39
    // 사용자 2026-12-25 21:32 제보 — 처음 뜼 요약 카드(`정자동 킨스타워 → 수원시 영통구 망포동 488`, 경유지 없음) 뒤
    // 30초 뒤 배차 화면(`경유지1: 죽전동` 둥줄 경유지)를 읽었는데도 `오늘 운행` 카드가 `정자동 → 망포동` 으로 남았다.

    /** 배차 전 요약 카드 — 출발 `정자동 킨스타워`, 경유지 없음, 도착 `수원시 영통구 망포동 488`, 실수익 40,000P */
    private fun tmapSummaryCard() = listOf(
        "티맵 대리 기사님",
        "콜 취소",
        "정자동 킨스타워 → 수원시 영통구 망포동 488",
        "실수익 40,000P"
    )

    /** 실기기 티맵 배차 화면 17줄 원문 그대로 (2026-12-25 21:34) */
    private fun tmapDeathJeonWaypointCapture() = listOf(
        "출발지로 이동",
        "콜 취소",
        "티맵콜",
        "르노(삼성) 그랑 콜레오스 하... | 14******",
        "고객과의 대화",
        "받은 메시지가 없습니다.",
        "대화하기",
        "전화하기",
        "성남시 분당구 정자동 25-1",
        "킨스타워",
        "경유지1: 죽전동",
        "e편한세상죽전프리미어포레아파트",
        "수원시 영통구 망포동 488",
        "망포늘푸른벽산아파트 112동",
        "지도로 위치보기",
        "실수익 40,000P",
        "고객에게 도착알림"
    )

    @Test
    fun `v1_1_39 - 요약 카드 뒤 죽전동 경유지 배차 화면이 오면 경유지까지 한 건으로 들어간다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_700_200_000_000L
        val label = "TMAP 대리 기사님"

        // ① 21:32 요약 카드 — 경유지 없이 먼저 잡힌다 (떴던 콜)
        val first = intake.handleScreen(tmap, tmapSummaryCard(), now = t0, appLabel = label)!!
        assertTrue(first.storedNew)
        assertEquals(CallStatus.DROPPED, first.call.status)
        assertEquals("정자동 킨스타워", first.call.fromPlace)
        assertEquals("", first.call.viaPlace)
        assertEquals("수원시 영통구 망포동 488", first.call.toPlace)
        assertEquals(1, store.count())
        assertEquals("배차 전에는 장부에 들어가지 않는다", 0, repo.counts().first)

        // ② 30초 뒤 `경유지1: 죽전동` 배차 화면 — 새 줄 없이 기존 줄을 올리고 경유지를 채운다
        val second = intake.handleScreen(tmap, tmapDeathJeonWaypointCapture(), now = t0 + 30_000L, appLabel = label)!!
        assertFalse("같은 콜인데 새 줄이 또 생겼어요", second.storedNew)
        assertEquals(1, store.count())
        assertEquals("장부에는 한 건만", 1, repo.counts().first)

        val merged = store.byId(first.call.id)!!
        assertEquals(CallStatus.ASSIGNED, merged.status)
        assertEquals("경유지가 기존 줄에 합쳐져야 해요", "죽전동 e편한세상죽전프리미어포레아파트", merged.viaPlace)
        assertEquals("도착지는 망포동 주소 그대로", "수원시 영통구 망포동 488", merged.toPlace)

        val ride = repo.rideById(second.ride!!.id)!!
        assertEquals("정자동", ride.fromPlace)
        assertTrue("경유지에 죽전동: ${ride.viaPlace}", ride.viaPlace.contains("죽전동"))
        assertEquals("망포동", ride.toPlace)
        assertEquals(50_000, ride.gross)
        assertEquals(40_000, ride.net)
        assertEquals(PaymentType.CARD, ride.payment)
    }

    @Test
    fun `v1_1_39 - 이미 들어간 경유지가 있는 줄은 경유지 없는 화면을 다시 읽어도 경유지를 지우지 않는다`() {
        val t0 = 1_700_300_000_000L
        val label = "TMAP 대리 기사님"
        val full = tmapDeathJeonWaypointCapture()
        val noVia = full.filterNot { it.startsWith("경유지") }.filterNot { it.startsWith("e편한세상") }

        val first = intake.handleScreen(tmap, full, now = t0, appLabel = label)!!
        assertTrue(first.storedNew)
        val via = store.byId(first.call.id)!!.viaPlace
        assertTrue("경유지에 죽전동: $via", via.contains("죽전동"))

        // 경유지 줄이 빠진 화면이 30초 뒤 다시 읽혀도 경유지는 남는다
        val second = intake.handleScreen(tmap, noVia, now = t0 + 30_000L, appLabel = label)!!
        assertFalse(second.storedNew)
        assertEquals(1, store.count())
        assertEquals("경유지를 빈 값으로 객체 쓰지 않는다", via, store.byId(first.call.id)!!.viaPlace)
    }

    // ============================================================ v1.1.40
    // 사용자 2026-12-26 00:41 제보 — 티맵 현금 콜 `고객에게 받을 현금 48,000원` + `실수익 42,400P (보너스 포함)`
    //  · v1.1.33 규칙(현금이 이긴다)으로는 48,000원 총매출 · 실수익 36,816원으로 저장돼 지원금 4,000원이 사라졌다.
    //  · 실수익 42,400원이 수수료 차감 후 금액 → 42,400 ÷ 0.8 = 53,000원 총매출 · 수수료 10,600원 · 순수익 42,400원(보험 전)

    @Test
    fun `v1_1_40 - 티맵 보너스 현금 콜은 총매출 53,000원 · 순수익 42,400원으로 장부에 들어간다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            tmap,
            listOf(
                "고객센터", "운행중", "신고하기",
                "오산시 원동 805-1", "원동청구아파트",
                "안성시 대덕면 466-9", "신화원룸",
                "티맵으로 길안내",
                "고객에게 받을 현금 48,000원", "실수익 42,400P (보너스 포함)", "운행완료"
            ),
            now = 55_000_000L,
            appLabel = "TMAP 대리 기사님"
        )!!
        assertEquals("tmap", outcome.call.programId)
        assertEquals("실수익 42,400 을 저장해요", 42_400, outcome.call.amount)
        assertEquals("보너스 화면은 후불(÷0.8 역산)로 봐요", PaymentType.CARD, outcome.call.payment)
        assertTrue("출발지는 원동이어야 해요: ${outcome.call.fromPlace}", outcome.call.fromPlace.contains("원동"))
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("42,400 ÷ 0.8 = 53,000원", 53_000, ride.gross)
        assertEquals("수수료 20% = 10,600원", 10_600, ride.feeAmount)
        assertEquals("보험 전 순수익 42,400원", 42_400, ride.net)
        assertEquals("대덕면", ride.toPlace)
    }

    // ---- v1.1.40 (2) 콜마너 번지 숫자 오인 — 2026-12-26 01:03 제보 (`충북 음성군 금왕읍` / `금왕읍/무극리 93`)
    //  번지 `93` 이 `93,000원` 으로 장부에 들어갔다 (01:03 가사동 → 금왕읍 93,000원 · 실수익 70,163원).

    @Test
    fun `v1_1_40 - 콜마너 금왕읍 무극리 93 상세 화면은 60,000원 현금으로 장부에 들어간다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen(
            "com.callmanerdriver2sharp1",
            listOf(
                "고객전화", "상황실",
                "지사명", "카카오T대리(카카오T대리)",
                "고객명", "***",
                "출발지", "경기 안성시 가사동", "(제휴)보개농업협동조합",
                "도착지", "충북 음성군 금왕읍", "금왕읍/무극리 93",
                "출도", "경로거리 : 43.6km", "(예상소요시간 : 36분)",
                "적요", "/",
                "요금", "60,000원 (예상 수익금: 47,436원)",
                "현금", "60000원",
                "입금합계", "합계 : 0원",
                "차감합계", "합계 : 12,564원", "예상 운행수수료 : 12,000원", "예상 고용보험료 : 261원", "예상 산재보험료 : 303원",
                "고객위치", "출도경로", "길안내", "배차 취소", "도착 알림"
            ),
            now = 56_000_000L,
            appLabel = "콜마너"
        )!!
        assertEquals("colmaner", outcome.call.programId)
        assertEquals("번지 93 이 아니라 요금 60,000원이에요", 60_000, outcome.call.amount)
        assertEquals("현금 60000원", PaymentType.CASH, outcome.call.payment)
        assertTrue("출발지는 가사동: ${outcome.call.fromPlace}", outcome.call.fromPlace.contains("가사동"))
        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("현금 60,000원을 그대로 총매출로 써요 (÷0.8 역산 없음)", 60_000, ride.gross)
        assertEquals("수수료 20% = 12,000원", 12_000, ride.feeAmount)
        assertEquals(PaymentType.CASH, ride.payment)
        assertEquals("금왕읍", ride.toPlace)
    }

    // ============================================================ v1.1.41 — 로지D2 경유 사슬 · 괄호 도착지 — 장부까지
    // 실기기 2026-12-26 20:07 로지D2 상세배차정보 (오더 1355885969 · 40,000원)
    //  · 오늘 운행 카드가 `정자동 → 파크207동` 으로 찍히고(`역삼아이파크207동` 이 `파크207동` 으로 잘림),
    //    잡은 콜 배너에 `경유/경유/정…` 이 보였다.

    private fun rojiD2Detail1141() = listOf(
        "상세배차정보", "상황실", "1588-9479", "요금", "40000원", "입금액", "8000원",
        "고객", "일반 V9-해0-동-구병모", "메모", "★★★근거리기사님/55세이하기사님/비흡연/",
        "킥보드,흡금지/약속시간엄수★★★",
        "적요", "[(HN)1588-1911/5965 20:03] ★★★근거리기사님/55세이하기사님/비흡연/",
        "전화", "0508-5066-3783", "전화2", "전화",
        "출발지", "경유/", "정자동백궁프라자1차지하1층>이매동106-6>",
        "상세:경기 성남시 분당구 정자동 159-1", "백궁프라자1차",
        "도착지", "서울 강남구 역삼동)역삼아이파크207동",
        "고객ID", "2057", "오더번호", "1355885969", "차량번호", "벤츠 S",
        "경로 안내", "출발지 지도", "완료 처리", "배차 취소", "갱신", "닫기"
    )

    @Test
    fun `v1_1_41 - 로지D2 경유 콜은 정자동에서 이매동 거쳐 역삼동으로 장부에 들어간다`() {
        settings.autoEntryEnabled = true
        val outcome = intake.handleScreen("com.logisoft.Logi5", rojiD2Detail1141(), now = 60_000_000L, appLabel = "로지D2")!!
        val call = outcome.call
        assertEquals("roji", call.programId)
        assertEquals(40_000, call.amount)
        assertEquals(CallStatus.ASSIGNED, call.status)
        assertEquals("잡은 콜에 경유/ 가 붙으면 안 돼요", "정자동백궁프라자1차지하1층", call.fromPlace)
        assertEquals("이매동106-6", call.viaPlace)
        assertEquals("서울 강남구 역삼동)역삼아이파크207동", call.toPlace)

        val ride = repo.rideById(outcome.ride!!.id)!!
        assertEquals("정자동", ride.fromPlace)
        assertEquals("이매동", ride.viaPlace)
        assertEquals("역삼동", ride.toPlace)
        assertEquals("정자동 → 이매동 → 역삼동", com.youngsu.daeriledger.util.RideListLabel.route(ride))
        assertEquals("로지·대리는 총매출 40,000원 그대로", 40_000, ride.gross)
        assertEquals("수수료 20% = 8,000원", 8_000, ride.feeAmount)
        assertEquals(PaymentType.CASH, ride.payment)
    }

    // ============================================================ v1.1.44 — 고유 번호로 중복 차단
    // 실기기 제보 (2026-12-27 05:24~05:31): 01:17 로지 `금촌동 → 법원읍`(40,000원) 상세완료정보를
    // 05:22 에 다시 열었더니, 2시간 창과 다른 콜(02:58)이 지난 상태라 주소 글자 비교로 넘어가 같은 콜이
    // 05:22 로 한 번 더 입력됐다. 사용자가 빨간 동그라미로 짚은 화면의 고유 번호:
    //  · 로지 `발주사 이용개시번호 92201490447` (캡처 `55088`)
    //  · 콜마너 `운행번호 198050332:An(카카오 ID:507618352)` (캡처 `55086`)

    /** `55088` — 로지 `상세완료정보` 한 화면 (`발주사 이용개시번호` · `오더번호` 포함) */
    private fun logiCompleteOf0117(
        destination: String = "경기 파주시 법원읍)파주법원읍웅담리웅담초교/",
        launchNo: String? = "92201490447",
        orderNo: String? = "1355900111",
        fare: String = "40000원",
        origin: String = "금촌동봉마담살롱",
        originDetail: String = "상세:경기 파주시 금촌동 960-7 봉마담쌀롱"
    ): List<String> {
        val lines = ArrayList<String>()
        lines += listOf("상세완료정보", "상황실", "070-8949-0208", "전화", "성심대리(이코노미) 더원드라이브")
        if (launchNo != null) lines += listOf("발주사 이용개시번호", launchNo)
        lines += listOf("요금", fare, "서명", "입금액", "8000원", "고객", "일반 일반", "메모", "적요")
        lines += "[성심대리(이코노미) 070-8949-0208 01:16] {카드40,000/종료10분후자동충전}"
        lines += listOf("고객과의 거리: 52197미터", "전화 먼저! 안전운행!", "전화", "000-0000-5569", "전화2")
        lines += listOf("출발지", origin, originDetail)
        lines += listOf("도착지", destination)
        lines += listOf("고객ID", "5569")
        if (orderNo != null) lines += listOf("오더번호", orderNo)
        lines += listOf("경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기")
        return lines
    }

    /** `55086` — 콜마너 상세 (`운행번호 198050332:An(카카오 ID:507618352)` · 37,000원 후불) */
    private fun colmanerDetailOf0258(
        destination: String = "법원읍웅담초교",
        fare: String = "37,000원 (수익금:27,676원)",
        tripNo: List<String>? = listOf("운행번호", "198050332:An(카카오", "ID:507618352)")
    ): List<String> {
        val lines = ArrayList<String>()
        lines += listOf("위치 : 정자동 파빌리온골프장 잔액 : 24,000원", "고객전화", "상황실")
        lines += listOf("출발지", "경기 파주시 금촌동", "금촌동봉마담살롱")
        lines += listOf("도착지", "경기 파주시 법원읍", destination)
        lines += listOf("적요", "{후불37K|완료오전09시입금}/", "요금", fare, "현금", "0원")
        lines += listOf("입금합계", "합계 : 37,000원", "후불요금 : 37,000원")
        lines += listOf(
            "차감합계", "합계 : 9,324원", "운행수수료 : 7,400원", "고용보험료 : 161원",
            "건당보험료 : 1,576원", "산재보험료 : 187원"
        )
        lines += listOf("상황실 연락처", "16448830", "접수시간", "2026-12-27 오전02:58:52")
        lines += listOf("배차시간", "2026-12-27 오전02:58:54")
        if (tripNo != null) lines += tripNo
        lines += listOf("고객위치", "출도경로", "길안내")
        return lines
    }

    private val colmanerPkg = "com.callmanerdriver2sharp1"

    @Test
    fun `v1_1_44 - 로지 01시17분 콜을 05시22분에 다시 열어도 같은 발주사 이용개시번호면 중복 입력되지 않는다`() {
        settings.autoEntryEnabled = true
        val t0117 = 1_767_000_000_000L
        val first = intake.handleScreen(roji, logiCompleteOf0117(), now = t0117)!!
        assertTrue(first.storedNew)
        assertEquals(CallStatus.COMPLETED, first.call.status)
        assertEquals("logi:launch:92201490447|logi:order:1355900111", first.call.externalKey)
        assertEquals("장부에 01:17 한 건", 1, repo.counts().first)

        // 02:58 — 그 사이 다른 콜(콜마너 37,000원)을 잡았다
        val second = intake.handleScreen(
            colmanerPkg, colmanerDetailOf0258(), now = t0117 + 101 * 60_000L, appLabel = "콜마너"
        )!!
        assertTrue(second.storedNew)
        assertEquals("colmaner", second.call.programId)
        assertEquals("장부에 01:17 · 02:58 두 건", 2, repo.counts().first)
        assertEquals(2, store.count())

        // 05:22 — 4시간 5분 뒤, 같은 발주사 이용개시번호. 오더번호 칸은 화면에 없고 도착지 표기도 조금 다르다
        val t0522 = t0117 + 4 * 60 * 60_000L + 5 * 60_000L
        // 번호가 없을 때의 기존 규칙으로는 못 잡는 상황임을 먼저 확인한다
        assertNull(
            "기존 규칙만으로는 4시간 뒤 변형 표기를 놓쳐야 이 테스트가 의미 있다",
            store.findRecentDuplicate(
                "roji", "금촌동봉마담살롱", "경기 파주시 법원읍)법원읍 웅담초등학교 정문", 40_000, t0522,
                newStatus = CallStatus.COMPLETED
            )
        )
        val again = intake.handleScreen(
            roji,
            logiCompleteOf0117(destination = "경기 파주시 법원읍)법원읍 웅담초등학교 정문", orderNo = null),
            now = t0522
        )!!
        assertFalse("같은 발주사 이용개시번호인데 새 콜로 들어갔어요", again.storedNew)
        assertEquals(first.call.id, again.call.id)
        assertEquals("새 줄이 생기면 안 돼요", 2, store.count())
        assertEquals("장부에도 01:17 · 02:58 두 건 그대로", 2, repo.counts().first)
        assertEquals("처음 읽은 금액을 지킨다", 40_000, again.call.amount)
        assertEquals(CallStatus.COMPLETED, again.call.status)
        assertEquals(
            "기존 고유 번호는 빈 값으로 덮이지 않는다",
            "logi:launch:92201490447|logi:order:1355900111",
            store.byId(first.call.id)!!.externalKey
        )
    }

    @Test
    fun `v1_1_44 - 발주사 이용개시번호가 없어도 같은 오더번호면 4시간 뒤 다시 열린 같은 콜을 막는다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_100_000_000L
        val first = intake.handleScreen(roji, logiCompleteOf0117(), now = t0)!!
        val later = t0 + 4 * 60 * 60_000L + 5 * 60_000L
        val again = intake.handleScreen(
            roji,
            logiCompleteOf0117(
                destination = "경기 파주시 법원읍)법원읍 웅담초등학교 정문",
                launchNo = null,
                orderNo = "1355900111"
            ),
            now = later
        )!!
        assertFalse("같은 오더번호인데 새 콜로 들어갔어요", again.storedNew)
        assertEquals(first.call.id, again.call.id)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        assertEquals("logi:order:1355900111", store.byId(first.call.id)!!.externalKey.substringAfter("|"))
    }

    @Test
    fun `v1_1_44 - 같은 발주사 이용개시번호면 도착지와 요금이 달라도 같은 콜로 막는다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_200_000_000L
        val first = intake.handleScreen(roji, logiCompleteOf0117(), now = t0)!!
        val later = t0 + 5 * 60 * 60_000L
        val again = intake.handleScreen(
            roji,
            logiCompleteOf0117(
                destination = "경기 파주시 법원읍)웅담초교 앞 정류장",
                launchNo = "92201490447",
                orderNo = null,
                fare = "45000원"
            ),
            now = later
        )!!
        assertFalse("같은 발주사 이용개시번호인데 요금이 달라 새 콜로 들어갔어요", again.storedNew)
        // v1.1.48 — 같은 오더 번호의 요금 정정은 기존 줄과 장부 기록에 반영한다 (처음 40,000원을 지키지 않는다)
        assertEquals("같은 오더 번호의 새 요금 45,000원으로 고친다", 45_000, again.call.amount)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        val updated = repo.rideById(first.ride!!.id)!!
        assertEquals(45_000, updated.gross)
        assertEquals("수수료 20% = 9,000원", 9_000, updated.feeAmount)
        assertEquals("건당 보험료 1,500원", 1_500, updated.insuranceAmount)
        assertEquals("순수익 34,500원", 34_500, updated.net)
    }

    @Test
    fun `v1_1_44 - 고유 번호가 다르면 같은 동·같은 요금이어도 새 콜로 통과한다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_300_000_000L
        val first = intake.handleScreen(roji, logiCompleteOf0117(), now = t0)!!
        assertTrue(first.storedNew)
        val later = t0 + 4 * 60 * 60_000L + 5 * 60_000L
        val second = intake.handleScreen(
            roji,
            logiCompleteOf0117(
                destination = "경기 파주시 법원읍)웅담초교 앞 정류장",
                launchNo = "92201490555",
                orderNo = "1355900222"
            ),
            now = later
        )!!
        assertTrue("다른 고유 번호의 새 콜을 같은 콜로 막았어요", second.storedNew)
        assertEquals(2, store.count())
        assertEquals("같은 동·같은 요금이어도 새 운행으로 장부에 들어간다", 2, repo.counts().first)
        assertEquals("92201490555", store.byId(second.call.id)!!.externalKey.substringAfter("logi:launch:").substringBefore("|"))
    }

    @Test
    fun `v1_1_44 - 콜마너 운행번호를 고유 번호로 저장하고 같은 운행번호 재열람을 막는다`() {
        settings.autoEntryEnabled = true
        val t0258 = 1_767_400_000_000L
        val first = intake.handleScreen(colmanerPkg, colmanerDetailOf0258(), now = t0258, appLabel = "콜마너")!!
        assertTrue(first.storedNew)
        assertEquals("colmaner", first.call.programId)
        assertEquals(37_000, first.call.amount)
        assertEquals(CallStatus.ASSIGNED, first.call.status)
        assertEquals(PaymentType.CARD, first.call.payment)
        assertEquals("cm:ride:198050332|cm:kakao:507618352", first.call.externalKey)
        assertEquals(1, repo.counts().first)

        // 4시간 5분 뒤 같은 운행번호 — 도착지 표기와 요금 글자가 조금 다르다
        val later = t0258 + 4 * 60 * 60_000L + 5 * 60_000L
        val again = intake.handleScreen(
            colmanerPkg,
            colmanerDetailOf0258(destination = "웅담초등학교 정문", fare = "38,000원 (수익금:28,444원)"),
            now = later,
            appLabel = "콜마너"
        )!!
        assertFalse("같은 운행번호인데 새 콜로 들어갔어요", again.storedNew)
        assertEquals(first.call.id, again.call.id)
        // v1.1.48 — 같은 고유 번호(운행번호)의 요금 정정은 기존 줄에 반영한다 (37,000 → 38,000)
        assertEquals(38_000, again.call.amount)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        assertEquals(38_000, repo.rideById(first.ride!!.id)!!.gross)
    }

    @Test
    fun `v1_1_44 - 콜마너는 운행번호만 또는 카카오 ID만 겹쳐도 중복을 막는다`() {
        settings.autoEntryEnabled = true
        val t0258 = 1_767_600_000_000L
        val first = intake.handleScreen(colmanerPkg, colmanerDetailOf0258(), now = t0258, appLabel = "콜마너")!!
        assertTrue(first.storedNew)
        assertEquals("cm:ride:198050332|cm:kakao:507618352", first.call.externalKey)

        // 4시간 뒤 — 운행번호 앞자리 숫자만 남은 재열람 (점·주소도 다르다)
        val later = t0258 + 4 * 60 * 60_000L
        val rideOnly = colmanerDetailOf0258(
            destination = "웅담초등학교 정문", fare = "38,000원 (수익금:28,444원)",
            tripNo = listOf("운행번호", "198050332")
        )
        // 4시간 뒤 — 운행번호가 아니라 괄호 안 카카오 ID 만 보이는 재열람
        val kakaoOnly = colmanerDetailOf0258(
            destination = "웅담초등학교 정문", fare = "38,000원 (수익금:28,444원)",
            tripNo = listOf("운행번호", "An(카카오 ID:507618352)")
        )
        // 고유 번호가 없을 때의 기존 규칙으로는 못 잡는 상황임을 먼저 확인한다
        assertNull(
            store.findRecentDuplicate(
                "colmaner", "금촌동봉마담살롱", "법원읍 웅담초등학교 정문", 38_000, later,
                newStatus = CallStatus.ASSIGNED
            )
        )
        val againRide = intake.handleScreen(colmanerPkg, rideOnly, now = later, appLabel = "콜마너")!!
        assertFalse("운행번호만 겹쳤는데 새 콜로 들어갔어요", againRide.storedNew)
        assertEquals(first.call.id, againRide.call.id)
        val againKakao = intake.handleScreen(colmanerPkg, kakaoOnly, now = later + 60_000L, appLabel = "콜마너")!!
        assertFalse("카카오 ID 만 겹쳤는데 새 콜로 들어갔어요", againKakao.storedNew)
        assertEquals(first.call.id, againKakao.call.id)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        // 같은 운행번호의 요금 정정(37,000 → 38,000)이 기존 줄에 반영된다 (v1.1.48)
        assertEquals(38_000, againKakao.call.amount)
    }

    @Test
    fun `v1_1_44 - 로지 상단과 하단이 따로 들어와도 두 번호를 모두 들고 같은 콜로 합쳐진다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_700_000_000L
        val full = logiCompleteOf0117()
        val splitAt = full.indexOf("출발지")
        val top = full.take(splitAt) // 발주사 이용개시번호만 보임 (요금·적요)
        val bottom = full.drop(splitAt) // 오더번호만 보임 (출발지·도착지·오더번호)
        assertNull("상단만으로는 지명이 없어 콜이 아닙니다", intake.handleScreen(roji, top, now = t0))
        val result = intake.handleScreen(roji, bottom, now = t0 + 2_000L)!!
        assertTrue(result.storedNew)
        assertEquals("logi:launch:92201490447|logi:order:1355900111", result.call.externalKey)
        assertEquals(
            "두 번호를 모두 저장한다",
            "logi:launch:92201490447|logi:order:1355900111",
            store.byId(result.call.id)!!.externalKey
        )
    }

    @Test
    fun `v1_1_44 - 고유 번호가 있는 줄은 번호 없는 화면을 다시 읽어도 번호를 잃지 않는다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_500_000_000L
        val first = intake.handleScreen(roji, logiCompleteOf0117(), now = t0)!!
        // 30초 뒤, 번호 없이 구간·요금만 적힌 요약 카드 — 같은 콜을 다시 읽은 것이다
        val summary = listOf(
            "로지D2", "금촌동봉마담살롱 → 경기 파주시 법원읍)파주법원읍웅담리웅담초교/",
            "예상요금 40,000원", "운행 완료"
        )
        val again = intake.handleScreen(roji, summary, now = t0 + 30_000L)
        assertNotNull(again)
        assertFalse("같은 콜인데 새 줄이 생겼어요", again!!.storedNew)
        assertEquals(first.call.id, again.call.id)
        assertEquals(
            "번호가 없는 화면으로 다시 읽어도 기존 고유 번호를 지킨다",
            "logi:launch:92201490447|logi:order:1355900111",
            store.byId(first.call.id)!!.externalKey
        )
        assertEquals(1, store.count())
    }

    // ============================================================ v1.1.48 — 로지 약칭 · 0원 요금 수정 · 같은 오더 요금 정정
    // 실기기 제보(2026-12-28 19:31·21:35): `정자동 → 운중동` 30,000원 콜(실수익 21,842원)을 2시간 4분 뒤
    // 같은 앱 카드가 `분당정자 → 분당운중동.산운1단...` 으로 다시 보여 주어 장부에 두 건이 들어갔다.

    /** 로지 `상세배차정보` 한 화면 — `분당정자동.SKU타워 → 분당운중동.산운1단지아파트` (발주사 이용개시번호·오더번호 있음) */
    private fun logiBundangDetail(
        launchNo: String? = "92201500111",
        orderNo: String? = "1355900222",
        fare: String = "30000원",
        destination: String = "분당운중동.산운1단지아파트"
    ): List<String> {
        val lines = ArrayList<String>()
        lines += listOf("상세배차정보", "상황실", "070-8949-0208", "전화", "성심대리(이코노미) 더원드라이브")
        if (launchNo != null) lines += listOf("발주사 이용개시번호", launchNo)
        lines += listOf("요금", fare, "서명", "입금액", "6000원", "고객", "일반 일반", "메모", "적요")
        lines += "[성심대리(이코노미) 070-8949-0208 19:30] {후불30,000/종료10분후자동충전}"
        lines += listOf("전화 먼저! 안전운행!", "전화", "000-0000-5569", "전화2")
        lines += listOf("출발지", "분당정자동.SKU타워", "상세:경기 성남시 분당구 정자동 25-1 SKU타워")
        lines += listOf("도착지", destination)
        lines += listOf("고객ID", "5569")
        if (orderNo != null) lines += listOf("오더번호", orderNo)
        lines += listOf("경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기")
        return lines
    }

    @Test
    fun `v1_1_48 - 로지 상세로 잡은 콜을 2시간 4분 뒤 약칭 카드로 다시 읽어도 한 건이다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_000_000_000L
        val first = intake.handleScreen(roji, logiBundangDetail(), now = t0)!!
        assertTrue(first.storedNew)
        assertEquals(CallStatus.ASSIGNED, first.call.status)
        assertEquals(30_000, first.call.amount)
        assertEquals(PaymentType.CARD, first.call.payment)
        assertEquals("logi:launch:92201500111|logi:order:1355900222", first.call.externalKey)
        assertEquals("분당정자동.SKU타워", first.call.fromPlace)
        assertEquals("운중동", PlaceNormalizer.dongOf(first.call.toPlace))
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        val ride = repo.rideById(first.ride!!.id)!!
        assertEquals("정자동", ride.fromPlace)
        assertEquals("운중동", ride.toPlace)
        assertEquals(30_000, ride.gross)
        assertEquals(6_000, ride.feeAmount)
        assertEquals(1_500, ride.insuranceAmount)
        assertEquals(22_500, ride.net)

        // 2시간 4분 뒤 로지 카드 — 고유 번호 없이 생활권 약칭 지명과 요금만 보인다
        val t2135 = t0 + 124 * 60_000L
        val card = listOf("로지D1", "분당정자 → 분당운중동.산운1단...", "30,000원", "배차완료")
        val again = intake.handleScreen(roji, card, now = t2135)!!
        assertFalse("같은 콜인데 새 줄이 생겼어요", again.storedNew)
        assertEquals(first.call.id, again.call.id)
        assertEquals("새 줄이 생기면 안 돼요", 1, store.count())
        assertEquals("장부에도 한 건이어야 해요", 1, repo.counts().first)
        assertEquals("기존 금액 그대로", 30_000, store.byId(first.call.id)!!.amount)
        assertEquals("처음 요금 30,000원 그대로", 30_000, again.call.amount)
        assertEquals(
            "번호 없는 카드로 다시 읽어도 기존 고유 번호를 지킨다",
            "logi:launch:92201500111|logi:order:1355900222",
            store.byId(first.call.id)!!.externalKey
        )
        assertEquals(22_500, repo.rideById(first.ride.id)!!.net)
    }

    @Test
    fun `v1_1_48 - 2시간 4분 뒤 요금 수정 중 0원 카드로 다시 읽혀도 새 줄도 0원도 생기지 않는다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_000_000_000L
        val first = intake.handleScreen(roji, logiBundangDetail(), now = t0)!!
        assertEquals(1, store.count())

        // 2시간 4분 뒤, 요금을 고치는 동안 화면에 `0원` 이 보이는 배차 카드 — 번호 없음
        val t2135 = t0 + 124 * 60_000L
        val zeroCard = listOf(
            "로지D1", "출발", "분당정자", "도착", "분당운중동.산운1단...", "예상요금 0원", "배차완료"
        )
        val again = intake.handleScreen(roji, zeroCard, now = t2135)
        assertNotNull("0원 배차 카드를 놓쳤어요", again)
        assertFalse("0원 카드가 새 줄을 만들었어요", again!!.storedNew)
        assertEquals(first.call.id, again.call.id)
        assertEquals(1, store.count())
        assertEquals("기존 30,000원 요금을 지킨다", 30_000, store.byId(first.call.id)!!.amount)
        assertEquals(30_000, again.call.amount)
        assertEquals(1, repo.counts().first)
        val ride = repo.rideById(first.ride!!.id)!!
        assertEquals("장부 금액을 0원으로 지우면 안 돼요", 30_000, ride.gross)
        assertEquals(22_500, ride.net)
    }

    @Test
    fun `v1_1_48 - 같은 오더 번호의 요금 정정은 0원을 거쳐도 기존 줄과 장부 금액에 반영된다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_000_000_000L
        val first = intake.handleScreen(roji, logiBundangDetail(fare = "30000원"), now = t0)!!
        assertEquals(30_000, first.call.amount)
        val rideId = first.ride!!.id
        assertEquals(30_000, repo.rideById(rideId)!!.gross)

        // 30,000 → 0원(수정 중) → 35,000 → 0원 → 40,000 (모두 같은 발주사 이용개시번호·오더번호)
        val zero1 = intake.handleScreen(roji, logiBundangDetail(fare = "0원"), now = t0 + 5 * 60_000L)!!
        assertFalse(zero1.storedNew)
        assertEquals(first.call.id, zero1.call.id)
        assertEquals("0원은 기존 금액을 지킨다", 30_000, zero1.call.amount)
        assertEquals(30_000, repo.rideById(rideId)!!.gross)

        val fare35 = intake.handleScreen(roji, logiBundangDetail(fare = "35000원"), now = t0 + 10 * 60_000L)!!
        assertFalse(fare35.storedNew)
        assertEquals(first.call.id, fare35.call.id)
        assertEquals("같은 오더의 요금 정정은 새 금액으로", 35_000, fare35.call.amount)
        val ride35 = repo.rideById(rideId)!!
        assertEquals(35_000, ride35.gross)
        assertEquals("수수료 20% = 7,000원", 7_000, ride35.feeAmount)
        assertEquals(1_500, ride35.insuranceAmount)
        assertEquals("순수익 26,500원", 26_500, ride35.net)
        assertEquals("운행 시각은 그대로", t0, ride35.timeMillis)

        val zero2 = intake.handleScreen(roji, logiBundangDetail(fare = "0원"), now = t0 + 15 * 60_000L)!!
        assertFalse(zero2.storedNew)
        assertEquals("0원은 기존 35,000원을 지킨다", 35_000, zero2.call.amount)
        assertEquals(35_000, repo.rideById(rideId)!!.gross)

        val fare40 = intake.handleScreen(roji, logiBundangDetail(fare = "40000원"), now = t0 + 20 * 60_000L)!!
        assertFalse(fare40.storedNew)
        assertEquals(first.call.id, fare40.call.id)
        assertEquals("최종 금액 40,000원", 40_000, fare40.call.amount)
        val ride40 = repo.rideById(rideId)!!
        assertEquals(40_000, ride40.gross)
        assertEquals(8_000, ride40.feeAmount)
        assertEquals(1_500, ride40.insuranceAmount)
        assertEquals(30_500, ride40.net)
        assertEquals("수수료율·경로·결제·시각은 지킨다", 20.0, ride40.feePercent, 0.001)
        assertEquals("정자동", ride40.fromPlace)
        assertEquals("운중동", ride40.toPlace)
        assertEquals(PaymentType.CARD, ride40.payment)
        assertEquals(t0, ride40.timeMillis)

        assertEquals("줄은 하나", 1, store.count())
        assertEquals("운행 기록도 하나", 1, repo.counts().first)
        assertEquals(40_000, store.byId(first.call.id)!!.amount)
    }

    @Test
    fun `v1_1_48 - 0원으로 자동 등록된 운행도 같은 오더의 요금이 오면 장부 금액을 다시 계산한다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_000_000_000L
        // 법인 후불 0원으로 먼저 들어간 콜 — 장부에도 0원 기록이 만들어진다
        val zero = intake.handleScreen(roji, logiBundangDetail(fare = "0원"), now = t0)!!
        assertTrue(zero.storedNew)
        val rideId = zero.ride!!.id
        assertEquals(0, zero.call.amount)
        assertEquals(0, repo.rideById(rideId)!!.gross)
        assertEquals(0, repo.rideById(rideId)!!.net)

        // 같은 오더에 실제 요금이 붙어 다시 읽혔다
        val filled = intake.handleScreen(roji, logiBundangDetail(fare = "30000원"), now = t0 + 10 * 60_000L)!!
        assertFalse(filled.storedNew)
        assertEquals(zero.call.id, filled.call.id)
        assertEquals(30_000, filled.call.amount)
        assertEquals("0원 운행이 하나 더 생기면 안 돼요", 1, repo.counts().first)
        val ride = repo.rideById(rideId)!!
        assertEquals("0원 운행이 그대로 남았어요", 30_000, ride.gross)
        assertEquals(6_000, ride.feeAmount)
        assertEquals(1_500, ride.insuranceAmount)
        assertEquals(22_500, ride.net)
    }

    // ============================================================ v1.1.49 — 로지 0원 완료된 오더창 3번째 건 완전 차단
    // 실기기 제보(2026-12-28 22:43):
    //   22:03  로지   정자동 → 운중동             50,000원 (실수익 38,350원)
    //   22:36  카카오T 삼평동 → 경기 용인시 기흥구… 50,000원
    //   22:43  로지   정자동 → 운중동 (완료된 오더창) 0원  ← 요금 수정 중이라 `0원` 으로 보임
    // 중간의 카카오T 때문에 v1.1.48 0원 차단이 풀려 `22:43 0원` 이 `오늘 운행` 세 번째 건이 됐다.

    /** 로지 `상세완료정보`(완료된 오더창) — v1.1.49 실기기 22:43 화면과 같은 칸 구성 */
    private fun logiBundangComplete(
        launchNo: String? = null,
        orderNo: String? = null,
        fare: String = "0원",
        destination: String = "분당운중동.산운1단지아파트"
    ): List<String> = logiBundangDetail(
        launchNo = launchNo, orderNo = orderNo, fare = fare, destination = destination
    ).map { if (it == "상세배차정보") "상세완료정보" else it }

    /** 22:03 로지 콜카드 — 고유 번호 없이 구간·요금만 보인 배차 카드 (`분당정자 → 분당운중동.산운1단...`) */
    private fun logiCardOf2203(fare: String = "50,000원"): List<String> =
        listOf("로지D1", "분당정자 → 분당운중동.산운1단...", "예상요금 $fare", "배차완료")

    /** 22:36 카카오T 콜 — 삼평동 → 경기 용인시 기흥구 보정동 50,000원 현금 */
    private fun kakaoCardOf2236(): List<String> = listOf(
        "카카오T 대리", "출발", "삼평동", "도착", "경기 용인시 기흥구 보정동", "현금 50,000원", "배차완료"
    )

    @Test
    fun `v1_1_49 - 22시03분 로지 50,000 뒤 22시36분 카카오T 를 거쳐 22시43분 완료된 오더창 0원이 와도 새 줄도 0원 운행도 생기지 않는다`() {
        settings.autoEntryEnabled = true
        val t2203 = 1_767_400_000_000L
        val t2236 = t2203 + 33 * 60_000L
        val t2243 = t2203 + 40 * 60_000L

        // 22:03 — 로지 정자동 → 운중동 50,000원
        val first = intake.handleScreen(roji, logiCardOf2203(), now = t2203)!!
        assertTrue(first.storedNew)
        assertEquals(CallStatus.ASSIGNED, first.call.status)
        assertEquals(50_000, first.call.amount)
        val rojiRideId = first.ride!!.id
        assertEquals(50_000, repo.rideById(rojiRideId)!!.gross)

        // 22:36 — 그 사이 카카오T 삼평동 → 기흥구 50,000원을 실제로 잡았다
        val second = intake.handleScreen(kakao, kakaoCardOf2236(), now = t2236)!!
        assertTrue(second.storedNew)
        assertEquals(2, store.count())
        assertEquals("장부에 22:03 로지 · 22:36 카카오T 두 건", 2, repo.counts().first)

        // 22:43 — 로지 완료된 오더창. 요금을 고치는 동안 `0원` 으로 보이고 번호가 없다
        val zero = intake.handleScreen(roji, logiBundangComplete(), now = t2243)!!
        assertFalse("중간에 다른 콜이 끼어도 0원 완료 오더창이 새 줄로 들어가면 안 돼요", zero.storedNew)
        assertEquals("22:03 로지 줄에 이어져야 해요", first.call.id, zero.call.id)
        assertNull("0원 운행이 새로 만들어지면 안 돼요", zero.ride)
        assertEquals("줄은 22:03 로지 · 22:36 카카오T 두 개", 2, store.count())
        assertEquals("잡은 콜도 두 개", 2, store.search("", 0L, SeenCallStore.Kind.DRIVEN).size)
        assertEquals("장부 두 건 — 0원 운행이 없어요", 2, repo.counts().first)
        assertEquals("기존 50,000원을 지킨다", 50_000, store.byId(first.call.id)!!.amount)
        assertEquals(50_000, zero.call.amount)
        assertEquals(CallStatus.COMPLETED, store.byId(first.call.id)!!.status)
        val rojiRide = repo.rideById(rojiRideId)!!
        assertEquals("장부 금액을 0원으로 지우면 안 돼요", 50_000, rojiRide.gross)
        assertEquals("0원 기록이 따로 생겼어요", 50_000, repo.rideById(second.ride!!.id)!!.gross)
    }

    @Test
    fun `v1_1_49 - 22시43분 완료 오더창에만 오더번호가 있어도 22시03분 로지 줄에 합쳐져 이후 요금 정정이 기존 기록에 반영된다`() {
        settings.autoEntryEnabled = true
        val t2203 = 1_767_410_000_000L
        val t2236 = t2203 + 33 * 60_000L
        val t2243 = t2203 + 40 * 60_000L

        val first = intake.handleScreen(roji, logiCardOf2203(), now = t2203)!!
        assertEquals("22:03 카드에는 아직 번호가 없다", "", store.byId(first.call.id)!!.externalKey)
        val rojiRideId = first.ride!!.id
        intake.handleScreen(kakao, kakaoCardOf2236(), now = t2236)!!
        assertEquals(2, repo.counts().first)

        // 22:43 — 완료된 오더창에는 발주사 이용개시번호·오더번호가 보이고 요금은 `0원`
        val zero = intake.handleScreen(
            roji,
            logiBundangComplete(launchNo = "92201500999", orderNo = "1355900999", fare = "0원"),
            now = t2243
        )!!
        assertFalse(zero.storedNew)
        assertEquals(first.call.id, zero.call.id)
        assertNull(zero.ride)
        assertEquals("줄은 두 개 그대로", 2, store.count())
        assertEquals("장부도 두 건 그대로 — 0원 운행 없음", 2, repo.counts().first)
        assertEquals("22:03 줄에 50,000원 그대로", 50_000, store.byId(first.call.id)!!.amount)
        assertEquals(
            "22:43 화면에서 처음 읽은 오더번호를 22:03 줄에 보탠다",
            "logi:launch:92201500999|logi:order:1355900999",
            store.byId(first.call.id)!!.externalKey
        )

        // 나중에 같은 오더의 요금이 55,000원으로 정정돼 다시 보이면 고유 번호로 찾아 기존 22:03 기록만 고친다
        val corrected = intake.handleScreen(
            roji,
            logiBundangComplete(launchNo = "92201500999", orderNo = "1355900999", fare = "55000원"),
            now = t2203 + 62 * 60_000L
        )!!
        assertFalse(corrected.storedNew)
        assertEquals(first.call.id, corrected.call.id)
        assertNull(corrected.ride)
        assertEquals(2, store.count())
        assertEquals("장부에 새 운행이 생기면 안 돼요", 2, repo.counts().first)
        val updated = repo.rideById(rojiRideId)!!
        assertEquals("기존 22:03 로지 기록의 금액만 55,000원으로 고친다", 55_000, updated.gross)
        assertEquals("수수료 20% = 11,000원", 11_000, updated.feeAmount)
        assertEquals("운행 시각은 22:03 그대로", t2203, updated.timeMillis)
    }

    @Test
    fun `v1_1_49 - 처음부터 0원으로 보인 로지 완료된 오더창은 자동으로 0원 운행을 만들지 않고 실제 요금이 오면 그때 넣는다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_420_000_000L
        // 22:43 화면 한 장만 들어왔다 — 같은 구간의 앞선 콜이 없고, 완료된 오더창은 `0원`
        val zero = intake.handleScreen(roji, logiBundangComplete(), now = t0)!!
        assertTrue("잡은 콜로는 남아야 해요", zero.storedNew)
        assertEquals(CallStatus.COMPLETED, zero.call.status)
        assertEquals(0, zero.call.amount)
        assertNull("0원 완료 화면이 장부에 0원 운행을 만들면 안 돼요", zero.ride)
        assertEquals("0원 운행이 생겼어요", 0, repo.counts().first)
        assertEquals("잡은 콜 (대기) 로 남는다", 1, store.pendingCount())
        assertEquals(1, store.count())

        // 같은 오더에 실제 요금 35,000원이 붙어 다시 읽혔다 — 이제 장부에 들어간다
        val paid = intake.handleScreen(
            roji,
            logiBundangComplete(launchNo = "92201500999", orderNo = "1355900999", fare = "35000원"),
            now = t0 + 10 * 60_000L
        )
        // 앞선 0원 화면에는 번호가 없었으므로 같은 구간·요금만 바뀐 규칙(findFareChangedTwin)으로 이어진다
        assertNotNull("실제 요금이 붙은 완료 화면을 놓쳤어요", paid)
        assertFalse(paid!!.storedNew)
        assertEquals(zero.call.id, paid.call.id)
        assertEquals(35_000, paid.call.amount)
        val ride = paid.ride
        assertNotNull("실제 요금이 오면 그때 자동 등록해야 해요", ride)
        assertEquals("운행 기록은 하나", 1, repo.counts().first)
        val saved = repo.rideById(ride!!.id)!!
        assertEquals(35_000, saved.gross)
        assertEquals(7_000, saved.feeAmount)
        assertEquals(1_500, saved.insuranceAmount)
        assertEquals(26_500, saved.net)
        assertEquals(1, store.count())
        assertTrue(store.byId(zero.call.id)!!.autoEntered)
    }

    // ============================================================ v1.1.50 — 로지 오더번호·금액변경 중복 (2026-12-29 01:18)
    // 실기기 제보(2026-12-29 01:18~01:21):
    //   22:03  로지   정자동 → 운중동                 50,000원 (배차 카드 — 오더번호 없음)
    //   22:36  카카오T 삼평동 → 경기 용인시 기흥구…     50,000원
    //   23:25  콜마너 용인구갈동 → 고산동             50,000원
    //   00:04  로지 상세완료정보(스크롤 상·하단 캡처 `55524`·`55526`)
    //          상단: `발주사 이용개시번호 92201484897` · `요금 0원` · `대기1시간36분`
    //          하단: `출발지 20:00/분당정자동.우텐더정자점` · `도착지 운중동)분당운중동.산운1단지월든힐스` · `오더번호 1355993101`
    //   00:34  카카오T 야탑동 → 언남동               35,000원
    //   01:18  로지   신갈동 → 서울)송파위례중앙…       45,000원
    //   01:18  로지   정자동 → 운중동                 57,000원 ← 같은 오더의 요금 정정인데 새 줄로 또 등록됨
    // 사용자 메모: `"또잡힘 금액변경되면서또잡힘"` · `"같은 오더번호 안잡히게해야해"`

    /** `55524` 상단 — 발주사 이용개시번호·요금만 있고 출발지·도착지는 아직 화면 밖 */
    private fun logiTop1229(fare: String = "0원"): List<String> = listOf(
        "상세완료정보", "상황실", "07089490500", "전화", "굿서비스 굿서비스",
        "발주사 이용개시번호", "92201484897", "요금", fare, "서명", "입금액", "0원",
        "고객", "법인", "법인명:삼성전자.ⓐ 백종수/부사장/기획팀/", "삼성전자", "메모",
        "★운행종료지종료하지말것/", "차변&지정석보고및기재요망★",
        "[회사]수원시 영통구 삼성로 129(매탄동) 삼성전자",
        "[자택]분당운중동.산운1단지월든힐스108동", "[차량]G80-195누9112(R4지하2층)", "적요",
        "[굿서비스 07089490500 19:37]", "[대기1시간36분]할증1.0/편도/",
        "배정후두분문자(접)010-6249-0996+", "(부사장님)010-8691-9700", "고객과의 거리: 3714미터",
        "★대기,경유 발생시 종료후 상황실연락必★", "전화", "000-0000-3643", "전화",
        "경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기"
    )

    /** `55526` 하단 — 출발지·도착지·오더번호만 있고 요금·발주사 이용개시번호는 화면 위로 사라짐 */
    private fun logiBottom1229(orderNo: String? = "1355993101"): List<String> {
        val lines = ArrayList<String>()
        lines += listOf(
            "상세완료정보", "메모",
            "[회사]수원시 영통구 삼성로 129(매탄동) 삼성전자",
            "[자택]분당운중동.산운1단지월든힐스108동", "[차량]G80-195누9112(R4지하2층)", "적요",
            "[굿서비스 07089490500 19:37]", "[대기1시간36분]할증1.0/편도/",
            "배정후두분문자(접)010-6249-0996+", "(부사장님)010-8691-9700", "고객과의 거리: 3714미터",
            "★대기,경유 발생시 종료후 상황실연락必★", "전화", "000-0000-3643", "전화2", "전화",
            "출발지", "20:00/분당정자동.우텐더정자점", "상세:경기 성남시 분당구 정자동 116-2 우텐더정자점",
            "정자점", "도착지", "경기 성남시", "운중동)분당운중동.산운1단지월든힐스",
            "고객ID"
        )
        if (orderNo != null) lines += listOf("오더번호", orderNo)
        lines += listOf("차량번호", "G80195누911", "경로 안내", "출발지 지도", "특이사항입력", "갱신", "닫기")
        return lines
    }

    private val kakao2236 = listOf(
        "카카오T 대리", "출발", "삼평동", "도착", "경기 용인시 기흥구 보정동", "현금 50,000원", "배차완료"
    )
    private val colmaner2325 = listOf(
        "콜마너", "출발", "용인구갈동", "도착", "고산동", "현금 50,000원", "배차완료"
    )
    private val kakao0034 = listOf(
        "카카오T 대리", "출발", "야탑동", "도착", "언남동", "현금 35,000원", "배차완료"
    )
    private val roji0118Singal = listOf(
        "로지D1", "신갈동 → 서울)송파위례중앙...", "예상요금 45,000원", "배차완료"
    )
    private val roji2203Card = listOf(
        "로지D1", "분당정자 → 분당운중동.산운1단...", "예상요금 50,000원", "배차완료"
    )

    /** 22:03 → 22:36 → 23:25 → 00:04(상·하단) → 00:34 → 01:18 신갈동 까지 실제 타임라인 */
    private fun runTimelineThrough0118With0004(): Pair<SeenCall, Long> {
        val t2203 = 1_767_400_000_000L
        val first = intake.handleScreen(roji, roji2203Card, now = t2203)!!
        assertTrue(first.storedNew)
        intake.handleScreen(kakao, kakao2236, now = t2203 + 33 * 60_000L)!!
        intake.handleScreen(colmanerPkg, colmaner2325, now = t2203 + 82 * 60_000L, appLabel = "콜마너")!!
        // 00:04 상단 → 하단 (스크롤)
        val t0004 = t2203 + 121 * 60_000L
        assertNull("상단만으로는 지명이 없어 콜이 아닙니다", intake.handleScreen(roji, logiTop1229(), now = t0004))
        val bottom = intake.handleScreen(roji, logiBottom1229(), now = t0004 + 2_000L)!!
        assertFalse(bottom.storedNew)
        assertEquals("00:04 상세완료정보는 22:03 줄에 이어진다", first.call.id, bottom.call.id)
        assertEquals(50_000, bottom.call.amount)
        intake.handleScreen(kakao, kakao0034, now = t2203 + 151 * 60_000L)!!
        intake.handleScreen(roji, roji0118Singal, now = t2203 + 195 * 60_000L)!!
        return first.call to (t2203 + 195 * 60_000L + 10_000L)
    }

    @Test
    fun `v1_1_50 - 22시03분 로지 50,000 뒤 00시04분 상세완료정보 상단·하단과 01시18분 요금 정정 57,000 이 이어져도 새 줄도 새 운행도 생기지 않는다`() {
        settings.autoEntryEnabled = true
        val (first, t0118) = runTimelineThrough0118With0004()
        assertEquals("줄은 22:03 로지 · 세 외부 콜 · 01:18 신갈동 = 5줄", 5, store.count())
        assertEquals("장부도 5건", 5, repo.counts().first)
        assertEquals(
            "00:04 에서 읽은 두 번호가 22:03 줄에 붙는다",
            "logi:launch:92201484897|logi:order:1355993101",
            store.byId(first.id)!!.externalKey
        )
        assertEquals(CallStatus.COMPLETED, store.byId(first.id)!!.status)

        // 01:18 — 같은 상세완료정보를 다시 열었고 요금이 0원 → 57,000원으로 정정돼 있다
        assertNull("상단만으로는 콜이 아닙니다", intake.handleScreen(roji, logiTop1229(fare = "57000원"), now = t0118))
        val corrected = intake.handleScreen(roji, logiBottom1229(), now = t0118 + 2_000L)!!
        assertFalse("01:18 요금 정정이 새 줄을 만들면 안 돼요", corrected.storedNew)
        assertEquals("22:03 로지 줄에 이어져야 해요", first.id, corrected.call.id)
        assertNull("새 운행이 생기면 안 돼요", corrected.ride)
        assertEquals("줄은 다섯 개 그대로", 5, store.count())
        assertEquals("장부도 다섯 건 그대로", 5, repo.counts().first)
        assertEquals("22:03 줄이 57,000원으로 고쳐진다", 57_000, store.byId(first.id)!!.amount)
        assertEquals("두 번호를 그대로 들고 있다", "logi:launch:92201484897|logi:order:1355993101", store.byId(first.id)!!.externalKey)
        val ride = repo.rideById(first.rideId)!!
        assertEquals("장부 금액 57,000원", 57_000, ride.gross)
        assertEquals("수수료 20% = 11,400원", 11_400, ride.feeAmount)
        assertEquals("건당 보험료 1,500원", 1_500, ride.insuranceAmount)
        assertEquals("순수익 44,100원", 44_100, ride.net)
        assertEquals("운행 시각은 22:03 그대로", 1_767_400_000_000L, ride.timeMillis)
    }

    @Test
    fun `v1_1_50 - 오더번호를 이미 읽은 22시03분 줄은 01시18분 번호 없는 완료 카드 57,000 이 다시 읽혀도 번호 없는 차단 해제로 새 줄이 되지 않는다`() {
        settings.autoEntryEnabled = true
        val (first, t0118) = runTimelineThrough0118With0004()
        // 01:18 — 상세가 아니라 번호가 없는 완료 카드 (로지 완료 목록 등)
        val card = listOf("로지D1", "정자동 → 운중동", "예상요금 57,000원", "운행 완료")
        val again = intake.handleScreen(roji, card, now = t0118)!!
        assertFalse("같은 오더의 요금 정정인데 새 줄이 생겼어요", again.storedNew)
        assertEquals(first.id, again.call.id)
        assertNull(again.ride)
        assertEquals(5, store.count())
        assertEquals(5, repo.counts().first)
        assertEquals("57,000원으로 고쳐진다", 57_000, store.byId(first.id)!!.amount)
        assertEquals(57_000, repo.rideById(first.rideId)!!.gross)
        assertEquals("번호 없는 카드로 다시 읽어도 오더번호를 잃지 않는다", "logi:launch:92201484897|logi:order:1355993101", store.byId(first.id)!!.externalKey)
    }

    @Test
    fun `v1_1_50 - 00시04분 읽기를 놓쳤고 01시18분 상세완료정보에만 번호가 보여도 22시03분 줄에 번호와 57,000원이 합쳐진다`() {
        settings.autoEntryEnabled = true
        val t2203 = 1_767_400_000_000L
        val firstOut = intake.handleScreen(roji, roji2203Card, now = t2203)!!
        val first = firstOut.call
        intake.handleScreen(kakao, kakao2236, now = t2203 + 33 * 60_000L)!!
        intake.handleScreen(colmanerPkg, colmaner2325, now = t2203 + 82 * 60_000L, appLabel = "콜마너")!!
        intake.handleScreen(kakao, kakao0034, now = t2203 + 151 * 60_000L)!!
        intake.handleScreen(roji, roji0118Singal, now = t2203 + 195 * 60_000L)!!
        assertEquals("22:03 줄에는 아직 번호가 없다", "", store.byId(first.id)!!.externalKey)

        // 01:18 — 처음 보는 상세완료정보. 상단(발주사 이용개시번호) + 하단(오더번호) = 두 번호, 요금 57,000원
        val t0118 = t2203 + 195 * 60_000L + 10_000L
        assertNull(intake.handleScreen(roji, logiTop1229(fare = "57000원"), now = t0118))
        val detail = intake.handleScreen(roji, logiBottom1229(), now = t0118 + 2_000L)!!
        assertFalse("같은 구간·같은 프로그램의 22:03 줄에 번호가 붙어야 해요", detail.storedNew)
        assertEquals(first.id, detail.call.id)
        assertEquals(5, store.count())
        assertEquals(5, repo.counts().first)
        assertEquals("번호 두 개가 22:03 줄에 보태진다", "logi:launch:92201484897|logi:order:1355993101", store.byId(first.id)!!.externalKey)
        assertEquals(57_000, store.byId(first.id)!!.amount)
        assertEquals(57_000, repo.rideById(first.rideId)!!.gross)
        assertEquals(CallStatus.COMPLETED, store.byId(first.id)!!.status)
    }

    @Test
    fun `v1_1_50 - 00시04분엔 상단의 발주사 이용개시번호만, 01시18분엔 하단의 오더번호만 보여도 같은 오더로 합쳐진다`() {
        settings.autoEntryEnabled = true
        val t2203 = 1_767_400_000_000L
        val firstOut = intake.handleScreen(roji, roji2203Card, now = t2203)!!
        val first = firstOut.call
        intake.handleScreen(kakao, kakao2236, now = t2203 + 33 * 60_000L)!!
        intake.handleScreen(colmanerPkg, colmaner2325, now = t2203 + 82 * 60_000L, appLabel = "콜마너")!!
        // 00:04 — 상단(발주사 이용개시번호) + 하단(오더번호 칸이 비어 안 읽힘)
        val t0004 = t2203 + 121 * 60_000L
        intake.handleScreen(roji, logiTop1229(), now = t0004)
        val bottomNoOrder = intake.handleScreen(roji, logiBottom1229(orderNo = null), now = t0004 + 2_000L)!!
        assertFalse(bottomNoOrder.storedNew)
        assertEquals(first.id, bottomNoOrder.call.id)
        assertEquals("00:04 에 읽힌 발주사 이용개시번호만 붙는다", "logi:launch:92201484897", store.byId(first.id)!!.externalKey)
        intake.handleScreen(kakao, kakao0034, now = t2203 + 151 * 60_000L)!!
        intake.handleScreen(roji, roji0118Singal, now = t2203 + 195 * 60_000L)!!

        // 01:18 — 상단에 발주사 이용개시번호가 안 보이고 하단에 오더번호만 보인다
        val t0118 = t2203 + 195 * 60_000L + 10_000L
        val topNoLaunch = logiTop1229(fare = "57000원").filterNot { it == "92201484897" || it == "발주사 이용개시번호" }
        assertNull(intake.handleScreen(roji, topNoLaunch, now = t0118))
        val detail = intake.handleScreen(roji, logiBottom1229(), now = t0118 + 2_000L)!!
        assertFalse("같은 오더의 오더번호인데 새 줄이 생겼어요", detail.storedNew)
        assertEquals(first.id, detail.call.id)
        assertEquals(5, store.count())
        assertEquals(5, repo.counts().first)
        assertEquals("두 번호가 한 줄에 합쳐진다", "logi:launch:92201484897|logi:order:1355993101", store.byId(first.id)!!.externalKey)
        assertEquals(57_000, store.byId(first.id)!!.amount)
    }

    @Test
    fun `v1_1_50 - 같은 프로그램·같은 구간이라도 서로 다른 오더번호의 새 콜은 50,000 → 57,000 이어도 새 줄과 새 운행으로 들어간다`() {
        settings.autoEntryEnabled = true
        val (first, t0118) = runTimelineThrough0118With0004()
        // 01:18 — 같은 구간 정자동 → 운중동 57,000원 이지만 **다른 발주사 이용개시번호·오더번호**의 새 콜
        val otherTop = logiTop1229(fare = "57000원").map { if (it == "92201484897") "92201490555" else it }
        val otherBottom = logiBottom1229(orderNo = "1355900222")
        assertNull(intake.handleScreen(roji, otherTop, now = t0118))
        val second = intake.handleScreen(roji, otherBottom, now = t0118 + 2_000L)!!
        assertTrue("다른 오더번호의 새 콜을 같은 콜로 합치면 안 돼요", second.storedNew)
        assertNotEquals(first.id, second.call.id)
        assertEquals("22:03 줄은 50,000원 그대로", 50_000, store.byId(first.id)!!.amount)
        assertEquals("새 줄은 57,000원", 57_000, second.call.amount)
        assertEquals("줄은 여섯 개", 6, store.count())
        assertEquals("장부도 여섯 건", 6, repo.counts().first)
        assertEquals(50_000, repo.rideById(first.rideId)!!.gross)
        assertEquals(57_000, repo.rideById(second.ride!!.id)!!.gross)
    }

    @Test
    fun `v1_1_50 - 로지 상세완료정보 상단·하단에서 제목이 잘려도 두 반쪽을 한 건으로 합쳐 두 번호를 모두 읽는다`() {
        settings.autoEntryEnabled = true
        val t0 = 1_767_500_000_000L
        val topNoTitle = logiTop1229(fare = "57000원").filterNot { it == "상세완료정보" }
        val bottomNoTitle = logiBottom1229().filterNot { it == "상세완료정보" }
        assertNull(intake.handleScreen(roji, topNoTitle, now = t0))
        val result = intake.handleScreen(roji, bottomNoTitle, now = t0 + 2_000L)!!
        assertTrue(result.storedNew)
        assertEquals(57_000, result.call.amount)
        assertEquals("logi:launch:92201484897|logi:order:1355993101", result.call.externalKey)
        // 제목을 못 읽은 화면은 배차(ASSIGNED)로 둔다 — 그래도 잡은 콜·장부 등록은 그대로다
        assertTrue(result.call.status.isDriven)
        assertEquals(1, store.count())
    }

    // ============================================================ v1.1.51 — GPS 우선: 한 번 저장하고 잠근다
    // 사용자 승인(2026-12-29 05:49): `"그래그럼gps우선으로하자"` · `"바로 GPS까지 넣어가지고 다시 시작하는 것도 괜찮지 않을까?"`
    //  · 운행 시작/배차 감지 시 출발지 GPS 를 *없을 때만* 1회 저장한다
    //  · 첫 운행 완료 감지 시 도착지 GPS 를 *없을 때만* 1회 저장하고 잠근다 — 나중에 집에서 완료창을 다시 열어도
    //    그 순간 위치로 엎어쓰지 않는다
    //  · 최근 5분·정확도 200m 안의 마지막 위치만 쓴다 (오래된 집 위치·네트워크 근사 위치를 걸러낸다)

    @Test
    fun `v1_1_51 - 운행 시작·첫 완료 때 GPS 를 한 번 저장하고 나중에 완료창을 다시 열어도 잠긴 GPS 를 지킨다`() {
        settings.autoEntryEnabled = true
        val base = 1_769_500_000_000L
        // 배차 — 기기는 출발지 구갈동에 있었다
        fixGps(37.280765, 127.113735)
        assertNull(intake.handleScreen(roji, detailTop, now = base))
        val assigned = intake.handleScreen(roji, detailBottom, now = base + 3_000L)!!
        assertEquals(CallStatus.ASSIGNED, assigned.call.status)
        assertEquals(37.280765, assigned.call.fromLat!!, 0.0001)
        assertEquals(127.113735, assigned.call.fromLng!!, 0.0001)

        // 운행 완료 — 기기는 도착지 광주 고산동에 있었다
        fixGps(37.3728, 127.2224)
        val (completeTop, completeBottom) = completedDetail(detailTop, detailBottom)
        intake.handleScreen(roji, completeTop, now = base + 25 * 60_000L)
        val completed = intake.handleScreen(roji, completeBottom, now = base + 25 * 60_000L + 3_000L)!!
        assertEquals(CallStatus.COMPLETED, completed.call.status)
        assertEquals(37.3728, completed.call.toLat!!, 0.0001)
        assertEquals(127.2224, completed.call.toLng!!, 0.0001)
        // 장부에도 출발지·도착지 GPS 가 그대로 들어간다
        val ride = repo.rideById(completed.call.rideId)
        assertNotNull("장부 기록을 못 찾았다", ride)
        assertEquals(37.280765, ride!!.fromLat!!, 0.0001)
        assertEquals(37.3728, ride.toLat!!, 0.0001)

        // 집에 돌아와 완료된 오더창을 다시 열었다 — 지금 위치(정자동)로 덮어쓰면 안 된다
        fixGps(37.3665, 127.1085)
        intake.handleScreen(roji, completeTop, now = base + 70 * 60_000L)
        val reread = intake.handleScreen(roji, completeBottom, now = base + 70 * 60_000L + 3_000L)!!
        assertEquals(CallStatus.COMPLETED, reread.call.status)
        assertEquals("첫 완료 GPS 가 잠겨 있어야 한다", 37.3728, reread.call.toLat!!, 0.0001)
        assertEquals(127.2224, reread.call.toLng!!, 0.0001)
        val stored = store.byId(completed.call.id)!!
        assertEquals(37.3728, stored.toLat!!, 0.0001)
        assertEquals("출발지 GPS 는 그대로다", 37.280765, stored.fromLat!!, 0.0001)
    }

    @Test
    fun `v1_1_51 - 완료 때 GPS 를 못 남겼으면 나중에 완료창을 다시 열어도 현재 위치로 채우지 않는다`() {
        settings.autoEntryEnabled = true
        val base = 1_769_600_000_000L
        // GPS 없이(권한·fix 없음) 배차 → 운행 완료
        assertNull(intake.handleScreen(roji, detailTop, now = base))
        val assigned = intake.handleScreen(roji, detailBottom, now = base + 3_000L)!!
        assertNull(assigned.call.fromLat)
        val (completeTop, completeBottom) = completedDetail(detailTop, detailBottom)
        intake.handleScreen(roji, completeTop, now = base + 25 * 60_000L)
        val completed = intake.handleScreen(roji, completeBottom, now = base + 25 * 60_000L + 3_000L)!!
        assertEquals(CallStatus.COMPLETED, completed.call.status)
        assertNull("그때 위치가 없었으니 도착지 GPS 는 비어 있다", completed.call.toLat)

        // 한참 뒤 집에서 완료된 오더창을 다시 열었다 — 그 순간 위치가 도착지가 될 수 없다
        fixGps(37.3665, 127.1085)
        intake.handleScreen(roji, completeTop, now = base + 3 * 60 * 60_000L)
        val reread = intake.handleScreen(roji, completeBottom, now = base + 3 * 60 * 60_000L + 3_000L)!!
        assertNull("다시 연 완료창의 현재 위치가 도착지 GPS 로 들어가면 안 된다", reread.call.toLat)
        assertNull(store.byId(completed.call.id)!!.toLat)
    }

    @Test
    fun `v1_1_51 - 오래됐거나 부정확한 마지막 위치는 GPS 로 남기지 않는다`() {
        settings.autoEntryEnabled = true
        val base = 1_769_700_000_000L
        // 6분 전 위치 — 5분 제한을 넘었다
        fixGps(37.3665, 127.1085, ageMs = 6 * 60_000L)
        assertNull(intake.handleScreen(roji, detailTop, now = base))
        val old = intake.handleScreen(roji, detailBottom, now = base + 3_000L)!!
        assertNull("5분 넘은 위치는 쓰지 않는다", old.call.fromLat)

        // 정확도 500m — 200m 제한을 넘었다
        store.clear()
        intake = CallIntake(context) { _, _ -> }
        fixGps(37.3665, 127.1085, accuracy = 500f)
        assertNull(intake.handleScreen(roji, detailTop, now = base + 60_000L))
        val coarse = intake.handleScreen(roji, detailBottom, now = base + 63_000L)!!
        assertNull("200m 보다 부정확한 위치는 쓰지 않는다", coarse.call.fromLat)
    }

    // ============================================================ v1.1.58 — 카카오T 경유 추가 화면 `있음`·`입력`
    // 실기기 제보(2027-01-02 02:29 캡처 `56097`): 02:02 `정자동 → 보정동`(카카오T 대리 후불 · 총 24,000원 / 실수익 18,408원) 운행 중
    // 경유를 넣으려다 연 카카오T 경유 추가 화면이 `02:07 보정동 → 있음 → 입력`(30,000원) 이라는 새 운행으로 장부에 들어갔다.
    // 경유 추가 화면에 보인 `24,000원` 은 손님에게 받는 총 요금이었는데, 카카오T 후불 화면의 실제수익으로 보고 ÷0.8 역산돼
    // 30,000원으로 부풀려졌다 (24,000 ÷ 0.8 = 30,000 · 사용자: `"2만 4,000원 이렇게 찍혀 있으니까 역산해가지고 3만 원이 된 것 같아"`).

    @Test
    fun `v1_1_58 - 정자동 → 보정동 운행 중 카카오T 경유 추가 화면의 있음·입력 은 새 운행으로 저장되지 않고 24,000원이 30,000원으로 역산되지 않는다`() {
        settings.autoEntryEnabled = true
        val t0202 = 1_767_300_000_000L
        // 02:02 — 카카오T 대리 후불 정자동 → 보정동. 화면의 실제수익 19,200 → ÷0.8 = 총 24,000원
        val first = intake.handleScreen(
            kakao,
            listOf("카카오T 대리", "출발", "정자동", "도착", "보정동", "19,200 P", "카드 | 확정", "배차완료", "후불"),
            now = t0202,
            appLabel = "카카오T 대리"
        )
        assertNotNull("정상 콜을 읽지 못했습니다", first)
        assertTrue(first!!.storedNew)
        val rideId = first.ride!!.id
        assertEquals("정상 카카오T 후불 역산은 그대로다 (19,200 ÷ 0.8 = 24,000)", 24_000, repo.rideById(rideId)!!.gross)
        assertEquals("정자동", repo.rideById(rideId)!!.fromPlace)
        assertEquals("보정동", repo.rideById(rideId)!!.toPlace)

        // 02:07 — 경유 추가 화면. 화면에 찍혀 있던 금액은 총 요금 24,000원이었다
        // (예전에는 이것이 카카오T 후불 실제수익으로 읽혀 ÷0.8 역산 → 30,000원, 실수익 23,010원이 됐다)
        val viaAdd = listOf("카카오T 대리", "보정동 → 있음 → 입력", "24,000원", "대리", "후불")
        assertNull(
            "경유 추가 화면이 새 콜로 잡히면 안 됩니다",
            intake.handleScreen(kakao, viaAdd, now = t0202 + 5 * 60_000L, appLabel = "카카오T 대리")
        )
        // 칸 이름표가 붙은 모양(`경유지 있음` → `있음`, `도착지 입력` → `입력`)도 같다
        val labeled = listOf("카카오T 대리", "콜", "보정동 → 경유지 있음 → 도착지 입력", "24,000원", "대리", "후불")
        assertNull(
            "`경유지 있음`·`도착지 입력` 이 새 콜이 되면 안 됩니다",
            intake.handleScreen(kakao, labeled, now = t0202 + 5 * 60_000L, appLabel = "카카오T 대리")
        )
        // 경유 추가 화면에 원래 구간과 총 요금 24,000원이 같이 보이는 모양 — 입력 폼 화면은 통째로 콜이 아니다
        // (예전에는 이 24,000원을 카카오T 후불 실제수익으로 보고 ÷0.8 역산해 30,000원짜리 콜이 하나 더 생겼다)
        val formWithFare = listOf(
            "카카오T 대리", "정자동 → 보정동", "24,000원", "카드 | 확정",
            "경유지 있음", "도착지 입력", "대리", "후불"
        )
        assertNull(
            "입력 폼 화면의 24,000원이 30,000원으로 역산된 새 콜이 생기면 안 됩니다",
            intake.handleScreen(kakao, formWithFare, now = t0202 + 5 * 60_000L, appLabel = "카카오T 대리")
        )

        // 떴던 콜·장부 모두 02:02 한 건 그대로, 총액도 24,000원 그대로 (30,000원으로 부풀지 않았다)
        assertEquals(1, store.count())
        assertEquals(1, repo.counts().first)
        assertEquals(24_000, repo.rideById(rideId)!!.gross)
        assertEquals("보정동", repo.rideById(rideId)!!.toPlace)
    }

    // ============================================================ v1.1.62 — 콜마너 56154(배차 상세) ↔ 56155(운행 목록)
    // 실기기 제보 2027-01-02 19:57 (콜마너1): 같은 `60,000원` 콜이 배차 상세에서는 정식 주소
    //  (`경기 시흥시 정왕동 정왕어린이도서관` → `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}`),
    // 운행 목록(`56155`)에서는 둘째 줄 별칭(`카/시흥정왕동어린이도서관` → `광주삼리평촌길12-81`)만 보여,
    // 5초 사이에 잡은 콜 두 줄 · 자동 등록 ON 이면 운행 두 건(`120,000원`)이 됐다.

    private val colmaner56154Pkg = "com.callmanerdriver2sharp1"

    /** 실기기 캡처 `56154` 콜마너1 배차 상세 */
    private fun colmaner56154Detail() = listOf(
        "정왕동 청솔 | 잔액 25,510원",
        "고객전화", "상황실", "지사명", "K드라이브(K드라이브)", "고객명", "***",
        "출발지", "경기 시흥시 정왕동 정왕어린이도서관", "카/시흥정왕동어린이도서관",
        "도착지", "경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}", "광주삼리평촌길12-81",
        "출도", "경로거리 : 62.1km", "(예상소요시간 : 58분)",
        "적요", "{후불60K]완료20분후입금}전화먼저/5업/",
        "요금", "60,000원 (예상 수익금:47,436원)",
        "현금", "0원",
        "입금합계", "합계 : 60,000원", "예상 후불요금 : 60,000원",
        "차감합계", "합계 : 13,644원", "예상 운행수수료 : 12,000원", "예상 고용보험료 : 261원", "예상 산재보험료 : 303원",
        "상황실 연락처", "15778738",
        "고객위치", "출도경로", "길안내", "배차 취소", "운행 시작"
    )

    /** 실기기 캡처 `56155` 콜마너1 운행 목록 — 같은 콜의 둘째 줄 별칭만 보인다 */
    private fun colmaner56155List() = listOf(
        "정왕동 청솔 | 잔액 25,510원",
        "전체", "~", "조회",
        "2027-01-02 19:57:26",
        "출발지", "카/시흥정왕동어린이도서관",
        "도착지", "광주삼리평촌길12-81",
        "요금", "60K",
        "운행 상태", "운행시작 >",
        "더 보기",
        "운행 시작을 눌러야 보험이 적용됩니다",
        "건수", "0", "운행요금", "0", "수수료", "0", "함께가기 등록"
    )

    @Test
    fun `v1_1_62 - 콜마너 56154 상세 뒤 56155 목록이 와도 잡은 콜 한 줄이고 상세 주소를 지킨다`() {
        settings.autoEntryEnabled = false
        val base = 1_000_000_000L
        val first = intake.handleScreen(colmaner56154Pkg, colmaner56154Detail(), now = base, appLabel = "콜마너")!!
        assertTrue("상세를 새 줄로 저장해야 해요", first.storedNew)
        val second = intake.handleScreen(colmaner56154Pkg, colmaner56155List(), now = base + 5_000L, appLabel = "콜마너")!!
        assertFalse("같은 콜인데 목록이 새 줄로 또 들어왔어요", second.storedNew)
        assertEquals("같은 콜은 한 줄이어야 해요", 1, store.count())
        assertEquals(first.call.id, second.call.id)
        assertEquals("장부에는 들어가면 안 돼요", 0, repo.counts().first)
        val saved = store.byId(first.call.id)!!
        // 목록(짧은 별칭)이 와도 이미 읽은 정식 주소를 지운다
        assertEquals("경기 시흥시 정왕동 정왕어린이도서관", saved.fromPlace)
        assertEquals("경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}", saved.toPlace)
        assertEquals(60_000, saved.amount)
        assertEquals(PaymentType.CARD, saved.payment)
        assertEquals(CallStatus.ASSIGNED, saved.status)
    }

    @Test
    fun `v1_1_62 - 콜마너 56155 목록 뒤 56154 상세가 와도 한 줄이고 상세 주소로 보강한다`() {
        settings.autoEntryEnabled = false
        val base = 1_000_000_000L
        // 목록이 먼저 들어오면 도착지 짧은 이름이 `삼리` 로 — 도로명(`광주삼리평촌길`)이 아니다
        val first = intake.handleScreen(colmaner56154Pkg, colmaner56155List(), now = base, appLabel = "콜마너")!!
        assertTrue(first.storedNew)
        assertEquals("삼리", PlaceNormalizer.shortArea(first.call.toPlace))

        val second = intake.handleScreen(colmaner56154Pkg, colmaner56154Detail(), now = base + 5_000L, appLabel = "콜마너")!!
        assertFalse("같은 콜인데 상세가 새 줄로 또 들어왔어요", second.storedNew)
        assertEquals("같은 콜은 한 줄이어야 해요", 1, store.count())
        assertEquals(first.call.id, second.call.id)
        assertEquals(0, repo.counts().first)
        // 뒤에 온 상세의 긴 정식 주소가 남아야 한다
        val saved = store.byId(first.call.id)!!
        assertEquals("경기 시흥시 정왕동 정왕어린이도서관", saved.fromPlace)
        assertEquals("경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}", saved.toPlace)
        assertEquals("정왕동", PlaceNormalizer.shortArea(saved.fromPlace))
        assertEquals("곤지암읍", PlaceNormalizer.shortArea(saved.toPlace))
        assertEquals(60_000, saved.amount)
        assertEquals(PaymentType.CARD, saved.payment)
    }

    @Test
    fun `v1_1_62 - 콜마너 56154 상세로 자동 등록된 콜 뒤 56155 목록이 와도 운행은 한 건 60,000원이다`() {
        settings.autoEntryEnabled = true
        val base = 1_000_000_000L
        val first = intake.handleScreen(colmaner56154Pkg, colmaner56154Detail(), now = base, appLabel = "콜마너")!!
        val ride = first.ride
        assertNotNull("상세로 자동 등록돼야 해요", ride)
        assertEquals(1, repo.counts().first)
        val savedRide = repo.rideById(ride!!.id)!!
        assertEquals(60_000, savedRide.gross)
        assertEquals(PaymentType.CARD, savedRide.payment)
        assertEquals("정왕동", savedRide.fromPlace)
        assertEquals("곤지암읍", savedRide.toPlace)

        val second = intake.handleScreen(colmaner56154Pkg, colmaner56155List(), now = base + 5_000L, appLabel = "콜마너")!!
        assertFalse("같은 콜인데 목록이 새 줄로 또 들어왔어요", second.storedNew)
        assertNull("같은 콜인데 운행이 또 만들어졌어요", second.ride)
        assertEquals("잡은 콜은 한 줄이어야 해요", 1, store.count())
        assertEquals("운행도 한 건이어야 해요", 1, repo.counts().first)
        assertEquals("총매출이 120,000원으로 이중 계상됐어요", 60_000, repo.rideById(ride.id)!!.gross)
        assertEquals("정왕동", repo.rideById(ride.id)!!.fromPlace)
        assertEquals("곤지암읍", repo.rideById(ride.id)!!.toPlace)
    }

    @Test
    fun `v1_1_62 - 콜마너 56155 목록으로 먼저 자동 등록돼도 56154 상세가 오면 운행은 한 건 60,000원이고 주소를 고친다`() {
        settings.autoEntryEnabled = true
        val base = 1_000_000_000L
        val first = intake.handleScreen(colmaner56154Pkg, colmaner56155List(), now = base, appLabel = "콜마너")!!
        val ride = first.ride
        assertNotNull("목록으로 먼저 자동 등록돼야 해요", ride)
        assertEquals(1, repo.counts().first)
        assertEquals(60_000, repo.rideById(ride!!.id)!!.gross)
        assertEquals("정왕동", repo.rideById(ride.id)!!.fromPlace)
        assertEquals("삼리", repo.rideById(ride.id)!!.toPlace)

        val second = intake.handleScreen(colmaner56154Pkg, colmaner56154Detail(), now = base + 5_000L, appLabel = "콜마너")!!
        assertFalse("같은 콜인데 상세가 새 줄로 또 들어왔어요", second.storedNew)
        assertNull("같은 콜인데 운행이 또 만들어졌어요", second.ride)
        assertEquals("잡은 콜은 한 줄이어야 해요", 1, store.count())
        assertEquals("운행도 한 건이어야 해요", 1, repo.counts().first)
        assertEquals("총매출이 120,000원으로 이중 계상됐어요", 60_000, repo.rideById(ride.id)!!.gross)
        // 이미 들어간 운행 주소도 뒤에 온 상세의 정식 주소로 고쳐진다
        assertEquals("정왕동", repo.rideById(ride.id)!!.fromPlace)
        assertEquals("곤지암읍", repo.rideById(ride.id)!!.toPlace)
        assertEquals("경기 시흥시 정왕동 정왕어린이도서관", store.byId(first.call.id)!!.fromPlace)
        assertEquals("경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}", store.byId(first.call.id)!!.toPlace)
    }

    @Test
    fun `v1_1_62 - 같은 콜마너 같은 요금이라도 다른 동네의 다른 콜은 별칭 규칙으로 합치지 않는다`() {
        settings.autoEntryEnabled = false
        val base = 1_000_000_000L
        val first = intake.handleScreen(colmaner56154Pkg, colmaner56154Detail(), now = base, appLabel = "콜마너")!!
        assertTrue(first.storedNew)
        // 도착지·출발지가 전혀 다른 동네이고 상세 화면 글자에도 없는 새 콜 — 같은 60,000원이어도 따로 남는다
        val other = listOf(
            "전체", "~", "조회", "2027-01-02 20:01:00",
            "출발지", "카/수원영통동빌딩",
            "도착지", "용인신봉동상가",
            "요금", "60K",
            "운행 상태", "운행시작 >",
            "더 보기"
        )
        val second = intake.handleScreen(colmaner56154Pkg, other, now = base + 30_000L, appLabel = "콜마너")!!
        assertTrue("다른 동네의 새 콜인데 합쳐졌어요", second.storedNew)
        assertNotEquals(first.call.id, second.call.id)
        assertEquals(2, store.count())
    }
}
