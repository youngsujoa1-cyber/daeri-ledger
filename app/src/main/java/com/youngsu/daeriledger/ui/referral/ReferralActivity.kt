package com.youngsu.daeriledger.ui.referral

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.data.ReferralAggregator
import com.youngsu.daeriledger.data.ReferralCloud
import com.youngsu.daeriledger.data.ReferralCode
import com.youngsu.daeriledger.data.ReferralEvent
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.ReferralReward
import com.youngsu.daeriledger.data.ReferralStore
import com.youngsu.daeriledger.databinding.ActivityReferralBinding
import com.youngsu.daeriledger.util.color
import com.youngsu.daeriledger.util.dp
import com.youngsu.daeriledger.util.toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * **이달의 추천왕** (v1.1.45) — 무로그인 초대 코드 + 실시간 추천왕 순위표.
 *
 * v1.1.46 — 오픈 기념 1차 이벤트(`2026-12-01 ~ 2027-01-30 23:59 KST`, 키 `2027-01`) 기간을
 * 맨 위 안내 카드와 보상 안내 카드에 명확히 보여 준다.
 *
 * 화면 구성(위에서 아래로)
 *  0. 오픈 기념 1차 이벤트 기간 안내 카드 — `이벤트 기간: ~ 2027-01-30 23:59 (밤 12시) 마감`
 *  1. 내 초대 코드 카드 — 6자리 코드 · 닉네임(변경) · 인정 인원 · 현재 순위 · 공유하기
 *  2. 친구 초대 코드 입력 카드 — 기기당 평생 1회 · 운행 3건이 쌓이면 자동 인정 (설치 링크로 자동 적용된 경우 여기에 표시)
 *  3. 실시간 TOP 10 카드 — 인정 인원 순 (오픈 기념 1차 이벤트 기간 합산) · 동점이면 먼저 달성한 순 · 새로고침 · 5분 캐시
 *  4. 보상 안내 카드 — `보상 안내` + 이벤트 기간 + 보상 표 + 필수 고지 (v1.1.46 — 금액 총합 문구 제거)
 *
 * 서버 호출은 모두 [ReferralManager] 가 워커 스레드에서 하고, 결과만 화면에 다시 그린다.
 */
class ReferralActivity : AppCompatActivity() {

    companion object {
        fun intent(context: Context): Intent = Intent(context, ReferralActivity::class.java)
    }

    private lateinit var binding: ActivityReferralBinding
    private var board: ReferralManager.BoardState? = null
    private var loading = false
    private var busy = false

