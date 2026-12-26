package com.pridefulapps.ads.fullscreen

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.Ads
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.castOrNull
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdsCore
import com.pridefulapps.ads.core.MainThread
import com.pridefulapps.ads.core.isNoAds
import com.pridefulapps.ads.core.showsNoAds

internal class AdCall(
    val format: AdFormat,
    val spot: AdSpot,
    val waitForLoad: Boolean,
    val rewardText: String = "",
)

internal fun <T : ComponentActivity> launch(activity: T, call: AdCall, onDone: T.(AdResult) -> Unit) = MainThread.run {
    val blocked = blockFor(activity, isNoAds = activity.showsNoAds())
    if (blocked != null) return@run activity.onDone(AdResult.NotShown(blocked))
    Ads.withCore(call.format.key) { core ->
        core.startFullScreen(activity, call) { current, result ->
            activity.javaClass.castOrNull(current)?.onDone(result)
        }
    }
}

internal fun <F : Fragment> launch(fragment: F, call: AdCall, onDone: F.(AdResult) -> Unit) = MainThread.run {
    val activity = fragment.activity ?: return@run
    val blocked = blockFor(activity, isNoAds = fragment.isNoAds())
    if (blocked != null) return@run fragment.onDone(AdResult.NotShown(blocked))
    val type = fragment.javaClass
    val tag = fragment.tag
    val containerId = fragment.id
    Ads.withCore(call.format.key) { core ->
        core.startFullScreen(activity, call) { current, result ->
            val target = if (fragment.isAdded) {
                fragment
            } else {
                // The Activity was recreated, and its fragments with it.
                (current as? FragmentActivity)?.supportFragmentManager
                    ?.findDeep { it.javaClass == type && it.tag == tag && it.id == containerId }
                    ?.let(type::castOrNull)
            }
            target?.onDone(result)
        }
    }
}

/** Cases that need no waiting: the callback runs right away, even if the screen is on its way out. */
private fun blockFor(activity: Activity, isNoAds: Boolean): NotShownReason? = when {
    Ads.core == null -> NotShownReason.NOT_INITIALIZED
    activity.isFinishing || activity.isDestroyed -> NotShownReason.SCREEN_CLOSED
    isNoAds -> NotShownReason.SCREEN_SKIPPED
    else -> null
}

private fun AdsCore.startFullScreen(activity: Activity, call: AdCall, onDone: (Activity, AdResult) -> Unit) {
    warnIfBroken(call.spot)
    val hostId = hosts.idOf(activity)
    fullScreen.start(
        FullScreenCall(call.format, hostId, call.waitForLoad, call.spot, call.rewardText) { result ->
            errors.debug("${call.format.key} on ${call.spot.screen}: $result")
            hosts.deliver(hostId) { current -> if (!current.isFinishing) onDone(current, result) }
        },
    )
}

private fun FragmentManager.findDeep(matches: (Fragment) -> Boolean): Fragment? {
    for (fragment in fragments) {
        if (matches(fragment)) return fragment
        // childFragmentManager throws on a fragment that is not attached.
        if (fragment.isAdded) fragment.childFragmentManager.findDeep(matches)?.let { return it }
    }
    return null
}
