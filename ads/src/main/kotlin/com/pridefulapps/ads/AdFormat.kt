package com.pridefulapps.ads

/** [key] is the name used in the Remote Config JSON and in Firebase events. */
enum class AdFormat(val key: String) {
    APP_OPEN("app_open"),
    BANNER("banner"),
    COLLAPSIBLE_BANNER("collapsible_banner"),
    NATIVE_BANNER("native_banner"),
    NATIVE("native"),
    INTERSTITIAL("interstitial"),
    REWARDED("rewarded"),
    REWARDED_INTERSTITIAL("rewarded_interstitial"),
}
