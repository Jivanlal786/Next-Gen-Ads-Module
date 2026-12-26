package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdLimits
import com.pridefulapps.ads.policy.Readiness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FullScreenLifecycleTest : FullScreenEngineRig() {

    // region rotation and screens

    @Test
    fun `rotation while loading keeps the request and shows on the new screen`() {
        start(AdFormat.INTERSTITIAL)
        val rotated = rotate()
        val ad = interstitials.succeed()
        assertNull(ad.shownOn)
        resume(rotated)
        assertSame(rotated, ad.shownOn)
        assertEquals(1, interstitials.loads.size)
    }

    @Test
    fun `the new screen gets the loading dialog back`() {
        start(AdFormat.INTERSTITIAL)
        val rotated = rotate()
        resume(rotated)
        assertEquals("loading", dialogs.open)
        assertSame(rotated, dialogs.screen)
    }

    @Test
    fun `asking again after rotation or a double tap gives one ad and one callback`() {
        start(AdFormat.REWARDED)
        start(AdFormat.REWARDED)
        assertEquals(1, rewarded.loads.size)
        rewarded.succeed().events.onDismissed()
        assertEquals(listOf(AdResult.Closed), results)
    }

    @Test
    fun `another format or screen can't open a second ad on top`() {
        start(AdFormat.REWARDED)
        start(AdFormat.INTERSTITIAL)
        assertEquals(notShown(NotShownReason.ANOTHER_AD_ACTIVE), results)
        assertTrue(interstitials.loads.isEmpty())
    }

    @Test
    fun `an ad never pops up over a closed screen or in the background`() {
        start(AdFormat.INTERSTITIAL)
        hosts.onPaused(screen)
        val ad = interstitials.succeed()
        assertNull(ad.shownOn)
        time.advance(8_000)
        assertEquals(notShown(NotShownReason.TIMEOUT), results)

        resume(screen)
        assertNull(ad.shownOn)
        assertFalse(ad.destroyed)
    }

    @Test
    fun `closing the screen ends the request`() {
        start(AdFormat.INTERSTITIAL)
        hosts.onDestroyed(screen, finishing = true)
        engine.onHostClosed(hostId)
        assertEquals(notShown(NotShownReason.SCREEN_CLOSED), results)
        assertNull(dialogs.open)
    }

    @Test
    fun `carries on when the SDK never reports that the ad opened`() {
        start(AdFormat.INTERSTITIAL)
        interstitials.succeed()
        time.advance(5_000)
        assertEquals(notShown(NotShownReason.SHOW_FAILED), results)
    }

    @Test
    fun `carries on when the SDK never reports that the ad closed`() {
        start(AdFormat.INTERSTITIAL)
        interstitials.succeed().events.onShown()
        hosts.onPaused(screen)
        time.advance(30_000)
        assertTrue(results.isEmpty())
        resume(screen)
        time.advance(1_000)
        assertEquals(listOf(AdResult.Closed), results)
    }

    // endregion

    // region rewards and policy

    @Test
    fun `reward reaches the callback, closing early gives none`() {
        start(AdFormat.REWARDED)
        rewarded.succeed().events.run {
            onShown()
            onRewarded("coins", 50)
            onDismissed()
        }
        start(AdFormat.REWARDED)
        rewarded.succeed().events.run {
            onShown()
            onDismissed()
        }
        assertEquals(listOf(AdResult.Rewarded("coins", 50), AdResult.Closed), results)
    }

    @Test
    fun `rewarded interstitial shows an intro first and starts after the countdown`() {
        start(AdFormat.REWARDED_INTERSTITIAL)
        val ad = sources.getValue(AdFormat.REWARDED_INTERSTITIAL).succeed()
        assertEquals("intro 5", dialogs.open)
        time.advance(4_000)
        assertEquals("intro 1", dialogs.open)
        assertNull(ad.shownOn)
        time.advance(1_000)
        assertSame(screen, ad.shownOn)
        assertNull(dialogs.open)
    }

    @Test
    fun `skipping the intro shows nothing and keeps the ad`() {
        start(AdFormat.REWARDED_INTERSTITIAL)
        val source = sources.getValue(AdFormat.REWARDED_INTERSTITIAL)
        val ad = source.succeed()
        dialogs.skip()
        dialogs.skip()
        time.advance(10_000)
        assertNull(ad.shownOn)
        assertEquals(notShown(NotShownReason.USER_SKIPPED), results)
        start(AdFormat.REWARDED_INTERSTITIAL)
        assertEquals("intro 5", dialogs.open)
        assertEquals(1, source.loads.size)
    }

    @Test
    fun `the intro countdown waits while the user is away`() {
        start(AdFormat.REWARDED_INTERSTITIAL)
        val ad = sources.getValue(AdFormat.REWARDED_INTERSTITIAL).succeed()
        hosts.onPaused(screen)
        time.advance(60_000)
        assertNull(ad.shownOn)
        resume(screen)
        time.advance(5_000)
        assertSame(screen, ad.shownOn)
    }

    @Test
    fun `premium during loading ends the request and destroys the ad`() {
        start(AdFormat.INTERSTITIAL)
        state.setPremium(true)
        access()
        assertEquals(notShown(NotShownReason.PREMIUM), results)
        assertTrue(interstitials.succeed().destroyed)
    }

    @Test
    fun `splash waits for the SDK inside the timeout and has no dialog`() {
        readiness = Readiness.STARTING
        start(AdFormat.APP_OPEN)
        val source = sources.getValue(AdFormat.APP_OPEN)
        assertTrue(source.loads.isEmpty())
        assertNull(dialogs.open)
        readiness = Readiness.READY
        access()
        access()
        assertEquals(1, source.loads.size)
        assertSame(screen, source.succeed().shownOn)
    }

    @Test
    fun `splash moves on at once without consent`() {
        readiness = Readiness.STARTING
        start(AdFormat.APP_OPEN)
        readiness = Readiness.NO_CONSENT
        access()
        assertEquals(notShown(NotShownReason.NO_CONSENT), results)
    }

    @Test
    fun `session limit counts shown interstitials only and stops preloading`() {
        config = testConfig(limits = AdLimits(interstitialSessionLimit = 1))
        engine.preload(AdFormat.INTERSTITIAL)
        start(AdFormat.INTERSTITIAL)
        interstitials.fail(transient = false)
        start(AdFormat.INTERSTITIAL)
        interstitials.succeed().events.run {
            onShown()
            onDismissed()
        }
        start(AdFormat.INTERSTITIAL)
        assertEquals(AdResult.NotShown(NotShownReason.SESSION_LIMIT), results.last())
        assertTrue(interstitials.preloading.isEmpty())
    }

    // endregion
}
