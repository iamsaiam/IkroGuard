package com.aroet.ikroguard.util

/**
 * Strict parser for hostname-based DNS blocklists.
 * URL paths and schemes are rejected because DNS filtering cannot distinguish URL paths.
 */
object BlocklistEntryParser {

    private val hostnameRegex = Regex(
        "^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:[a-z]{2,63}|xn--[a-z0-9](?:[a-z0-9-]{0,57}[a-z0-9])?)$"
    )
    private val ipv4Regex = Regex("^(?:[0-9]{1,3}\\.){3}[0-9]{1,3}$")
    private val ipv6LiteralRegex = Regex("^[0-9a-fA-F:.]+$")

    fun parse(rawEntry: String): String? {
        val withoutComment = rawEntry.substringBefore('#').trim()
        if (withoutComment.isEmpty() || withoutComment.contains("://") ||
            withoutComment.contains('/') || withoutComment.contains('?') || withoutComment.contains('@')) {
            return null
        }

        val tokens = withoutComment.split(Regex("\\s+")).filter { it.isNotBlank() }
        val rawHost = when {
            tokens.size == 1 -> tokens[0]
            tokens.size == 2 && isHostsAddress(tokens[0]) -> tokens[1]
            else -> return null
        }

        val host = rawHost.removePrefix("*.").removePrefix("www.")
            .trimEnd('.').lowercase(java.util.Locale.ROOT)
        if (host.length !in 1..253 || !hostnameRegex.matches(host)) return null
        return host
    }

    private fun isHostsAddress(value: String): Boolean {
        if (ipv4Regex.matches(value)) {
            return value.split('.').all { token -> token.toIntOrNull()?.let { it in 0..255 } == true }
        }
        // Only pass IPv6-looking literals to InetAddress; never perform a hostname lookup here.
        if (!value.contains(':') || !ipv6LiteralRegex.matches(value)) return false
        return try {
            java.net.InetAddress.getByName(value).address.size == 16
        } catch (_: Exception) {
            false
        }
    }
}
