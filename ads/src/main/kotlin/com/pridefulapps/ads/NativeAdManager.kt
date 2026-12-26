package com.pridefulapps.ads

import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.fragment.app.Fragment
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.inline.InlineAdRequest
import com.pridefulapps.ads.inline.InlineKind
import com.pridefulapps.ads.inline.showInlineAd
import com.pridefulapps.ads.nativead.NativeLoader

/**
 * The large native ad with image or video. The container is a FrameLayout, `match_parent` wide and `wrap_content` high.
 * `screen`, `adId` and `fallbackAdId` work as in [BannerAdManager.showNativeOnly], which shows a native banner.
 */
object NativeAdManager {

    /** Call after `setContentView()` in `onCreate()`. The container needs an ID. */
    fun show(
        activity: ComponentActivity,
        container: FrameLayout,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = showInlineAd(activity, container, request(screen, adId, fallbackAdId), NativeLoader)

    /** Call in `onViewCreated()`. */
    fun show(
        fragment: Fragment,
        container: FrameLayout,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = showInlineAd(fragment, container, request(screen, adId, fallbackAdId), NativeLoader)

    /**
     * For a row in a RecyclerView. Call it in `onBindViewHolder()`. The same [rowKey] always shows the same ad, also
     * after scrolling away, recycling or a rotation. Use a key that belongs to the ad row, like "ad_10".
     */
    fun showInList(
        activity: ComponentActivity,
        container: FrameLayout,
        rowKey: String,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = showInlineAd(activity, container, request(screen, adId, fallbackAdId), NativeLoader, rowKey)

    fun showInList(
        fragment: Fragment,
        container: FrameLayout,
        rowKey: String,
        screen: String? = null,
        adId: String? = null,
        fallbackAdId: String? = null,
    ) = showInlineAd(fragment, container, request(screen, adId, fallbackAdId), NativeLoader, rowKey)

    private fun request(screen: String?, adId: String?, fallbackAdId: String?) =
        InlineAdRequest(InlineKind.NATIVE, spot = AdSpot(screen, adId, fallbackAdId))
}
