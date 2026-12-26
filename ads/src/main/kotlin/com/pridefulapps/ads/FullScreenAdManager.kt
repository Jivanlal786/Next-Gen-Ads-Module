package com.pridefulapps.ads

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.fragment.app.Fragment
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.fullscreen.AdCall
import com.pridefulapps.ads.fullscreen.FullScreenAdSource
import com.pridefulapps.ads.fullscreen.launch
import com.pridefulapps.ads.policy.AdClock

/**
 * What all full-screen managers share. Consent, limits and one ad at a time are checked in one place for all of them.
 */
abstract class FullScreenAdManager internal constructor(internal val format: AdFormat) {

    /** True when an ad is loaded. The gap between ads can still hold it back. */
    val isReady: Boolean get() = isReady(screen = null)

    /** The same for a call with a screen or an ad unit ID of its own. */
    fun isReady(screen: String? = null, adId: String? = null, fallbackAdId: String? = null): Boolean =
        Ads.core?.fullScreen?.isReady(format, AdSpot(screen, adId, fallbackAdId)) ?: false

    /**
     * Keeps one ad ready from now on. Call it once per ID. An ad belongs to its ID, so pass the same IDs here as in
     * `show()`. [fallbackAdId] is loaded only while [adId] has no ad.
     */
    fun preload(screen: String? = null, adId: String? = null, fallbackAdId: String? = null) = MainThread.run {
        val spot = AdSpot(screen, adId, fallbackAdId)
        Ads.withCore("preload") { core ->
            core.warnIfBroken(spot)
            core.fullScreen.preload(format, spot)
        }
    }

    /** Google's own load, preload and show calls for this ad type. */
    internal abstract fun source(errors: AdsErrors, clock: AdClock): FullScreenAdSource<Activity>
}

/**
 * Two ways for every format: [preload] early and [show] later, or [loadAndShow] in one step.
 *
 * All of these are optional:
 * - `adId`: the ad unit ID for this call. It decides alone. An empty one means no ad and no fallback.
 * - `fallbackAdId`: a second ID, tried once when the first one fails to load. Empty or null means none.
 * - `screen`: a name of yours for the place, e.g. "home". It goes into the Firebase events, and without an `adId` it
 *   picks the ID you set for that screen.
 *
 * The callback runs exactly once, whether an ad was shown or not, so put your next step there.
 * Its `this` is the current instance of your screen, also after a rotation. It is skipped only
 * when the user has closed the screen.
 */
abstract class DirectFullScreenAdManager internal constructor(format: AdFormat) : FullScreenAdManager(format) {

    /** Shows the preloaded ad, or carries on at once if there is none. */
    fun <T : ComponentActivity> show(
        activity: T,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: T.(AdResult) -> Unit,
    ) = launch(activity, AdCall(format, AdSpot(screen, adId, fallbackAdId), waitForLoad = false), onDone)

    fun <F : Fragment> show(
        fragment: F,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: F.(AdResult) -> Unit,
    ) = launch(fragment, AdCall(format, AdSpot(screen, adId, fallbackAdId), waitForLoad = false), onDone)

    /** Shows a loading dialog, then the ad. Carries on without an ad after the timeout, or at once when offline. */
    fun <T : ComponentActivity> loadAndShow(
        activity: T,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: T.(AdResult) -> Unit,
    ) = launch(activity, AdCall(format, AdSpot(screen, adId, fallbackAdId), waitForLoad = true), onDone)

    fun <F : Fragment> loadAndShow(
        fragment: F,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
        onDone: F.(AdResult) -> Unit,
    ) = launch(fragment, AdCall(format, AdSpot(screen, adId, fallbackAdId), waitForLoad = true), onDone)
}
