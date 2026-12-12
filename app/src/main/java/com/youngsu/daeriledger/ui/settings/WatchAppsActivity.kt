package com.youngsu.daeriledger.ui.settings

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.youngsu.daeriledger.R
import com.youngsu.daeriledger.auto.CallPrograms
import com.youngsu.daeriledger.databinding.ActivityWatchAppsBinding
import com.youngsu.daeriledger.databinding.ItemWatchAppBinding
import com.youngsu.daeriledger.databinding.ItemWatchHeaderBinding
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.ui.StickerSetup
import com.youngsu.daeriledger.ui.StickerToggle
import com.youngsu.daeriledger.util.toast

/**
 * **스티커 앱 고르기** — 화면에 플로팅 아이콘으로 띄울 앱을 고른다.
 *
 * v1.0.43 에서 콜 감지 목록과 스티커 목록을 갈랐고, **v1.0.44 에서 `콜 감지 앱 고르기` 를 없앴다.**
 * 대리 콜 앱은 이름·패키지로 모두 자동 감지하므로([CallPrograms.looksLikeCallApp]) 이 화면은
 * 스티커 목록(`stickerApps`)만 다룬다. 내비·음악·카톡 같은 일반 앱도 자유롭게 넣고 뺄 수 있다.
 *
 * - `[추가]`/`[제거]` 는 `stickerApps` 만 바꾼다 — 콜 감지와는 무관하다
 * - 대리장부 가족 앱(`com.youngsu.*`)은 목록에 올리지 않는다 (스티커로도 띄우지 않는다)
 *
 * **v1.1.1 — 처음 켜는 안내 모드.** 홈 칩·설정에서 스티커를 처음 켜면 이 화면이 안내 모드로 열린다
 * ([EXTRA_ONBOARDING]). 그때는 아래에 `스티커 켜기 · N개` 단추가 생기고, 고른 앱이 하나라도 있으면
 * 단추 하나로 스티커가 켜지고 화면이 닫힌다 — 다시 설정으로 돌아가 한 번 더 누를 필요가 없다.
 *
 * **v1.1.4 — 목록은 `AndroidManifest.xml` 의 `<queries>` 에 적은 앱만 보인다.**
 * `QUERY_ALL_PACKAGES`(설치된 앱 전체 조회)를 Google Play 정책 때문에 없애서, 이제 시스템은
 * 매니페스트에 이름을 적어 둔 앱만 `getInstalledApplications` 결과에 넣어 준다.
 * 그래서 이 화면에는 대리 콜 앱과 내비·지도·카톡·음악처럼 운전 중에 스티커로 띄우는 앱만 나온다.
 * 새 앱을 넣으려면 매니페스트 `<queries>` 에 `<package android:name="…" />` 한 줄을 더한다.
 */
class WatchAppsActivity : AppCompatActivity() {

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_APP = 1

        /** 처음 켜는 안내 모드로 열기 — 고르고 `스티커 켜기` 단추로 바로 켠다 (v1.1.1) */
        private const val EXTRA_ONBOARDING = "sticker_onboarding"

        /** 스티커 앱 고르기 — `FloatingIconService` 가 이 목록(`stickerApps`)만 본다 */
        fun stickerIntent(context: android.content.Context): Intent =
            Intent(context, WatchAppsActivity::class.java)

        /** 처음 켜는 안내 모드 — 원하는 앱만 고르고 바로 스티커를 켠다 */
        fun onboardingIntent(context: android.content.Context): Intent =
            stickerIntent(context).putExtra(EXTRA_ONBOARDING, true)

