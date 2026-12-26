package com.pridefulapps.ads.core

import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.config.AdsConfigParser
import com.pridefulapps.ads.config.RemoteConfigSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The values in force: the built-in ones, then the saved ones, then what Remote Config brings. Main thread only. */
internal class LiveConfig(
    private val parser: AdsConfigParser,
    private val remote: RemoteConfigSource,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val isOnline: () -> Boolean,
    private val onFetched: () -> Unit,
) {
    private enum class Fetch { RUNNING, DONE, FAILED }

    var current: AdsConfig = parser.parse(emptyMap())
        private set

    private var status = Fetch.RUNNING
    private val waiting = mutableListOf<() -> Unit>()

    /** The values of the last fetch, which are on the device already. */
    suspend fun load() {
        current = parser.parse(withContext(io) { remote.read() })
    }

    fun fetch() {
        status = Fetch.RUNNING
        remote.refresh { isActivated ->
            scope.launch {
                if (isActivated) load()
                status = if (isActivated) Fetch.DONE else Fetch.FAILED
                onFetched()
                val callbacks = waiting.toList()
                waiting.clear()
                callbacks.forEach { it() }
            }
        }
    }

    /**
     * Right away when Remote Config is already here. Also runs after a failed fetch, with the values of the last one.
     */
    fun whenFetched(onDone: () -> Unit) {
        if (status == Fetch.FAILED && isOnline()) fetch()
        if (status == Fetch.RUNNING) waiting += onDone else onDone()
    }
}
