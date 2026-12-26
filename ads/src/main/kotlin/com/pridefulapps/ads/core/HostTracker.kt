package com.pridefulapps.ads.core

import java.util.UUID

/**
 * Follows a screen through rotation and theme change. The new instance keeps the ID of the old one,
 * so a result that arrives in between reaches the screen the user really sees.
 */
internal class HostTracker<H : Any> {

    private class Pending<H>(val onDropped: () -> Unit, val block: (H) -> Unit)

    private val live = LinkedHashMap<String, H>()
    private val pending = mutableMapOf<String, MutableList<Pending<H>>>()
    private val awaitingRecreation = mutableSetOf<String>()

    /** The screen on top, or null while the app is in the background. */
    var resumed: H? = null
        private set

    /** The last screen that came to the foreground. */
    var lastStarted: H? = null
        private set

    fun idOf(host: H): String =
        live.entries.firstOrNull { it.value === host }?.key ?: UUID.randomUUID().toString().also { live[it] = host }

    fun find(id: String): H? = live[id]

    fun isResumed(id: String): Boolean = resumed != null && resumed === live[id]

    fun onCreated(host: H, savedId: String?) {
        val id = savedId ?: UUID.randomUUID().toString()
        live[id] = host
        awaitingRecreation -= id
    }

    fun onStarted(host: H) {
        lastStarted = host
    }

    fun onResumed(host: H) {
        resumed = host
    }

    fun onPaused(host: H) {
        if (resumed === host) resumed = null
    }

    fun onDestroyed(host: H, finishing: Boolean) {
        if (resumed === host) resumed = null
        if (lastStarted === host) lastStarted = null
        val id = live.entries.firstOrNull { it.value === host }?.key ?: return
        live.remove(id)
        if (finishing) pending.remove(id)?.forEach { it.onDropped() } else awaitingRecreation += id
    }

    /**
     * Runs [block] on the current instance of the screen as soon as it is on top. Waiting for that keeps
     * fragment transactions legal. If the user has closed the screen, [onDropped] runs instead.
     */
    fun deliver(id: String, onDropped: () -> Unit = {}, block: (H) -> Unit) {
        val host = live[id]
        when {
            host != null && host === resumed -> block(host)
            host != null || id in awaitingRecreation ->
                pending.getOrPut(id, ::mutableListOf) += Pending(onDropped, block)
            else -> onDropped()
        }
    }

    /** Call once the resumed screen has settled. */
    fun flush() {
        val host = resumed ?: return
        val id = idOf(host)
        pending.remove(id)?.forEach { entry ->
            // An earlier block may have closed the screen or opened another one.
            if (resumed === host) entry.block(host) else pending.getOrPut(id, ::mutableListOf) += entry
        }
    }
}
