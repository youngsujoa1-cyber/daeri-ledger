package com.youngsu.daeriledger.ui.settings

import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.youngsu.daeriledger.BuildConfig
import com.youngsu.daeriledger.ads.AdConfig
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.auto.AutoPermissions
import com.youngsu.daeriledger.auto.CallScreenLog
import com.youngsu.daeriledger.data.LedgerSyncManager
import com.youngsu.daeriledger.data.LedgerSyncStore
import com.youngsu.daeriledger.data.Payout
import com.youngsu.daeriledger.data.PlatformDef
import com.youngsu.daeriledger.data.Platforms
import com.youngsu.daeriledger.data.ReferralManager
import com.youngsu.daeriledger.data.SeenCallStore
import com.youngsu.daeriledger.databinding.ItemPermissionCardBinding
import com.youngsu.daeriledger.databinding.ItemSettingRowBinding
import com.youngsu.daeriledger.databinding.ScreenSettingsBinding
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.MainActivity
import com.youngsu.daeriledger.ui.Screen
import com.youngsu.daeriledger.ui.StickerToggle
import com.youngsu.daeriledger.ui.referral.ReferralActivity
import com.youngsu.daeriledger.overlay.FloatingIconService
import com.youngsu.daeriledger.util.BizTime
import com.youngsu.daeriledger.util.Dialogs
import com.youngsu.daeriledger.util.Money
import com.youngsu.daeriledger.util.color
import com.youngsu.daeriledger.util.dp
import com.youngsu.daeriledger.util.setChips
import com.youngsu.daeriledger.util.toast
import java.util.Locale
import kotlin.math.roundToInt

/** 설정 — 수수료율, 보험 & 세금, 영업일 기준, 목표, 테마, 백업 */
class SettingsScreen(private val activity: MainActivity) : Screen {

    private val binding = ScreenSettingsBinding.inflate(activity.layoutInflater)
    override val view: View get() = binding.root

    private val settings: AppSettings get() = activity.settings

    /** 설정 맨 아래 버전을 연속으로 누른 횟수 — 5번이면 운영자 모드 잠금 해제(v1.0.23) */
    private var versionTaps = 0
    private var lastVersionTapAt = 0L

    /** `세부 설정` 을 펼쳤는지 — 자동 콜카드·어플 스티커의 자주 안 쓰는 항목을 접어 둔다 (v1.0.34) */
    private var advancedOpen = false

    companion object {
        /** 알림 권한 요청 코드 — 화면이 다시 보일 때 refresh 로 상태를 갱신한다 */
        const val REQUEST_NOTIFICATIONS = 4101
    }

