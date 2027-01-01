package com.aroet.ikroguard.data.vpn

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves the "force safe search" hostnames (e.g. forcesafesearch.google.com) with a small cache,
 * so the app keeps working even when the provider changes the underlying IP addresses.
 * IkroGuard's own traffic bypasses the tunnel, so the system resolver is safe to use here.
 */
object SafeSearchResolver {

    private class Entry(val addresses: List<String>, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, Entry>()

    private const val SUCCESS_TTL_MS = 10 * 60 * 1000L
    private const val FAILURE_TTL_MS = 60 * 1000L

    fun resolve(host: String, ipv6: Boolean, fallback: String?): String? {
        val key = host + if (ipv6) "/6" else "/4"
        val now = System.currentTimeMillis()
        val cached = cache[key]
        if (cached != null && cached.expiresAt > now) {
            return cached.addresses.firstOrNull() ?: fallback
        }

        val resolved: List<String> = try {
            InetAddress.getAllByName(host)
                .filter { if (ipv6) it is Inet6Address else it is Inet4Address }
                .mapNotNull { it.hostAddress?.substringBefore('%') }
        } catch (e: Exception) {
            emptyList()
        }

        val ttl = if (resolved.isEmpty()) FAILURE_TTL_MS else SUCCESS_TTL_MS
        cache[key] = Entry(resolved, now + ttl)
        return resolved.firstOrNull() ?: fallback
    }
}
