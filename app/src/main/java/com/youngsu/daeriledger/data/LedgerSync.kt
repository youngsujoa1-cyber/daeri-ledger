package com.youngsu.daeriledger.data

import com.youngsu.daeriledger.util.BizTime
import org.json.JSONObject
import java.util.Locale
import java.util.Random
import java.util.UUID
import kotlin.math.abs

/**
 * **투폰·쓰리폰 묶기** (v1.1.26) — 여러 폰이 하나의 일지를 함께 쓰는 규칙만 모은 순수 로직.
 *
 * 서버(Firestore REST)는 [LedgerCloud], 실제 동기화는 [LedgerSyncManager], 저장은 [LedgerRepository] 가 맡는다.
 * 여기에는 안드로이드에 기대지 않는 규칙만 둔다 — 기기 수 제한(최대 3대), 6자리 코드, 고정 sync_id,
 * 기록 한 건의 JSON 변환, 마지막에 쓴 쪽이 이기는 규칙(updated_at), 교차 기기 중복 판정.
 *
 * 용어
 *  - **일지(group)**: 폰들이 함께 보는 하나의 장부. `ledger_groups/{groupId}` 문서로 표현한다.
 *  - **항목(entry)**: 운행 한 건·지출 한 건·휴무일 하루. `sync_id`(UUID)가 기기 사이의 같은 기록을 가리킨다.
 *  - **tombstone**: 지운 기록. `deleted=true` 항목으로 올라가 다른 폰에서도 지운다.
 */
object LedgerSync {

    /** 한 일지를 함께 쓰는 폰 — 최대 3대 (메인폰·보조폰·3번 폰) */
    const val MAX_DEVICES = 3

    /** 6자리 코드 유효 시간 — 만든 뒤 10분 */
    const val PAIR_CODE_TTL_MS = 10 * 60 * 1000L

    /** 한 번에 내려받는 항목 수 (Firestore runQuery limit) */
    const val PULL_LIMIT = 200

    /** 조회 시작점을 조금 겹쳐 읽는다 — 폰마다 시계가 몇 초 다를 수 있어 그만큼은 다시 본다 */
    const val PULL_OVERLAP_MS = 10_000L

    /** 한 번의 동기화에 올리는 배치 크기 (Firestore :commit 1회 최대 500, 넉넉히 200) */
    const val PUSH_BATCH = 200

    /**
     * v1.1.28 — 한 번의 동기화에서 올리는 운행 배치 최대 개수. 200개 × 5 = 1,000건.
     * 남은 dirty 줄은 다음 동기화에서 이어 올린다(무료 한도에 걸리는 429 를 피하려고 나눠 올린다).
     */
    const val PUSH_RIDE_BATCHES_PER_PASS = 5

    /** v1.1.28 — `:commit` 배치 사이에 쉬는 시간(ms). 연달아 60번 쏘아 429 를 맞지 않게 한다 */
    const val PUSH_PAUSE_MS = 450L

    /** v1.1.28 — 429(무료 한도) 뒤 다시 올리기까지 기다리는 시간: 60초 → 3분 → 10분 */
    val QUOTA_BACKOFF_MS = longArrayOf(60_000L, 180_000L, 600_000L)

    /** 429 무료 한도일 때의 다정한 상태 문구 */
    const val QUOTA_WAIT_LABEL = "서버 무료 한도 대기 · 잠시 뒤 이어서 올려요"

    /** 남은 기록이 많아 나눠 올리는 중일 때의 상태 문구 */
    fun splitUploadLabel(remaining: Int): String = "과거 기록 나눠 올리는 중 (${remaining}건 남음)"

    /** 429 뒤 몇 번째 연속 실패인지(0,1,2…)에 따라 기다릴 시간 — 60초 → 3분 → 10분 */
    fun quotaBackoffMs(step: Int): Long = QUOTA_BACKOFF_MS[step.coerceIn(0, QUOTA_BACKOFF_MS.lastIndex)]

    /**
     * 묶을 때 올리는 범위의 기준이 되는 **오늘 영업일 키**(`2026-12-18`).
     * v1.1.28 — 오늘 영업일 이후 기록만 올린다(5년치 전체를 올리면 Spark 무료 쓰기 한도가 터진다).
     */
    fun todayBizDayKey(now: Long, cutoffHour: Int): String =
        BizTime.dayKey(BizTime.businessDayOf(now, cutoffHour))

