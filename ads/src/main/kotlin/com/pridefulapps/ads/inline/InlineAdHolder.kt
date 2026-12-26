package com.pridefulapps.ads.inline

import android.view.ViewGroup
import androidx.core.view.doOnLayout
import androidx.core.view.isEmpty
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.policy.SystemAdClock
import com.pridefulapps.ads.toAdSize

/** The place an ad has on the screen right now. */
internal interface InlineFrame : InlineSpace {
    val place: InlinePlace?

    /** Checks again whether a Fragment marked with `NoAds` or the Welcome back screen is in front. */
    fun checkHidden(): Boolean

    /** The answer of the last check. */
    val isHidden: Boolean
}

/** Loads the ad of one [InlineAdSlot] and puts it into the container. It keeps the ad while the screen is rebuilt. */
internal class InlineAdHolder(
    private val core: AdsCore,
    private val request: InlineAdRequest,
    private val loader: InlineAdLoader,
    private val frame: InlineFrame,
) {
    var ad: InlineAd? = null
        private set
    var adSize: AdSize? = null
        private set

    private var load: InlineLoad? = null
    private var failedAtMs: Long? = null

    fun showOrLoad(place: InlinePlace) {
        if (place.container.isNotEmpty()) {
            place.container.isVisible = true
            return
        }
        if (ad?.let { SystemAdClock.elapsedMs() - it.loadedAtMs > MAX_AGE_MS } == true) close()
        // A native ad can go in before the layout. List rows don't flicker then.
        if (ad?.fitsAnyWidth == true) render() else fillAfterLayout(place)
    }

    private fun fillAfterLayout(place: InlinePlace) {
        val tries = request.adsToTry(core.guard, core.state.collapsibleUsed)
        val hasNothing = ad == null && load == null
        val hasJustFailed = failedAtMs?.let { SystemAdClock.elapsedMs() - it < RELOAD_AFTER_FAILURE_MS } ?: false
        if (hasNothing && (hasJustFailed || tries.isEmpty())) return

        // The width is only known after layout.
        place.container.isVisible = true
        place.container.doOnLayout {
            // Posted, because Android can miss a view that is added in the middle of a layout pass.
            place.container.post {
                if (frame.place === place && place.container.isEmpty()) fill(place, tries)
            }
        }
    }

    private fun fill(place: InlinePlace, tries: List<InlineTry>) {
        // Fragments come to the front after onCreate(), so only now it is sure what the user sees.
        if (frame.checkHidden()) {
            place.container.isVisible = false
            return
        }
        val widthDp = place.adWidthDp
        // A split screen can be narrower than the ad we kept, and a banner must not be cut off.
        if (ad?.fitsAnyWidth == false && (adSize?.width ?: 0) > widthDp) close()

        val keptSize = adSize?.takeIf { ad != null || load != null }
        val size = keptSize ?: request.size.toAdSize(place.activity, widthDp)
        adSize = size
        place.open(heightPx(place))
        if (ad != null) {
            render()
        } else if (load == null) {
            // A fixed size can be wider than the container. The native banner always fits.
            val fits = (size?.width ?: 0) <= widthDp
            tryNext(if (fits) tries else tries.filter { it.format in NATIVE_FORMATS })
        }
    }

    private fun tryNext(tries: List<InlineTry>) {
        val current = tries.firstOrNull() ?: return onAllFailed()
        val others = tries.drop(1)
        val next = InlineLoad(
            core = core,
            space = frame,
            format = current.format,
            adUnitId = current.adUnitId,
            spot = current.spot,
            canRetry = current.canRetry,
            onLoaded = ::onLoaded,
            // Without a connection a second ID of the same format would fail too.
            onFailed = { isNetwork ->
                tryNext(if (isNetwork) others.filter { it.format != current.format } else others)
            },
        )
        load = next
        loader.load(next)
    }

    private fun onLoaded(loaded: InlineAd) {
        load = null
        failedAtMs = null
        // The screen rotated or hides ads now: keep the ad, but not in a view.
        ad = if (frame.place != null && !frame.isHidden) loaded else loaded.takeIf { it.onDetached() }
        render()
    }

    private fun onAllFailed() {
        close()
        failedAtMs = SystemAdClock.elapsedMs()
    }

    fun render() {
        val place = frame.place.takeUnless { frame.isHidden }
        val shown = ad
        if (place == null || shown == null) return
        val heightPx = heightPx(place)
        val view = core.errors.guard("Ad view") { shown.viewFor(place.activity, place.toDp(heightPx)) }
        if (view == null) return onAllFailed()

        (view.parent as? ViewGroup)?.removeView(view)
        place.container.removeAllViews()
        place.container.addView(view, shown.layoutParams(heightPx))
        place.open(heightPx)
    }

    /** A clicked ad may want to know that the user is looking at it again. */
    fun tellAdWhenSeen() {
        val container = frame.place?.container
        val waiting = ad?.takeIf { it.isWaitingForUser }
        if (container == null || waiting == null) return
        // After a rotation the ad has no size yet, so it would count as unseen.
        container.doOnLayout {
            container.post { if (frame.place?.container === container) waiting.onSeenAgain() }
        }
    }

    fun heightPx(place: InlinePlace): Int = request.heightPx(place.activity, adSize)

    /** The container goes away. The ad stays unless it got lost with its view. */
    fun detach() {
        if (ad?.onDetached() == false) ad = null
    }

    /** Destroys the ad and closes the space. */
    fun close() {
        load?.cancel()
        load = null
        failedAtMs = null
        val old = ad
        ad = null
        frame.place?.close()
        old?.destroy()
    }

    private companion object {
        val NATIVE_FORMATS = setOf(AdFormat.NATIVE, AdFormat.NATIVE_BANNER)
        const val MAX_AGE_MS = 55 * 60_000L
        const val RELOAD_AFTER_FAILURE_MS = 60_000L
    }
}
