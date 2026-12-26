package com.pridefulapps.ads

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.core.net.toUri

/**
 * Opens a web page, e.g. your privacy policy. No app open ad greets the user on the way back.
 * Returns false when the phone has no app for it, so you can tell the user.
 */
fun Ads.openLink(activity: Activity, url: String): Boolean =
    openOutside(activity, Intent(Intent.ACTION_VIEW, url.toUri()))

/** The same for any screen outside your app: share, rate, mail, phone, settings, a UPI app. */
fun Ads.openOutside(activity: Activity, intent: Intent): Boolean = try {
    activity.startActivity(intent)
    // Only now: if nothing opened, the flag would hit a later return. The screen pauses after this call, not in it.
    AppOpenAdManager.skipNextReturn()
    true
} catch (e: ActivityNotFoundException) {
    notOpened(intent, e)
} catch (e: SecurityException) {
    // Some apps don't let others open their screen.
    notOpened(intent, e)
}

private fun notOpened(intent: Intent, error: RuntimeException): Boolean {
    // Not the whole intent or message: a phone number or address in them has no place in the log.
    Ads.core?.errors?.warn("Could not open ${intent.action}: ${error.javaClass.simpleName}")
    return false
}

/** Instead of `launch()` for the camera, a file picker or another app that gives a result back. */
fun <I> ActivityResultLauncher<I>.launchOutside(input: I) {
    launch(input)
    AppOpenAdManager.skipNextReturn()
}
