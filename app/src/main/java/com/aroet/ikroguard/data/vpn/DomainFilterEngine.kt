package com.aroet.ikroguard.data.vpn

import android.content.Context
import android.os.SystemClock
import com.aroet.ikroguard.data.model.BlockCategory
import com.aroet.ikroguard.data.repository.BlocklistRepository
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.repository.StatsRepository
import com.aroet.ikroguard.util.VpnUtils

/** Decides what happens to every DNS lookup that passes through the local VPN. */
class DomainFilterEngine(context: Context) {

    private val appContext = context.applicationContext
    private val blocklistRepo = BlocklistRepository(appContext)
    private val settingsRepo = SettingsRepository(appContext)
    private val stats = StatsRepository.get(appContext)

    @Volatile private var cachedPrivateDnsHost: String? = null
    @Volatile private var privateDnsCacheExpiresAt = 0L

    sealed class FilterResult {
        object Allowed : FilterResult()
        object BlockedAdult : FilterResult()
        object BlockedAd : FilterResult()
        object BlockedCustom : FilterResult()
        data class SafeSearchRedirect(val targetIp: String) : FilterResult()
    }

    /** (Re)loads block lists and custom rules. Blocking call - keep it off the main thread. */
    fun reload() {
        privateDnsCacheExpiresAt = 0L
        blocklistRepo.loadBlocklists(settingsRepo.getCustomRules())
    }

    private fun getActivePrivateDnsHost(): String? {
        val now = SystemClock.elapsedRealtime()
        if (now < privateDnsCacheExpiresAt) return cachedPrivateDnsHost
        val host = VpnUtils.getStrictPrivateDnsHost(appContext)
        cachedPrivateDnsHost = host
        privateDnsCacheExpiresAt = now + PRIVATE_DNS_CACHE_TTL_MS
        return host
    }

    /**
     * Evaluates a (sanitized) domain.
     * Order: SafeSearch -> user allow -> user block -> built-in whitelist -> adult list -> ad list.
     * Never blocks the active strict Private DNS hostname so Android does not mark the network as having no internet.
     */
    fun evaluateDomain(domain: String, qType: Int = 1): FilterResult {
        if (domain.isEmpty()) return FilterResult.Allowed

        // Never sinkhole the device's configured Strict Private DNS server, or Android will mark
        // Private DNS as broken and block all network connectivity.
        val privateDnsHost = getActivePrivateDnsHost()
        if (privateDnsHost != null && domain == privateDnsHost) {
            stats.recordAllowed()
            return FilterResult.Allowed
        }

        // 1. SafeSearch enforcement for popular search engines
        if (settingsRepo.isSafeSearchEnabled) {
            val target = blocklistRepo.getSafeSearchTarget(domain)
            if (target != null) {
                val isIpv6 = qType == QTYPE_AAAA
                val ip = if (qType == QTYPE_A || isIpv6) {
                    SafeSearchResolver.resolve(
                        target.host,
                        isIpv6,
                        if (isIpv6) target.fallbackV6 else target.fallbackV4
                    )
                } else null
                stats.recordAllowed()
                // "0.0.0.0" produces an empty (NODATA) answer for record types we cannot rewrite,
                // which forces clients to use the IPv4 safe-search address instead.
                return FilterResult.SafeSearchRedirect(ip ?: "0.0.0.0")
            }
        }

        // 2. The user's own "allow" rules always win
        if (blocklistRepo.isUserAllowed(domain)) {
            stats.recordAllowed()
            return FilterResult.Allowed
        }

        // 3. The user's own "block" rules beat the built-in whitelist
        if (blocklistRepo.isUserBlocked(domain)) {
            stats.recordBlocked(domain, BlockCategory.CUSTOM)
            return FilterResult.BlockedCustom
        }

        // 4. Built-in whitelist (Play Store, universities, health sites ...)
        if (blocklistRepo.isSystemWhitelisted(domain)) {
            stats.recordAllowed()
            return FilterResult.Allowed
        }

        // 5. Adult websites
        if (settingsRepo.isAdultFilterEnabled && blocklistRepo.isAdultDomainBlocked(domain)) {
            stats.recordBlocked(domain, BlockCategory.ADULT)
            return FilterResult.BlockedAdult
        }

        // 6. Ads & trackers
        if (settingsRepo.isAdBlockerEnabled && blocklistRepo.isAdDomainBlocked(domain)) {
            stats.recordBlocked(domain, BlockCategory.AD)
            return FilterResult.BlockedAd
        }

        stats.recordAllowed()
        return FilterResult.Allowed
    }

    companion object {
        const val ACTION_RELOAD_RULES = "com.aroet.ikroguard.ACTION_RELOAD_RULES"
        private const val QTYPE_A = 1
        private const val QTYPE_AAAA = 28
        private const val PRIVATE_DNS_CACHE_TTL_MS = 2_000L
    }
}
