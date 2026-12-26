package com.pridefulapps.ads.core

import android.util.Log
import kotlinx.coroutines.CancellationException

/**
 * Boundary to Google's SDKs. An exception they throw is reported and handled as "no ad",
 * so it can't take the app down. Exceptions from the app's own callbacks are not caught here.
 */
internal class AdsErrors(private val verbose: Boolean, private val onError: (Throwable) -> Unit) {

    inline fun <T> guard(what: String, block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        report(what, e)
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
