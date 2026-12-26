package com.pridefulapps.ads.policy

import com.pridefulapps.ads.AdFormat

/** Counters behind the limits. Main thread only. */
internal class AdsState(private val store: AdsStore, private val clock: AdClock) {

    private var saved = SavedAdsState()
    private var premiumSetByApp: Boolean? = null
    private var isLaunchCounted = false
    private var backgroundedAtMs: Long? = null

    private var isAppOpenSkipped = false
    private var pausedSinceSkip = false

    var isLoaded = false
        private set

    var sessionStartedAtMs: Long = clock.elapsedMs()
        private set

    var lastFullScreenClosedAtMs: Long? = null
        private set

    var actionsSinceInterstitial = 0
        private set

    var interstitialsThisSession = 0
        private set

    var collapsibleUsed = false
        private set

    /** How long the last trip out of the app took. */
    var lastAwayMs = 0L
        private set

    val isPremium: Boolean get() = premiumSetByApp ?: saved.premium
    val isFirstLaunch: Boolean get() = saved.launches <= 1

    fun restore(fromDisk: SavedAdsState) {
        saved = fromDisk.copy(
            premium = premiumSetByApp ?: fromDisk.premium,
            launches = fromDisk.launches + if (isLaunchCounted) 1 else 0,
        )
        isLoaded = true
        if (saved != fromDisk) store.save(saved)
    }

    fun setPremium(premium: Boolean) {
        premiumSetByApp = premium
        update(saved.copy(premium = premium))
    }

    /**
     * Call when the user sees the app for the first time in this process.
     * A push or a worker also starts the process, but nobody saw the app then.
     */
    fun recordLaunch() {
        if (isLaunchCounted) return
        isLaunchCounted = true
        if (isLoaded) update(saved.copy(launches = saved.launches + 1))
    }

    /** Good enough to start the SDK early on the next launch. Ads still wait for the real answer from Google's form. */
    val hadConsent: Boolean get() = saved.hadConsent

    fun recordConsent(isGiven: Boolean) = update(saved.copy(hadConsent = isGiven))

    fun recordAction() {
        actionsSinceInterstitial++
    }

    fun recordShown(format: AdFormat) {
        if (format != AdFormat.INTERSTITIAL) return
        actionsSinceInterstitial = 0
        interstitialsThisSession++
    }

    fun recordFullScreenClosed() {
        lastFullScreenClosedAtMs = clock.elapsedMs()
    }

    fun recordCollapsibleShown() {
        collapsibleUsed = true
    }

    fun onBackground() {
        backgroundedAtMs = clock.elapsedMs()
    }

    /** Returns true when the user was away long enough for a new session to begin. */
    fun onForeground(): Boolean {
        lastAwayMs = clock.elapsedMs() - (backgroundedAtMs ?: return false)
        backgroundedAtMs = null
        if (lastAwayMs < SESSION_TIMEOUT_MS) return false
        sessionStartedAtMs = clock.elapsedMs()
        actionsSinceInterstitial = 0
        interstitialsThisSession = 0
        collapsibleUsed = false
        return true
    }

    // region App open ads after a trip that began in the app

    /** The next return comes from an ad, a link, share or the camera, so no ad should greet the user. */
    fun skipNextAppOpen() {
        isAppOpenSkipped = true
        pausedSinceSkip = false
    }

    fun consumeAppOpenSkip(): Boolean = isAppOpenSkipped.also { isAppOpenSkipped = false }

    fun onScreenPaused() {
        pausedSinceSkip = true
    }

    /** The user is back without having left the app, e.g. closed the share sheet. The skip must not hit a later return. */
    fun onScreenBack() {
        if (pausedSinceSkip) isAppOpenSkipped = false
    }

    // endregion

    private fun update(state: SavedAdsState) {
        // Before restore() a save would overwrite what is on disk; restore() picks up the change instead.
        if (!isLoaded || state == saved) return
        saved = state
        store.save(state)
    }

    internal companion object {
        const val SESSION_TIMEOUT_MS = 30 * 60 * 1_000L
    }
}
