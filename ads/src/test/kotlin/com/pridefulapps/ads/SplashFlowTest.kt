package com.pridefulapps.ads

import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.core.RetryPolicy
import com.pridefulapps.ads.fullscreen.FullScreenCall
import com.pridefulapps.ads.fullscreen.FullScreenEngine
import com.pridefulapps.ads.fullscreen.SplashCall
import com.pridefulapps.ads.fullscreen.SplashFlow
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.Readiness
import com.pridefulapps.ads.policy.SavedAdsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SplashFlowTest {

    private val time = FakeTime()
    private var config = testConfig()
    private var isOnline = true
    private var readiness = Readiness.STARTING
    private val state = AdsState(FakeStore(), time)
    private val hosts = HostTracker<FakeScreen>()
    private val dialogs = FakeDialogs()
    private val tracker = FakeTracker()
    private val sources = AdFormat.entries.associateWith { FakeSource(time) }
    private val appOpen = sources.getValue(AdFormat.APP_OPEN)
    private val interstitials = sources.getValue(AdFormat.INTERSTITIAL)
    private val guard = AdGuard({ config }, state, { readiness }, time)

    private val engine = FullScreenEngine(
        sources = sources,
        config = { config },
        guard = guard,
        state = state,
        hosts = hosts,
        dialogs = dialogs,
        scheduler = time,
        retry = RetryPolicy { 0 },
        clock = time,
        tracker = tracker,
        isOnline = { isOnline },
        isClosing = FakeScreen::isClosing,
        warn = {},
    )

    private var consentAsked = 0
    private var onConsent: () -> Unit = {}
    private var onConfig: () -> Unit = {}
    private val flow = SplashFlow(
        engine = engine,
        config = { config },
        guard = guard,
        hosts = hosts,
        scheduler = time,
        clock = time,
        tracker = tracker,
        isOnline = { isOnline },
        checkIds = {},
        askConsent = { _, onDone ->
            consentAsked++
            onConsent = onDone
        },
        whenConfigFetched = { onConfig = it },
    )

    private val splash = FakeScreen("splash")
    private val opened = mutableListOf<Pair<FakeScreen, AdResult>>()
    private lateinit var hostId: String

    @Before
    fun setUp() {
        state.restore(SavedAdsState(launches = 5))
        hosts.onCreated(splash, null)
        hostId = hosts.idOf(splash)
        come(splash)
    }

    private fun start(ids: () -> SplashAdIds = { SplashAdIds() }) =
        flow.start(hostId, SplashCall("splash", ids) { screen, result -> opened += screen to result })

    private fun consent(isGiven: Boolean = true) {
        readiness = if (isGiven) Readiness.READY else Readiness.NO_CONSENT
        engine.onAccessChanged()
        onConsent()
    }

    /** Consent and Remote Config are done, so the ad is next. */
    private fun startUntilAd(ids: () -> SplashAdIds = { SplashAdIds() }) {
        start(ids)
        consent()
        onConfig()
    }

    private fun come(screen: FakeScreen) {
        hosts.onResumed(screen)
        engine.onHostResumed(hostId)
        hosts.flush()
    }

    private fun leave(screen: FakeScreen = splash) = hosts.onPaused(screen)

    private fun wentOn(reason: NotShownReason) {
        assertEquals(listOf(splash to AdResult.NotShown(reason)), opened)
        assertEquals("ads_splash_skip", tracker.names.last())
    }

    private fun noLoads() = sources.values.all { it.loads.isEmpty() }

    // region the way to the ad

    @Test
    fun `consent first, then Remote Config, then the ad, then the next screen once`() {
        start()
        onConfig()
        assertTrue("no request before consent", noLoads())
        consent()
        val ad = appOpen.succeed()
        assertSame(splash, ad.shownOn)
        assertNull("the splash screen is the loader", dialogs.open)
        ad.events.run {
            onShown()
            onImpression()
            onClicked()
        }
        assertTrue(opened.isEmpty())
        ad.events.onDismissed()
        ad.events.onDismissed()
        time.advance(60_000)
        assertEquals(listOf(splash to AdResult.Closed), opened)
        assertEquals(listOf("ads_load", "ads_show", "ads_click", "ads_close"), tracker.names)
        assertEquals(setOf("splash"), tracker.ads.map { it.screen }.toSet())
    }

    @Test
    fun `waits for Remote Config, and reads the app's own ids only then`() {
        var remoteId = ""
        start { SplashAdIds(appOpen = remoteId, appOpenFallback = FALLBACK_AD_ID, interstitial = OTHER_AD_ID) }
        consent()
        assertTrue(noLoads())
        remoteId = PASSED_AD_ID
        onConfig()
        assertEquals(PASSED_AD_ID, appOpen.loads.last().adUnitId)
        appOpen.fail(transient = false)
        assertEquals(FALLBACK_AD_ID, appOpen.loads.last().adUnitId)
        assertSame(splash, appOpen.succeed().shownOn)
    }

    @Test
    fun `IS shows an interstitial, without waiting for clicks, time or the session limit`() {
        config = testConfig().copy(splashAdFormat = AdFormat.INTERSTITIAL)
        repeat(config.limits.interstitialSessionLimit) { state.recordShown(AdFormat.INTERSTITIAL) }
        startUntilAd { SplashAdIds(appOpen = "", interstitial = PASSED_AD_ID) }
        assertEquals(PASSED_AD_ID, interstitials.loads.last().adUnitId)
        assertNull(dialogs.open)
        val before = state.interstitialsThisSession
        interstitials.succeed().events.run {
            onShown()
            onDismissed()
        }
        assertEquals(listOf(splash to AdResult.Closed), opened)
        assertEquals("the ones inside the app keep their own count", before, state.interstitialsThisSession)
        assertEquals(0, state.actionsSinceInterstitial)
    }

    @Test
    fun `an ad inside the app keeps its distance to the splash ad`() {
        startUntilAd()
        appOpen.succeed().events.onDismissed()
        repeat(5) { state.recordAction() }
        assertEquals(NotShownReason.TOO_SOON, guard.showBlock(AdFormat.APP_OPEN))
        assertEquals(NotShownReason.TOO_SOON, guard.showBlock(AdFormat.INTERSTITIAL))
    }

    // endregion

    // region straight to the next screen

    @Test
    fun `an empty id goes on at once`() {
        startUntilAd { SplashAdIds(appOpen = "", appOpenFallback = FALLBACK_AD_ID) }
        wentOn(NotShownReason.EMPTY_ID)
        assertTrue(noLoads())
    }

    @Test
    fun `status off in the fetched config goes on at once`() {
        start()
        consent()
        config = testConfig(enabled = false)
        onConfig()
        wentOn(NotShownReason.ADS_OFF)
        assertTrue(noLoads())
    }

    @Test
    fun `no consent and premium don't wait for Remote Config`() {
        start()
        consent(isGiven = false)
        wentOn(NotShownReason.NO_CONSENT)
    }

    @Test
    fun `premium users see no ad`() {
        state.setPremium(true)
        start()
        onConsent()
        wentOn(NotShownReason.PREMIUM)
    }

    @Test
    fun `offline goes on at once, and consent is still asked`() {
        isOnline = false
        start()
        wentOn(NotShownReason.OFFLINE)
        assertEquals(1, consentAsked)
    }

    @Test
    fun `the very first start has no ad of either type, but it does ask for consent and wait for the config`() {
        listOf(AdFormat.APP_OPEN, AdFormat.INTERSTITIAL).forEach { format ->
            val first = SplashFlowTest().apply { setUp() }
            first.state.restore(SavedAdsState(launches = 1))
            first.config = testConfig().copy(splashAdFormat = format)
            first.start()
            first.consent()
            assertTrue(first.opened.isEmpty())
            first.onConfig()
            first.wentOn(NotShownReason.FIRST_LAUNCH)
            assertTrue(first.noLoads())
        }
    }

    @Test
    fun `no ad to show goes on once`() {
        startUntilAd()
        appOpen.fail(transient = false)
        wentOn(NotShownReason.LOAD_FAILED)
        time.advance(60_000)
        assertEquals(1, opened.size)
    }

    @Test
    fun `an ad that was loaded is not shown when consent is gone`() {
        startUntilAd()
        leave()
        val ad = appOpen.succeed()
        readiness = Readiness.NO_CONSENT
        come(splash)
        assertNull(ad.shownOn)
        wentOn(NotShownReason.NO_CONSENT)
    }

    // endregion

    // region 8 seconds

    @Test
    fun `8 seconds in all, for the config and the ad together`() {
        start()
        time.advance(3_000)
        consent()
        time.advance(3_000)
        onConfig()
        time.advance(1_999)
        assertTrue(opened.isEmpty())
        time.advance(1)
        wentOn(NotShownReason.TIMEOUT)
        assertNull("too late for this start", appOpen.succeed().shownOn)
    }

    @Test
    fun `a config that never comes doesn't hold the user`() {
        start()
        consent()
        time.advance(8_000)
        wentOn(NotShownReason.TIMEOUT)
        onConfig()
        assertTrue(noLoads())
    }

    @Test
    fun `a consent server that never answers doesn't hold the user`() {
        start()
        onConfig()
        time.advance(8_000)
        wentOn(NotShownReason.TIMEOUT)
        consent()
        assertTrue(noLoads())
    }

    @Test
    fun `reading the consent form costs no time`() {
        start()
        onConfig()
        time.advance(2_000)
        flow.onConsentForm()
        time.advance(120_000)
        assertTrue(opened.isEmpty())
        consent()
        time.advance(5_999)
        assertTrue(opened.isEmpty())
        time.advance(1)
        wentOn(NotShownReason.TIMEOUT)
    }

    @Test
    fun `an SDK that is still starting counts too`() {
        start()
        onConsent()
        onConfig()
        assertTrue(noLoads())
        time.advance(4_000)
        readiness = Readiness.READY
        engine.onAccessChanged()
        assertEquals(1, appOpen.loads.size)
        time.advance(4_000)
        wentOn(NotShownReason.TIMEOUT)
    }

    // endregion

    // region Home, Back and rotation

    @Test
    fun `an ad that came while the user was away shows on return, also after the 8 seconds`() {
        startUntilAd()
        leave()
        time.advance(3_000)
        val ad = appOpen.succeed()
        time.advance(60_000)
        assertNull(ad.shownOn)
        assertTrue(opened.isEmpty())
        come(splash)
        assertSame(splash, ad.shownOn)
        ad.events.onDismissed()
        assertEquals(listOf(splash to AdResult.Closed), opened)
    }

    @Test
    fun `an ad that comes after the 8 seconds still waits for the user who is away`() {
        startUntilAd()
        leave()
        time.advance(20_000)
        val ad = appOpen.succeed()
        come(splash)
        assertSame(splash, ad.shownOn)
    }

    @Test
    fun `back in time carries on with the same request`() {
        startUntilAd()
        leave()
        time.advance(2_000)
        come(splash)
        assertTrue(opened.isEmpty())
        assertSame(splash, appOpen.succeed().shownOn)
        assertEquals(1, appOpen.loads.size)
    }

    @Test
    fun `no ad and the time is over opens the next screen, but only on return`() {
        startUntilAd()
        leave()
        time.advance(60_000)
        assertTrue("nothing opens from the background", opened.isEmpty())
        come(splash)
        wentOn(NotShownReason.TIMEOUT)
    }

    @Test
    fun `the work goes on in the background from any step`() {
        start()
        leave()
        consent()
        onConfig()
        val ad = appOpen.succeed()
        assertNull(ad.shownOn)
        come(splash)
        assertSame(splash, ad.shownOn)
    }

    @Test
    fun `a skipped ad in the background waits for the user before it opens the next screen`() {
        start()
        leave()
        consent()
        config = testConfig(enabled = false)
        onConfig()
        assertTrue(opened.isEmpty())
        come(splash)
        wentOn(NotShownReason.ADS_OFF)
    }

    @Test
    fun `an ad that expired meanwhile is thrown away`() {
        startUntilAd()
        leave()
        val old = appOpen.succeed()
        time.advance(4 * 60 * 60_000L)
        come(splash)
        assertNull(old.shownOn)
        assertTrue(old.destroyed)
        wentOn(NotShownReason.TIMEOUT)
    }

    private fun rotate(): FakeScreen {
        hosts.onPaused(splash)
        hosts.onDestroyed(splash, finishing = false)
        return FakeScreen("rotated").also { hosts.onCreated(it, hostId) }
    }

    @Test
    fun `rotation asks for nothing twice and goes on from the new screen`() {
        startUntilAd()
        val rotated = rotate()
        start()
        come(rotated)
        val ad = appOpen.succeed()
        assertSame(rotated, ad.shownOn)
        ad.events.onDismissed()
        assertEquals(1, appOpen.loads.size)
        assertEquals(1, consentAsked)
        assertEquals(listOf(rotated to AdResult.Closed), opened)
    }

    @Test
    fun `a screen that is recreated after its next step doesn't get a second one`() {
        startUntilAd()
        appOpen.fail(transient = false)
        val rotated = rotate()
        start()
        come(rotated)
        time.advance(60_000)
        assertEquals(1, opened.size)
    }

    @Test
    fun `closing the splash screen ends everything, and a new one starts afresh`() {
        startUntilAd()
        hosts.onDestroyed(splash, finishing = true)
        engine.onHostClosed(hostId)
        flow.onHostClosed(hostId)
        assertTrue(opened.isEmpty())
        assertFalse(engine.isBusy)
        assertFalse(flow.isSplash(hostId))

        val again = FakeScreen("again")
        hosts.onCreated(again, null)
        hostId = hosts.idOf(again)
        come(again)
        startUntilAd()
        assertEquals(2, consentAsked)
        assertSame(again, appOpen.loads.last().let { appOpen.succeed() }.shownOn)
    }

    @Test
    fun `an app open ad on return never lands on a splash screen`() {
        assertFalse(flow.isSplash(hostId))
        startUntilAd()
        assertTrue(flow.isSplash(hostId))
        appOpen.fail(transient = false)
        assertTrue(flow.isSplash(hostId))
    }

    @Test
    fun `another full-screen ad can't open on top`() {
        startUntilAd()
        val other = mutableListOf<AdResult>()
        engine.start(FullScreenCall(AdFormat.REWARDED, hostId, waitForLoad = true) { other += it })
        assertEquals(listOf(AdResult.NotShown(NotShownReason.ANOTHER_AD_ACTIVE)), other)
    }

    // endregion
}
