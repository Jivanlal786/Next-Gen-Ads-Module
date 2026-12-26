package com.pridefulapps.ads.core

import android.os.Handler
import android.os.Looper

/** The SDK calls back on background threads; everything in this module runs on the main thread. */
internal object MainThread {
    private val handler = Handler(Looper.getMainLooper())

    fun post(action: () -> Unit) {
        handler.post(action)
    }

    /** Runs now when already on the main thread, so a call from a background thread is safe too. */
    fun run(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else post(action)
    }
}
