package com.youngsu.daeriledger.auto

import com.youngsu.daeriledger.data.CallExternalKey
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.PlaceNormalizer

/** 콜 앱 화면에서 읽어 낸 한 건의 콜 */
data class ParsedCall(
    val fromPlace: String,
    val viaPlace: String = "",
    val toPlace: String,
    /** 예상요금(원) — 화면에 없으면 0 */
    val amount: Int = 0,
    /**
     * 결제 수단 — 화면의 `후불`·`카드`·`포인트`, 또는 `법인`·`법/`·`법]` 표시가 있으면 [PaymentType.CARD](후불),
     * `현금`·`선불`·`계좌` 이거나 표시가 아예 없으면 [PaymentType.CASH] (v1.0.55 · v1.0.58).
     * 현금 표시가 법인 표시보다 이긴다.
     */
    val payment: PaymentType = PaymentType.CASH,
    /**
     * 이 화면에 결제 표시(`현금`·`후불`·`카드`·`P`·`법인`·`현금 0원`·`예상 후불요금`)가 **실제로 있었는지** (v1.0.69).
     *
     * `false` 면 [payment] 는 표시가 없어서 나온 기본값(현금)일 뿐이라, 먼저 읽어 둔 결제 방식을 지우면 안 된다.
     * 콜 목록·배차 표에는 결제 칸이 없고 바로 이어진 배차 상세에만 있는 경우가 많다.
     */
    val paymentKnown: Boolean = false,
    val status: CallStatus = CallStatus.UNKNOWN,
    /**
     * **이 카드에도 `잡은 콜` 임을 밝히는 글자가 있었는지** (v1.1.21).
     *
     * `취소요청`(+`완 료[초]`·`대 기`), `운행중`, `배차완료`, `접수내역확인`, `고객에게전화`·`완료보고`
     * 같은 **배차 뒤 화면에만 나오는 글자**다 ([hasExplicitDispatchMark]).
     * 대구시민·대구사랑처럼 `오더` 목록·내역 목록이 배차 화면과 비슷하게 그려지는 앱은
     * 이 표시가 있을 때만 `잡은 콜`로 본다 — [CallIntake] 가 프로그램별로 가른다.
     */
    val dispatchMarked: Boolean = false,
    /**
     * 이 카드의 **잘리기 전 원문**에 경유 콜 표시(`경)`)가 있었는지 (v1.0.70).
     *
     * [snippet] 은 300자에서 잘리므로, 화면 아래쪽에 붙은 `경)` 배지가 잘려 나가면
     * 저장된 줄만 보고는 경유콜임을 알 수 없다. 그래서 판정을 미리 해 두고
     * [com.youngsu.daeriledger.data.SeenCallStore] 의 경유콜 병합에도 함께 넘긴다.
     */
    val hasViaBadge: Boolean = false,
    /**
     * **콜 고유 번호 토큰** — 같은 콜을 시간 창과 무관하게 가려내는 열쇠 (v1.1.44).
     *
     * 로지 `상세완료정보`·`상세배차정보` 의 `발주사 이용개시번호`·`오더번호`(`logi:launch:…`·`logi:order:…`),
     * 콜마너 상세의 `운행번호`·`카카오 ID`(`cm:ride:…`·`cm:kakao:…`). 없으면 빈 글자다.
     * 여러 토큰은 [CallExternalKey.SEPARATOR] 로 이어 둔다.
     */
    val externalKey: String = "",
    /** 읽어 낸 글자들 — 저장·디버깅용 */
    val rawTexts: List<String> = emptyList()
) {
    val routeLabel: String
        get() = listOf(fromPlace, viaPlace, toPlace)
            .filter { it.isNotBlank() }
            .joinToString(" → ")

    val snippet: String
        get() = rawTexts.joinToString(" · ").take(300)
}

/**
 * 대리기사 앱 콜 화면 파서 — 화면의 글자들만 보고 출발지·도착지·경유지·금액·상태를 뽑아낸다.
 *
 * 안드로이드에 붙지 않은 순수 함수라서 단위 테스트로 규칙을 고정할 수 있다.
 * 여러 앱(카카오T 대리·티맵 대리·로지·콜마너·핸들포유·호출앱기사 …)의 콜 카드가 조금씩 다르게 그려져도
 * 아래 길로 같은 결과를 낸다.
 *
 * 1. **화살표 줄**: `강남역 → 역삼역`, `정자동 ▶ 수내역` 처럼 한 줄에 구간이 다 있는 경우
 * 2. **이름표 줄**: `출발`/`출발지`/`픽업` 다음 줄이 출발지, `도착`/`도착지`/`목적지` 다음 줄이 도착지
 *    (`출발: 강남역` 처럼 한 줄에 붙어 있어도 읽는다)
 * 3. **이름표 없는 두 줄**: 화살표도 이름표도 없이 장소처럼 보이는 두 줄이 붙어 있고 가까운 곳에 요금이 있으면 구간
 * 4. **여러 콜 카드**: 한 화면에 카드가 여러 개 떠 있으면 [parseAll] 이 카드마다 한 건씩 뽑는다
 *
 * 금액은 앱마다 표기가 다르다 (v1.0.36):
 * - `45,000원` · `4.5만원` · `36,000P` · `36,000 포인트` — 그대로
 * - `40ⓚ` · `45k` — 천원 단위 → `40,000` · `45,000`
 * - `3.0` · `2.5` — 소수점 한 자리 단독(거리 단위 없음) → 만원 단위 → `30,000` · `25,000`
 * - `45` · `120` — 쉼표·원·k 가 없는 2~3자리 정수가 요금 이름표 옆이나 구간 줄 곁에 있으면 천원 단위
 *   → `45,000` · `120,000`
 * - `25,000` — 쉼표가 찍힌 숫자는 `원` 이 없어도 금액 (지갑 잔액·전화번호·날짜는 제외)
 *
 * 상태(떴던 콜 / 배차 / 운행 완료)는 화면에 보이는 낱말로 판단한다.
 * **대기 오더 목록**(`오더` 목록의 `거부오더`·`근처기사님수`·`수락`·`자동배차`)의 글자가 콜 카드 곁에 있으면
 * `배차`·`운행` 낱말이 섞여 있어도 절대 `배차`/`운행 완료`로 올리지 않는다 —
 * 실기기에서 로지분할의 `오더` 탭 콜이 `잡은 콜`로 올라가던 문제 (v1.0.36).
 * 아무 낱말도 없으면 **떴던 콜**로 둔다 — 자동 입력은 배차·운행 완료일 때만 하므로 안전한 쪽이다.
 *
 * **공지·안내 문구는 콜이 아니다 (v1.0.38).** 실기기에서 `KB → 로지렌트 건당 대리보험사용자`,
 * `전체화면 → 분할상태에서 콜마너 전체화면으로 표…` 같은 앱 공지·보험·사용법 안내가 화살표(`→`)
 * 때문에 콜로 잡혀 `오늘 운행` 에 저절로 등록됐다. [NOTICE_WORDS] 가 들어간 줄은 구간으로도
 * 장소로도 읽지 않는다.
 *
 * **`배차` 표는 같은 화면에 `오더` 목록이 있어도 따로 읽는다 (v1.0.39).** 실기기 `로지분할` 은 창이
 * 셋이라 한 창은 `배차` 탭(`출발지 | 도착지 | 요금`), 다른 창은 `오더` 탭(`탐색`·`자동배차`·화살표 카드)이다.
 * 접근성 서비스가 창 글자를 한 줄로 합쳐 넘기면 `오더` 낱말 때문에 표가 통째로 `떴던 콜` 이 됐다.
 * 이제는 표 머리(`출발지 → 도착지 → 요금`) 아래 행을 **항상** 한 건 더 뽑아 `배차` 로 두고,
 * 같은 화면의 화살표 카드는 그대로 `떴던 콜` 로 남긴다. 표의 `요금` 칸(`70` → 70,000원)은
 * 출발지 글자 속 `30k` 같은 표기보다 먼저 쓴다.
 *
 * **`오더 | 배차 | 완료` 탭만 보고 배차로 올리지 않는다 (v1.0.38).** v1.0.36 은 카드가 하나뿐인
 * 탭 화면을 배차 상세로 인정했는데, 로지 3단 분할처럼 창마다 카드가 하나씩 남는 화면에서
 * **잡지 않은 오더가 `잡은 콜`·자동 입력**으로 올라갔다 (사용자: `"잡은 콜로 떴는데, 난 잡지 않았거든"`).
 * 이제는 표 머리로 가른다 —
 * - `오더` 목록: `거리 | 출발지 | 도착지` 머리 + `탐색`·`기본순서`·`자동배차` 단추 → 무조건 `떴던 콜`
 * - `배차`·`완료` 목록: `출발지 | 도착지 | 요금` 머리, 또는 `상세보기`·`길안내` 같은 운행 중 단추 → `배차`
 *
 * 오더 목록 줄에는 출발 시각(`20:20출`)이 출발지 앞에 붙는다. 그대로 두면 같은 콜이 팝업 화면에서 온
 * `금곡동 식구` 와 다른 줄로 갈라져 `잡은 콜` 에 네 건씩 쌓이므로 [TIME_TAG] 로 떼어 낸다.
 *
 * **v1.0.42 — 실기기 `로지분할(D1)` `배차` 탭 표 행.**
 *
 * 화면: `출발지 | 도착지 | 요금` 머리 아래 `=역북동명돈` · `[2:53]남사읍완장리이편한세` · `40`.
 * 이 행이 `잡은 콜`·`떴던 콜` 어디에도 들어오지 않았다. 세 갈래로 보완한다.
 *
 * 1. **칸 앞 기호·시각 표기를 떼어 낸다** — `=`(배차 표시), `[2:53]`(접수·출발 시각 배지)
 *    를 [cleanPlace] 가 지운다. 그래야 `역북동명돈` 이 팝업·목록에서 온 같은 곳과 한 줄로 묶인다.
 * 2. **머리 글자를 못 읽어도 표를 찾는다** — 접근성 트리에서 칸 이름이 `출발지 ▼`(정렬 표시)처럼
 *    붙어 오거나, 세 칸이 `출발지 도착지 요금` 한 줄로 합쳐 오거나, `출발지`·`도착지` 가
 *    앞쪽 오더 머리와 겹쳐 `요금` 만 남는 경우를 [fareHeaderIndex] 가 모두 머리로 본다.
 * 3. **머리가 아예 없어도 행을 읽는다** — `오더 | 배차 | 완료` 탭 화면(`오더` 목록 단추는 없음)에서
 *    장소 두 줄 + 두 자리·세 자리 요금 한 줄이 붙어 있으면 [unheadedTableDrafts] 가 표 행으로 본다.
 *    (`오더` 탭은 `거리` 머리·`탐색`·`자동배차` 가 있어 이 길로 오지 않는다)
 *
 * **`예약콜 리스트 → 정렬옵션` 은 콜이 아니다 (v1.0.42).** 카카오T 대리의 메뉴 글자가 `→` 로 이어져
 * `02:49` 가짜 콜(금액 `-`)로 `떴던 콜` 에 쌓였다. [NOISE_CONTAINS] 에 메뉴 문구를 넣어 막는다.
 *
 * **v1.0.64 — 설정 창·안내 문구가 콜이 되지 않게 (실기기 캡처 `51316`·`51330`, 2026-12-06).**
 * - 로지·로지분할의 `자배 도착지설정`(자동배차 지역 설정) 창이 `강남/서초,하남/광주/성남, → 자배 도착지설정`
 *   이라는 콜로 `떴던 콜` 에 쌓였다 — [AUTO_REGION_SETTING_WORDS] 로 화면째 막는다.
 * - 티맵 대리의 `등록된 차량정보가…` 안내 문구가 출발지로 들어가 가짜 운행이 장부에 등록됐다 —
 *   [NOTICE_WORDS] 에 넣어 장소로 읽지 않는다.
 *
 * **v1.0.66 — 서술어 어미·공지 화면이 콜이 되지 않게 (실기기 캡처 `51508`·`51512`·`51520`, 2026-12-08).**
 * - 카카오T `배정 완료` 화면 아래 안내문 `출발지에 도착하시면 도착완료 해주세요.` 가 행정구역 `면`
 *   ([ADDRESS_PATTERN])으로 끝나 장소로 읽혔다 — `20:06 도착하시면 → 정자동 110,000원` 이
 *   110,000원 후불을 **한 건 더** 만들었다. [VERB_IF_ENDING]·[SENTENCE_ENDINGS] 로 서술어로 끝나는
 *   줄은 장소로 쓰지 않고([isSentenceLike]), `도착하시면`·`도착완료`·`해주세요` 를 [NOISE_CONTAINS] 에 넣는다.
 * - 카카오T **공지사항** 창(`카카오 T 대리팀입니다`·`연말 이벤트 진행 안내`)은 콜 화면이 아니다 —
 *   [isNoticeScreen] 이 화면째 막는다 (콜 카드의 이름표·수락 단추가 함께 보이면 그 콜은 살린다).
 * - 콜마너분할 `떴던 콜` 의 정렬 칩 `최신` 이 도착지로 잡혔다 — [NOISE_EXACT] 에 넣는다.
 *
 * **v1.0.74 — 거리·요금 칸이 도착지가 되지 않게 (실기기 2026-12-09 21:15·21:16).**
 * 콜마너 배차 상세에서 도착지 칸 값이 비어 있던 순간, 그 자리에 올라온 거리 칸 이름
 * `경로거리 : 20.6km (예상소요시간 : 22분)` 과 요금 배지 `50K` 가 도착지로 읽혔다.
 * 장부에 `청담동 → 경로거리` · `청담동105-4 → 50K` 가짜 콜이 각 50,000원으로 들어갔다.
 * - 거리·소요시간 이름표로 시작하는 줄([isDistanceLabelLine])과 `숫자+K` 요금 표기([FARE_K_TOKEN])는
 *   [isPlaceLike] 가 장소로 보지 않는다. (`50K` 는 두세 글자 영숫자라 길이·글자 조건을 그냥 통과했다)
 * - 진짜 도착지가 없는 화면은 콜을 만들지 않는다 — 가짜 도착지로 장부를 채우지 않는다.
 * - `요금 50K`·`후불35K` 같은 요금 칸의 금액 읽기는 그대로다.
 *
 * **v1.1.15 — 로지 `상세배차정보`·`상세완료정보` 는 전용 규칙으로만 읽는다 (사용자: `"로지는여기만보면될듯해"`).**
 * 이 두 화면이 보이면 아래 일반 규칙을 타지 않고 [logiDetailCall] 로만 콜을 만든다 — 지명은 `출발지`·`도착지`
 * 칸의 값만 쓰고 `메모`·`적요`·단추(`출발지 도착 연기`·`운행시작연기`)는 지명에서 뺀다
 * (2026-12-14 21:12 제보: `출발지 도착 연기` 가 `출발지` 이름표로 읽혀 `연기 → 별내동` 가짜 콜).
 * 결제는 반대로 `고객`·`메모`·`적요` 글자로 가른다(`■법인후불/`·`{후불25,000…}` → 후불, 굿서비스 콜은 현금 표기가 없으면 후불).
 * 위아래 스크롤로 반쪽만 오는 화면은 [LogiDetailHold] 가 이어 붙이고, 칸 이름표 없이 `구간 + 요금` 만 있는
 * 상세 화면(실기기 `51655`)은 메모·적요·단추를 덜어 낸 줄로 다시 본다.
 *
 * **v1.1.20 — 대구시민·대구사랑: 오더 목록 표와 `배차 확인` 팝업은 잡은 콜이 아니다 (실기기 `53155`~`53158`).**
 * 사용자: `"안잡혔는데잡힌다네 대구프로그램"`, `"확인누르고가야잡히는거로하면좋을듯"`,
 * `"이건대구사랑 이거도 누른다음에사게"`.
 * - `오더` 목록의 표 머리는 **네 칸**(`거리 | 출발지 | 도착지 | 요금`)이다 — 예전에는 이것이 `배차` 표 머리
 *   (`출발지 | 도착지 | 요금`)와 겹쳐 보여 첫 행이 `잡은 콜` 로 올라가고, 구분 칸 `개인` 이 출발지로 읽혔다.
 *   이제 [orderTableHeaderAt] 이 네 칸 머리를 오더 목록으로 알아보고, 그 행은 [orderTableDrafts] 가
 *   요금 칸(`1.4K`)까지 붙여 `떴던 콜` 로만 남긴다.
 * - `배차 확인` 팝업(`확인` 을 누르기 전)은 팝업 글자만으로 판단해 **언제나 `떴던 콜`** 이고, 요금은
 *   지갑 잔액이 아니라 `예상요금` 이다. 팝업 머리는 `배차 확 인` 처럼 벌어져 와도 찾는다.
 * - 표 요금 칸의 **소수점 `K`** 는 만원 단위다 — `1.4K` = 14,000원 (예전에는 `4K` 로 읽어 4,000원).
 */
object CallScreenParser {

    /** 출발지 이름표 */
    private val FROM_LABELS = listOf("출발지", "출발", "픽업지", "픽업", "승차지", "승차", "탑승지", "고객위치")

    /** 도착지 이름표 */
    private val TO_LABELS = listOf("도착지", "도착", "하차지", "하차", "목적지", "행선지")

    /** 경유지 이름표 */
    private val VIA_LABELS = listOf("경유지", "경유")

    /**
     * 경유지 줄 앞에 붙는 글머리 기호 (v1.1.39) — 티맵 배차 화면은 `• 경유지1: 죽전동` 처럼
     * 출발·경유지·도착 줄 앞에 `◦`·`•`·`·`·`-` 를 붙여 그린다.
     * 이 기호가 있으면 경유지 이름표가 줄 머리에 오지 않아 일반 규칙이 경유지를 출발지·도착지로 읽었다.
     */
    private const val VIA_BULLET = "[•◦·-]"

    /**
     * 번호가 붙은 경유지 이름표 줄 (v1.1.38) — 티맵 대리 `경유지1: 구갈동 엘리트빌`.
     * `경유지1:` 은 숫자 때문에 [LABEL_INLINE] 의 이름표에 걸리지 않아 도착지로 읽히곤 했다.
     * v1.1.39 — 앞에 붙은 글머리 기호(`• 경유지1: …`)도 받는다.
     */
    private val VIA_LINE = Regex("""^\s*$VIA_BULLET?\s*(?:경유지|경유)\s*(?:(\d+)\s*[:：)]?|[:：)])\s*(.*)$""")

    /** 번호가 붙은 경유지 한 줄 — `경유지1 …` (v1.1.38) */
    private val VIA_NUMBERED_LINE = Regex("""^\s*$VIA_BULLET?\s*(?:경유지|경유)\s*\d+\s*[:：)]?\s*(.+)$""")

    /** 이름표만 있는 경유지 줄 — `경유지1` · `경유지` (v1.1.38) */
    private val VIA_LABEL_ONLY = Regex("""^\s*$VIA_BULLET?\s*(?:경유지|경유)\s*\d*\s*$""")

    /** 장소 앞에 붙은 번호 경유지 이름표 — `경유지1: 구갈동 엘리트빌` → `구갈동 엘리트빌` (v1.1.38) */
    private val VIA_NUMBERED_PREFIX = Regex("""^\s*$VIA_BULLET?\s*(?:경유지|경유)\s*\d+\s*[:：)]\s*""")

    private val ALL_LABELS = (FROM_LABELS + TO_LABELS + VIA_LABELS).toSet()

    /** 콜 카드에 늘 있는 수락/받기 단추 */
    private val ACCEPT_WORDS = setOf("수락", "받기", "콜받기", "수락하기", "잡기")

    /** 화면에 이 낱말이 있으면 `운행 완료` */
    private val COMPLETED_WORDS = listOf(
        "운행완료", "운행 완료", "운행종료", "운행 종료", "결제완료", "결제 완료",
        "정산완료", "정산 완료", "하차완료", "하차 완료", "운행이 완료"
    )

    /**
     * **배차가 확정되어 운행 중인 화면**의 문구 (v1.0.38 — 실기기 카카오T·티맵·콜마너).
     *
     * 이 낱말들은 **`콜 취소` 단추보다 세다** — 티맵 배차 화면에는 오른쪽 위에 `콜 취소` 가 늘 있는데,
     * 그것 때문에 잡은 콜이 `떴던 콜` 로 내려가면 안 된다.
     * (`콜이 취소되었습니다`·`배차 취소` 처럼 **결과**를 알리는 말만 [DROPPED_WORDS] 로 본다)
     */
    private val DRIVING_WORDS = listOf(
        // 카카오T 대리 잡은 콜
        "고객과 통화", "고객과 메시지", "고객과 만날 장소 길찾기", "고객에게 위치정보가 공유됩니다",
        "운행 시작 전", "운행시작전", "손님과 통화", "손님에게 전화",
        // 티맵 대리 잡은 콜
        "출발지로 이동", "고객에게 도착알림", "도착알림", "지도로 위치보기", "고객과의 대화",
        // 콜마너 잡은 콜
        "고객전화", "고객위치", "출도경로",
        // 여러 앱에 흔한 진행 중 단추
        "대화하기", "전화하기", "길안내", "길찾기"
    )

    /** 화면에 이 낱말이 있으면 `배차` */
    private val ASSIGNED_WORDS = listOf(
        "배차완료", "배차 완료", "배차되었", "배차됨", "운행중", "운행 중", "운행시작",
        "탑승완료", "탑승 완료", "픽업완료", "픽업 완료", "고객탑승", "고객 탑승", "출발합니다",
        // 콜마너 빨간 토스트가 `운행시작 >` 단추를 덮은 순간 (v1.0.59 · 실기기 2026-12-05 20:16).
        // 이때 화면 글자에는 `운행시작` 이 남지 않고 안내 문장만 읽힌다 — 잡은 콜로 유지한다
        "운행 시작을 눌러야", "운행시작을 눌러야"
    ) + DRIVING_WORDS

    /**
     * **취소 결과**를 알리는 글자 (v1.0.38) — 배차가 취소된 뒤에 뜬다.
     * `콜 취소`(티맵 배차 화면의 단추)는 여기 넣지 않는다 — 그 단추는 운행 중에도 늘 있다.
     *
     * **`배차 취소` 도 여기 넣지 않는다 (v1.0.48).** 콜마너 상세 화면은 잡은 콜 아래에
     * `배차 취소` **단추**를 늘 그려 둔다 (실기기 2026-12-03 01:14 — `운행 상태 운행시작`).
     * 이 단추를 취소 결과로 읽으면 방금 잡은 콜이 `떴던 콜` 로 내려가 자동 등록도 되지 않는다.
     * 단추 글자만 있는 화면은 아래 `statusFor` 의 기본값(`떴던 콜`)으로 남으므로 안전하다.
     */
    private val CANCEL_RESULT_WORDS = listOf(
        "콜이 취소", "콜 취소되었", "배차가 취소", "취소되었습니다", "취소됨"
    )

    /** 화면에 이 낱말이 있으면 `떴던 콜`(지나갔거나 취소된 콜) */
    private val DROPPED_WORDS = listOf(
        "배차취소", "배차 취소", "콜취소", "콜 취소", "취소됨", "취소되었",
        "지나간", "놓친", "마감", "다른 기사", "이미 배차", "만료"
    )

    /**
     * **누르는 단추일 뿐, 콜의 상태를 정하지 않는 글자** (v1.0.48) — `배차 취소`.
     *
     * 콜마너 상세 화면은 잡은 콜 아래에 `배차 취소` 단추를 늘 그려 두고, 같은 화면에
     * `운행 상태 운행시작` 이 함께 있다 (실기기 2026-12-03 01:14). 이 단추를 취소 **결과**로 읽으면
     * 방금 잡은 콜이 `떴던 콜` 로 내려가 자동 등록도 되지 않는다. 그래서 [CANCEL_RESULT_WORDS] 에서 빼고,
     * `배차 표` 행처럼 단추가 아닌 자리의 글자는 그대로 [DROPPED_WORDS] 로 걸러 내도록 두었다.
     * 잡은 콜 상세 화면의 단추라는 표시([DETAIL_WORDS]: `운행시작`·`길안내` …)가 함께 보일 때만
     * `statusFor` 가 `배차` 로 본다.
     */
    private val CANCEL_BUTTON_WORDS = listOf("배차 취소", "배차취소")

    /**
     * **대기 오더 목록**의 글자 — 이 낱말이 콜 카드 곁에 있으면 그 콜은 아직 잡지 않은 오더다.
     * `배차`·`운행` 낱말이 같은 화면에 섞여 있어도 이쪽이 이긴다 (v1.0.36 실기기 로지분할).
     */
    private val WAITING_WORDS = listOf(
        "거부오더", "거부 오더", "근처기사님수", "근처 기사님수", "오더목록", "오더 목록",
        "콜받기", "수락", "거절", "받기",
        // v1.0.38 — 로지 3단 분할 `오더` 목록의 `자동배차` 단추. 잡은 콜(배차 탭)에는 없다
        "자동배차", "자동 배차"
    )

    /**
     * **단추 글자만으로 대기 오더인 낱말** (v1.0.44) — 줄 전체가 이 글자일 때만 대기 오더로 본다.
     *
     * 예전에는 `받기` 를 줄 안에서 찾기만 해도 대기 오더로 봤다. 그래서 잡은 콜 화면의
     * `도착알림 받기` 처럼 **받기로 끝나는 안내 단추**가 있으면 잡은 콜이 `떴던 콜` 로 내려갔다
     * (사용자: `"잡은 콜로 떴는데"`). 이제 `받기`·`수락` 은 그 줄이 단추 하나일 때만 대기 오더다.
     */
    private val WAITING_BUTTON_WORDS = setOf("수락", "수락하기", "거절", "받기", "콜받기")

    /**
     * **잡은 콜 상세 화면에만 있는 단추** (v1.0.38).
     *
     * `오더 | 배차 | 완료` 탭은 오더 목록·배차 목록·상세가 모두 같은 탭 줄을 그리기 때문에
     * 탭만으로는 어느 화면인지 알 수 없다. 그래서 탭 화면에서 카드가 하나뿐이어도
     * 이 단추가 함께 보일 때만 `배차` 로 인정한다 — 잡지 않은 오더를 `잡은 콜` 로 올리지 않는 쪽이 안전하다.
     */
    private val DETAIL_WORDS = listOf(
        "상세보기", "상세 보기", "운행시작", "운행 시작", "길안내", "길 안내",
        "도착안내", "도착 안내", "정산하기"
    )

    /**
     * **대구사랑·대구시민 `오더상세` 의 잡은 콜 단추 세 개** (v1.0.56 — 실기기 캡처 4장).
     *
     * 화면 아래에 `취소요청` · `완 료[587초]` · `대 기` 가 나란히 있는 화면은 **이미 배차된 잡은 콜**이다
     * (대구사랑 `신천역4 → 서재메가태왕아너스`, 대구시민 `성당동한일병원 → 서변동`).
     * 반대로 `확 정` · `취소 2초`(떴던 콜)나 `배차 확인` 팝업(`취소`·`확인`)에는 `취소요청` 이 없다.
     * `취소요청` 하나로는 부족하다 — `완료[...초]` 나 `대기` 단추가 **함께** 있어야 잡은 콜로 본다.
     */
    private val CANCEL_REQUEST_WORDS = listOf("취소요청", "취소 요청")

    /** 잡은 콜 상세의 완료 단추 — `완료`, `완 료[587초]` (띄어쓰기·남은 초가 붙어도) */
    private val COMPLETE_BUTTON = Regex("""^완\s*료\s*(?:\[\s*\d+\s*초\s*\])?$""")

    /** 잡은 콜 상세의 대기 단추 — `대기`, `대 기` */
    private val WAIT_BUTTON = Regex("""^대\s*기$""")

    /**
     * 화면이 **배차가 끝난 잡은 콜 상세**인지 — `취소요청` 과 (`완료[...초]` 또는 `대기`) 가 함께 보일 때.
     * 줄 안에서 찾는 낱말([ASSIGNED_WORDS]·[DROPPED_WORDS])과 달리 **단추 하나짜리 줄**만 본다.
     */
    private fun isAcceptedDetail(texts: List<String>): Boolean {
        var cancelRequest = false
        var other = false
        texts.forEach { raw ->
            val text = clean(raw)
            when {
                CANCEL_REQUEST_WORDS.any { text.contains(it) } -> cancelRequest = true
                COMPLETE_BUTTON.matches(text) || WAIT_BUTTON.matches(text) -> other = true
            }
        }
        return cancelRequest && other
    }

    /**
     * **배차가 끝난 화면에만 나오는 글자** (v1.1.21) — 대구시민·대구사랑 게이트.
     *
     * 사용자 제보(2026-12-16 01:50·02:27·02:31): `대구시민`·`대구사랑` 은 `오더` 목록과 `당일내역` 목록을
     * 카드처럼 그려서, 목록 줄이 `잡은 콜`로 올라가 장부에 자동 입력됐다 (`대구역 → 옥포이진캐스빌 2.1K`).
     * 사용자는 두 번 지시했다 — `"확인누르고가야잡히는거로하면좋을듯"` · `"이건대구사랑 이거도 누른다음에사게"`.
     *
     * 그래서 이 앱들은 아래 글자가 화면에 있을 때만 `잡은 콜`로 인정한다.
     * - `취소요청` (+ `완 료[587초]`·`대 기`) — 이미 배차된 `오더상세` (v1.0.56)
     * - `운행중`·`운행 중`·`배차완료` — 배차가 확정된 상태
     * - `접수내역확인`·`고객에게전화`·`완료보고` — 대구세종(`세종연합`)의 접수 상세 (v1.0.57)
     *
     * `배차`·`완료` 탭 이름나 `배차 확인` 팝업의 글자는 여기에 넣지 않는다 — 아직 잡지 않은 화면이다.
     */
    fun hasExplicitDispatchMark(texts: List<String>): Boolean {
        if (isAcceptedDetail(texts)) return true
        if (isSejongDetail(texts)) return true
        return texts.any { raw ->
            val text = compact(raw)
            if (text.isEmpty()) return@any false
            EXPLICIT_DISPATCH_MARKS.any { text.contains(it.replace(" ", "")) }
        }
    }

    /**
     * **부분 트리(`event.source`)만으로 이 글이 스스로 한 장의 콜 카드인지** 판단하는 단서 (v1.1.32).
     *
     * `TYPE_WINDOW_CONTENT_CHANGED` 의 `event.source` 는 바뀐 노드 하나와 그 아래만 담는다.
     * 화면 전체와 달리 `배차`·`완료` 탭 이름이나 표 머리(`출발지 | 도착지 | 요금`)가 빠질 수 있어,
     * 이 단서가 없는 부분 트리는 [CallFastRead] 가 [CallIntake] 로 넘기지 않는다 —
     * 3단 분할 `배차` 탭 표 행의 조각이 `떴던 콜` 로 덮이지 않게.
     *
     * - 한 줄 안에 구간이 이어진 경우 (`정자동 → 역삼역`, `정자동 ~ 역삼역`, `정자동 - 역삼역`)
     * - `출발`·`도착` 이름표가 줄 하나로 있거나 `출발: 정자동` 처럼 붙어 있는 경우
     * - 대기 콜의 단추 글자(`수락`·`받기`·`콜받기`·`거절` …)가 한 줄 그대로 있는 경우
     */
    fun hasStandaloneCallCue(texts: List<String>): Boolean {
        for (raw in texts) {
            if (routeInLine(raw) != null) return true
            val text = clean(raw)
            if (text.isEmpty()) continue
            if (text in ALL_LABELS || text in ACCEPT_WORDS || text in WAITING_BUTTON_WORDS) return true
            val inline = LABEL_INLINE.find(raw) ?: continue
            if (clean(inline.groupValues[1]) in ALL_LABELS) return true
        }
        return false
    }

    /** 배차 뒤 화면에만 나오는 글자 — 띄어쓰기를 뺀 줄과 견준다 (v1.1.21) */
    private val EXPLICIT_DISPATCH_MARKS = listOf(
        "취소요청", "운행중", "배차완료", "접수내역확인", "고객에게전화", "완료보고"
    )

    /**
     * **`오더` 목록 화면에만 있는 글자** (v1.0.38 — 실기기 `오더`/`배차` 화면 비교).
     *
     * `오더` 탭은 표 머리가 `거리 | 출발지 | 도착지` 이고 그 위에 `탐색`·`기본순서`·`요금/거리`·
     * `포함키워드`·`제외키워드`·`자동배차` 단추가 늘어서 있다.
     * `배차`·`완료` 탭은 표 머리가 `출발지 | 도착지 | 요금` 이고 이런 단추가 없다.
     * (`화면전환`·`빠른설정`·`거부` 는 두 탭에 다 있어서 판별에 쓰지 않는다)
     * 이 글자가 보이는 화면의 콜은 **절대 배차가 아니다** — 잡지 않은 오더다.
     */
    private val ORDER_LIST_WORDS = listOf(
        "탐색", "기본순서", "기본 순서", "요금/거리", "포함키워드", "포함 키워드",
        "제외키워드", "제외 키워드", "자동배차", "자동 배차"
    )

    /**
     * **`배차 확인` 팝업 머리** (v1.0.56) — 대구사랑 대리운전. 띄어쓰기가 달라도 본다.
     * v1.1.20 — `배차 확 인` 처럼 글자 사이가 벌어져 와도(대구사랑 실기기 캡처 `53158`) 찾도록
     * 띄어쓰기를 뺀 글자로 견준다.
     */
    private val DISPATCH_CONFIRM_WORDS = listOf("배차 확인", "배차확인")

    /** `배차 확인` 팝업의 예상요금 이름표 — `예상요금 : 14000원` · `예상요금 :` + `19000원` (v1.1.20) */
    private val POPUP_FARE_LABEL = Regex("""예상\s*요금""")

    /**
     * **대구세종(`세종연합`) `배차요청` 팝업** (v1.0.57 — 실기기 캡처 2026-12-04 21:11).
     *
     * 화면: `배 차 요 청` / `성주군청 부근/월촌역(상인` / `도착:43k` / `고객거리:48Km` / `요청` `취소`.
     * 출발지·도착지가 **한 줄에 슬래시로** 붙어 오고(`출발지/도착지`) 화살표는 그림이라 글자에 없다 —
     * [dispatchConfirmDrafts] 처럼 두 줄을 짝지을 수 없다. 제목 아래 본문 한 줄을 `/` 로 나눈다.
     */
    private val SEJONG_REQUEST_TITLE = "배차요청"

    /** `배차요청` 팝업 안에서 장소가 아닌 줄 — `도착:43k`·`고객거리:48Km`·단추·잔액 */
    private val SEJONG_POPUP_NOISE = listOf(
        "도착:", "도착 :", "고객거리", "거리", "km", "요청", "취소", "코인"
    )

    /** `배차요청` 제목에서 본문을 찾아보는 줄 수 */
    private const val SEJONG_LOOK = 6

