package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.core.AdLoadError
import com.pridefulapps.ads.policy.AdGuard

/** Keeps Google's preloaders in step with what the app asked for and what is allowed now. */
internal class Preloads<S : Any>(
    private val memory: AdMemory<S>,
    private val guard: AdGuard,
    private val tracker: AdsTracker,
    private val warn: (String) -> Unit,
) {
    private data class Placement(val format: AdFormat, val spot: AdSpot)

    private val wanted = linkedSetOf<Placement>()
    private val running = mutableSetOf<AdKey>()

    /** Preloads whose last try failed, so the fallback ID has to step in. */
    private val failed = mutableSetOf<AdKey>()

    fun add(format: AdFormat, spot: AdSpot) {
        wanted += Placement(format, spot)
        sync()
        if (targets().size > MAX_PRELOADS) {
            warn("Google keeps $MAX_PRELOADS preloaded ads at most, so the last ones wait. Use loadAndShow() for them")
        }
    }

    /** Starts and stops the preloaders to match what is wanted and allowed now. */
    fun sync() {
        val target = targets().entries.take(MAX_PRELOADS)
        val targetKeys = target.map { it.key }.toSet()
        for (key in running - targetKeys) {
            running -= key
            failed -= key
            memory.source(key.format).stopPreload(key.adUnitId)
        }
        for ((key, screen) in target) {
            if (running.add(key)) start(key, screen)
        }
    }

    private fun start(key: AdKey, screen: String?) {
        val info = key.info(screen)
        memory.source(key.format).startPreload(
            key.adUnitId,
            onLoaded = {
                tracker.track(info, AdEvent.Loaded())
                onResult(key, error = null)
            },
            onFailed = {
                tracker.track(info, AdEvent.LoadFailed(it.code))
                onResult(key, it)
            },
        )
    }

    private fun onResult(key: AdKey, error: AdLoadError?) {
        if (key !in running) return
        val needsFallback =
            error != null && !error.isNetwork && !memory.source(key.format).isPreloaded(key.adUnitId)
        val isChanged = when {
            needsFallback -> failed.add(key)
            error == null -> failed.remove(key)
            else -> false
        }
        if (isChanged) sync()
    }

    /**
     * Every ID that may be preloaded now, with the first screen that asked for it. A fallback ID joins only while the
     * first one has nothing to show, so two ads are not kept for one place.
     */
    private fun targets(): Map<AdKey, String?> {
        val targets = linkedMapOf<AdKey, String?>()
        val fallbacks = linkedMapOf<AdKey, String?>()
        for ((format, spot) in wanted) {
            val keys = guard.idsToLoad(format, spot).map { AdKey(format, it) }
            val first = keys.firstOrNull() ?: continue
            if (first !in targets) targets[first] = spot.screen
            if (first in failed) keys.drop(1).forEach { fallbacks[it] = spot.screen }
        }
        // Last, so under Google's limit they never push out a first ID.
        fallbacks.forEach { (key, screen) -> if (key !in targets) targets[key] = screen }
        return targets
    }

    private companion object {
        /** Google's app-wide limit for all formats and IDs together. We keep one ad per ID. */
        const val MAX_PRELOADS = 6
    }
}
