package com.cutcraft.billing

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cutcraft.BuildConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

/**
 * Manages AdMob Interstitial ads shown at natural transition points (after a free export)
 * with a fair cooldown so revenue is maximized without hurting retention or Play ratings.
 * Never shown to Pro users (Permanent Pro or active 24h Rewarded Pass).
 */
class InterstitialAdManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var interstitialAd: InterstitialAd? = null
    private var isLoading = false
    private var lastShownAtMs = 0L

    fun preloadAd() {
        mainHandler.post {
            if (interstitialAd != null || isLoading) return@post
            isLoading = true
            val request = AdRequest.Builder().build()
            InterstitialAd.load(
                appContext,
                INTERSTITIAL_AD_UNIT_ID,
                request,
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                        isLoading = false
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("InterstitialAdManager", "Failed to load (${error.code}): ${error.message}")
                        interstitialAd = null
                        isLoading = false
                    }
                }
            )
        }
    }

    /**
     * Shows an interstitial ad if loaded and cooldown elapsed, then invokes [onComplete].
     * Always calls [onComplete] immediately if user is Pro, ad isn't ready, or cooldown is active.
     */
    fun showIfEligible(
        activity: Activity,
        isPro: Boolean,
        onComplete: () -> Unit = {}
    ) {
        if (isPro) {
            onComplete()
            return
        }
        mainHandler.post {
            val now = System.currentTimeMillis()
            val ad = interstitialAd
            if (ad == null || (now - lastShownAtMs) < COOLDOWN_MS || activity.isFinishing || activity.isDestroyed) {
                preloadAd()
                onComplete()
                return@post
            }

            interstitialAd = null
            lastShownAtMs = now
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    preloadAd()
                    onComplete()
                }

                override fun onAdFailedToShowFullScreenContent(error: AdError) {
                    Log.w("InterstitialAdManager", "Show failed (${error.code}): ${error.message}")
                    preloadAd()
                    onComplete()
                }
            }
            ad.show(activity)
        }
    }

    companion object {
        private const val COOLDOWN_MS = 60_000L
        private val INTERSTITIAL_AD_UNIT_ID: String
            get() = BuildConfig.ADMOB_INTERSTITIAL_AD_UNIT_ID
    }
}
