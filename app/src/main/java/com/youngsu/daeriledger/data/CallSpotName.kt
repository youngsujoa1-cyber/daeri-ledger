package com.youngsu.daeriledger.data

/**
 * 공용 콜밭 서버로 보낼 **출발지 이름과 단계** (v1.0.54) — Android 와 무관한 순수 로직.
 *
 * 실기기 제보 2026-12-03 23:15: 장부·카드에는 `정자동` 처럼 짧게 보이지만, 서버에는 그 짧은 이름만
 * 올라가 `lvl=dong`(500m 동네 핫스팟)에만 쌓였다. 그래서 `정자동 힐튼호텔서울판교` 처럼
 * 건물·상호가 있는 콜도 50m 정밀 핀이 되지 못했다.
 *
 * 이제 서버로 보낼 때만 [PlaceNormalizer.pinpointArea] 로 **앞 기호·태그만 뗀 상세 출발지**를 만들어,
 * 상세 이름이 남아 있으면 `pin`(50m 정밀 핀 + 500m 핫스팟), 정말 `백현동`·`분당동` 처럼
 * 동 이름만 있으면 `dong`(500m 동네 핫스팟)으로 올린다.
 *
 * 장부 목록·카드에 보이는 이름([PlaceNormalizer.shortArea])은 그대로 짧게 둔다 — 표시와 집계는 다르다.
 */
object CallSpotName {

    /** 서버에 실어 보낼 출발지 이름 — 쓸 수 없는 값(빈 글자)이면 null */
    fun detailed(fromPlace: String?): String? =
        RideSpotGate.departureName(PlaceNormalizer.pinpointArea(fromPlace))

    /** 상세 이름에 건물·상호·번지가 있어 50m 정밀 핀으로 쓸 수 있는지 */
    fun isPrecise(name: String): Boolean = CallSpotLevel.isPrecise(name)

    /** 단계 이름 — `pin`(50m 정밀 핀) · `dong`(500m 동네 핫스팟) */
    fun levelOf(name: String): String = if (isPrecise(name)) LEVEL_PIN else LEVEL_DONG

    /** 서버 `address` 칸에 실어 보낼 단계 표식 — `lvl=pin` · `lvl=dong` */
    fun addressOf(name: String): String =
        if (isPrecise(name)) SpotAggregator.LEVEL_PIN else SpotAggregator.LEVEL_DONG

    /** 단계 이름 */
    const val LEVEL_PIN = "pin"
    const val LEVEL_DONG = "dong"
}