    override fun refresh() {
        val column = binding.settingsColumn
        column.removeAllViews()

        // ---------------------------------------------------------- 영업일
        section("영업일 · 목표")
        row(
            icon = R.drawable.ic_clock,
            title = "영업일 기준시각",
            subtitle = "새벽 콜도 같은 영업일 장부로 묶습니다",
            value = BizTime.cutOffLabel(settings.cutoffHour)
        ) { showCutoffDialog() }

        row(
            icon = R.drawable.ic_flag,
            title = "일일 목표 총수입",
            subtitle = "오늘 탭의 목표 바(총수입 기준)에 반영돼요",
            value = Money.won(settings.dailyGoal)
        ) {
            Dialogs.amount(
                activity,
                title = "일일 목표 총수입",
                suffix = "원",
                initial = settings.dailyGoal.toString(),
                presets = listOf(
                    "100000" to "10만", "150000" to "15만", "200000" to "20만", "250000" to "25만", "300000" to "30만"
                )
            ) { value ->
                val amount = Money.parseAmount(value)
                if (amount <= 0) {
                    activity.toast("금액을 입력해 주세요")
                } else {
                    settings.dailyGoal = amount
                    activity.refreshAll()
                    refresh()
                }
            }
        }

        // ------------------------------------------------------ 플랫폼 수수료
        section("플랫폼 수수료")
        note(
            "카카오T·티맵·핸들은 앱에 이미 수수료가 빠진 금액이 보여서 받은 금액을 넣고 총매출은 수수료율로 역산해요. " +
                "로지·콜마너·아이콘과 새로 넣은 대구사랑·대구시민·대구세종·트리콜·수퍼드라이버·오픈마일·별대리는 총매출에서 20%를 뺍니다. " +
                "실제 정산 기준에 맞게 고치면 순수익이 정확해져요."
        )
        // 사용할 프로그램 선택 (v1.0.32) — 체크한 프로그램만 아래 수수료 목록과 운행 기록 칩에 보인다
        val enabledList = Platforms.visible(settings.enabledPlatformIds)
        row(
            icon = R.drawable.ic_check,
            title = "사용할 프로그램 선택",
            subtitle = "체크한 프로그램만 여기와 운행 기록 칩에 떠요 · ${Platforms.ALL.size}개 중 ${enabledList.size}개 사용 중",
            value = "${enabledList.size}개"
        ) { showPlatformPicker() }
        enabledList.forEach { platform -> platformRow(platform) }
        note(
            "체크를 끄면 설정 목록과 운행 기록 칩에서만 빠지고, 그 프로그램으로 적은 과거 운행 기록·통계·달력 집계는 그대로 남아요. " +
                "수정 화면에서 그런 기록을 열면 그 프로그램도 같이 보여요."
        )
        // 개인콜 바로 아래 — 팁·경유비는 플랫폼이 아니라 따로 %를 잡는다
        row(
            icon = R.drawable.ic_receipt,
            title = "팁 · 경유비",
            subtitle = "받은 팁을 이 %로 역산 · 모든 플랫폼 공통",
            value = String.format(Locale.KOREA, "%.0f%%", settings.tipFeePercent)
        ) { showTipFeeDialog() }
        note(
            "팁·경유비는 플랫폼과 상관없이 받은 금액을 이 %로 역산해 총액을 잡아요. " +
                "예) 로지 요금 45,000 + 받은 팁 10,000 (20%) → 총액 57,500 · 수수료 11,500 · 순수익 46,000. " +
                "0%로 두면 팁에 수수료를 떼지 않고, 손님이 현금으로 준 팁은 0%가 맞아요."
        )

        // ------------------------------------------------------- 보험 & 세금
        section("보험 & 세금")
        note(
            "카카오T·티맵은 건당 보험료가 빠지지 않아요. 두 플랫폼은 아래 고용·산재·세금(3.3%)만 빠지고, " +
                "개인콜은 건당 보험료도 3.3% 세금도 붙지 않고, 그 외 플랫폼은 건당 보험료 + 3.3% 세금이 함께 빠집니다. " +
                "입력 화면의 `보험&세금` 줄에서 건당 0원 + 3.3% 1,485원처럼 내역을 나누어 보여 줘요."
        )
        row(
            icon = R.drawable.ic_receipt,
            title = "대리 건당 보험료",
            subtitle = "대리 콜 한 건마다 빠지는 금액 · 카카오T·티맵·개인콜 제외",
            value = Money.won(settings.insuranceDaeri)
        ) {
            Dialogs.amount(
                activity, "대리 건당 보험료", "원", settings.insuranceDaeri.toString(),
                presets = listOf("0" to "0원", "1000" to "1,000", "1500" to "1,500", "2000" to "2,000", "3000" to "3,000")
            ) { value ->
                settings.insuranceDaeri = Money.parseAmount(value)
                activity.refreshAll(); refresh()
            }
        }
        row(
            icon = R.drawable.ic_receipt,
            title = "탁송 건당 보험료",
            subtitle = "탁송 콜 한 건마다 빠지는 금액 · 카카오T·티맵·개인콜 제외",
            value = Money.won(settings.insuranceTaksong)
        ) {
            Dialogs.amount(
                activity, "탁송 건당 보험료", "원", settings.insuranceTaksong.toString(),
                presets = listOf("0" to "0원", "2000" to "2,000", "2500" to "2,500", "3000" to "3,000", "5000" to "5,000")
            ) { value ->
                settings.insuranceTaksong = Money.parseAmount(value)
                activity.refreshAll(); refresh()
            }
        }
        row(
            icon = R.drawable.ic_receipt,
            title = "고용·산재·세금 (3.3%)",
            subtitle = "매출 기준으로 계산합니다 (선택)",
            value = String.format(Locale.KOREA, "%.1f%%", settings.employmentInsurancePercent)
        ) {
            Dialogs.amount(
                activity, "고용·산재·세금 (3.3%)", "%",
                String.format(Locale.KOREA, "%.1f", settings.employmentInsurancePercent),
                hint = "예: 3.3 (매출의 3.3%)",
                presets = listOf("0" to "0%", "0.5" to "0.5%", "1" to "1%", "3.3" to "3.3%"),
                allowDecimal = true
            ) { value ->
                val percent = value.replace(",", ".").toDoubleOrNull()
                if (percent == null || percent < 0) activity.toast("숫자를 입력해 주세요")
                else {
                    settings.employmentInsurancePercent = percent
                    activity.refreshAll(); refresh()
                }
            }
        }

        // -------------------------------------------------------------- 화면
        section("화면")
        row(
            icon = R.drawable.ic_settings,
            title = "테마",
            subtitle = "야간 운행 기본은 다크 모드",
            value = when (settings.themeMode) {
                AppSettings.THEME_LIGHT -> "라이트"
                AppSettings.THEME_SYSTEM -> "시스템"
                else -> "다크"
            }
        ) { showThemeDialog() }

        // ---------------------------------------------------- 자동 콜카드 (Pro)
        section("자동 콜카드")
        val accessibilityOn = AutoPermissions.isAccessibilityOn(activity)
        // 한눈에 — 지금 콜 앱 화면을 읽고 있는지, 아니면 무엇을 켜야 하는지만
        statusCard(
            title = "접근성 서비스",
            subtitle = if (accessibilityOn) "콜 앱 화면을 읽고 있어요 · 읽기만 하고 누르지 않아요"
            else "콜 앱 화면을 읽으려면 켜야 해요",
            granted = accessibilityOn
        )
        // 접근성 권한 안내를 다시 보고 싶을 때 — 첫 실행 안내 화면과 같은 내용 (v1.1.0)
        primaryButton(text = "접근성 설정 방법 보기", filled = false) {
            activity.startActivity(
                com.youngsu.daeriledger.ui.guide.AccessibilityGuideActivity.intent(activity)
            )
        }
        val seenCount = SeenCallStore(activity).count()
        primaryButton(
            text = if (seenCount > 0) "떴던 콜 목록 보기 · ${seenCount}건" else "떴던 콜 목록 보기",
            filled = false
        ) { activity.openSeenCalls() }
        switchRow(
            icon = R.drawable.ic_add,
            title = "배차되면 자동 입력",
            subtitle = "기본 꺼짐 · 켜면 배차 순간 바로 장부에 넣어요",
            checked = settings.autoEntryEnabled
        ) { on ->
            settings.autoEntryEnabled = on
            if (on && !settings.seenCallsEnabled) {
                activity.toast("자동 입력은 `떴던 콜 기록` 을 켜야 함께 동작해요")
            }
            activity.refreshAll()
        }
        // v1.0.44 — 콜 감지 앱 고르기를 없앴다. 대리 앱은 이름·패키지로 알아서 찾는다.
        note(
            "배차 알림이 오지 않으면 `세부 설정 → 알림` 권한을 확인하세요. 자동 입력은 새로 잡힌 콜에만 한 번 들어가고, " +
                "목록에서 `장부 등록` 을 눌러 언제든 직접 넣을 수도 있어요. " +
                "카카오T 대리·티맵 대리·로지·콜마너·아이콘, 그리고 대구사랑·대구시민·트리콜 같은 지역 대리 앱도 따로 고르지 않아도 알아서 읽어요."
        )

        // ------------------------------------------- 어플 스티커 · 미니 플로팅 아이콘 (Pro)
        // 사용자: "어플스티커도 너무 어려워" — 카드 한 장 + 큰 단추 세 개로만 남긴다
        section("어플 스티커")
        val overlayOn = AutoPermissions.canDrawOverlays(activity)
        val stickerOn = StickerToggle.isOn(activity, settings)
        // 스티커로 띄울 앱 수 — 아래 단추들이 같은 값을 쓴다 (설치 앱을 두 번 훑지 않게)
        val stickerCount = countStickerApps()
        statusCard(
            title = "어플 스티커",
            subtitle = if (!overlayOn) "`다른 앱 위에 표시` 를 허용해야 콜 앱 위에 떠요"
            else if (stickerOn) "콜 앱 화면 위에 떠 있어요 · 탭하면 그 앱으로 넘어가요"
            else "꺼져 있어요 · 아래 단추를 누르면 콜 앱 위에 떠요",
            granted = stickerOn
        )
        primaryButton(text = "스티커 앱 고르기 · ${stickerCount}개", filled = false) {
            activity.startActivity(WatchAppsActivity.stickerIntent(activity))
        }
        note(
            "여기서 고른 앱만 화면 위에 작게 떠요. 내비·음악·카톡처럼 콜 감지와 상관없는 앱도 넣을 수 있고, " +
                "콜 감지 앱 목록은 그대로 남아요."
        )
        // 크기·투명도 — 접힌 `세부 설정` 이 아니라 여기서 바로 (사용자: "그리고 크기도조절해야하고")
        primaryButton(
            text = "크기 · 투명도  ·  ${settings.floatIconSizeDp}dp ${(settings.floatIconAlpha * 100).roundToInt()}%",
            filled = false
        ) {
            StickerStyleDialog(
                activity = activity,
                settings = settings,
                onChanged = { FloatingIconService.resize(activity) }
            ).show { refresh() }
        }
        primaryButton(
            text = if (settings.floatIconLocked) "위치 고정 ON" else "위치 고정 OFF",
            filled = false
        ) {
            settings.floatIconLocked = !settings.floatIconLocked
            if (settings.floatIconEnabled) FloatingIconService.refresh(activity)
            activity.toast(
                if (settings.floatIconLocked) "위치 고정 — 끌어도 자리가 움직이지 않아요"
                else "위치 고정을 풀었어요"
            )
            refresh()
        }
        // v1.0.37 — 스티커들이 뒤죽박죽 몰렸을 때 한 번에 오른쪽 1열로 다시 세우는 단추
        primaryButton(text = "스티커 줄 맞추기", filled = false) {
            settings.clearFloatStickerPositions()
            val live = settings.floatIconEnabled && FloatingIconService.running
            if (live) FloatingIconService.refresh(activity)
            activity.toast(
                if (live) "스티커를 오른쪽에 한 줄로 다시 세웠어요"
                else "스티커 자리를 처음 상태로 돌렸어요 · 켜면 오른쪽에 한 줄로 서요"
            )
            refresh()
        }
        primaryButton(text = if (stickerOn) "어플 스티커 끄기" else "어플 스티커 시작") {
            // 홈(`오늘`) 화면의 스티커 칩과 **같은 규칙**을 쓴다 (v1.0.45)
            // v1.1.25 — `퇴근 (정지)` 인데 스티커를 직접 켜면 정지도 함께 풀어 어색하지 않게
            val wasPaused = settings.workPaused
            val nowOn = StickerToggle.toggle(activity, settings, stickerCount)
            if (nowOn && wasPaused) {
                settings.workPaused = false
                settings.stickerWasOnBeforePause = false
                activity.toast("어플 스티커를 켜서 운행 중으로 바꿨어요")
            }
            refresh()
        }

        // 자주 쓰지 않는 항목은 접어 둔다 — 펼치면 예전 설정이 그대로 있다
        row(
            icon = R.drawable.ic_settings,
            title = if (advancedOpen) "세부 설정 접기" else "세부 설정",
            subtitle = if (advancedOpen) "" else "자주 안 쓰는 설정 · 알림·아이콘·제어",
            value = "",
            showChevron = !advancedOpen
        ) {
            advancedOpen = !advancedOpen
            refresh()
        }
        if (advancedOpen) {
            switchRow(
                icon = R.drawable.ic_receipt,
                title = "떴던 콜 기록",
                subtitle = "화면에 떴던 콜을 목록에 모아 둬요 · 운행 기록에는 넣지 않아요",
                checked = settings.seenCallsEnabled
            ) { on ->
                settings.seenCallsEnabled = on
                activity.refreshAll()
            }
            permissionCard(
                title = "알림",
                subtitle = "자동 입력됨 · 떴던 콜 알림을 받으려면 필요해요",
                granted = AutoPermissions.canNotify(activity),
                switchChecked = AutoPermissions.canNotify(activity),
                onToggle = { on ->
                    if (on) requestNotificationPermission() else AutoPermissions.openNotificationSettings(activity)
                },
                onShortcut = { AutoPermissions.openNotificationSettings(activity) }
            )
            row(
                icon = R.drawable.ic_info,
                title = "제한된 설정 허용",
                subtitle = "Android 13~15 에서 APK 로 설치했는데 접근성이 안 켜질 때",
                value = "안내"
            ) { showRestrictedSettingsHelp() }
        }

        // -------------------------------------------------------------- 콜밭
        section("콜밭 통계")
        switchRow(
            icon = R.drawable.ic_map_pin,
            title = "익명 위치 통계 (운행 · 잡은 콜)",
            subtitle = "새 운행·잡은 콜의 출발지 이름·위치·시간대만 익명으로 보태요",
            checked = settings.shareRideStats
        ) { on ->
            settings.shareRideStats = on
            if (on && !activity.hasLocationPermission()) {
                activity.toast("위치 권한을 허용해야 이 통계가 함께 쌓여요")
            }
        }
        note(
            "보내는 것은 **출발지 이름·위치·시간대**뿐이에요 — 도착지·요금·플랫폼·메모는 보내지 않아요. " +
                "서버로 보태는 콜은 **잡은 콜만**이고, 떴던 콜은 폰 안 목록에만 남깁니다(같은 자리는 2시간에 한 번). " +
                "건물·상호가 없는 동 이름만 있는 출발지는 50m 핀 대신 동네 핫스팟에만 쓰여요. 같은 자리(반경 500m)에서 " +
                "서로 다른 기기 3명 이상이 모이고 지금 시간대에 입력이 있으면 빨간 핫스팟 핀으로 보여요."
        )

        // ------------------------------------------- 투폰·쓰리폰 묶기 (v1.1.26)
        section("투폰·쓰리폰 묶기")
        val linkStatus = LedgerSyncManager.status(activity)
        val linkCount = LedgerSyncStore(activity).devices.size.coerceAtLeast(1)
        row(
            icon = R.drawable.ic_share,
            title = "투폰·쓰리폰 묶기",
            subtitle = if (linkStatus.linked)
                "폰 ${linkCount}대가 한 일지를 함께 써요 · 탄 콜·지출·달력·통계가 같아져요"
            else
                "구글 로그인 + 6자리 코드로 폰 2~3대가 한 일지를 함께 써요",
            value = if (linkStatus.linked) "묶임 · ${linkCount}대" else "안 묶임"
        ) { activity.startActivity(LedgerLinkActivity.intent(activity)) }

        // ------------------------------------------- 이달의 추천왕 (v1.1.45)
        // 친구 초대 코드를 공유(링크로 설치하면 자동 적용)하고 매달 상품권·커피를 받는 순위표
        section("이달의 추천왕")
        row(
            icon = R.drawable.ic_chart,
            title = "이달의 추천왕",
            subtitle = "친구 초대 코드를 공유하고 매달 상품권·커피 받기 · 1등 GS25/CU 2만 원권",
            value = ReferralManager.myCode(activity)
        ) { activity.startActivity(ReferralActivity.intent(activity)) }

        // -------------------------------------------------------------- 데이터
        section("데이터")
        val (rideCount, expenseCount) = activity.repo.counts()
        row(
            icon = R.drawable.ic_export,
            title = "CSV 내보내기",
            subtitle = "엑셀에서 열어 정산·세무 자료로",
            value = "${rideCount}건"
        ) { activity.exportCsv() }
        row(
            icon = R.drawable.ic_backup,
            title = "JSON 백업",
            subtitle = "기록 ${rideCount}건 · 지출 ${expenseCount}건 · 콜밭 설정 포함",
            value = ""
        ) { activity.backupJson() }
        row(
            icon = R.drawable.ic_restore,
            title = "백업 복원 / 타 앱 가져오기",
            subtitle = "JSON 백업 · 대리 가계부(dcb_teras) .zip · .db — 고른 파일을 알아서 가려요",
            value = ""
        ) { activity.restoreAnyBackup() }
        note("기록은 이 기기 안에만 저장돼요 — `투폰·쓰리폰 묶기` 를 켜면 연결한 폰끼리 같은 일지로 맞춰져요. 기기를 바꾸기 전에는 JSON 백업을 꼭 해두세요.")

        // ------------------------------------------- 함께 쓰면 좋은 앱 (v1.1.29)
        // `정보` 바로 위 — 운행 중에 함께 쓰면 좋은 자매 앱(PinLink · 구름 날씨 레이더)을
        // 앱 아이콘 원래 색 그대로 보여 주고, 누르면 Play 스토어로 간다
        section("함께 쓰면 좋은 앱")
        SisterApps.ALL.forEach { app -> sisterRow(app) }

        // -------------------------------------------------------------- 정보
        section("정보")
        row(
            icon = R.drawable.ic_share,
            title = "앱 공유하기",
            subtitle = "기사님들께 보내기 · Play 스토어 링크가 함께 가요",
            value = ""
        ) { activity.shareApp() }
        // 운영자 모드가 켜져 있으면 여기서 바로 확인·해제한다 (버전을 다시 5번 눌러도 꺼진다)
        if (settings.isAdminMode) {
            row(
                icon = R.drawable.ic_check,
                title = "👑 운영자 모드",
                subtitle = "콜밭 등록·삭제가 3명 대기 없이 모든 기사님 앱에 바로 반영돼요",
                value = "켜짐"
            ) { confirmAdminOff() }
        }
        row(
            icon = R.drawable.ic_info,
            title = "앱 버전",
            subtitle = "대리장부 · 대리운전 순수익 장부",
            value = appVersionLabel(),
            showChevron = false
        ) { onVersionTap() }
        row(
            icon = R.drawable.ic_info,
            title = "광고",
            subtitle = if (AdConfig.isTestMode()) "AdMob 배너 (지금은 Google 테스트 ID)" else "AdMob 배너 · 통계 탭 전면 광고",
            value = if (AdConfig.isTestMode()) "테스트" else "게재 중",
            clickable = false
        )
        note("콜밭 정보는 지역 특성으로 정리한 참고 자료이며, 각 플랫폼의 실시간 콜 수량이 아닙니다.")

        // ------------------------------------ 진단용 — 마지막으로 읽은 콜 화면 (v1.0.36)
        // 특정 앱에서 콜 카드가 안 잡힐 때 사용자가 바로 확인해 캡처할 수 있게 맨 아래에 작게 둔다
        row(
            icon = R.drawable.ic_info,
            title = "최근 읽은 콜 화면 보기",
            subtitle = "콜 카드가 안 잡힐 때 · 방금 읽은 화면 글자를 그대로 보여 줘요",
            value = if (CallScreenLog.last == null) "없음" else "확인"
        ) { showLastScreen() }
    }

