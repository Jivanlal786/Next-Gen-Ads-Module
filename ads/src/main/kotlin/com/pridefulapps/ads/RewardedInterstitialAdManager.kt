package com.pridefulapps.ads

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.fragment.app.Fragment
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewardedinterstitial.RewardedInterstitialAd
import com.google.android.libraries.ads.mobile.sdk.rewardedinterstitial.RewardedInterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewardedinterstitial.RewardedInterstitialAdPreloader
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.fullscreen.AdCall
import com.pridefulapps.ads.fullscreen.FullScreenAdSource
import com.pridefulapps.ads.fullscreen.SdkCalls
import com.pridefulapps.ads.fullscreen.SdkFullScreenSource
import com.pridefulapps.ads.fullscreen.launch
import com.pridefulapps.ads.policy.AdClock

/**
 * Google requires an intro with a way to skip before this format. The module shows it with your `rewardText`.
 * `screen`, `adId` and `fallbackAdId` work as in [InterstitialAdManager].
 */
object RewardedInterstitialAdManager : FullScreenAdManager(AdFormat.REWARDED_INTERSTITIAL) {

    fun <T : ComponentActivity> show(
        activity: T,
        rewardText: String,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: T.(AdResult) -> Unit,
    ) = launch(activity, call(AdSpot(screen, adId, fallbackAdId), waitForLoad = false, rewardText), onDone)

    fun <F : Fragment> show(
        fragment: F,
        rewardText: String,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: F.(AdResult) -> Unit,
    ) = launch(fragment, call(AdSpot(screen, adId, fallbackAdId), waitForLoad = false, rewardText), onDone)

    fun <T : ComponentActivity> loadAndShow(
        activity: T,
        rewardText: String,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: T.(AdResult) -> Unit,
    ) = launch(activity, call(AdSpot(screen, adId, fallbackAdId), waitForLoad = true, rewardText), onDone)

    fun <F : Fragment> loadAndShow(
        fragment: F,
        rewardText: String,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: F.(AdResult) -> Unit,
    ) = launch(fragment, call(AdSpot(screen, adId, fallbackAdId), waitForLoad = true, rewardText), onDone)

    private fun call(spot: AdSpot, waitForLoad: Boolean, rewardText: String) =
        AdCall(format, spot, waitForLoad, rewardText)

    override fun source(errors: AdsErrors, clock: AdClock): FullScreenAdSource<Activity> = SdkFullScreenSource(
        SdkCalls(
            load = { request, callback -> RewardedInterstitialAd.load(request, callback) },
            startPreload = { id, configuration, callback ->
                RewardedInterstitialAdPreloader.start(id, configuration, callback)
            },
            stopPreload = { RewardedInterstitialAdPreloader.destroy(it) },
            isPreloaded = { RewardedInterstitialAdPreloader.isAdAvailable(it) },
            poll = { RewardedInterstitialAdPreloader.pollAd(it) },
            show = { ad, activity, events, onReward ->
                ad.adEventCallback = object : RewardedInterstitialAdEventCallback, AdEventCallback by events {}
                ad.show(activity) { onReward(it) }
            },
        ),
        errors,
        clock,
    )
}
