package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.analytics.AdRevenue
import com.pridefulapps.ads.core.AdLoadError

/** Events of one shown ad. The source calls these on the main thread. */
internal interface FullScreenAdEvents {
    fun onShown()
    fun onImpression()
    fun onClicked()
    fun onPaid(revenue: AdRevenue)
    fun onRewarded(type: String, amount: Int)
    fun onFailedToShow(code: String)
    fun onDismissed()
}

/** A loaded ad that has not been shown yet. [S] is the screen type, an Activity in the app. */
internal interface LoadedAd<S> {
    val adUnitId: String
    val loadedAtMs: Long
    fun show(screen: S, events: FullScreenAdEvents)
    fun destroy()
}

/** One full-screen format of the SDK. Callbacks arrive on the main thread. */
internal interface FullScreenAdSource<S> {
    fun startPreload(adUnitId: String, onLoaded: () -> Unit, onFailed: (AdLoadError) -> Unit)
    fun stopPreload(adUnitId: String)
    fun isPreloaded(adUnitId: String): Boolean
    fun pollPreloaded(adUnitId: String): LoadedAd<S>?
    fun load(adUnitId: String, onLoaded: (LoadedAd<S>) -> Unit, onFailed: (AdLoadError) -> Unit)
}

/** Dialogs around a full-screen ad. Showing again for the same screen updates the open dialog. */
internal interface AdDialogs<S> {
    /** With [onCancel] the dialog has a Cancel button. */
    fun showLoading(screen: S, onCancel: (() -> Unit)?)
    fun showIntro(screen: S, rewardText: String, secondsLeft: Int, onSkip: () -> Unit)
    fun hide()
}
