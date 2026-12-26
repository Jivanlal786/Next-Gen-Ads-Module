package com.pridefulapps.ads

import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.analytics.AdRevenue
import com.pridefulapps.ads.config.AdLimits
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.core.RetryPolicy
import com.pridefulapps.ads.fullscreen.FullScreenCall
import com.pridefulapps.ads.fullscreen.FullScreenEngine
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

class FullScreenEngineTest {

    private val time = FakeTime()
    private var config = testConfig()
    private var isOnline = true
    private val warnings = mutableListOf<String>()
    private var readiness = Readiness.READY
    private val state = AdsState(FakeStore(), time)
    private val hosts = HostTracker<FakeScreen>()
    private val dialogs = FakeDialogs()
    private val tracker = FakeTracker()
    private val sources = AdFormat.entries.associateWith { FakeSource(time) }
    private val interstitials = sources.getValue(AdFormat.INTERSTITIAL)
    private val rewarded = sources.getValue(AdFormat.REWARDED)

    private val engine = FullScreenEngine(
        sources = sources,
        config = { config },
        guard = AdGuard({ config }, state, { readiness }, time),
        state = state,
        hosts = hosts,
        dialogs = dialogs,
        scheduler = time,
        retry = RetryPolicy { 0 },
        clock = time,
        tracker = tracker,
        isOnline = { isOnline },
        isClosing = FakeScreen::isClosing,
        warn = { warnings += it },
    )

    private val screen = FakeScreen("first")
    private val results = mutableListOf<AdResult>()
    private lateinit var hostId: String

    @Before
    fun setUp() {
        state.restore(SavedAdsState(launches = 5))
        time.advance(AdGuard.LAUNCH_GRACE_MS)
        hosts.onCreated(screen, null)
        hosts.onResumed(screen)
        hostId = hosts.idOf(screen)
        // Enough for the first interstitial of a test.
        repeat(AdGuard.MIN_ACTIONS) { state.recordAction() }
    }

    private fun access() {
        engine.onAccessChanged()
    }

    private fun start(
        format: AdFormat,
        wait: Boolean = true,
        id: String = hostId,
        screen: String? = null,
        adId: String? = null,
        fallback: String? = null,
    ) = engine.start(FullScreenCall(format, id, wait, AdSpot(screen, adId, fallback), "50 coins") { results += it })

    private fun resume(target: FakeScreen) {
        hosts.onResumed(target)
        engine.onHostResumed(hosts.idOf(target))
    }

    private fun rotate(): FakeScreen {
        hosts.onPaused(screen)
        hosts.onDestroyed(screen, finishing = false)
        dialogs.hide()
        return FakeScreen("rotated").also { hosts.onCreated(it, hostId) }
    }

    private fun notShown(reason: NotShownReason) = listOf(AdResult.NotShown(reason))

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
        assertTrue(state.consumeAppOpenSkip())
    }

    // endregion

    // region an ID per screen

    private fun useScreenIds(vararg ids: Pair<String, String>) {
        config = config.copy(
            screenIds = ids.associate { (screen, id) -> screen to mapOf(AdFormat.INTERSTITIAL to id, AdFormat.REWARDED to id) },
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
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID, FALLBACK_AD_ID, FALLBACK_AD_ID), tracker.ads.map { it.adUnitId })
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
