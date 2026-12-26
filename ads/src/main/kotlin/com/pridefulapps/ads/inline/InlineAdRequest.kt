package com.pridefulapps.ads.inline

import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.BannerSize
import com.pridefulapps.ads.R
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.policy.AdGuard

internal enum class InlineKind {
    /** Google's banner, then a native one. */
    BANNER,
    BANNER_ONLY,
    NATIVE_BANNER,
    NATIVE,
}

/** [canRetry] is false when the format has a second ID, so nobody waits for the same one again. */
internal class InlineTry(val format: AdFormat, val adUnitId: String, val spot: AdSpot, val canRetry: Boolean)

internal data class InlineAdRequest(
    val kind: InlineKind,
    val size: BannerSize = BannerSize.ADAPTIVE,
    val spot: AdSpot = AdSpot(),
    /** For the native formats. A native ad never gets the ID of a banner. */
    val nativeSpot: AdSpot = spot,
) {

    private val hasGoogleBanner get() = size != BannerSize.NATIVE_BANNER_65

    /** Asks for a banner that doesn't exist. */
    val isImpossible get() = kind == InlineKind.BANNER_ONLY && !hasGoogleBanner

    /** Zero until the first layout has shown how wide the banner can be. */
    fun heightPx(activity: Activity, adSize: AdSize?): Int = when {
        kind == InlineKind.NATIVE -> activity.resources.getDimensionPixelSize(R.dimen.ads_native_height)
        !hasGoogleBanner -> activity.resources.getDimensionPixelSize(R.dimen.ads_native_banner_65_height)
        else -> adSize?.getHeightInPixels(activity) ?: 0
    }

    private fun spotFor(format: AdFormat): AdSpot =
        if (format == AdFormat.NATIVE || format == AdFormat.NATIVE_BANNER) nativeSpot else spot

    /** Every ID of every format to try, best first. */
    fun adsToTry(guard: AdGuard, collapsibleUsed: Boolean): List<InlineTry> =
        formatsToTry(guard, collapsibleUsed).flatMap { format ->
            val ids = guard.idsToLoad(format, spotFor(format))
            ids.map { InlineTry(format, it, spotFor(format), canRetry = ids.size == 1) }
        }

    /** The formats to try, best first. Formats that are off or blocked are left out. */
    fun formatsToTry(guard: AdGuard, collapsibleUsed: Boolean): List<AdFormat> {
        fun allowed(format: AdFormat) = guard.loadBlock(format, spotFor(format)) == null

        fun googleBanner(): AdFormat {
            val collapsible = size == BannerSize.COLLAPSIBLE && !collapsibleUsed && allowed(AdFormat.COLLAPSIBLE_BANNER)
            return if (collapsible) AdFormat.COLLAPSIBLE_BANNER else AdFormat.BANNER
        }

        return when (kind) {
            InlineKind.NATIVE -> listOf(AdFormat.NATIVE)
            InlineKind.NATIVE_BANNER -> listOf(AdFormat.NATIVE_BANNER)
            InlineKind.BANNER_ONLY -> if (hasGoogleBanner) listOf(googleBanner()) else emptyList()
            InlineKind.BANNER -> when {
                !hasGoogleBanner -> listOf(AdFormat.NATIVE_BANNER)
                // An empty ID in the call means no ad at all, so no native banner either.
                spot.adId?.isBlank() == true -> emptyList()
                else -> listOf(googleBanner(), AdFormat.NATIVE_BANNER)
            }
        }.filter(::allowed)
    }
}