    /**
     * 마지막으로 접근성 서비스가 읽은 콜 앱 화면을 그대로 보여 준다 — 진단용.
     * 메모리에만 있는 값이라 앱을 끄면 사라진다.
     */
    private fun showLastScreen() {
        val last = CallScreenLog.last
        if (last == null) {
            MaterialAlertDialogBuilder(activity)
                .setTitle("최근 읽은 콜 화면")
                .setMessage("아직 읽은 화면이 없어요.\n\n대리 앱 화면을 한 번 열었다가 다시 눌러 주세요. 읽기만 하고 누르지는 않아요.")
                .setPositiveButton("확인", null)
                .show()
            return
        }
        val time = java.time.Instant.ofEpochMilli(last.at)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
        val body = buildString {
            append(last.title).append('\n')
            append(time).append(" 읽음 · ").append(last.lines.size).append("줄\n\n")
            last.lines.forEach { append(it).append('\n') }
        }
        val text = TextView(activity).apply {
            this.text = body
            textSize = 12f
            setTextColor(activity.color(R.color.text_primary))
            setPadding(activity.dp(18f), activity.dp(8f), activity.dp(18f), activity.dp(8f))
            setTextIsSelectable(true)
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("최근 읽은 콜 화면")
            .setView(androidx.core.widget.NestedScrollView(activity).apply { addView(text) })
            .setNeutralButton("지우기") { _, _ -> CallScreenLog.clear() }
            .setPositiveButton("닫기", null)
            .show()
    }

    // ------------------------------------------------------------- helpers

    private fun section(title: String) {
        binding.settingsColumn.addView(
            TextView(activity).apply {
                text = title
                setTextColor(activity.color(R.color.text_secondary))
                textSize = 12f
                letterSpacing = 0.06f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(activity.dp(22f), activity.dp(18f), activity.dp(22f), activity.dp(4f))
            }
        )
    }

    /** 실제 설치된 APK의 버전을 읽어 표시한다 (build.gradle.kts 값이 그대로 반영) */
    private fun appVersionLabel(): String = try {
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        val name = info.versionName.orEmpty().removeSuffix("-debug")
        val code = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION") info.versionCode
        }
        "$name ($code)"
    } catch (e: Exception) {
        ""
    }

