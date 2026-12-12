package com.youngsu.daeriledger.ui.report

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.snackbar.Snackbar
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.databinding.ActivityDayReportBinding
import com.youngsu.daeriledger.report.DayReportCalc
import com.youngsu.daeriledger.report.OsmTileSource
import com.youngsu.daeriledger.report.ReportExport
import com.youngsu.daeriledger.report.ReportPlaceResolver
import com.youngsu.daeriledger.report.ReportRenderer
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.util.BizTime
import com.youngsu.daeriledger.util.color
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * **하루 운행 리포트** — 그 영업일의 콜을 지도 경로·표로 묶어 한 장의 카드로 보여 주고,
 * 그대로 PNG 로 저장하거나 카카오톡·단톡방에 공유한다 (나이트로그 스타일).
 *
 * 화면에 보이는 그림과 공유되는 그림이 **같은 비트맵**이다 — 화면을 캡처하는 방식이 아니라
 * [ReportRenderer] 가 처음부터 비트맵에 그리기 때문에 지도까지 한 장에 그대로 담긴다.
 * 타일·지오코딩은 워커 스레드에서 하고, 다 되면 화면에 올린다.
 */
class DayReportActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_DAY = "day"

        fun intent(context: Context, day: LocalDate): Intent =
            Intent(context, DayReportActivity::class.java).putExtra(EXTRA_DAY, BizTime.dayKey(day))
    }

    private lateinit var binding: ActivityDayReportBinding
    private lateinit var repo: LedgerRepository
    private lateinit var settings: AppSettings
    private lateinit var day: LocalDate

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "day-report") }

    private var bitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDayReportBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        repo = LedgerRepository(this)
        settings = AppSettings.get(this)
        day = intent.getStringExtra(EXTRA_DAY)
            ?.let { BizTime.parseDay(it) }
            ?: BizTime.businessDayOfNow(settings.cutoffHour)

        binding.backButton.setOnClickListener { finish() }
        binding.shareButton.setOnClickListener { share() }
        binding.shareWideButton.setOnClickListener { share() }
        binding.saveButton.setOnClickListener { save() }

        build()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun build() {
        binding.loadingColumn.visibility = View.VISIBLE
        binding.reportImage.visibility = View.INVISIBLE
        binding.loadingText.text = "카드를 만드는 중…"

        val targetDay = day
        val cutoff = settings.cutoffHour
        val isToday = targetDay == BizTime.businessDayOfNow(cutoff)
        val now = System.currentTimeMillis()

        worker.execute {
            val rides = repo.ridesForDay(targetDay)
            val yesterday = repo.ridesForDay(targetDay.minusDays(1))
            val resolver = ReportPlaceResolver(applicationContext, repo.allSpots())
            val report = DayReportCalc.build(
                day = targetDay,
                rides = rides,
                yesterday = yesterday,
                compareUntilMillis = if (isToday) now else null,
                cutoffHour = cutoff,
                pointOf = resolver::resolve
            )
            val rendered = runCatching {
                ReportRenderer.render(report, ReportRenderer.BASE_WIDTH, OsmTileSource(applicationContext))
            }.getOrNull()

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.loadingColumn.visibility = View.GONE
                if (rendered == null) {
                    binding.reportImage.visibility = View.VISIBLE
                    Snackbar.make(binding.root, "리포트를 만들지 못했어요. 다시 열어 주세요.", Snackbar.LENGTH_LONG)
                        .setBackgroundTint(color(com.youngsu.daeriledger.R.color.surface_high))
                        .show()
                    return@runOnUiThread
                }
                bitmap = rendered
                binding.reportImage.setImageBitmap(rendered)
                binding.reportImage.visibility = View.VISIBLE
                binding.reportScroll.scrollTo(0, 0)
            }
        }
    }

    private fun share() {
        val image = bitmap ?: return
        if (!ReportExport.share(this, image, day)) {
            Snackbar.make(binding.root, "공유할 앱을 찾지 못했어요", Snackbar.LENGTH_SHORT)
                .setBackgroundTint(color(com.youngsu.daeriledger.R.color.surface_high))
                .show()
        }
    }

    private fun save() {
        val image = bitmap ?: return
        val where = ReportExport.saveToGallery(this, image, day)
        Snackbar.make(
            binding.root,
            where ?: "저장하지 못했어요 — 저장 공간을 확인해 주세요",
            Snackbar.LENGTH_LONG
        ).setBackgroundTint(color(com.youngsu.daeriledger.R.color.surface_high)).show()
    }
}
