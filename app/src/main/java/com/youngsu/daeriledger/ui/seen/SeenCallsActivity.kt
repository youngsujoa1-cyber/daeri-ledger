package com.youngsu.daeriledger.ui.seen

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.auto.AutoPermissions
import com.youngsu.daeriledger.auto.CallIntake
import com.youngsu.daeriledger.auto.CallNotifier
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.data.SeenCallDistance
import com.youngsu.daeriledger.data.SeenCallStore
import com.youngsu.daeriledger.databinding.ActivitySeenCallsBinding
import com.youngsu.daeriledger.databinding.ItemSeenCallBinding
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.entry.AddRideActivity
import com.youngsu.daeriledger.util.BizTime
import com.youngsu.daeriledger.util.Money
import com.youngsu.daeriledger.util.color
import com.youngsu.daeriledger.util.toast

/**
 * **떴던 콜** 화면 — 두 갈래로 나뉜다.
 *
 * - **잡은 콜**: 배차·운행 중·운행 완료 화면에서 잡힌 콜. 시간순으로 쌓이고,
 *   카드의 `장부 등록` 을 눌러야만 그 콜이 운행 기록이 된다 (등록하면 `등록됨 ✓`).
 *   잡았다가 취소한 콜은 `삭제` 로 넘기면 장부에 섞이지 않는다.
 * - **떴던 콜**: 오퍼·콜 목록에서 스쳐간 콜. 필요하면 여기서도 `장부 등록` 을 누를 수 있다.
 *
 * 설정의 `배차되면 자동 등록` 을 끈 기본 상태에서는 **아무 콜도 저절로 장부에 들어가지 않는다** —
 * 잡은 콜 목록에 안전하게 쌓여 있다가, 실제로 운행한 콜만 사용자가 골라 등록한다.
 */
class SeenCallsActivity : AppCompatActivity() {

    companion object {
        /** 처음 열 때 보여 줄 탭 — `driven`(잡은 콜) / `dropped`(떴던 콜) */
        const val EXTRA_TAB = "tab"

        /** 떴던 콜 탭 (v1.0.50 — 오늘 탭 배너 왼쪽 칸) */
        const val TAB_DROPPED = "dropped"

        /** 잡은 콜 탭 (v1.0.50 — 오늘 탭 배너 오른쪽 칸) */
        const val TAB_DRIVEN = "driven"
    }

    private lateinit var binding: ActivitySeenCallsBinding
    private lateinit var store: SeenCallStore
    private lateinit var settings: AppSettings
    private lateinit var intake: CallIntake
    private val adapter = SeenCallsAdapter(
        onEnter = { call -> addToRide(call) },
        onDelete = { call -> deleteCall(call) },
        // 카드 금액은 설정 수수료율로 역산한 원금 — 저장값은 건드리지 않는다 (v1.0.67)
        amountOf = { call -> settings.shownCallAmount(call) }
    )

    private var kind: SeenCallStore.Kind = SeenCallStore.Kind.DRIVEN
    private var calls: List<SeenCall> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySeenCallsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        store = SeenCallStore(this)
        settings = AppSettings.get(this)
        intake = CallIntake(this)

        binding.seenRecycler.layoutManager = LinearLayoutManager(this)
        binding.seenRecycler.adapter = adapter
        binding.backButton.setOnClickListener { finish() }
        binding.clearButton.setOnClickListener { confirmClear() }
        binding.emptyAccessButton.setOnClickListener { openAccessibilitySettings() }