    private fun note(text: String) {
        binding.settingsColumn.addView(
            TextView(activity).apply {
                this.text = text
                setTextColor(activity.color(R.color.text_tertiary))
                textSize = 11f
                setLineSpacing(activity.dp(3f).toFloat(), 1f)
                setPadding(activity.dp(22f), activity.dp(2f), activity.dp(22f), activity.dp(6f))
            }
        )
    }

    private fun row(
        icon: Int,
        title: String,
        subtitle: String,
        value: String,
        clickable: Boolean = true,
        showChevron: Boolean = clickable,
        onClick: (() -> Unit)? = null
    ) {
        val b = ItemSettingRowBinding.inflate(LayoutInflater.from(activity), binding.settingsColumn, false)
        b.rowIcon.setImageResource(icon)
        b.rowTitle.text = title
        if (subtitle.isBlank()) b.rowSubtitle.visibility = View.GONE else b.rowSubtitle.text = subtitle
        if (value.isBlank()) b.rowValue.visibility = View.GONE else b.rowValue.text = value
        if (!showChevron) b.rowChevron.visibility = View.GONE else b.rowChevron.visibility = View.VISIBLE
        if (!clickable) {
            b.rowRoot.isClickable = false
            b.rowIconFrame.background = activity.getDrawable(R.drawable.bg_circle)
        } else {
            b.rowRoot.setOnClickListener { onClick?.invoke() }
        }
        binding.settingsColumn.addView(b.root)
    }

