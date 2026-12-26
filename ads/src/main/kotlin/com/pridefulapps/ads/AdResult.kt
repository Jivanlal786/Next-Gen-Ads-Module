package com.pridefulapps.ads

/** What happened to a full-screen ad. The callback gets exactly one of these. */
sealed interface AdResult {
    /** The ad was shown and closed, without a reward. */
    data object Closed : AdResult

    /** The ad was shown and the user earned the reward. */
    data class Rewarded(val type: String, val amount: Int) : AdResult

    /** No ad was shown. Carry on with the next step. */
    data class NotShown(val reason: NotShownReason) : AdResult
}

enum class NotShownReason {
    /** `Ads.init()` was not called in the Application class. */
    NOT_INITIALIZED,

    /** Consent or the SDK is still starting. */
    NOT_READY,

    /** `status` is off in Remote Config. */
    ADS_OFF,
    PREMIUM,
    NO_CONSENT,
    EMPTY_ID,

    /** The screen or fragment is marked with `NoAds`. */
    SCREEN_SKIPPED,
    SESSION_LIMIT,
    TOO_SOON,
    NOT_ENOUGH_ACTIONS,
    FIRST_LAUNCH,
    ANOTHER_AD_ACTIVE,
    NOT_LOADED,
    LOAD_FAILED,
    OFFLINE,
    TIMEOUT,

    /** The user pressed "No thanks" or "Cancel". */
    USER_SKIPPED,
    SHOW_FAILED,
    SCREEN_CLOSED,
}
