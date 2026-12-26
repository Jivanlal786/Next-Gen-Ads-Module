package com.pridefulapps.ads

import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.analytics.AdRevenue
import com.pridefulapps.ads.analytics.eventParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdEventTest {

    private val paid = AdEvent.Paid(AdRevenue(5_000, "USD", "precise", "AdMob"))
    private val events = listOf(
        AdEvent.Loaded(), AdEvent.LoadFailed("no_fill"), AdEvent.Shown(), AdEvent.ShowFailed("ad_reused"),
        AdEvent.Clicked(), AdEvent.Rewarded("coins", 1), paid, AdEvent.Closed(),
        AdEvent.SplashSkipped(NotShownReason.TIMEOUT),
    )

    @Test
    fun `no event uses a name that Firebase or AdMob logs by itself`() {
        val reserved = setOf("ad_impression", "ad_click", "ad_reward", "ad_exposure", "ad_query", "adunit_exposure")
        events.forEach {
            assertFalse(it.name in reserved)
            assertTrue(it.name.matches(Regex("[a-z][a-z0-9_]{0,39}")))
        }
        assertEquals(events.size, events.map { it.name }.toSet().size)
    }

    @Test
    fun `revenue is sent in currency units, under names Firebase doesn't add up`() {
        assertEquals(0.005, paid.params["revenue"])
        assertFalse("value" in paid.params || "currency" in paid.params)
    }

    @Test
    fun `an event names the ad, its size and its screen, and leaves out what is missing`() {
        val ad = AdInfo(AdFormat.BANNER, AD_ID, "320x50", "home")
        val expected = mapOf("ad_type" to "banner", "ad_unit" to AD_ID, "ad_size" to "320x50", "ad_screen" to "home")
        assertEquals(expected, eventParams(ad, AdEvent.Loaded()))
        assertEquals(expected + ("error_code" to "no_fill"), eventParams(ad, AdEvent.LoadFailed("no_fill")))
        val skipped = eventParams(ad.copy(adUnitId = "", screen = null), AdEvent.SplashSkipped(NotShownReason.OFFLINE))
        assertEquals(mapOf("ad_type" to "banner", "ad_size" to "320x50", "reason" to "offline"), skipped)
        val params = eventParams(ad.copy(screen = "x".repeat(200)), AdEvent.Shown())
        assertEquals(100, params["ad_screen"].toString().length)
    }
}
