package com.youngsu.daeriledger.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.youngsu.daeriledger.R

/**
 * 설정 → `함께 쓰면 좋은 앱` (v1.1.29) — 같은 개발자가 만든 자매 앱 두 개.
 *
 * 대리운전 기사님이 운행 중에 함께 쓰면 좋은 앱(PinLink · 구름 날씨 레이더)을
 * 설정 맨 아래 `정보` 위에 앱 아이콘과 함께 보여 주고, 누르면 각 앱의 Play 스토어 글로 간다.
 *
 * - `market://details?id=<패키지>` 를 먼저 열고(Play 스토어 앱),
 *   스토어 앱이 없으면 `https://play.google.com/store/apps/details?id=<패키지>` 로 넘어간다.
 */
object SisterApps {

    /** PinLink — 실시간 위치 공유 (Play 패키지 ID) */
    const val PINLINK_PACKAGE = "com.youngsu.pinlink"

    /** 구름 날씨 레이더 (Play 패키지 ID) */
    const val RAIN_RADAR_PACKAGE = "com.youngsu.rainradar"

    /** 자매 앱 한 줄에 쓰는 정보 */
    data class SisterApp(
        val key: String,
        val packageName: String,
        val title: String,
        val subtitle: String,
        val iconRes: Int
    )

    /** 설정에 보여 줄 순서 그대로 — PinLink 가 먼저, 구름 날씨 레이더가 다음 */
    val ALL: List<SisterApp> = listOf(
        SisterApp(
            key = "pinlink",
            packageName = PINLINK_PACKAGE,
            title = "PinLink — 실시간 위치 공유",
            subtitle = "동료 기사님·가족과 6자리 코드로 위치 공유 & 무전",
            iconRes = R.drawable.ic_sister_pinlink
        ),
        SisterApp(
            key = "rain_radar",
            packageName = RAIN_RADAR_PACKAGE,
            title = "구름 날씨 레이더",
            subtitle = "운행 중 비·눈 오는 곳 실시간 레이더 확인",
            iconRes = R.drawable.ic_sister_rain_radar
        )
    )

    /** Play 스토어 앱을 바로 여는 주소 */
    fun marketUri(packageName: String): String = "market://details?id=$packageName"

    /** Play 스토어 앱이 없을 때 열 웹 주소 */
    fun playStoreUrl(packageName: String): String =
        "https://play.google.com/store/apps/details?id=$packageName"

    fun marketIntent(packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(marketUri(packageName)))

    fun webIntent(packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(playStoreUrl(packageName)))

    /**
     * 실제로 열 인텐트 — Play 스토어 앱이 있으면 `market://`, 없으면 `https://` 로 간다.
     * (스토어 앱이 없는 에뮬레이터·기기에서도 웹으로 스토어 페이지가 열린다)
     */
    fun storeIntent(packageName: String, hasMarketApp: Boolean): Intent =
        if (hasMarketApp) marketIntent(packageName) else webIntent(packageName)

    /** 자매 앱 줄을 눌렀을 때 — 스토어 앱 → 웹 순서로 열어 본다 */
    fun openStore(activity: Activity, packageName: String) {
        val hasMarket = runCatching {
            marketIntent(packageName).resolveActivity(activity.packageManager) != null
        }.getOrDefault(false)
        try {
            activity.startActivity(storeIntent(packageName, hasMarket))
        } catch (e: ActivityNotFoundException) {
            try {
                activity.startActivity(webIntent(packageName))
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(activity, "플레이 스토어를 열 수 없어요", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
