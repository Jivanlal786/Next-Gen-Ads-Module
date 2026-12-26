package com.pridefulapps.ads.policy

/**
 * Keeps the app open ad away after a trip that began in the app: the user left through an ad, a link, share or the
 * camera, so no ad should greet them.
 */
internal class ReturnSkip {
    private var isSkipped = false
    private var pausedSince = false

    fun skipNext() {
        isSkipped = true
        pausedSince = false
    }

    fun consume(): Boolean = isSkipped.also { isSkipped = false }

    fun onScreenPaused() {
        pausedSince = true
    }

    /**
     * The user is back without having left the app, e.g. closed the share sheet. The skip must not hit a later return.
     */
    fun onScreenBack() {
        if (pausedSince) isSkipped = false
    }
}
