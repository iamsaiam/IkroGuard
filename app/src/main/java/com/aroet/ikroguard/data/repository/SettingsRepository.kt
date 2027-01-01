package com.aroet.ikroguard.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import com.aroet.ikroguard.data.model.DnsProvider
import com.aroet.ikroguard.data.model.FilterRule

/**
 * User preferences. Backed by one process-wide SharedPreferences file, so any number of
 * instances can be created cheaply (UI, service, receivers) and they all see the same data.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** True when the user wants protection running (used to restore it after reboot). */
    var isProtectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_PROTECTION_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_PROTECTION_ENABLED, value).apply()

    var isAdultFilterEnabled: Boolean
        get() = prefs.getBoolean(KEY_ADULT_FILTER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ADULT_FILTER_ENABLED, value).apply()

    var isAdBlockerEnabled: Boolean
        get() = prefs.getBoolean(KEY_ADBLOCKER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ADBLOCKER_ENABLED, value).apply()

    var isSafeSearchEnabled: Boolean
        get() = prefs.getBoolean(KEY_SAFESEARCH_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SAFESEARCH_ENABLED, value).apply()

    var isAppLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, value).apply()

    /** Seconds the app may stay in background before the lock screen returns. 0 = always. */
    var lockTimeoutSeconds: Int
        get() = prefs.getInt(KEY_LOCK_TIMEOUT, 30)
        set(value) = prefs.edit().putInt(KEY_LOCK_TIMEOUT, value).apply()

    /** Theme mode: MODE_NIGHT_NO (light/milky white) or MODE_NIGHT_YES (dark). Default is dark. */
    var themeMode: Int
        get() {
            val saved = prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_YES)
            return if (saved == AppCompatDelegate.MODE_NIGHT_NO) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        }
        set(value) = prefs.edit().putInt(KEY_THEME_MODE, value).apply()

    var pinHash: String
        get() = prefs.getString("pin_hash", "") ?: ""
        set(value) { prefs.edit().putString("pin_hash", value).apply() }

    var offDelayMinutes: Int
        get() = prefs.getInt("off_delay_minutes", 0)
        set(value) { prefs.edit().putInt("off_delay_minutes", value).apply() }

    var unlockAt: Long
        get() = prefs.getLong("unlock_at", 0L)
        set(value) { prefs.edit().putLong("unlock_at", value).apply() }

    var dnsProvider: DnsProvider
        get() = DnsProvider.fromId(prefs.getString(KEY_DNS_PROVIDER, null))
        set(value) = prefs.edit().putString(KEY_DNS_PROVIDER, value.id).apply()

    var isOnboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    // ---- Custom rules -----------------------------------------------------------------------

    fun getCustomRules(): List<FilterRule> {
        val rawSet = prefs.getStringSet(KEY_CUSTOM_RULES, emptySet()) ?: emptySet()
        return rawSet.mapNotNull { raw ->
            val parts = raw.split("|")
            if (parts.size >= 2 && parts[0].isNotBlank()) {
                FilterRule(
                    domain = parts[0],
                    isBlacklist = parts[1].toBooleanStrictOrNull() ?: true,
                    enabled = if (parts.size >= 3) parts[2].toBooleanStrictOrNull() ?: true else true
                )
            } else null
        }.sortedBy { it.domain }
    }

    fun addCustomRule(rule: FilterRule) {
        synchronized(LOCK) {
            val current = getCustomRules().toMutableList()
            current.removeAll { it.domain.equals(rule.domain, ignoreCase = true) }
            current.add(rule)
            saveCustomRules(current)
        }
    }

    fun setCustomRuleEnabled(domain: String, enabled: Boolean) {
        synchronized(LOCK) {
            val updated = getCustomRules().map {
                if (it.domain.equals(domain, ignoreCase = true)) it.copy(enabled = enabled) else it
            }
            saveCustomRules(updated)
        }
    }

    fun deleteCustomRule(domain: String) {
        synchronized(LOCK) {
            val current = getCustomRules().toMutableList()
            current.removeAll { it.domain.equals(domain, ignoreCase = true) }
            saveCustomRules(current)
        }
    }

    private fun saveCustomRules(rules: List<FilterRule>) {
        val serialized = rules.map { "${it.domain}|${it.isBlacklist}|${it.enabled}" }.toSet()
        prefs.edit().putStringSet(KEY_CUSTOM_RULES, serialized).apply()
    }

    companion object {
        internal const val PREFS_NAME = "ikroguard_settings"
        private val LOCK = Any()

        private const val KEY_PROTECTION_ENABLED = "protection_enabled"
        private const val KEY_ADULT_FILTER_ENABLED = "adult_filter_enabled"
        private const val KEY_ADBLOCKER_ENABLED = "adblocker_enabled"
        private const val KEY_SAFESEARCH_ENABLED = "safesearch_enabled"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_LOCK_TIMEOUT = "lock_timeout_seconds"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DNS_PROVIDER = "dns_provider"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_CUSTOM_RULES = "custom_rules_set"
    }
}
