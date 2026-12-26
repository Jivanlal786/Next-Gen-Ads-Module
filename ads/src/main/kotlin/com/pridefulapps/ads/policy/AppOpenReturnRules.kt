package com.pridefulapps.ads.policy

/** What is known when the user comes back to the app. */
internal data class ReturnVisit(
    val isColdStart: Boolean = false,
    val isConsentRunning: Boolean = false,
    val leftThroughApp: Boolean = false,
    val awayMs: Long = Long.MAX_VALUE,
    val isNewScreen: Boolean = false,
    val isOwnScreen: Boolean = true,
    val isMarked: Boolean = false,
    val hasVisibleAd: Boolean = false,
    val isAnotherAdOpen: Boolean = false,
)

internal enum class ReturnBlock {
    /** The splash screen decides, see `SplashAdManager`. */
    COLD_START,
    CONSENT_RUNNING,

    /** The user tapped an ad, a link, share or the camera in the app. */
    LEFT_THROUGH_APP,
    SHORT_TRIP,

    /** A notification or the launcher opened a new screen, so this is not a return. */
    NEW_SCREEN,

    /** Payment, login, consent or an ad of another SDK. */
    OTHER_SDK,
    MARKED,
    AD_ON_SCREEN,
    ANOTHER_AD,
}

/** Why no app open ad may greet the user now, or null. The checks of [AdGuard] come on top. */
internal fun ReturnVisit.block(minAwayMs: Long, hasWelcomeBackScreen: Boolean): ReturnBlock? = when {
    isColdStart -> ReturnBlock.COLD_START
    isConsentRunning -> ReturnBlock.CONSENT_RUNNING
    isAnotherAdOpen -> ReturnBlock.ANOTHER_AD
    leftThroughApp -> ReturnBlock.LEFT_THROUGH_APP
    awayMs < minAwayMs -> ReturnBlock.SHORT_TRIP
    isNewScreen -> ReturnBlock.NEW_SCREEN
    !isOwnScreen -> ReturnBlock.OTHER_SDK
    isMarked -> ReturnBlock.MARKED
    // AdMob guidance: not on top of content with banner ads. The Welcome back screen takes them away first.
    hasVisibleAd && !hasWelcomeBackScreen -> ReturnBlock.AD_ON_SCREEN
    else -> null
}
