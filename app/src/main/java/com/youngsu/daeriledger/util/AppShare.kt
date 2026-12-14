package com.youngsu.daeriledger.util

/**
 * 앱 공유하기 문구 — 설정의 `앱 공유하기` 가 Android 공유 시트로 내보낸다 (v1.0.51).
 *
 * 사용자: `\"앱 공유하기 메뉴를 넣고 Play 스토어 링크가 들어간 홍보 문구를 공유 시트로 보내 달라\"`.
 * 링크는 `https://play.google.com/store/apps/details?id=<패키지>` 그대로 쓴다.
 */
object AppShare {

    /** 같은 앱을 가리키는 기본 패키지 — 정식 출시판 */
    const val PACKAGE = "com.youngsu.daeriledger"

    /** Play 스토어 주소 — 공유 문구에 들어가는 링크 */
    fun playStoreUrl(packageName: String = PACKAGE): String =
        "https://${playStoreShortUrl(packageName)}"

    /**
     * `https://` 를 뺀 짧은 꼴 — **리포트 카드 그림** 꼬리말에 쓴다 (v1.1.9).
     *
     * 그림은 눌러도 열리지 않으니 스킴을 빼 한 줄에 들어가게 하고, 눈으로 읽어도 같은 곳을 가리킨다.
     */
    fun playStoreShortUrl(packageName: String = PACKAGE): String =
        "play.google.com/store/apps/details?id=$packageName"

    /**
     * 공유 시트에 넣는 홍보 문구.
     *
     * 대리운전 기사에게 보내는 짧은 소개 + Play 스토어 링크. 문구가 길면 공유 시트 미리보기에서 잘리므로
     * 세 줄 안쪽으로 둔다.
     */
    fun message(packageName: String = PACKAGE): String = buildString {
        appendLine("대리운전 수입 장부 '대리장부'")
        appendLine("콜 잡으면 콜카드가 떠서 출발지·도착지·요금이 장부에 바로 들어가요.")
        appendLine("수수료·팁·보험&세금까지 자동 계산, 콜밭 지도도 함께 봅니다.")
        append(playStoreUrl(packageName))
    }
}
