package com.aroet.ikroguard.data.model

/** Immutable snapshot of the counters shown on the dashboard. */
data class ProtectionStats(
    val totalQueries: Long = 0,
    val adultBlocked: Long = 0,
    val adsBlocked: Long = 0,
    val todayAdult: Long = 0,
    val todayAds: Long = 0,
    val todayTotal: Long = 0,
    /** Blocked lookups (adult + ads) for the last 7 days, oldest first. Always 7 entries. */
    val weekly: LongArray = LongArray(7)
) {
    val totalBlocked: Long get() = adultBlocked + adsBlocked
    val todayBlocked: Long get() = todayAdult + todayAds

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProtectionStats) return false
        return totalQueries == other.totalQueries && adultBlocked == other.adultBlocked &&
            adsBlocked == other.adsBlocked && todayAdult == other.todayAdult &&
            todayAds == other.todayAds && todayTotal == other.todayTotal &&
            weekly.contentEquals(other.weekly)
    }

    override fun hashCode(): Int {
        var result = totalQueries.hashCode()
        result = 31 * result + adultBlocked.hashCode()
        result = 31 * result + adsBlocked.hashCode()
        result = 31 * result + weekly.contentHashCode()
        return result
    }
}