    /** 친구 코드 입력 칸에 치던 글자 — 순위표가 늦게 와서 화면을 다시 그려도 남게 */
    private var inviteDraft: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReferralBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        binding.backButton.setOnClickListener { finish() }
        board = ReferralManager.cachedBoard(this)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        // 운행 3건을 채워 인정 이벤트를 보낼 차례면 여기서 한 번 보낸다 (pending 아니면 곧바로 끝)
        ReferralManager.maybeQualifyPending(this) { newly ->
            if (isFinishing || isDestroyed) return@maybeQualifyPending
            if (newly) {
                toast("친구 초대가 인정됐어요 · 순위표에 반영할게요")
                loadBoard(force = true)
            }
        }
        // 내 코드 프로필(닉네임)이 서버에 있는지 — 다른 기사님이 내 코드를 넣을 수 있게
        ReferralManager.ensureMyProfile(this) { ok, _ ->
            if (ok && !isFinishing && !isDestroyed) refresh()
        }
        loadBoard(force = false)
    }

    private fun loadBoard(force: Boolean) {
        if (loading) return
        loading = true
        if (board == null) refresh()
        ReferralManager.refreshBoard(this, force) { state ->
            loading = false
            if (isFinishing || isDestroyed) return@refreshBoard
            board = state
            refresh()
        }
    }

    // ---------------------------------------------------------------- 화면 그리기

    private fun refresh() {
        val column = binding.referralColumn
        column.removeAllViews()
        val myCode = ReferralManager.myCode(this)
        val nickname = ReferralManager.myNickname(this)
        val store = ReferralStore(this)
        val available = ReferralCloud.isAvailable
        val rides = runCatching { LedgerRepository(this).counts().first }.getOrDefault(0)
        val state = board
        val myCount = state?.myRank?.qualifiedCount ?: 0
        val myRank = state?.myRank?.rank
        val participants = state?.participantCount ?: 0
        val now = ReferralEvent.now()
        val month = ReferralCode.eventPeriodKey(now)
        val eventActive = ReferralEvent.isActive(now)
        val eventPeriod = month == ReferralEvent.KEY

        // ---------- 0) 서버 설정이 없는 빌드 (FIREBASE_API_KEY 비어 있음) — 깔끔한 안내
        if (!available) {
            column.addView(
                noticeCard("이 빌드에는 순위표 서버 설정이 없어요 · 초대 코드 공유는 되지만 순위 집계는 정식 앱에서 이뤄져요"),
                columnLp(bottom = 10f)
            )
        }

        // ---------- 0-1) 오픈 기념 1차 이벤트 기간 머리말 (v1.1.46) — 2026-12 + 2027-01 을 하나로 집계
        val eventCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_event_banner)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        eventCard.addView(textView("이달의 추천왕 · 오픈 기념 1차 이벤트", 14f, R.color.text_primary, bold = true))
        eventCard.addView(
            textView(ReferralEvent.PERIOD_TEXT, 13f, R.color.accent, bold = true)
                .apply { setPadding(0, dp(4f), 0, 0) }
        )
        if (!eventActive) {
            eventCard.addView(
                noteText("이 이벤트는 마감됐어요 · 다음 이벤트를 기대해 주세요")
            )
        }
        column.addView(eventCard, columnLp(bottom = 10f))

        // ---------- 1) 내 초대 코드 카드
        val codeCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        codeCard.addView(textView("내 초대 코드", 12f, R.color.text_secondary))
        codeCard.addView(
            TextView(this).apply {
                text = myCode
                textSize = 36f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.accent))
                letterSpacing = 0.16f
                gravity = Gravity.CENTER
                setTextIsSelectable(true)
                setPadding(0, dp(6f), 0, dp(6f))
            }
        )
        val nickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nickRow.addView(
            textView("닉네임 · $nickname", 13f, R.color.text_primary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        nickRow.addView(
            smallButton("변경", filled = false) { showNicknameDialog() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
        )
        codeCard.addView(nickRow)

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12f), 0, dp(4f))
        }
        statsRow.addView(statCell(if (eventPeriod) "이벤트 인정" else "이번 달 인정", if (state != null && available) "${myCount}명" else "—"))
        statsRow.addView(statCell("현재 순위", if (myRank != null) "${myRank}위" else "—"))
        statsRow.addView(statCell("참여 기사님", if (state != null && available) "${participants}명" else "—"))
        codeCard.addView(statsRow)

        codeCard.addView(
            primaryButton("공유하기 · 링크로 설치하면 코드가 자동으로 들어가요", filled = true) { shareCode(myCode) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)).apply { topMargin = dp(10f) }
        )
        codeCard.addView(
            noteText(
                "공유 링크를 누르면 Play 스토어에서 설치되고, 첫 실행 때 내 초대 코드가 자동으로 들어가요. " +
                    "당첨 시 수령 인증은 이 화면(내 코드·" +
                    (if (eventPeriod) "이벤트 인정 인원" else "이번 달 인정 인원") +
                    "·현재 순위) 캡처로 해요."
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8f) }
        )
        column.addView(codeCard, columnLp(bottom = 10f))

        // ---------- 2) 친구 초대 코드 입력 카드
        val inviteCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        inviteCard.addView(sectionTitle("친구 초대 코드"))
        when {
            store.hasEntered && store.eventSent -> {
                inviteCard.addView(
                    textView("친구 코드 ${store.enteredCode} · 인정 완료", 15f, R.color.profit, bold = true)
                )
                inviteCard.addView(
                    textView(
                        "${ReferralEvent.shortLabel(store.sentMonth.ifBlank { month })} 추천 인원으로 집계됐어요 · 기기당 1번만 넣을 수 있어요",
                        12f, R.color.text_secondary
                    ).apply { setPadding(0, dp(4f), 0, 0) }
                )
            }
            store.hasEntered -> {
                inviteCard.addView(
                    textView("친구 코드 ${store.enteredCode} · 등록됨", 15f, R.color.text_primary, bold = true)
                )
                val need = ReferralAggregator.MIN_QUALIFIED_RIDES
                inviteCard.addView(
                    textView(
                        "내 운행 기록 ${minOf(rides, need)}/${need}건 — ${need}건이 쌓이면 자동으로 인정돼요 (1회)",
                        12f, R.color.text_secondary
                    ).apply { setPadding(0, dp(4f), 0, 0) }
                )
                inviteCard.addView(noteText("초대 코드는 기기당 평생 1번만 넣을 수 있어요. 운행 기록이 부족해도 코드는 그대로 남아 있다가 3건이 되면 인정돼요."))
            }
            !available -> {
                inviteCard.addView(
                    textView("순위표 서버를 쓸 수 없어 초대 코드를 확인할 수 없어요.", 12f, R.color.text_secondary)
                )
            }
            else -> {
                val input = EditText(this).apply {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    filters = arrayOf(InputFilter.LengthFilter(ReferralCode.LENGTH))
                    hint = "6자리 코드"
                    textSize = 18f
                    gravity = Gravity.CENTER
                    letterSpacing = 0.18f
                    setSingleLine()
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                    setTextColor(color(R.color.text_primary))
                    setHintTextColor(color(R.color.text_tertiary))
                    setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                    background = getDrawable(R.drawable.bg_amount_field)
                    if (inviteDraft.isNotEmpty()) {
                        setText(inviteDraft)
                        setSelection(text.length)
                    }
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            inviteDraft = s?.toString().orEmpty()
                        }
                    })
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(input, LinearLayout.LayoutParams(0, dp(50f), 1f))
                row.addView(
                    smallButton("등록", filled = true) { submitInviteCode(input.text.toString()) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(50f)).apply { marginStart = dp(8f) }
                )
                inviteCard.addView(row)
                inviteCard.addView(
                    noteText("기기당 평생 1번 · 넣은 뒤 내 운행 기록이 3건 이상 쌓이면 자동으로 인정돼요(1회). 본인 코드·이미 넣은 기기는 안 돼요.")
                )
            }
        }
        column.addView(inviteCard, columnLp(bottom = 10f))

        // ---------- 3) 실시간 TOP 10 카드
        val boardCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headRow.addView(
            textView("실시간 TOP 10 · ${ReferralEvent.shortLabel(month)}", 14f, R.color.text_primary, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        headRow.addView(
            smallButton("새로고침", filled = false) {
                if (!ReferralCloud.isAvailable) {
                    toast("이 빌드에는 순위표 서버 설정이 없어요")
                } else {
                    loadBoard(force = true)
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
        )
        boardCard.addView(headRow)

        when {
            !available -> {
                boardCard.addView(
                    textView("이 빌드에는 순위표 서버 설정이 없어 순위를 불러올 수 없어요.", 12f, R.color.text_secondary)
                        .apply { setPadding(0, dp(8f), 0, 0) }
                )
            }
            state == null -> {
                boardCard.addView(
                    textView("순위표를 불러오는 중…", 12f, R.color.text_secondary)
                        .apply { setPadding(0, dp(8f), 0, 0) }
                )
            }
            state.error != null && state.entries.isEmpty() -> {
                boardCard.addView(
                    textView(state.error, 12f, R.color.loss)
                        .apply { setPadding(0, dp(8f), 0, 0) }
                )
            }
            state.entries.isEmpty() -> {
                boardCard.addView(
                    textView("아직 이번 달 참여자가 없어요 · 첫 추천왕이 되어 보세요", 12f, R.color.text_secondary)
                        .apply { setPadding(0, dp(8f), 0, 0) }
                )
            }
            else -> {
                state.entries.forEach { entry ->
                    boardCard.addView(rankRow(entry, myCode), LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2f) })
                }
            }
        }
        if (available && state != null && state.error == null) {
            boardCard.addView(divider().apply { setPadding(0, dp(8f), 0, dp(2f)) })
            if (state.myRank != null && state.myRank.rank > ReferralAggregator.TOP_SIZE) {
                boardCard.addView(
                    textView(
                        "내 순위 · ${state.myRank.rank}위 · ${state.myRank.qualifiedCount}명 (${state.myRank.nickname})",
                        13f, R.color.accent, bold = true
                    ).apply { setPadding(0, dp(6f), 0, 0) }
                )
            } else if (state.myRank == null) {
                boardCard.addView(
                    textView(
                        "내 순위 · 아직 없음 — 친구가 내 코드를 넣고 운행 3건을 기록하면 올라요",
                        12f, R.color.text_secondary
                    ).apply { setPadding(0, dp(6f), 0, 0) }
                )
            }
            if (state.fetchedAt > 0L) {
                boardCard.addView(
                    textView(
                        if (eventPeriod) "최근 갱신 ${clock(state.fetchedAt)} · 5분마다 자동 새로고침 · ${ReferralEvent.PERIOD_TEXT}"
                        else "최근 갱신 ${clock(state.fetchedAt)} · 5분마다 자동 새로고침 · 매달 1일(KST) 새로 시작",
                        11f, R.color.text_tertiary
                    ).apply { setPadding(0, dp(6f), 0, 0) }
                )
            }
        }
        column.addView(boardCard, columnLp(bottom = 10f))

        // ---------- 4) 보상 안내 카드
        val rewardCard = vertical(this).apply {
            background = getDrawable(R.drawable.bg_card_soft)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        // v1.1.46 — 실기기 피드백: 금액 총합 문구(`· 최대 월 49,000원`)를 빼고 `보상 안내`만 깔끔하게
        rewardCard.addView(textView("보상 안내", 14f, R.color.text_primary, bold = true))
        // v1.1.46 — 이벤트 기간을 보상 안내 카드에도 명확히
        rewardCard.addView(
            textView(ReferralEvent.PERIOD_TEXT, 12f, R.color.accent, bold = true)
                .apply { setPadding(0, dp(4f), 0, dp(2f)) }
        )
        ReferralReward.TIERS.forEach { tier ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, dp(6f))
            }
            row.addView(
                TextView(this).apply {
                    text = tier.rankLabel
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(if (tier.rankFrom <= 3) R.color.accent else R.color.text_secondary))
                },
                LinearLayout.LayoutParams(dp(58f), ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            row.addView(
                textView(tier.reward, 13f, R.color.text_primary),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(
                textView("최소 ${tier.minQualified}명", 11f, R.color.text_tertiary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            rewardCard.addView(row)
        }
        rewardCard.addView(divider().apply { setPadding(0, dp(4f), 0, dp(4f)) })
        rewardCard.addView(
            noteText(ReferralReward.NOTICE).apply { setTextColor(color(R.color.text_secondary)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        column.addView(rewardCard, columnLp(bottom = 12f))

        column.addView(
            noteText(
                if (eventPeriod) "순위표는 오픈 기념 1차 이벤트 기간(2026-12-01 ~ 2027-01-30 23:59 KST)에 인정된 친구 수로 매겨요 · " +
                    "서버 기록 시각 기준이라 기기 시계와 상관없어요 · 5분 캐시라 새로고침해야 바로 보여요."
                else "순위표는 이번 달(KST)에 인정된 친구 수로 매겨요 · 서버 기록 시각 기준이라 기기 시계와 상관없어요 · 5분 캐시라 새로고침해야 바로 보여요."
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6f)
                marginEnd = dp(6f)
            }
        )
    }

    /** TOP 10 한 줄 — 순위 · 닉네임 · 코드 · 인정 인원 (내 줄이면 앰버 테두리 + `(나)`) */
    private fun rankRow(entry: ReferralAggregator.RankEntry, myCode: String): LinearLayout {
        val isMe = entry.code == myCode
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            if (isMe) background = roundedCard(R.color.surface_high, R.color.accent)
            addView(
                TextView(this@ReferralActivity).apply {
                    text = "${entry.rank}"
                    textSize = 16f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(if (entry.rank <= 3) R.color.accent else R.color.text_secondary))
                },
                LinearLayout.LayoutParams(dp(26f), ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            val texts = vertical(this@ReferralActivity)
            texts.addView(
                textView(if (isMe) "${entry.nickname} (나)" else entry.nickname, 14f, R.color.text_primary, bold = true)
            )
            texts.addView(textView(entry.code, 11f, R.color.text_tertiary))
            addView(
                texts,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f) }
            )
            addView(
                TextView(this@ReferralActivity).apply {
                    text = "${entry.qualifiedCount}명"
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(color(if (isMe) R.color.accent else R.color.text_primary))
                }
            )
        }
    }

    // ---------------------------------------------------------------- 동작

    private fun shareCode(code: String) {
        // v1.1.46 — 홈 이벤트 배너 `초대하기` 버튼과 같은 공유 로직(ReferralManager.shareInvite)
        if (!ReferralManager.shareInvite(this, code, packageName)) toast("공유할 앱이 없어요")
    }

    private fun submitInviteCode(raw: String) {
        if (busy) return
        busy = true
        ReferralManager.acceptInviteCode(this, raw) { ok, msg ->
            busy = false
            if (isFinishing || isDestroyed) return@acceptInviteCode
            toast(msg)
            if (ok) {
                inviteDraft = ""
                refresh()
                loadBoard(force = true)
            }
        }
    }

    private fun showNicknameDialog() {
        val current = ReferralManager.myNickname(this)
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(ReferralCode.MAX_NICKNAME))
            hint = "닉네임 (최대 12자)"
            setText(current)
            setSelection(text.length)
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
            .setTitle("닉네임 바꾸기")
            .setMessage("순위표에 보여 줄 이름이에요 · 최대 ${ReferralCode.MAX_NICKNAME}자")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                ReferralManager.saveNickname(this, input.text.toString()) { ok, msg ->
                    if (!ok) {
                        toast(msg)
                    } else {
                        dialog.dismiss()
                        if (!isFinishing && !isDestroyed) {
                            toast(msg)
                            refresh()
                            loadBoard(force = true)
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    // ---------------------------------------------------------------- 도우미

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

    private fun sectionTitle(text: String) = textView(text, 14f, R.color.text_primary, bold = true)
        .apply { setPadding(0, 0, 0, dp(4f)) }

    private fun noteText(text: String) = textView(text, 11f, R.color.text_tertiary)
        .apply { setPadding(0, dp(6f), 0, 0) }

    /** 통계 칸 하나 — 위 작은 이름, 아래 큰 값 */
    private fun statCell(label: String, value: String): LinearLayout = vertical(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        addView(textView(label, 11f, R.color.text_secondary))
        addView(textView(value, 19f, R.color.text_primary, bold = true).apply { setPadding(0, dp(2f), 0, 0) })
    }

    private fun noticeCard(text: String): LinearLayout = vertical(this).apply {
        background = getDrawable(R.drawable.bg_card_soft)
        setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        addView(textView(text, 12f, R.color.text_secondary))
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(color(R.color.divider))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
    }

    private fun roundedCard(fillRes: Int, strokeRes: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16f).toFloat()
            setColor(color(fillRes))
            setStroke(dp(1f), color(strokeRes))
        }

    private fun smallButton(text: String, filled: Boolean, onClick: () -> Unit): MaterialButton =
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
                setTextColor(color(R.color.text_primary))
            }
            setOnClickListener { onClick() }
        }

    private fun primaryButton(text: String, filled: Boolean, onClick: () -> Unit): MaterialButton =
        MaterialButton(this, null, com.google.android.material.R.attr.materialButtonStyle).apply {
            this.text = text
            isAllCaps = false
            textSize = 14f
            setOnClickListener { onClick() }
            if (filled) {
                setBackgroundColor(color(R.color.accent))
                setTextColor(color(R.color.on_accent))
            } else {
                setBackgroundColor(color(R.color.surface_high))
                setTextColor(color(R.color.text_primary))
            }
        }

    private fun clock(millis: Long): String =
        SimpleDateFormat("HH:mm", Locale.KOREA).format(Date(millis))
}
