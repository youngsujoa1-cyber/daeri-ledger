package com.youngsu.daeriledger.auto

import android.content.Context
import com.youngsu.daeriledger.data.CallExternalKey
import com.youngsu.daeriledger.data.CallSpotPing
import com.youngsu.daeriledger.data.CallStatus
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.data.Payout
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.SeenCall
import com.youngsu.daeriledger.data.SeenCallDistance
import com.youngsu.daeriledger.data.SeenCallStore
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.location.LastKnownGps
import com.youngsu.daeriledger.settings.AppSettings

/**
 * 콜 화면에서 읽은 글자를 **떴던 콜 목록**과 **오늘 운행 기록**으로 잇는 곳.
 *
 * 접근성 서비스는 화면 글자만 넘기고, 판단·저장·알림은 모두 여기서 한곳에 모아 한다.
 * 순서:
 * 1. 설정에서 읽기·기록이 꺼져 있거나 감시 대상이 아닌 앱이면 아무것도 하지 않는다
 *    (감시 대상 판정은 **앱 표시 이름을 먼저 얻은 뒤** 한다 — 이름으로만 잡히는 분할 앱이 탈락하지 않게)
 * 2. 화면을 파싱해 콜 카드가 아니면 넘어간다
 * 3. 같은 콜(프로그램·출발·도착·금액)이 이미 있으면 새 줄을 만들지 않고 상태만 올린다
 *    — 떴던 콜은 60초·30분 창, 이미 잡은 콜은 24시간 창으로 본다 (v1.0.46 · v1.0.47 · v1.0.51)
 * 4. 배차·운행 완료이고 자동 입력이 켜져 있으면 기존 계산 규칙으로 운행 기록을 만든다
 * 5. **잡은 콜**(배차·운행 완료)만 공용 콜밭 집계로 보탠다 — 떴던 콜은 폰 안 목록에만 남긴다 (v1.0.53)
 * 6. 미니 아이콘·알림에 알린다 (듣는 쪽이 없으면 조용히 지나간다)
 *
 * **v1.0.70 — 동기화 락.** 접근성 서비스는 한 화면의 카드 여러 장을 잇달아 넘기고,
 * 운행 카드에서 사용자가 누르는 `장부 등록`([addToRide])도 다른 스레드에서 들어온다.
 * 검색→중복 판정→저장→장부 등록 사이에 두 화면이 겹치면 같은 콜이 두 줄·두 건이 될 수 있어
 * 그 흐름 전체를 [lock] 하나로 묶는다 (저장 후 알림은 짧고, 콜 화면은 초 단위로 바뀌지 않는다).
 */
