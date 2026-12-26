package com.pridefulapps.ads.core

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.pridefulapps.ads.AdsSetup
import com.pridefulapps.ads.AppOpenAdManager
import com.pridefulapps.ads.InterstitialAdManager
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.R
import com.pridefulapps.ads.RewardedAdManager
import com.pridefulapps.ads.RewardedInterstitialAdManager
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.analytics.FirebaseAdsTracker
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.config.AdsConfigParser
import com.pridefulapps.ads.config.RemoteConfigSource
import com.pridefulapps.ads.config.TestAdIds
import com.pridefulapps.ads.config.cleanAdUnitId
import com.pridefulapps.ads.consent.ConsentManager
import com.pridefulapps.ads.fullscreen.ActivityAdDialogs
import com.pridefulapps.ads.fullscreen.AppOpenReturn
import com.pridefulapps.ads.fullscreen.FullScreenEngine
import com.pridefulapps.ads.fullscreen.SplashFlow
import com.pridefulapps.ads.inline.InlineAdSlot
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.PrefsAdsStore
import com.pridefulapps.ads.policy.Readiness
import com.pridefulapps.ads.policy.SystemAdClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class InlineAccess { WAITING, ON, OFF }

private enum class ConfigFetch { RUNNING, DONE, FAILED }

