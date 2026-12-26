package com.youngsu.daeriledger.data

/**
 * 접근성 서비스가 콜 앱 화면에서 읽어 낸 **떴던 콜** 한 건.
 *
 * - `status` = 화면에서 읽은 콜의 상태(떴던 콜 / 배차 / 운행 완료)
 * - `amount` = 예상요금(원). 화면에 요금이 없으면 0
 * - `autoEntered` = 이 콜을 오늘 운행 기록에 자동으로 넣었는지, 넣었다면 그 기록 id
 */
data class SeenCall(
    val id: Long = 0L,
    /** 포착한 시각(밀리초) */
    val capturedAt: Long,
    /** 어느 프로그램에서 떴는지 — 대리장부 플랫폼 id (kakao, tmap, roji, colmaner, …) */
    val programId: String,
    /** 화면에 보이던 앱 이름 (예: `카카오T 대리`) */
    val programLabel: String = "",
    val fromPlace: String = "",
    val viaPlace: String = "",
    val toPlace: String = "",
    val amount: Int = 0,
    /**
     * 화면에서 읽은 결제 수단 — [CallScreenParser.detectPayment] 결과 (v1.0.55).
     * 장부에 등록할 때 운행 기록의 결제 칸이 된다 (`후불`·`현금`).
     */
    val payment: PaymentType = PaymentType.CASH,
    /**
     * 화면 원문에 **경유 콜 표시(`경)`)** 가 있었는지 (v1.0.70).
     *
     * 원문 일부([rawSnippet])는 300자에서 잘려 화면 아래쪽의 `경)` 배지가 사라질 수 있어,
     * 파서가 잘리기 전 원문으로 먼저 판정해 둔 값을 같이 남긴다.
     * 같은 경유콜이 화면마다 다른 구간으로 읽힐 때 한 줄로 묶는 단서가 된다.
     */
    val hasViaBadge: Boolean = false,
    val status: CallStatus = CallStatus.DROPPED,
    /** 읽어 낸 앱의 패키지 이름 */
    val packageName: String = "",
    val autoEntered: Boolean = false,
    /** 자동 입력으로 만든 운행 기록 id (0 = 없음) */
    val rideId: Long = 0L,
    /** 사용자가 `취소됨 · 무시` 를 눌러 장부에서 뺀 콜 — 목록에 남지만 대기로 세지 않는다 */
    val dismissed: Boolean = false,
    /** 화면에서 읽은 글자 일부 — 나중에 파서를 고칠 때 참고용 */
    val rawSnippet: String = "",
    /** 배차로 확인된 시각 (v1.1.1) — 운행 시간 자동 계산의 시작점. 0 이면 모름 */
    val assignedAt: Long = 0L,
    /** 운행 완료로 확인된 시각 (v1.1.1) — 운행 시간 자동 계산의 끝점. 0 이면 모름 */
    val completedAt: Long = 0L,
    /** 배차 시점의 마지막 알려진 위치 (v1.1.1) — 장부 기록의 출발지 GPS 가 된다. 모르면 null */
    val fromLat: Double? = null,
    val fromLng: Double? = null,
    /** 완료 시점의 마지막 알려진 위치 — 도착지 GPS. 모르면 null */
    val toLat: Double? = null,
    val toLng: Double? = null,
    /**
     * **콜이 떴던 순간 내가 있던 자리** ([com.youngsu.daeriledger.location.LastKnownGps], v1.1.19).
     *
     * 사용자 요청(2026-12-15): `"내가 있는 데서 몇 킬로에 떴는지, 몇백 미터에 떴는지"` —
     * `떴던 콜` 카드와 미니 팝업에 `450m`·`1.8km` 로 보여 줄 거리의 기준점이다.
     * 배차·완료 때 남기는 [fromLat]·[toLat] 와 달리 **콜을 읽은 그 순간**의 위치라,
     * 오더 목록을 넘기며 스쳐 간 콜도 "그때 내가 얼마나 떨어져 있었는지"를 남긴다.
     * 위치 권한이 없거나 fix 가 없으면 null (거리 칸만 비고 기록은 그대로).
     */
    val atLat: Double? = null,
    val atLng: Double? = null,
    /**
     * [atLat]·[atLng] 에서 **출발지까지 거리(미터)** — 한 번 계산해 캐시한다 (v1.1.19).
     *
     * null = 아직 계산 안 함(예전 기록·위치 없음), 0 = 계산했지만 출발지를 못 찾음(다시 묻지 않는다),
     * 1 이상 = 화면에 보여 줄 거리. 계산은 워커 스레드에서만 하고
     * ([com.youngsu.daeriledger.data.SeenCallDistance]) 화면은 저장값만 읽는다.
     */
    val distanceM: Int? = null,
    /**
     * **콜 고유 번호 토큰** — 같은 콜을 시간 창과 무관하게 가리키는 열쇠 (v1.1.44).
     *
     * 로지 `발주사 이용개시번호`(`logi:launch:…`)·`오더번호`(`logi:order:…`), 콜마너 `운행번호`(`cm:ride:…`)
     * ·`카카오 ID`(`cm:kakao:…`). 여러 토큰은 [CallExternalKey.SEPARATOR] 로 잇는다. 모르면 빈 글자다.
     */
    val externalKey: String = ""
) {
    /**
     * 잡은 콜인데 아직 장부에 넣지 않은 상태 — **확인 후 등록** 모드에서 목록 위쪽에 뜬다.
     * 잡았다가 취소하는 콜이 장부에 섞이지 않도록, 사용자가 `장부 등록` 을 눌러야만 기록이 된다.
     */
    val pending: Boolean
        get() = status.isDriven && !autoEntered && !dismissed

    val routeLabel: String
        get() = listOf(fromPlace, viaPlace, toPlace)
            .filter { it.isNotBlank() }
            .joinToString(" → ")

    /** 이 콜의 거리를 아직 계산해야 하는지 — 내 위치는 있고 거리는 없는 새 기록 (v1.1.19) */
    val needsDistance: Boolean
        get() = distanceM == null && atLat != null && atLng != null
}

/** 콜 화면에서 읽은 콜의 상태 */
enum class CallStatus(val id: String, val label: String) {
    /** 그냥 떴다가 지나간 콜 (배차 전) */
    DROPPED("dropped", "떴던 콜"),

    /** 내가 잡아 배차된 콜 */
    ASSIGNED("assigned", "배차"),

    /** 운행을 마친 콜 */
    COMPLETED("completed", "운행 완료"),

    /** 화면에 상태 표시가 없음 */
    UNKNOWN("unknown", "확인 중");

    /** 배차·운행 완료처럼 `자동 입력` 대상이 되는 상태인지 */
    val isDriven: Boolean get() = this == ASSIGNED || this == COMPLETED

    /**
     * 같은 콜이 화면 갱신으로 다시 잡혔을 때 상태를 앞으로만 옮긴다.
     * 떴던 콜 → 배차 → 운행 완료 순서이고, 뒤로는 되돌리지 않는다.
     */
    fun upgrade(other: CallStatus): CallStatus = if (other.rank > rank) other else this

    val rank: Int
        get() = when (this) {
            DROPPED -> 0
            UNKNOWN -> 1
            ASSIGNED -> 2
            COMPLETED -> 3
        }

    companion object {
        fun from(id: String?): CallStatus = entries.firstOrNull { it.id == id } ?: UNKNOWN
    }
}
