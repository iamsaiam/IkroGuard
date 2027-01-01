package com.aroet.ikroguard.util

import java.util.Locale

object Formatters {

    /** 950 -> "950", 1_250 -> "1.2K", 3_400_000 -> "3.4M". */
    fun compactCount(value: Long): String {
        return when {
            value < 1_000 -> value.toString()
            value < 1_000_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0).replace(".0K", "K")
            value < 1_000_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
            else -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0).replace(".0B", "B")
        }
    }

    /** 3725 seconds -> "1:02:05", 125 seconds -> "02:05". */
    fun duration(totalSeconds: Long): String {
        val s = if (totalSeconds < 0) 0 else totalSeconds
        val hours = s / 3600
        val minutes = (s % 3600) / 60
        val seconds = s % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
