package com.pridefulapps.ads.inline

import android.app.Activity
import android.graphics.Rect
import android.widget.FrameLayout
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.InlineAccess

/**
 * One ad place on a screen, for banners and native ads alike. It outlives the Activity: the loaded ad stays in its
 * [holder] while the views come and go, so a rotation or theme change shows the same ad again without a new request.
 */
internal class InlineAdSlot(
    private val core: AdsCore,
    val request: InlineAdRequest,
    loader: InlineAdLoader,
) : InlineFrame {

    private val holder = InlineAdHolder(core, request, loader, this)
    private var lastWidthDp = 0
    private var lastHeightDp = 0

    val isAttached: Boolean get() = place?.container?.isAttachedToWindow ?: false

    // region InlineFrame

    override var place: InlinePlace? = null
        private set

    /** The ad is kept meanwhile. */
    override var isHidden = false
        private set

    override fun checkHidden(): Boolean {
        isHidden = place?.isSkipped?.invoke() ?: false
        return isHidden
    }

    override val activity: Activity? get() = place?.activity

    override val adSize: AdSize? get() = holder.adSize

    override val sizeText: String
        get() {
            place?.let { current ->
                // Zero for a moment after a rotation. The last known width is closer to the truth.
                current.fullWidthDp.takeIf { it > 0 }?.let { lastWidthDp = it }
                lastHeightDp = current.toDp(holder.heightPx(current))
            }
            return "${lastWidthDp}x$lastHeightDp"
        }

    /** Stricter than [isSeenOn]: an ad that is scrolled away doesn't count. */
    override val isInSight: Boolean
        get() = place?.let { isSeenOn(it.activity) && it.container.getGlobalVisibleRect(Rect()) } ?: false

    override fun onAdReplaced() {
        // The old view must not come back when the Fragment without ads goes away.
        if (isHidden) place?.container?.removeAllViews()
        holder.render()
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
        checkHidden()
        newPlace.container.removeAllViews()
        newPlace.container.isVisible = false
        core.inlineSlots.set(this, true)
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
        if (place == null) holder.ad?.onActivityDestroyed()
    }

    private fun detach() {
        val old = place ?: return
        holder.detach()
        old.clear()
        place = null
        core.inlineSlots.set(this, false)
    }

    fun onAccess(access: InlineAccess) {
        when (access) {
            InlineAccess.WAITING -> Unit
            InlineAccess.OFF -> holder.close()
            InlineAccess.ON -> place?.takeUnless { isHidden }?.let(holder::showOrLoad)
        }
    }

    /** Another Fragment came to the front, or the Welcome back screen opened or closed. */
    fun onScreenChanged() {
        val current = place
        val wasHidden = isHidden
        if (current == null || checkHidden() == wasHidden) return
        if (isHidden) {
            current.container.isVisible = false
        } else {
            onAccess(core.inlineAccess.value)
            tellAdWhenSeen()
        }
    }

    fun destroy() {
        holder.close()
        detach()
    }

    private fun tellAdWhenSeen() {
        val container = place?.container
        val waiting = holder.ad?.takeIf { it.isWaitingForUser }
        // After a rotation the ad has no size yet, so it would count as unseen.
        if (waiting != null) {
            container?.doOnLayout {
                container.post { if (place?.container === container) waiting.onSeenAgain() }
            }
        }
    }
}
