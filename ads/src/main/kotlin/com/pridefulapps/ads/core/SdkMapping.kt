package com.pridefulapps.ads.core

import com.google.android.libraries.ads.mobile.sdk.common.Ad
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.AgeRestrictedTreatment
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.RequestConfiguration
import com.google.android.libraries.ads.mobile.sdk.common.RequestConfiguration.MaxAdContentRating
import com.pridefulapps.ads.AdAgeTreatment
import com.pridefulapps.ads.AdContentRating
import com.pridefulapps.ads.AdsSetup
import com.pridefulapps.ads.analytics.AdRevenue

internal fun LoadAdError.toAdLoadError() = AdLoadError(
    code = code.name.lowercase(),
    isTransient = code in TRANSIENT_ERRORS,
    isNetwork = code == LoadAdError.ErrorCode.NETWORK_ERROR,
)

private val TRANSIENT_ERRORS = setOf(
    LoadAdError.ErrorCode.NETWORK_ERROR,
    LoadAdError.ErrorCode.TIMEOUT,
    LoadAdError.ErrorCode.INTERNAL_ERROR,
)

internal fun Ad.revenueOf(value: AdValue) = AdRevenue(
    valueMicros = value.valueMicros,
    currency = value.currencyCode,
    precision = value.precisionType.name.lowercase(),
    source = getResponseInfo().loadedAdSourceResponseInfo?.name.orEmpty(),
)

internal fun AdsSetup.toRequestConfiguration(): RequestConfiguration {
    val builder = RequestConfiguration.Builder().setTestDeviceIds(testDeviceIds)
    maxAdContentRating?.let {
        builder.setMaxAdContentRating(
            when (it) {
                AdContentRating.G -> MaxAdContentRating.MAX_AD_CONTENT_RATING_G
                AdContentRating.PG -> MaxAdContentRating.MAX_AD_CONTENT_RATING_PG
                AdContentRating.T -> MaxAdContentRating.MAX_AD_CONTENT_RATING_T
                AdContentRating.MA -> MaxAdContentRating.MAX_AD_CONTENT_RATING_MA
            },
        )
    }
    ageTreatment?.let {
        builder.setAgeRestrictedTreatment(
            when (it) {
                AdAgeTreatment.CHILD -> AgeRestrictedTreatment.CHILD
                AdAgeTreatment.TEEN -> AgeRestrictedTreatment.TEEN
            },
        )
    }
    return builder.build()
}
