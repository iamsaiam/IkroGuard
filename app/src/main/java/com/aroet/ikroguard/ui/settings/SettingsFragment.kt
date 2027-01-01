package com.aroet.ikroguard.ui.settings

import com.aroet.ikroguard.util.AppPin
import androidx.core.view.isVisible
import com.aroet.ikroguard.util.AdMobManager
import com.aroet.ikroguard.ui.onboarding.OnboardingActivity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.model.DnsProvider
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.repository.StatsRepository
import com.aroet.ikroguard.data.vpn.LocalVpnService
import com.aroet.ikroguard.data.vpn.ProtectionState
import com.aroet.ikroguard.ui.common.host
import com.aroet.ikroguard.util.AppLockState
import com.aroet.ikroguard.util.SecurityLockManager
import com.aroet.ikroguard.util.ThemeManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar

/** Security, appearance, filtering options and the "about" section. */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var settings: SettingsRepository
    private lateinit var switchAppLock: MaterialSwitch
    private lateinit var txtLockTimeoutValue: TextView
    private lateinit var txtThemeValue: TextView
    private lateinit var txtDnsValue: TextView
    private var ignoreSwitchEvents = false

    private val lockTimeoutValues = intArrayOf(0, 30, 60, 300)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        settings = SettingsRepository(requireContext())

        switchAppLock = view.findViewById(R.id.switchAppLock)
        txtLockTimeoutValue = view.findViewById(R.id.txtLockTimeoutValue)
        txtThemeValue = view.findViewById(R.id.txtThemeValue)
        txtDnsValue = view.findViewById(R.id.txtDnsValue)

        view.findViewById<View>(R.id.rowAppLock).setOnClickListener { switchAppLock.performClick() }
        switchAppLock.setOnCheckedChangeListener { _, checked -> onAppLockToggled(checked) }
        view.findViewById<View>(R.id.rowLockTimeout).setOnClickListener { showLockTimeoutDialog() }
        view.findViewById<View>(R.id.rowTheme).setOnClickListener { showThemeDialog() }
        view.findViewById<View>(R.id.rowDns).setOnClickListener { showDnsDialog() }
        view.findViewById<View>(R.id.rowNotifications).setOnClickListener { openNotificationSettings() }
        view.findViewById<View>(R.id.rowPermissions).setOnClickListener {
            AppLockState.markExpectedLeave()
            safeStart(
                Intent(requireContext(), OnboardingActivity::class.java)
                    .putExtra(OnboardingActivity.EXTRA_PERMISSIONS_ONLY, true)
            )
        }
        val adPrivacy = AdMobManager.privacyOptionsRequired(requireContext())
        view.findViewById<View>(R.id.dividerAdPrivacy).isVisible = adPrivacy
        val rowAdPrivacy = view.findViewById<View>(R.id.rowAdPrivacy)
        rowAdPrivacy.isVisible = adPrivacy
        rowAdPrivacy.setOnClickListener { AdMobManager.showPrivacyOptions(requireActivity()) }
        view.findViewById<View>(R.id.rowPin).setOnClickListener { host().requireAuth { changePin() } }
        view.findViewById<View>(R.id.rowOffDelay).setOnClickListener { host().requireAuth { chooseDelay() } }
        view.findViewById<View>(R.id.rowResetStats).setOnClickListener { confirmResetStats() }
        view.findViewById<View>(R.id.rowShare).setOnClickListener { shareApp() }
        view.findViewById<View>(R.id.rowRate).setOnClickListener { rateApp() }

        val privacyUrl = getString(R.string.url_privacy_policy)
        val rowPrivacy = view.findViewById<View>(R.id.rowPrivacy)
        if (privacyUrl.isBlank()) {
            rowPrivacy.visibility = View.GONE
            val parent = rowPrivacy.parent as ViewGroup
            val next = parent.getChildAt(parent.indexOfChild(rowPrivacy) + 1)
            next?.visibility = View.GONE
        } else {
            rowPrivacy.setOnClickListener { openUrl(privacyUrl) }
        }

        view.findViewById<TextView>(R.id.txtVersion).text = appVersion()
        renderValues()
    }

    override fun onStart() {
        super.onStart()
        renderValues()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) renderValues()
    }

    private fun renderValues() {
        if (view == null) return
        setSwitchSilently(settings.isAppLockEnabled)
        txtLockTimeoutValue.setText(lockTimeoutLabel(settings.lockTimeoutSeconds))
        txtThemeValue.setText(themeLabel(settings.themeMode))
        txtDnsValue.text = settings.dnsProvider.label.substringBefore(" (")
    }

    private fun setSwitchSilently(checked: Boolean) {
        ignoreSwitchEvents = true
        switchAppLock.isChecked = checked
        ignoreSwitchEvents = false
    }

    // ---- App lock ---------------------------------------------------------------------------

    private fun onAppLockToggled(checked: Boolean) {
        if (ignoreSwitchEvents) return
        if (checked) {
            if (!SecurityLockManager.isDeviceSecure(requireContext())) {
                setSwitchSilently(false)
                snack(R.string.msg_no_device_lock)
                return
            }
            settings.isAppLockEnabled = true
            AppLockState.unlocked = true
            AppLockState.lastAuthAt = SystemClock.elapsedRealtime()
        } else {
            // Stay on until the user proves who they are
            setSwitchSilently(true)
            host().requireAuth {
                settings.isAppLockEnabled = false
                setSwitchSilently(false)
            }
        }
    }

    private fun showLockTimeoutDialog() {
        val labels = lockTimeoutValues.map { getString(lockTimeoutLabel(it)) }.toTypedArray()
        val current = lockTimeoutValues.indexOf(settings.lockTimeoutSeconds).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.setting_lock_timeout)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                settings.lockTimeoutSeconds = lockTimeoutValues[which]
                renderValues()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    @StringRes
    private fun lockTimeoutLabel(seconds: Int): Int = when (seconds) {
        0 -> R.string.lock_immediately
        60 -> R.string.lock_1m
        300 -> R.string.lock_5m
        else -> R.string.lock_30s
    }

    private fun changePin() {
        AppPin.ask(requireContext(), R.string.pin_new) { pin ->
            when {
                pin == null -> Unit
                pin.isEmpty() -> { settings.pinHash = ""; snack(R.string.pin_removed) }
                pin.length < 4 -> snack(R.string.pin_short)
                else -> { settings.pinHash = AppPin.hash(pin); snack(R.string.pin_saved) }
            }
        }
    }

    private fun chooseDelay() {
        val minutes = intArrayOf(0, 10, 1440)
        val labels = arrayOf(
            getString(R.string.delay_none), getString(R.string.delay_10m), getString(R.string.delay_24h)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.setting_off_delay)
            .setSingleChoiceItems(labels, minutes.indexOf(settings.offDelayMinutes).coerceAtLeast(0)) { d, i ->
                settings.offDelayMinutes = minutes[i]
                settings.unlockAt = 0L
                d.dismiss()
            }
            .show()
    }

    // ---- Theme ------------------------------------------------------------------------------

    private fun showThemeDialog() {
        val modes = intArrayOf(ThemeManager.MODE_DARK, ThemeManager.MODE_LIGHT)
        val labels = modes.map { getString(themeLabel(it)) }.toTypedArray()
        val currentMode = if (settings.themeMode == ThemeManager.MODE_LIGHT) ThemeManager.MODE_LIGHT else ThemeManager.MODE_DARK
        val current = modes.indexOf(currentMode).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.setting_theme)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                dialog.dismiss()
                ThemeManager.setTheme(requireContext(), modes[which])
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    @StringRes
    private fun themeLabel(mode: Int): Int = when (mode) {
        ThemeManager.MODE_LIGHT -> R.string.theme_light
        else -> R.string.theme_dark
    }

    // ---- DNS provider -----------------------------------------------------------------------

    private fun showDnsDialog() {
        val providers = DnsProvider.values()
        val labels = providers.map { it.label }.toTypedArray()
        val current = providers.indexOf(settings.dnsProvider).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_dns_title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                dialog.dismiss()
                val chosen = providers[which]
                if (chosen != settings.dnsProvider) {
                    val applyDns = {
                        settings.dnsProvider = chosen
                        renderValues()
                        if (ProtectionState.isActive) LocalVpnService.restart(requireContext())
                        snack(R.string.msg_dns_applied)
                    }
                    // Leaving a family filter weakens protection, so it needs the app lock.
                    val filtered = chosen == DnsProvider.CLOUDFLARE_FAMILY ||
                        chosen == DnsProvider.ADGUARD_FAMILY ||
                        chosen == DnsProvider.CLEANBROWSING_FAMILY
                    if (filtered) applyDns() else host().requireAuth { applyDns() }
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    // ---- Data -------------------------------------------------------------------------------

    private fun confirmResetStats() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_reset_title)
            .setMessage(R.string.dialog_reset_message)
            .setPositiveButton(R.string.btn_reset) { _, _ ->
                host().requireAuth {
                    StatsRepository.get(requireContext()).resetAll()
                    snack(R.string.msg_stats_reset)
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    // ---- Links ------------------------------------------------------------------------------

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
        safeStart(intent)
    }

    private fun shareApp() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, getString(R.string.share_text))
        }
        safeStart(Intent.createChooser(send, getString(R.string.share_chooser)))
    }

    private fun rateApp() {
        val pkg = requireContext().packageName
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
        try {
            startActivity(market)
        } catch (e: Exception) {
            openUrl("https://play.google.com/store/apps/details?id=$pkg")
        }
    }

    private fun openUrl(url: String) {
        safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun safeStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            snack(R.string.msg_no_app_found)
        }
    }

    private fun appVersion(): String {
        return try {
            val context = requireContext()
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun snack(@StringRes message: Int) {
        view?.let { Snackbar.make(it, message, Snackbar.LENGTH_SHORT).show() }
    }
}
