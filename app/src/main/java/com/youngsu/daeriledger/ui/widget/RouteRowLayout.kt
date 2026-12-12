package com.youngsu.daeriledger.ui.widget

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.util.RouteTextSplit

/**
 * **`출발지 → 도착지` 한 줄** — 지명마다 칸을 나눠 긴 쪽만 말줄임한다 (v1.0.54).
 *
 * 실기기 제보 2026-12-03 23:15 (`50544`): 오늘 운행 카드가 출발지·도착지를 **하나의 긴 글자**로 합쳐
 * `Ellipsis` 하다 보니, 출발지가 길면(`법/화성월문리산장어전복한우…`) 도착지(`수지성복자이2차`)가
 * 아예 보이지 않았다. 이제 지명은 칸마다 따로 그려
 *  - 두 곳 다 짧으면 예전처럼 나란히 붙어 보이고,
 *  - 한쪽이 길면 그쪽만 말줄임되어 **반대쪽 지명은 끝까지 보인다**.
 *
 * 폭 배분은 [RouteTextSplit] 가 한다 (순수 함수 · 단위 테스트로 규칙을 고정).
 * 글자 크기·색은 XML 속성(`routeTextSize`·`routeTextColor`·`routeArrowColor` …)으로 화면마다 맞춘다.
 */
class RouteRowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr) {

    private val textSizePx: Float
    private val textColorValue: Int
    private val bold: Boolean
    private val arrowColorValue: Int
    private val arrowLabel: String
    private val gapPx: Int

    /** 화면에 그려지는 지명들 — 앞뒤 빈 칸은 뺀다 */
    var route: List<String> = emptyList()
        private set

    private val places = ArrayList<TextView>()
    private val arrows = ArrayList<TextView>()

    init {
        val a = context.obtainStyledAttributes(attrs, R.styleable.RouteRowLayout, defStyleAttr, 0)
        textSizePx = a.getDimension(
            R.styleable.RouteRowLayout_routeTextSize,
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        )
        textColorValue = a.getColor(
            R.styleable.RouteRowLayout_routeTextColor,
            ContextCompat.getColor(context, R.color.text_primary)
        )
        bold = a.getBoolean(R.styleable.RouteRowLayout_routeTextBold, true)
        arrowColorValue = a.getColor(
            R.styleable.RouteRowLayout_routeArrowColor,
            ContextCompat.getColor(context, R.color.text_tertiary)
        )
        arrowLabel = a.getString(R.styleable.RouteRowLayout_routeArrowText) ?: "→"
        gapPx = a.getDimension(
            R.styleable.RouteRowLayout_routeGap,
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4f, resources.displayMetrics)
        ).toInt()
        a.recycle()
    }

    /** 지명 여러 개(`출발·경유·도착`)를 한 줄로 — 빈 칸은 빼고 다시 그린다 */
    fun setRoute(routePlaces: List<String>) {
        val cleaned = routePlaces.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned == route && childCount == expectedChildCount(cleaned.size)) return
        route = cleaned
        rebuild(cleaned)
        // 화면 읽기(TalkBack)는 한 번에 `출발지 → 도착지` 로 들리게 한다 — 조각마다 읽지 않게
        contentDescription = cleaned.joinToString(" → ")
        requestLayout()
        invalidate()
    }

    /** 지명 두 개(`출발 → 도착`) */
    fun setRoute(from: String, to: String) = setRoute(listOf(from, to))

    /** 지명 세 개(`출발 → 경유 → 도착`) */
    fun setRoute(from: String, via: String, to: String) = setRoute(listOf(from, via, to))

    /** 지금 그려진 경로 글자 — `덕풍동 → 성내동` (테스트·진단용) */
    fun routeLabel(): String = route.joinToString(" → ")

    /** 지명 다음에 붙는 화살표 수 — 지명 n개면 n-1개 */
    fun arrowCountFor(placeCount: Int): Int = maxOf(0, placeCount - 1)

    private fun expectedChildCount(placeCount: Int): Int =
        if (placeCount <= 0) 0 else placeCount + arrowCountFor(placeCount)

    private fun rebuild(routePlaces: List<String>) {
        removeAllViews()
        places.clear()
        arrows.clear()
        routePlaces.forEachIndexed { index, place ->
            if (index > 0) addView(newArrow())
            addView(newPlace(place))
        }
    }

    private fun newPlace(text: String): TextView = TextView(context).apply {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
        setTextColor(textColorValue)
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        includeFontPadding = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isSingleLine = true
        // 조각마다 읽지 않는다 — 이 줄 전체의 contentDescription 을 쓴다
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        this.text = text
        places.add(this)
    }

    private fun newArrow(): TextView = TextView(context).apply {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
        setTextColor(arrowColorValue)
        includeFontPadding = true
        maxLines = 1
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        text = arrowLabel
        arrows.add(this)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (childCount == 0) {
            setMeasuredDimension(
                resolveSize(paddingLeft + paddingRight, widthMeasureSpec),
                resolveSize(paddingTop + paddingBottom, heightMeasureSpec)
            )
            return
        }
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val inner = when (widthMode) {
            MeasureSpec.UNSPECIFIED -> Int.MAX_VALUE
            else -> maxOf(0, widthSize - paddingLeft - paddingRight)
        }

        // 1) 지명마다 말줄임 없는 자연 폭, 화살표는 고정 폭
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val natural = IntArray(places.size) { i ->
            places[i].measure(unspecified, unspecified)
            places[i].measuredWidth
        }
        val arrowWidths = IntArray(arrows.size) { i ->
            arrows[i].measure(unspecified, unspecified)
            arrows[i].measuredWidth
        }
        val gaps = gapPx * maxOf(0, childCount - 1)
        val fixed = arrowWidths.sum() + gaps
        val available = if (inner == Int.MAX_VALUE) natural.sum() else maxOf(0, inner - fixed)

        // 2) 폭 나누기 — 짧은 지명은 그대로, 긴 지명만 줄어든다
        val widths = if (widthMode == MeasureSpec.UNSPECIFIED) {
            natural
        } else {
            RouteTextSplit.allocate(natural, available)
        }

        // 3) 나눈 폭으로 다시 그리고, 이 줄의 높이는 가장 높은 조각에 맞춘다
        var rowWidth = paddingLeft + paddingRight + fixed
        var rowHeight = 0
        var placeIndex = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child !is TextView) continue
            if (child in arrows) {
                child.measure(unspecified, unspecified)
                rowWidth += child.measuredWidth
            } else {
                val w = widths.getOrElse(placeIndex) { natural.getOrElse(placeIndex) { 0 } }
                child.measure(
                    MeasureSpec.makeMeasureSpec(maxOf(0, w), MeasureSpec.EXACTLY),
                    unspecified
                )
                rowWidth += child.measuredWidth
                placeIndex++
            }
            rowHeight = maxOf(rowHeight, child.measuredHeight)
        }
        setMeasuredDimension(
            resolveSize(maxOf(rowWidth, paddingLeft + paddingRight), widthMeasureSpec),
            resolveSize(maxOf(rowHeight, 0) + paddingTop + paddingBottom, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var x = paddingLeft
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            if (child !== getChildAt(0)) x += gapPx
            child.layout(x, paddingTop, x + child.measuredWidth, paddingTop + child.measuredHeight)
            x += child.measuredWidth
        }
    }

    /** 이 줄이 지금 그린 지명 조각들 — 테스트에서 폭을 확인한다 */
    fun placeViews(): List<TextView> = places.toList()

    /** 화살표 조각들 — 테스트용 */
    fun arrowViews(): List<TextView> = arrows.toList()
}
