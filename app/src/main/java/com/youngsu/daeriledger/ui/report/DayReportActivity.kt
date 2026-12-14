package com.youngsu.daeriledger.ui.report

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.snackbar.Snackbar
import com.youngsu.daeriledger.data.LedgerRepository
import com.youngsu.daeriledger.databinding.ActivityDayReportBinding
import com.youngsu.daeriledger.report.DayReportCalc
import com.youngsu.daeriledger.report.KakaoReportShare
import com.youngsu.daeriledger.report.OsmTileSource
import com.youngsu.daeriledger.report.ReportExport
import com.youngsu.daeriledger.report.ReportPlaceResolver
import com.youngsu.daeriledger.report.ReportRenderer
import com.youngsu.daeriledger.report.RouteMapStore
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

        // v1.1.1 — 카드 안 지도 칸을 탭하면 전체화면 동선 지도(확대·이동)를 연다.
        //  지도가 아닌 곳을 누를 때는 스크롤이 그대로 되도록 DOWN 을 소비하지 않는다.
        binding.reportImage.setOnTouchListener { _, event ->
            val image = bitmap ?: return@setOnTouchListener false
            if (binding.reportImage.width <= 0) return@setOnTouchListener false
            val k = binding.reportImage.width.toFloat() / image.width
            val inside = ReportRenderer.mapBounds(image.width)
                .contains(event.x / k, event.y / k)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> inside
                MotionEvent.ACTION_UP -> {
                    if (inside) {
                        startActivity(RouteMapActivity.intent(this, day))
                        true
                    } else {
                        false
                    }
                }
                else -> inside
            }
        }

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
            // 그날 지출 합계도 카드 보조 줄(`실수익 · 팁 · 지출`)에 함께 보여 준다 (v1.1.1)
            val expenses = repo.expensesForDay(targetDay).sumOf { it.amount }
            // v1.1.8 — 콜카드가 읽힌 원문(`경기 고양 덕양구 화정동`)을 함께 넘겨 동명이인(`안산 화정동`)을 가른다
            val resolver = ReportPlaceResolver(
                applicationContext,
                repo.allSpots(),
                callPlaces = repo.callPlacesForRides(rides.map { it.id })
            )
            // v1.1.1 — 출발지를 먼저 찾고, 도착지는 다음 콜 출발지를 힌트로 삼아 동명이인을 걸러 낸다
            resolver.prime(rides, cutoff)
            val report = DayReportCalc.build(
                day = targetDay,
                rides = rides,
                yesterday = yesterday,
                compareUntilMillis = if (isToday) now else null,
                cutoffHour = cutoff,
                expenses = expenses,
                coordsOf = resolver::coordsOf,
                pointOf = resolver::resolve
            )
            // v1.1.2 — 지도 칸을 탭해 열리는 동선 지도가 이 리포트를 그대로 쓰게 남긴다.
            //  (지도 화면에서 지명 변환을 다시 돌리지 않아 바로 뜨게)
            RouteMapStore.put(targetDay, report)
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
        // v1.1.10 — 카톡이 깔려 있으면 **카카오 공식 공유**로 바로 간다. 사용자: `"난 그냥자동으로가길원하는데"`
        //  v1.1.11 — 실패하면 **이유를 한 줄 알려 주고**(`"노란버튼이어딨어?"` 제보) 공유 시트로 물러난다.
        KakaoReportShare.share(this, image, day) { reason ->
            if (reason != null && !isFinishing && !isDestroyed) {
                Toast.makeText(
                    this,
                    "카카오톡 공유 실패 · $reason — 공유창으로 보냅니다",
                    Toast.LENGTH_LONG
                ).show()
            }
            shareSheet(image)
        }
    }

    /** 카카오톡 공유를 못 한 때 — 예전 그대로 안드로이드 공유 시트(카톡·단톡방·드라이브 등)로 보낸다 */
    private fun shareSheet(image: Bitmap) {
        if (isFinishing || isDestroyed) return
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
