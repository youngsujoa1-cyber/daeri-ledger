package com.youngsu.daeriledger.data

/**
 * Google Play 인앱 리뷰를 물어볼 타이밍인지 정하는 순수 규칙 (v1.0.34).
 *
 * 운행 기록을 3건째 저장했을 때처럼 **장부를 쓸모 있게 쓰기 시작한 순간**에 한 번만 묻는다.
 * 첫 기록부터 묻거나 저장할 때마다 묻지 않는다. 앱이 이미 물어봤으면(`alreadyAsked`)
 * 기기 설정을 지우지 않는 한 다시 묻지 않는다.
 */
object ReviewGate {

    /** 이만큼 기록을 쌓았으면 물어볼 만하다 — 이 정도면 순수익 계산을 한 번은 겪은 셈 */
    const val MILESTONE = 3

    fun shouldAsk(rideCount: Int, alreadyAsked: Boolean): Boolean =
        !alreadyAsked && rideCount >= MILESTONE

    /** 안내 문구에 쓸 기록 수 — 이번 저장까지 끝난 뒤의 총 운행 건수 */
    fun milestoneLabel(rideCount: Int): String = "${rideCount}건"
}
