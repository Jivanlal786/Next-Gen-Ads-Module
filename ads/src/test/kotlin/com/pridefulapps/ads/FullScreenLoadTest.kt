package com.pridefulapps.ads

import com.pridefulapps.ads.analytics.AdRevenue
import com.pridefulapps.ads.policy.Readiness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FullScreenLoadTest : FullScreenEngineRig() {

    // region load and show

    @Test
    fun `loads behind a dialog, shows, and calls back once`() {
        start(AdFormat.INTERSTITIAL)
        assertEquals("loading", dialogs.open)
        val ad = interstitials.succeed()
        assertNull(dialogs.open)
        assertSame(screen, ad.shownOn)
        ad.events.onShown()
        ad.events.onImpression()
        ad.events.onPaid(AdRevenue(5_000, "USD", "precise", "AdMob"))
        assertTrue(results.isEmpty())
        ad.events.onDismissed()
        ad.events.onDismissed()
        time.advance(60_000)
        assertEquals(listOf(AdResult.Closed), results)
        assertEquals(listOf("ads_load", "ads_show", "ads_revenue", "ads_close"), tracker.names)
    }

    @Test
    fun `timeout carries on and the late ad waits for the next call`() {
        start(AdFormat.REWARDED)
        time.advance(8_000)
        assertEquals(notShown(NotShownReason.TIMEOUT), results)
        assertNull(dialogs.open)

        val late = rewarded.succeed()
        assertNull(late.shownOn)
        start(AdFormat.REWARDED)
        assertSame(screen, late.shownOn)
        assertEquals(1, rewarded.loads.size)
    }

    @Test
    fun `a call during a late load joins it instead of asking for a second ad`() {
        start(AdFormat.REWARDED)
        time.advance(8_000)
        start(AdFormat.REWARDED)
        assertEquals(1, rewarded.loads.size)
        assertSame(screen, rewarded.succeed().shownOn)
    }

    @Test
    fun `an ad older than an hour is thrown away`() {
        start(AdFormat.REWARDED)
        time.advance(8_000)
        val old = rewarded.succeed()
        time.advance(60 * 60_000L)
        start(AdFormat.REWARDED)
        assertTrue(old.destroyed)
        assertNull(old.shownOn)
        assertEquals(2, rewarded.loads.size)
    }

    @Test
    fun `a server error is retried three times at most, no fill never`() {
        config = config.copy(limits = config.limits.copy(loadTimeoutSeconds = 15))
        start(AdFormat.REWARDED)
        listOf(1_000L, 2_000L, 4_000L).forEach {
            rewarded.fail(transient = true)
            time.advance(it)
        }
        assertEquals(4, rewarded.loads.size)
        rewarded.fail(transient = true)
        assertEquals(notShown(NotShownReason.LOAD_FAILED), results)

        start(AdFormat.REWARDED)
        rewarded.fail(transient = false)
        assertEquals(5, rewarded.loads.size)
        assertEquals(2, results.size)
    }

    @Test
    fun `no retry once nobody waits`() {
        start(AdFormat.REWARDED)
        time.advance(8_000)
        rewarded.fail(transient = true)
        time.advance(60_000)
        assertEquals(1, rewarded.loads.size)
    }

    // endregion

    // region bugs found in review

    @Test
    fun `offline carries on at once, without a dialog or a request`() {
        isOnline = false
        start(AdFormat.REWARDED)
        assertEquals(notShown(NotShownReason.OFFLINE), results)
        assertNull(dialogs.open)
        assertTrue(rewarded.loads.isEmpty())
    }

    @Test
    fun `offline still shows an ad that is already loaded`() {
        interstitials.preloaded = FakeAd(AD_ID, time.nowMs)
        isOnline = false
        start(AdFormat.INTERSTITIAL)
        assertTrue(engine.isBusy)
        assertTrue(results.isEmpty())
    }

    @Test
    fun `a lost connection during loading ends the wait at once`() {
        start(AdFormat.REWARDED)
        rewarded.fail(transient = true, network = true)
        assertEquals(notShown(NotShownReason.OFFLINE), results)
        assertNull(dialogs.open)
        time.advance(60_000)
        assertEquals(1, rewarded.loads.size)
    }

    @Test
    fun `an ad that opens late counts as open until it closes, and calls back once`() {
        start(AdFormat.INTERSTITIAL)
        val late = interstitials.succeed()
        time.advance(5_000)
        assertEquals(notShown(NotShownReason.SHOW_FAILED), results)

        late.events.onShown()
        start(AdFormat.REWARDED)
        assertEquals(AdResult.NotShown(NotShownReason.ANOTHER_AD_ACTIVE), results.last())
        time.advance(120_000)
        assertTrue("still open", engine.isBusy)

        late.events.onDismissed()
        assertFalse(engine.isBusy)
        assertEquals(2, results.size)
        assertEquals("counted once", 1, state.interstitialsThisSession)
        start(AdFormat.REWARDED)
        assertEquals("loading", dialogs.open)
    }

    @Test
    fun `an ad that never opens doesn't block the others for good`() {
        start(AdFormat.INTERSTITIAL)
        interstitials.succeed()
        time.advance(5_000)
        assertTrue(engine.isBusy)
        time.advance(30_000)
        assertFalse(engine.isBusy)
    }

    @Test
    fun `a late ad whose close was never reported ends when a screen is back`() {
        start(AdFormat.INTERSTITIAL)
        val late = interstitials.succeed()
        time.advance(5_000)
        hosts.onPaused(screen)
        late.events.onShown()
        time.advance(120_000)
        assertTrue(engine.isBusy)
        resume(screen)
        time.advance(1_000)
        assertFalse(engine.isBusy)
    }

    @Test
    fun `no ad opens over a screen that is closing`() {
        start(AdFormat.INTERSTITIAL)
        screen.isClosing = true
        val ad = interstitials.succeed()
        assertNull(ad.shownOn)
        assertEquals(notShown(NotShownReason.SCREEN_CLOSED), results)
        assertFalse("kept for the next call", ad.destroyed)
    }

    @Test
    fun `cancelling a rewarded ad gives no reward, calls back once and keeps the ad for later`() {
        start(AdFormat.REWARDED)
        val cancel = checkNotNull(dialogs.cancel)
        cancel()
        cancel()
        assertEquals(notShown(NotShownReason.USER_SKIPPED), results)
        assertNull(dialogs.open)
        val ad = rewarded.succeed()
        assertNull(ad.shownOn)
        start(AdFormat.REWARDED)
        assertSame(screen, ad.shownOn)
    }

    @Test
    fun `only rewarded ads can be cancelled while loading`() {
        start(AdFormat.INTERSTITIAL)
        assertNull(dialogs.cancel)
    }

    @Test
    fun `a click keeps the next app open ad away`() {
        start(AdFormat.INTERSTITIAL)
        interstitials.succeed().events.onClicked()
        assertTrue(state.returnSkip.consume())
    }

    // endregion

    // region preload and show

    @Test
    fun `shows the preloaded ad at once and carries on without one`() {
        engine.preload(AdFormat.INTERSTITIAL)
        assertEquals(listOf(AD_ID), interstitials.preloading)
        start(AdFormat.INTERSTITIAL, wait = false)
        assertEquals(notShown(NotShownReason.NOT_LOADED), results)

        val ad = FakeAd(AD_ID, time.nowMs)
        interstitials.preloaded = ad
        assertTrue(engine.isReady(AdFormat.INTERSTITIAL))
        start(AdFormat.INTERSTITIAL, wait = false)
        assertSame(screen, ad.shownOn)
        assertTrue(interstitials.loads.isEmpty())
    }

    @Test
    fun `preload asked for too early starts when the SDK is ready`() {
        readiness = Readiness.STARTING
        engine.preload(AdFormat.INTERSTITIAL)
        assertTrue(interstitials.preloading.isEmpty())
        readiness = Readiness.READY
        access()
        access()
        assertEquals(listOf(AD_ID), interstitials.preloading)
    }

    @Test
    fun `preload follows the remote id and stops when ads go off`() {
        engine.preload(AdFormat.INTERSTITIAL)
        config = testConfig(ids = mapOf(AdFormat.INTERSTITIAL to OTHER_AD_ID))
        access()
        assertEquals(listOf(OTHER_AD_ID), interstitials.preloading)
        config = config.copy(enabled = false)
        access()
        assertTrue(interstitials.preloading.isEmpty())
    }

    // endregion
}
