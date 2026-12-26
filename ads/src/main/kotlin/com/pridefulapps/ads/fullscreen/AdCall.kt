package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.config.AdSpot

/** What a manager wants: one ad for a screen. */
internal class AdCall(
    val format: AdFormat,
    val spot: AdSpot,
    val waitForLoad: Boolean,
    val rewardText: String = "",
)