/** Wires the module together. One instance lives as long as the process. Main thread only. */
internal class AdsCore(
    private val app: Application,
    private val setup: AdsSetup,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val isDebuggable = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val errors = AdsErrors(verbose = isDebuggable, onError = setup.onError)

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, error -> errors.report("Ads task", error) },
    )
    private val clock = SystemAdClock
    private val store = PrefsAdsStore(app)
    val state = AdsState(store, clock)
    val hosts = HostTracker<Activity>()
    val scheduler: AdScheduler = CoroutineAdScheduler(scope)
    val retry = RetryPolicy()
    val tracker: AdsTracker = FirebaseAdsTracker(app, errors, setup.onEvent)
    val consent = ConsentManager(app, hosts, errors)
    private val network = Network(app, errors)
    private val ownScreens = OwnScreens(
        setup.ownPackages + app.packageName + app.javaClass.name.substringBeforeLast('.', missingDelimiterValue = ""),
    )

    private val configParser = AdsConfigParser(
        defaults = AdsConfig(
            enabled = true,
            ids = setup.ids.byFormat(),
            limits = setup.limits.clamped(),
            screenIds = setup.screenIds,
            nativeReloadOnClick = setup.nativeReloadOnClick,
        ),
        useTestIds = isDebuggable || setup.forceTestIds,
        warn = errors::warn,
    )
    private val remoteConfig = RemoteConfigSource(
        context = app,
        key = setup.remoteConfigKey,
        minFetchIntervalSeconds = if (isDebuggable) 0 else FETCH_INTERVAL_SECONDS,
        errors = errors,
    )

    var config: AdsConfig = configParser.parse(emptyMap())
        private set

    private var sdkJob: Job? = null
    private var isSdkStarted = false

    /** Google's consent SDK always says no before it was asked in this process. Not reading it then also keeps app start light. */
    private var isConsentReadable = false

    /** True once Google's consent step has ended in this process. */
    private var isConsentSettled = false

    private val isConsentGiven: Boolean get() = isConsentReadable && consent.canRequestAds

    /** Asks Google's consent SDK each time, so an ad that was loaded earlier is never shown after the user said no. */
    private val readiness: Readiness
        get() = when {
            !isConsentGiven -> if (isConsentSettled) Readiness.NO_CONSENT else Readiness.STARTING
            isSdkStarted -> Readiness.READY
            else -> Readiness.STARTING
        }

    private var configFetch = ConfigFetch.RUNNING
    private val configCallbacks = mutableListOf<() -> Unit>()

    /** False until consent is asked in this process, and again when asking failed without an earlier answer. */
    private var isConsentAsked = false

    val guard = AdGuard({ config }, state, { readiness }, clock)

    private val dialogs = ActivityAdDialogs()
    val fullScreen = FullScreenEngine(
        sources = FULL_SCREEN_MANAGERS.associate { it.format to it.source(errors, clock) },
        config = { config },
        guard = guard,
        state = state,
        hosts = hosts,
        dialogs = dialogs,
        scheduler = scheduler,
        retry = retry,
        clock = clock,
        tracker = tracker,
        isOnline = network::isOnline,
        isClosing = Activity::isFinishing,
        warn = errors::warn,
    )
    val splash = SplashFlow(
        engine = fullScreen,
        config = { config },
        guard = guard,
        hosts = hosts,
        scheduler = scheduler,
        clock = clock,
        tracker = tracker,
        isOnline = network::isOnline,
        checkIds = ::warnIfBroken,
        askConsent = { hostId, onDone -> start("$SPLASH$hostId", hostId, onDone) },
        whenConfigFetched = ::whenConfigFetched,
    )
    val appOpenReturn = AppOpenReturn(this, setup.welcomeBackScreen)

    private val _inlineAccess = MutableStateFlow(InlineAccess.WAITING)
    val inlineAccess: StateFlow<InlineAccess> = _inlineAccess.asStateFlow()

    /** Every banner and native ad place that has a container now. */
    private val inlineSlots = mutableSetOf<InlineAdSlot>()

    private val brokenIds = mutableSetOf<String>()

    /** Keyed by caller, so a screen that rotates during the consent form gets one callback, not two. */
    private var startCallbacks = linkedMapOf<String, () -> Unit>()

    val isConsentRunning: Boolean get() = startCallbacks.isNotEmpty() || consent.isPrivacyFormOpen

    private val loadJob: Job = scope.launch {
        val (saved, json) = withContext(io) { store.load() to remoteConfig.read() }
        state.restore(saved)
        config = configParser.parse(json)
        // Runs from Application.onCreate(), so the SDK is ready early. Ads still wait for today's consent check.
        startSdkIfAllowed()
        onAccessChanged()
        fetchConfig()
    }

    init {
        app.registerActivityLifecycleCallbacks(
            HostCallbacks(
                hosts = hosts,
                onNew = appOpenReturn::onNewScreen,
                onRecreated = consent::onHostRecreated,
                onSettled = ::onScreenSettled,
                onPaused = state::onScreenPaused,
                onDestroyed = { activity, id, finishing ->
                    dialogs.onDestroyed(activity)
                    appOpenReturn.onScreenDestroyed(activity, id)
                    consent.onDestroyed(activity)
                    if (finishing) {
                        fullScreen.onHostClosed(id)
                        splash.onHostClosed(id)
                    }
                },
            ),
        )
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = onForeground()
            override fun onStop(owner: LifecycleOwner) = state.onBackground()
        })
    }

    /** Asks for consent if needed, then starts the SDK. [onDone] runs once consent is settled. */
    fun start(hostId: String, onDone: () -> Unit) = start(hostId, hostId, onDone)

    private fun start(caller: String, hostId: String, onDone: () -> Unit) {
        val isRunning = startCallbacks.isNotEmpty()
        startCallbacks[caller] = onDone
        if (isRunning) return
        isConsentAsked = true
        scope.launch {
            loadJob.join()
            if (state.isPremium) return@launch finishStart()
            // Consent from an earlier launch is enough to begin while the update runs.
            consent.gather(hostId, onAsked = ::onConsentAsked, onForm = splash::onConsentForm) { isUpdated ->
                onConsentSettled()
                // E.g. the first launch was offline: ask again on a later screen, not only on the next launch.
                if (!isUpdated && !consent.canRequestAds) isConsentAsked = false
                finishStart()
            }
        }
    }

    fun setPremium(premium: Boolean) {
        // Premium users are not asked for consent, so that is still to do when premium ends.
        if (state.isPremium && !premium && !consent.canRequestAds) isConsentAsked = false
        state.setPremium(premium)
        startSdkIfAllowed()
        onAccessChanged()
    }

    private fun onConsentAsked() {
        isConsentReadable = true
        startSdkIfAllowed()
        onAccessChanged()
    }

    fun onConsentSettled() {
        isConsentReadable = true
        isConsentSettled = true
        state.recordConsent(isConsentGiven)
        startSdkIfAllowed()
        onAccessChanged()
    }

    /** Right away when Remote Config is already here. Also runs after a failed fetch, with the values of the last one. */
    private fun whenConfigFetched(onDone: () -> Unit) {
        if (configFetch == ConfigFetch.FAILED && network.isOnline()) fetchConfig()
        if (configFetch == ConfigFetch.RUNNING) configCallbacks += onDone else onDone()
    }

    /** A passed ID that can't be right counts as a failed load. Said once, because a list asks again and again. */
    fun warnIfBroken(spot: AdSpot) = listOfNotNull(spot.adId, spot.fallbackAdId).forEach {
        if (cleanAdUnitId(it) == null && brokenIds.add(it)) errors.warn("'$it' is not an ad unit ID, so it can't load an ad")
    }

    fun setInlineSlot(slot: InlineAdSlot, isInUse: Boolean) {
        if (isInUse) inlineSlots += slot else inlineSlots -= slot
    }

    /** Whether the banners that belong to the Activity itself must step aside now. */
    fun hidesAds(activity: Activity): Boolean = activity.showsNoAds() || isCovered(activity)

    fun isCovered(activity: Activity): Boolean = appOpenReturn.isCovered(activity)

    fun showsInlineAd(activity: Activity): Boolean = inlineSlots.any { it.isSeenOn(activity) }

    fun updateInlineSlots() = inlineSlots.toList().forEach { it.onScreenChanged() }

    fun isOwn(activity: Activity): Boolean = ownScreens.isOwn(activity.javaClass.name)

    private fun finishStart() {
        val callbacks = startCallbacks
        startCallbacks = linkedMapOf()
        callbacks.values.forEach { it() }
    }

    /** Starting the SDK asks for no ad, so the saved answer of the last launch is enough for it. */
    private fun startSdkIfAllowed() {
        if (sdkJob != null || !state.isLoaded || state.isPremium || !config.enabled) return
        if (!state.hadConsent && !isConsentGiven) return
        sdkJob = scope.launch {
            // Google: initialize() on the main thread can cause an ANR.
            isSdkStarted = withContext(io) { initializeSdk() }
            // Tried again when the user comes back to the app.
            if (!isSdkStarted) sdkJob = null
            onAccessChanged()
        }
    }

    private fun initializeSdk(): Boolean {
        val appId = app.getString(R.string.ads_app_id)
        if (!isDebuggable && !setup.forceTestIds && TestAdIds.isTestAppId(appId)) {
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

    private fun fetchConfig() {
        configFetch = ConfigFetch.RUNNING
        remoteConfig.refresh { isActivated ->
            scope.launch {
                if (isActivated) config = configParser.parse(withContext(io) { remoteConfig.read() })
                configFetch = if (isActivated) ConfigFetch.DONE else ConfigFetch.FAILED
                // Ads may have been switched on by this update.
                startSdkIfAllowed()
                onAccessChanged()
                val callbacks = configCallbacks.toList()
                configCallbacks.clear()
                callbacks.forEach { it() }
            }
        }
    }

    private fun onAccessChanged() {
        fullScreen.onAccessChanged()
        _inlineAccess.value = when (guard.commonBlock()) {
            null -> InlineAccess.ON
            NotShownReason.NOT_READY -> InlineAccess.WAITING
            else -> InlineAccess.OFF
        }
    }

    private fun onForeground() {
        state.recordLaunch()
        if (state.onForeground()) fetchConfig()
        startSdkIfAllowed()
        // A new session lifts the interstitial limit.
        onAccessChanged()
        appOpenReturn.onForeground()
    }

    private fun onScreenSettled(hostId: String) {
        startIfForgotten(hostId)
        fullScreen.onHostResumed(hostId)
        hosts.flush()
        state.onScreenBack()
        appOpenReturn.onScreenSettled(hostId)
    }

    /** Android can restore an inner screen, and a notification can open one. Then no splash screen calls `Ads.start()`. */
    private fun startIfForgotten(hostId: String) {
        val activity = hosts.find(hostId) ?: return
        if (isConsentAsked || !isOwn(activity) || activity.showsNoAds()) return
        // The first try works offline too, with the consent from an earlier launch.
        if (readiness == Readiness.NO_CONSENT && !network.isOnline()) return
        start(hostId) {}
    }

    private companion object {
        const val FETCH_INTERVAL_SECONDS = 3_600L
        const val SPLASH = "splash:"

        val FULL_SCREEN_MANAGERS =
            listOf(InterstitialAdManager, RewardedAdManager, RewardedInterstitialAdManager, AppOpenAdManager)
    }
}
