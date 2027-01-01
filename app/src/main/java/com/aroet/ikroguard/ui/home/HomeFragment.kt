package com.aroet.ikroguard.ui.home

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isNotEmpty
import androidx.fragment.app.Fragment
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.model.ProtectionStatus
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.repository.StatsRepository
import com.aroet.ikroguard.data.vpn.ProtectionState
import com.aroet.ikroguard.ui.common.BlockCategoryUi
import com.aroet.ikroguard.ui.common.host
import com.aroet.ikroguard.ui.widget.ShieldPowerView
import com.aroet.ikroguard.ui.widget.WeeklyChartView
import com.aroet.ikroguard.util.AdMobManager
import com.aroet.ikroguard.util.AppLockState
import com.aroet.ikroguard.util.Formatters
import com.aroet.ikroguard.util.VpnUtils
import com.google.android.gms.ads.AdView
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Dashboard: big shield button, quick toggles, live statistics and the most recent blocks. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private lateinit var settings: SettingsRepository
    private lateinit var stats: StatsRepository

    private lateinit var shieldPower: ShieldPowerView
    private lateinit var txtStatusTitle: TextView
    private lateinit var txtStatusDesc: TextView
    private lateinit var txtTimer: TextView
    private lateinit var txtLiveBadge: View
    private lateinit var cardPrivateDns: View
    private lateinit var adContainer: FrameLayout
    private lateinit var recentContainer: android.widget.LinearLayout
    private lateinit var txtRecentEmpty: TextView
    private lateinit var weeklyChart: WeeklyChartView

    private var adView: AdView? = null
    private val handler = Handler(Looper.getMainLooper())

    private val protectionListener = ProtectionState.Listener { status -> renderProtection(status) }

    private val statsListener = object : StatsRepository.Listener {
        override fun onStatsChanged() {
            renderStats()
        }
    }

    private val timerTick = object : Runnable {
        override fun run() {
            if ((ProtectionState.status == ProtectionStatus.PROTECTED) && (view != null)) {
                val seconds = (SystemClock.elapsedRealtime() - ProtectionState.activeSinceElapsed) / 1000
                txtTimer.text = getString(R.string.status_protected_timer, Formatters.duration(seconds))
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        settings = SettingsRepository(requireContext())
        stats = StatsRepository.get(requireContext())

        shieldPower = view.findViewById(R.id.shieldPower)
        txtStatusTitle = view.findViewById(R.id.txtStatusTitle)
        txtStatusDesc = view.findViewById(R.id.txtStatusDesc)
        txtTimer = view.findViewById(R.id.txtTimer)
        txtLiveBadge = view.findViewById(R.id.txtLiveBadge)
        cardPrivateDns = view.findViewById(R.id.cardPrivateDns)
        adContainer = view.findViewById(R.id.adContainer)
        recentContainer = view.findViewById(R.id.recentContainer)
        txtRecentEmpty = view.findViewById(R.id.txtRecentEmpty)
        weeklyChart = view.findViewById(R.id.weeklyChart)

        shieldPower.setOnClickListener { host().toggleProtection() }

        view.findViewById<View>(R.id.tileAdult).setOnClickListener {
            val enable = !settings.isAdultFilterEnabled
            if (enable) {
                settings.isAdultFilterEnabled = true
                renderTiles()
            } else {
                host().requireAuth {
                    settings.isAdultFilterEnabled = false
                    renderTiles()
                }
            }
        }
        view.findViewById<View>(R.id.tileAds).setOnClickListener {
            settings.isAdBlockerEnabled = !settings.isAdBlockerEnabled
            renderTiles()
        }
        view.findViewById<View>(R.id.tileSafe).setOnClickListener {
            val enable = !settings.isSafeSearchEnabled
            if (enable) {
                settings.isSafeSearchEnabled = true
                renderTiles()
            } else {
                host().requireAuth {
                    settings.isSafeSearchEnabled = false
                    renderTiles()
                }
            }
        }
        view.findViewById<View>(R.id.btnSeeAll).setOnClickListener { host().switchToTab(R.id.nav_activity) }
        view.findViewById<View>(R.id.btnPrivateDnsFix).setOnClickListener {
            openPrivateDnsSettings()
        }

        renderTiles()
    }

    private fun openPrivateDnsSettings() {
        AppLockState.markExpectedLeave()
        try {
            startActivity(VpnUtils.createPrivateDnsSettingsIntent(requireContext()))
        } catch (_: Exception) {
        }
    }

    override fun onStart() {
        super.onStart()
        AdMobManager.onReady = { updateAd(ProtectionState.status) }
        ProtectionState.addListener(protectionListener)
        stats.addListener(statsListener)
        renderProtection(ProtectionState.status)
        renderStats()
        renderTiles()
    }

    override fun onResume() {
        super.onResume()
        adView?.resume()
        cardPrivateDns.visibility = if (isPrivateDnsStrict()) View.VISIBLE else View.GONE
    }

    override fun onPause() {
        adView?.pause()
        super.onPause()
    }

    override fun onStop() {
        ProtectionState.removeListener(protectionListener)
        stats.removeListener(statsListener)
        handler.removeCallbacks(timerTick)
        AdMobManager.onReady = null
        super.onStop()
    }

    override fun onDestroyView() {
        destroyAd()
        super.onDestroyView()
    }

    // ---------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------

    private fun renderProtection(status: ProtectionStatus) {
        if (view == null) return
        shieldPower.status = status
        cardPrivateDns.visibility = if (isPrivateDnsStrict()) View.VISIBLE else View.GONE

        when (status) {
            ProtectionStatus.PROTECTED -> {
                txtStatusTitle.setText(R.string.status_protected)
                txtStatusDesc.setText(R.string.desc_protected)
                txtTimer.visibility = View.VISIBLE
                txtLiveBadge.visibility = View.VISIBLE
                handler.removeCallbacks(timerTick)
                handler.post(timerTick)
            }
            ProtectionStatus.CONNECTING -> {
                txtStatusTitle.setText(R.string.status_connecting)
                txtStatusDesc.setText(R.string.desc_connecting)
                txtTimer.visibility = View.GONE
                txtLiveBadge.visibility = View.GONE
                handler.removeCallbacks(timerTick)
            }
            else -> {
                txtStatusTitle.setText(R.string.status_unprotected)
                txtStatusDesc.setText(R.string.desc_unprotected)
                txtTimer.visibility = View.GONE
                txtLiveBadge.visibility = View.GONE
                handler.removeCallbacks(timerTick)
            }
        }
        updateAd(status)
    }

    private fun renderTiles() {
        val root = view ?: return
        renderTile(
            root.findViewById(R.id.tileAdult), root.findViewById(R.id.imgTileAdult),
            root.findViewById(R.id.txtTileAdultState), settings.isAdultFilterEnabled
        )
        renderTile(
            root.findViewById(R.id.tileAds), root.findViewById(R.id.imgTileAds),
            root.findViewById(R.id.txtTileAdsState), settings.isAdBlockerEnabled
        )
        renderTile(
            root.findViewById(R.id.tileSafe), root.findViewById(R.id.imgTileSafe),
            root.findViewById(R.id.txtTileSafeState), settings.isSafeSearchEnabled
        )
    }

    private fun renderTile(card: MaterialCardView, icon: ImageView, state: TextView, enabled: Boolean) {
        val context = requireContext()
        val transparent = ContextCompat.getColor(context, android.R.color.transparent)
        card.strokeWidth = 0
        card.cardElevation = 0f
        card.setCardBackgroundColor(transparent)
        card.rippleColor = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
        card.foreground = null
        icon.background = null
        icon.backgroundTintList = null
        icon.setPadding(0, 0, 0, 0)
        state.background = null
        val tintColor = ContextCompat.getColor(
            context,
            if (enabled) R.color.ik_primary else R.color.ik_text_tertiary,
        )
        icon.imageTintList = ColorStateList.valueOf(tintColor)
        state.setText(if (enabled) R.string.state_on else R.string.state_off)
        state.setTextColor(tintColor)
    }

    private fun renderStats() {
        val root = view ?: return
        val snapshot = stats.snapshot()

        root.findViewById<TextView>(R.id.txtBlockedToday).text = Formatters.compactCount(snapshot.todayBlocked)
        root.findViewById<TextView>(R.id.txtBlockedTodaySub).text =
            getString(R.string.stats_today_sub, Formatters.compactCount(snapshot.todayTotal))
        root.findViewById<TextView>(R.id.txtStatAdult).text = Formatters.compactCount(snapshot.adultBlocked)
        root.findViewById<TextView>(R.id.txtStatAds).text = Formatters.compactCount(snapshot.adsBlocked)
        root.findViewById<TextView>(R.id.txtStatTotal).text = Formatters.compactCount(snapshot.totalQueries)
        weeklyChart.setData(snapshot.weekly, weekdayLabels())

        recentContainer.removeAllViews()
        val recent = stats.recentBlocked(3)
        for ((index, entry) in recent.withIndex()) {
            val row = layoutInflater.inflate(R.layout.item_blocked_domain, recentContainer, false)
            BlockCategoryUi.bind(row, entry) {
                BlockCategoryUi.showQuickActions(this, entry)
            }
            // Hide the bottom hairline on the last item in the list
            if (index == recent.lastIndex && row is android.view.ViewGroup && row.childCount > 1) {
                row.getChildAt(row.childCount - 1).visibility = View.GONE
            }
            recentContainer.addView(row)
        }
        txtRecentEmpty.visibility = if (recent.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun weekdayLabels(): List<String> {
        val format = SimpleDateFormat("EEEEE", Locale.getDefault())
        return List(7) { index ->
            val day = Calendar.getInstance()
            day.add(Calendar.DAY_OF_YEAR, index - 6)
            format.format(day.time)
        }
    }

    private fun isPrivateDnsStrict(): Boolean = VpnUtils.isPrivateDnsStrict(requireContext())

    // ---------------------------------------------------------------------------------------
    // Ads: shown only while the shield is off
    // ---------------------------------------------------------------------------------------

    private fun updateAd(status: ProtectionStatus) {
        if (status == ProtectionStatus.PROTECTED || status == ProtectionStatus.CONNECTING) {
            destroyAd()
            return
        }
        if (adView != null) return
        adContainer.post {
            if (isAdded && view != null && adView == null && !ProtectionState.isActive) {
                adView = AdMobManager.loadBanner(requireActivity(), adContainer)
            }
        }
    }

    private fun destroyAd() {
        if (adView != null || (::adContainer.isInitialized && adContainer.isNotEmpty())) {
            AdMobManager.destroyBanner(adView, if (::adContainer.isInitialized) adContainer else null)
        }
        adView = null
    }
}
