package com.shutter.mutes24

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput

class WirelessPairingService : Service() {

    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopDiscovery()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                createChannel()
                startAsForeground(buildSearchingNotification())
                startPairingDiscovery()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopDiscovery()
        super.onDestroy()
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun startPairingDiscovery() {
        stopDiscovery()
        val mgr = getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = mgr

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                stopDiscovery()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.contains("adb-tls-pairing")) {
                    resolveService(mgr, serviceInfo)
                }
            }
        }
        discoveryListener = listener
        try {
            mgr.discoverServices(PAIRING_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Throwable) {
            // Ignore discovery error
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(mgr: NsdManager, info: NsdServiceInfo) {
        try {
            mgr.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress ?: "127.0.0.1"
                    val port = resolved.port
                    if (port > 0) {
                        lastDiscoveredHost = host
                        lastDiscoveredPort = port
                        notifyPortFound(host, port)
                        sendBroadcast(
                            Intent(ACTION_PORT_DISCOVERED)
                                .setPackage(packageName)
                                .putExtra(EXTRA_HOST, host)
                                .putExtra(EXTRA_PORT, port)
                        )
                    }
                }
            })
        } catch (_: Throwable) {
        }
    }

    private fun stopDiscovery() {
        val mgr = nsdManager
        val listener = discoveryListener
        if (mgr != null && listener != null) {
            try {
                mgr.stopServiceDiscovery(listener)
            } catch (_: Throwable) {
            }
        }
        discoveryListener = null
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "무선 디버깅 페어링 도우미",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "페어링 코드를 알림창에서 바로 입력해 1회 잠금을 해제합니다."
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildSearchingNotification(): Notification {
        val stopIntent = Intent(this, WirelessPairingService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(
            this,
            10,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_camera_mute)
            .setContentTitle("페어링 코드 대기 중...")
            .setContentText("무선 디버깅에서 '페어링 코드로 기기 페어링'을 눌러주세요.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "취소", stopPi)
            .build()
    }

    private fun notifyPortFound(host: String, port: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val remoteInput = RemoteInput.Builder(KEY_PAIRING_CODE)
            .setLabel("6자리 페어링 코드 입력")
            .build()

        val replyIntent = Intent(this, PairingReplyReceiver::class.java).apply {
            action = PairingReplyReceiver.ACTION_SUBMIT_CODE
            putExtra(EXTRA_HOST, host)
            putExtra(EXTRA_PORT, port)
        }
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPi = PendingIntent.getBroadcast(this, 20, replyIntent, replyFlags)

        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_camera_mute,
            "페어링 코드 입력",
            replyPi
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_camera_mute)
            .setContentTitle("페어링 준비 완료! (포트 $port)")
            .setContentText("아래 '페어링 코드 입력'을 눌러 화면의 6자리 숫자를 입력하세요.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(replyAction)
            .build()

        nm.notify(NOTIF_ID, notif)
    }

    companion object {
        const val CHANNEL_ID = "wireless_pairing_channel"
        const val NOTIF_ID = 3001
        const val PAIRING_SERVICE_TYPE = "_adb-tls-pairing._tcp"
        const val ACTION_START = "com.shutter.mutes24.START_PAIRING"
        const val ACTION_STOP = "com.shutter.mutes24.STOP_PAIRING"
        const val ACTION_PORT_DISCOVERED = "com.shutter.mutes24.PORT_DISCOVERED"
        const val ACTION_UNLOCK_RESULT = "com.shutter.mutes24.UNLOCK_RESULT"
        const val KEY_PAIRING_CODE = "pairing_code_input"
        const val EXTRA_HOST = "extra_host"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_SUCCESS = "extra_success"
        const val EXTRA_MESSAGE = "extra_message"

        @Volatile
        var lastDiscoveredHost: String = "127.0.0.1"

        @Volatile
        var lastDiscoveredPort: Int = -1

        fun start(context: Context) {
            val intent = Intent(context, WirelessPairingService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, WirelessPairingService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
