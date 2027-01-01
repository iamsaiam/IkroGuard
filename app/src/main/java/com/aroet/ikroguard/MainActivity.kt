package com.aroet.ikroguard

import com.aroet.ikroguard.util.AppPin
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.aroet.ikroguard.data.model.ProtectionStatus
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.vpn.LocalVpnService
import com.aroet.ikroguard.data.vpn.ProtectionState
import com.aroet.ikroguard.ui.activity.ActivityFragment
import com.aroet.ikroguard.ui.common.MainHost
import com.aroet.ikroguard.ui.home.HomeFragment
import com.aroet.ikroguard.ui.onboarding.OnboardingActivity
import com.aroet.ikroguard.ui.rules.RulesFragment
import com.aroet.ikroguard.ui.settings.SettingsFragment
import com.aroet.ikroguard.util.AdMobManager
import com.aroet.ikroguard.util.AnalyticsManager
import com.aroet.ikroguard.util.AppLockState
import com.aroet.ikroguard.util.NotificationHelper
import com.aroet.ikroguard.util.SecurityLockManager
import com.aroet.ikroguard.util.VpnUtils
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Single-activity host: bottom navigation + four screens, the app-lock overlay and the
 * permission flow (notifications -> VPN consent -> start service).
 */
class MainActivity : AppCompatActivity(), MainHost {

    private lateinit var settings: SettingsRepository
    private lateinit var rootView: View
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var lockOverlay: View

    private var currentTab = R.id.nav_home
    private var promptShowing = false
    private var notificationAsked = false
    private var pendingStartAfterPrivateDnsFix = false

    private val protectionListener = ProtectionState.Listener { status ->
        if (status == ProtectionStatus.ERROR) showMessage(R.string.msg_shield_error)
    }