    /**
     * **대구세종(`세종연합`) `접수내역확인` = 잡은 콜** (v1.0.57 — 실기기 캡처 2026-12-04 21:08).
     *
     * 화면: `접 수 내 역 확 인` / `금액: 20,000원` / `출발: 호림1공영주차장 부근` / `도착: 2.0/대실역` /
     * `고객에게전화(볼륨업)` · `완료보고(제한상태)` · `닫기`.
     * 접수 내역 상세는 **이미 잡은 콜**의 화면이다 — 아래 단추(`고객에게전화`·`완료보고`)도 같이 본다.
     */
    private const val SEJONG_DETAIL_TITLE = "접수내역확인"
    private val SEJONG_DETAIL_WORDS = listOf("고객에게전화", "완료보고")

    /**
     * `배차 확인` 팝업 안에서 **장소가 아닌 줄** — 거리 칸·예상요금·단추·자료 수신 안내.
     * 화살표는 그림이라 글자로는 `∨`·`아래 화살표` 같은 설명이 올 수 있어 같이 거른다.
     */
    private val DISPATCH_POPUP_NOISE = listOf(
        "거리", "예상요금", "예상 요금", "취소", "확인", "자료", "수신", "화살표", "arrow", "km"
    )

    /** `배차 확인` 머리 아래에서 장소 줄을 찾아보는 줄 수 */
    private const val DISPATCH_LOOK = 8

    /** `배차`·`완료` 목록의 표 머리 — 내가 잡은 콜 목록 (v1.0.38) */
    private val ASSIGNED_HEADER = listOf("출발지", "도착지", "요금")

    /** `배차`·`완료` 목록의 마지막 칸 이름 — 이 머리가 있어야 표 행을 `배차` 로 읽는다 (v1.0.39) */
    private const val FARE_HEADER = "요금"

    /**
     * 표 머리 칸에 붙는 정렬 표시 — `출발지 ▼`, `요금 ▲` (v1.0.42).
     * 이 글자가 붙어 오면 `clean(line) == "출발지"` 비교가 실패해 표를 통째로 놓친다.
     */
    private val SORT_MARK = Regex("""\s*(?:[▲▼△▽⇅↑↓]+|정렬|순서|오름차순|내림차순)$""")

    /** 표 머리 한 벌의 위치 — [start] 는 첫 칸(`출발지`), [end] 는 마지막 칸(`요금`) (v1.0.42) */
    private data class TableHeader(val start: Int, val end: Int)

    /** `오더` 탭 표 머리의 거리 칸 — `거리 | 출발지 | 도착지` */
    private const val ORDER_HEADER_DISTANCE = "거리"

    /**
     * **공지·안내·보험·사용법 문구** — 콜 카드가 아니다 (v1.0.38 실기기).
     *
     * - `KB → 로지렌트 건당 대리보험사용자` (45,000원) — 보험 광고가 콜로 잡혀 장부에 들어갔다
     * - `전체화면 → 분할상태에서 콜마너 전체화면으로 표…` — 앱 사용법 안내가 구간으로 잡혔다
     *
     * 이 낱말이 들어간 줄은 구간(화살표·물결표·하이픈)으로도, 출발지·도착지로도 읽지 않는다.
     */
    private val NOTICE_WORDS = listOf(
        "공지", "안내", "보험", "대리보험", "로지렌트", "사용자", "사용법", "전체화면",
        "분할상태", "분할 상태", "이용", "약관", "수수료", "점검", "업데이트", "이벤트",
        "문의", "고객센터", "프로그램", "설치", "다운로드", "버전",
        // v1.0.45 — 실기기 17:33 `고정수행(월 → 금)일일기사/9:00출` 이 콜로 잡혔다 (요일 범위가 화살표)
        "고정수행", "고정 수행", "일일기사", "일일 기사",
        // v1.0.64 — 티맵 대리의 **차량 안내 문구** (실기기 캡처 `51330`, 2026-12-06 22:39)
        //  `등록된 차량정보가…` 가 출발지로 들어가 `등록된 차량정보가… → 대장동 31,000원` 이라는
        //  가짜 운행이 장부에 등록됐다. 차량·계정 안내 문구는 콜 카드의 칸이 아니다.
        "등록된 차량", "등록된차량", "차량정보", "차량 정보", "차량 등록", "차량등록",
        "등록된 차량정보가"
    )

    /**
     * **괄호 안의 화살표는 구간이 아니다** (v1.0.45).
     *
     * 실기기 `떴던 콜` 17:33: `고정수행(월 → 금)일일기사/9:00출` 의 요일 범위가`출발 → 도착` 으로 읽혀
     * 150,000원짜리 가짜 콜이 장부에 들어갈 뻔했다. 요일·기간을 괄호로 묶은 범위는 구간이 아니다.
     */
    private val PAREN_RANGE = Regex("""[(（][^()（）]{0,20}(?:→|➜|➔|▶|▸|⇒|->|=>|~|∼)[^()（）]{0,20}[)）]""")

    /**
     * **플랫폼 배지·추천 태그** — 장소가 아니다 (v1.0.45).
     *
     * 실기기 17:33: `분당동 → 추천가 | 제휴 |` · `분당동 → 제휴 |` 처럼 카드의 추천·제휴 배지가
     * 도착지로 읽혀 `떴던 콜` 에 가짜 콜이 쌓였다. 한 칸이 전부 이런 배지 낱말이면 장소로 보지 않는다.
     */
    private val PLATFORM_TAGS = setOf(
        "추천가", "추천가격", "추천", "추천콜", "추천 콜", "제휴", "제휴콜", "광고",
        "프로모션", "쿠폰", "할인", "인기", "급구", "바로콜", "즉시콜", "배지"
    )

    /** 태그 줄에 같이 붙는 시간·거리 — `추천가 | 제휴 | 26분`, `추천가 | 34km` (v1.0.45) */
    private val TAG_WITH_NUMBER = Regex("""^\d{1,3}\s*(?:분|시간|km|Km|KM)?$""")

    /**
     * 앱이 콜 목록 사이에 끼워 넣는 **프로모션·혜택 배너** — 콜 카드의 칸이 아니다 (v1.0.50).
     *
     * 실기기 2026-12-03 05:29 카카오T `콜 대기` — `탁송 용인시수지구 신봉동` 줄 바로 아래
     * `이영수님을 위한 혜택 / 프로단독배정권 매주 2개 받으세요!` 가 붙어, 도착지가
     * `이영수님을 위한 혜택` 으로 잡혀 `금곡동 → 이영수님을 위한 혜택 20,000원` 가짜 콜이 생겼다.
     */
    private val BANNER_WORDS = listOf(
        "님을 위한 혜택", "위한 혜택", "프로단독배정권", "배정권", "받으세요"
    )

    /** 그 줄이 프로모션·혜택 배너인지 — 장소 후보에서 빼고, 콜 카드의 끝으로 본다 */
    private fun isBannerLine(text: String): Boolean = BANNER_WORDS.any { text.contains(it) }

    /**
     * **앱의 이벤트·프로모션 문구** — 콜 카드의 칸이 아니다 (v1.0.72 — 실기기 2026-12-09 12:55 콜마너분할).
     *
     * 콜마너분할 앱의 이벤트 배너 `3콜 타주실 거죠 → 4콜은 더 좋아요`(60,000원)가
     * `12:55 운행 완료 · 자동 입력 60,000원` 으로 장부에 등록됐다. 이벤트 문구는 화살표로 이어져
     * 구간처럼 보이고, 곁에 상금 금액이 있어 요금까지 붙는다.
     *
     * **장소 이름에는 쓰이지 않는 말만** 담는다 — 서술어 어미(`거죠`·`좋아요`·`타주실`)와
     * 혜택·응모 낱말. `할인` 은 뺐다(`할인마트` 같은 상호가 있다).
     */
    private val PROMO_WORDS = listOf(
        "타주실", "타주시", "타주세요",
        "더 좋아요", "좋아요", "거죠",
        "드려요", "드립니다", "받으세요", "받아보세요",
        "응모", "참여", "이벤트", "혜택", "쿠폰", "적립", "지급", "프로모션"
    )

    /** 그 줄이 앱의 이벤트·프로모션 문구인지 (v1.0.72) */
    private fun isPromoLine(text: String): Boolean = PROMO_WORDS.any { text.contains(it) }

    /** 금액만 적힌 칸 — `20,000 P` · `45,000원` · `36,000포인트` · `40ⓚ` (v1.0.50) */
    private val MONEY_ONLY = Regex("""^\d{1,3}(?:,\d{3})*\s*(?:원|포인트|[Pp]|[ⓚⓀ])?$""")

    /**
     * **`K` 로 줄여 쓴 요금 표기 — 장소가 아니다** (v1.0.74).
     *
     * 실기기 2026-12-09 21:16: 콜마너 배차 상세의 도착지 칸 값이 비어 있는 자리에 요금 배지
     * `50K` 가 올라와 `청담동105-4 → 50K`(50,000원) 가짜 콜이 장부에 들어간다.
     * `50K` 는 2~3글자 영숫자라 [isPlaceLike] 의 길이·글자 조건을 그냥 통과했다 —
     * 실제 지명이나 상호에는 단독 `숫자+K` 요금 표기가 없으므로 **확실히 막는다**.
     * - `50K` · `35K` · `4.5K` · `50k` · `50K원`
     * - 결제 이름표가 붙은 `현금50K` · `후불35K` · `카드50K` · `선불35K`
     */
    private val FARE_K_TOKEN = Regex(
        """^(?:현금|카드|후불|선불|즉후|착불|포인트|요금|총|약)?\s*\d{1,3}(?:[.,]\d{1,2})?\s*(?:만\s*원?|[kK])\s*원?$"""
    )

    /**
     * **거리·소요시간 이름표로 시작하는 줄 — 장소가 아니다** (v1.0.74).
     *
     * 실기기 2026-12-09 21:15: 콜마너 배차 상세의 `경로거리 : 20.6km (예상소요시간 : 22분)` 줄이
     * 도착지로 읽혀 `청담동 → 경로거리`(50,000원) 가짜 콜이 장부에 들어갔다.
     * `cleanPlace` 가 뒤의 ` 20.6km` 와 괄호를 떼면 `경로거리` 만 남아 장소처럼 보였다.
     * 거리·시간 칸 이름은 어떤 모양(`경로거리 : 9.3km` · `경로거리 26.9km`)으로 와도 장소가 아니다.
     * (`거리` 한 글자는 `먹자골목거리` 같은 지명과 겹칠 수 있어 넣지 않는다)
     */
    private val DISTANCE_LABEL_WORDS = listOf(
        "경로거리", "총거리", "주행거리", "운행거리", "남은거리", "예상거리",
        "예상소요시간", "소요시간", "남은시간"
    )

    /** 거리·소요시간 칸 이름으로 시작하는 줄인지 — 장소로 읽지 않는다 (v1.0.74) */
    private fun isDistanceLabelLine(text: String): Boolean {
        val compactText = text.replace(" ", "")
        if (compactText.isEmpty()) return false
        return DISTANCE_LABEL_WORDS.any { compactText.startsWith(it) }
    }

    /**
     * 콜 종류 배지 — 장소 앞에 붙는다: `탁송 용인시수지구 죽전동 …` (v1.0.45, 카카오T 콜 대기 17:55).
     * 이 낱말만 있는 줄은 장소가 아니고, 장소 앞에 붙었으면 띁어 낸 뒤 주소로 본다.
     */
    private val PLACE_BADGES = listOf("탁송", "대리", "긴급", "프리미엄", "왕복", "편도", "지정", "예약")

    /** 대리 앱 목록 화면의 상단 탭 — `오더 | 배차 | 완료` 가 다 보이면 목록 화면이다 */
    private val TAB_WORDS = listOf("오더", "배차", "완료")

    /** 화면에서 금액으로 볼 수 있는 범위 — 이 밖의 숫자는 요금이 아니다 */
    private const val MIN_AMOUNT = 3_000
    private const val MAX_AMOUNT = 1_000_000

    /** 천원 단위로 읽는 단독 정수의 범위 — 10,000원 ~ 300,000원 */
    private const val BARE_INT_MIN = 10
    private const val BARE_INT_MAX = 300

    /** 구간줄에서 이만큼 줄 안에 있는 금액을 콜 요금으로 먼저 본다 */
    private const val NEAR_LINES = 3

    /**
     * 한 화면에서 뽑는 콜 카드 최대 개수 — 목록 화면이 길어도 저장이 쏟아지지 않게.
     * 예전 6 → **v1.0.71: 12** (콜이 많이 뜬 화면에서 아래쪽 콜이 잘리지 않게)
     */
    private const val MAX_CARDS = 12

    private val AMOUNT_WON = Regex("""(\d{1,3}(?:,\d{3})+|\d{4,7})\s*원""")
    private val AMOUNT_MAN = Regex("""(\d{1,2}(?:\.\d)?)\s*만\s*원?""")

    /**
     * `40ⓚ` · `40Ⓚ` · `45k` · `100K` — 천원 단위 (45000원이 아니라 45,000원).
     * 원형 K 는 앱마다 다르게 그린다 — 카카오T·로지 D1~D3 는 `Ⓚ`(U+24C0), 예전 화면은 `ⓚ`(U+24DA) (v1.0.45).
     *
     * **소수점 뒤 숫자는 집지 않는다** (v1.1.20) — `1.4K` 를 `4K`(4,000원)로 읽던 문제. 소수가 붙은 `K` 는
     * 아래 [AMOUNT_MAN_K] 가 만원 단위로 읽는다.
     */
    private val AMOUNT_CHEON = Regex("""(?<![\d.,])(\d{1,3}(?:,\d{3})*)\s*(?:[ⓚⓀ]|[kK](?![0-9A-Za-z가-힣]))""")

    /**
     * **소수점이 붙은 `K` 는 만원 단위** (v1.1.20 — 대구시민·대구사랑 `오더` 목록 표, 실기기 캡처 `53155`).
     *
     * 대구 지역 앱의 표 요금 칸은 `1.4K` = 1.4만원(14,000원) · `3.8K` = 3.8만원(38,000원) 으로 적는다.
     * 예전에는 [AMOUNT_CHEON] 이 소수점 뒤 `4` 를 집어 `1.4K` 를 4,000원으로 읽었고, 그 값이 최소 금액(3,000원)
     * 위라서 요금으로 채택됐다. 소수점이 붙은 `K` 는 천원 단위로 쓸 일이 없으므로(1.4천원 = 1,400원)
     * **만원 단위**로 읽는다 — 숫자 없는 `50K`(천원)와는 다른 표기다.
     */
    private val AMOUNT_MAN_K = Regex("""(?<![\d.,])(\d{1,2}\.\d)\s*[kK](?![0-9A-Za-z가-힣])""")

    /** `36,000P` · `36,000 포인트` — 카카오T·티맵·핸들포유는 요금을 포인트로 보여 준다 */
    private val AMOUNT_POINT = Regex("""(\d{1,3}(?:,\d{3})+|\d{3,7})\s*(?:포인트|[Pp](?![0-9A-Za-z가-힣]))""")

    /**
     * `원` 없이 금액 이름표 뒤에 숫자만 적힌 경우 — `요금 45,000`, `현금 45,000`, `후불 45`, `포인트 36,000`.
     * 이름표 없이 떨어진 3~7자리 숫자는 거리·시간·번호일 수 있어 잡지 않는다.
     */
    private val AMOUNT_HINTED = Regex(
        """(?:예상\s*요금|요금|실수익|금액|현금|카드|총액|합계|비용|결제|후불|선불|팁|포인트)\s*[:：]?\s*(\d{1,3}(?:,\d{3})+|\d{2,7})(?![,\d])"""
    )

    /** `원` 없이 쉼표만 찍힌 금액 — `25,000` · `45,000` (전화번호·날짜가 아니다) */
    private val AMOUNT_COMMA = Regex("""(?<![\d,.])(\d{1,3}(?:,\d{3})+)(?![\d,])""")

    /** `3.0` · `2.5` — 소수점 한 자리 (만원 단위). `3.2km` 같은 거리는 뒤 글자로 거른다 */
    private val DECIMAL_TOKEN = Regex("""(?<![\d.,])(\d{1,2}\.\d)(?![\d.,])""")

    /** 단독 정수 토큰 — `45` · `120` (천원 단위) */
    private val BARE_INT_TOKEN = Regex("""\d{2,3}""")

    /** 금액 이름표가 같은 줄에 있는지 — 단독 정수를 천원 단위로 읽을 때 쓴다 */
    private val MONEY_LABEL_IN_LINE = Regex("""(?:요금|금액|현금|카드|후불|선불|총액|합계|비용|결제|팁|포인트)""")

    private val TOKEN_SPLIT = Regex("""[\s/|·]+""")

    /** 소수점 뒤에 붙으면 금액이 아닌 단위 */
    private val NOT_MONEY_UNITS = listOf("km", "m", "분", "시간", "초", "점", "명", "kg", "개", "건")

    /** 소수점 숫자 뒤에 요일이 붙으면 날짜다 — `12.3목` · `12.5금` (v1.0.45) */
    private val DATE_SUFFIX = Regex("""^[월화수목금토일](?![가-힣])""")

    private val ARROW = Regex("""\s*(?:→|➜|➔|▶|▸|⇒|->|=>|»)\s*""")

    /** `정자동 ~ 역삼역` 처럼 물결표로 이어진 구간 */
    private val TILDE = Regex("""\s*(?:~|∼|〜|～)\s*""")

    /**
     * `정자동 - 역삼역` 처럼 양쪽에 공백이 있는 하이픈으로 이어진 구간.
     * `위례중흥S-클래스아파트`, `e-편한세상`, `정자동 96-1` 처럼 공백 없이 붙은 단어 내부 하이픈은
     * 건물명이나 지번 주소이지 구간 구분자가 아니다 (v1.0.47).
     */
    private val DASH = Regex("""(?<!\d)\s+[-–—]\s+(?!\d)""")

    /** 날짜·전화번호는 구간이 아니다 — `2026-11-30`, `010-1234-5678` */
    private val DATE_OR_PHONE = Regex("""\d{2,4}\s*[-–—]\s*\d{2,4}\s*[-–—]\s*\d{2,4}""")

    /** 거리·시간 줄은 구간이 아니다 — `약 3.2km ~ 12분` 처럼 `~` 로 이어진 통계 줄 */
    private val DISTANCE_TIME = Regex("""\d+(\.\d+)?\s*(km|m|분|시간)""")

    private val LABEL_INLINE = Regex("""^\s*([가-힣]{2,4})\s*[:：]\s*(.+)$""")

    /** 앞에 붙은 요금·결제 꼬리표 — `40ⓚgo후불/분당야탑동490` 에서 앞부분 */
    private val FARE_PREFIX = Regex("""^\s*\d{1,3}(?:,\d{3})*\s*(?:만\s*원?|[ⓚⓀkK]|원|P|p|포인트)""")

    // ------------------------------------------------------------- 진입

    /**
     * 화면 글자 목록(위에서 아래로 읽은 순서)을 콜 한 건으로 바꾼다.
     * 콜 카드가 아니면(출발·도착을 못 찾으면) `null`.
     * 카드가 여러 개면 **배차·운행 완료이면서 요금이 있는 카드**를 먼저 돌려준다.
     */
    fun parse(texts: List<String>): ParsedCall? {
        val all = parseAll(texts)
        if (all.isEmpty()) return null
        return all.firstOrNull { it.status.isDriven && it.amount > 0 }
            ?: all.firstOrNull { it.amount > 0 }
            ?: all.first()
    }

    /**
     * 한 화면에서 **모든 콜 카드**를 뽑는다 (v1.0.36).
     *
     * 로지·콜마너·카카오T 대리 목록처럼 콜 카드가 여러 개 떠 있는 화면에서도
     * 카드마다 한 건씩 나온다. 읽은 순서(위 → 아래) 그대로.
     */
    fun parseAll(texts: List<String>): List<ParsedCall> = parseAll(texts, skipDetail = false)

