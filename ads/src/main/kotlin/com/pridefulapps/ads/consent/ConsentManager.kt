package com.pridefulapps.ads.consent

import android.app.Activity
import android.content.Context
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.pridefulapps.ads.core.AdsErrors
import com.pridefulapps.ads.core.HostTracker

/** Google's consent form (UMP). Main thread only. */
internal class ConsentManager(
    private val context: Context,
    private val hosts: HostTracker<Activity>,
    private val errors: AdsErrors,
) {
    private class Gathering(val hostId: String, val onForm: () -> Unit, val onDone: (isUpdated: Boolean) -> Unit) {
        var isUpdated = false
        var formCalls = 0
        var isFormStep = false
    }

    private var gathering: Gathering? = null

    /** The form is a dialog on the app's own screen, so an app open ad would land on top of it. */
    val isPrivacyFormOpen: Boolean get() = privacyFormOn != null
    private var privacyFormOn: Activity? = null

    private val information: ConsentInformation? by lazy {
        errors.guard("Consent information") { UserMessagingPlatform.getConsentInformation(context) }
    }

    val canRequestAds: Boolean
        get() = errors.guard("Consent check") { information?.canRequestAds() } ?: false

    val isPrivacyOptionsRequired: Boolean
        get() = errors.guard("Privacy options check") {
            information?.privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        } ?: false

    /**
     * Google wants this on every app launch. [onDone] runs once, also after an error or when the screen closes.
     * It gets false when the user could not be asked.
     *
     * @param onAsked runs once the answer from an earlier launch can be read. Before that Google always says no.
     * @param onForm runs when a form may come up, so the user's reading time can be left out of a time limit.
     */
    fun gather(hostId: String, onAsked: () -> Unit, onForm: () -> Unit, onDone: (isUpdated: Boolean) -> Unit) {
        val run = Gathering(hostId, onForm, onDone)
        gathering = run
        val activity = hosts.find(hostId)
        val consent = information
        if (activity == null || consent == null) return finish(run)

        errors.guard("Consent update") {
            consent.requestConsentInfoUpdate(
                activity,
                ConsentRequestParameters.Builder().build(),
                {
                    run.isUpdated = true
                    showFormIfRequired(run)
                },
                { error ->
                    errors.warn("Consent update failed: ${error.message}")
                    finish(run)
                },
            )
            onAsked()
        } ?: finish(run)
    }

    /** The form went away with the old Activity, so ask for it again on the new one. */
    fun onHostRecreated(hostId: String) {
        gathering?.takeIf { it.hostId == hostId && it.isFormStep }?.let(::showFormIfRequired)
    }

    fun onDestroyed(activity: Activity) {
        if (privacyFormOn === activity) privacyFormOn = null
    }

    fun showPrivacyOptions(activity: Activity, onDone: () -> Unit) {
        privacyFormOn = activity
        errors.guard("Privacy options form") {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
                privacyFormOn = null
                if (error != null) errors.warn("Privacy options form failed: ${error.message}")
                onDone()
            }
        } ?: run {
            privacyFormOn = null
            onDone()
        }
    }

    private fun showFormIfRequired(run: Gathering) {
        if (!run.isFormStep) run.onForm()
        run.isFormStep = true
        run.formCalls++
        hosts.deliver(run.hostId, onDropped = { finish(run, isAsked = false) }) { activity ->
            errors.guard("Consent form") {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    run.formCalls--
                    if (error != null) errors.warn("Consent form failed: ${error.message}")
                    // A second call fails while the first form is still open, so wait for the last answer.
                    if (error == null || run.formCalls == 0) finish(run)
                }
            } ?: finish(run)
        }
    }

    private fun finish(run: Gathering, isAsked: Boolean = true) {
        if (gathering !== run) return
        gathering = null
        run.onDone(run.isUpdated && isAsked)
    }
}
