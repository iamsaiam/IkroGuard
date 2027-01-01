package com.aroet.ikroguard.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.aroet.ikroguard.data.model.BlockCategory
import com.aroet.ikroguard.data.model.BlockedDomainEntry
import com.aroet.ikroguard.data.model.ProtectionStats
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Counters, 7-day history and the blocked-domain log.
 *
 * DNS lookups can arrive hundreds of times per second, so everything is kept in memory and
 * written to disk in batches (at most once every few seconds) instead of on every query.
 */
class StatsRepository private constructor(context: Context) {

    interface Listener {
        fun onStatsChanged()
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(SettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "ikroguard-stats").apply { isDaemon = true }
    }
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val notifyPending = AtomicBoolean(false)

    private var adultBlocked = 0L
    private var adsBlocked = 0L
    private var totalQueries = 0L
    private val history = ArrayList<BlockedDomainEntry>()      // newest first
    private val daily = LinkedHashMap<Long, LongArray>()        // dayIndex -> [adult, ads, total]

    private var dirty = false
    private var flushScheduled = false

    init {
        load()
    }

    // ---- Recording --------------------------------------------------------------------------

    fun recordAllowed() {
        synchronized(lock) {
            totalQueries++
            bucketForToday()[2]++
            markDirty()
        }
        notifyChanged()
    }

    fun recordBlocked(domain: String, category: Int) {
        val cleanDomain = cleanForStorage(domain)
        synchronized(lock) {
            totalQueries++
            val bucket = bucketForToday()
            bucket[2]++
            if (category == BlockCategory.AD) {
                adsBlocked++
                bucket[1]++
            } else {
                adultBlocked++
                bucket[0]++
            }
            if (cleanDomain.isNotEmpty()) {
                history.removeAll { it.domain == cleanDomain }
                history.add(0, BlockedDomainEntry(cleanDomain, System.currentTimeMillis(), category))
                while (history.size > MAX_HISTORY) history.removeAt(history.lastIndex)
            }
            markDirty()
        }
        notifyChanged()
    }

    // ---- Reading ----------------------------------------------------------------------------

    fun snapshot(): ProtectionStats {
        synchronized(lock) {
            val today = dayIndex(System.currentTimeMillis())
            val todayBucket = daily[today] ?: LongArray(3)
            val weekly = LongArray(7)
            for (i in 0 until 7) {
                val bucket = daily[today - (6 - i)]
                weekly[i] = if (bucket == null) 0L else bucket[0] + bucket[1]
            }
            return ProtectionStats(
                totalQueries = totalQueries,
                adultBlocked = adultBlocked,
                adsBlocked = adsBlocked,
                todayAdult = todayBucket[0],
                todayAds = todayBucket[1],
                todayTotal = todayBucket[2],
                weekly = weekly
            )
        }
    }

    fun recentBlocked(limit: Int = MAX_HISTORY): List<BlockedDomainEntry> {
        synchronized(lock) {
            return history.take(limit).toList()
        }
    }

    // ---- Maintenance ------------------------------------------------------------------------

    fun clearHistory() {
        synchronized(lock) {
            history.clear()
            markDirty()
        }
        notifyChanged()
    }

    fun resetAll() {
        synchronized(lock) {
            history.clear()
            daily.clear()
            adultBlocked = 0
            adsBlocked = 0
            totalQueries = 0
            markDirty()
        }
        notifyChanged()
    }

    /** Writes pending changes immediately (called when the service stops). */
    fun flush() {
        val toWrite: Snapshot?
        synchronized(lock) {
            flushScheduled = false
            if (!dirty) {
                toWrite = null
            } else {
                dirty = false
                toWrite = Snapshot(
                    adultBlocked, adsBlocked, totalQueries,
                    serializeHistory(), serializeDaily()
                )
            }
        }
        if (toWrite != null) {
            prefs.edit()
                .putLong(KEY_BLOCKED_QUERIES, toWrite.adult)
                .putLong(KEY_BLOCKED_ADS, toWrite.ads)
                .putLong(KEY_TOTAL_QUERIES, toWrite.total)
                .putString(KEY_BLOCKED_HISTORY, toWrite.history)
                .putString(KEY_DAILY, toWrite.daily)
                .apply()
        }
    }

