package com.youngsu.daeriledger.report

import android.graphics.Bitmap
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.util.BizTime
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * 디자인 확인용 **미리보기 생성기** — 실제 OSM 타일로 리포트 한 장을 그려 파일로 남긴다.
 *
 * 실기기 없이 카드 생김새(색·간격·지도·표)를 확인하려고 두었다.
 * 결과: `app/build/report-previews/day-report-*.png`
 *
 * 이 환경에 인터넷이 없으면 타일 없이(격자 + 경로선) 그려지고, 그 경우에도 파일은 만들어진다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DayReportPreviewTest {

    private val day = LocalDate.of(2026, 12, 11)

    private data class Sample(
        val at: LocalTime,
        val platform: String,
        val from: String,
        val to: String,
        val gross: Int,
        val net: Int,
        val fromPoint: GeoPoint,
        val toPoint: GeoPoint,
        /** 운행 시간(분) — v1.1.1 리포트의 `운행` 칸 */
        val duration: Int = 0,
        /** 팁·경유비 — v1.1.1 보조 줄 `+팁` */
        val tip: Int = 0
    )

    /** 성남·분당·서울 야간 운행 한 판 (참고 카드와 같은 구성) */
    private val samples = listOf(
        Sample(LocalTime.of(19, 5), "kakao", "사우동", "야탑동", 28_000, 22_400, GeoPoint(37.4520, 126.9900), GeoPoint(37.4113, 127.1280), 41),
        Sample(LocalTime.of(19, 56), "kakao", "율목동", "복가좌동", 39_200, 31_360, GeoPoint(37.4720, 126.9930), GeoPoint(37.4890, 126.8890), 50, tip = 10_000),
        Sample(LocalTime.of(21, 21), "kakao", "동곡동", "정릉동", 24_800, 19_840, GeoPoint(37.5030, 127.0450), GeoPoint(37.6030, 127.0100), 45),
        Sample(LocalTime.of(22, 37), "kakao", "운이동", "백현동", 51_300, 41_040, GeoPoint(37.3950, 127.1120), GeoPoint(37.3860, 127.1180), 60),
        Sample(LocalTime.of(23, 47), "tmap", "백현동", "고잔동", 40_000, 32_000, GeoPoint(37.3860, 127.1180), GeoPoint(37.3940, 126.9400), 48),
        Sample(LocalTime.of(0, 53), "kakao", "고잔동", "일산동", 42_400, 33_920, GeoPoint(37.3940, 126.9400), GeoPoint(37.6600, 126.7700), 55, tip = 5_000),
        Sample(LocalTime.of(2, 10), "kakao", "중동", "사동", 40_000, 32_000, GeoPoint(37.5040, 126.7700), GeoPoint(37.4450, 126.7350), 40),
        Sample(LocalTime.of(3, 14), "roji", "사동", "계산동", 32_000, 25_600, GeoPoint(37.4450, 126.7350), GeoPoint(37.4530, 126.7280), 45),
        Sample(LocalTime.of(4, 25), "kakao", "계산동", "중산동", 24_000, 19_200, GeoPoint(37.4530, 126.7280), GeoPoint(37.3720, 126.7600), 35),
        Sample(LocalTime.of(5, 13), "kakao", "주엽동", "원당동", 23_200, 18_560, GeoPoint(37.6800, 126.7600), GeoPoint(37.5900, 126.7400), 30)
    )

    private fun rides(): List<Ride> = samples.map { sample ->
        Ride(
            businessDay = day,
            timeMillis = BizTime.millisOf(day, sample.at),
            platformId = sample.platform,
            service = ServiceType.DAERI,
            payment = PaymentType.CARD,
            gross = sample.gross,
            feePercent = 20.0,
            feeAmount = sample.gross - sample.net,
            tip = sample.tip,
            insuranceAmount = 0,
            fromPlace = sample.from,
            viaPlace = "",
            toPlace = sample.to,
            durationMinutes = sample.duration
        )
    }

    private fun report(): DayReportCalc.Report {
        val byName = HashMap<String, GeoPoint>()
        samples.forEach {
            byName[it.from] = it.fromPoint
            byName[it.to] = it.toPoint
        }
        val yesterday = rides().map { it.copy(timeMillis = it.timeMillis - 24L * 60 * 60 * 1000) }
        return DayReportCalc.build(
            day = day,
            rides = rides(),
            yesterday = yesterday.map { it.copy(gross = (it.gross * 0.64).toInt()) },
            expenses = 8_000,
            pointOf = { byName[it] }
        )
    }

    @Test
    fun `미리보기 한 장을 만든다`() {
        val dir = File("build/report-previews").apply { mkdirs() }
        val report = report()

        val withTiles = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, OsmTileSource(androidx.test.core.app.ApplicationProvider.getApplicationContext()))
        val offline = ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, NoTiles)

        listOf("online" to withTiles, "offline" to offline).forEach { (name, bitmap) ->
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            File(dir, "day-report-$name.png").writeBytes(out.toByteArray())
        }
        val files = dir.listFiles().orEmpty()
        assertTrue("미리보기 파일이 없다", files.any { it.name == "day-report-online.png" })
        println("preview: " + files.joinToString { "${it.name} (${it.length()} bytes)" })
    }
}
