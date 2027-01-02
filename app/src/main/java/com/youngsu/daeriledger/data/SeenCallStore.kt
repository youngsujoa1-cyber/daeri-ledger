package com.youngsu.daeriledger.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase

/**
 * 떴던 콜(seen_calls) 저장소 — 접근성 서비스가 읽은 콜을 시간순으로 모으고,
 * 같은 콜이 몇 초 간격으로 다시 잡힐 때 중복으로 쌓이지 않게 한다.
 *
 * 중복 판정의 기준은 [DEDUPE_WINDOW_MS] 안에서 **프로그램 + 출발 + 도착 + 금액**이 같은지다.
 * 같은 콜이 떴던 콜 → 배차 → 운행 완료로 상태만 바뀌면 새 줄을 만들지 않고 그 줄의 상태만 올린다.
 *
 * v1.0.37 — **분할 앱(콜마너분할·SMART DUAL 등)이 같은 콜을 한 번 더 읽어도** 30분 안의 같은 구간·같은 금액이면
 * 프로그램이 달라도 한 건으로 본다 (사용자: `"내가콜마너가두개잖아 이건 누가봐도 중복이잖아"`).
 */
class SeenCallStore(context: Context) {

    companion object {
        /** 같은 콜로 볼 시간 창 — 60초 안에 같은 프로그램·구간·금액이면 한 건으로 본다 */
        const val DEDUPE_WINDOW_MS = 60_000L

        /**
         * **같은 구간이 다시 잡혔을 때** 한 건으로 올리는 시간 창 (30분, v1.0.36).
         *
         * 오더 목록에서 요금이 없거나(`0원`) `40ⓚ`·`3.0` 으로만 읽힌 콜을 사용자가 실제로 잡으면
         * 배차 화면에 요금이 제대로 나온다. 그때 금액이 달라도 새 줄을 만들지 않고 그 줄을
         * `배차`로 올리고 요금을 채운다 — 같은 콜이 `잡은 콜`과 `떴던 콜`에 두 번 생기지 않게.
         */
        const val SAME_ROUTE_WINDOW_MS = 30 * 60_000L

        /**
         * **주소 상세도만 다른 같은 콜**을 한 줄로 묶는 시간 창 (2시간, v1.0.64 — v1.0.40 은 3분).
         *
         * 콜 앱 화면(목록 ↔ 상세)에 따라 같은 콜의 도착지가 `신현동` / `경기 광주시 신현동 504-13` 처럼
         * 다르게 읽혀 두 줄이 생기던 문제(실기기 2026-12-02 01:13)를 막는다.
         *
         * **v1.0.64** — 실기기 캡처 `51330`: 같은 `정자동 → 대장동 31,000원` 이 22:35 에 잡힌 뒤
         * 22:39 에 한 번 더(출발지를 `등록된 차량정보가…` 로 잘못 읽은 채), 22:56 에 또 한 번 들어와
         * 21분 사이에 세 건이 됐다. 20분 창을 넘어서면 상세 주소만 견주는 규칙이
         * 두 가지 다른 표기(`등록된 차량정보가…` ↔ `정자동`)를 다른 콜로 봤기 때문이다.
         * 그래서 **같은 프로그램·같은 도착지·같은 금액**이면 2시간 안에는 출발지 표기가 살짝 달라도
         * (`정자동` ↔ `정자동 OO빌딩`) 한 건으로 본다. 2시간이 지나면 아래 [DRIVEN_DEDUPE_WINDOW_MS]
         * 안에서 상세 주소(건물명·지번)까지 같을 때만 막는다.
         */
        const val DONG_WINDOW_MS = 3 * 60_000L

        /**
         * **이미 잡은 콜을 다시 읽었을 때** 한 건으로 보는 시간 창 (24시간, v1.0.51).
         *
         * 사용자: `"아직두개가뜨네"` (21:24 → 21:34 10분 차이, 22:42 → 23:00 18분 차이) —
         * 실제 대리운전은 20~50분 걸리므로, 운행 중 배차 화면을 다시 읽어도 같은 콜이 새 줄로
         * 또 들어오지 않도록 **잡은 콜(배차·운행 완료)** 은 24시간 안에 같은 프로그램·같은 요금·
         * 같은 구간으로 다시 읽히면 같은 콜로 본다 (v1.0.47 60분 → v1.0.51 24시간).
         *
         * **v1.0.57 — 창 안에서는 다른 콜을 잡았어도 차단이 풀리지 않는다.** 실기기 제보
         * (2026-12-04 21:51~22:52): v1.0.51 은 그 콜 뒤에 다른 콜을 새로 잡으면 이전 콜의 차단을
         * 풀었는데, 그 때문에 `논현→동천동(50,000)` · `고기동→마장면(73,250)` 을 번갈아 다시 읽을 때
         * **이전 앱 화면을 여는 것만으로 두 콜이 연쇄 중복 입력**됐다. 이제 같은 영업일/중복 창 안의
         * **동일한 콜(플랫폼 + 출발지 + 도착지 + 금액)** 은 중간에 다른 콜을 잡았더라도 그대로 차단한다.
         * (0원 법인콜이 나중에 실제 금액으로 채워지는 `0원 → 요금` 갱신은 그대로 둔다 —
         *  그때는 금액이 달라 [findFareChangedTwin] 이 맡는다.)
         */
        const val DRIVEN_DEDUPE_WINDOW_MS = 24 * 60 * 60_000L

        /**
         * **동/면만 보고 같은 콜로 보는 시간 창** (2시간, v1.0.64 — v1.0.58 은 20분).
         *
         * 실기기 제보(2026-12-05): 같은 날 `정자동 젤존빌딩 → 수내동`(15,000원)을 탄 뒤
         * `정자동 백궁빌딩 → 수내동`(15,000원)을 탔는데, 동 단위(`정자동→수내동`)가 같아 두 번째 콜이
         * 자동 입력되지 않았다. 반대로 1시간 뒤 **같은 콜의 옛 화면**(콜마너 운행 내역)을 다시 열었을 때는
         * 새 콜로 들어가면 안 된다.
         *
         * 그래서 잡은 콜의 중복 판정을 두 단계로 나눈다:
         * - **[DETAIL_WINDOW_MS] 안**(그 사이 다른 콜을 잡지 않았을 때) — 목록 ↔ 상세 화면 전환이므로
         *   [PlaceNormalizer.samePlace] 의 **동/면 단위**만 같아도 같은 콜
         *   (`00:11 마장면오천리 → 갈산동` 뒤 `00:12 마장면 → 갈산동`)
         * - **2시간이 지났거나 그 사이 다른 콜을 탔을 때**(24시간 창 안) —
         *   [PlaceNormalizer.sameDetailPlace] 로 **상세 주소(건물명·지번)까지** 견준다.
         *   상세가 다르면 새 콜(`정자동 젤존빌딩` ↔ `정자동 백궁빌딩`), 같으면 옛 화면 재오픈이다
         */
        const val DETAIL_WINDOW_MS = 120 * 60_000L

        /**
         * **글자 일부만 다른 같은 콜**로 보는 시간 창 (2시간, v1.0.64 — v1.0.62 는 20분).
         *
         * 실기기 제보(2026-12-06 00:45·00:50 로지D1): `송도 → 송정동 65,000원` 을 잡은 5분 뒤
         * 배차 표에서 같은 콜이 `즉후/^송도프렌즈스크린 → 광주송정동우림필` 로 읽혀 장부에 한 건 더 들어갔다.
         * 한쪽은 목록의 짧은 지명(`송도`), 다른 쪽은 상세 지명(`송도프렌즈스크린`)이라
         * 동 이름([PlaceNormalizer.samePlace])으로는 견줄 수 없었다.
         *
         * 그래서 잡은 콜은 [DETAIL_WINDOW_MS] 안에서 **한쪽 글자가 다른 쪽을 담고 있어도** 같은 콜로 본다
         * ([sameRoutePlace]). 동 이름을 못 찾는 짧은 지명(`송도`)까지 넓히는 규칙이라, 이미 동으로
         * 견주던 글자(`정자동` ↔ `정자동 백궁빌딩`)는 지금까지와 같게 본다.
         * 2시간이 지나면 상세 주소까지 같은 때만 막는다 — `정자동 GS` 처럼 상세가 분명히 다르면 새 콜이다.
         */
        const val SAME_ROUTE_LOOSE_WINDOW_MS = DETAIL_WINDOW_MS

        /**
         * **출발지 표기가 달라도 같은 콜**로 보는 시간 창 (2시간, v1.0.64 — v1.0.55 는 3분).
         *
         * 실기기 제보(2026-12-04 `50558`·`50562`): 00:25 콜마너 리스트에 `풍덕천동 → 삼동 35,000원`,
         * 같은 시각 배차 상세에 `즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구 35,000원` 이 떠
         * 1분도 안 되어 두 건이 등록됐다. 같은 콜인데 화면(리스트 ↔ 상세)에 따라 출발지 표기가 달라진 것이다.
         * 그래서 **같은 플랫폼 + 같은 도착지 + 같은 금액**이고 새로 읽힌 콜이 **잡은 콜**이면,
         * [SAME_DEST_WINDOW_MS] 안에서는 출발지가 달라도 같은 콜로 본다. 도착지나 금액이 다르면 당연히 새 콜이다 —
         * 콜을 취소하고 다른 콜을 잡는 경우를 막지 않는다.
         *
         * **v1.0.64** — 창을 3분에서 2시간으로 넓혔다 (사용자: 실기기 캡처 `51330` 의 21분짜리 중복).
         * 그 사이 다른 콜을 새로 잡았으면 차단을 풀어 새 콜로 받으므로([hasNewerDifferentDrivenCall])
         * 한 시간 넘게 실제로 연달아 도는 운행을 막지 않는다.
         */
        const val SAME_DEST_WINDOW_MS = 120 * 60_000L

        /**
         * **경유콜이 화면마다 다른 구간으로 읽혔을 때** 한 줄로 묶는 시간 창 (5분, v1.0.68).
         *
         * 실기기 제보(2026-12-09 01:45~01:47, 로지D1~D3) — 한 건의 `65,000원` 경유콜이 세 화면에서
         * 이렇게 다르게 읽혀 장부에 세 건이 들어갔다.
         *  · `경)석촌동[노랑… → 안산원시동` (오더 목록)
         *  · `석촌동 → 성곡동` (배차 표 — 경유지가 도착지 칸에 왔다)
         *  · `석촌동 → 안산원시동` (배차 상세)
         * 경유콜 하나를 여러 화면으로 읽은 것은 **같은 프로그램·같은 금액·같은 출발지**인데
         * 도착지 칸에 경유지가 들어와 구간이 달라진 경우다. 5분 안에 그런 콜이 또 들어오면
         * 새 줄을 만들지 않고 그 줄에 합친다.
         *
         * 단, **경유 표시(`경)`·경유지 칸)가 한쪽에라도 있을 때만** 합친다 — 경유콜이 아닌
         * `정자동 → 수내역 45,000원` 과 `정자동 → 역삼역 45,000원` 은 서로 다른 콜이다.
         */
        const val VIA_CALL_WINDOW_MS = 5 * 60_000L

        /**
         * **경유 표시 없이 도착지만 다르게 읽힌 같은 콜**을 한 건으로 묶는 시간 창 (5분, v1.1.21).
         *
         * 실기기 제보(2026-12-16 01:21·01:22, 티맵): `청담동 → 기안동 65,000원` 과
         * `청담동 → 갈현동 65,000원` 이 1분 사이에 두 건으로 장부에 들어갔다. 실제로는
         * `청담동 → (갈현동 경유) → 기안동` 한 건이었다. [findSameOriginFareTwin] 이 이 창 안에서
         * 같은 프로그램·같은 출발지·같은 금액의 다른 도착지를 경유지로 합친다.
         * 목록에서 스쳐간 `떴던 콜` 끼리는 묶지 않는다 — 진짜 다른 콜이 사라질 수 있다.
         */
        const val WAYPOINT_SPLIT_WINDOW_MS = 5 * 60_000L

        /**
         * **경유지 유무·순서만 다르게 읽힌 같은 콜**을 한 줄로 묶는 시간 창 (10분, v1.1.38).
         *
         * 실기기 제보(2026-12-24 23:41~23:47, 티맵 대리): `29,000원`(실수익 23,200P) 콜 하나가
         * `구갈동 → 신갈동` · `구갈동 → 신갈동 → 구갈동` · 다시 `구갈동 → 신갈동` 으로 세 번 잡혀
         * `오늘 운행` 에 3건이 들어갔다. 화면의 같은 18줄이 5~6분 뒤 다시 읽히면 기존
         * [VIA_CALL_WINDOW_MS](5분)·[WAYPOINT_SPLIT_WINDOW_MS](5분) 창을 넘겨 다른 중복 규칙에 걸리지 않았다.
         *
         * 같은 프로그램·같은 금액·**잡은 콜**이고 출발지 동이 같으며, 출발·경유·도착에서 찾은
         * 동네 묶음이 같으면(경유지가 빠졌거나 도착지 자리에 들어가도 같은 두 동네) 같은 콜로 보고
         * 더 나은 경로(경유지가 있고 도착지가 출발지와 다른 쪽)를 골라 한 줄로 합친다.
         * 창이 짧고 동네 묶음이 같아야 하므로, 진짜 다른 콜([청담동→기안동] ↔ [청담동→갈현동])은 묶이지 않는다.
         */
        const val WAYPOINT_VARIANT_WINDOW_MS = 10 * 60_000L

        /**
         * **앞서 저장된 구간이 콜 조건·옵션 낱말이었을 때** 한 줄로 묶는 시간 창 (5분, v1.1.6).
         *
         * 실기기 제보(2026-12-13 16:45·16:46 `52727`, 로지): 배차 상세의 조건 칩이
         * `퀵보드… → 법인후… → 정장필…` 로 읽혀 가짜 구간이 잡혔고, 1분 뒤 같은 `95,000원` 콜이
         * `여주삼군 → 잠실` 로 제대로 읽혀 장부에 두 건이 들어갔다. 구간이 서로 달라 위의
         * 어떤 중복 규칙에도 걸리지 않는다.
         *
         * 파서([com.youngsu.daeriledger.auto.CallScreenParser])가 이제 그런 줄을 지명으로 읽지 않지만,
         * 이미 저장된 줄과 다른 모양으로 들어오는 경우를 위해 5분 안의 같은 플랫폼·같은 금액이면
         * **제대로 읽힌 구간으로 그 줄을 고친다**([findSuspectRouteTwin]).
         */
        const val SUSPECT_ROUTE_WINDOW_MS = 5 * 60_000L

        /**
         * **정식 주소와 짧은 별칭이 화면마다 다르게 읽혔을 때** 한 줄로 묶는 시간 창 (5분, v1.1.62).
         *
         * 실기기 제보(2027-01-02 19:57, 캡처 `56154`·`56155`, 콜마너1 — 같은 `60,000원` 콜):
         *  · 배차 상세(`56154`) `출발지` = `경기 시흥시 정왕동 정왕어린이도서관` + 둘째 줄 `카/시흥정왕동어린이도서관`
         *    `도착지` = `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}` + 둘째 줄 `광주삼리평촌길12-81`
         *  · 운행 목록(`56155`) `출발지` = `카/시흥정왕동어린이도서관` → `시흥정왕동어린이도서관`, `도착지` = `광주삼리평촌길12-81`
         * 상세 화면은 같은 칸에 **정식 주소와 짧은 별칭을 두 줄로** 그리는데, 파서는 첫 줄(정식 주소)만 장소로 쓴다.
         * 목록은 둘째 줄(별칭)만 보여 주므로 두 화면의 구간 글자가 서로 닮지 않아, 5초 뒤 같은 콜이
         * `잡은 콜` 두 줄 · 자동 등록 ON 이면 **`120,000원` 이중 계상**됐다.
         *
         * 그래서 같은 프로그램·같은 금액·**잡은 콜**이고 [ALIAS_ROUTE_WINDOW_MS](5분) 안일 때, 출발지와 도착지
         * **둘 다**가 같은 곳이거나 한쪽의 장소 글자가 다른 쪽 `rawSnippet`(공백·`카/` 제거) 안에 그대로 들어 있으면
         * 같은 콜로 본다 — 상세 화면의 `rawSnippet` 에는 둘째 줄 별칭이 함께 들어 있다.
         * 상세(`56154`)의 `rawSnippet` 은 길어서 별칭이 들어 있지만, 목록(`56155`)의 `rawSnippet` 에는 정식 주소가 없다 —
         * 그래서 한쪽 방향만 보지 않고 **양쪽 `rawSnippet` 을 모두** 본다.
         */
        const val ALIAS_ROUTE_WINDOW_MS = 5 * 60_000L

        /** 별칭으로 견줄 글자의 최소 길이 — `삼동`·`정자동` 같은 3자 이하 짧은 지명이 우연히 들어맞지 않게 */
        private const val ALIAS_MIN_CHARS = 4

        /**
         * **사무실에서 정산 금액·메모를 고친 콜이 다시 읽혔을 때** 한 줄로 묶는 시간 창 (24시간, v1.1.7).
         *
         * 실기기 제보(2026-12-13 19:26 `52736`, 로지): 16:46 에 잡은 `여주삼군 → 잠실` 콜을 사무실이
         * 정산(`100,000원`)하면서 도착지를 `32분대기-잠실...` 으로 고쳐 두었고, 2시간 40분 뒤 화면을 다시 보니
         * 대리장부가 그 줄을 **새 콜로 읽어** 장부에 한 건 더 넣었다 (사용자: `"이거안읽게해줘야지"`).
         *
         * 그때는 이미 2시간([DETAIL_WINDOW_MS])이 지나 동/상세 주소 규칙이 모두 빗나가고, 도착지 글자가
         * `32분대기-잠실...` 로 바뀌어 상세 주소도 달라진다. 그래서 **대기·정산 메모가 붙은 칸**을 만나면
         * [PlaceNormalizer.stripWaitMemo] 로 메모를 떼고 견주어, 하루 안의 같은 콜은 새 건으로 넣지 않는다
         * ([findSettlementMemoTwin]).
         *
         * **메모가 붙은 칸에서만** 쓰는 규칙이다 — 메모 없이 같은 구간을 정식으로 다시 배차받은 재운행은
         * 지금까지처럼 따로 기록된다 (사용자: `"24시간으로해줘"`).
         */
        const val MEMO_RECALL_WINDOW_MS = 24 * 60 * 60_000L

        /**
         * **같은 순간에 같은 요금·같은 도착지로 두 번 읽힌 콜**을 한 건으로 보는 창 (2분, v1.1.14).
         *
         * 실기기 제보(2026-12-14 21:12 `52843`·`52845`, 로지D1): `55,000원` 콜 하나가 배차 상세의
         * 회사/자택 두 줄로는 `분당정자동 … → 남양주별내동 …` 으로, 다른 화면에서는
         * `연기 → 별내동` 으로 읽혀 **같은 시각에 두 건**이 장부에 들어갔다. 두 줄의 출발지가
         * 서로를 닮지 않아 어떤 구간 규칙도 걸리지 않았다.
         *
         * 2분 안에 같은 앱·같은 금액·같은 도착지의 잡은 콜이 둘일 수는 없다 — 기사 한 사람이
         * 그 사이에 다른 콜을 마치고 또 같은 요금·같은 목적지 콜을 잡을 수 없기 때문이다.
         * 그래서 짧은 창에서는 **출발지 표기가 얼마든 달라도** 같은 콜로 본다 ([findSameMomentTwin]).
         * 창을 넓히면 다른 동에서 떠나 같은 목적지로 같은 요금을 받는 실제 재운행까지 막히므로,
         * 지금까지의 2시간 규칙([SAME_DEST_WINDOW_MS])은 그대로 두고 이 창만 더한다.
         */
        const val SAME_MOMENT_WINDOW_MS = 2 * 60_000L

        /**
         * `떴던 콜` 목록에 남기는 최대 건수 — 넘치면 오래된 것부터 지운다 (기기 저장 공간 보호).
         * v1.0.46: 25 → **v1.0.71: 40** (사용자: `"떳던콜보관도 40개정도가자"` — 놓친 콜을 더 오래 본다)
         * **v1.1.19: 40 → 100** — 사용자 확인(2026-12-15): 오더 목록 콜까지 `떴던 콜` 에 다 남기는 것이
         * 좋다고 해( `"다른 어플들이 그래서"` · `"좋아보여서"` ), 목록 한두 번 넘기면 40건이 금방 차서
         * 진짜 놓친 콜이 밑으로 밀리는 문제를 줄인다.
         */
        const val MAX_DROPPED_ROWS = 100
        /** `잡은 콜` 목록에 남기는 최대 건수 — 넘치면 오래된 것부터 지운다 (v1.0.46) */
        const val MAX_DRIVEN_ROWS = 10
    }

