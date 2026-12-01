package io.github.hazymorning.ginko.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaLiveTemplates
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps widgets with `widget-refresh` or Home Assistant content current while the screen is on:
 * renders on every minute tick, right after the screen turns on, and on Home Assistant changes
 * through render_template subscriptions. With the screen off it starts no renders and holds no
 * connections; renders that already started finish.
 */
class LiveUpdateService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val events =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> resume()
                    Intent.ACTION_SCREEN_OFF -> pause()
                    Intent.ACTION_TIME_TICK -> if (active) tick()
                }
            }
        }
    private var active = false

    /**
     * Scope of the service's update requests. Cancelling them when the screen turns off keeps them
     * from starting renders; a render already running finishes, because other callers may share it.
     */
    private val requests = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private var homeAssistantJob: Job? = null
    private var followedTemplates = emptySet<String>()

    /** Ticks, screen-on and settings changes may overlap; only one of them restarts following at a time. */
    private val followLock = Mutex()

    /** Home Assistant rejected the token; following waits for new settings instead of retrying. */
    private var homeAssistantRejected = false

    override fun onCreate() {
        super.onCreate()
        running = true
        // The specialUse type exists since Android 14; earlier versions take no type here.
        // https://developer.android.com/develop/background-work/services/fgs/service-types#special-use
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_TIME_TICK)
            }
        ContextCompat.registerReceiver(this, events, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (getSystemService(PowerManager::class.java).isInteractive) resume()
        // After the system restarted this sticky service, it may no longer be needed.
        scope.launch {
            if (!graph.settings.current().liveUpdates || graph.scheduler.periodicWidgetIds().isEmpty()) stopSelf()
        }
        // New Home Assistant settings need a new connection.
        scope.launch {
            graph.settings.settings
                .map { it.homeAssistant }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    homeAssistantRejected = false
                    if (active) followHomeAssistant(restart = true)
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent): IBinder? = null

    override fun onDestroy() {
        running = false
        unregisterReceiver(events)
        pause()
        scope.cancel()
        super.onDestroy()
    }

    private fun resume() {
        active = true
        val graph = graph
        requests.launch {
            graph.renderer.setKeepSession(true)
            followHomeAssistant(restart = false)
            graph.updater.update(graph.scheduler.periodicWidgetIds(), force = false)
        }
    }

    private fun pause() {
        active = false
        requests.coroutineContext.cancelChildren()
        homeAssistantJob?.cancel()
        homeAssistantJob = null
        followedTemplates = emptySet()
        val graph = graph
        // Runs in the app scope: the service scope may already be cancelled.
        graph.scope.launch { graph.renderer.setKeepSession(false) }
    }

    /**
     * Every minute: render periodic widgets and follow templates of newly placed or edited widgets.
     * Overlapping ticks are cheap: the updater merges requests for a widget that is still waiting.
     */
    private fun tick() {
        val graph = graph
        requests.launch {
            followHomeAssistant(restart = false)
            graph.updater.update(graph.scheduler.periodicWidgetIds(), force = false, tick = true)
        }
    }

    /** Subscribes to the Home Assistant templates of the placed widgets while the screen is on. */
    private suspend fun followHomeAssistant(restart: Boolean) = followLock.withLock { follow(restart) }

    private suspend fun follow(restart: Boolean) {
        val graph = graph
        // Optional templates without the Home Assistant permission show their source; nothing to follow.
        val templates =
            graph.scheduler
                .periodicWidgetIds()
                .mapNotNull { widgetId ->
                    val templateId = graph.widgets.record(widgetId)?.templateId ?: return@mapNotNull null
                    val source = graph.templates.source(templateId) ?: return@mapNotNull null
                    val info = graph.templates.info(templateId)
                    val permissions = TemplatePermissions.forRender(info?.permissions.orEmpty())
                    source.takeIf { TemplatePermissions.rendersWithHomeAssistant(TemplateFeatures.of(it), permissions) }
                }.toSet()
        val following = homeAssistantJob?.isActive == true || homeAssistantRejected
        if (!restart && templates == followedTemplates && following) return
        homeAssistantJob?.cancelAndJoin()
        followedTemplates = templates
        // The screen may have turned off while the templates were read.
        if (templates.isEmpty() || !active) return
        homeAssistantJob =
            scope.launch {
                val end =
                    graph.homeAssistant.live.follow(templates) { template ->
                        graph.homeAssistant.changed(template)
                        requests.launch { graph.updater.update(widgetsShowing(template), force = false) }
                    }
                homeAssistantRejected = end == HaLiveTemplates.End.UNAUTHORIZED
            }
    }

    private suspend fun widgetsShowing(template: String): List<Int> {
        val graph = graph
        return graph.scheduler.periodicWidgetIds().filter { widgetId ->
            graph.widgets.record(widgetId)?.let { graph.templates.source(it.templateId) } == template
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.live_updates_channel),
                NotificationManager.IMPORTANCE_MIN,
            ),
        )
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.live_updates_notification))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "live_updates"
        private const val NOTIFICATION_ID = 1

        /** Whether the service runs in this process; periodic work skips its run meanwhile. */
        @Volatile
        var running = false
            private set
    }
}
