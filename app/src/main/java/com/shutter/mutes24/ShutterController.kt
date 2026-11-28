package com.shutter.mutes24

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.text.TextUtils

object ShutterController {

    const val SETTING_KEY = "csc_pref_camera_forced_shuttersound_key"
    private const val PREFS_NAME = "shutter_mute_prefs"
    private const val KEY_AUTO_MUTE_ENABLED = "auto_mute_enabled"
    private const val KEY_INCLUDE_OTHER_APPS = "include_other_apps"
    private const val KEY_MUTE_MEDIA_VOLUME = "mute_media_volume"
    private const val KEY_IS_MUTED_BY_APP = "is_muted_by_app"
    private const val KEY_SAVED_RINGER_MODE = "saved_ringer_mode"
    private const val KEY_MEDIA_MUTED_BY_APP = "media_muted_by_app"
    private const val KEY_SAVED_MEDIA_VOL = "saved_media_vol"

    val NATIVE_CAMERA_PACKAGES = setOf(
        "com.sec.android.app.camera",
        "com.samsung.android.app.galaxyraw"
    )

    val THIRD_PARTY_CAMERA_PACKAGES = setOf(
        "com.campmobile.snow",
        "com.linecorp.b612.android",
        "com.snowcorp.soda.android",
        "com.snowcorp.ulike",
        "com.commsource.beautyplus",
        "com.google.android.GoogleCamera",
        "net.sourceforge.opencamera"
    )

    val IGNORED_OVERLAY_PACKAGES = setOf(
        "com.android.systemui",
        "android",
        "com.samsung.android.app.cocktailbarservice",
        "com.samsung.android.honeyboard",
        "com.samsung.android.bixby.agent",
        "com.google.android.permissioncontroller",
        "com.samsung.android.permissioncontroller"
    )

    private val CAMERA_CLASS_KEYWORDS = listOf(
        "camera",
        "capture",
        "shoot",
        "qrscan",
        "barcode",
        "scanner"
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoMuteEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_AUTO_MUTE_ENABLED, true)
    }

    fun setAutoMuteEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_MUTE_ENABLED, enabled).apply()
        if (!enabled) {
            restoreAudioIfMutedByApp(context)
        }
    }

    fun isIncludeOtherAppsEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_INCLUDE_OTHER_APPS, true)
    }

    fun setIncludeOtherAppsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_INCLUDE_OTHER_APPS, enabled).apply()
    }

    fun isMuteMediaVolumeEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_MUTE_MEDIA_VOLUME, false)
    }

    fun setMuteMediaVolumeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MUTE_MEDIA_VOLUME, enabled).apply()
        if (!enabled) {
            restoreMediaOnly(context)
        }
    }

    fun isCameraActivity(pkg: String, className: String?, includeOtherApps: Boolean): Boolean {
        if (pkg in NATIVE_CAMERA_PACKAGES) return true
        if (!includeOtherApps) return false
        if (pkg in THIRD_PARTY_CAMERA_PACKAGES) return true

        val cls = className?.lowercase() ?: return false
        if (pkg == "com.kakao.talk") {
            return CAMERA_CLASS_KEYWORDS.any { cls.contains(it) } ||
                cls.contains("mediapicker") ||
                cls.contains("photopicker")
        }
        return CAMERA_CLASS_KEYWORDS.any { cls.contains(it) }
    }

    fun isSystemForcedSoundUnlocked(context: Context): Boolean {
        return try {
            Settings.System.getString(context.contentResolver, SETTING_KEY) == "0"
        } catch (_: Throwable) {
            false
        }
    }

    fun getRawSystemKeyValue(context: Context): String {
        return try {
            Settings.System.getString(context.contentResolver, SETTING_KEY) ?: "1"
        } catch (_: Throwable) {
            "?"
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        return try {
            val enabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            )
            if (enabled != 1) return false

            val expected = ComponentName(context, CameraMuteAccessibilityService::class.java)
            val expectedFlat = expected.flattenToString()
            val expectedShort = expected.flattenToShortString()
            val services = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(services)
            while (splitter.hasNext()) {
                val component = splitter.next()
                if (component.equals(expectedFlat, ignoreCase = true) ||
                    component.equals(expectedShort, ignoreCase = true)
                ) {
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun hasDndAccess(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        return nm?.isNotificationPolicyAccessGranted == true
    }

    fun isInActiveCall(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.mode == AudioManager.MODE_IN_CALL ||
            am.mode == AudioManager.MODE_IN_COMMUNICATION ||
            am.mode == AudioManager.MODE_RINGTONE
    }

    fun getRingerModeLabel(context: Context): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return when (am?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "무음 모드"
            AudioManager.RINGER_MODE_VIBRATE -> "진동 모드"
            AudioManager.RINGER_MODE_NORMAL -> "소리 모드 (카메라 열면 자동 무음)"
            else -> "확인 불가"
        }
    }

    fun muteForCamera(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val p = prefs(context)

        // 1. Mute ringer mode if currently Normal
        if (!p.getBoolean(KEY_IS_MUTED_BY_APP, false)) {
            val currentMode = am.ringerMode
            if (currentMode == AudioManager.RINGER_MODE_NORMAL) {
                val targetMode = if (hasDndAccess(context)) {
                    AudioManager.RINGER_MODE_SILENT
                } else {
                    AudioManager.RINGER_MODE_VIBRATE
                }
                try {
                    am.ringerMode = targetMode
                    p.edit()
                        .putBoolean(KEY_IS_MUTED_BY_APP, true)
                        .putInt(KEY_SAVED_RINGER_MODE, currentMode)
                        .apply()
                } catch (_: SecurityException) {
                    try {
                        am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                        p.edit()
                            .putBoolean(KEY_IS_MUTED_BY_APP, true)
                            .putInt(KEY_SAVED_RINGER_MODE, currentMode)
                            .apply()
                    } catch (_: Throwable) {
                        // Ignore
                    }
                } catch (_: Throwable) {
                    // Ignore
                }
            }
        }

        // 2. Optionally mute media stream for quirky 3rd-party apps that play shutter sound via media
        if (isMuteMediaVolumeEnabled(context) && !p.getBoolean(KEY_MEDIA_MUTED_BY_APP, false)) {
            try {
                val currentMedia = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (currentMedia > 0) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                    p.edit()
                        .putBoolean(KEY_MEDIA_MUTED_BY_APP, true)
                        .putInt(KEY_SAVED_MEDIA_VOL, currentMedia)
                        .apply()
                }
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }

    fun restoreAudioIfMutedByApp(context: Context) {
        val p = prefs(context)
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        if (p.getBoolean(KEY_IS_MUTED_BY_APP, false)) {
            val savedMode = p.getInt(KEY_SAVED_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
            p.edit().putBoolean(KEY_IS_MUTED_BY_APP, false).apply()
            try {
                am.ringerMode = savedMode
            } catch (_: Throwable) {
                // Ignore
            }
        }

        restoreMediaOnly(context)
    }

    private fun restoreMediaOnly(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_MEDIA_MUTED_BY_APP, false)) return
        val savedVol = p.getInt(KEY_SAVED_MEDIA_VOL, -1)
        p.edit().putBoolean(KEY_MEDIA_MUTED_BY_APP, false).apply()
        if (savedVol >= 0) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            try {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, savedVol, 0)
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }
}
