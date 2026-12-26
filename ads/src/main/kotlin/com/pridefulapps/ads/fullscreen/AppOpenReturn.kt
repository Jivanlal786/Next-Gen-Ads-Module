package com.pridefulapps.ads.fullscreen

import android.app.Activity
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.showsNoAppOpenAds
import com.pridefulapps.ads.policy.ReturnVisit
import com.pridefulapps.ads.policy.block

/** The app open ad for users who come back to the app. Main thread only. */
internal class AppOpenReturn(private val core: AdsCore, private val hasWelcomeBackScreen: Boolean) {

    private class Settings(val excluded: Set<Class<out Activity>>, val spot: AdSpot)

    /** What was known when the app came to the front, until the screen is ready for an ad. */
    private class Pending(val hostId: String, val visit: ReturnVisit)

    private val welcomeBack = WelcomeBackScreen()
    private var settings: Settings? = null
    private var isColdStart = true
    private var pending: Pending? = null

    /** Screens that were opened new and have not been in front yet. */
    private val newScreens = mutableSetOf<String>()

    fun enable(excluded: Set<Class<out Activity>>, spot: AdSpot) {
        core.warnIfBroken(spot)
        settings = Settings(excluded, spot)
        core.fullScreen.preload(AdFormat.APP_OPEN, spot)
    }

    fun isCovered(activity: Activity): Boolean = welcomeBack.isCovering(core.hosts.idOf(activity))

    fun onNewScreen(hostId: String) {
        newScreens += hostId
    }

    fun onScreenDestroyed(activity: Activity, hostId: String) {
        welcomeBack.onDestroyed(activity)
        newScreens -= hostId
    }

    fun onForeground() {
        val leftThroughApp = core.state.returnSkip.consume()
        val coldStart = isColdStart.also { isColdStart = false }
        val activity = core.hosts.lastStarted ?: return
        val hostId = core.hosts.idOf(activity)
        val visit = ReturnVisit(
            isColdStart = coldStart,
            leftThroughApp = leftThroughApp,
            awayMs = core.state.lastAwayMs,
            isNewScreen = hostId in newScreens,
            isOwnScreen = core.ownScreens.isOwn(activity.javaClass.name),
        )
        // Fragments and banners are only ready when the screen has settled, so the rest is checked there.
        pending = Pending(hostId, visit).takeIf { settings != null }
    }

    fun onScreenSettled(hostId: String) {
        newScreens -= hostId
        val last = pending
        pending = null
        // Another screen came up first, e.g. a payment screen that closed itself. Then better no ad.
        if (last?.hostId == hostId && core.hosts.isResumed(hostId)) show(hostId, last.visit)
    }

    private fun show(hostId: String, atForeground: ReturnVisit) {
        val settings = settings
        val activity = core.hosts.find(hostId)
        if (settings == null || activity == null || !mayShow(activity, hostId, atForeground, settings)) return
        if (hasWelcomeBackScreen) {
            welcomeBack.show(activity, hostId)
            core.inlineSlots.update()
        }
        core.fullScreen.start(
            FullScreenCall(AdFormat.APP_OPEN, hostId, waitForLoad = false, settings.spot) {
                welcomeBack.hide()
                core.inlineSlots.update()
            },
        )
    }

    private fun mayShow(activity: Activity, hostId: String, atForeground: ReturnVisit, settings: Settings): Boolean {
        val isExcluded = activity.javaClass in settings.excluded || activity.showsNoAppOpenAds()
        val visit = atForeground.copy(
            isConsentRunning = core.isConsentRunning,
            isMarked = isExcluded || core.splash.isSplash(hostId),
            hasVisibleAd = core.inlineSlots.isAnySeenOn(activity),
            isAnotherAdOpen = core.fullScreen.isBusy,
        )
        val block = visit.block(core.config.limits.appOpenMinAwayMs, hasWelcomeBackScreen)
        if (block != null) core.errors.debug("No app open ad on return: $block (${activity.javaClass.name})")
        // Checked before the cover goes up, so it never flashes without an ad behind it.
        return block == null &&
            core.guard.showBlock(AdFormat.APP_OPEN, settings.spot) == null &&
            core.fullScreen.isReady(AdFormat.APP_OPEN, settings.spot)
    }
}
