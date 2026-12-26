package com.pridefulapps.ads

import org.junit.Assert.assertEquals
import org.junit.Test

class AdManagersTest {

    @Test
    fun `each full-screen ad type has its own manager`() {
        assertEquals(AdFormat.INTERSTITIAL, InterstitialAdManager.format)
        assertEquals(AdFormat.REWARDED, RewardedAdManager.format)
        assertEquals(AdFormat.REWARDED_INTERSTITIAL, RewardedInterstitialAdManager.format)
        assertEquals(AdFormat.APP_OPEN, AppOpenAdManager.format)
    }

    @Test
    fun `without init the managers do nothing instead of crashing`() {
        listOf(InterstitialAdManager, RewardedAdManager, RewardedInterstitialAdManager, AppOpenAdManager).forEach {
            assertEquals(false, it.isReady)
            assertEquals(false, it.isReady("home"))
        }
    }
}