    private val vpnConsentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                beginService()
            } else {
                showMessage(R.string.msg_vpn_permission_denied)
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Granted or not, protection itself works - continue with the VPN consent.
            requestVpnConsentThenStart()
        }

    override fun attachBaseContext(newBase: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val config = Configuration(newBase.resources.configuration).apply {
                fontWeightAdjustment = 0
            }
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        settings = SettingsRepository(this)
        if (!settings.isOnboardingCompleted) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_main)
        rootView = findViewById(R.id.rootMain)
        bottomNav = findViewById(R.id.bottomNav)
        lockOverlay = findViewById(R.id.lockOverlay)
        AdMobManager.gatherConsent(this)

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, 0)
            insets
        }

        findViewById<MaterialButton>(R.id.btnUnlock).setOnClickListener { promptUnlock() }

        bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        if (savedInstanceState == null) {
            bottomNav.selectedItemId = R.id.nav_home
        } else {
            currentTab = bottomNav.selectedItemId
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (bottomNav.selectedItemId != R.id.nav_home) {
                    bottomNav.selectedItemId = R.id.nav_home
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    // ---------------------------------------------------------------------------------------
    // Lifecycle & app lock
    // ---------------------------------------------------------------------------------------

    override fun onStart() {
        super.onStart()
        if (!::lockOverlay.isInitialized) return
        ProtectionState.addListener(protectionListener)
        evaluateLock()
    }

    override fun onResume() {
        super.onResume()
        if (!VpnUtils.isPrivateDnsStrict(this)) {
            NotificationHelper.cancelPrivateDnsConflictNotification(this)
            if (pendingStartAfterPrivateDnsFix) {
                pendingStartAfterPrivateDnsFix = false
                if (ProtectionState.status == ProtectionStatus.DISCONNECTED &&
                    (!settings.isAppLockEnabled || AppLockState.unlocked)
                ) {
                    startProtectionFlow()
                }
            }
        } else {
            pendingStartAfterPrivateDnsFix = false
        }
        if (::lockOverlay.isInitialized && lockOverlay.visibility == View.VISIBLE) promptUnlock()
    }

    override fun onStop() {
        if (::lockOverlay.isInitialized) {
            ProtectionState.removeListener(protectionListener)
            if (!isChangingConfigurations) {
                AppLockState.backgroundedAt = if (AppLockState.consumeExpectedLeave()) {
                    -1L
                } else {
                    SystemClock.elapsedRealtime()
                }
            }
        }
        super.onStop()
    }

    private fun evaluateLock() {
        if (promptShowing) return

        if (!settings.isAppLockEnabled) {
            AppLockState.unlocked = true
            AppLockState.backgroundedAt = -1L
            hideLock()
            return
        }
        if (!SecurityLockManager.isDeviceSecure(this)) {
            // The user removed their screen lock: never lock them out of their own app.
            settings.isAppLockEnabled = false
            AppLockState.unlocked = true
            hideLock()
            showMessage(R.string.msg_lock_unavailable)
            return
        }

        val backgroundedAt = AppLockState.backgroundedAt
        if (backgroundedAt >= 0) {
            val awayMs = SystemClock.elapsedRealtime() - backgroundedAt
            if (awayMs >= settings.lockTimeoutSeconds * 1000L) AppLockState.unlocked = false
            AppLockState.backgroundedAt = -1L
        }

        if (AppLockState.unlocked) hideLock() else showLock()
    }

    private fun showLock() {
        lockOverlay.visibility = View.VISIBLE
    }

    private fun hideLock() {
        lockOverlay.visibility = View.GONE
    }

    private fun promptUnlock() {
        if (promptShowing) return
        if (settings.pinHash.isNotEmpty()) {
            AppPin.ask(this, R.string.pin_enter) { pin ->
                if (pin != null && AppPin.hash(pin) == settings.pinHash) {
                    AppLockState.unlocked = true
                    AppLockState.lastAuthAt = SystemClock.elapsedRealtime()
                    AppLockState.backgroundedAt = -1L
                    hideLock()
                } else if (pin != null) {
                    showMessage(R.string.pin_wrong)
                }
            }
            return
        }
        promptShowing = true
        SecurityLockManager.authenticate(
            activity = this,
            title = getString(R.string.title_auth_required),
            subtitle = getString(R.string.subtitle_auth_required),
            onSuccess = {
                promptShowing = false
                AppLockState.unlocked = true
                AppLockState.lastAuthAt = SystemClock.elapsedRealtime()
                AppLockState.backgroundedAt = -1L
                hideLock()
            },
            onFailure = {
                promptShowing = false
            }
        )
    }

    override fun requireAuth(onDenied: (() -> Unit)?, onAuthorized: () -> Unit) {
        verifyOwner(onDenied) { if (delayPassed()) onAuthorized() else onDenied?.invoke() }
    }

    /** With an off delay set, a change is allowed only in the 10 minutes after the wait ends. */
    private fun delayPassed(): Boolean {
        val delay = settings.offDelayMinutes * 60_000L
        if (delay == 0L) return true
        val now = SystemClock.elapsedRealtime()
        val at = settings.unlockAt
        val window = 10 * 60_000L
        if (at != 0L && now >= at && now <= at + window) return true
        // Start a new wait (also after a reboot, which resets the clock).
        if (at == 0L || now > at + window || at - now > delay) settings.unlockAt = now + delay
        val minutes = (settings.unlockAt - now + 59_999L) / 60_000L
        Snackbar.make(rootView, getString(R.string.delay_wait, minutes.toInt()), Snackbar.LENGTH_LONG)
            .setAnchorView(bottomNav).show()
        return false
    }

    private fun verifyOwner(onDenied: (() -> Unit)?, onAuthorized: () -> Unit) {
        if (settings.pinHash.isNotEmpty()) {
            AppPin.ask(this, R.string.pin_enter) { pin ->
                if (pin != null && AppPin.hash(pin) == settings.pinHash) {
                    onAuthorized()
                } else {
                    if (pin != null) showMessage(R.string.pin_wrong)
                    onDenied?.invoke()
                }
            }
            return
        }
        if (!settings.isAppLockEnabled || !SecurityLockManager.isDeviceSecure(this)) {
            onAuthorized()
            return
        }
        val last = AppLockState.lastAuthAt
        if (last != 0L && SystemClock.elapsedRealtime() - last < RECENT_AUTH_MS) {
            onAuthorized()
            return
        }
        if (promptShowing) {
            onDenied?.invoke()
            return
        }
        promptShowing = true
        SecurityLockManager.authenticate(
            activity = this,
            title = getString(R.string.title_auth_required),
            subtitle = getString(R.string.subtitle_auth_required),
            onSuccess = {
                promptShowing = false
                AppLockState.lastAuthAt = SystemClock.elapsedRealtime()
                AppLockState.backgroundedAt = -1L
                onAuthorized()
            },
            onFailure = {
                promptShowing = false
                onDenied?.invoke()
            }
        )
    }

    // ---------------------------------------------------------------------------------------
    // Navigation
    // ---------------------------------------------------------------------------------------

    private fun showTab(itemId: Int) {
        val previous = currentTab
        currentTab = itemId

        val tag = "tab_$itemId"
        val fm = supportFragmentManager
        val target = fm.findFragmentByTag(tag) ?: createFragment(itemId)

        val transaction = fm.beginTransaction().setReorderingAllowed(true)
        for (fragment in fm.fragments) {
            if (fragment !== target && fragment.isAdded && !fragment.isHidden) transaction.hide(fragment)
        }
        if (target.isAdded) {
            transaction.show(target)
        } else {
            transaction.add(R.id.navHost, target, tag)
        }
        transaction.commit()

        // Natural transition point: the user finished something elsewhere and comes back home.
        if (itemId == R.id.nav_home && previous != R.id.nav_home) {
            AdMobManager.maybeShowInterstitial(this) { AppLockState.markExpectedLeave() }
        }
    }

    private fun createFragment(itemId: Int): Fragment {
        return when (itemId) {
            R.id.nav_activity -> ActivityFragment()
            R.id.nav_rules -> RulesFragment()
            R.id.nav_settings -> SettingsFragment()
            else -> HomeFragment()
        }
    }

    override fun switchToTab(itemId: Int) {
        bottomNav.selectedItemId = itemId
    }

    // ---------------------------------------------------------------------------------------
    // Protection on / off
    // ---------------------------------------------------------------------------------------

    override fun toggleProtection() {
        when (ProtectionState.status) {
            ProtectionStatus.PROTECTED, ProtectionStatus.CONNECTING -> {
                requireAuth {
                    LocalVpnService.stop(this)
                    AnalyticsManager.logProtectionToggled(false)
                }
            }
            else -> startProtectionFlow()
        }
    }

    private fun startProtectionFlow() {
        if (VpnUtils.isPrivateDnsStrict(this)) {
            showStrictPrivateDnsDialog()
            return
        }
        val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

        if (needsNotificationPermission && !notificationAsked) {
            notificationAsked = true
            AppLockState.markExpectedLeave()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestVpnConsentThenStart()
        }
    }

    private fun showStrictPrivateDnsDialog() {
        val host = VpnUtils.getStrictPrivateDnsHost(this)
        val message = if (host != null) {
            getString(R.string.dialog_private_dns_message, host)
        } else {
            getString(R.string.dialog_private_dns_message_generic)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_private_dns_title)
            .setMessage(message)
            .setPositiveButton(R.string.action_open_settings) { _, _ ->
                pendingStartAfterPrivateDnsFix = true
                AppLockState.markExpectedLeave()
                try {
                    startActivity(VpnUtils.createPrivateDnsSettingsIntent(this))
                } catch (_: Exception) {
                    pendingStartAfterPrivateDnsFix = false
                    showMessage(R.string.msg_no_app_found)
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun requestVpnConsentThenStart() {
        val consentIntent = VpnUtils.prepareVpn(this)
        if (consentIntent != null) {
            AppLockState.markExpectedLeave()
            try {
                vpnConsentLauncher.launch(consentIntent)
            } catch (e: Exception) {
                e.printStackTrace()
                showMessage(R.string.msg_shield_error)
            }
        } else {
            beginService()
        }
    }

    private fun beginService() {
        try {
            LocalVpnService.start(this)
            AnalyticsManager.logProtectionToggled(true)
        } catch (e: Exception) {
            e.printStackTrace()
            showMessage(R.string.msg_shield_error)
        }
    }

    private fun showMessage(@StringRes message: Int) {
        if (!::rootView.isInitialized) return
        Snackbar.make(rootView, message, Snackbar.LENGTH_LONG).setAnchorView(bottomNav).show()
    }

    private companion object {
        const val RECENT_AUTH_MS = 20_000L
    }
}
