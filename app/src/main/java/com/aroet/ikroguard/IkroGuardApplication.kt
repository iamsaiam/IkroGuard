package com.aroet.ikroguard

import android.app.Application
import com.aroet.ikroguard.util.AdMobManager
import com.aroet.ikroguard.util.AnalyticsManager
import com.aroet.ikroguard.util.NotificationHelper
import com.aroet.ikroguard.util.ThemeManager

class IkroGuardApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        ThemeManager.applySavedTheme(this)
        NotificationHelper.createNotificationChannel(this)
        AnalyticsManager.initialize(this)
    }
}