        binding.kindTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                kind = if (tab.position == 1) SeenCallStore.Kind.DROPPED else SeenCallStore.Kind.DRIVEN
                load()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.kindTabs.getTabAt(if (intent.getStringExtra(EXTRA_TAB) == TAB_DROPPED) 1 else 0)?.select()

        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = load()
        })
        binding.filterChips.setOnCheckedStateChangeListener { _, _ -> load() }
        binding.filterChips.check(R.id.chipToday)
        load()
    }

    override fun onResume() {
        super.onResume()
        // 목록을 봤으니 미니 아이콘 배지를 0으로 — 못 본 콜만 숫자로 남는다
        settings.seenCallsSeenAt = System.currentTimeMillis()
        load()
    }

    /** 지금 고른 기간의 시작 시각 */
    private fun sinceMs(): Long {
        val now = System.currentTimeMillis()
        return when (binding.filterChips.checkedChipId) {
            R.id.chipAll -> 0L
            R.id.chipThreeDays -> now - 3L * 24 * 60 * 60 * 1000
            else -> BizTime.businessDayRange(
                BizTime.businessDayOf(now, settings.cutoffHour),
                settings.cutoffHour
            ).first
        }
    }

    private fun load() {
        val query = binding.searchInput.text?.toString().orEmpty()
        calls = store.search(query, sinceMs(), kind)
        adapter.submit(calls)
        // v1.1.19 — 거리를 아직 계산하지 않은 줄(예전 기록·위치를 늦게 켠 콜)은 워커에서 채워 다시 그린다.
        //  화면은 저장된 [SeenCall.distanceM] 만 읽으므로 스크롤 중 지오코딩이 끼어들지 않는다.
        fillDistances(query)

        // 탭 이름에 건수를 붙여 한눈에 — 잡은 콜은 `장부에 아직 안 넣은` 수를 함께 보여 준다
        val drivenCount = store.search(query, sinceMs(), SeenCallStore.Kind.DRIVEN).size
        val droppedCount = store.search(query, sinceMs(), SeenCallStore.Kind.DROPPED).size
        binding.kindTabs.getTabAt(0)?.text = if (drivenCount > 0) "잡은 콜 $drivenCount" else "잡은 콜"
        binding.kindTabs.getTabAt(1)?.text = if (droppedCount > 0) "떴던 콜 $droppedCount" else "떴던 콜"

        val notEntered = calls.count { !it.autoEntered }
        val entered = calls.count { it.autoEntered }
        binding.summaryText.text = buildString {
            if (kind == SeenCallStore.Kind.DRIVEN) {
                append(if (notEntered > 0) "장부에 넣을 콜 ${notEntered}건" else "잡은 콜 ${calls.size}건")
                if (entered > 0) append(" · 등록 완료 ${entered}건")
            } else {
                append("스쳐간 콜 ${calls.size}건")
            }
            if (query.isNotBlank()) append(" · ‘$query’")
        }

        val empty = calls.isEmpty()
        binding.emptyBox.visibility = if (empty) View.VISIBLE else View.GONE
        binding.seenRecycler.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty) {
            val hasAny = store.count() > 0
            when {
                kind == SeenCallStore.Kind.DRIVEN && !hasAny -> {
                    binding.emptyTitle.text = "아직 잡은 콜이 없어요"
                    binding.emptyMessage.text = "배차·운행 화면을 읽으면 여기에 쌓여요.\n등록은 직접 누를 때만 됩니다."
                }
                kind == SeenCallStore.Kind.DRIVEN -> {
                    binding.emptyTitle.text = "이 기간에 잡은 콜이 없어요"
                    binding.emptyMessage.text = "위에서 ‘전체’를 눌러 보세요."
                }
                else -> {
                    binding.emptyTitle.text = "스쳐간 콜이 없어요"
                    binding.emptyMessage.text = "오퍼·콜 목록 화면에 뜬 콜이 여기에 쌓여요."
                }
            }
            // 이미 접근성이 켜져 있으면 `[접근성 서비스 켜기]` 단추는 숨긴다 — 누를 것이 없는 단추는 헷갈리기만 한다
            val accessOn = AutoPermissions.isAccessibilityOn(this)
            binding.emptyAccessButton.visibility = if (accessOn) View.GONE else View.VISIBLE
            if (accessOn) {
                binding.emptyMessage.text = if (settings.callCaptureEnabled) {
                    "접근성 켜짐 · 콜 앱을 열면 바로 읽어요"
                } else {
                    "접근성은 켜졌는데 화면 읽기가 꺼져 있어요 · 설정에서 켜면 바로 읽어요"
                }
            }
        }
        binding.subTitleText.text = when {
            !settings.callCaptureEnabled -> "화면 읽기가 꺼져 있어요 · 설정에서 켜기"
            settings.autoEntryEnabled -> "자동 등록 켜짐 · 배차되면 바로 장부에 넣어요"
            else -> "확인 후 등록 · 장부 등록을 눌러야 기록돼요"
        }
    }

    /**
     * 목록의 거리 칸을 채운다 (v1.1.19) — 워커에서 계산해 DB 에 캐시하고, 채워진 줄만 다시 그린다.
     * 화면이 닫혔거나 그 사이 목록이 바뀌었으면 아무것도 하지 않는다.
     */
    private fun fillDistances(query: String) {
        val snapshot = calls
        if (snapshot.none { it.needsDistance }) return
        SeenCallDistance.fillAsync(applicationContext, snapshot) { filled ->
            if (isFinishing || isDestroyed) return@fillAsync
            // 그 사이 검색어가 바뀌었으면 지금 조건으로 다시 읽어 맞춘다 (다음 load 가 캐시를 읽는다)
            if (binding.searchInput.text?.toString().orEmpty() != query) {
                load()
                return@fillAsync
            }
            calls = filled
            adapter.submit(filled)
        }
    }

    /** `장부 등록` — 사용자가 눌렀을 때만 운행 기록이 된다 */
    private fun addToRide(call: SeenCall) {
        // 화면에서 금액을 못 읽은 콜(0원)은 그 자리에서 금액을 적어 바로 넣는다 (v1.0.45)
        if (call.amount <= 0) {
            askAmountThenAdd(call)
            return
        }
        enterRide(call)
    }

    /**
     * **금액 0원 콜의 `장부 등록`** (v1.0.45).
     *
     * 콜 앱 화면에 요금이 안 떠 있으면 지금까지는 `금액이 없어 기록으로 넣지 못했어요` 로 막혔다.
     * 사용자가 받은 금액을 숫자 키패드로 적으면, 그 금액으로 콜을 고치고([SeenCallStore.updateStatus])
     * 그대로 운행 기록을 만든다.
     */
    private fun askAmountThenAdd(call: SeenCall) {
        val density = resources.displayMetrics.density
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            hint = "예: 30000"
            textSize = 20f
        }
        val box = FrameLayout(this).apply {
            val side = (24 * density).toInt()
            setPadding(side, (12 * density).toInt(), side, 0)
            addView(
                input,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("받은 금액을 적어 주세요")
            .setMessage("콜 화면에서 금액을 읽지 못했어요.\n적은 금액으로 장부에 바로 넣어요.")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("장부 등록", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val amount = Money.parseAmount(input.text.toString())
                if (amount <= 0) {
                    input.error = "금액을 숫자로 적어 주세요"
                    return@setOnClickListener
                }
                dialog.dismiss()
                if (call.id > 0L) store.updateStatus(call.id, call.status, amount)
                enterRide(call.copy(amount = amount))
            }
            input.requestFocus()
        }
        dialog.show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        input.requestFocus()
    }

    /** 실제로 운행 기록을 만드는 곳 — 금액이 있을 때만 */
    private fun enterRide(call: SeenCall) {
        val ride = intake.addToRide(call)
        if (ride == null) {
            toast("금액이 없어 기록으로 넣지 못했어요")
            return
        }
        CallNotifier.cancelPending(this, call.id)
        load()
        Snackbar.make(
            binding.root,
            "장부에 넣었어요 · 순수익 ${Money.won(ride.net)}",
            Snackbar.LENGTH_LONG
        ).setAction("수정") {
            startActivity(
                Intent(this, AddRideActivity::class.java)
                    .putExtra(AddRideActivity.EXTRA_RIDE_ID, ride.id)
            )
        }.setBackgroundTint(color(R.color.surface_high))
            .setTextColor(color(R.color.text_primary))
            .setActionTextColor(color(R.color.accent))
            .show()
    }

    /** `삭제` — 잡았다가 취소한 콜은 목록에서 넘긴다 (장부에는 들어가지 않는다) */
    private fun deleteCall(call: SeenCall) {
        store.delete(call.id)
        CallNotifier.cancelPending(this, call.id)
        load()
        toast("목록에서 지웠어요 — 장부에는 들어가지 않았어요")
    }

    private fun confirmClear() {
        if (store.count() == 0) {
            toast("비울 콜이 없어요")
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("떴던 콜 전체 비우기")
            .setMessage("모아 둔 콜 목록만 지워요. 이미 장부에 넣은 기록은 그대로 남습니다.")
            .setNegativeButton("취소", null)
            .setPositiveButton("비우기") { _, _ ->
                store.clear()
                load()
                toast("떴던 콜 목록을 비웠어요")
            }
            .show()
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { toast("설정 → 접근성에서 직접 켜 주세요") }
    }
}

