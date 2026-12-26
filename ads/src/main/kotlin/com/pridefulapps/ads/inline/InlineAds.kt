package com.pridefulapps.ads.inline

import android.app.Activity
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.pridefulapps.ads.Ads
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.isNoAds
import kotlinx.coroutines.launch

/** Where an ad goes. [owner] is the Activity, or the view of a Fragment. */
internal class InlinePlace(
    val activity: Activity,
    val container: FrameLayout,
    val owner: LifecycleOwner,
    val isSkipped: () -> Boolean,
)

/** Keeps banners and native ads through rotation and theme change, and destroys them with the screen. */
internal class InlineAdsViewModel : ViewModel() {

    private val slots = RowSlots<InlineAdSlot>(MAX_LIST_ADS, isOnScreen = { it.isAttached }, destroy = { it.destroy() })
    private var viewOwner: LifecycleOwner? = null

    fun show(place: InlinePlace, target: InlineTarget, core: AdsCore) {
        connect(place, core)
        val isSame = { slot: InlineAdSlot -> slot.request == target.request }
        val create = { InlineAdSlot(core, target.request, target.loader) }
        val slot = when (val key = target.rowKey) {
            null -> slots.container(place.container.id, isSame, create)
            else -> slots.row(key, isSame, create)
        }
        // A recycled row still holds the ad of the row it was before.
        slots.all.forEach { if (it !== slot) it.detachFrom(place.container) }
        slot.attach(place)
        if (place.owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) slot.onAccess(core.inlineAccess.value)
    }

    /** Once per view, no matter how many ads or list rows it has. */
    private fun connect(place: InlinePlace, core: AdsCore) {
        val owner = place.owner
        if (viewOwner === owner) return
        viewOwner = owner
        val stopWatching = if (owner === place.activity) watchFragments(place) else null
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = slots.all.forEach { it.onOwnerResumed(owner) }

            override fun onDestroy(owner: LifecycleOwner) {
                stopWatching?.invoke()
                slots.all.forEach { it.onOwnerDestroyed(owner) }
                if (viewOwner === owner) viewOwner = null
            }
        })
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                core.inlineAccess.collect { access -> slots.all.forEach { it.onAccess(access) } }
            }
        }
    }

    /** A banner of the Activity steps aside while a Fragment marked with `NoAds` is in front. */
    private fun watchFragments(place: InlinePlace): (() -> Unit)? {
        val fragments = (place.activity as? FragmentActivity)?.supportFragmentManager ?: return null
        val update = { slots.all.forEach { it.onScreenChanged() } }
        val callbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentResumed(fm: FragmentManager, f: Fragment) = update()
            override fun onFragmentPaused(fm: FragmentManager, f: Fragment) = update()
        }
        // hide() and show() have no callback, but they change the layout.
        val onLayout = ViewTreeObserver.OnGlobalLayoutListener { update() }
        fragments.registerFragmentLifecycleCallbacks(callbacks, true)
        val root = place.activity.window.decorView
        root.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        return {
            fragments.unregisterFragmentLifecycleCallbacks(callbacks)
            root.viewTreeObserver.removeOnGlobalLayoutListener(onLayout)
        }
    }

    override fun onCleared() = slots.all.forEach { it.destroy() }

    private companion object {
        const val MAX_LIST_ADS = 10
    }
}

internal fun showInlineAd(
    activity: ComponentActivity,
    container: FrameLayout,
    request: InlineAdRequest,
    loader: InlineAdLoader,
    rowKey: String? = null,
) = MainThread.run {
    show(activity, InlineTarget(activity, container, request, loader, rowKey), activity) { core -> core.hidesAds(activity) }
}

internal fun showInlineAd(
    fragment: Fragment,
    container: FrameLayout,
    request: InlineAdRequest,
    loader: InlineAdLoader,
    rowKey: String? = null,
) = MainThread.run {
    val activity = fragment.activity
    val viewOwner = fragment.viewLifecycleOwnerLiveData.value
    if (activity != null && viewOwner != null) {
        // Other Fragments of the Activity don't matter here, only this one and the ones around it.
        show(fragment, InlineTarget(activity, container, request, loader, rowKey), viewOwner) { core ->
            fragment.isNoAds() || core.isCovered(activity)
        }
    }
}

internal class InlineTarget(
    val activity: ComponentActivity,
    val container: FrameLayout,
    val request: InlineAdRequest,
    val loader: InlineAdLoader,
    val rowKey: String?,
)

private fun show(
    storeOwner: ViewModelStoreOwner,
    target: InlineTarget,
    viewOwner: LifecycleOwner,
    isSkipped: (AdsCore) -> Boolean,
) {
    if (viewOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) return
    Ads.withCore("Banner or native ad") { core ->
        core.warnIfBroken(target.request.spot)
        core.warnIfBroken(target.request.nativeSpot)
        if (target.request.isImpossible) {
            core.errors.warn("Google has no 65 dp banner. Use showNativeOnly() for NATIVE_BANNER_65")
        }
        if (target.rowKey == null && target.container.id == View.NO_ID) {
            core.errors.warn("Give the ad container an android:id, or the ad loads again on rotation")
            target.container.id = View.generateViewId()
        }
        val place = InlinePlace(target.activity, target.container, viewOwner) { isSkipped(core) }
        ViewModelProvider(storeOwner)[InlineAdsViewModel::class.java].show(place, target, core)
    }
}
