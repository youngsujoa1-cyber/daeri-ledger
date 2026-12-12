package com.youngsu.daeriledger.ui

/**
 * **어플 스티커를 처음 켜는 흐름** — 사용자 화면 순서만 정하는 순수 로직 (v1.1.1).
 *
 * 사용자 피드백: 신규 기사님은 어플 스티커가 기본 **꺼짐**에서 시작하고, 처음 켤 때
 * `스티커 앱 고르기` 를 한 번 띄워 **원하는 콜 앱만 체크**한 뒤 스티커가 켜져야 한다.
 * (그전에는 앱을 고르지 않은 채 켜면 `스티커로 띄울 앱을 먼저 골라 주세요` 안내만 뜨고
 *  켜지지 않아, 다시 설정으로 들어가 한 번 더 눌러야 했다.)
 *
 * - 안내를 아직 안 마쳤으면([Step.OPEN_PICKER]) 앱 고르기 화면을 먼저 연다 — 한 번만
 * - 안내는 마쳤는데 고른 앱이 없으면([Step.NEED_APPS]) 안내 문구와 함께 앱 고르기를 연다
 * - 둘 다 아니면([Step.TURN_ON]) 바로 켠다
 *
 * 안드로이드에 기대지 않는 순수 함수라 `tools/logic-check` 에서 그대로 확인한다.
 */
object StickerSetup {

    /** 처음 켤 때 무엇을 할지 */
    enum class Step { OPEN_PICKER, NEED_APPS, TURN_ON }

    fun step(onboarded: Boolean, stickerCount: Int): Step = when {
        !onboarded -> Step.OPEN_PICKER
        stickerCount <= 0 -> Step.NEED_APPS
        else -> Step.TURN_ON
    }

    /** 앱 고르기 화면에서 켜기 단추를 눌렀을 때 — 고른 앱이 하나라도 있어야 켠다 */
    fun canTurnOn(pickedCount: Int): Boolean = pickedCount > 0

    /** 앱 고르기 화면의 켜기 단추 글자 — `스티커 켜기 · 3개` / 고른 게 없으면 안내 */
    fun confirmLabel(pickedCount: Int): String =
        if (pickedCount > 0) "스티커 켜기 · ${pickedCount}개" else "스티커로 띄울 앱을 골라 주세요"
}