    /**
     * 두 폰이 **같은 콜**을 동시에 잡았을 때 한 건으로 보는 시간 폭.
     * 앱 한 대 안의 중복 규칙(`SAME_MOMENT_WINDOW_MS` = 2분)보다 조금 넓히되, 실제 재운행을 지우지 않게 10분으로 둔다.
     */
    const val CROSS_DEVICE_DEDUP_WINDOW_MS = 10 * 60 * 1000L

    const val KIND_RIDE = "ride"
    const val KIND_EXPENSE = "expense"
    const val KIND_OFF_DAY = "off_day"

    /** 휴무일 항목의 고정 sync_id 앞머리 — `off_2026-12-18` */
    const val OFF_DAY_PREFIX = "off_"

    /** groupId 길이·글자 — 20자(약 100비트)라 남이 찍어 맞힐 수 없다 */
    const val GROUP_ID_LEN = 20
    private const val GROUP_ID_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    // ---------------------------------------------------------------- 식별자

    /** 새 기록의 고정 sync_id — 한 번 만들면 폰끼리 같은 기록으로 알아본다 */
    fun newSyncId(): String = UUID.randomUUID().toString()

    /** 새 일지 id — 추측할 수 없는 20자 (6자리 코드로만 나눠 준다) */
    fun newGroupId(random: Random = Random()): String {
        val sb = StringBuilder(GROUP_ID_LEN)
        repeat(GROUP_ID_LEN) { sb.append(GROUP_ID_ALPHABET[random.nextInt(GROUP_ID_ALPHABET.length)]) }
        return sb.toString()
    }

    fun isValidGroupId(id: String?): Boolean {
        val v = id.orEmpty()
        return v.length in 16..40 && v.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }

    /** 6자리 묶기 코드 — 000000 ~ 999999 */
    fun newPairCode(random: Random = Random()): String = String.format(Locale.US, "%06d", random.nextInt(1_000_000))

    fun isValidPairCode(code: String?): Boolean {
        val c = code?.trim().orEmpty()
        return c.length == 6 && c.all { it in '0'..'9' }
    }

    /** 입력칸에 붙여 넣은 `123 456`·`123-456` 같은 글자에서 숫자만 뽑는다 */
    fun normalizePairCode(input: String?): String = input.orEmpty().filter { it in '0'..'9' }.take(6)

    fun pairCodeExpiresAt(now: Long): Long = now + PAIR_CODE_TTL_MS

    fun offDaySyncId(dayKey: String): String = OFF_DAY_PREFIX + dayKey

    fun offDaySyncId(day: java.time.LocalDate): String = OFF_DAY_PREFIX + BizTime.dayKey(day)

    /** `off_2026-12-18` → `2026-12-18` (형식이 아니면 null) */
    fun offDayOfSyncId(syncId: String): String? {
        if (!syncId.startsWith(OFF_DAY_PREFIX)) return null
        val key = syncId.removePrefix(OFF_DAY_PREFIX)
        return if (BizTime.parseDay(key) != null) key else null
    }

    // ---------------------------------------------------------------- 같은 구글 계정 자동 합류 (v1.1.30)

    /**
     * 같은 구글 계정으로 다시 들어온 **아직 안 묶인 폰**을 어떻게 할지 (v1.1.30).
     * 2번 폰이 1번 폰보다 먼저 구글 로그인해 있었거나 로그인 때 조회를 놓쳤어도
     * 묶기 화면에 들어오면 기존 일지를 찾아 합류할 수 있게 한다.
     */
    enum class AutoJoinPlan {
        /** 할 일 없음 — 묶여 있거나, 구글 연결이 없거나, 세션이 구글 계정이 아니거나, 일지가 없다 */
        NONE,
        /** `이 폰 묶기 해제`(또는 다른 폰에서 뺌)로 끊은 일지 — 자동으로 다시 합류하지 않는다 */
        SKIP,
        /** 이 기기 자리가 아직 일지에 남아 있다 — 묶기만 되살린다 */
        RESTORE_SELF,
        /** 빈 자리가 있다 — 새 기기로 합류한다 */
        JOIN,
        /** 폰 3대가 다 차서 자동으로는 합류하지 않는다 (다른 폰을 밀어내지 않는다) */
        FULL
    }

