package com.aroet.ikroguard.data.repository

import android.content.Context
import com.aroet.ikroguard.data.model.FilterRule
import com.aroet.ikroguard.util.BlocklistEntryParser
import com.aroet.ikroguard.util.DomainMatcher
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Holds the on-device block lists and answers "should this hostname be blocked?".
 * All lookup functions expect an already sanitized (lower-case, no scheme/www) domain.
 */
class BlocklistRepository(private val context: Context) {

    /** Where a SafeSearch-enforced hostname should be pointed to. */
    data class SafeSearchTarget(
        val host: String,
        val fallbackV4: String?,
        val fallbackV6: String?
    )

    @Volatile private var adultDomainSet: Set<String> = emptySet()
    @Volatile private var adDomainSet: Set<String> = emptySet()
    @Volatile private var customWhitelistSet: Set<String> = emptySet()
    @Volatile private var customBlacklistSet: Set<String> = emptySet()

    private val systemWhitelistDomains = setOf(
        "sussex.gov.uk", "sussex.ac.uk", "essex.ac.uk", "essex.gov.uk", "middlesex.edu",
        "middlesex.ac.uk", "adultlearning.org", "adulteducation.gov", "sexology.org",
        "sexeducation.gov", "nhs.uk", "wikipedia.org", "wikimedia.org", "cdc.gov", "who.int",
        "microsoft.com", "apple.com", "github.com", "amazon.com",
        "play.google.com", "play-fe.googleapis.com", "play-lh.googleusercontent.com",
        "googleusercontent.com", "googleapis.com", "android.clients.google.com",
        "gvt1.com", "gvt2.com", "gvt3.com", "dl.google.com", "storage.googleapis.com", "ggpht.com",
        "connectivitycheck.gstatic.com", "connectivitycheck.android.com",
        "clients3.google.com", "gstatic.com", "captive.apple.com"
    )

    @Volatile
    private var isLoaded = false

    /** Reloads built-in lists and the given custom rules. Safe to call from any thread. */
    fun loadBlocklists(customRules: List<FilterRule> = emptyList()) {
        synchronized(this) {
            val newAdult = HashSet<String>(2048)
            val newAds = HashSet<String>(1024)
            val newWhitelist = HashSet<String>()
            val newBlacklist = HashSet<String>()

            readAssetInto("adult_domains.txt", newAdult)
            readAssetInto("ad_domains.txt", newAds)
            try {
                readUpdatedList(BlocklistUpdater.ADULT_FILE, newAdult)
                readUpdatedList(BlocklistUpdater.AD_FILE, newAds)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            customRules.filter { it.enabled }.forEach { rule ->
                val domain = BlocklistEntryParser.parse(rule.domain)
                if (domain != null) {
                    if (rule.isBlacklist) newBlacklist.add(domain) else newWhitelist.add(domain)
                }
            }

            adultDomainSet = newAdult
            adDomainSet = newAds
            customWhitelistSet = newWhitelist
            customBlacklistSet = newBlacklist
            isLoaded = true
        }
    }


    private fun readUpdatedList(fileName: String, target: MutableSet<String>) {
        val update = java.io.File(context.filesDir, fileName)
        if (!update.isFile || update.length() !in 1..MAX_UPDATED_LIST_BYTES) return
        var accepted = 0
        update.forEachLine(Charsets.UTF_8) { line ->
            if (accepted < MAX_UPDATED_LIST_ENTRIES) {
                val domain = BlocklistEntryParser.parse(line)
                if (domain != null && target.add(domain)) accepted++
            }
        }
    }

    private fun readAssetInto(assetName: String, target: MutableSet<String>) {
        try {
            context.assets.open(assetName).use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                    reader.forEachLine { rawLine ->
                        val clean = rawLine.substringBefore('#').trim()
                        BlocklistEntryParser.parse(clean)?.let(target::add)
                    }
                }
            }
        } catch (e: Exception) {
            // Keep the app usable if an optional asset is missing; the bundled lists are read-only.
            e.printStackTrace()
        }
    }

    private fun ensureLoaded() {
        if (!isLoaded) loadBlocklists()
    }

    /** User explicitly allowed this domain (always wins). */
    fun isUserAllowed(domain: String): Boolean {
        ensureLoaded()
        return DomainMatcher.isInSet(domain, customWhitelistSet)
    }

    /** User explicitly blocked this domain (wins over the built-in whitelist). */
    fun isUserBlocked(domain: String): Boolean {
        ensureLoaded()
        return DomainMatcher.isInSet(domain, customBlacklistSet)
    }

    /** Built-in list of services that must never be blocked (Play Store, universities, ...). */
    fun isSystemWhitelisted(domain: String): Boolean {
        // These exceptions are exact hosts, not parent-domain wildcards. A broad entry such
        // as amazon.com must not silently allow ads.amazon.com or mads.amazon.com.
        return DomainMatcher.isExactInSet(domain, systemWhitelistDomains)
    }

    /** Adult content: bundled + remotely updated curated lists, adult TLDs and keywords. */
    fun isAdultDomainBlocked(domain: String): Boolean {
        ensureLoaded()
        if (DomainMatcher.isInSet(domain, adultDomainSet)) return true
        return DomainMatcher.matchesAdultKeywords(domain)
    }

    /** Ad servers, trackers, pop-up/redirect networks. */
    fun isAdDomainBlocked(domain: String): Boolean {
        ensureLoaded()
        if (DomainMatcher.isInSet(domain, adDomainSet)) return true
        return DomainMatcher.matchesAdKeywords(domain)
    }

    /** SafeSearch target for well-known search engines, or null when [domain] is not one. */
    fun getSafeSearchTarget(domain: String): SafeSearchTarget? {
        if (isGoogleSearchDomain(domain)) {
            return SafeSearchTarget("forcesafesearch.google.com", "216.239.38.120", "2001:4860:4802:32::78")
        }
        if (domain in YOUTUBE_DOMAINS) {
            return SafeSearchTarget("restrict.youtube.com", "216.239.38.119", "2001:4860:4802:32::77")
        }
        if (domain == "bing.com") {
            return SafeSearchTarget("strict.bing.com", "204.79.197.220", "2620:1ec:c11::200")
        }
        if (domain == "duckduckgo.com") {
            return SafeSearchTarget("safe.duckduckgo.com", "52.142.124.215", null)
        }
        return null
    }

    private fun isGoogleSearchDomain(domain: String): Boolean {
        return GOOGLE_SEARCH_REGEX.matches(domain)
    }

    companion object {
        private const val MAX_UPDATED_LIST_BYTES = 20L * 1024L * 1024L
        private const val MAX_UPDATED_LIST_ENTRIES = 250_000

        private val GOOGLE_SEARCH_REGEX =
            Regex("^google\\.(com|co\\.[a-z]{2}|com\\.[a-z]{2}|[a-z]{2})$")

        private val YOUTUBE_DOMAINS = setOf(
            "youtube.com", "m.youtube.com", "youtubei.googleapis.com",
            "youtube.googleapis.com", "youtube-nocookie.com"
        )
    }
}
