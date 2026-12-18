package com.youngsu.daeriledger.ui.settings

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.AutoJoinOutcome
import com.youngsu.daeriledger.data.LedgerCloud
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.data.LedgerSync
import com.youngsu.daeriledger.data.LedgerSyncManager
import com.youngsu.daeriledger.data.LedgerSyncStore
import com.youngsu.daeriledger.databinding.ActivityLedgerLinkBinding
import com.youngsu.daeriledger.databinding.ItemLinkDeviceBinding
import com.youngsu.daeriledger.util.color
import com.youngsu.daeriledger.util.dp
import com.youngsu.daeriledger.util.toast

/**
 * **투폰 · 쓰리폰 묶기** (v1.1.26) — 구글 로그인 + 6자리 코드로 폰 최대 3대가 하나의 일지를 함께 쓴다.
 *
 * 화면 구성(위에서 아래로)
 *  1. `한 일지를 보는 폰` 카드 — 메인폰 · 보조폰 · 3번 폰 카드(모델 이름, `이 폰`, `지금 맞춤`), `+ 한 대 더`
 *  2. 상태 카드 — `묶였습니다 · 폰 N대가 한 일지` / `아직 묶지 않았어요` + 마지막 동기화 결과
 *  3. `로그인 방법` — 구글 로그인(같은 계정이면 원탭으로 묶이고, 앱을 지웠다 깔아도 일지가 돌아온다)
 *  4. `같아지는 것` / `폰마다 따로` 안내
 *  5. 단추 — 이 폰의 일지 만들기 · 6자리 코드로 묶기 · 폰 한 대 더 묶기 · 지금 맞추기 · 이 폰 묶기 해제
 *
 * 무거운 일(서버 호출)은 모두 [LedgerSyncManager] 가 워커 스레드에서 하고, 결과만 화면에 다시 그린다.
 */
class LedgerLinkActivity : AppCompatActivity() {

    companion object {
        fun intent(context: Context): Intent = Intent(context, LedgerLinkActivity::class.java)
    }

    private lateinit var binding: ActivityLedgerLinkBinding
    private lateinit var store: LedgerSyncStore
    private lateinit var repo: LedgerRepository

    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    /** 같은 구글 계정 자동 합류 결과 안내 — 화면을 다시 그려도 남는 한 줄 (v1.1.30) */
    private var googleAutoJoinNote = ""

    /** 자동 합류 확인이 이미 도는 중인지 — onResume 이 여러 번 와도 한 번만 보낸다 */
    private var autoJoining = false

    /** 화면에 떠 있는 동안 열려 있는 6자리 코드 창의 남은 시간 갱신 */
    private var countdownRunnable: Runnable? = null

    /** 다른 폰에서 받은 기록·상태 변화가 생기면 화면을 다시 그린다 */
    private val syncListener: () -> Unit = {
        runOnUiThread { if (!isFinishing && !isDestroyed) refresh() }
    }

