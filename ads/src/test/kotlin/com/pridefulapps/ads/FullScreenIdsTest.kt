package com.pridefulapps.ads

import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.config.AdSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FullScreenIdsTest : FullScreenEngineRig() {

    // region an ID per screen

    private fun useScreenIds(vararg ids: Pair<String, String>) {
        config = config.copy(
            screenIds = ids.associate { (screen, id) ->
                screen to mapOf(AdFormat.INTERSTITIAL to id, AdFormat.REWARDED to id)
            },
        )
    }

    @Test
    fun `each screen loads its own id and reports it`() {
        useScreenIds("shop" to OTHER_AD_ID)
        start(AdFormat.REWARDED, screen = "shop")
        assertEquals(OTHER_AD_ID, rewarded.loads.last().adUnitId)
        rewarded.succeed().events.onImpression()
        assertEquals(listOf("ads_load", "ads_show"), tracker.names)
        assertEquals(
            setOf(AdInfo(AdFormat.REWARDED, OTHER_AD_ID, AdInfo.FULL_SCREEN, "shop")),
            tracker.ads.toSet(),
        )
    }

    @Test
    fun `an ad kept for one screen is not used for a screen with another id`() {
        useScreenIds("shop" to OTHER_AD_ID)
        start(AdFormat.REWARDED, screen = "shop")
        time.advance(8_000)
        val shopAd = rewarded.succeed()

        start(AdFormat.REWARDED, screen = "home")
        assertNull(shopAd.shownOn)
        assertEquals(AD_ID, rewarded.loads.last().adUnitId)
        rewarded.succeed().events.onDismissed()

        start(AdFormat.REWARDED, screen = "shop")
        assertSame(screen, shopAd.shownOn)
    }

    @Test
    fun `an id that is empty on one screen shows nothing there`() {
        useScreenIds("shop" to "")
        start(AdFormat.REWARDED, screen = "shop")
        assertEquals(notShown(NotShownReason.EMPTY_ID), results)
        start(AdFormat.REWARDED, screen = "home")
        assertEquals(1, rewarded.loads.size)
    }

    @Test
    fun `screens with the same id share one preloaded ad`() {
        useScreenIds("shop" to OTHER_AD_ID)
        listOf(null, "home", "shop").forEach { engine.preload(AdFormat.INTERSTITIAL, AdSpot(it)) }
        assertEquals(listOf(AD_ID, OTHER_AD_ID), interstitials.preloading)
    }

    @Test
    fun `never more than Google's six preloaded ads`() {
        useScreenIds(*(1..8).map { "s$it" to "ca-app-pub-1234567890123456/000000000$it" }.toTypedArray())
        (1..8).forEach { engine.preload(AdFormat.INTERSTITIAL, AdSpot("s$it")) }
        assertEquals(6, interstitials.preloading.size)
        assertEquals(2, warnings.size)
    }

    // endregion

    // region an ID passed in the call

    @Test
    fun `a passed id is the one that is loaded and reported`() {
        start(AdFormat.REWARDED, screen = "shop", adId = PASSED_AD_ID)
        assertEquals(PASSED_AD_ID, rewarded.loads.last().adUnitId)
        rewarded.succeed().events.onImpression()
        assertEquals(
            setOf(AdInfo(AdFormat.REWARDED, PASSED_AD_ID, AdInfo.FULL_SCREEN, "shop")),
            tracker.ads.toSet(),
        )
    }

    @Test
    fun `preload and show find each other by the id`() {
        engine.preload(AdFormat.INTERSTITIAL, AdSpot(adId = PASSED_AD_ID))
        assertEquals(listOf(PASSED_AD_ID), interstitials.preloading)
        val ad = FakeAd(PASSED_AD_ID, time.nowMs)
        interstitials.preloaded = ad
        assertTrue(engine.isReady(AdFormat.INTERSTITIAL, AdSpot(adId = PASSED_AD_ID)))
        assertFalse(engine.isReady(AdFormat.INTERSTITIAL))

        start(AdFormat.INTERSTITIAL, wait = false)
        assertEquals(notShown(NotShownReason.NOT_LOADED), results)
        start(AdFormat.INTERSTITIAL, wait = false, adId = PASSED_AD_ID)
        assertSame(screen, ad.shownOn)
    }

    @Test
    fun `a passed empty id shows nothing and asks for nothing`() {
        engine.preload(AdFormat.REWARDED, AdSpot(adId = "", fallbackAdId = FALLBACK_AD_ID))
        start(AdFormat.REWARDED, adId = "", fallback = FALLBACK_AD_ID)
        assertEquals(notShown(NotShownReason.EMPTY_ID), results)
        assertTrue(rewarded.loads.isEmpty() && rewarded.preloading.isEmpty())
    }

    @Test
    fun `an empty format in Remote Config doesn't touch a passed id`() {
        engine.preload(AdFormat.INTERSTITIAL, AdSpot(adId = PASSED_AD_ID))
        config = config.copy(remotelyOff = setOf(AdFormat.INTERSTITIAL))
        access()
        assertEquals(listOf(PASSED_AD_ID), interstitials.preloading)
    }

    // endregion

    // region a second ID for when the first one fails

    private fun startBoth(format: AdFormat = AdFormat.REWARDED, wait: Boolean = true) =
        start(format, wait, adId = PASSED_AD_ID, fallback = FALLBACK_AD_ID)

    private val FakeSource.asked get() = loads.map { it.adUnitId }

    @Test
    fun `the fallback loads after the first fails, behind the same dialog, with one callback`() {
        startBoth()
        assertEquals(listOf(PASSED_AD_ID), rewarded.asked)
        rewarded.fail(transient = false)
        assertEquals("loading", dialogs.open)
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID), rewarded.asked)
        rewarded.succeed().events.run {
            onShown()
            onImpression()
            onDismissed()
        }
        assertEquals(listOf(AdResult.Closed), results)
        assertEquals(listOf("ads_load_fail", "ads_load", "ads_show", "ads_close"), tracker.names)
        assertEquals(listOf(PASSED_AD_ID) + List(3) { FALLBACK_AD_ID }, tracker.ads.map { it.adUnitId })
    }

    @Test
    fun `each id is asked once, so the user isn't kept waiting for retries`() {
        startBoth()
        rewarded.fail(transient = true)
        rewarded.fail(transient = true)
        time.advance(60_000)
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID), rewarded.asked)
        assertEquals(notShown(NotShownReason.LOAD_FAILED), results)
    }

    @Test
    fun `the fallback is left alone when the first one loads`() {
        startBoth()
        rewarded.succeed()
        assertEquals(listOf(PASSED_AD_ID), rewarded.asked)
    }

    @Test
    fun `both tries share one timeout`() {
        startBoth()
        time.advance(6_000)
        rewarded.fail(transient = false)
        time.advance(2_000)
        assertEquals(notShown(NotShownReason.TIMEOUT), results)
        assertNull(dialogs.open)
        assertNull(rewarded.succeed().shownOn)
        assertEquals(1, results.size)
    }

    @Test
    fun `no second try after Cancel, a timeout or a lost connection`() {
        startBoth()
        checkNotNull(dialogs.cancel)()
        rewarded.fail(transient = false)
        assertEquals(1, rewarded.loads.size)

        startBoth()
        time.advance(8_000)
        rewarded.fail(transient = false)
        assertEquals(2, rewarded.loads.size)

        startBoth()
        rewarded.fail(transient = true, network = true)
        assertEquals(3, rewarded.loads.size)
        assertEquals(
            listOf(NotShownReason.USER_SKIPPED, NotShownReason.TIMEOUT, NotShownReason.OFFLINE).map(AdResult::NotShown),
            results,
        )
    }

    @Test
    fun `a lost connection still shows a fallback that is already here`() {
        startBoth()
        val ready = FakeAd(FALLBACK_AD_ID, time.nowMs).also { rewarded.preloaded = it }
        rewarded.fail(transient = true, network = true)
        assertSame(screen, ready.shownOn)
        assertEquals(1, rewarded.loads.size)
    }

    @Test
    fun `an id in the wrong form counts as failed, and the fallback takes over, not the common id`() {
        start(AdFormat.REWARDED, adId = "my-ad", fallback = FALLBACK_AD_ID)
        assertEquals(listOf(FALLBACK_AD_ID), rewarded.asked)
        rewarded.succeed().events.onDismissed()
        start(AdFormat.REWARDED, adId = "my-ad")
        assertEquals(AdResult.NotShown(NotShownReason.LOAD_FAILED), results.last())
        assertEquals(1, rewarded.loads.size)
    }

    @Test
    fun `the fallback also works behind the id from the setup`() {
        start(AdFormat.REWARDED, fallback = FALLBACK_AD_ID)
        rewarded.fail(transient = false)
        assertEquals(listOf(AD_ID, FALLBACK_AD_ID), rewarded.asked)
    }

    @Test
    fun `rotation in the middle keeps the fallback and asks for nothing twice`() {
        startBoth()
        rewarded.fail(transient = false)
        val rotated = rotate()
        resume(rotated)
        startBoth()
        assertSame(rotated, rewarded.succeed().shownOn)
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID), rewarded.asked)
    }

    @Test
    fun `an ad shown from the fallback counts once for the session`() {
        startBoth(AdFormat.INTERSTITIAL)
        interstitials.fail(transient = false)
        interstitials.succeed().events.onShown()
        assertEquals(1, state.interstitialsThisSession)
    }

    private fun preloadBoth() = engine.preload(AdFormat.INTERSTITIAL, AdSpot(null, PASSED_AD_ID, FALLBACK_AD_ID))

    @Test
    fun `the fallback is preloaded only while the first id has no ad`() {
        preloadBoth()
        assertEquals(listOf(PASSED_AD_ID), interstitials.preloading)
        interstitials.preloadFails(PASSED_AD_ID)
        interstitials.preloadFails(PASSED_AD_ID)
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID), interstitials.preloading)
        interstitials.preloadSucceeds(PASSED_AD_ID)
        assertEquals(listOf(PASSED_AD_ID), interstitials.preloading)
        // A last word from the stopped preloader changes nothing.
        interstitials.preloadFails(FALLBACK_AD_ID)
        assertEquals(listOf(PASSED_AD_ID), interstitials.preloading)
    }

    @Test
    fun `no fallback preload without a connection`() {
        preloadBoth()
        interstitials.preloadFails(PASSED_AD_ID, network = true)
        assertEquals(listOf(PASSED_AD_ID), interstitials.preloading)
    }

    @Test
    fun `show takes the first id's ad, else the fallback's`() {
        val spot = AdSpot(null, PASSED_AD_ID, FALLBACK_AD_ID)
        val second = FakeAd(FALLBACK_AD_ID, time.nowMs).also { interstitials.ready += it }
        assertTrue(engine.isReady(AdFormat.INTERSTITIAL, spot))
        val first = FakeAd(PASSED_AD_ID, time.nowMs).also { interstitials.ready += it }
        startBoth(AdFormat.INTERSTITIAL, wait = false)
        assertSame(screen, first.shownOn)
        first.events.onDismissed()

        val rewardedSecond = FakeAd(FALLBACK_AD_ID, time.nowMs).also { rewarded.ready += it }
        startBoth(AdFormat.REWARDED, wait = false)
        assertSame(screen, rewardedSecond.shownOn)
        assertNull(second.shownOn)
    }

    @Test
    fun `fallbacks never push a first id out of Google's six`() {
        fun id(n: Int) = "ca-app-pub-1234567890123456/000000000$n"
        (1..6).forEach { engine.preload(AdFormat.INTERSTITIAL, AdSpot(null, id(it), FALLBACK_AD_ID)) }
        interstitials.preloadFails(id(1))
        assertEquals((1..6).map(::id), interstitials.preloading)
    }

    // endregion
}
