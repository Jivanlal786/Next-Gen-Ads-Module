package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdRevenue
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState

/** Opens an ad and follows it until it is closed. [onEnd] ends the request. */
internal class AdPresenter<S : Any>(
    private val hosts: HostTracker<S>,
    private val guard: AdGuard,
    private val state: AdsState,
    private val scheduler: AdScheduler,
    private val tracker: AdsTracker,
    private val isClosing: (S) -> Boolean,
    private val onEnd: (FullScreenRequest<S>, AdResult) -> Unit,
) {
    /** An ad whose caller has already moved on, but which may still open or is open. */
    private var lateAd: FullScreenRequest<S>? = null

    val hasLateAd: Boolean get() = lateAd != null

    fun show(request: FullScreenRequest<S>, ad: LoadedAd<S>) {
        val block = guard.showBlock(request.call.format, request.call.spot)
        val screen = hosts.find(request.call.hostId)?.takeUnless(isClosing)
        if (block != null || screen == null) {
            return onEnd(request, AdResult.NotShown(block ?: NotShownReason.SCREEN_CLOSED))
        }

        request.phase = RequestPhase.SHOWING
        request.ad = null
        // A reward can't be handed over once the caller has moved on, so rewarded ads get more time to open.
        val timeoutMs = if (request.isRewarded) REWARDED_START_TIMEOUT_MS else SHOW_START_TIMEOUT_MS
        request.timer = scheduler.schedule(timeoutMs) {
            lateAd = request
            scheduler.schedule(LATE_AD_LIMIT_MS) { if (!request.wasShown) forget(request) }
            onEnd(request, AdResult.NotShown(NotShownReason.SHOW_FAILED))
        }
        ad.show(screen, Events(request, AdKey(request.call.format, ad.adUnitId)))
    }

    /** One of our screens is on top, so a late ad that did open must be closed by now. */
    fun onAnyScreenBack() {
        lateAd?.takeIf { it.wasShown }?.let { late ->
            scheduler.schedule(DISMISS_GRACE_MS) { if (hosts.resumed != null) forget(late) }
        }
    }

    /** The screen is back but the SDK never said "dismissed": don't leave the caller waiting. */
    fun onScreenBack(request: FullScreenRequest<S>) {
        if (request.wasShown) scheduler.schedule(DISMISS_GRACE_MS) { close(request) }
    }

    private fun forget(late: FullScreenRequest<S>) {
        if (lateAd === late) lateAd = null
    }

    private fun close(request: FullScreenRequest<S>) {
        if (request.phase == RequestPhase.DONE) return
        state.recordFullScreenClosed()
        onEnd(request, request.reward ?: AdResult.Closed)
    }

    private inner class Events(private val request: FullScreenRequest<S>, private val key: AdKey) : FullScreenAdEvents {
        private var isClosed = false

        private fun track(event: AdEvent) = tracker.track(key.info(request.call.spot.screen), event)

        override fun onShown() {
            if (request.wasShown) return
            request.wasShown = true
            request.timer?.cancel()
            if (request.phase == RequestPhase.DONE) lateAd = request
            if (!request.call.spot.isSplash) state.recordShown(key.format)
        }

        override fun onImpression() {
            onShown()
            track(AdEvent.Shown())
        }

        override fun onClicked() {
            state.returnSkip.skipNext()
            track(AdEvent.Clicked())
        }

        override fun onPaid(revenue: AdRevenue) = track(AdEvent.Paid(revenue))

        override fun onRewarded(type: String, amount: Int) {
            request.reward = AdResult.Rewarded(type, amount)
            track(AdEvent.Rewarded(type, amount))
        }

        override fun onFailedToShow(code: String) {
            track(AdEvent.ShowFailed(code))
            forget(request)
            onEnd(request, AdResult.NotShown(NotShownReason.SHOW_FAILED))
        }

        override fun onDismissed() {
            onShown()
            if (!isClosed) track(AdEvent.Closed())
            isClosed = true
            state.recordFullScreenClosed()
            forget(request)
            close(request)
        }
    }

    private companion object {
        const val SHOW_START_TIMEOUT_MS = 5_000L
        const val REWARDED_START_TIMEOUT_MS = 15_000L
        const val LATE_AD_LIMIT_MS = 30_000L
        const val DISMISS_GRACE_MS = 1_000L
    }
}