    /** 구글 로그인 결과 */
    private val googleLauncher = registerForActivityResultCompat { resultCode, data ->
        try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken
            if (idToken.isNullOrBlank()) {
                toast("구글 로그인에서 ID 토큰을 받지 못했어요 · 다시 시도해 주세요")
            } else {
                runBusy("구글 계정 연결 중…") { done ->
                    LedgerSyncManager.signInGoogleNow(this, idToken) { ok, msg ->
                        done()
                        if (msg.isNotBlank()) toast(msg)
                        refresh()
                        if (!ok) showNotice("구글 로그인을 끝내지 못했어요", msg)
                    }
                }
            }
        } catch (e: ApiException) {
            val text = when (e.statusCode) {
                com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes.SIGN_IN_CANCELLED ->
                    return@registerForActivityResultCompat
                com.google.android.gms.common.api.CommonStatusCodes.DEVELOPER_ERROR ->
                    "이 기기 서명이 구글 로그인 설정과 맞지 않아요 · 6자리 코드로 묶어 주세요"
                8 -> "이 폰에 Google Play 서비스가 없거나 오래됐어요 · 6자리 코드로 묶어 주세요"
                else -> "구글 로그인에 실패했어요 (${e.statusCode}) · 6자리 코드로 묶을 수 있어요"
            }
            toast(text)
        }
    }

    /** ActivityResultContracts 없이 registerForActivityResult 를 짧게 쓰기 위한 도우미 */
    private fun registerForActivityResultCompat(
        onResult: (Int, Intent?) -> Unit
    ) = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        onResult(r.resultCode, r.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLedgerLinkBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        store = LedgerSyncStore(this)
        repo = LedgerRepository(this)
        binding.backButton.setOnClickListener { finish() }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        LedgerSyncManager.addListener(syncListener)
        if (store.isLinked) {
            // 화면을 열면 기기 목록·상태를 서버에서 한 번 새로 읽는다 (가볍게)
            LedgerSyncManager.refreshDevicesNow(this) { refresh() }
        } else {
            // v1.1.30 — 같은 구글 계정으로 이미 다른 폰에서 일지를 쓰고 있으면 자동으로 합류한다
            tryAutoJoinWithGoogle(force = false)
        }
        refresh()
    }

    override fun onPause() {
        LedgerSyncManager.removeListener(syncListener)
        stopCountdown()
        super.onPause()
    }

    // ---------------------------------------------------------------- 화면 그리기

    private fun refresh() {
        val column = binding.linkColumn
        column.removeAllViews()
        val status = LedgerSyncManager.status(this)
        val linked = status.linked
        val devices = store.devices
        val now = System.currentTimeMillis()
        val model = this.deviceModel()
        val (rideCount, expenseCount) = repo.counts()

        // ---------- 1) 한 일지를 보는 폰 카드
        val shownDevices = if (linked && devices.isNotEmpty()) devices else listOf(
            LedgerSyncStore.DeviceInfo(store.deviceId, store.uid, model, 0L, status.lastSyncWallAt, store.googleUid)
        )
        val phoneCount = shownDevices.size

        val topCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
        }
        topCard.addView(textView("한 일지를 보는 폰", 12f, R.color.text_secondary))
        topCard.addView(
            textView("폰 ${phoneCount}대", 24f, R.color.text_primary, bold = true).apply {
                setPadding(0, dp(2f), 0, dp(10f))
            }
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topCard.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        shownDevices.forEachIndexed { index, device ->
            val isThis = device.deviceId == store.deviceId
            val card = ItemLinkDeviceBinding.inflate(LayoutInflater.from(this), row, false)
            card.deviceSlot.text = LedgerSync.slotLabel(index)
            card.deviceModel.text = device.model.ifBlank { if (isThis) model else "폰" }
            card.deviceBadge.visibility = if (isThis) View.VISIBLE else View.GONE
            card.deviceSync.text = if (isThis && linked) {
                LedgerSync.describeLastSync(status.lastSyncWallAt, now)
            } else {
                LedgerSync.describeLastSync(device.lastSyncAt, now)
            }
            // 이 폰 카드는 앰버 테두리로 표시한다 — roundedCard 는 @ColorRes 를 받으므로
            // 해석된 색(int)이 아니라 리소스 id 를 넘긴다 (v1.1.27: accentColor() 를 넘겨 화면이 열리자마자 죽던 문제)
            if (isThis) card.deviceCard.background = roundedCard(this, R.color.surface_high, R.color.accent)
            card.deviceCard.setOnClickListener { showDeviceActions(device, index, isThis, linked) }
            val lp = LinearLayout.LayoutParams(0, dp(150f), 1f).apply {
                marginEnd = if (index == shownDevices.lastIndex && !(linked && LedgerSync.canAddDevice(phoneCount))) 0
                else dp(8f)
            }
            row.addView(card.root, lp)
        }
        // + 한 대 더 (최대 3대까지)
        if (linked && LedgerSync.canAddDevice(phoneCount)) {
            val add = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundedCard(this@LedgerLinkActivity, R.color.surface_high, R.color.outline)
                setPadding(dp(6f), dp(12f), dp(6f), dp(12f))
                setOnClickListener { createAndShowPairCode() }
            }
            add.addView(TextView(this).apply {
                text = "+"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(color(R.color.text_secondary))
            })
            add.addView(textView("한 대 더", 11f, R.color.text_secondary))
            row.addView(add, LinearLayout.LayoutParams(0, dp(150f), 1f))
        }
        topCard.addView(
            textView(
                if (linked) "일지 하나 · 탄 콜 ${rideCount}건 · 지출 ${expenseCount}건"
                else "이 폰만의 장부 · 탄 콜 ${rideCount}건 · 지출 ${expenseCount}건",
                12f,
                R.color.accent,
                bold = true
            ).apply {
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_chip_soft)
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                setOnClickListener {
                    if (linked) LedgerSyncManager.requestSync("manual") { refresh() }
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            }
        )
        column.addView(topCard, columnLp(bottom = 10f))

        // ---------- 1.5) 사용법 — 처음 보는 기사님도 10초 안에 따라할 수 있게 아주 쉽게 (v1.1.26)
        val guideCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(12f), dp(16f), dp(10f))
        }
        guideCard.addView(
            textView("이렇게 하면 10초면 끝나요", 14f, R.color.text_primary, bold = true)
                .apply { setPadding(0, 0, 0, dp(2f)) }
        )
        guideCard.addView(
            guideStep(
                "1",
                "이 폰(메인폰)에서 '이 폰의 일지 만들기'를 누르세요.\n" +
                    "이미 다른 폰으로 장부를 쓰고 있다면, 그 폰이 메인폰이에요."
            )
        )
        guideCard.addView(
            guideStep(
                "2",
                "메인폰에서 '폰 한 대 더 묶기'를 누르면 6자리 숫자가 나와요.\n" +
                    "보조폰에서 '6자리 코드로 묶기'를 누르고 그 숫자를 그대로 적으세요.\n" +
                    "두 폰 모두 '구글 → 연결하기'를 누르면 더 쉬워요 (한 번에 묶여요)."
            )
        )
        guideCard.addView(
            guideStep(
                "3",
                "끝! 이제 어느 폰에서 콜을 적어도 다른 폰에 몇 초 만에 나타나요.\n" +
                    "달력·통계·지출도 저절로 같아져요."
            )
        )
        guideCard.addView(divider().apply { setPadding(0, dp(4f), 0, dp(4f)) })
        guideCard.addView(
            guideStep(
                "★",
                "두 폰에 같은 콜이 동시에 떠도 장부에는 딱 한 번만 기록돼요.\n" +
                    "안심하고 두 폰 모두 켜 두세요!",
                emphasize = true
            )
        )
        column.addView(guideCard, columnLp(bottom = 10f))

        // ---------- 2) 상태 카드
        val statusCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        if (linked) {
            val count = shownDevices.size
            statusCard.addView(textView("묶였습니다 · 폰 ${count}대가 한 일지", 15f, R.color.text_primary, bold = true))
            statusCard.addView(
                textView(
                    "어느 폰에서 탄 콜·적은 지출이든 이 일지에 모이고, 모든 폰이 같은 달력·통계를 봅니다.",
                    12f, R.color.text_secondary
                ).apply { setPadding(0, dp(4f), 0, dp(8f)) }
            )
            val syncLine = when {
                status.syncing -> "맞추는 중…"
                status.lastError.isNotBlank() -> status.lastError
                else -> "마지막 맞춤 · ${LedgerSync.describeLastSync(status.lastSyncWallAt, now)}" +
                    if (status.lastResult.isNotBlank() && status.lastResult != "최신 상태") " · ${status.lastResult}" else ""
            }
            statusCard.addView(
                textView(
                    syncLine, 12f,
                    if (status.lastError.isNotBlank()) R.color.loss else R.color.profit, bold = true
                )
            )
            if (status.lastError.isNotBlank()) {
                statusCard.addView(
                    textView("인터넷이 연결되면 바뀐 기록이 자동으로 올라가요.", 11f, R.color.text_tertiary)
                        .apply { setPadding(0, dp(2f), 0, 0) }
                )
            }
        } else {
            statusCard.addView(textView("아직 묶지 않았어요", 15f, R.color.text_primary, bold = true))
            statusCard.addView(
                textView(
                    "보통은 이 폰 혼자 장부를 씁니다. 다른 폰과 묶으면 탄 콜·지출·달력·통계·백업이 " +
                        "하나의 일지로 모여요. 폰은 최대 3대까지 묶을 수 있고, 무료예요.",
                    12f, R.color.text_secondary
                ).apply { setPadding(0, dp(4f), 0, 0) }
            )
            if (googleAutoJoinNote.isNotBlank()) {
                statusCard.addView(
                    textView(googleAutoJoinNote, 12f, R.color.loss, bold = true)
                        .apply { setPadding(0, dp(6f), 0, 0) }
                )
            }
        }
        column.addView(statusCard, columnLp(bottom = 10f))

        // ---------- 3) 로그인 방법 (구글)
        column.addView(sectionLabel("로그인 방법"))
        val googleCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val googleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val googleTexts = vertical(this)
        googleTexts.addView(textView("구글", 14f, R.color.text_primary, bold = true))
        googleTexts.addView(
            textView(
                if (store.googleUid.isNotBlank()) (store.googleEmail.ifBlank { "구글 계정" } + " 연결돼 있어요")
                else "같은 구글 계정이면 원탭으로 묶이고, 앱을 지웠다 깔아도 일지가 그대로 돌아와요",
                11f, R.color.text_secondary
            )
        )
        googleRow.addView(googleTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (store.googleUid.isNotBlank()) {
            googleRow.addView(
                TextView(this).apply {
                    text = "사용 중"
                    textSize = 12f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(R.color.profit))
                    setPadding(dp(8f), 0, dp(2f), 0)
                }
            )
            // v1.1.30 — 구글 로그인은 로그아웃할 곳이 없어 한 번 연결하면 되돌릴 수 없었다.
            // 줄을 누르거나 옆의 `로그아웃` 을 누르면 확인 뒤 구글 연결을 끊는다(장부는 그대로)
            val logout = smallButton("로그아웃", filled = false, danger = true) { confirmGoogleSignOut() }
            googleRow.addView(logout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)).apply {
                marginStart = dp(4f)
            })
            googleRow.setOnClickListener { confirmGoogleSignOut() }
        } else {
            val gbtn = smallButton("연결하기", filled = false) { startGoogleSignIn() }
            googleRow.addView(gbtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)).apply {
                marginStart = dp(8f)
            })
        }
        googleCard.addView(googleRow)
        if (!linked && store.googleUid.isNotBlank()) {
            // 자동 합류가 건너뛰기(묶기 해제 직후)·꽉 참으로 안 됐거나, 로그인을 막 마친 뒤 직접 다시 찾을 때
            googleCard.addView(divider().apply { setPadding(0, dp(8f), 0, dp(4f)) })
            googleCard.addView(
                smallButton("같은 구글 계정의 일지 찾기", filled = false) { tryAutoJoinWithGoogle(force = true) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40f)).apply { topMargin = dp(8f) }
            )
        }
        if (!LedgerCloud.canGoogleSignIn) {
            googleCard.addView(
                textView("이 빌드에는 구글 로그인 설정이 없어 6자리 코드로만 묶을 수 있어요.", 11f, R.color.text_tertiary)
                    .apply { setPadding(0, dp(6f), 0, 0) }
            )
        }
        column.addView(googleCard, columnLp(bottom = 10f))

        // ---------- 4) 같아지는 것 / 폰마다 따로
        val infoCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        infoCard.addView(infoRow("같아지는 것", "탄 콜 · 지출 · 달력 · 통계 · 백업"))
        infoCard.addView(divider())
        infoCard.addView(infoRow("폰마다 따로", "운행 중/퇴근 정지 · 떴던 콜 목록 · 어플 스티커 설정"))
        infoCard.addView(divider())
        // v1.1.28 — 5년치(12,000건)를 전부 올리면 무료 서버 한도(429)에 걸려서 오늘 이후만 맞춘다
        infoCard.addView(
            textView(
                "오늘 탄 콜·지출과 앞으로 새로 적는 기록만 실시간으로 맞춰져요 " +
                    "(옛날 기록은 그대로 이 폰에 남고, 폰 바꿀 땐 JSON 백업/복원 쓰시면 됩니다)",
                12f, R.color.text_secondary
            ).apply { setPadding(0, dp(8f), 0, dp(4f)) }
        )
        column.addView(infoCard, columnLp(bottom = 12f))

        // ---------- 5) 단추
        if (!linked) {
            primaryButton("이 폰의 일지 만들기", filled = true) { confirmCreateGroup() }
            primaryButton("6자리 코드로 묶기", filled = false) { showEnterCodeDialog() }
            column.addView(
                textView(
                    "이미 다른 폰에서 일지를 쓰고 있다면 그 폰에서 `폰 한 대 더 묶기` 로 6자리 코드를 만들어 여기에 입력하세요. " +
                        "이 폰에 이미 있던 기록은 지워지지 않고, 오늘 기록부터 일지와 맞춰집니다.",
                    11f, R.color.text_tertiary
                ).apply { setPadding(dp(6f), dp(6f), dp(6f), 0) }
            )
        } else {
            if (LedgerSync.canAddDevice(phoneCount)) {
                primaryButton("폰 한 대 더 묶기 · 6자리 코드", filled = true) { createAndShowPairCode() }
            } else {
                column.addView(
                    textView("폰 3대가 모두 묶여 있어요 · 다른 폰을 빼면 새 폰을 묶을 수 있어요", 12f, R.color.text_secondary)
                        .apply { setPadding(dp(6f), dp(4f), dp(6f), dp(4f)) }
                )
            }
            primaryButton("지금 맞추기", filled = false) {
                runBusy("맞추는 중…") { done ->
                    LedgerSyncManager.requestSync("manual") { ok ->
                        done()
                        refresh()
                        toast(
                            if (ok) "일지와 맞췄어요"
                            else (store.lastError.ifBlank { "인터넷에 연결되면 자동으로 맞춰져요" })
                        )
                    }
                }
            }
            primaryButton("이 폰 묶기 해제", filled = false, danger = true) { confirmLeave() }
        }
        column.addView(
            textView(
                "폰마다 따로 쓰는 것 — `운행 중/퇴근 정지` 스위치, `떴던 콜` 목록, 어플 스티커 설정은 이 폰에만 남고 다른 폰과 섞이지 않아요. " +
                    "구글 계정을 연결해 두면 폰을 바꾸거나 앱을 지웠다 다시 깔아도 같은 계정으로 로그인해 일지를 되찾을 수 있어요.",
                11f, R.color.text_tertiary
            ).apply { setPadding(dp(6f), dp(10f), dp(6f), 0) }
        )
    }

    // ---------------------------------------------------------------- 동작

    private fun startGoogleSignIn() {
        if (!LedgerCloud.canGoogleSignIn) {
            toast("이 빌드에는 구글 로그인 설정이 없어요 · 6자리 코드로 묶어 주세요")
            return
        }
        val opts = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(LedgerCloud.googleWebClientId)
            .requestEmail()
            .build()
        try {
            googleLauncher.launch(GoogleSignIn.getClient(this, opts).signInIntent)
        } catch (e: Exception) {
            toast("구글 로그인을 열지 못했어요 · 6자리 코드로 묶을 수 있어요")
        }
    }

    /**
     * 같은 구글 계정으로 이미 다른 폰에서 일지를 쓰고 있으면 조용히 합류한다 (v1.1.30).
     * 2번 폰이 1번 폰보다 먼저 구글 로그인해 있었거나, 로그인할 때 조회를 횟쳤어도
     * 이 화면에 들어오면 일지를 한 번 더 찾아본다. [force] 는 `묶기 해제` 뒤 건너뛰기를 무시하는 직접 찾기.
     */
    private fun tryAutoJoinWithGoogle(force: Boolean) {
        if (store.isLinked || store.googleUid.isBlank()) return
        if (!LedgerCloud.isAvailable || !LedgerCloud.canGoogleSignIn) return
        if (autoJoining) return
        autoJoining = true
        if (force) toast("같은 구글 계정의 일지를 찾는 중…")
        LedgerSyncManager.autoJoinWithGoogleNow(this, force = force) { outcome, msg ->
            autoJoining = false
            when (outcome) {
                AutoJoinOutcome.JOINED -> {
                    googleAutoJoinNote = ""
                    toast(msg)
                }
                AutoJoinOutcome.FULL -> {
                    googleAutoJoinNote = msg
                    if (force) toast(msg)
                }
                AutoJoinOutcome.ERROR -> {
                    if (force) toast(msg.ifBlank { "일지를 찾지 못했어요 · 잠시 뒤 다시 시도해 주세요" })
                }
                AutoJoinOutcome.SKIPPED -> {
                    if (force) toast(msg)
                }
                AutoJoinOutcome.NONE -> {
                    if (force) toast("같은 구글 계정의 일지를 찾지 못했어요")
                }
            }
            refresh()
        }
    }

    /** 구글 계정 연결 끊기(로그아웃) — 장부·일지 기록은 지우지 않고 구글 연결만 정리한다 (v1.1.30) */
    private fun confirmGoogleSignOut() {
        if (store.googleUid.isBlank()) return
        val account = store.googleEmail.ifBlank { "구글 계정" }
        val linkedNote = if (store.isLinked) {
            "일지와 묶여 있어서, 로그아웃하면 이 폰은 익명 로그인으로 바뀌어 같은 일지와 계속 맞춰져요. " +
                "다른 폰에서 이 폰이 빠지지는 않아요.\n"
        } else {
            ""
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("구글 계정 로그아웃")
            .setMessage(
                "$account 연결을 끊을까요?\n$linkedNote" +
                    "장부와 일지 기록은 지워지지 않아요. 로그아웃한 뒤 다른 구글 계정으로 다시 로그인하거나 구글 없이 쓸 수 있어요."
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("로그아웃") { _, _ ->
                runBusy("구글 계정 연결을 끊는 중…") { done ->
                    LedgerSyncManager.signOutGoogleNow(this) { ok, msg ->
                        done()
                        if (msg.isNotBlank()) toast(msg)
                        refresh()
                        if (!ok) showNotice("로그아웃하지 못했어요", msg)
                    }
                }
            }
            .show()
    }

    private fun confirmCreateGroup() {
        MaterialAlertDialogBuilder(this)
            .setTitle("이 폰의 일지 만들기")
            .setMessage(
                "이 폰이 **메인폰**이 되어 하나의 일지를 시작해요.\n" +
                    "이 폰에 있던 기록은 지워지지 않고 그대로 남아요. 오늘 탄 콜·지출부터 일지에 올라가고, " +
                    "앞으로 새로 적는 기록도 함께 올라가요. 나중에 보조폰에서 `6자리 코드로 묶기` 또는 같은 구글 계정으로 묶을 수 있어요."
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("일지 만들기") { _, _ ->
                runBusy("일지를 만드는 중…") { done ->
                    LedgerSyncManager.createGroupNow(this) { ok, msg ->
                        done()
                        toast(if (ok) "일지를 만들었어요 · 다른 폰에서 6자리 코드로 묶어 보세요" else msg)
                        refresh()
                    }
                }
            }
            .show()
    }

    private fun createAndShowPairCode() {
        runBusy("6자리 코드를 만드는 중…") { done ->
            LedgerSyncManager.createPairCodeNow(this) { ok, code, expiresAt, msg ->
                done()
                if (ok) showPairCodeDialog(code, expiresAt)
                else toast(if (msg.isNotBlank()) msg else "6자리 코드를 만들지 못했어요")
                refresh()
            }
        }
    }

    private fun showPairCodeDialog(code: String, expiresAt: Long) {
        val box = vertical(this).apply { setPadding(dp(20f), dp(8f), dp(20f), 0) }
        val pretty = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
        val codeView = TextView(this).apply {
            text = pretty
            textSize = 38f
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.accent))
            setTextIsSelectable(true)
            setPadding(0, dp(6f), 0, dp(4f))
        }
        val remain = textView("", 13f, R.color.text_secondary).apply { gravity = Gravity.CENTER }
        box.addView(codeView)
        box.addView(remain)
        box.addView(
            textView(
                "다른 폰에서 대리장부 → 설정 → 투폰·쓰리폰 묶기 → `6자리 코드로 묶기` 를 눌러 이 번호를 입력하세요.\n" +
                    "번호는 10분 동안만 쓸 수 있어요.",
                12f, R.color.text_secondary
            ).apply { setPadding(0, dp(10f), 0, 0) }
        )

        lateinit var dialog: AlertDialog
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("폰 한 대 더 묶기")
            .setView(box)
            .setNegativeButton("닫기", null)
            .setPositiveButton("새 코드 만들기", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.dismiss()
                createAndShowPairCode()
            }
        }
        dialog.setOnDismissListener { stopCountdown() }
        dialog.show()

        // 남은 시간 1초마다 갱신
        stopCountdown()
        val tick = object : Runnable {
            override fun run() {
                val left = LedgerSync.pairCodeRemainingLabel(expiresAt, System.currentTimeMillis())
                remain.text = left
                if (expiresAt > System.currentTimeMillis()) main.postDelayed(this, 1000L)
            }
        }
        countdownRunnable = tick
        main.post(tick)
    }

    private fun stopCountdown() {
        countdownRunnable?.let { main.removeCallbacks(it) }
        countdownRunnable = null
    }

    private fun showEnterCodeDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(6))
            hint = "6자리 숫자"
            textSize = 22f
            gravity = Gravity.CENTER
            letterSpacing = 0.2f
            setSingleLine()
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setTextColor(color(R.color.text_primary))
            setHintTextColor(color(R.color.text_tertiary))
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            background = getDrawable(R.drawable.bg_amount_field)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20f), dp(8f), dp(20f), 0)
        }
        box.addView(input, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)))

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("6자리 코드로 묶기")
            .setMessage("메인폰(또는 이미 묶인 폰)에서 `폰 한 대 더 묶기` 를 눌러 받은 6자리 코드를 입력하세요. 이 폰에 있던 기록은 지워지지 않고, 오늘 기록부터 일지와 맞춰집니다.")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("묶기", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val code = LedgerSync.normalizePairCode(input.text.toString())
                if (!LedgerSync.isValidPairCode(code)) {
                    toast("6자리 숫자를 입력해 주세요")
                    return@setOnClickListener
                }
                dialog.dismiss()
                runBusy("일지에 묶는 중…") { done ->
                    LedgerSyncManager.joinWithCodeNow(this, code) { ok, msg ->
                        done()
                        toast(
                            if (ok) "묶였어요 · 다른 폰의 기록을 내려받고 이 폰의 기록도 합쳐 올려요"
                            else msg
                        )
                        refresh()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showDeviceActions(
        device: LedgerSyncStore.DeviceInfo,
        index: Int,
        isThis: Boolean,
        linked: Boolean
    ) {
        if (!linked) {
            if (isThis) toast("아직 묶지 않았어요 · 아래 `이 폰의 일지 만들기` 를 눌러 보세요")
            return
        }
        val title = "${LedgerSync.slotLabel(index)} · ${device.model.ifBlank { "폰" }}"
        val body = buildString {
            append(if (isThis) "이 폰" else "다른 폰")
            append(" · ")
            append(LedgerSync.describeLastSync(device.lastSyncAt, System.currentTimeMillis()))
            if (isThis) append("\n\n이 폰의 묶기를 풀면 이 폰은 혼자 쓰는 장부로 돌아가요. 기록은 그대로 남아 있어요.")
            else append("\n\n이 기기를 일지에서 빼면 그 폰은 더 이상 이 일지와 맞추지 않아요.")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(body)
            .setNegativeButton("닫기", null)
            .setPositiveButton(if (isThis) "이 폰 묶기 해제" else "이 기기 빼기") { _, _ ->
                if (isThis) confirmLeave() else confirmRemoveOther(device, title)
            }
            .show()
    }

    private fun confirmRemoveOther(device: LedgerSyncStore.DeviceInfo, title: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("$title 빼기")
            .setMessage("이 기기를 일지에서 뺄까요? 그 폰은 더 이상 이 일지와 맞추지 않아요. 그 폰에 있던 기록은 지워지지 않습니다.")
            .setNegativeButton("취소", null)
            .setPositiveButton("빼기") { _, _ ->
                runBusy("기기를 빼는 중…") { done ->
                    LedgerSyncManager.removeDeviceNow(this, device.deviceId) { ok, msg ->
                        done()
                        toast(if (ok) "일지에서 뺐어요" else msg)
                        refresh()
                    }
                }
            }
            .show()
    }

    private fun confirmLeave() {
        MaterialAlertDialogBuilder(this)
            .setTitle("이 폰 묶기 해제")
            .setMessage(
                "이 폰을 일지에서 뺄까요?\n이 폰에 있는 기록은 그대로 남고 이 폰만의 장부로 돌아갑니다. " +
                    "다른 폰들의 일지와 기록도 그대로예요."
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("묶기 해제") { _, _ ->
                runBusy("묶기를 푸는 중…") { done ->
                    LedgerSyncManager.leaveGroupNow(this) { ok, msg ->
                        done()
                        if (msg.isNotBlank()) toast(msg) else toast(if (ok) "이 폰의 묶기를 풀었어요" else "묶기를 풀지 못했어요")
                        refresh()
                    }
                }
            }
            .show()
    }

    private fun showNotice(title: String, message: String) {
        if (message.isBlank()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("확인", null)
            .show()
    }

    // ---------------------------------------------------------------- 도우미

    /** 서버 작업 중 단추를 잠그고 아래에 진행 표시를 띄운다 */
    private fun runBusy(label: String, block: (done: () -> Unit) -> Unit) {
        if (busy) return
        busy = true
        toast(label)
        var finished = false
        val done = {
            if (!finished) {
                finished = true
                busy = false
            }
        }
        block(done)
    }

    private fun deviceModel(): String {
        val saved = store.deviceModel
        if (saved.isNotBlank()) return saved
        val made = runCatching { android.os.Build.MODEL.orEmpty().trim() }
            .getOrDefault("").ifBlank { "내 폰" }.take(60)
        store.deviceModel = made
        return made
    }

    private fun columnLp(bottom: Float): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(bottom)
        }

    private fun vertical(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun textView(text: String, size: Float, colorRes: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color(colorRes))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(dp(2f).toFloat(), 1f)
    }

    private fun sectionLabel(title: String) = TextView(this).apply {
        text = title
        textSize = 12f
        letterSpacing = 0.06f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(R.color.text_secondary))
        setPadding(dp(8f), dp(8f), dp(8f), dp(6f))
    }

    private fun infoRow(label: String, body: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(8f), 0, dp(8f))
        addView(TextView(this@LedgerLinkActivity).apply {
            text = label
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_secondary))
        }, LinearLayout.LayoutParams(dp(84f), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(TextView(this@LedgerLinkActivity).apply {
            text = body
            textSize = 12f
            setTextColor(color(R.color.text_primary))
            setLineSpacing(dp(2f).toFloat(), 1f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    /** 사용법 카드의 한 줄 — 번호 배지 + 쉬운 설명 (v1.1.26) */
    private fun guideStep(badge: String, text: String, emphasize: Boolean = false): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(5f), 0, dp(5f))
            addView(TextView(this@LedgerLinkActivity).apply {
                this.text = badge
                textSize = 12f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(if (emphasize) R.color.profit else R.color.text_primary))
                setBackgroundResource(R.drawable.bg_chip_soft)
                setPadding(0, 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { topMargin = dp(1f) })
            addView(TextView(this@LedgerLinkActivity).apply {
                this.text = text
                textSize = 13f
                setTextColor(color(R.color.text_primary))
                setLineSpacing(dp(2f).toFloat(), 1f)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
        }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(color(R.color.divider))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
    }

    /** 둥근 카드 배경(15dp) — 이 폰 카드의 앰버 테두리·빈 카드에 쓴다 */
    private fun roundedCard(context: Context, fillRes: Int, strokeRes: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dp(16f).toFloat()
            setColor(context.color(fillRes))
            setStroke(context.dp(1f), context.color(strokeRes))
        }

    private fun smallButton(text: String, filled: Boolean, danger: Boolean = false, onClick: () -> Unit): MaterialButton =
        MaterialButton(this, null, com.google.android.material.R.attr.materialButtonStyle).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(14f), 0, dp(14f), 0)
            if (filled) {
                setBackgroundColor(color(R.color.accent))
                setTextColor(color(R.color.on_accent))
            } else {
                setBackgroundColor(color(R.color.surface_high))
                setTextColor(if (danger) color(R.color.loss) else color(R.color.text_primary))
            }
            setOnClickListener { onClick() }
        }

    private fun primaryButton(text: String, filled: Boolean, danger: Boolean = false, onClick: () -> Unit) {
        val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonStyle).apply {
            this.text = text
            isAllCaps = false
            textSize = 15f
            setOnClickListener { onClick() }
        }
        if (filled) {
            button.setBackgroundColor(color(R.color.accent))
            button.setTextColor(color(R.color.on_accent))
        } else {
            button.setBackgroundColor(color(R.color.surface_high))
            button.setTextColor(if (danger) color(R.color.loss) else color(R.color.text_primary))
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)).apply {
            topMargin = dp(4f)
            bottomMargin = dp(4f)
        }
        binding.linkColumn.addView(button, lp)
    }
}
