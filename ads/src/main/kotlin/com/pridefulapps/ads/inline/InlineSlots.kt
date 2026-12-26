package com.pridefulapps.ads.inline

import android.app.Activity

/** Every banner and native ad place that has a container now, on all screens. Main thread only. */
internal class InlineSlots {
    private val slots = mutableSetOf<InlineAdSlot>()

    fun set(slot: InlineAdSlot, isInUse: Boolean) {
        if (isInUse) slots += slot else slots -= slot
    }

    fun isAnySeenOn(activity: Activity): Boolean = slots.any { it.isSeenOn(activity) }

    /** The Welcome back screen opened or closed. */
    fun update() = slots.toList().forEach { it.onScreenChanged() }
}
