package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.HostTracker

/** The loading dialog and the countdown before a rewarded interstitial. */
internal class RequestDialogs<S : Any>(
    private val hosts: HostTracker<S>,
    private val dialogs: AdDialogs<S>,
    private val scheduler: AdScheduler,
    private val onSkipped: (FullScreenRequest<S>) -> Unit,
) {
    fun showLoading(request: FullScreenRequest<S>) {
        // The splash screen behind the ad already is the loading screen.
        if (request.call.format == AdFormat.APP_OPEN || request.call.spot.isSplash) return
        // Nobody should have to wait for an ad they asked for themselves.
        val onCancel = { onSkipped(request) }.takeIf { request.isRewarded }
        resumedScreen(request)?.let { dialogs.showLoading(it, onCancel) }
    }

    fun showIntro(request: FullScreenRequest<S>) {
        resumedScreen(request)?.let { screen ->
            dialogs.showIntro(screen, request.call.rewardText, request.secondsLeft) { onSkipped(request) }
        }
    }

    /** Counts down, then runs [onOver] with the ad. */
    fun runIntro(request: FullScreenRequest<S>, onOver: (LoadedAd<S>) -> Unit) {
        showIntro(request)
        request.timer = scheduler.schedule(SECOND_MS) {
            // Time off screen doesn't count: AdMob wants the user to have time to skip.
            if (hosts.isResumed(request.call.hostId)) request.secondsLeft--
            val ad = request.ad
            when {
                request.phase != RequestPhase.INTRO || ad == null -> Unit
                request.secondsLeft > 0 -> runIntro(request, onOver)
                else -> {
                    hide()
                    onOver(ad)
                }
            }
        }
    }

    fun hide() = dialogs.hide()

    private fun resumedScreen(request: FullScreenRequest<S>): S? =
        hosts.find(request.call.hostId)?.takeIf { hosts.isResumed(request.call.hostId) }

    private companion object {
        const val SECOND_MS = 1_000L
    }
}
