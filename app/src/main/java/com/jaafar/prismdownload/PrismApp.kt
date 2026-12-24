package com.jaafar.prismdownload

import android.app.Application

class PrismApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First: a crash record must survive even a failure inside init.
        Diagnostics.init(this)
        Engine.init(this)
        Notifications.ensureChannels(this)
        InstallCounter.ping(this)
    }
}
