package com.pridefulapps.ads.core

import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun interface Cancellable {
    fun cancel()
}

internal fun interface AdScheduler {
    fun schedule(delayMs: Long, action: () -> Unit): Cancellable
}

internal class CoroutineAdScheduler(private val scope: CoroutineScope) : AdScheduler {
    override fun schedule(delayMs: Long, action: () -> Unit): Cancellable {
        val job = scope.launch {
            delay(delayMs)
            action()
        }
        return Cancellable { job.cancel() }
    }
}

private const val MAX_JITTER_MS = 500L

/** Retries for single loads. Google's preloaders and banner refresh have their own. */
internal class RetryPolicy(private val jitterMs: () -> Long = { Random.nextLong(MAX_JITTER_MS) }) {

    /** Delay before the next try, or null to give up. [attempt] is 0 for the first failure. */
    fun delayFor(attempt: Int, error: AdLoadError): Long? =
        if (error.isTransient && attempt < MAX_RETRIES) (BASE_DELAY_MS shl attempt) + jitterMs() else null

    private companion object {
        const val MAX_RETRIES = 3
        const val BASE_DELAY_MS = 1_000L
    }
}

/**
 * @param isTransient true for network, timeout and server errors. "No fill" is not worth a retry.
 * @param isNetwork true when there was no connection, so a waiting user should not be kept.
 */
internal data class AdLoadError(val code: String, val isTransient: Boolean, val isNetwork: Boolean = false)
