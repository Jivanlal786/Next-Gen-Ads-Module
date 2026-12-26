package com.pridefulapps.ads

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.fragment.app.Fragment
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRefreshCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.toAdLoadError
import com.pridefulapps.ads.inline.InlineAd
import com.pridefulapps.ads.inline.InlineAdLoader
import com.pridefulapps.ads.inline.InlineAdRequest
import com.pridefulapps.ads.inline.InlineKind
import com.pridefulapps.ads.inline.InlineLoad
import com.pridefulapps.ads.inline.inlineAdEvents
import com.pridefulapps.ads.inline.showInlineAd
import com.pridefulapps.ads.nativead.NativeLoader
import com.pridefulapps.ads.policy.SystemAdClock

enum class BannerSize {
    /** Google picks the height for the screen width. */
    ADAPTIVE,

    /** Opens large once per session, after that the same as [ADAPTIVE]. */
    COLLAPSIBLE,

    /** 320 x 50 */
    STANDARD,

    /** 320 x 100 */
    LARGE,

    /** 300 x 250 */
    MEDIUM,

    /**
     * Always a native banner, full width and 65 dp high, with a layout of its own. Google has no banner of this size,
     * so `show()` uses only `nativeAdId` for it.
     */
    NATIVE_BANNER_65,
}

/**
 * All banners, native banners too. The container is a FrameLayout with an ID, `match_parent` wide and `wrap_content`
 * high.
 *
 * - [show]: Google's banner, and a native banner of the same height and full width if that fails.
 * - [showBannerOnly]: Google's banner only.
 * - [showNativeOnly]: a native banner only.
 *
 * When nothing loads, the container closes. Refresh, rotation, theme change and cleanup need no code.
 *
 * All of these are optional:
 * - `adId`: the ad unit ID for this call. It decides alone. An empty one means no ad here at all.
 * - `nativeAdId`, in `show()`: the ID of the native banner. An empty one means no native banner.
 * - `fallbackAdId`, in the other two: a second ID of the same kind, tried once when the first one fails to load. Empty
 *   or null means none.
 * - `screen`: a name of yours for the place, e.g. "home". It goes into the Firebase events, and without an `adId` it
 *   picks the IDs you set for that screen.
 */
object BannerAdManager {

    /** Call after `setContentView()` in `onCreate()`. */
    fun show(
        activity: ComponentActivity,
        container: FrameLayout,
        size: BannerSize = BannerSize.ADAPTIVE,
        screen: String? = null,
        adId: String? = null,
        nativeAdId: String? = null,
    ) = showInlineAd(activity, container, withNative(size, AdSpot(screen, adId), nativeAdId), BannerLoader)

    /** Call in `onViewCreated()`. */
    fun show(
        fragment: Fragment,
        container: FrameLayout,
        size: BannerSize = BannerSize.ADAPTIVE,
        screen: String? = null,
        adId: String? = null,
        nativeAdId: String? = null,
    ) = showInlineAd(fragment, container, withNative(size, AdSpot(screen, adId), nativeAdId), BannerLoader)

