package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.core.RetryPolicy
import com.pridefulapps.ads.fullscreen.FullScreenCall
import com.pridefulapps.ads.fullscreen.FullScreenEngine
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.Readiness
import com.pridefulapps.ads.policy.SavedAdsState
import org.junit.Before

/** An engine with fake ads, a fake clock and one screen. */
abstract class FullScreenEngineRig {

    internal val time = FakeTime()
    internal var config = testConfig()
    internal var isOnline = true
    internal val warnings = mutableListOf<String>()
    internal var readiness = Readiness.READY
    internal val state = AdsState(FakeStore(), time)
    internal val hosts = HostTracker<FakeScreen>()
    internal val dialogs = FakeDialogs()
    internal val tracker = FakeTracker()
    internal val sources = AdFormat.entries.associateWith { FakeSource(time) }
    internal val interstitials = sources.getValue(AdFormat.INTERSTITIAL)
    internal val rewarded = sources.getValue(AdFormat.REWARDED)

    internal val engine = FullScreenEngine(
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

    internal val screen = FakeScreen("first")
    internal val results = mutableListOf<AdResult>()
    internal lateinit var hostId: String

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

    internal fun access() {
        engine.onAccessChanged()
    }

    internal fun start(
        format: AdFormat,
        wait: Boolean = true,
        id: String = hostId,
        screen: String? = null,
        adId: String? = null,
        fallback: String? = null,
    ) = engine.start(FullScreenCall(format, id, wait, AdSpot(screen, adId, fallback), "50 coins") { results += it })

    internal fun resume(target: FakeScreen) {
        hosts.onResumed(target)
        engine.onHostResumed(hosts.idOf(target))
    }

    internal fun rotate(): FakeScreen {
        hosts.onPaused(screen)
        hosts.onDestroyed(screen, finishing = false)
        dialogs.hide()
        return FakeScreen("rotated").also { hosts.onCreated(it, hostId) }
    }

    internal fun notShown(reason: NotShownReason) = listOf(AdResult.NotShown(reason))
}
