package com.pridefulapps.ads.config

import com.pridefulapps.ads.AdFormat

/**
 * @param ids the common ID of each format.
 * @param screenIds IDs built into the app for one screen. A format that is missing there uses the common ID.
 * @param remoteScreenIds the same from Remote Config.
 * @param remotelyOff formats whose common ID was emptied in Remote Config, to stop them without an app update.
 * @param useTestIds swaps an ID passed in a call for Google's test ID. The IDs in here are swapped already.
 * @param nativeReloadOnClick a clicked native ad is replaced once the user is back.
 * @param splashAdFormat app open or interstitial.
 */
internal data class AdsConfig(
    val enabled: Boolean,
    val ids: Map<AdFormat, String>,
    val limits: AdLimits,
    val screenIds: Map<String, Map<AdFormat, String>> = emptyMap(),
    val remoteScreenIds: Map<String, Map<AdFormat, String>> = emptyMap(),
    val remotelyOff: Set<AdFormat> = emptySet(),
    val useTestIds: Boolean = false,
    val nativeReloadOnClick: Boolean = false,
    val splashAdFormat: AdFormat = AdFormat.APP_OPEN,
) {
    /**
     * The one place that decides which IDs a call uses, in the order to try them. Null means no ad, because the first
     * ID is empty on purpose. The list is empty when a wrong ID was passed and there is no other, which counts as a
     * failed load.
     *
     * A passed ID decides alone, so nothing in here can replace it or switch it off.
     */
    fun idsToTry(format: AdFormat, spot: AdSpot): List<String>? {
        val passed = spot.adId?.let(::cleanAdUnitId)
        val first = if (spot.adId == null) idFor(format, spot.screen) else passed
        if (first?.isEmpty() == true) return null
        // Compared before the swap for test IDs, so a debug build tries twice like a release build.
        val fallback = spot.fallbackAdId?.let(::cleanAdUnitId)?.takeIf { it.isNotEmpty() && it != first }
        return listOfNotNull(
            if (passed == null) first else passed.orTestId(format),
            fallback?.orTestId(format),
        )
    }

    /** The ID for a call without one. "" means no ad. */
    fun idFor(format: AdFormat, screen: String? = null): String {
        val commonId = if (format in remotelyOff) "" else screenIds.find(screen, format) ?: ids[format].orEmpty()
        return remoteScreenIds.find(screen, format) ?: commonId
    }

    private fun String.orTestId(format: AdFormat): String = if (useTestIds) TestAdIds.forFormat(format) else this

    private fun Map<String, Map<AdFormat, String>>.find(screen: String?, format: AdFormat): String? =
        screen?.let { this[it]?.get(format) }
}

/**
 * Remote Config can change all of these.
 *
 * @param interstitialEveryActions 0 switches this condition off, but at most one per two actions stays (AdMob's rule).
 * @param interstitialGapSeconds 0 switches this condition off, but never back to back stays (AdMob's rule).
 * @param loadTimeoutSeconds the longest wait of `loadAndShow()`.
 * @param appOpenMinAwaySeconds no app open ad on return when the user was away for less than this.
 */
data class AdLimits(
    val interstitialEveryActions: Int = 3,
    val interstitialGapSeconds: Int = 60,
    val interstitialSessionLimit: Int = 5,
    val loadTimeoutSeconds: Int = 8,
    val appOpenMinAwaySeconds: Int = 30,
) {
    internal val interstitialGapMs get() = interstitialGapSeconds * SECOND_MS
    internal val loadTimeoutMs get() = loadTimeoutSeconds * SECOND_MS
    internal val appOpenMinAwayMs get() = appOpenMinAwaySeconds * SECOND_MS

    /** Keeps a typing mistake in Remote Config from flooding users with ads or making them wait for minutes. */
    internal fun clamped() = AdLimits(
        interstitialEveryActions = interstitialEveryActions.coerceIn(0, MAX_COUNT),
        interstitialGapSeconds = interstitialGapSeconds.coerceIn(0, HOUR_SECONDS),
        interstitialSessionLimit = interstitialSessionLimit.coerceIn(0, MAX_COUNT),
        loadTimeoutSeconds = loadTimeoutSeconds.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS),
        appOpenMinAwaySeconds = appOpenMinAwaySeconds.coerceIn(0, HOUR_SECONDS),
    )
}

private const val SECOND_MS = 1_000L
private const val MAX_COUNT = 50
private const val HOUR_SECONDS = 3_600
private const val MIN_TIMEOUT_SECONDS = 3
private const val MAX_TIMEOUT_SECONDS = 15
