package com.youngsu.daeriledger.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.ads.AdManager
import com.youngsu.daeriledger.ads.InterstitialHelper
import com.youngsu.daeriledger.data.BackupManager
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.data.LedgerSyncManager
import com.youngsu.daeriledger.data.ReferralEvent
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.ReferralStore
import com.youngsu.daeriledger.databinding.ActivityMainBinding
import com.youngsu.daeriledger.location.LocationHelper
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.calendar.CalendarScreen
import com.youngsu.daeriledger.ui.entry.AddRideActivity
import com.youngsu.daeriledger.ui.referral.ReferralActivity
import com.youngsu.daeriledger.ui.settings.SettingsScreen
import com.youngsu.daeriledger.ui.spots.SpotsScreen
import com.youngsu.daeriledger.ui.stats.StatsScreen
import com.youngsu.daeriledger.ui.today.TodayScreen
import com.youngsu.daeriledger.ui.unpaid.UnpaidActivity
import com.youngsu.daeriledger.util.AppShare
import com.youngsu.daeriledger.util.BackupFileKind
import com.youngsu.daeriledger.util.BizTime
import com.youngsu.daeriledger.util.toast
import java.time.LocalDate

class MainActivity : AppCompatActivity() {

    lateinit var binding: ActivityMainBinding
        private set

    val repo: LedgerRepository by lazy { LedgerRepository(this) }
    val settings: AppSettings by lazy { AppSettings.get(this) }
    val backup: BackupManager by lazy { BackupManager(this, repo, settings) }

    private val screens = HashMap<Int, Screen>()
    private var currentTab = R.id.nav_today
    private var bottomInset = 0

