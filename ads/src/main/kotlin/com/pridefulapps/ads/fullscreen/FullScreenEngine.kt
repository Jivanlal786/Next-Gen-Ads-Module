package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.analytics.AdRevenue
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.core.AdLoadError
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.Cancellable
import com.pridefulapps.ads.core.HostTracker
import com.pridefulapps.ads.core.RetryPolicy
import com.pridefulapps.ads.policy.AdClock
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState

/**
 * What the caller asked for. [rewardText] is only used by the rewarded interstitial intro. [timeLimitMs] replaces the limit
 * from the config.
 */
internal class FullScreenCall(
    val format: AdFormat,
    val hostId: String,
    val waitForLoad: Boolean,
    val spot: AdSpot = AdSpot(),
    val rewardText: String = "",
    val timeLimitMs: Long? = null,
    val onDone: (AdResult) -> Unit,
)

/**
 * Loads and shows all four full-screen formats, one at a time. Main thread only.
 * It never holds a screen, only its ID, so rotation can't break a request or load an ad twice.
 */
internal class FullScreenEngine<S : Any>(
    private val sources: Map<AdFormat, FullScreenAdSource<S>>,
    private val config: () -> AdsConfig,
    private val guard: AdGuard,
    private val state: AdsState,
    private val hosts: HostTracker<S>,
    private val dialogs: AdDialogs<S>,
    private val scheduler: AdScheduler,
    private val retry: RetryPolicy,
    private val clock: AdClock,
    private val tracker: AdsTracker,
    private val isOnline: () -> Boolean,
    private val isClosing: (S) -> Boolean,
    private val warn: (String) -> Unit,
) {
    private enum class Phase { LOADING, INTRO, SHOWING, DONE }

    /** Screens can have IDs of their own, so ads are kept by ID and not just by format. */
    private data class AdKey(val format: AdFormat, val adUnitId: String)

    private data class Placement(val format: AdFormat, val spot: AdSpot)

    private inner class Request(var call: FullScreenCall) {
        var phase = Phase.LOADING
        var ad: LoadedAd<S>? = null

        /** Set when loading begins, so a config update in the middle can't separate the request from its ad. */
        var key: AdKey? = null
        var idsLeft = emptyList<String>()
        var canRetry = true

        /** The time was up while the user was away, so it ends when the user is back, with the ad if one came. */
        var isOverdue = false
        var timer: Cancellable? = null
        var secondsLeft = INTRO_SECONDS
        var wasShown = false
        var reward: AdResult.Rewarded? = null
    }

    private var current: Request? = null

    /** An ad whose caller has already moved on, but which may still open or is open. */
    private var lateAd: Request? = null
    private val cache = mutableMapOf<AdKey, LoadedAd<S>>()
    private val loading = mutableSetOf<AdKey>()
    private val wantedPreloads = linkedSetOf<Placement>()
    private val runningPreloads = mutableSetOf<AdKey>()

    /** Preloads whose last try failed, so the fallback ID has to step in. */
    private val failedPreloads = mutableSetOf<AdKey>()

    /** Only one full-screen ad can run at a time. */
    val isBusy: Boolean get() = current != null || lateAd != null

    fun preload(format: AdFormat, spot: AdSpot = AdSpot()) {
        wantedPreloads += Placement(format, spot)
        syncPreloads()
        if (preloadTargets().size > MAX_PRELOADS) {
            warn("Google keeps $MAX_PRELOADS preloaded ads at most, so the last ones wait. Use loadAndShow() for them")
        }
    }

    fun isReady(format: AdFormat, spot: AdSpot = AdSpot()): Boolean =
        guard.idsToLoad(format, spot).any { cachedAd(AdKey(format, it)) != null || source(format).isPreloaded(it) }

    fun start(call: FullScreenCall) {
        current?.let { request ->
            // A double tap, or the same screen asking again after rotation: one ad, one callback.
            if (request.call.hostId == call.hostId && request.call.format == call.format) {
                request.call = call
            } else {
                call.onDone(AdResult.NotShown(NotShownReason.ANOTHER_AD_ACTIVE))
            }
            return
        }
        if (lateAd != null) return call.onDone(AdResult.NotShown(NotShownReason.ANOTHER_AD_ACTIVE))
        if (call.format == AdFormat.INTERSTITIAL && !call.spot.isSplash) state.recordAction()

        val block = guard.showBlock(call.format, call.spot)
        // On a splash screen the SDK may still be starting. That wait counts towards the timeout.
        val waitForSdk = call.waitForLoad && block == NotShownReason.NOT_READY
        if (block != null && !waitForSdk) return call.onDone(AdResult.NotShown(block))

        val isOnline = isOnline()
        // Someone who waits anyway gets the first ID if it loads. Without that chance, any ad that is ready will do.
        val ids = guard.idsToLoad(call.format, call.spot).let { if (call.waitForLoad && isOnline) it.take(1) else it }
        val ad = takeReady(call.format, ids)
        if (ad == null && !call.waitForLoad) {
            syncPreloads()
            return call.onDone(AdResult.NotShown(NotShownReason.NOT_LOADED))
        }
        if (ad == null && !isOnline) return call.onDone(AdResult.NotShown(NotShownReason.OFFLINE))
        val request = Request(call)
        current = request
        request.timer = scheduler.schedule(call.timeLimitMs ?: (config().limits.loadTimeoutSeconds * 1_000L)) {
            onTimeUp(request)
        }
        if (ad != null) {
            present(request, ad)
        } else {
            showLoadingDialog(request)
            if (!waitForSdk) load(request)
        }
    }

    private fun onTimeUp(request: Request) {
        // Nobody waits in front of a splash screen that is in the background.
        if (request.call.spot.isSplash && !hosts.isResumed(request.call.hostId)) {
            request.isOverdue = true
        } else {
            finish(request, NotShownReason.TIMEOUT)
        }
    }

    /** Consent, SDK, config or premium changed. */
    fun onAccessChanged() {
        val request = current
        if (request != null && (request.phase == Phase.LOADING || request.phase == Phase.INTRO)) {
            val block = guard.showBlock(request.call.format, request.call.spot)
            when {
                block == NotShownReason.NOT_READY -> Unit
                block != null -> finish(request, block)
                request.ad == null && request.key == null -> load(request)
            }
        }
        if (guard.commonBlock() != null) dropCache()
        syncPreloads()
    }

    fun onHostResumed(hostId: String) {
        // One of our screens is on top, so a late ad that did open must be closed by now.
        lateAd?.takeIf { it.wasShown }?.let { late ->
            scheduler.schedule(DISMISS_GRACE_MS) { if (hosts.resumed != null) forget(late) }
        }
        val request = current?.takeIf { it.call.hostId == hostId } ?: return
        when (request.phase) {
            Phase.LOADING -> onBackWhileLoading(request)
            Phase.INTRO -> showIntroDialog(request)
            // The screen is back but the SDK never said "dismissed": don't leave the caller waiting.
            Phase.SHOWING -> if (request.wasShown) {
                scheduler.schedule(DISMISS_GRACE_MS) { closeShown(request) }
            }
            Phase.DONE -> Unit
        }
    }

    private fun onBackWhileLoading(request: Request) {
        val ad = request.ad
        when {
            ad != null && isFresh(request.call.format, ad) -> present(request, ad)
            ad != null -> {
                // Google: an expired ad must not be shown.
                request.ad = null
                ad.destroy()
                finish(request, NotShownReason.TIMEOUT)
            }
            request.isOverdue -> finish(request, NotShownReason.TIMEOUT)
            else -> showLoadingDialog(request)
        }
    }

    fun onHostClosed(hostId: String) {
        val request = current?.takeIf { it.call.hostId == hostId } ?: return
        if (request.phase != Phase.SHOWING) finish(request, NotShownReason.SCREEN_CLOSED)
    }

    // region Loading

    private fun load(request: Request) {
        request.idsLeft = guard.idsToLoad(request.call.format, request.call.spot)
        // With a fallback ID each one gets a single try, because the user is waiting.
        request.canRetry = request.idsLeft.size == 1
        loadNext(request)
    }

    private fun loadNext(request: Request) {
        val adUnitId = request.idsLeft.firstOrNull() ?: return finish(request, NotShownReason.LOAD_FAILED)
        request.idsLeft = request.idsLeft.drop(1)
        val key = AdKey(request.call.format, adUnitId)
        request.key = key
        takeAd(key)?.let { return present(request, it) }
        // A load from an earlier call may still be on its way. Join it instead of asking twice.
        if (loading.add(key)) requestAd(key, request.call.spot.screen, attempt = 0)
    }

    private fun requestAd(key: AdKey, screen: String?, attempt: Int) {
        source(key.format).load(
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
        val request = waitingRequest(key)
        when {
            guard.commonBlock() != null -> ad.destroy()
            request != null -> present(request, ad)
            // Too late for the caller. Keep it for the next call instead of showing it out of nowhere.
            else -> store(key.format, ad)
        }
    }

    private fun onLoadFailed(key: AdKey, screen: String?, attempt: Int, error: AdLoadError) {
        tracker.track(key.info(screen), AdEvent.LoadFailed(error.code))
        val request = waitingRequest(key)
        // Without a connection another try would only keep the user in front of the loading dialog.
        val delayMs = if (error.isNetwork || request?.canRetry != true) null else retry.delayFor(attempt, error)
        if (request == null || delayMs == null) {
            loading -= key
            if (request != null) onIdFailed(request, error)
            return
        }
        scheduler.schedule(delayMs) {
            if (waitingRequest(key) != null) requestAd(key, screen, attempt + 1) else loading -= key
        }
    }

    private fun onIdFailed(request: Request, error: AdLoadError) {
        if (!error.isNetwork) return loadNext(request)
        val ready = takeReady(request.call.format, request.idsLeft)
        if (ready != null) present(request, ready) else finish(request, NotShownReason.OFFLINE)
    }

    private fun waitingRequest(key: AdKey): Request? =
        current?.takeIf { it.key == key && it.phase == Phase.LOADING && it.ad == null }

    // endregion

    // region Showing

    private fun present(request: Request, ad: LoadedAd<S>) {
        request.ad = ad
        // Rotating or in the background: onHostResumed() continues, or the timeout ends it.
        if (!hosts.isResumed(request.call.hostId)) return
        request.timer?.cancel()
        dialogs.hide()
        if (request.call.format == AdFormat.REWARDED_INTERSTITIAL) {
            request.phase = Phase.INTRO
            showIntroDialog(request)
            scheduleIntroTick(request)
        } else {
            show(request, ad)
        }
    }

    private fun scheduleIntroTick(request: Request) {
        request.timer = scheduler.schedule(1_000L) {
            // Time off screen doesn't count: AdMob wants the user to have time to skip.
            if (hosts.isResumed(request.call.hostId)) request.secondsLeft--
            val ad = request.ad
            when {
                request.phase != Phase.INTRO || ad == null -> Unit
                request.secondsLeft <= 0 -> {
                    dialogs.hide()
                    show(request, ad)
                }
                else -> {
                    showIntroDialog(request)
                    scheduleIntroTick(request)
                }
            }
        }
    }

    private fun show(request: Request, ad: LoadedAd<S>) {
        val block = guard.showBlock(request.call.format, request.call.spot)
        val screen = hosts.find(request.call.hostId)?.takeUnless(isClosing)
        if (block != null || screen == null) return finish(request, block ?: NotShownReason.SCREEN_CLOSED)

        request.phase = Phase.SHOWING
        request.ad = null
        // A reward can't be handed over once the caller has moved on, so rewarded ads get more time to open.
        val isRewarded = request.call.format in REWARDED_FORMATS
        request.timer = scheduler.schedule(if (isRewarded) REWARDED_START_TIMEOUT_MS else SHOW_START_TIMEOUT_MS) {
            lateAd = request
            scheduler.schedule(LATE_AD_LIMIT_MS) { if (!request.wasShown) forget(request) }
            finish(request, NotShownReason.SHOW_FAILED)
        }
        ad.show(screen, eventsFor(request, ad.adUnitId))
    }

    private fun eventsFor(request: Request, adUnitId: String) = object : FullScreenAdEvents {
        private val format = request.call.format
        private var isClosed = false
        private val info get() = AdKey(format, adUnitId).info(request.call.spot.screen)

        override fun onShown() {
            if (request.wasShown) return
            request.wasShown = true
            request.timer?.cancel()
            if (request.phase == Phase.DONE) lateAd = request
            if (!request.call.spot.isSplash) state.recordShown(format)
        }

        override fun onImpression() {
            onShown()
            tracker.track(info, AdEvent.Shown())
        }

        override fun onClicked() {
            state.skipNextAppOpen()
            tracker.track(info, AdEvent.Clicked())
        }

        override fun onPaid(revenue: AdRevenue) = tracker.track(info, AdEvent.Paid(revenue))

        override fun onRewarded(type: String, amount: Int) {
            request.reward = AdResult.Rewarded(type, amount)
            tracker.track(info, AdEvent.Rewarded(type, amount))
        }

        override fun onFailedToShow(code: String) {
            tracker.track(info, AdEvent.ShowFailed(code))
            forget(request)
            finish(request, NotShownReason.SHOW_FAILED)
        }

        override fun onDismissed() {
            onShown()
            if (!isClosed) tracker.track(info, AdEvent.Closed())
            isClosed = true
            state.recordFullScreenClosed()
            forget(request)
            closeShown(request)
        }
    }

    private fun forget(late: Request) {
        if (lateAd === late) lateAd = null
    }

    private fun closeShown(request: Request) {
        if (request.phase == Phase.DONE) return
        state.recordFullScreenClosed()
        finish(request, request.reward ?: AdResult.Closed)
    }

    private fun finish(request: Request, reason: NotShownReason) = finish(request, AdResult.NotShown(reason))

    /** The only way out of a request, so the caller's callback runs once. */
    private fun finish(request: Request, result: AdResult) {
        if (request.phase == Phase.DONE) return
        val hadDialog = request.phase != Phase.SHOWING
        request.phase = Phase.DONE
        request.timer?.cancel()
        current = null
        if (hadDialog) dialogs.hide()
        request.ad?.let { store(request.call.format, it) }
        syncPreloads()
        request.call.onDone(result)
    }

    private fun showLoadingDialog(request: Request) {
        // The splash screen behind the ad already is the loading screen.
        if (request.call.format == AdFormat.APP_OPEN || request.call.spot.isSplash) return
        // Nobody should have to wait for an ad they asked for themselves.
        val onCancel = { finish(request, NotShownReason.USER_SKIPPED) }.takeIf { request.call.format in REWARDED_FORMATS }
        resumedScreen(request)?.let { dialogs.showLoading(it, onCancel) }
    }

    private fun showIntroDialog(request: Request) {
        resumedScreen(request)?.let { screen ->
            dialogs.showIntro(screen, request.call.rewardText, request.secondsLeft) {
                finish(request, NotShownReason.USER_SKIPPED)
            }
        }
    }

    private fun resumedScreen(request: Request): S? =
        hosts.find(request.call.hostId)?.takeIf { hosts.isResumed(request.call.hostId) }

    // endregion

    // region Ads in memory

    private fun source(format: AdFormat): FullScreenAdSource<S> = sources.getValue(format)

    private fun AdKey.info(screen: String?) = AdInfo(format, adUnitId, AdInfo.FULL_SCREEN, screen)

    private fun takeReady(format: AdFormat, ids: List<String>): LoadedAd<S>? =
        ids.firstNotNullOfOrNull { takeAd(AdKey(format, it)) }

    private fun takeAd(key: AdKey): LoadedAd<S>? {
        val cached = cachedAd(key) ?: return source(key.format).pollPreloaded(key.adUnitId)
        cache -= key
        return cached
    }

    /** The kept ad if it is still fresh. Otherwise it is destroyed. */
    private fun cachedAd(key: AdKey): LoadedAd<S>? {
        val cached = cache[key] ?: return null
        if (isFresh(key.format, cached)) return cached
        cache -= key
        cached.destroy()
        return null
    }

    private fun isFresh(format: AdFormat, ad: LoadedAd<S>): Boolean {
        val maxAgeMs = if (format == AdFormat.APP_OPEN) APP_OPEN_MAX_AGE_MS else MAX_AGE_MS
        return clock.elapsedMs() - ad.loadedAtMs < maxAgeMs
    }

    private fun store(format: AdFormat, ad: LoadedAd<S>) {
        cache.put(AdKey(format, ad.adUnitId), ad)?.takeIf { it !== ad }?.destroy()
    }

    private fun dropCache() {
        cache.values.forEach { it.destroy() }
        cache.clear()
    }

    /**
     * Every ID that may be preloaded now, with the first screen that asked for it. A fallback ID joins only while the first
     * one has nothing to show, so two ads are not kept for one place.
     */
    private fun preloadTargets(): Map<AdKey, String?> {
        val targets = linkedMapOf<AdKey, String?>()
        val fallbacks = linkedMapOf<AdKey, String?>()
        for ((format, spot) in wantedPreloads) {
            val keys = guard.idsToLoad(format, spot).map { AdKey(format, it) }
            val first = keys.firstOrNull() ?: continue
            if (first !in targets) targets[first] = spot.screen
            if (first in failedPreloads) keys.drop(1).forEach { fallbacks[it] = spot.screen }
        }
        // Last, so under Google's limit they never push out a first ID.
        fallbacks.forEach { (key, screen) -> if (key !in targets) targets[key] = screen }
        return targets
    }

    private fun onPreloadResult(key: AdKey, error: AdLoadError?) {
        if (key !in runningPreloads) return
        val needsFallback = error != null && !error.isNetwork && !source(key.format).isPreloaded(key.adUnitId)
        val isChanged = when {
            needsFallback -> failedPreloads.add(key)
            error == null -> failedPreloads.remove(key)
            else -> false
        }
        if (isChanged) syncPreloads()
    }

    /** Starts and stops the preloaders to match what is wanted and allowed now. */
    private fun syncPreloads() {
        val target = preloadTargets().entries.take(MAX_PRELOADS)
        val targetKeys = target.map { it.key }.toSet()
        for (key in runningPreloads - targetKeys) {
            runningPreloads -= key
            failedPreloads -= key
            source(key.format).stopPreload(key.adUnitId)
        }
        for ((key, screen) in target) {
            if (!runningPreloads.add(key)) continue
            val info = key.info(screen)
            source(key.format).startPreload(
                key.adUnitId,
                onLoaded = {
                    tracker.track(info, AdEvent.Loaded())
                    onPreloadResult(key, error = null)
                },
                onFailed = {
                    tracker.track(info, AdEvent.LoadFailed(it.code))
                    onPreloadResult(key, it)
                },
            )
        }
    }

    // endregion

    private companion object {
        const val INTRO_SECONDS = 5

        /** Google's app-wide limit for all formats and IDs together. We keep one ad per ID. */
        const val MAX_PRELOADS = 6
        const val SHOW_START_TIMEOUT_MS = 5_000L
        const val REWARDED_START_TIMEOUT_MS = 15_000L
        const val LATE_AD_LIMIT_MS = 30_000L
        val REWARDED_FORMATS = setOf(AdFormat.REWARDED, AdFormat.REWARDED_INTERSTITIAL)
        const val DISMISS_GRACE_MS = 1_000L

        // Google: app open ads expire after four hours, the other formats after one. Kept a little shorter.
        const val APP_OPEN_MAX_AGE_MS = 230 * 60_000L
        const val MAX_AGE_MS = 55 * 60_000L
    }
}
