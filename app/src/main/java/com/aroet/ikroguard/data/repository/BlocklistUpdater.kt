package com.aroet.ikroguard.data.repository

import android.content.Context
import android.util.AtomicFile
import com.aroet.ikroguard.util.BlocklistEntryParser
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.HashSet

/**
 * Refreshes the on-device DNS domain lists. Bundled assets are the offline baseline;
 * the remote lists expand coverage when a network is available.
 *
 * Remote list files are fetched as data, parsed as hostnames, bounded in size, and only
 * replaced atomically after every configured source has passed validation. Successful updates
 * are limited to once per 24 hours; the running service checks for due updates every six hours.
 */
object BlocklistUpdater {
    // Bump filenames when changing the source recipe so existing installs fetch the new feeds
    // immediately instead of waiting for the old file's refresh interval to expire.
    const val ADULT_FILE = "adult_domains_update_v4.txt"
    const val AD_FILE = "ad_domains_update_v4.txt"

    private val ADULT_SOURCES = listOf(
        // Broad, maintained adult-content domain list (HaGeZi NSFW, domain-only format).
        "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/nsfw-onlydomains.txt",
        // Additional porn-only list (StevenBlack/hosts).
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts",
        // Known encrypted-DNS, VPN, Tor and proxy service domains. Best-effort only:
        // this cannot block hard-coded IPs or encrypted traffic that avoids system DNS.
        "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/doh-vpn-proxy-bypass-onlydomains.txt"
    )

    private val AD_SOURCES = listOf(
        // Maximum/aggressive broad ad, tracker, telemetry and threat list (HaGeZi Multi ULTIMATE).
        // Upstream warns that it can break some Meta/Facebook/WhatsApp functionality.
        "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/ultimate-onlydomains.txt",
        // Focused pop-up and malicious advertising list (HaGeZi).
        "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/popupads-onlydomains.txt",
        // Additional adware/malware hostnames (StevenBlack/hosts).
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    )

    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 45_000
    private const val MAX_SOURCE_DOWNLOAD_BYTES = 16L * 1024L * 1024L
    private const val MAX_LINE_LENGTH = 2_048
    private const val MAX_ENTRIES_PER_SOURCE = 200_000
    private const val MAX_TOTAL_ENTRIES = 250_000
    private const val MIN_VALID_ENTRIES_PER_SOURCE = 5_000
    private const val USER_AGENT = "IkroGuard-BlocklistUpdater/2.0"

    /** Blocking call. Run from a background thread; true means a validated list was saved. */
    fun updateIfDue(context: Context): Boolean =
        updateFileIfDue(context, ADULT_FILE, ADULT_SOURCES)

    /** Blocking call. The ULTIMATE + pop-up sources intentionally provide broad tracker coverage. */
    fun updateAdsIfDue(context: Context): Boolean =
        updateFileIfDue(context, AD_FILE, AD_SOURCES)

    private fun updateFileIfDue(context: Context, fileName: String, sources: List<String>): Boolean {
        val target = File(context.filesDir, fileName)
        val lastModified = if (target.exists()) target.lastModified() else 0L
        if (lastModified > 0L && System.currentTimeMillis() - lastModified < DAY_MS) return false

        val combined = HashSet<String>()
        for (source in sources) {
            if (!downloadAndValidate(source, combined)) return false
            if (combined.size > MAX_TOTAL_ENTRIES) return false
        }
        if (combined.size > MAX_TOTAL_ENTRIES) return false

        val atomicFile = AtomicFile(target)
        val stream: FileOutputStream = try {
            atomicFile.startWrite()
        } catch (_: Exception) {
            return false
        }

        return try {
            val writer = stream.bufferedWriter(Charsets.UTF_8)
            combined.forEach { domain ->
                writer.write(domain)
                writer.newLine()
            }
            writer.flush()
            atomicFile.finishWrite(stream)
            true
        } catch (_: Exception) {
            atomicFile.failWrite(stream)
            false
        }
    }

    /**
     * Streams validated hostnames directly into the merged set to avoid holding a second
     * hundreds-of-thousands-entry set in memory. Any failure aborts the transaction, so the
     * last known-good file is still preserved.
     */
    private fun downloadAndValidate(source: String, target: MutableSet<String>): Boolean {
        if (!source.startsWith("https://", ignoreCase = true)) return false

        val connection = try {
            (URL(source).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/plain,*/*;q=0.8")
                instanceFollowRedirects = true
            }
        } catch (_: Exception) {
            return false
        }

        return try {
            connection.connect()
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return false
            if (!connection.url.protocol.equals("https", ignoreCase = true)) return false
            val declaredLength = connection.contentLengthLong
            if (declaredLength > MAX_SOURCE_DOWNLOAD_BYTES) return false

            var bytesRead = 0L
            var validEntries = 0
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.length > MAX_LINE_LENGTH) return false
                    bytesRead += line.toByteArray(Charsets.UTF_8).size + 1L
                    if (bytesRead > MAX_SOURCE_DOWNLOAD_BYTES) return false
                    val domain = BlocklistEntryParser.parse(line) ?: continue
                    validEntries++
                    if (validEntries > MAX_ENTRIES_PER_SOURCE) return false
                    target.add(domain)
                    if (target.size > MAX_TOTAL_ENTRIES) return false
                }
            }
            validEntries >= MIN_VALID_ENTRIES_PER_SOURCE
        } catch (_: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }
}
