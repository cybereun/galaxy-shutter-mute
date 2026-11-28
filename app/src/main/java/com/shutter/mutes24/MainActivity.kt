package com.shutter.mutes24

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    companion object {
        private const val URL_THREADS = "https://www.threads.com/@lebi_cyber"
        private const val URL_BLOG = "https://blog.naver.com/cybereunny"
        private const val TAB_SETUP = 0
        private const val TAB_MAIN = 1
    }

    private val bgExecutor = Executors.newSingleThreadExecutor()

    private lateinit var tvAppVersion: TextView
    private lateinit var btnSettings: ImageButton
    private lateinit var tabSetup: MaterialButton
    private lateinit var tabMain: MaterialButton
    private lateinit var panelSetup: LinearLayout
    private lateinit var panelMain: LinearLayout

    // Tab 1 (Setup / Wireless Debugging)
    private lateinit var tvSetupBadge: TextView
    private lateinit var tvSetupHeadline: TextView
    private lateinit var btnStartWirelessPairing: MaterialButton
    private lateinit var btnQuickConnectUnlock: MaterialButton
    private lateinit var layoutSetupProgress: LinearLayout
    private lateinit var tvSetupProgressMsg: TextView
    private lateinit var tvDiscoveredPort: TextView
    private lateinit var etPairingPort: TextInputEditText
    private lateinit var etPairingCode: TextInputEditText
    private lateinit var btnManualPairUnlock: MaterialButton
    private lateinit var btnRestoreSystemForced: MaterialButton

    // Tab 2 (Main Shutter Mute)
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
    private lateinit var btnGoSetupTab: MaterialButton
    private lateinit var tvAutoServiceStatus: TextView
    private lateinit var btnFixPermission: MaterialButton
    private lateinit var tvRingerStatus: TextView

    private var currentTab = TAB_MAIN
    private var adbBusy = false

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Proceed whether granted or not (manual code entry always works as fallback)
        launchWirelessPairingFlow()
    }

    private val pairingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WirelessPairingService.ACTION_PORT_DISCOVERED -> {
                    val port = intent.getIntExtra(WirelessPairingService.EXTRA_PORT, -1)
                    if (port > 0) {
                        etPairingPort.setText(port.toString())
                        tvDiscoveredPort.text = "✓ 페어링 포트($port) 자동 감지됨! 6자리 코드만 입력하세요."
                        tvDiscoveredPort.setTextColor(
                            ContextCompat.getColor(this@MainActivity, R.color.status_muted_fg)
                        )
                    }
                }
                WirelessPairingService.ACTION_UNLOCK_RESULT -> {
                    val success = intent.getBooleanExtra(WirelessPairingService.EXTRA_SUCCESS, false)
                    val msg = intent.getStringExtra(WirelessPairingService.EXTRA_MESSAGE) ?: ""
                    setSetupBusy(false, "")
                    refreshUi()
                    if (msg.isNotBlank()) showToast(msg)
                    if (success) {
                        selectTab(TAB_MAIN)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupListeners()

        tvAppVersion.text = "v${BuildConfig.VERSION_NAME}"
        tvDeviceBadge.text = "${Build.MODEL} · Android ${Build.VERSION.RELEASE}"

        // Smart default tab: if unlocked go straight to Tab 2; if first time go to Tab 1
        val initialTab = if (ShutterController.isSystemForcedSoundUnlocked(this)) TAB_MAIN else TAB_SETUP
        selectTab(initialTab)
        refreshUi()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(WirelessPairingService.ACTION_PORT_DISCOVERED)
            addAction(WirelessPairingService.ACTION_UNLOCK_RESULT)
        }
        ContextCompat.registerReceiver(
            this,
            pairingReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStop() {
        try {
            unregisterReceiver(pairingReceiver)
        } catch (_: Throwable) {
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun bindViews() {
        tvAppVersion = findViewById(R.id.tvAppVersion)
        btnSettings = findViewById(R.id.btnSettings)
        tabSetup = findViewById(R.id.tabSetup)
        tabMain = findViewById(R.id.tabMain)
        panelSetup = findViewById(R.id.panelSetup)
        panelMain = findViewById(R.id.panelMain)

        tvSetupBadge = findViewById(R.id.tvSetupBadge)
        tvSetupHeadline = findViewById(R.id.tvSetupHeadline)
        btnStartWirelessPairing = findViewById(R.id.btnStartWirelessPairing)
        btnQuickConnectUnlock = findViewById(R.id.btnQuickConnectUnlock)
        layoutSetupProgress = findViewById(R.id.layoutSetupProgress)
        tvSetupProgressMsg = findViewById(R.id.tvSetupProgressMsg)
        tvDiscoveredPort = findViewById(R.id.tvDiscoveredPort)
        etPairingPort = findViewById(R.id.etPairingPort)
        etPairingCode = findViewById(R.id.etPairingCode)
        btnManualPairUnlock = findViewById(R.id.btnManualPairUnlock)
        btnRestoreSystemForced = findViewById(R.id.btnRestoreSystemForced)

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
        btnGoSetupTab = findViewById(R.id.btnGoSetupTab)
        tvAutoServiceStatus = findViewById(R.id.tvAutoServiceStatus)
        btnFixPermission = findViewById(R.id.btnFixPermission)
        tvRingerStatus = findViewById(R.id.tvRingerStatus)
    }

    private fun setupListeners() {
        btnSettings.setOnClickListener { showSettingsSheet() }
        tabSetup.setOnClickListener { selectTab(TAB_SETUP) }
        tabMain.setOnClickListener { selectTab(TAB_MAIN) }
        btnGoSetupTab.setOnClickListener { selectTab(TAB_SETUP) }

        // Tab 1: Start wireless pairing notification + open Wireless Debugging
        btnStartWirelessPairing.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchWirelessPairingFlow()
            }
        }

        // Tab 1: Already paired quick unlock
        btnQuickConnectUnlock.setOnClickListener {
            if (adbBusy) return@setOnClickListener
            setSetupBusy(true, "무선 디버깅에 자동 연결하여 잠금을 해제하는 중...")
            bgExecutor.execute {
                val res = LocalAdbManager.getInstance(applicationContext)
                    .connectAndUnlock(applicationContext)
                runOnUiThread {
                    setSetupBusy(false, "")
                    refreshUi()
                    res.onSuccess { msg ->
                        showToast(msg)
                        selectTab(TAB_MAIN)
                    }.onFailure { err ->
                        showToast(err.localizedMessage ?: "무선 디버깅 연결에 실패했습니다.")
                    }
                }
            }
        }

        // Tab 1: Manual port + 6-digit code pairing
        btnManualPairUnlock.setOnClickListener {
            if (adbBusy) return@setOnClickListener
            val port = etPairingPort.text?.toString()?.trim()?.toIntOrNull()
            val code = etPairingCode.text?.toString()?.trim().orEmpty()
            if (port == null || port !in 1..65535) {
                showToast("무선 디버깅 페어링 포트 번호를 입력해 주세요.")
                return@setOnClickListener
            }
            if (code.filter { it.isDigit() }.length != 6) {
                showToast("6자리 페어링 코드를 정확히 입력해 주세요.")
                return@setOnClickListener
            }

            setSetupBusy(true, "페어링 및 잠금 해제 진행 중...")
            bgExecutor.execute {
                val host = WirelessPairingService.lastDiscoveredHost.ifBlank { "127.0.0.1" }
                val res = LocalAdbManager.getInstance(applicationContext)
                    .pairAndUnlock(applicationContext, host, port, code)
                runOnUiThread {
                    setSetupBusy(false, "")
                    refreshUi()
                    res.onSuccess { msg ->
                        WirelessPairingService.stop(this)
                        showToast(msg)
                        selectTab(TAB_MAIN)
                    }.onFailure { err ->
                        showToast(err.localizedMessage ?: "페어링에 실패했습니다.")
                    }
                }
            }
        }

        // Tab 1: Restore factory forced shutter sound
        btnRestoreSystemForced.setOnClickListener {
            if (adbBusy) return@setOnClickListener
            setSetupBusy(true, "강제 셔터음을 기본값으로 복원하는 중...")
            bgExecutor.execute {
                val res = LocalAdbManager.getInstance(applicationContext)
                    .connectAndRestore(applicationContext)
                runOnUiThread {
                    setSetupBusy(false, "")
                    refreshUi()
                    res.onSuccess { showToast(it) }
                        .onFailure {
                            showToast(
                                it.localizedMessage
                                    ?: "복원하려면 무선 디버깅이 켜져 있어야 합니다."
                            )
                        }
                }
            }
        }

        // Tab 2: Primary 1-tap apply / release
        btnPrimaryAction.setOnClickListener {
            if (!ShutterController.isSystemForcedSoundUnlocked(this)) {
                showToast("먼저 '1. 초기 설정' 탭에서 최초 1회 잠금 해제를 진행해 주세요.")
                selectTab(TAB_SETUP)
                return@setOnClickListener
            }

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

        btnOpenCamera.setOnClickListener { openNativeCamera() }

        switchOtherApps.setOnCheckedChangeListener { _, isChecked ->
            ShutterController.setIncludeOtherAppsEnabled(this, isChecked)
            refreshStatusCopyOnly()
        }

        switchMuteMedia.setOnCheckedChangeListener { _, isChecked ->
            ShutterController.setMuteMediaVolumeEnabled(this, isChecked)
        }

        btnFixPermission.setOnClickListener { openAccessibilitySettings() }
    }

    private fun selectTab(tab: Int) {
        currentTab = tab
        panelSetup.visibility = if (tab == TAB_SETUP) View.VISIBLE else View.GONE
        panelMain.visibility = if (tab == TAB_MAIN) View.VISIBLE else View.GONE

        val activeBg = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_primary))
        val activeFg = ContextCompat.getColor(this, R.color.white)
        val inactiveBg = ColorStateList.valueOf(ContextCompat.getColor(this, android.R.color.transparent))
        val inactiveFg = ContextCompat.getColor(this, R.color.text_secondary)

        if (tab == TAB_SETUP) {
            tabSetup.backgroundTintList = activeBg
            tabSetup.setTextColor(activeFg)
            tabMain.backgroundTintList = inactiveBg
            tabMain.setTextColor(inactiveFg)
        } else {
            tabMain.backgroundTintList = activeBg
            tabMain.setTextColor(activeFg)
            tabSetup.backgroundTintList = inactiveBg
            tabSetup.setTextColor(inactiveFg)
        }
    }

    private fun launchWirelessPairingFlow() {
        WirelessPairingService.start(this)
        showToast("무선 디버깅을 켜고 '페어링 코드로 기기 페어링'을 누른 뒤 상단 알림에 6자리 코드를 입력하세요.")
        openDeveloperOptions()
    }

    private fun setSetupBusy(busy: Boolean, message: String) {
        adbBusy = busy
        btnStartWirelessPairing.isEnabled = !busy
        btnQuickConnectUnlock.isEnabled = !busy
        btnManualPairUnlock.isEnabled = !busy
        btnRestoreSystemForced.isEnabled = !busy
        layoutSetupProgress.visibility = if (busy) View.VISIBLE else View.GONE
        tvSetupProgressMsg.text = message
    }

    private fun refreshUi() {
        val unlocked = ShutterController.isSystemForcedSoundUnlocked(this)
        val a11yEnabled = ShutterController.isAccessibilityServiceEnabled(this)
        val includeOthers = ShutterController.isIncludeOtherAppsEnabled(this)
        val muteMedia = ShutterController.isMuteMediaVolumeEnabled(this)

        // Tab 1 Status
        if (unlocked) {
            tvSetupBadge.text = "✓ 초기 설정 완료"
            tvSetupBadge.setTextColor(ContextCompat.getColor(this, R.color.status_muted_fg))
            tvSetupBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_muted_bg))
            tvSetupHeadline.text = "잠금 해제가 이미 완료되었습니다"
            tabSetup.text = "1. 초기 설정 ✓"
        } else {
            tvSetupBadge.text = "최초 1회 필요"
            tvSetupBadge.setTextColor(ContextCompat.getColor(this, R.color.status_forced_fg))
            tvSetupBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_forced_bg))
            tvSetupHeadline.text = "PC 없이 10초 만에 강제 셔터음 해제"
            tabSetup.text = "1. 초기 설정"
        }

        if (WirelessPairingService.lastDiscoveredPort > 0 && etPairingPort.text.isNullOrBlank()) {
            etPairingPort.setText(WirelessPairingService.lastDiscoveredPort.toString())
        }

        // Tab 2 Switches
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
            btnGoSetupTab.visibility = View.GONE
        } else {
            tvSystemUnlockStatus.text =
                "잠금 해제 필요 (값: ${ShutterController.getRawSystemKeyValue(this)})"
            tvSystemUnlockStatus.setTextColor(ContextCompat.getColor(this, R.color.status_forced_fg))
            btnGoSetupTab.visibility = View.VISIBLE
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
    }

    private fun refreshStatusCopyOnly() {
        val unlocked = ShutterController.isSystemForcedSoundUnlocked(this)
        val a11yEnabled = ShutterController.isAccessibilityServiceEnabled(this)
        val autoMuteOn = ShutterController.isAutoMuteEnabled(this)
        val includeOthers = ShutterController.isIncludeOtherAppsEnabled(this)
        val fullyActive = unlocked && a11yEnabled && autoMuteOn

        if (!unlocked) {
            ivStatusIcon.setImageResource(R.drawable.ic_camera_sound)
            ivStatusIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_forced_fg))
            tvStatusBadge.text = "초기 설정 필요"
            tvStatusBadge.setTextColor(ContextCompat.getColor(this, R.color.status_forced_fg))
            tvStatusBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_forced_bg))
            tvStatusTitle.text = "최초 1회 잠금 해제가 필요합니다"
            tvStatusDesc.text =
                "아래 버튼을 눌러 '1. 초기 설정' 탭에서 무선 디버깅으로 한 번만 해제하면 평생 버튼 한 번으로 사용할 수 있습니다."
            btnPrimaryAction.text = "1. 초기 설정 하러 가기"
            btnPrimaryAction.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_primary))
            btnPrimaryAction.setTextColor(ContextCompat.getColor(this, R.color.white))
        } else if (fullyActive) {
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
        } else if (autoMuteOn && !a11yEnabled) {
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
            tvStatusBadge.text = "무음 꺼짐"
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
        var downloadedApk: File? = null
        var busy = false

        fun runUpdateCheck() {
            if (busy) return
            busy = true
            progressUpdate.visibility = View.VISIBLE
            btnCheckUpdate.isEnabled = false
            btnCheckUpdate.text = "최신 버전 확인 중..."
            tvUpdateStatus.text = "최신 버전을 확인하고 있습니다..."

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

    private fun openDeveloperOptions() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
                showToast("소프트웨어 정보 → 빌드번호를 7번 눌러 개발자 옵션을 켜주세요.")
            } catch (_: Throwable) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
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
