package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AdsSetupTest {

    @Test
    fun `every ID goes to its own ad type`() {
        val ids = AdIds(
            appOpen = "app open",
            banner = "banner",
            collapsibleBanner = "collapsible",
            nativeBanner = "native banner",
            nativeAd = "native",
            interstitial = "interstitial",
            rewarded = "rewarded",
            rewardedInterstitial = "rewarded interstitial",
        ).byFormat()

        assertEquals("app open", ids[AdFormat.APP_OPEN])
        assertEquals("banner", ids[AdFormat.BANNER])
        assertEquals("collapsible", ids[AdFormat.COLLAPSIBLE_BANNER])
        assertEquals("native banner", ids[AdFormat.NATIVE_BANNER])
        assertEquals("native", ids[AdFormat.NATIVE])
        assertEquals("interstitial", ids[AdFormat.INTERSTITIAL])
        assertEquals("rewarded", ids[AdFormat.REWARDED])
        assertEquals("rewarded interstitial", ids[AdFormat.REWARDED_INTERSTITIAL])
    }

    @Test
    fun `an ID that is left out turns its ad type off`() {
        assertEquals(AdFormat.entries.toSet(), AdIds().byFormat().filterValues { it.isEmpty() }.keys)
    }

    @Test
    fun `the careful settings are the default`() {
        val setup = AdsSetup(AdIds())

        assertEquals("ads_config", setup.remoteConfigKey)
        assertEquals(AdLimits(), setup.limits)
        assertFalse(setup.nativeReloadOnClick)
        assertFalse(setup.welcomeBackScreen)
        assertFalse(setup.forceTestIds)
    }
}
