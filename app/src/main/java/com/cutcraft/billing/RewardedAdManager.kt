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
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Loads and displays Google AdMob Rewarded video ads to unlock a free 24-hour Pro Pass.
 */
class RewardedAdManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rewardedAd: RewardedAd? = null
    private var pendingOnLoaded: (() -> Unit)? = null
    private var pendingOnFailed: ((String) -> Unit)? = null

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    fun initializeAndPreload() {
        mainHandler.post {
            MobileAds.initialize(appContext) {
                preloadAd()
            }
        }
    }

    fun preloadAd(
        onLoaded: (() -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null
    ) {
        mainHandler.post {
            if (rewardedAd != null) {
                onLoaded?.invoke()
                return@post
            }

            if (onLoaded != null) pendingOnLoaded = onLoaded
            if (onFailed != null) pendingOnFailed = onFailed

            if (_isLoading.value) return@post

            _isLoading.value = true
            val request = AdRequest.Builder().build()
            RewardedAd.load(
                appContext,
                REWARDED_AD_UNIT_ID,
                request,
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedAd = ad
                        _isLoading.value = false
                        val cb = pendingOnLoaded
                        pendingOnLoaded = null
                        pendingOnFailed = null
                        cb?.invoke()
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        val reason = "AdMob (${error.code}): ${error.message}"
                        Log.w("RewardedAdManager", "Rewarded ad failed to load: $reason")
                        rewardedAd = null
                        _isLoading.value = false
                        val cb = pendingOnFailed
                        pendingOnLoaded = null
                        pendingOnFailed = null
                        cb?.invoke(reason)
                    }
                }
            )
        }
    }

    fun showRewardedAd(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onUnavailable: (String) -> Unit
    ) {
        mainHandler.post {
            val currentAd = rewardedAd
            if (currentAd != null) {
                presentAd(activity, currentAd, onRewardEarned, onUnavailable)
                return@post
            }

            preloadAd(
                onLoaded = {
                    val freshlyLoaded = rewardedAd
                    if (freshlyLoaded != null && !activity.isFinishing && !activity.isDestroyed) {
                        presentAd(activity, freshlyLoaded, onRewardEarned, onUnavailable)
                    } else {
                        onUnavailable("Ad loaded after activity closed")
                    }
                },
                onFailed = { reason ->
                    onUnavailable(reason)
                }
            )
        }
    }

    private fun presentAd(
        activity: Activity,
        ad: RewardedAd,
        onRewardEarned: () -> Unit,
        onUnavailable: (String) -> Unit
    ) {
        rewardedAd = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadAd()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                val reason = "Show failed (${error.code}): ${error.message}"
                Log.w("RewardedAdManager", reason)
                preloadAd()
                onUnavailable(reason)
            }
        }

        ad.show(activity) {
            onRewardEarned()
        }
    }

    companion object {
        private val REWARDED_AD_UNIT_ID: String
            get() = BuildConfig.ADMOB_REWARDED_AD_UNIT_ID
    }
}