    private val helper = LedgerDb(context.applicationContext)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    // -------------------------------------------------------------- 쓰기

    /** 새 콜을 넣고 그 id 를 돌려준다 */
    fun insert(call: SeenCall): Long {
        val id = db.insert(LedgerDb.T_SEEN_CALLS, null, values(call))
        trimOldRows()
        return id
    }

    /**
     * 이미 있는 콜의 상태만 올린다 (떴던 콜 → 배차 → 운행 완료).
     *
     * @param atMillis 이 상태를 처음 읽은 시각 (v1.1.1) — 배차·운행 완료로 올라갈 때
     *   `assigned_at`·`completed_at` 을 한 번만 채워, 자동 운행 시간 계산의 근거로 쓴다.
     *   0 이면 시각을 안 남긴다(예전 호출과 같다).
     */
    fun updateStatus(
        id: Long,
        status: CallStatus,
        amount: Int = -1,
        payment: PaymentType? = null,
        atMillis: Long = 0L
    ) {
        val current = if (atMillis > 0L) byId(id) else null
        val v = ContentValues().apply {
            put(LedgerDb.C_STATUS, status.id)
            if (amount >= 0) put(LedgerDb.C_AMOUNT, amount)
            if (payment != null) put(LedgerDb.C_SEEN_PAYMENT, payment.id)
            if (atMillis > 0L && current != null) {
                if (status.isDriven && current.assignedAt <= 0L) put(LedgerDb.C_ASSIGNED_AT, atMillis)
                if (status == CallStatus.COMPLETED && current.completedAt <= 0L) {
                    put(LedgerDb.C_COMPLETED_AT, atMillis)
                }
            }
        }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
        // 떴던 콜 → 배차로 넘어가면 `잡은 콜` 칸으로 자리를 옮기므로 두 칸 모두 다시 맞춘다 (v1.0.46)
        trimOldRows()
    }

    /** 자동 입력으로 운행 기록을 만들었을 때 그 기록 id 를 남긴다 — 같은 콜을 두 번 넣지 않으려고 */
    fun markAutoEntered(id: Long, rideId: Long) {
        val v = ContentValues().apply {
            put(LedgerDb.C_AUTO_ENTERED, 1)
            put(LedgerDb.C_RIDE_ID, rideId)
        }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
    }

    /** 사용자가 `취소됨 · 무시` 를 눌렀다 — 장부에 넣지 않고 대기에서도 뺀다 */
    fun markDismissed(id: Long, dismissed: Boolean = true) {
        val v = ContentValues().apply { put(LedgerDb.C_DISMISSED, if (dismissed) 1 else 0) }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
    }

    /**
     * 줄의 **경로(출발·경유·도착)만** 고친다 — 경유콜이 화면마다 다르게 읽혀 경유지가 빠졌거나
     * 도착지가 경유지로 들어온 줄을 보났을 때 (v1.0.68). 바뀐 것이 없으면 쓰지 않고 `false`.
     */
    fun updateRouteIfChanged(id: Long, fromPlace: String, viaPlace: String, toPlace: String): Boolean {
        val current = byId(id) ?: return false
        if (current.fromPlace == fromPlace && current.viaPlace == viaPlace && current.toPlace == toPlace) {
            return false
        }
        val v = ContentValues().apply {
            put(LedgerDb.C_FROM, fromPlace)
            put(LedgerDb.C_VIA, viaPlace)
            put(LedgerDb.C_TO, toPlace)
        }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
        return true
    }

