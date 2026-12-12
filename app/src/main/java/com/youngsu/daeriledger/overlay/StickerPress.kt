package com.youngsu.daeriledger.overlay

import kotlin.math.abs

/**
 * 스티커를 누르고 있는 동안의 상태 — **꾹 눌러야 끌 수 있다** (v1.0.48).
 *
 * 사용자: `"대리 아이콘들이 지금은 살짝만 움직여도 따라 움직여 버린다. 앱 스티커처럼 꾹 누르고 있어야
 * 움직일 수 있도록 바꿔 달라"`. 예전에는 손가락이 터치 슬롭(몇 dp)만 넘어도 곧바로 끌기로 바뀌어,
 * 그냥 누르려다 손가락이 조금 흔들리기만 해도 스티커가 따라 움직였다.
 *
 * 흐름:
 * 1. [down] — 손가락이 닿았다. 꾹 누르기 타이머는 부르는 쪽([FloatingIconService])이 건다
 * 2. [arm] — 타이머가 끝나 **꾹 누르기가 확정**됐다. 이때부터 [move] 가 `true` 를 돌려준다
 * 3. [move] — 확정 전에는 아무리 움직여도 `false`. 슬롭을 넘겨 미끄러지면 '미끄러짐'으로 기억한다
 * 4. [release] — 손을 뗄 때 할 일을 정한다 ([Release])
 *
 * 상태만 다루는 순수 클래스라서 단위 테스트로 규칙을 고정할 수 있다. 진동·커짐 표시와 창 이동은
 * 서비스가 한다.
 */
internal class StickerPress(
    /** 손가락이 이만큼(px) 움직이면 '미끄러짐'으로 본다 — `ViewConfiguration.scaledTouchSlop` */
    private val slop: Float = DEFAULT_SLOP
) {

    /** 손을 뗄 때 할 일 */
    enum class Release {
        /** 짧게 탭 — 그 앱을 연다 */
        LAUNCH,

        /** 꾹 누른 뒤 끌었다 — 옮긴 자리를 저장한다 */
        MOVE,

        /** 꾹 눌렀다가 움직이지 않고 뗐다 — 설정을 연다 */
        SETTINGS,

        /** 꾹 누르기 전에 손가락이 미끄러졌다 — 아무 일도 하지 않는다 */
        NOTHING
    }

    /** 꾹 누르기가 확정됐는지 — 이때부터 끌 수 있다 */
    var armed: Boolean = false
        private set

    /** 확정 뒤 실제로 손가락을 따라 움직였는지 — 손을 떼면 자리를 저장한다 */
    var dragging: Boolean = false
        private set

    /** 꾹 누르기 전에 손가락이 슬롭을 넘겨 미끄러졌는지 — 탭으로 치지 않는다 */
    var slipped: Boolean = false
        private set

    /** 손가락이 닿았다 */
    fun down() {
        armed = false
        dragging = false
        slipped = false
    }

    /**
     * 꾹 누르기 확정 — 이제 끌 수 있다.
     * 이미 미끄러진 손가락은 확정하지 않는다 (`true` 를 돌려주지 않는다).
     */
    fun arm(): Boolean {
        if (armed || slipped) return false
        armed = true
        return true
    }

    /**
     * 손가락이 움직였다. **끌어도 되는 상태(꾹 누르기 확정)일 때만** `true`.
     * 확정 전에 슬롭을 넘기면 미끄러짐으로 기억하고, 그 뒤로는 확정되지 않는다.
     */
    fun move(dx: Float, dy: Float): Boolean {
        if (!armed) {
            if (abs(dx) > slop || abs(dy) > slop) slipped = true
            return false
        }
        dragging = true
        return true
    }

    /** 손을 뗐다 — 이번 누르기로 무엇을 할지 */
    fun release(): Release = when {
        dragging -> Release.MOVE
        armed && !slipped -> Release.SETTINGS
        slipped -> Release.NOTHING
        else -> Release.LAUNCH
    }

    /** 손가락이 취소됐다(전화 수신 등) — 아무 일도 하지 않는다 */
    fun cancel() {
        armed = false
        dragging = false
        slipped = false
    }

    companion object {
        /**
         * 꾹 누르기로 인정하는 시간 (ms).
         * 사용자가 `"꾹 누르고 있어야"` 라고 했고, 안드로이드 기본 롱프레스(500ms)보다 살짝 짧게 두어
         * 끌기 시작이 굼뜨지 않게 했다 (요청 350~400ms).
         */
        const val LONG_PRESS_MS = 400L

        /** 꾹 누르기 확정 순간 아이콘이 살짝 커지는 배율 */
        const val ARMED_SCALE = 1.15f

        /** 단위 테스트·기본값 — 안드로이드 기본 터치 슬롭(8dp ≈ 8px)과 비슷하게 */
        const val DEFAULT_SLOP = 16f
    }
}
