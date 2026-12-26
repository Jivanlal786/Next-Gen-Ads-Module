package com.pridefulapps.ads.policy

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig

internal enum class Readiness { STARTING, READY, NO_CONSENT }

/**
 * The one place that decides whether an ad may load or show.
 * Every ad: status, premium, consent, ID. Interstitial also: session limit, actions and time, except on the splash
 * screen.
 */
internal class AdGuard(
    private val config: () -> AdsConfig,
    private val state: AdsState,
    private val readiness: () -> Readiness,
    private val clock: AdClock,
) {
    /** Why no ad at all may run now, or null. */
    fun commonBlock(): NotShownReason? = when {
        !state.isLoaded -> NotShownReason.NOT_READY
        state.isPremium -> NotShownReason.PREMIUM
        !config().enabled -> NotShownReason.ADS_OFF
        readiness() == Readiness.STARTING -> NotShownReason.NOT_READY
        readiness() == Readiness.NO_CONSENT -> NotShownReason.NO_CONSENT
        else -> null
    }

    /** Why this ad may not be requested, or null. */
    fun loadBlock(format: AdFormat, spot: AdSpot = AdSpot()): NotShownReason? = commonBlock() ?: when {
        config().idsToTry(format, spot) == null -> NotShownReason.EMPTY_ID
        config().idsToTry(format, spot).isNullOrEmpty() -> NotShownReason.LOAD_FAILED
        format == AdFormat.INTERSTITIAL && !spot.isSplash && isSessionUsedUp() -> NotShownReason.SESSION_LIMIT
        else -> null
    }

    private fun isSessionUsedUp() = state.interstitialsThisSession >= limits.interstitialSessionLimit

    /** The IDs that may be requested now, in the order to try them. */
    fun idsToLoad(format: AdFormat, spot: AdSpot): List<String> =
        if (loadBlock(format, spot) == null) config().idsToTry(format, spot).orEmpty() else emptyList()

    /** Why this full-screen ad may not appear right now, or null. */
    fun showBlock(format: AdFormat, spot: AdSpot = AdSpot()): NotShownReason? {
        // AdMob guidance: no app open ad on the very first start. Checked first, so that start doesn't wait for the
        // SDK. An interstitial on the splash screen is the more intrusive one, so it gets the same rule.
        val isStartAd = format == AdFormat.APP_OPEN || spot.isSplash
        if (isStartAd && state.isLoaded && state.isFirstLaunch) return NotShownReason.FIRST_LAUNCH
        return loadBlock(format, spot) ?: timingBlock(format, spot)
    }

    private val limits get() = config().limits

    private fun timingBlock(format: AdFormat, spot: AdSpot): NotShownReason? = when (format) {
        AdFormat.INTERSTITIAL -> when {
            // Clicks and time are for interstitials inside the app.
            spot.isSplash -> gapBlock(MIN_GAP_MS)
            // AdMob policy: no interstitial at app load.
            clock.elapsedMs() - state.sessionStartedAtMs < LAUNCH_GRACE_MS -> NotShownReason.TOO_SOON
            state.actionsSinceInterstitial < maxOf(limits.interstitialEveryActions, MIN_ACTIONS) ->
                NotShownReason.NOT_ENOUGH_ACTIONS
            else -> gapBlock(maxOf(limits.interstitialGapMs, MIN_GAP_MS))
        }
        AdFormat.APP_OPEN, AdFormat.REWARDED_INTERSTITIAL -> gapBlock(MIN_GAP_MS)
        // The user asks for a rewarded ad, so it has no gap.
        else -> null
    }

    private fun gapBlock(gapMs: Long): NotShownReason? {
        val closedAt = state.lastFullScreenClosedAtMs ?: return null
        return if (clock.elapsedMs() - closedAt < gapMs) NotShownReason.TOO_SOON else null
    }

    internal companion object {
        const val LAUNCH_GRACE_MS = 15_000L

        /** AdMob policy: at most one interstitial for every two user actions. */
        const val MIN_ACTIONS = 2

        /** AdMob policy bars back-to-back full-screen ads but gives no number. 30 s is our own floor. */
        const val MIN_GAP_MS = 30_000L
    }
}