    fun planAutoJoin(
        linked: Boolean,
        googleUid: String,
        sessionUid: String,
        memberGroupId: String?,
        skippedGroupId: String,
        deviceCount: Int,
        deviceInGroup: Boolean,
        force: Boolean = false
    ): AutoJoinPlan {
        if (linked) return AutoJoinPlan.NONE
        if (googleUid.isBlank() || googleUid != sessionUid) return AutoJoinPlan.NONE
        val gid = memberGroupId?.takeIf { it.isNotBlank() } ?: return AutoJoinPlan.NONE
        if (!force && gid == skippedGroupId) return AutoJoinPlan.SKIP
        if (deviceInGroup) return AutoJoinPlan.RESTORE_SELF
        if (!canAddDevice(deviceCount)) return AutoJoinPlan.FULL
        return AutoJoinPlan.JOIN
    }

    // ---------------------------------------------------------------- 표시 글자

    /** 폰 자리 이름 — 만든 순서대로 메인폰 · 보조폰 · 3번 폰 */
    fun slotLabel(index: Int): String = when (index) {
        0 -> "메인폰"
        1 -> "보조폰"
        else -> "${index + 1}번 폰"
    }

    fun canAddDevice(count: Int): Boolean = count < MAX_DEVICES

    /** `지금 맞춤` · `9분 전 맞춤` · `2시간 전 맞춤` — 기기 카드 아래 한 줄 */
    fun describeLastSync(lastSyncAt: Long, now: Long): String {
        if (lastSyncAt <= 0L) return "아직 맞추기 전"
        val diff = (now - lastSyncAt).coerceAtLeast(0L)
        return when {
            diff < 60_000L -> "지금 맞춤"
            diff < 3_600_000L -> "${diff / 60_000L}분 전 맞춤"
            diff < 86_400_000L -> "${diff / 3_600_000L}시간 전 맞춤"
            else -> "${diff / 86_400_000L}일 전 맞춤"
        }
    }

    /** 6자리 코드 남은 시간 — `9분 42초 남음` */
    fun pairCodeRemainingLabel(expiresAt: Long, now: Long): String {
        val left = (expiresAt - now).coerceAtLeast(0L) / 1000L
        if (left <= 0L) return "시간이 지났어요 · 새 코드 만들기"
        val m = left / 60
        val s = left % 60
        return if (m > 0) "${m}분 ${s}초 남음" else "${s}초 남음"
    }

    // ---------------------------------------------------------------- 기록 한 건 ↔ JSON

    /**
     * 운행 한 건을 JSON 글자로 — Firestore 문서에는 이 글자를 `payload` 칸 하나에 넣는다.
     * 장부 id(폰마다 다른 번호)는 빼고, 기기 사이에서 뜻이 같은 값만 담는다.
     */
    fun encodeRide(ride: Ride): String = JSONObject().apply {
        put("bd", BizTime.dayKey(ride.businessDay))
        put("t", ride.timeMillis)
        put("pf", ride.platformId)
        put("sv", ride.service.id)
        put("pm", ride.payment.id)
        put("g", ride.gross)
        put("fp", ride.feePercent)
        put("fa", ride.feeAmount)
        put("tip", ride.tip)
        put("ins", ride.insuranceAmount)
        put("f", ride.fromPlace)
        put("v", ride.viaPlace)
        put("to", ride.toPlace)
        put("m", ride.memo)
        put("sp", ride.spot)
        put("st", if (ride.settled) 1 else 0)
        put("cr", ride.createdAt)
        put("dur", ride.durationMinutes)
        ride.fromLat?.let { put("fla", it) }
        ride.fromLng?.let { put("flo", it) }
        ride.toLat?.let { put("tla", it) }
        ride.toLng?.let { put("tlo", it) }
    }.toString()

