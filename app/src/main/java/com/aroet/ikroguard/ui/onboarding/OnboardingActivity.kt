package com.aroet.ikroguard.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.aroet.ikroguard.MainActivity
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.util.AnalyticsManager
import com.aroet.ikroguard.util.VpnUtils
import com.google.android.material.button.MaterialButton

/**
 * Three short pages. The last one is the prominent disclosure Google Play requires before an app
 * uses VpnService: what the VPN is used for and what is (not) collected.
 */
class OnboardingActivity : AppCompatActivity() {

    private var page = 0
    private var permissionsOnly = false
    private lateinit var pages: List<View>
    private lateinit var dots: List<View>
    private lateinit var btnNext: MaterialButton
    private lateinit var btnBack: MaterialButton

    private val notifyLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { renderPermissions() }
    private val vpnLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { renderPermissions() }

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
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        val root = findViewById<View>(R.id.rootOnboarding)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        pages = listOf(findViewById(R.id.page1), findViewById(R.id.page2), findViewById(R.id.page3), findViewById(R.id.page4))
        dots = listOf(findViewById(R.id.dot1), findViewById(R.id.dot2), findViewById(R.id.dot3), findViewById(R.id.dot4))
        btnNext = findViewById(R.id.btnNext)
        btnBack = findViewById(R.id.btnBack)

        permissionsOnly = intent.getBooleanExtra(EXTRA_PERMISSIONS_ONLY, false)
        page = savedInstanceState?.getInt(STATE_PAGE, 0) ?: if (permissionsOnly) 3 else 0

        findViewById<View>(R.id.btnPermNotify).setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        findViewById<View>(R.id.btnPermVpn).setOnClickListener {
            try {
                VpnUtils.prepareVpn(this)?.let { vpnLauncher.launch(it) }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        findViewById<View>(R.id.btnPermBattery).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        btnNext.setOnClickListener {
            if (page < pages.size - 1) {
                page++
                render(animate = true)
            } else {
                finishOnboarding()
            }
        }
        btnBack.setOnClickListener {
            if (page > 0) {
                page--
                render(animate = true)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page > 0 && !permissionsOnly) {
                    page--
                    render(animate = true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        render(animate = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, page)
    }

    private fun render(animate: Boolean) {
        for (index in pages.indices) {
            val view = pages[index]
            if (index == page) {
                view.visibility = View.VISIBLE
                if (animate) {
                    view.alpha = 0f
                    view.translationY = 40f * resources.displayMetrics.density
                    view.animate().alpha(1f).translationY(0f).setDuration(380L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
                } else {
                    view.alpha = 1f
                }
            } else {
                view.visibility = View.GONE
            }
            dots[index].setBackgroundResource(if (index == page) R.drawable.bg_dot else R.drawable.bg_dot_inactive)
        }
        // Page 3 is the VPN disclosure (consent), page 4 the permissions.
        btnNext.setText(
            when (page) {
                2 -> R.string.onb_agree
                3 -> R.string.onb_start
                else -> R.string.onb_next
            }
        )
        btnBack.visibility = if (page == 0 || permissionsOnly) View.INVISIBLE else View.VISIBLE
        if (permissionsOnly) {
            btnNext.setText(android.R.string.ok)
            dots.forEach { it.visibility = View.GONE }
        }
    }

    override fun onResume() {
        super.onResume()
        renderPermissions()
    }

    private fun renderPermissions() {
        val notify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        mark(R.id.btnPermNotify, R.string.perm_notify, notify)
        mark(R.id.btnPermVpn, R.string.perm_vpn, VpnUtils.prepareVpn(this) == null)
        mark(R.id.btnPermBattery, R.string.perm_battery, battery)
    }

    private fun mark(id: Int, label: Int, done: Boolean) {
        findViewById<MaterialButton>(id).apply {
            text = if (done) "✓  " + getString(label) else getString(label)
            isEnabled = !done
        }
    }

    private fun finishOnboarding() {
        if (permissionsOnly) {
            finish()
            return
        }
        SettingsRepository(this).isOnboardingCompleted = true
        AnalyticsManager.logOnboardingCompleted()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        const val EXTRA_PERMISSIONS_ONLY = "permissions_only"
        private const val STATE_PAGE = "onboarding_page"
    }
}
