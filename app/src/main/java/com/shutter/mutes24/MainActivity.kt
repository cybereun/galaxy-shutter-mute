package com.shutter.mutes24

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    companion object {
        private const val URL_THREADS = "https://www.threads.com/@lebi_cyber"
        private const val URL_BLOG = "https://blog.naver.com/cybereunny"
    }

    private lateinit var tvAppVersion: TextView
    private lateinit var btnSettings: ImageButton
    private lateinit var tvDeviceBadge: TextView
    private lateinit var ivStatusIcon: ImageView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusTitle: TextView
    private lateinit var tvStatusDesc: TextView
    private lateinit var btnPrimaryAction: MaterialButton
    private lateinit var btnOpenCamera: MaterialButton

    private lateinit var switchOtherApps: MaterialSwitch
    private lateinit var switchMuteMedia: MaterialSwitch

    private lateinit var tvSystemUnlockStatus: TextView
    private lateinit var tvAutoServiceStatus: TextView
    private lateinit var tvRingerStatus: TextView
    private lateinit var btnFixPermission: MaterialButton
    private lateinit var cardNotice: MaterialCardView
    private lateinit var tvNoticeText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupListeners()

        tvAppVersion.text = "v${BuildConfig.VERSION_NAME}"
        tvDeviceBadge.text = "${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun bindViews() {
        tvAppVersion = findViewById(R.id.tvAppVersion)
        btnSettings = findViewById(R.id.btnSettings)
        tvDeviceBadge = findViewById(R.id.tvDeviceBadge)
        ivStatusIcon = findViewById(R.id.ivStatusIcon)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvStatusTitle = findViewById(R.id.tvStatusTitle)
        tvStatusDesc = findViewById(R.id.tvStatusDesc)
        btnPrimaryAction = findViewById(R.id.btnPrimaryAction)
        btnOpenCamera = findViewById(R.id.btnOpenCamera)

        switchOtherApps = findViewById(R.id.switchOtherApps)
        switchMuteMedia = findViewById(R.id.switchMuteMedia)

        tvSystemUnlockStatus = findViewById(R.id.tvSystemUnlockStatus)
        tvAutoServiceStatus = findViewById(R.id.tvAutoServiceStatus)
        tvRingerStatus = findViewById(R.id.tvRingerStatus)
        btnFixPermission = findViewById(R.id.btnFixPermission)
        cardNotice = findViewById(R.id.cardNotice)
        tvNoticeText = findViewById(R.id.tvNoticeText)
    }

    private fun setupListeners() {
        btnSettings.setOnClickListener {
            showSettingsSheet()
        }

        btnPrimaryAction.setOnClickListener {
            val a11yEnabled = ShutterController.isAccessibilityServiceEnabled(this)
            val currentlyOn = ShutterController.isAutoMuteEnabled(this)

            if (!currentlyOn) {
                ShutterController.setAutoMuteEnabled(this, true)
                refreshUi()
                if (!a11yEnabled) {
                    showToast("접근성 목록에서 '셔터음 무음'을 한 번만 켜주세요.")
                    openAccessibilitySettings()
                } else {
                    showToast("적용 완료! 이제 카메라 촬영 시 셔터 소리가 나지 않습니다.")
                }
            } else {
                ShutterController.setAutoMuteEnabled(this, false)
                refreshUi()
                showToast("해제되었습니다. 소리 모드에서 기본 셔터음이 다시 울립니다.")
            }
        }

        btnOpenCamera.setOnClickListener {
            openNativeCamera()
        }

        switchOtherApps.setOnCheckedChangeListener { _, isChecked ->
            ShutterController.setIncludeOtherAppsEnabled(this, isChecked)
            refreshStatusCopyOnly()
        }

        switchMuteMedia.setOnCheckedChangeListener { _, isChecked ->
            ShutterController.setMuteMediaVolumeEnabled(this, isChecked)
        }

        btnFixPermission.setOnClickListener {
            openAccessibilitySettings()
        }
    }

    private fun showSettingsSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_settings, null)
        dialog.setContentView(view)

        val tvDialogVersion = view.findViewById<TextView>(R.id.tvDialogVersion)
        val btnLinkThreads = view.findViewById<MaterialButton>(R.id.btnLinkThreads)
        val btnLinkBlog = view.findViewById<MaterialButton>(R.id.btnLinkBlog)
        val progressUpdate = view.findViewById<ProgressBar>(R.id.progressUpdate)
        val tvUpdateStatus = view.findViewById<TextView>(R.id.tvUpdateStatus)
        val btnCheckUpdate = view.findViewById<MaterialButton>(R.id.btnCheckUpdate)

        tvDialogVersion.text = "v${BuildConfig.VERSION_NAME}"
        tvUpdateStatus.text = "현재 버전: v${BuildConfig.VERSION_NAME}"

        btnLinkThreads.setOnClickListener { openUrl(URL_THREADS) }
        btnLinkBlog.setOnClickListener { openUrl(URL_BLOG) }

        var availableRelease: ReleaseInfo? = null
        var downloadedApk: java.io.File? = null
        var busy = false

        fun runUpdateCheck() {
            if (busy) return
            busy = true
            progressUpdate.visibility = View.VISIBLE
            btnCheckUpdate.isEnabled = false
            btnCheckUpdate.text = "최신 버전 확인 중..."
            tvUpdateStatus.text = "GitHub 릴리즈를 확인하고 있습니다..."

            GitHubUpdater.checkLatestRelease { result ->
                if (!dialog.isShowing) return@checkLatestRelease
                busy = false
                progressUpdate.visibility = View.GONE
                btnCheckUpdate.isEnabled = true

                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        availableRelease = result.release
                        val sizeMb = if (result.release.apkSizeBytes > 0) {
                            String.format(" (%.1f MB)", result.release.apkSizeBytes / (1024.0 * 1024.0))
                        } else {
                            ""
                        }
                        tvUpdateStatus.text =
                            "새 버전 v${result.release.versionName}이 있습니다$sizeMb"
                        tvUpdateStatus.setTextColor(
                            ContextCompat.getColor(this, R.color.status_muted_fg)
                        )
                        btnCheckUpdate.text = "v${result.release.versionName} 다운로드 및 설치"
                    }
                    is UpdateCheckResult.UpToDate -> {
                        availableRelease = null
                        tvUpdateStatus.text = "현재 최신 버전입니다 (v${result.latestVersion})"
                        tvUpdateStatus.setTextColor(
                            ContextCompat.getColor(this, R.color.text_primary)
                        )
                        btnCheckUpdate.text = "다시 확인"
                    }
                    is UpdateCheckResult.Error -> {
                        availableRelease = null
                        tvUpdateStatus.text = result.message
                        tvUpdateStatus.setTextColor(
                            ContextCompat.getColor(this, R.color.status_forced_fg)
                        )
                        btnCheckUpdate.text = "다시 확인"
                    }
                }
            }
        }

        btnCheckUpdate.setOnClickListener {
            if (busy) return@setOnClickListener
            val existingApk = downloadedApk
            if (existingApk != null && existingApk.exists()) {
                val started = GitHubUpdater.triggerApkInstall(this, existingApk)
                if (!started) {
                    showToast("'출처를 알 수 없는 앱 설치'를 허용한 뒤 다시 눌러주세요.")
                }
                return@setOnClickListener
            }

            val release = availableRelease
            if (release == null) {
                runUpdateCheck()
            } else {
                busy = true
                progressUpdate.visibility = View.VISIBLE
                btnCheckUpdate.isEnabled = false
                btnCheckUpdate.text = "다운로드 중... 0%"
                tvUpdateStatus.text = "v${release.versionName} APK를 내려받고 있습니다..."

                GitHubUpdater.downloadAndInstall(
                    context = this,
                    release = release,
                    onProgress = { pct ->
                        if (dialog.isShowing) {
                            btnCheckUpdate.text = "다운로드 중... $pct%"
                        }
                    },
                    onComplete = { res ->
                        if (!dialog.isShowing) return@downloadAndInstall
                        busy = false
                        progressUpdate.visibility = View.GONE
                        btnCheckUpdate.isEnabled = true

                        res.onSuccess { apkFile ->
                            downloadedApk = apkFile
                            btnCheckUpdate.text = "설치 화면 열기"
                            tvUpdateStatus.text = "다운로드 완료! 설치를 진행해 주세요."
                            val started = GitHubUpdater.triggerApkInstall(this, apkFile)
                            if (!started) {
                                showToast("'출처를 알 수 없는 앱 설치'를 허용한 뒤 다시 눌러주세요.")
                            }
                        }.onFailure { err ->
                            btnCheckUpdate.text = "다시 다운로드"
                            tvUpdateStatus.text =
                                "다운로드 오류: ${err.localizedMessage ?: "알 수 없는 오류"}"
                            if (release.htmlUrl.isNotBlank()) {
                                openUrl(release.htmlUrl)
                            }
                        }
                    }
                )
            }
        }

        dialog.show()
    }

    private fun refreshUi() {
        val unlocked = ShutterController.isSystemForcedSoundUnlocked(this)
        val a11yEnabled = ShutterController.isAccessibilityServiceEnabled(this)
        val includeOthers = ShutterController.isIncludeOtherAppsEnabled(this)
        val muteMedia = ShutterController.isMuteMediaVolumeEnabled(this)

        if (switchOtherApps.isChecked != includeOthers) {
            switchOtherApps.isChecked = includeOthers
        }
        if (switchMuteMedia.isChecked != muteMedia) {
            switchMuteMedia.isChecked = muteMedia
        }

        refreshStatusCopyOnly()

        if (unlocked) {
            tvSystemUnlockStatus.text = "해제 완료 (정상)"
            tvSystemUnlockStatus.setTextColor(ContextCompat.getColor(this, R.color.status_muted_fg))
        } else {
            tvSystemUnlockStatus.text =
                "강제 셔터음 켜짐 (값: ${ShutterController.getRawSystemKeyValue(this)})"
            tvSystemUnlockStatus.setTextColor(ContextCompat.getColor(this, R.color.status_forced_fg))
        }

        if (a11yEnabled) {
            tvAutoServiceStatus.text = if (includeOthers) {
                "작동 중 (기본 카메라 + 카톡·모든 앱)"
            } else {
                "작동 중 (삼성 기본 카메라)"
            }
            tvAutoServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_muted_fg))
            btnFixPermission.visibility = View.GONE
        } else {
            tvAutoServiceStatus.text = "꺼져 있음"
            tvAutoServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_forced_fg))
            btnFixPermission.visibility = View.VISIBLE
        }

        tvRingerStatus.text = ShutterController.getRingerModeLabel(this)

        if (!unlocked) {
            cardNotice.visibility = View.VISIBLE
            tvNoticeText.text =
                "삼성 소프트웨어 업데이트 등으로 강제 셔터음이 다시 켜졌습니다. PC에 USB로 연결해 한 번만 다시 초기화하면 계속 사용할 수 있습니다."
        } else {
            cardNotice.visibility = View.GONE
        }
    }

    private fun refreshStatusCopyOnly() {
        val unlocked = ShutterController.isSystemForcedSoundUnlocked(this)
        val a11yEnabled = ShutterController.isAccessibilityServiceEnabled(this)
        val autoMuteOn = ShutterController.isAutoMuteEnabled(this)
        val includeOthers = ShutterController.isIncludeOtherAppsEnabled(this)
        val fullyActive = unlocked && a11yEnabled && autoMuteOn

        if (fullyActive) {
            ivStatusIcon.setImageResource(R.drawable.ic_camera_mute)
            ivStatusIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_muted_fg))
            tvStatusBadge.text = if (includeOthers) "모든 앱 무음 적용됨" else "기본 카메라 무음 적용됨"
            tvStatusBadge.setTextColor(ContextCompat.getColor(this, R.color.status_muted_fg))
            tvStatusBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_muted_bg))
            tvStatusTitle.text = "카메라 셔터음 무음 작동 중"
            tvStatusDesc.text = if (includeOthers) {
                "기본 카메라뿐 아니라 카카오톡·인스타그램·QR 스캔 등 카메라가 켜지는 모든 앱에서 자동으로 무음 처리되고, 닫으면 원래 소리로 복원됩니다."
            } else {
                "평소 벨소리 모드여도 삼성 기본 카메라를 열면 자동으로 무음이 되고, 카메라를 닫으면 원래 소리로 돌아옵니다."
            }

            btnPrimaryAction.text = "해제 (셔터음 다시 켜기)"
            btnPrimaryAction.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.button_restore_bg))
            btnPrimaryAction.setTextColor(ContextCompat.getColor(this, R.color.button_restore_fg))
        } else if (autoMuteOn && unlocked && !a11yEnabled) {
            ivStatusIcon.setImageResource(R.drawable.ic_camera_mute)
            ivStatusIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_muted_fg))
            tvStatusBadge.text = "진동/무음 모드에서 무음"
            tvStatusBadge.setTextColor(ContextCompat.getColor(this, R.color.status_muted_fg))
            tvStatusBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_muted_bg))
            tvStatusTitle.text = "셔터음 강제 해제됨"
            tvStatusDesc.text =
                "진동/무음 모드에서는 이미 소리가 나지 않습니다. 소리 모드에서도 자동 무음으로 쓰려면 아래 '자동 무음 켜기'를 눌러주세요."

            btnPrimaryAction.text = "적용 해제"
            btnPrimaryAction.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.button_restore_bg))
            btnPrimaryAction.setTextColor(ContextCompat.getColor(this, R.color.button_restore_fg))
        } else {
            ivStatusIcon.setImageResource(R.drawable.ic_camera_sound)
            ivStatusIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_forced_fg))
            tvStatusBadge.text = if (autoMuteOn) "준비 필요" else "무음 꺼짐"
            tvStatusBadge.setTextColor(ContextCompat.getColor(this, R.color.status_forced_fg))
            tvStatusBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_forced_bg))
            tvStatusTitle.text = "셔터음 무음이 꺼져 있습니다"
            tvStatusDesc.text =
                "아래 '적용' 버튼을 한 번 누르면 기본 카메라 및 카카오톡 등 촬영 시 셔터 소리가 나지 않도록 바로 적용됩니다."

            btnPrimaryAction.text = "적용 (셔터음 끄기)"
            btnPrimaryAction.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_primary))
            btnPrimaryAction.setTextColor(ContextCompat.getColor(this, R.color.white))
        }

        if (a11yEnabled) {
            tvAutoServiceStatus.text = if (includeOthers) {
                "작동 중 (기본 카메라 + 카톡·모든 앱)"
            } else {
                "작동 중 (삼성 기본 카메라)"
            }
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            showToast("링크를 열 수 없습니다.")
        }
    }

    private fun openNativeCamera() {
        val samsungCamera = packageManager.getLaunchIntentForPackage("com.sec.android.app.camera")
        if (samsungCamera != null) {
            startActivity(samsungCamera)
            return
        }
        try {
            startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        } catch (_: Throwable) {
            showToast("카메라 앱을 열 수 없습니다.")
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Throwable) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
