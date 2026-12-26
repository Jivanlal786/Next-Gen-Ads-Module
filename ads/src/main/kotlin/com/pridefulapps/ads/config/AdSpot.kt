package com.pridefulapps.ads.config

/**
 * Which ad a call asks for. Without [adId] the ID comes from the setup or Remote Config, by [screen] name.
 * [fallbackAdId] is tried when the first ID fails to load.
 * [isSplash] marks the ad between the splash screen and the app, which has rules of its own.
 */
internal data class AdSpot(
    val screen: String? = null,
    val adId: String? = null,
    val fallbackAdId: String? = null,
    val isSplash: Boolean = false,
)
