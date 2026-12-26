package com.pridefulapps.ads.nativead

import android.app.Activity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import com.pridefulapps.ads.core.adsThemedContext
import com.pridefulapps.ads.core.inflater
import com.pridefulapps.ads.databinding.AdsNativeBanner65Binding
import com.pridefulapps.ads.databinding.AdsNativeLargeBinding
import com.pridefulapps.ads.databinding.AdsNativeMediumBinding
import com.pridefulapps.ads.databinding.AdsNativeSmallBinding

/** Which native layout fits a height. A video needs 120 dp, so only [LARGE] has a MediaView. */
internal enum class NativeLayout {
    SMALL, BANNER_65, MEDIUM, LARGE;

    companion object {
        private const val LARGE_FROM_DP = 200
        private const val MEDIUM_FROM_DP = 90
        private const val BANNER_65_DP = 65

        fun forHeight(heightDp: Int): NativeLayout = when {
            heightDp >= LARGE_FROM_DP -> LARGE
            heightDp >= MEDIUM_FROM_DP -> MEDIUM
            heightDp == BANNER_65_DP -> BANNER_65
            else -> SMALL
        }
    }
}

/** The views every native layout has, plus the ones only the bigger layouts have. */
private class NativeViews(
    val root: NativeAdView,
    val icon: ImageView,
    val headline: TextView,
    val callToAction: TextView,
    val body: TextView? = null,
    val advertiser: TextView? = null,
    val media: MediaView? = null,
)

internal fun createNativeAdView(activity: Activity, ad: NativeAd, heightDp: Int): View {
    val inflater = activity.adsThemedContext().inflater()
    val views = when (NativeLayout.forHeight(heightDp)) {
        NativeLayout.SMALL -> AdsNativeSmallBinding.inflate(inflater).run {
            NativeViews(root, adsIcon, adsHeadline, adsCallToAction)
        }
        NativeLayout.BANNER_65 -> AdsNativeBanner65Binding.inflate(inflater).run {
            NativeViews(root, adsIcon, adsHeadline, adsCallToAction, adsBody)
        }
        NativeLayout.MEDIUM -> AdsNativeMediumBinding.inflate(inflater).run {
            NativeViews(root, adsIcon, adsHeadline, adsCallToAction, adsBody)
        }
        NativeLayout.LARGE -> AdsNativeLargeBinding.inflate(inflater).run {
            NativeViews(root, adsIcon, adsHeadline, adsCallToAction, adsBody, adsAdvertiser, adsMedia)
        }
    }
    return views.bind(ad)
}

private fun NativeViews.bind(ad: NativeAd): View {
    headline.text = ad.headline
    callToAction.showText(ad.callToAction)
    body?.showText(ad.body)
    advertiser?.showText(ad.advertiser ?: ad.store)

    val iconDrawable = ad.icon?.drawable
    icon.setImageDrawable(iconDrawable)
    icon.isVisible = iconDrawable != null

    root.headlineView = headline
    root.callToActionView = callToAction
    root.iconView = icon
    root.bodyView = body
    if (ad.advertiser != null) root.advertiserView = advertiser else root.storeView = advertiser

    // Last step: from here on the SDK handles clicks and impressions. No click listeners of our own.
    root.registerNativeAd(ad, media)
    return root
}

private fun TextView.showText(value: String?) {
    text = value
    isVisible = !value.isNullOrBlank()
}
