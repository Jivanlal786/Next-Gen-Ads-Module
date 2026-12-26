package com.pridefulapps.ads

import com.pridefulapps.ads.analytics.AdEvent
import com.pridefulapps.ads.analytics.AdInfo
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.config.AdLimits
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.core.AdLoadError
import com.pridefulapps.ads.core.AdScheduler
import com.pridefulapps.ads.core.Cancellable
import com.pridefulapps.ads.fullscreen.AdDialogs
import com.pridefulapps.ads.fullscreen.FullScreenAdEvents
import com.pridefulapps.ads.fullscreen.FullScreenAdSource
import com.pridefulapps.ads.fullscreen.LoadedAd
import com.pridefulapps.ads.policy.AdClock
import com.pridefulapps.ads.policy.AdsStore
import com.pridefulapps.ads.policy.SavedAdsState

internal const val AD_ID = "ca-app-pub-1234567890123456/1234567890"
internal const val OTHER_AD_ID = "ca-app-pub-1234567890123456/9999999999"
internal const val PASSED_AD_ID = "ca-app-pub-1234567890123456/5555555555"
internal const val FALLBACK_AD_ID = "ca-app-pub-1234567890123456/6666666666"

internal fun testConfig(
    enabled: Boolean = true,
    ids: Map<AdFormat, String> = AdFormat.entries.associateWith { AD_ID },
    limits: AdLimits = AdLimits(),
    screenIds: Map<String, Map<AdFormat, String>> = emptyMap(),
) = AdsConfig(enabled, ids, limits, screenIds)

/** Time only moves when a test says so. Scheduled work runs in order on the way. */
internal class FakeTime : AdClock, AdScheduler {
    private class Task(val atMs: Long, val action: () -> Unit)

    private val tasks = mutableListOf<Task>()
    var nowMs = 1_000_000L

    override fun elapsedMs() = nowMs

    override fun schedule(delayMs: Long, action: () -> Unit): Cancellable {
        val task = Task(nowMs + delayMs, action).also { tasks += it }
        return Cancellable { tasks -= task }
    }

    fun advance(ms: Long) {
        val end = nowMs + ms
        while (true) {
            val next = tasks.filter { it.atMs <= end }.minByOrNull { it.atMs } ?: break
            tasks -= next
            nowMs = next.atMs
            next.action()
        }
        nowMs = end
    }
}

internal class FakeStore(var saved: SavedAdsState = SavedAdsState()) : AdsStore {
    override fun load() = saved
    override fun save(state: SavedAdsState) {
        saved = state
    }
}

internal class FakeTracker : AdsTracker {
    val names = mutableListOf<String>()
    val ads = mutableListOf<AdInfo>()
    override fun track(ad: AdInfo, event: AdEvent) {
        names += event.name
        ads += ad
    }
}

internal class FakeScreen(val name: String, var isClosing: Boolean = false)

internal class FakeDialogs : AdDialogs<FakeScreen> {
    var open: String? = null
    var screen: FakeScreen? = null
    var skip: () -> Unit = {}
    var cancel: (() -> Unit)? = null

    override fun showLoading(screen: FakeScreen, onCancel: (() -> Unit)?) {
        cancel = onCancel
        open = "loading"
        this.screen = screen
    }

    override fun showIntro(screen: FakeScreen, rewardText: String, secondsLeft: Int, onSkip: () -> Unit) {
        open = "intro $secondsLeft"
        this.screen = screen
        skip = onSkip
    }

    override fun hide() {
        open = null
        screen = null
    }
}

internal class FakeAd(override val adUnitId: String, override val loadedAtMs: Long) : LoadedAd<FakeScreen> {
    var shownOn: FakeScreen? = null
    var destroyed = false
    lateinit var events: FullScreenAdEvents

    override fun show(screen: FakeScreen, events: FullScreenAdEvents) {
        shownOn = screen
        this.events = events
    }

    override fun destroy() {
        destroyed = true
    }
}

internal class FakeSource(private val time: FakeTime) : FullScreenAdSource<FakeScreen> {
    class Load(val adUnitId: String, val onLoaded: (LoadedAd<FakeScreen>) -> Unit, val onFailed: (AdLoadError) -> Unit)

    val loads = mutableListOf<Load>()
    val preloading = mutableListOf<String>()
    val ready = mutableListOf<FakeAd>()
    var preloaded: FakeAd?
        get() = ready.firstOrNull()
        set(value) {
            ready.clear()
            value?.let(ready::add)
        }
    private val preloads = mutableMapOf<String, Load>()

    /** What Google's preloader reports for this ID. It keeps trying by itself after a failure. */
    fun preloadSucceeds(adUnitId: String): FakeAd {
        val ad = FakeAd(adUnitId, time.nowMs).also(ready::add)
        preloads.getValue(adUnitId).onLoaded(ad)
        return ad
    }

    fun preloadFails(adUnitId: String, network: Boolean = false) =
        preloads.getValue(adUnitId).onFailed(AdLoadError("error", isTransient = false, network))

    fun succeed(): FakeAd = with(loads.last()) { FakeAd(adUnitId, time.nowMs).also(onLoaded) }

    fun fail(transient: Boolean, network: Boolean = false) =
        loads.last().onFailed(AdLoadError("error", transient, network))

    override fun startPreload(adUnitId: String, onLoaded: () -> Unit, onFailed: (AdLoadError) -> Unit) {
        preloading += adUnitId
        preloads[adUnitId] = Load(adUnitId, { onLoaded() }, onFailed)
    }

    override fun stopPreload(adUnitId: String) {
        preloading -= adUnitId
        ready.removeAll { it.adUnitId == adUnitId }
    }

    override fun isPreloaded(adUnitId: String) = ready.any { it.adUnitId == adUnitId }

    override fun pollPreloaded(adUnitId: String) = ready.firstOrNull { it.adUnitId == adUnitId }?.also(ready::remove)

    override fun load(adUnitId: String, onLoaded: (LoadedAd<FakeScreen>) -> Unit, onFailed: (AdLoadError) -> Unit) {
        loads += Load(adUnitId, onLoaded, onFailed)
    }
}
