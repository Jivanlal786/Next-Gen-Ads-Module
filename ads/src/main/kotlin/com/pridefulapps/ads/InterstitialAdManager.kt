package com.pridefulapps.ads

import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdPreloader
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.fullscreen.FullScreenAdSource
import com.pridefulapps.ads.fullscreen.SdkCalls
import com.pridefulapps.ads.fullscreen.SdkFullScreenSource
import com.pridefulapps.ads.policy.AdClock

/** Call at a natural break, like leaving a finished page. Never at app start or exit. `preload()` is the better way. */
object InterstitialAdManager : DirectFullScreenAdManager(AdFormat.INTERSTITIAL) {

    override fun source(errors: AdsErrors, clock: AdClock): FullScreenAdSource<Activity> = SdkFullScreenSource(
        SdkCalls(
            load = { request, callback -> InterstitialAd.load(request, callback) },
            startPreload = { id, configuration, callback ->
                InterstitialAdPreloader.start(id, configuration, callback)
            },
            stopPreload = { InterstitialAdPreloader.destroy(it) },
            isPreloaded = { InterstitialAdPreloader.isAdAvailable(it) },
            poll = { InterstitialAdPreloader.pollAd(it) },
            show = { ad, activity, events, _ ->
                ad.adEventCallback = object : InterstitialAdEventCallback, AdEventCallback by events {}
                ad.show(activity)
            },
        ),
        errors,
        clock,
    )
}