    /**
     * 아직 장부에 넣지 않은 `잡은 콜 (대기)` — 배차·운행 완료로 읽혔지만 사용자가 결정하지 않은 콜.
     * 최근 것부터.
     */
    fun pending(limit: Int = 20): List<SeenCall> =
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_AUTO_ENTERED} = 0 AND ${LedgerDb.C_DISMISSED} = 0 " +
                "AND ${LedgerDb.C_STATUS} IN (?, ?)",
            arrayOf(CallStatus.ASSIGNED.id, CallStatus.COMPLETED.id),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC", limit.toString()
        ).use { c -> c.mapCalls() }

    fun pendingCount(): Int =
        db.rawQuery(
            "SELECT COUNT(*) FROM ${LedgerDb.T_SEEN_CALLS} " +
                "WHERE ${LedgerDb.C_AUTO_ENTERED} = 0 AND ${LedgerDb.C_DISMISSED} = 0 " +
                "AND ${LedgerDb.C_STATUS} IN (?, ?)",
            arrayOf(CallStatus.ASSIGNED.id, CallStatus.COMPLETED.id)
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun delete(id: Long) {
        db.delete(LedgerDb.T_SEEN_CALLS, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
    }

    /** 전체 비우기 — 사용자가 `전체 비우기` 를 눌렀을 때만 */
    fun clear() {
        db.delete(LedgerDb.T_SEEN_CALLS, null, null)
    }

    /**
     * 목록에 너무 많이 쌓이지 않게 오래된 줄을 지운다 (v1.0.46).
     *
     * 사용자: `"그리고떳던콜 한25개정도돼면 순착적으로지우면서입력해줘 잡은콜은 10개정도"`
     * (v1.0.71 에서 `떴던 콜` 만 40건으로 늘렸다 — [MAX_DROPPED_ROWS])
     * — `떴던 콜` 은 [MAX_DROPPED_ROWS] 건, `잡은 콜` 은 [MAX_DRIVEN_ROWS] 건까지만 남기고
     * 넘치면 오래된 것부터 지운다. **`seen_calls` 목록만** 정리하며, 장부(`rides`)에 이미 들어간
     * 운행 기록은 건드리지 않는다.
     */
    private fun trimOldRows() {
        trimBucket(isDriven = true, limit = MAX_DRIVEN_ROWS)
        trimBucket(isDriven = false, limit = MAX_DROPPED_ROWS)
    }

    /**
     * **조회할 때도 상한을 맞춘다** (v1.0.48).
     *
     * 실기기 제보(2026-12-03 01:59)에서 앱 위쪽 카드가 `떴던 콜 35건` 을 보여 줬다. 35 = 떴던 콜 25 + 잡은 콜 10
     * — 저장소는 상한을 지키고 있었는데, 그 수를 **두 칸을 합쳐** 세고 있었다. 상한이 없는 예전 버전에서
     * 올라온 줄이 남아 있어도 다음 콜이 들어올 때까지 그대로 보이므로, 목록을 열 때도 한 번 확인해 정리한다.
     */
    private fun trimIfNeeded() {
        if (countBucket(isDriven = false) > MAX_DROPPED_ROWS || countBucket(isDriven = true) > MAX_DRIVEN_ROWS) {
            trimOldRows()
        }
    }

    /** 한 칸(`잡은 콜` / `떴던 콜`)의 줄 수 */
    private fun countBucket(isDriven: Boolean): Int {
        val inBucket = if (isDriven) {
            "${LedgerDb.C_STATUS} IN (?, ?)"
        } else {
            "${LedgerDb.C_STATUS} NOT IN (?, ?)"
        }
        return db.rawQuery(
            "SELECT COUNT(*) FROM ${LedgerDb.T_SEEN_CALLS} WHERE $inBucket",
            arrayOf(CallStatus.ASSIGNED.id, CallStatus.COMPLETED.id)
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    /** 한 칸(`잡은 콜` / `떴던 콜`)에서 최신 [limit] 건만 남기고 지운다 */
    private fun trimBucket(isDriven: Boolean, limit: Int) {
        val inBucket = if (isDriven) {
            "${LedgerDb.C_STATUS} IN (?, ?)"
        } else {
            "${LedgerDb.C_STATUS} NOT IN (?, ?)"
        }
        val args = arrayOf(CallStatus.ASSIGNED.id, CallStatus.COMPLETED.id)
        db.execSQL(
            "DELETE FROM ${LedgerDb.T_SEEN_CALLS} WHERE $inBucket AND ${LedgerDb.C_ID} NOT IN " +
                "(SELECT ${LedgerDb.C_ID} FROM ${LedgerDb.T_SEEN_CALLS} WHERE $inBucket " +
                "ORDER BY ${LedgerDb.C_CAPTURED_AT} DESC, ${LedgerDb.C_ID} DESC LIMIT $limit)",
            args + args
        )
    }

    // -------------------------------------------------------------- 읽기

    /**
     * 같은 콜이 이미 잡혀 있는지 — 여러 시간 창으로 찾는다.
     *
     * 0. **[VIA_CALL_WINDOW_MS](5분) 안 · 경유콜** (v1.0.68) — 같은 프로그램·같은 금액·같은 출발지인데
     *    도착지 칸에 경유지가 들어와 구간이 달라진 줄이면 한 줄로 합치고 경유지를 보탠다
     *    ([findViaRouteTwin]). 한쪽에라도 경유 표시(`경)` 배지·경유지 칸)가 있을 때만 본다.
     *
     * 1. **[windowMs](기본 60초) 안** — 프로그램·출발·도착이 같고 금액이 같거나, 어느 한쪽 금액이 0이면 같은 콜.
     *    요금 표시가 늦게 뜨는 화면을 한 건으로 묶는다.
     * 2. **[SAME_ROUTE_WINDOW_MS](30분) 안** — 프로그램·출발·도착이 같은 줄이 아직 **배차 전(떴던 콜)** 이거나
     *    **금액이 없던 줄**이면, 배차 화면에서 다시 잡힌 같은 콜로 보고 그 줄을 돌려준다.
     *    금액이 달라도(`40ⓚ` → 실제 `30,000원`) 새 줄을 만들지 않고 [updateStatus] 로 덮어쓴다 (v1.0.36).
     *
     * 이미 장부에 들어간 콜([SeenCall.autoEntered])은 건드리지 않는다 — 30분 뒤 같은 구간의 **다른 콜**을
     * 같은 건으로 묶어 버리면 기록이 사라진다.
     *
     * 3. **[SAME_ROUTE_WINDOW_MS](30분) 안 · 프로그램 무관** — 출발·도착·금액이 **정확히 같고** 아직 장부에
     *    넣지 않은 줄이 있으면 같은 콜로 본다 (v1.0.37). `콜마너분할`·`SMART DUAL` 처럼 같은 콜을 두 앱이
     *    함께 읽어 1분 뒤에 똑같은 줄이 하나 더 생기던 문제를 막는다.
     *
     * 4. **[DONG_WINDOW_MS](3분) 안 · 같은 장소** — 출발·도착 글자가 달라도(`신현동` ↔ `경기 광주시 신현동 504-13`,
     *    `경기 용인시 처인구 ...` ↔ `경기 용인시 처인구 역북동`) 같은 프로그램·같은 금액이고
     *    [PlaceNormalizer.samePlace] 가 같은 곳이라고 하면 같은 콜로 본다 (v1.0.40 · v1.0.41).
     *
     * 5. **[DRIVEN_DEDUPE_WINDOW_MS](24시간) 안 · 잡은 콜** — 들어온 콜이 배차·운행 완료이고 금액이 있으면,
     *    같은 프로그램·같은 금액·같은 구간(글자 또는 [PlaceNormalizer.samePlace])의 **잡은 콜** 줄이 있는지
     *    먼저 본다. 이미 장부에 넣은 콜([SeenCall.autoEntered])이어도 같은 콜로 돌려준다 (v1.0.46).
     *    자동 등록이 켜진 상태에서 배차 화면에 61초 넘게 머무르면 같은 콜이 두 줄로 쌓이던 문제를 막는다.
     *    **그 콜을 잡은 뒤에 다른 콜을 새로 잡았더라도** 이 차단은 풀리지 않는다 (v1.0.57 — 연쇄 중복 방지).
     *    20분 안이면 **글자 일부만 다른 같은 콜**(`송도` ↔ `송도프렌즈스크린`)도 같은 콜로 본다 (v1.0.62).
     *    **v1.0.64** — 그 창을 2시간으로 넓혔다 — 목록 ↔ 상세 표기가 조금만 달라도(21분짜리 중복) 한 건이다.
     *
     * 6. **[DRIVEN_DEDUPE_WINDOW_MS](24시간) 안 · 요금만 바뀐 같은 콜** — 같은 프로그램이고 구간이 같거나
     *    글자 일부만 다른(`성남시 분당구 정자동` ↔ `정자동`) **잡은 콜** 인데 금액만 다르면 그 줄을 돌려준다
     *    ([findFareChangedTwin], v1.0.51). 법인콜처럼 `0` 원으로 잡혔다가 나중에 요금이 붙는 경우
     *    새 줄을 만들지 않고 그 줄의 요금만 채운다 — 이미 요금이 있던 줄이면 새 줄도 새 금액도 만들지 않는다.
     *
     * 7. **[SAME_DEST_WINDOW_MS](2시간) 안 · 같은 도착지·같은 금액** — 새로 읽힌 콜이 **잡은 콜**이고
     *    같은 프로그램·같은 금액·같은 도착지인데 출발지 표기만 다르면 같은 콜의 화면 전환으로 본다
     *    ([findSameDestinationTwin], v1.0.55). `풍덕천동 → 삼동 35,000원` 뒤에
     *    `즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구 35,000원` 이 떠도 한 건이다.
     */
    fun findRecentDuplicate(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        windowMs: Long = DEDUPE_WINDOW_MS,
        newStatus: CallStatus = CallStatus.UNKNOWN,
        /** 새로 읽힌 콜의 경유지 — 표에 경유지 칸이 있을 때만 채워진다 (v1.0.68) */
        viaPlace: String = "",
        /** 새로 읽힌 콜의 화면 글자 — 경유콜 표식(`경)`)·별칭 확인에 쓰는 단서 (v1.0.68 · v1.1.62) */
        newRaw: String = "",
        /**
         * 새로 읽힌 콜의 원문(300자로 잘리기 전)에 `경)` 배지가 있었는지 (v1.0.70).
         * [newRaw] 가 300자에서 잘려도 경유콜임을 알 수 있게 파서가 미리 판정해 넘긴다.
         */
        newViaBadge: Boolean = false,
        /**
         * 새로 읽힌 콜의 **고유 번호 토큰** — 로지 `발주사 이용개시번호`·`오더번호`, 콜마너 `운행번호` (v1.1.44).
         * 비어 있지 않고 이미 잡은 콜의 번호와 하나라도 겹치면 시간 창과 무관하게 같은 콜이다.
         */
        newExternalKey: String = ""
    ): SeenCall? {
        // 0-00. **고유 번호가 같은 잡은 콜** (v1.1.44) — 시간 창·주소·요금과 무관하게 같은 콜이다.
        //   실기기 제보: 01:17 로지 `금촌동 → 법원읍`(40,000원) 상세완료정보를 4시간 뒤 05:22 에 다시 열어
        //   같은 `발주사 이용개시번호`(92201490447)가 보였는데도 주소 글자 차이로 새 콜이 들어갔다.
        //   고유 번호는 콜 하나에 한 번만 붙으므로 이 검사를 모든 시간 창 규칙보다 먼저 본다.
        if (newExternalKey.isNotBlank()) {
            findExternalKeyTwin(programId, newExternalKey)?.let { return it }
            // 0-0-0. **번호가 한쪽에만 있거나, 같은 오더의 다른 종류 번호만 있는 줄** (v1.1.50)
            //   실기기 제보(2026-12-29 01:18): 22:03 로지 `정자동 → 운중동` 50,000원(번호 없음) 줄에
            //   00:04 상세완료정보에서 처음 본 `발주사 이용개시번호`·`오더번호`를 보탠 뒤, 01:18 요금이
            //   57,000원으로 정정돼 다시 보였더니 다른 콜로 잡혔다. 00:04 화면을 절반만
            //   (상단 `발주사 이용개시번호`만) 읽었거나 00:04 를 놓쳐 22:03 줄에 번호가 비어 있으면
            //   위 `findExternalKeyTwin` 은 겹치는 번호를 찾지 못한다. 번호가 서로 다툼 없이
            //   같은 구간의 잡은 콜을 가리키면 **그 줄로 받아들이고** [CallIntake] 가 번호를 보태게 한다.
            if (newStatus == CallStatus.COMPLETED) {
                findKeyAdoptionTwin(programId, fromPlace, toPlace, now, newExternalKey)?.let { return it }
            }
        }
        // 0-000. **요금이 잠시 `0원` 으로 보이는 잡은 콜** (v1.1.48) — 사무실이 요금을 고치는 동안 화면에
        //   `0원` 이 잠깐 보여도 같은 콜의 새 줄을 만들지 않는다. 금액을 견주지 않고 같은 프로그램·
        //   같은 구간의 잡은 콜을 돌려준다 ([CallIntake] 가 기존 요금을 그대로 지킨다).
        if (newStatus.isDriven && amount <= 0) {
            findZeroFareDrivenTwin(programId, fromPlace, toPlace, now)?.let { return it }
        }
        // 0-000-1. **정식 주소 ↔ 짧은 별칭** (v1.1.62 — 콜마너 배차 상세 `56154` ↔ 운행 목록 `56155`)
        //   상세는 `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}` + 둘째 줄 `광주삼리평촌길12-81`,
        //   목록은 이 둘째 줄만 보여 줘 같은 `60,000원` 콜이 두 줄 · 두 운행으로 들어갔다.
        //   같은 프로그램·같은 금액·5분 안 · 양쪽 구간이 별칭으로 맞으면 한 줄로 합치고
        //   **더 긴 정식 주소 쪽을 남긴다**. 같은 화면에서 함께 읽힌 다른 카드(capturedAt == now)는 묶지 않는다.
        if (newStatus.isDriven) {
            findAliasRouteTwin(programId, fromPlace, viaPlace, toPlace, amount, now, newRaw, newExternalKey)
                ?.let { return it }
        }
        // 0. **경유지 유무·순서만 다르게 읽힌 같은 콜** (v1.1.38 — 티맵 `경유지1:` 화면)
        //   `구갈동 → 신갈동` ↔ `구갈동 → 구갈동 → 신갈동` ↔ `구갈동 → 신갈동 → 구갈동`
        //   화면을 다시 읽어 5~6분 뒤 들어와도 한 줄로 합치고 더 나은 경로(경유지 포함)를 남긴다.
        //   같은 순간(2분)·같은 도착지 규칙보다 먼저 봐야 경유지가 빠진 기존 줄도 제경로로 고친다
        if (newStatus.isDriven) {
            findWaypointVariantTwin(programId, fromPlace, viaPlace, toPlace, amount, now)?.let { return it }
        }
        // 0-0-1. **경유콜이 화면마다 다른 구간으로 읽혔다** (v1.0.68) — 도착지 칸에 경유지가 들어와
        //   `석촌동 → 성곡동` 처럼 같은 콜이 다른 구간으로 또 들어오는 것을 한 줄로 합친다
        findViaRouteTwin(programId, fromPlace, viaPlace, toPlace, amount, now, newRaw, newViaBadge)
            ?.let { return it }
        // 0-0. **경유 표시 없이 도착지만 다른 같은 콜** (v1.1.21 — 티맵 `청담동 → 갈현경유 기안동`).
        //   경유 표시(`경)`)를 그리지 않는 앱은 `청담동 → 기안동` 과 `청담동 → 갈현동` 이 1분 차이로
        //   따로 읽혀 65,000원이 두 건으로 들어갔다 (사용자: `"청담에서 갈현경유 기안동인데
        //   이렇게로잡힘"`). 한쪽을 경유지로 붙여 한 건으로 만든다.
        if (newStatus.isDriven) {
            findSameOriginFareTwin(programId, fromPlace, toPlace, amount, now)?.let { return it }
        }
        // 0-1. **앞서 저장된 구간이 콜 조건 낱말이었다** (v1.1.6) — 이번에 제대로 읽힌 구간으로 그 줄을 고친다
        if (newStatus.isDriven) {
            findSuspectRouteTwin(programId, fromPlace, viaPlace, toPlace, amount, now)?.let { return it }
        }
        // 0-2. **사무실 정산·메모 수정으로 같은 콜이 다시 떴다** (v1.1.7) — 도착지에 `32분대기-` 같은
        //   메모가 붙어 구간 글자가 달라져도 하루 안의 같은 콜이다
        if (newStatus.isDriven) {
            findSettlementMemoTwin(programId, fromPlace, viaPlace, toPlace, now)?.let { return it }
        }
        // 0-3. **같은 순간에 같은 요금·같은 도착지로 다르게 읽혔다** (v1.1.14) — 출발지 표기가
        //   서로 닮지 않아 위 규칙들이 모두 빗나가는 경우(`정자동 → 주별내동` ↔ `연기 → 별내동`)
        if (newStatus.isDriven) {
            findSameMomentTwin(toPlace, amount, now)?.let { return it }
        }
        // 5. 잡은 콜을 다시 읽었다 — 장부에 이미 넣었어도 24시간 안의 같은 콜이면 새 줄을 만들지 않는다
        if (newStatus.isDriven) {
            // 5-0. 출발지가 이름표 글자(`지사명`·`기사명`)이거나 비어 있다 (v1.0.58) —
            //   장소를 못 읽은 화면이다. 같은 프로그램·같은 도착지·같은 금액의 잡은 콜이 24시간 안에 있으면 그 콜이다
            if (fromPlace.isBlank() || isLabelPlace(fromPlace)) {
                findSameDestinationDriven(programId, toPlace, amount, now)?.let { return it }
            }
            findDrivenTwin(programId, fromPlace, toPlace, amount, now, newExternalKey)?.let { return it }
            // 6. 요금만 바뀐 같은 콜 — `0원` → 실제 요금(법인콜), 요금 정정 (v1.0.51)
            findFareChangedTwin(programId, fromPlace, toPlace, amount, now, newExternalKey)?.let { return it }
        }
        // 7. 같은 도착지·같은 금액 (2시간) — 출발지 표기만 달라진 같은 콜의 화면 전환 (v1.0.55 · v1.0.64)
        //    상세(잡은 콜) 화면에서 출발지가 다르게 읽힌 경우만 본다 — 스쳐간 떴던 콜끼리 묶지 않는다
        if (newStatus.isDriven) {
            findSameDestinationTwin(programId, fromPlace, toPlace, amount, now, viaPlace, newExternalKey)?.let { return it }
        }
        val since = now - maxOf(windowMs, SAME_ROUTE_WINDOW_MS)
        var mergeCandidate: SeenCall? = null
        var routeTwin: SeenCall? = null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_FROM} = ? AND ${LedgerDb.C_TO} = ?",
            arrayOf(since.toString(), fromPlace, toPlace),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                // v1.1.50 — 같은 종류의 번호가 다른 값이면 다른 오더다 — 같은 구간·같은 요금이어도 새 콜
                if (CallExternalKey.conflicts(call.externalKey, newExternalKey)) continue
                val sameProgram = call.programId == programId
                val inFastWindow = call.capturedAt >= now - windowMs
                if (sameProgram && inFastWindow && (amount <= 0 || call.amount <= 0 || call.amount == amount)) {
                    return call
                }
                // 같은 구간·같은 금액 — 프로그램이 달라도(분할 앱) 아직 장부에 안 들어갔으면 같은 콜
                if (routeTwin == null && amount > 0 && call.amount == amount &&
                    !call.autoEntered && call.rideId <= 0L
                ) {
                    routeTwin = call
                }
                if (sameProgram && mergeCandidate == null && canUpgrade(call, amount, newStatus, now)) {
                    mergeCandidate = call
                }
            }
        }
        return routeTwin ?: mergeCandidate ?: findPlaceTwin(programId, fromPlace, toPlace, amount, now, newExternalKey)
    }

    /**
     * **고유 번호가 겹치는 콜** — 같은 프로그램에서 `external_key` 토큰이 하나라도 같으면 같은 콜 (v1.1.44).
     *
     * **시간 창을 두지 않는다.** 오더번호·발주사 이용개시번호·운행번호는 콜 하나에 한 번만 붙으므로
     * 며칠 뒤에 같은 화면을 다시 열어도, 주소 글자·요금·시각이 달라져도 같은 콜이다.
     *
     * 다만 조회는 가볍다 — `seen_calls` 는 잡은 콜 10건·떴은 콜 100건으로 짤려 있고(합쳐도 110줄),
     * 그중 같은 `program_id` 이면서 번호가 있는 줄만 읽는다. 별도 시간 조건·인덱스 없이도 즉시 끝난다.
     *
     * 잡은 콜(`status.isDriven`)뿐 아니라 아직 배차 전인 줄(`떴은 콜`)이 같은 번호를 갖고 있으면
     * 그것도 같은 콜로 돌려준다 — [CallIntake] 가 그 줄을 배차·완료로 올린다(새 줄을 만들지 않는다).
     */
    private fun findExternalKeyTwin(programId: String, incomingKey: String): SeenCall? {
        if (incomingKey.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_EXTERNAL_KEY} != ''",
            arrayOf(programId),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (CallExternalKey.overlaps(call.externalKey, incomingKey)) return call
            }
        }
        return null
    }

    /**
     * **번호가 비어 있던 줄에 이번 화면의 고유 번호를 받아들이는 짝** (v1.1.50).
     *
     * 실기기 제보(2026-12-29 01:18): 22:03 로지 `정자동 → 운중동` 50,000원 배차 카드에는 번호가 없다.
     * 00:04 에 열었던 `상세완료정보`(㎠`55524`·`55526`)에서 `발주사 이용개시번호 92201484897`·
     * `오더번호 1355993101` 을 보았지만, 스크를/화면 읽기가 한쪽만 들어와 번호가 줄에 끝까지 붙지 못했거나
     * 00:04 읽기를 놓쳤더니 01:18 에 요금 57,000원으로 정정된 같은 오더가 **새 줄**로 들어갔다.
     *
     * 합치는 조건(모두 만족):
     * - [DRIVEN_DEDUPE_WINDOW_MS](24시간) 안 · 같은 프로그램 · **잡은 콜**
     * - 같은 오더를 가리키는 번호가 서로 다투지 않는다 ([CallExternalKey.conflicts] 가 `false`) —
     *   기존 줄에 번호가 없거나, 다른 종류(상단 `발주사 이용개시번호`만 / 하단 `오더번호`만) 토큰뿐일 때.
     *   같은 종류의 번호가 다른 값이면(오더번호 A ↔ B) 다른 오더이므로 건너뛴다.
     * - 구간이 같은 곳 ([PlaceNormalizer.samePlace]) — 번호 없는 카드에서 읽은 `분당정자` 와
     *   상세의 `분당정자동.우텐더정자점` 같은 표기 차이는 같은 곳이다.
     *
     * 금액은 견주지 않는다 — 요금을 고치는 중인 오더를 다시 연 화면이라 금액이 달라졌을 수 있고,
     * [CallIntake] 가 같은 오더의 요금 정정으로 반영한다.
     */
    private fun findKeyAdoptionTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        now: Long,
        incomingKey: String
    ): SeenCall? {
        if (incomingKey.isBlank()) return null
        if (fromPlace.isBlank() || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ?",
            arrayOf((now - DRIVEN_DEDUPE_WINDOW_MS).toString(), programId),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                if (CallExternalKey.overlaps(call.externalKey, incomingKey)) continue
                if (CallExternalKey.conflicts(call.externalKey, incomingKey)) continue
                if (!PlaceNormalizer.samePlace(call.fromPlace, fromPlace)) continue
                if (!PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                // 두 구간의 상세 주소가 모두 적혔고 다르면 다른 곳에서 띠난 콜이다 — 받아들이지 않는다
                if (concreteRouteDiffers(call.fromPlace, call.toPlace, fromPlace, toPlace)) continue
                return call
            }
        }
        return null
    }

    /**
     * 두 구간이 **글로 뚜렷이 다른 곳**인지 (v1.1.50) — 한쪽이 동 이름뿐(`정자동`·`운중동`)이면
     * 어느 건물인지 알 수 없으므로 "다른 곳"으로 단정하지 않는다 ([hasConcreteDetail] 과 같은 결).
     *
     * `정자동 젤존빌딩 → 수내동` ↔ `정자동 백궁빌딩 → 수내동` 이면 `true` — 다른 건물에서 띠난 다른 콜이다.
     */
    private fun concreteRouteDiffers(
        storedFrom: String,
        storedTo: String,
        fromPlace: String,
        toPlace: String
    ): Boolean {
        if (hasConcreteDetail(storedFrom, fromPlace) && !sameDetailTolerant(storedFrom, fromPlace)) return true
        if (hasConcreteDetail(storedTo, toPlace) && !sameDetailTolerant(storedTo, toPlace)) return true
        return false
    }

    /** 동 이름 뒤 괄호 구분 기호 — `운중동)분당운중동…` → `운중동 분당운중동…` (v1.1.50) */
    private val DONG_PAREN_TAG = Regex("""(?<=[동읍면리])\s*[)）]\s*""")

    /** 견주기용 글자 — 앞뒤 공백·괄호 구분 기호·띄어쓰기를 털어낸다 (v1.1.50) */
    private fun detailTight(text: String): String =
        PlaceNormalizer.clean(text).replace(DONG_PAREN_TAG, " ").replace(" ", "")

    /**
     * 상세 주소가 같은 곳인지 — [PlaceNormalizer.sameDetailPlace] 에 **한쪽이 다른 쪽을 담고 있는 경우**를 더한다 (v1.1.50).
     *
     * `분당운중동.산운1단…`(목록 카드에서 잘린 주소) ↔ `운중동)분당운중동.산운1단지월든힐스`(상세 주소) 처럼
     * 같은 건물을 화면에 따라 다르게 적은 경우다. `정자동 젤존빌딩` ↔ `정자동 백궁빌딩` 처럼 다른 건물은
     * 서로를 담고 있지 않아 `false` 다.
     */
    private fun sameDetailTolerant(a: String, b: String): Boolean {
        if (PlaceNormalizer.sameDetailPlace(a, b)) return true
        val left = detailTight(a)
        val right = detailTight(b)
        if (left.isEmpty() || right.isEmpty()) return false
        val shorter = if (left.length <= right.length) left else right
        val longer = if (left.length <= right.length) right else left
        return shorter.length >= 4 && longer.contains(shorter)
    }

    /**
     * 줄의 **고유 번호**(`external_key`)를 보탠다 — 기존 번호는 지우지 않고 새 토큰만 더한다 (v1.1.44).
     *
     * 상단 화면에서 `발주사 이용개시번호`만으로 잡힌 줄이 뒤에 온 화면에서 `오더번호`까지 보이면
     * 두 토큰을 다 들고 있게 한다. **빈 값이 들어와도 기존 번호를 덮어쓰지 않는다.**
     *
     * @return 보탠 뒤의 키 (바뀐 게 없으면 저장하지 않고 기존 키 그대로)
     */
    fun mergeExternalKey(id: Long, incoming: String): String {
        val current = byId(id)?.externalKey.orEmpty()
        val merged = CallExternalKey.merge(current, incoming)
        if (merged == current) return current
        val v = ContentValues().apply { put(LedgerDb.C_EXTERNAL_KEY, merged) }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
        return merged
    }

    /**
     * **정식 주소와 짧은 별칭이 화면마다 다르게 읽힌 같은 콜** — [ALIAS_ROUTE_WINDOW_MS] 안 (v1.1.62).
     *
     * 실기기 제보(2027-01-02 19:57, 캡처 `56154`·`56155`, 콜마너1): 5초 전 배차 상세로 읽은 `60,000원` 콜을
     * 운행 목록에서 다시 읽었는데, 목록은 상세의 **둘째 줄 별칭**만 보여 준다.
     * - 상세 `출발지`: `경기 시흥시 정왕동 정왕어린이도서관` + `카/시흥정왕동어린이도서관`
     * - 상세 `도착지`: `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}` + `광주삼리평촌길12-81`
     * - 목록 `출발지`: `카/시흥정왕동어린이도서관` · `도착지`: `광주삼리평촌길12-81`
     *
     * 상세의 `rawSnippet` 에는 둘째 줄 별칭이 함께 남아 있으므로,
     * - 출발지·도착지 **둘 다**가 [aliasPlaceMatch] 로 맞고
     * - 같은 프로그램 · 같은 금액(0보다 큼) · **잡은 콜** · 5분 안이며
     * - 동네를 둘 다 읽었는데 서로 다른 동이면 다른 콜로 보고
     *   (같은 화면에서 함께 읽힌 다른 카드도 묶지 않는다 — `capturedAt == now`)
     * 여러 줄 중 가장 최근 1건을 돌려준다.
     *
     * 돌려주는 줄은 **더 긴 쪽(정식 주소)의 구간**으로 바꾼 사본이다 — 목록(짧음) → 상세(김) 순서면
     * 상세 주소가 남고, 상세 → 목록 순서면 이미 긴 주소를 그대로 지킨다.
     */
    private fun findAliasRouteTwin(
        programId: String,
        fromPlace: String,
        viaPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        newRaw: String,
        newExternalKey: String
    ): SeenCall? {
        if (amount <= 0) return null
        if (fromPlace.isBlank() || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - ALIAS_ROUTE_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (call.capturedAt == now) continue
                if (!call.status.isDriven) continue
                if (call.fromPlace.isBlank() || call.toPlace.isBlank()) continue
                if (CallExternalKey.conflicts(call.externalKey, newExternalKey)) continue
                if (differentKnownTowns(call.fromPlace, fromPlace)) continue
                if (differentKnownTowns(call.toPlace, toPlace)) continue
                if (!aliasPlaceMatch(call.fromPlace, call.rawSnippet, fromPlace, newRaw)) continue
                if (!aliasPlaceMatch(call.toPlace, call.rawSnippet, toPlace, newRaw)) continue
                // 더 긴 쪽이 정식 주소다 (상세 `경기 광주시 곤지암읍삼리 평촌길 12-81{삼리 163-16}` > 목록 `광주삼리평촌길12-81`)
                val useFrom = fromPlace.length > call.fromPlace.length
                val useTo = toPlace.length > call.toPlace.length
                val useVia = call.viaPlace.isBlank() && viaPlace.isNotBlank()
                if (!useFrom && !useTo && !useVia) return call
                return call.copy(
                    fromPlace = if (useFrom) fromPlace else call.fromPlace,
                    viaPlace = if (useVia) viaPlace else call.viaPlace,
                    toPlace = if (useTo) toPlace else call.toPlace
                )
            }
        }
        return null
    }

    /**
     * 한쪽 끝(출발지 또는 도착지)이 같은 곳인지 — 직접 같은 곳이거나, 한쪽 장소 글자가
     * 다른 쪽 화면 글자 [raw] 안에 그대로 들어 있으면 같은 곳이다 (v1.1.62).
     *
     * 상세 화면의 `rawSnippet` 에는 둘째 줄 별칭(`광주삼리평촌길12-81`)이 함께 들어 있고,
     * 목록 화면의 `rawSnippet` 에는 그 별칭만 있다 — 그래서 **양쪽 `rawSnippet` 을 모두** 본다.
     * 짧은 지명(`삼동`·`정자동` 3자 이하)이 우연히 들어맞지 않도록 [ALIAS_MIN_CHARS] 자 이상만 본다.
     */
    private fun aliasPlaceMatch(
        storedPlace: String,
        storedRaw: String,
        incomingPlace: String,
        incomingRaw: String
    ): Boolean {
        if (sameRoutePlace(storedPlace, incomingPlace)) return true
        val storedKey = compactAlias(storedPlace)
        val incomingKey = compactAlias(incomingPlace)
        val storedText = compactRawText(storedRaw)
        val incomingText = compactRawText(incomingRaw)
        if (incomingKey.length >= ALIAS_MIN_CHARS && storedText.contains(incomingKey)) return true
        if (storedKey.length >= ALIAS_MIN_CHARS && incomingText.contains(storedKey)) return true
        return false
    }

    /** 별칭 견주기용 장소 글자 — 공백·`카/` 를 떼고 붙여 쓴다 (v1.1.62) */
    private fun compactAlias(place: String): String =
        PlaceNormalizer.clean(place).replace("카/", " ").replace(Regex("""\s+"""), "")

    /** 별칭 견주기용 화면 글자 — 공백·`카/` 를 뗀다 (v1.1.62) */
    private fun compactRawText(raw: String): String =
        raw.replace("카/", " ").replace(Regex("""\s+"""), "")

    /**
     * 동네 이름을 둘 다 읽을 수 있는데 서로 다른 동네인지 (v1.1.62) —
     * 한쪽이라도 동네를 못 찾으면(별칭은 동 이름이 없을 수 있다) `false` — 동네 차이로 단정하지 않는다.
     */
    private fun differentKnownTowns(a: String, b: String): Boolean {
        val left = PlaceNormalizer.dongOf(a)
        val right = PlaceNormalizer.dongOf(b)
        if (left.isEmpty() || right.isEmpty()) return false
        return !PlaceNormalizer.sameDong(a, b)
    }

    /**
     * **앞서 저장된 줄의 지명이 콜 조건 낱말이었다** — 이번에 읽힌 제대로 된 구간으로 그 줄을 고친다 (v1.1.6).
     *
     * 실기기 제보(2026-12-13 16:45·16:46 `52727` 로지): 배차 상세의 조건 칩 `퀵보드…` · `법인후…` · `정장필…` 이
     * 구간으로 읽혀 `95,000원` 콜이 그 가짜 구간으로 `잡은 콜`·장부에 들어갔고, 1분 뒤 같은 콜이
     * `여주삼군 → 잠실` 로 제대로 읽혀 한 건이 더 쌓였다. 구간이 서로 달라 다른 중복 규칙에 걸리지 않는다.
     *
     * 합치는 조건 ([SUSPECT_ROUTE_WINDOW_MS] 5분 안):
     * - 같은 프로그램 · 같은 금액 · **잡은 콜**
     * - 저장된 줄의 출발지나 도착지가 콜 조건 낱말(`퀵보드`·`법인후불`·`정장필수`)이거나 칸 이름표(`지사명`)·빈 칸
     * - 이번에 읽힌 구간은 그런 낱말이 아니다 (제대로 읽혔다)
     *
     * 그 줄을 **구간만 이번 글자로 바꾼 사본**으로 돌려준다 — [CallIntake] 가 그 구간을 저장하고
     * 이미 장부에 들어간 기록([SeenCall.rideId])의 경로도 함께 고친다. 금액·수수료·시각은 건드리지 않는다.
     * 출발지·도착지가 **둘 다 제대로 읽힌** 콜끼리는 이 규칙을 쓰지 않는다 — 1분 사이 같은 요금의
     * 다른 콜을 하나로 묶으면 매출 기록이 사라진다.
     */
    private fun findSuspectRouteTwin(
        programId: String,
        fromPlace: String,
        viaPlace: String,
        toPlace: String,
        amount: Int,
        now: Long
    ): SeenCall? {
        if (amount <= 0) return null
        if (isSuspectRoute(fromPlace, toPlace)) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - SUSPECT_ROUTE_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                if (!isSuspectRoute(call.fromPlace, call.toPlace)) continue
                return call.copy(fromPlace = fromPlace, viaPlace = viaPlace, toPlace = toPlace)
            }
        }
        return null
    }

    /**
     * 구간이 지명이 아니라 콜 조건 낱말·칸 이름표로만 적혔는지 (v1.1.6) —
     * `퀵보드… → 정장필…`, `지사명 → 세곡동` 처럼 장소를 못 읽은 화면을 가른다.
     */
    private fun isSuspectRoute(fromPlace: String, toPlace: String): Boolean =
        fromPlace.isBlank() || toPlace.isBlank() ||
            isLabelPlace(fromPlace) || isLabelPlace(toPlace) ||
            PlaceNormalizer.isCallOptionOnly(fromPlace) || PlaceNormalizer.isCallOptionOnly(toPlace)

    /**
     * **사무실 정산·메모 수정으로 같은 콜이 다시 떴는지** — [MEMO_RECALL_WINDOW_MS] 안 (v1.1.7).
     *
     * 실기기 제보(2026-12-13 16:46·19:26 `52736`, 로지): `여주삼군 → 잠실` 100,000원 콜을 잡은 2시간 40분 뒤,
     * 사무실이 정산하면서 도착지를 `32분대기-잠실...` 으로 고쳐 두었고 화면을 다시 보니 같은 콜이
     * `여주삼군 → 32분대기-잠실...` 로 한 건 더 장부에 들어갔다.
     *
     * 합치는 조건:
     * - [MEMO_RECALL_WINDOW_MS](24시간) 안 · 같은 프로그램 · **잡은 콜**
     * - 출발지·도착지 가운데 **한쪽에라도 대기·정산 메모(`32분대기-`)가 붙어 있다**
     *   ([PlaceNormalizer.hasWaitMemo]) — 이 메모가 "사무실이 손댄 같은 콜"의 증거다
     * - 메모를 떼고 견주면 같은 곳 ([PlaceNormalizer.sameWaitMemoPlace]) — `32분대기-잠실...` → `잠실`
     *
     * 메모가 한쪽에도 없는 콜은 이 규칙을 쓰지 않는다 — 같은 구간을 실제로 두 번 정식 배차받아 운행한
     * 경우(재운행)를 막지 않기 위해서다. 그때는 지금까지의 [findDrivenTwin]·[findSameDestinationTwin] 규칙이 맡는다.
     *
     * 돌려주는 줄은 **메모를 뗀 지명**으로 바꿔 준다 — 저장된 줄에 메모가 붙어 있었다면 [CallIntake] 가
     * 그 줄과 이미 들어간 장부 기록의 지명도 `잠실` 로 고칩니다.
     */
    private fun findSettlementMemoTwin(
        programId: String,
        fromPlace: String,
        viaPlace: String,
        toPlace: String,
        now: Long
    ): SeenCall? {
        if (fromPlace.isBlank() || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ?",
            arrayOf((now - MEMO_RECALL_WINDOW_MS).toString(), programId),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                val memo = PlaceNormalizer.hasWaitMemo(call.fromPlace) ||
                    PlaceNormalizer.hasWaitMemo(call.toPlace) ||
                    PlaceNormalizer.hasWaitMemo(fromPlace) || PlaceNormalizer.hasWaitMemo(toPlace)
                if (!memo) continue
                if (!samePlaceWithMemo(call.fromPlace, fromPlace)) continue
                if (!samePlaceWithMemo(call.toPlace, toPlace)) continue
                return call.copy(
                    fromPlace = resolvedMemoPlace(call.fromPlace, fromPlace),
                    viaPlace = call.viaPlace.ifBlank { viaPlace },
                    toPlace = resolvedMemoPlace(call.toPlace, toPlace)
                )
            }
        }
        return null
    }

    /**
     * 메모가 붙은 칸은 떼고 [PlaceNormalizer.samePlace] 로, 메모가 없으면 상세 주소로 견준다 (v1.1.7).
     * `32분대기-잠실...` 은 메모를 떼면 `잠실...` 이 되어 앞서 잡은 `잠실엘스@동문129` 와 같은 곳이다.
     */
    private fun samePlaceWithMemo(stored: String, incoming: String): Boolean {
        if (stored.isBlank() || incoming.isBlank()) return false
        if (PlaceNormalizer.hasWaitMemo(stored) || PlaceNormalizer.hasWaitMemo(incoming)) {
            return PlaceNormalizer.sameWaitMemoPlace(stored, incoming)
        }
        return PlaceNormalizer.sameDetailPlace(stored, incoming) || PlaceNormalizer.samePlace(stored, incoming)
    }

    /**
     * 사무실이 붙인 메모를 **저장하지 않을 지명** — 메모가 붙지 않은 쪽 글자를 쓰고, 붙어 있으면 떼어 낸다 (v1.1.7).
     * 이미 저장된 줄에만 메모가 붙어 있었다면 이번에 읽힌 깨끗한 글자로 고친다.
     */
    private fun resolvedMemoPlace(stored: String, incoming: String): String {
        val base = if (PlaceNormalizer.hasWaitMemo(stored) && !PlaceNormalizer.hasWaitMemo(incoming)) {
            incoming
        } else {
            stored
        }
        return PlaceNormalizer.stripWaitMemo(base).ifBlank { base }
    }

    /**
     * **출발지로 쓰이면 안 되는 이름표 글자** (v1.0.58) — 실기기 캡처 `51000`.
     *
     * 01:04 `증포동 → 세곡동 (55,000원)` 을 탄 뒤 01:58 `지사명 → 세곡동 (55,000원)` 이 또 잡혔다.
     * 콜마너 배차 상세·운행 종료·정산 화면의 칸 이름표(`지사명`)가 출발지로 들어온 것이다.
     * 파서([CallScreenParser])가 이런 칸을 장소로 읽지 않게 막았지만, 이미 저장된 줄이나
     * 다른 모양으로 들어오는 경우를 위해 같은 도착지·같은 금액의 잡은 콜을 한 번 더 본다.
     */
    private val LABEL_PLACE_WORDS = setOf(
        "지사명", "지사", "지점명", "업체명", "상호명", "기사명", "고객명",
        "소속명", "담당자명", "차량번호", "운행상태", "배차상태",
        // v1.1.62 — 콜마너 배차 상세의 정산 칸 이름표 (`56154`) — [CallScreenParser] 와 같은 목록
        "입금합계", "차감합계", "합계", "상황실 연락처", "상황실연락처",
        "예상 후불요금", "예상후불요금", "예상 운행수수료", "예상운행수수료",
        "예상 고용보험료", "예상고용보험료", "예상 산재보험료", "예상산재보험료",
        "경로거리", "예상소요시간", "고객위치", "출도경로", "길안내", "출도", "적요"
    )

    /** 출발지 칸이 이름표뿐인지 — `지사명` · `지사명)세종지사` · `기사명` (v1.0.58) */
    private fun isLabelPlace(place: String): Boolean {
        val value = place.trim().trim('·', '-', ':', '：', ',', ')', '）', ']', '】', '=').trim()
        if (value.isEmpty()) return false
        if (value in LABEL_PLACE_WORDS) return true
        return LABEL_PLACE_WORDS.any { word ->
            value.startsWith("$word)") || value.startsWith("$word]") ||
                value.startsWith("$word:") || value.startsWith("$word：") || value.startsWith("$word ")
        }
    }

    /**
     * **요금이 잠시 `0원` 으로 보여도 같은 콜** — [DRIVEN_DEDUPE_WINDOW_MS] 안 (v1.1.48).
     *
     * 실기기 제보(2026-12-28 19:31·21:35): 로지에서 탄 `정자동 → 운중동` `30,000원` 콜을 2시간 4분 뒤
     * 카드가 요금을 고치는 중(`0원`)으로 다시 보여 줬다. `0원`은 "요금 미정" 표시일 뿐이라 금액 비교
     * 규칙(전부 `amount <= 0 → null`)이 모두 빗나가, 같은 콜이 `0원` 잡은 콜로 새 줄이 생기고 나중에
     * 30,000원이 채워져 장부에 두 건이 됐다.
     *
     * 그래서 들어온 화면이 **잡은 콜인데 금액이 `0원` 이하**면 금액을 견주지 않고, 같은 프로그램·
     * 같은 구간([PlaceNormalizer.samePlace], v1.1.48 지역 약칭 포함)의 잡은 콜을 돌려준다.
     * [CallIntake] 는 돌려받은 줄의 기존 요금을 그대로 두므로, 잠깐 `0원` 인 화면이 요금을 지우지도 않는다.
     *
     * **v1.1.49 — 그 사이 다른 콜을 잡았더라도 차단을 풀지 않는다.** 실기기 제보(2026-12-28 22:43):
     * `22:03` 로지 `정자동 → 운중동` `50,000원` → `22:36` 카카오T `삼평동 → 기흥구` `50,000원` →
     * `22:43` 로지 **완료된 오더창** `정자동 → 운중동` `0원`(요금 수정 중) 순으로 들어왔다. v1.1.48 은
     * `22:03` 과 `22:43` 사이에 다른 콜(`22:36` 카카오T)이 끼었다고 `hasNewerDifferentDrivenCall` 로 차단을
     * 풀어, `22:43 0원` 을 새 운행으로 받아 `오늘 운행` 에 세 번째 `0원` 건을 만들었다.
     * 이미 끝난 오더창을 다시 연 `0원` 화면은 **절대 새로 잡은 `0원` 운행이 아니다** — 다른 콜이 몇 건
     * 끼어 있어도 24시간 안의 같은 프로그램·같은 구간 잡은 콜 중 가장 최근 줄을 돌려준다.
     * (v1.0.51 때 다른 콜을 잡으면 차단을 풀던 [findFareChangedTwin]·[findSameDestinationTwin] 규칙은 그대로다 —
     *  요금이 찍힌 화면끼리만 이 차단을 푼다.)
     */
    private fun findZeroFareDrivenTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        now: Long
    ): SeenCall? {
        if (fromPlace.isBlank() || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ?",
            arrayOf((now - DRIVEN_DEDUPE_WINDOW_MS).toString(), programId),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                if (!PlaceNormalizer.samePlace(call.fromPlace, fromPlace)) continue
                if (!PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                return call
            }
        }
        return null
    }

    /**
     * **같은 프로그램·같은 도착지·같은 금액의 잡은 콜** — [DRIVEN_DEDUPE_WINDOW_MS] 안 (v1.0.58).
     *
     * 출발지를 이름표 글자(`지사명`)로밖에 못 읽은 화면에서 같은 콜이 새 줄로 또 들어오는 것을 막는다.
     * 출발지가 _제대로_ 읽힌 콜끼리는 쓰지 않는다 — 같은 목적지로 같은 요금을 두 번 받는 일은 실제로 있다.
     */
    private fun findSameDestinationDriven(
        programId: String,
        toPlace: String,
        amount: Int,
        now: Long
    ): SeenCall? {
        if (amount <= 0 || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - DRIVEN_DEDUPE_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                if (call.fromPlace.isBlank() || isLabelPlace(call.fromPlace)) continue
                if (!PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                return call
            }
        }
        return null
    }

    /**
     * **이미 잡은 콜을 다시 읽었는지** — [DRIVEN_DEDUPE_WINDOW_MS] 안에 같은 프로그램·같은 금액이고
     * 출발·도착이 같은 곳인 **잡은 콜** 줄 (v1.0.46).
     *
     * 자동 등록이 켜져 있으면 첫 콜이 곧바로 장부에 들어가 [SeenCall.autoEntered] 가 되는데,
     * 배차 화면을 61초 넘게 보고 있으면 60초 창에서 빠져 같은 콜이 `잡은 콜` 에 두 건으로 쌓였다.
     * 그래서 이 창에서는 **장부에 넣은 콜도** 같은 콜로 돌려준다 — 새 줄도, 새 기록도 만들지 않는다.
     *
     * **v1.0.51** — 창을 24시간으로 넓혔다.
     * **v1.0.57** — 그 사이에 다른 콜을 새로 잡았더라도 차단을 풀지 않는다. 실기기(2026-12-04
     * 21:51~22:52)에서 콜마너·티맵 콜을 번갈아 다시 열면 이전 콜이 **연쇄 중복 입력**됐다.
     * 24시간을 넘기면 같은 구간을 실제로 또 운행한 것으로 보아 새 콜로 남긴다.
     */
    private fun findDrivenTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        /** 새로 읽힌 화면의 고유 번호 — 서로 다른 오더(번호가 다툼)면 같은 콜로 묶지 않는다 (v1.1.50) */
        newExternalKey: String = ""
    ): SeenCall? {
        if (amount <= 0) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ?",
            arrayOf((now - DRIVEN_DEDUPE_WINDOW_MS).toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (call.programId != programId) continue
                if (!call.status.isDriven) continue
                if (call.amount != amount) continue
                // 같은 종류의 번호(오더번호)가 두 값으로 다툼하면 다른 오더다 — 같은 구간·요금이어도 새 콜 (v1.1.50)
                if (CallExternalKey.conflicts(call.externalKey, newExternalKey)) continue
                // 2시간 안에(그 사이 다른 콜을 잡지 않고) 다시 읽혔다 — 목록 ↔ 상세 화면 전환이다.
                // 동/면만 같아도 같은 콜 (v1.0.58 · v1.0.64 2시간)
                val nearChange = call.capturedAt >= now - DETAIL_WINDOW_MS &&
                    !hasNewerDifferentDrivenCall(fromPlace, toPlace, call.capturedAt, now)
                if (nearChange &&
                    PlaceNormalizer.samePlace(call.fromPlace, fromPlace) &&
                    PlaceNormalizer.samePlace(call.toPlace, toPlace)
                ) {
                    // 그 콜을 잡은 뒤에 다른 콜을 새로 잡았더라도 차단은 그대로다 (v1.0.57)
                    return call
                }
                // v1.0.62 — 창 안이면 **글자 일부만 다른 같은 콜**도 한 건으로 본다 (v1.0.64 2시간).
                //  목록은 `송도`, 배차 상세는 `즉후/^송도프렌즈스크린`(`송도프렌즈스크린`) 처럼
                //  짧은 지명과 상세 지명이 서로를 담고 있으면 같은 콜이다 (실기기 2026-12-06 00:45·00:50).
                val looseNear = nearChange && call.capturedAt >= now - SAME_ROUTE_LOOSE_WINDOW_MS
                if (looseNear &&
                    sameRoutePlace(call.fromPlace, fromPlace) &&
                    sameRoutePlace(call.toPlace, toPlace)
                ) {
                    return call
                }
                // 2시간이 지났거나 그 사이 다른 콜을 탔다 — 상세 주소(건물명·지번)까지 같아야 같은 콜이다.
                // `정자동 젤존빌딩` ↔ `정자동 백궁빌딩` 은 다른 콜, `논현.서울황태본점` 재인식은 같은 콜 (v1.0.58)
                // v1.1.25 — 한쪽이 동 이름뿐(`대치동`)이면 상세 주소를 견줄 수 없다. 같은 동네로 확인되면
                //  같은 콜이다 — 동 이름만으로는 "다른 건물"이라는 단정이 서지 않기 때문이다
                if (sameDetailOrBareArea(call.fromPlace, fromPlace) &&
                    sameDetailOrBareArea(call.toPlace, toPlace)
                ) return call
            }
        }
        return null
    }

    /**
     * **같은 동·같은 요금인데 상세 주소가 다른 잡은 콜**이 있는지 (v1.0.58).
     *
     * 장부(`rides`)에는 v1.0.45 부터 **동 이름만** 들어가서, `정자동 젤존빌딩` 과 `정자동 백궁빌딩` 이
     * 둘 다 `정자동` 이 된다. 그래서 [LedgerRepository.findDuplicateRide] 의 동 단위 검사만으로는
     * 두 번째 콜이 장부에 들어가지 못한다. [CallIntake] 는 이 함수로 "같은 동이지만 다른 건물에서
     * 출발한 새 운행" 임을 알아보고 장부 중복 검사를 건너뛴 뒤 따로 기록한다.
     *
     * - 24시간 안, 같은 프로그램·같은 금액·[PlaceNormalizer.samePlace] 로 같은 동네인 잡은 콜
     * - 그런데 [PlaceNormalizer.sameDetailPlace] 로는 다른 곳 (건물·지번이 다르다)
     * - 2시간이 지났거나 그 사이 다른 콜을 탔다 ([DETAIL_WINDOW_MS])
     *
     * 위 셋을 모두 만족하는 줄이 하나라도 있으면 `true`.
     */
    fun hasDifferentDetailDriven(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long
    ): Boolean {
        if (amount <= 0) return false
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - DRIVEN_DEDUPE_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                val nearChange = call.capturedAt >= now - DETAIL_WINDOW_MS &&
                    !hasNewerDifferentDrivenCall(fromPlace, toPlace, call.capturedAt, now)
                if (nearChange) continue
                if (!PlaceNormalizer.samePlace(call.fromPlace, fromPlace)) continue
                if (!PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                // **v1.1.25** — 한쪽이 동 이름뿐(`대치동`)이거나 빈 칸인 칸은 상세 주소 차이로 단정하지 않는다.
                //  실기기 제보(2026-12-18 02:20 로지분할): 20:46 `대치동 → 언남동 55,000원` 을 탄 뒤 다른 콜들을
                //  거쳐 2시간 넘게 지난 02:20 에 같은 콜을 다시 읽었는데, 한쪽은 `대치동`, 다른 쪽은
                //  `대치동 은마아파트` 로 상세 주소가 붙어 있어 [PlaceNormalizer.sameDetailPlace] 가 `false` 가 됐고,
                //  그 바람에 "같은 동·다른 건물의 새 운행"으로 판정돼 장부 중복 검사([LedgerRepository.findDuplicateRide])
                //  를 건너뛰어 한 건이 더 들어갔다. 동 이름만 적힌 칸은 그 동네 전체를 가리키므로
                //  ([PlaceNormalizer.isBareAreaName]) 어느 건물인지 알 수 없다 — 그런 칸은 서로 다른 건물이라고 단정하지 않는다.
                //  판정은 **칸마다 따로** 한다: `정자동 젤존빌딩 → 수내동` ↔ `정자동 백궁빌딩 → 수내동` 처럼
                //  출발지만 건물까지 적혔고 도착지가 동 이름뿐이면, 출발지 칸의 차이만으로 새 운행이다.
                if (hasConcreteDetail(call.fromPlace, fromPlace) &&
                    !PlaceNormalizer.sameDetailPlace(call.fromPlace, fromPlace)
                ) return true
                if (hasConcreteDetail(call.toPlace, toPlace) &&
                    !PlaceNormalizer.sameDetailPlace(call.toPlace, toPlace)
                ) return true
            }
        }
        return false
    }

    /**
     * **동·읍·면 이름만 적힌 칸인지** — 어느 건물인지 알 수 없는 글자 (v1.1.25).
     *
     * `대치동` · `언남동` 처럼 동네 전체를 가리키는 이름은 [PlaceNormalizer.isBareAreaName] 가 알아본다.
     * 빈 칸(`지사명` 을 읽지 못한 화면)도 같은 뜻이다 — 두 콜이 **다른 건물**인지 견줄 근거가 없다.
     */
    private fun hasConcreteDetail(stored: String, incoming: String): Boolean =
        stored.isNotBlank() && incoming.isNotBlank() &&
            !PlaceNormalizer.isBareAreaName(stored) && !PlaceNormalizer.isBareAreaName(incoming)

    /**
     * **상세 주소가 같은 곳이거나, 한쪽이 동 이름뿐이라 견줄 수 없는 경우** (v1.1.25).
     *
     * [findDrivenTwin] 의 24시간 fallback(2시간이 지났거나 그 사이 다른 콜을 탄 뒤)에서 쓴다.
     * 양쪽 다 구체적인 상세 주소면 [PlaceNormalizer.sameDetailPlace] 로 견주고(`정자동 젤존빌딩` ≠ `정자동 백궁빌딩`),
     * 한쪽이 동 이름뿐이면 [PlaceNormalizer.samePlace] 로 같은 동네인지만 본다
     * (`대치동 은마아파트` ↔ `대치동` = 같은 콜 — 실기기 2026-12-18 02:20).
     */
    private fun sameDetailOrBareArea(stored: String, incoming: String): Boolean {
        if (!hasConcreteDetail(stored, incoming)) return PlaceNormalizer.samePlace(stored, incoming)
        return PlaceNormalizer.sameDetailPlace(stored, incoming)
    }

    /**
     * **경유지 유무·순서만 다르게 읽힌 같은 콜** — [WAYPOINT_VARIANT_WINDOW_MS](10분) 안 (v1.1.38).
     *
     * 실기기(2026-12-24 23:41~23:47, 티맵 대리)에서 `29,000원` 콜 하나가
     * `구갈동 → 신갈동`(경유지 빠짐) · `구갈동 → 신갈동 → 구갈동`(경유지·도착지 뒤바뀜) ·
     * 다시 `구갈동 → 신갈동` 으로 세 번 들어왔다. 같은 화면을 5~6분 뒤 다시 읽은 것은
     * 5분짜리 경유콜 창을 넘기고, 목록 글자가 화면마다 달라 24시간 상세 주소 견줌에도 빗나갔다.
     *
     * 조건(모두 만족):
     * - 10분 안 · 같은 프로그램 · 같은 금액 · **잡은 콜**
     * - 출발지 동([PlaceNormalizer.dongOf])이 같다
     * - from·via·to 에서 찾은 **동네 묶음이 같고 두 곳 이상**이다 — 경유지가 빠지거나 도착지 자리에 들어가도
     *   같은 두 동네가 나온다 (`{구갈동, 신갈동}`)
     *
     * 돌려주는 줄은 더 나은 경로를 고른 사본이다([routeQuality]) — 경유지가 있는 쪽, 도착지 동이 출발지 동과
     * 다른 쪽. [CallIntake] 가 그 경로로 저장하고 이미 장부에 들어간 기록도 고친다.
     */
    private fun findWaypointVariantTwin(
        programId: String,
        fromPlace: String,
        viaPlace: String,
        toPlace: String,
        amount: Int,
        now: Long
    ): SeenCall? {
        if (amount <= 0 || fromPlace.isBlank() || toPlace.isBlank()) return null
        val incomingTowns = routeTowns(fromPlace, viaPlace, toPlace)
        if (incomingTowns.size < 2) return null
        val incomingOrigin = originTown(fromPlace, viaPlace, toPlace) ?: return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - WAYPOINT_VARIANT_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                // 경유지가 한쪽에라도 보일 때만 묶는다 — 경유지 없는 같은 동·다른 건물의 진짜 재운행은 건드리지 않는다
                val storedVia = call.viaPlace.isNotBlank() || hasViaLabelText(call.fromPlace) ||
                    hasViaLabelText(call.viaPlace) || hasViaLabelText(call.toPlace)
                val incomingVia = viaPlace.isNotBlank() || hasViaLabelText(fromPlace) ||
                    hasViaLabelText(viaPlace) || hasViaLabelText(toPlace)
                if (!storedVia && !incomingVia) continue
                if (routeTowns(call.fromPlace, call.viaPlace, call.toPlace) != incomingTowns) continue
                if (originTown(call.fromPlace, call.viaPlace, call.toPlace) != incomingOrigin) continue
                val storedQ = routeQuality(call.fromPlace, call.viaPlace, call.toPlace)
                val incomingQ = routeQuality(fromPlace, viaPlace, toPlace)
                val useIncoming = incomingQ > storedQ ||
                    (incomingQ == storedQ && viaPlace.isNotBlank() && call.viaPlace.isBlank())
                return if (useIncoming) {
                    call.copy(fromPlace = fromPlace, viaPlace = viaPlace, toPlace = toPlace)
                } else {
                    call
                }
            }
        }
        return null
    }

    /** from·via·to 에서 찾은 동네 이름 묶음 — 비어 있거나 못 찾은 칸은 뺀다 (v1.1.38) */
    private fun routeTowns(fromPlace: String, viaPlace: String, toPlace: String): Set<String> =
        listOf(fromPlace, viaPlace, toPlace)
            .map { PlaceNormalizer.dongOf(it) }
            .filter { it.isNotEmpty() }
            .toSet()

    /** 출발지로 볼 동네 — from→via→to 순서로 처음 찾히는 동 (v1.1.38) */
    private fun originTown(fromPlace: String, viaPlace: String, toPlace: String): String? =
        listOf(fromPlace, viaPlace, toPlace)
            .map { PlaceNormalizer.dongOf(it) }
            .firstOrNull { it.isNotEmpty() }

    /** 경유지 이름표가 붙은 글자 — `경유지1: 구갈동 엘리트빌` (v1.1.38) */
    private val VIA_LABEL_TEXT = Regex("""(?:^|\s)(?:경유지|경유)\s*\d*\s*[:：)]""")

    /** 글자에 경유지 이름표가 붙었는지 (v1.1.38) */
    private fun hasViaLabelText(text: String): Boolean = VIA_LABEL_TEXT.containsMatchIn(text)

    /**
     * 경로 글자의 품질 점수 (v1.1.38) — 같은 콜의 여러 읽기 중 더 나은 경로를 고른다.
     *
     * - 경유지가 있으면 +3 (경유지를 잃은 읽기보다 자세하다)
     * - 출발지와 도착지 동이 다르면 +3, 같으면 −2 (도착지 자리에 경유지가 들어간 뒤바뀐 읽기)
     * - `경유지1:` 이름표가 장소에 남아 있으면 −5 (잘못 읽힌 흔적)
     */
    private fun routeQuality(fromPlace: String, viaPlace: String, toPlace: String): Int {
        var score = 0
        if (fromPlace.isNotBlank() && toPlace.isNotBlank() && fromPlace != toPlace) score += 2
        if (viaPlace.isNotBlank()) score += 3
        if (VIA_LABEL_TEXT.containsMatchIn(fromPlace) || VIA_LABEL_TEXT.containsMatchIn(toPlace)) score -= 5
        val fromTown = PlaceNormalizer.dongOf(fromPlace)
        val toTown = PlaceNormalizer.dongOf(toPlace)
        if (fromTown.isNotEmpty() && toTown.isNotEmpty()) {
            if (fromTown != toTown) score += 3 else if (viaPlace.isBlank()) score -= 2
        }
        return score
    }

    /**
     * **같은 순간에 같은 요금·같은 도착지로 두 번 읽힌 콜** — [SAME_MOMENT_WINDOW_MS](2분) 안 (v1.1.14).
     *
     * 실기기 제보(2026-12-14 21:12·21:15 로지D1 `52843`·`52845`): `55,000원` 법인 후불 콜 하나가
     * 배차 상세에서는 `분당정자동 … → 남양주별내동 …`(`주별내동` 으로 잘려 저장)으로, 다른 화면에서는
     * `연기 → 별내동` 으로 읽혀 `오늘 운행` 에 **같은 시각 두 건**이 들어갔다.
     *
     * - 같은 프로그램 · 같은 금액 · **잡은 콜** · 2분 안
     * - 도착지가 같은 곳 — [PlaceNormalizer.samePlace] 또는 공백을 뺀 글자의 포함 관계
     *   (`남양주별내동 …` ↔ `별내동`)
     * - **출발지는 따지지 않는다** — 이만큼 짧은 사이에 기사 한 사람이 같은 요금·같은 목적지 콜을
     *   두 번 잡을 수는 없고, 화면이 칸을 잘못 읽으면 출발지가 엉뚱한 낱말(`연기`)이 될 수 있다.
     *
     * 2분을 넘기면 이 규칙은 쓰지 않는다 — 다른 동에서 떠나 같은 목적지로 같은 요금을 받는
     * 실제 재운행은 지금까지처럼 [findSameDestinationTwin] 의 2시간 규칙이 가른다.
     */
    private fun findSameMomentTwin(
        toPlace: String,
        amount: Int,
        now: Long
    ): SeenCall? {
        if (amount <= 0 || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ?",
            arrayOf((now - SAME_MOMENT_WINDOW_MS).toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                if (call.amount != amount) continue
                if (!sameMomentPlace(call.toPlace, toPlace)) continue
                return call
            }
        }
        return null
    }

    /** 같은 순간의 도착지인지 — 같은 곳이거나, 한쪽이 다른 쪽을 담고 있으면 같은 곳 (v1.1.14) */
    private fun sameMomentPlace(a: String, b: String): Boolean {
        if (PlaceNormalizer.samePlace(a, b)) return true
        val left = PlaceNormalizer.shortArea(a).ifBlank { a }.replace(" ", "")
        val right = PlaceNormalizer.shortArea(b).ifBlank { b }.replace(" ", "")
        if (left.isEmpty() || right.isEmpty()) return false
        return left.contains(right) || right.contains(left)
    }

    /**
     * **같은 도착지·같은 금액인데 출발지 표기만 다른 줄** — [SAME_DEST_WINDOW_MS] 안 (v1.0.55 · v1.0.64).
     *
     * 사용자 제보(2026-12-04 `50558`·`50562`): 콜마너 콜이 리스트에서는 `풍덕천동 → 삼동 35,000원`,
     * 배차 상세에서는 `즉후)카/수지구청지하주차장 → 삼동 뉴서울CC입구 35,000원` 으로 읽혀 한 콜이 두 번 등록됐다.
     * 출발지 표기가 화면마다 달라져도 **같은 플랫폼 + 같은 도착지 + 같은 금액**이면 같은 콜의 화면 전환으로 본다.
     *
     * - 도착지가 다거나 금액이 다르면 새 콜이다 — 콜을 취소하고 다른 콜을 잡는 경우를 막지 않는다.
     * - **출발지가 서로 다른 동으로 분명하게 읽힌 경우**는 표기가 달라진 것이 아니라 다른 곳에서 떠난 콜이다
     *   (1시간 안에 같은 목적지로 같은 요금을 받고 다른 동에서 손님을 또 태우는 일은 실제로 있다).
     * - 이미 장부에 넣은 줄([SeenCall.autoEntered])이어도 돌려준다 — 새 줄도 새 기록도 만들지 않는다.
     * - 잡은 콜 뒤에 **다른 콜을 새로 잡았으면** 차단을 풀어 새 콜로 받는다 ([hasNewerDifferentDrivenCall]).
     *
     * **v1.0.64** — 창을 3분에서 2시간으로 넓혔다 (실기기 캡처 `51330` — 22:35·22:39·22:56 의 21분짜리 중복).
     * 2시간 안에서 같은 목적지·같은 요금을 여러 화면으로 다시 읽어도 장부에는 한 건만 남긴다.
     */
    private fun findSameDestinationTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        /** 새로 읽힌 화면의 경유지 — 기존 줄에 비어 있을 때만 채운다 (v1.1.39) */
        viaPlace: String = "",
        /** 새로 읽힌 화면의 고유 번호 — 서로 다른 오더(번호가 다툼)면 같은 콜로 묶지 않는다 (v1.1.50) */
        newExternalKey: String = ""
    ): SeenCall? {
        if (amount <= 0 || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - SAME_DEST_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                // 같은 종류의 번호가 다른 값이면 다른 오더다 — 같은 도착지·같은 요금이어도 새 콜 (v1.1.50)
                if (CallExternalKey.conflicts(call.externalKey, newExternalKey)) continue
                if (!PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                // 출발지가 서로 다른 동으로 분명하게 읽혔다 — 화면 전환이 아니라 다른 곳에서 떠난 콜이다 (v1.0.64)
                val differentTown = PlaceNormalizer.dongOf(call.fromPlace).isNotEmpty() &&
                    PlaceNormalizer.dongOf(fromPlace).isNotEmpty() &&
                    !PlaceNormalizer.sameDong(call.fromPlace, fromPlace)
                if (differentTown) continue
                // 그 콜을 잡은 뒤에 다른 콜을 새로 잡았으면 이 줄의 차단은 이미 풀렸다
                if (call.status.isDriven && hasNewerDifferentDrivenCall(fromPlace, toPlace, call.capturedAt, now)) continue
                // v1.1.39 — 요약 카드처럼 경유지 없이 먼저 잡힌 줄에 새 화면에서 읽힌 경유지를 합쳐 돌려준다
                return withMergedVia(call, viaPlace)
            }
        }
        return null
    }

    /**
     * 기존 줄의 경유지가 비어 있고 새로 읽힌 화면에 경유지가 있으면 그 값을 채운 사본을 돌려준다 (v1.1.39).
     *
     * 실기기 제보(2026-12-25 21:32): 요약 카드(`정자동 킨스타워 → 수원시 영통구 망포동 488`, 경유지 없음)가 먼저
     * 저장된 뒤 배차 화면(`경유지1: 죽전동`)을 읽었는데, 중복 판정이 **경유지가 빈 옛 줄을 그대로** 돌려주어
     * `죽전동` 이 통째로 버려졌다. 이미 들어 있는 경유지는 새 화면에 없거나 짧더라도 지우지 않는다.
     */
    private fun withMergedVia(call: SeenCall, viaPlace: String): SeenCall {
        if (call.viaPlace.isNotBlank() || viaPlace.isBlank()) return call
        return call.copy(viaPlace = viaPlace)
    }

    /**
     * **그 콜을 잡은 뒤에 다른 콜을 새로 잡았는지** — [DRIVEN_DEDUPE_WINDOW_MS] 차단을 풀어도 되는지 (v1.0.51).
     *
     * **v1.0.57** — 이제 **금액이 다른** 짝([findFareChangedTwin])·출발지만 다른 짝
     * ([findSameDestinationTwin]) 에서만 본다. 동일한 콜(플랫폼 + 출발 + 도착 + 금액)은
     * 다른 콜을 잡았더라도 [findDrivenTwin] 이 그대로 차단한다 — 연쇄 중복 입력 방지.
     *
     * 사용자: `"그 콜을 잡은 이후(더 최근 시각)에 다른 콜(출발지/도착지/요금 중 하나라도 다른 잡은 콜)을
     * 새로 잡은 기록이 존재하면, 이전 콜에 대한 중복 차단은 해제되어 다시 들어올 수 있도록"`.
     *
     * [afterMs] 뒤부터 [now] 까지 잡힌 기록 중 구간이 **같은 곳**인 줄은 같은 콜을 다시 읽은 것으로 본다 —
     * 분할 앱이 같은 콜을 한 번 더 읽은 경우, 주소 상세도만 다른 경우, **법인콜처럼 요금만 나중에 붙은 경우**가
     * 모두 여기에 든다 (v1.0.51 — 요금 차이만으로는 다른 콜이 아니다). 구간이 다른 줄이 하나라도 있으면
     * 그 시간은 이미 다음 콜로 넘어간 것이므로 true.
     * 프로그램은 따지지 않는다 — 다른 대리 앱에서 다른 콜을 잡아도 마찬가지다.
     */
    private fun hasNewerDifferentDrivenCall(
        fromPlace: String,
        toPlace: String,
        afterMs: Long,
        now: Long
    ): Boolean {
        if (now <= afterMs) return false
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} > ? AND ${LedgerDb.C_CAPTURED_AT} <= ? AND ${LedgerDb.C_STATUS} IN (?, ?)",
            arrayOf(afterMs.toString(), now.toString(), CallStatus.ASSIGNED.id, CallStatus.COMPLETED.id),
            null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                val sameRoute = sameRoutePlace(call.fromPlace, fromPlace) &&
                    sameRoutePlace(call.toPlace, toPlace)
                // 구간이 같으면 요금이 달라도 같은 콜이다 (법인콜 0원 → 실제 요금)
                if (sameRoute) continue
                return true
            }
        }
        return false
    }

    /**
     * **요금만 바뀐 같은 콜** — 같은 프로그램·같은 구간인데 금액만 다른 **잡은 콜** 줄 (v1.0.51).
     *
     * 사용자: `"그리고 잡은 콜 중에 요금만 바뀌는 거 다시 입력 안 되게 해줘. 법인콜 같은 경우는
     * 처음에는 0원이었다가 나중에 요금 바뀌거든. 글자도 일부 바뀔 텐데."`
     *
     * - 저장된 줄이 `0원` 이면 → 그 줄을 돌려주고 [CallIntake] 가 이번에 읽힌 요금만 채운다
     * - 이미 요금이 있던 줄이면 → 그 줄을 돌려주고 새 줄도 새 금액도 만들지 않는다 (중복 무시)
     * - 그 콜을 잡은 뒤에 다른 콜을 새로 잡았으면 차단을 풀어 새 콜로 받는다 ([hasNewerDifferentDrivenCall])
     *
     * 구간은 [PlaceNormalizer.samePlace] 에 더해 **공백을 뺀 글자의 포함 관계**까지 같은 곳으로 본다
     * (`성남시 분당구 정자동` ↔ `정자동` 처럼 한쪽이 다른 쪽을 담고 있으면 같은 곳).
     */
    private fun findFareChangedTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        /** 새로 읽힌 화면의 고유 번호 — 서로 다른 오더(번호가 다툼)면 같은 콜로 묶지 않는다 (v1.1.50) */
        newExternalKey: String = ""
    ): SeenCall? {
        if (amount <= 0) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ?",
            arrayOf((now - DRIVEN_DEDUPE_WINDOW_MS).toString(), programId),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                // 잡은 콜, 또는 아직 요금을 못 읽은 `0원` 줄만 본다 — 요금이 찍힌 떴던 콜은 각각 남긴다
                if (!call.status.isDriven && call.amount > 0) continue
                if (call.amount == amount) continue // 같은 요금은 [findDrivenTwin] 이 먼저 잡는다
                // 같은 종류의 번호(오더번호 A ↔ B)가 다르면 다른 오더다 — 금액이 달라도 새 콜 (v1.1.50)
                if (CallExternalKey.conflicts(call.externalKey, newExternalKey)) continue
                if (!sameRoutePlace(call.fromPlace, fromPlace)) continue
                if (!sameRoutePlace(call.toPlace, toPlace)) continue
                // v1.1.50 — **오더 번호를 아는 잡은 콜**은 그 뒤 다른 콜을 잡았더라도 차단을 풀지 않는다.
                //   실기기 제보(2026-12-29 01:18): 22:03 로지 `정자동 → 운중동` 50,000원 → 00:04 `상세완료정보`에서
                //   `발주사 이용개시번호`·`오더번호`를 보았고 → 01:18 요금이 57,000원으로 정정돼 다시 보였다.
                //   중간에 다른 콜(`22:36 카카오T`·`23:25 콜마너`·`00:34 카카오T`·`01:18 신갈동`)이 네 건 끼어
                //   v1.0.51 차단 해제가 걸려 57,000원이 새 줄로 들어갔다. 오더 번호는 콜 하나에 한 번만 붙으므로,
                //   번호를 아는 줄은 같은 구간의 요금 변경 화면(완료 목록 카드처럼 번호가 안 보이는 재읽기 포함)을
                //   새 콜로 갈라내지 않는다. 다만 두 구간의 상세 주소가 뚜렷이 다르면(정자동 젤존빌딩 ↔ 백궁빌딩) 다른 콜이다.
                if (call.externalKey.isNotBlank()) {
                    if (concreteRouteDiffers(call.fromPlace, call.toPlace, fromPlace, toPlace)) continue
                } else if (hasNewerDifferentDrivenCall(fromPlace, toPlace, call.capturedAt, now)) {
                    // 번호 없는 줄은 전부터 다른 콜을 잡았으면 차단을 푼다 (v1.0.51)
                    continue
                }
                return call
            }
        }
        return null
    }

    /**
     * 같은 곳으로 보는지 — [PlaceNormalizer.samePlace] 가 놓친 **글자 일부 차이**까지 본다 (v1.0.51).
     *
     * `성남시 분당구 정자동` ↔ `정자동`, `금곡동` ↔ `금곡동청솔20` 처럼 공백을 빼고 한쪽이 다른 쪽을
     * 담고 있으면 같은 곳으로 본다 — 법인콜 요금이 바뀔 때 콜 앱이 주소를 조금 다르게 보여 준다.
     */
    private fun sameRoutePlace(a: String, b: String): Boolean {
        if (PlaceNormalizer.samePlace(a, b)) return true
        val left = a.replace(" ", "")
        val right = b.replace(" ", "")
        if (left.isEmpty() || right.isEmpty()) return false
        return left.contains(right) || right.contains(left)
    }

    /**
     * **주소 글자만 다른 같은 콜** — [DONG_WINDOW_MS] 안에 같은 프로그램·같은 금액이고
     * 출발·도착이 **같은 곳**인 줄 (v1.0.40 · v1.0.41).
     *
     * `청담동 → 신현동` 과 `청담동 → 경기 광주시 신현동 504-13` 은 글자는 다르지만 같은 콜이다.
     * 동 이름을 못 찾는 글자(`경기 용인시 처인구 ...` — 말줄임으로 잘린 주소, v1.0.41 제보)도
     * [PlaceNormalizer.samePlace] 가 말줄임을 떼고 남은 글자로 견준다.
     * 아직 장부에 넣지 않은 줄만 본다 — 이미 넣은 줄에 새 콜을 묶어 버리면 매출 기록이 사라진다.
     */
    private fun findPlaceTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        /** 새로 읽힌 화면의 고유 번호 — 서로 다른 오더(번호가 다툼)면 같은 콜로 묶지 않는다 (v1.1.50) */
        newExternalKey: String = ""
    ): SeenCall? {
        if (amount <= 0) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ?",
            arrayOf((now - DONG_WINDOW_MS).toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (call.programId != programId) continue
                if (call.amount != amount) continue
                if (CallExternalKey.conflicts(call.externalKey, newExternalKey)) continue
                if (call.autoEntered || call.rideId > 0L) continue
                if (!PlaceNormalizer.samePlace(call.fromPlace, fromPlace)) continue
                if (!PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                return call
            }
        }
        return null
    }

    /**
     * 30분 창에서 같은 구간의 옛 줄을 **같은 콜로 올려도 되는지**.
     *
     * - 요금이 새로 읽혔고(`amount > 0`), 아직 장부에 넣지 않았으며
     * - 금액이 없던 줄이거나,
     * - 아직 배차 전(떴던 콜)인 줄에 **다른 요금**이 찍혔거나 **배차로 넘어가는** 중이면 같은 콜
     *
     * 오더 목록에서 `40ⓚ`·`3.0` 으로만 읽힌 콜을 잡아 배차 화면에 `30,000원`이 찍혀도 한 줄로 남기고,
     * 스쳐간 같은 구간의 콜 두 건은 각각 남긴다 (사용자가 놓친 콜 기록을 지우지 않는다).
     *
     * **v1.0.70** — 같은 화면에서 **함께 읽힌 다른 카드**([call].capturedAt == [now])라면
     * 구간이 같아도 요금이 다를 때 합치지 않는다. 오더 목록에 같은 구간 콜이 두 건 떴을 때
     * 두 번째 카드가 첫 카드 줄로 묻히지 않게 하려는 것이다.
     */
    private fun canUpgrade(call: SeenCall, amount: Int, newStatus: CallStatus, now: Long): Boolean {
        if (amount <= 0) return false
        if (call.autoEntered || call.rideId > 0L) return false
        if (call.capturedAt == now && call.amount != amount) return false
        if (call.amount == 0) return true
        if (call.status != CallStatus.DROPPED) return false
        return call.amount != amount || newStatus.isDriven
    }

    /**
     * **경유 표시 없이 도착지만 다르게 읽힌 같은 콜** — 한쪽 도착지를 경유지로 붙인다 (v1.1.21).
     *
     * 실기기 제보(2026-12-16 01:21·01:22, 티맵): `청담동 → 기안동 65,000원` 과
     * `청담동 → 갈현동 65,000원` 이 1분 차이로 두 건 들어갔다. 실제로는 **갈현동을 경유해 기안동으로**
     * 가는 한 건의 콜이었다 (사용자: `"청담에서 갈현경유 기안동인데 이렇게로잡힘"`).
     * 티맵은 경유지를 도착지 칸에 번갈아 그려 `경)` 배지도 없다 — [findViaRouteTwin] 의 조건
     * (한쪽에라도 경유 표시)을 채우지 못해 두 건으로 남았다.
     *
     * 합치는 조건 ([WAYPOINT_SPLIT_WINDOW_MS] 5분 안):
     * - 같은 프로그램 · **같은 금액**(0원보다 큼) · **같은 곳에서 출발** ([PlaceNormalizer.samePlace])
     * - 도착지가 다르다
     * - **양쪽 다 잡은 콜**이다 (`ACCEPTED`·`COMPLETED`) — 목록에서 스쳐간 떴던 콜끼리는 묶지 않는다.
     *   두 콜이 모두 배차된 상태에서 출발지·요금이 같은데 5분 안에 도착지만 달라졌다면,
     *   같은 콜을 경유지·최종 도착지로 번갈아 그린 화면이다.
     *
     * 합친 결과는 **먼저 읽힌 줄의 도착지를 최종 도착지로 두고 새 도착지를 경유지로** 넣는다 —
     * 이미 장부에 들어간 기록의 도착지를 바꾸지 않으면서 두 곳을 모두 남기는 쪽이 안전하다
     * (`청담동 → 갈현동 → 기안동` 또는 읽힌 순서에 따라 `청담동 → 기안동 → 갈현동`).
     * 5분이 지난 뒤에 들어온 다른 도착지는 새 콜이다 — 따로 배차받은 운행을 지우지 않는다.
     */
    private fun findSameOriginFareTwin(
        programId: String,
        fromPlace: String,
        toPlace: String,
        amount: Int,
        now: Long
    ): SeenCall? {
        if (amount <= 0) return null
        if (fromPlace.isBlank() || toPlace.isBlank()) return null
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - WAYPOINT_SPLIT_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                if (!call.status.isDriven) continue
                if (!PlaceNormalizer.samePlace(call.fromPlace, fromPlace)) continue
                if (PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                // 이미 경유지가 붙은 줄은 건드리지 않는다 — 합병을 두 번 해 경로가 틀어지지 않게
                if (call.viaPlace.isNotBlank()) continue
                if (PlaceNormalizer.samePlace(call.fromPlace, toPlace)) continue
                return call.copy(
                    fromPlace = call.fromPlace,
                    viaPlace = toPlace,
                    toPlace = call.toPlace
                )
            }
        }
        return null
    }

    /**
     * **경유콜이 화면마다 다른 구간으로 읽혔는지** — [VIA_CALL_WINDOW_MS] 안 (v1.0.68).
     *
     * 실기기 제보(2026-12-09 01:45~01:47, 로지D1~D3): `65,000원` 경유콜 하나가
     * `경)석촌동[노랑… → 안산원시동` · `석촌동 → 성곡동` · `석촌동 → 안산원시동` 으로 세 번 읽혀
     * `떴던 콜` 과 장부에 세 건으로 남았다.
     *
     * 합치는 조건:
     * - [VIA_CALL_WINDOW_MS](5분) 안 · 같은 프로그램 · 같은 금액
     * - [PlaceNormalizer.samePlace] 로 **같은 출발지** (`경)`·`[노랑…` 를 떼고 견준다)
     * - 도착지가 다르다 (같은 도착지면 위 1~7 규칙이 먼저 맞는다)
     * - 그리고 **한쪽에라도 경유 표시가 있다** — 경유지 칸이 있거나 `경)` 배지가 화면 글자에 있다.
     *   표시가 없는 두 콜(`정자동 → 수내역 45,000원` ↔ `정자동 → 역삼역 45,000원`)은 다른 콜이다.
     *   **v1.0.70** — `경)` 배지가 원문 300자 밖에 있어 [SeenCall.rawSnippet] 에서 잘렸어도,
     *   파서가 미리 판정한 [SeenCall.hasViaBadge] 와 새로 읽힌 콜의 `newViaBadge` 로 알아본다.
     *
     * 합칠 때의 경로는 **경유 표시가 있는 쪽**을 따른다 — 경유콜의 도착지가 최종 도착지다.
     * 다른 쪽의 도착지는 경유지 칸이 비었을 때만 경유지로 채워 넣는다 (`석촌동 → 성곡동 → 안산원시동`).
     */
    private fun findViaRouteTwin(
        programId: String,
        fromPlace: String,
        viaPlace: String,
        toPlace: String,
        amount: Int,
        now: Long,
        newRaw: String,
        newViaBadge: Boolean = false
    ): SeenCall? {
        if (amount <= 0) return null
        if (fromPlace.isBlank() || toPlace.isBlank()) return null
        val incomingScore = viaScore(fromPlace, viaPlace, newRaw, newViaBadge)
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_CAPTURED_AT} >= ? AND ${LedgerDb.C_PROGRAM_ID} = ? AND ${LedgerDb.C_AMOUNT} = ?",
            arrayOf((now - VIA_CALL_WINDOW_MS).toString(), programId, amount.toString()),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val call = c.toSeenCall()
                val existingScore = viaScore(call.fromPlace, call.viaPlace, call.rawSnippet, call.hasViaBadge)
                // 경유 표시가 어느 쪽에도 없는 콜은 합치지 않는다 — 같은 출발지·같은 요금의 다른 콜일 수 있다
                if (incomingScore <= 0 && existingScore <= 0) continue
                if (!PlaceNormalizer.samePlace(call.fromPlace, fromPlace)) continue
                // 같은 도착지는 위 1~7 규칙이 맡는다 — 여기서는 도착지가 갈린 경우만 본다
                if (PlaceNormalizer.samePlace(call.toPlace, toPlace)) continue
                // 경유 표시가 있는 쪽의 도착지가 최종 도착지다 (점수가 같으면 먼저 잡힌 줄을 지킨다)
                val keepIncoming = incomingScore > existingScore
                val from = (if (keepIncoming) fromPlace else call.fromPlace)
                    .let { PlaceNormalizer.stripLeadNoise(it).ifBlank { it } }
                var via = if (keepIncoming) viaPlace else call.viaPlace
                val to = if (keepIncoming) toPlace else call.toPlace
                val otherTo = if (keepIncoming) call.toPlace else toPlace
                // 경유지 칸이 비었으면 다른 쪽 도착지를 경유지로 채운다 — `석촌동 → 성곡동 → 안산원시동`
                if (via.isBlank() && otherTo.isNotBlank() &&
                    !PlaceNormalizer.samePlace(otherTo, to) &&
                    !PlaceNormalizer.samePlace(otherTo, from)
                ) {
                    via = otherTo
                }
                return call.copy(fromPlace = from, viaPlace = via, toPlace = to)
            }
        }
        return null
    }

    /**
     * 경유콜 표시 점수 — 경유지 칸이 있으면 2, `경)` 배지가 있으면 1. 둘 다면 3 (v1.0.68).
     *
     * 배지는 **저장된 원문**(300자에서 잘릴 수 있다)과 파서가 미리 판정한 [badge] 를 함께 본다 (v1.0.70).
     */
    private fun viaScore(fromPlace: String, viaPlace: String, raw: String, badge: Boolean = false): Int {
        var score = 0
        if (viaPlace.isNotBlank()) score += 2
        if (badge || PlaceNormalizer.hasViaBadge(fromPlace) || PlaceNormalizer.hasViaBadge(raw)) score += 1
        return score
    }

    fun recent(limit: Int = 60): List<SeenCall> {
        trimIfNeeded()
        return db.query(
            LedgerDb.T_SEEN_CALLS, null, null, null, null, null,
            "${LedgerDb.C_CAPTURED_AT} DESC", limit.toString()
        ).use { c -> c.mapCalls() }
    }

    /**
     * 목록을 두 갈래로 나누는 기준 —
     * `DRIVEN` 은 배차·운행 화면에서 잡힌 **잡은 콜**, `DROPPED` 는 오퍼 목록에서 스쳐간 **떴던 콜**.
     */
    enum class Kind {
        ALL, DRIVEN, DROPPED;

        fun matches(status: CallStatus): Boolean = when (this) {
            ALL -> true
            DRIVEN -> status.isDriven
            DROPPED -> !status.isDriven
        }
    }

    /** 검색어(구간·프로그램)와 기간으로 거른 목록 — 최신 순 */
    fun search(
        query: String = "",
        sinceMs: Long = 0L,
        kind: Kind = Kind.ALL,
        limit: Int = 200
    ): List<SeenCall> {
        trimIfNeeded()
        val where = StringBuilder("${LedgerDb.C_CAPTURED_AT} >= ?")
        val args = ArrayList<String>(listOf(sinceMs.toString()))
        when (kind) {
            Kind.DRIVEN -> {
                where.append(" AND ${LedgerDb.C_STATUS} IN (?, ?)")
                args.add(CallStatus.ASSIGNED.id)
                args.add(CallStatus.COMPLETED.id)
            }
            Kind.DROPPED -> {
                where.append(" AND ${LedgerDb.C_STATUS} NOT IN (?, ?)")
                args.add(CallStatus.ASSIGNED.id)
                args.add(CallStatus.COMPLETED.id)
            }
            Kind.ALL -> Unit
        }
        val q = query.trim()
        if (q.isNotEmpty()) {
            where.append(
                " AND (${LedgerDb.C_FROM} LIKE ? OR ${LedgerDb.C_TO} LIKE ? " +
                    "OR ${LedgerDb.C_VIA} LIKE ? OR ${LedgerDb.C_PROGRAM_LABEL} LIKE ?)"
            )
            repeat(4) { args.add("%$q%") }
        }
        return db.query(
            LedgerDb.T_SEEN_CALLS, null, where.toString(), args.toTypedArray(),
            null, null, "${LedgerDb.C_CAPTURED_AT} DESC", limit.toString()
        ).use { c -> c.mapCalls() }
    }

    fun byId(id: Long): SeenCall? =
        db.query(LedgerDb.T_SEEN_CALLS, null, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()), null, null, null)
            .use { c -> if (c.moveToFirst()) c.toSeenCall() else null }

    fun count(): Int =
        db.rawQuery("SELECT COUNT(*) FROM ${LedgerDb.T_SEEN_CALLS}", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    /**
     * 기간 안의 콜 수 — [kind] 로 `잡은 콜`·`떴던 콜` 한 칸만 셀 수 있다 (v1.0.48).
     *
     * 실기기 제보(2026-12-03 01:59): 오늘 탭 위쪽 카드가 `떴던 콜 35건` 을 보여 줬다.
     * 35 = 떴던 콜 상한 25 + 잡은 콜 상한 10 이다 — 카드가 **두 칸을 합쳐** 세고 있었다.
     * 이제 오늘 탭은 칸마다 따로 세어 `떴던 콜 25건 · 잡은 콜 10건` 처럼 보여 준다.
     */
    fun countSince(sinceMs: Long, kind: Kind = Kind.ALL): Int {
        val where = StringBuilder("${LedgerDb.C_CAPTURED_AT} >= ?")
        val args = arrayListOf(sinceMs.toString())
        when (kind) {
            Kind.DRIVEN -> {
                where.append(" AND ${LedgerDb.C_STATUS} IN (?, ?)")
                args.add(CallStatus.ASSIGNED.id)
                args.add(CallStatus.COMPLETED.id)
            }
            Kind.DROPPED -> {
                where.append(" AND ${LedgerDb.C_STATUS} NOT IN (?, ?)")
                args.add(CallStatus.ASSIGNED.id)
                args.add(CallStatus.COMPLETED.id)
            }
            Kind.ALL -> Unit
        }
        return db.rawQuery(
            "SELECT COUNT(*) FROM ${LedgerDb.T_SEEN_CALLS} WHERE $where",
            args.toTypedArray()
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    /** 오늘(영업일) 포착한 콜 수 — 오늘 탭 배너에 쓴다 (칸을 나눠 셀 수 있다, v1.0.48) */
    fun countSinceBusinessDay(
        cutoffHour: Int,
        now: Long = System.currentTimeMillis(),
        kind: Kind = Kind.ALL
    ): Int {
        val start = com.youngsu.daeriledger.util.BizTime.businessDayRange(
            com.youngsu.daeriledger.util.BizTime.businessDayOf(now, cutoffHour),
            cutoffHour
        ).first
        return countSince(start, kind)
    }

    /** 가장 최근에 잡힌 콜 — 미니 팝업·오늘 탭 배너의 미리보기 */
    fun latest(): SeenCall? = recent(1).firstOrNull()

    /** 한 칸([kind])에서 가장 최근에 잡힌 콜 — 오늘 탭 배너의 미리보기 (v1.0.48) */
    fun latest(kind: Kind): SeenCall? = search(sinceMs = 0L, kind = kind, limit = 1).firstOrNull()

    // ------------------------------------------------------------ mapping

    private fun values(call: SeenCall): ContentValues = ContentValues().apply {
        put(LedgerDb.C_CAPTURED_AT, call.capturedAt)
        put(LedgerDb.C_PROGRAM_ID, call.programId)
        put(LedgerDb.C_PROGRAM_LABEL, call.programLabel)
        put(LedgerDb.C_FROM, call.fromPlace)
        put(LedgerDb.C_VIA, call.viaPlace)
        put(LedgerDb.C_TO, call.toPlace)
        put(LedgerDb.C_AMOUNT, call.amount)
        put(LedgerDb.C_SEEN_PAYMENT, call.payment.id)
        put(LedgerDb.C_SEEN_VIA_BADGE, if (call.hasViaBadge) 1 else 0)
        put(LedgerDb.C_STATUS, call.status.id)
        put(LedgerDb.C_PACKAGE, call.packageName)
        put(LedgerDb.C_AUTO_ENTERED, if (call.autoEntered) 1 else 0)
        put(LedgerDb.C_RIDE_ID, call.rideId)
        put(LedgerDb.C_DISMISSED, if (call.dismissed) 1 else 0)
        put(LedgerDb.C_RAW, call.rawSnippet)
        put(LedgerDb.C_ASSIGNED_AT, call.assignedAt)
        put(LedgerDb.C_COMPLETED_AT, call.completedAt)
        // v1.1.44 — 콜 고유 번호 토큰 (로지 `발주사 이용개시번호`·`오더번호`, 콜마너 `운행번호`)
        put(LedgerDb.C_EXTERNAL_KEY, call.externalKey)
        // v1.1.1 — 배차·완료 시점의 실제 GPS (있을 때만)
        if (call.fromLat == null) putNull(LedgerDb.C_FROM_LAT) else put(LedgerDb.C_FROM_LAT, call.fromLat)
        if (call.fromLng == null) putNull(LedgerDb.C_FROM_LNG) else put(LedgerDb.C_FROM_LNG, call.fromLng)
        if (call.toLat == null) putNull(LedgerDb.C_TO_LAT) else put(LedgerDb.C_TO_LAT, call.toLat)
        if (call.toLng == null) putNull(LedgerDb.C_TO_LNG) else put(LedgerDb.C_TO_LNG, call.toLng)
        // v1.1.19 — 콜이 떴던 순간의 내 위치와 출발지까지 거리 (둘 다 모르면 NULL)
        if (call.atLat == null) putNull(LedgerDb.C_AT_LAT) else put(LedgerDb.C_AT_LAT, call.atLat)
        if (call.atLng == null) putNull(LedgerDb.C_AT_LNG) else put(LedgerDb.C_AT_LNG, call.atLng)
        if (call.distanceM == null) putNull(LedgerDb.C_DISTANCE_M) else put(LedgerDb.C_DISTANCE_M, call.distanceM)
    }

    /**
     * **콜이 떴던 순간의 내 위치**를 채운다 (v1.1.19).
     *
     * 같은 콜을 화면 갱신으로 다시 읽었는데 예전 줄에 위치가 비어 있을 때(권한을 늦게 켰거나
     * fix 가 없던 순간) 한 번만 채워, 다음 목록·미니 팝업에서 거리를 계산할 수 있게 한다.
     */
    fun updateAtLocation(id: Long, lat: Double, lng: Double) {
        val v = ContentValues().apply {
            put(LedgerDb.C_AT_LAT, lat)
            put(LedgerDb.C_AT_LNG, lng)
        }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
    }

    /**
     * **출발지까지 거리(미터)** 를 저장한다 (v1.1.19) — 워커 스레드에서 계산한 값의 캐시다.
     *
     * 0 은 "계산해 봤지만 출발지를 못 찾음" 이라는 뜻이다 — 목록을 열 때마다 같은 지명으로
     * 지오코딩을 다시 타지 않게 구분해 둔다 (null 은 아직 계산 안 함).
     */
    fun updateDistanceM(id: Long, meters: Int) {
        val v = ContentValues().apply { put(LedgerDb.C_DISTANCE_M, meters.coerceAtLeast(0)) }
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
    }

    /** 거리를 아직 계산하지 않은 콜 — 내 위치는 있고 distance_m 이 비어 있는 새 기록 (v1.1.19) */
    fun needingDistance(limit: Int = 200): List<SeenCall> =
        db.query(
            LedgerDb.T_SEEN_CALLS, null,
            "${LedgerDb.C_DISTANCE_M} IS NULL AND ${LedgerDb.C_AT_LAT} IS NOT NULL " +
                "AND ${LedgerDb.C_AT_LNG} IS NOT NULL",
            null, null, null, "${LedgerDb.C_CAPTURED_AT} DESC", limit.toString()
        ).use { c -> c.mapCalls() }

    /** GPS 좌표만 따로 채운다 — 배차/완료 순간의 마지막 알려진 위치 (v1.1.1) */
    fun updateGps(
        id: Long,
        fromLat: Double? = null,
        fromLng: Double? = null,
        toLat: Double? = null,
        toLng: Double? = null
    ) {
        val v = ContentValues()
        if (fromLat != null && fromLng != null) {
            v.put(LedgerDb.C_FROM_LAT, fromLat)
            v.put(LedgerDb.C_FROM_LNG, fromLng)
        }
        if (toLat != null && toLng != null) {
            v.put(LedgerDb.C_TO_LAT, toLat)
            v.put(LedgerDb.C_TO_LNG, toLng)
        }
        if (v.size() == 0) return
        db.update(LedgerDb.T_SEEN_CALLS, v, "${LedgerDb.C_ID} = ?", arrayOf(id.toString()))
    }

    private fun Cursor.mapCalls(): List<SeenCall> {
        val out = ArrayList<SeenCall>(count)
        while (moveToNext()) out.add(toSeenCall())
        return out
    }

    private fun Cursor.toSeenCall(): SeenCall = SeenCall(
        id = getLong(getColumnIndexOrThrow(LedgerDb.C_ID)),
        capturedAt = getLong(getColumnIndexOrThrow(LedgerDb.C_CAPTURED_AT)),
        programId = getString(getColumnIndexOrThrow(LedgerDb.C_PROGRAM_ID)),
        programLabel = getString(getColumnIndexOrThrow(LedgerDb.C_PROGRAM_LABEL)).orEmpty(),
        fromPlace = getString(getColumnIndexOrThrow(LedgerDb.C_FROM)).orEmpty(),
        viaPlace = getString(getColumnIndexOrThrow(LedgerDb.C_VIA)).orEmpty(),
        toPlace = getString(getColumnIndexOrThrow(LedgerDb.C_TO)).orEmpty(),
        amount = getInt(getColumnIndexOrThrow(LedgerDb.C_AMOUNT)),
        payment = PaymentType.from(getString(getColumnIndexOrThrow(LedgerDb.C_SEEN_PAYMENT))),
        hasViaBadge = getInt(getColumnIndexOrThrow(LedgerDb.C_SEEN_VIA_BADGE)) == 1,
        status = CallStatus.from(getString(getColumnIndexOrThrow(LedgerDb.C_STATUS))),
        packageName = getString(getColumnIndexOrThrow(LedgerDb.C_PACKAGE)).orEmpty(),
        autoEntered = getInt(getColumnIndexOrThrow(LedgerDb.C_AUTO_ENTERED)) == 1,
        rideId = getLong(getColumnIndexOrThrow(LedgerDb.C_RIDE_ID)),
        dismissed = getInt(getColumnIndexOrThrow(LedgerDb.C_DISMISSED)) == 1,
        rawSnippet = getString(getColumnIndexOrThrow(LedgerDb.C_RAW)).orEmpty(),
        // v1.1.1 — 배차·완료 시각. 예전에 모은 줄은 0(모름)으로 읽힌다
        assignedAt = getLong(getColumnIndexOrThrow(LedgerDb.C_ASSIGNED_AT)),
        completedAt = getLong(getColumnIndexOrThrow(LedgerDb.C_COMPLETED_AT)),
        fromLat = getDoubleOrNull(LedgerDb.C_FROM_LAT),
        fromLng = getDoubleOrNull(LedgerDb.C_FROM_LNG),
        toLat = getDoubleOrNull(LedgerDb.C_TO_LAT),
        toLng = getDoubleOrNull(LedgerDb.C_TO_LNG),
        // v1.1.19 — 콜이 떴던 순간의 내 위치·출발지까지 거리. 예전에 모은 줄은 null(모름)로 읽힌다
        atLat = getDoubleOrNull(LedgerDb.C_AT_LAT),
        atLng = getDoubleOrNull(LedgerDb.C_AT_LNG),
        distanceM = getIntOrNull(LedgerDb.C_DISTANCE_M),
        // v1.1.44 — 콜 고유 번호. 예전에 모은 줄·번호를 못 읽은 화면은 빈 글자
        externalKey = getStringOrEmpty(LedgerDb.C_EXTERNAL_KEY)
    )

    /** 칸이 없거나 NULL 이면 빈 글자 — 업그레이드 중간 상태에도 읽기가 깨지지 않게 */
    private fun Cursor.getStringOrEmpty(column: String): String {
        val index = getColumnIndex(column)
        if (index < 0) return ""
        return if (isNull(index)) "" else (getString(index) ?: "")
    }

    private fun Cursor.getIntOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun Cursor.getDoubleOrNull(column: String): Double? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getDouble(index)
    }
}
