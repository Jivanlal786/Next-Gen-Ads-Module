package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.core.AdLoadError
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.RetryPolicy
import com.pridefulapps.ads.policy.AdGuard

/** What becomes of a load. */
internal interface LoadOutcome<S : Any> {
    /** The request that still waits for this ad, or null when its caller has moved on. */
    fun waitingFor(key: AdKey): FullScreenRequest<S>?
    fun onReady(request: FullScreenRequest<S>, ad: LoadedAd<S>)
    fun onFailed(request: FullScreenRequest<S>, reason: NotShownReason)
}

/** Loads the ad for a waiting user: the first ID, then the fallback. */
internal class RequestLoader<S : Any>(
    private val memory: AdMemory<S>,
    private val guard: AdGuard,
    private val tracker: AdsTracker,
    private val scheduler: AdScheduler,
    private val retry: RetryPolicy,
    private val outcome: LoadOutcome<S>,
) {
    private val loading = mutableSetOf<AdKey>()

    fun load(request: FullScreenRequest<S>) {
        request.idsLeft = guard.idsToLoad(request.call.format, request.call.spot)
        // With a fallback ID each one gets a single try, because the user is waiting.
        request.canRetry = request.idsLeft.size == 1
        loadNext(request)
    }

    private fun loadNext(request: FullScreenRequest<S>) {
        val adUnitId = request.idsLeft.firstOrNull() ?: return outcome.onFailed(request, NotShownReason.LOAD_FAILED)
        request.idsLeft = request.idsLeft.drop(1)
        val key = AdKey(request.call.format, adUnitId)
        request.key = key
        val ready = memory.take(key)
        if (ready != null) {
            outcome.onReady(request, ready)
        } else if (loading.add(key)) {
            // Otherwise a load from an earlier call is still on its way. Joined instead of asking twice.
            ask(key, request.call.spot.screen, attempt = 0)
        }
    }

    private fun ask(key: AdKey, screen: String?, attempt: Int) {
        memory.source(key.format).load(
            key.adUnitId,
            onLoaded = { ad ->
                loading -= key
                tracker.track(key.info(screen), AdEvent.Loaded())
                onLoaded(key, ad)
            },
            onFailed = { error -> onLoadFailed(key, screen, attempt, error) },
        )
    }

    private fun onLoaded(key: AdKey, ad: LoadedAd<S>) {
        val request = outcome.waitingFor(key)
        when {
            guard.commonBlock() != null -> ad.destroy()
            request != null -> outcome.onReady(request, ad)
            // Too late for the caller. Keep it for the next call instead of showing it out of nowhere.
            else -> memory.keep(key.format, ad)
        }
    }

    private fun onLoadFailed(key: AdKey, screen: String?, attempt: Int, error: AdLoadError) {
        tracker.track(key.info(screen), AdEvent.LoadFailed(error.code))
        val request = outcome.waitingFor(key)
        // Without a connection another try would only keep the user in front of the loading dialog.
        val delayMs = if (error.isNetwork || request?.canRetry != true) null else retry.delayFor(attempt, error)
        if (request == null || delayMs == null) {
            loading -= key
            if (request != null) onIdFailed(request, error)
            return
        }
        scheduler.schedule(delayMs) {
            if (outcome.waitingFor(key) != null) ask(key, screen, attempt + 1) else loading -= key
        }
    }

    private fun onIdFailed(request: FullScreenRequest<S>, error: AdLoadError) {
        if (!error.isNetwork) return loadNext(request)
        val ready = memory.takeFirst(request.call.format, request.idsLeft)
        if (ready != null) outcome.onReady(request, ready) else outcome.onFailed(request, NotShownReason.OFFLINE)
    }
}
