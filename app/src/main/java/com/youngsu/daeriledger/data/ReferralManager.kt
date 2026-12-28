package com.youngsu.daeriledger.data

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * **이달의 추천왕** 동작을 한곳에서 묶는다 (v1.1.45) — 화면([com.youngsu.daeriledger.ui.referral.ReferralActivity])과
 * 앱 시작([com.youngsu.daeriledger.ui.MainActivity])이 같은 길만 쓰게 한다.
 *
 * - 내 코드·닉네임: 기기 해시에서 결정적으로 만든 6자리 / SharedPreferences `referral`
 * - 순위표: [ReferralCloud] 에서 그 달 이벤트를 읽어 [ReferralAggregator] 로 계산, **5분 캐시**
 * - 친구 초대 코드: 기기당 평생 1회 → `pending` 저장 → 내 운행이 3건 이상이면 인정 이벤트 1회 전송
 * - 설치 리퍼러: 첫 실행에 한 번만 읽어 `ref=<코드>` 가 있으면 수동 입력과 같은 규칙으로 자동 적용
 */
object ReferralManager {

    /** 순위표 캐시 시간 — 화면을 자주 열어도 무료 읽기 한도를 아끼려고 */
    const val CACHE_MS = 5 * 60 * 1000L

    /** 내 프로필(닉네임)은 6시간에 한 번만 다시 맞춘다 */
    private const val PROFILE_REFRESH_MS = 6 * 60 * 60 * 1000L

    /** 순위표를 만들 때 닉네임을 찾아볼 최대 인원 */
    private const val MAX_NICKNAME_LOOKUPS = 30

    /** 설치 리퍼러 연결이 시간 초과로 실패하면 다음 실행에 몇 번까지 다시 해 본다 */
    private const val MAX_REFERRER_ATTEMPTS = 3

    private val main = Handler(Looper.getMainLooper())
    private val qualifying = AtomicBoolean(false)

    /** 테스트에서 프로필 업로드 시도 횟수를 볼 수 있게 남기는 카운터 — 운영 동작에는 쓰이지 않는다 (v1.1.46) */
    internal val profileEnsureAttempts = AtomicInteger(0)

    /**
     * 단위 테스트 JVM 인가 (v1.1.47) — `app/build.gradle.kts` 의 테스트 설정이 `daeri.unitTests=true` 를 넣는다.
     * Robolectric 테스트가 실제 Firestore 로 요청을 보내 테스트용 프로필(`PGJDCS`)을 새로 만들거나
     * 순위표를 읽지 않도록 서버 호출만 건너뛴다. 운영 APK 에서는 항상 false.
     */
    private val unitTestNoNetwork: Boolean
        get() = System.getProperty("daeri.unitTests") == "true"

    /**
     * 테스트 전용 (v1.1.47) — null 이 아니면 실제 Firestore 대신 이 함수가 순위표를 만든다.
     * 순위 있음(`내 순위 3위 · 2명 인정`)·0명·오프라인(available=false)을 서버 없이 검증하는 데만 쓴다.
     */
    internal var boardFetcherForTest: ((month: String, myCode: String) -> BoardState)? = null

    /** 테스트 전용 — 가짜 순위표 공급자를 되돌린다 */
    internal fun resetBoardFetcherForTest() {
        boardFetcherForTest = null
    }

    @Volatile private var cache: BoardState? = null
    @Volatile private var cacheAt = 0L

    data class BoardState(
        val month: String,
        /** TOP 10 */
        val entries: List<ReferralAggregator.RankEntry>,
        /** 전체 순위에서 내 코드줄 — 아직 인정 0명이면 null */
        val myRank: ReferralAggregator.RankEntry?,
        val participantCount: Int,
        val error: String?,
        val available: Boolean,
        val fetchedAt: Long
    )

    // ---------------------------------------------------------------- 내 코드 · 닉네임

    /** 기기 해시에서 결정적으로 만든 내 초대 코드 (6자리) */
    fun myCode(context: Context): String = ReferralCode.generate(SpotCloud.deviceHash(context))

    /** 순위표에 보여 줄 내 닉네임 — 정한 적 없으면 `기사님_XXXX` */
    fun myNickname(context: Context): String {
        val store = ReferralStore(context)
        val saved = ReferralCode.normalizeNickname(store.nickname)
        return saved ?: ReferralCode.defaultNickname(myCode(context))
    }

    // ---------------------------------------------------------------- 초대 공유

