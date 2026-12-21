package com.jaafar.prismdownload

import android.app.Application

class PrismApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.init(this)
        Notifications.ensureChannels(this)
        InstallCounter.ping(this)
    }
}
