package com.pridefulapps.ads

import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAd
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdPreloader
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.fullscreen.FullScreenAdSource
import com.pridefulapps.ads.fullscreen.SdkCalls
import com.pridefulapps.ads.fullscreen.SdkFullScreenSource
import com.pridefulapps.ads.policy.AdClock

/** For the splash screen use [SplashAdManager]. For returning users call [showOnReturn] once. */
object AppOpenAdManager : DirectFullScreenAdManager(AdFormat.APP_OPEN) {

    /**
     * Shows an ad when the user comes back to the app. To keep it away from a screen, mark the Activity or Fragment
     * with [NoAppOpenAds], or list Activities you can't change in [except].
     */
    fun showOnReturn(
        vararg except: Class<out Activity>,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = MainThread.run {
        val spot = AdSpot(screen, adId, fallbackAdId)
        Ads.withCore("AppOpenAdManager.showOnReturn") { it.appOpenReturn.enable(except.toSet(), spot) }
    }

    /** For trips out of the app that you start in another way than [openLink], [openOutside] or [launchOutside]. */
    fun skipNextReturn() = MainThread.run {
        Ads.withCore("AppOpenAdManager.skipNextReturn") { it.state.returnSkip.skipNext() }
    }

    override fun source(errors: AdsErrors, clock: AdClock): FullScreenAdSource<Activity> = SdkFullScreenSource(
        SdkCalls(
            load = { request, callback -> AppOpenAd.load(request, callback) },
            startPreload = { id, configuration, callback -> AppOpenAdPreloader.start(id, configuration, callback) },
            stopPreload = { AppOpenAdPreloader.destroy(it) },
            isPreloaded = { AppOpenAdPreloader.isAdAvailable(it) },
            poll = { AppOpenAdPreloader.pollAd(it) },
            show = { ad, activity, events, _ ->
                ad.adEventCallback = object : AppOpenAdEventCallback, AdEventCallback by events {}
                ad.show(activity)
            },
        ),
        errors,
        clock,
    )
}
