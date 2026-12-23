package io.github.hazymorning.ginko.update

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** One run at a time per key, [intervalMillis] apart; requests that come before a run starts share it. */
class UpdateThrottle<K : Any>(
    private val scope: CoroutineScope,
    private val intervalMillis: Long,
    private val forcedIntervalMillis: Long,
    private val now: () -> Long,
    private val work: suspend (key: K, force: Boolean) -> Unit,
) {
    private val queues = ConcurrentHashMap<K, Queue>()

    suspend fun request(key: K, force: Boolean, urgent: Boolean = force) =
        queues.computeIfAbsent(key) { Queue(it) }.join(force, urgent).await()

    private class Run {
        var force = false
        val hurried = CompletableDeferred<Unit>()
        lateinit var finished: Deferred<Unit>
    }

    private inner class Queue(private val key: K) {
        private val running = Mutex()
        private var lastStart: Long? = null
        private var next: Run? = null

        @Synchronized
        fun join(force: Boolean, urgent: Boolean): Deferred<Unit> {
            val run = next ?: Run()
            if (force) run.force = true
            if (force || urgent) run.hurried.complete(Unit)
            if (next == null) {
                next = run
                run.finished = scope.async(start = CoroutineStart.LAZY) { running.withLock { execute(run) } }
            }
            return run.finished
        }

        private suspend fun execute(run: Run) {
            lastStart?.let { last ->
                withTimeoutOrNull(last + intervalMillis - now()) { run.hurried.await() }
                delay(last + forcedIntervalMillis - now())
            }
            lastStart = now()
            work(key, begin(run))
        }

        @Synchronized
        private fun begin(run: Run): Boolean {
            next = null
            return run.force
        }
    }
}
