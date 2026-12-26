package com.pridefulapps.ads

import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdPreloader
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.fullscreen.FullScreenAdSource
import com.pridefulapps.ads.fullscreen.SdkCalls
import com.pridefulapps.ads.fullscreen.SdkFullScreenSource
import com.pridefulapps.ads.policy.AdClock

/** Only behind a button that names the reward, e.g. "Watch an ad for 50 coins". `loadAndShow()` is the better way. */
object RewardedAdManager : DirectFullScreenAdManager(AdFormat.REWARDED) {

    override fun source(errors: AdsErrors, clock: AdClock): FullScreenAdSource<Activity> = SdkFullScreenSource(
        SdkCalls(
            load = { request, callback -> RewardedAd.load(request, callback) },
            startPreload = { id, configuration, callback -> RewardedAdPreloader.start(id, configuration, callback) },
            stopPreload = { RewardedAdPreloader.destroy(it) },
            isPreloaded = { RewardedAdPreloader.isAdAvailable(it) },
            poll = { RewardedAdPreloader.pollAd(it) },
            show = { ad, activity, events, onReward ->
                ad.adEventCallback = object : RewardedAdEventCallback, AdEventCallback by events {}
                ad.show(activity) { onReward(it) }
            },
        ),
        errors,
        clock,
    )
}
