package com.youngsu.daeriledger.data

import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.util.Random

/**
 * **투폰·쓰리폰 묶기** 순수 규칙 (v1.1.26) — id·6자리 코드·기기 수 제한·기록 JSON·합치기 규칙·
 * 교차 기기 중복 판정을 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LedgerSyncTest {

    private val day = LocalDate.of(2026, 12, 18)

    // ------------------------------------------------------------ 식별자 · 6자리 코드

    @Test
    fun `일지 id 는 20자이고 남이 찍어 맞힐 수 없는 글자만 쓴다`() {
        val r = Random(42)
        repeat(20) {
            val id = LedgerSync.newGroupId(r)
            assertEquals(LedgerSync.GROUP_ID_LEN, id.length)
            assertTrue(LedgerSync.isValidGroupId(id))
            // 헷갈리는 0·O·1·I 는 쓰지 않는다
            assertFalse(id.any { it in "01OI" })
        }
        assertTrue(LedgerSync.isValidGroupId("ABCDEFGHJKLMNPQRST"))
        assertFalse(LedgerSync.isValidGroupId(""))
        assertFalse(LedgerSync.isValidGroupId("짧음"))
        assertFalse(LedgerSync.isValidGroupId("a".repeat(41)))
        assertFalse(LedgerSync.isValidGroupId("has space inside 1234"))
    }

    @Test
    fun `6자리 코드는 숫자 여섯 개이고 입력에서 다른 글자는 걸러 낸다`() {
        val r = Random(7)
        repeat(50) {
            val code = LedgerSync.newPairCode(r)
            assertEquals(6, code.length)
            assertTrue(code.all { it in '0'..'9' })
            assertTrue(LedgerSync.isValidPairCode(code))
        }
        assertEquals("123456", LedgerSync.normalizePairCode(" 123-456 "))
        assertEquals("123456", LedgerSync.normalizePairCode("123 456 789"))
        assertEquals("", LedgerSync.normalizePairCode("abc"))
        assertFalse(LedgerSync.isValidPairCode("12345"))
        assertFalse(LedgerSync.isValidPairCode("12345a"))
        assertFalse(LedgerSync.isValidPairCode(""))
        assertNull(LedgerSync.normalizePairCode(null).takeIf { it.isNotEmpty() })
    }

    @Test
    fun `코드 유효 시간은 10분이고 남은 시간을 분·초로 보여 준다`() {
        val now = 1_800_000_000_000L
        val exp = LedgerSync.pairCodeExpiresAt(now)
        assertEquals(now + 10 * 60 * 1000L, exp)
        assertEquals("10분 0초 남음", LedgerSync.pairCodeRemainingLabel(exp, now))
        assertEquals("9분 42초 남음", LedgerSync.pairCodeRemainingLabel(exp, now + 18_000L))
        assertEquals("42초 남음", LedgerSync.pairCodeRemainingLabel(exp, now + 9 * 60_000L + 18_000L))
        assertEquals("시간이 지났어요 · 새 코드 만들기", LedgerSync.pairCodeRemainingLabel(exp, exp + 1))
    }

    @Test
    fun `한 일지에는 폰을 최대 3대까지만 묶는다`() {
        assertEquals(3, LedgerSync.MAX_DEVICES)
        assertTrue(LedgerSync.canAddDevice(0))
        assertTrue(LedgerSync.canAddDevice(2))
        assertFalse(LedgerSync.canAddDevice(3))
        assertFalse(LedgerSync.canAddDevice(4))
        assertEquals("메인폰", LedgerSync.slotLabel(0))
        assertEquals("보조폰", LedgerSync.slotLabel(1))
        assertEquals("3번 폰", LedgerSync.slotLabel(2))
    }

    @Test
    fun `휴무일 항목 id 는 off_ 날짜이고 다시 날짜로 돌아온다`() {
        val id = LedgerSync.offDaySyncId(day)
        assertEquals("off_2026-12-18", id)
        assertEquals("2026-12-18", LedgerSync.offDayOfSyncId(id))
        assertNull(LedgerSync.offDayOfSyncId("off_엉뚱한날"))
        assertNull(LedgerSync.offDayOfSyncId("3b6f0e4e-1c2d-4a5b-8c9d-0e1f2a3b4c5d"))
    }

    // ------------------------------------------------------------ 기록 ↔ JSON

    private fun sampleRide() = Ride(
        id = 0L,
        businessDay = day,
        timeMillis = BizTime.millisOf(day, java.time.LocalTime.of(22, 30)),
        platformId = "roji",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = 55_000,
        feePercent = 20.0,
        feeAmount = 11_000,
        tip = 5_000,
        insuranceAmount = 3_315,
        fromPlace = "정자동",
        viaPlace = "판교동",
        toPlace = "별내동",
        memo = "법인 후불",
        spot = "정자역",
        settled = false,
        createdAt = 1_800_000_000_111L,
        durationMinutes = 41,
        fromLat = 37.3665,
        fromLng = 127.1085,
        toLat = null,
        toLng = null
    )

    @Test
    fun `운행 한 건이 JSON 을 거쳐 값 하나 바뀌지 않고 돌아온다`() {
        val ride = sampleRide()
        val back = LedgerSync.decodeRide(LedgerSync.encodeRide(ride))
        assertNotNull(back)
        assertEquals(ride, back)
        // GPS 가 없던 칸은 null 그대로 (0.0 으로 새지 않는다)
        assertNull(back!!.toLat)
        assertEquals(37.3665, back.fromLat!!, 0.000001)
        assertFalse(back.settled)
        assertEquals("정자동", back.fromPlace)
        assertEquals("판교동", back.viaPlace)
        assertEquals("별내동", back.toPlace)
    }

    @Test
    fun `GPS 가 있는 운행도 그대로 돌아오고 깨진 JSON 은 null 이다`() {
        val ride = sampleRide().copy(toLat = 37.6553, toLng = 127.1296)
        assertEquals(ride, LedgerSync.decodeRide(LedgerSync.encodeRide(ride)))
        assertNull(LedgerSync.decodeRide(""))
        assertNull(LedgerSync.decodeRide("{"))
        assertNull(LedgerSync.decodeRide("{}"))
        assertNull(LedgerSync.decodeRide("""{"bd":"2026-12-18","pf":"roji"}""")) // 시각 없음
    }

    @Test
    fun `지출 한 건도 JSON 을 거쳐 그대로 돌아온다`() {
        val expense = Expense(
            id = 0L,
            businessDay = day,
            timeMillis = 1_800_000_100_000L,
            category = "주유",
            amount = 70_000,
            memo = "LPG",
            createdAt = 1_800_000_100_001L
        )
        assertEquals(expense, LedgerSync.decodeExpense(LedgerSync.encodeExpense(expense)))
        assertNull(LedgerSync.decodeExpense("nope"))
        assertNull(LedgerSync.decodeExpense("{}"))
    }

    @Test
    fun `항목으로 감쌀 때 종류와 시각, 지운 표시가 그대로다`() {
        val ride = sampleRide()
        val entry = LedgerSync.rideEntry(PendingRide("s-1", ride, 1234L, "dabc"))
        assertEquals("s-1", entry.syncId)
        assertEquals("ride", entry.kind)
        assertEquals(1234L, entry.updatedAt)
        assertFalse(entry.deleted)
        assertEquals("dabc", entry.origin)
        assertEquals(ride, LedgerSync.decodeRide(entry.payload))

        val tomb = LedgerSync.tombstoneEntry(Tombstone("s-1", "ride", 1240L))
        assertTrue(tomb.deleted)
        assertEquals(1240L, tomb.updatedAt)
        assertEquals("", tomb.payload)

        val off = LedgerSync.offDayEntry(PendingOffDay(day, 1_700_000_000_000L, 1_700_000_000_500L))
        assertEquals("off_2026-12-18", off.syncId)
        assertEquals("off_day", off.kind)
        assertEquals(1_700_000_000_000L, LedgerSync.decodeOffDayCreatedAt(off.payload))
    }

    // ------------------------------------------------------------ 합치기 규칙 (마지막에 쓴 쪽이 이긴다)

    @Test
    fun `이 폰에 없던 기록은 반영하고 더 새 기록은 덮어쓴다`() {
        assertTrue(LedgerSync.shouldApplyRemote(localUpdatedAt = 0L, localDirty = false, remoteUpdatedAt = 100L))
        assertTrue(LedgerSync.shouldApplyRemote(localUpdatedAt = 100L, localDirty = false, remoteUpdatedAt = 200L))
        assertTrue(LedgerSync.shouldApplyRemote(localUpdatedAt = 100L, localDirty = true, remoteUpdatedAt = 200L))
    }

    @Test
    fun `이 폰에서 더 새로 고친 기록은 다른 폰 것이 덮지 않는다`() {
        assertFalse(LedgerSync.shouldApplyRemote(localUpdatedAt = 300L, localDirty = true, remoteUpdatedAt = 200L))
        // 시각이 같고 아직 못 올린 변경이 있으면 이 폰 것을 지킨다
        assertFalse(LedgerSync.shouldApplyRemote(localUpdatedAt = 300L, localDirty = true, remoteUpdatedAt = 300L))
        // 시각이 같고 올릴 변경이 없으면 같은 내용으로 맞춘다
        assertTrue(LedgerSync.shouldApplyRemote(localUpdatedAt = 300L, localDirty = false, remoteUpdatedAt = 300L))
    }

    @Test
    fun `이 폰에서 지운 기록(tombstone)은 더 새 다른 폰 기록만 되살린다`() {
        // tombstone 이 같거나 더 새롭다 → 되살리지 않는다
        assertFalse(
            LedgerSync.shouldApplyRemote(
                localUpdatedAt = 0L, localDirty = false, remoteUpdatedAt = 500L, localTombstoneAt = 500L
            )
        )
        assertFalse(
            LedgerSync.shouldApplyRemote(
                localUpdatedAt = 0L, localDirty = false, remoteUpdatedAt = 400L, localTombstoneAt = 500L
            )
        )
        // 그 뒤 다른 폰에서 다시 고쳤으면(500 < 600) 되살린다
        assertTrue(
            LedgerSync.shouldApplyRemote(
                localUpdatedAt = 0L, localDirty = false, remoteUpdatedAt = 600L, localTombstoneAt = 500L
            )
        )
    }

    // ------------------------------------------------------------ 교차 기기 중복 콜

    private fun dedup(id: String, origin: String, updatedAt: Long, ride: Ride) =
        LedgerSync.DedupRide(id, origin, updatedAt, ride)

    @Test
    fun `두 폰이 같은 순간 같은 콜을 잡으면 같은 콜로 본다`() {
        val a = dedup("s1", "dA", 1000L, sampleRide())
        val b = dedup(
            "s2", "dB", 1300L,
            sampleRide().copy(
                timeMillis = sampleRide().timeMillis + 20_000L,
                // 한쪽은 상세 주소, 한쪽은 동 이름만
                toPlace = "경기 남양주시 별내동 123-4"
            )
        )
        assertTrue(LedgerSync.crossDeviceDuplicate(a, b))
    }

    @Test
    fun `같은 기기이거나 다른 콜이거나 10분 넘게 떨어지면 중복이 아니다`() {
        val base = sampleRide()
        // 같은 기기(같은 origin) → 교차 기기 중복이 아니다
        assertFalse(
            LedgerSync.crossDeviceDuplicate(
                dedup("s1", "dA", 1000L, base),
                dedup("s2", "dA", 1100L, base.copy(timeMillis = base.timeMillis + 5_000L))
            )
        )
        // 다른 플랫폼
        assertFalse(
            LedgerSync.crossDeviceDuplicate(
                dedup("s1", "dA", 1000L, base),
                dedup("s2", "dB", 1100L, base.copy(platformId = "kakao"))
            )
        )
        // 다른 요금
        assertFalse(
            LedgerSync.crossDeviceDuplicate(
                dedup("s1", "dA", 1000L, base),
                dedup("s2", "dB", 1100L, base.copy(gross = 60_000, feeAmount = 12_000, insuranceAmount = 1_500))
            )
        )
        // 다른 도착지
        assertFalse(
            LedgerSync.crossDeviceDuplicate(
                dedup("s1", "dA", 1000L, base),
                dedup("s2", "dB", 1100L, base.copy(toPlace = "삼평동"))
            )
        )
        // 10분 초과
        assertFalse(
            LedgerSync.crossDeviceDuplicate(
                dedup("s1", "dA", 1000L, base),
                dedup("s2", "dB", 1100L, base.copy(timeMillis = base.timeMillis + 11 * 60_000L))
            )
        )
        // 같은 sync_id 는 같은 기록이지 중복 쌍이 아니다
        assertFalse(
            LedgerSync.crossDeviceDuplicate(
                dedup("s1", "dA", 1000L, base),
                dedup("s1", "dB", 1100L, base)
            )
        )
    }

    @Test
    fun `중복 쌍의 이기는 쪽은 먼저 적힌 쪽이고 시각이 같으면 sync_id 순이다`() {
        val early = dedup("s2", "dA", 1000L, sampleRide())
        val late = dedup("s1", "dB", 1200L, sampleRide())
        assertEquals(early, LedgerSync.dedupWinner(early, late))
        assertEquals(late, LedgerSync.dedupLoser(early, late))
        // 순서를 바꿔도 같은 결론
        assertEquals(early, LedgerSync.dedupWinner(late, early))
        assertEquals(late, LedgerSync.dedupLoser(late, early))
        // 시각이 같으면 sync_id 가 앞서는 s1 이 이긴다
        val a = dedup("s2", "dA", 1000L, sampleRide())
        val b = dedup("s1", "dB", 1000L, sampleRide())
        assertEquals(b, LedgerSync.dedupWinner(a, b))
        // 진 쪽 tombstone 은 진 기록의 updated_at + 1ms 라야 다른 폰에서도 지운다
        assertEquals(late.updatedAt + 1L, LedgerSync.loserTombstoneAt(late))
    }

    // ------------------------------------------------------------ 표시 글자

    @Test
    fun `마지막 맞춤 시각을 지금·분·시간·일 전으로 보여 준다`() {
        val now = 1_800_000_000_000L
        assertEquals("아직 맞추기 전", LedgerSync.describeLastSync(0L, now))
        assertEquals("지금 맞춤", LedgerSync.describeLastSync(now - 10_000L, now))
        assertEquals("9분 전 맞춤", LedgerSync.describeLastSync(now - 9 * 60_000L, now))
        assertEquals("2시간 전 맞춤", LedgerSync.describeLastSync(now - 2 * 3_600_000L, now))
        assertEquals("3일 전 맞춤", LedgerSync.describeLastSync(now - 3 * 86_400_000L, now))
        // 기기 시계가 조금 앞서도 '지금 맞춤'
        assertEquals("지금 맞춤", LedgerSync.describeLastSync(now + 5_000L, now))
    }

    // ------------------------------------------------------------ v1.1.28 429 분산 올리기

    @Test
    fun `429 무료 한도 뒤 쉬는 시간은 60초 → 3분 → 10분으로 늘어나고 성공하면 풀린다`() {
        var now = 1_800_000_000_000L
        val cooldown = PushCooldown { now }
        assertFalse(cooldown.isCoolingDown())

        // 1번째 429 — 60초
        assertEquals(60_000L, cooldown.onQuotaHit())
        assertTrue(cooldown.isCoolingDown())
        assertEquals(60_000L, cooldown.remainingMs())
        now += 59_999L
        assertTrue(cooldown.isCoolingDown())
        now += 1L
        assertFalse(cooldown.isCoolingDown())

        // 2번째 429 — 3분
        assertEquals(180_000L, cooldown.onQuotaHit())
        assertEquals(180_000L, cooldown.remainingMs())
        // 3번째 429 — 10분
        now += 180_000L
        assertEquals(600_000L, cooldown.onQuotaHit())
        // 4번째도 10분에서 더 늘지 않는다
        now += 600_000L
        assertEquals(600_000L, cooldown.onQuotaHit())

        // 429 없이 한 번 올리면 풀리고 처음 단계로 돌아간다
        cooldown.onSuccess()
        assertFalse(cooldown.isCoolingDown())
        assertEquals(0, cooldown.step)
        assertEquals(60_000L, cooldown.onQuotaHit())
    }

    @Test
    fun `429 안내 문구와 분산 올리기 기준이 맞다`() {
        assertEquals(450L, LedgerSync.PUSH_PAUSE_MS)
        assertEquals(5, LedgerSync.PUSH_RIDE_BATCHES_PER_PASS)
        assertEquals(1_000, LedgerSync.PUSH_BATCH * LedgerSync.PUSH_RIDE_BATCHES_PER_PASS)
        assertEquals(60_000L, LedgerSync.quotaBackoffMs(0))
        assertEquals(180_000L, LedgerSync.quotaBackoffMs(1))
        assertEquals(600_000L, LedgerSync.quotaBackoffMs(2))
        assertEquals(600_000L, LedgerSync.quotaBackoffMs(99))
        assertEquals("서버 무료 한도 대기 · 잠시 뒤 이어서 올려요", LedgerSync.QUOTA_WAIT_LABEL)
        assertEquals("과거 기록 나눠 올리는 중 (3건 남음)", LedgerSync.splitUploadLabel(3))
        // 오늘 영업일 키 (낮 12시 기준)
        val noon30 = BizTime.millisOf(day, LocalTime.of(12, 30))
        val morning = BizTime.millisOf(day, LocalTime.of(2, 0))
        assertEquals("2026-12-18", LedgerSync.todayBizDayKey(noon30, 12))
        assertEquals("2026-12-17", LedgerSync.todayBizDayKey(morning, 12))
    }

    // ------------------------------------------------------------ v1.1.30 같은 구글 계정 자동 합류

    private fun autoJoin(
        linked: Boolean = false,
        googleUid: String = "g-uid",
        sessionUid: String = "g-uid",
        memberGroupId: String? = "g-group1",
        skippedGroupId: String = "",
        deviceCount: Int = 1,
        deviceInGroup: Boolean = false,
        force: Boolean = false
    ) = LedgerSync.planAutoJoin(
        linked, googleUid, sessionUid, memberGroupId, skippedGroupId, deviceCount, deviceInGroup, force
    )

    @Test
    fun `같은 구글 계정 일지가 있고 빈 자리가 있으면 자동으로 합류한다`() {
        assertEquals(LedgerSync.AutoJoinPlan.JOIN, autoJoin())
        assertEquals(LedgerSync.AutoJoinPlan.JOIN, autoJoin(deviceCount = 2))
        // 이 기기가 이미 그 일지의 자리에 있으면 새 기기를 늘리지 않고 묶기만 되살린다
        assertEquals(LedgerSync.AutoJoinPlan.RESTORE_SELF, autoJoin(deviceCount = 3, deviceInGroup = true))
    }

    @Test
    fun `묶여 있거나 구글 연결이 없거나 세션이 구글 계정이 아니면 할 일이 없다`() {
        assertEquals(LedgerSync.AutoJoinPlan.NONE, autoJoin(linked = true))
        assertEquals(LedgerSync.AutoJoinPlan.NONE, autoJoin(googleUid = ""))
        // 익명 세션(uid != googleUid)은 남의 ledger_members 를 읽을 수 없다
        assertEquals(LedgerSync.AutoJoinPlan.NONE, autoJoin(googleUid = "g-uid", sessionUid = "anon-uid"))
        // 이 구글 계정이 속한 일지가 없다
        assertEquals(LedgerSync.AutoJoinPlan.NONE, autoJoin(memberGroupId = null))
        assertEquals(LedgerSync.AutoJoinPlan.NONE, autoJoin(memberGroupId = ""))
    }

    @Test
    fun `묶기를 해제한 일지는 자동으로 다시 합류하지 않고 직접 찾을 때만 들어간다`() {
        assertEquals(
            LedgerSync.AutoJoinPlan.SKIP,
            autoJoin(skippedGroupId = "g-group1")
        )
        // 다른 일지(새 일지)로 바뀌었으면 건너뛰기와 상관없이 합류한다
        assertEquals(
            LedgerSync.AutoJoinPlan.JOIN,
            autoJoin(memberGroupId = "g-group2", skippedGroupId = "g-group1")
        )
        // `같은 구글 계정의 일지 찾기` 로 직접 요청하면 건너뛰기를 무시한다
        assertEquals(
            LedgerSync.AutoJoinPlan.JOIN,
            autoJoin(skippedGroupId = "g-group1", force = true)
        )
    }

    @Test
    fun `폰 3대가 다 찬 일지는 다른 폰을 밀어내지 않고 FULL 로 알려만 준다`() {
        assertEquals(LedgerSync.AutoJoinPlan.FULL, autoJoin(deviceCount = 3))
        assertEquals(LedgerSync.AutoJoinPlan.FULL, autoJoin(deviceCount = 4))
        // 자리를 빼면 다시 JOIN
        assertEquals(LedgerSync.AutoJoinPlan.JOIN, autoJoin(deviceCount = 2))
    }
}
