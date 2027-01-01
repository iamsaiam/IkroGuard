package com.aroet.ikroguard.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.vpn.LocalVpnService
import com.aroet.ikroguard.util.VpnUtils

/** Restores protection after a reboot or an app update when the user had it switched on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val repository = SettingsRepository(context)
        if (!repository.isProtectionEnabled) return

        // VPN consent must still be valid, otherwise the system would need to show a dialog
        if (VpnUtils.prepareVpn(context) != null) return

        try {
            LocalVpnService.start(context)
        } catch (e: Exception) {
            // Android 12+ may refuse background foreground-service starts; never crash the receiver
            e.printStackTrace()
        }
    }
}
