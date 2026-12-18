package com.youngsu.daeriledger.ui.settings

import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.ui.MainActivity
import com.youngsu.daeriledger.util.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 설정 → `함께 쓰면 좋은 앱` (v1.1.29).
 *
 * `정보` 바로 위에 PinLink · 구름 날씨 레이더를 실제 앱 아이콘(원색 · 40dp 둥근 네모)과 함께 보여 주고,
 * 줄을 누르면 `market://details?id=<패키지>` → 스토어 앱이 없으면 `https://play.google.com/...` 로 간다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class SisterAppsTest {

    private fun openSettings(): Pair<MainActivity, SettingsScreen> {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        val screen = SettingsScreen(activity)
        screen.refresh()
        return activity to screen
    }

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) {
                v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun column(screen: SettingsScreen): LinearLayout =
        screen.view.findViewById(R.id.settingsColumn)

    /** 설정 목록에서 이 글자가 들어 있는 **누를 수 있는** 줄 하나 */
    private fun rowWith(screen: SettingsScreen, keyword: String): View? {
        val column = column(screen)
        for (i in 0 until column.childCount) {
            val child = column.getChildAt(i)
            if (!child.isClickable) continue
            if (texts(child).any { it.contains(keyword) }) return child
        }
        return null
    }

    private fun icon(view: View): ImageView = view.findViewById(R.id.rowIcon)

    private fun frame(view: View): View = view.findViewById(R.id.rowIconFrame)

    @Test
    fun `자매 앱 두 개의 패키지 ID 와 플레이 스토어 주소가 맞다`() {
        assertEquals(2, SisterApps.ALL.size)
        assertEquals(
            listOf("com.youngsu.pinlink", "com.youngsu.rainradar"),
            SisterApps.ALL.map { it.packageName }
        )
        val pinlink = SisterApps.ALL.first { it.key == "pinlink" }
        assertEquals("PinLink — 실시간 위치 공유", pinlink.title)
        assertEquals("동료 기사님·가족과 6자리 코드로 위치 공유 & 무전", pinlink.subtitle)
        assertEquals(R.drawable.ic_sister_pinlink, pinlink.iconRes)
        val radar = SisterApps.ALL.first { it.key == "rain_radar" }
        assertEquals("구름 날씨 레이더", radar.title)
        assertEquals("운행 중 비·눈 오는 곳 실시간 레이더 확인", radar.subtitle)
        assertEquals(R.drawable.ic_sister_rain_radar, radar.iconRes)

        SisterApps.ALL.forEach { app ->
            val pkg = app.packageName
            assertEquals("market://details?id=$pkg", SisterApps.marketUri(pkg))
            assertEquals("https://play.google.com/store/apps/details?id=$pkg", SisterApps.playStoreUrl(pkg))

            val market = SisterApps.marketIntent(pkg)
            assertEquals(Intent.ACTION_VIEW, market.action)
            assertEquals(Uri.parse("market://details?id=$pkg"), market.data)

            val web = SisterApps.webIntent(pkg)
            assertEquals(Intent.ACTION_VIEW, web.action)
            assertEquals(Uri.parse("https://play.google.com/store/apps/details?id=$pkg"), web.data)
        }
    }

    @Test
    fun `스토어 앱이 있으면 market 으로 없으면 웹 스토어로 간다`() {
        val market = SisterApps.storeIntent("com.youngsu.pinlink", hasMarketApp = true)
        assertEquals("market://details?id=com.youngsu.pinlink", market.dataString)
        val web = SisterApps.storeIntent("com.youngsu.rainradar", hasMarketApp = false)
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.youngsu.rainradar",
            web.dataString
        )
    }

    @Test
    fun `함께 쓰면 좋은 앱 구역이 정보 바로 위에 있고 두 앱이 원색 40dp 아이콘으로 보인다`() {
        val (activity, screen) = openSettings()
        val col = column(screen)
        val rows = (0 until col.childCount).map { texts(col.getChildAt(it)) }
        val sisterAt = rows.indexOfFirst { it == listOf("함께 쓰면 좋은 앱") }
        val infoAt = rows.indexOfFirst { it == listOf("정보") }
        assertTrue("함께 쓰면 좋은 앱 구역이 있어야 한다", sisterAt >= 0)
        assertTrue("정보 구역이 있어야 한다", infoAt >= 0)
        assertTrue("함께 쓰면 좋은 앱은 정보 바로 위에 있어야 한다", sisterAt < infoAt)

        // 두 줄이 구역 제목과 `정보` 사이에 차례로 있다
        val pinlinkAt = rows.indexOfFirst { it.any { t -> t == "PinLink — 실시간 위치 공유" } }
        val radarAt = rows.indexOfFirst { it.any { t -> t == "구름 날씨 레이더" } }
        assertTrue(sisterAt < pinlinkAt && pinlinkAt < radarAt && radarAt < infoAt)

        val expectedSize = activity.dp(40f)
        for ((keyword, iconRes) in listOf(
            "PinLink" to R.drawable.ic_sister_pinlink,
            "구름 날씨 레이더" to R.drawable.ic_sister_rain_radar
        )) {
            val row = rowWith(screen, keyword)
            assertNotNull("$keyword 줄이 있어야 한다", row)
            val iv = icon(row!!)
            // 틴트를 걷은 원래 색 아이콘
            assertNull("$keyword 아이콘은 회색 틴트가 없어야 한다", iv.imageTintList)
            assertEquals(expectedSize, iv.layoutParams.width)
            assertEquals(expectedSize, iv.layoutParams.height)
            assertEquals(expectedSize, frame(row).layoutParams.width)
            assertEquals(expectedSize, frame(row).layoutParams.height)
            assertEquals(iconRes, shadowOf(iv.drawable).createdFromResId)
        }

        // 부제목 문구 그대로
        val all = texts(screen.view)
        assertTrue(all.any { it == "동료 기사님·가족과 6자리 코드로 위치 공유 & 무전" })
        assertTrue(all.any { it == "운행 중 비·눈 오는 곳 실시간 레이더 확인" })
    }

    @Test
    fun `PinLink 줄을 누르면 market 으로 com youngsu pinlink 를 연다`() {
        val (activity, screen) = openSettings()
        // Play 스토어 앱이 설치된 기기처럼 market:// 인텐트가 열린다고 등록
        val market = SisterApps.marketIntent(SisterApps.PINLINK_PACKAGE)
        val playStore = ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = "com.android.vending"
                name = "com.google.android.finsky.activities.MainActivity"
                exported = true
            }
        }
        shadowOf(activity.packageManager).addResolveInfoForIntent(market, playStore)

        rowWith(screen, "PinLink")!!.performClick()

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("스토어 인텐트가 시작돼야 한다", started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("market://details?id=com.youngsu.pinlink", started.dataString)
    }

    @Test
    fun `구름 날씨 레이더 줄을 누르면 스토어 앱이 없을 때 웹 주소로 간다`() {
        val (activity, screen) = openSettings()
        // 스토어 앱이 없는 기기처럼 market:// 를 열 수 없다고 해 둔다
        val market = SisterApps.marketIntent(SisterApps.RAIN_RADAR_PACKAGE)
        shadowOf(activity.packageManager).setResolveInfosForIntent(market, emptyList())

        rowWith(screen, "구름 날씨 레이더")!!.performClick()

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("웹 스토어 인텐트가 시작돼야 한다", started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.youngsu.rainradar",
            started.dataString
        )
    }
}
