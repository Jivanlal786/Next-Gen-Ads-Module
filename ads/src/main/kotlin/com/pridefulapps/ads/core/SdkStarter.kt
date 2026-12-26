package com.pridefulapps.ads.core

import android.app.Application
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.pridefulapps.ads.AdsSetup
import com.pridefulapps.ads.R
import com.pridefulapps.ads.config.TestAdIds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Starts Google's ads SDK once. Main thread only. */
internal class SdkStarter(
    private val app: Application,
    private val setup: AdsSetup,
    private val usesTestAds: Boolean,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val errors: AdsErrors,
    private val mayStart: () -> Boolean,
    private val onStarted: () -> Unit,
) {
    private var job: Job? = null

    var isStarted = false
        private set

    fun startIfAllowed() {
        if (job != null || !mayStart()) return
        job = scope.launch {
            // Google: initialize() on the main thread can cause an ANR.
            isStarted = withContext(io) { initialize() }
            // Tried again when the user comes back to the app.
            if (!isStarted) job = null
            onStarted()
        }
    }

    private fun initialize(): Boolean {
        val appId = app.getString(R.string.ads_app_id)
        if (!usesTestAds && TestAdIds.isTestAppId(appId)) {
            errors.warn("ads_app_id is still Google's test app ID. Put your own in the app's strings.xml")
        }
        return errors.guard("SDK start") {
            val configuration = InitializationConfig.Builder(appId)
                .setRequestConfiguration(setup.toRequestConfiguration())
                .build()
            MobileAds.initialize(app, configuration)
            true
        } ?: false
    }
}
