package com.youngsu.daeriledger.ui.settings

import android.app.Activity
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.dp
import kotlin.math.roundToInt

/**
 * **`크기 · 투명도`** — 어플 스티커를 눈으로 보면서 크기와 투명도를 맞추는 작은 창 (v1.0.35).
 *
 * 사용자가 `"그리고 크기도조절해야하고"` 라고 하고, 최강대리 어플 스티커 화면(투명도·크기 슬라이더 +
 * 뒤로 가면 자동 저장) 사진을 보내 와서 그 방식대로 만들었다.
 *
 * - 위쪽 **미리보기**에 지금 크기·투명도가 그대로 보인다 (실제로 떠 있는 앱 스티커 하나)
 * - **투명도** 25~100% · **크기** 32~68dp 슬라이더
 * - 슬라이더를 움직이는 순간 저장되고 [onChanged] 로 떠 있는 스티커에도 바로 반영된다
 *   → 뒤로 가기만 눌러도 이미 저장돼 있다
 */
class StickerStyleDialog(
    private val activity: Activity,
    private val settings: AppSettings,
    /** 슬라이더가 움직일 때마다 불린다 — `FloatingIconService.resize()` 로 떠 있는 스티커에 반영 */
    private val onChanged: () -> Unit
) {

    private val themed = ContextThemeWrapper(activity, R.style.Theme_DaeriLedger)

    /** @param onClosed 창을 닫았을 때 — 설정 화면의 버튼 글씨(지금 크기·투명도)를 다시 그린다 */
    fun show(onClosed: () -> Unit = {}) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("크기 · 투명도")
            .setView(build())
            .setPositiveButton("확인", null)
            .setOnDismissListener { onClosed() }
            .show()
    }

    /** 창 안의 내용을 만든다 — 단위 테스트에서도 이 함수로 슬라이더를 직접 움직여 본다 */
    fun build(): View {
        val root = LayoutInflater.from(themed).inflate(R.layout.dialog_sticker_style, null)
        val stack = root.findViewById<LinearLayout>(R.id.stylePreviewStack)
        val summary = root.findViewById<TextView>(R.id.styleSummary)
        val alphaValue = root.findViewById<TextView>(R.id.styleAlphaValue)
        val sizeValue = root.findViewById<TextView>(R.id.styleSizeValue)
        val alphaSlider = root.findViewById<Slider>(R.id.styleAlphaSlider)
        val sizeSlider = root.findViewById<Slider>(R.id.styleSizeSlider)

        // 미리보기 — 실제 스티커와 같은 레이아웃을 그대로 쓴다 (보이는 그대로가 떠 있는 그대로)
        // v1.0.36 — 대리장부 Pro 동그라미 스티커를 없애서, 화면에 뜨는 앱 스티커 하나만 보여 준다
        val app = LayoutInflater.from(themed).inflate(R.layout.view_float_app, stack, false)
        runCatching {
            app.findViewById<ImageView>(R.id.appStickerIcon).setImageResource(R.mipmap.ic_launcher)
        }
        stack.addView(app)

        fun render() {
            val sizeDp = settings.floatIconSizeDp
            val alpha = settings.floatIconAlpha
            val stickerPx = themed.dp(sizeDp.toFloat())

            app.layoutParams = LinearLayout.LayoutParams(stickerPx, stickerPx)
            val pad = (stickerPx * 0.16f).toInt()
            app.setPadding(pad, pad, pad, pad)
            app.alpha = alpha

            val sizeText = when {
                sizeDp <= 38 -> "작게 ${sizeDp}dp"
                sizeDp >= 58 -> "크게 ${sizeDp}dp"
                else -> "보통 ${sizeDp}dp"
            }
            val alphaText = "${(alpha * 100).roundToInt()}%"
            sizeValue.text = "${sizeDp}dp"
            alphaValue.text = alphaText
            summary.text = "$sizeText · 투명도 $alphaText"
        }

        // 저장된 값을 슬라이더에 앉힌다 (stepSize 에 안 맞는 옛 값도 반올림해서)
        alphaSlider.value = snap(
            (settings.floatIconAlpha * 100f).roundToInt().toFloat(),
            from = alphaSlider.valueFrom,
            to = alphaSlider.valueTo,
            step = alphaSlider.stepSize
        )
        sizeSlider.value = snap(
            settings.floatIconSizeDp.toFloat(),
            from = sizeSlider.valueFrom,
            to = sizeSlider.valueTo,
            step = sizeSlider.stepSize
        )
        render()

        alphaSlider.addOnChangeListener { _, value, _ ->
            settings.floatIconAlpha = value / 100f
            render()
            onChanged()
        }
        sizeSlider.addOnChangeListener { _, value, _ ->
            settings.floatIconSizeDp = value.roundToInt()
            render()
            onChanged()
        }
        return root
    }

    /** 슬라이더가 받아 주는 값으로 맞춘다 (범위·간격) */
    private fun snap(value: Float, from: Float, to: Float, step: Float): Float {
        val clamped = value.coerceIn(from, to)
        if (step <= 0f) return clamped
        val snapped = from + ((clamped - from) / step).roundToInt() * step
        return snapped.coerceIn(from, to)
    }
}
