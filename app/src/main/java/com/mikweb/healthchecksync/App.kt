package com.mikweb.healthchecksync

import android.app.Application
import com.mikweb.healthchecksync.data.Prefs
import com.mikweb.healthchecksync.data.Scheduler

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val p = Prefs.get(this)
        Scheduler.schedule(this, p.state.value, replace = false)
    }
}