class CallIntake(
    context: Context,
    /**
     * **잡은 콜**(배차·운행 완료로 확인된 콜) 1건을 공용 콜밭 집계로 보낸다 — 기본은 [CallSpotPing] (v1.0.53).
     * `떴던 콜` 은 폰 안 목록에만 남기고 서버로 보내지 않는다 (사용자: `"잡은 콜만 올려줘"`).
     * 테스트에서 세는 함수로 갈아 끼운다. 예외는 여기서 삼키지 않는다 — 호출하는 쪽([CallSpotPing])이 안전하게 처리한다.
     */
    private val onCaughtCall: (SeenCall, Long) -> Unit = { call, now ->
        CallSpotPing.onCaughtCall(
            context = context.applicationContext,
            settings = AppSettings.get(context.applicationContext),
            fromPlace = call.fromPlace,
            capturedAt = call.capturedAt,
            now = now
        )
    }
) {

    private val appContext: Context = context.applicationContext
    private val settings = AppSettings.get(appContext)
    private val store = SeenCallStore(appContext)
    private val repo = LedgerRepository(appContext)

    /**
     * 콜 저장·장부 등록 흐름을 한 번에 하나만 돌린다 (v1.0.70).
     * 접근성 이벤트와 사용자 누름이 겹쳐 `중복 판정` 과 `저장` 사이에 끼어들면 같은 콜이 두 건이 된다.
     */
    private val lock = Any()

    /**
     * **로지 `상세배차정보`·`상세완료정보` 의 상단·하단을 이어 붙이는 기억** (v1.1.15).
     * 이 화면은 위에 `요금`, 아래에 `출발지`·`도착지` 가 있어 한 화면 읽기로는 반쪽만 온다
     * ([LogiDetailHold]). [lock] 안에서만 건드린다.
     */
    private val logiDetail = LogiDetailHold()

    /** 처리 결과 — 테스트에서 그대로 확인한다 */
    data class Outcome(
        val call: SeenCall,
        /** 이번에 새 줄로 저장됐는지 (같은 콜을 다시 읽은 것이면 false) */
        val storedNew: Boolean,
        /** 자동 입력으로 만든 기록 (없으면 null) */
        val ride: Ride? = null
    )

    /**
     * 접근성 서비스가 화면 하나를 읽을 때마다 부른다.
     * 콜 카드가 아니거나 설정상 무시할 화면이면 `null`.
     *
     * @param appLabel 앱 표시 이름 — 접근성 서비스가 이미 읽어 두었으면 넘겨받는다.
     *   `로지분할`·`콜마너분할`·`TMAP 대리 기사님`처럼 **이름으로만** 대리 앱인 경우가 있어서
     *   감시 대상 판정보다 먼저 이름을 확보해야 한다 (v1.0.34 — 이름 없이 거르던 버그 수정).
     */
    fun handleScreen(
        packageName: String,
        texts: List<String>,
        now: Long = System.currentTimeMillis(),
        appLabel: String? = null
    ): Outcome? = synchronized(lock) {
        if (!settings.callCaptureEnabled) return@synchronized null
        if (!settings.seenCallsEnabled && !settings.autoEntryEnabled) return@synchronized null

        // 이름을 **먼저** 얻은 뒤 감시 대상인지 본다. 순서가 뒤집히면 이름으로만 잡히는 분할 앱이 전부 탈락한다
        val appName = appLabel?.takeIf { it.isNotBlank() } ?: appLabelOf(packageName)
        if (!settings.isWatchedApp(packageName, appName)) return@synchronized null

        // 한 화면에 콜 카드가 여러 개 떠 있으면 카드마다 한 건씩 (v1.0.36 — 로지·콜마너·카카오T 목록)
        // v1.1.15 — 로지 `상세배차정보`·`상세완료정보` 는 이 화면 전용 규칙으로 읽고, 위아래 스크롤로
        //  나뉘어 온 반쪽을 [logiDetail] 로 이어 붙인다 (사용자: `"로지는여기만보면될듯해"`).
        val detailFields = LogiDetailParser.read(texts)
        val parsedCalls: List<ParsedCall> = if (detailFields != null) {
            listOfNotNull(CallScreenParser.logiDetailCall(logiDetail.resolve(packageName, detailFields, now)))
        } else {
            CallScreenParser.parseAll(texts)
        }
        if (parsedCalls.isEmpty()) return@synchronized null

        val programId = CallPrograms.programIdFor(packageName, appName)
            ?: CallPrograms.programIdForScreen(texts)
            ?: FALLBACK_PROGRAM
        val label = CallPrograms.labelFor(packageName, appName)

        // v1.1.19 — **콜이 떴던 순간의 내 위치**. `떴던 콜` 카드에 `내 위치 450m` 처럼 출발지까지
        //  거리를 보여 주는 기준점이다. 화면마다 한 번만 읽는다 — [LastKnownGps] 가 2분 캐시하고,
        //  권한·fix 가 없으면 15초 동안은 다시 묻지 않아 목록을 넘겨도 부담이 없다.
        val fix = LastKnownGps.read(appContext)

        var best: CardResult? = null
        parsedCalls.forEach { parsed ->
            val result = handleOne(parsed, packageName, programId, label, now, fix) ?: return@forEach
            if (best == null || result.priority > best!!.priority) best = result
        }
        best?.outcome
    }

    /** 여러 카드 중 무엇을 이번 화면의 대표로 돌려줄지 — 배차·운행 완료이면서 요금이 있는 카드가 먼저 */
    private data class CardResult(val outcome: Outcome, val priority: Int)

    /** 카드 하나를 떴던 콜 목록·장부로 잇는다 */
    private fun handleOne(
        parsedIn: ParsedCall,
        packageName: String,
        programId: String,
        label: String,
        now: Long,
        /** 이 화면을 읽은 순간의 마지막 알려진 내 위치 — 떴던 콜 거리의 기준점 (v1.1.19) */
        fix: Pair<Double, Double>? = null
    ): CardResult? {
        // **대구시민·대구사랑은 잡은 콜 글자가 있을 때만 배차로 본다** (v1.1.21).
        //  이 두 앱은 `오더` 목록·`당일내역` 목록을 콜 카드처럼 그려서 목록 줄이 `잡은 콜`로 올라가고
        //  장부에 자동 입력됐다 (사용자: `"안잡혔는데잡힌다네 대구프로그램"`,
        //  `"확인누르고가야잡히는거로하면좋을듯"`). 목록 줄의 구간·금액은 그대로 `떴던 콜`로 남긴다.
        val parsed = if (parsedIn.status.isDriven && programId in STRICT_DISPATCH_PROGRAMS &&
            !parsedIn.dispatchMarked
        ) {
            parsedIn.copy(status = CallStatus.DROPPED)
        } else {
            parsedIn
        }
        val duplicate = store.findRecentDuplicate(
            programId = programId,
            fromPlace = parsed.fromPlace,
            toPlace = parsed.toPlace,
            amount = parsed.amount,
            now = now,
            newStatus = parsed.status,
            viaPlace = parsed.viaPlace,
            newRaw = parsed.snippet,
            newViaBadge = parsed.hasViaBadge,
            // v1.1.44 — 고유 번호(발주사 이용개시번호·오더번호·운행번호)가 겹치면 시간 창과 무관하게 같은 콜
            newExternalKey = parsed.externalKey
        )

        // v1.1.1 — 배차·완료 화면을 읽은 순간의 **마지막 알려진 위치**를 장부 좌표로 남긴다.
        //  권한이 없거나 위치가 없으면 null — 그래도 지명 지오코딩으로 리포트는 계속 동작한다.
        //  v1.1.17 — 이 위치가 **출발지인지 도착지인지**는 화면 상태가 정한다: 배차 화면이면 출발지,
        //   운행 완료 화면이면 도착지. 완료 화면의 위치를 출발지에 넣으면 `정자동 → 별내동` 콜의
        //   `정자동` 이 별내동에 찍힌다 (실기기 제보 2026-12-14 동선 지도 ①).
        //  v1.1.19 — 떴던 콜도 `fix` 를 자기 위치로 남긴다 (거리 표시 기준).
        val gps = if (parsed.status.isDriven) fix ?: LastKnownGps.read(appContext) else null

        var call: SeenCall
        val storedNew: Boolean
        /** 이번 화면에서 콜 상태가 실제로 앞으로 갔는지 — 같은 화면을 다시 읽어 알림을 반복하지 않으려고 */
        var statusChanged: Boolean
        /** 이번 화면으로 **이미 장부에 들어간 기록**(경로·결제)을 고쳤는지 — 화면 갱신을 위해 (v1.0.70) */
        var repaired = false
        if (duplicate != null) {
            // 같은 콜이 화면 갱신으로 다시 잡혔다 — 상태만 앞으로 옮긴다
            val nextStatus = duplicate.status.upgrade(parsed.status)
            // v1.1.48 — 같은 오더 번호(발주사 이용개시번호·오더번호·운행번호)가 겹치는 화면이면
            //   사무실이 요금을 고친 같은 콜이다. 그때는 새 금액을 기존 줄에 반영한다 (v1.0.51 '처음 요금 유지'는
            //   번호가 없는 화면으로 금액만 다르게 다시 읽혔을 때만).
            val sameOrder = parsed.externalKey.isNotBlank() &&
                CallExternalKey.overlaps(duplicate.externalKey, parsed.externalKey)
            // v1.1.50 — 오더 번호가 **한쪽에만** 있어도(22:03 줄엔 비어 있고 00:04·01:18 상세에만 있거나,
            //   상단 `발주사 이용개시번호`만 / 하단 `오더번호`만 번갈아 보이는 경우) 서로 다른 주문(같은 종류 번호가
            //   다름)이 아니면 같은 오더의 요금 정정으로 본다. 실기기 2026-12-29 01:18 로지 `정자동 → 운중동`
            //   50,000원 → 57,000원 정정이 새 줄로 잡힌 문제.
            val orderKeyConflict = CallExternalKey.conflicts(duplicate.externalKey, parsed.externalKey)
            val orderFareCorrection = !orderKeyConflict && !sameOrder && parsed.amount > 0 &&
                (duplicate.externalKey.isNotBlank() || parsed.externalKey.isNotBlank()) &&
                (parsed.status == CallStatus.COMPLETED || duplicate.status == CallStatus.COMPLETED)
            // v1.0.51 — 잡은 콜의 요금은 처음 읽힌 값을 지킨다. `0원`(법인콜)이던 줄이면 이번에 읽힌 요금을 채운다.
            // v1.1.48 — 잠시 `0원`(요금 수정 중)으로 온 화면은 기존 요금을 지키고, 같은 오더 번호면 요금 변경을 반영한다.
            // v1.1.50 — 번호가 한쪽에만 있어도 같은 오더로 묶인 완료 화면이면 요금 정정을 반영한다.
            val nextAmount = when {
                parsed.amount <= 0 -> duplicate.amount       // `0원` 은 "요금 미정" 표시 — 기존 요금 유지
                duplicate.amount <= 0 -> parsed.amount       // `0원` 으로 잡혔던 콜의 요금 채우기
                sameOrder -> parsed.amount                   // 같은 오더의 요금 정정(대기 추가 등)은 새 금액으로
                orderFareCorrection -> parsed.amount         // 번호가 한쪽에만 있어도 같은 오더의 요금 정정
                duplicate.status.isDriven -> duplicate.amount
                else -> parsed.amount
            }
            // v1.0.55 — 화면에 결제 표시가 새로 보였으면(`즉후)카/` → 후불) 그 값도 옮긴다
            // v1.0.69 — **결제 칸이 없는 화면**(목록·배차 표)으로 다시 읽었을 때는 먼저 읽은 값을 지우지 않는다
            //  (`후불` 이라고 적힌 배차 상세를 본 뒤 결제 칸이 없는 목록을 다시 읽어도 현금으로 뒤집히지 않게)
            val nextPayment = if (parsed.paymentKnown) parsed.payment else duplicate.payment
            // v1.1.39 — 처음 읽은 줄(요약 카드)에 없던 경유지가 새 화면(`경유지1: 죽전동` 배차 화면)에서 읽히면
            //  기존 줄의 빈 경유지를 채운다. 이미 들어 있는 경유지는 새 화면에 없거나 짧더라도 지우지 않는다.
            //  (중복 규칙이 경유지 빈 옛 줄을 돌려준 경우에도 여기서 `죽전동` 을 잃지 않는다)
            val mergedVia = if (parsed.viaPlace.isNotBlank() && duplicate.viaPlace.isBlank()) {
                parsed.viaPlace
            } else {
                duplicate.viaPlace
            }
            val routeBase = if (mergedVia != duplicate.viaPlace) duplicate.copy(viaPlace = mergedVia) else duplicate
            // v1.1.1 — 배차·운행 완료 시각을 한 번만 남겨 운행 시간을 계산할 근거로 쓴다
            val nextAssignedAt = duplicate.assignedAt.takeIf { it > 0L }
                ?: if (nextStatus.isDriven) now else 0L
            val nextCompletedAt = duplicate.completedAt.takeIf { it > 0L }
                ?: if (nextStatus == CallStatus.COMPLETED) now else 0L
            // 배차 시점 위치는 한 번만, 완료 시점 위치는 완료로 올라올 때 한 번만 채운다
            //  v1.1.17 — **지금 읽은 화면이 배차일 때만** 그 위치가 출발지다. 완료 화면(또는 이미 완료로
            //   올라간 콜)의 위치를 출발지 칸에 채우면 도착지 GPS 가 출발지로 둔갑한다. 배차 때 위치를
            //   못 남긴 콜은 출발지 GPS 를 비워 둔다 — 리포트는 지명으로 찾는다.
            //  v1.1.51 — **GPS 우선**: 배차·완료로 **올라오는 그 순간에만** 한 번 저장하고 잠근다.
            //   이미 배차·완료로 올라간 콜의 화면을 다시 열어도(집·다른 동네에서 완료된 오더창을 다시 본 경우 등)
            //   지금 위치로 채우지 않는다 — 그 순간 위치가 출발지·도착지가 아니기 때문이다.
            //   위치를 못 남긴 콜은 GPS 를 비워 두고 리포트가 주소 매칭(v1.1.51)으로 찾는다.
            val nextFromGps = if (duplicate.fromLat != null && duplicate.fromLng != null) {
                duplicate.fromLat to duplicate.fromLng
            } else if (gps != null && duplicate.status != CallStatus.ASSIGNED && nextStatus == CallStatus.ASSIGNED) {
                gps
            } else null
            val nextToGps = if (duplicate.toLat != null && duplicate.toLng != null) {
                duplicate.toLat to duplicate.toLng
            } else if (gps != null && duplicate.status != CallStatus.COMPLETED && nextStatus == CallStatus.COMPLETED) {
                gps
            } else null
            // v1.1.19 — 예전 줄에 **콜이 떴던 순간의 내 위치**가 비어 있으면 이번 위치로 채운다
            val nextAt = if (duplicate.atLat != null && duplicate.atLng != null) {
                duplicate.atLat to duplicate.atLng
            } else {
                fix
            }
            val changed = nextStatus != duplicate.status || nextAmount != duplicate.amount ||
                nextPayment != duplicate.payment
            if (changed) store.updateStatus(duplicate.id, nextStatus, nextAmount, nextPayment, atMillis = now)
            if (nextFromGps != null && (duplicate.fromLat == null || duplicate.fromLng == null)) {
                store.updateGps(duplicate.id, fromLat = nextFromGps.first, fromLng = nextFromGps.second)
            }
            if (nextToGps != null && (duplicate.toLat == null || duplicate.toLng == null)) {
                store.updateGps(duplicate.id, toLat = nextToGps.first, toLng = nextToGps.second)
            }
            // v1.1.19 — 내 위치를 새로 채웠으면 그 자리에서 출발지까지 거리를 계산해 둔다
            if (nextAt != null && duplicate.atLat == null) {
                store.updateAtLocation(duplicate.id, nextAt.first, nextAt.second)
                SeenCallDistance.schedule(
                    appContext, store, duplicate.copy(atLat = nextAt.first, atLng = nextAt.second)
                )
            }
            // v1.0.68 — 경유콜이 화면마다 다르게 읽혀 구간이 보태졌으면 그 줄의 경로도 바로 고친다
            //  (`석촌동 → 성곡동` 으로 들어온 같은 65,000원 콜이 `석촌동 → 성곡동 → 안산원시동` 으로 정리된다)
            // v1.1.39 — 새 화면에서 읽힌 경유지([mergedVia])까지 반영하고, 장부 기록 보정도 그 사본으로 한다
            val routeRepaired = store.updateRouteIfChanged(
                routeBase.id, routeBase.fromPlace, routeBase.viaPlace, routeBase.toPlace
            )
            if (routeRepaired) repaired = repairEnteredRide(routeBase) || repaired
            // v1.0.69 — 결제 방식이 새로 확인됐으면 **이미 장부에 들어간 기록**도 같이 고친다
            //  (목록·배차 표에서 `현금` 기본값으로 먼저 들어간 콜이 상세 화면에서 `후불`로 확인된 경우)
            if (nextPayment != duplicate.payment) {
                repaired = repairEnteredPayment(routeBase.copy(payment = nextPayment)) || repaired
            }
            // v1.1.48 — 요금이 바뀌었으면(같은 오더의 요금 정정·`0원` 콜의 요금 채우기) **이미 장부에 들어간 기록**의
            //  총매출·수수료·팁·보험료도 새 금액으로 다시 계산한다. 결제 보정 뒤에 돈다(바뀐 결제 수단으로 역산).
            if (nextAmount != duplicate.amount) {
                repaired = repairEnteredAmount(routeBase.copy(amount = nextAmount, payment = nextPayment)) || repaired
            }
            // v1.1.1 — 운행을 마친 콜이면 배차→완료 사이 시간을 계산해 **이미 장부에 들어간 기록**의
            //  운행 시간을 채운다(적어 둔 값이 있으면 그대로 둔다). 계산이 안 되면 아무것도 안 한다
            if (nextStatus == CallStatus.COMPLETED) {
                val minutes = CallDuration.from(nextAssignedAt, nextCompletedAt)
                if (minutes > 0) repaired = fillEnteredDuration(duplicate, minutes) || repaired
            }
            // 상태가 앞으로 갔으면(배차 → 운행 완료) 무시했던 콜도 다시 확인 대상으로 올린다
            val reopened = duplicate.dismissed && nextStatus != duplicate.status
            if (reopened) store.markDismissed(duplicate.id, false)
            // v1.1.44 — 이번 화면에서 고유 번호를 새로 읽었으면 그 줄에 보탠다 —
            //  기존 번호는 지우지 않고, 빈 값이 들어와도 덮어쓰지 않는다
            val nextExternalKey = if (parsed.externalKey.isNotBlank()) {
                store.mergeExternalKey(duplicate.id, parsed.externalKey)
            } else {
                duplicate.externalKey
            }
            call = routeBase.copy(
                status = nextStatus,
                amount = nextAmount,
                payment = nextPayment,
                dismissed = duplicate.dismissed && !reopened,
                programLabel = label.ifBlank { duplicate.programLabel },
                assignedAt = nextAssignedAt,
                completedAt = nextCompletedAt,
                fromLat = nextFromGps?.first,
                fromLng = nextFromGps?.second,
                toLat = nextToGps?.first,
                toLng = nextToGps?.second,
                atLat = nextAt?.first,
                atLng = nextAt?.second,
                externalKey = nextExternalKey
            )
            storedNew = false
            statusChanged = changed
            // v1.1.51 — 배차 때 장부에 들어가 있던 기록에 이번에 잡은(잠근) 출발지·도착지 GPS 를 옮겨 담는다.
            //  이미 기록에 들어 있는 좌표는 덮어쓰지 않는다 (GPS 잠금)
            if (nextFromGps != null || nextToGps != null) {
                repaired = fillEnteredGps(call) || repaired
            }
            // v1.0.53 — 떴던 콜이 화면 갱신으로 **배차·운행 완료**로 올라온 순간에만 집계로 보탠다.
            //  이미 잡은 콜(배차 → 운행 완료)의 상태 변화는 다시 보내지 않는다.
            if (changed && !duplicate.status.isDriven && call.status.isDriven) {
                runCatching { onCaughtCall(call, now) }
            }
        } else {
            // ---- v1.0.46 — `잡은 콜` 줄을 사용자가 지운 뒤 같은 화면을 다시 읽은 경우
            //  자동 등록이 켜져 있으면 그 콜은 이미 장부에 들어가 있다. 목록 줄만 지웠는데 화면을 다시 읽을 때마다
            //  `잡은 콜` 에 또 세우지 않고, 이미 있는 운행 기록만 돌려준다 (장부에 두 번 들어가지도 않는다).
            //  자동 등록이 꺼져 있으면 장부에 아직 없으므로 그대로 새 줄로 세운다 — 사용자가 등록 여부를 정한다.
            if (parsed.status.isDriven && parsed.amount >= 0 && settings.autoEntryEnabled) {
                findEnteredRide(parsed, programId, now)?.let { existing ->
                    val ghost = SeenCall(
                        capturedAt = now,
                        programId = programId,
                        programLabel = label,
                        fromPlace = parsed.fromPlace,
                        viaPlace = parsed.viaPlace,
                        toPlace = parsed.toPlace,
                        amount = parsed.amount,
                        payment = parsed.payment,
                        hasViaBadge = parsed.hasViaBadge,
                        status = parsed.status,
                        packageName = packageName,
                        autoEntered = true,
                        rideId = existing.id,
                        rawSnippet = parsed.snippet,
                        externalKey = parsed.externalKey
                    )
                    return CardResult(Outcome(call = ghost, storedNew = false, ride = existing), priority = 4)
                }
            }
            call = SeenCall(
                capturedAt = now,
                programId = programId,
                programLabel = label,
                fromPlace = parsed.fromPlace,
                viaPlace = parsed.viaPlace,
                toPlace = parsed.toPlace,
                amount = parsed.amount,
                payment = parsed.payment,
                hasViaBadge = parsed.hasViaBadge,
                status = parsed.status,
                packageName = packageName,
                rawSnippet = parsed.snippet,
                // 처음 본 화면이 이미 배차·운행 완료이면 그 시각을 시작점으로만 남긴다
                //  (배차 시각을 모르므로 운행 시간은 0 — 지어내지 않는다)
                assignedAt = if (parsed.status.isDriven) now else 0L,
                completedAt = if (parsed.status == CallStatus.COMPLETED) now else 0L,
                // 배차 화면을 처음 읽은 순간의 위치 = 출발지 GPS, 완료 화면이면 도착지 GPS 만
                //  v1.1.17 — 운행 완료로 **처음** 들어온 콜(배차 화면을 못 본 콜)은 지금 위치가 도착지다.
                //   출발지 칸에 같은 좌표를 넣으면 출발지가 도착지 자리에 찍힌다.
                fromLat = gps?.takeIf { parsed.status == CallStatus.ASSIGNED }?.first,
                fromLng = gps?.takeIf { parsed.status == CallStatus.ASSIGNED }?.second,
                toLat = gps?.takeIf { parsed.status == CallStatus.COMPLETED }?.first,
                toLng = gps?.takeIf { parsed.status == CallStatus.COMPLETED }?.second,
                // v1.1.19 — 콜이 떴던 순간의 내 위치(거리 표시 기준). 화면 상태와 무관하게 그대로 남긴다
                atLat = fix?.first,
                atLng = fix?.second,
                // v1.1.44 — 화면에 콜 고유 번호가 있으면 그대로 들고 있는다 (같은 콜 중복 차단의 열쇠)
                externalKey = parsed.externalKey
            )
            val id = store.insert(call)
            call = call.copy(id = id)
            // v1.1.19 — 출발지까지 거리를 워커에서 계산해 캐시한다 (목록·미니 팝업이 바로 보여 준다)
            SeenCallDistance.schedule(appContext, store, call)
            storedNew = true
            statusChanged = true
            // v1.0.53 — **새로 감지된 잡은 콜만** 공용 콜밭 집계에 보탠다.
            //  떴던 콜은 폰 안 목록에만 남긴다 (v1.0.51 은 떴던 콜을 올렸지만, 뜨는 콜이 너무 많아 서버 한도가 걱정된다는 사용자 요청).
            //  같은 콜을 다시 읽은 경우는 storedNew=false 라 여기 오지 않는다 (한 건당 한 번).
            //  실패해도 콜 기록은 그대로다 — CallSpotPing 이 워커 스레드에서 조용히 처리한다.
            if (call.status.isDriven) {
                runCatching { onCaughtCall(call, now) }
            }
        }

        // ---- 장부 등록은 **사용자가 정한다**
        //  · 기본(확인 후 등록): 배차·운행 완료로 읽혀도 장부에 넣지 않고 `잡은 콜 (대기)` 로 세워 둔다
        //    — 잡았다가 취소하는 콜이 장부에 섞이지 않게, 사용자가 `장부 등록` 을 눌러야 기록이 된다
        //  · 선택(운행 완료 시 자동 등록): 설정에서 켠 경우에만 바로 넣고 알림을 띄운다
        var ride: Ride? = null
        var pendingNow = false
        // v1.1.1 — 법인 후불 `0원` 콜도 **배차(ASSIGNED)** 로 잡은 콜이면 장부에 넣는다 (금액 0 허용).
        //  사용자(2026-12-12): `"법인콜들은 0원으로뜨는게 있는데"` · `"0원도잡혀야해"`
        // v1.1.49 — 그러나 **`0원` 운행 완료(COMPLETED) 화면**은 장부에 자동으로 새 기록을 만들지 않는다.
        //  실기기 제보(2026-12-28 22:43): 탄 지 40분 뒤 로지의 `완료된 오더창`을 열었더니 요금 칸이
        //  `0원`(요금 수정 중)으로 보이며 같은 콜이 `오늘 운행` 에 `0원` 세 번째 건으로 들어갔다.
        //  이미 배차 때 0원으로 들어간 법인 후불 콜은 중복으로 걸려 새 기록을 만들지 않고,
        //  완료 화면에서 처음 보인 `0원` 콜은 `잡은 콜 (대기)` 로만 남겨 두었다가 실제 요금이 오면 그때 자동 등록한다.
        //  (사용자가 `장부 등록` 을 직접 누르는 [addToRide] 길은 0원도 그대로 허용한다)
        val zeroCompletedHold = call.amount <= 0 && call.status == CallStatus.COMPLETED
        if (call.status.isDriven && call.amount >= 0 && !call.autoEntered && !call.dismissed) {
            pendingNow = statusChanged
            if (settings.autoEntryEnabled && !zeroCompletedHold) {
                ride = enterRide(call)
                if (ride != null) {
                    call = call.copy(autoEntered = true, rideId = ride.id)
                    CallNotifier.notifyAutoEntry(appContext, call, ride)
                }
            } else if (!settings.autoEntryEnabled && statusChanged) {
                // 알림의 [장부 등록] / [취소됨·무시] 두 단추로 그 자리에서 정할 수 있게
                CallNotifier.notifyPending(appContext, call)
            }
        }

        if (storedNew && ride == null && !pendingNow && settings.seenCallsEnabled) {
            // 미니 아이콘이 떠 있으면 그쪽 칩이 알려 준다 — 알림을 두 번 띄우지 않는다
            if (!SeenCallBus.hasListeners()) CallNotifier.notifySeenCall(appContext, call)
        }
        if (storedNew || ride != null || pendingNow || repaired) {
            // 경로·결제를 고쳤으면 그 기록을 함께 넘겨 `오늘` 카드·최근 목록도 다시 그리게 한다 (v1.0.70)
            val shown = ride ?: call.rideId.takeIf { it > 0L }?.let { repo.rideById(it) }
            SeenCallBus.publish(call, shown)
        }

        // 대표 카드 고르기 — 잡은 콜(요금 있음) > 잡은 콜 > 새로 저장 > 나머지
        val priority = when {
            call.status.isDriven && call.amount >= 0 -> 4
            call.status.isDriven -> 3
            storedNew -> 2
            else -> 1
        }
        return CardResult(Outcome(call = call, storedNew = storedNew, ride = ride), priority)
    }

    /**
     * 이미 장부에 들어간 같은 콜의 운행 기록 — `잡은 콜` 목록 줄을 지운 뒤 화면을 다시 읽었을 때 쓴다 (v1.0.46).
     *
     * [DUPLICATE_RIDE_WINDOW_MS](24시간) 안에서 프로그램·요금·구간이 같은 기록을 찾는다.
     * 장부에는 v1.0.45 부터 지역명만 짧게 들어가므로, **콜 화면에서 읽은 원문**과 **짧게 줄인 이름**
     * 두 가지로 견준다 — 원문도 [PlaceNormalizer.samePlace] 가 동 단위로 견주므로 글자가 달라도 잡힌다.
     *
     * **v1.0.57** — 그 사이에 다른 콜을 새로 잡았더라도 이미 장부에 들어간 **같은 콜**은 다시 넣지 않는다.
     * v1.0.51 은 다른 콜을 잡으면 차단을 풀었는데, 그 바람에 콜마너·티맵 화면을 번갈아 다시 열 때
     * 이전 콜이 연쇄로 중복 입력됐다 (실기기 2026-12-04 21:51 논현→동천동 · 22:40 고기동→마장면 ·
     * 22:51 논현→동천동 재인식 · 22:52 고기동→마장면 재인식).
     * 이제는 장부 기록에 이미 같은 콜이 있으면 그 기록을 돌려준다 — 다른 콜은 구간·요금이 달라
     * 이 견줌에 걸리지 않는다.
     */
    private fun findEnteredRide(
        parsed: ParsedCall,
        programId: String,
        now: Long
    ): Ride? {
        // v1.0.58 — 같은 동·같은 요금이라도 **상세 주소(건물·지번)가 다르면 새 운행**이다.
        //  `정자동 젤존빌딩 → 수내동` 뒤 `정자동 백궁빌딩 → 수내동` 은 장부에 둘 다 들어가야 한다
        if (store.hasDifferentDetailDriven(programId, parsed.fromPlace, parsed.toPlace, parsed.amount, now)) {
            return null
        }
        val draft = AutoRideBuilder.build(
            terms = termsFor(programId),
            amount = parsed.amount,
            capturedAt = now,
            fromPlace = parsed.fromPlace,
            viaPlace = parsed.viaPlace,
            toPlace = parsed.toPlace,
            cutoffHour = settings.cutoffHour,
            // v1.0.65 — 카카오T 현금은 역산하지 않으므로 결제 수단을 콕 넘겨 장부에 들어간 총매출과 같은 값으로 건준다
            payment = parsed.payment
        )
        fun find(fromPlace: String, toPlace: String): Ride? = repo.findDuplicateRide(
            platformId = draft.platformId,
            gross = draft.gross,
            net = draft.net,
            fromPlace = fromPlace,
            toPlace = toPlace,
            atMs = draft.timeMillis,
            windowMs = DUPLICATE_RIDE_WINDOW_MS
        )
        val found = find(parsed.fromPlace, parsed.toPlace)
            ?: find(PlaceNormalizer.shortArea(parsed.fromPlace), PlaceNormalizer.shortArea(parsed.toPlace))
            ?: return null
        return found
    }

    /**
     * `떴던 콜` 목록에서 한 번 눌러 오늘 운행 기록에 넣는다.
     * 이미 넣은 콜이면 다시 넣지 않고 그 기록을 돌려준다.
     */
    fun addToRide(call: SeenCall, now: Long = System.currentTimeMillis()): Ride? = synchronized(lock) {
        // 화면에 들고 있던 값이 낡았을 수 있으니 저장된 줄을 다시 읽어 두 번 넣지 않는다
        val fresh = if (call.id > 0L) store.byId(call.id) ?: call else call
        if (fresh.autoEntered && fresh.rideId > 0L) return@synchronized repo.rideById(fresh.rideId)
        val ride = enterRide(fresh, now) ?: return@synchronized null
        SeenCallBus.publish(fresh.copy(autoEntered = true, rideId = ride.id), ride)
        ride
    }

    /**
     * `취소됨 · 무시` — 잡았다가 취소한 콜을 장부에서 빼고 대기에서도 내린다.
     * 목록에는 남겨 두어 나중에 `장부 등록` 을 누를 수도 있다.
     */
    fun dismiss(call: SeenCall) {
        synchronized(lock) { if (call.id > 0L) store.markDismissed(call.id, true) }
    }

    /** 계산 조건 — 지금 설정된 그 플랫폼의 수수료율·보험·세금 */
    fun termsFor(programId: String): AutoRideBuilder.Terms = AutoRideBuilder.Terms(
        programId = programId,
        feePercent = settings.effectiveFeePercent(programId),
        tipFeePercent = settings.tipFeePercent,
        insurancePerCall = settings.insuranceFor(ServiceType.DAERI),
        employmentPercent = settings.employmentInsurancePercent,
        netShown = settings.platformNetShown(programId)
    )

    /** 앱 표시 이름 — 설치돼 있지 않거나 이름을 못 읽으면 빈 글자 */
    private fun appLabelOf(packageName: String): String =
        labelCache[packageName] ?: runCatching {
            val info = appContext.packageManager.getApplicationInfo(packageName, 0)
            appContext.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault("").also { label ->
            if (label.isNotEmpty()) labelCache[packageName] = label
        }

    /** 앱마다 이름을 매번 PackageManager 에 묻지 않도록 한 번 읽은 이름을 들고 있는다 */
    private val labelCache = HashMap<String, String>()

    /**
     * 경유콜 병합으로 구간이 보완됐을 때 **이미 장부에 들어간 운행 기록의 경로도 같이 고친다** (v1.0.68).
     *
     * 자동 입력이 켜져 있으면 첫 화면(`석촌동 → 성곡동`)이 골바로 장부에 들어간다. 그 뒤 배차 상세가
     * `석촌동 → 안산원시동` 으로 보여 경유지가 보태지면, 장부 카드에도 `석촌동 → 성곡동 → 안산원시동`
     * 처럼 보여야 한다. **지명만 바꾸고 금액·수수료·시각은 건드리지 않는다** — 계산은 이미 맞다.
     *
     * @return 기록을 실제로 고쳤으면 `true` — 화면(미니 팝업·오늘 카드) 갱신에 쓴다 (v1.0.70)
     */
    private fun repairEnteredRide(call: SeenCall): Boolean {
        if (!call.autoEntered || call.rideId <= 0L) return false
        val ride = repo.rideById(call.rideId) ?: return false
        val fixed = ride.copy(
            fromPlace = PlaceNormalizer.shortArea(call.fromPlace).ifBlank { ride.fromPlace },
            viaPlace = PlaceNormalizer.shortViaList(call.viaPlace).ifBlank { ride.viaPlace },
            toPlace = PlaceNormalizer.shortArea(call.toPlace).ifBlank { ride.toPlace }
        )
        if (fixed.fromPlace == ride.fromPlace && fixed.viaPlace == ride.viaPlace &&
            fixed.toPlace == ride.toPlace
        ) {
            return false
        }
        repo.saveRide(fixed)
        return true
    }

    /**
     * 이미 장부에 들어간 기록의 **결제 방식**을 화면에서 새로 읽은 값으로 고친다 (v1.0.69).
     *
     * 실기기 제보 2026-12-09 01:00 — 콜 목록·배차 표에는 결제 칸이 없어 `현금` 기본값으로 장부에 먼저 들어간
     * `삼평동 → 신천동 35,000원` 콜이, 바로 이어진 배차 상세(`현금 0원` · `예상 후불요금 : 35,000원`)를 읽은
     * 뒤에도 `오늘` 카드에 `현금` 으로 남았다. `떴던 콜` 줄만 고치고 장부 기록은 그대로였기 때문이다.
     *
     * 금액은 **결제 방식에 따라 역산 여부가 갈리는 플랫폼**(카카오T·티맵, v1.1.33)에서만 다시 계산하고, 그 밖(로지·콜마너·핸들·개인콜)은
     * 결제 칸만 바꾼다. 수수료율·건당 보험료·시각·메모는 건드리지 않는다.
     *
     * @return 기록을 실제로 고쳤으면 `true` — 화면(미니 팝업·오늘 카드) 갱신에 쓴다 (v1.0.70)
     */
    private fun repairEnteredPayment(call: SeenCall): Boolean {
        if (!call.autoEntered || call.rideId <= 0L) return false
        val ride = repo.rideById(call.rideId) ?: return false
        if (ride.payment == call.payment) return false
        val netShown = settings.platformNetShown(ride.platformId)
        val wasReverse = Payout.netShownFor(ride.platformId, netShown, ride.payment)
        val nowReverse = Payout.netShownFor(ride.platformId, netShown, call.payment)
        val fixed = if (wasReverse == nowReverse || call.amount <= 0) {
            ride.copy(payment = call.payment)
        } else {
            // 역산이 걸리는 플랫폼은 화면 금액에서 총매출을 다시 낸다 — 저장해 둔 수수료율을 그대로 쓴다
            val rebuilt = AutoRideBuilder.build(
                terms = termsFor(call.programId).copy(feePercent = ride.feePercent),
                amount = call.amount,
                capturedAt = call.capturedAt.takeIf { it > 0L } ?: ride.timeMillis,
                fromPlace = call.fromPlace,
                viaPlace = call.viaPlace,
                toPlace = call.toPlace,
                cutoffHour = settings.cutoffHour,
                payment = call.payment
            )
            ride.copy(payment = call.payment, gross = rebuilt.gross, feeAmount = rebuilt.feeAmount)
        }
        if (fixed == ride) return false
        repo.saveRide(fixed)
        return true
    }

    /**
     * 이미 장부에 들어간 기록의 **요금·수수료·팁·보험료를 새 금액으로 다시 계산한다** (v1.1.48).
     *
     * 실기기 제보(2026-12-28): 로지에서 잡은 `30,000원` 콜을 사무실이 요금을 고쳐 다시 보여 줬다.
     * `떴던 콜` 줄의 금액만 고치고 장부 기록은 그대로면 `오늘` 카드가 옛 금액·옛 실수익을 계속 쓴다.
     * 같은 오더 번호의 요금 정정이나 `0원` 으로 잡힌 콜의 요금 채우기 때 [AutoRideBuilder.build] 로
     * 다시 계산해 **금액에서 나오는 값만** 바꾼다:
     * - 바꿔 준다: `gross`(총매출) · `feeAmount`(수수료) · `tip` · `insuranceAmount`(건당 보험료)
     * - 지킨다: 저장해 둔 수수료율(`ride.feePercent`) · 결제 수단 · 운행 시각·영업일 · 운행 시간 · 경로 ·
     *   GPS · 메모 · spot · 정산 여부(`settled`)
     *
     * 바뀔 것이 없으면 저장하지 않고 `false` — 화면(미니 팝업·오늘 카드) 갱신에 쓴다.
     */
    private fun repairEnteredAmount(call: SeenCall): Boolean {
        if (!call.autoEntered || call.rideId <= 0L) return false
        val ride = repo.rideById(call.rideId) ?: return false
        // 로지·콜마너처럼 화면 금액이 총매출인 플랫폼은 gross = amount, 수수료 = amount×수수료율.
        //  카카오T·티맵 후불은 저장된 결제 수단 그대로 역산한다.
        val rebuilt = AutoRideBuilder.build(
            terms = termsFor(call.programId).copy(feePercent = ride.feePercent),
            amount = call.amount,
            capturedAt = ride.timeMillis,
            fromPlace = ride.fromPlace,
            viaPlace = ride.viaPlace,
            toPlace = ride.toPlace,
            cutoffHour = settings.cutoffHour,
            memo = ride.memo,
            payment = ride.payment,
            durationMinutes = ride.durationMinutes,
            fromLat = ride.fromLat,
            fromLng = ride.fromLng,
            toLat = ride.toLat,
            toLng = ride.toLng
        )
        val fixed = ride.copy(
            gross = rebuilt.gross,
            feeAmount = rebuilt.feeAmount,
            tip = rebuilt.tip,
            insuranceAmount = rebuilt.insuranceAmount
        )
        if (fixed == ride) return false
        repo.saveRide(fixed)
        return true
    }

    /**
     * 이미 장부에 들어간 기록의 **운행 시간(분)** 을 자동 계산값으로 채운다 (v1.1.1).
     * 적어 둔 값이 있으면 덮어쓰지 않고, 바뀐 것이 없으면 `false`.
     */
    private fun fillEnteredDuration(call: SeenCall, minutes: Int): Boolean {
        if (!call.autoEntered || call.rideId <= 0L) return false
        val ride = repo.rideById(call.rideId) ?: return false
        val filled = CallDuration.fill(ride.durationMinutes, minutes)
        if (filled == ride.durationMinutes) return false
        repo.saveRide(ride.copy(durationMinutes = filled))
        return true
    }

    /**
     * 이미 장부에 들어간 기록의 **출발지·도착지 GPS** 를 채운다 (v1.1.51 — GPS 우선).
     *
     * 배차 순간(`ASSIGNED`)에 자동 등록된 기록은 출발지 GPS 만 들고 있다 — 운행 완료로 올라와 도착지 GPS 를
     * 처음 잡은 순간 그 좌표를 기록에 옮겨 담는다. 이미 들어 있는 좌표는 덮어쓰지 않는다 (GPS 잠금).
     */
    private fun fillEnteredGps(call: SeenCall): Boolean {
        if (!call.autoEntered || call.rideId <= 0L) return false
        val ride = repo.rideById(call.rideId) ?: return false
        val fixed = ride.copy(
            fromLat = ride.fromLat ?: call.fromLat,
            fromLng = ride.fromLng ?: call.fromLng,
            toLat = ride.toLat ?: call.toLat,
            toLng = ride.toLng ?: call.toLng
        )
        if (fixed == ride) return false
        repo.saveRide(fixed)
        return true
    }

    private fun enterRide(call: SeenCall, now: Long = System.currentTimeMillis()): Ride? {
        // v1.1.1 — 요금 0(법인 후불)도 그대로 넣는다. 음수만 막는다
        if (call.amount < 0) return null
        // 판단 기준 시각은 **이 콜이 잡힌 시각**이다 — 화면을 읽은 지 한참 뒤에 눌러도 같은 결과가 나오게
        val at = call.capturedAt.takeIf { it > 0L } ?: now
        val terms = termsFor(call.programId)
        // v1.1.1 — 배차 시각과 완료 시각을 둘 다 알 때만 운행 시간을 채운다 (모르면 0)
        val minutes = CallDuration.from(call.assignedAt, call.completedAt)
        val draft = AutoRideBuilder.build(
            terms = terms,
            amount = call.amount,
            capturedAt = at,
            fromPlace = call.fromPlace,
            viaPlace = call.viaPlace,
            toPlace = call.toPlace,
            cutoffHour = settings.cutoffHour,
            payment = call.payment,
            durationMinutes = minutes,
            fromLat = call.fromLat,
            fromLng = call.fromLng,
            toLat = call.toLat,
            toLng = call.toLng
        )
        // ---- 같은 콜이 이미 장부에 들어갔으면 새로 넣지 않는다 (v1.0.40)
        //  · 콜 앱 화면에 따라 같은 콜의 주소가 `신현동` / `경기 광주시 신현동 504-13` 처럼 다르게 읽혀
        //    `떴던 콜` 에 두 줄이 생길 수 있다. 두 줄을 모두 눌러도 기록은 한 건이어야 한다 (실기기 01:13 제보).
        // 장부에는 짧은 지역명이 들어가지만, 같은 콜인지는 **콜 화면에서 읽은 원문**으로도 한 번 더 견준다
        // — `경기 용인시 처인구 ...`(말줄임)와 `경기 용인시 처인구 역북동 123` 은 짧게 줄이면
        //   서로 다른 글자가 되어(`경기 용인시 처인구` ↔ `역북동`) 견줄 수 없다 (v1.0.45)
        // v1.0.58 — 다만 같은 동·같은 요금이어도 **상세 주소(건물·지번)가 다른** 잡은 콜이 있으면
        //  (`정자동 젤존빌딩` ↔ `정자동 백궁빌딩`) 다른 운행이다 — 장부 중복 검사를 건너뛰고 따로 넣는다.
        //  장부에는 동 이름만 들어가서 그 검사만으로는 두 번째 운행이 사라진다.
        val distinctDetail = store.hasDifferentDetailDriven(
            programId = call.programId,
            fromPlace = call.fromPlace,
            toPlace = call.toPlace,
            amount = call.amount,
            now = at
        )
        // v1.1.14 — 같은 순간(2분)에 같은 요금·같은 도착지로 들어온 운행이면 같은 콜이다.
        //  출발지 칸이 엉뚱한 낱말(`연기`)로 읽혀 위 두 검사를 모두 빗나가도 장부에는 한 건만 남긴다
        val existing = if (distinctDetail) null else (repo.findDuplicateRide(
            platformId = draft.platformId,
            gross = draft.gross,
            net = draft.net,
            fromPlace = call.fromPlace,
            toPlace = call.toPlace,
            atMs = draft.timeMillis,
            windowMs = DUPLICATE_RIDE_WINDOW_MS
        ) ?: repo.findDuplicateRide(
            platformId = draft.platformId,
            gross = draft.gross,
            net = draft.net,
            fromPlace = draft.fromPlace,
            toPlace = draft.toPlace,
            atMs = draft.timeMillis,
            windowMs = DUPLICATE_RIDE_WINDOW_MS
        ) ?: repo.findMomentDuplicateRide(
            platformId = draft.platformId,
            gross = draft.gross,
            net = draft.net,
            toPlace = draft.toPlace,
            atMs = draft.timeMillis,
            windowMs = SAME_MOMENT_WINDOW_MS
        ))
        if (existing != null) {
            settings.lastPlatformId = call.programId
            settings.lastServiceType = ServiceType.DAERI.id
            if (call.id > 0L) store.markAutoEntered(call.id, existing.id)
            // 이미 들어가 있던 기록에도 운행 시간이 비어 있으면 채운다 (이미 적었으면 그대로)
            val filled = CallDuration.fill(existing.durationMinutes, minutes)
            if (filled != existing.durationMinutes) {
                val updated = existing.copy(durationMinutes = filled)
                repo.saveRide(updated)
                return updated
            }
            return existing
        }
        val saved = repo.insertRideReturning(draft)
        if (saved.id <= 0L) return null
        settings.lastPlatformId = call.programId
        settings.lastServiceType = ServiceType.DAERI.id
        if (call.id > 0L) store.markAutoEntered(call.id, saved.id)
        return saved
    }

    companion object {
        /**
         * 이름을 모르는 콜 앱에서 잡힌 콜의 기본 프로그램.
         * 로지처럼 `총매출 20% 차감` 기준으로 넣고, 설정 → 플랫폼 수수료에서 바로잡을 수 있다.
         */
        const val FALLBACK_PROGRAM = "roji"

        /**
         * 같은 콜을 두 번 장부에 넣지 않기 위해 견주는 시간 폭 (24시간, v1.0.51).
         *
         * 실기기 제보(21:24→21:34, 22:42→23:00): 10분 이상 운행 중에 화면이 다시 읽히면
         * 10분 창을 벗어나 장부에 두세 번 들어갔다. v1.0.47 에서 60분으로 늘렸고,
         * v1.0.51 에서 **24시간**으로 넓혔다 — 하루 안에 배차 화면이 다시 읽혀도 같은 콜은 한 건이다.
         * **v1.0.57** 부터는 그 사이에 다른 콜을 새로 잡았더라도 같은 콜이면 새 기록도 새 줄도 만들지 않는다.
         */
        const val DUPLICATE_RIDE_WINDOW_MS = 24 * 60 * 60_000L

        /**
         * **같은 순간에 같은 요금·같은 도착지로 들어온 운행**을 한 건으로 보는 창 (2분, v1.1.14).
         * [SeenCallStore.SAME_MOMENT_WINDOW_MS] 와 같은 뜻이다 — 콜 목록을 거치지 않고
         * 장부에 바로 들어오는 길에서도 같은 콜이 두 번 적히지 않게 한 번 더 본다.
         */
        const val SAME_MOMENT_WINDOW_MS = 2 * 60_000L

        /**
         * **잡은 콜 글자가 있어야만 배차로 인정하는 프로그램** (v1.1.21) — 대구시민·대구사랑.
         *
         * 이 앱들의 `오더` 목록과 `당일내역` 목록은 콜 카드처럼 그려져 목록 줄이 `잡은 콜`로 올라갔다.
         * 사용자는 `확인`을 누르고 실제로 배차된 화면(`취소요청`+`완 료[초]`/`대 기`, `운행중`, `배차완료`)에서만
         * 잡은 것으로 보기를 두 번 요구했다 (2026-12-15 — `"확인누르고가야잡히는거로하면좋을듯"`).
         */
        val STRICT_DISPATCH_PROGRAMS = setOf("daegucitizen", "daegusarang")

        /** 목록에서 쓸 상태 이름 */
        fun statusLabel(status: CallStatus): String = status.label
    }
}