    /**
     * @param skipDetail `true` 면 로지 상세 화면 분기를 건너뛰고 일반 규칙으로만 읽는다 —
     *   상세 화면에 `출발지`·`도착지` 칸이 없어 `구간 + 요금` 만 있는 경우의 두 번째 읽기 (v1.1.15)
     */
    private fun parseAll(texts: List<String>, skipDetail: Boolean): List<ParsedCall> {
        val lines = normalize(texts)
        if (lines.isEmpty()) return emptyList()
        // **로지 `상세배차정보`·`상세완료정보` 는 이 화면 전용 규칙으로만 읽는다** (v1.1.15).
        //  기사는 콜을 잡으면 반드시 이 화면을 열고, 지명은 `출발지`·`도착지` 칸에만 있다
        //  (사용자: `"아무리생각해도 이화면은다여니까 로지는여기만보면될듯해"`).
        //  아래 일반 규칙(화살표·이름표·두 줄 블록)은 단추(`출발지 도착 연기`)와 메모(`[회사]분당정자동 …`)를
        //  지명으로 읽어 `연기 → 별내동`·`정자동 → 주별내동` 같은 가짜 콜을 만들었다 (2026-12-14 21:15 제보).
        if (!skipDetail) {
            LogiDetailParser.read(lines)?.let { detail ->
                logiDetailCall(detail)?.let { return listOf(it) }
                // 칸 이름표 없이 `석촌동 → 안산원시동 65,000원` 만 적힌 화면 — 메모·적요·단추를 덜어 낸 줄로 다시 본다
                val rest = LogiDetailParser.fallbackLines(lines)
                return if (rest.size >= 2) parseAll(rest, skipDetail = true) else emptyList()
            }
        }
        // 콜마너 **과거 운행 내역 조회 화면**은 새 콜이 아니다 — `운행 종료` 를 `운행 완료` 로 읽어
        // 1시간 뒤 같은 콜이 장부에 또 들어가던 문제 (v1.0.58 · 실기기 캡처 `50996`)
        if (isPastTripLookup(lines)) return emptyList()
        // **공지사항 창**은 콜 화면이 아니다 (v1.0.66) — 실기기 2026-12-08 카카오T 대리 `공지사항`
        if (isNoticeScreen(lines)) return emptyList()
        // **로지 수입·과거 오더 조회 화면**은 오늘 콜이 아니다 (v1.0.73 — 실기기 2026-12-09 로지 D3).
        // `일별수입 | 월별수입 | 입출금내역 | 과거오더` 표의 머리 `날짜 | 배차 | 완료 | 출발지 | 도착지 | 요금 | 적요`
        // 아래에 **예전에 탔던 `12-03 03:20 → 03:46 분당정자동젤 → 백현동양평해 20-`** 행이 있어
        // 실제 배차 표(`출발지 | 도착지 | 요금`)로 읽혀 오늘 14:48 운행으로 자동 입력됐다.
        if (isPastHistoryScreen(lines)) return emptyList()
        // **자동배차 지역 설정 창**은 콜 화면이 아니다 (v1.0.64) — 실기기 캡처 `51316` 21:04·21:05 로지분할
        // `강남/서초,하남/광주/성남, → 자배 도착지설정`(금액 `-`)이 `떴던 콜` 에 두 번 쌓였다.
        // 뒤에 진짜 배차 상세가 함께 보이는 화면(단추 `고객전화`·`길안내`·`운행 시작`)이면 그 콜을 잃지 않도록
        // 화면을 버리지 않는다 — 그때는 설정 창 글자만 장소에서 빠진다([isAutoRegionSettingLine]).
        if (isAutoRegionSettingScreen(lines) && !hasLiveDispatchSignal(lines) && !hasDetailWord(lines)) {
            return emptyList()
        }

        val orderListScreen = isOrderListScreen(lines)
        // **콜마너 단순 오더 목록 화면**에서는 적요·메모 기호가 섞인 칸을 장소로 쓰지 않는다 (v1.0.63)
        //  배차 상세 신호(`고객전화`·`운행 시작`·`운행 상태`·`길안내`)가 없는 콜마너 목록을 읽다
        //  `에스원-3D]/... → k/기사즉시...` 10,000원 가짜 콜이 `오늘 운행` 에 등록됐다.
        val callmanerListOnly = isCallmanerScreen(lines) && !hasDispatchDetailSignal(lines)
        // `배차`·`완료` 탭의 표 머리 `출발지 | 도착지 | 요금` — 있으면 그 아래 행을 따로 한 건 뽑는다 (v1.0.39)
        val fareHeader = fareHeaderIndex(lines)

        val drafts = ArrayList<Draft>()
        // 1) 화살표·물결표·하이픈이 있는 줄 — 대부분의 콜 카드
        //    같은 구간이라도 **카드마다 다른 요금·접수 시각**이 적혀 있으면 서로 다른 콜이다 (v1.0.70).
        //    예전에는 `from == from && to == to` 만 보고 두 번째 카드를 버려,
        //    같은 구간으로 두 건이 뜬 목록 화면에서 한 건만 수집됐다.
        lines.forEachIndexed { index, line ->
            val route = routeInLine(line) ?: return@forEachIndexed
            val signal = cardSignal(lines, index, line)
            val sameRoute = drafts.filter { it.route.from == route.from && it.route.to == route.to }
            val anotherCall = sameRoute.any { isDistinctCall(it.signal, signal) }
            if (sameRoute.isEmpty() || anotherCall) {
                drafts.add(Draft(route, index, index, signal = signal))
            }
        }
        // 2) 이름표(출발/도착) — 화살표 줄이 하나도 없을 때만
        if (drafts.isEmpty()) {
            val labels = labelRoute(lines)
            if (labels != null) drafts.add(Draft(labels.route, labels.start, labels.end))
        }
        // 2-1-1) **이름표가 붙은 경유지 줄이 있는 배차 화면** (v1.1.38 — 티맵 대리 `경유지1: …`)
        //   `출발 주소 / 상호 / 경유지1: … / 도착 주소 / 상세` 순서를 from·via·to 로 바로 읽는다.
        //   이 규칙이 없으면 blockDrafts 가 `경유지1: …` 을 도착지로, 도착 주소를 상세로 읽어 뒤바뀐다.
        if (drafts.isEmpty()) drafts.addAll(waypointDrafts(lines))
        // 2-1) 표 머리 `출발지 | 도착지 | 요금` 아래 한 줄이 한 건인 목록 — 칸을 순서대로 읽는다.
        //     `오더` 탭도 `출발지 | 도착지` 머리를 쓰므로, 오더 목록일 때는 쓰지 않는다 (v1.0.38)
        //     `요금` 머리가 있는 표는 아래 0)에서 행 단위로 읽는다 (v1.0.39)
        if (drafts.isEmpty() && !orderListScreen && fareHeader == null) {
            val table = tableRoute(lines)
            if (table != null) drafts.add(Draft(table.route, table.start, table.end))
        }
        // 3) 두 줄짜리 블록 두 개 — `출발지 이름 / 출발지 상세` 다음 `도착지 이름 / 도착지 상세`
        if (drafts.isEmpty()) drafts.addAll(blockDrafts(lines))
        // 3-1) **칸 이름만 있는 목록 표** (v1.0.45) — 콜마너분할 `거리 | 요금 | 시간 | 출발지 | 도착지`
        //     행 순서는 `거리 → 요금 → 출발지 → 시간 → 도착지`. 상단 `위치 : … 잔액 : …` 은 쓰지 않는다.
        val columnRows = columnTableDrafts(lines)
        if (columnRows.isNotEmpty()) {
            drafts.removeAll { card ->
                columnRows.any { it.route.from == card.route.from && it.route.to == card.route.to }
            }
            drafts.addAll(columnRows)
        }
        // 3-2) **로지 1/2/3·D1~D4 목록 행** (v1.0.45) — `거리 | 출발지 | 도착지` 머리 아래 `[거리] [출발지] [도착지]`
        val logiRows = logiTableDrafts(lines)
        if (logiRows.isNotEmpty()) {
            drafts.removeAll { card ->
                logiRows.any { it.route.from == card.route.from && it.route.to == card.route.to }
            }
            drafts.addAll(logiRows)
        }
        // 3-3) **카카오T 콜 대기 카드** (v1.0.45) — `출발지 | 도착지 | 실제수익` 머리 아래 첫 두 장소 줄
        val waitRows = kakaoWaitDrafts(lines)
        if (waitRows.isNotEmpty()) {
            drafts.removeAll { card ->
                waitRows.any { it.route.from == card.route.from && it.route.to == card.route.to }
            }
            drafts.addAll(waitRows)
        }
        // 3-4) **오픈콜 카드** (v1.0.45) — 티맵 대리: 화살표·이름표 없이 주소 두 줄 + 거리·금액·현금
        //     `오픈콜`·`거리순` 위의 현위치(`성남시 분당구 정자동`)는 출발지로 보지 않는다.
        if (drafts.isEmpty()) drafts.addAll(openCallDrafts(lines))
        // 3-5) **`배차 확인` 팝업** (v1.0.56) — 대구사랑 대리운전: `경남/진주시 ∨ 칠곡럭키A` · `예상요금 110000원`
        //     화살표가 그림이라 두 장소가 이어지지 않고, 도착 건물 이름에는 주소 꼬리표가 없어
        //     이웃한 두 줄([adjacentPlaceDrafts])로도 잡히지 않는다. 팝업 머리 아래 첫 두 장소 줄을 쓴다.
        //     팝업이 뜨면 아래 화면은 흐려진 목록이다 — 팝업의 한 건만 남긴다
        //     (그대로 두면 아래 `거리 : (시)Km` 같은 칸 글자가 도착지로 끼어든다).
        val dispatchRows = dispatchConfirmDrafts(lines)
        val sejongRows = sejongRequestDrafts(lines)
        // 팝업이 뚫으면 아래 화면은 흐려진 목록이다 — 팝업의 한 건만 남긴다
        //  (대구시민 `배차 확인` 처럼 아래에 `출발지 | 도착지 | 요금` 표가 있어도 표 행은 쓰지 않는다)
        val popupRows = dispatchRows.ifEmpty { sejongRows }
        if (popupRows.isNotEmpty()) {
            drafts.clear()
            drafts.addAll(popupRows)
        }
        // 0-0) **실시간 배차 상세 창** (v1.0.59 — 실기기 캡처 2026-12-05 20:16).
        // 콜마너 분할 화면은 위 창에 오더 목록, 아래 창에 잡은 콜 상세를 그린다. 접근성은 두 창을 한 줄로 넘긴다.
        // `운행 상태` + 실시간 신호가 보이면 **상세 창의 `출발지/도착지` 한 건**만 이 화면의 콜이다 —
        // 뒤의 목록 행은 배경이므로 함께 잡지 않는다 (`배차 확인` 팝업과 같은 규칙).
        val liveDetail = popupRows.isEmpty() && isLiveTripDetail(lines)
        if (liveDetail) {
            val live = labelRoute(lines)?.let {
                Draft(
                    route = it.route,
                    start = it.start,
                    end = it.end,
                    ownLines = liveCardLines(lines, it.start, it.end),
                    liveDetail = true
                )
            } ?: tripDetailDrafts(lines) ?: tripTimeDrafts(lines)
            if (live != null) {
                drafts.clear()
                drafts.add(live)
            }
        }
        // 4) 이름표도 화살표도 없이 장소처럼 보이는 두 줄이 붙어 있는 카드
        if (drafts.isEmpty()) drafts.addAll(adjacentPlaceDrafts(lines))

        // 0-2) **대구시민·대구사랑 `오더` 목록 표 행** (v1.1.20 — 캡처 `53155`) —
        //    머리 `거리 | 출발지 | 도착지 | 요금` 의 행은 **아직 잡지 않은 오더**다. 요금 칸(`1.4K`)을 붙여
        //    한 행씩 읽고 [Draft.orderTable] 로 두어 언제나 `떴던 콜` 로 남긴다.
        //    (예전에는 이 표가 `출발지 | 도착지 | 요금` 배차 표로 읽혀 `잡은 콜` 로 올라갔다)
        val orderHeaderAt = orderTableHeaderAt(lines)
        if (popupRows.isEmpty() && !liveDetail && orderHeaderAt != null) {
            val rows = orderTableDrafts(lines, orderHeaderAt)
            if (rows.isNotEmpty()) {
                drafts.removeAll { card ->
                    rows.any { it.route.from == card.route.from && it.route.to == card.route.to }
                }
                drafts.addAll(rows)
            }
        }

        // 0) **`배차` 표 행** (v1.0.39) — `오더` 목록 화살표 카드가 같은 화면(3단 분할)에 있어도
        //    표 머리 `출발지 | 도착지 | 요금` 아래 행은 내가 잡은 콜이다.
        //    같은 구간이 화살표 카드로도 잡혔으면 표 쪽 하나만 남긴다 (요금·상태가 표에서 더 정확하다).
        if (popupRows.isEmpty() && !liveDetail && fareHeader != null) {
            val table = assignedTableDrafts(lines, fareHeader)
            if (table.isNotEmpty()) {
                drafts.removeAll { card ->
                    table.any { it.route.from == card.route.from && it.route.to == card.route.to }
                }
                drafts.addAll(0, table)
            }
        } else if (popupRows.isEmpty() && !liveDetail && !orderListScreen && isTabbedList(lines)) {
            // 0-1) 표 머리 글자를 못 읽은 `배차` 목록 (v1.0.42) — 장소 두 줄 + 요금 한 줄
            val table = unheadedTableDrafts(lines)
            if (table.isNotEmpty()) {
                drafts.removeAll { card ->
                    table.any { it.route.from == card.route.from && it.route.to == card.route.to }
                }
                drafts.addAll(0, table)
            }
        }

        if (drafts.isEmpty()) return emptyList()

        // 카드 하나뿐인 `오더|배차|완료` 탭 화면에서 **배차로 볼 수 있는 때** (v1.0.38):
        //  · `오더` 목록의 표 머리(`거리`)·검색·자동배차 단추가 **없고**,
        //  · `배차` 표 머리(`출발지|도착지|요금`)나 운행 중 단추(`상세보기`·`길안내`)가 보일 때만.
        // 탭만 보고 배차로 올리면 로지 3단 분할의 `오더` 목록이 통째로 `잡은 콜`·자동 입력이 된다
        val tabbedDetailCard = !orderListScreen && drafts.size == 1 && isTabbedList(lines) &&
            (hasDetailWord(lines) || isAssignedHeader(lines))

        // 금액 줄은 **가장 가까운 카드**의 것으로 본다 (여러 카드가 한 화면에 있어도 요금이 섞이지 않게)
        val owners = ownersOf(lines.size, drafts)
        // 목록 화면(`drafts.size > 1`)의 **첫 카드보다 위쪽에 홀로 앉은 금액 줄**은 카드가 아니고 화면 머리다 —
        // 거기 앉은 잔액·합계(`37,431원`·`68,472원`)는 요금이 아니다 (v1.1.21).
        //  목록 중간의 표 칸(`40ⓚ국/후불/21:00/분당구미동…`)은 다른 카드의 칸이므로 그대로 둔다
        //  — 금액만 적힌 줄([MONEY_ONLY])만 머리로 본다
        val firstCardAt = drafts.minOf { it.start }
        val headerLimit = if (drafts.size > 1) firstCardAt else 0
        // v1.1.44 — 한 건짜리 상세 화면에 `운행번호`(콜마너)가 적혀 있으면 그 번호를 이 콜의 고유 열쇠로 남긴다.
        //  여러 카드가 뜬 목록 화면에서는 어느 카드의 번호인지 알 수 없으므로 붙이지 않는다
        val screenExternalKey = if (drafts.size == 1) screenExternalKey(lines) else ""

        val out = ArrayList<ParsedCall>(drafts.size)
        drafts.take(MAX_CARDS).forEach { draft ->
            val window = windowLines(lines, draft.start, draft.end)
            // v1.1.41 — 로지 `출발지` 칸처럼 `>` 로 경유지를 이어 보낸 사슬은 첫 구간이 출발지, 나머지가 경유지다
            //  (`경유/정자동백궁프라자1차지하1층>이매동106-6>` → 출발지 정자동…, 경유지 이매동106-6)
            val waypointChain = PlaceNormalizer.splitWaypointChain(draft.route.from)
            val from = waypointChain.firstOrNull() ?: draft.route.from
            val via = draft.route.via.ifBlank { waypointChain.drop(1).joinToString(" · ") }
            val to = draft.route.to
            if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) return@forEach
            // 콜마너 오더 목록의 메모 칸(`에스원-3D]/…` · `k/기사즉시…`)은 출발지·도착지가 아니다 (v1.0.63)
            if (callmanerListOnly && (hasRemarkMarks(from) || hasRemarkMarks(to))) return@forEach
            // 지갑 잔액은 팝업의 `예상요금` 보다 뒤다 — `배차 확인` 팝업은 `예상요금` 만 쓴다 (v1.1.20)
            val amount = if (draft.fixedAmount || draft.tableAmount > 0) {
                draft.tableAmount
            } else if (draft.dispatchPopup) {
                popupFareAmount(lines, dispatchConfirmHeaderAt(lines)).takeIf { it > 0 }
                    ?: chooseAmount(lines, draft, owners, headerLimit)
            } else {
                chooseAmount(lines, draft, owners, headerLimit)
            }
            val hasClue = window.any { clean(it) in ALL_LABELS } ||
                window.any { clean(it) in ACCEPT_WORDS } ||
                hasStatusWord(window)
            // v1.1.1 — **요금이 0 이하인 행은 콜이 아니다** (사용자 제보: 로지 배차 탭의 예약콜 `요금 0`).
            //  단, **실제 배차·운행 중 상태**면 법인 후불 `0원` 콜일 수 있어 살린다 (상태 판정 뒤에 거른다).
            // v1.1.1 — **예약 날짜가 오늘(어제 야간 포함)이 아닌 예약콜**은 배차 탭에 떠 있어도 잡지 않는다
            //  (`[예약 5일8:30]` · `[예약 19일8:30]` · `12/16(수)` · `12.16수)`)
            if (reservedOnOtherDay(draft.ownLines.ifEmpty { window })) return@forEach            // 카드가 하나뿐인 화면은 **화면 전체**를 그 카드의 글자로 본다 — 콜마너처럼
            // `고객전화`·`길안내` 단추가 구간에서 멀리 떨어져 있어도 배차를 알아본다 (v1.0.38)
            // 결제 수단은 **이 카드의 글자**에서만 가른다 — 다른 카드의 `카드`·`현금` 표시나
            // 화면 아래 단추(`콜카드 설정`)에 흔들리지 않게 (v1.0.55)
            val paymentTexts = if (draft.assignedTable || draft.liveDetail) {
                draft.ownLines
            } else {
                lines.filterIndexed { i, _ -> owners.getOrElse(i) { -1 } == draft.start }
            }
            // 실시간 배차 상세 창은 **그 창의 글자**로만 상태를 본다 — 위 창 오더 목록의 `수락`·`거절` 에 흔들리지 않게 (v1.0.59)
            val statusText = if (draft.liveDetail) draft.ownLines else if (drafts.size == 1) lines else window
            val status = when {
                // `배차 확인` 팝업은 `확인` 을 누르기 전 화면이다 — 언제나 떴던 콜 (v1.1.20)
                draft.dispatchPopup -> CallStatus.DROPPED
                // `오더` 목록 표 행도 아직 잡지 않은 오더다 (v1.1.20)
                draft.orderTable -> CallStatus.DROPPED
                // 표 행은 표 자기 글자로만 판단한다 — 같은 화면 다른 창의 `탐색`·`자동배차` 에 흔들리지 않게
                draft.assignedTable -> tableStatus(if (drafts.size == 1) lines else draft.ownLines)
                // 실시간 배차 상세 창은 그 창의 글자로만 본다 (v1.0.59) — 위 창 오더 목록의 표 머리(`거리`)·`수락` 에 흔들리지 않게
                draft.liveDetail -> statusFor(statusText, allowDetail = true)
                // `오더상세` 의 잡은 콜 단추(`취소요청` + `완 료[초]`/`대 기`)는 오더 목록 글자보다 세다 (v1.0.56)
                isAcceptedDetail(statusText) -> CallStatus.ASSIGNED
                orderListScreen -> CallStatus.DROPPED
                // 배차 표·운행 중 단추가 보이면 요금이 비어 있어도 내가 잡은 콜이다 (실기기 로지 배차 표)
                else -> statusFor(statusText, allowDetail = tabbedDetailCard)
            }
            val paymentRead = readPayment(paymentTexts)
            // v1.1.40 — 티맵 현금 콜에 보너스(지원금)가 붙어 `실수익` 이 현금 × 0.8 보다 크면
            //  실수익 금액을 수수료 차감 후 금액으로 보고 저장한다 (readPayment 가 후불로 판정한다).
            //  예) `고객에게 받을 현금 48,000원` + `실수익 42,400P (보너스 포함)` → 42,400 저장 → ÷0.8 = 53,000원
            val bonusNet = tmapBonusNetAmount(paymentTexts)
            val finalAmount = bonusNet ?: amount
            // v1.1.1 — 예약 콜은 배차 화면에 떠 있어도 **지금 넣지 않는다** — 손님을 만나 `운행시작`
            //  으로 바뀔 때(또는 예약 시각이 지난 뒤) 장부에 들어간다. 그전에는 `떴던 콜` 로만 남는다.
            val reservedAhead = status.isDriven && isReservedAhead(draft.ownLines.ifEmpty { window })
            val finalStatus = if (reservedAhead) CallStatus.DROPPED else status
            // v1.1.1 — 요금 0 콜은 **배차·운행 중 상태일 때만** 살린다 (법인 후불 `0원`).
            //  떴던 콜·오더 목록·예약 콜의 `0원` 은 가짜 콜이 되므로 그대로 거른다.
            if (amount <= 0 && !finalStatus.isDriven) return@forEach
            // v1.1.3 — 요금 0 콜은 **내가 잡은 콜을 그리는 자리에서 읽혔을 때만** 살린다.
            //  오더 목록·일반 화면의 `0원` 카드가 배차·운행 단어와 섞여 `ASSIGNED` 로 잡히면
            //  장부에 `가남읍 → 금당리천우한우가실분 0원` 같은 가짜 콜이 들어간다 (실기기 제보 `52594`).
            if (amount <= 0 &&
                !isZeroFareAssignedCall(
                    draft = draft,
                    window = window,
                    lines = lines,
                    statusText = statusText,
                    orderListScreen = orderListScreen,
                    tabbedDetailCard = tabbedDetailCard,
                    singleCard = drafts.size == 1
                )
            ) return@forEach
            // v1.1.1 — **예약 날짜가 오늘(어제 야간 포함)이 아닌 예약콜**은 `잡은 콜`·자동 등록에서 뺀다.
            //  `떴던 콜` 목록에는 남길 수 있다 (예약 시각 배지를 보여 주기 위해).
            if (finalStatus.isDriven && reservedOnOtherDay(draft.ownLines.ifEmpty { window })) return@forEach
            val cardTexts = if (draft.assignedTable) draft.ownLines else window
            out.add(
                ParsedCall(
                    fromPlace = from,
                    viaPlace = via,
                    toPlace = to,
                    amount = finalAmount,
                    payment = paymentRead.type,
                    paymentKnown = paymentRead.marked,
                    status = finalStatus,
                    // 대구시민·대구사랑처럼 목록과 배차 화면이 비슷한 앱은 **잡은 콜 글자**가 있을 때만 배차로 본다 (v1.1.21)
                    dispatchMarked = hasExplicitDispatchMark(statusText),
                    // `snippet`(300자)으로 잘리기 전 **카드 원문 전체**에서 경유 배지를 미리 판정한다 (v1.0.70)
                    hasViaBadge = PlaceNormalizer.hasViaBadge(from) ||
                        PlaceNormalizer.hasViaBadge(to) ||
                        PlaceNormalizer.hasViaBadge(cardTexts.joinToString(" · ")),
                    externalKey = screenExternalKey,
                    rawTexts = cardTexts
                )
            )
        }
        return out
    }

    /**
     * **로지 `상세배차정보`·`상세완료정보` 한 장을 콜로 바꾼다** (v1.1.15).
     *
     * 지명([LogiDetailFields.fromPlace]·[LogiDetailFields.toPlace])과 `요금`([LogiDetailFields.amount])이
     * 모두 있어야 콜이다 — 한쪽만 보이는 화면(위아래 스크롤)은 [LogiDetailHold] 가 이어 붙인 뒤에 넘어온다.
     * **v1.1.16 — `요금 0원` 이 실제로 읽힌 콜도 그대로 넘긴다** (법인 후불·월정액 콜, 사용자: `"0원콜잡혀야하는데"`).
     * `요금` 줄이 안 읽힌 화면([LogiDetailFields.hasFare] `false`)만 반쪽으로 본다.
     *
     * - 결제 수단은 **`고객`·`메모`·`적요` 글자**로 가른다 — `■법인후불/`·`법인` 은 후불(CARD),
     *   `현금`·`선불`·`계좌` 는 현금 (사용자: `"메모나 적요 가면 후불인지 현금인지 나와"`).
     * - 상태는 제목이 가른다 — `상세배차정보` 는 [CallStatus.ASSIGNED], `상세완료정보` 는 [CallStatus.COMPLETED].
     */
    fun logiDetailCall(fields: LogiDetailFields?): ParsedCall? {
        if (fields == null) return null
        if (!fields.hasRoute || !fields.hasFare) return null
        val from = cleanPlace(fields.fromPlace)
        // v1.1.41 — 로지 경유콜의 `>` 경유지(또는 `경유지` 칸) — 출발지 칸에 함께 오던 `이매동106-6` 을 잃지 않는다
        val via = cleanPlace(fields.viaPlace)
        val to = cleanPlace(fields.toPlace)
        if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) return null
        val paymentRead = readPayment(fields.paymentTexts)
        // **굿서비스를 현금없으면 무조건 후불** (v1.1.15 — 사용자 지시 2026-12-14:
        //  `"굿서비스는 현금없으면 무조건후불이좋겠다"`). 발주사·적요에 `굿서비스` 또는 그 번호가 있고
        //  `현금`·`선불`·`계좌` 표기가 없으면 후불(CARD)로 본다. `일반 vip` 콜(52864)은 표기가 없으면 그대로 현금이다.
        val goodService = fields.paymentTexts.any { line ->
            line.contains(GOOD_SERVICE_NAME) || line.replace("-", "").contains(GOOD_SERVICE_NUMBER)
        }
        val cashMarked = fields.paymentTexts.any { line -> CASH_MARKS.any { line.contains(it) } }
        val payment = if (paymentRead.type == PaymentType.CASH && goodService && !cashMarked) {
            PaymentType.CARD
        } else {
            paymentRead.type
        }
        return ParsedCall(
            fromPlace = from,
            viaPlace = if (via != from && via != to) via else "",
            toPlace = to,
            amount = fields.amount,
            payment = payment,
            paymentKnown = paymentRead.marked || payment != paymentRead.type,
            status = if (fields.kind == LogiDetailKind.COMPLETE) CallStatus.COMPLETED else CallStatus.ASSIGNED,
            // `상세배차정보`·`상세완료정보` 자체가 **배차된 콜**의 화면이다 — 잡은 콜 글자가 따로 필요없다 (v1.1.21)
            dispatchMarked = true,
            // 경유콜 배지(`경)석촌동[노랑통닭]`, `경유/정자동…`)는 cleanPlace 가 떼어 내므로 **원문**에서 먼저 판정한다 (v1.1.15 · v1.1.41)
            hasViaBadge = PlaceNormalizer.hasViaBadge(fields.fromPlace) ||
                PlaceNormalizer.hasViaBadge(fields.toPlace) || via.isNotBlank(),
            // v1.1.44 — `발주사 이용개시번호`·`오더번호` 를 같은 콜의 고유 열쇠로 남긴다 (둘 다 있으면 둘 다)
            externalKey = CallExternalKey.logi(fields.orderNo, fields.clientOrderNo),
            rawTexts = fields.rawLines
        )
    }

    // ------------------------------------------------------------- 고유 번호 열쇠 (v1.1.44)

    /**
     * 한 건짜리 상세 화면에서 **콜 고유 번호**를 찾는다 — 지금은 콜마너 `운행번호`(v1.1.44).
     *
     * 로지 상세는 [logiDetailCall] 이 `발주사 이용개시번호`·`오더번호` 로 따로 열쇠를 만들어 이 길을 타지 않는다.
     */
    private fun screenExternalKey(lines: List<String>): String = colmanerExternalKey(lines)

    /** 콜마너 상세의 `운행번호` 이름표 */
    private val TRIP_NUMBER_LABEL = "운행번호"

    /** `운행번호` 값의 앞자리 숫자 — `198050332:An(카카오 ID:507618352)` → `198050332` */
    private val TRIP_NUMBER_HEAD = Regex("""^\s*(\d{5,})""")

    /** `운행번호` 괄호 안 `카카오 ID` — `카카오 ID:507618352` */
    private val TRIP_KAKAO_ID = Regex("""카카오\s*ID\s*[:：]?\s*(\d{4,})""", RegexOption.IGNORE_CASE)

    /** `운행번호` 값 다음 줄에서 멈추는 다른 칸·단추 — 값이 두 줄로 접혔을 때만 뒤를 덧붙인다 */
    private val TRIP_NUMBER_STOP = setOf(
        "고객위치", "출도경로", "길안내", "고객전화", "상황실", "상황실연락처", "적요", "요금", "현금",
        "입금합계", "차감합계", "접수시간", "배차시간", "운행상태", "운행 상태", "배차 취소", "배차취소",
        "도착알림", "도착 알림", "운행시작", "운행 시작"
    )

    /**
     * **콜마너 상세 화면의 `운행번호` 를 고유 열쇠로** (v1.1.44).
     *
     * 실기기 캡처 `55086`(2026-12-27 05:31): `운행번호` / `198050332:An(카카오` / `ID:507618352)` —
     * 값이 두 줄로 접혀서 온다. 앞자리 숫자(`198050332`)를 `cm:ride:198050332` 로, 괄호 안
     * `카카오 ID`(`507618352`)를 보조 열쇠 `cm:kakao:507618352` 로 묶어 저장한다.
     * 이름표와 값이 한 줄에 붙어 오는 화면(`운행번호 198050332:An(…)`)도 읽는다.
     */
    private fun colmanerExternalKey(lines: List<String>): String {
        val at = lines.indexOfFirst { line ->
            // 이름표만 있는 줄(`운행번호`)·콜론 붙임(`운행번호: …`)·띄어쓰기 붙임(`운행번호 198050332:…`) 모두
            clean(line).replace(" ", "").startsWith(TRIP_NUMBER_LABEL)
        }
        if (at < 0) return ""
        val value = buildString {
            // 이름표와 값이 한 줄에 붙어 있으면 그 뒷부분부터
            val head = clean(lines[at])
            if (head != TRIP_NUMBER_LABEL && head != "운행 번호") {
                val labelAt = head.indexOf(TRIP_NUMBER_LABEL)
                if (labelAt >= 0) append(head.substring(labelAt + TRIP_NUMBER_LABEL.length).trimStart(' ', ':', '：'))
            }
            var taken = 0
            var i = at + 1
            while (i < lines.size && taken < 2) {
                val line = clean(lines[i])
                i++
                if (line.isEmpty()) continue
                val compact = line.replace(" ", "")
                if (compact in TRIP_NUMBER_STOP || isButtonLabelLine(line)) break
                if (isNotEmpty()) append(' ')
                append(line)
                taken++
            }
        }.trim()
        if (value.isEmpty()) return ""
        val ride = TRIP_NUMBER_HEAD.find(value)?.groupValues?.get(1)
        val kakao = TRIP_KAKAO_ID.find(value)?.groupValues?.get(1)
        return CallExternalKey.colmaner(ride, kakao)
    }

    /** 발주사·적요에 적히는 **굿서비스** 이름 — 현금 표기가 없으면 후불 (v1.1.15 — 사용자 지시) */
    private const val GOOD_SERVICE_NAME = "굿서비스"

    /** 굿서비스 사무실 번호(`07089490500`) — 하이픈을 뺀 모양으로도 본다 */
    private const val GOOD_SERVICE_NUMBER = "07089490500"

    /** 현금 결제 표기 — 이 말이 함께 있으면 굿서비스 콜이라도 현금이 이다 */
    private val CASH_MARKS = listOf("현금", "선불", "계좌")

    /**
     * **요금 0 콜을 법인 후불 콜로 살릴지** (v1.1.3 — 실기기 제보 2026-12-12 `52594`).
     *
     * v1.1.1 은 `amount <= 0` 이어도 상태가 `배차`·`운행 중` 이면 살렸다. 그런데 콜마너 오더 목록·
     * 일반 화면은 잡은 콜 단추(`고객전화`·`출도경로`·`운행 중`)를 함께 그려, **대기 콜의 `0원` 카드**가
     * `ASSIGNED` 로 올라가 장부에 자동 등록됐다 (`가남읍 → 금당리천우한우가실분 0원`, 17:00).
     * 그래서 요금 0 은 **내가 잡은 콜을 그리는 자리**(배차 표 행·실시간 배차 상세 창·콜마너 배차 상세·
     * 접수 상세·탭 상세)에서 읽혔고, 같은 글자에 `0원`·`후불`·`법인` 표시나 배차 상태가 있을 때만 콜로 본다.
     * (요금이 있는 콜은 이 조건을 받지 않는다 — 지금까지 규칙 그대로다.)
     */
    private fun isZeroFareAssignedCall(
        draft: Draft,
        window: List<String>,
        lines: List<String>,
        statusText: List<String>,
        orderListScreen: Boolean,
        tabbedDetailCard: Boolean,
        singleCard: Boolean
    ): Boolean {
        // 1) 오더(대기) 목록 화면·대기 단추(`수락`·`받기`·`거부오더`·`자동배차`)가 있는 화면은 절대 아니다
        if (orderListScreen) return false
        if (hasWaitingMarker(statusText)) return false
        // 2) 내가 잡은 콜을 그리는 자리에서 읽혔을 때만
        //   표 행·실시간 배차 상세 창·접수 상세·탭 상세·**한 건짜리 배차 상세 화면**·**칸 이름표로 읽은 카드**
        //   (카카오T `출발 정자동 / 도착 역삼역 / 배차완료` 처럼 요금이 아직 0 인 법인콜 — v1.0.51 보호)
        val labeledSeat = singleCard &&
            window.any { clean(it) in FROM_LABELS } && window.any { clean(it) in TO_LABELS }
        val fromAssignedSeat = draft.assignedTable || draft.liveDetail ||
            isAcceptedDetail(statusText) || isSejongDetail(statusText) || tabbedDetailCard ||
            (singleCard && isDispatchDetailScreen(lines)) || labeledSeat
        if (!fromAssignedSeat) return false
        // 3) `0원`·`후불`·`법인` 표시나 배차·운행 중 상태가 함께 보여야 한다
        //   (배차 표 행은 [tableStatus] 가 이미 배차·완료·취소를 가려 준다 — 요금을 못 읽은 행도 살린다)
        return draft.assignedTable || hasZeroFareMark(statusText) ||
            hasWord(statusText, ASSIGNED_WORDS) || hasWord(statusText, DETAIL_WORDS)
    }

    /**
     * **콜마너 배차 상세 화면의 머리 칸** (v1.1.3) — `지사명`·`고객명`·`적요`·`경로거리`·`배차 취소`.
     *
     * 콜마너 상세는 이 칸들을 늘 그리지만 오더 목록(`잔액`·`전체 ~ 조회`·`최신`)에는 없다.
     * 요금 줄을 접근성이 읽지 못해 금액이 0 으로 비는 상세 화면(실기기 2026-12-06 13:08)을
     * 오더 목록의 0원 카드와 가른다.
     */
    private fun isDispatchDetailScreen(lines: List<String>): Boolean =
        lines.any { line ->
            val text = clean(line)
            DISPATCH_DETAIL_MARKS.any { text.contains(it) }
        }

    /** 콜마너 배차 상세에만 있는 칸·단추 이름 */
    private val DISPATCH_DETAIL_MARKS = listOf(
        "지사명", "고객명", "적요", "경로거리", "경로 거리", "배차 취소", "배차취소"
    )

    /**
     * **요금 0 을 법인 후불로 밝히는 표시** (v1.1.3) — `요금 0원`·`현금 0원`·`예상 후불요금 : 0원`·`후불`·`법인`.
     * 요금 칸이 숫자 하나 `0` 으로만 오는 표 행(`출발지 | 도착지 | 요금` 아래 `0`)도 0원 표시다.
     */
    private fun hasZeroFareMark(texts: List<String>): Boolean = texts.any { line ->
        val text = compact(line)
        if (text.isEmpty()) return@any false
        text.contains("0원") || text.contains("후불") || text.contains("법인") ||
            text == "0" || text.endsWith("요금0") || text.endsWith(":0")
    }

    /**
     * **콜마너(CallManer) 과거 운행 내역 조회 화면은 콜이 아니다** (v1.0.58 — 실기기 캡처 `50996`, 2026-12-05 01:07).
     *
     * 화면: `이천농협설봉지점  잔액 : 146,329원` / `전체 ∨ ~ 조회` / `2026-12-04 21:45:23` /
     * `출발지 ●정장)논현.서울황태본점(논현로…` / `도착지 법]용인동천동14` / `요금 50K` /
     * `운행 상태 운행 종료` / `더 보기` / `건수 1` · `운행요금 50,000` · `수수료 10,000` / `함께 가기 등록`.
     * 이미 끝난 운행을 **다시 조회만** 한 화면인데, `운행 종료` 가 [COMPLETED_WORDS] 의 `운행 완료` 쪽으로 읽혀
     * 1시간 뒤에 같은 콜이 자동 입력됐다.
     *
     * 실시간 잡은 콜 상세도 같은 `건수 / 운행요금 / 수수료` · `함께 가기 등록` 을 그리지만
     * `운행 상태  운행시작 >` 이다 — 그래서 **상태 줄이 끝난 운행일 때만** 막고,
     * 둘째 길은 **기간 조회(`전체 ~ 조회`) + 합계 칸 세 개**가 함께 보일 때만 막는다.
     * (운행이 끝나는 순간의 화면을 막아도 그 콜은 배차·운행 중 화면에서 이미 `잡은 콜` 로 들어가 있다)
     */
    private fun isPastTripLookup(lines: List<String>): Boolean {
        // 0) 화면에 **실시간 배차·운행 중 신호**가 있으면 조회 화면이 아니다 (v1.0.60 — 1번 조건보다 먼저 본다)
        //  콜마너 운행 내역은 위에 방금 잡은 콜(`운행 상태  운행시작 >`), 아래에 이미 끝난 콜
        //  (`운행 상태  운행 종료`)을 **한 화면에 함께** 그린다 (실기기 2026-12-05 21:26).
        //  아래 카드 하나의 `운행 종료` 로 화면 전체를 버리면 위쪽 살아 있는 콜(=보험 적용 전,
        //  꼭 등록해야 하는 콜)을 통째로 놓쳤다. 살아 있는 신호가 있으면 조회 화면으로 보지 않는다.
        //  단 `운행 상태` 값이 **모두** 끝난 운행이면 신호가 섞여 있어도 조회 화면이다 (`50996`).
        if (hasLiveDispatchSignal(lines) && !allStatusRowsEnded(lines)) return false
        // 1) `운행 상태` 오른쪽(같은 줄 또는 바로 밑 두 줄)이 **끝난 운행**이다
        val ended = lines.indices.any { i ->
            val text = clean(lines[i])
            if (!text.contains(TRIP_STATUS_LABEL)) return@any false
            val window = lines.subList(i, minOf(lines.size, i + 3)).map { clean(it) }
            window.any { line -> TRIP_ENDED_WORDS.any { it.isNotEmpty() && line.replace(" ", "").contains(it) } }
        }
        if (ended) return true
        // 2) 기간 조회 화면 — `전체 ~ 조회` 위에 기간 칸, 아래에 `건수`·`운행요금`·`수수료` 합계와 `함께 가기 등록`
        val compacts = lines.map { compact(it) }
        if (compacts.none { it == TRIP_LOOKUP_BUTTON }) return false
        val summaryCells = compacts.count { line ->
            line == "건수" || line.startsWith("운행요금") || line.startsWith("수수료") ||
                line.startsWith("함께가기등록")
        }
        return summaryCells >= 3
    }

    /** 콜마너 상세·조회 화면의 상태 줄 이름표 */
    private const val TRIP_STATUS_LABEL = "운행 상태"

    /**
     * **예약 날짜가 오늘이 아닌 예약콜**인지 (v1.1.1 — 사용자 제보: 로지 `배차` 탭).
     *
     * 로지 배차 탭에는 과거·미래 예약콜이 `출발지 : [예약 5일8:30]즉후/...` · `12/16(수)` · `12.16수)` 처럼
     * 남아 있다. 배차 탭에 보인다는 이유로 잡으면 아직 일어나지 않은 운행이 장부에 들어간다.
     *
     * - `[예약 N일…]` — 일(day)만 있으므로 **오늘·어제와 같은 날일 때만** 통과
     * - `12/16(수)` · `12.16수)` — 월·일이 있으면 그 날과 견준다
     * - `예약` 글자만 있고 날짜를 못 읽으면 막지 않는다 (오늘 예약일 수 있다)
     */
    internal fun reservedOnOtherDay(
        texts: List<String>,
        today: java.time.LocalDate = java.time.LocalDate.now()
    ): Boolean {
        val compacted = compact(texts.joinToString(" "))
        if (compacted.isEmpty()) return false
        val yesterday = today.minusDays(1)
        fun sameDay(day: Int) = day == today.dayOfMonth || day == yesterday.dayOfMonth
        val hasReserve = compacted.contains("예약")

        // 1) `[예약 5일8:30]` · `예약 19일8:30`
        if (hasReserve) {
            val dayOnly = Regex("예약\\s*(\\d{1,2})\\s*일").find(compacted)
            if (dayOnly != null) {
                val day = dayOnly.groupValues[1].toIntOrNull()
                if (day != null) return !sameDay(day)
            }
        }
        // 2) `12/16(수)` · `12.16수)` — 월·일 + 요일
        val withWeekday = Regex(
            "(\\d{1,2})\\s*[./]\\s*(\\d{1,2})\\s*[(（]?\\s*[월화수목금토일]\\s*[)）]?"
        ).find(compacted)
        if (withWeekday != null) {
            val month = withWeekday.groupValues[1].toIntOrNull() ?: 0
            val day = withWeekday.groupValues[2].toIntOrNull() ?: 0
            if (month in 1..12 && day in 1..31) {
                val sameMonth = month == today.monthValue || month == yesterday.monthValue
                return !(sameMonth && sameDay(day))
            }
        }
        // 3) `예약` + `12/16` — 요일이 없어도 월·일이 읽히면 견준다
        if (hasReserve) {
            val monthDay = Regex("(\\d{1,2})\\s*[./]\\s*(\\d{1,2})").find(compacted)
            if (monthDay != null) {
                val month = monthDay.groupValues[1].toIntOrNull() ?: 0
                val day = monthDay.groupValues[2].toIntOrNull() ?: 0
                if (month in 1..12 && day in 1..31) {
                    return !(month == today.monthValue && sameDay(day))
                }
            }
        }
        return false
    }

    /** `운행 상태` 값이 **예약** — 아직 출발 전인 미래 콜 (v1.1.1) */
    private val TRIP_RESERVED_WORDS = listOf("예약")

    /**
     * 화면의 `운행 상태` 값 중 **예약**이 있는지 (v1.1.1).
     * `예약)` 배지·`예약콜 리스트` 같은 다른 글자가 아니라 **`운행 상태` 줄의 값**만 본다.
     */
    private fun hasReservedStatusRow(lines: List<String>): Boolean =
        tripStatusValues(lines).any { value ->
            TRIP_RESERVED_WORDS.any { word -> value.contains(word) }
        }

    /**
     * **아직 오지 않은 예약 콜**인지 — `잡은 콜`·자동 등록을 보류한다 (v1.1.1).
     *
     * - 콜마너 상세의 `운행 상태  예약` — 손님을 만나 `운행시작` 으로 바뀔 때 장부에 넣는다
     * - 로지 `[예약 5일8:30]` 처럼 예약 시각이 **지금보다 30분 넘게 뒤**일 때 (같은 날짜일 때만)
     *
     * 보류한 콜은 [CallStatus.DROPPED] 로 남아 `떴던 콜` 목록에 보이고, `운행시작` 화면을 읽으면
     * 같은 콜이 [CallStatus.ASSIGNED] 로 올라가 그때 장부에 들어간다.
     */
    internal fun isReservedAhead(
        texts: List<String>,
        now: java.time.LocalDateTime = java.time.LocalDateTime.now()
    ): Boolean {
        if (hasReservedStatusRow(texts)) return true
        val compacted = compact(texts.joinToString(" "))
        if (!compacted.contains("예약")) return false
        val time = Regex("예약\\s*(?:\\d{1,2}\\s*일)?\\s*(\\d{1,2})\\s*:\\s*(\\d{2})").find(compacted)
            ?: return false
        val hour = time.groupValues[1].toIntOrNull() ?: return false
        val minute = time.groupValues[2].toIntOrNull() ?: return false
        if (hour !in 0..23 || minute !in 0..59) return false
        // `예약 N일` — 오늘 날짜가 아니면 [reservedOnOtherDay] 가 따로 본다
        val day = Regex("예약\\s*(\\d{1,2})\\s*일").find(compacted)
            ?.groupValues?.get(1)?.toIntOrNull()
        if (day != null && day != now.dayOfMonth) return false
        val target = java.time.LocalTime.of(hour, minute)
        return target.isAfter(now.toLocalTime().plusMinutes(30))
    }

    /**
     * **공지사항 창의 제목·머리** (v1.0.66 — 실기기 2026-12-08 캡처 `51508`).
     *
     * 카카오T 대리는 `공지사항` 창에 `카카오 T 대리팀입니다` · `연말 이벤트 진행 안내` 같은
     * 제목과 긴 본문을 그린다. 본문에는 날짜·금액·화살표가 섞여 있어 콜 카드로 읽히기 쉽다.
     * 공지 창은 콜 화면이 아니므로 화면을 통째로 건너뛴다.
     */
    private val NOTICE_SCREEN_WORDS = listOf("공지사항", "공지 사항", "대리팀입니다", "이벤트 진행 안내")

    /**
     * 화면이 **공지사항·이벤트 안내 창**인지 (v1.0.66).
     *
     * 다만 콜 목록 사이에 공지 배너가 한 줄 끼어 든 화면도 있어,
     * 콜 카드의 글자(이름표·수락 단추·결제 칸)가 함께 보이면 화면을 버리지 않는다 —
     * 그 콜을 잃지 않는 쪽이 먼저다.
     */
    private fun isNoticeScreen(lines: List<String>): Boolean {
        val hasTitle = lines.any { line -> NOTICE_SCREEN_WORDS.any { line.contains(it) } }
        if (!hasTitle) return false
        val hasCallField = lines.any { clean(it) in ALL_LABELS } ||
            lines.any { clean(it) in ACCEPT_WORDS }
        return !hasCallField
    }

    /**
     * 이 화면이 **공지사항·이벤트 안내 창 하나**인지 — 진단용 `최근 읽은 콜 화면` 스냅샷에도 남기지 않는다 (v1.1.44).
     *
     * 실기기 캡처 `55082`·`55084`(2026-12-27 05:26, 카카오T 대리): `공지사항` / `12/23 연말 이벤트 진행 안내`
     * 본문이 마지막으로 읽은 화면을 덮어, 사용자가 `최근 읽은 콜 화면` 으로 콜 화면을 볼 수 없었다.
     * 공지 창은 콜 화면이 아니므로 ([isNoticeScreen]) [CallCaptureService] 가 이 스냅샷 기록을 건너뛴다.
     * 콜 목록 사이에 공지 배너가 끼어 콜 카드 글자가 함께 보이는 화면은 공지 전용이 아니므로 그대로 남긴다.
     */
    fun isNoticeOnlyScreen(texts: List<String>): Boolean = isNoticeScreen(normalize(texts))

    /**
     * **로지 수입·과거 오더 조회 화면의 탭** (v1.0.73 — 실기기 2026-12-09 로지 D3 캡처).
     *
     * 화면: `일별수입 | 월별수입 | 입출금내역 | 과거오더` / `2026-12-02 ~ 2026-12-09 검색` /
     * 머리 `날짜 | 배차 | 완료 | 출발지 | 도착지 | 요금 | 적요` /
     * 행 `12-03 | 03:20 | 03:46 | 분당정자동젤… | 백현동양평해… | 20- | 현금` / `닫기`.
     * 여기에 `출발지 | 도착지 | 요금` 이 표 머리로 들어 있어 **실시간 배차 표로 읽히고**,
     * 며칠 전에 타고 이미 끝난 콜이 오늘 운행으로 자동 입력됐다 (사용자: `14:48 정자동 → 백현동 20,000원`).
     */
    private val PAST_HISTORY_TABS = listOf("과거오더", "과거 오더", "일별수입", "일별 수입", "월별수입", "월별 수입", "입출금내역", "입출금 내역")

    /**
     * 화면이 **수입·과거 오더 조회 화면**인지 (v1.0.73).
     *
     * 두 길로 본다.
     *  1) `일별수입`·`월별수입`·`입출금내역`·`과거오더` 탭이 보인다.
     *  2) 표 머리에 **`날짜`** 가 있고 `출발지`·`도착지` 칸이 함께 있다 — 실시간 `배차` 표에는 날짜 칸이 없다.
     *
     * 이미 끝난 운행 기록만 늘어놓는 화면이므로 `잡은 콜`·`떴던 콜` 어느 쪽에도 넣지 않는다.
     * 지금 타고 있는 콜의 상세·운행 화면은 이 탭들을 그리지 않아 영향이 없다.
     */
    private fun isPastHistoryScreen(lines: List<String>): Boolean {
        if (lines.any { line -> PAST_HISTORY_TABS.any { line.contains(it) } }) return true
        val set = lines.map { compact(it) }.toSet()
        if (set.none { PAST_HISTORY_DATE_CELL.matches(it) }) return false
        return "출발지" in set && "도착지" in set && ("배차" in set || "완료" in set)
    }

    /** 과거 오더 표의 날짜 칸 — `12-03` · `2026-12-03` */
    private val PAST_HISTORY_DATE_CELL = Regex("""^(?:\d{4}-)?\d{1,2}-\d{1,2}$""")

    /** 날짜 칸이 따로 있는 표 행 — `12-03` (예약 콜은 `12/11(금)10:00)` 처럼 장소 칸에 붙어 온다) */
    private fun hasPastDateCell(texts: List<String>): Boolean =
        texts.any { PAST_HISTORY_DATE_CELL.matches(compact(it)) }

    /**
     * **실시간 배차·운행 중 화면의 신호** (v1.0.59).
     *
     * 이 낱말이 화면 어딘가에 있으면 [isPastTripLookup] 의 둘째 길(기간 조회 + 합계 칸)로 막지 않는다.
     * 띄어쓰기를 뺸 글자로 견주어 `운행중`·`운행 중`·`운행시작`·`운행 시작` 을 함께 본다.
     * `배차 취소` 는 잡은 콜 상세의 단추다 (v1.0.48) — 취소 **결과**([CANCEL_RESULT_WORDS])와 다르다.
     */
    private val LIVE_DISPATCH_WORDS = listOf(
        "운행시작", "운행중", "배차취소", "운행시작을눌러야"
    )

    /**
     * `운행 상태` 줄의 값 — 이름표 오른쪽 글자, 없으면 바로 밑줄 (v1.0.60).
     * `운행 상태 운행시작 >` · `운행 상태` + `운행 종료` 두 모양을 함께 읽는다.
     */
    private fun tripStatusValues(lines: List<String>): List<String> {
        val out = ArrayList<String>(2)
        lines.indices.forEach { i ->
            val text = clean(lines[i])
            if (!text.contains(TRIP_STATUS_LABEL)) return@forEach
            val tail = compact(text.substring(text.indexOf(TRIP_STATUS_LABEL) + TRIP_STATUS_LABEL.length))
            val value = tail.ifEmpty { lines.getOrNull(i + 1)?.let { compact(it) }.orEmpty() }
            out.add(value)
        }
        return out
    }

    /**
     * 화면의 `운행 상태` 값이 **모두 끝난 운행**인지 (v1.0.60).
     * 새 콜(`운행시작`)과 끝난 콜(`운행 종료`)이 한 화면에 있을 때는 `false` 다.
     */
    private fun allStatusRowsEnded(lines: List<String>): Boolean {
        val values = tripStatusValues(lines)
        if (values.isEmpty()) return false
        return values.all { value -> TRIP_ENDED_WORDS.any { value.contains(it) } }
    }

    /** 화면에 실시간 배차·운행 중 신호가 있는지 — 띄어쓰기를 뺀 글자로 본다 */
    private fun hasLiveDispatchSignal(lines: List<String>): Boolean {
        val compacted = lines.map { compact(it) }
        return LIVE_DISPATCH_WORDS.any { word -> compacted.any { it.contains(word) } }
    }

    /**
     * **이름표가 지워진 실시간 배차 상세 창**의 한 건 (v1.0.59).
     *
     * 분할 화면은 위 창 오더 표 머리(`출발지`·`도착지`)와 아래 창 상세의 이름표가 같은 글자라,
     * [normalize] 가 뒤에 온 상세 창의 `출발지`·`도착지` 줄을 지워 버린다. 그래서 이름표 대신
     * **`요금` 칸 바로 위의 장소 두 줄**을 읽는다 — 콜마너 상세는 `출발지 / 도착지 / 요금` 순서다.
     */
    private fun tripDetailDrafts(lines: List<String>): Draft? {
        for (fareAt in lines.indices) {
            if (!compact(lines[fareAt]).startsWith(FARE_HEADER)) continue
            if (fareAmountAt(lines, fareAt) <= 0) continue
            val places = ArrayList<Int>(2)
            var i = fareAt - 1
            while (i >= 0 && places.size < 2 && fareAt - i <= TRIP_DETAIL_LOOK) {
                val candidate = cleanPlace(lines[i])
                if (candidate.isNotBlank() && candidate !in ALL_LABELS && looksLikeAddress(candidate)) {
                    places.add(i)
                }
                i--
            }
            if (places.size < 2) continue
            val fromIdx = places[1]
            val toIdx = places[0]
            val from = cleanPlace(lines[fromIdx])
            val to = cleanPlace(lines[toIdx])
            if (from.isBlank() || to.isBlank() || from == to) continue
            return Draft(
                route = Route(from, "", to),
                start = fromIdx,
                end = toIdx,
                ownLines = liveCardLines(lines, fromIdx, toIdx),
                liveDetail = true
            )
        }
        return null
    }

    /**
     * **분할 창에서 이름표·`요금` 칸이 지워진 실시간 배차 상세**의 한 건 (v1.0.59).
     *
     * 위 창 오더 표와 아래 창 상세가 `출발지`·`도착지`·`요금` 을 똑같이 그려 [normalize] 가 아래 창의 칸 이름을 지운다.
     * 그래서 **접수 시각 뒤의 장소 두 줄**을 쓴다 — 콜마너 상세는 `시각 / 출발지 / 도착지 / 요금` 순서다.
     */
    private fun tripTimeDrafts(lines: List<String>): Draft? {
        val at = lines.indexOfLast { TRIP_TIME_LINE.matches(clean(it)) }
        if (at < 0) return null
        val places = ArrayList<Int>(2)
        var i = at + 1
        while (i < lines.size && places.size < 2 && i <= at + TRIP_DETAIL_LOOK) {
            val candidate = cleanPlace(lines[i])
            if (candidate.isNotBlank() && candidate !in ALL_LABELS && looksLikeAddress(candidate)) places.add(i)
            i++
        }
        if (places.size < 2) return null
        val from = cleanPlace(lines[places[0]])
        val to = cleanPlace(lines[places[1]])
        if (from.isBlank() || to.isBlank() || from == to) return null
        return Draft(
            route = Route(from, "", to),
            start = places[0],
            end = places[1],
            ownLines = liveCardLines(lines, places[0], places[1]),
            liveDetail = true
        )
    }

    /** 콜마너 상세 머리의 접수 시각 — `2026-12-05 20:16:01` */
    private val TRIP_TIME_LINE = Regex("""^\d{4}[-./]\d{1,2}[-./]\d{1,2}\s+\d{1,2}:\d{2}(?::\d{2})?$""")

    /** `요금` 칸 자신 또는 바로 밑줄에서 읽히는 금액 — `요금 35K`, `요금` / `35K` 둘 다 */
    private fun fareAmountAt(lines: List<String>, fareAt: Int): Int {
        val own = amountsIn(clean(lines[fareAt]), nearRoute = true).filter { it.value in MIN_AMOUNT..MAX_AMOUNT }
        if (own.isNotEmpty()) return own.maxOf { it.value }
        if (fareAt + 1 >= lines.size) return 0
        return amountsIn(clean(lines[fareAt + 1]), nearRoute = true)
            .filter { it.value in MIN_AMOUNT..MAX_AMOUNT && it.score >= 80 }
            .maxOfOrNull { it.value } ?: 0
    }

    /** `요금` 칸 위에서 출발지·도착지 줄을 찾아보는 거리 */
    private const val TRIP_DETAIL_LOOK = 6

    /**
     * 화면이 **실시간 배차 상세 창**을 함께 그리고 있는지 (v1.0.59).
     *
     * 콜마너 분할 화면은 위 창(오더 목록)과 아래 창(배차 상세)을 함께 그린다 — 접근성은 두 창을 한 줄로 넘긴다.
     * `운행 상태` 줄과 실시간 신호가 함께 보이면 아래 창이 잡은 콜 상세다.
     * 끝나 버린 조회 화면(`운행 상태 운행 종료`)은 [isPastTripLookup] 이 먼저 걼러 내므로 여기 오지 않는다.
     */
    private fun isLiveTripDetail(lines: List<String>): Boolean =
        lines.any { clean(it).contains(TRIP_STATUS_LABEL) || compact(it).contains("운행상태") } &&
            hasLiveDispatchSignal(lines)

    /**
     * **실시간 배차 카드 한 장의 글자 범위** (v1.0.60 — 실기기 2026-12-05 21:26).
     *
     * 콜마너 운행 내역은 위에 방금 잡은 콜, 아래에 이미 끝난 콜을 함께 그린다.
     * 카드 전체([windowLines])를 쓰면 아래 카드의 `운행 종료`·`요금 35K` 가 이 카드의 글자로 섞여
     * 상태가 `운행 완료` 로 내려가고 요금도 엉뚱한 숫자가 된다.
     * 그래서 다음 중 먼저 오는 곳에서 끊는다 —
     *  · 이 카드의 `운행 상태` 줄(값이 따로 오면 그 줄까지)
     *  · 다음 카드의 접수 시각 줄(`2026-12-05 20:16:01`)
     *  · 다음 카드의 `출발지`·`도착지` 칸
     */
    private fun liveCardLines(lines: List<String>, start: Int, end: Int): List<String> {
        val from = maxOf(0, start - 1)
        var to = end
        var i = end + 1
        val limit = minOf(lines.size - 1, end + TRIP_CARD_TAIL)
        while (i <= limit) {
            val text = clean(lines[i])
            when {
                text.isEmpty() -> i++
                text.contains(TRIP_STATUS_LABEL) -> {
                    to = i
                    // `운행 상태` / `운행시작 >` 처럼 값이 아래 줄에 오면 그 줄까지만 넣는다
                    val next = lines.getOrNull(i + 1)?.let { clean(it) }.orEmpty()
                    if (next.isNotEmpty() && !TRIP_TIME_LINE.matches(next) &&
                        !next.contains(TRIP_STATUS_LABEL) && !isTripPlaceField(next)
                    ) to = i + 1
                    break
                }
                TRIP_TIME_LINE.matches(text) || isTripPlaceField(text) -> break
                else -> {
                    to = i
                    i++
                }
            }
        }
        return lines.subList(from, to + 1)
    }

    /** 카드의 장소 칸 줄인지 — `출발지 …` · `도착지 …` (다음 카드가 시작되는 자리) */
    private fun isTripPlaceField(text: String): Boolean =
        FROM_LABELS.any { text.startsWith("$it ") } || TO_LABELS.any { text.startsWith("$it ") }

    /** 실시간 배차 카드에서 아래 카드로 넘어가지 않게 보는 줄 수 */
    private const val TRIP_CARD_TAIL = 4

    /** 콜마너 조회 화면의 `조회` 단추 */
    private const val TRIP_LOOKUP_BUTTON = "조회"

    /** 이미 끝난 운행의 상태 값 — 띄어쓰기를 뺀 글자로 견준다 (`운행 종료`·`운행종료`) */
    private val TRIP_ENDED_WORDS = listOf("운행종료", "운행완료", "정산완료", "하차완료", "결제완료")

    /**
     * 각 줄이 어느 카드의 글자인지 — 카드 범위(`start..end`)에서 가장 가까운 카드의 `start` 값을 담는다.
     * 거리가 같으면 **위에 있는 카드**의 것으로 본다 (콜 카드는 구간 아래에 요금이 오는 경우가 많다).
     */
    private fun ownersOf(size: Int, drafts: List<Draft>): IntArray {
        val owners = IntArray(size) { drafts.first().start }
        for (i in 0 until size) {
            var best = drafts.first().start
            var bestDist = Int.MAX_VALUE
            drafts.forEach { draft ->
                val dist = when {
                    i < draft.start -> draft.start - i
                    i > draft.end -> i - draft.end
                    else -> 0
                }
                if (dist < bestDist) {
                    bestDist = dist
                    best = draft.start
                }
            }
            owners[i] = best
        }
        return owners
    }

    /** 그 줄(또는 바로 앞 줄)이 이벤트·프로모션·혜택 배너인지 — 배너 금액은 콜 요금이 아니다 (v1.0.72) */
    private fun isPromoContext(lines: List<String>, index: Int): Boolean {
        if (isPromoLine(lines[index]) || isBannerLine(lines[index])) return true
        return index > 0 && (isPromoLine(lines[index - 1]) || isBannerLine(lines[index - 1]))
    }

    /**
     * 이 카드의 금액 — 가장 가까운 카드로 배정된 줄에서 표기가 가장 확실한 것
     *
     * @param skipBefore 이 줄 번호보다 위에 있는 금액은 이 화면의 **머리 숫자**(잔액·합계)라 요금으로 쓰지 않는다.
     *   목록 화면(`drafts.size > 1`)의 머리에는 대구 앱의 **지갑 잔액**(`37,431원`·`68,472원`)이 앉아 있고,
     *   그것이 첫 카드의 요금으로 새어 둘어갔다 (v1.1.21).
     */
    private fun chooseAmount(
        lines: List<String>,
        draft: Draft,
        owners: IntArray,
        skipBefore: Int = 0
    ): Int {
        var nearScore = -1
        var nearValue = 0
        var farScore = -1
        var farValue = 0
        lines.forEachIndexed { i, line ->
            if (owners.getOrElse(i) { -1 } != draft.start) return@forEachIndexed
            // 목록 머리의 잔액·합계 — 금액만 적힌 줄이면 이 콜의 요금이 아니다 (v1.1.21)
            if (i < skipBefore && MONEY_ONLY.matches(clean(line))) return@forEachIndexed
            if (isMoneySummary(lines, i)) return@forEachIndexed
            // 이벤트·프로모션 배너의 상금은 이 콜의 요금이 아니다 (v1.0.72)
            //  — `3콜 타주실 거죠 → 4콜은 더 좋아요` 옆의 `60,000원`
            if (isPromoContext(lines, i)) return@forEachIndexed
            val near = i >= draft.start - NEAR_LINES && i <= draft.end + NEAR_LINES
            for (money in amountsIn(line, nearRoute = near)) {
                if (money.value !in MIN_AMOUNT..MAX_AMOUNT) continue
                if (near) {
                    if (money.score > nearScore || (money.score == nearScore && money.value > nearValue)) {
                        nearScore = money.score
                        nearValue = money.value
                    }
                } else if (money.score >= 80) {
                    if (money.score > farScore || (money.score == farScore && money.value > farValue)) {
                        farScore = money.score
                        farValue = money.value
                    }
                }
            }
        }
        return when {
            nearScore >= 0 -> nearValue
            farScore >= 0 -> farValue
            else -> 0
        }
    }

    /** 화면에 콜 카드처럼 보이는 글자가 있는지 — 접근성 서비스가 곧바로 파싱할지 정할 때 쓴다 */
    fun looksLikeCallScreen(texts: List<String>): Boolean {
        val lines = normalize(texts)
        if (lines.size < 2) return false
        val hasRoute = lines.any { lineHasRoute(it) } || lines.any { clean(it) in ALL_LABELS }
        if (!hasRoute) return false
        return detectAmount(lines) > 0 || lines.any { clean(it) in ALL_LABELS } ||
            lines.any { line -> DROPPED_WORDS.any { line.contains(it) } }
    }

    // ------------------------------------------------------------- 상태

    fun detectStatus(texts: List<String>): CallStatus = statusFor(texts, allowDetail = false)

    /**
     * 한 콜(또는 한 화면)의 상태.
     *
     * 1. 대기 오더 목록 글자(`거부오더`·`근처기사님수`·`수락`)가 있으면 **떴던 콜** — 배차·운행 낱말보다 세다
     * 2. `운행 완료` 낱말 → 운행 완료
     * 3. 취소·놓침 낱말 → 떴던 콜
     * 4. `배차완료`·`운행 중` 낱말 → 배차
     * 5. 아무 낱말도 없으면 떴던 콜 (단 [allowDetail] 이면 배차 상세로 보고 배차)
     */
    private fun statusFor(texts: List<String>, allowDetail: Boolean): CallStatus {
        // **이벤트·프로모션 줄은 상태를 정하지 않는다** (v1.0.72) — `운행 완료` 배너에 이벤트 문구가 붙어
        // `3콜 타주실 거죠 → 4콜은 더 좋아요` 가 `운행 완료` 콜로 장부에 들어갔다.
        val statusLines = texts.filterNot { isPromoLine(clean(it)) }
        if (hasWaitingMarker(statusLines)) return CallStatus.DROPPED
        if (hasWord(statusLines, COMPLETED_WORDS)) return CallStatus.COMPLETED
        // `콜이 취소되었습니다`·`배차가 취소` 처럼 **취소 결과**만 취소다 — `콜 취소` 단추는 여기 없다
        if (hasWord(statusLines, CANCEL_RESULT_WORDS)) return CallStatus.DROPPED
        // 대구사랑·대구시민 `오더상세` — `취소요청`·`완 료[587초]`·`대 기` 가 함께 있으면 배차된 잡은 콜 (v1.0.56)
        if (isAcceptedDetail(statusLines)) return CallStatus.ASSIGNED
        // 대구세종(`세종연합`) `접수내역확인` — 접수 상세는 이미 잡은 콜이다 (v1.0.57)
        if (isSejongDetail(statusLines)) return CallStatus.ASSIGNED
        // **잡은 콜 상세 화면의 `배차 취소` 단추**는 상태가 아니다 (v1.0.48) —
        // 콜마너 상세는 `운행 상태 운행시작` 과 `배차 취소` 단추를 함께 그린다 (실기기 2026-12-03 01:14)
        if (hasWord(statusLines, CANCEL_BUTTON_WORDS) && hasWord(statusLines, DETAIL_WORDS)) return CallStatus.ASSIGNED
        // 운행 중 단추(`출발지로 이동`·`고객에게 도착알림` …)가 있으면 `콜 취소` 단추보다 이쪽이 이긴다
        if (hasWord(statusLines, DRIVING_WORDS)) return CallStatus.ASSIGNED
        if (hasWord(statusLines, DROPPED_WORDS)) return CallStatus.DROPPED
        if (hasWord(statusLines, ASSIGNED_WORDS)) return CallStatus.ASSIGNED
        return if (allowDetail) CallStatus.ASSIGNED else CallStatus.DROPPED
    }

    /**
     * 낱말은 **한 줄 안에서** 찾는다 (v1.0.38).
     *
     * 예전에는 화면 글자를 `" "` 로 이어 붙여 찾았는데, 그렇게 하면 탭 이름 `오더 | 배차 | 완료` 가
     * `"오더 배차 완료"` 가 되어 **`배차 완료`** 로 읽혔다 — 로지 오더 목록이 통째로 `잡은 콜` 이 된 진짜 원인.
     */
    private fun hasWord(texts: List<String>, words: List<String>): Boolean =
        texts.any { line -> words.any { line.contains(it) } }

    /** 대기 오더 목록의 글자가 있는지 — `거부오더`·`근처기사님수`·`수락`·`거절` */
    private fun hasWaitingMarker(texts: List<String>): Boolean =
        texts.any { line ->
            val text = clean(line)
            WAITING_WORDS.any { word ->
                if (word in WAITING_BUTTON_WORDS) isButtonLine(text, word) else text.contains(word)
            }
        }

    /** 줄이 단추 하나인지 — `받기` · `콜 받기` · `수락` (안내 문장 속 `… 받기` 는 아니다) */
    private fun isButtonLine(text: String, word: String): Boolean =
        text == word || text.replace(" ", "") == word

    private fun hasStatusWord(texts: List<String>): Boolean =
        hasWord(texts, COMPLETED_WORDS) || hasWord(texts, DROPPED_WORDS) ||
            hasWord(texts, ASSIGNED_WORDS) || hasWaitingMarker(texts)

    /** `오더` · `배차` · `완료` 탭이 모두 보이는 목록 화면인지 */
    private fun isTabbedList(lines: List<String>): Boolean {
        val set = lines.map { clean(it) }.toSet()
        return TAB_WORDS.all { it in set }
    }

    /** 잡은 콜 상세·운행 화면의 단추(`상세보기`·`길안내`·`운행시작`)가 화면 어딘가에 있는지 */
    private fun hasDetailWord(lines: List<String>): Boolean =
        lines.any { line -> DETAIL_WORDS.any { line.contains(it) } }

    /**
     * `오더` 탭(대기 오더 목록) 화면인지 — 표 머리 `거리`/`출발지`/`도착지` 또는 검색·자동배차 단추.
     * 이 화면의 콜은 잡지 않은 오더이므로 상태를 무조건 `떴던 콜`로 둔다 (v1.0.38).
     */
    private fun isOrderListScreen(lines: List<String>): Boolean {
        val set = lines.map { clean(it) }.toSet()
        // 오더 탭 표 머리 — `거리 | 출발지 | 도착지`
        if (ORDER_HEADER_DISTANCE in set) return true
        return ORDER_LIST_WORDS.any { word -> lines.any { it.contains(word) } }
    }

    /** `배차`·`완료` 목록의 표 머리(`출발지`·`도착지`·`요금`)가 모두 보이는지 */
    private fun isAssignedHeader(lines: List<String>): Boolean {
        val set = lines.map { clean(it) }.toSet()
        return ASSIGNED_HEADER.all { it in set }
    }

    /**
     * `배차`·`완료` 탭의 표 머리 줄 위치 (`출발지 → 도착지 → 요금`) — 없으면 null (v1.0.39).
     *
     * 1. 세 칸이 나란히 있는 보통 경우 (`출발지`, `도착지`, `요금`)
     * 2. 3단 분할처럼 `출발지`·`도착지` 가 **앞쪽 `거리 | 출발지 | 도착지` 머리와 같은 글자라 한 번만 남은 경우**
     *    — `요금` 앞 어딘가에 `출발지 → 도착지` 짝이 있으면 그 `요금` 이 표 머리다.
     *    (`오더` 목록의 `거리` 머리와 혼동하지 않도록 `요금` 을 반드시 요구한다)
     */
    private fun fareHeaderIndex(lines: List<String>): TableHeader? {
        // 대구시민·대구사랑 `오더` 목록의 네 칸 머리(`거리 | 출발지 | 도착지 | 요금`)는 **배차 표가 아니다** (v1.1.20)
        val orderAt = orderTableHeaderAt(lines)
        // 1) `출발지 | 도착지 | 요금` 이 나란히 (칸에 정렬 표시가 붙어도 머리로 본다)
        for (i in 0..lines.size - 3) {
            if (orderAt != null && i >= orderAt && i <= orderAt + 3) continue
            if (isHeaderCell(lines[i], FROM_LABELS) && isHeaderCell(lines[i + 1], TO_LABELS) &&
                isFareHeaderCell(lines[i + 2])
            ) return TableHeader(i, i + 2)
        }
        // 2) 세 칸이 한 줄로 합쳐 들어온 경우 — `출발지 도착지 요금` (v1.0.42)
        lines.forEachIndexed { i, line ->
            val text = clean(line)
            if (text.length <= 30 && text.contains(FROM_LABELS[0]) && text.contains(TO_LABELS[0]) &&
                text.contains(FARE_HEADER)
            ) return TableHeader(i, i)
        }
        // 3) 같은 화면에 `오더` 목록 머리가 먼저 있어 `출발지`·`도착지` 가 겹쳐 지워진 경우
        for (i in 2 until lines.size) {
            if (!isFareHeaderCell(lines[i])) continue
            for (j in 0 until i - 1) {
                if (orderAt != null && j >= orderAt && j <= orderAt + 3) continue
                if (isHeaderCell(lines[j], FROM_LABELS) && isHeaderCell(lines[j + 1], TO_LABELS)) {
                    return TableHeader(j, i)
                }
            }
        }
        return null
    }

    /**
     * **대구시민·대구사랑 `오더` 목록의 네 칸 표 머리 위치** (v1.1.20) — `거리 | 출발지 | 도착지 | 요금`.
     *
     * 대구 지역 앱의 오더 탭은 표 머리에 **거리 칸**을 함께 그린다(실기기 캡처 `53155`).
     * 이 네 칸은 `배차` 탭의 `출발지 | 도착지 | 요금` 과 글자가 겹쳐서, 예전에는 이 표의 첫 행이
     * `배차` 표 행으로 읽혀 **잡지 않은 오더가 `잡은 콜` 로 장부에 들어갔다**
     * (사용자: `"안잡혔는데잡힌다네 대구프로그램"`).
     *
     * 거리 칸이 **바로 앞 칸**으로 붙어 있는 네 칸만 오더 목록으로 본다 — 로지 3단 분할의 `배차` 창
     * (`출발지 | 도착지 | 요금`)이나 `오더` 창(`거리 | 출발지 | 도착지`, `요금` 없음)은 걸리지 않는다.
     */
    private fun orderTableHeaderAt(lines: List<String>): Int? {
        for (i in 0..lines.size - 4) {
            if (!isHeaderCell(lines[i], listOf(ORDER_HEADER_DISTANCE))) continue
            if (!isHeaderCell(lines[i + 1], FROM_LABELS)) continue
            if (!isHeaderCell(lines[i + 2], TO_LABELS)) continue
            if (!isFareHeaderCell(lines[i + 3])) continue
            return i
        }
        return null
    }

    /**
     * **대구시민·대구사랑 `오더` 목록 표의 행** (v1.1.20 — 실기기 캡처 `53155`).
     *
     * 행은 `거리 / 구분(개인·업소·(시)) / 출발지 / 도착지 / 요금 / 결제` 순서로 온다.
     * 요금 칸(`1.4K` · `3.8K` · `38,000원`)을 읽지 못한 행은 만들지 않는다 — 거리 칸 숫자(`3.4`)나
     * 지갑 잔액(`41,410원`)을 요금으로 붙이면 장부에 틀린 금액이 들어간다.
     */
    private fun orderTableDrafts(lines: List<String>, headerAt: Int): List<Draft> {
        val out = ArrayList<Draft>(2)
        var i = headerAt + 4
        while (i < lines.size - 1 && out.size < MAX_CARDS) {
            val from = cleanPlace(lines[i])
            if (!isPlaceLike(from)) {
                i++
                continue
            }
            val to = cleanPlace(lines[i + 1])
            if (!isPlaceLike(to) || from == to) {
                i++
                continue
            }
            var fare = 0
            var fareAt = -1
            for (k in i + 2..minOf(lines.size - 1, i + 3)) {
                val cell = clean(lines[k])
                if (cell.isEmpty()) continue
                val money = amountsIn(cell, nearRoute = true)
                    .filter { it.value in MIN_AMOUNT..MAX_AMOUNT }
                    .maxByOrNull { it.score }
                if (money != null) {
                    fare = money.value
                    fareAt = k
                    break
                }
                // 요금 칸 자리에 다음 행의 출발지가 오면 이 행에는 요금이 없다
                if (isPlaceLike(cleanPlace(cell))) break
            }
            if (fare <= 0) {
                i++
                continue
            }
            val end = maxOf(i + 1, fareAt)
            out.add(
                Draft(
                    route = Route(from, "", to),
                    start = i,
                    end = i + 1,
                    tableAmount = fare,
                    fixedAmount = true,
                    ownLines = lines.subList(i, minOf(lines.size, end + 1)).toList(),
                    orderTable = true
                )
            )
            i = end + 1
        }
        return out
    }

    /** 표 머리 칸인지 — `출발지`, `출발지 ▼`, `요금 ▲` (v1.0.42) */
    private fun isHeaderCell(line: String, labels: List<String>): Boolean =
        clean(line).replace(SORT_MARK, "").trim() in labels

    /** `요금` 머리 칸인지 — 정렬 표시가 붙어도 본다 (v1.0.42) */
    private fun isFareHeaderCell(line: String): Boolean =
        clean(line).replace(SORT_MARK, "").trim() == FARE_HEADER

    /** 표 머리 칸 아무거나인지 — 행을 읽기 전에 머리 칸이 한 번 더 들어오는 경우를 건너뛴다 */
    private fun isAnyHeaderCell(line: String): Boolean =
        isHeaderCell(line, FROM_LABELS) || isHeaderCell(line, TO_LABELS) ||
            isHeaderCell(line, VIA_LABELS) || isFareHeaderCell(line)

    /**
     * **`배차` 표 머리 아래 행**을 한 건으로 뽑는다 (v1.0.39 실기기 로지 3단 분할).
     *
     * `출발지` 칸 · `도착지` 칸 · `요금` 칸 순서로 글자가 들어오므로 첫 칸이 출발지, 둘째 칸이 도착지다.
     * `요금` 칸의 금액(`70` → 70,000원)을 그대로 이 콜의 요금으로 묶어 둔다.
     */
    private fun assignedTableDrafts(lines: List<String>, header: TableHeader): List<Draft> {
        // 머리 바로 뒤의 머리 칸(`도착지`·`요금`)을 건너뛰고 첫 장소 줄부터 행으로 본다.
        // 빈 칸·머리 칸이 한두 줄 더 끼어도 행을 놓치지 않게 조금 넉넉히 내려다본다 (v1.0.42)
        var rowStart = header.end + 1
        var guard = 0
        while (rowStart < lines.size && guard++ < 4 && isAnyHeaderCell(lines[rowStart])) rowStart++
        val fromIdx = firstPlaceFrom(lines, rowStart, 6) ?: return emptyList()
        val toIdx = firstPlaceFrom(lines, fromIdx + 1, 4) ?: return emptyList()
        val from = cleanPlace(lines[fromIdx])
        val to = cleanPlace(lines[toIdx])
        if (from.isBlank() || to.isBlank() || from == to) return emptyList()
        val own = lines.subList(header.start, minOf(lines.size, toIdx + 2)).toList()
        // 표 행 앞뒤에 **날짜 칸**(`12-03`)이 있으면 과거에 끝난 운행 기록이다 (v1.0.73)
        if (hasPastDateCell(lines.subList(header.start, minOf(lines.size, toIdx + 3)))) return emptyList()
        // **오더 목록 표의 행에는 콜 종류 칸(`개인`·`업소`)이 붙는다** — 잡은 콜 표에는 없다 (v1.1.20).
        //  머리 글자를 다 못 읽어 이 길로 왔더라도, 구분 칸이 보이면 오더 목록이므로 `떴던 콜` 로 둔다.
        val orderLike = lines.subList(header.start, minOf(lines.size, toIdx + 3))
            .any { cleanPlace(it) in ORDER_ROW_TYPE_WORDS }
        return listOf(
            Draft(
                route = Route(from, "", to),
                start = fromIdx,
                end = toIdx,
                assignedTable = !orderLike,
                orderTable = orderLike,
                tableAmount = tableAmountOf(lines, toIdx),
                ownLines = own
            )
        )
    }

    /**
     * 표 행의 `요금` 칸 — 도착지 칸 바로 뒤 한 줄에서 숫자 하나를 금액으로 읽는다.
     * `70` → 70,000원, `45,000원` → 45,000원. 다음 행의 출발지 칸이 오면 요금 칸이 없는 것으로 본다.
     */
    private fun tableAmountOf(lines: List<String>, toIdx: Int): Int {
        // 도착지 칸 뒤 서너 줄 안에서 요금 칸을 찾는다 — 시각 배지(`[2:53]`) 같은 빈 칸이 끼어도 놓치지 않게 (v1.0.42)
        for (k in toIdx + 1..minOf(lines.size - 1, toIdx + 3)) {
            val cell = clean(lines[k])
            if (cell.isEmpty()) continue
            // 도로명 주소(`수원평동로100`)나 다음 행의 장소 줄은 요금이 아니다
            if (isPlaceLike(cleanPlace(cell))) return 0
            val money = amountsIn(cell, nearRoute = true)
                .filter { it.value in MIN_AMOUNT..MAX_AMOUNT }
                .maxByOrNull { it.score } ?: continue
            return money.value
        }
        return 0
    }

    /**
     * **표 머리 글자를 못 읽은 `배차` 목록 행** (v1.0.42).
     *
     * `출발지 | 도착지 | 요금` 머리가 접근성 트리에 없어도 `오더 | 배차 | 완료` 탭 화면에서
     * **표 칸 표시**(`=`·`▶`·`▸`)가 달린 장소 두 줄 + 두 자리·세 자리 요금 한 줄이 붙어 있으면 표 행으로 본다.
     * (v1.0.73 — `[14:48]` 같은 시각 배지만 있는 줄은 표 행으로 보지 않는다. `오더` 목록의 떴던 콜에도
     *  같은 배지가 붙어 잡지 않은 오더가 `잡은 콜` 로 올라갔다.)
     * `오더` 탭은 `거리` 머리·`탐색`·`자동배차` 가 있어 [isOrderListScreen] 이 먼저 걸러 내고,
     * 표시 없는 보통 콜 카드는 v1.0.38 규칙대로 `떴던 콜` 로 둔다 (잡지 않은 오더를 `잡은 콜` 로 올리지 않는다).
     */
    private fun unheadedTableDrafts(lines: List<String>): List<Draft> {
        val out = ArrayList<Draft>(1)
        for (i in 1 until lines.size - 2) {
            if (out.size >= MAX_CARDS) break
            val from = cleanPlace(lines[i])
            val to = cleanPlace(lines[i + 1])
            if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) continue
            // 표 칸 표시가 없으면 보통 콜 카드다 — 함부로 배차로 올리지 않는다
            // 머리 없는 목록에서는 **명확한 배차 기호**(`=`·`▶`·`▸`)만 인정한다 (v1.0.73).
            // `[14:48]` 같은 시각 배지는 `오더` 목록의 떴던 콜에도 붙어 있어 배차 표의 근거가 못 된다
            if (!hasDispatchTableMarker(lines[i]) && !hasDispatchTableMarker(lines[i + 1])) continue
            // 바로 앞 줄도 장소면 이 줄은 앞 행의 도착지다 — 짝이 어긋난다
            if (isPlaceLike(cleanPlace(lines[i - 1]))) continue
            val fare = bareFareCell(lines[i + 2]) ?: continue
            out.add(
                Draft(
                    route = Route(from, "", to),
                    start = i,
                    end = i + 1,
                    assignedTable = true,
                    tableAmount = fare,
                    ownLines = lines.subList(i, i + 3).toList()
                )
            )
        }
        return out
    }

    /**
     * **표 머리 없는 목록에서 배차 표 행이라고 말해 주는 표시** (v1.0.73).
     *
     * 시각 배지(`[14:48]분당정자동젤…`)만으로는 배차 표로 올리지 않는다. 로지 `오더` 목록의
     * **떴던 콜**에도 접수 시각 배지가 붙어 있어(실기기 2026-12-09 14:48 `분당정자동젤… →
     * 백현동양평해… 20` — 타지 않은 콜이 `잡은 콜` 로 자동 입력됨), 그것만 보고 배차로 올리면
     * 잡지 않은 오더가 장부에 들어간다. 배차 표 행의 출발지 칸에 로지가 찍는 `=`·`▶`·`▸` 만 근거로 쓴다.
     * `출발지 | 도착지 | 요금` 머리가 실제로 있는 표([assignedTableDrafts])는 이 제한을 받지 않는다.
     */
    private fun hasDispatchTableMarker(line: String): Boolean {
        val text = clean(line)
        return text.startsWith("=") || text.startsWith("▶") || text.startsWith("▸")
    }

    /** 요금 칸 하나 — 장소가 아니고 두 자리·세 자리 정수(천원 단위)만 */
    private fun bareFareCell(line: String): Int? {
        val cell = clean(line)
        if (cell.isEmpty() || isPlaceLike(cleanPlace(cell))) return null
        if (!BARE_INT_TOKEN.matches(cell)) return null
        val money = amountsIn(cell, nearRoute = true).maxByOrNull { it.score } ?: return null
        if (money.value !in MIN_AMOUNT..MAX_AMOUNT) return null
        return money.value
    }

    /**
     * `배차` 표에서 뽑은 콜의 상태 (v1.0.39) — 표에 취소·완료 표시가 없으면 **잡은 콜**이다.
     * 같은 화면의 `오더` 목록 단추(`탐색`·`자동배차`)에 흔들리지 않게 따로 판단한다.
     */
    private fun tableStatus(scope: List<String>): CallStatus {
        // 대기 오더 글자(`거부오더`·`근처기사님수`·`수락`·`자동배차`)가 함께 보이면 표 행이라도 잡은 콜이 아니다 (v1.0.73)
        if (hasWaitingMarker(scope)) return CallStatus.DROPPED
        if (hasWord(scope, COMPLETED_WORDS)) return CallStatus.COMPLETED
        if (hasWord(scope, CANCEL_RESULT_WORDS)) return CallStatus.DROPPED
        return CallStatus.ASSIGNED
    }

    // -------------------------------------------- v1.0.45 — 칸 이름만 있는 표 · 오픈콜 카드

    /** 콜마너분할 `거리 | 요금 | 시간 | 출발지 | 도착지` 표 머리가 보이는지 (v1.0.45) */
    private fun isColumnTable(lines: List<String>): Boolean {
        val set = lines.map { clean(it).replace(SORT_MARK, "").trim() }.toSet()
        return "출발지" in set && "도착지" in set && "요금" in set &&
            ("시간" in set || "거리" in set)
    }

    /** 요금 칸 — `후불31K` · `선불35K` · `현금25K` · `카드40K` · `45,000원` (v1.0.45) */
    private val FARE_CELL = Regex("""^(?:후불|선불|현금|카드|착불|포인트)\s*\d{1,3}(?:,\d{3})*\s*(?:[kKⓚ]|원)?$""")

    /** 소요시간 칸 — `64분` */
    private val DURATION_CELL = Regex("""^\d{1,3}\s*분$""")

    /**
     * **칸 이름만 있는 표의 행** (v1.0.45) — 콜마너분할 실기기 원문(2026-12-02 17:41).
     *
     * 머리: `위치 : 정자동 파빌리온골프장 잔액 : 34,974원 / 거리 / 요금 / 시간 / 출발지 / 도착지 / 예약콜`
     * 행 : `23 / 후불31K / (제휴)세진종합주방 / 64분 / (하남시)학암동/힐스테이트…`
     *
     * 행은 머리 순서(거리·요금·시간·출발지·도착지)와 달리 **`거리 → 요금 → 출발지 → 시간 → 도착지`**
     * 순서로 들어온다. 그래서 `후불31K` 같은 **요금 칸을 기준점**으로 잡고 다음 칸을 출발지, 소요시간
     * 칸(`64분`)을 건너뛰고 그다음 칸을 도착지로 읽는다. 위의 `위치 : … 잔액 : …` 줄은 요금 칸이
     * 아니어서 행으로 잡히지 않는다(잔액은 지갑 숫자로도 걸러진다).
     */
    private fun columnTableDrafts(lines: List<String>): List<Draft> {
        if (!isColumnTable(lines)) return emptyList()
        val headerAt = lines.indexOfFirst { clean(it) == "출발지" || clean(it) == "도착지" }
        val out = ArrayList<Draft>(2)
        var i = if (headerAt >= 0) headerAt + 1 else 0
        while (i < lines.size && out.size < MAX_CARDS) {
            if (!FARE_CELL.matches(clean(lines[i]))) {
                i++
                continue
            }
            val amount = amountsIn(clean(lines[i]), nearRoute = true)
                .filter { it.value in MIN_AMOUNT..MAX_AMOUNT }
                .maxByOrNull { it.score }?.value ?: 0
            if (amount <= 0) {
                i++
                continue
            }
            val fromIdx = firstPlaceFrom(lines, i + 1, 2)
            if (fromIdx == null) {
                i++
                continue
            }
            var next = fromIdx + 1
            if (next < lines.size && DURATION_CELL.matches(clean(lines[next]))) next++
            val toIdx = firstPlaceFrom(lines, next, 2)
            if (toIdx == null) {
                i = fromIdx + 1
                continue
            }
            val from = cleanPlace(lines[fromIdx])
            val to = cleanPlace(lines[toIdx])
            if (from.isBlank() || to.isBlank() || from == to) {
                i++
                continue
            }
            out.add(
                Draft(
                    route = Route(from, "", to),
                    start = fromIdx,
                    end = toIdx,
                    tableAmount = amount,
                    ownLines = lines.subList(maxOf(0, i - 1), toIdx + 1).toList()
                )
            )
            i = toIdx + 1
        }
        return out
    }

    /** 오픈콜 목록 표시 — `오픈콜` · `콜카드 설정` */
    private val OPEN_CALL_WORDS = listOf("오픈콜", "오픈 콜", "콜카드 설정", "콜카드설정")

    /** 카카오T 대리 `콜 대기` 목록 머리 — `출발지 | 도착지 | 실제수익` (v1.0.45) */
    private fun kakaoWaitHeaderAt(lines: List<String>): Int {
        for (i in 0 until lines.size - 1) {
            if (clean(lines[i]) != "출발지") continue
            if (clean(lines[i + 1]) == "도착지") return i + 1
            if (i + 2 < lines.size && clean(lines[i + 2]) == "도착지") return i + 2
        }
        return -1
    }

    /**
     * **카카오T 대리 콜 대기 카드** (v1.0.45) — 실기기 17:55~17:56.
     *
     * 화면: `출발지 | 도착지 | 실제수익` 머리 아래
     * `4.8km / 탁송 용인시수지구 죽전동 … / 20,800 / 분당동 / 추천가 | 제휴 | 26분 / 카드 | 확정`
     *
     * 도착지 앞 `탁송` 배지와 태그 줄(`추천가 | 제휴 | 26분`) 때문에 도착지가 `추천가 | 제휴 |` 로 잘못 잡혔다.
     * 머리 아래에서 **거리·금액·태그 줄을 건너뛰고 처음 만나는 장소 두 줄**을 출발지·도착지로 쓴다.
     */
    private fun kakaoWaitDrafts(lines: List<String>): List<Draft> {
        // 카카오T 콜 대기 목록에만 있는 `실제수익` 칸이 있어야 한다 —
        // 다른 앱의 5칸 표(콜마너)·로지 목록과 섞이지 않게 (v1.0.45)
        if ("실제수익" !in lines.map { clean(it) }.toSet()) return emptyList()
        if (isColumnTable(lines)) return emptyList()
        val set = lines.map { clean(it) }.toSet()
        if ("거리" in set && "출발지" in set && "도착지" in set) return emptyList()
        val headerEnd = kakaoWaitHeaderAt(lines)
        if (headerEnd < 0) return emptyList()
        val found = ArrayList<Int>(2)
        var i = headerEnd + 1
        while (i < lines.size && found.size < 2) {
            val cell = clean(lines[i])
            // 프로모션 배너가 나오면 이 콜 카드는 끝난 것이다 — 배너·그 아래 글자는 이 콜의 칸이 아니다 (v1.0.50)
            if (isBannerLine(cell)) break
            val usable = cell.any { it.isLetter() } &&
                !ROW_DISTANCE.matches(cell) &&
                !isPlatformTag(cell) &&
                !isPlaceBadgeOnly(cell) &&
                isPlaceLike(cleanPlace(cell))
            if (usable) found.add(i)
            i++
        }
        if (found.size < 2) return emptyList()
        val from = cleanPlace(lines[found[0]])
        val to = cleanPlace(lines[found[1]])
        if (from.isBlank() || to.isBlank() || from == to) return emptyList()
        return listOf(Draft(Route(from, "", to), found[0], found[1]))
    }

    /** 목록 행의 거리 칸 — `12.2` · `3.1` · `5.3 Km` */
    private val ROW_DISTANCE = Regex("""^\d{1,3}(?:\.\d{1,2})?\s*(?:km|Km|KM)?$""")

    /**
     * **로지 1/2/3 · D1~D4 목록 행** (v1.0.45) — 실기기 D1(17:45)·D2(17:46)·D3(17:46) 원문.
     *
     * 머리: `도착지 / 출발지 / 거리` (D1·D3) 또는 `거리 / 출발지 / 도착지` (D2)
     * 행 : `12.2 / 40Ⓚ⑫즉후/복장/보라동남부cc2/2 / 과1)수원시)고)광교에일린의뜰`
     *
     * 머리 순서는 앱마다 달라도 **행 순서는 늘 `[거리] [출발지] [도착지]`** 다. 그래서 거리 칸을
     * 기준점으로 세 줄씩 읽는다. `고정수행(월-금)일일기사` 같은 공지 행은 [isNotice] 로 건너뛴다.
     */
    private fun logiTableDrafts(lines: List<String>): List<Draft> {
        // 콜마너분할·콜마너 1/2/3 의 5칸 표(`거리 | 요금 | 시간 | 출발지 | 도착지`)는 [columnTableDrafts] 가 읽는다
        if (isColumnTable(lines)) return emptyList()
        val set = lines.map { clean(it) }.toSet()
        if ("출발지" !in set || "도착지" !in set || "거리" !in set) return emptyList()
        var start = 0
        lines.forEachIndexed { i, line ->
            val cell = clean(line)
            if (cell == "거리" || cell == "출발지" || cell == "도착지") start = maxOf(start, i + 1)
        }
        val out = ArrayList<Draft>(4)
        var i = start
        while (i < lines.size - 2 && out.size < MAX_CARDS) {
            if (!ROW_DISTANCE.matches(clean(lines[i]))) {
                i++
                continue
            }
            val fromIdx = i + 1
            val toIdx = i + 2
            val from = cleanPlace(stripLogiPrefix(lines[fromIdx]))
            val to = cleanPlace(stripLogiPrefix(lines[toIdx]))
            var amount = 0
            if (isPlaceLike(from) && isPlaceLike(to) && from != to &&
                !isNotice(lines[fromIdx]) && !isNotice(lines[toIdx])
            ) {
                val money = amountsIn(lines[fromIdx], nearRoute = true)
                    .filter { it.score >= 80 && it.value in MIN_AMOUNT..MAX_AMOUNT }
                    .maxByOrNull { it.value }
                amount = money?.value ?: 0
                out.add(
                    Draft(
                        route = Route(from, "", to),
                        start = fromIdx,
                        end = toIdx,
                        tableAmount = amount,
                        fixedAmount = true
                    )
                )
            }
            i += 3
        }
        return out
    }

    /**
     * **`배차 확인` 팝업** (v1.0.56) — 대구사랑 대리운전 (실기기 2026-12-04 11:15 캡처).
     *
     * 화면: `배차 확인` / `경남/진주시` / `∨` / `칠곡럭키A` / `거리 : (시)Km` / `예상요금 : 110000원` / `취소` `확인`.
     * 화살표가 그림이라 글자로는 두 줄만 남고, `경남/진주시` 는 `…시` 로 끝나 주소처럼 보이지만
     * `칠곡럭키A` 에는 주소 꼬리표가 없어 [adjacentPlaceDrafts] 가 둘을 짝짓지 못한다.
     * 팝업 머리 아래 첫 두 장소 줄을 출발지·도착지로 본다. `취소`·`확인` 을 누르기 전 화면이라 **떴던 콜**이다.
     *
     * 같은 화면의 `65,526원`(지갑 잔액)은 `예상요금 110000원` 보다 작아 요금으로 쓰이지 않는다.
     */
    private fun dispatchConfirmHeaderAt(lines: List<String>): Int =
        lines.indexOfFirst { line ->
            val text = compact(line)
            DISPATCH_CONFIRM_WORDS.any { text == it.replace(" ", "") }
        }

    /**
     * `배차 확인` 팝업의 `예상요금` — 지갑 잔액(`41,410원`·`68,472원`)보다 먼저 쓴다 (v1.1.20).
     * 이름표와 금액이 다른 줄로 와도(`예상요금 :` / `19000원`) 이름표 뒤 두 줄까지 본다.
     */
    private fun popupFareAmount(lines: List<String>, headerAt: Int): Int {
        val fareAt = (headerAt until minOf(lines.size, headerAt + DISPATCH_LOOK + 6))
            .firstOrNull { POPUP_FARE_LABEL.containsMatchIn(clean(lines[it])) } ?: return 0
        for (k in fareAt..minOf(lines.size - 1, fareAt + 2)) {
            val money = amountsIn(clean(lines[k]), nearRoute = true)
                .filter { it.value in MIN_AMOUNT..MAX_AMOUNT }
                .maxByOrNull { it.score } ?: continue
            return money.value
        }
        return 0
    }

    private fun dispatchConfirmDrafts(lines: List<String>): List<Draft> {
        val header = dispatchConfirmHeaderAt(lines)
        if (header < 0) return emptyList()
        val places = ArrayList<Int>(2)
        var looked = 0
        for (i in header + 1 until lines.size) {
            if (looked++ >= DISPATCH_LOOK) break
            val text = clean(lines[i])
            if (DISPATCH_POPUP_NOISE.any { text.lowercase().contains(it) }) continue
            val candidate = cleanPlace(text)
            if (!isPlaceLike(candidate)) continue
            places.add(i)
            if (places.size == 2) break
        }
        if (places.size < 2) return emptyList()
        val from = cleanPlace(lines[places[0]])
        val to = cleanPlace(lines[places[1]])
        if (from == to) return emptyList()
        // 팝업 글자만 이 카드의 것으로 묶어 둔다 — 예상요금·상태를 뒤 화면(오더 목록)과 섞지 않는다
        val own = lines.subList(header, minOf(lines.size, places[1] + 4)).toList()
        return listOf(
            Draft(Route(from, "", to), places[0], places[1], ownLines = own, dispatchPopup = true)
        )
    }

    /**
     * **`배차요청` 팝업** (v1.0.57) — 대구세종(`세종연합`) 실기기 캡처 2026-12-04 21:11.
     *
     * 제목 아래(또는 위)에서 **`출발지/도착지` 한 줄**을 찾아 `/` 로 나눈다.
     * 팝업이 목록 위에 겹쳐 같은 줄이 위에도 한 번 더 읽히면 **아래 것(팝업 본문)** 을 쓴다.
     * `요청`·`취소` 를 누르기 전 화면이라 **떴던 콜**이다 (`도착:43k` → 43,000원).
     */
    private fun sejongRequestDrafts(lines: List<String>): List<Draft> {
        val header = lines.indexOfFirst { compact(it) == SEJONG_REQUEST_TITLE }
        if (header < 0) return emptyList()
        val below = (header + 1 until minOf(lines.size, header + 1 + SEJONG_LOOK)).toList()
        val above = (header - 1 downTo maxOf(0, header - SEJONG_LOOK)).toList()
        for (i in below + above) {
            val text = clean(lines[i])
            if (SEJONG_POPUP_NOISE.any { text.contains(it) }) continue
            val halves = text.split('/')
            if (halves.size < 2) continue
            val from = cleanPlace(halves.first())
            val to = cleanPlace(halves.drop(1).joinToString("/"))
            if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) continue
            return listOf(Draft(Route(from, "", to), i, i))
        }
        return emptyList()
    }

    /**
     * **오픈콜 카드** — 티맵 대리 실기기 원문(2026-12-02 17:41).
     *
     * `종료 / 성남시 분당구 정자동 / 최대 / | / 거리순 / 오픈콜 / 16,000 / 현금 / 콜카드 설정 /
     * 새로고침 / 19.5km / 서빙고동 / 동작구 상도동 동작상도동906번지 / 오픈콜 / | / 32분`
     * 처럼 화살표도 `출발·도착` 이름표도 없이 **주소 두 줄**과 거리·금액·현금이 붙는 카드다.
     *
     * 1. `오픈콜`·`거리순` 아래에서만 찾는다 — 그 위의 `성남시 분당구 정자동` 은 **내 현위치 머리글**이다
     * 2. 주소처럼 보이는 두 줄이 나란히 붙어 있고(`서빙고동` → `동작구 상도동 …`) 화면에 금액이 있으면 콜 카드
     */
    private fun openCallDrafts(lines: List<String>): List<Draft> {
        val marketAt = lines.indexOfFirst { line -> OPEN_CALL_WORDS.any { line.contains(it) } }
        if (marketAt < 0) return emptyList()
        if (detectAmount(lines) <= 0) return emptyList()
        val out = ArrayList<Draft>(2)
        var i = marketAt + 1
        while (i < lines.size - 1 && out.size < MAX_CARDS) {
            val from = cleanPlace(lines[i])
            val to = cleanPlace(lines[i + 1])
            if (isPlainPlace(lines[i]) && isPlainPlace(lines[i + 1]) && from != to) {
                out.add(Draft(Route(from, "", to), i, i + 1))
                i += 2
                continue
            }
            i++
        }
        return out
    }

    /** 공지·안내·보험·사용법 문구인지 — 콜 카드의 줄이 아니다 (v1.0.38) */
    private fun isNotice(text: String): Boolean = NOTICE_WORDS.any { text.contains(it) }

    // ------------------------------------------------------------- 구간

    private data class Route(val from: String, val via: String, val to: String)

    /**
     * 카드 하나의 초안 — 구간과 화면에서의 위치.
     *
     * [assignedTable] 은 `배차`·`완료` 탭의 표 머리(`출발지 | 도착지 | 요금`) 아래 행에서 뽑은 콜이라는 표시.
     * 같은 화면에 `오더` 목록 화살표 카드가 섞여 있어도 이 행은 잡은 콜이다 (v1.0.39).
     */
    private data class Draft(
        val route: Route,
        val start: Int,
        val end: Int,
        /** `출발지 | 도착지 | 요금` 표에서 뽑은 행 — 배차다 */
        val assignedTable: Boolean = false,
        /** 표의 `요금` 칸에서 읽은 금액 — 출발지 글자 속 `30k` 보다 먼저 쓴다 */
        val tableAmount: Int = 0,
        /** 표 행이 요금을 안 보여 준다 — 거리·시간 숫자를 요금으로 오인하지 않게 0으로 둔다 (v1.0.45) */
        val fixedAmount: Boolean = false,
        /** 표 행이 실제로 쓴 줄들 — 상태를 볼 때 다른 창의 글자를 섞지 않는다 */
        val ownLines: List<String> = emptyList(),
        /** 콜마너 분할의 **실시간 배차 상세 창**에서 뽑은 콜 — 상태·결제도 그 창의 글자로만 본다 (v1.0.59) */
        val liveDetail: Boolean = false,
        /**
         * **`배차 확인` 팝업**에서 뽑은 콜 (v1.1.20) — `확인` 을 누르기 전 화면이라 언제나 [CallStatus.DROPPED].
         * 뒤 화면이나 팝업 창에 `배차`·`운행 완료` 글자가 섞여 있어도 올리지 않는다.
         */
        val dispatchPopup: Boolean = false,
        /**
         * **대구시민·대구사랑 `오더` 목록 표**(`거리 | 출발지 | 도착지 | 요금`)의 행 (v1.1.20) —
         * 잡지 않은 오더라서 언제나 [CallStatus.DROPPED]. `배차` 탭의 표 행([assignedTable])과 다르다.
         */
        val orderTable: Boolean = false,
        /** 이 카드만의 구분 표시(접수 시각·요금) — 같은 구간의 다른 콜과 가르는 단서 (v1.0.70) */
        val signal: CardSignal = CardSignal.NONE
    )

    /**
     * 카드 하나를 다른 카드와 가르는 표시 (v1.0.70).
     *
     * 같은 출발지·도착지로 콜이 두 건 뜨는 목록 화면에서 구간만 보고 한 건으로 합치면
     * 두 번째 콜이 통째로 사라진다. 카드마다 적힌 **접수·출발 시각**([time])과 **요금**([amount])이
     * 다르면 다른 콜로 본다. 단, 한쪽에만 있는 표시는 근거로 쓰지 않는다 — 같은 콜의 요약 줄과
     * 상세 줄처럼 하나는 요금이 없고 하나는 있는 경우가 흔하기 때문이다.
     */
    private data class CardSignal(val time: String = "", val amount: Int = 0) {
        companion object {
            val NONE = CardSignal()
        }
    }

    /** 카드 시각 표기 — `[20:20]` · `20:20출` · `20:20` */
    private val CARD_TIME = Regex("""(?<!\d)(\d{1,2})\s*:\s*(\d{2})(?!\d)""")

    /**
     * 카드 한 장의 구분 표시 — 그 줄(없으면 바로 아래 두 줄)에서 접수 시각·요금을 읽는다 (v1.0.70).
     * 요금은 그 카드 몫으로 보이는 가장 가까운 줄에서만 본다.
     */
    private fun cardSignal(lines: List<String>, index: Int, line: String): CardSignal {
        val time = CARD_TIME.find(line)?.let { m ->
            "%02d:%02d".format(m.groupValues[1].toIntOrNull() ?: 0, m.groupValues[2].toIntOrNull() ?: 0)
        }.orEmpty()
        var amount = amountsIn(line, nearRoute = true)
            .filter { it.value in MIN_AMOUNT..MAX_AMOUNT }
            .maxByOrNull { it.score }?.value ?: 0
        if (amount <= 0) {
            // 요금은 구간 줄 바로 아래(`45,000원`)에 오는 앱이 많다 — 카드 하나의 요금 줄만 본다
            for (i in index + 1..minOf(index + NEAR_LINES - 1, lines.size - 1)) {
                if (isPromoContext(lines, i)) continue
                val near = amountsIn(lines[i], nearRoute = true)
                    .filter { it.value in MIN_AMOUNT..MAX_AMOUNT && it.score >= 80 }
                    .maxByOrNull { it.score }?.value ?: 0
                if (near > 0) {
                    amount = near
                    break
                }
            }
        }
        return CardSignal(time, amount)
    }

    /**
     * 두 카드가 **같은 구간의 다른 콜**인지 (v1.0.70).
     * 접수 시각이 둘 다 적혀 있는데 다르거나, 요금이 둘 다 적혀 있는데 다르면 다른 콜이다.
     */
    private fun isDistinctCall(a: CardSignal, b: CardSignal): Boolean {
        if (a.time.isNotEmpty() && b.time.isNotEmpty() && a.time != b.time) return true
        if (a.amount > 0 && b.amount > 0 && a.amount != b.amount) return true
        return false
    }

    private data class LabelRoute(val route: Route, val start: Int, val end: Int)

    /** 한 줄 안에서 구간을 찾는다 — 화살표 → 물결표 → 하이픈 순서 */
    private fun routeInLine(line: String): Route? {
        if (isNotice(line)) return null
        // 괄호 안의 화살표는 요일·기간 범위다 — `고정수행(월 → 금)` (v1.0.45)
        if (PAREN_RANGE.containsMatchIn(line)) return null
        arrowRoute(line)?.let { return it }
        if (DISTANCE_TIME.containsMatchIn(line)) return null
        tildeRoute(line)?.let { return it }
        return dashRoute(line)
    }

    private fun arrowRoute(line: String): Route? {
        val parts = splitPlaces(line.split(ARROW))
        if (parts.size < 2) return null
        val from = parts.first()
        val to = parts.last()
        if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) return null
        // 가운데 조각도 **지명일 때만** 경유지로 쓴다 (v1.1.6) — `여주삼군 → 법인후불 → 잠실` 처럼
        // 결제·복장·옵션 낱말이 구간 사이에 끼어 들어오면 경유지로 읽지 않는다
        val via = if (parts.size >= 3) {
            parts.subList(1, parts.size - 1).filter { isPlaceLike(it) }.joinToString(" · ")
        } else ""
        return Route(from, via, to)
    }

    private fun tildeRoute(line: String): Route? {
        if (line.count { it == '~' || it == '∼' || it == '〜' || it == '～' } > 2) return null
        val parts = splitPlaces(line.split(TILDE))
        if (parts.size < 2) return null
        val from = parts.first()
        val to = parts.last()
        if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) return null
        return Route(from, "", to)
    }

    /**
     * `정자동 - 역삼역` — 하이픈으로 이어진 구간.
     * 주소(`역삼동 123-45`)·날짜·전화번호·금액 줄을 구간으로 오해하지 않는다.
     */
    private fun dashRoute(line: String): Route? {
        if (DATE_OR_PHONE.containsMatchIn(line)) return null
        if (AMOUNT_WON.containsMatchIn(line) || AMOUNT_HINTED.containsMatchIn(line)) return null
        val parts = splitPlaces(line.split(DASH))
        if (parts.size < 2) return null
        val from = parts.first()
        val to = parts.last()
        if (!isPlaceLike(from) || !isPlaceLike(to) || from == to) return null
        return Route(from, "", to)
    }

    private fun splitPlaces(raw: List<String>): List<String> =
        raw.map { cleanPlace(it) }.filter { it.isNotBlank() }

    /** 이름표(`출발` / `도착` / `경유`)로 구간을 찾는다 */
    private fun labelRoute(lines: List<String>): LabelRoute? {
        var from = ""
        var via = ""
        var to = ""
        var start = -1
        var end = -1
        for (i in lines.indices) {
            val line = clean(lines[i])

            // 번호가 붙은 경유지 줄(`경유지1: 구갈동 엘리트빌`) — 여러 경유지를 ` · ` 로 잇는다 (v1.1.38)
            val numberedVia = VIA_NUMBERED_LINE.matchEntire(line)
            if (numberedVia != null) {
                val value = cleanPlace(numberedVia.groupValues[1])
                if (isPlaceLike(value)) {
                    via = appendVia(via, value)
                    if (start < 0) start = i
                    if (to.isBlank()) end = i
                }
                continue
            }

            // `출발: 강남역` 처럼 한 줄에 이름표와 값이 같이 있는 경우
            val inline = LABEL_INLINE.matchEntire(line)
            if (inline != null) {
                val label = inline.groupValues[1]
                val value = cleanPlace(inline.groupValues[2])
                when {
                    label in FROM_LABELS && from.isBlank() && isPlaceLike(value) -> {
                        from = value; if (start < 0) start = i; end = i
                    }
                    label in VIA_LABELS && isPlaceLike(value) -> {
                        via = appendVia(via, value); if (start < 0) start = i; end = i
                    }
                    label in TO_LABELS && to.isBlank() && isPlaceLike(value) -> {
                        to = value; if (start < 0) start = i; end = i
                    }
                }
                continue
            }

            // `출발 강남구 역삼동` 처럼 이름표와 값이 한 줄에 붙은 경우
            val prefixed = ALL_LABELS
                .filter { line.startsWith("$it ") }
                .maxByOrNull { it.length }
            if (prefixed != null) {
                val value = cleanPlace(line.removePrefix(prefixed))
                when {
                    prefixed in FROM_LABELS && from.isBlank() && isPlaceLike(value) -> {
                        from = value; if (start < 0) start = i; end = i
                    }
                    prefixed in VIA_LABELS && isPlaceLike(value) -> {
                        via = appendVia(via, value); if (start < 0) start = i; end = i
                    }
                    prefixed in TO_LABELS && to.isBlank() && isPlaceLike(value) -> {
                        to = value; if (start < 0) start = i; end = i
                    }
                }
                continue
            }

            if (line !in ALL_LABELS) continue
            val value = nextValue(lines, i) ?: continue
            when {
                line in FROM_LABELS && from.isBlank() -> {
                    from = value; if (start < 0) start = i
                }
                line in VIA_LABELS -> {
                    via = appendVia(via, value); if (start < 0) start = i
                }
                line in TO_LABELS && to.isBlank() -> {
                    to = value; end = i + 1
                }
            }
        }
        if (from.isBlank() || to.isBlank() || from == to) return null
        if (start < 0 || end < start) return null
        return LabelRoute(Route(from, via, to), start, end)
    }

    /** 경유지들을 ` · ` 로 이어 담는다 — 같은 값이 두 번 들어오면 한 번만 (v1.1.38) */
    private fun appendVia(existing: String, value: String): String {
        if (value.isBlank()) return existing
        if (existing.isBlank()) return value
        if (existing.split(" · ").contains(value)) return existing
        return "$existing · $value"
    }

    /**
     * **이름표가 붙은 경유지 줄이 있는 배차 화면** (v1.1.38 — 티맵 대리 `고객과의 만남`).
     *
     * 실기기 캡처(2026-12-24 23:45, `com.tmapmobility.drive.driver`) 18줄:
     * `용인시 기흥구 구갈동 361-3` / `오리촌` / `경유지1: 구갈동 엘리트빌` / `용인시 기흥구 신갈동 736` / `신흥덕 롯데캐슬 레이시티 102동`
     * 처럼 출발지 주소·상호(2줄) 아래에 `경유지1:` 줄, 그 아래 도착지 주소·상세(2줄)가 이어진다.
     * `경유지1:` 는 숫자 때문에 [LABEL_INLINE] 에 걸리지 않았고, [blockDrafts] 의 3줄 블록이
     * `경유지1: 구갈동 엘리트빌` 을 도착지로, `용인시 기흥구 신갈동 736` 을 상세 주소로 읽어
     * **경유지와 도착지가 뒤바뀌었다** (`구갈동 → 신갈동 → 구갈동`).
     *
     * 이 규칙은 경유지 줄을 먼저 떼어 `from = 출발 주소`, `via = 경유지`, `to = 도착 주소` 로 만든다.
     * `경유지1:`·`경유지2:` 가 연달아 있으면 ` · ` 로 이어 다중 경유지로 담는다.
     */
    private fun waypointDrafts(lines: List<String>): List<Draft> {
        val out = ArrayList<Draft>()
        var i = 0
        while (i < lines.size && out.size < MAX_CARDS) {
            val firstLine = clean(lines[i])
            if (viaValueOf(firstLine) == null && !VIA_LABEL_ONLY.matches(firstLine)) {
                i++
                continue
            }
            val vias = ArrayList<String>()
            var last = i
            var j = i
            while (j < lines.size) {
                val text = clean(lines[j])
                val value = viaValueOf(text)
                if (value == null && !VIA_LABEL_ONLY.matches(text)) break
                if (!value.isNullOrEmpty()) {
                    val via = cleanPlace(value)
                    if (via.isNotEmpty() && via !in vias) vias.add(via)
                } else if (j + 1 < lines.size) {
                    // 이름표만 있는 줄(`경유지1` · `• 경유지1`) — 다음 줄이 경유지 이름이다.
                    // v1.1.39 — VIA_LINE 이 `경유지1` 도 빈 값으로 맞히다 보니(VIA_LABEL_ONLY 와 겹침)
                    //  이 가지를 타지 못해 `죽전동` 이 다음 규칙(blockDrafts)의 출발지로 읽혔다.
                    val nextLine = clean(lines[j + 1])
                    val next = cleanPlace(nextLine)
                    if (next.isNotBlank() && viaValueOf(nextLine) == null && !VIA_LABEL_ONLY.matches(nextLine) &&
                        isPlaceLike(next)
                    ) {
                        if (next !in vias) vias.add(next)
                        j++
                    }
                }
                last = j
                j++
            }
            if (vias.isNotEmpty()) {
                // 경유지 아래 **경유지 상세**(`e편한세상…아파트`)를 경유지 이름에 붙이고 도착지 블록에서 뺀다 (v1.1.39)
                val detailLast = consumeWaypointDetail(lines, last, vias)
                if (detailLast > last) last = detailLast
                val fromBlock = placeBlockBefore(lines, i)
                val toBlock = placeBlockAfter(lines, last)
                val fromIdx = pickRoutePlace(lines, fromBlock)
                val toIdx = pickRoutePlace(lines, toBlock)
                if (fromIdx != null && toIdx != null) {
                    val from = cleanPlace(lines[fromIdx])
                    val to = cleanPlace(lines[toIdx])
                    if (isPlaceLike(from) && isPlaceLike(to) && from != to) {
                        out.add(Draft(Route(from, vias.joinToString(" · "), to), fromIdx, toBlock.last()))
                    }
                }
            }
            i = last + 1
        }
        return out
    }

    /** 줄이 경유지 이름표 줄이면 그 값(빈 값일 수 있다)을, 아니면 null (v1.1.38) */
    private fun viaValueOf(line: String): String? {
        val match = VIA_LINE.matchEntire(line) ?: return null
        return cleanPlace(match.groupValues[2])
    }

    /** 줄이 경유지 이름표 줄인지 — `경유지1: 죽전동` · `• 경유지1` · `경유지` (v1.1.39) */
    private fun isViaLabelLine(line: String): Boolean =
        viaValueOf(line) != null || VIA_LABEL_ONLY.matches(line)

    /**
     * 경유지 줄 바로 아래에 오는 **경유지 상세 줄**(건물·아파트 이름)을 경유지 이름에 붙인다 (v1.1.39).
     *
     * 실기기 티맵 배차 화면(2026-12-25 21:34): `경유지1: 죽전동` / `e편한세상죽전프리미어포레아파트` /
     * `수원시 영통구 망포동 488`. 상세 줄이 경유지 이름과 다른 줄로 오면 [placeBlockAfter] 의 도착지 블록에
     * 들어가고, `아파트` 꼬리만 보는 [looksLikeAddress] 가 그 줄을 먼저 골라 **도착지가 경유지 건물명**이 됐다.
     *
     * 상세 줄은 **뒤에 행정주소(`시·구·동 + 번지`)가 이어질 때만** 경유지 상세로 본다 — 도착지가 건물 이름
     * 하나뿐인 화면이나 주소가 뒤에 오지 않는 화면은 건드리지 않는다.
     *
     * @return 상세 줄들을 삼킨 뒤의 마지막 줄 위치 (삼키지 않았으면 [last] 그대로)
     */
    private fun consumeWaypointDetail(lines: List<String>, last: Int, vias: MutableList<String>): Int {
        if (vias.isEmpty()) return last
        val after = ArrayList<Int>()
        var k = last + 1
        while (k < lines.size && after.size < 3) {
            val text = clean(lines[k])
            if (isViaLabelLine(text)) break
            if (!isPlaceLike(cleanPlace(lines[k]))) break
            after.add(k)
            k++
        }
        if (after.isEmpty()) return last
        // 뒤에 행정주소가 있어야 지금 줄들이 '경유지 상세'다 (아니면 도착지 블록으로 그대로 넘긴다)
        val adminAt = after.indexOfFirst { isAdminAddress(cleanPlace(lines[it])) }
        if (adminAt <= 0) return last
        val details = after.take(adminAt).map { cleanPlace(lines[it]) }
            .filter { it.isNotBlank() && !isAdminAddress(it) }
        if (details.isEmpty()) return last
        val name = vias[vias.size - 1]
        val detailed = (name + " " + details.joinToString(" ")).trim()
        vias[vias.size - 1] = detailed
        return after[adminAt - 1]
    }

    /**
     * 구간 블록에서 장소를 고른다 (v1.1.39) — **행정주소(`시·구·동 + 번지`)를 먼저** 보고,
     * 없으면 주소 꼬리표가 있는 줄, 그것도 없으면 첫 줄.
     * `아파트` 꼬리만 있는 경유지 건물명(`e편한세상죽전프리미어포레아파트`)이 행정주소보다 먼저 고쳐지지 않게 한다.
     */
    private fun pickRoutePlace(lines: List<String>, block: List<Int>): Int? =
        block.firstOrNull { isAdminAddress(cleanPlace(lines[it])) }
            ?: block.firstOrNull { looksLikeAddress(cleanPlace(lines[it])) }
            ?: block.firstOrNull()

    /** [at] 바로 위로 이어진 장소 같은 줄들 — 위에서 아래 순서 (v1.1.38) */
    private fun placeBlockBefore(lines: List<String>, at: Int): List<Int> {
        val out = ArrayList<Int>()
        var k = at - 1
        while (k >= 0 && out.size < 4) {
            val text = clean(lines[k])
            if (viaValueOf(text) != null || VIA_LABEL_ONLY.matches(text)) break
            if (!isPlaceLike(cleanPlace(lines[k]))) break
            out.add(0, k)
            k--
        }
        return out
    }

    /** [at] 바로 아래로 이어진 장소 같은 줄들 — 위에서 아래 순서 (v1.1.38) */
    private fun placeBlockAfter(lines: List<String>, at: Int): List<Int> {
        val out = ArrayList<Int>()
        var k = at + 1
        while (k < lines.size && out.size < 4) {
            val text = clean(lines[k])
            if (viaValueOf(text) != null || VIA_LABEL_ONLY.matches(text)) break
            if (!isPlaceLike(cleanPlace(lines[k]))) break
            out.add(k)
            k++
        }
        return out
    }

    /**
     * **표 머리 `출발지 | 도착지` 아래에 칸으로 들어오는 목록** (v1.0.38 실기기 로지 `배차` 탭).
     *
     * `출발지`·`도착지` 가 나란히 머리로 있고 그 아래 줄이 `출발지 칸 | 도착지 칸 | 요금 칸` 순서다.
     * 화살표가 없고 칸마다 다른 텍스트 노드로 들어와도 첫 칸이 출발지, 둘째 칸이 도착지다.
     */
    private fun tableRoute(lines: List<String>): LabelRoute? {
        for (i in 0 until lines.size - 1) {
            if (clean(lines[i]) !in FROM_LABELS || clean(lines[i + 1]) !in TO_LABELS) continue
            val fromIdx = firstPlaceFrom(lines, i + 2, 3) ?: return null
            val toIdx = firstPlaceFrom(lines, fromIdx + 1, 2) ?: return null
            val from = cleanPlace(lines[fromIdx])
            val to = cleanPlace(lines[toIdx])
            if (from == to) return null
            return LabelRoute(Route(from, "", to), fromIdx, toIdx)
        }
        return null
    }

    /** [start] 부터 [look] 줄 안에서 처음 나오는 `장소 같은` 줄의 위치 */
    private fun firstPlaceFrom(lines: List<String>, start: Int, look: Int): Int? {
        for (j in start until minOf(lines.size, start + look)) {
            val candidate = cleanPlace(lines[j])
            if (candidate in ALL_LABELS) return null
            if (isPlaceLike(candidate)) return j
        }
        return null
    }

    /** 이름표 다음에 나오는 첫 번째 `장소 같은` 글자 — 최대 3줄까지 내려다본다 */
    private fun nextValue(lines: List<String>, labelIndex: Int): String? {
        var looked = 0
        var first: String? = null
        for (j in labelIndex + 1 until lines.size) {
            if (looked++ >= 3) break
            val candidate = cleanPlace(lines[j])
            if (candidate in ALL_LABELS) return first
            if (!isPlaceLike(candidate)) continue
            if (first == null) {
                first = candidate
                // `도착지` 칸이 `서울 강남구` / `A동` / `도곡동.대림아크로빌` 처럼 여러 줄로 나뉘면
                //  첫 줄만으로는 동 이름을 잃는다 — 더 구체적인 줄을 찾는다 (v1.1.21)
                if (!isBareAdminArea(candidate)) return candidate
                continue
            }
            if (hasTownName(candidate)) return candidate
        }
        return first
    }

    /**
     * **시·도·구·군까지만 적힌 줄** — `서울 강남구` · `경기 성남시` (v1.1.21).
     *
     * 콜마너 상세의 `도착지` 칸은 주소를 여러 줄로 그린다 (`서울 강남구` / `A동` / `도곡동.대림아크로빌`).
     * 첫 줄만 첫 장소로 쓰면 `도곡동`을 잃어, 목록에서 먼저 읽은 `삼평동 → 도곡동 35,000원` 과
     * 견주지 못해 같은 콜이 한 건 더 들어간다.
     */
    private fun isBareAdminArea(text: String): Boolean {
        val value = text.trim()
        if (value.isEmpty() || hasTownName(value)) return false
        // 도로명 주소(`성남시 분당구 판교로`)는 건물을 가리킬 만큼 구체적이다
        if (value.contains('로') || value.contains('길')) return false
        val tokens = value.split(' ').filter { it.isNotEmpty() }
        if (tokens.size > 3 || tokens.any { it.length > 6 }) return false
        val last = tokens.last()
        if (ADMIN_UNIT_END.none { last.length > it.length && last.endsWith(it) }) return false
        // 앞 칸은 시·도·구·군으로 끝나거나 짧은 도 이름(`서울`·`경기`)이다
        return tokens.dropLast(1).all { tok ->
            ADMIN_UNIT_END.any { tok.length > it.length && tok.endsWith(it) } || tok.length <= 3
        }
    }

    /** 행정구역 꼬리 — `성남시`·`경기도`·`강남구`·`양평군` */
    private val ADMIN_UNIT_END = listOf("시", "도", "구", "군")

    /** 동·읍·면·리 이름이 들어 있는 줄인지 — `도곡동.대림아크로빌` ○ , `A동` ✗ (v1.1.21) */
    private fun hasTownName(text: String): Boolean = TOWN_NAME.containsMatchIn(text)

    /** 한글 두 글자 이상 + 동·읍·면·리 (영문·숫자로 시작하는 `A동` 은 지명이 아니다) */
    private val TOWN_NAME = Regex("""[가-힣]{2}(?:동|읍|면|리)(?![가-힣])""")

    /**
     * 화살표도 이름표도 없는 카드 — **장소처럼 보이는 두 줄이 붙어 있고** 곁에 요금이 있으면 구간으로 본다.
     * (실기기: 화살표 없이 위아래 두 줄로만 그려지는 콜 카드)
     *
     * 긴 즐기에 장소 같은 줄이 잇따를 때(앱 이름 · 출발 · 도착)는 **뒤에서 두 줄씩** 짝짓는다 —
     * 맨 앞 줄은 앱 이름인 경우가 많다.
     */
    private fun adjacentPlaceDrafts(lines: List<String>): List<Draft> {
        val out = ArrayList<Draft>()
        var i = 0
        while (i < lines.size) {
            if (!isPlainPlace(lines[i])) {
                i++
                continue
            }
            var end = i
            while (end + 1 < lines.size && isPlainPlace(lines[end + 1])) end++
            var j = end
            while (j - 1 >= i && out.size < MAX_CARDS) {
                val a = cleanPlace(lines[j - 1])
                val b = cleanPlace(lines[j])
                if (a != b && looksLikeAddress(a) && looksLikeAddress(b) &&
                    hasSeriousAmountNearby(lines, j - 1, j)
                ) {
                    out.add(Draft(Route(a, "", b), j - 1, j))
                }
                j -= 2
            }
            i = end + 1
        }
        return out.sortedBy { it.start }
    }

    /**
     * **두 줄짜리 블록 두 개** — `개포동 / 현대자동차블루핸즈 개포점` 다음
     * `서울 강남구 개포동 / 디에이치퍼스티어아이파크아파트 게이트4` 처럼 화살표 없이 네 줄이 이어지는 카드 (v1.0.38).
     *
     * 실기기 카카오T 대리·티맵 대리는 출발지·도착지를 **두 줄 블록**으로 그린다.
     * 블록의 첫 줄끼리(`개포동` → `서울 강남구 개포동`)가 구간이고, 둘째 줄은 상세 주소다.
     * 블록의 둘째 줄은 주소 꼬리표가 없는 장소 이름일 수 있으므로 [isPlainPlace] 로는 잡히지 않는다.
     */
    private fun blockDrafts(lines: List<String>): List<Draft> {
        val out = ArrayList<Draft>()
        var i = 0
        while (i + 2 < lines.size && out.size < MAX_CARDS) {
            // 경유지 이름표 줄과 그 다음 줄(경유지 이름)은 출발지가 아니다 (v1.1.39)
            // — `경유지1` / `죽전동` / `e편한세상…아파트` 에서 `죽전동` 이 출발지로 읽혔다
            if (isViaLabelLine(clean(lines[i])) ||
                (i > 0 && VIA_LABEL_ONLY.matches(clean(lines[i - 1])))
            ) {
                i++
                continue
            }
            val from = cleanPlace(lines[i])
            val detail = cleanPlace(lines[i + 1])
            val to = cleanPlace(lines[i + 2])
            // 1) 4줄 블록: 출발 행정주소 / 출발 상세(문정역점 등) / [중간 버튼 0~1줄] / 도착 행정주소 / 도착 상세(위례중흥S-클래스아파트 등)
            if (isAdminAddress(from) && isPlaceLike(detail)) {
                var matched = false
                for (toIdx in (i + 2)..minOf(lines.size - 1, i + 3)) {
                    val toCand = cleanPlace(lines[toIdx])
                    if (!looksLikeAddress(toCand) || toCand == from) continue
                    val toDetail = cleanPlace(lines.getOrNull(toIdx + 1).orEmpty())
                    // 행정주소(`시·구·동` 으로 끊긴) 도착지, 또는 바로 아래 **상세 줄이 없는** 주소 하나짜리 도착지
                    //  (`천안시서북구 성거읍천흥리 충남예스고등학교` · `이천시 부발읍 …아파트`) — v1.0.66
                    if (!isAdminAddress(toCand) && isPlaceLike(toDetail)) continue
                    if (isPlaceLike(toDetail) && hasSeriousAmountNearby(lines, i, toIdx + 2)) {
                        out.add(Draft(Route(from, "", toCand), i, toIdx + 1))
                        i = toIdx + 2
                        matched = true
                        break
                    }
                    if (!isPlaceLike(toDetail) && hasSeriousAmountNearby(lines, i, toIdx)) {
                        out.add(Draft(Route(from, "", toCand), i, toIdx))
                        i = toIdx + 1
                        matched = true
                        break
                    }
                }
                if (matched) continue
            }
            // 2) 3줄 블록 fallback
            val isBlock = looksLikeAddress(from) && isPlaceLike(detail) && !looksLikeAddress(detail) &&
                looksLikeAddress(to) && from != to
            if (isBlock && hasSeriousAmountNearby(lines, i, i + 4)) {
                out.add(Draft(Route(from, "", to), i, i + 2))
                i += 3
                continue
            }
            i++
        }
        return out
    }

    /** 시/군/구/동/읍/면/가 등 행정구역 단위 주소인지 — 상세 상호명(`문정역점`, `아파트`)과 구분 */
    private fun isAdminAddress(text: String): Boolean =
        isPlaceLike(text) && ADMIN_ADDRESS_PATTERN.containsMatchIn(text)

    private val ADMIN_ADDRESS_PATTERN = Regex(
        """(?:^|\s)[가-힣]{1,}(?:시|군|구|동|읍|면|가)(?:\s|$|[0-9])"""
    )

    /**
     * **서술어 어미 `~시면`·`~하면`·`~이면`·`~되면`** — 행정구역 `면` 이 아니다 (v1.0.66).
     *
     * 실기기 2026-12-08 카카오T 대리: 안내문 `출발지에 도착하시면 도착완료 해주세요.` 의 `도착하시면` 이
     * [ADDRESS_PATTERN] 의 행정구역 `면` 으로 읽혀 출발지가 됐고, 같은 110,000원 후불이 두 번 등록됐다.
     * 실제 행정구역(`진위면`·`마장면`·`고덕면`)은 `면` 앞 글자가 시/하/이/되 같은 서술어 어간이 아니다.
     */
    private val VERB_IF_ENDING = Regex(
        """[가-힣](?:시|하|이|되|거|라|으|지|았|었|겠|아|어|여|해|있|없|않|받|주|드|르|버|너|머|나|오|가)면$"""
    )

    /**
     * **안내 문장으로 끝나는 꼬리** (v1.0.66) — `도착완료 해주세요` · `위치정보가 공유됩니다` · `지도로 위치보기 하세요`.
     * 이런 줄은 앱이 화면 아래에 그리는 안내·단추 문구이지 콜 카드의 칸이 아니다.
     */
    private val SENTENCE_ENDINGS = listOf(
        "해주세요", "해 주세요", "하세요", "하십시오", "주세요", "합니다", "입니다", "습니다", "됩니다", "세요"
    )

    /** 그 줄이 **서술어·안내 문장**인지 — 장소로 읽지 않는다 (v1.0.66) */
    private fun isSentenceLike(text: String): Boolean {
        val value = text.trim().trimEnd('.', '!', '?', '…', ',').trim()
        if (value.isEmpty()) return false
        if (SENTENCE_ENDINGS.any { value.endsWith(it) }) return true
        return VERB_IF_ENDING.containsMatchIn(value)
    }

    /** 구간줄도 이름표도 아닌, **주소처럼 보이는** 보통 줄 */
    private fun isPlainPlace(line: String): Boolean {
        if (lineHasRoute(line)) return false
        if (clean(line) in ALL_LABELS) return false
        return looksLikeAddress(cleanPlace(line))
    }

    /**
     * 주소처럼 보이는 글자인지 — `동·구·역·읍·면·로·길·빌딩·아파트·타워·병원·사거리` 같은 꼬리표가 있어야 한다.
     * 화살표 없이 두 줄을 짝지을 때 앱 이름(`카카오T 대리`)을 출발지로 잡지 않으려고 쓴다.
     */
    private fun looksLikeAddress(text: String): Boolean =
        isPlaceLike(text) && ADDRESS_PATTERN.containsMatchIn(text)

    /**
     * 주소에 늘 나오는 꼬리표 — `성남시 분당구 정자동`, `2태강빌딩`, `역삼역`, `수내역 2번 출구`.
     * `카카오T 대리` 같은 앱 이름이 `리` 로 끝난다고 주소가 되지 않도록 꼬리표를 단어 끝에서만 본다.
     */
    private val ADDRESS_PATTERN = Regex(
        """(?:[가-힣]{1,}(?:시|군|구|동|읍|면)(?:\s|$|[0-9]))""" +
            """|(?:[가-힣]{1,}(?:역|빌딩|아파트|타워|병원|사거리|시장|학교|대학|호텔|프라자|센터|마을|단지|출구|정문|후문|번지))"""
    )

    /** 두 줄 곁(±2줄)에 확실한 금액(`원`·`만원`·`ⓚ`·`P`·쉼표 금액)이 있는지 */
    private fun hasSeriousAmountNearby(lines: List<String>, first: Int, second: Int): Boolean {
        for (i in maxOf(0, first - 2)..minOf(lines.size - 1, second + 2)) {
            if (isMoneySummary(lines, i)) continue
            if (amountsIn(lines[i], nearRoute = true).any { it.score >= 80 && it.value >= MIN_AMOUNT }) {
                return true
            }
        }
        return false
    }

    /**
     * 카드 하나의 화면 글자 — 구간 위로 [NEAR_LINES], 아래로 [NEAR_LINES] + 2 줄.
     * 요금·수락·거부 단추와 상태 낱말은 구간 **아래**에 오는 경우가 많아 아래를 조금 더 본다.
     */
    private fun windowLines(lines: List<String>, start: Int, end: Int): List<String> {
        val from = maxOf(0, start - NEAR_LINES)
        val to = minOf(lines.size - 1, end + NEAR_LINES + 2)
        return lines.subList(from, to + 1)
    }

    // ------------------------------------------------------------- 금액

    /** 금액 하나 — 값과 얼마나 확실한지(0~100). 확실한 표기가 먼저다 */
    private data class Money(val value: Int, val score: Int)

    /**
     * 화면의 누적 수입·잔액 같은 지갑 숫자 — 콜 요금이 아니다. 같은 줄이나 바로 앞 줄에 있으면 건너뛴다.
     *
     * `포인트` 한 낱말은 **넣지 않는다** — 카카오T·티맵·핸들포유는 콜 요금을 `36,000P` 처럼
     * 포인트로 보여 주기 때문에 `포인트` 만으로 지갑 숫자로 보면 콜 요금을 통째로 놓친다 (v1.0.36).
     * 지갑 잔액은 `보유 포인트`·`내 포인트`·`포인트 잔액` 처럼 더 분명한 말로 거른다.
     */
    private val MONEY_WORDS = listOf(
        "총수입", "누적", "합계", "잔액", "잔고", "충전", "마일리지", "예치금",
        "수입", "수익", "지출", "정산금", "출금", "입금", "잔여", "보유", "오늘", "목표",
        "보유 포인트", "보유포인트", "내 포인트", "내포인트", "포인트 잔액", "포인트잔액",
        "출금가능", "출금 가능", "사용가능", "사용 가능",
        // v1.0.57 — 대구세종(`세종연합`) 머리의 코인 잔액 (`코인: 138,250원`) 은 요금이 아니다
        "코인",
        // v1.1.21 — 대구 앱 머리의 지갑·정산 숫자 (`잔여액`·`보관금`·`당일`·`누계`).
        //  실기기 2026-12-16: `대구시민` 화면의 잔액 `37,431원` 이 콜 목록의 모든 콜 요금으로 들어갔다.
        "잔여액", "보관금", "예수금", "선수금", "입금액", "출금액", "정산액", "누계", "당일 수입", "당일수입"
    )

    /**
     * 화면에서 콜 요금을 고른다.
     *
     * 1. `누적·총수입·보유 포인트` 같은 **지갑 숫자**는 버린다
     * 2. `출발 → 도착` 구간 가까이(±[NEAR_LINES]줄)에 있는 금액 중 **표기가 확실한 것**을 먼저 고른다
     *    (`45,000원` > `40ⓚ` > `요금 45,000` > `25,000` > `3.0` > 단독 `45`)
     * 3. 구간 근처에 없을 때만, 확실한 표기(쉼표·원·만원·ⓚ·P 이상)의 금액을 쓴다
     */
    fun detectAmount(texts: List<String>): Int {
        val lines = texts.map { clean(it) }
        if (lines.isEmpty()) return 0
        // v1.1.40 — 티맵 현금 콜의 보너스 화면은 현금이 아니라 실수익 금액이 요금이다
        tmapBonusNetAmount(texts)?.let { return it }
        val anchors = routeAnchorIndices(lines)

        var nearScore = -1
        var nearValue = 0
        var farScore = -1
        var farValue = 0

        for (i in lines.indices) {
            if (isMoneySummary(lines, i)) continue
            val near = anchors.isEmpty() || anchors.any { Math.abs(it - i) <= NEAR_LINES }
            for (money in amountsIn(lines[i], nearRoute = near)) {
                if (money.value !in MIN_AMOUNT..MAX_AMOUNT) continue
                if (near) {
                    if (money.score > nearScore || (money.score == nearScore && money.value > nearValue)) {
                        nearScore = money.score
                        nearValue = money.value
                    }
                } else {
                    if (money.score > farScore || (money.score == farScore && money.value > farValue)) {
                        farScore = money.score
                        farValue = money.value
                    }
                }
            }
        }
        if (nearScore >= 0) return nearValue
        // 화면에서 멀리 떨어진 낮은 확신의 숫자(단독 정수·소수)는 요금으로 쓰지 않는다
        if (farScore >= 80) return farValue
        return 0
    }

    /**
     * 한 줄에서 읽히는 모든 금액.
     * @param nearRoute 이 줄이 구간 가까이에 있는지 — 이름표·단위 없는 단독 숫자를 금액으로 볼지 정한다
     */
    private fun amountsIn(text: String, nearRoute: Boolean = true): List<Money> {
        val out = ArrayList<Money>(4)

        AMOUNT_WON.findAll(text).forEach { m ->
            m.groupValues[1].toDigits()?.let { out.add(Money(it, 100)) }
        }
        AMOUNT_POINT.findAll(text).forEach { m ->
            m.groupValues[1].toDigits()?.let { out.add(Money(it, 100)) }
        }
        AMOUNT_MAN.findAll(text).forEach { m ->
            val man = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            out.add(Money((man * 10_000).toInt(), 95))
        }
        // `1.4K` 는 1.4만원(14,000원) — 소수점 없는 `50K`(50,000원)보다 먼저 본다 (v1.1.20)
        AMOUNT_MAN_K.findAll(text).forEach { m ->
            val man = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            val rounded = (man * 10_000).toInt()
            if (rounded in 1_000..MAX_AMOUNT) out.add(Money(rounded, 92))
        }
        AMOUNT_CHEON.findAll(text).forEach { m ->
            m.groupValues[1].toDigits()?.let { out.add(Money(it * 1_000, 90)) }
        }
        AMOUNT_HINTED.findAll(text).forEach { m ->
            val raw = m.groupValues[1]
            if (raw.contains(",")) {
                raw.toDigits()?.let { out.add(Money(it, 85)) }
            } else {
                raw.toIntOrNull()?.let { n ->
                    // 이름표 뒤 2~3자리 정수는 천원 단위 (후불 45 → 45,000)
                    val value = if (raw.length <= 3 && n in BARE_INT_MIN..BARE_INT_MAX) n * 1_000 else n
                    out.add(Money(value, 85))
                }
            }
        }
        AMOUNT_COMMA.findAll(text).forEach { m ->
            m.groupValues[1].toDigits()?.let { out.add(Money(it, 80)) }
        }
        // 소수점 한 자리 — 요금 자리에 있으면 만원 단위 (`3.0` → 30,000)
        DECIMAL_TOKEN.findAll(text).forEach { m ->
            val start = m.range.last + 1
            val tail = text.substring(start).trimStart().lowercase()
            // 날짜·요일 — `12.3목)20:30` 의 `12.3` 은 요금이 아니다 (v1.0.45)
            if (DATE_SUFFIX.containsMatchIn(tail)) return@forEach
            if (NOT_MONEY_UNITS.any { tail.startsWith(it) }) return@forEach
            if (DISTANCE_TIME.containsMatchIn(text)) return@forEach
            val value = (m.groupValues[1].toDoubleOrNull() ?: return@forEach) * 10_000
            val rounded = value.toInt()
            if (rounded in 10_000..300_000) out.add(Money(rounded, if (nearRoute) 70 else 40))
        }
        // 쉼표·원·k 가 없는 단독 정수 — 요금 이름표 곁이거나 구간 줄 곁일 때만 천원 단위 (`45` → 45,000)
        bareIntTokens(text, nearRoute).forEach { out.add(it) }
        return out
    }

    /**
     * 도로명·지번 주소 끝의 숫자 — `수원평동로100`, `성내동 404-24`.
     * 이것을 요금(`100` → 100,000원)으로 읽으면 안 된다 (v1.0.38 실기기 로지 배차 표).
     *
     * **v1.1.40** — `리`·`읍`·`면`·`가` 도 주소 꼬리표다. 읍·면 아래 리 이름 끝 번지
     * (`금왕읍/무극리 93`, 2026-12-26 01:03 콜마너 제보)가 `93,000원` 으로 읽혔고,
     * 그 값이 구간 가까이(score 60) 있어서 떨어진 진짜 요금 `60,000원`(score 100)을 눌렀다.
     */
    private val ROAD_NUMBER = Regex("""[가-힣]\s*(?:로|길|동|리|읍|면|가)\s*\d""")

    private fun bareIntTokens(text: String, nearRoute: Boolean): List<Money> {
        val out = ArrayList<Money>(2)
        // 주소 끝 숫자는 요금이 아니다 — 이름표(`요금 45`)가 붙은 줄은 그대로 읽는다
        if (ROAD_NUMBER.containsMatchIn(text) && !MONEY_LABEL_IN_LINE.containsMatchIn(text)) return out
        val labelled = MONEY_LABEL_IN_LINE.containsMatchIn(text)
        if (!labelled && !nearRoute) return out
        TOKEN_SPLIT.split(text).forEach { raw ->
            val token = raw.trim('.', ',', ':', '：', '(', ')', '[', ']', '{', '}', '☆', '★', '·', '-', '~')
            if (!BARE_INT_TOKEN.matches(token)) return@forEach
            val n = token.toIntOrNull() ?: return@forEach
            if (n !in BARE_INT_MIN..BARE_INT_MAX) return@forEach
            out.add(Money(n * 1_000, if (labelled) 85 else 60))
        }
        return out
    }

    private fun String.toDigits(): Int? = replace(",", "").toIntOrNull()

    /** 그 줄(또는 바로 앞 줄)이 누적 수입·잔액·포인트 같은 지갑 숫자인지 */
    private fun isMoneySummary(lines: List<String>, index: Int): Boolean {
        // `요금 25,000원 (예상 수익금:19,764원)` — 괄호 안 `수익금` 때문에 통째로 지갑 숫자로 버리면
        // 콜마너 요금을 못 읽는다. 줄 앞에 요금 이름표가 있으면 이 콜의 요금이다 (v1.0.38)
        if (FARE_LINE.containsMatchIn(lines[index])) return false
        if (hasMoneyWord(lines[index])) return true
        return index > 0 && hasMoneyWord(lines[index - 1])
    }

    private fun hasMoneyWord(line: String): Boolean {
        val lower = line.lowercase()
        // `실수익 16,800P` 는 이 콜의 요금이다 (티맵 대리) — 지갑 숫자(총수입·순수익)와 구분한다 (v1.0.38)
        // v1.1.21 — 괄호 안 `(수익금:25,285원)` 도 같은 이치다. 콜마너 상세의 요금 칸은
        //  `35,000원 (수익금:25,285원)` 처럼 **화면 금액 + 괄호 안 수수료 차감액**을 한 줄에 적는다.
        //  괄호 안 숫자까지 지갑 숫자로 보면 이 줄을 통째로 버려 요금을 못 읽는다 (캡처 `53273`).
        val cleaned = lower.replace("실수익", " ")
            .replace(NET_IN_PAREN, " ")
        return MONEY_WORDS.any { cleaned.contains(it) }
    }

    /** 요금 칸에 함께 적히는 **괄호 안 수익금** — `(수익금:25,285원)` · `(예상 수익금:27,671원)` (v1.1.21) */
    private val NET_IN_PAREN = Regex("""\((?:예상\s*)?(?:수익금|수익)\s*[:：]?\s*[\d,]+\s*원?\)""")

    /** 요금 이름표가 줄 앞에 있는지 — `요금 25,000원 (예상 수익금:19,764원)` */
    private val FARE_LINE = Regex("""(?:예상\s*)?요금|금액|현금""")

    /**
     * `출발 → 도착` 구간이 있는 줄의 위치 — 금액이 구간 가까이 있는지 볼 때 기준으로 쓴다.
     * 한 줄 구간(`태평리 → 동탄`)은 그 줄, 이름표(`출발`·`도착`)는 이름표 줄과 바로 뒤 장소 줄을 쓴다.
     */
    private fun routeAnchorIndices(lines: List<String>): Set<Int> {
        val out = HashSet<Int>()
        lines.forEachIndexed { i, line ->
            if (lineHasRoute(line)) out.add(i)
            val cleaned = clean(line)
            if (cleaned in ALL_LABELS) {
                out.add(i)
                nextValueIndex(lines, i)?.let { out.add(it) }
            } else {
                val inline = LABEL_INLINE.matchEntire(cleaned)
                if (inline != null && inline.groupValues[1] in ALL_LABELS) out.add(i)
            }
        }
        return out
    }

    /** 이름표 다음에 나오는 첫 번째 `장소 같은` 줄의 위치 — 최대 3줄까지 내려다본다 */
    private fun nextValueIndex(lines: List<String>, labelIndex: Int): Int? {
        var looked = 0
        for (j in labelIndex + 1 until lines.size) {
            if (looked++ >= 3) return null
            val candidate = cleanPlace(lines[j])
            if (candidate in ALL_LABELS) return null
            if (isPlaceLike(candidate)) return j
        }
        return null
    }

    /** 한 줄이 `출발 → 도착` 처럼 구간인지 — 화살표·물결표·하이픈 모두 같은 규칙으로 본다 */
    private fun lineHasRoute(line: String): Boolean {
        if (isNotice(line)) return false
        // 화살표 구간은 거리·시간이 같이 적혀 있어도 구간이다 (`정자동 → 역삼역 3.2km`)
        if (hasPlacePair(line.split(ARROW))) return true
        if (DISTANCE_TIME.containsMatchIn(line)) return false
        if (hasPlacePair(line.split(TILDE))) return true
        if (!DATE_OR_PHONE.containsMatchIn(line) && !AMOUNT_WON.containsMatchIn(line) &&
            hasPlacePair(line.split(DASH))
        ) return true
        return false
    }

    /** 나눠진 조각의 양 끝이 서로 다른 `장소 같은` 글자인지 */
    private fun hasPlacePair(parts: List<String>): Boolean {
        val places = parts.map { cleanPlace(it) }.filter { it.isNotBlank() }
        return places.size >= 2 && isPlaceLike(places.first()) && isPlaceLike(places.last()) &&
            places.first() != places.last()
    }

    // ------------------------------------------------------------- 결제 수단 (v1.0.55 · v1.0.58)
    //
    // 사용자가 직접 확정한 현업 기준:
    //  · **후불(CARD)** — `후불` · `즉후` · `즉시후불` · `카드` · `포인트`
    //    (콜마너·로지의 `카/` · `카드/` · `후/` · `후불/` · `카드]` · `후불]` · `즉후)` ·
    //     `후불31K` · `카드40K`, 카카오T의 `카드 | 확정 | 30,400 P`)
    //  · **현금(CASH)** — `현금` · `선불` · `계좌`, 또는 결제 표시가 아예 없을 때
    //  · **법인** (v1.0.58) — `법인` · `법/` · `법]` · `법)` 표기가 붙은 콜은 기본 **후불**이다
    //    (2026-12-05 사용자 확정: 오늘 캡처 `50996` 의 `법]용인동천동14` 도 후불).
    //    단 같은 콜 글자에 `현금` · `선불` · `계좌` 가 함께 적혀 있으면 **현금이 이긴다** —
    //    법인 콜이라도 손님에게 현금을 받는 경우가 있다.
    //  · **`P` 표기 (v1.0.65)** — 사용자(2026-12-07): `"그리고 P자 붙은 건 후불이야"`.
    //    티맵콜 화면 하단 `실수익 24,000P` 처럼 금액 뒤에 붙은 `P`, 또는 `P` · `P)` · `[P]` · `P/`
    //    홀로 선 꼬리표는 후불이다 — 수수료를 뗀 금액이 보이는 콜이므로 ÷0.8 역산 대상이다
    //    (24,000P → 총매출 30,000원). 단 같은 카드에 `현금`·`선불`·`계좌` 가 있으면 현금이 이긴다.
    //  · **`실수익` 이름표 (v1.0.65)** — 화면이 `실수익 35,200원` 처럼 **손에 쥐는 돈(수수료 차감 후)** 을
    //    이름표로 적은 줄이면 기본은 후불 콜이다. 다만 티맵 대리 현금 화면은 `고객에게 받을 현금 29,000원`
    //    아래에 `실수익 23,200P` 를 함께 적으므로(v1.1.33), 같은 화면에 현금 금액이 있으면 현금이 이긴다.

    /** 결제 표시가 아닌 글자 — 떼어 내고 본다. 티맵 오픈콜 하단 `콜카드 설정` 단추의 `카드` 가 대표적 */
    private val PAYMENT_NOISE = listOf("콜카드", "카드설정", "카드 설정", "카드결제 설정", "카드 결제 설정")

    /** 지갑 잔액의 `포인트` — 결제 표시가 아니다 */
    private val WALLET_POINT = listOf("포인트 잔액", "포인트잔액", "보유 포인트", "보유포인트", "내 포인트", "내포인트")

    /** 한 줄을 결제 낱말 단위로 끊는 글자 — 공백·`/`·`|`·가운데점·쉼표·괄호 */
    private val PAYMENT_PIECES = Regex("""[\s/|·,;:()\[\]{}）】]+""")

    /** 강한 후불 표시 — 이 말이 있으면 현금 표시와 겹쳐도 후불로 본다 */
    private val CARD_STRONG_WORDS = listOf("즉시후불", "즉후", "후불")

    /** 약한 후불 표시 — `현금`·`선불`·`계좌` 표시가 같은 카드에 있으면 현금이 이긴다 */
    private val CARD_WEAK_WORDS = listOf("카드", "포인트")

    /** 현금 표시 */
    private val CASH_WORDS = listOf("현금", "선불", "계좌")

    /**
     * **법인 콜 표시 — 기본 후불** (v1.0.58).
     *
     * 콜 앱은 법인 콜을 `법인` · `법/` · `법]` · `법)` 로 장소 앞이나 결제 칸에 붙여 보낸다
     * (`법]용인동천동14`, `♥법/화성월문리산장어전복한우`). 사용자가 2026-12-05 확정: 법인 표기가 붙은 콜은
     * 기본 **후불**로 기록한다. 같은 콜에 `현금`·`선불`·`계좌` 가 함께 있으면 현금이 이긴다.
     */
    private val CORPORATE_WORDS = listOf("법인")

    /** 법인 표시의 한 글자 짜리 — `법/` · `법]` · `법)` 가 토막으로 끊겨 올 때 */
    private const val CORPORATE_SHORT = "법"

    /**
     * **`P` 꼬리표 — 후불** (v1.0.65). 사용자: `"P자 붙은 건 후불이야"`.
     *
     * `P/` · `P]` · `P)` · `P,` 처럼 홀로 선 `P` 뒤에 구분자가 오는 결제 꼬리표. 콜 앱이 결제 수단을 장소·요금 앞에
     * `P/` · `[P]` 로 붙여 보낸다 (`카/` 와 같은 자리). 한글·영문·숫자 바로 뒤의 `P`(`PICKUP`, `32P`)는 꼬리표가 아니다.
     */
    private val CARD_P_TAG = Regex("""(?<![가-힣A-Za-z0-9])[Pp]\s*[/\]\)】,·;:»]\s*""")

    /**
     * **금액 뒤 `P` — 후불** (v1.0.65). 티맵콜 `실수익 24,000P` · 카카오T `30,400 P`.
     * `P` 뒤에 영문·한글·숫자가 붙은 `32P2` 같은 글자는 금액 표시가 아니고,
     * 짧은 숫자 `32P`(차명·번호)도 요금이 아니므로 **4자리 이상 또는 쉼표로 끊긴 금액**만 본다.
     */
    private val AMOUNT_P_TAG = Regex("""(?:\d{1,3}(?:,\d{3})+|\d{4,7})\s*[Pp](?![0-9A-Za-z가-힣])""")

    /** `P` 를 결제 표시로 읽으면 안 되는 줄 — 주차장 `P` 표지 */
    private val PARKING_WORD = "주차"

    /** 수수료를 뗀 금액에 붙는 이름표 — `실수익 35,200원` · `실수령 24,000P` (v1.0.65) */
    private val NET_LABELS = listOf("실수익", "실수령")

    /**
     * **카드 약어 표기 — `카/` · `카]` · `카)` · `카`(칸 하나)** (v1.0.58).
     *
     * 콜마너·로지는 결제 수단을 지명 앞에 `카/` · `카]` · `카)` 로 붙여 보낸다 (`즉후)카/수지구청지하주차장`).
     * 사용자 확인(2026-12-05): `카 도후불이네` — 이 표기도 **후불**이다.
     * 단 `카카오` · `카페` · `카센터` 처럼 낱말 안의 `카` 는 결제 표시가 아니다 —
     * **한글·영문 바로 뒤가 아닌 자리**에서 `카` 뒤에 구분자(`/`·`]`·`)`·`|`·`,`·`·`·`;`·`:`)가 와야 한다.
     */
    private val CARD_SHORT_TAG = Regex("""(?<![가-힣A-Za-z])카\s*[/\]\)】|,·;:»]\s*""")

    /**
     * 화면 글자들로 결제 수단을 가른다 (v1.0.55 · v1.0.58 · v1.0.59).
     *
     * 한 카드의 글자만 넘겨야 한다 — 다른 카드의 결제 표시나 화면 아래 단추에 흔들리지 않게.
     * 판정 순서:
     * 1. `현금`·`선불`·`계좌` 표시가 있고 그 금액이 **0원보다 크면 현금** (법인 표시가 함께 있어도 현금이 이긴다)
     * 2. `후불`·`즉후`·`즉시후불`, 또는 `카드`·`포인트` 표시가 있으면 **후불**
     * 2-1. `실수익` 이름표(`실수익 35,200원`)가 있으면 **후불** (v1.0.65) — 단 1번의 현금 금액이 함께 있으면 현금이 이긴다 (v1.1.33)
     * 3. `법인`·`법/`·`법]`·`법)` 표기가 있으면 **후불** (v1.0.58)
     * 3-1. 금액 뒤 `P`(`24,000P`)나 `P`·`P)`·`[P]`·`P/` 꼬리표가 있으면 **후불** (v1.0.65)
     * 4. `현금` 칸이 **`0원`** 이면 **후불** (v1.0.59 — 콜마너, 사용자 확정)
     * 3-2. `예상 후불요금 : 35,000원` 처럼 **0원보다 큰 후불 금액**을 적은 칸이 있으면 **후불** (v1.0.69)
     * 4-1. `현금` 이름표만 있고 금액을 못 읽은 줄과 **다른 위치**에 `후불`·`카드`·`법인` 표시가 있으면 **후불** (v1.0.70)
     *    — 같은 줄에 붙은 결제 칸(`카/ 현금` · `카) 계좌`)은 지금까지처럼 현금이 이긴다
     * 5. 표시가 없으면 **현금** (기존 동작과 같다)
     *
     * `콜카드 설정` 단추, 공지·안내·배너 문구, 지갑 포인트 잔액은 결제 표시로 읽지 않는다.
     *
     * **`현금 0원` 은 현금 결제가 아니다 (v1.0.59).** 콜마너 상세 화면은 `요금 35,000원` /
     * `현금 0원` / `입금합계 합계 : 35,000원 · 예상 후불요금 : 35,000원` 처럼 **현금으로 받는 금액**을 적는다.
     * 0원이면 현금으로 받는 돈이 없으니 후불이다 (사용자: `"콜마너는 저기 현금 옆에 0원이라고 써 있잖아? 그럼 후불이야"`).
     * `현금 35,000원` 처럼 0원보다 큰 금액이 적혀 있으면 현금이다 — `예상 후불요금` 이 함께 있어도 현금이 이긴다.
     */
    fun detectPayment(texts: List<String>): PaymentType = readPayment(texts).type

    /**
     * 결제 수단 판정 결과 — [type] 과, 이 화면에 **결제 표시가 실제로 있었는지**([marked]) (v1.0.69).
     *
     * `marked = false` 는 `현금`·`후불` 같은 칸을 하나도 못 읽은 화면이라는 뜻이고 [type] 은 지금까지처럼
     * [PaymentType.CASH] 기본값이다. 콜 목록·배차 표에는 결제 칸이 없고 바로 이어진 배차 상세에만 있는 경우가
     * 많아서, **먼저 읽어 둔 결제 방식을 지울지** 정할 때 이 값을 본다 ([CallIntake]).
     */
    data class PaymentRead(val type: PaymentType, val marked: Boolean)

    /**
     * 화면 글자로 결제 수단과 **표시가 있었는지**를 함께 읽는다 (v1.0.69).
     * 판정 규칙은 [detectPayment] 와 같다.
     */
    fun readPayment(texts: List<String>): PaymentRead {
        var strongCard = false
        var weakCard = false
        var corporate = false
        // 현금 칸에 **0원보다 큰 금액**이 적혀 있다 — 현금 콜
        var cashPaid = false
        // 현금 칸은 있는데 금액을 못 읽었다 — 후불 표시가 없으면 지금까지처럼 현금으로 본다
        var cashUnknown = false
        // 그 `현금` 이름표가 있던 줄 — 다른 위치의 후불·카드·법인 표시와 견줄 때 쓴다 (v1.0.70)
        var cashUnknownLine = -1
        // **명시적** 후불·카드·법인 표시가 나온 줄들 (v1.0.70)
        //  `P`·`실수익`·`카/` 같은 약한 표시는 넣지 않는다 — 예전처럼 현금이 이긴다
        val explicitCardLines = HashSet<Int>()
        // 현금 칸이 `0원` — 손님에게 현금을 받지 않았으니 후불 (v1.0.59)
        var zeroCash = false
        var marked = false
        // `예상 후불요금 : 35,000원` — 콜마너 입금합계 칸이 결제 방식을 후불로 못박은 줄 (v1.0.69)
        val futureFare = futureFareAmount(texts) > 0
        if (futureFare) marked = true
        texts.forEachIndexed { index, raw ->
            if (isNotice(raw) || isBannerLine(raw)) return@forEachIndexed
            val line = clean(raw)
            if (line.isEmpty() || isButtonLabelLine(line)) return@forEachIndexed
            var text = line
            PAYMENT_NOISE.forEach { text = text.replace(it, " ") }
            // 지갑 잔액(`보유 포인트 12,000P`)의 `P` 는 결제 표시가 아니다 (v1.0.65)
            val walletLine = WALLET_POINT.any { line.contains(it) }
            WALLET_POINT.forEach { text = text.replace(it, " ") }
            if (text.isBlank()) return@forEachIndexed
            // `예상 후불요금 : 0원` 은 **후불 표시가 아니다** — 결제 방식을 정하는 표시로 또 세지 않는다 (v1.0.70)
            val futureFareLine = FUTURE_FARE_AMOUNT.containsMatchIn(line)
            // `카/` · `카]` · `카)` — 카드 약어 표기 (v1.0.58). `카카오`·`카페` 는 구분자가 없어 걸리지 않는다
            if (CARD_SHORT_TAG.containsMatchIn(text)) {
                weakCard = true
                marked = true
            }
            // `P/` · `P]` · `P)` · `[P]` 와 금액 뒤 `P`(`36,000P`) — 후불 표시 (v1.0.65)
            // 주차장 `P` 표지·지갑 잔액·섕짜리 `32P` 는 빼고 본다
            if (!walletLine && !line.contains(PARKING_WORD) &&
                (CARD_P_TAG.containsMatchIn(text) || AMOUNT_P_TAG.containsMatchIn(text))
            ) {
                weakCard = true
                marked = true
            }
            // `실수익 24,000P` · `실수익 35,200원` — 손에 쥐는 돈을 이름표로 적은 화면은 기본 후불 콜이다.
            //  티맵 대리 현금 화면(`고객에게 받을 현금 29,000원` + `실수익 23,200P`, v1.1.33)은 현금 금액(cashPaid)이 이긴다
            if (NET_LABELS.any { text.contains(it) }) {
                weakCard = true
                marked = true
            }
            for (piece in text.split(PAYMENT_PIECES)) {
                val token = PlaceNormalizer.stripLeadSymbols(piece).trim()
                if (token.isEmpty()) continue
                when {
                    // `후불31K`·`카드40K` 처럼 요금이 붙어 있어도, `40ⓚgo후불/분당야탑동490` 처럼
                    // 요금 뒤에 붙어 있어도 앞뒤 낱말로 본다
                    CARD_STRONG_WORDS.any { token.contains(it) } -> {
                        strongCard = true
                        marked = true
                        if (!futureFareLine) explicitCardLines.add(index)
                    }
                    // 콜마너·로지의 `후/` · 장소 앞에 붙는 `청/후)` — 장소가 아닌 결제 슬래시 태그
                    //  (`청/후)경기 성남시분당구 삼평동` → `청` · `후` · `경기 …`)
                    token == "후" -> {
                        strongCard = true
                        marked = true
                    }
                    CARD_WEAK_WORDS.any { token == it || token.startsWith(it) } -> {
                        weakCard = true
                        marked = true
                        explicitCardLines.add(index)
                    }
                    token == "카" -> {
                        weakCard = true
                        marked = true
                    }
                    // 금액 뒤 `P`(`36,000P`)와 홀로 선 `P` — 후불이다 (v1.0.65)
                    // 쉼표가 토막을 가르므로 금액 쪽은 줄 전체로 본다 — 여기서는 홀로 선 `P` 만 본다
                    // 지갑 포인트·주차장 표지의 `P` 는 결제 표시가 아니다
                    !walletLine && !line.contains(PARKING_WORD) && (token == "P" || token == "p") -> {
                        weakCard = true
                        marked = true
                    }
                    // `현금 0원` 은 현금 결제가 아니라 **후불**이다 (v1.0.59 — 사용자 확정)
                    CASH_WORDS.any { token == it || token.startsWith(it) } -> {
                        marked = true
                        when (cashAmountOf(texts, index)) {
                            0 -> zeroCash = true
                            // 금액을 못 읽은 `현금` 이름표만 있는 화면 — 후불 표시가 없으면 현금이다
                            null -> {
                                cashUnknown = true
                                if (cashUnknownLine < 0) cashUnknownLine = index
                            }
                            else -> cashPaid = true
                        }
                    }
                    // `법인` · `법/` · `법]` · `법)` — 법인 콜은 기본 후불 (v1.0.58)
                    token == CORPORATE_SHORT || CORPORATE_WORDS.any { token.startsWith(it) } -> {
                        corporate = true
                        marked = true
                        explicitCardLines.add(index)
                    }
                }
            }
        }
        // v1.1.40 — 티맵 현금 콜에 보너스(지원금)가 붙어 실수익이 현금 × 0.8 보다 크면
        //  실수익 금액이 수수료 차감 후 금액이므로 후불(÷0.8 역산)으로 본다
        val bonusNet = tmapBonusNetAmount(texts)
        return PaymentRead(
            type = when {
                // **`현금 0원` 은 언제나 후불이다 (v1.1.21 — 사용자 재확인).**
                //  콜마너 상세는 `현금` 칸에 **손님에게 현금으로 받는 금액**을 적는다 — `현금 0원` 이면
                //  현금으로 받는 돈이 없으니 후불(CARD)이다. `예상 후불요금` 칸이 안 읽혀도, 같은 화면에
                //  다른 `현금 …원` 줄이 있어도 이 규칙이 이긴다 (사용자: `"후불인데현금잡힘"`,
                //  `"현금 0원은 무조건 후불"`).
                zeroCash -> PaymentType.CARD
                // v1.1.40 — 티맵 현금 + 보너스 화면: 실수익 금액(수수료 차감 후)이 이긴다
                bonusNet != null -> PaymentType.CARD
                // 현금 칸에 0원보다 큰 금액이 적혀 있으면 현금이다 — `예상 후불요금` 이 함께 있어도 현금이 이긴다
                cashPaid -> PaymentType.CASH
                // `예상 후불요금 : 35,000원` 이 0원보다 크게 적힌 화면은 **후불**이다 (v1.0.69)
                //  콜마너 상세의 현금 칸 금액을 못 읽었거나 0원으로 읽혀도, 결제 방식을 못박은 이 칸이 이긴다
                futureFare -> PaymentType.CARD
                // **`현금` 이름표만 있고 금액을 못 읽은 줄과 다른 위치**에 `후불`·`카드`·`법인` 표시가 있으면
                // 그 명시적 표시가 이긴다 (v1.0.70). 같은 줄에 붙은 `카/ 현금` 처럼 결제 칸이 한 칸이면
                // 지금까지처럼 현금이 이긴다 (`카/ 현금` · `카) 계좌`).
                cashUnknown && explicitCardLines.any { it != cashUnknownLine } -> PaymentType.CARD
                // `현금` 이름표만 있고 금액을 못 읽었다 — 후불 표시가 없으면 지금까지처럼 현금 (v1.0.55·v1.0.65)
                cashUnknown -> PaymentType.CASH
                strongCard || weakCard || corporate -> PaymentType.CARD
                else -> PaymentType.CASH
            },
            marked = marked
        )
    }

    /**
     * **`예상 후불요금 : 35,000원`** — 콜마너 상세의 `입금합계` 칸이 알려 주는 후불 금액 (v1.0.69).
     *
     * `합계 : 35,000원` / `예상 후불요금 : 35,000원` 처럼 오는 이 칸은 **이 콜을 후불로 받는다**는 뜻이다.
     * `예상 후불요금 : 0원` 이면 후불로 받을 돈이 없다는 뜻이므로 후불 표시로 쓰지 않는다 (0을 돌려준다).
     */
    private fun futureFareAmount(texts: List<String>): Int =
        texts.firstNotNullOfOrNull { raw ->
            FUTURE_FARE_AMOUNT.find(clean(raw))
                ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
        } ?: 0

    /** `예상 후불요금 : 35,000원` · `후불요금 35,000` — 금액을 함께 잡는다 */
    private val FUTURE_FARE_AMOUNT = Regex("""(?:예상\s*)?후불\s*요금\s*[:：]?\s*(\d[\d,]*)""")

    /** 현금 칸 이름표 하나짜리 줄 — `현금` · `선불` · `계좌` (금액은 바로 밑줄에 온다) */
    private fun isCashLabelOnly(text: String): Boolean =
        CASH_WORDS.any { text == it || text.replace(" ", "") == it }

    /**
     * **현금 칸의 금액** (v1.0.59 — 사용자 확정).
     *
     * 콜마너 상세는 `현금` 칸에 그 콜을 현금으로 받는 금액을 적는다 — `현금 0원` 이면 현금으로 받는 돈이 없으니
     * **후불**이고, `현금 35,000원` 이면 현금 콜이다. 금액을 못 읽으면 `null`(예전처럼 현금으로 본다).
     *
     * - 한 줄: `현금 0원` · `현금 : 35,000원` · `현금 35,000`
     * - 두 줄: `현금` / `0원` · `현금` / `35,000원` (접근성이 이름표와 금액을 따로 넘길 때)
     */
    private fun cashAmountOf(texts: List<String>, index: Int): Int? {
        val line = clean(texts[index])
        CASH_AMOUNT_IN_LINE.find(line)?.let { m ->
            return m.groupValues[1].replace(",", "").toIntOrNull()
        }
        if (!isCashLabelOnly(line)) return null
        // `현금` 이름표와 `0원` 사이에 위젯 이름(`TextView`)·빈 줄이 끼어도 금액을 찾는다 (v1.0.69)
        //  **칸 이름표가 이어지는 표**(`현금` · `입금합계` · 값들…)는 건너보지 않는다 — 값이 어느 칸 것인지
        //  가릴 수 없어 요금을 현금으로 읽을 수 있다. 그런 화면은 `예상 후불요금` 칸이 결제 방식을 정한다
        var steps = 0
        var i = index + 1
        while (i < texts.size && steps < CASH_LOOK_AHEAD) {
            steps++
            val next = clean(texts[i])
            i++
            // 위젯 클래스 이름만 적힌 더미 줄은 화면 글자가 아니다 (v1.0.68)
            if (next.isEmpty() || CallPrograms.isViewClassName(next)) continue
            CASH_AMOUNT_NEXT_LINE.find(next)?.let { m ->
                return m.groupValues[1].replace(",", "").toIntOrNull()
            }
            return null
        }
        return null
    }

    /** `현금` 이름표 아래에서 금액을 찾아 내려다보는 줄 수 */
    private const val CASH_LOOK_AHEAD = 4

    /** `현금 0원` · `현금 : 35,000원` — 현금 이름표 뒤에 바로 온 금액 */
    private val CASH_AMOUNT_IN_LINE = Regex("""(?:현금|선불|계좌)\s*[:：]?\s*(\d[\d,]*)""")

    /** `현금` 이름표 바로 밑줄의 금액 — `0원` · `35,000원` · `0` */
    private val CASH_AMOUNT_NEXT_LINE = Regex("""^(\d[\d,]*)\s*원?$""")

    // ------------------------------------------------------------- 티맵 보너스 (v1.1.40)

    /** `고객에게 받을 현금 48,000원` — 현금으로 받을 금액 (v1.1.40) */
    private val CASH_TO_RECEIVE = Regex("""받을\s*현금\s*[:：]?\s*(\d[\d,]*)""")

    /** `실수익 42,400P (보너스 포함)` — 실수익 이름표 뒤 금액 (v1.1.40) */
    private val NET_EARNINGS_AMOUNT = Regex("""(?:실수익|실수령)\s*[:：]?\s*(\d[\d,]*)""")

    /** 이름표 줄과 금액 줄이 나뉜 `실수익` · `받을 현금` 의 아랫줄 — `42,400P` · `48,000원` */
    private val AMOUNT_ONLY_NEXT = Regex("""^(\d[\d,]*)\s*(?:원|포인트|[Pp])?(?:\s*\(.*\))?$""")

    /** 티맵 보너스 화면의 꼬리표 — `(보너스 포함)` */
    private const val BONUS_WORD = "보너스"

    /** 정상 현금 콜(`현금 × 0.8`)과 가르는 여유 — 반올림으로는 넘지 않는 값 (v1.1.40) */
    private const val BONUS_TOLERANCE = 100

    /**
     * **티맵 현금 콜에 붙은 보너스(지원금) — v1.1.40** (실기기 2026-12-26 00:41 제보).
     *
     * 화면: `고객에게 받을 현금 48,000원` / `실수익 42,400P (보너스 포함)`.
     * 48,000원에서 수수료 20%를 떼면 실수익이 38,400원이어야 하는데, 티맵이 지원금 4,000원을 더해
     * `실수익 42,400P` 로 적는다. v1.1.33 규칙은 현금 금액이 있으면 무조건 현금이 이겨서
     * 이 보너스 4,000원이 장부에서 사라졌다 (48,000원 총매출 · 실수익 36,816원).
     *
     * 그래서 **현금 금액과 `실수익` 금액이 함께 있고**,
     *  · `실수익` 줄(또는 바로 위·아래 줄)에 `보너스` 가 있거나
     *  · 실수익 > 현금 × 0.8 + 100
     * 이면 실수익 금액을 **수수료 차감 후 금액**으로 본다 — 42,400 ÷ 0.8 = 53,000원(총매출),
     * 수수료 10,600원, 순수익 42,400원(보험 전).
     *
     * 일반 현금 콜(`고객에게 받을 현금 29,000원` + `실수익 23,200P`, 23,200 == 29,000 × 0.8)은
     * 지금까지처럼 현금 29,000원 그대로다 (v1.1.33).
     *
     * @return 실수익 금액 — 보너스가 붙은 화면이 아니면 null
     */
    private fun tmapBonusNetAmount(texts: List<String>): Int? {
        val lines = texts.map { clean(it) }
        if (lines.isEmpty()) return null
        // 1) 현금으로 받을 금액 — `고객에게 받을 현금 48,000원`
        var cash = 0
        for (i in lines.indices) {
            val line = lines[i]
            CASH_TO_RECEIVE.find(line)?.let { m ->
                m.groupValues[1].replace(",", "").toIntOrNull()?.let { if (it > 0) cash = it }
            }
            if (cash <= 0 && line.contains("받을 현금")) {
                AMOUNT_ONLY_NEXT.find(lines.getOrNull(i + 1)?.trim().orEmpty())?.let { m ->
                    m.groupValues[1].replace(",", "").toIntOrNull()?.let { if (it > 0) cash = it }
                }
            }
            if (cash > 0) break
        }
        if (cash <= 0) return null
        // 2) `실수익 42,400P` — 수수료 차감 후 금액
        for (i in lines.indices) {
            val line = lines[i]
            if (NET_LABELS.none { line.contains(it) }) continue
            var net = 0
            var valueIndex = i
            NET_EARNINGS_AMOUNT.find(line)?.let { m ->
                net = m.groupValues[1].replace(",", "").toIntOrNull() ?: 0
            }
            if (net <= 0) {
                AMOUNT_ONLY_NEXT.find(lines.getOrNull(i + 1)?.trim().orEmpty())?.let { m ->
                    net = m.groupValues[1].replace(",", "").toIntOrNull() ?: 0
                    valueIndex = i + 1
                }
            }
            if (net !in MIN_AMOUNT..MAX_AMOUNT) continue
            val bonusNear = (maxOf(0, valueIndex - 1)..minOf(lines.size - 1, valueIndex + 1))
                .any { lines[it].contains(BONUS_WORD) }
            if (bonusNear || net > Math.round(cash * 0.8) + BONUS_TOLERANCE) return net
            // 실수익 줄은 있지만 보너스가 아니다 — 일반 현금 콜(v1.1.33) 그대로 둔다
            return null
        }
        return null
    }

    // ------------------------------------------------------------- 정리

    /** 줄바꿈·중복 공백을 정리하고, 붙어 있는 같은 글자는 한 번만 남긴다 */
    private fun normalize(texts: List<String>): List<String> {
        val out = ArrayList<String>(texts.size)
        for (raw in texts) {
            val line = clean(raw)
            if (line.isEmpty()) continue
            // 위젯 클래스 이름만 적힌 줄(`TextView`·`android.widget.ImageView`)은 콜 화면 글자가 아니다 (v1.0.68)
            if (CallPrograms.isViewClassName(line)) continue
            // 거리·시각 같은 **표 칸 숫자**는 행마다 같은 값이 다시 나온다 — 지우면 행이 어긋난다 (v1.0.45)
            val cellNumber = ROW_DISTANCE.matches(line) || BARE_DECIMAL.matches(line)
            if (!cellNumber) {
                if (out.isNotEmpty() && out.last() == line) continue
                // 화면 위·아래에 같은 글자가 한 번씩 나오는 경우
                //  · 탭·머리글(`오더`, `거리`, `요금`)은 한 번만 남긴다
                //  · **장소 이름은 남긴다** — 목록 위에 뜬 팝업(`배차 확인`)이 목록과 같은 장소를 다시
                //    그리는 화면(대구시민, v1.0.57)에서 팝업 본문을 지워 버리면 팝업을 읽지 못한다
                if (line in out && !isPlaceLike(line)) continue
            }
            out.add(line)
        }
        return out
    }

    private fun clean(text: String): String =
        text.replace('\u00A0', ' ')
            .replace("\u200B", "")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** 장소 글자에서 이름표·요금 꼬리표·거리(`약 3.2km`)·인원(`(2명)`)을 떼어 낸다 */
    private fun cleanPlace(text: String): String {
        var value = clean(text)
        // 번호가 붙은 경유지 이름표 제거 (v1.1.38) — `경유지1: 구갈동 엘리트빌` → `구갈동 엘리트빌`
        value = VIA_NUMBERED_PREFIX.replace(value, "").trim()
        // 앞에 붙은 이름표 제거: "출발 강남역", "도착지: 역삼동"
        for (label in ALL_LABELS) {
            if (value.startsWith("$label ") || value.startsWith("$label:")) {
                value = value.removePrefix(label).trimStart(' ', ':', '：').trim()
                break
            }
        }
        // 앞에 붙은 대괄호 칸 이름표 제거 (v1.0.56) — `[출발] 신천역4` → `신천역4`,
        // `[서버]와룔고등학교정문` → `와룔고등학교정문`
        value = PLACE_LABEL_TAG.replace(value, "").trim()
        // 앞에 붙은 횔 표 행 기호·시각 배지 제거 (v1.0.42) — `=역북동명돈` → `역북동명돈`,
        // `[2:53]남사읍완장리이편한세` → `남사읍완장리이편한세`
        value = stripPlaceMarkers(value)
        // 앞에 붙은 콜 종류 배지 제거 (v1.0.45) — `탁송 용인시수지구 죽전동 …` → `용인시수지구 죽전동 …`
        value = stripPlaceBadge(value)
        // 앞에 붙은 콜 종류·시각 괄호 태그 제거 (v1.0.48) — `즉후)금천구가산동디지털엠파이…` → `금천구가산동디지털엠파이…`
        value = CALL_TAG.replace(value, "").trim()
        // 앞에 붙은 결제·복장·옵션 괄호 태그 제거 (v1.0.52) — `카드]정장)분당정자` → `분당정자`
        // 앞에 붙은 표기 기호·`법/` 접두어까지 뗀다 (v1.0.54) — `♥법/화성월문리산장어전복한우` → `화성월문리산장어전복한우`
        value = stripLeadNoise(value)
        // 앞에 붙은 출발 시각 꼬리표 제거: "20:20출/금곡동 식구" → "금곡동 식구" (v1.0.38)
        // 예약 콜의 **날짜·시각 머리와 차종 태그**를 먼저 뗀다 (v1.0.72)
        //  `12/11(금)10:00)11일10시출/신차/보정동381-1 .후퍼옵틱보정스타벅스점` → `보정동381-1 .후퍼옵틱보정스타벅스점`
        value = stripReservePrefix(value)
        value = stripPlaceMarkers(value.replace(TIME_TAG, ""))
        // 앞에 붙은 요금·결제 꼬리표 제거: "40ⓚgo후불/분당야탑동490" → "분당야탑동490"
        value = stripFarePrefix(value)
        // 앞에 붙은 거리 숫자 슬래시를 뗀다 (v1.0.57) — 대구세종 `2.0/대실역` → `대실역`
        value = DISTANCE_SLASH_PREFIX.replace(value, "").trim()
        // 뒤에 붙은 `/50대기사님` 같은 대기 표기 제거 (v1.0.56) — `지묘동/50대기사님` → `지묘동`
        value = WAITING_DRIVER_TAG.replace(value, "").trim()
        // 시각 꼬리표를 뗀 자리에 또 기호가 남을 수 있다 (v1.0.54) — `20:20출/♥금곡동`
        value = stripLeadSymbols(value)
        // 요금·거리·시간 꼬리표 제거
        value = value.replace(Regex("""\s*(약\s*)?\d+(\.\d+)?\s*(km|m|분)\s*$"""), "").trim()
        // 지명 뒤에 붙은 **요금 칸**을 뗀다 (v1.1.21 — 대구 `대구역 → 옥포이진살성 2.1K`)
        value = TRAILING_FARE.replace(value, "").trim()
        value = value.replace(Regex("""\s*\([^)]*\)\s*$"""), "").trim()
        // 잘려서 닫히지 않은 괄호 꼬리 (v1.0.57) — 대구세종 `월촌역(상인` → `월촌역`
        value = value.replace(Regex("""\s*\([^)]*$"""), "").trim()
        // 꼬리표가 잘려 남은 닫는 괄호 — `정자동)` → `정자동`
        // v1.1.51 — 콜마너 `고객정보` 꼬리에 붙는 칸 구분 기호 `|` 도 뗀다 (`광주고산동.오포자이디오브4블록405동|` · `…A동||`)
        value = value.trim('·', '-', ':', '：', ',', ')', '）', ']', '】', '|').trim()
        // 칸 이름표만 남은 글자(`지사명`·`기사명`)는 장소가 아니다 — 빈 칸으로 돌려 구간에서 뺀다 (v1.0.58)
        if (isLabelCell(value)) return ""
        return value
    }

    /**
     * 장소 앞에 붙는 표 기호·시각 배지 (v1.0.42).
     *
     * 로지 `배차` 표는 출발지 칸에 `=`(배차 표시), 도착지 칸에 `[2:53]`(접수·출발 시각)을 붙여 보낸다.
     * 그대로 두면 팝업·목록에서 온 `역북동명돈` 과 다른 글자가 되어 같은 콜이 두 줄로 갈라진다.
     * - `=역북동명돈` → `역북동명돈`
     * - `[2:53]남사읍완장리이편한세` → `남사읍완장리이편한세`, `(2:53)…` 도 같다
     * - `▶ 역삼역` · `· 정자동` 처럼 붙은 표시 기호도 뗀다
     */
    private fun stripPlaceMarkers(text: String): String {
        var value = text.trimStart('=', '▶', '▸', '›', '>', '*', '-', '·', '•', '◦', ' ', '\t')
        value = value.replace(BRACKET_TIME_TAG, "").trimStart('=', '▶', '▸', '›', '>', '*', '-', '·', '•', '◦', ' ', '\t')
        return value
    }

    /** `[2:53]` · `(2:53)` · `[12:7]` — 표 칸 앞에 붙는 시각 배지 (v1.0.42) */
    private val BRACKET_TIME_TAG = Regex("""^\s*[\[\(（]\s*\d{1,2}\s*:\s*\d{1,2}\s*[\]\)）]\s*""")

    /**
     * **지명 뒤에 붙은 요금 칸** — `옥포이진살성 2.1K` · `사월역 19,000원` (v1.1.21).
     *
     * 대구시민·대구사랑 `오더` 목록은 행을 `대구역 → 옥포이진살성 2.1K` 처럼 **한 줄에 요금까지** 그린다.
     * 그대로 두면 도착지가 `옥포이진살성 2.1K` 라는 다른 곳이 되어, 같은 콜이 다른 화면에서 다시 잡힐 때
     * 견줄 수 없고 장부 카드에도 요금 글자가 섞인다. 숫자+단위(`K`·`원`·`만원`)만 떼고,
     * `정자동 96-1`·`강남역 2번출구` 같은 번지·출구 번호는 건드리지 않는다.
     */
    private val TRAILING_FARE = Regex(
        """\s+\d{1,3}(?:[.,]\d{1,2})?\s*(?:[kK]|[ⓚⓀ]|만\s*원|원)\s*$"""
    )

    /**
     * 장소 앞에 붙는 콜 종류·시각 **괄호 태그** (v1.0.48).
     *
     * 콜마너 상세 화면은 `출발지  즉후)금천구가산동디지털엠파이…` 처럼 장소 앞에 `즉후)`
     * (지금 바로 뜨는 콜)을 붙여 보낸다 (실기기 2026-12-03 01:14). 그대로 두면 같은 곳이
     * `즉후)금천구가산동…` 이라는 다른 글자가 되어 중복 판정도, 짧은 지역명도 어긋난다.
     * 괄호가 붙은 형태만 떼어 낸다 — `즉후` 라는 낱말이 장소 이름 안에 들어간 경우는 건드리지 않는다.
     */
    private val CALL_TAG = Regex("""^\s*(?:즉시후불|즉후|즉시|즉콜|예약|지정|왕복|편도|급구|바로)\s*[)）\]】]\s*""")

    /**
     * 장소 앞에 **대괄호로** 붙는 칸 이름표 (v1.0.56).
     *
     * 대구사랑·대구시민 `오더상세` 는 표 칸마다 이름표를 대괄호로 붙여 보낸다 —
     * `[출발] 신천역4` · `[도착] 서재메가태왕아너스` · `[서버]와룔고등학교정문`.
     * 그대로 두면 같은 곳이 `[출발] 신천역4` 라는 다른 글자가 되어 중복 판정과 짧은 지역명이 어긋난다.
     * `[개인]`·`[업소]` 같은 고객 구분과 `[4106]` 같은 접수번호는 이름표가 아니므로 건드리지 않는다.
     */
    private val PLACE_LABEL_TAG = Regex(
        """^\s*\[\s*(?:출발지?|도착지?|경유지?|서버|픽업지?|승차지?|하차지?|목적지|탑승지|고객위치)\s*\]\s*"""
    )

    /**
     * 장소 뒤에 붙는 **대기 기사 표기** (v1.0.56) — 대구시민 `오더상세` 의 `지묘동/50대기사님`.
     * `50` 은 그 지역에 대기 중인 기사 수라서 장소가 아니다. 떼고 나서 `지묘동` 만 남긴다.
     */
    private val WAITING_DRIVER_TAG = Regex("""\s*/\s*\d+\s*대?\s*기사님\s*$""")

    /**
     * 장소 앞머리의 장식 기호만 뗀다 (v1.0.54) — 규칙은 [PlaceNormalizer] 한 곳과 같게 쓴다.
     * 파서가 자기 규칙을 따로 들고 있으면 장부 카드·서버 집계와 글자가 어긋난다.
     */
    private fun stripLeadSymbols(text: String): String = PlaceNormalizer.stripLeadSymbols(text)

    /**
     * 장소 앞머리의 **기호 · 결제/복장 태그 · `법/` 같은 결제 슬래시 접두어**를 차례로 뗀다 (v1.0.54).
     * `♥법/화성월문리산장어전복한우` → `화성월문리산장어전복한우`, `●카드]정장)분당정자` → `분당정자`.
     */
    private fun stripLeadNoise(text: String): String = PlaceNormalizer.stripLeadNoise(text)

    /**
     * 장소 앞에 붙은 **결제·복장·옵션 괄호 태그**를 떼어 낸다 (v1.0.52).
     *
     * 실기기 2026-12-03 19:58 콜마너 제보 — 운행 기록 카드에 `카드]정장)분당정자 → 알파리…` 가
     * 그대로 남았다. `카드]`(결제 수단)와 `정장)`(복장 지정)은 장소가 아니라 콜의 조건이라,
     * 떼어 내야 같은 곳(`분당정자`)으로 견줄 수 있고 장부 카드도 지명만 보인다.
     * **결제·복장·옵션 낱말 목록에 있는 태그만** 떼고, 콜 종류 배지(`탁송)`)나 지명(`정자동)`)은 건드리지 않는다.
     */
    private fun stripBadgeTags(text: String): String {
        var value = text
        var guard = 0
        while (guard++ < 4) {
            val match = BADGE_TAG.find(value) ?: break
            val tag = match.groupValues[1]
            val rest = value.substring(match.range.last + 1).trim()
            // 태그를 떼고 남는 글자가 장소 꼴(글자 두 자 이상)이어야 한다 — 장소 하나짜리 줄을 지우지 않게
            if (rest.count { it.isLetter() } < 2) break
            if (!isBadgeTagWord(tag)) break
            value = rest
        }
        return value
    }

    /** 줄 앞의 `낱말)` · `낱말]` 조각 — 결제·복장·옵션 태그 후보 */
    private val BADGE_TAG = Regex("""^\s*([가-힣A-Za-z]{1,6})\s*[)）\]】]\s*""")

    /**
     * 결제 수단·복장·옵션으로 쓰이는 낱말 — 괄호가 붙어 있으면 장소가 아니다.
     *
     * **콜 종류 배지(`탁송)`·`대리)`·`예약)`)는 여기 넣지 않는다** — 이미 [CALL_TAG]·[PLACE_BADGES] 가
     * 따로 다루고, 로지 배차 표처럼 `탁송)ⓓ탁/전기/대구ㅈ…` 를 원문 그대로 두는 규칙이 자리잡고 있다.
     */
    private val BADGE_TAG_WORDS = setOf(
        "카드", "현금", "후불", "선불", "계좌", "계좌이체", "포인트", "쿠폰", "상품권",
        "법", "법인", "개인", "현장결제", "카드결제", "현금결제", "확정", "미확정",
        "정장", "반정장", "세미", "세미정장", "평상복", "자유복", "간편", "자유", "복장", "지정복장"
    )

    private fun isBadgeTagWord(tag: String): Boolean = tag in BADGE_TAG_WORDS

    /**
     * 장소 앞에 붙은 콜 종류 배지를 떼어 낸다 (v1.0.45).
     * `탁송 용인시수지구 죽전동 …` → `용인시수지구 죽전동 …`.
     * 배지 뒤에 공백이 있어야 한다 — `탁송료` 같은 낱말을 깨지 않기 위해.
     */
    private fun stripPlaceBadge(text: String): String {
        for (badge in PLACE_BADGES) {
            if (text.startsWith("$badge ")) return text.removePrefix(badge).trim()
        }
        return text
    }

    /**
     * 오더 목록 줄 앞에 붙는 출발 시각 꼬리표 — `20:20출/금곡동 식구` 의 `20:20출/` (v1.0.38).
     * 시간표가 출발지에 섞이면 같은 콜이 팝업 화면에서 온 `금곡동 식구` 와 다른 줄로 갈라져
     * `잡은 콜` 에 같은 콜이 여러 건 쌓인다.
     */
    private val TIME_TAG = Regex("""^\s*\d{1,2}\s*:\s*\d{2}\s*출\s*[/·]?\s*""")

    /** `2.0/대실역` · `3.0/백천` — 장소 앞에 붙는 거리 숫자와 슬래시 (v1.0.57) */
    private val DISTANCE_SLASH_PREFIX = Regex("""^\s*\d{1,3}\.\d{1,2}\s*/\s*""")

    /** `20:20출` 처럼 출발 시각만 적힌 조각 */
    private val TIME_TAG_ONLY = Regex("""^\d{1,2}\s*:\s*\d{2}\s*출$""")

    /**
     * **예약 콜의 날짜·시각 머리** (v1.0.72 — 실기기 2026-12-09 12:56:30 콜마너분할 `최근 읽은 콜 화면`).
     *
     * 원문 출발지 칸: `12/11(금)10:00)11일10시출/신차/보정동381-1 .후퍼옵틱보정스타벅스점`
     * 날짜·요일·시각·`11일10시출`·`신차`(차종)는 이 콜의 예약 조건이지 장소가 아니다.
     * 그대로 두면 40자를 넘어 [isPlaceLike] 가 장소로 보지 않고, 콜이 통째로 빠진다(50,000원 콜 누락).
     */
    private val RESERVE_DATE_TIME = Regex(
        """^\s*\d{1,2}\s*/\s*\d{1,2}\s*(?:[\[(（]\s*[월화수목금토일]\s*[\])）])?\s*\d{1,2}\s*:\s*\d{2}\s*[)\]）]?\s*"""
    )

    /** 날짜·요일만 있는 예약 머리 — `12/11(금)` */
    private val RESERVE_DATE_DAY = Regex(
        """^\s*\d{1,2}\s*/\s*\d{1,2}\s*[\[(（]\s*[월화수목금토일]\s*[\])）]\s*"""
    )

    /** 출발 예약 시각 — `11일10시출` · `10일9시출발` */
    private val RESERVE_DEPART_TIME = Regex(
        """^\s*\d{1,2}\s*일\s*\d{1,2}\s*시\s*(?:출발|출)?\s*[/·,]?\s*"""
    )

    /** 장소 앞에 슬래시로 붙는 **콜 조건 조각** — `신차` · `정장` · `왕복` · `!]` (v1.0.72) */
    private val CALL_CONDITION_PARTS =
        BADGE_TAG_WORDS + PLACE_BADGES + setOf("신차", "수입차", "국산차", "렌트", "자차", "차량", "승용", "밴")

    private fun looksLikeCallConditionPart(part: String): Boolean {
        val compact = part.replace(" ", "")
        if (compact.isEmpty()) return true
        // `!]` 처럼 글자 없는 기호 조각은 장소가 아니다
        if (compact.count { it.isLetter() } < 2) return true
        return compact in CALL_CONDITION_PARTS
    }

    /**
     * 예약 콜 칸의 앞머리(날짜·시각·출발 예약·차종 태그)를 뗀다 (v1.0.72).
     * `12/11(금)10:00)11일10시출/신차/보정동381-1 .후퍼옵틱보정스타벅스점` → `보정동381-1 .후퍼옵틱보정스타벅스점`
     * 앞 조각이 장소가 아닐 때만 떼고, 장소 하나만 남으면 더 건드리지 않는다.
     */
    private fun stripReservePrefix(text: String): String {
        var value = text
        var guard = 0
        while (guard++ < 3) {
            val before = value
            value = RESERVE_DATE_TIME.replace(value, "").trimStart('/', '·', ' ', '!', ']')
            value = RESERVE_DATE_DAY.replace(value, "").trimStart('/', '·', ' ')
            value = RESERVE_DEPART_TIME.replace(value, "").trimStart('/', '·', ' ', '!', ']')
            if (value == before) break
        }
        // 남은 `신차/보정동…` · `!]용인고림로22` 의 조건 조각을 떼어 낸다
        if (value.contains('/')) {
            val parts = value.split('/').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                var start = 0
                while (start < parts.size - 1 && looksLikeCallConditionPart(parts[start])) start++
                value = parts.drop(start).joinToString("/")
            }
        }
        return value
    }

    /** `40ⓚgo후불/분당야탑동490` 처럼 앞 조각이 요금·결제 표시면 떼어 낸다 */
    private fun stripFarePrefix(text: String): String {
        if (!text.contains('/')) return text
        val parts = text.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return text
        var start = 0
        while (start < parts.size - 1 && looksLikeFareTag(parts[start])) start++
        return parts.drop(start).joinToString("/")
    }

    /**
     * 로지 D1~D3 목록 셀의 앞 꼬리표를 뗀다 (v1.0.45).
     *
     * `굿/[예약 3일20:30]후불/12.3목)20:30/분당서현동.만강본` → `분당서현동.만강본`
     * `40Ⓚ⑫즉후/복장/보라동남부cc2/2` → `복장/보라동남부cc2/2`
     * `2.5/분당백현동.백현마을7단지아` → `분당백현동.백현마을7단지아`
     *
     * 배차 표(`즉후/22:20출/30k`)처럼 **요금 칸이 장소 칸에 섞여 들어오는** 다른 화면을 건드리지 않도록,
     * 이 규칙은 로지 목록 행에서만 쓴다.
     */
    private fun stripLogiPrefix(text: String): String {
        if (!text.contains('/')) return text
        val parts = text.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return text
        var start = 0
        while (start < parts.size - 1 && looksLikeLogiTag(parts[start])) start++
        return parts.drop(start).joinToString("/").ifBlank { text }
    }

    /** 로지 목록 셀 앞에 붙는 등급·예약·시각·거리 꼬리표인지 */
    private fun looksLikeLogiTag(part: String): Boolean {
        val compact = clean(part)
        if (compact.isEmpty()) return true
        // v1.1.41 — 경유콜 표시 `경유/` 의 `경유` 조각 (실기기 로지D2 `경유/정자동…)`
        if (compact == "경유" || compact == "경유지") return true
        if (compact.any { it == '[' || it == ']' }) return true
        if (LOGI_GRADE.containsMatchIn(compact)) return true
        if (DATE_DOT_DAY.containsMatchIn(compact)) return true
        if (CLOCK_TIME.containsMatchIn(compact)) return true
        if (BARE_DECIMAL.matches(compact)) return true
        return looksLikeFareTag(compact)
    }

    /** `굿` · `짱` 같은 등급 표시 */
    private val LOGI_GRADE = Regex("""^(?:굿|짱|최고|좋음)$""")

    /** `12.3목` — 날짜 */
    private val DATE_DOT_DAY = Regex("""\d{1,2}\.\d{1,2}\s*[월화수목금토일]""")

    /** `20:30` · `22:20출` — 시각 */
    private val CLOCK_TIME = Regex("""\d{1,2}:\d{2}""")

    /** `2.5` — 거리 */
    private val BARE_DECIMAL = Regex("""^\d{1,3}(?:\.\d{1,2})?$""")

    private fun looksLikeFareTag(part: String): Boolean {
        val compact = clean(part)
        if (compact.isEmpty()) return true
        if (compact in setOf("후불", "선불", "현금", "카드", "착불", "포인트")) return true
        if (TIME_TAG_ONLY.matches(compact)) return true
        if (FARE_PREFIX.containsMatchIn(compact)) return true
        return compact.contains("ⓚ") || compact.contains("Ⓚ") ||
            compact.contains("후불") || compact.contains("선불")
    }

    /** 한 칸이 플랫폼 배지(`추천가 | 제휴 |`)만으로 되어 있는지 — 장소가 아니다 (v1.0.45) */
    private fun isPlatformTag(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed in PLATFORM_TAGS) return true
        val partsx = trimmed.split('|', ',', '/', '·').map { it.trim() }.filter { it.isNotEmpty() }
        if (partsx.isEmpty()) return false
        // `추천가 | 제휴 | 26분` · `추천가 | 34km` — 시간·거리가 덧붙어도 배지 줄이다
        return partsx.all { it in PLATFORM_TAGS || TAG_WITH_NUMBER.matches(it) }
    }

    /** 이 줄이 장소가 아니라 **콜 종류 배지 낱말 하나**인지 — `탁송` (v1.0.45) */
    private fun isPlaceBadgeOnly(text: String): Boolean = text.trim() in PLACE_BADGES

    /**
     * 화면이 **대구세종(`세종연합`) `접수내역확인`**(잡은 콜 상세)인지 — 제목(띄어쓰기 무관)이나
     * 하단 단추(`고객에게전화`·`완료보고`)로 본다 (v1.0.57).
     */
    private fun isSejongDetail(texts: List<String>): Boolean =
        texts.any { compact(it) == SEJONG_DETAIL_TITLE } || hasWord(texts, SEJONG_DETAIL_WORDS)

    /** 띄어쓰기를 뺀 글자 — `접 수 내 역 확 인` 을 `접수내역확인` 과 견줄 때 쓴다 */
    private fun compact(text: String): String = clean(text).replace(" ", "")

    /**
     * **콜마너 상세·목록의 `적요` 메모와 배차 안내 글자 — 장소가 아니다** (v1.0.63).
     *
     * 실기기 제보 2026-12-06 13:06 (콜마너2 기사용 `com.callmanerdriver2sharp2`): 오더 목록(대기 콜) 화면을
     * 읽다 `에스원-3D]/... → k/기사즉시... 10,000원` 이라는 가짜 콜이 `오늘 운행` 에 자동 등록됐다.
     * 콜마너는 콜의 조건을 `적요` 칸에 몰아 적는다 — `[차량]260수5076(차량K8)|[사무실]순화동.에스원빌딩|`,
     * `[업소] [전화먼저] …`, `기사즉시출발` 처럼 **차량·사무실·요청 메모**가 대괄호와 막대로 붙어 온다.
     * 이 글자가 출발지·도착지 칸으로 흘러들면 메모가 지명처럼 저장되므로 한 줄 통째로 장소에서 뺀다.
     * (`[차량]`·`[사무실]` 은 대괄호째로 견준다 — `차량`·`사무실` 이 들어간 지명을 막지 않는다)
     */
    private val REMARK_WORDS = listOf(
        "적요", "기사즉시", "기사 즉시",
        "[차량]", "[사무실]", "[업소]", "[자택]", "[전화먼저]", "[요청]"
    )

    /** 적요·메모 줄인지 — 장소로도 구간으로도 읽지 않는다 (v1.0.63) */
    private fun isRemarkLine(text: String): Boolean = REMARK_WORDS.any { text.contains(it) }

    /**
     * **메모 칸에나 쓰는 기호** — `에스원-3D]/…` · `[사무실]순화동…|` · `(2-1)%%2콜/` (v1.0.63).
     *
     * 콜마너 **오더 목록·적요** 줄은 이런 기호를 섞어 오지만, 실제 출발지·도착지 칸(주소·상호)에는
     * 거의 쓰이지 않는다. 그래서 배차 상세 신호(`고객전화`·`운행 시작`·`운행 상태`·`길안내`)가 전혀 없는
     * **단순 오더 목록 화면**에서만 이 기호가 섞인 칸을 장소에서 뺀다.
     */
    private val REMARK_MARKS = charArrayOf('[', '|', '{', '}', '%')

    /**
     * 칸에 메모 기호가 섞였는지 — `에스원-3D]/기사즉시 출발` (v1.0.63)
     *
     * **닫는 대괄호 하나만 있는 경우는 메모로 보지 않는다** (v1.0.72 — 실기기 2026-12-09 12:56).
     * 콜마너분할의 실제 도착지 주소가 `(양주시)톨포]양주백석읍부흥로992. 마들창호` 처럼
     * 톨게이트 표시 `]` 를 달고 와, 장소는 멀쩡한데 콜이 통째로 빠졌다.
     * 메모는 늘 여는 괄호(`[차량]`·`[사무실]`)나 막대·중괄호·퍼센트를 함께 쓴다.
     */
    private fun hasRemarkMarks(text: String): Boolean = text.any { it in REMARK_MARKS }

    /**
     * **콜마너 화면인지** (v1.0.63) — 화면 글자만으로 알아본다 (파서는 패키지 이름을 받지 않는다).
     *
     * 콜마너 기사용 앱은 화면마다 `잔액 : 163,330원` · `출도` · `지사명` · `상황실` · `적요` · `콜마너`
     * 가운데 하나를 늘 그린다. 이 낱말이 보이면 콜마너 계열로 보고, 배차 상세 신호가 없는
     * 단순 목록 화면에서는 적요·메모 칸을 장소로 읽지 않는다.
     */
    private val CALLMANER_SCREEN_WORDS = listOf(
        "콜마너", "callmaner", "colmaner", "잔액", "출도", "지사명", "상황실", "적요", "기사즉시"
    )

    /** 콜마너 계열 화면인지 — 화면 어느 줄에든 위 낱말이 있으면 그렇다 */
    private fun isCallmanerScreen(lines: List<String>): Boolean =
        lines.any { line -> CALLMANER_SCREEN_WORDS.any { line.contains(it, ignoreCase = true) } }

    /**
     * **실제 배차 상세·운행 중 신호**가 화면에 있는지 (v1.0.63).
     *
     * `고객전화`·`고객위치`·`출도경로`(콜마너 잡은 콜 단추), `운행 시작`·`운행 상태`·`길안내`(상세 단추),
     * `운행시작`·`운행중`·`배차 취소`(실시간 배차 카드) 가운데 하나라도 보이면 배차 상세 화면이다.
     * 이 신호가 없는 콜마너 화면은 **단순 오더 목록**이라 메모 칸을 장소로 쓰지 않는다.
     */
    private fun hasDispatchDetailSignal(lines: List<String>): Boolean =
        hasLiveDispatchSignal(lines) || hasDetailWord(lines) || hasWord(lines, DRIVING_WORDS) ||
            lines.any { clean(it).contains(TRIP_STATUS_LABEL) }

    /**
     * 화면에 보이는 **UI 이름표** — 장소가 아니다.
     * 실기기: 카카오T 대리의 화면 탭 이름 `실제수익` 이 도착지로 잡혀 `정자1동 → 실제수익` 이라는
     * 가짜 콜이 만들어졌다 (v1.0.36).
     */
    private val NOISE_CONTAINS = listOf(
        "실제수익", "총수입", "순수익", "총매출", "오늘매출", "근처기사님수", "근처 기사님수",
        "거부오더", "빠른설정", "화면설정", "화면전환", "전체비우기", "장부등록",
        "떴던콜", "떴던 콜", "잡은콜", "잡은 콜", "포인트잔액", "보유포인트",
        "출금가능", "사용가능", "수수료·보험", "오늘 수입", "이번 달", "정산 내역",
        // v1.0.42 — 카카오T 대리 메뉴 글자가 `→` 로 이어져 가짜 콜이 됐다 (`예약콜 리스트 → 정렬옵션`)
        "예약콜 리스트", "예약콜리스트", "예약 콜 리스트", "예약콜 목록", "예약콜목록",
        "정렬옵션", "정렬 옵션", "정렬기준", "정렬 기준",
        // v1.0.48 — 콜마너 상세 화면의 단추·머리글 (실기기 2026-12-03 01:14)
        //  `배차 취소 → 출도`, `배차 취소 → 용인시수지구풍…` 가짜 콜이 장부까지 들어갔다
        "배차 취소", "배차취소", "함께 가기", "함께가기", "운행 상태", "출도경로",
        // v1.0.48 — 콜마너 고객 서명 단추가 출발지로 잡혔다 (`01:30 서 명 → 용인시수지구풍덕천동 45,000원`)
        "서명", "서 명", "전자서명", "전자 서명", "고객서명", "고객 서명",
        // v1.0.52 — **카카오T `배정 완료`(운행 중) 화면의 안내 문구·단추** (실기기 2026-12-03 20:33)
        //  화면: `배정 완료 | 배정취소 | 메뉴` / `백현동` / `랩오브 파리바게뜨 판교테크원타워` / `∨` /
        //        `경기 용인 기흥구 언남동` / `장미마을삼성래미안2차아파트` / `카드 | 확정 | 30,400 P | 법인` /
        //        `고객과 통화 | 고객과 메시지` / `고객과 만날 장소 길찾기` /
        //        `고객에게 위치정보가 공유됩니다.` / `밀어서 고객에게 도착알림`
        //  카드 아래 단추·안내 문구가 출발지·도착지로 읽혀 장부에
        //  `고객에게 위치정보가 공유됩… 38,000원` 기록이 들어갔다 (출발지·도착지는 `백현동 → 언남동`).
        //  이 글자들은 콜 카드의 칸이 아니라 화면 아래 단추·안내다 — 어떤 모양(줄·화살표·표)으로 와도 장소가 아니다.
        "고객에게 위치정보가 공유됩니다", "위치정보가 공유됩니다", "위치정보가 공유",
        "고객과 만날 장소", "만날 장소 길찾기", "만날장소 길찾기",
        "밀어서 고객에게 도착알림", "고객에게 도착알림", "도착알림 보내기", "도착알림보내기",
        "고객과 통화", "고객과 메시지", "고객과의 대화",
        "출발지로 이동", "지도로 위치보기", "고객 위치 보기",
        // v1.0.66 — 카카오T `배정 완료` 화면 아래 **안내 문구** (실기기 2026-12-08 캡처 `51512`·`51514`)
        //  `출발지에 도착하시면 도착완료 해주세요.` 의 `도착하시면` 이 행정구역 `면` 으로 읽혀
        //  `도착하시면 → 정자동` 이라는 가짜 콜이 같은 후불 110,000원을 한 건 더 만들었다.
        //  문장 어미([isSentenceLike])로도 막지만, 안내 낱말은 어떤 모양(줄·화살표·표)으로 와도 장소가 아니게 한 번 더 막는다.
        "도착하시면", "도착 완료 해주세요", "도착완료 해주세요", "도착완료해주세요",
        "해주세요", "배정취소 가능", "잔여 시간",
        // v1.0.74 — 콜마너 배차 상세의 **거리 칸 이름** (실기기 2026-12-09 21:15)
        //  `경로거리 : 20.6km (예상소요시간 : 22분)` 이 도착지로 읽혀 `청담동 → 경로거리` 가짜 콜이 됐다.
        //  [isDistanceLabelLine] 이 줄 앞머리에서 막고, 여기서는 줄 가운데에 섞여 와도 막는다.
        "경로거리", "경로 거리",
        // v1.1.3 — **야간 메시지 수신 설정·안내 문구** (실기기 제보 2026-12-12 `52594`)
        //  로지의 `PM 09: → AM 08:00 메시지 수신` 안내가 `PM 09:` → `AM 08:00 메시지 수신`
        //  0원 배차 콜로 읽혀 하루 리포트에 `콜 3건` 중 한 건으로 들어갔다.
        //  `메시지 수신`·`수신거부` 같은 설정 글자는 어떤 모양(줄·화살표·표)으로 와도 장소가 아니다.
        "메시지 수신", "메시지수신", "수신거부", "수신 거부", "수신 설정", "수신설정",
        "야간 알림", "야간알림"
    )

    /**
     * 화면 위·아래의 **상태·단추 이름표**만 있는 줄 (v1.0.52).
     *
     * 카카오T `배정 완료` 화면의 첫 줄 `배정 완료 | 배정취소 | 메뉴` 처럼 한 줄이 전부 단추 이름이면 장소가 아니다.
     * 다만 `운행 완료`·`배정 완료` 같은 낱말은 **완료 탭 행에 구간과 함께 한 줄로** 올 수도 있어,
     * 줄 안에서 찾기([NOISE_CONTAINS])로 막지 않는다 — 그러면 그 화면의 진짜 콜을 잃는다.
     * 이름표만으로 이루어진 줄일 때만 거른다.
     */
    private val SCREEN_BUTTON_WORDS = setOf(
        "배정 완료", "배정완료", "배정취소", "배정 취소",
        "운행 시작", "운행시작", "운행 종료", "운행종료", "운행 완료", "운행완료",
        "운행 상태", "메뉴", "확인", "닫기", "전화", "길안내", "새로고침", "더보기", "더 보기"
    )

    /** 한 줄이 단추·상태 이름표만으로 이루어졌는지 */
    private fun isButtonLabelLine(text: String): Boolean {
        val parts = text.split('|', '·', '/', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return false
        return parts.all { it in SCREEN_BUTTON_WORDS }
    }

    /**
     * 금액만 적힌 줄 — `예상요금 45,000원`, `요금 없음`, `최고 요금 180,000원`.
     * 장소로 보면 화살표 없는 카드에서 `도착지` 자리에 요금 줄이 들어온다 (v1.0.36).
     */
    private val MONEY_LEAD = Regex(
        """^(?:내\s*위치|현재\s*위치|예상|기본|콜|총|추가|최고)?\s*(?:요금|금액|현금|카드|총액|합계|팁|비용|결제|후불|선불)(?:\s|:|：|$)"""
    )

    /** 짧은 UI 낱말 — 장소 이름과 겹치면 안 되는 것만 정확히 막는다 */
    private val NOISE_EXACT = setOf(
        "오더", "배차", "완료", "보기", "거부", "수락", "받기", "거절", "확인", "닫기",
        "전화", "길안내", "매출", "수익", "수입", "정산", "설정", "검색", "알림", "공지",
        "홈", "뒤로", "더보기", "더 보기", "새로고침", "전체", "오늘", "어제", "기사님", "기사",
        "손님", "고객", "대기", "운행", "취소", "호출", "메뉴", "로그아웃", "프로필",
        // v1.0.48 — 콜마너 상세 화면의 단추·상태 링크 (실기기 2026-12-03 01:14)
        "출도", "운행시작", "운행 시작", "배차취소", "배차 취소",
        "함께 가기 등록", "함께가기등록", "함께 가기", "함께가기", "운행 상태",
        // v1.0.48 — 콜마너 고객 서명 단추 (실기기 2026-12-03 01:30 `서 명`)
        "서 명", "서명",
        // v1.0.49 — 로지 화면의 `지도` 단추 (실기기 2026-12-03 02:50)
        //  로지 `배차` 탭에서 단추 글자 `지도` 를 출발지로 읽어 `지도 → 금곡동 20,000원` 가짜 콜이
        //  장부에 먼저 들어가고, 1분 뒤 진짜 `풍덕천동 → 금곡동` 이 한 번 더 들어갔다.
        //  `경기도`·`지동`·`지도읍` 처럼 `지도` 가 들어간 지명을 막지 않도록 **글자가 정확히 같을 때만** 거른다.
        "지도", "지도보기", "지도 보기", "지도열기", "지도 열기",
        "지도크게보기", "지도 크게보기", "지도닫기", "지도 닫기",
        // v1.0.66 — 콜마너분할 `떴던 콜` 목록 위 **정렬 칩** (실기기 2026-12-08 캡처 `51508`)
        //  `평택고덕국제6로 → 최신` 처럼 정렬 기준 글자가 도착지 칸에 들어와 가짜 콜이 됐다.
        //  `최신` 한 낱말일 때만 거른다 — `최신동` 같은 지명은 그대로 둔다.
        "최신",
        // v1.0.73 — 로지 D2 화면의 **칸 이름 "시간"·"과금"** (실기기 2026-12-09 18:02)
        //  `시간 → 과금` 이 `떴던 콜` 로 쌓였다 (`로지D2 · 대리` · 금액 `-`).
        //  `시간`·`과금` 은 표 머리·설정 칸 이름이지 장소가 아니다. 지명과 겹치지 않게 **글자가 정확히 같을 때만** 거른다.
        "시간", "과금"
    )

    /**
     * **메뉴·설정 화면의 글자** — 화살표로 이어져도 구간이 아니다 (v1.0.44).
     *
     * `콜 설정 → 자동배차`, `정렬옵션 → 기본순서` 처럼 앱 메뉴가 화살표로 이어지면
     * 장소처럼 보여 가짜 콜이 된다. 요금이 곁에 있으면 장부에까지 들어가므로,
     * 메뉴에만 나오는 낱말은 장소로 읽지 않는다. (같은 낱말이 [NOTICE_WORDS]·[NOISE_CONTAINS] 에
     * 이미 있는 경우도 있어 여기서 한 번 더 막는다.)
     */
    private val MENU_WORDS = listOf(
        "환경설정", "콜 설정", "콜설정", "배차 설정", "배차설정", "알림 설정", "알림설정",
        "자동배차 설정", "자동배차설정", "고객센터", "공지사항", "자주 묻는", "자주묻는",
        "문의하기", "1:1 문의", "1:1문의", "로그아웃", "마이페이지", "내 정보", "내정보",
        "프로필", "더보기", "더 보기", "새로고침", "정렬", "필터", "리스트", "목록",
        "이용안내", "이용 안내",
        // v1.0.45 — 핸들포유 기사용 메뉴 판(`주변오더`·`오더정보`·`모바일상황실`)이 콜로 잡히지 않게
        "주변오더", "주변 오더", "오더정보", "오더 정보", "모바일상황실", "모바일 상황실"
    )

    /** 단추 이름 뒤에 붙는 이동 표시 — `지도 ▶` · `지도 >` (v1.0.49) */
    private val TRAILING_LINK_MARK = Regex("""[\s>▶▸›»→]+$""")

    /**
     * **자동배차 지역 설정 창의 글자 — 장소가 아니다** (v1.0.64 — 실기기 캡처 `51316`, 2026-12-06 21:04·21:05).
     *
     * 로지·로지분할은 `자배 도착지설정` 이라는 **설정 창**을 띄우고 그 안에 자동배차 지역 목록
     * (`강남/서초,하남/광주/성남,`)을 그린다. 이 창의 제목·칸 이름이 장소로 읽혀
     * `강남/서초,하남/광주/성남, → 자배 도착지설정` 이라는 콜(금액 `-`)이 `떴던 콜` 에 두 번 쌓였다.
     * 설정 창의 글자는 어떤 모양으로 와도 출발지·도착지가 아니다 — 공백을 뺀 글자로 견준다
     * (`자배도착지설정` · `도착지 설정`).
     */
    private val AUTO_REGION_SETTING_WORDS = listOf(
        "자배도착지설정", "도착지설정", "자배출발지설정", "출발지설정",
        "자동배차지역", "자동배차설정", "자배지역설정"
    )

    /** 자동배차 지역 설정 창의 줄인지 — 장소로 읽지 않는다 (v1.0.64) */
    private fun isAutoRegionSettingLine(text: String): Boolean {
        val compactText = text.replace(" ", "")
        return AUTO_REGION_SETTING_WORDS.any { compactText.contains(it) }
    }

    /**
     * 화면에 **자동배차 지역 설정 창**이 떠 있는지 (v1.0.64).
     *
     * 이 창이 떠 있으면 화면 글자는 콜 카드가 아니다 — 다만 뒤에 진짜 배차 상세(`고객전화`·`길안내`·
     * `운행 시작`)가 함께 보이는 화면이라면 그 콜을 잃지 않도록 [parseAll] 에서 화면을 버리지 않고,
     * 설정 창의 글자만 [isAutoRegionSettingLine] 으로 장소에서 뺀다.
     */
    private fun isAutoRegionSettingScreen(lines: List<String>): Boolean =
        lines.any { isAutoRegionSettingLine(clean(it)) }

    /**
     * **이름표만 있는 칸 — 장소가 아니다** (v1.0.58 — 실기기 캡처 `51000`, 2026-12-05 02:02).
     *
     * 01:04 `증포동 → 세곡동 (55,000원)` 을 탄 뒤 01:58 `지사명 → 세곡동 (55,000원)` 이 또 잡혔다.
     * 콜마너 배차 상세·운행 종료·정산 화면이 `지사명`(지사 이름 칸) · `기사명` · `업체명` 같은
     * **칸 이름표**를 장소처럼 보고 넘길 때가 있어, 그 글자가 출발지로 들어가 같은 콜이 한 건 더 생겼다.
     * 이름표 하나짜리 칸, 또는 이름표로 시작하는 칸(`지사명)세종지사` · `상호: 홍길동`)은 장소로 읽지 않는다.
     */
    private val LABEL_ONLY_WORDS = setOf(
        "지사명", "지사", "지점명", "업체명", "상호명", "기사명", "고객명",
        "소속명", "담당자명", "차량번호", "운행상태", "배차상태"
    )

    /** 칸 이름표만 있는 글자인지 — `지사명` · `지사명)세종지사` · `상호: 홍길동` (v1.0.58) */
    private fun isLabelCell(text: String): Boolean {
        val value = text.trim().trim('·', '-', ':', '：', ',', ')', '）', ']', '】', '=').trim()
        if (value.isEmpty()) return false
        if (value in LABEL_ONLY_WORDS) return true
        return LABEL_ONLY_WORDS.any { word ->
            value.startsWith("$word)") || value.startsWith("$word]") ||
                value.startsWith("$word:") || value.startsWith("$word：") ||
                value.startsWith("$word ")
        }
    }

    /**
     * **시각 표기만 있는 칸 — 장소가 아니다** (v1.1.3 — 실기기 제보 `52594`).
     *
     * 로지의 야간 메시지 수신 안내 `PM 09: → AM 08:00 메시지 수신` 이 출발지 `PM 09:` ·
     * 도착지 `AM 08:00 메시지 수신` 으로 읽혔다. 시각은 지명이 아니므로 어떤 앱에서 와도 장소로 쓰지 않는다.
     * (`PM마트`·`오전동` 처럼 시각 표기 뒤에 글자가 붙은 지명은 그대로 둔다 — 숫자로 시작해야 걸린다.)
     */
    private val TIME_ONLY_TEXT = Regex(
        """^(?:AM|PM|오전|오후)\s*\d{1,2}(?::\d{1,2}|시)?\s*(?:부터|까지)?$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * **오더 목록 표의 `구분` 칸** — `개인` · `업소` · `(시)` (v1.1.20 — 실기기 캡처 `53155`).
     *
     * 대구시민·대구사랑 오더 표는 출발지 앞에 콜 종류 칸(`개인`·`업소`)과 시외 표시(`(시)`)를 그린다.
     * 이 글자가 장소로 읽히면 `개인 → 평리4동주민센터` 같은 가짜 콜이 생긴다.
     * 지명과 겹치지 않도록 **칸 글자가 정확히 같을 때만** 거른다.
     */
    private val ORDER_ROW_TYPE_WORDS =
        setOf("개인", "업소", "법인", "(시)", "(개)", "(업)", "개인[전]", "업소[전]")

    /** 사람이 읽는 장소처럼 보이는지 — 숫자·금액·상태 낱말·UI 이름표만 있는 줄은 장소가 아니다 */
    private fun isPlaceLike(text: String): Boolean {
        if (text.length < 2 || text.length > 40) return false
        // 오더 목록 표의 구분 칸(`개인`·`업소`·`(시)`)은 장소가 아니다 (v1.1.20)
        if (text in ORDER_ROW_TYPE_WORDS) return false
        // 서술어·안내 문장(`출발지에 도착하시면`, `도착완료 해주세요`)은 장소가 아니다 (v1.0.66)
        if (isSentenceLike(text)) return false
        // 거리·소요시간 이름표(`경로거리 : 9.3km` · `예상소요시간 : 22분`)는 장소가 아니다 (v1.0.74)
        if (isDistanceLabelLine(text)) return false
        // 시각 표기만 있는 칸(`PM 09:` · `AM 08:00` · `오후 8시`)은 장소가 아니다 (v1.1.3)
        if (TIME_ONLY_TEXT.matches(text.trim())) return false
        // `K` 로 줄여 쓴 요금 표기(`50K` · `4.5K` · `현금35K`)도 장소가 아니다 (v1.0.74)
        if (FARE_K_TOKEN.matches(text)) return false
        if (text in ALL_LABELS) return false
        // 이름표만 있는 칸(`지사명`·`기사명`)은 장소가 아니다 (v1.0.58)
        if (isLabelCell(text)) return false
        // 콜 조건·옵션 낱말만 남은 칸(`퀵보드…`·`법인후…`·`정장필…`)은 장소가 아니다 (v1.1.6)
        if (PlaceNormalizer.isCallOptionOnly(text)) return false
        // 자동배차 지역 설정 창의 제목·칸(`자배 도착지설정`·`도착지 설정`)도 장소가 아니다 (v1.0.64)
        if (isAutoRegionSettingLine(text)) return false
        // 추천·제휴 배지는 장소가 아니다 (v1.0.45 — `분당동 → 추천가 | 제휴 |`)
        if (isPlatformTag(text)) return false
        // 상태·단추 이름표만 있는 줄도 장소가 아니다 (v1.0.52 — `배정 완료 | 배정취소 | 메뉴`)
        if (isButtonLabelLine(text)) return false
        // `탁송` 하나만 있는 배지 줄도 장소가 아니다
        if (isPlaceBadgeOnly(text)) return false
        // 금액만 적힌 칸(`20,000 P`)도 장소가 아니다 (v1.0.50)
        if (MONEY_ONLY.matches(text)) return false
        // 앱 프로모션·혜택 배너도 장소가 아니다 (v1.0.50)
        if (isBannerLine(text)) return false
        // 이벤트·프로모션 문구도 장소가 아니다 (v1.0.72 — `3콜 타주실 거죠 → 4콜은 더 좋아요`)
        if (isPromoLine(text)) return false
        // 공지·안내·보험 문구는 장소가 아니다 (v1.0.38)
        if (isNotice(text)) return false
        // `적요` 메모·`[차량]` 같은 콜 조건은 장소가 아니다 (v1.0.63)
        if (isRemarkLine(text)) return false
        // 앱 메뉴·설정 글자도 장소가 아니다 (v1.0.44)
        if (MENU_WORDS.any { text.contains(it) }) return false
        if (text in NOISE_EXACT) return false
        // `지도 ▶`·`지도 >` 처럼 단추 이름 뒤에 이동 표시가 붙어도 단추다 (v1.0.49)
        if (text.replace(TRAILING_LINK_MARK, "").trim() in NOISE_EXACT) return false
        if (NOISE_CONTAINS.any { text.contains(it) }) return false
        if (MONEY_LEAD.containsMatchIn(text)) return false
        if (!text.any { it.isLetter() }) return false
        if (AMOUNT_WON.containsMatchIn(text) && text.replace(Regex("""[\d,\s원]"""), "").length < 2) return false
        if (COMPLETED_WORDS.any { text == it }) return false
        if (ASSIGNED_WORDS.any { text == it }) return false
        // 안내 문구·버튼 글자는 장소가 아니다
        val noise = listOf("수락", "거절", "받기", "콜받기", "확인", "닫기", "취소하기", "전화", "길안내")
        if (text in noise) return false
        return true
    }
}
