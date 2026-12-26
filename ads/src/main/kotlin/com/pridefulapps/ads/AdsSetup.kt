package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdLimits

/**
 * The common IDs built into the app. They are used when Remote Config has no ID (or a broken one) for a format.
 * An empty ID turns that format off.
 */
data class AdIds(
    val appOpen: String = "",
    val banner: String = "",
    val collapsibleBanner: String = "",
    val nativeBanner: String = "",
    val nativeAd: String = "",
    val interstitial: String = "",
    val rewarded: String = "",
    val rewardedInterstitial: String = "",
) {
    internal fun byFormat(): Map<AdFormat, String> = mapOf(
        AdFormat.APP_OPEN to appOpen,
        AdFormat.BANNER to banner,
        AdFormat.COLLAPSIBLE_BANNER to collapsibleBanner,
        AdFormat.NATIVE_BANNER to nativeBanner,
        AdFormat.NATIVE to nativeAd,
        AdFormat.INTERSTITIAL to interstitial,
        AdFormat.REWARDED to rewarded,
        AdFormat.REWARDED_INTERSTITIAL to rewardedInterstitial,
    )
}

/**
 * @param screenIds IDs for single screens, by the screen name you pass to the ad call. List only the formats that
 * differ: a missing one uses the common ID from [ids], an empty one turns the ad off on that screen only.
 * @param nativeReloadOnClick loads a new native ad or native banner after a click, once the user is back.
 * Remote Config can change it.
 * @param maxAdContentRating the highest rating an ad may have. Set it to the content rating of your app in Play
 * Console.
 * @param ageTreatment for users you know to be children or teens. It alone does not make an app ready for Google
 * Play's Families program.
 * @param ownPackages extra packages whose Activities belong to your app. Your Application class and application ID are
 * known already. App open ads never show over any other Activity, like a payment or login SDK.
 * @param welcomeBackScreen hides the page and its banner behind a plain screen before an app open ad on return. Without
 * it, screens with a banner or native ad get no app open ad. Google doesn't mention such a screen, so it is off.
 * @param forceTestIds debuggable builds always use Google's test IDs. Set true to use them in a release build too.
 * @param testDeviceIds hashed device IDs from logcat, for testing a release build on your own phone.
 * @param onEvent gets every ad event too, on the main thread, e.g. for another analytics tool or a test screen.
 * @param onError gets every error caught at the SDK boundary, e.g. to send to Crashlytics.
 */
class AdsSetup(
    val ids: AdIds,
    val screenIds: Map<String, Map<AdFormat, String>> = emptyMap(),
    val limits: AdLimits = AdLimits(),
    val nativeReloadOnClick: Boolean = false,
    val remoteConfigKey: String = "ads_config",
    val maxAdContentRating: AdContentRating? = null,
    val ageTreatment: AdAgeTreatment? = null,
    val ownPackages: List<String> = emptyList(),
    val welcomeBackScreen: Boolean = false,
    val forceTestIds: Boolean = false,
    val testDeviceIds: List<String> = emptyList(),
    val onEvent: (name: String, params: Map<String, Any>) -> Unit = { _, _ -> },
    val onError: (Throwable) -> Unit = {},
)

/** Google's ad ratings: general audiences, parental guidance, teen, mature. */
enum class AdContentRating { G, PG, T, MA }

enum class AdAgeTreatment { CHILD, TEEN }
