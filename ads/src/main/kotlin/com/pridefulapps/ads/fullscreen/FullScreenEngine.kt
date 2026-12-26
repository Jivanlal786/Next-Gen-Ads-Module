package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.core.RetryPolicy
import com.pridefulapps.ads.policy.AdClock
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState

/**
 * Loads and shows all four full-screen formats, one at a time. Main thread only.
 * It never holds a screen, only its ID, so rotation can't break a request or load an ad twice.
 *
 * [RequestLoader] brings the ad, [RequestDialogs] fills the wait, [AdPresenter] shows it, [Preloads] and [AdMemory]
 * keep ads for later.
 */
internal class FullScreenEngine<S : Any>(
    sources: Map<AdFormat, FullScreenAdSource<S>>,
    private val config: () -> AdsConfig,
    private val guard: AdGuard,
    private val state: AdsState,
    private val hosts: HostTracker<S>,
    dialogs: AdDialogs<S>,
    private val scheduler: AdScheduler,
    retry: RetryPolicy,
    clock: AdClock,
    tracker: AdsTracker,
    private val isOnline: () -> Boolean,
    isClosing: (S) -> Boolean,
    warn: (String) -> Unit,
) {
    private var current: FullScreenRequest<S>? = null

    private val memory = AdMemory(sources, clock)
    private val preloads = Preloads(memory, guard, tracker, warn)
    private val dialogs = RequestDialogs(hosts, dialogs, scheduler) {
        finish(it, AdResult.NotShown(NotShownReason.USER_SKIPPED))
    }
    private val presenter = AdPresenter(hosts, guard, state, scheduler, tracker, isClosing, ::finish)
    private val loader = RequestLoader(
        memory, guard, tracker, scheduler, retry,
        object : LoadOutcome<S> {
            override fun waitingFor(key: AdKey) =
                current?.takeIf { it.key == key && it.phase == RequestPhase.LOADING && it.ad == null }

            override fun onReady(request: FullScreenRequest<S>, ad: LoadedAd<S>) = present(request, ad)

            override fun onFailed(request: FullScreenRequest<S>, reason: NotShownReason) =
                finish(request, AdResult.NotShown(reason))
        },
    )

    /** Only one full-screen ad can run at a time. */
    val isBusy: Boolean get() = current != null || presenter.hasLateAd

    fun preload(format: AdFormat, spot: AdSpot = AdSpot()) = preloads.add(format, spot)

    fun isReady(format: AdFormat, spot: AdSpot = AdSpot()): Boolean =
        memory.isReady(format, guard.idsToLoad(format, spot))

    fun start(call: FullScreenCall) {
        val running = current
        when {
            // One ad, one callback.
            running != null && running.call.repeats(call) -> running.call = call
            isBusy -> call.onDone(AdResult.NotShown(NotShownReason.ANOTHER_AD_ACTIVE))
            else -> begin(call)
        }
    }

    private fun begin(call: FullScreenCall) {
        if (call.format == AdFormat.INTERSTITIAL && !call.spot.isSplash) state.recordAction()

        val block = guard.showBlock(call.format, call.spot)
        // On a splash screen the SDK may still be starting. That wait counts towards the timeout.
        val waitForSdk = call.waitForLoad && block == NotShownReason.NOT_READY
        val blocked = block.takeUnless { waitForSdk }
        val canWait = call.waitForLoad && isOnline()
        // Someone who waits anyway gets the first ID if it loads. Without that chance, any ad that is ready will do.
        val ids = guard.idsToLoad(call.format, call.spot).let { if (canWait) it.take(1) else it }
        val ad = if (blocked == null) memory.takeFirst(call.format, ids) else null

        val reason = blocked ?: noAdReason(call, hasAd = ad != null, canWait)
        if (reason != null) {
            preloads.sync()
            return call.onDone(AdResult.NotShown(reason))
        }
        val request = FullScreenRequest<S>(call)
        current = request
        request.timer = scheduler.schedule(call.timeLimitMs ?: config().limits.loadTimeoutMs) { onTimeUp(request) }
        if (ad != null) return present(request, ad)
        dialogs.showLoading(request)
        if (!waitForSdk) loader.load(request)
    }

    private fun onTimeUp(request: FullScreenRequest<S>) {
        // Nobody waits in front of a splash screen that is in the background.
        if (request.call.spot.isSplash && !hosts.isResumed(request.call.hostId)) {
            request.isOverdue = true
        } else {
            finish(request, AdResult.NotShown(NotShownReason.TIMEOUT))
        }
    }

    /** Consent, SDK, config or premium changed. */
    fun onAccessChanged() {
        current?.takeIf { it.isBeforeAd }?.let { request ->
            val block = guard.showBlock(request.call.format, request.call.spot)
            when {
                block == NotShownReason.NOT_READY -> Unit
                block != null -> finish(request, AdResult.NotShown(block))
                request.ad == null && request.key == null -> loader.load(request)
            }
        }
        if (guard.commonBlock() != null) memory.clear()
        preloads.sync()
    }

    fun onHostResumed(hostId: String) {
        presenter.onAnyScreenBack()
        val request = current?.takeIf { it.call.hostId == hostId } ?: return
        when (request.phase) {
            RequestPhase.LOADING -> onBackWhileLoading(request)
            RequestPhase.INTRO -> dialogs.showIntro(request)
            RequestPhase.SHOWING -> presenter.onScreenBack(request)
            RequestPhase.DONE -> Unit
        }
    }

    private fun onBackWhileLoading(request: FullScreenRequest<S>) {
        val ad = request.ad
        when {
            ad != null && memory.isFresh(request.call.format, ad) -> present(request, ad)
            ad != null -> {
                // Google: an expired ad must not be shown.
                request.ad = null
                ad.destroy()
                finish(request, AdResult.NotShown(NotShownReason.TIMEOUT))
            }
            request.isOverdue -> finish(request, AdResult.NotShown(NotShownReason.TIMEOUT))
            else -> dialogs.showLoading(request)
        }
    }

    fun onHostClosed(hostId: String) {
        val request = current?.takeIf { it.call.hostId == hostId } ?: return
        if (request.isBeforeAd) finish(request, AdResult.NotShown(NotShownReason.SCREEN_CLOSED))
    }

    private fun present(request: FullScreenRequest<S>, ad: LoadedAd<S>) {
        request.ad = ad
        // Rotating or in the background: onHostResumed() continues, or the timeout ends it.
        if (!hosts.isResumed(request.call.hostId)) return
        request.timer?.cancel()
        dialogs.hide()
        if (request.call.format == AdFormat.REWARDED_INTERSTITIAL) {
            request.phase = RequestPhase.INTRO
            dialogs.runIntro(request) { presenter.show(request, it) }
        } else {
            presenter.show(request, ad)
        }
    }

    /** The only way out of a request, so the caller's callback runs once. */
    private fun finish(request: FullScreenRequest<S>, result: AdResult) {
        if (request.phase == RequestPhase.DONE) return
        if (request.isBeforeAd) dialogs.hide()
        request.phase = RequestPhase.DONE
        request.timer?.cancel()
        current = null
        request.ad?.let { memory.keep(request.call.format, it) }
        preloads.sync()
        request.call.onDone(result)
    }
}

/** Why a call ends right away when there is no ad and no way to wait for one, or null. */
private fun noAdReason(call: FullScreenCall, hasAd: Boolean, canWait: Boolean): NotShownReason? = when {
    hasAd || canWait -> null
    call.waitForLoad -> NotShownReason.OFFLINE
    else -> NotShownReason.NOT_LOADED
}
