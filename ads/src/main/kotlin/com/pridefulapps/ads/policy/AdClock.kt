package com.pridefulapps.ads.policy

import android.os.SystemClock

internal fun interface AdClock {
    /** Milliseconds that a change of the phone's clock can't affect. */
    fun elapsedMs(): Long
}

internal object SystemAdClock : AdClock {
    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
}
