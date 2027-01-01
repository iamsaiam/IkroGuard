package com.aroet.ikroguard.util

import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.vpn.ProtectionState
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

/**
 * AdMob wrapper. Business rules:
 *  - ads are only shown while the shield is OFF (the app is ad-free while it protects you);
 *  - banners are adaptive and managed through the Fragment lifecycle (no leaks);
 *  - interstitials follow Google Play's "disruptive ads" policy: never on a button the user taps to
 *    do something, only at natural transitions, with a cool-down and a per-session cap.
 */
object AdMobManager {

    /** Flip to false to disable interstitials completely. */
    const val INTERSTITIALS_ENABLED = true
    private const val MIN_INTERVAL_MS = 5 * 60 * 1000L
    private const val MIN_APP_AGE_MS = 60 * 1000L
    private const val MAX_PER_SESSION = 3

    private var initialized = false
    private var interstitial: InterstitialAd? = null
    private var isLoadingInterstitial = false
    private var lastShownAt = 0L
    private var shownCount = 0
    private val sessionStart = SystemClock.elapsedRealtime()

    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val appContext = context.applicationContext
        try {
            // Family-safe ads only: this app protects against adult content.
            MobileAds.setRequestConfiguration(
                com.google.android.gms.ads.RequestConfiguration.Builder()
                    .setMaxAdContentRating(com.google.android.gms.ads.RequestConfiguration.MAX_AD_CONTENT_RATING_G)
                    .build()
            )
            MobileAds.initialize(appContext) { preloadInterstitial(appContext) }
            onReady?.invoke()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Set by the visible screen so it can load its banner once ads become available. */
    var onReady: (() -> Unit)? = null

    // ---- Consent (required in the EEA and UK) -----------------------------------------------

    fun gatherConsent(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        val startIfAllowed = { if (info.canRequestAds()) initialize(activity) }
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            { UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { startIfAllowed() } },
            { startIfAllowed() }
        )
        // Consent from an earlier session lets ads start right away.
        startIfAllowed()
    }

    fun privacyOptionsRequired(context: Context): Boolean =
        UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { }
    }

    // ---- Banner -----------------------------------------------------------------------------

    /** Loads an adaptive banner into [container]; the container is only shown once an ad arrives. */
    fun loadBanner(activity: Activity, container: FrameLayout): AdView? {
        if (!initialized) return null // no ad request before consent
        return try {
            val metrics = activity.resources.displayMetrics
            val widthPx = if (container.width > 0) container.width else metrics.widthPixels
            val adWidthDp = (widthPx / metrics.density).toInt()

            val adView = AdView(activity)
            adView.adUnitId = activity.getString(R.string.admob_banner_ad_unit_id)
            adView.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, adWidthDp))
            adView.adListener = object : AdListener() {
                override fun onAdLoaded() {
                    container.visibility = View.VISIBLE
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    container.visibility = View.GONE
                }
            }
            container.removeAllViews()
            container.addView(adView)
            adView.loadAd(AdRequest.Builder().build())
            adView
        } catch (e: Exception) {
            e.printStackTrace()
            container.visibility = View.GONE
            null
        }
    }

    fun destroyBanner(adView: AdView?, container: FrameLayout?) {
        try {
            container?.removeAllViews()
            container?.visibility = View.GONE
            adView?.destroy()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // ---- Interstitial -----------------------------------------------------------------------

    fun preloadInterstitial(context: Context) {
        if (!INTERSTITIALS_ENABLED || !initialized) return
        if (interstitial != null || isLoadingInterstitial) return
        isLoadingInterstitial = true
        try {
            val appContext = context.applicationContext
            InterstitialAd.load(
                appContext,
                appContext.getString(R.string.admob_interstitial_ad_unit_id),
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitial = ad
                        isLoadingInterstitial = false
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitial = null
                        isLoadingInterstitial = false
                    }
                }
            )
        } catch (e: Exception) {
            isLoadingInterstitial = false
            e.printStackTrace()
        }
    }

    /**
     * Call only at a natural break (for example when the user returns to the dashboard after
     * finishing a task). Silently does nothing when any condition is not met.
     * [onShowing] runs right before the ad appears so the app lock can ignore the pause.
     */
    fun maybeShowInterstitial(activity: Activity, onShowing: () -> Unit = {}) {
        if (!INTERSTITIALS_ENABLED) return
        if (ProtectionState.isActive) return
        if (activity.isFinishing || activity.isDestroyed) return

        val now = SystemClock.elapsedRealtime()
        if (now - sessionStart < MIN_APP_AGE_MS) return
        if (shownCount >= MAX_PER_SESSION) return
        if (lastShownAt != 0L && now - lastShownAt < MIN_INTERVAL_MS) return

        val ad = interstitial
        if (ad == null) {
            preloadInterstitial(activity)
            return
        }
        interstitial = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitial(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                preloadInterstitial(activity)
            }
        }
        try {
            onShowing()
            lastShownAt = now
            shownCount++
            ad.show(activity)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
