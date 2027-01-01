package com.aroet.ikroguard.data.model

/** Upstream DNS resolvers IkroGuard forwards allowed queries to. */
enum class DnsProvider(val id: String, val label: String, val servers: List<String>) {
    CLOUDFLARE("cloudflare", "Cloudflare (1.1.1.1)", listOf("1.1.1.1", "1.0.0.1")),
    GOOGLE("google", "Google (8.8.8.8)", listOf("8.8.8.8", "8.8.4.4")),
    QUAD9("quad9", "Quad9 (9.9.9.9)", listOf("9.9.9.9", "149.112.112.112")),
    CLOUDFLARE_FAMILY("cloudflare_family", "Cloudflare Family (1.1.1.3)", listOf("1.1.1.3", "1.0.0.3")),
    ADGUARD_FAMILY("adguard_family", "AdGuard Family (ads + adult)", listOf("94.140.14.15", "94.140.15.16")),
    CLEANBROWSING_FAMILY("cleanbrowsing_family", "CleanBrowsing Family (adult + proxy + SafeSearch)", listOf("185.228.168.168", "185.228.169.168"));

    /** Selected provider first; filtered providers only fail over to other family resolvers. */
    fun upstreamChain(): List<String> {
        val familyResolvers = listOf(
            "1.1.1.3", "1.0.0.3",                 // Cloudflare Family
            "94.140.14.15", "94.140.15.16",       // AdGuard Family
            "185.228.168.168", "185.228.169.168"  // CleanBrowsing Family
        )
        if (this == CLOUDFLARE_FAMILY || this == ADGUARD_FAMILY || this == CLEANBROWSING_FAMILY) {
            return (servers + familyResolvers).distinct()
        }
        return (servers + listOf("1.1.1.1", "8.8.8.8", "9.9.9.9")).distinct()
    }

    companion object {
        fun fromId(id: String?): DnsProvider {
            return values().firstOrNull { it.id == id } ?: ADGUARD_FAMILY
        }
    }
}
