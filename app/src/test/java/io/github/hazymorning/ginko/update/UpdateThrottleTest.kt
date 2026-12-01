package io.github.hazymorning.ginko.update

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

// currentTime (virtual time) is still marked experimental in kotlinx-coroutines-test.
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateThrottleTest {
    private data class Run(val key: Int, val force: Boolean, val at: Long)

    private fun TestScope.throttle(runs: MutableList<Run>, workMillis: Long, intervalMillis: Long = 500) =
        UpdateThrottle<Int>(backgroundScope, intervalMillis, 500, { currentTime }) { key, force ->
            runs += Run(key, force, currentTime)
            delay(workMillis)
        }

    @Test
    fun `requests for a waiting run are merged and force flags combined`() = runTest {
        val runs = mutableListOf<Run>()
        val throttle = throttle(runs, workMillis = 100)
        listOf(false, true, false).map { force -> launch { throttle.request(1, force) } }.joinAll()
        assertThat(runs).containsExactly(Run(1, true, 0))
    }

    @Test
    fun `at most one run per key every interval`() = runTest {
        val runs = mutableListOf<Run>()
        val throttle = throttle(runs, workMillis = 100)
        throttle.request(1, false)
        delay(50)
        listOf(1, 1, 2).map { key -> launch { throttle.request(key, false) } }.joinAll()
        assertThat(runs.filter { it.key == 1 }.map { it.at }).containsExactly(0L, 500L).inOrder()
        assertThat(runs.filter { it.key == 2 }.map { it.at }).containsExactly(150L)
    }

    @Test
    fun `a forced request does not wait the long interval`() = runTest {
        val runs = mutableListOf<Run>()
        val throttle = throttle(runs, workMillis = 100, intervalMillis = 5_000)
        throttle.request(1, false)
        val unforced = launch { throttle.request(1, false) }
        delay(1_000)
        val forced = launch { throttle.request(1, true) }
        joinAll(unforced, forced)
        assertThat(runs.map { it.at }).containsExactly(0L, 1_100L).inOrder()
        assertThat(runs.last().force).isTrue()
    }

    @Test
    fun `urgent requests wait the short interval without forcing`() = runTest {
        val runs = mutableListOf<Run>()
        val throttle = throttle(runs, workMillis = 100, intervalMillis = 5_000)
        throttle.request(1, false)
        throttle.request(1, force = false, urgent = true)
        assertThat(runs).containsExactly(Run(1, false, 0), Run(1, false, 500)).inOrder()
    }

    @Test
    fun `unforced requests wait the long interval`() = runTest {
        val runs = mutableListOf<Run>()
        val throttle = throttle(runs, workMillis = 100, intervalMillis = 5_000)
        throttle.request(1, false)
        throttle.request(1, false)
        assertThat(runs.map { it.at }).containsExactly(0L, 5_000L).inOrder()
    }

    @Test
    fun `a request during a run is rendered again afterwards`() = runTest {
        val runs = mutableListOf<Run>()
        val throttle = throttle(runs, workMillis = 1_000)
        val first = launch { throttle.request(1, false) }
        delay(10)
        val second = launch { throttle.request(1, true) }
        joinAll(first, second)
        assertThat(runs).containsExactly(Run(1, false, 0), Run(1, true, 1_000)).inOrder()
    }
}
