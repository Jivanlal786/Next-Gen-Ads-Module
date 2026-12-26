package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.Cancellable

/**
 * What the caller asked for. [rewardText] is only used by the rewarded interstitial intro. [timeLimitMs] replaces the
 * limit from the config.
 */
internal class FullScreenCall(
    val format: AdFormat,
    val hostId: String,
    val waitForLoad: Boolean,
    val spot: AdSpot = AdSpot(),
    val rewardText: String = "",
    val timeLimitMs: Long? = null,
    val onDone: (AdResult) -> Unit,
) {
    /** A double tap, or the same screen asking again after rotation. */
    fun repeats(other: FullScreenCall): Boolean = hostId == other.hostId && format == other.format
}

/** Screens can have IDs of their own, so ads are kept by ID and not just by format. */
internal data class AdKey(val format: AdFormat, val adUnitId: String) {
    fun info(screen: String?) = AdInfo(format, adUnitId, AdInfo.FULL_SCREEN, screen)
}

internal enum class RequestPhase { LOADING, INTRO, SHOWING, DONE }

/** One call on its way from loading to the closed ad. */
internal class FullScreenRequest<S : Any>(var call: FullScreenCall) {
    var phase = RequestPhase.LOADING

    /** The loaded ad while it waits to be shown. */
    var ad: LoadedAd<S>? = null

    /** Set when loading begins, so a config update in the middle can't separate the request from its ad. */
    var key: AdKey? = null
    var idsLeft = emptyList<String>()
    var canRetry = true

    /** The time was up while the user was away, so it ends when the user is back, with the ad if one came. */
    var isOverdue = false
    var timer: Cancellable? = null
    var secondsLeft = INTRO_SECONDS
    var wasShown = false
    var reward: AdResult.Rewarded? = null

    val isRewarded get() = call.format in REWARDED_FORMATS

    /** Nothing covers the screen yet that belongs to the SDK. */
    val isBeforeAd get() = phase == RequestPhase.LOADING || phase == RequestPhase.INTRO

    private companion object {
        const val INTRO_SECONDS = 5
        val REWARDED_FORMATS = setOf(AdFormat.REWARDED, AdFormat.REWARDED_INTERSTITIAL)
    }
}
