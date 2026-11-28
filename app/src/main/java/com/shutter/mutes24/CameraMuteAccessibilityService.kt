package com.shutter.mutes24

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class CameraMuteAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var cameraManager: CameraManager? = null
    private var keyguardManager: KeyguardManager? = null

    private var foregroundIsCameraWindow = false
    private val activeCameraIds = mutableSetOf<String>()

    private val restoreRunnable = Runnable {
        if (!shouldBeMutedNow()) {
            ShutterController.restoreAudioIfMutedByApp(this)
        }
    }

    private val availabilityCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            super.onCameraUnavailable(cameraId)
            if (!ShutterController.isAutoMuteEnabled(this@CameraMuteAccessibilityService)) return
            if (!ShutterController.isIncludeOtherAppsEnabled(this@CameraMuteAccessibilityService)) return

            // Ignore lock-screen face unlock unless user explicitly opened camera from lock screen
            val isLocked = keyguardManager?.isKeyguardLocked == true
            if (isLocked && !foregroundIsCameraWindow) return

            // Do not mute during active voice/video calls
            if (ShutterController.isInActiveCall(this@CameraMuteAccessibilityService)) return

            activeCameraIds.add(cameraId)
            mainHandler.removeCallbacks(restoreRunnable)
            ShutterController.muteForCamera(this@CameraMuteAccessibilityService)
        }

        override fun onCameraAvailable(cameraId: String) {
            super.onCameraAvailable(cameraId)
            activeCameraIds.remove(cameraId)
            scheduleRestoreIfIdle()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        try {
            cameraManager?.registerAvailabilityCallback(availabilityCallback, mainHandler)
        } catch (_: Throwable) {
            // Ignore if camera service unavailable
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }

        val pkg = event.packageName?.toString() ?: return
        if (pkg in ShutterController.IGNORED_OVERLAY_PACKAGES) {
            return
        }

        val cls = event.className?.toString()
        val includeOthers = ShutterController.isIncludeOtherAppsEnabled(this)
        val isCameraWindow = ShutterController.isCameraActivity(pkg, cls, includeOthers)

        if (!ShutterController.isAutoMuteEnabled(this)) {
            foregroundIsCameraWindow = false
            activeCameraIds.clear()
            mainHandler.removeCallbacks(restoreRunnable)
            ShutterController.restoreAudioIfMutedByApp(this)
            return
        }

        if (isCameraWindow) {
            foregroundIsCameraWindow = true
            mainHandler.removeCallbacks(restoreRunnable)
            if (!ShutterController.isInActiveCall(this)) {
                ShutterController.muteForCamera(this)
            }
        } else {
            foregroundIsCameraWindow = false
            scheduleRestoreIfIdle()
        }
    }

    private fun shouldBeMutedNow(): Boolean {
        if (!ShutterController.isAutoMuteEnabled(this)) return false
        if (foregroundIsCameraWindow) return true
        if (ShutterController.isIncludeOtherAppsEnabled(this) && activeCameraIds.isNotEmpty()) {
            return true
        }
        return false
    }

    private fun scheduleRestoreIfIdle() {
        mainHandler.removeCallbacks(restoreRunnable)
        if (!shouldBeMutedNow()) {
            // 700ms debounce prevents ringer flicker during rear/front/telephoto lens switches
            mainHandler.postDelayed(restoreRunnable, 700L)
        }
    }

    override fun onInterrupt() {
        cleanupAndRestore()
    }

    override fun onDestroy() {
        try {
            cameraManager?.unregisterAvailabilityCallback(availabilityCallback)
        } catch (_: Throwable) {
            // Ignore
        }
        cleanupAndRestore()
        super.onDestroy()
    }

    private fun cleanupAndRestore() {
        foregroundIsCameraWindow = false
        activeCameraIds.clear()
        mainHandler.removeCallbacks(restoreRunnable)
        ShutterController.restoreAudioIfMutedByApp(this)
    }
}
