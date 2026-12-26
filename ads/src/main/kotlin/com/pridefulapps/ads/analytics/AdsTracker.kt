package com.pridefulapps.ads.analytics

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.analytics.logEvent
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.core.AdsErrors

internal data class AdRevenue(
    val valueMicros: Long,
    val currency: String,
    val precision: String,
    val source: String,
)

/**
 * Our own events. Names start with "ads_" on purpose: AdMob logs ad_impression, ad_click and ad_reward
 * by itself for linked apps, and sending those again would count revenue twice.
 */
internal sealed class AdEvent(val name: String, val params: Map<String, Any>) {
    class Loaded : AdEvent("ads_load", emptyMap())
    class LoadFailed(code: String) : AdEvent("ads_load_fail", mapOf("error_code" to code))
    class Shown : AdEvent("ads_show", emptyMap())
    class ShowFailed(code: String) : AdEvent("ads_show_fail", mapOf("error_code" to code))
    class Clicked : AdEvent("ads_click", emptyMap())
    class Closed : AdEvent("ads_close", emptyMap())

    /** The splash screen went on without an ad. */
    class SplashSkipped(reason: NotShownReason) : AdEvent("ads_splash_skip", mapOf("reason" to reason.name.lowercase()))
    class Rewarded(type: String, amount: Int) :
        AdEvent("ads_reward", mapOf("reward_type" to type, "reward_amount" to amount.toLong()))

    /** Not named "value" and "currency", because Firebase would add those to the app's total revenue. */
    class Paid(revenue: AdRevenue) : AdEvent(
        "ads_revenue",
        mapOf(
            "revenue" to revenue.valueMicros / MICROS,
            "revenue_currency" to revenue.currency,
            "revenue_precision" to revenue.precision,
            "ad_source" to revenue.source,
        ),
    )
}

internal fun interface AdsTracker {
    fun track(ad: AdInfo, event: AdEvent)
}

private const val MAX_VALUE_LENGTH = 100
private const val MICROS = 1_000_000.0

/** Everything an event says, as it goes to Firebase. */
internal fun eventParams(ad: AdInfo, event: AdEvent): Map<String, Any> = buildMap {
    put("ad_type", ad.format.key)
    if (ad.adUnitId.isNotEmpty()) put("ad_unit", ad.adUnitId)
    put("ad_size", ad.size)
    ad.screen?.let { put("ad_screen", it.take(MAX_VALUE_LENGTH)) }
    event.params.forEach { (key, value) -> put(key, if (value is String) value.take(MAX_VALUE_LENGTH) else value) }
}

/** Sends events to Firebase, if the app has a Firebase project, and to the app's own [onEvent]. */
internal class FirebaseAdsTracker(
    context: Context,
    private val errors: AdsErrors,
    private val onEvent: (name: String, params: Map<String, Any>) -> Unit,
) : AdsTracker {

    private val analytics: FirebaseAnalytics? by lazy {
        errors.guard("Firebase Analytics") {
            if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseAnalytics.getInstance(context)
        }
    }

    override fun track(ad: AdInfo, event: AdEvent) {
        val params = eventParams(ad, event)
        errors.debug("${event.name} $params")
        errors.guard("Firebase event") {
            analytics?.logEvent(event.name) {
                params.forEach { (key, value) ->
                    when (value) {
                        is Long -> param(key, value)
                        is Double -> param(key, value)
                        else -> param(key, value.toString())
                    }
                }
            }
        }
        onEvent(event.name, params)
    }
}
