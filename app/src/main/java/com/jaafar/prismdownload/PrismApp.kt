package com.jaafar.prismdownload

import android.app.Application

class PrismApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.markProcessStart()
        // First: a crash record must survive even a failure inside init.
        Diagnostics.init(this)
        Engine.init(this)
        // Notification channels and the install ping touch storage and
        // SharedPreferences: keep them off the first-frame path.
        Thread {
            runCatching { Notifications.ensureChannels(this) }
            runCatching { InstallCounter.ping(this) }
        }.apply { isDaemon = true }.start()
    }
}
