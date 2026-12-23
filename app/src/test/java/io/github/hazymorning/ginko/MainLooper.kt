package io.github.hazymorning.ginko

import android.os.Looper
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf

fun <T> awaitWithClockRunning(future: Future<T>): T {
    while (!future.isDone) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
    return future.get()
}

fun <T> runWithClockRunning(block: suspend () -> T): T =
    awaitWithClockRunning(CompletableFuture.supplyAsync { runBlocking { block() } })
