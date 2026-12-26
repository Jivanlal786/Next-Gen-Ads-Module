package com.pridefulapps.ads.inline

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.common.Ad
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.Cancellable
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.revenueOf

/** A loaded banner or native ad. It outlives the Activity, so a rotation or theme change needs no new request. */
internal interface InlineAd {

    /** When the ad that is in here now was loaded. */
    val loadedAtMs: Long

    /** A native ad stretches to the screen width. Google's banner can't. */
    val fitsAnyWidth: Boolean

    /** True when the ad wants to hear from [onSeenAgain]. */
    val isWaitingForUser: Boolean get() = false

    /** The view it has in this Activity, or a new one with the same ad. Null when the ad is lost. */
    fun viewFor(activity: Activity, heightDp: Int): View?

    fun layoutParams(heightPx: Int): FrameLayout.LayoutParams

    /** The ad has no container for now. Returns false when the ad got lost. */
    fun onDetached(): Boolean

    fun onActivityDestroyed() = Unit

    /** The user is back on the screen, or the ad's place is on screen again. */
    fun onSeenAgain() = Unit

    fun destroy()
}

/** What an ad may know about its place on the screen. */
internal interface InlineSpace {
    val activity: Activity?

    /** The banner size that was asked for. Null for a size that only native banners have. */
    val adSize: AdSize?

    /** Width and height of the whole place, like "411x50" in dp. */
    val sizeText: String

    /** Whether the user can see the ad right now. */
    val isInSight: Boolean

    /** The ad swapped itself for a new one and needs its new view on screen. */
    fun onAdReplaced()
}

/** One request for one ID. After [cancel] no callback runs, and an ad that still arrives has to be destroyed. */
internal class InlineLoad(
    val core: AdsCore,
    val space: InlineSpace,
    val format: AdFormat,
    val adUnitId: String,
    val spot: AdSpot,
    val canRetry: Boolean,
    private val onLoaded: (InlineAd) -> Unit,
    private val onFailed: (isNetwork: Boolean) -> Unit,
) : Cancellable {

    var isOpen = true
        private set

    /** What to clean up when nobody waits any more. */
    var onCancel: () -> Unit = {}

    fun loaded(ad: InlineAd) {
        if (!isOpen) return ad.destroy()
        isOpen = false
        onLoaded(ad)
    }

    fun failed(isNetwork: Boolean = false) {
        if (!isOpen) return
        isOpen = false
        onFailed(isNetwork)
    }

    override fun cancel() {
        if (!isOpen) return
        isOpen = false
        onCancel()
    }
}

internal fun interface InlineAdLoader {
    fun load(load: InlineLoad)
}

/**
 * Events of banners and native ads. [info] is read at the moment of the event, because a refresh can bring another
 * size, and a native ad gets wider when the screen rotates.
 */
internal fun inlineAdEvents(
    core: AdsCore,
    ad: Ad,
    info: () -> AdInfo,
    onClicked: () -> Unit = {},
) = object : AdEventCallback {

    private fun track(event: AdEvent) = MainThread.post { core.tracker.track(info(), event) }

    override fun onAdImpression() = track(AdEvent.Shown())

    override fun onAdClicked() {
        track(AdEvent.Clicked())
        MainThread.post {
            core.state.returnSkip.skipNext()
            onClicked()
        }
    }

    override fun onAdPaid(value: AdValue) = track(AdEvent.Paid(ad.revenueOf(value)))
}
