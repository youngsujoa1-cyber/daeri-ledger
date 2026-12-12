package com.youngsu.daeriledger.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.Money
import com.youngsu.daeriledger.util.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 미니 아이콘을 탭했을 때 펼치는 **작은 팝업** — 최근 떴던 콜 몇 건만 보여 준다.
 *
 * 콜 화면 위에 겹치는 창이라 콜 카드를 다 가리지 않게 폭을 264dp 로 좁게 잡고,
 * 아이콘이 붙은 쪽의 반대편으로 펼친다. 아래 `전체 보기` 를 누르면 목록 화면이 열린다.
 *
 * v1.0.35 — 팝업이 **서비스** 에서 뜨는데 서비스에는 테마가 없어서, `?attr/selectableItemBackground`
 * 같은 테마 속성을 쓰는 이 레이아웃을 인플레이트하다 `InflateException` 이 나고 그대로
 * `FloatingIconService` 가 죽었다(탭하니 스티커가 전부 사라지던 증상). 앱 테마로 감싼
 * 컨텍스트로 인플레이트하고, `show()` 가 실패해도 예외를 밖으로 내보내지 않는다.
 */
class MiniCallPopup(
    private val context: Context,
    private val windowManager: WindowManager,
    private val calls: List<SeenCall>,
    /** 제목 아래 한 줄 — `잡은 콜 2 · 떴던 콜 5` 처럼 두 갈래 수를 보여 준다 */
    private val summary: String = "",
    private val onOpenList: () -> Unit,
    private val onCallClick: (SeenCall) -> Unit,
    private val onEnter: (SeenCall) -> Unit = {},
    private val onDismiss: (SeenCall) -> Unit = {},
    private val locked: Boolean = false,
    /** 위치 고정을 뒤집고 바뀐 값을 돌려준다 */
    private val onToggleLock: () -> Boolean = { false },
    /**
     * 줄마다 보여 줄 금액 — 콜 앱에 수수료 차감 후 금액이 찍힌 플랫폼(카카오T 후불·티맵·핸들)은
     * 보여 줄 때만 원금으로 되돌린다 (v1.0.67). 기본값은 지금 설정의 수수료율로 계산한다.
     */
    private val amountOf: (SeenCall) -> Int = { call -> AppSettings.get(context).shownCallAmount(call) }
) {

    var isShowing: Boolean = false
        private set

    private var view: View? = null

    /** 지금 떠 있는 팝업 뷰 — 단위 테스트가 내용을 확인할 때 쓴다 */
    internal val shownView: View? get() = view

    /** 서비스에는 테마가 없다 — 테마 속성을 쓰는 레이아웃은 앱 테마로 감싼 컨텍스트로 인플레이트한다 */
    private val themed: Context = ContextThemeWrapper(context, R.style.Theme_DaeriLedger)
    private val inflater: LayoutInflater = LayoutInflater.from(themed)

    /**
     * 팝업을 띄운다.
     * @return 실제로 떴는지. 레이아웃·창 생성이 실패하면 false 를 돌려주고 서비스는 계속 살아 있다.
     */
    fun show(iconView: View, iconParams: WindowManager.LayoutParams, marginPx: Int): Boolean =
        runCatching { showInternal(iconView, iconParams, marginPx) }.getOrElse {
            dismiss()
            false
        }

    private fun showInternal(iconView: View, iconParams: WindowManager.LayoutParams, marginPx: Int): Boolean {
        val root = inflater.inflate(R.layout.view_mini_popup, null)
        val title = root.findViewById<TextView>(R.id.popupTitle)
        val subtitle = root.findViewById<TextView>(R.id.popupSubtitle)
        val column = root.findViewById<LinearLayout>(R.id.popupRows)
        val empty = root.findViewById<TextView>(R.id.popupEmpty)
        val openAll = root.findViewById<TextView>(R.id.popupOpenAll)

        val pending = calls.count { it.pending }
        title.text = if (pending > 0) "잡은 콜 ${pending}건" else "떴던 콜 ${calls.size}건"
        subtitle.text = when {
            summary.isNotBlank() -> summary
            calls.isEmpty() -> "아직 잡힌 콜이 없어요"
            pending > 0 -> "장부에 넣을지 여기서 정하세요"
            else -> "가장 최근에 떴던 콜"
        }
        empty.visibility = if (calls.isEmpty()) View.VISIBLE else View.GONE

        calls.forEach { call ->
            val row = inflater.inflate(R.layout.item_mini_call, column, false)
            val routePlaces = listOf(call.fromPlace, call.viaPlace, call.toPlace)
                .filter { it.isNotBlank() }
                .ifEmpty { listOf("콜") }
            row.findViewById<com.youngsu.daeriledger.ui.widget.RouteRowLayout>(R.id.miniRouteRow)
                .setRoute(routePlaces)
            row.findViewById<TextView>(R.id.miniMeta).text = buildString {
                append(
                    Instant.ofEpochMilli(call.capturedAt)
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("HH:mm"))
                )
                append(" · ")
                append(call.programLabel.ifBlank { "대리 앱" })
                append(" · ")
                append(call.status.label)
            }
            row.findViewById<TextView>(R.id.miniAmount).text =
                amountOf(call).let { if (it > 0) Money.won(it) else "-" }

            // 잡은 콜은 여기서 바로 정한다 — 등록을 눌러야 장부에 들어간다
            val actions = row.findViewById<View>(R.id.miniActions)
            actions.visibility = if (call.pending) View.VISIBLE else View.GONE
            row.findViewById<View>(R.id.miniEnter).setOnClickListener {
                onEnter(call)
            }
            row.findViewById<View>(R.id.miniDismiss).setOnClickListener {
                onDismiss(call)
            }
            row.setOnClickListener { onCallClick(call) }
            column.addView(row)
        }

        openAll.setOnClickListener { onOpenList() }

        // `위치 고정` — 켜 두면 아이콘을 끌어도 자리가 움직이지 않는다
        val lock = root.findViewById<TextView>(R.id.popupLock)
        var isLocked = locked
        fun renderLock() {
            lock.text = if (isLocked) "위치 고정됨 ✓" else "위치 고정"
            lock.setTextColor(if (isLocked) 0xFFFFD27A.toInt() else 0xFF9AA7B4.toInt())
        }
        renderLock()
        lock.setOnClickListener {
            isLocked = onToggleLock()
            renderLock()
        }

        val width = themed.dp(264f)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val height = root.measuredHeight
        val metrics = themed.resources.displayMetrics
        val (x, y) = EdgeSnap.popupPosition(
            iconX = iconParams.x,
            iconY = iconParams.y,
            iconSize = iconParams.width,
            popupWidth = width,
            popupHeight = height,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            margin = marginPx
        )
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
        runCatching { windowManager.addView(root, params) }.onFailure {
            isShowing = false
            return false
        }
        view = root
        isShowing = true

        // 살짝 커지며 나타난다
        root.alpha = 0f
        root.scaleX = 0.94f
        root.scaleY = 0.94f
        val fromRight = EdgeSnap.isOnRight(iconParams.x, iconParams.width, metrics.widthPixels)
        root.pivotX = if (fromRight) width.toFloat() else 0f
        root.pivotY = 0f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(130).start()
        iconView.contentDescription = "대리장부 미니 아이콘 · 최근 떴던 콜 ${calls.size}건"
        return true
    }

    fun dismiss() {
        val v = view ?: return
        view = null
        isShowing = false
        runCatching { windowManager.removeView(v) }
    }}
