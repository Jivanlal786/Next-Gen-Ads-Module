package com.pridefulapps.ads.nativead

import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.Cancellable
import com.pridefulapps.ads.policy.AdClock

/**
 * Decides when a clicked native ad is replaced. One click gives at most one request, and only once the user is back
 * and sees the ad again. Main thread only.
 */
internal class ClickReload(
    private val clock: AdClock,
    private val scheduler: AdScheduler,
    private val isEnabled: () -> Boolean,
    private val isAdSeen: () -> Boolean,
    private val load: () -> Unit,
) {
    private var isClicked = false
    private var lastRequestAtMs = 0L
    private var timer: Cancellable? = null

    /** True while the new ad is on its way. The old one is still on screen. */
    var isLoading = false
        private set

    val isWaiting: Boolean get() = isClicked && !isLoading

    /** The click itself changes nothing, so no other ad slips under the user's finger. */
    fun onClicked() {
        if (isEnabled()) isClicked = true
    }

    /** Call when the user may be looking at the ad again. */
    fun tryNow() {
        if (!isWaiting || !isEnabled() || !isAdSeen()) return
        timer?.cancel()
        val waitMs = MIN_AGE_MS - (clock.elapsedMs() - lastRequestAtMs)
        if (waitMs > 0) {
            timer = scheduler.schedule(waitMs, ::tryNow)
            return
        }
        isClicked = false
        isLoading = true
        load()
    }

    /** A new ad is in place, whatever it was loaded for. */
    fun onLoaded() {
        reset()
        lastRequestAtMs = clock.elapsedMs()
    }

    /** The old ad stays. It is replaced only after another click. */
    fun onFailed() {
        isLoading = false
        lastRequestAtMs = clock.elapsedMs()
    }

    fun reset() {
        timer?.cancel()
        timer = null
        isClicked = false
        isLoading = false
    }

    internal companion object {
        /** AdMob's guidance: an ad stays for 60 seconds or longer, and no new request comes sooner. */
        const val MIN_AGE_MS = 60_000L
    }
}
