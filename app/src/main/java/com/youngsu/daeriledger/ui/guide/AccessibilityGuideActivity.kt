package com.youngsu.daeriledger.ui.guide

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.youngsu.daeriledger.auto.AutoPermissions
import com.youngsu.daeriledger.databinding.ActivityAccessibilityGuideBinding
import com.youngsu.daeriledger.settings.AppSettings
import com.youngsu.daeriledger.databinding.ActivityAccessibilityGuideBinding as GuideBinding

/**
 * **접근성 권한 첫 실행 안내** — Pro 기능(콜 화면 자동 기록)이 `대리장부` 한 앱으로 합쳐지면서,
 * 처음 앱을 열었을 때 무엇을 왜 읽는지 먼저 설명하고 사용자가 직접 켜도록 안내한다.
 *
 * 앱이 대신 켤 수 없는 권한이라 여기서는 **설명 + 설정 화면 이동**까지만 한다.
 * `나중에 하기` 를 눌러도 앱의 나머지 기능(장부·달력·통계)은 그대로 쓸 수 있다.
 * 설정 화면의 `접근성 설정 방법 보기` 로 언제든 다시 열 수 있다.
 */
class AccessibilityGuideActivity : AppCompatActivity() {

    companion object {
        fun intent(context: Context): Intent = Intent(context, AccessibilityGuideActivity::class.java)
    }

    private lateinit var binding: GuideBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAccessibilityGuideBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        AppSettings.get(this).accessibilityGuideShown = true

        binding.openSettingsButton.setOnClickListener {
            AutoPermissions.openAccessibilitySettings(this)
            finish()
        }
        binding.laterButton.setOnClickListener { finish() }
        binding.restrictedSettingsHelp.setOnClickListener { showRestrictedSettingsHelp() }
    }

    /** Android 13~15 에서 APK 로 직접 설치했을 때 — `제한된 설정 허용` 안내 */
    private fun showRestrictedSettingsHelp() {
        MaterialAlertDialogBuilder(this)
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
            .setPositiveButton("앱 정보 열기") { _, _ -> AutoPermissions.openAppDetails(this) }
            .show()
    }
}