    fun decodeRide(json: String?): Ride? {
        if (json.isNullOrBlank()) return null
        return try {
            val o = JSONObject(json)
            val day = BizTime.parseDay(o.optString("bd")) ?: return null
            val platform = o.optString("pf").takeIf { it.isNotBlank() } ?: return null
            val time = o.optLong("t", 0L)
            if (time <= 0L) return null
            Ride(
                id = 0L,
                businessDay = day,
                timeMillis = time,
                platformId = platform,
                service = ServiceType.from(o.optString("sv")),
                payment = PaymentType.from(o.optString("pm")),
                gross = o.optInt("g", 0),
                feePercent = o.optDouble("fp", 0.0).let { if (it.isNaN()) 0.0 else it },
                feeAmount = o.optInt("fa", 0),
                tip = o.optInt("tip", 0),
                insuranceAmount = o.optInt("ins", 0),
                fromPlace = o.optString("f", ""),
                viaPlace = o.optString("v", ""),
                toPlace = o.optString("to", ""),
                memo = o.optString("m", ""),
                spot = o.optString("sp", ""),
                settled = o.optInt("st", 1) == 1,
                createdAt = o.optLong("cr", 0L),
                durationMinutes = o.optInt("dur", 0),
                fromLat = o.optDoubleOrNull("fla"),
                fromLng = o.optDoubleOrNull("flo"),
                toLat = o.optDoubleOrNull("tla"),
                toLng = o.optDoubleOrNull("tlo")
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    fun encodeExpense(expense: Expense): String = JSONObject().apply {
        put("bd", BizTime.dayKey(expense.businessDay))
        put("t", expense.timeMillis)
        put("cat", expense.category)
        put("amt", expense.amount)
        put("m", expense.memo)
        put("cr", expense.createdAt)
    }.toString()

    fun decodeExpense(json: String?): Expense? {
        if (json.isNullOrBlank()) return null
        return try {
            val o = JSONObject(json)
            val day = BizTime.parseDay(o.optString("bd")) ?: return null
            val time = o.optLong("t", 0L)
            if (time <= 0L) return null
            Expense(
                id = 0L,
                businessDay = day,
                timeMillis = time,
                category = o.optString("cat", ""),
                amount = o.optInt("amt", 0),
                memo = o.optString("m", ""),
                createdAt = o.optLong("cr", 0L)
            )
        } catch (e: Exception) {
            null
        }
    }

    fun encodeOffDay(createdAt: Long): String = JSONObject().apply { put("c", createdAt) }.toString()

    fun decodeOffDayCreatedAt(json: String?): Long? {
        if (json.isNullOrBlank()) return null
        return try { JSONObject(json).optLong("c", 0L).takeIf { it > 0L } } catch (e: Exception) { null }
    }

    // ---------------------------------------------------------------- 일지 항목

    /** 일지에 올라가는 한 줄 — `ledger_groups/{groupId}/entries/{syncId}` 문서 하나와 같다 */
    data class SyncEntry(
        val syncId: String,
        val kind: String,
        val updatedAt: Long,
        val deleted: Boolean,
        val origin: String,
        val payload: String
    )

    fun rideEntry(p: PendingRide): SyncEntry =
        SyncEntry(p.syncId, KIND_RIDE, p.updatedAt, deleted = false, origin = p.origin, payload = encodeRide(p.ride))

    fun expenseEntry(p: PendingExpense): SyncEntry =
        SyncEntry(p.syncId, KIND_EXPENSE, p.updatedAt, deleted = false, origin = p.origin, payload = encodeExpense(p.expense))

    fun offDayEntry(p: PendingOffDay): SyncEntry =
        SyncEntry(
            syncId = offDaySyncId(p.day),
            kind = KIND_OFF_DAY,
            updatedAt = p.updatedAt,
            deleted = false,
            origin = "",
            payload = encodeOffDay(p.createdAt)
        )

    fun tombstoneEntry(t: Tombstone): SyncEntry =
        SyncEntry(t.syncId, t.kind, t.deletedAt, deleted = true, origin = "", payload = "")

    // ---------------------------------------------------------------- 합치기 규칙

    /**
     * 다른 폰이 올린 기록을 이 폰에 반영할지 — **마지막에 쓴 쪽이 이긴다** (v1.1.26).
     *
     * - 이 폰에 기록이 없으면(localUpdatedAt = 0) 반영한다.
     * - 이 폰에서 지운 tombstone 이 같거나 더 새롭다(localTombstoneAt ≥ remoteUpdatedAt)면 되살리지 않는다.
     * - 다른 폰 것이 더 새롭다(remoteUpdatedAt > localUpdatedAt)면 반영한다.
     * - 시각이 같을 때는 이 폰에 올리지 못한 변경이 없을(!localDirty) 때만 같은 내용으로 맞춘다.
     */
    fun shouldApplyRemote(
        localUpdatedAt: Long,
        localDirty: Boolean,
        remoteUpdatedAt: Long,
        localTombstoneAt: Long? = null
    ): Boolean {
        if (localTombstoneAt != null && localTombstoneAt >= remoteUpdatedAt) return false
        if (localUpdatedAt <= 0L) return true
        if (remoteUpdatedAt > localUpdatedAt) return true
        if (remoteUpdatedAt == localUpdatedAt && !localDirty) return true
        return false
    }

    // ---------------------------------------------------------------- 교차 기기 중복 콜

    /** 중복 판정에 쓰는 운행 한 줄 */
    data class DedupRide(val syncId: String, val origin: String, val updatedAt: Long, val ride: Ride)

    /**
     * 두 폰이 같은 순간에 잡은 **같은 콜**인지 (v1.1.26) — 다른 기기가 적은 두 기록이며
     * 플랫폼·요금(총매출 또는 실수익)이 같고, 도착지가 같은 곳(같은 동 이름 포함)이고,
     * 10분 안에 벌어졌으면 같은 콜이다. 두 폰이 동시에 카카오T·로지를 보며 같은 배차를 받아도
     * 장부에는 한 건만 남긴다.
     */
    fun crossDeviceDuplicate(a: DedupRide, b: DedupRide): Boolean {
        if (a.syncId.isBlank() || b.syncId.isBlank()) return false
        if (a.syncId == b.syncId) return false
        if (a.origin.isBlank() || b.origin.isBlank()) return false
        if (a.origin == b.origin) return false
        return sameCallAcrossDevices(a.ride, b.ride)
    }

    fun sameCallAcrossDevices(a: Ride, b: Ride): Boolean {
        if (a.platformId != b.platformId) return false
        if (a.gross != b.gross && a.net != b.net) return false
        if (abs(a.timeMillis - b.timeMillis) > CROSS_DEVICE_DEDUP_WINDOW_MS) return false
        return sameMomentPlace(a.toPlace, b.toPlace)
    }

    /** 같은 순간의 도착지인지 — 같은 곳이거나, 짧은 이름이 서로를 담고 있으면 같은 곳 */
    fun sameMomentPlace(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        if (PlaceNormalizer.samePlace(a, b)) return true
        val left = PlaceNormalizer.shortArea(a).ifBlank { a }.replace(" ", "")
        val right = PlaceNormalizer.shortArea(b).ifBlank { b }.replace(" ", "")
        if (left.isEmpty() || right.isEmpty()) return false
        return left.contains(right) || right.contains(left)
    }

    /**
     * 중복 쌍에서 **이기는 쪽** — 먼저 적힌 쪽(updated_at 이 작은 쪽), 같으면 sync_id 사전순.
     * 두 폰이 같은 규칙으로 같은 결론을 내야 하므로 시각과 sync_id 만 본다.
     */
    fun dedupWinner(a: DedupRide, b: DedupRide): DedupRide =
        if (compareValuesBy(a, b, { it.updatedAt }, { it.syncId }) <= 0) a else b

    fun dedupLoser(a: DedupRide, b: DedupRide): DedupRide =
        if (compareValuesBy(a, b, { it.updatedAt }, { it.syncId }) <= 0) b else a

    /** 진 쪽 tombstone 시각 — 진 기록의 updated_at 보다 1ms 뒤라야 다른 폰에서도 진 기록을 지운다 */
    fun loserTombstoneAt(loser: DedupRide): Long = loser.updatedAt + 1L
}

/**
 * 429(무료 한도) 뒤 올리기를 쉬는 상태 (v1.1.28).
 * - 한 번 맞으면 60초, 또 맞으면 3분, 또 맞으면 10분을 쉬고 그동안은 올리기를 건너뛴다(내려받기는 계속).
 * - 올리기가 한 번 끝나면(429 없이) 기다림을 풀고 단계를 처음으로 돌린다.
 */
class PushCooldown(private val clock: () -> Long = { System.currentTimeMillis() }) {
    var step: Int = 0
        private set
    var until: Long = 0L
        private set

    fun isCoolingDown(): Boolean = clock() < until

    fun remainingMs(): Long = (until - clock()).coerceAtLeast(0L)

    /** 429 를 받았다 — 지금부터 [LedgerSync.quotaBackoffMs] 만큼 쉰다. 쉬는 시간을 돌려준다 */
    fun onQuotaHit(): Long {
        val wait = LedgerSync.quotaBackoffMs(step)
        until = clock() + wait
        if (step < LedgerSync.QUOTA_BACKOFF_MS.lastIndex) step++
        return wait
    }

    /** 429 없이 한 번 올렸다 — 기다림을 풀고 단계를 처음으로 */
    fun onSuccess() {
        step = 0
        until = 0L
    }
}
