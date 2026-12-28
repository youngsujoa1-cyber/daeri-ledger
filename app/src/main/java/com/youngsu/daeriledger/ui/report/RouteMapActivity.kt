package com.youngsu.daeriledger.ui.report

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.databinding.ActivityRouteMapBinding
import com.youngsu.daeriledger.report.DayReportCalc
import com.youngsu.daeriledger.report.ReportPlaceResolver
import com.youngsu.daeriledger.report.RouteMapMath
import com.youngsu.daeriledger.report.RouteMapStore
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.BizTime
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * **동선 지도 전체화면** — 하루 운행 리포트의 지도 칸을 탭하면 열린다 (v1.1.1).
 *
 * 리포트 카드 안의 지도는 한 장의 그림이라 손가락으로 키울 수 없다. 여기서는 좌표로 다시 그리기 때문에
 * 두 손가락으로 확대(1x~8x)·한 손가락으로 이동해도 경로선·번호 마커·동네 이름이 선명하고,
 * 확대할수록 더 자세한 OSM 타일을 받아 지도 글자도 깨지지 않는다 ([RouteMapView]).
 */
class RouteMapActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_DAY = "day"

        fun intent(context: Context, day: LocalDate): Intent =
            Intent(context, RouteMapActivity::class.java).putExtra(EXTRA_DAY, BizTime.dayKey(day))
    }

    private lateinit var binding: ActivityRouteMapBinding
    private lateinit var repo: LedgerRepository
    private lateinit var settings: AppSettings
    private lateinit var day: LocalDate

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "route-map-load") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRouteMapBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        repo = LedgerRepository(this)
        settings = AppSettings.get(this)
        // v1.1.37 — 지명→좌표 규칙 버전이 바뀐 첫 화면이면 예전 규칙으로 만든 동선 리포트 캐시를 비운다
        ReportPlaceResolver.invalidateStaleCaches(this)
        day = intent.getStringExtra(EXTRA_DAY)
            ?.let { BizTime.parseDay(it) }
            ?: BizTime.businessDayOfNow(settings.cutoffHour)

        binding.titleText.text = "${BizTime.dayTitle(day)} 동선 지도"
        binding.backButton.setOnClickListener { finish() }
        binding.resetButton.setOnClickListener { binding.routeMap.reset() }
        binding.routeMap.onZoomChanged = { zoom ->
            binding.zoomText.text = RouteMapMath.zoomLabel(zoom)
        }

        // v1.1.2 — 하루 리포트 화면이 방금 만든 리포트가 있으면 **계산 없이 바로** 지도를 띄운다.
        //  (예전에는 여기서 지명→좌표 변환을 처음부터 다시 돌려 2초 넘게 새까만 화면이었다)
        val ready = RouteMapStore.get(day)
        if (ready != null) {
            show(ready)
        } else {
            load()
        }
    }

    /**
     * 지도를 띄우고 아래 요약(콜 수 · 거리)을 채운다 — v1.1.5 부터 대기·운행 시간 대신 거리.
     */
    private fun show(report: DayReportCalc.Report) {
        binding.routeMap.show(report)
        val parts = ArrayList<String>(3)
        parts.add("콜 ${report.calls}건")
        report.distanceLine()?.let { parts.add(it) }
        if (report.totalKm >= 0.05) parts.add("총 " + DayReportCalc.kmText(report.totalKm))
        binding.summaryText.text = parts.joinToString(" · ")
        binding.summaryText.visibility = if (report.isEmpty) View.GONE else View.VISIBLE
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun load() {
        val targetDay = day
        val cutoff = settings.cutoffHour
        worker.execute {
            val rides = repo.ridesForDay(targetDay)
            // v1.1.8 — 콜카드가 읽힌 원문(`경기 고양 덕양구 화정동`)으로 동명이인(`안산 화정동`)을 가른다
            val resolver = ReportPlaceResolver(
                applicationContext,
                repo.allSpots(),
                callPlaces = repo.callPlacesForRides(rides.map { it.id })
            )
            resolver.prime(rides, cutoff)
            val report = DayReportCalc.build(
                day = targetDay,
                rides = rides,
                cutoffHour = cutoff,
                coordsOf = resolver::coordsOf,
                pointOf = resolver::resolve,
                // v1.1.52 — 단서 있는 원문으로 찾다가 일부러 비운 칸은 짧은 지명으로 2차 폴백하지 않는다
                blockedOf = resolver::isBlocked
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                // next 에도 그대로 쓸 수 있게 남긴다 (다시 확대해 볼 때 바로 뜨게)
                RouteMapStore.put(targetDay, report)
                show(report)
            }
        }
    }
}
