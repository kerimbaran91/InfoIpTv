package com.kerim.infoiptv

import android.app.Application
import com.kerim.infoiptv.data.Store
import com.kerim.infoiptv.ui.ActivityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class InfoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        registerActivityLifecycleCallbacks(ActivityTracker)
    }

    companion object {
        lateinit var store: Store
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
