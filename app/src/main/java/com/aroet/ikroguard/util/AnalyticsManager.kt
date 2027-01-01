package com.aroet.ikroguard.util

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

object AnalyticsManager {

    private var firebaseAnalytics: FirebaseAnalytics? = null

    fun initialize(context: Context) {
        if (firebaseAnalytics != null) return
        try {
            firebaseAnalytics = FirebaseAnalytics.getInstance(context.applicationContext)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun logProtectionToggled(enabled: Boolean) {
        logEvent("protection_toggled", Bundle().apply { putBoolean("protection_state", enabled) })
    }

    fun logRuleAdded(isBlock: Boolean) {
        logEvent("custom_rule_added", Bundle().apply { putString("type", if (isBlock) "block" else "allow") })
    }

    fun logOnboardingCompleted() {
        logEvent("onboarding_completed", Bundle())
    }

    private fun logEvent(name: String, params: Bundle) {
        try {
            firebaseAnalytics?.logEvent(name, params)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
