package com.biritbox.tv

import android.app.Application

class BiritBoxApp : Application() {
    lateinit var runtime: KaraokeRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = KaraokeRuntime(this)
        runtime.start()
    }

    override fun onTerminate() {
        runCatching { runtime.shutdown() }
        super.onTerminate()
    }
}