    /**
     * Google's banner and never a native one. If both IDs fail, the container closes. [BannerSize.NATIVE_BANNER_65]
     * shows nothing here.
     */
    fun showBannerOnly(
        activity: ComponentActivity,
        container: FrameLayout,
        size: BannerSize = BannerSize.ADAPTIVE,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = showInlineAd(activity, container, only(InlineKind.BANNER_ONLY, size, screen, adId, fallbackAdId), BannerLoader)

    fun showBannerOnly(
        fragment: Fragment,
        container: FrameLayout,
        size: BannerSize = BannerSize.ADAPTIVE,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = showInlineAd(fragment, container, only(InlineKind.BANNER_ONLY, size, screen, adId, fallbackAdId), BannerLoader)

    /**
     * A native banner and never Google's: full width, as high as the banner of the same [size]. Its IDs are native ad
     * unit IDs.
     */
    fun showNativeOnly(
        activity: ComponentActivity,
        container: FrameLayout,
        size: BannerSize = BannerSize.ADAPTIVE,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = only(InlineKind.NATIVE_BANNER, size, screen, adId, fallbackAdId).let {
        showInlineAd(activity, container, it, BannerLoader)
    }

    fun showNativeOnly(
        fragment: Fragment,
        container: FrameLayout,
        size: BannerSize = BannerSize.ADAPTIVE,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = only(InlineKind.NATIVE_BANNER, size, screen, adId, fallbackAdId).let {
        showInlineAd(fragment, container, it, BannerLoader)
    }

    private fun only(kind: InlineKind, size: BannerSize, screen: String?, adId: String?, fallbackAdId: String?) =
        InlineAdRequest(kind, size, AdSpot(screen, adId, fallbackAdId))

    private fun withNative(size: BannerSize, spot: AdSpot, nativeAdId: String?) =
        InlineAdRequest(InlineKind.BANNER, size, spot, nativeSpot = AdSpot(spot.screen, nativeAdId))
}

/** Null when Google has no banner of this size. */
internal fun BannerSize.toAdSize(activity: Activity, widthDp: Int): AdSize? = when (this) {
    BannerSize.NATIVE_BANNER_65 -> null
    BannerSize.STANDARD -> AdSize.BANNER
    BannerSize.LARGE -> AdSize.LARGE_BANNER
    BannerSize.MEDIUM -> AdSize.MEDIUM_RECTANGLE
    BannerSize.ADAPTIVE, BannerSize.COLLAPSIBLE -> AdSize.getLargeAnchoredAdaptiveBannerAdSize(activity, widthDp)
}

private object BannerLoader : InlineAdLoader {

    override fun load(load: InlineLoad) =
        if (load.format == AdFormat.NATIVE_BANNER) NativeLoader.load(load) else loadBanner(load)

    private fun loadBanner(load: InlineLoad) {
        val activity = load.space.activity ?: return load.failed()
        val size = load.space.adSize ?: return load.failed()
        val core = load.core
        val adUnitId = load.adUnitId
        core.errors.guard("Banner load") {
            // If the Activity goes away first, this view waits here for the result and is then dropped.
            val view = AdView(activity)
            load.onCancel = { core.errors.guard("Banner destroy") { view.destroy() } }
            val adRequest = BannerAdRequest.Builder(adUnitId, size)
            if (load.format == AdFormat.COLLAPSIBLE_BANNER) {
                adRequest.setGoogleExtrasBundle(Bundle().apply { putString("collapsible", "bottom") })
            }
            view.loadAd(
                adRequest.build(),
                object : AdLoadCallback<BannerAd> {
                    override fun onAdLoaded(ad: BannerAd) {
                        // Made right here: its callbacks must be in place before the view is on screen.
                        val banner = BannerInlineAd(core, load.format, load.spot.screen, size, ad, view)
                        MainThread.post {
                            if (load.isOpen) banner.onFirstLoaded()
                            load.loaded(banner)
                        }
                    }

                    override fun onAdFailedToLoad(adError: LoadAdError) = MainThread.post {
                        // Stops the SDK's own retries, so a late banner can't replace the native one.
                        view.destroy()
                        if (load.isOpen) {
                            val info = AdInfo(load.format, adUnitId, size.asText(), load.spot.screen)
                            val error = adError.toAdLoadError()
                            core.tracker.track(info, AdEvent.LoadFailed(error.code))
                            load.failed(error.isNetwork)
                        }
                    }
                },
            )
        } ?: load.failed()
    }
}

/** Google's banner. The ad moves from one AdView to the next when the screen is rebuilt. */
private class BannerInlineAd(
    private val core: AdsCore,
    private val format: AdFormat,
    private val screen: String?,
    private val requestedSize: AdSize,
    private val ad: BannerAd,
    private var view: AdView?,
) : InlineAd {

    override var loadedAtMs = SystemAdClock.elapsedMs()
        private set

    override val fitsAnyWidth = false

    init {
        ad.adEventCallback = object : BannerAdEventCallback, AdEventCallback by inlineAdEvents(core, ad, ::info) {}
        ad.bannerAdRefreshCallback = object : BannerAdRefreshCallback {
            override fun onAdRefreshed() = MainThread.post {
                // A refreshed ad is a new one, so its age starts again.
                loadedAtMs = SystemAdClock.elapsedMs()
                core.tracker.track(info(), AdEvent.Loaded())
            }

            override fun onAdFailedToRefresh(adError: LoadAdError) = MainThread.post {
                core.tracker.track(info(), AdEvent.LoadFailed(adError.toAdLoadError().code))
            }
        }
    }

    fun onFirstLoaded() {
        core.tracker.track(info(), AdEvent.Loaded())
        if (ad.isCollapsible()) core.state.recordCollapsibleShown()
    }

    /** A normal banner that filled a collapsible request is reported as a banner. */
    private fun info(): AdInfo {
        val size = core.errors.guard("Banner size") { ad.getAdSize() } ?: requestedSize
        val isPlain = core.errors.guard("Banner type") { ad.isCollapsible() } == false
        return AdInfo(if (isPlain) AdFormat.BANNER else format, ad.adUnitId, size.asText(), screen)
    }

    override fun viewFor(activity: Activity, heightDp: Int): View? {
        val current = view
        return when {
            current != null && current.context === activity -> current
            onDetached() -> AdView(activity).also {
                it.registerBannerAd(ad, activity)
                view = it
            }
            else -> null
        }
    }

    override fun layoutParams(heightPx: Int) =
        FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL)

    /** Takes the ad out of its view, because destroying the view would destroy the ad too. */
    override fun onDetached(): Boolean {
        val old = view ?: return true
        view = null
        val isKept = core.errors.guard("Banner detach") { old.unregisterBannerAd() } != null
        if (!isKept) core.errors.guard("Banner destroy") { old.destroy() }
        return isKept
    }

    override fun destroy() {
        val current = view
        view = null
        // A banner in a view is destroyed together with it.
        core.errors.guard("Ad destroy") { if (current != null) current.destroy() else ad.destroy() }
    }
}

private fun AdSize.asText() = "${width}x${height}"
