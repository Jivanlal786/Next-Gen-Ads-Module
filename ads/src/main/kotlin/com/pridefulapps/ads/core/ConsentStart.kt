package com.pridefulapps.ads.core

import com.pridefulapps.ads.consent.ConsentManager
import com.pridefulapps.ads.policy.AdsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The consent step of `Ads.start()`, and what its answer allows. Main thread only. */
internal class ConsentStart(
    private val consent: ConsentManager,
    private val state: AdsState,
    private val scope: CoroutineScope,
    private val awaitSavedState: suspend () -> Unit,
    private val onForm: () -> Unit,
    private val onChanged: () -> Unit,
) {
    /** Keyed by caller, so a screen that rotates during the consent form gets one callback, not two. */
    private var callbacks = linkedMapOf<String, () -> Unit>()

    /**
     * Google's consent SDK always says no before it was asked in this process. Not reading it then also keeps app start
     * light.
     */
    private var isReadable = false

    /** True once Google's consent step has ended in this process. */
    var isSettled = false
        private set

    /** False until consent is asked in this process, and again when asking failed without an earlier answer. */
    var isAsked = false
        private set

    val isRunning: Boolean get() = callbacks.isNotEmpty()

    /** Asks Google's consent SDK each time, so an ad that was loaded earlier is never shown after the user said no. */
    val isGiven: Boolean get() = isReadable && consent.canRequestAds

    /** Asks for consent if needed. [onDone] runs once consent is settled. */
    fun run(caller: String, hostId: String, onDone: () -> Unit) {
        val wasRunning = isRunning
        callbacks[caller] = onDone
        if (wasRunning) return
        isAsked = true
        scope.launch {
            awaitSavedState()
            if (state.isPremium) finish() else ask(hostId)
        }
    }

    private fun ask(hostId: String) {
        // Consent from an earlier launch is enough to begin while the update runs.
        consent.gather(hostId, onAsked = ::onReadable, onForm = onForm) { isUpdated ->
            onSettled()
            // E.g. the first launch was offline: ask again on a later screen, not only on the next launch.
            if (!isUpdated) askAgainIfNeeded()
            finish()
        }
    }

    /** Nobody could give an answer yet, so the next screen may ask. */
    fun askAgainIfNeeded() {
        if (!consent.canRequestAds) isAsked = false
    }

    private fun onReadable() {
        isReadable = true
        onChanged()
    }

    fun onSettled() {
        isReadable = true
        isSettled = true
        state.recordConsent(isGiven)
        onChanged()
    }

    private fun finish() {
        val done = callbacks
        callbacks = linkedMapOf()
        done.values.forEach { it() }
    }
}
