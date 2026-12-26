package com.pridefulapps.ads.nativead

import android.app.Activity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.core.AdLoadError
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.toAdLoadError
import com.pridefulapps.ads.inline.InlineAd
import com.pridefulapps.ads.inline.InlineAdLoader
import com.pridefulapps.ads.inline.InlineLoad
import com.pridefulapps.ads.inline.InlineSpace
import com.pridefulapps.ads.inline.inlineAdEvents
import com.pridefulapps.ads.policy.SystemAdClock

/** Loads Google's native format, for the large native ad and for the native banner. */
internal object NativeLoader : InlineAdLoader {

    override fun load(load: InlineLoad) = load(load, attempt = 0)

    private fun load(load: InlineLoad, attempt: Int) = requestNativeAd(
        core = load.core,
        format = load.format,
        adUnitId = load.adUnitId,
        screen = load.spot.screen,
        space = load.space,
        isWanted = { load.isOpen },
        onLoaded = { load.loaded(NativeInlineAd(load, it)) },
        onFailed = { error -> retryOrFail(load, attempt, error) },
    )

    private fun retryOrFail(load: InlineLoad, attempt: Int, error: AdLoadError?) {
        val delayMs = error?.takeIf { load.canRetry }?.let { load.core.retry.delayFor(attempt, it) }
            ?: return load.failed(isNetwork = error?.isNetwork ?: false)
        val retry = load.core.scheduler.schedule(delayMs) { if (load.isOpen) load(load, attempt + 1) }
        load.onCancel = retry::cancel
    }
}

/** A native ad and its view. With the switch in Remote Config it replaces itself after a click. */
private class NativeInlineAd(
    private val source: InlineLoad,
    private var ad: NativeAd,
) : InlineAd {

    private val core = source.core
    private val space = source.space
    private val format = source.format
    private val screen = source.spot.screen

    override var loadedAtMs = 0L
        private set

    override val fitsAnyWidth = true

    /** Kept while the list row is recycled. */
    private var view: View? = null

    private val clickReload = ClickReload(
        clock = SystemAdClock,
        scheduler = core.scheduler,
        isEnabled = { core.config.nativeReloadOnClick },
        isAdSeen = space::isInSight,
        load = { reload() },
    )

    override val isWaitingForUser: Boolean get() = clickReload.isWaiting

    init {
        take(ad)
    }

    private fun take(new: NativeAd) {
        val events = inlineAdEvents(
            core = core,
            ad = new,
            info = { AdInfo(format, new.getAdUnitId(), space.sizeText, screen) },
            onClicked = { if (ad === new) clickReload.onClicked() },
        )
        new.adEventCallback = object : NativeAdEventCallback, AdEventCallback by events {}
        ad = new
        loadedAtMs = SystemAdClock.elapsedMs()
        clickReload.onLoaded()
    }

    override fun viewFor(activity: Activity, heightDp: Int): View =
        view ?: createNativeAdView(activity, ad, heightDp).also { view = it }

    override fun layoutParams(heightPx: Int) = FrameLayout.LayoutParams(MATCH_PARENT, heightPx)

    override fun onDetached() = true

    override fun onActivityDestroyed() {
        view = null
    }

    override fun onSeenAgain() = clickReload.tryNow()

    /** The clicked ad stays on screen until the new one is here, so the page doesn't jump. */
    private fun reload() = reload(core.guard.idsToLoad(format, source.spot))

    private fun reload(ids: List<String>) {
        // No retries: the user already has an ad.
        val adUnitId = ids.firstOrNull() ?: return clickReload.onFailed()
        requestNativeAd(
            core = core,
            format = format,
            adUnitId = adUnitId,
            screen = screen,
            space = space,
            isWanted = { clickReload.isLoading },
            onLoaded = ::replaceWith,
            onFailed = { error -> reload(if (error?.isNetwork == true) emptyList() else ids.drop(1)) },
        )
    }

    private fun replaceWith(new: NativeAd) {
        val old = ad
        view = null
        take(new)
        space.onAdReplaced()
        core.errors.guard("Ad destroy") { old.destroy() }
    }

    override fun destroy() {
        clickReload.reset()
        view = null
        core.errors.guard("Ad destroy") { ad.destroy() }
    }
}

/** [onFailed] gets null when the SDK did not even take the request. An ad that is no longer [isWanted] is destroyed. */
private fun requestNativeAd(
    core: AdsCore,
    format: AdFormat,
    adUnitId: String,
    screen: String?,
    space: InlineSpace,
    isWanted: () -> Boolean,
    onLoaded: (NativeAd) -> Unit,
    onFailed: (AdLoadError?) -> Unit,
) {
    fun track(event: AdEvent) = core.tracker.track(AdInfo(format, adUnitId, space.sizeText, screen), event)

    core.errors.guard("Native load") {
        NativeAdLoader.load(
            NativeAdRequest.Builder(adUnitId, listOf(NativeAd.NativeAdType.NATIVE)).build(),
            object : NativeAdLoaderCallback {
                override fun onNativeAdLoaded(nativeAd: NativeAd) = MainThread.post {
                    if (isWanted()) {
                        track(AdEvent.Loaded())
                        onLoaded(nativeAd)
                    } else {
                        core.errors.guard("Ad destroy") { nativeAd.destroy() }
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) = MainThread.post {
                    if (isWanted()) {
                        val error = adError.toAdLoadError()
                        track(AdEvent.LoadFailed(error.code))
                        onFailed(error)
                    }
                }
            },
        )
    } ?: onFailed(null)
}
