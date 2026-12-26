package com.pridefulapps.ads

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.showsNoAds
import com.pridefulapps.ads.fullscreen.SplashCall

/**
 * The IDs for the ad on the splash screen. An empty ID means no ad and the next screen at once. Null means the ID from
 * the setup or from `ads_config`. A fallback is tried once when the first ID fails to load.
 */
data class SplashAdIds(
    val appOpen: String? = null,
    val appOpenFallback: String? = null,
    val interstitial: String? = null,
    val interstitialFallback: String? = null,
) {
    internal fun spotFor(format: AdFormat, screen: String): AdSpot =
        if (format == AdFormat.INTERSTITIAL) {
            AdSpot(screen, interstitial, interstitialFallback, isSplash = true)
        } else {
            AdSpot(screen, appOpen, appOpenFallback, isSplash = true)
        }
}

/**
 * The splash screen in one line: consent form, Remote Config, ads SDK, one ad, next screen.
 *
 * `splash_ad_type` in `ads_config` picks the ad: `AOS` for app open, `IS` for interstitial. Without it, app open.
 *
 * **Use app open.** AdMob's policy says not to place interstitial ads on app load. `IS` can cost you the ads of the
 * app.
 */
object SplashAdManager {

    /**
     * Call it in `onCreate()`, after `setContentView()`. The user waits 8 seconds at most, not counting the consent
     * form. Back and Home put the app in the background, and it goes on from there when the user returns.
     *
     * @param screen the name for the Firebase events, and for IDs under `screens` in `ads_config`.
     * @param ids runs after Remote Config was fetched, so you can read your own IDs from it here.
     * @param next runs once, on the splash screen in front, with or without an ad. Open your next screen and call
     * `finish()`.
     */
    fun <T : ComponentActivity> start(
        activity: T,
        screen: String = "splash",
        ids: () -> SplashAdIds = { SplashAdIds() },
        next: T.(AdResult) -> Unit,
    ) = MainThread.run {
        if (activity.showsNoAds()) return@run activity.next(AdResult.NotShown(NotShownReason.SCREEN_SKIPPED))
        Ads.withCore("SplashAdManager") { core ->
            val hostId = core.hosts.idOf(activity)
            if (core.splash.isFinished(hostId)) return@withCore
            val back = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    activity.moveTaskToBack(true)
                }
            }
            activity.onBackPressedDispatcher.addCallback(activity, back)
            val noIds = SplashAdIds(appOpen = "", interstitial = "")
            val safeIds = { core.errors.guard("Splash ad IDs") { ids() } ?: noIds }
            core.splash.start(
                hostId,
                SplashCall(screen, safeIds) { current, result ->
                    back.remove()
                    core.errors.debug("Splash: $result")
                    if (!current.isFinishing) activity.javaClass.castOrNull(current)?.next(result)
                },
            )
        } ?: activity.next(AdResult.NotShown(NotShownReason.NOT_INITIALIZED))
    }
}
