package com.aroet.ikroguard.util

import android.os.SystemClock

/**
 * Process-wide lock state so rotating the screen (which recreates the Activity) never re-locks the app.
 */
object AppLockState {

    @Volatile var unlocked = false
    @Volatile var lastAuthAt = 0L

    /** Elapsed-realtime when the app went to background, or -1 while it is in the foreground. */
    @Volatile var backgroundedAt = -1L

    private var expectedLeaveAt = 0L

    /** Call right before IkroGuard deliberately launches another screen (ad, system dialog). */
    fun markExpectedLeave() {
        expectedLeaveAt = SystemClock.elapsedRealtime()
    }

    /** True when the app is stopping because of something we launched ourselves a moment ago. */
    fun consumeExpectedLeave(): Boolean {
        val ok = expectedLeaveAt != 0L && SystemClock.elapsedRealtime() - expectedLeaveAt < EXPECTED_LEAVE_WINDOW_MS
        expectedLeaveAt = 0L
        return ok
    }

    private const val EXPECTED_LEAVE_WINDOW_MS = 10_000L
}
