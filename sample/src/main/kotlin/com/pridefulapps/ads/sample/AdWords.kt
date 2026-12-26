package com.pridefulapps.ads.sample

import android.content.Context
import android.widget.FrameLayout
import androidx.core.view.isEmpty
import androidx.core.view.isGone
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.NotShownReason
import kotlin.math.roundToInt

/** What happened to a full-screen ad, in words for the test screen. */
internal fun Context.describe(result: AdResult): String = when (result) {
    AdResult.Closed -> getString(R.string.test_result_closed)
    is AdResult.Rewarded -> getString(R.string.test_result_rewarded, result.amount, result.type)
    is AdResult.NotShown ->
        getString(R.string.test_result_not_shown, result.reason.name, getString(explanationOf(result.reason)))
}

private fun explanationOf(reason: NotShownReason): Int = explanations[reason] ?: R.string.test_reason_other

private val explanations = mapOf(
    NotShownReason.NOT_ENOUGH_ACTIONS to R.string.test_reason_actions,
    NotShownReason.TOO_SOON to R.string.test_reason_too_soon,
    NotShownReason.SESSION_LIMIT to R.string.test_reason_session,
    NotShownReason.FIRST_LAUNCH to R.string.test_reason_first_launch,
    NotShownReason.NOT_LOADED to R.string.test_reason_not_loaded,
    NotShownReason.EMPTY_ID to R.string.test_reason_empty_id,
    NotShownReason.NOT_READY to R.string.test_reason_not_ready,
    NotShownReason.NO_CONSENT to R.string.test_reason_no_consent,
    NotShownReason.PREMIUM to R.string.test_reason_premium,
    NotShownReason.OFFLINE to R.string.test_reason_offline,
)

/** What is in the container of a banner or native ad now. */
internal fun FrameLayout.describeAd(): String {
    val density = resources.displayMetrics.density
    return when {
        isGone -> context.getString(R.string.test_state_closed)
        isEmpty() -> context.getString(R.string.test_state_waiting)
        else -> context.getString(
            R.string.test_state_shown,
            (width / density).roundToInt(),
            (height / density).roundToInt(),
        )
    }
}
