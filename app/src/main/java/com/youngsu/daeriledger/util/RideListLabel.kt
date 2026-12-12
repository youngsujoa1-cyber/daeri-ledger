package com.youngsu.daeriledger.util

import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.Ride

/**
 * **운행 기록 목록 카드의 경로 글자** — 목록에서는 `동` 단위로 짧게, 상세 화면에서는 원문 그대로 (v1.0.38).
 *
 * 실기기 제보: 자동으로 잡은 콜이 `경기 하남시 덕풍동 카/하남덕풍동하남양꼬치 → 서울 강동구 성내동 성내동 404-24`
 * 처럼 길게 찍혀 목록 카드가 두 줄을 넘겼다. 사용자 요청 —
 * `"목록에는 동만 보이게, 안으로 들어가면 전체가 다 보이게"`.
 *
 * - **목록** ([route]) = 출발지·도착지에서 행정동/법정동(`~동`·`~읍`·`~면`·`~리`)만 뽑아 `덕풍동 → 성내동`
 * - **상세** = [Ride.fromPlace]·[Ride.viaPlace]·[Ride.toPlace] 원문을 그대로 쓴다 (`AddRideActivity` 가 그대로 채운다)
 * - 동을 못 찾으면(프로그램 이름만 있거나 도로명만 있는 기록) 원문을 그대로 돌려준다 — 빈 줄을 만들지 않는다
 *
 * 동 이름을 뽑는 규칙은 [PlaceNormalizer] 와 **한 곳**을 쓴다 (v1.0.40) — 목록에 보이는 이름과
 * 중복 판정이 어긋나지 않게.
 */
object RideListLabel {

    /** 목록 카드에 쓰는 경로 — `덕풍동 → 성내동` (경유지가 있으면 가운데에) */
    fun route(ride: Ride): String = routeParts(ride).joinToString(" → ")

    /**
     * 목록 카드에 쓰는 **짧은 지명들** — `[덕풍동, 성내동]` (경유지가 있으면 가운데).
     * 카드 UI 는 이 목록을 한 칸씩 나눠 그려 긴 쪽만 말줄임한다 (v1.0.54 — [com.youngsu.daeriledger.ui.widget.RouteRowLayout]).
     */
    fun routeParts(ride: Ride): List<String> = listOf(ride.fromPlace, ride.viaPlace, ride.toPlace)
        .filter { it.isNotBlank() }
        .map { shortPlace(it) }
        .filter { it.isNotBlank() }

    /**
     * 한 장소를 동 단위로 줄인다. `경기 하남시 덕풍동 카/하남덕풍동하남양꼬치` → `덕풍동`.
     * 동을 못 찾으면 앞 기호·결제 태그만 떼고 받은 글자를 그대로 돌려준다.
     */
    fun shortPlace(place: String): String {
        // 앞 기호·결제 태그(`♥법/`·`카드]`)를 떼고 견준다 — 떼지 않으면 동을 못 찾아 원문이 그대로 남는다 (v1.0.54)
        val text = PlaceNormalizer.stripLeadNoise(place).trim()
        if (text.isEmpty()) return text
        return PlaceNormalizer.dongOf(text).ifEmpty { text }
    }
}
