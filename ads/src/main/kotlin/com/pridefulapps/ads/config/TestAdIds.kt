package com.pridefulapps.ads.config

import com.pridefulapps.ads.AdFormat

/** Google's demo ad units: https://developers.google.com/admob/android/next-gen/test-ads */
internal object TestAdIds {
    private const val PUBLISHER = "ca-app-pub-3940256099942544"

    fun forFormat(format: AdFormat): String = PUBLISHER + when (format) {
        AdFormat.APP_OPEN -> "/9257395921"
        AdFormat.BANNER, AdFormat.COLLAPSIBLE_BANNER -> "/9214589741"
        AdFormat.NATIVE_BANNER, AdFormat.NATIVE -> "/2247696110"
        AdFormat.INTERSTITIAL -> "/1033173712"
        AdFormat.REWARDED -> "/5224354917"
        AdFormat.REWARDED_INTERSTITIAL -> "/5354046379"
    }

    fun isTestAppId(appId: String): Boolean = appId.startsWith(PUBLISHER)
}
