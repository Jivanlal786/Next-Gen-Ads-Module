package com.pridefulapps.ads

import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.SavedAdsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdsStateTest {

    private val time = FakeTime()
    private val store = FakeStore()
    private val state = AdsState(store, time)

    @Test
    fun `a process start without a screen is not a launch`() {
        repeat(3) { AdsState(store, time).restore(store.load()) }
        assertEquals(0, store.saved.launches)
        state.restore(store.load())
        state.recordLaunch()
        assertTrue("a push before the first start changes nothing", state.isFirstLaunch)
    }

    @Test
    fun `a launch counts once, whether the disk was read before or after`() {
        state.recordLaunch()
        state.recordLaunch()
        state.restore(store.load())
        state.recordLaunch()
        assertEquals(1, store.saved.launches)

        val next = AdsState(store, time)
        next.restore(store.load())
        next.recordLaunch()
        next.recordLaunch()
        assertEquals(2, store.saved.launches)
        assertFalse(next.isFirstLaunch)
    }

    @Test
    fun `premium set before the disk is read wins and keeps the saved launches`() {
        store.saved = SavedAdsState(premium = false, launches = 7)
        state.setPremium(true)
        assertEquals(7, store.saved.launches)
        state.restore(store.load())
        assertEquals(SavedAdsState(premium = true, launches = 7), store.saved)
    }

    @Test
    fun `a trip out of the app skips one app open ad`() {
        state.returnSkip.skipNext()
        state.returnSkip.onScreenPaused()
        assertTrue(state.returnSkip.consume())
        assertFalse(state.returnSkip.consume())
    }

    @Test
    fun `a skip that was not needed doesn't hit a later return`() {
        state.returnSkip.skipNext()
        state.returnSkip.onScreenPaused()
        state.returnSkip.onScreenBack()
        assertFalse("the share sheet closed without leaving the app", state.returnSkip.consume())
    }

    @Test
    fun `a skip set while the screen is settling stays`() {
        state.returnSkip.skipNext()
        state.returnSkip.onScreenBack()
        assertTrue(state.returnSkip.consume())
    }

    @Test
    fun `time away is measured per trip`() {
        state.onBackground()
        time.advance(12_000)
        state.onForeground()
        assertEquals(12_000, state.lastAwayMs)
    }

    @Test
    fun `the consent answer is remembered for the next launch, and a later no replaces it`() {
        state.restore(store.load())
        assertFalse(state.hadConsent)
        state.recordConsent(true)
        assertTrue(AdsState(store, time).apply { restore(store.load()) }.hadConsent)
        state.recordConsent(false)
        assertFalse(AdsState(store, time).apply { restore(store.load()) }.hadConsent)
    }
}