/**
 * 카드 어댑터 — 카드마다 `장부 등록`(등록하면 `등록됨 ✓`)과 `삭제`.
 */
class SeenCallsAdapter(
    private val onEnter: (SeenCall) -> Unit,
    private val onDelete: (SeenCall) -> Unit,
    /**
     * 카드에 보여 줄 금액 — 콜 앱에 수수료 차감 후 금액이 찍힌 플랫폼(카카오T 후불·티맵·핸들)은
     * 보여 줄 때만 원금으로 되돌린다 (v1.0.67, [com.youngsu.daeriledger.data.CallAmounts]).
     * 저장값은 화면 그대로라 `장부 등록` 때 한 번만 역산된다. 기본값은 화면 금액 그대로(테스트·미리보기).
     */
    private val amountOf: (SeenCall) -> Int = { it.amount }
) : RecyclerView.Adapter<SeenCallsAdapter.Holder>() {

    private var items: List<SeenCall> = emptyList()

    fun submit(list: List<SeenCall>) {
        items = list
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemSeenCallBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val call = items[position]
        holder.bind(call, amountOf(call), onEnter, onDelete)
    }

    class Holder(private val b: ItemSeenCallBinding) : RecyclerView.ViewHolder(b.root) {

        /** 카드에 보여 줄 경로 — 콜 앱 표기 기호·번지를 떼고 지역만 짧게 (v1.0.45) — 지명마다 한 칸씩 (v1.0.54) */
        private fun shortRoute(call: SeenCall): List<String> {
            val raw = listOf(call.fromPlace, call.viaPlace, call.toPlace).filter { it.isNotBlank() }
            if (raw.isEmpty()) return listOf("구간을 읽지 못했어요")
            val short = raw.map { place -> PlaceNormalizer.shortArea(place).ifBlank { place } }
            // 짧게 줄였더니 같은 이름만 남으면(같은 동네 안 다른 곳) 원문을 그대로 보여 준다
            if (short.distinct().size == 1 && raw.size > 1) return raw
            return short
        }

        fun bind(
            call: SeenCall,
            shownAmount: Int,
            onEnter: (SeenCall) -> Unit,
            onDelete: (SeenCall) -> Unit
        ) {
            val context = b.root.context
            b.timeText.text = BizTime.clockLabel(call.capturedAt)
            b.statusBadge.text = call.status.label
            b.statusBadge.setTextColor(
                when (call.status) {
                    CallStatus.COMPLETED -> context.color(R.color.profit)
                    CallStatus.ASSIGNED -> context.color(R.color.chart_bar)
                    else -> context.color(R.color.text_secondary)
                }
            )
            b.routeRow.setRoute(shortRoute(call))
            // v1.1.1 — 법인 후불 `0원` 콜도 금액 간이 비지 않게 `0원` 으로 보여 준다 (사용자 제보: `여주가남읍 → 반포동`)
            b.amountText.text = Money.won(shownAmount.coerceAtLeast(0))
            val program = call.programLabel.ifBlank { "대리 앱" }
            b.programText.text = "$program · 대리"
            // v1.1.19 — 콜이 떴던 순간 내 위치에서 출발지까지 거리 (`· 450m`). 모르면 칸을 숨긴다
            val distance = SeenCallDistance.inlineLabel(call.distanceM)
            b.distanceText.text = distance
            b.distanceText.visibility = if (distance.isEmpty()) View.GONE else View.VISIBLE
            b.autoBadge.visibility = if (call.autoEntered) View.VISIBLE else View.GONE

            if (call.autoEntered) {
                // 이미 장부에 들어간 콜 — 같은 콜이 두 번 들어가지 않게 `등록됨 ✓`
                b.enterButton.text = "등록됨 ✓"
                b.enterButton.setTextColor(context.color(R.color.profit))
                b.enterButton.setBackgroundResource(R.drawable.bg_badge_profit)
                b.enterButton.isClickable = false
                b.enterButton.alpha = 1f
            } else {
                b.enterButton.text = "장부 등록"
                b.enterButton.setTextColor(context.color(R.color.accent))
                b.enterButton.setBackgroundResource(R.drawable.bg_pill_accent)
                b.enterButton.isClickable = true
                b.enterButton.alpha = 1f
            }
            b.enterButton.setOnClickListener { if (!call.autoEntered) onEnter(call) }
            b.deleteButton.setOnClickListener { onDelete(call) }
        }
    }
}
