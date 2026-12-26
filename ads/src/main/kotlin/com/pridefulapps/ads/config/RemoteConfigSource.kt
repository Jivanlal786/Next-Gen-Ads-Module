package com.pridefulapps.ads.config

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.pridefulapps.ads.core.AdsErrors

/**
 * Reads one key and never touches Remote Config settings or defaults, because the app may use them too.
 * Without google-services.json it returns null and the built-in values are used.
 */
internal class RemoteConfigSource(
    private val context: Context,
    private val key: String,
    private val minFetchIntervalSeconds: Long,
    private val errors: AdsErrors,
) {
    private val remoteConfig: FirebaseRemoteConfig? by lazy {
        errors.guard("Remote Config") {
            if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseRemoteConfig.getInstance()
        }
    }

    /** Last activated value. Reads from disk, so call it off the main thread. */
    fun read(): String? = errors.guard("Remote Config read") {
        remoteConfig?.getString(key)?.takeIf { it.isNotBlank() }
    }

    /** [onDone] gets false when there is nothing new, because the fetch failed or the app has no Firebase. */
    fun refresh(onDone: (isActivated: Boolean) -> Unit) {
        val config = remoteConfig ?: return onDone(false)
        errors.guard("Remote Config fetch") {
            config.fetch(minFetchIntervalSeconds)
                .onSuccessTask { config.activate() }
                .addOnCompleteListener { task ->
                    val error = task.exception
                    if (error != null) errors.report("Remote Config fetch", error)
                    onDone(error == null)
                }
        } ?: onDone(false)
    }
}
