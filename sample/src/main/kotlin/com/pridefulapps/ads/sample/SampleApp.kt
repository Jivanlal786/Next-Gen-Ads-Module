package com.pridefulapps.ads.sample

import android.app.Application
import com.pridefulapps.ads.AdIds
import com.pridefulapps.ads.Ads
import com.pridefulapps.ads.AdsSetup
import com.pridefulapps.ads.AppOpenAdManager
import com.pridefulapps.ads.InterstitialAdManager

class SampleApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Ads.init(this, AdsSetup(ids = SAMPLE_IDS, forceTestIds = true, onEvent = AdLog::addEvent))
        InterstitialAdManager.preload()
        AppOpenAdManager.showOnReturn()
    }

    private companion object {
        /** Your own IDs go here. Debug builds swap every ID for Google's test ID. */
        const val ID = "ca-app-pub-0000000000000000/0000000000"
        val SAMPLE_IDS = AdIds(
            appOpen = ID,
            banner = ID,
            collapsibleBanner = ID,
            nativeBanner = ID,
            nativeAd = ID,
            interstitial = ID,
            rewarded = ID,
            rewardedInterstitial = ID,
        )
    }
}