    // ---- Listeners --------------------------------------------------------------------------

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        if (listeners.isEmpty()) return
        if (notifyPending.compareAndSet(false, true)) {
            mainHandler.postDelayed({
                notifyPending.set(false)
                for (listener in listeners) listener.onStatsChanged()
            }, NOTIFY_THROTTLE_MS)
        }
    }

    // ---- Internals --------------------------------------------------------------------------

    private class Snapshot(
        val adult: Long,
        val ads: Long,
        val total: Long,
        val history: String,
        val daily: String
    )

    private fun markDirty() {
        dirty = true
        if (!flushScheduled) {
            flushScheduled = true
            try {
                scheduler.schedule({ flush() }, FLUSH_DELAY_SECONDS, TimeUnit.SECONDS)
            } catch (e: Exception) {
                flushScheduled = false
            }
        }
    }

    private fun bucketForToday(): LongArray {
        val today = dayIndex(System.currentTimeMillis())
        var bucket = daily[today]
        if (bucket == null) {
            bucket = LongArray(3)
            daily[today] = bucket
            // keep only the most recent days
            val iterator = daily.keys.iterator()
            val oldest = today - (KEEP_DAYS - 1)
            while (iterator.hasNext()) {
                if (iterator.next() < oldest) iterator.remove()
            }
        }
        return bucket
    }

    private fun dayIndex(timeMillis: Long): Long {
        val offset = TimeZone.getDefault().getOffset(timeMillis)
        return Math.floorDiv(timeMillis + offset, DAY_MS)
    }

    private fun cleanForStorage(domain: String): String {
        val sb = StringBuilder(domain.length)
        for (ch in domain) {
            if (ch.isLetterOrDigit() || ch == '.' || ch == '-' || ch == '_') sb.append(ch)
        }
        return sb.toString().take(120)
    }

    private fun serializeHistory(): String {
        return history.joinToString(";;") { "${it.domain}|${it.timestampMillis}|${it.category}" }
    }

    private fun serializeDaily(): String {
        return daily.entries.joinToString(";") { (day, v) -> "$day:${v[0]}:${v[1]}:${v[2]}" }
    }

    private fun load() {
        synchronized(lock) {
            adultBlocked = prefs.getLong(KEY_BLOCKED_QUERIES, 0L)
            adsBlocked = prefs.getLong(KEY_BLOCKED_ADS, 0L)
            totalQueries = prefs.getLong(KEY_TOTAL_QUERIES, 0L)

            val rawHistory = prefs.getString(KEY_BLOCKED_HISTORY, "") ?: ""
            if (rawHistory.isNotBlank()) {
                rawHistory.split(";;").forEach { entry ->
                    val parts = entry.split("|")
                    if (parts.size >= 2 && parts[0].isNotBlank()) {
                        val time = parts[1].toLongOrNull() ?: System.currentTimeMillis()
                        val category = if (parts.size >= 3) parts[2].toIntOrNull() ?: BlockCategory.ADULT
                        else BlockCategory.ADULT
                        history.add(BlockedDomainEntry(parts[0], time, category))
                    }
                }
                while (history.size > MAX_HISTORY) history.removeAt(history.lastIndex)
            }

            val rawDaily = prefs.getString(KEY_DAILY, "") ?: ""
            if (rawDaily.isNotBlank()) {
                rawDaily.split(";").forEach { item ->
                    val p = item.split(":")
                    if (p.size == 4) {
                        val day = p[0].toLongOrNull()
                        val a = p[1].toLongOrNull()
                        val b = p[2].toLongOrNull()
                        val c = p[3].toLongOrNull()
                        if (day != null && a != null && b != null && c != null) {
                            daily[day] = longArrayOf(a, b, c)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_BLOCKED_QUERIES = "blocked_queries"
        private const val KEY_BLOCKED_ADS = "blocked_ads"
        private const val KEY_TOTAL_QUERIES = "total_queries"
        private const val KEY_BLOCKED_HISTORY = "blocked_history_list"
        private const val KEY_DAILY = "daily_stats"

        private const val MAX_HISTORY = 100
        private const val KEEP_DAYS = 14
        private const val DAY_MS = 86_400_000L
        private const val FLUSH_DELAY_SECONDS = 3L
        private const val NOTIFY_THROTTLE_MS = 400L

        @Volatile private var instance: StatsRepository? = null

        fun get(context: Context): StatsRepository {
            return instance ?: synchronized(this) {
                instance ?: StatsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