        /** 예전 이름 — 이제 스티커 앱 고르기 하나뿐이라 같은 화면을 연다 */
        fun intent(context: android.content.Context): Intent = stickerIntent(context)
    }

    private lateinit var binding: ActivityWatchAppsBinding
    private lateinit var settings: AppSettings
    private val adapter = AppsAdapter(
        onAdd = { app -> add(app) },
        onRemove = { app -> remove(app) }
    )

    private var allApps: List<InstalledApp> = emptyList()

    /** 처음 켜는 안내 모드인지 — 아래 `스티커 켜기` 단추를 보여 준다 (v1.1.1) */
    private var onboarding = false

    /** 설치된 앱 하나 — 아이콘은 그릴 때 읽는다 (목록이 커도 느려지지 않게) */
    data class InstalledApp(
        val packageName: String,
        val label: String,
        val system: Boolean
    )

    /** 목록 한 줄 — 구역 제목이거나 앱 하나 */
    private data class PickerRow(
        val header: String? = null,
        val app: InstalledApp? = null,
        val selected: Boolean = false
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWatchAppsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        settings = AppSettings.get(this)
        onboarding = intent.getBooleanExtra(EXTRA_ONBOARDING, false)
        binding.screenTitle.text = "스티커 앱 고르기"
        binding.screenSubtitle.text = if (onboarding) {
            "띄울 앱을 고르고 아래 `스티커 켜기` 를 누르세요 · 콜 감지와 따로예요"
        } else {
            "띄울 앱을 고르세요 — 대리·내비·지도·카톡·음악 앱 · 콜 감지와 따로예요"
        }
        binding.onboardingButton.visibility = if (onboarding) View.VISIBLE else View.GONE
        binding.onboardingButton.setOnClickListener { finishOnboarding() }

        binding.appsRecycler.layoutManager = LinearLayoutManager(this)
        binding.appsRecycler.adapter = adapter
        binding.backButton.setOnClickListener { finish() }
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh(true)
        })

        allApps = loadInstalledApps()
        // v1.0.43 — 스티커 목록을 처음 열 때, 예전 버전에서 떠 있던 스티커(콜 감지 목록과 같았다)를 그대로 넘겨받는다
        settings.migrateStickerAppsOnce(
            allApps.filter { settings.legacyWatchedForSticker(it.packageName, it.label) }
                .map { it.packageName }
                .toSet()
        )
        refresh(true)
    }

    override fun onPause() {
        super.onPause()
        // 스티커 앱을 고르고 나오면 떠 있는 스티커도 새 목록으로 다시 그린다
        com.youngsu.daeriledger.overlay.FloatingIconService.refresh(this)
    }

    private fun loadInstalledApps(): List<InstalledApp> {
        val pm = packageManager
        // v1.1.4 — QUERY_ALL_PACKAGES 없이도 `<queries>` 에 이름을 적은 앱은 여기 들어온다.
        //  시스템은 매니페스트에 선언한 앱만 돌려주므로, 목록이 비어도 크래시 없이 빈 목록으로 둔다.
        val apps = runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .asSequence()
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                // 대리장부 가족 앱은 스티커 목록에도 올리지 않는다 — 골라도 띄우지 않는다.
                // 콜 감지와 달리 내비·음악·카톡 같은 일반 앱은 일부러 넣는 곳이라 거르지 않는다.
                .filterNot { CallPrograms.isOwnApp(it.packageName) }
                .map { info ->
                    InstalledApp(
                        packageName = info.packageName,
                        label = runCatching { pm.getApplicationLabel(info).toString() }
                            .getOrDefault(info.packageName),
                        system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    )
                }
                .toList()
        }.getOrDefault(emptyList())
        return apps.sortedWith(compareBy({ it.system }, { it.label }))
    }

    /**
     * 처음 켜는 안내 모드의 `스티커 켜기` — 고른 앱으로 스티커를 바로 켜고 화면을 닫는다 (v1.1.1).
     * `다른 앱 위에 표시` 권한이 없으면 그 설정 화면을 열어 두고 닫는다 — 허용하고 돌아오면 스티커가 뜬다.
     */
    private fun finishOnboarding() {
        if (!StickerSetup.canTurnOn(settings.stickerApps.size)) {
            toast("스티커로 띄울 앱을 하나 이상 골라 주세요")
            return
        }
        StickerToggle.enable(this, settings)
        setResult(RESULT_OK)
        finish()
    }

    private fun add(app: InstalledApp) {
        settings.stickerApps = settings.stickerApps + app.packageName
        refresh()
    }

    private fun remove(app: InstalledApp) {
        settings.stickerApps = settings.stickerApps - app.packageName
        refresh()
    }

    /**
     * 목록 다시 그리기.
     * @param rebuild 설치 앱 목록까지 다시 읽을지 (검색어가 바뀌면 이름만 거르면 되므로 false)
     */
    private fun refresh(rebuild: Boolean = false) {
        if (rebuild && allApps.isEmpty()) allApps = loadInstalledApps()
        val query = binding.searchInput.text?.toString().orEmpty().trim()
        val installed = allApps.filter {
            query.isEmpty() || it.label.contains(query, true) || it.packageName.contains(query, true)
        }
        val selected = installed.filter { settings.isStickerApp(it.packageName, it.label) }
        val others = installed.filterNot { settings.isStickerApp(it.packageName, it.label) }

        binding.summaryText.text = "스티커 앱 ${selected.size}개 · 전체 ${installed.size}개"
        if (onboarding) {
            val picked = settings.stickerApps.size
            binding.onboardingButton.text = StickerSetup.confirmLabel(picked)
            binding.onboardingButton.isEnabled = StickerSetup.canTurnOn(picked)
            binding.onboardingButton.alpha = if (StickerSetup.canTurnOn(picked)) 1f else 0.5f
        }
        adapter.submit(selected, others)
    }

    private inner class AppsAdapter(
        private val onAdd: (InstalledApp) -> Unit,
        private val onRemove: (InstalledApp) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var rows: List<PickerRow> = emptyList()

        fun submit(selected: List<InstalledApp>, others: List<InstalledApp>) {
            val list = ArrayList<PickerRow>()
            list.add(PickerRow(header = "스티커 앱 (${selected.size})"))
            if (selected.isEmpty()) list.add(PickerRow(header = "  아직 고른 앱이 없어요 — 아래에서 추가하세요"))
            selected.forEach { list.add(PickerRow(app = it, selected = true)) }
            list.add(PickerRow(header = "고를 수 있는 앱"))
            others.forEach { list.add(PickerRow(app = it, selected = false)) }
            if (others.isEmpty() && selected.isEmpty()) {
                list.add(
                    PickerRow(
                        header = "  지금은 보이는 앱이 없어요 — 대리·내비 앱을 설치하면 여기에 나와요"
                    )
                )
            }
            rows = list
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = rows.size

        override fun getItemViewType(position: Int): Int = if (rows[position].header != null) TYPE_HEADER else TYPE_APP

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_HEADER) {
                HeaderHolder(ItemWatchHeaderBinding.inflate(inflater, parent, false))
            } else {
                AppHolder(ItemWatchAppBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            if (holder is HeaderHolder) {
                holder.bind(row.header.orEmpty())
                return
            }
            holder as AppHolder
            val app = row.app ?: return
            holder.bind(app, row.selected, onAdd, onRemove)
        }
    }

    private class HeaderHolder(private val b: ItemWatchHeaderBinding) :
        RecyclerView.ViewHolder(b.root) {
        fun bind(text: String) {
            b.headerText.text = text
        }
    }

    private inner class AppHolder(private val b: ItemWatchAppBinding) :
        RecyclerView.ViewHolder(b.root) {

        fun bind(
            app: InstalledApp,
            selected: Boolean,
            onAdd: (InstalledApp) -> Unit,
            onRemove: (InstalledApp) -> Unit
        ) {
            val context = b.root.context
            b.appName.text = app.label
            b.appPackage.text = app.packageName
            b.appAction.text = if (selected) "제거" else "추가"
            b.appAction.setTextColor(
                if (selected) context.getColor(R.color.text_secondary) else context.getColor(R.color.accent)
            )
            b.appAction.setBackgroundResource(if (selected) R.drawable.bg_pill else R.drawable.bg_pill_accent)
            b.appAction.setOnClickListener {
                if (selected) onRemove(app) else onAdd(app)
            }

            b.appIcon.setImageDrawable(iconFor(context, app.packageName))
        }

        private fun iconFor(context: android.content.Context, packageName: String): Drawable? =
            runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
    }
}
