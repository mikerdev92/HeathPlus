package com.healthplus.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HealthPlusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.healthplus.app.domain.AppTheme.init(this)
        com.healthplus.app.data.store.AppMode.init(this)
    }
}
