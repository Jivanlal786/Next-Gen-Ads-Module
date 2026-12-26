package com.pridefulapps.ads.fullscreen

import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.common.Ad
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.PreloadCallback
import com.google.android.libraries.ads.mobile.sdk.common.PreloadConfiguration
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardItem
import com.pridefulapps.ads.core.AdLoadError
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.revenueOf
import com.pridefulapps.ads.core.toAdLoadError
import com.pridefulapps.ads.policy.AdClock

/** The static SDK functions of one format. The SDK has no common type for them. */
internal class SdkCalls<A : Ad>(
    val load: (AdRequest, AdLoadCallback<A>) -> Unit,
    val startPreload: (String, PreloadConfiguration, PreloadCallback) -> Boolean,
    val stopPreload: (String) -> Boolean,
    val isPreloaded: (String) -> Boolean,
    val poll: (String) -> A?,
    val show: (A, Activity, AdEventCallback, onReward: (RewardItem) -> Unit) -> Unit,
)

internal class SdkFullScreenSource<A : Ad>(
    private val sdk: SdkCalls<A>,
    private val errors: AdsErrors,
    private val clock: AdClock,
) : FullScreenAdSource<Activity> {

    override fun startPreload(adUnitId: String, onLoaded: () -> Unit, onFailed: (AdLoadError) -> Unit) {
        val callback = object : PreloadCallback {
            // The SDK forbids start() and pollAd() in here. It retries and refills by itself.
            override fun onAdPreloaded(preloadId: String, responseInfo: ResponseInfo) = MainThread.post(onLoaded)

            override fun onAdFailedToPreload(preloadId: String, adError: LoadAdError) =
                MainThread.post { onFailed(adError.toAdLoadError()) }
        }
        errors.guard("Preload start") {
            sdk.startPreload(adUnitId, PreloadConfiguration(AdRequest.Builder(adUnitId).build(), BUFFER_SIZE), callback)
        }
    }

    override fun stopPreload(adUnitId: String) {
        errors.guard("Preload stop") { sdk.stopPreload(adUnitId) }
    }

    override fun isPreloaded(adUnitId: String): Boolean =
        errors.guard("Preload check") { sdk.isPreloaded(adUnitId) } ?: false

    override fun pollPreloaded(adUnitId: String): LoadedAd<Activity>? =
        errors.guard("Preload poll") { sdk.poll(adUnitId) }?.let { SdkLoadedAd(it, adUnitId) }

    override fun load(adUnitId: String, onLoaded: (LoadedAd<Activity>) -> Unit, onFailed: (AdLoadError) -> Unit) {
        val callback = object : AdLoadCallback<A> {
            override fun onAdLoaded(ad: A) = MainThread.post { onLoaded(SdkLoadedAd(ad, adUnitId)) }
            override fun onAdFailedToLoad(adError: LoadAdError) = MainThread.post { onFailed(adError.toAdLoadError()) }
        }
        errors.guard("Ad load") { sdk.load(AdRequest.Builder(adUnitId).build(), callback) }
            ?: MainThread.post { onFailed(AdLoadError("exception", isTransient = false)) }
    }

    private inner class SdkLoadedAd(private val ad: A, override val adUnitId: String) : LoadedAd<Activity> {

        override val loadedAtMs: Long = clock.elapsedMs()

        override fun show(screen: Activity, events: FullScreenAdEvents) {
            val callback = object : AdEventCallback {
                override fun onAdShowedFullScreenContent() = MainThread.post(events::onShown)
                override fun onAdImpression() = MainThread.post(events::onImpression)
                override fun onAdClicked() = MainThread.post(events::onClicked)
                override fun onAdDismissedFullScreenContent() = MainThread.post(events::onDismissed)
                override fun onAdPaid(value: AdValue) {
                    val revenue = ad.revenueOf(value)
                    MainThread.post { events.onPaid(revenue) }
                }

                override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) =
                    MainThread.post { events.onFailedToShow(fullScreenContentError.code.name.lowercase()) }
            }
            errors.guard("Ad show") {
                sdk.show(ad, screen, callback) { reward ->
                    MainThread.post { events.onRewarded(reward.type, reward.amount) }
                }
            } ?: MainThread.post { events.onFailedToShow("exception") }
        }

        override fun destroy() {
            errors.guard("Ad destroy") { ad.destroy() }
        }
    }

    private companion object {
        /** One waiting ad per format. More would sit unused and lower the show rate. */
        const val BUFFER_SIZE = 1
    }
}