    private val seenCallsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshAll() }

    private val addRideLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshAll() }

    private val unpaidLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshAll() }

    private val createCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let { exportCsvTo(it) } }

    private val createJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { exportJsonTo(it) } }

    private val openJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { askRestore(it) } }

    private val openOtherBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { askOtherBackup(it) } }

    /** `백업 복원 / 타 앱 가져오기` 한 메뉴에서 고른 파일 — 형식을 알아서 가른다 (v1.0.51) */
    private val openAnyBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { onBackupPicked(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootColumn) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // v1.1.46 — 맨 위 이벤트 배너까지 상태 바 아래에 오도록 루트 열에 준다
            binding.rootColumn.updatePadding(top = bars.top)
            bottomInset = bars.bottom
            applyBottomInset()
            insets
        }
        // 배너가 로드 성공/실패로 보였다 숨었다 해도 하단 시스템 바 여백은 항상 화면 맨 아래 뷰가 갖는다.
        binding.rootColumn.viewTreeObserver.addOnGlobalLayoutListener { applyBottomInset() }

        binding.bottomNav.setOnItemSelectedListener { item ->
            selectTab(item.itemId)
            true
        }
        binding.bottomNav.selectedItemId = R.id.nav_today
        selectTab(R.id.nav_today)

        // 미니 아이콘 길게 누르기 등으로 설정 탭을 바로 열 수 있다
        if (intent?.getStringExtra(EXTRA_OPEN_TAB) == "settings") {
            binding.bottomNav.selectedItemId = R.id.nav_settings
            selectTab(R.id.nav_settings)
        }

        onBackPressedDispatcher.addCallback(this) {
            if (currentTab != R.id.nav_today) {
                binding.bottomNav.selectedItemId = R.id.nav_today
            } else {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }

        AdManager.attachBanner(this, binding.adContainer)
        // 통계 탭용 전면 광고를 미리 받아 둔다.
        InterstitialHelper.attach(this)

        // v1.1.46 — 홈 맨 위 오픈 기념 이벤트 배너
        //  · 본문(텍스트 영역) 탭 → 이달의 추천왕 화면(순위표·코드 입력·보상 안내)
        //  · `초대하기` 버튼 → 초대 공유 시트를 바로: Play 링크(referrer=ref%3D<코드>) + 수동 6자리 코드
        binding.eventBannerArea.setOnClickListener {
            startActivity(ReferralActivity.intent(this))
        }
        // v1.1.47 — `순위 보기` 보조 버튼 → 이달의 추천왕 화면(실시간 순위표)
        //  (v1.1.54 — 버튼이 투명해서 흐려 보이던 것을 불투명 앰버 톤 채움으로 바꿨다 · activity_main.xml)
        binding.eventBannerShowRank.setOnClickListener {
            startActivity(ReferralActivity.intent(this))
        }
        binding.eventBannerInvite.setOnClickListener {
            // 서버 프로필이 없어도 기기 해시에서 만든 결정적 6자리 코드로 바로 공유된다
            val code = ReferralManager.myCode(this)
            if (!ReferralManager.shareInvite(this, code)) {
                toast("공유할 앱이 없어요")
            }
            // 친구가 내 코드를 넣을 수 있게 프로필(닉네임)을 백그라운드로 올려 둔다 — 실패해도 공유는 그대로
            ReferralManager.ensureMyProfile(this)
        }

        maybeShowAccessibilityGuide()
        // v1.1.45 — 이달의 추천왕: 초대 링크(Play 설치 리퍼러)로 설치했으면 첫 실행에 한 번만 코드를 자동 적용한다.
        //  확인이 끝났거나 서비스가 없는 기기(에뮬레이터·직접 설치)에서는 곧바로 돌아가고, 실패해도 앱 실행을 막지 않는다.
        ReferralManager.checkInstallReferrer(this) { notice ->
            if (notice.isNotBlank() && !isFinishing && !isDestroyed) toast(notice)
        }
        // v1.1.25 — `퇴근 (정지)` 로 둔 채 **앱을 새로 실행**하면 `운행 중` 으로 돌아간다.
        //  앱을 켜 둔 채 다른 앱에 잠깐 갔다 오는 onResume 에서는 풀리지 않는다 —
        //  savedInstanceState == null 은 `새로 실행`(프로세스 재시작 포함)일 때만 참이다.
        if (WorkPause.resumeOnLaunch(savedInstanceState == null, this, settings)) {
            toast(
                if (StickerToggle.isOn(this, settings)) "앱을 켜서 운행 중 · 자동 콜 감지와 어플 스티커를 다시 켰어요"
                else "앱을 켜서 운행 중 · 자동 콜 감지를 다시 켰어요"
            )
        }
        // 새 판이 올려져 있으면 Play 업데이트 창을 띄운다 (v1.1.21) — 스토어가 없는 기기에서는 조용히 지나간다
        //  `새 판 준비됐어요` 안내 막대는 하단 탭 바(bottomNav) **위에** 띄워 탭 글자·광고 배너를 가리지 않는다 (v1.1.24)
        //  v1.1.54 — Play 인앱 업데이트 API 가 새 판을 놓치면(AppUpdate 내부에서) 스토어 페이지를 직접 읽어
        //   확실히 보이는 앰버 `업데이트` 버튼 안내 창을 띄운다 — 이 호출은 그대로 둔다
        binding.root.post {
            com.youngsu.daeriledger.update.AppUpdate.check(this, binding.root, binding.bottomNav)
        }
        // v1.1.46 — 오픈 기념 1차 이벤트 안내 팝업 (`다시 보지 않기` 전까지 하루 1번, 마감 뒤에는 안 띄운다)
        binding.root.post {
            maybeShowReferralEventPopup()
        }
        refreshEventBanner()
    }

    /**
     * v1.1.46 — 홈(오늘) 탭 맨 위 오픈 기념 1차 이벤트 배너.
     * 홈 탭일 때만 보이고, 마감(`2027-01-30 23:59:59 KST`) 뒤에는 자동으로 숨긴다.
     * v1.1.47 — 홈 탭에서 보일 때 2줄째 실시간 내 순위([refreshEventBannerRank])도 함께 맞춘다.
     */
    private fun refreshEventBanner() {
        val show = currentTab == R.id.nav_today && ReferralEvent.bannerVisible(ReferralEvent.now())
        binding.eventBanner.visibility = if (show) View.VISIBLE else View.GONE
        if (show) refreshEventBannerRank()
    }

    /**
     * v1.1.47 — 이벤트 배너 2줄째 **실시간 내 순위**.
     *  - [ReferralManager.cachedBoard] 5분 캐시가 있으면 먼저 보여 주고, [ReferralManager.refreshBoard] 로 맞춘다
     *    (5분 안에 받은 같은 달 캐시면 서버를 다시 부르지 않는다)
     *  - 인정 인원 ≥ 1명·순위 있음 → `내 순위 3위 · 2명 인정` (앰버)
     *  - 아직 0명·미참여·오프라인 → `내 순위 · 아직 없음 (순위 확인해 보세요)` (보조 색)
     */
    private fun refreshEventBannerRank() {
        ReferralManager.cachedBoard(this)?.let { applyBannerRank(it) }
        ReferralManager.refreshBoard(this) { state ->
            if (isFinishing || isDestroyed) return@refreshBoard
            applyBannerRank(state)
        }
    }

    private fun applyBannerRank(state: ReferralManager.BoardState) {
        val rank = state.myRank?.rank
        val count = state.myRank?.qualifiedCount ?: 0
        val ranked = state.available && rank != null && rank >= 1 && count >= 1
        binding.eventBannerRank.text =
            if (state.available) ReferralEvent.bannerRankText(rank, count) else ReferralEvent.BANNER_RANK_NONE
        binding.eventBannerRank.setTextColor(getColor(if (ranked) R.color.accent else R.color.text_secondary))
    }

    /**
     * v1.1.46 — 오픈 기념 1차 이벤트 안내 팝업.
     *
     * - `다시 보지 않기` → 영구 숨김(`referral.popup_hide_forever = true`)
     * - `닫기` · 뒤로가기 · 바깥 터치 → 오늘(KST `YYYY-MM-DD`) 하루만 숨김 → 다음 날 다시 1회
     * - `추천왕 보기` → 오늘 하루 숨김 + 이달의 추천왕 화면으로 이동
     * - 마감(`2027-01-30 23:59:59 KST`) 뒤에는 기존·신규 모두 띄우지 않는다
     */
    private fun maybeShowReferralEventPopup() {
        if (isFinishing || isDestroyed) return
        val store = ReferralStore(this)
        val now = ReferralEvent.now()
        if (!ReferralEvent.popupDue(now, store.eventPopupHideForever, store.eventPopupSnoozedDay)) return
        val today = ReferralEvent.dayKey(now)
        var hideForever = false
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(ReferralEvent.POPUP_TITLE)
            .setMessage(ReferralEvent.POPUP_MESSAGE)
            .setNeutralButton(ReferralEvent.POPUP_HIDE_FOREVER) { _, _ -> hideForever = true }
            .setNegativeButton(ReferralEvent.POPUP_CLOSE, null)
            .setPositiveButton(ReferralEvent.POPUP_VIEW) { _, _ ->
                startActivity(ReferralActivity.intent(this))
            }
            .create()
        // 닫기가 어떻게 끝나든(버튼·뒤로가기·바깥 터치) 오늘 하루는 숨긴다 — `다시 보지 않기`만 영구 숨김
        dialog.setOnDismissListener {
            if (hideForever) store.eventPopupHideForever = true
            store.eventPopupSnoozedDay = today
        }
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        // 화면이 다시 보이면(탭 전환·잠금 해제·다른 앱에서 복귀) 지금 탭을 새로 그린다 —
        // 콜밭 화면은 이때 새 GPS 측정을 다시 건다 (v1.0.31)
        screens[currentTab]?.refresh()
        refreshEventBanner()
        // 내려받아 둔 새 판이 있으면 `지금 재시작` 단추를 다시 보여 준다 (v1.1.21)
        //  v1.1.54 — 마지막 안내(또는 닫기) 뒤 3시간이 지났으면 이 복귀에서 새 판을 다시 확인해 다시 알린다
        com.youngsu.daeriledger.update.AppUpdate.resume(this, binding.root, binding.bottomNav)
        // v1.1.26 — 투폰·쓰리폰 묶기: 화면이 떠 있는 동안 일지와 가볍게 맞추고, 다른 폰의 기록이 오면 다시 그린다
        LedgerSyncManager.addListener(syncRefresh)
        LedgerSyncManager.onAppForeground(this)
        // v1.1.45 — 이달의 추천왕: 초대 코드를 넣어 둔 기기에 운행 3건이 쌓였으면 인정 이벤트를 한 번 보낸다
        ReferralManager.maybeQualifyPending(this) { newly ->
            if (newly && !isFinishing && !isDestroyed) {
                toast("친구 초대가 인정됐어요 · 설정 → 이달의 추천왕에서 확인해 보세요")
            }
        }
    }

    override fun onPause() {
        // 화면이 가려지면 화면이 켜 둔 GPS 감시를 멈춘다 — 백그라운드로 위치를 계속 받지 않는다
        screens[currentTab]?.onPause()
        // v1.1.26 — 묶기 간격 맞추기도 멈춘다 (워커가 하던 동기화 한 번은 마친다)
        LedgerSyncManager.removeListener(syncRefresh)
        LedgerSyncManager.onAppBackground()
        super.onPause()
    }

    /** 다른 폰에서 받은 기록이 장부에 들어오거나 묶기 상태가 바뀌면 지금 탭을 다시 그린다 (v1.1.26) */
    private val syncRefresh: () -> Unit = { refreshAll() }

    override fun onDestroy() {
        InterstitialHelper.detach(this)
        super.onDestroy()
    }

    /**
     * 하단 시스템 바(제스처/내비게이션 바) 여백은 화면 맨 아래 뷰가 갖는다.
     * 광고 배너가 보이면 배너가, 광고가 없으면 하단 내비게이션이 그 여백을 맡는다.
     */
    private fun applyBottomInset() {
        val adVisible = binding.adContainer.visibility == android.view.View.VISIBLE
        binding.bottomNav.updatePadding(bottom = if (adVisible) 0 else bottomInset)
        binding.adContainer.updatePadding(bottom = if (adVisible) bottomInset else 0)
    }

    private fun selectTab(itemId: Int) {
        // 탭을 떠나는 화면은 GPS 감시를 멈춘다 (돌아오면 refresh 에서 다시 건다)
        if (itemId != currentTab) screens[currentTab]?.onPause()
        currentTab = itemId
        refreshEventBanner()
        val screen = screens.getOrPut(itemId) { createScreen(itemId) }
        if (binding.contentContainer.childCount == 1 &&
            binding.contentContainer.getChildAt(0) === screen.view
        ) {
            screen.refresh()
            afterTabShown(itemId)
            return
        }
        binding.contentContainer.removeAllViews()
        binding.contentContainer.addView(
            screen.view,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        screen.refresh()
        afterTabShown(itemId)
    }

    /**
     * 탭 화면이 이미 자리를 잡은 뒤에 부른다.
     * 통계 탭이면 전면 광고를 띄우되(3분 쿨다운), 광고가 없거나 준비 중이면 그냥 화면을 보여준다.
     */
    private fun afterTabShown(itemId: Int) {
        if (itemId == R.id.nav_stats) InterstitialHelper.showOnStatsTab(this)
    }

    private fun createScreen(itemId: Int): Screen = when (itemId) {
        R.id.nav_calendar -> CalendarScreen(this)
        R.id.nav_spots -> SpotsScreen(this)
        R.id.nav_stats -> StatsScreen(this)
        R.id.nav_settings -> SettingsScreen(this)
        else -> TodayScreen(this)
    }

    fun refreshAll() {
        // 지금 보고 있는 탭만 바로 다시 그린다. 다른 탭은 그 탭으로 넘어갈 때 selectTab 에서 refresh 된다.
        // (전체 기간 통계처럼 무거운 화면이 기록 한 건마다 다시 계산되지 않도록)
        screens[currentTab]?.refresh()
        // v1.1.45 — 운행 기록이 새로 들어왔을 수 있으니 초대 인정 조건(3건)을 확인한다 (pending 아니면 곧바로 끝)
        ReferralManager.maybeQualifyPending(this)
    }

    fun openAddRide(date: LocalDate? = null, rideId: Long = 0L) {
        val intent = Intent(this, AddRideActivity::class.java).apply {
            if (rideId != 0L) putExtra(AddRideActivity.EXTRA_RIDE_ID, rideId)
            date?.let { putExtra(AddRideActivity.EXTRA_DATE, BizTime.dayKey(it)) }
        }
        addRideLauncher.launch(intent)
    }

    /** 떴던 콜 목록 — 오늘 탭 배너·설정·미니 팝업에서 연다. [tab] 을 주면 그 칸으로 바로 열린다 (v1.0.50) */
    fun openSeenCalls(tab: String? = null) {
        val intent = Intent(this, com.youngsu.daeriledger.ui.seen.SeenCallsActivity::class.java)
        if (tab != null) {
            intent.putExtra(com.youngsu.daeriledger.ui.seen.SeenCallsActivity.EXTRA_TAB, tab)
        }
        seenCallsLauncher.launch(intent)
    }

    /**
     * 첫 실행(Pro 기능 병합 뒤 처음) — 접근성 권한이 무엇을 읽는지 한 번 설명한다 (v1.1.0).
     * 이미 켜 두었거나 한 번 봤으면 조용히 넘어간다.
     */
    private fun maybeShowAccessibilityGuide() {
        if (settings.accessibilityGuideShown) return
        if (com.youngsu.daeriledger.auto.AutoPermissions.isAccessibilityOn(this)) {
            settings.accessibilityGuideShown = true
            return
        }
        binding.root.post {
            if (isFinishing || isDestroyed || settings.accessibilityGuideShown) return@post
            startActivity(com.youngsu.daeriledger.ui.guide.AccessibilityGuideActivity.intent(this))
        }
    }

    /** 하루 운행 리포트 (요약 카드 · 지도 · 이미지 공유) */
    fun openDayReport(day: LocalDate) {
        startActivity(com.youngsu.daeriledger.ui.report.DayReportActivity.intent(this, day))
    }

    fun openUnpaid() {
        unpaidLauncher.launch(Intent(this, UnpaidActivity::class.java))
    }

    fun exportCsv() {
        createCsvLauncher.launch(BackupManager.csvFileName())
    }

    fun backupJson() {
        createJsonLauncher.launch(BackupManager.jsonFileName())
    }

    fun restoreJson() {
        openJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
    }

    /** 다른 앱(대리 가계부) 백업 가져오기 — dcb_teras.zip 또는 .db */
    fun importOtherBackup() {
        openOtherBackupLauncher.launch(
            arrayOf(
                "application/zip",
                "application/octet-stream",
                "application/x-sqlite3",
                "application/vnd.sqlite3",
                "*/*"
            )
        )
    }

    /**
     * **`백업 복원 / 타 앱 가져오기` 한 메뉴** (v1.0.51).
     *
     * 사용자: `"따로 다운받지 않아도 됩니다! 다음 화면 왼쪽 위 ≡ 메뉴 → Google Drive →
     * 백업 파일(.json / dcb_teras.zip / .db)을 누르시면 바로 복원됩니다"` —
     * 먼저 이 안내 팝업을 띄우고, 확인을 누르면 파일 선택기를 열어 고른 파일의 형식에 따라
     * JSON 이면 우리 앱 백업 복원, .zip/.db 면 대리 가계부 백업 가져오기로 넘긴다.
     */
    fun restoreAnyBackup() {
        MaterialAlertDialogBuilder(this)
            .setTitle("백업 복원 / 타 앱 가져오기")
            .setMessage(
                "따로 다운받지 않아도 됩니다!\n" +
                    "다음 화면 왼쪽 위 ≡ 메뉴 → Google Drive → 백업 파일(.json / dcb_teras.zip / .db)을 " +
                    "누르시면 바로 복원됩니다"
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("확인") { _, _ ->
                openAnyBackupLauncher.launch(
                    arrayOf(
                        "application/json",
                        "application/zip",
                        "application/octet-stream",
                        "application/x-sqlite3",
                        "application/vnd.sqlite3",
                        "text/plain",
                        "*/*"
                    )
                )
            }
            .show()
    }

    /** 고른 백업 파일이 우리 JSON 인지, 타 앱 .zip/.db 인지 가른다 */
    private fun onBackupPicked(uri: Uri) {
        when (BackupFileKind.resolve(this, uri)) {
            BackupFileKind.Kind.JSON -> askRestore(uri)
            BackupFileKind.Kind.OTHER -> askOtherBackup(uri)
            BackupFileKind.Kind.UNKNOWN -> toast("백업 파일(.json / .zip / .db)을 골라 주세요")
        }
    }

    /**
     * 앱 공유하기 (v1.0.51) — Play 스토어 링크가 들어간 홍보 문구를 Android 공유 시트로 내보낸다.
     * 주소는 `https://play.google.com/store/apps/details?id=<패키지>` 그대로 쓴다.
     */
    fun shareApp() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "대리장부")
            putExtra(Intent.EXTRA_TEXT, AppShare.message(packageName))
        }
        runCatching { startActivity(Intent.createChooser(send, "앱 공유하기")) }
            .onFailure { toast("공유할 앱이 없어요") }
    }

    private fun exportCsvTo(uri: Uri) {
        runCatching { backup.exportCsv(uri) }
            .onSuccess { count -> toast("CSV로 내보냈어요 · ${count}건") }
            .onFailure { toast("내보내기에 실패했어요: ${it.message}") }
    }

    private fun exportJsonTo(uri: Uri) {
        runCatching { backup.backupJson(uri) }
            .onSuccess { (rides, expenses) -> toast("백업 완료 · 운행 ${rides}건 / 지출 ${expenses}건") }
            .onFailure { toast("백업에 실패했어요: ${it.message}") }
    }

    private fun askRestore(uri: Uri) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("백업 복원")
            .setMessage("기존 기록에 추가할까요, 아니면 기존 기록을 지우고 백업 내용으로 교체할까요?")
            .setNegativeButton("취소", null)
            .setNeutralButton("교체") { _, _ -> doRestore(uri, replace = true) }
            .setPositiveButton("추가") { _, _ -> doRestore(uri, replace = false) }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setTextColor(getColor(com.youngsu.daeriledger.R.color.accent))
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)
                .setTextColor(getColor(com.youngsu.daeriledger.R.color.loss))
        }
        dialog.show()
    }

    private fun doRestore(uri: Uri, replace: Boolean) {
        val progress = MaterialAlertDialogBuilder(this)
            .setTitle("백업을 불러오는 중")
            .setMessage("기록을 넣고 있어요. 잠시만 기다려 주세요.")
            .setCancelable(false)
            .create()
        progress.show()
        Thread {
            val result = runCatching { backup.restoreJson(uri, replace) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                result
                    .onSuccess { restored ->
                        refreshAll()
                        val lines = ArrayList<String>()
                        lines.add("운행 ${restored.rides}건, 지출 ${restored.expenses}건을 불러왔어요.")
                        if (restored.offDays > 0) lines.add("휴무일 ${restored.offDays}일도 함께 가져왔어요.")
                        if (restored.skipped > 0) lines.add("중복 ${restored.skipped}건은 건너뛰었어요.")
                        MaterialAlertDialogBuilder(this)
                            .setTitle("복원 완료")
                            .setMessage(lines.joinToString("\n"))
                            .setPositiveButton("확인", null)
                            .show()
                    }
                    .onFailure { toast("복원에 실패했어요: ${it.message}") }
            }
        }.start()
    }

    /** 다른 앱(대리 가계부) 백업 — 추가할지 교체할지 먼저 물어본다 */
    private fun askOtherBackup(uri: Uri) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("타 앱 백업 가져오기")
            .setMessage(
                "대리 가계부(dcb_teras) 백업에서 운행 기록을 읽어요.\n" +
                    "기존 운행에 추가할까요, 아니면 기존 운행을 지우고 백업 내용으로 교체할까요?\n" +
                    "(이 앱에서 적은 지출은 그대로 남아요)"
            )
            .setNegativeButton("취소", null)
            .setNeutralButton("교체") { _, _ -> doImportOtherBackup(uri, replace = true) }
            .setPositiveButton("추가") { _, _ -> doImportOtherBackup(uri, replace = false) }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setTextColor(getColor(com.youngsu.daeriledger.R.color.accent))
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)
                .setTextColor(getColor(com.youngsu.daeriledger.R.color.loss))
        }
        dialog.show()
    }

    private fun doImportOtherBackup(uri: Uri, replace: Boolean) {
        // 1만 건이 넘어도 화면이 멈추지 않도록 백그라운드에서 읽고 넣는다
        val progress = MaterialAlertDialogBuilder(this)
            .setTitle("백업을 가져오는 중")
            .setMessage("운행 기록을 넣고 있어요. 잠시만 기다려 주세요.")
            .setCancelable(false)
            .create()
        progress.show()
        Thread {
            val result = runCatching { backup.importDcbBackup(uri, replace) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                result
                    .onSuccess { imported ->
                        refreshAll()
                        val headline = when {
                            imported.rides > 0 -> "${imported.rides}건 가져왔어요!"
                            imported.offDays > 0 -> "가져올 운행은 없었어요."
                            else -> "새로 가져올 기록이 없어요."
                        }
                        val lines = ArrayList<String>()
                        lines.add(headline)
                        if (imported.offDays > 0) lines.add("휴무일 ${imported.offDays}일을 함께 표시했어요.")
                        if (imported.skipped > 0) lines.add("이미 있던 ${imported.skipped}건은 건너뛰었어요.")
                        MaterialAlertDialogBuilder(this)
                            .setTitle(
                                when {
                                    imported.rides > 0 -> "가져왔어요"
                                    imported.offDays > 0 -> "휴무일을 가져왔어요"
                                    else -> "가져오기 완료"
                                }
                            )
                            .setMessage(lines.joinToString("\n"))
                            .setPositiveButton("확인", null)
                            .show()
                    }
                    .onFailure { toast("가져오기에 실패했어요: ${it.message}") }
            }
        }.start()
    }

    fun applyTheme(mode: Int) {
        settings.themeMode = mode
        com.youngsu.daeriledger.DaeriLedgerApp.applyThemeMode(mode)
        recreate()
    }

    fun hasLocationPermission(): Boolean = LocationHelper.hasPermission(this)

    fun requestLocationPermission() {
        requestPermissions(
            arrayOf(
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            ),
            REQUEST_LOCATION
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION) {
            val granted = grantResults.isNotEmpty() &&
                grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (!granted) toast("위치 권한 없이도 지역별로 볼 수 있어요")
            refreshAll()
        }
    }

    companion object {
        /** 미니 아이콘·알림에서 설정 탭으로 바로 열 때 쓰는 값 */
        const val EXTRA_OPEN_TAB = "open_tab"

        private const val REQUEST_LOCATION = 2101
    }
}
