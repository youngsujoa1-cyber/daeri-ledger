package com.youngsu.daeriledger.data

import android.content.Context
import com.youngsu.daeriledger.settings.AppSettings

/**
 * **잡은 콜 → 공용 콜밭 자동 집계 (v1.0.53)** — Android 연결부.
 *
 * v1.0.51 에서는 `떴던 콜`(오퍼·미수락 콜)까지 올렸지만, 하루에 뜨는 콜이 너무 많아 서버 한도가
 * 걱정된다는 사용자 요청(`"잡은 콜만 올려줘"`)에 따라 **잡은 콜(배차·운행 완료로 확인된 콜)만** 보탠다.
 * 떴던 콜은 지금처럼 폰 안 `떴던 콜` 목록·배너에만 남고 서버로는 나가지 않는다.
 *
 * 보내는 것: 콜의 **출발지 지명 + 그 지명의 좌표 + 발생 시간대** — 이 세 가지뿐이다.
 * 요금·도착지·경유지·플랫폼·손님/기사 정보·메모는 절대 보내지 않는다.
 * 기기 식별은 [SpotCloud] 가 쓰는 익명 기기 해시(ANDROID_ID 의 SHA-256, 앱을 지우면 바뀜) 하나뿐이다.
 *
 * 보내지 않는 경우:
 *  - 설정에서 `운행 기록 위치 통계`(익명 통계 공유)를 꺼 둔 경우
 *  - 공용 제보 서버 키가 없는 빌드([SpotCloud.isAvailable] 가 false)
 *  - 출발지 지명이 비었거나 쓸 수 없는 값
 *  - 지명의 좌표를 못 찾은 경우([SpotLocator]) — 엉뚱한 좌표를 올리지 않는다
 *  - 같은 지명의 콜을 [SAME_PLACE_WINDOW_MS] 안에 이미 올린 경우 (한자리 도배 방지)
 *
 * [com.youngsu.daeriledger.auto.CallIntake] 가 콜 하나가 **잡은 콜로 새로 확인된 순간**에만 부른다 —
 * 떴던 콜이 나중에 배차·운행 완료로 올라오면 그때 한 번 불린다. 같은 콜을 다시 읽은 경우와
 * 이미 잡은 콜의 상태 변화(배차 → 운행 완료)에는 부르지 않으므로 한 건당 한 번만 올라간다.
 * 네트워크·지오코딩이 실패해도 조용히 지나간다 (콜 기록·장부 저장은 이미 끝났고, 집계는 덤이다).
 */
object CallSpotPing {

    /** 서버에 실어 보내는 출발지 이름 최대 길이 */
    const val NAME_MAX = RideSpotGate.NAME_MAX

    /** 같은 자리에서 다시 잡은 콜을 집계에 다시 보태지 않는 시간 — 2시간 ([CallSpotGate]) */
    const val SAME_PLACE_WINDOW_MS = CallSpotGate.SAME_PLACE_WINDOW_MS

    /** 같은 자리 중복 방지 기록 — 기기 하나 안에서만 쓴다 */
    private val gate = CallSpotGate()

    /** 테스트·진단용 — 지금까지 집계로 보낸 건수 */
    @Volatile var sentCount: Int = 0
        private set

    /**
     * 새로 확인된 `잡은 콜` 1건을 익명 콜밭 집계에 보탠다.
     *
     * 좌표 찾기·전송은 워커 스레드에서 하고 바로 돌아온다 — 접근성 서비스의 화면 읽기를 막지 않는다.
     *
     * @return 집계를 **시작**했으면 true (설정·지명·도배 방지로 건너뛰면 false). 전송 성공 여부는 비동기다.
     */
    fun onCaughtCall(
        context: Context,
        settings: AppSettings,
        fromPlace: String,
        capturedAt: Long,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (!settings.shareRideStats) return false
        if (!SpotCloud.isAvailable) return false
        // 서버로 보낼 때만 **상세 출발지**를 쓴다 (v1.0.54) — 앞 기호·결제 태그(`♥법/`·`카드]`)와 시각 배지만 떼고
        // `정자동 힐튼호텔서울판교` 처럼 건물·상호를 남긴다. 장부 카드는 [PlaceNormalizer.shortArea] 로 짧게 보인다.
        val name = CallSpotName.detailed(fromPlace) ?: return false

        // 같은 자리 중복 방지 — 최근 2시간 안에 같은 출발지를 이미 올렸으면 보내지 않는다.
        //  하루 건수 상한은 두지 않는다 (하루에 뜨는 콜이 30건보다 훨씬 많아서 — 사용자 정정).
        synchronized(this) {
            if (!gate.shouldSend(name, now)) return false
        }

        val app = context.applicationContext
        // 구체적 지점(건물·상호·번지)이면 50m 정밀 핀 + 500m 핫스팟, 동 이름만이면 500m 동네 핫스팟에만 보탠다 (v1.0.51)
        val precise = CallSpotName.isPrecise(name)
        Thread {
            try {
                val place = SpotLocator.resolve(app, name) ?: return@Thread
                SpotCloud.submitCallPing(
                    context = app,
                    fromPlace = name,
                    lat = place.first,
                    lng = place.second,
                    capturedAtMillis = capturedAt,
                    precise = precise
                ) { _, _ -> }
                sentCount += 1
            } catch (_: Exception) {
                // 집계 실패는 콜 기록에 영향을 주지 않는다 — 조용히 지나간다
            }
        }.apply { isDaemon = true }.start()
        return true
    }

    /** 앱을 다시 켜면 중복 방지 기준도 초기화된다 (테스트에서 부른다) */
    fun resetForTest() {
        synchronized(this) {
            gate.reset()
            sentCount = 0
        }
    }
}