    /**
     * 자매 앱 줄 (v1.1.29) — 기본 설정 줄과 달리 **앱 아이콘을 원래 색 그대로** 40dp 둥근 네모에 보여 주고,
     * 누르면 그 앱의 Play 스토어 글로 간다 (`market://` → 없으면 `https://`).
     */
    private fun sisterRow(app: SisterApps.SisterApp) {
        val b = ItemSettingRowBinding.inflate(LayoutInflater.from(activity), binding.settingsColumn, false)
        // 기본 줄은 38dp 동그라미 위 19dp 회색 틴트 아이콘 — 자매 앱 줄만 40dp 원색 아이콘으로 바꾼다
        val size = activity.dp(40f)
        b.rowIconFrame.layoutParams = b.rowIconFrame.layoutParams.apply {
            width = size
            height = size
        }
        b.rowIconFrame.background = null
        b.rowIcon.layoutParams = (b.rowIcon.layoutParams as FrameLayout.LayoutParams).apply {
            width = size
            height = size
            gravity = android.view.Gravity.CENTER
        }
        b.rowIcon.setImageResource(app.iconRes)
        b.rowIcon.imageTintList = null
        b.rowIcon.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        b.rowTitle.text = app.title
        b.rowSubtitle.text = app.subtitle
        b.rowValue.visibility = View.GONE
        b.rowChevron.visibility = View.VISIBLE
        b.rowRoot.setOnClickListener { SisterApps.openStore(activity, app.packageName) }
        binding.settingsColumn.addView(b.root)
    }

