package com.youngsu.daeriledger

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.youngsu.daeriledger.ads.AdManager
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.data.Platforms
import com.youngsu.daeriledger.report.KakaoReportShare
import com.youngsu.daeriledger.settings.AppSettings

class DaeriLedgerApp : Application() {

    override fun onCreate() {
        super.onCreate()
        applyThemeMode(AppSettings.get(this).themeMode)
        AdManager.initialize(this)
        initKakaoShare()
        migrateNetShownGrossOnce()
        // v1.0.38 — 예전에 켜 둔 `배차되면 자동 입력` 을 한 번 끈다. 등록은 사용자가 `장부 등록` 으로 정한다
        AppSettings.get(this).turnOffAutoEntryOnce()
        // v1.1.1 — 이미 스티커를 쓰고 있던 기기는 새로 생긴 `처음 켜기 안내` 를 다시 받지 않는다
        AppSettings.get(this).markStickerOnboardingDoneForExistingUser()
    }

    /**
     * 카카오 SDK 초기화 — 하루 운행 리포트를 **카카오톡 공식 공유**(피드 템플릿)로 보내기 위해 (v1.1.10 → v1.1.11).
     *
     * 키는 `local.properties` 의 `KAKAO_NATIVE_KEY` 로만 들어온다(저장소 제외). 비어 있는 오픈소스 빌드에서는
     * 초기화를 건너뛰고, 공유는 지금까지처럼 안드로이드 공유 시트로 간다 — 앱의 다른 기능은 그대로 돈다.
     * 실패해도 앱을 막지 않고 **이유만 남긴다** ([com.youngsu.daeriledger.report.KakaoReportShare.initError]).
     */
    private fun initKakaoShare() {
        KakaoReportShare.init(this)
    }

    /**
     * 1.0.0 까지는 카카오T·티맵·핸들에 입력한 금액을 그대로 총매출로 저장했다.
     * 1.0.1 부터는 그 금액이 실수령액(수수료 차감 후)이므로, 기존 기록의 총매출을 한 번만 역산해 맞춘다.
     * 순수익은 바뀌지 않는다.
     */
    private fun migrateNetShownGrossOnce() {
        val settings = AppSettings.get(this)
        if (settings.netGrossMigrationDone) return
        val ok = runCatching {
            // 예전 설정 화면은 차감 후 금액 플랫폼의 수수료율을 0%로 저장해 두었다.
            // 1.0.1 부터는 그 율로 총매출을 역산하므로, 0%로 남아 있으면 기본값으로 되돌린다.
            Platforms.ALL
                .filter { it.defaultNetShown && it.defaultFeePercent > 0 && settings.platformFeePercent(it.id) <= 0.0 }
                .forEach { settings.setPlatformFeePercent(it.id, it.defaultFeePercent) }
            val rates = Platforms.ALL
                .filter { settings.platformNetShown(it.id) }
                .associate { it.id to settings.platformFeePercent(it.id) }
            LedgerRepository(this).migrateNetShownGross(rates)
        }.isSuccess
        if (ok) settings.netGrossMigrationDone = true
    }

    companion object {
        /** 테마 설정(다크/라이트/시스템)을 AppCompat 전역 모드로 적용 */
        fun applyThemeMode(mode: Int) {
            val nightMode = when (mode) {
                AppSettings.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                AppSettings.THEME_SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_YES
            }
            if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
                AppCompatDelegate.setDefaultNightMode(nightMode)
            }
        }
    }
}
