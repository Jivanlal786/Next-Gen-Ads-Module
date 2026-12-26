package com.pridefulapps.ads.core

import android.util.Log
import kotlinx.coroutines.CancellationException

/**
 * Boundary to Google's SDKs. An exception they throw is reported and handled as "no ad",
 * so it can't take the app down. Exceptions from the app's own callbacks are not caught here.
 */
internal class AdsErrors(private val verbose: Boolean, private val onError: (Throwable) -> Unit) {

    /** Google documents no list of what its SDKs may throw. Errors like a full memory still get through. */
    inline fun <T> guard(what: String, block: () -> T): T? = runCatching(block).getOrElse { error ->
        if (error !is Exception || error is CancellationException) throw error
        report(what, error)
        null
    }

    fun report(what: String, error: Throwable) {
        Log.w(TAG, "$what failed", error)
        onError(error)
    }

    fun warn(message: String) {
        Log.w(TAG, message)
    }

    fun debug(message: String) {
        if (verbose) Log.d(TAG, message)
    }

    private companion object {
        const val TAG = "PridefulAds"
    }
}
