package com.aroet.ikroguard.util

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.provider.Settings

object VpnUtils {

    private val SCHEME_REGEX = Regex("^[a-z][a-z0-9+.-]*://")
    private val WWW_REGEX = Regex("^www\\.")
    private val DOMAIN_REGEX = Regex("^([a-z0-9]([a-z0-9\\-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")

    /**
     * Checks if VPN consent is already granted by system.
     * Returns null if consent is granted, or an Intent to prompt user for consent if required.
     */
    fun prepareVpn(context: Context): Intent? {
        return try {
            VpnService.prepare(context)
        } catch (e: Exception) {
            null
        }
    }

    /** Returns true when Android Private DNS is in strict custom-hostname mode. */
    fun isPrivateDnsStrict(context: Context): Boolean {
        return try {
            Settings.Global.getString(context.contentResolver, "private_dns_mode") == "hostname"
        } catch (_: Exception) {
            false
        }
    }

    /** Returns the sanitized strict Private DNS hostname when active, or null otherwise. */
    fun getStrictPrivateDnsHost(context: Context): String? {
        if (!isPrivateDnsStrict(context)) return null
        return try {
            val raw = Settings.Global.getString(context.contentResolver, "private_dns_specifier").orEmpty()
            sanitizeDomain(raw).ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    /** Returns the best matching system Settings intent to change Private DNS. */
    fun createPrivateDnsSettingsIntent(context: Context): Intent {
        val pm = context.packageManager
        val candidateIntents = listOf(
            Intent().setClassName("com.android.settings", "com.android.settings.Settings\$ConnectionSettingsActivity"),
            Intent(Settings.ACTION_SETTINGS).apply {
                putExtra(":settings:show_fragment", "com.android.settings.Settings\$ConnectionSettingsActivity")
            },
            Intent(Settings.ACTION_SETTINGS).apply {
                putExtra(":settings:show_fragment", "com.android.settings.network.MoreNetworkSettings")
            },
            Intent("android.settings.MORE_SETTINGS"),
            Intent("android.settings.MORE_NETWORK_SETTINGS"),
            Intent().setClassName("com.android.settings", "com.android.settings.Settings\$PrivateDnsSettingsActivity"),
            Intent("android.settings.PRIVATE_DNS_SETTINGS"),
            Intent("android.settings.NETWORK_DASHBOARD_SETTINGS"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS)
        )
        for (intent in candidateIntents) {
            try {
                if (intent.resolveActivity(pm) != null) return intent
            } catch (_: Exception) {
            }
        }
        return Intent(Settings.ACTION_SETTINGS)
    }

    /**
     * Helper to validate if domain string is well-formed.
     */
    fun isValidDomain(domain: String): Boolean {
        val cleanDomain = sanitizeDomain(domain)
        if (cleanDomain.isBlank() || cleanDomain.length > 253) return false
        return DOMAIN_REGEX.matches(cleanDomain)
    }

    /**
     * Sanitizes domain inputs (removes scheme, www., paths, ports and trailing dots).
     */
    fun sanitizeDomain(input: String): String {
        var domain = input.trim().lowercase()
        domain = SCHEME_REGEX.replace(domain, "")
        domain = WWW_REGEX.replace(domain, "")
        val slashIndex = domain.indexOf('/')
        if (slashIndex != -1) {
            domain = domain.substring(0, slashIndex)
        }
        val portIndex = domain.indexOf(':')
        if (portIndex != -1) {
            domain = domain.substring(0, portIndex)
        }
        return domain.trimEnd('.')
    }
}
