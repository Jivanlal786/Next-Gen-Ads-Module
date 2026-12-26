package com.pridefulapps.ads.fullscreen

import com.pridefulapps.ads.AdFormat
import com.pridefulapps.ads.policy.AdClock

/** The loaded full-screen ads: the ones kept from earlier calls and the ones in Google's preloaders. */
internal class AdMemory<S : Any>(
    private val sources: Map<AdFormat, FullScreenAdSource<S>>,
    private val clock: AdClock,
) {
    private val kept = mutableMapOf<AdKey, LoadedAd<S>>()

    fun source(format: AdFormat): FullScreenAdSource<S> = sources.getValue(format)

    fun isReady(format: AdFormat, ids: List<String>): Boolean =
        ids.any { findFresh(AdKey(format, it)) != null || source(format).isPreloaded(it) }

    fun takeFirst(format: AdFormat, ids: List<String>): LoadedAd<S>? =
        ids.firstNotNullOfOrNull { take(AdKey(format, it)) }

    fun take(key: AdKey): LoadedAd<S>? {
        val ad = findFresh(key) ?: return source(key.format).pollPreloaded(key.adUnitId)
        kept -= key
        return ad
    }

    fun isFresh(format: AdFormat, ad: LoadedAd<S>): Boolean {
        val maxAgeMs = if (format == AdFormat.APP_OPEN) APP_OPEN_MAX_AGE_MS else MAX_AGE_MS
        return clock.elapsedMs() - ad.loadedAtMs < maxAgeMs
    }

    fun keep(format: AdFormat, ad: LoadedAd<S>) {
        kept.put(AdKey(format, ad.adUnitId), ad)?.takeIf { it !== ad }?.destroy()
    }

    fun clear() {
        kept.values.forEach { it.destroy() }
        kept.clear()
    }

    /** The kept ad if it is still fresh. Otherwise it is destroyed. */
    private fun findFresh(key: AdKey): LoadedAd<S>? {
        val ad = kept[key]
        if (ad == null || isFresh(key.format, ad)) return ad
        kept -= key
        ad.destroy()
        return null
    }

    private companion object {
        // Google: app open ads expire after four hours, the other formats after one. Kept a little shorter.
        const val APP_OPEN_MAX_AGE_MS = 230 * 60_000L
        const val MAX_AGE_MS = 55 * 60_000L
    }
}
