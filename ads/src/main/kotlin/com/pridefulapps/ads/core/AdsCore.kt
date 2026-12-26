package com.pridefulapps.ads.core

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.pridefulapps.ads.AdsSetup
import com.pridefulapps.ads.AppOpenAdManager
import com.pridefulapps.ads.InterstitialAdManager
import com.pridefulapps.ads.NotShownReason
import com.pridefulapps.ads.RewardedAdManager
import com.pridefulapps.ads.RewardedInterstitialAdManager
import com.pridefulapps.ads.analytics.AdsTracker
import com.pridefulapps.ads.analytics.FirebaseAdsTracker
import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.config.AdsConfigParser
import com.pridefulapps.ads.config.RemoteConfigSource
import com.pridefulapps.ads.config.cleanAdUnitId
import com.pridefulapps.ads.consent.ConsentManager
import com.pridefulapps.ads.fullscreen.ActivityAdDialogs
import com.pridefulapps.ads.fullscreen.AppOpenReturn
import com.pridefulapps.ads.fullscreen.FullScreenEngine
import com.pridefulapps.ads.fullscreen.SplashFlow
import com.pridefulapps.ads.inline.InlineSlots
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

/** Wires the module together. One instance lives as long as the process. Main thread only. */
internal class AdsCore(
    private val app: Application,
    private val setup: AdsSetup,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val isDebuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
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
    val ownScreens = OwnScreens(
        setup.ownPackages + app.packageName + app.javaClass.name.substringBeforeLast('.', missingDelimiterValue = ""),
    )

    private val usesTestAds = isDebuggable || setup.forceTestIds

    private val liveConfig = LiveConfig(
        parser = AdsConfigParser(
            defaults = AdsConfig(
                enabled = true,
                ids = setup.ids.byFormat(),
                limits = setup.limits.clamped(),
                screenIds = setup.screenIds,
                nativeReloadOnClick = setup.nativeReloadOnClick,
            ),
            useTestIds = usesTestAds,
            warn = errors::warn,
        ),
        remote = RemoteConfigSource(
            context = app,
            key = setup.remoteConfigKey,
            minFetchIntervalSeconds = if (isDebuggable) 0 else FETCH_INTERVAL_SECONDS,
            errors = errors,
        ),
        scope = scope,
        io = io,
        isOnline = network::isOnline,
        // Ads may have been switched on by this update.
        onFetched = ::refresh,
    )
    val config: AdsConfig get() = liveConfig.current

    val consentStart: ConsentStart = ConsentStart(
        consent = consent,
        state = state,
        scope = scope,
        awaitSavedState = { loadJob.join() },
        onForm = { splash.onConsentForm() },
        onChanged = ::refresh,
    )
    private val sdk = SdkStarter(app, setup, usesTestAds, scope, io, errors, ::maySdkStart, ::onAccessChanged)

    private val readiness: Readiness
        get() = when {
            !consentStart.isGiven -> if (consentStart.isSettled) Readiness.NO_CONSENT else Readiness.STARTING
            sdk.isStarted -> Readiness.READY
            else -> Readiness.STARTING
        }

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
    val splash: SplashFlow<Activity> = SplashFlow(
        engine = fullScreen,
        config = { config },
        guard = guard,
        hosts = hosts,
        scheduler = scheduler,
        clock = clock,
        tracker = tracker,
        isOnline = network::isOnline,
        checkIds = ::warnIfBroken,
        askConsent = { hostId, onDone -> consentStart.run("$SPLASH$hostId", hostId, onDone) },
        whenConfigFetched = liveConfig::whenFetched,
    )
    val appOpenReturn = AppOpenReturn(this, setup.welcomeBackScreen)

    private val _inlineAccess = MutableStateFlow(InlineAccess.WAITING)
    val inlineAccess: StateFlow<InlineAccess> = _inlineAccess.asStateFlow()

    val inlineSlots = InlineSlots()

    private val brokenIds = mutableSetOf<String>()

    val isConsentRunning: Boolean get() = consentStart.isRunning || consent.isPrivacyFormOpen

    private val loadJob: Job = scope.launch {
        val saved = withContext(io) { store.load() }
        liveConfig.load()
        state.restore(saved)
        // Runs from Application.onCreate(), so the SDK is ready early. Ads still wait for today's consent check.
        refresh()
        liveConfig.fetch()
    }

    init {
        app.registerActivityLifecycleCallbacks(
            HostCallbacks(
                hosts = hosts,
                onNew = appOpenReturn::onNewScreen,
                onRecreated = consent::onHostRecreated,
                onSettled = ::onScreenSettled,
                onPaused = state.returnSkip::onScreenPaused,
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

    fun start(hostId: String, onDone: () -> Unit) = consentStart.run(hostId, hostId, onDone)

    fun setPremium(premium: Boolean) {
        // Premium users are not asked for consent, so that is still to do when premium ends.
        if (state.isPremium && !premium) consentStart.askAgainIfNeeded()
        state.setPremium(premium)
        refresh()
    }

    /** A passed ID that can't be right counts as a failed load. Said once, because a list asks again and again. */
    fun warnIfBroken(spot: AdSpot) = listOfNotNull(spot.adId, spot.fallbackAdId).forEach {
        if (cleanAdUnitId(it) == null && brokenIds.add(it)) {
            errors.warn("'$it' is not an ad unit ID, so it can't load an ad")
        }
    }

    /** Whether the banners that belong to the Activity itself must step aside now. */
    fun hidesAds(activity: Activity): Boolean = activity.showsNoAds() || appOpenReturn.isCovered(activity)

    /** Starting the SDK asks for no ad, so the saved answer of the last launch is enough for it. */
    private fun maySdkStart(): Boolean {
        val areAdsOn = state.isLoaded && !state.isPremium && config.enabled
        return areAdsOn && (state.hadConsent || consentStart.isGiven)
    }

    /** Consent, Remote Config or premium changed. */
    private fun refresh() {
        sdk.startIfAllowed()
        onAccessChanged()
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
        if (state.onForeground()) liveConfig.fetch()
        // A new session lifts the interstitial limit.
        refresh()
        appOpenReturn.onForeground()
    }

    private fun onScreenSettled(hostId: String) {
        startIfForgotten(hostId)
        fullScreen.onHostResumed(hostId)
        hosts.flush()
        state.returnSkip.onScreenBack()
        appOpenReturn.onScreenSettled(hostId)
    }

    /**
     * Android can restore an inner screen, and a notification can open one. Then no splash screen calls `Ads.start()`.
     */
    private fun startIfForgotten(hostId: String) {
        val activity = hosts.find(hostId)
        if (consentStart.isAsked || activity == null) return
        // The first try works offline too, with the consent from an earlier launch.
        val canAsk = readiness != Readiness.NO_CONSENT || network.isOnline()
        if (canAsk && ownScreens.isOwn(activity.javaClass.name) && !activity.showsNoAds()) start(hostId) {}
    }

    private companion object {
        const val FETCH_INTERVAL_SECONDS = 3_600L
        const val SPLASH = "splash:"

        val FULL_SCREEN_MANAGERS =
            listOf(InterstitialAdManager, RewardedAdManager, RewardedInterstitialAdManager, AppOpenAdManager)
    }
}
