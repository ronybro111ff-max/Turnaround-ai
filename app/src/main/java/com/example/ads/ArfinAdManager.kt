package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

/**
 * Manages Google Mobile Ads (AdMob) initialization, banner, and interstitial ad units for ARFIN AI.
 */
object ArfinAdManager {
    private const val TAG = "ArfinAdManager"

    // Official Google Mobile Ads Test Ad Unit IDs
    const val TEST_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
    const val TEST_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"
    const val TEST_REWARDED_AD_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    private var interstitialAd: InterstitialAd? = null
    private var isInitializing = false
    var adsEnabled: Boolean = false
    var isInitialized = false
        private set

    fun initialize(context: Context, onComplete: () -> Unit = {}) {
        if (!adsEnabled || isInitialized || isInitializing) {
            onComplete()
            return
        }
        isInitializing = true
        try {
            // Configure test device policy
            val configuration = RequestConfiguration.Builder()
                .setTestDeviceIds(listOf(AdRequest.DEVICE_ID_EMULATOR))
                .build()
            MobileAds.setRequestConfiguration(configuration)

            MobileAds.initialize(context) { status ->
                isInitialized = true
                isInitializing = false
                Log.d(TAG, "Google Mobile Ads SDK initialized successfully: ${status.adapterStatusMap.keys}")
                onComplete()
            }
        } catch (e: Exception) {
            isInitializing = false
            Log.e(TAG, "Google Mobile Ads initialization exception: ${e.message}")
            onComplete()
        }
    }

    fun loadInterstitialAd(
        context: Context,
        adUnitId: String = TEST_INTERSTITIAL_AD_UNIT_ID,
        onLoaded: () -> Unit = {},
        onFailed: (String) -> Unit = {}
    ) {
        if (!adsEnabled) {
            onFailed("Ads are turned off.")
            return
        }
        val adRequest = AdRequest.Builder().build()
        InterstitialAd.load(
            context,
            adUnitId,
            adRequest,
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    Log.d(TAG, "Interstitial ad loaded successfully")
                    onLoaded()
                }

                override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                    interstitialAd = null
                    Log.w(TAG, "Interstitial ad failed to load: ${loadAdError.message}")
                    onFailed(loadAdError.message)
                }
            }
        )
    }

    fun showInterstitialAd(
        activity: Activity,
        onDismissed: () -> Unit = {}
    ) {
        if (!adsEnabled) {
            onDismissed()
            return
        }
        val ad = interstitialAd
        if (ad != null) {
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    Log.d(TAG, "Interstitial ad dismissed")
                    interstitialAd = null
                    onDismissed()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    Log.e(TAG, "Failed to show interstitial ad: ${adError.message}")
                    interstitialAd = null
                    onDismissed()
                }
            }
            ad.show(activity)
        } else {
            Log.d(TAG, "No interstitial ad ready to display")
            onDismissed()
        }
    }
}
