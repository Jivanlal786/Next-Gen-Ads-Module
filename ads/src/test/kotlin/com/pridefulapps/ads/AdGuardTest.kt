package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdLimits
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.Readiness
import com.pridefulapps.ads.policy.SavedAdsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdGuardTest {

    private val time = FakeTime()
    private val store = FakeStore(SavedAdsState(launches = 5))
    private var config = testConfig()
    private var readiness = Readiness.READY
    private val state = AdsState(store, time)
    private val guard = AdGuard({ config }, state, { readiness }, time)

    private fun ready() {
        state.restore(store.load())
        time.advance(AdGuard.LAUNCH_GRACE_MS)
        repeat(config.limits.interstitialEveryActions) { state.recordAction() }
    }

    @Test
    fun `nothing runs before the saved state is loaded`() {
        assertEquals(NotShownReason.NOT_READY, guard.commonBlock())
    }

    @Test
    fun `status, premium, consent and empty id each stop ads`() {
        ready()
        assertNull(guard.showBlock(AdFormat.INTERSTITIAL))

        config = testConfig(enabled = false)
        assertEquals(NotShownReason.ADS_OFF, guard.loadBlock(AdFormat.BANNER))
        config = testConfig(ids = emptyMap())
        assertEquals(NotShownReason.EMPTY_ID, guard.loadBlock(AdFormat.BANNER))
        config = testConfig()
        readiness = Readiness.NO_CONSENT
        assertEquals(NotShownReason.NO_CONSENT, guard.loadBlock(AdFormat.BANNER))
        state.setPremium(true)
        assertEquals(NotShownReason.PREMIUM, guard.loadBlock(AdFormat.BANNER))
    }

    @Test
    fun `no interstitial right after app start`() {
        state.restore(store.load())
        repeat(10) { state.recordAction() }
        assertEquals(NotShownReason.TOO_SOON, guard.showBlock(AdFormat.INTERSTITIAL))
        time.advance(AdGuard.LAUNCH_GRACE_MS)
        assertNull(guard.showBlock(AdFormat.INTERSTITIAL))
    }

    @Test
    fun `interstitial needs new actions after each one`() {
        ready()
        state.recordShown(AdFormat.INTERSTITIAL)
        assertEquals(NotShownReason.NOT_ENOUGH_ACTIONS, guard.showBlock(AdFormat.INTERSTITIAL))
        repeat(3) { state.recordAction() }
        assertNull(guard.showBlock(AdFormat.INTERSTITIAL))
    }

    /** One interstitial was closed just now, then the user did [actions] and [seconds] went by. */
    private fun blockAfter(limits: AdLimits, actions: Int, seconds: Long): NotShownReason? {
        config = testConfig(limits = limits)
        val state = AdsState(FakeStore(SavedAdsState(launches = 5)), time).apply { restore(SavedAdsState(launches = 5)) }
        time.advance(AdGuard.LAUNCH_GRACE_MS)
        state.recordShown(AdFormat.INTERSTITIAL)
        state.recordFullScreenClosed()
        repeat(actions) { state.recordAction() }
        time.advance(seconds * 1_000)
        return AdGuard({ config }, state, { readiness }, time).showBlock(AdFormat.INTERSTITIAL)
    }

    @Test
    fun `with actions and time both set, both must pass`() {
        val both = AdLimits(interstitialEveryActions = 4, interstitialGapSeconds = 90)
        assertEquals(NotShownReason.NOT_ENOUGH_ACTIONS, blockAfter(both, actions = 3, seconds = 90))
        assertEquals(NotShownReason.TOO_SOON, blockAfter(both, actions = 4, seconds = 89))
        assertNull(blockAfter(both, actions = 4, seconds = 90))
    }

    @Test
    fun `0 switches one condition off, down to the AdMob floor`() {
        val onlyTime = AdLimits(interstitialEveryActions = 0, interstitialGapSeconds = 90)
        assertNull(blockAfter(onlyTime, actions = 2, seconds = 90))
        assertEquals(NotShownReason.NOT_ENOUGH_ACTIONS, blockAfter(onlyTime, actions = 1, seconds = 90))

        val onlyActions = AdLimits(interstitialEveryActions = 4, interstitialGapSeconds = 0)
        assertNull(blockAfter(onlyActions, actions = 4, seconds = 30))
        assertEquals(NotShownReason.TOO_SOON, blockAfter(onlyActions, actions = 4, seconds = 29))
    }

    @Test
    fun `an empty id stops the ad on that screen only`() {
        config = testConfig(screenIds = mapOf("home" to mapOf(AdFormat.BANNER to "")))
        ready()
        assertEquals(NotShownReason.EMPTY_ID, guard.loadBlock(AdFormat.BANNER, AdSpot("home")))
        assertNull(guard.loadBlock(AdFormat.BANNER, AdSpot("settings")))
        assertNull(guard.loadBlock(AdFormat.BANNER))
    }

    @Test
    fun `no full-screen ad follows another within the gap, except a rewarded one the user asked for`() {
        ready()
        state.recordFullScreenClosed()
        listOf(AdFormat.INTERSTITIAL, AdFormat.APP_OPEN, AdFormat.REWARDED_INTERSTITIAL).forEach {
            assertEquals(NotShownReason.TOO_SOON, guard.showBlock(it))
        }
        assertNull(guard.showBlock(AdFormat.REWARDED))
        time.advance(AdGuard.MIN_GAP_MS)
        assertNull(guard.showBlock(AdFormat.APP_OPEN))
        assertEquals("the interstitial has its own gap", NotShownReason.TOO_SOON, guard.showBlock(AdFormat.INTERSTITIAL))
    }

    @Test
    fun `no app open ad on the very first launch`() {
        store.saved = SavedAdsState()
        state.restore(store.load())
        assertEquals(NotShownReason.FIRST_LAUNCH, guard.showBlock(AdFormat.APP_OPEN))
        readiness = Readiness.STARTING
        assertEquals("no waiting for the SDK", NotShownReason.FIRST_LAUNCH, guard.showBlock(AdFormat.APP_OPEN))
        time.advance(1_000)
        state.recordLaunch()
        assertTrue(state.isFirstLaunch)
        val secondLaunch = AdsState(store, time).apply { restore(store.load()) }
        secondLaunch.recordLaunch()
        assertFalse(secondLaunch.isFirstLaunch)
    }

    @Test
    fun `session limit is for interstitials only and resets after 30 minutes away, not after a short break`() {
        config = testConfig(limits = AdLimits(interstitialSessionLimit = 1))
        ready()
        AdFormat.entries.forEach(state::recordShown)
        state.recordCollapsibleShown()
        assertEquals(NotShownReason.SESSION_LIMIT, guard.showBlock(AdFormat.INTERSTITIAL))
        (AdFormat.entries - AdFormat.INTERSTITIAL).forEach { assertNull(guard.showBlock(it)) }

        state.onBackground()
        time.advance(60_000)
        assertFalse(state.onForeground())
        assertEquals(NotShownReason.SESSION_LIMIT, guard.loadBlock(AdFormat.INTERSTITIAL))

        state.onBackground()
        time.advance(AdsState.SESSION_TIMEOUT_MS)
        assertTrue(state.onForeground())
        assertNull(guard.loadBlock(AdFormat.INTERSTITIAL))
        assertFalse(state.collapsibleUsed)
    }
}
