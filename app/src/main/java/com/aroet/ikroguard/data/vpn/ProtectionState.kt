package com.aroet.ikroguard.data.vpn

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.aroet.ikroguard.data.model.ProtectionStatus
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Single source of truth for "is the shield really running right now?".
 * The VPN service publishes its state here; the UI observes it (always on the main thread).
 */
object ProtectionState {

    fun interface Listener {
        fun onProtectionStateChanged(status: ProtectionStatus)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    var status: ProtectionStatus = ProtectionStatus.DISCONNECTED
        private set

    /** [SystemClock.elapsedRealtime] at which protection became active, or 0. */
    @Volatile
    var activeSinceElapsed: Long = 0L
        private set

    val isActive: Boolean get() = status == ProtectionStatus.PROTECTED

    fun update(newStatus: ProtectionStatus) {
        if (status == newStatus) return
        status = newStatus
        activeSinceElapsed = if (newStatus == ProtectionStatus.PROTECTED) SystemClock.elapsedRealtime() else 0L
        mainHandler.post {
            for (listener in listeners) listener.onProtectionStateChanged(newStatus)
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }
}