    // ------------------------------------------------------- 운영자 모드 (v1.0.23)

    /**
     * 앱 버전을 연속 5번 누르면 운영자 모드 잠금 해제 창을 띄운다.
     * 2초 넘게 쉬면 횟수가 0으로 돌아간다 — 일반 사용자가 우연히 여러 번 눌러도 걸리지 않는다.
     */
    private fun onVersionTap() {
        val now = System.currentTimeMillis()
        if (now - lastVersionTapAt > 2_000L) versionTaps = 0
        lastVersionTapAt = now
        versionTaps++
        if (versionTaps < 5) return
        versionTaps = 0
        if (settings.isAdminMode) confirmAdminOff() else promptAdminPass()
    }

    /** 운영자 암호 입력 창 — `BuildConfig.ADMIN_PASS` 와 맞으면 운영자 모드를 켠다 */
    private fun promptAdminPass() {
        if (BuildConfig.ADMIN_PASS.isBlank()) {
            activity.toast("이 빌드에는 운영자 암호가 없어요")
            return
        }
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "운영자 암호"
            setSingleLine()
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setTextColor(activity.color(R.color.text_primary))
            setHintTextColor(activity.color(R.color.text_tertiary))
            setPadding(activity.dp(18f), activity.dp(12f), activity.dp(18f), activity.dp(12f))
            background = activity.getDrawable(R.drawable.bg_amount_field)
        }
        val box = FrameLayout(activity).apply {
            setPadding(activity.dp(20f), activity.dp(6f), activity.dp(20f), 0)
        }
        box.addView(
            input,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(52f))
        )

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("👑 운영자 모드 잠금 해제")
            .setMessage("콜밭을 3명 대기 없이 바로 공개·삭제할 수 있는 모드입니다. 운영자 암호를 입력해 주세요.")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("확인", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(activity.color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (input.text.toString().trim() == BuildConfig.ADMIN_PASS) {
                    settings.isAdminMode = true
                    dialog.dismiss()
                    refresh()
                    activity.toast("👑 운영자 모드를 켰어요 — 콜밭 등록·삭제가 바로 반영돼요")
                } else {
                    input.setText("")
                    activity.toast("암호가 맞지 않아요")
                }
            }
        }
        dialog.show()
    }

    /** 운영자 모드 끄기 — 다시 일반 3명(등록)·2명(삭제) 기준으로 돌아간다 */
    private fun confirmAdminOff() {
        Dialogs.confirm(
            activity,
            "운영자 모드 끄기",
            "콜밭 등록은 다시 3명 이상 모여야 공개되고, 삭제는 2명 기준으로 돌아갑니다.",
            positive = "끄기"
        ) {
            settings.isAdminMode = false
            refresh()
            activity.toast("운영자 모드를 껐어요")
        }
    }

    /** 스위치가 달린 설정 줄 — 토글 값은 [onToggle] 에서 저장한다 (v1.0.26) */
    private fun switchRow(
        icon: Int,
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        val b = ItemSettingRowBinding.inflate(LayoutInflater.from(activity), binding.settingsColumn, false)
        b.rowIcon.setImageResource(icon)
        b.rowTitle.text = title
        if (subtitle.isBlank()) b.rowSubtitle.visibility = View.GONE else b.rowSubtitle.text = subtitle
        b.rowValue.visibility = View.GONE
        b.rowChevron.visibility = View.GONE
        val sw = MaterialSwitch(activity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, value -> onToggle(value) }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = activity.dp(8f) }
        b.rowRoot.addView(sw, lp)
        // 줄을 눌러도 토글된다
        b.rowRoot.setOnClickListener { sw.isChecked = !sw.isChecked }
        binding.settingsColumn.addView(b.root)
    }

    /**
     * 권한 카드 — 상태 배지 + 켜고 끄는 스위치 + 바로가기 단추.
     * 접근성·오버레이·알림처럼 Android 설정에서 허용해야 하는 권한을 한 카드에 모은다.
     */
    private fun permissionCard(
        title: String,
        subtitle: String,
        granted: Boolean,
        switchChecked: Boolean,
        onToggle: (Boolean) -> Unit,
        onShortcut: () -> Unit
    ) {
        val b = ItemPermissionCardBinding.inflate(LayoutInflater.from(activity), binding.settingsColumn, false)
        b.permissionTitle.text = title
        b.permissionSubtitle.text = subtitle
        b.permissionState.text = if (granted) "켜짐" else "꺼짐"
        b.permissionState.setTextColor(activity.color(if (granted) R.color.profit else R.color.text_tertiary))
        b.permissionSwitch.isChecked = switchChecked
        b.permissionSwitch.setOnCheckedChangeListener { _, value -> onToggle(value) }
        b.permissionButton.setOnClickListener { onShortcut() }
        b.root.setOnClickListener { onShortcut() }
        binding.settingsColumn.addView(b.root)
    }

    /**
     * 상태 카드 — 스위치 없이 `켜짐/꺼짐` 배지와 안내만 보여 준다.
     * 설정의 `자동 콜카드`·`어플 스티커` 구역 맨 위 한 장으로 쓴다.
     */
    private fun statusCard(title: String, subtitle: String, granted: Boolean) {
        val b = ItemPermissionCardBinding.inflate(LayoutInflater.from(activity), binding.settingsColumn, false)
        b.permissionTitle.text = title
        b.permissionSubtitle.text = subtitle
        b.permissionState.text = if (granted) "켜짐" else "꺼짐"
        b.permissionState.setTextColor(activity.color(if (granted) R.color.profit else R.color.text_tertiary))
        // 스위치·바로가기 단추는 쓰지 않는다 — 아래 큰 단추로만 조작한다
        b.permissionSwitch.visibility = View.GONE
        b.permissionButton.visibility = View.GONE
        b.root.isClickable = false
        binding.settingsColumn.addView(b.root)
    }

    /**
     * 넓은 단추 — 어플 스티커 시작(노랑)과 스티커 앱 고르기·위치 고정(회색)에 쓴다.
     * @param filled true 면 노란 강조 단추, false 면 차분한 회색 단추
     */
    private fun primaryButton(text: String, filled: Boolean = true, onClick: () -> Unit) {
        val button = com.google.android.material.button.MaterialButton(
            activity,
            null,
            com.google.android.material.R.attr.materialButtonStyle
        ).apply {
            this.text = text
            isAllCaps = false
            textSize = 15f
            setOnClickListener { onClick() }
        }
        if (filled) {
            button.setBackgroundColor(activity.color(R.color.accent))
            button.setTextColor(activity.color(R.color.on_accent))
        } else {
            button.setBackgroundColor(activity.color(R.color.surface_high))
            button.setTextColor(activity.color(R.color.text_primary))
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            activity.dp(52f)
        ).apply {
            marginStart = activity.dp(18f)
            marginEnd = activity.dp(18f)
            topMargin = activity.dp(4f)
            bottomMargin = activity.dp(4f)
        }
        binding.settingsColumn.addView(button, lp)
    }

    /** 설치돼 있고 실행할 수 있는 앱 — 패키지 이름과 이름 (매니페스트 `<queries>` 에 적은 앱만 돌아온다, v1.1.4) */
    private fun installedApps(): List<Pair<String, String>> {
        val pm = activity.packageManager
        return runCatching {
            pm.getInstalledApplications(0)
                .filter { it.packageName != activity.packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
                .map { it.packageName to pm.getApplicationLabel(it).toString() }
        }.getOrDefault(emptyList())
    }

    /** 지금 스티커로 뜨는 앱 수 — 콜 감지와 별개로 고른 앱만 센다 */
    private fun countStickerApps(): Int =
        installedApps().count { (pkg, label) -> settings.isStickerApp(pkg, label) }

    /** Android 13~15 에서 APK 로 직접 설치한 앱의 `제한된 설정 허용` 안내 */
    private fun showRestrictedSettingsHelp() {
        MaterialAlertDialogBuilder(activity)
            .setTitle("제한된 설정 허용")
            .setMessage(
                "APK 로 직접 설치한 앱은 Android 13~15 가 접근성 서비스를 잠가 둘 수 있어요.\n\n" +
                    "1. 아래 `앱 정보 열기` 를 누릅니다\n" +
                    "2. 오른쪽 위 ⋮ (또는 `추가 설정`) 을 누릅니다\n" +
                    "3. `제한된 설정 허용` 을 누릅니다\n" +
                    "4. 다시 `설정 → 접근성 → 대리장부 콜 읽기` 를 켭니다\n\n" +
                    "Play 스토어에서 설치한 앱은 이 과정이 필요 없어요."
            )
            .setNegativeButton("닫기", null)
            .setPositiveButton("앱 정보 열기") { _, _ -> AutoPermissions.openAppDetails(activity) }
            .show()
    }

    /** Android 13+ 알림 권한 요청 */
    private fun requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            AutoPermissions.openNotificationSettings(activity)
            return
        }
        androidx.core.app.ActivityCompat.requestPermissions(
            activity,
            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_NOTIFICATIONS
        )
    }

    // ------------------------------------------------- 사용할 프로그램 선택 (v1.0.32)

    /**
     * 14개 프로그램을 체크박스로 켜고 끄는 창. 체크를 바꾸면 바로 저장하고 뒤의 설정 목록을 다시 그린다
     * (켜면 `아이콘` 과 `개인콜` 사이에 바로 나타난다). 마지막 한 개는 끌 수 없다.
     */
    private fun showPlatformPicker() {
        val platforms = Platforms.ALL
        val labels = platforms.map { it.label }.toTypedArray()
        var current = settings.enabledPlatformIds
        val checked = platforms.map { it.id in current }.toBooleanArray()

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("사용할 프로그램 선택")
            .setMultiChoiceItems(labels, checked) { d, which, isChecked ->
                val id = platforms[which].id
                val next = Platforms.toggleEnabled(current, id, isChecked)
                if (next == null) {
                    // 모두 해제하면 장부에 적을 프로그램이 없어지므로 마지막 한 개는 남긴다
                    activity.toast("프로그램은 최소 1개는 남겨 주세요")
                    (d as? AlertDialog)?.listView?.setItemChecked(which, true)
                } else {
                    current = next
                    settings.enabledPlatformIds = next
                    refresh()
                }
            }
            .setPositiveButton("완료", null)
            .setNeutralButton("전체 선택") { _, _ ->
                current = Platforms.ALL_IDS.toSet()
                settings.enabledPlatformIds = current
                refresh()
            }
            .setNegativeButton("기본 7종") { _, _ ->
                current = Platforms.DEFAULT_ENABLED_IDS.toSet()
                settings.enabledPlatformIds = current
                refresh()
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(activity.color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(activity.color(R.color.text_secondary))
        }
        dialog.show()
    }

    private fun platformRow(platform: PlatformDef) {
        val netShown = settings.platformNetShown(platform.id)
        val percent = settings.platformFeePercent(platform.id)
        row(
            icon = R.drawable.ic_wallet,
            title = platform.label,
            subtitle = if (netShown) "받은 금액 입력 · 총매출 역산"
            else String.format(Locale.KOREA, "%.0f%% 차감", percent),
            value = String.format(Locale.KOREA, "%.0f%%", percent)
        ) { showPlatformDialog(platform) }
    }

    // ------------------------------------------------------------- dialogs

    private fun showPlatformDialog(platform: PlatformDef) {
        val container = LayoutInflater.from(activity).inflate(R.layout.dialog_platform_fee, null)
        val switch = container.findViewById<MaterialSwitch>(R.id.netShownSwitch)
        val feeRow = container.findViewById<View>(R.id.feeInputRow)
        val feeInput = container.findViewById<EditText>(R.id.feePercentInput)
        val presets = container.findViewById<ChipGroup>(R.id.feePresets)
        val example = container.findViewById<TextView>(R.id.feeExample)

        switch.isChecked = settings.platformNetShown(platform.id)
        feeInput.setText(String.format(Locale.KOREA, "%.0f", settings.platformFeePercent(platform.id)))

        fun refreshExample() {
            val pct = feeInput.text.toString().replace(",", ".").toDoubleOrNull() ?: 0.0
            val netShown = switch.isChecked
            // 두 모드 모두 수수료율은 그대로 쓰인다. 입력 금액의 뜻만 다르다.
            feeRow.alpha = 1f
            feeInput.isEnabled = true
            presets.visibility = View.VISIBLE
            val exampleInput = 20_000
            example.text = if (netShown) {
                val gross = Payout.grossFromNet(exampleInput, pct)
                "${Money.won(exampleInput)} 받음 → 총매출 ${Money.won(gross)} · 수수료 ${Money.won(gross - exampleInput)}"
            } else {
                val fee = (exampleInput * pct / 100).toInt()
                "총매출 ${Money.won(exampleInput)} → 수수료 ${Money.won(fee)}, 순수익 ${Money.won(exampleInput - fee)}"
            }
        }

        presets.setChips(listOf("0" to "0%", "10" to "10%", "15" to "15%", "20" to "20%", "25" to "25%"), null) {
            feeInput.setText(it)
            refreshExample()
        }
        switch.setOnCheckedChangeListener { _, _ -> refreshExample() }
        feeInput.doAfterTextChanged { refreshExample() }
        refreshExample()

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("${platform.label} 수수료")
            .setView(container)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(activity.color(R.color.text_secondary))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pct = feeInput.text.toString().replace(",", ".").toDoubleOrNull()
                if (pct == null || pct < 0 || pct > 60) {
                    activity.toast("0~60 사이 수수료율을 입력해 주세요")
                    return@setOnClickListener
                }
                settings.setPlatformNetShown(platform.id, switch.isChecked)
                settings.setPlatformFeePercent(platform.id, pct)
                dialog.dismiss()
                activity.refreshAll()
                refresh()
            }
        }
        dialog.show()
    }

    private fun showTipFeeDialog() {
        Dialogs.amount(
            activity,
            title = "팁 · 경유비 수수료",
            suffix = "%",
            initial = String.format(Locale.KOREA, "%.0f", settings.tipFeePercent),
            hint = "받은 팁을 이 %로 역산해요. 0%면 팁에 수수료를 떼지 않아요.",
            presets = listOf("0" to "0%", "10" to "10%", "15" to "15%", "20" to "20%", "25" to "25%"),
            allowDecimal = true
        ) { value ->
            val percent = value.replace(",", ".").toDoubleOrNull()
            if (percent == null || percent < 0 || percent > 60) {
                activity.toast("0~60 사이 수수료율을 입력해 주세요")
            } else {
                settings.tipFeePercent = percent
                activity.refreshAll()
                refresh()
            }
        }
    }

    private fun showCutoffDialog() {
        val container = LayoutInflater.from(activity).inflate(R.layout.dialog_cutoff, null)
        val picker = container.findViewById<NumberPicker>(R.id.hourPicker)
        val preview = container.findViewById<TextView>(R.id.cutoffPreview)

        picker.minValue = 0
        picker.maxValue = 23
        picker.value = settings.cutoffHour
        picker.wrapSelectorWheel = true
        picker.setFormatter { hour -> BizTime.cutOffLabel(hour) }

        fun updatePreview(hour: Int) {
            preview.text = "예: 새벽 2시 30분 콜 → ${BizTime.dayTitle(
                BizTime.businessDayOf(
                    BizTime.millisOf(java.time.LocalDate.now(), java.time.LocalTime.of(2, 30)), hour
                )
            )} 영업일"
        }
        picker.setOnValueChangedListener { _, _, newVal -> updatePreview(newVal) }
        updatePreview(picker.value)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("영업일 기준시각")
            .setView(container)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장") { _, _ ->
                settings.cutoffHour = picker.value
                activity.refreshAll()
                refresh()
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.color(R.color.accent))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(activity.color(R.color.text_secondary))
        }
        dialog.show()
    }

    private fun showThemeDialog() {
        val labels = arrayOf("다크 (야간 운행)", "라이트", "시스템 설정 따르기")
        val current = when (settings.themeMode) {
            AppSettings.THEME_LIGHT -> 1
            AppSettings.THEME_SYSTEM -> 2
            else -> 0
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("테마")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                dialog.dismiss()
                val mode = when (which) {
                    1 -> AppSettings.THEME_LIGHT
                    2 -> AppSettings.THEME_SYSTEM
                    else -> AppSettings.THEME_DARK
                }
                if (mode != settings.themeMode) activity.applyTheme(mode)
            }
            .setNegativeButton("닫기", null)
            .show()
    }
}

/** EditText.textWatcher 짧은 헬퍼 */
private fun EditText.doAfterTextChanged(action: (String) -> Unit) {
    addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) = action(s?.toString() ?: "")
    })
}
