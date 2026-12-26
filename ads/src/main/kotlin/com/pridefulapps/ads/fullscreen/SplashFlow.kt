package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.SplashAdIds
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.Cancellable
import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.policy.AdClock
import com.pridefulapps.ads.policy.AdGuard

/** [onDone] gets the current instance of the splash screen, once. */
internal class SplashCall<S : Any>(
    val screen: String,
    val ids: () -> SplashAdIds,
    val onDone: (S, AdResult) -> Unit,
)

/**
 * The way through the splash screen: consent, Remote Config, SDK, one ad, next screen. Main thread only.
 * It holds the ID of the screen and not the screen itself, so rotation or a trip to the home screen changes nothing.
 */
internal class SplashFlow<S : Any>(
    private val engine: FullScreenEngine<S>,
    private val config: () -> AdsConfig,
    private val guard: AdGuard,
    private val hosts: HostTracker<S>,
    private val scheduler: AdScheduler,
    private val clock: AdClock,
    private val tracker: AdsTracker,
    private val isOnline: () -> Boolean,
    private val checkIds: (AdSpot) -> Unit,
    private val askConsent: (hostId: String, onDone: () -> Unit) -> Unit,
    private val whenConfigFetched: (onDone: () -> Unit) -> Unit,
) {
    private inner class Run(val hostId: String, var call: SplashCall<S>) {
        var isConsentDone = false
        var isConfigDone = false

        /** The engine has its own timer from here on. */
        var isAdStep = false
        var isOver = false
        var leftMs = TIME_LIMIT_MS
        var startedAtMs = 0L
        var timer: Cancellable? = null
        var spot = AdSpot(call.screen, isSplash = true)
    }

    private val runs = mutableMapOf<String, Run>()

    /** Screens that got their next step. A second one would open the app twice. */
    private val finished = mutableSetOf<String>()

    fun isSplash(hostId: String): Boolean = hostId in runs || hostId in finished

    fun isFinished(hostId: String): Boolean = hostId in finished

    fun start(hostId: String, call: SplashCall<S>) {
        if (isFinished(hostId)) return
        // The same screen after rotation: carry on, but with the callbacks of the new instance.
        runs[hostId]?.let {
            it.call = call
            return
        }
        val run = Run(hostId, call)
        runs[hostId] = run
        startClock(run)
        askConsent(hostId) {
            run.isConsentDone = true
            startClock(run)
            proceed(run)
        }
        whenConfigFetched {
            run.isConfigDone = true
            proceed(run)
        }
        if (!isOnline()) finish(run, AdResult.NotShown(NotShownReason.OFFLINE))
    }

    /** The user reads the consent form now. That takes as long as it takes. */
    fun onConsentForm() = runs.values.forEach(::stopClock)

    fun onHostClosed(hostId: String) {
        runs[hostId]?.let { finish(it, AdResult.NotShown(NotShownReason.SCREEN_CLOSED)) }
        runs -= hostId
        finished -= hostId
    }

    private fun proceed(run: Run) {
        if (run.isOver || run.isAdStep || !run.isConsentDone) return
        val block = guard.commonBlock()
        when {
            // Nothing in Remote Config can change these two, so there is nothing to wait for.
            block == NotShownReason.PREMIUM || block == NotShownReason.NO_CONSENT ->
                finish(run, AdResult.NotShown(block))
            run.isConfigDone -> showAd(run)
        }
    }

    private fun showAd(run: Run) {
        val format = config().splashAdFormat
        // Read only now, because the app may take its IDs from Remote Config too.
        run.spot = run.call.ids().spotFor(format, run.call.screen)
        checkIds(run.spot)
        stopClock(run)
        run.isAdStep = true
        engine.start(
            FullScreenCall(format, run.hostId, waitForLoad = true, run.spot, timeLimitMs = run.leftMs) {
                finish(run, it)
            },
        )
    }

    private fun startClock(run: Run) {
        if (run.isOver || run.isAdStep || run.timer != null) return
        run.startedAtMs = clock.elapsedMs()
        run.timer = scheduler.schedule(run.leftMs) { finish(run, AdResult.NotShown(NotShownReason.TIMEOUT)) }
    }

    private fun stopClock(run: Run) {
        val timer = run.timer ?: return
        timer.cancel()
        run.timer = null
        run.leftMs = (run.leftMs - (clock.elapsedMs() - run.startedAtMs)).coerceAtLeast(0)
    }

    private fun finish(run: Run, result: AdResult) {
        if (run.isOver) return
        run.isOver = true
        stopClock(run)
        if (result is AdResult.NotShown) trackSkip(run, result.reason)
        // Waits until the splash screen is in front, so nothing opens while the user is somewhere else.
        hosts.deliver(run.hostId) { screen ->
            runs -= run.hostId
            finished += run.hostId
            run.call.onDone(screen, result)
        }
    }

    private fun trackSkip(run: Run, reason: NotShownReason) {
        val format = config().splashAdFormat
        val adUnitId = config().idsToTry(format, run.spot)?.firstOrNull().orEmpty()
        tracker.track(AdInfo(format, adUnitId, AdInfo.FULL_SCREEN, run.call.screen), AdEvent.SplashSkipped(reason))
    }

    internal companion object {
        /** For Remote Config, the SDK and the ad together. */
        const val TIME_LIMIT_MS = 8_000L
    }
}
