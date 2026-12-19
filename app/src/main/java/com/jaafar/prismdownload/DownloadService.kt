package com.jaafar.prismdownload

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.net.wifi.WifiManager
import android.os.PowerManager

class DownloadService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        Engine.init(this)
        Notifications.ensureChannels(this)
        val power = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JaafarPrism:download").apply {
            setReferenceCounted(false)
        }
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "JaafarPrism:download").apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE_ALL) {
            Engine.pauseAll()
            stopSelf()
            return START_NOT_STICKY
        }
        // A refused foreground start / wake lock must not crash the
        // process, especially when the service is stopping at 100%.
        val foregroundStarted = runCatching {
            val notification = Notifications.serviceNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    Notifications.SERVICE_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(Notifications.SERVICE_ID, notification)
            }
        }.isSuccess
        if (!foregroundStarted) {
            runCatching { stopSelf() }
            return START_NOT_STICKY
        }
        runCatching {
            if (Engine.settings.value.wakeLock && wakeLock?.isHeld != true) {
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
            }
        }
        runCatching {
            if (Engine.settings.value.wifiLock && wifiLock?.isHeld != true) {
                wifiLock?.acquire()
            }
        }
        if (Engine.items.value.none { it.isActive }) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PAUSE_ALL = "com.jaafar.prismdownload.PAUSE_ALL"
    }
}
