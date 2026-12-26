package com.pridefulapps.ads.inline

import android.app.Activity
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import kotlin.math.roundToInt

/** Where an ad goes. [owner] is the Activity, or the view of a Fragment. */
internal class InlinePlace(
    val activity: Activity,
    val container: FrameLayout,
    val owner: LifecycleOwner,
    val isSkipped: () -> Boolean,
) {
    private val density get() = activity.resources.displayMetrics.density

    /** Zero until the first layout. */
    val fullWidthDp: Int get() = (container.width / density).roundToInt()

    /** The smaller screen side, so the same banner fits in portrait and in landscape. */
    val adWidthDp: Int
        get() {
            val smallestSideDp = activity.resources.configuration.smallestScreenWidthDp
            val containerDp = ((container.width - container.paddingLeft - container.paddingRight) / density).toInt()
            return if (containerDp > 0) minOf(containerDp, smallestSideDp) else smallestSideDp
        }

    fun toDp(px: Int): Int = (px / density).roundToInt()

    /** Holds the space while the ad loads, so the page doesn't jump under the user's finger. */
    fun open(heightPx: Int) {
        container.minimumHeight = heightPx
        container.isVisible = true
    }

    fun clear() {
        container.removeAllViews()
        container.minimumHeight = 0
    }

    fun close() {
        clear()
        container.isVisible = false
    }
}
