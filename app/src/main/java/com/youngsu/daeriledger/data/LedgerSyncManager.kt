package com.youngsu.daeriledger.data

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.BizTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * **투폰·쓰리폰 묶기** 동기화 관리자 (v1.1.26) — 일지와 이 폰 장부를 맞추는 한 곳.
 *
 * - 한 스레드(`ledger-sync`)에서 차례로 돈다: 내려받기 → 올리기 → 교차 기기 중복 정리 → 기기 목록 갱신.
 * - 앱이 화면에 떠 있는 동안 [POLL_MS] 간격으로 가볍게 맞추고, 이 폰에서 기록을 고치면([onLocalChanged])
 *   잠깐 뒤 바로 올린다.
 * - 오프라인일 때는 dirty=1 로 쌓아 두고, 인터넷이 돌아오면 다음 차례에 그대로 올린다.
 * - 무료 한도(Spark)를 아끼려고 내려받기는 `updated_at` 이 바뀐 항목만([LedgerCloud.pullEntries]) 받는다.
 */
object LedgerSyncManager {

    /** 화면이 떠 있는 동안 맞추는 간격 */
    const val POLL_MS = 8_000L
    private const val PUSH_DEBOUNCE_MS = 600L
    private const val PING_INTERVAL_MS = 60_000L
    private const val MAX_PULL_PAGES = 40
    private const val TOMBSTONE_KEEP_MS = 30L * 24 * 60 * 60 * 1000L
    private const val DEDUP_LOOKBACK_MS = 24L * 60 * 60 * 1000L

    data class Status(
        val linked: Boolean,
        val groupId: String,
        val deviceId: String,
        val lastSyncWallAt: Long,
        val lastSyncAt: Long,
        val lastError: String,
        val lastResult: String,
        val syncing: Boolean
    )

    private val exec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ledger-sync").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val callbacks = ArrayList<(Boolean) -> Unit>()

    @Volatile private var appCtx: Context? = null
    @Volatile private var foreground = false
    @Volatile private var syncing = false
    private val queued = AtomicBoolean(false)
    private val pendingCallbacks = ArrayList<(Boolean) -> Unit>()

    /** v1.1.28 — 429(무료 한도) 뒤 올리기를 쉬는 상태: 60초 → 3분 → 10분 (내려받기는 계속 돈다) */
    private val pushCooldown = PushCooldown()

