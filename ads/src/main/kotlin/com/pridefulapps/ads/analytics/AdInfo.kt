package com.pridefulapps.ads.analytics

import com.pridefulapps.ads.AdFormat

/**
 * Which ad an event is about.
 *
 * @param format the type that is really shown, e.g. native_banner when it stands in for a failed banner.
 * @param adUnitId the ID that was really used. In debuggable builds that is Google's test ID. Empty when there was
 * none.
 * @param size "411x64" in dp, or [FULL_SCREEN].
 * @param screen the name given in the ad call, or null.
 */
internal data class AdInfo(val format: AdFormat, val adUnitId: String, val size: String, val screen: String?) {
    companion object {
        const val FULL_SCREEN = "full_screen"
    }
}
