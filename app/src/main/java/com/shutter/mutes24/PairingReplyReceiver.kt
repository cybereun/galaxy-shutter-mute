package com.shutter.mutes24

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import java.util.concurrent.Executors

class PairingReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SUBMIT_CODE) return

        val results = RemoteInput.getResultsFromIntent(intent)
        val code = results?.getCharSequence(WirelessPairingService.KEY_PAIRING_CODE)
            ?.toString()
            ?.trim()
            ?: return

        val host = intent.getStringExtra(WirelessPairingService.EXTRA_HOST)
            ?: WirelessPairingService.lastDiscoveredHost
        val port = intent.getIntExtra(
            WirelessPairingService.EXTRA_PORT,
            WirelessPairingService.lastDiscoveredPort
        )

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        postProgressNotification(appContext, "연결 및 잠금 해제 진행 중...", "잠시만 기다려 주세요.")

        executor.execute {
            try {
                val res = LocalAdbManager.getInstance(appContext)
                    .pairAndUnlock(appContext, host, port, code)

                res.onSuccess { msg ->
                    WirelessPairingService.stop(appContext)
                    postResultNotification(
                        appContext,
                        "🎉 초기 설정 완료!",
                        "이제 셔터음 무음 앱에서 버튼 한 번으로 사용하세요. (탭하여 열기)"
                    )
                    appContext.sendBroadcast(
                        Intent(WirelessPairingService.ACTION_UNLOCK_RESULT)
                            .setPackage(appContext.packageName)
                            .putExtra(WirelessPairingService.EXTRA_SUCCESS, true)
                            .putExtra(WirelessPairingService.EXTRA_MESSAGE, msg)
                    )
                }.onFailure { err ->
                    val errMsg = err.localizedMessage ?: "페어링에 실패했습니다."
                    postResultNotification(
                        appContext,
                        "페어링 실패 — 다시 시도해 주세요",
                        errMsg
                    )
                    appContext.sendBroadcast(
                        Intent(WirelessPairingService.ACTION_UNLOCK_RESULT)
                            .setPackage(appContext.packageName)
                            .putExtra(WirelessPairingService.EXTRA_SUCCESS, false)
                            .putExtra(WirelessPairingService.EXTRA_MESSAGE, errMsg)
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postProgressNotification(context: Context, title: String, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(context, WirelessPairingService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_camera_mute)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        nm.notify(WirelessPairingService.NOTIF_ID, notif)
    }

    private fun postResultNotification(context: Context, title: String, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            context,
            30,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, WirelessPairingService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_camera_mute)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(WirelessPairingService.NOTIF_ID + 1, notif)
    }

    companion object {
        const val ACTION_SUBMIT_CODE = "com.shutter.mutes24.SUBMIT_PAIRING_CODE"
        private val executor = Executors.newSingleThreadExecutor()
    }
}
