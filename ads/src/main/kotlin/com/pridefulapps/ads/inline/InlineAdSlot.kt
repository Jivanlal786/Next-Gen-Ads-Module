package com.pridefulapps.ads.inline

import android.app.Activity
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.BannerSize
import com.pridefulapps.ads.R
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.InlineAccess
import com.pridefulapps.ads.policy.SystemAdClock
import com.pridefulapps.ads.toAdSize
import kotlin.math.roundToInt

/**
 * One ad place on a screen, for banners and native ads alike. It outlives the Activity: the loaded ad stays here while
 * the views come and go, so a rotation or theme change shows the same ad again without a new request.
 */
internal class InlineAdSlot(
    private val core: AdsCore,
    val request: InlineAdRequest,
    private val loader: InlineAdLoader,
) : InlineSpace {

    private var place: InlinePlace? = null
    private var ad: InlineAd? = null
    private var load: InlineLoad? = null
    private var failedAtMs: Long? = null

    /** True while a Fragment marked with `NoAds` or the Welcome back screen is in front. The ad is kept. */
    private var isSuppressed = false

    private var widthDp = 0
    private var heightDp = 0

    val isAttached: Boolean get() = place?.container?.isAttachedToWindow ?: false

    // region InlineSpace

    override val activity: Activity? get() = place?.activity

    override var adSize: AdSize? = null
        private set

    override val sizeText: String
        get() {
            place?.let { current ->
                // Zero for a moment after a rotation. The last known width is closer to the truth.
                current.container.fullWidthDp().takeIf { it > 0 }?.let { widthDp = it }
                heightDp = current.heightDp()
            }
            return "${widthDp}x$heightDp"
        }

    /** Stricter than [isSeenOn]: an ad that is scrolled away doesn't count. */
    override val isInSight: Boolean
        get() = place?.let { isSeenOn(it.activity) && it.container.getGlobalVisibleRect(Rect()) } ?: false

    override fun onAdReplaced() {
        // The old view must not come back when the Fragment without ads goes away.
        if (isSuppressed) place?.container?.removeAllViews()
        render()
    }

    // endregion

    /** Whether the user sees this ad on that Activity now, or its space while it loads. */
    fun isSeenOn(activity: Activity): Boolean {
        val current = place ?: return false
        return current.activity === activity && current.container.isShown &&
            current.owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }

    fun attach(newPlace: InlinePlace) {
        if (place?.container === newPlace.container && place?.owner === newPlace.owner) return
        detach()
        place = newPlace
        isSuppressed = newPlace.isSkipped()
        newPlace.container.removeAllViews()
        newPlace.container.isVisible = false
        core.setInlineSlot(this, true)
        tellAdWhenSeen()
    }

    fun detachFrom(container: FrameLayout) {
        if (place?.container === container) detach()
    }

    fun onOwnerResumed(owner: LifecycleOwner) {
        if (place?.owner === owner) tellAdWhenSeen()
    }

    fun onOwnerDestroyed(owner: LifecycleOwner) {
        if (place?.owner === owner) detach()
        // The view holds the old Activity, also when its row was already recycled.
        if (place == null) ad?.onActivityDestroyed()
    }

    private fun detach() {
        val old = place ?: return
        if (ad?.onDetached() == false) ad = null
        old.container.removeAllViews()
        old.container.minimumHeight = 0
        place = null
        core.setInlineSlot(this, false)
    }

    fun onAccess(access: InlineAccess) {
        when (access) {
            InlineAccess.WAITING -> Unit
            InlineAccess.OFF -> close()
            InlineAccess.ON -> showOrLoad()
        }
    }

    /** Another Fragment came to the front, or the Welcome back screen opened or closed. */
    fun onScreenChanged() {
        val current = place ?: return
        val isSkipped = current.isSkipped()
        if (isSkipped == isSuppressed) return
        isSuppressed = isSkipped
        if (isSkipped) {
            current.container.isVisible = false
        } else {
            onAccess(core.inlineAccess.value)
            tellAdWhenSeen()
        }
    }

    fun destroy() {
        close()
        detach()
    }

    private fun tellAdWhenSeen() {
        val container = place?.container ?: return
        val waiting = ad?.takeIf { it.isWaitingForUser } ?: return
        // After a rotation the ad has no size yet, so it would count as unseen.
        container.doOnLayout {
            container.post { if (place?.container === container) waiting.onSeenAgain() }
        }
    }

    private fun showOrLoad() {
        val current = place ?: return
        if (isSuppressed) return
        if (current.container.childCount > 0) {
            current.container.isVisible = true
            return
        }
        if (ad?.let { SystemAdClock.elapsedMs() - it.loadedAtMs > MAX_AGE_MS } == true) close()
        // This one can go in before the layout. List rows don't flicker then.
        if (ad?.fitsAnyWidth == true) return render()

        val isEmpty = ad == null && load == null
        val justFailed = failedAtMs?.let { SystemAdClock.elapsedMs() - it < RELOAD_AFTER_FAILURE_MS } ?: false
        val tries = request.adsToTry(core.guard, core.state.collapsibleUsed)
        if (isEmpty && (justFailed || tries.isEmpty())) return

        // The width is only known after layout.
        current.container.isVisible = true
        current.container.doOnLayout {
            // Posted, because Android can miss a view that is added in the middle of a layout pass.
            current.container.post { if (place === current && current.container.childCount == 0) fill(current, tries) }
        }
    }

    private fun fill(current: InlinePlace, tries: List<InlineTry>) {
        // Fragments come to the front after onCreate(), so only now it is sure what the user sees.
        isSuppressed = current.isSkipped()
        if (isSuppressed) {
            current.container.isVisible = false
            return
        }
        val widthDp = current.container.widthDp()
        // A split screen can be narrower than the ad we kept, and a banner must not be cut off.
        if (ad?.fitsAnyWidth == false && (adSize?.getWidth() ?: 0) > widthDp) close()

        val keptSize = adSize?.takeIf { ad != null || load != null }
        val size = keptSize ?: request.size.toAdSize(current.activity, widthDp)
        adSize = size
        // Holds the space while the ad loads, so the page doesn't jump under the user's finger.
        current.container.minimumHeight = current.heightPx()
        current.container.isVisible = true
        when {
            ad != null -> render()
            // A fixed size can be wider than the container. The native banner always fits.
            load == null -> {
                val fits = (size?.getWidth() ?: 0) <= widthDp
                tryNext(if (fits) tries else tries.filter { it.format in NATIVE_FORMATS })
            }
        }
    }

    private fun tryNext(tries: List<InlineTry>) {
        val current = tries.firstOrNull() ?: return onAllFailed()
        val others = tries.drop(1)
        val next = InlineLoad(
            core = core,
            space = this,
            format = current.format,
            adUnitId = current.adUnitId,
            spot = current.spot,
            canRetry = current.canRetry,
            onLoaded = ::onLoaded,
            // Without a connection a second ID of the same format would fail too.
            onFailed = { isNetwork -> tryNext(if (isNetwork) others.filter { it.format != current.format } else others) },
        )
        load = next
        loader.load(next)
    }

    private fun onLoaded(loaded: InlineAd) {
        load = null
        failedAtMs = null
        // The screen rotated or hides ads now: keep the ad, but not in a view.
        ad = if (place != null && !isSuppressed) loaded else loaded.takeIf { it.onDetached() }
        render()
    }

    private fun onAllFailed() {
        close()
        failedAtMs = SystemAdClock.elapsedMs()
    }

    private fun render() {
        val current = place ?: return
        val shown = ad ?: return
        if (isSuppressed) return
        val view = core.errors.guard("Ad view") { shown.viewFor(current.activity, current.heightDp()) }
            ?: return onAllFailed()

        (view.parent as? ViewGroup)?.removeView(view)
        current.container.removeAllViews()
        current.container.minimumHeight = current.heightPx()
        current.container.addView(view, shown.layoutParams(current.heightPx()))
        current.container.isVisible = true
    }

    /** Destroys the ad and closes the space. */
    private fun close() {
        load?.cancel()
        load = null
        failedAtMs = null
        val old = ad
        ad = null
        place?.container?.let {
            it.removeAllViews()
            it.minimumHeight = 0
            it.isVisible = false
        }
        old?.destroy()
    }

    private fun InlinePlace.heightPx(): Int {
        val resources = activity.resources
        return when {
            request.kind == InlineKind.NATIVE -> resources.getDimensionPixelSize(R.dimen.ads_native_height)
            request.size == BannerSize.NATIVE_BANNER_65 ->
                resources.getDimensionPixelSize(R.dimen.ads_native_banner_65_height)
            // Zero until the first layout has shown how wide the banner can be.
            else -> adSize?.getHeightInPixels(activity) ?: 0
        }
    }

    private fun InlinePlace.heightDp(): Int = (heightPx() / activity.resources.displayMetrics.density).roundToInt()

    private companion object {
        val NATIVE_FORMATS = setOf(AdFormat.NATIVE, AdFormat.NATIVE_BANNER)
        const val MAX_AGE_MS = 55 * 60_000L
        const val RELOAD_AFTER_FAILURE_MS = 60_000L
    }
}

private fun FrameLayout.fullWidthDp(): Int = (width / resources.displayMetrics.density).roundToInt()

/** The smaller screen side, so the same banner fits in portrait and in landscape. */
private fun FrameLayout.widthDp(): Int {
    val smallestSideDp = resources.configuration.smallestScreenWidthDp
    val containerDp = ((width - paddingLeft - paddingRight) / resources.displayMetrics.density).toInt()
    return if (containerDp > 0) minOf(containerDp, smallestSideDp) else smallestSideDp
}
