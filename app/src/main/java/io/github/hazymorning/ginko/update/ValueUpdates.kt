package io.github.hazymorning.ginko.update

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.work.WorkManager
import java.time.Duration

/** Updates widgets for values from other apps, which can send as often as they like. Used on the main thread. */
class ValueUpdates(private val context: Context, private val hasJustFailed: (widgetId: Int) -> Boolean) {
    private val power = context.getSystemService(PowerManager::class.java)

    /** When the last update of a widget reads the values, which can still be ahead. */
    private val lastReads = mutableMapOf<Int, Long>()

    /**
     * While the screen is on, a value shows at once, up to twice a second. While it is off, nobody looks: an update
     * then waits for what else is being sent, and one a minute is enough, as for a page that has just failed.
     */
    fun enqueue(widgetIds: IntArray) {
        val screenOn = power.isInteractive
        val gather = if (screenOn) 0 else GATHER_MILLIS
        val now = SystemClock.elapsedRealtime()
        val byRead =
            widgetIds.groupBy {
                val interval = if (screenOn && !hasJustFailed(it)) SHORT_INTERVAL_MILLIS else LONG_INTERVAL_MILLIS
                nextRead(lastReads[it], now, gather, interval)
            }
        for ((read, ids) in byRead) {
            if (read == null) continue
            ids.forEach { lastReads[it] = read }
            // WorkManager would keep every finished update for a day, and there can be two a second.
            WorkManager.getInstance(context).pruneWork()
            RenderWorker.enqueue(
                context,
                ids.toIntArray(),
                force = false,
                delay = Duration.ofMillis(read - gather - now),
                urgent = true,
                gather = Duration.ofMillis(gather),
            )
        }
    }

    /** Null where the last update has yet to read the values, so that it shows what is new, too. */
    private fun nextRead(last: Long?, now: Long, gather: Long, interval: Long): Long? = when {
        last == null || last > now + interval -> now + gather
        last > now -> null
        else -> maxOf(now + gather, last + interval)
    }

    private companion object {
        const val SHORT_INTERVAL_MILLIS = 500L
        const val LONG_INTERVAL_MILLIS = 60_000L
        const val GATHER_MILLIS = 2_000L
    }
}
