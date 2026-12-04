package com.pavan.kriya

import android.app.Application
import com.pavan.kriya.data.CrashLogger

class KriyaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
    }
}
