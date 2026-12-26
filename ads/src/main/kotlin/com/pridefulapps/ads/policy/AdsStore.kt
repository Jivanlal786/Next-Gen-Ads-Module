package com.pridefulapps.ads.policy

import android.content.Context
import androidx.core.content.edit

internal data class SavedAdsState(
    val premium: Boolean = false,
    val launches: Int = 0,
    /** Whether ads were allowed when consent was last checked. */
    val hadConsent: Boolean = false,
)

internal interface AdsStore {
    fun load(): SavedAdsState
    fun save(state: SavedAdsState)
}

internal class PrefsAdsStore(context: Context) : AdsStore {
    private val prefs by lazy { context.getSharedPreferences("pridefulapps_ads", Context.MODE_PRIVATE) }

    override fun load() = SavedAdsState(
        premium = prefs.getBoolean(PREMIUM, false),
        launches = prefs.getInt(LAUNCHES, 0),
        hadConsent = prefs.getBoolean(HAD_CONSENT, false),
    )

    override fun save(state: SavedAdsState) = prefs.edit {
        putBoolean(PREMIUM, state.premium)
        putInt(LAUNCHES, state.launches)
        putBoolean(HAD_CONSENT, state.hadConsent)
    }

    private companion object {
        const val PREMIUM = "premium"
        const val LAUNCHES = "launches"
        const val HAD_CONSENT = "had_consent"
    }
}
