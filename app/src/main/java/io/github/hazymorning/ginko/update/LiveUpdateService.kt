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
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LiveUpdateService : Service() {
    private val whileScreenOn = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active = false
    private val homeAssistantTemplates = MutableStateFlow(emptySet<String>())

    private val events =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> resume()
                    Intent.ACTION_SCREEN_OFF -> pause()
                    else -> if (active) whileScreenOn.launch { update(tick = true) }
                }
            }
        }

    override fun onCreate() {
        super.onCreate()
        running = true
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
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            }
        ContextCompat.registerReceiver(this, events, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (getSystemService(PowerManager::class.java).isInteractive) resume()
        graph.scope.launch { stopIfNotNeeded() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent): IBinder? = null

    override fun onDestroy() {
        running = false
        unregisterReceiver(events)
        pause()
        super.onDestroy()
    }

    private suspend fun stopIfNotNeeded() {
        if (!graph.settings.current().liveUpdates || graph.scheduler.periodicWidgets().isEmpty()) stopSelf()
    }

    private fun resume() {
        if (active) return
        active = true
        whileScreenOn.launch {
            graph.renderer.setLiveUpdates(true)
            update(tick = false)
        }
        whileScreenOn.launch { followHomeAssistant() }
    }

    private fun pause() {
        active = false
        whileScreenOn.coroutineContext.cancelChildren()
        graph.scope.launch { graph.renderer.setLiveUpdates(false) }
    }

    private suspend fun update(tick: Boolean) {
        val periodic = graph.scheduler.periodicWidgets()
        homeAssistantTemplates.value =
            withContext(Dispatchers.Default) {
                periodic.values.map { it.templateId }.distinct().mapNotNull { homeAssistantTemplate(it) }.toSet()
            }
        graph.updater.update(periodic.keys, force = false, tick = tick)
    }

    private suspend fun homeAssistantTemplate(templateId: String): String? {
        val permissions = TemplatePermissions.forRender(graph.templates.info(templateId)?.permissions.orEmpty())
        return graph.templates.source(templateId)?.takeIf { source ->
            TemplatePermissions.rendersWithHomeAssistant(TemplateFeatures.of(source), permissions)
        }
    }

    private suspend fun followHomeAssistant() {
        val connection = graph.settings.settings.map { it.homeAssistant }.distinctUntilChanged()
        combine(homeAssistantTemplates, connection) { templates, _ -> templates }.collectLatest { templates ->
            if (templates.isNotEmpty()) {
                graph.homeAssistant.follow(templates) { template ->
                    whileScreenOn.launch { graph.updater.homeAssistantChanged(widgetsShowing(template)) }
                }
            }
        }
    }

    private suspend fun widgetsShowing(template: String): Set<Int> = graph.scheduler
        .periodicWidgets()
        .filterValues { graph.templates.source(it.templateId) == template }
        .keys

    private fun notification(): Notification {
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.live_updates_channel),
                NotificationManager.IMPORTANCE_MIN,
            )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open =
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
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

        @Volatile
        var running = false
            private set
    }
}
