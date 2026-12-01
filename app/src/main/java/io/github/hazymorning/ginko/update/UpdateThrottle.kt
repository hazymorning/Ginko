package io.github.hazymorning.ginko.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs [work] for a key at most once per [intervalMillis], or per [forcedIntervalMillis] when a
 * request is urgent (someone waits for it; forced requests always are). Requests that arrive while
 * a run for the same key is still waiting join that run, so intermediate states are merged into
 * one render; `force` flags of joined requests are combined. Runs execute in [scope], so a caller
 * that goes away does not cancel a render other callers wait for.
 */
class UpdateThrottle<K>(
    private val scope: CoroutineScope,
    private val intervalMillis: Long,
    private val forcedIntervalMillis: Long,
    private val now: () -> Long,
    private val work: suspend (key: K, force: Boolean) -> Unit,
) {
    private val state = Mutex()
    private val waiting = mutableMapOf<K, Deferred<Unit>>()
    private val forced = mutableSetOf<K>()
    private val hurried = mutableSetOf<K>()
    private val lastStart = mutableMapOf<K, Long>()
    private val running = mutableMapOf<K, Mutex>()

    /** Wakes a waiting run when a forced request joins it, so it waits only the shorter interval. */
    private val wakeUps = mutableMapOf<K, CompletableDeferred<Unit>>()

    suspend fun request(key: K, force: Boolean, urgent: Boolean = force) {
        val run =
            state.withLock {
                if (force) forced += key
                if (urgent || force) {
                    hurried += key
                    wakeUps[key]?.complete(Unit)
                }
                waiting.getOrPut(key) { scope.async { execute(key) } }
            }
        run.await()
    }

    private suspend fun execute(key: K) {
        val lock = state.withLock { running.getOrPut(key) { Mutex() } }
        lock.withLock {
            while (true) {
                val wakeUp = CompletableDeferred<Unit>()
                val wait =
                    state.withLock {
                        wakeUps[key] = wakeUp
                        val interval = if (key in hurried) forcedIntervalMillis else intervalMillis
                        lastStart[key]?.let { it + interval - now() } ?: 0L
                    }
                if (wait <= 0) break
                withTimeoutOrNull(wait) { wakeUp.await() }
            }
            val force =
                state.withLock {
                    // From here on, new requests start a new run that sees the newer state.
                    waiting.remove(key)
                    wakeUps.remove(key)
                    hurried.remove(key)
                    lastStart[key] = now()
                    forced.remove(key)
                }
            work(key, force)
        }
    }
}
