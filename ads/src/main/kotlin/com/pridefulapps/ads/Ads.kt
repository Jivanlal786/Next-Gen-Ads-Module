package com.pridefulapps.ads

import android.app.Activity
import android.app.Application
import android.util.Log
import androidx.activity.ComponentActivity
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.MainThread

/**
 * Entry point. Call [init] in `Application.onCreate()` and [SplashAdManager.start] in the splash Activity, or [start]
 * if you have none. After that every ad is one line: [BannerAdManager], [NativeAdManager], [InterstitialAdManager],
 * [RewardedAdManager], [RewardedInterstitialAdManager], [AppOpenAdManager].
 */
object Ads {

    @Volatile
    internal var core: AdsCore? = null
        private set

    /** True when ads are removed. Give premium users the reward of a rewarded ad for free. */
    val isPremium: Boolean get() = core?.state?.isPremium ?: false

    /** Show a "Privacy options" item in your settings screen when this is true. */
    val isPrivacyOptionsRequired: Boolean get() = core?.consent?.isPrivacyOptionsRequired ?: false

    /**
     * Reads the saved state and Remote Config, and starts the ads SDK if the user allowed ads on the last launch. All
     * of that runs in the background. On the very first launch the SDK starts right after the consent form.
     */
    fun init(application: Application, setup: AdsSetup) = MainThread.run {
        if (core == null) core = AdsCore(application, setup)
    }

    /**
     * Shows the consent form if the user needs one, then starts the ads SDK.
     * [onReady] runs once consent is settled, on the current instance of the Activity.
     */
    fun <T : ComponentActivity> start(activity: T, onReady: T.() -> Unit = {}) = MainThread.run {
        withCore("start") { core ->
            val hostId = core.hosts.idOf(activity)
            core.start(hostId) {
                core.hosts.deliver(hostId) { current ->
                    if (!current.isFinishing) activity.javaClass.castOrNull(current)?.onReady()
                }
            }
        } ?: activity.onReady()
    }

    /** Call with your billing result. Removes ads at once and is remembered for the next launch. */
    fun setPremium(premium: Boolean) = MainThread.run {
        withCore("setPremium") { it.setPremium(premium) }
    }

    fun showPrivacyOptions(activity: Activity) = MainThread.run {
        withCore("showPrivacyOptions") { core ->
            core.consent.showPrivacyOptions(activity, core.consentStart::onSettled)
        }
    }

    /** Null, with a log line, when [init] was forgotten. */
    internal fun <T : Any> withCore(what: String, block: (AdsCore) -> T): T? {
        val current = core
        if (current == null) Log.e("PridefulAds", "$what: call Ads.init() in your Application class first")
        return current?.let(block)
    }
}

internal fun <T : Any> Class<T>.castOrNull(value: Any): T? = if (isInstance(value)) cast(value) else null
