package com.pridefulapps.ads

import com.pridefulapps.ads.core.HostTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostTrackerTest {

    private val hosts = HostTracker<FakeScreen>()
    private val old = FakeScreen("old")
    private val new = FakeScreen("new")
    private val log = mutableListOf<String>()

    private fun open(screen: FakeScreen, savedId: String? = null): String {
        hosts.onCreated(screen, savedId)
        hosts.onStarted(screen)
        hosts.onResumed(screen)
        return hosts.idOf(screen)
    }

    @Test
    fun `runs at once on a resumed screen`() {
        hosts.deliver(open(old)) { log += it.name }
        assertEquals(listOf("old"), log)
    }

    @Test
    fun `waits while the screen is covered`() {
        val id = open(old)
        hosts.onPaused(old)
        hosts.deliver(id) { log += it.name }
        assertTrue(log.isEmpty())
        hosts.onResumed(old)
        hosts.flush()
        hosts.flush()
        assertEquals(listOf("old"), log)
    }

    @Test
    fun `reaches the new instance after rotation`() {
        val id = open(old)
        hosts.onPaused(old)
        hosts.deliver(id) { log += it.name }
        hosts.onDestroyed(old, finishing = false)
        hosts.deliver(id) { log += "second ${it.name}" }
        assertEquals(id, open(new, savedId = id))
        hosts.flush()
        assertEquals(listOf("new", "second new"), log)
    }

    @Test
    fun `drops the callback when the user closed the screen`() {
        val id = open(old)
        hosts.onPaused(old)
        hosts.deliver(id, onDropped = { log += "dropped" }) { log += it.name }
        hosts.onDestroyed(old, finishing = true)
        hosts.deliver(id, onDropped = { log += "dropped too" }) { log += it.name }
        assertEquals(listOf("dropped", "dropped too"), log)
    }

    @Test
    fun `a callback that leaves the screen holds back the ones after it`() {
        val id = open(old)
        hosts.onPaused(old)
        hosts.deliver(id) {
            log += "first"
            hosts.onPaused(old)
        }
        hosts.deliver(id) { log += "second" }
        hosts.onResumed(old)
        hosts.flush()
        assertEquals(listOf("first"), log)
        hosts.onResumed(old)
        hosts.flush()
        assertEquals(listOf("first", "second"), log)
    }
}
