package com.pridefulapps.ads

import com.pridefulapps.ads.nativead.ClickReload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickReloadTest {

    private val time = FakeTime()
    private var isEnabled = true
    private var isSeen = true
    private var requests = 0
    private val reload = ClickReload(time, time, { isEnabled }, { isSeen }, { requests++ })

    private fun adIsOld() {
        reload.onLoaded()
        time.advance(ClickReload.MIN_AGE_MS)
    }

    @Test
    fun `switched off, a click changes nothing`() {
        isEnabled = false
        adIsOld()
        reload.onClicked()
        reload.tryNow()
        isEnabled = true
        reload.tryNow()
        assertEquals("a click from before counts for nothing", 0, requests)
    }

    @Test
    fun `without a click nothing reloads`() {
        adIsOld()
        reload.tryNow()
        time.advance(600_000)
        assertEquals(0, requests)
    }

    @Test
    fun `the click itself doesn't reload, coming back does, once`() {
        adIsOld()
        reload.onClicked()
        reload.onClicked()
        assertEquals(0, requests)
        repeat(3) { reload.tryNow() }
        assertEquals(1, requests)
        reload.onLoaded()
        time.advance(600_000)
        reload.tryNow()
        assertEquals(1, requests)
    }

    @Test
    fun `an ad younger than 60 seconds waits, with one request at the end`() {
        reload.onLoaded()
        time.advance(20_000)
        reload.onClicked()
        repeat(3) { reload.tryNow() }
        time.advance(39_999)
        assertEquals(0, requests)
        time.advance(1)
        assertEquals(1, requests)
        time.advance(600_000)
        assertEquals(1, requests)
    }

    @Test
    fun `no request while the user doesn't see the ad`() {
        reload.onLoaded()
        reload.onClicked()
        reload.tryNow()
        isSeen = false
        time.advance(600_000)
        assertEquals("screen off, app in the background or a screen without ads", 0, requests)
        isSeen = true
        reload.tryNow()
        assertEquals(1, requests)
    }

    @Test
    fun `switched off while it waits, nothing reloads`() {
        reload.onLoaded()
        reload.onClicked()
        reload.tryNow()
        isEnabled = false
        time.advance(600_000)
        assertEquals(0, requests)
    }

    @Test
    fun `a failed reload needs another click and another 60 seconds`() {
        adIsOld()
        reload.onClicked()
        reload.tryNow()
        reload.onFailed()
        reload.tryNow()
        assertFalse(reload.isWaiting)
        assertEquals(1, requests)

        reload.onClicked()
        reload.tryNow()
        time.advance(59_999)
        assertEquals(1, requests)
        time.advance(1)
        assertEquals(2, requests)
    }

    @Test
    fun `a click during the reload starts no second one`() {
        adIsOld()
        reload.onClicked()
        reload.tryNow()
        assertTrue(reload.isLoading)
        reload.onClicked()
        reload.tryNow()
        assertEquals(1, requests)
        reload.onLoaded()
        assertFalse("that click was for the ad that is gone", reload.isWaiting)
    }

    @Test
    fun `closing the ad stops the waiting reload`() {
        reload.onLoaded()
        reload.onClicked()
        reload.tryNow()
        reload.reset()
        time.advance(600_000)
        reload.tryNow()
        assertEquals(0, requests)
    }
}