    private fun ctx(context: Context): Context = context.applicationContext.also { appCtx = it }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!foreground) return
            requestSync("poll")
            main.postDelayed(this, POLL_MS)
        }
    }

    private val localPush = Runnable { requestSync("local") }

    // ---------------------------------------------------------------- 화면에 알리기

    /** 장부 화면(MainActivity)이 등록 — 다른 폰에서 받은 기록이 장부에 들어오거나 상태가 바뀌면 다시 그린다 */
    fun addListener(listener: () -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyUi() {
        main.post { listeners.forEach { runCatching { it() } } }
    }

    fun isLinked(context: Context): Boolean =
        LedgerSyncStore(ctx(context)).isLinked && LedgerCloud.isAvailable

    fun status(context: Context): Status {
        val store = LedgerSyncStore(ctx(context))
        return Status(
            linked = store.isLinked,
            groupId = store.groupId,
            deviceId = store.deviceId,
            lastSyncWallAt = store.lastSyncWallAt,
            lastSyncAt = store.lastSyncAt,
            lastError = store.lastError,
            lastResult = store.lastResult,
            syncing = syncing
        )
    }

    // ---------------------------------------------------------------- 생명주기

    /** 앱 화면이 앞에 떴다 — 바로 한 번 맞추고, 떠 있는 동안 [POLL_MS] 간격으로 맞춘다 */
    fun onAppForeground(context: Context) {
        val app = ctx(context)
        foreground = true
        main.removeCallbacks(pollRunnable)
        main.postDelayed(pollRunnable, 250L)
        if (isLinked(app)) requestSync("foreground", null)
    }

    /** 앱 화면이 가려졌다 — 간격 맞추기만 멈춘다 (워커는 하던 일만 마친다) */
    fun onAppBackground() {
        foreground = false
        main.removeCallbacks(pollRunnable)
    }

    /** 이 폰에서 장부를 고쳤다 ([LedgerRepository] 가 부른다) — 잠깐 모았다가 한 번 올린다 */
    fun onLocalChanged(context: Context) {
        val app = ctx(context)
        if (!isLinked(app)) return
        main.removeCallbacks(localPush)
        main.postDelayed(localPush, PUSH_DEBOUNCE_MS)
    }

    // ---------------------------------------------------------------- 동기화 한 번

    /** 지금 한 번 맞춰 보라 — 이미 예약된 차례가 있으면 합친다 */
    fun requestSync(reason: String, onDone: ((Boolean) -> Unit)? = null) {
        val app = appCtx ?: return
        if (!isLinked(app)) {
            onDone?.invoke(false)
            return
        }
        if (onDone != null) synchronized(pendingCallbacks) { pendingCallbacks.add(onDone) }
        if (!queued.compareAndSet(false, true)) return
        exec.execute {
            queued.set(false)
            val ok = runCycle(app, reason)
            val cbs = synchronized(pendingCallbacks) {
                val copy = ArrayList(pendingCallbacks)
                pendingCallbacks.clear()
                copy
            }
            main.post { cbs.forEach { runCatching { it(ok) } } }
        }
    }

    private fun runCycle(context: Context, reason: String): Boolean {
        syncing = true
        val store = LedgerSyncStore(context)
        val repo = LedgerRepository(context)
        val cloud = LedgerCloud(store)
        var dbChanged = false
        try {
            if (!store.isLinked) return false
            if (!LedgerCloud.isAvailable) {
                store.lastError = "이 빌드에는 일지 서버 설정이 없어요"
                return false
            }
            // v1.1.28 — 예전 버전(v1.1.27)이 5년치 기록 전부를 dirty=1 로 만들어 둔 것을 한 번만 정리한다.
            // 옛날 기록은 이 폰에만 두고, 오늘 영업일 이후만 올린다 (Spark 무료 쓰기 한도 보호).
            if (!store.oldDirtyPurged) {
                val todayKey = LedgerSync.todayBizDayKey(System.currentTimeMillis(), AppSettings.get(context).cutoffHour)
                runCatching { repo.clearDirtyBefore(todayKey) }
                store.oldDirtyPurged = true
            }
            val token = cloud.ensureAuth()
            val groupId = store.groupId
            val deviceId = store.deviceId

            // 1) 내려받기 — 지난 커서에서 아주 조금 겹쳐(시계 차이) 읽는다
            val since = (store.lastSyncAt - LedgerSync.PULL_OVERLAP_MS).coerceAtLeast(0L)
            var cursor: Pair<Long, String>? = null
            var maxSeen = store.lastSyncAt
            var received = 0
            var pages = 0
            var more = true
            while (more && pages < MAX_PULL_PAGES) {
                val page = cloud.pullEntries(token, groupId, since, cursor)
                pages++
                if (page.entries.isEmpty()) break
                for (e in page.entries) {
                    if (applyEntry(repo, e)) dbChanged = true
                    if (e.updatedAt > maxSeen) maxSeen = e.updatedAt
                    received++
                }
                cursor = page.cursor
                more = page.hasMore && page.entries.size >= LedgerSync.PULL_LIMIT
            }
            if (maxSeen > store.lastSyncAt) store.lastSyncAt = maxSeen

            // 2) 올리기 — dirty=1 인 줄(운행·지출·휴무일·tombstone), 200개 배치 · 450ms 간격 · 한 번에 운행 5배치까지
            val push = pushPending(context, cloud, repo, token, groupId)
            if (push.maxPushed > 0L) {
                val nextCursor = (push.maxPushed - LedgerSync.PULL_OVERLAP_MS).coerceAtLeast(0L)
                if (nextCursor > store.lastSyncAt) store.lastSyncAt = nextCursor
            }

            // 3) 교차 기기 중복 정리 — 두 폰이 같은 콜을 동시에 잡았으면 한 건만 남긴다
            if (reconcileDuplicates(repo)) dbChanged = true

            // 4) 일지 기기 목록을 새로 읽는다 — 다른 폰이 나를 뺐으면 묶기를 푼다
            val group = cloud.readGroup(token, groupId)
            if (group.devices.none { it.deviceId == deviceId }) {
                store.clearLink()
                store.lastError = "다른 폰에서 이 폰의 묶기를 풀었어요"
                dbChanged = true
                notifyUi()
                return true
            }
            store.devices = group.devices

            // 5) 이 기기의 마지막 맞춤 시각을 일지에 남긴다 (1분에 한 번)
            val now = System.currentTimeMillis()
            if (now - store.lastDevicePingAt >= PING_INTERVAL_MS) {
                runCatching { cloud.touchDevice(token, groupId, deviceId, now) }
                store.lastDevicePingAt = now
                store.devices = group.devices.map {
                    if (it.deviceId == deviceId) it.copy(lastSyncAt = now) else it
                }
            }

            // 가끔 오래된 tombstone 정리 (이미 올라간 것만)
            if (now - lastTombstonePurgeAt > 24L * 60 * 60 * 1000L) {
                lastTombstonePurgeAt = now
                runCatching { repo.purgeSyncedTombstones(now - TOMBSTONE_KEEP_MS) }
            }

            store.lastSyncWallAt = now
            store.lastError = ""
            store.lastResult = when {
                push.quotaHit || push.coolingDown -> LedgerSync.QUOTA_WAIT_LABEL
                push.remaining > 0 -> LedgerSync.splitUploadLabel(push.remaining)
                push.pushed > 0 && received > 0 -> "올림 ${push.pushed}건 · 받음 ${received}건"
                push.pushed > 0 -> "올림 ${push.pushed}건"
                received > 0 -> "받음 ${received}건"
                else -> "최신 상태"
            }
            return true
        } catch (e: Exception) {
            store.lastError = friendlyError(e)
            return false
        } finally {
            syncing = false
            if (dbChanged) notifyUi() else notifyUi()
        }
    }

    @Volatile private var lastTombstonePurgeAt = 0L

    private fun applyEntry(repo: LedgerRepository, e: LedgerSync.SyncEntry): Boolean {
        if (e.syncId.isBlank()) return false
        if (e.deleted) {
            return repo.applyRemoteTombstone(e.syncId, e.kind, e.updatedAt) == ApplyResult.APPLIED
        }
        return when (e.kind) {
            LedgerSync.KIND_RIDE -> {
                val ride = LedgerSync.decodeRide(e.payload) ?: return false
                repo.applyRemoteRide(e.syncId, e.origin, e.updatedAt, ride) == ApplyResult.APPLIED
            }
            LedgerSync.KIND_EXPENSE -> {
                val expense = LedgerSync.decodeExpense(e.payload) ?: return false
                repo.applyRemoteExpense(e.syncId, e.origin, e.updatedAt, expense) == ApplyResult.APPLIED
            }
            LedgerSync.KIND_OFF_DAY -> {
                val dayKey = LedgerSync.offDayOfSyncId(e.syncId) ?: return false
                val day = BizTime.parseDay(dayKey) ?: return false
                val created = LedgerSync.decodeOffDayCreatedAt(e.payload) ?: 0L
                repo.applyRemoteOffDay(day, created, e.updatedAt) == ApplyResult.APPLIED
            }
            else -> false
        }
    }

    private data class PushOutcome(
        val pushed: Int,
        val maxPushed: Long,
        val remaining: Int,
        val quotaHit: Boolean,
        val coolingDown: Boolean
    )

    /**
     * 아직 안 올라간 줄(dirty=1)을 올린다 — 운행 → 지출 → 휴무일 → tombstone (v1.1.28).
     *
     * - 운행은 **최신 먼저**([LedgerRepository.pendingRides])라 오늘 탄 콜이 첫 배치에 올라간다.
     * - 한 묶음(200개)이 성공하면 그 줄만 dirty=0 으로 바꾼다(올리는 사이 또 고친 줄은 그대로 남는다).
     * - `:commit` 배치 사이에 [LedgerSync.PUSH_PAUSE_MS](450ms) 쉬고, 한 번에 운행 5배치(1,000건)까지만 올린다.
     * - 429(무료 한도)를 만나면 [pushCooldown] 에 60초 → 3분 → 10분 기다림을 걸고 거기서 멈춘다.
     *   예외를 밖으로 던지지 않으므로 내려받기·기기 목록 갱신은 그대로 진행된다. 쉬는 동안에는 올리기만 건너뛴다.
     */
    private fun pushPending(
        context: Context,
        cloud: LedgerCloud,
        repo: LedgerRepository,
        token: String,
        groupId: String
    ): PushOutcome {
        if (pushCooldown.isCoolingDown()) {
            return PushOutcome(0, 0L, repo.pendingCount(), quotaHit = false, coolingDown = true)
        }
        var pushed = 0
        var maxPushed = 0L
        var chunks = 0
        var quotaHit = false

        fun pushChunk(chunk: List<LedgerSync.SyncEntry>, markSynced: (LedgerSync.SyncEntry) -> Unit): Boolean {
            if (quotaHit) return false
            if (chunks > 0) {
                try {
                    Thread.sleep(LedgerSync.PUSH_PAUSE_MS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
            return try {
                cloud.pushEntries(token, groupId, chunk)
                chunks++
                chunk.forEach { e ->
                    markSynced(e)
                    pushed++
                    if (e.updatedAt > maxPushed) maxPushed = e.updatedAt
                }
                true
            } catch (e: LedgerCloudException) {
                if (e.code == 429) {
                    quotaHit = true
                    pushCooldown.onQuotaHit()
                    false
                } else {
                    throw e
                }
            }
        }

        fun pushAll(entries: List<LedgerSync.SyncEntry>, markSynced: (LedgerSync.SyncEntry) -> Unit): Boolean {
            for (chunk in entries.chunked(LedgerSync.PUSH_BATCH)) {
                if (!pushChunk(chunk, markSynced)) return false
            }
            return true
        }

        // 운행 — 최신 먼저, 한 번에 5배치(1,000건)까지
        var rideBatches = 0
        while (rideBatches < LedgerSync.PUSH_RIDE_BATCHES_PER_PASS && !quotaHit) {
            val rows = repo.pendingRides(LedgerSync.PUSH_BATCH)
            if (rows.isEmpty()) break
            val entries = rows.map { LedgerSync.rideEntry(it) }
            if (!pushAll(entries) { e -> repo.markRideSynced(e.syncId, e.updatedAt) }) break
            rideBatches++
        }
        // 지출 — 최신 먼저, 한 번에 5배치까지
        var expenseBatches = 0
        while (expenseBatches < LedgerSync.PUSH_RIDE_BATCHES_PER_PASS && !quotaHit) {
            val rows = repo.pendingExpenses(LedgerSync.PUSH_BATCH)
            if (rows.isEmpty()) break
            val entries = rows.map { LedgerSync.expenseEntry(it) }
            if (!pushAll(entries) { e -> repo.markExpenseSynced(e.syncId, e.updatedAt) }) break
            expenseBatches++
        }
        var guard = 0
        while (guard++ < 20 && !quotaHit) {
            val rows = repo.pendingOffDays(LedgerSync.PUSH_BATCH)
            if (rows.isEmpty()) break
            val entries = rows.map { LedgerSync.offDayEntry(it) }
            if (!pushAll(entries) { e ->
                    LedgerSync.offDayOfSyncId(e.syncId)?.let { key ->
                        BizTime.parseDay(key)?.let { day -> repo.markOffDaySynced(day, e.updatedAt) }
                    }
                }
            ) break
        }
        guard = 0
        while (guard++ < 20 && !quotaHit) {
            val rows = repo.pendingTombstones(LedgerSync.PUSH_BATCH)
            if (rows.isEmpty()) break
            val entries = rows.map { LedgerSync.tombstoneEntry(it) }
            if (!pushAll(entries) { e -> repo.markTombstoneSynced(e.syncId, e.updatedAt) }) break
        }

        if (!quotaHit) pushCooldown.onSuccess()
        return PushOutcome(pushed, maxPushed, repo.pendingCount(), quotaHit, coolingDown = false)
    }

    /**
     * 두 폰이 같은 콜을 동시에 잡은 **교차 기기 중복**을 걸러낸다 (v1.1.26).
     * 최근 24시간 운행에서 다른 기기가 적은 기록과 같은 콜(플랫폼·요금·도착지·10분 안)을 찾으면
     * 먼저 적힌 쪽을 남기고 진 쪽을 tombstone 으로 지운다 — 두 폰 모두 같은 규칙이라 한 건만 남는다.
     */
    private fun reconcileDuplicates(repo: LedgerRepository, now: Long = System.currentTimeMillis()): Boolean {
        val rows = repo.recentRideSyncRows(now - DEDUP_LOOKBACK_MS)
        if (rows.size < 2) return false
        val candidates = rows.map { LedgerSync.DedupRide(it.syncId, it.origin, it.updatedAt, it.ride) }
        val removed = HashSet<String>()
        var changed = false
        for (i in candidates.indices) {
            val a = candidates[i]
            if (a.syncId in removed) continue
            for (j in i + 1 until candidates.size) {
                val b = candidates[j]
                if (b.syncId in removed || a.syncId == b.syncId) continue
                if (!LedgerSync.crossDeviceDuplicate(a, b)) continue
                val loser = LedgerSync.dedupLoser(a, b)
                val winner = LedgerSync.dedupWinner(a, b)
                val loserRow = rows.firstOrNull { it.syncId == loser.syncId } ?: continue
                val winnerRow = rows.firstOrNull { it.syncId == winner.syncId } ?: continue
                repo.dropDuplicateRide(
                    loserSyncId = loser.syncId,
                    loserId = loserRow.ride.id,
                    tombstoneAt = LedgerSync.loserTombstoneAt(loser),
                    winnerId = winnerRow.ride.id
                )
                removed.add(loser.syncId)
                changed = true
            }
        }
        return changed
    }

    private fun friendlyError(e: Exception): String = when {
        e is LedgerCloudException && e.code == 429 -> LedgerSync.QUOTA_WAIT_LABEL
        e is LedgerCloudException && e.code == 401 -> "로그인이 만료됐어요 · 다시 연결해 주세요"
        e is LedgerCloudException && e.code == 403 -> "일지에 접근할 수 없어요 · 다시 묶어 주세요"
        e is LedgerCloudException && e.code > 0 -> "일지 서버 오류 (${e.code}) · 잠시 뒤 다시 시도할게요"
        e is java.io.IOException -> "인터넷에 연결되면 자동으로 맞춰져요"
        else -> "동기화 오류 · 잠시 뒤 다시 시도할게요 (${e.javaClass.simpleName})"
    }

    // ---------------------------------------------------------------- 묶기 · 풀기 (UI 가 부른다)

    private fun deviceModel(context: Context, store: LedgerSyncStore): String {
        val saved = store.deviceModel
        if (saved.isNotBlank()) return saved
        val made = runCatching { Build.MODEL.orEmpty().trim() }.getOrDefault("").ifBlank { "내 폰" }.take(60)
        store.deviceModel = made
        return made
    }

    /** 이 폰에 있는 기록 전부를 일지로 올릴 준비를 하고, 첫 동기화를 건다 */
    private fun afterLinked(context: Context, reason: String) {
        main.post {
            notifyUi()
            requestSync(reason)
        }
    }

    /** 새 일지를 만든다 — 이 폰이 메인폰(첫 기기)이 되고, 이 폰에 있던 기록도 함께 올라간다 */
    fun createGroupNow(context: Context, onDone: (Boolean, String) -> Unit) {
        val app = ctx(context)
        exec.execute {
            var ok = false
            var msg = ""
            try {
                val store = LedgerSyncStore(app)
                val cloud = LedgerCloud(store)
                if (!LedgerCloud.isAvailable) throw LedgerCloudException(0, "이 빌드에는 일지 서버 설정이 없어요")
                if (store.isLinked) throw LedgerCloudException(400, "이미 일지에 묶여 있어요")
                val token = cloud.ensureAuth()
                val uid = store.uid
                val now = System.currentTimeMillis()
                val model = deviceModel(app, store)
                val deviceId = store.deviceId
                val groupId = LedgerSync.newGroupId()
                cloud.createGroup(token, uid, groupId, deviceId, model, now, store.googleUid)
                cloud.writeMemberGroupId(uid, token, groupId, now)
                val devices = listOf(
                    LedgerSyncStore.DeviceInfo(deviceId, uid, model, now, now, store.googleUid)
                )
                store.saveLinked(groupId, devices, lastSyncAt = (now - LedgerSync.PULL_OVERLAP_MS).coerceAtLeast(0L))
                // 이 폰에 있던 기록을 일지로 합친다 (값은 그대로, 시각만 지금으로)
                LedgerRepository(app).markAllDirty(now)
                ok = true
            } catch (e: Exception) {
                msg = friendlyActionError(e)
            }
            main.post {
                onDone(ok, msg)
                if (ok) afterLinked(app, "created") else notifyUi()
            }
        }
    }

    /**
     * 6자리 코드로 일지에 합류한다 — 다른 폰에 있던 기록을 내려받고, 이 폰에 있던 기록도 합쳐 올린다.
     * (합치기: sync_id 가 같은 기록은 하나만, 다른 기록은 둘 다 남는다)
     */
    fun joinWithCodeNow(context: Context, rawCode: String, onDone: (Boolean, String) -> Unit) {
        val app = ctx(context)
        val code = LedgerSync.normalizePairCode(rawCode)
        exec.execute {
            var ok = false
            var msg = ""
            var stage = "code"
            try {
                val store = LedgerSyncStore(app)
                val cloud = LedgerCloud(store)
                if (!LedgerCloud.isAvailable) throw LedgerCloudException(0, "이 빌드에는 일지 서버 설정이 없어요")
                if (store.isLinked) throw LedgerCloudException(400, "이미 일지에 묶여 있어요 · 먼저 이 폰 묶기를 해제해 주세요")
                if (!LedgerSync.isValidPairCode(code)) throw LedgerCloudException(404, "6자리 숫자를 입력해 주세요")
                val token = cloud.ensureAuth()
                val uid = store.uid
                val now = System.currentTimeMillis()
                val codeDoc = cloud.readPairCode(token, code)
                    ?: throw LedgerCloudException(404, "코드가 맞지 않거나 시간이 지났어요")
                if (codeDoc.expiresAt < now) throw LedgerCloudException(404, "코드가 만료됐어요 · 새 코드를 만들어 주세요")
                stage = "join"
                val groupId = codeDoc.groupId
                val deviceId = store.deviceId
                val model = deviceModel(app, store)
                cloud.joinGroup(token, uid, groupId, deviceId, model, now, store.googleUid)
                cloud.writeMemberGroupId(uid, token, groupId, now)
                val group = runCatching { cloud.readGroup(token, groupId) }.getOrNull()
                val devices = group?.devices ?: listOf(
                    LedgerSyncStore.DeviceInfo(deviceId, uid, model, now, now, store.googleUid)
                )
                store.saveLinked(groupId, devices, lastSyncAt = 0L)
                LedgerRepository(app).markAllDirty(now)
                ok = true
            } catch (e: Exception) {
                msg = when {
                    e is LedgerCloudException && e.code == 400 && e.message.orEmpty().startsWith("이") -> e.message.orEmpty()
                    e is LedgerCloudException && e.code == 404 && e.message.orEmpty().isNotBlank() && stage == "code" -> e.message.orEmpty()
                    e is LedgerCloudException && e.code == 403 && stage == "join" ->
                        "묶을 자리가 없어요 (최대 3대) · 다른 폰에서 한 대를 묶기 해제한 뒤 다시 해 보세요"
                    e is LedgerCloudException && (e.code == 403 || e.code == 404) ->
                        "코드가 맞지 않거나 시간이 지났어요"
                    else -> friendlyActionError(e)
                }
            }
            main.post {
                onDone(ok, msg)
                if (ok) afterLinked(app, "joined") else notifyUi()
            }
        }
    }

    /**
     * 구글 로그인 — 구글이 준 ID 토큰을 Firebase 세션으로 바꾼다.
     *
     * - 이미 묶인 폰(익명 세션)이면: 구글 uid 도 구성원에 더해 두어 **재설치 뒤에도 같은 계정으로 일지가 돌아온다**.
     * - 아직 안 묶인 폰인데 이 구글 계정이 예전에 쓰던 일지가 있으면: 그 일지를 되찾는다
     *   (빈 자리가 있으면 새 기기로 합류, 꽉 찼으면 같은 구글 계정의 예전 폰 자리를 대신한다).
     */
    fun signInGoogleNow(context: Context, googleIdToken: String, onDone: (Boolean, String) -> Unit) {
        val app = ctx(context)
        exec.execute {
            var ok = false
            var msg = ""
            try {
                val store = LedgerSyncStore(app)
                val cloud = LedgerCloud(store)
                if (!LedgerCloud.isAvailable || !LedgerCloud.canGoogleSignIn) {
                    throw LedgerCloudException(0, "이 빌드에는 구글 로그인 설정이 없어요")
                }
                val now = System.currentTimeMillis()
                // 지금 세션(익명일 수 있다)을 신선하게 유지 — 구성원으로서 일지 문서를 고칠 수 있게
                val oldUid = store.uid
                val oldToken = if (store.refreshToken.isNotBlank() || store.idToken.isNotBlank()) {
                    runCatching { cloud.ensureAuth() }.getOrDefault("")
                } else ""
                val oldGroup = store.groupId

                val identity = cloud.signInWithGoogle(googleIdToken)
                val newToken = store.idToken
                val googleUid = identity.uid

                if (oldGroup.isNotBlank()) {
                    // 이미 묶인 폰 — 구글 uid 를 구성원에 더한다
                    if (oldUid.isNotBlank() && oldUid != googleUid && oldToken.isNotBlank()) {
                        cloud.addGoogleToCurrentDevice(oldToken, oldGroup, store.deviceId, googleUid, now)
                    } else if (oldUid.isBlank() || oldUid != googleUid) {
                        // 예전 세션이 없으면 지금(구글) 세션으로 바로 시도 — 이미 구성원이면 통과한다
                        cloud.addGoogleToCurrentDevice(newToken, oldGroup, store.deviceId, googleUid, now)
                    }
                    cloud.writeMemberGroupId(googleUid, newToken, oldGroup, now)
                    ok = true
                    msg = "구글 계정이 연결됐어요 · 앱을 지웠다 다시 깔아도 이 계정으로 일지가 돌아와요"
                } else {
                    // 아직 안 묶인 폰 — 이 구글 계정이 예전에 쓰던 일지가 있는지 찾는다
                    val savedGroup = cloud.readMemberGroupId(googleUid, newToken)
                    if (savedGroup.isNullOrBlank()) {
                        ok = true
                        msg = "구글 계정이 연결됐어요 · 이제 이 폰의 일지를 만들거나 6자리 코드로 묶어 보세요"
                    } else {
                        val group = runCatching { cloud.readGroup(newToken, savedGroup) }.getOrNull()
                        val deviceId = store.deviceId
                        val model = deviceModel(app, store)
                        if (group == null) {
                            // 구성원으로 남아 있지 않은 예전 기록 — 새로 시작한다
                            ok = true
                            msg = "구글 계정이 연결됐어요"
                        } else {
                            val mine = group.devices.firstOrNull { it.deviceId == deviceId }
                            when {
                                mine != null -> {
                                    store.saveLinked(savedGroup, group.devices, lastSyncAt = 0L)
                                    ok = true
                                    msg = "예전 일지를 되찾았어요 · ${group.devices.size}대가 함께 쓰는 일지예요"
                                }
                                LedgerSync.canAddDevice(group.devices.size) -> {
                                    cloud.joinGroup(newToken, googleUid, savedGroup, deviceId, model, now, googleUid)
                                    val updated = runCatching { cloud.readGroup(newToken, savedGroup) }.getOrNull()?.devices
                                        ?: group.devices + LedgerSyncStore.DeviceInfo(deviceId, googleUid, model, now, now, googleUid)
                                    store.saveLinked(savedGroup, updated, lastSyncAt = 0L)
                                    LedgerRepository(app).markAllDirty(now)
                                    ok = true
                                    msg = "예전 일지를 되찾았어요 · 이 폰이 함께 묶였어요"
                                }
                                else -> {
                                    // 꽉 찼다(3대) — 같은 구글 계정으로 예전에 쓰던 폰 자리를 대신한다
                                    val stale = group.devices
                                        .filter { it.googleUid == googleUid }
                                        .minByOrNull { it.lastSyncAt }
                                    if (stale != null) {
                                        cloud.replaceDevice(
                                            newToken, googleUid, savedGroup, stale.deviceId, deviceId, model, now, googleUid
                                        )
                                        val updated = runCatching { cloud.readGroup(newToken, savedGroup) }.getOrNull()?.devices
                                            ?: (group.devices.filter { it.deviceId != stale.deviceId } +
                                                LedgerSyncStore.DeviceInfo(deviceId, googleUid, model, now, now, googleUid))
                                        store.saveLinked(savedGroup, updated, lastSyncAt = 0L)
                                        LedgerRepository(app).markAllDirty(now)
                                        ok = true
                                        msg = "예전 일지를 되찾았어요 · 쓰지 않던 폰 자리로 들어갔어요"
                                    } else {
                                        msg = "일지에 자리가 없어요 (최대 3대) · 다른 폰에서 한 대를 묶기 해제한 뒤 다시 해 보세요"
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                msg = friendlyActionError(e)
            }
            main.post {
                onDone(ok, msg)
                if (ok) afterLinked(app, "google") else notifyUi()
            }
        }
    }

    /** 6자리 묶기 코드를 만든다 — 돌려주는 expiresAt 까지 유효(10분) */
    fun createPairCodeNow(context: Context, onDone: (Boolean, String, Long) -> Unit) {
        val app = ctx(context)
        exec.execute {
            var ok = false
            var code = ""
            var expiresAt = 0L
            var msg = ""
            try {
                val store = LedgerSyncStore(app)
                val cloud = LedgerCloud(store)
                if (!store.isLinked) throw LedgerCloudException(400, "먼저 이 폰의 일지를 만들어 주세요")
                val token = cloud.ensureAuth()
                val now = System.currentTimeMillis()
                code = cloud.createPairCode(token, store.groupId, store.uid, store.deviceId, now)
                expiresAt = LedgerSync.pairCodeExpiresAt(now)
                ok = true
            } catch (e: Exception) {
                msg = friendlyActionError(e)
            }
            main.post { onDone(ok, code, expiresAt); if (!ok) notifyUi() }
        }
    }

    /** 이 폰의 묶기를 푼다 — 일지 문서에서 이 기기를 빼고, 이 폰의 장부는 그대로 둔다 */
    fun leaveGroupNow(context: Context, onDone: (Boolean, String) -> Unit) {
        val app = ctx(context)
        exec.execute {
            var ok = true
            var msg = ""
            try {
                val store = LedgerSyncStore(app)
                val cloud = LedgerCloud(store)
                val groupId = store.groupId
                if (groupId.isNotBlank() && LedgerCloud.isAvailable) {
                    val removed = runCatching {
                        val token = cloud.ensureAuth()
                        val group = cloud.readGroup(token, groupId)
                        val remaining = group.devices.filter { it.deviceId != store.deviceId }
                        val usedUids = remaining.flatMap { listOf(it.uid, it.googleUid) }
                            .filter { it.isNotBlank() }.toSet()
                        val myUids = group.devices.filter { it.deviceId == store.deviceId }
                            .flatMap { listOf(it.uid, it.googleUid) }
                            .filter { it.isNotBlank() && it !in usedUids }
                        cloud.removeDevice(token, groupId, store.deviceId, myUids)
                        true
                    }.getOrDefault(false)
                    if (!removed) msg = "서버에는 연결돼 있지 않아요 — 인터넷이 될 때 다시 한 번 풀어 주세요"
                }
                store.clearLink()
                ok = true
            } catch (e: Exception) {
                msg = friendlyActionError(e)
                ok = false
            }
            main.post { onDone(ok, msg); notifyUi() }
        }
    }

    /** 다른 기기를 일지에서 뺀다 — 이 폰이면 [leaveGroupNow] 와 같다 */
    fun removeDeviceNow(context: Context, targetDeviceId: String, onDone: (Boolean, String) -> Unit) {
        val app = ctx(context)
        val store0 = LedgerSyncStore(app)
        if (targetDeviceId == store0.deviceId) {
            leaveGroupNow(app, onDone)
            return
        }
        exec.execute {
            var ok = false
            var msg = ""
            try {
                val store = LedgerSyncStore(app)
                val cloud = LedgerCloud(store)
                val groupId = store.groupId
                if (groupId.isBlank()) throw LedgerCloudException(400, "묶인 일지가 없어요")
                val token = cloud.ensureAuth()
                val group = cloud.readGroup(token, groupId)
                val target = group.devices.firstOrNull { it.deviceId == targetDeviceId }
                    ?: throw LedgerCloudException(404, "그 기기가 일지에 없어요")
                val remaining = group.devices.filter { it.deviceId != targetDeviceId }
                val usedUids = remaining.flatMap { listOf(it.uid, it.googleUid) }
                    .filter { it.isNotBlank() }.toSet()
                val remove = listOf(target.uid, target.googleUid)
                    .filter { it.isNotBlank() && it !in usedUids }
                cloud.removeDevice(token, groupId, targetDeviceId, remove)
                store.devices = remaining
                ok = true
            } catch (e: Exception) {
                msg = friendlyActionError(e)
            }
            main.post { onDone(ok, msg); notifyUi() }
        }
    }

    /** 일지 기기 목록을 지금 새로 읽는다 (화면 열 때) */
    fun refreshDevicesNow(context: Context, onDone: (Boolean) -> Unit = {}) {
        val app = ctx(context)
        exec.execute {
            var ok = false
            try {
                val store = LedgerSyncStore(app)
                if (store.isLinked && LedgerCloud.isAvailable) {
                    val cloud = LedgerCloud(store)
                    val token = cloud.ensureAuth()
                    val group = cloud.readGroup(token, store.groupId)
                    if (group.devices.none { it.deviceId == store.deviceId }) {
                        store.clearLink()
                        store.lastError = "다른 폰에서 이 폰의 묶기를 풀었어요"
                    } else {
                        store.devices = group.devices
                    }
                    ok = true
                }
            } catch (e: Exception) {
                // 조용히 — 다음 동기화에서 다시 읽는다
            }
            main.post { onDone(ok); notifyUi() }
        }
    }

    private fun friendlyActionError(e: Exception): String = when {
        e is LedgerCloudException && e.message.orEmpty().isNotBlank() && e.code == 0 -> e.message.orEmpty()
        e is LedgerCloudException && e.code == 0 -> e.message.orEmpty()
        e is LedgerCloudException && e.code == 400 && e.message.orEmpty().startsWith("이") -> e.message.orEmpty()
        e is LedgerCloudException && e.code == 401 -> "로그인이 만료됐어요 · 다시 시도해 주세요"
        e is LedgerCloudException && (e.code == 403 || e.code == 404) -> "일지에 접근할 수 없어요 · 다시 시도해 주세요"
        e is LedgerCloudException && e.code > 0 -> "일지 서버 오류 (${e.code}) · 잠시 뒤 다시 시도해 주세요"
        e is java.io.IOException -> "인터넷에 연결할 수 없어요 · 연결을 확인하고 다시 시도해 주세요"
        else -> "실패했어요 · 잠시 뒤 다시 시도해 주세요 (${e.javaClass.simpleName})"
    }
}