    /**
     * 초대 공유 시트를 바로 띄운다 (v1.1.46) — 홈 이벤트 배너 `초대하기` 와 ReferralActivity `공유하기` 가
     * 같은 문구·Play 설치 링크(`referrer=ref%3D<코드>`)를 쓴다. 기기 해시에서 만든 결정적 6자리 코드만으로
     * 서버 프로필이 없어도 바로 공유된다. 공유할 앱이 없으면 false.
     */
    fun shareInvite(
        context: Context,
        code: String = myCode(context),
        packageName: String = context.packageName
    ): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "대리장부 초대 코드 $code")
            putExtra(Intent.EXTRA_TEXT, ReferralShare.message(code, packageName))
        }
        return runCatching { context.startActivity(Intent.createChooser(send, "초대 코드 공유")) }.isSuccess
    }

    // ---------------------------------------------------------------- 순위표

    /** 캐시된 순위표 — 같은 달이면 나이와 상관없이 돌려준다(화면에 먼저 보여 주고 새로 받는다) */
    fun cachedBoard(context: Context): BoardState? {
        val state = cache ?: return null
        if (state.month != ReferralCode.eventPeriodKey(System.currentTimeMillis())) return null
        return state
    }

    fun invalidate() {
        cacheAt = 0L
        cache = null
    }

    /**
     * 그 달 순위표를 읽어 [onDone] 으로 돌려준다(메인 스레드).
     * 5분 안에 받은 캐시가 있고 [force] 가 아니면 서버를 부르지 않는다.
     */
    fun refreshBoard(context: Context, force: Boolean = false, onDone: (BoardState) -> Unit) {
        val app = context.applicationContext
        val month = ReferralCode.eventPeriodKey(System.currentTimeMillis())
        if (!ReferralCloud.isAvailable) {
            val state = BoardState(month, emptyList(), null, 0, null, available = false, fetchedAt = 0L)
            main.post { onDone(state) }
            return
        }
        if (!force) {
            val cached = cache
            if (cached != null && cached.month == month && cached.available &&
                System.currentTimeMillis() - cacheAt < CACHE_MS
            ) {
                main.post { onDone(cached) }
                return
            }
        }
        // v1.1.47 — 테스트 전용: 실제 Firestore 대신 boardFetcherForTest 가 만든 순위표(없으면 빈 표)를 돌려준다.
        //  Robolectric 테스트가 실제 서버를 읽거나 테스트 프로필을 만들지 않게 한다 (운영에서는 fetcher=null, unitTest=false)
        val fetcher = boardFetcherForTest
        if (fetcher != null || unitTestNoNetwork) {
            val state = runCatching { fetcher?.invoke(month, myCode(app)) }.getOrNull()
                ?: BoardState(
                    month = month,
                    entries = emptyList(),
                    myRank = null,
                    participantCount = 0,
                    error = null,
                    available = true,
                    fetchedAt = System.currentTimeMillis()
                )
            if (state.available && state.error == null) {
                cache = state
                cacheAt = System.currentTimeMillis()
            }
            main.post { onDone(state) }
            return
        }
        Thread {
            val state = try {
                val cloud = ReferralCloud()
                val events = cloud.fetchEvents(month)
                val codes = events.map { it.inviterCode }
                    .filter { ReferralCode.isValid(it) }
                    .distinct()
                    .take(MAX_NICKNAME_LOOKUPS)
                val nicknames = HashMap<String, String>()
                for (code in codes) {
                    val profile = runCatching { cloud.getProfile(code) }.getOrNull() ?: continue
                    ReferralCode.normalizeNickname(profile.nickname)?.let { nicknames[code] = it }
                }
                val all = ReferralAggregator.aggregate(month, events, nicknames)
                val myEntry = ReferralAggregator.myEntry(all, myCode(app))
                val made = BoardState(
                    month = month,
                    entries = all.take(ReferralAggregator.TOP_SIZE),
                    myRank = myEntry,
                    participantCount = all.size,
                    error = null,
                    available = true,
                    fetchedAt = System.currentTimeMillis()
                )
                cache = made
                cacheAt = System.currentTimeMillis()
                made
            } catch (e: Exception) {
                BoardState(
                    month = month,
                    entries = emptyList(),
                    myRank = null,
                    participantCount = 0,
                    error = "순위표를 못 불러왔어요 · 인터넷을 확인하고 새로고침해 주세요 (${e.javaClass.simpleName})",
                    available = true,
                    fetchedAt = 0L
                )
            }
            main.post { onDone(state) }
        }.start()
    }

    // ---------------------------------------------------------------- 내 프로필 · 닉네임

    /**
     * 내 프로필(`referral_profiles/{내 코드}`)을 서버에 맞춘다 — 없으면 만들고, 닉네임이 다르면 고친다.
     * 다른 기사님이 내 코드로 인정 이벤트를 보낼 때 서버 규칙이 이 프로필이 있는지 본다.
     */
    fun ensureMyProfile(
        context: Context,
        force: Boolean = false,
        onDone: ((Boolean, String) -> Unit)? = null
    ) {
        val app = context.applicationContext
        profileEnsureAttempts.incrementAndGet()
        // v1.1.47 — 단위 테스트에서는 실제 Firestore 에 프로필을 만들지 않는다
        if (unitTestNoNetwork || !ReferralCloud.isAvailable) {
            onDone?.let { cb -> main.post { cb(false, "") } }
            return
        }
        val store = ReferralStore(app)
        val code = myCode(app)
        val nickname = myNickname(app)
        val now = System.currentTimeMillis()
        if (!force && store.profileCode == code && store.profileNickname == nickname &&
            now - store.profileSyncedAt < PROFILE_REFRESH_MS
        ) {
            onDone?.let { cb -> main.post { cb(true, "") } }
            return
        }
        Thread {
            var ok = false
            var msg = ""
            try {
                val result = ReferralCloud().ensureProfile(code, nickname, SpotCloud.deviceHash(app))
                when (result) {
                    is ReferralCloud.EnsureResult.Ok -> {
                        ok = true
                        if (store.profileCode != code || store.profileNickname != nickname) invalidate()
                        store.profileCode = code
                        store.profileNickname = nickname
                        store.profileSyncedAt = System.currentTimeMillis()
                    }
                    is ReferralCloud.EnsureResult.CodeTaken -> msg = result.message
                    is ReferralCloud.EnsureResult.Error -> msg = result.message
                }
            } catch (e: Exception) {
                msg = "인터넷 연결을 확인해 주세요 (${e.javaClass.simpleName})"
            }
            onDone?.let { cb -> main.post { cb(ok, msg) } }
        }.start()
    }

    /** 닉네임 저장 — 이 폰에 바로 저장하고 서버 프로필에도 올린다 */
    fun saveNickname(context: Context, raw: String, onDone: (Boolean, String) -> Unit) {
        val app = context.applicationContext
        val clean = ReferralCode.normalizeNickname(raw)
        if (clean == null) {
            main.post { onDone(false, "닉네임은 1~${ReferralCode.MAX_NICKNAME}자로 입력해 주세요") }
            return
        }
        val store = ReferralStore(app)
        store.nickname = clean
        invalidate()
        ensureMyProfile(app, force = true) { ok, msg ->
            onDone(
                true,
                when {
                    ok -> "닉네임을 저장했어요 · $clean"
                    msg.isNotBlank() -> "이 폰에 저장했어요 · $msg"
                    else -> "이 폰에 저장했어요 · 인터넷에 연결되면 순위표에 반영돼요"
                }
            )
        }
    }

    // ---------------------------------------------------------------- 친구 초대 코드 (수동)

    /**
     * 친구 초대 코드 입력 — 형식·본인 코드·이미 입력한 기기를 막고, 서버에 그 코드 프로필이 있는지 확인한 뒤
     * `pending` 으로 저장한다. 내 운행이 이미 3건 이상이면 바로 인정 이벤트를 보낸다.
     */
    fun acceptInviteCode(context: Context, raw: String, onDone: (Boolean, String) -> Unit) {
        val app = context.applicationContext
        val store = ReferralStore(app)
        val code = ReferralCode.normalize(raw)
        val reason = ReferralInvite.rejectReason(code, myCode(app), store.hasEntered)
        if (reason != null) {
            main.post { onDone(false, reason) }
            return
        }
        if (!ReferralCloud.isAvailable) {
            main.post { onDone(false, "이 빌드에는 순위표 서버 설정이 없어요 · 최신 앱으로 다시 설치해 주세요") }
            return
        }
        Thread {
            try {
                val cloud = ReferralCloud()
                val profile = cloud.getProfile(code)
                if (profile == null) {
                    main.post { onDone(false, "없는 초대 코드예요 · 친구에게 코드를 다시 확인해 주세요") }
                    return@Thread
                }
                store.enteredCode = code
                invalidate()
                val rides = LedgerRepository(app).counts().first
                if (rides >= ReferralAggregator.MIN_QUALIFIED_RIDES) {
                    val month = ReferralCode.eventPeriodKey(System.currentTimeMillis())
                    val sent = when (cloud.createEvent(month, code, SpotCloud.deviceHash(app))) {
                        ReferralCloud.SubmitResult.Created, ReferralCloud.SubmitResult.AlreadyExists -> true
                        is ReferralCloud.SubmitResult.Error -> false
                    }
                    if (sent) {
                        store.eventSent = true
                        store.sentMonth = month
                        store.sentAt = System.currentTimeMillis()
                        main.post { onDone(true, "초대 코드 등록 완료 · 운행 ${rides}건이 확인돼 바로 인정됐어요") }
                    } else {
                        main.post { onDone(true, "초대 코드를 등록했어요 · 운행 3건이 확인되면 자동으로 인정돼요") }
                    }
                } else {
                    main.post {
                        onDone(
                            true,
                            "초대 코드를 등록했어요 · 운행 ${rides}/${ReferralAggregator.MIN_QUALIFIED_RIDES}건 — " +
                                "3건이 쌓이면 자동으로 인정돼요"
                        )
                    }
                }
            } catch (e: Exception) {
                main.post { onDone(false, "인터넷 연결을 확인해 주세요 (${e.javaClass.simpleName})") }
            }
        }.start()
    }

    // ---------------------------------------------------------------- 운행 3건 → 인정 이벤트

    /**
     * 초대 코드를 `pending` 으로 넣은 기기가 운행 기록을 3건 이상 채웠으면 인정 이벤트를 **한 번만** 보낸다.
     * 앱이 앞으로 나올 때마다 불러도 되게 아주 가볍다 — 넣은 코드가 없거나 이미 보냈으면 곧바로 돌아간다.
     */
    fun maybeQualifyPending(context: Context, onDone: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        val store = ReferralStore(app)
        if (!store.isPending) return
        if (!ReferralCloud.isAvailable) return
        if (!qualifying.compareAndSet(false, true)) return
        Thread {
            var newly = false
            try {
                val rides = LedgerRepository(app).counts().first
                if (rides >= ReferralAggregator.MIN_QUALIFIED_RIDES) {
                    val month = ReferralCode.eventPeriodKey(System.currentTimeMillis())
                    val sent = when (
                        ReferralCloud().createEvent(month, store.enteredCode, SpotCloud.deviceHash(app))
                    ) {
                        ReferralCloud.SubmitResult.Created, ReferralCloud.SubmitResult.AlreadyExists -> true
                        is ReferralCloud.SubmitResult.Error -> false
                    }
                    if (sent) {
                        store.eventSent = true
                        store.sentMonth = month
                        store.sentAt = System.currentTimeMillis()
                        invalidate()
                        newly = true
                    }
                }
            } catch (_: Exception) {
                // 인터넷이 안 되면 다음 실행에 다시 해 본다 — pending 그대로
            } finally {
                qualifying.set(false)
            }
            onDone?.let { cb -> main.post { cb(newly) } }
        }.start()
    }

    // ---------------------------------------------------------------- 설치 링크 자동 적용 (install referrer)

    /**
     * 앱 첫 실행에 한 번 — Play 설치 리퍼러에서 `ref=<코드>` 를 꺼내 자동으로 `pending` 저장한다.
     * 이미 확인했거나 횟수를 넘기면 아무것도 하지 않는다. 실패(오프라인·시간 초과·서비스 없음)해도 앱은 그대로 돈다.
     * [onDone] 은 자동 적용에 성공했을 때만 안내 문구를 받는다(메인 스레드).
     */
    fun checkInstallReferrer(context: Context, onDone: ((String) -> Unit)? = null) {
        val app = context.applicationContext
        val store = ReferralStore(app)
        if (store.referrerChecked) return
        if (store.referrerAttempts >= MAX_REFERRER_ATTEMPTS) return
        store.referrerAttempts = store.referrerAttempts + 1
        Thread {
            InstallReferrer.read(app) { result ->
                when (result) {
                    is InstallReferrer.Result.Received -> {
                        store.referrerChecked = true
                        val code = ReferralReferrer.parse(result.referrer) ?: return@read
                        applyReferrerCode(app, code) { msg ->
                            if (msg.isNotBlank()) onDone?.invoke(msg)
                        }
                    }
                    InstallReferrer.Result.Unavailable -> {
                        store.referrerChecked = true
                    }
                    InstallReferrer.Result.Timeout -> {
                        // 다음 실행에 다시 해 본다 (횟수 상한까지)
                    }
                }
            }
        }.start()
    }

    /**
     * 설치 리퍼러에서 꺼낸 코드를 수동 입력과 **같은 규칙**으로 받아들인다
     * (형식 · 본인 코드 · 평생 1회). 받아들이면 곧바로 `pending` 저장 — 운행 3건이 차면 [maybeQualifyPending] 이 인정한다.
     */
    private fun applyReferrerCode(app: Context, code: String, onDone: (String) -> Unit) {
        val store = ReferralStore(app)
        val reason = ReferralInvite.rejectReason(code, myCode(app), store.hasEntered)
        if (reason != null) {
            onDone("")
            return
        }
        store.enteredCode = code
        store.referrerApplied = code
        invalidate()
        onDone("초대 코드 ${code}가 자동 적용됐어요. 운행 3건 기록 시 인정돼요!")
        // 이미 운행이 3건 이상 쌓여 있으면 바로 인정 이벤트를 보낸다 (첫 실행이라 보통은 0건)
        maybeQualifyPending(app)
    }
}
