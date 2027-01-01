package io.github.hazymorning.ginko.update

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.webkit.WebViewCompat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaError
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaRender
import io.github.hazymorning.ginko.ha.HomeAssistant
import io.github.hazymorning.ginko.render.SystemColors
import io.github.hazymorning.ginko.render.WidgetRenderer
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.sources.WidgetDataSource
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateRepository
import io.github.hazymorning.ginko.ui.MainActivity
import io.github.hazymorning.ginko.widget.ActionIntents
import io.github.hazymorning.ginko.widget.ConfigureActivity
import io.github.hazymorning.ginko.widget.DefaultApps
import io.github.hazymorning.ginko.widget.TapContext
import io.github.hazymorning.ginko.widget.WidgetErrorActivity
import io.github.hazymorning.ginko.widget.WidgetFrame
import io.github.hazymorning.ginko.widget.WidgetRecord
import io.github.hazymorning.ginko.widget.WidgetSizes
import io.github.hazymorning.ginko.widget.WidgetStore
import io.github.hazymorning.ginko.widget.WidgetViews
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WidgetUpdater(
    private val context: Context,
    renderer: WidgetRenderer,
    defaultApps: DefaultApps,
    private val templates: TemplateRepository,
    private val templatesPrepared: Deferred<*>,
    private val widgets: WidgetStore,
    private val scheduler: UpdateScheduler,
    private val homeAssistant: HomeAssistant,
    private val widgetData: WidgetDataSource,
    scope: CoroutineScope,
) {
    private val manager = AppWidgetManager.getInstance(context)
    private val frameRenderer = FrameRenderer(context, renderer)
    private val intents = ActionIntents(context, defaultApps)
    private val views = WidgetViews(context, intents)
    private val throttle =
        UpdateThrottle<Int>(scope, MIN_INTERVAL_MILLIS, FORCED_INTERVAL_MILLIS, SystemClock::elapsedRealtime) {
                widgetId,
                force,
            ->
            withContext(Dispatchers.Default) {
                try {
                    updateOrShowFault(widgetId, force)
                } catch (_: IOException) {
                    shown -= widgetId
                    staleOnDisk += widgetId
                }
            }
        }

    private val shown = ConcurrentHashMap<Int, Shown>()

    private class Shown(val hash: String, val storedKey: String, val storedAt: Long)

    private val staleOnDisk: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    private val failures = ConcurrentHashMap<Int, Failure>()

    private class Failure(val kind: String, val count: Int, val homeAssistant: Boolean, val shownAsMessage: Boolean) {
        private val at = SystemClock.elapsedRealtime()

        fun isWithin(millis: Long): Boolean = SystemClock.elapsedRealtime() - at < millis

        fun isBackingOff(): Boolean {
            val steps = (count - 1).coerceAtMost(MAX_BACKOFF_STEPS)
            return isWithin((BACKOFF_START_MILLIS shl steps).coerceAtMost(BACKOFF_MAX_MILLIS))
        }
    }

    suspend fun update(widgetIds: Collection<Int>, force: Boolean, tick: Boolean = false, urgent: Boolean = force) =
        coroutineScope {
            widgetIds
                .filterNot { tick && failures[it]?.isBackingOff() == true }
                .forEach { widgetId -> launch { throttle.request(widgetId, force, urgent) } }
        }

    /** New states can end any error, but a page that just failed waits a minute instead of failing with every one. */
    suspend fun homeAssistantChanged(widgetIds: Collection<Int>) = update(
        widgetIds.filterNot { widgetId ->
            failures[widgetId]?.let { !it.homeAssistant && it.isWithin(BACKOFF_START_MILLIS) } == true
        },
        force = false,
    )

    /** Whether an update of the widget has shown an error within the last minute, and none has done better since. */
    fun hasJustFailed(widgetId: Int): Boolean = failures[widgetId]?.isWithin(BACKOFF_START_MILLIS) == true

    suspend fun shownHash(widgetId: Int): String? = shown[widgetId]?.hash ?: widgets.record(widgetId)?.renderedHash

    private suspend fun updateOrShowFault(widgetId: Int, force: Boolean) {
        try {
            updateNow(widgetId, force)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (fault: RuntimeException) {
            val message = context.getString(R.string.widget_fault, fault.toString())
            val tap = errorTap(widgetId, widgets.record(widgetId)?.templateId, message, homeAssistant = false)
            showMessage(widgetId, R.string.widget_error_tap, R.drawable.ic_error_circle, tap)
        }
    }

    private suspend fun updateNow(widgetId: Int, force: Boolean) {
        templatesPrepared.await()
        val record = widgets.record(widgetId)
        val info = record?.let { templates.info(it.templateId) }
        val source = info?.let { templates.source(it.id) }
        if (record == null || info == null || source == null) {
            return showMessage(widgetId, R.string.widget_tap_to_set_up, R.drawable.ic_touch_app, setupTap(widgetId))
        }
        val features = TemplateFeatures.of(source)
        val permissions = TemplatePermissions.forRender(info.permissions)
        if (TemplatePermissions.lacksDataPermission(features, permissions)) {
            val tap = permissionTap(widgetId, info.id)
            return showMessage(widgetId, R.string.widget_needs_permission, R.drawable.ic_shield, tap)
        }
        val document =
            when (val answer = homeAssistant.document(source, features, permissions.homeAssistant, retryNow = force)) {
                is HaRender.Ready -> answer.document

                HaRender.NotConfigured -> {
                    // It can show the home that the app was signed in to.
                    widgets.forgetPicture(widgetId)
                    val tap = settingsTap(widgetId)
                    return showMessage(widgetId, R.string.needs_home_assistant, R.drawable.ic_home, tap)
                }

                is HaRender.Failed -> return showHomeAssistantError(widgetId, info, answer.error)
            }
        val data = widgetData.forTemplate(features, permissions, userAsked = force)
        val sizes = sizes(widgetId)
        val removedMeanwhile = sizes.isEmpty()
        if (removedMeanwhile) return
        val night = context.resources.configuration.isNightModeActive
        val bothThemes = features.themed && !(features.needsPeriodicUpdates && LiveUpdateService.running)
        val inputs =
            RenderInputs(
                html = document.html,
                sizes = sizes,
                density = context.resources.displayMetrics.density,
                theme = if (features.themed) themeKey(night.takeUnless { bothThemes }) else null,
                refreshInterval =
                    features.refreshMinutes?.let { RenderInputs.refreshInterval(System.currentTimeMillis(), it) },
                permissions = info.permissions,
                webView = webViewVersion(),
                data = data.version,
                homeAssistant = document.homeAssistant,
                grid = gridOf(features, sizes),
            )
        val previous = shown[widgetId]?.hash ?: record.renderedHash.takeUnless { widgetId in staleOnDisk }
        if (!force && inputs.hash == previous) return
        when (val result = frameRenderer.render(document, sizes, features, night, bothThemes, permissions, data)) {
            is FrameRenderer.Result.Rendered -> {
                val unpermitted = result.blocked - info.permissions
                val warningTap = if (unpermitted.isEmpty()) null else permissionTap(widgetId, info.id)
                val pushed =
                    pushFrames(widgetId, result.frames, night, tapContext(info), warningTap)
                        ?: return showError(widgetId, info, context.getString(R.string.render_error_too_large))
                failures.remove(widgetId)
                remember(widgetId, record, inputs, pushed, features.needsPeriodicUpdates)
                if (record.periodic != features.needsPeriodicUpdates) scheduler.reconcile()
            }

            is FrameRenderer.Result.Failed -> showError(widgetId, info, result.message)
        }
    }

    private suspend fun remember(
        widgetId: Int,
        record: WidgetRecord,
        inputs: RenderInputs,
        frames: List<WidgetFrame>,
        periodic: Boolean,
    ) {
        val storedKey = inputs.copy(refreshInterval = null).hash
        val now = SystemClock.elapsedRealtime()
        val stored = shown[widgetId]?.takeIf { it.storedKey == storedKey && now - it.storedAt < STORE_INTERVAL_MILLIS }
        if (stored == null) {
            widgets.rendered(widgetId, frames, inputs.hash, periodic)
        } else if (record.renderedHash != null) {
            widgets.invalidate(widgetId)
        }
        shown[widgetId] = Shown(inputs.hash, storedKey, stored?.storedAt ?: now)
    }

    private fun pushFrames(
        widgetId: Int,
        frames: List<WidgetFrame>,
        night: Boolean,
        taps: TapContext,
        warningTap: PendingIntent?,
    ): List<WidgetFrame>? = listOf(frames, listOf(frames.first().onlyTheme(night))).firstOrNull { candidate ->
        try {
            manager.updateAppWidget(widgetId, views.content(widgetId, candidate, warningTap, taps))
            true
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun WidgetFrame.onlyTheme(night: Boolean): WidgetFrame = when {
        light == null || dark == null -> this
        night -> copy(light = null)
        else -> copy(dark = null)
    }

    private suspend fun showMessage(widgetId: Int, @StringRes text: Int, @DrawableRes icon: Int, tap: PendingIntent) {
        failures.remove(widgetId)
        shown.remove(widgetId)
        manager.updateAppWidget(widgetId, views.message(context.getString(text), icon, tap, sizes(widgetId)))
        // Last, so that the message shows on a full disk, too.
        widgets.invalidate(widgetId)
    }

    /** Unreachable errors name a new local port each time, but are one and the same outage. */
    private suspend fun showHomeAssistantError(widgetId: Int, info: TemplateInfo, error: HaError) {
        val message = HaErrorText.of(context, error)
        val kind = if (error is HaError.Unreachable) UNREACHABLE else message
        showError(widgetId, info, message, kind, homeAssistant = true)
    }

    /** Keeps the last picture where there is one. A repeat only fits a message again to the widget and the font size. */
    private suspend fun showError(
        widgetId: Int,
        info: TemplateInfo,
        message: String,
        kind: String = message,
        homeAssistant: Boolean = false,
    ) {
        val last = failures[widgetId]?.takeIf { it.kind == kind }
        val frames = if (last == null) widgets.lastFrames(widgetId) else null
        val asMessage = last?.shownAsMessage ?: (frames == null)
        failures[widgetId] = Failure(kind, (last?.count ?: 0) + 1, homeAssistant, asMessage)
        shown.remove(widgetId)
        if (frames != null || asMessage) {
            val tap = errorTap(widgetId, info.id, message, homeAssistant)
            val content =
                if (frames != null) {
                    views.content(widgetId, frames, tap, tapContext(info))
                } else {
                    val text = context.getString(R.string.widget_error_tap)
                    views.message(text, R.drawable.ic_error_circle, tap, sizes(widgetId))
                }
            manager.updateAppWidget(widgetId, content)
        }
        // Last, so that the error shows on a full disk, too.
        widgets.invalidate(widgetId)
    }

    private suspend fun tapContext(info: TemplateInfo) =
        TapContext(info.id, homeAssistantReady = homeAssistant.connection() != null, info.permissions)

    private fun setupTap(widgetId: Int) =
        intents.forAppScreen(widgetId, "setup", ConfigureActivity.reconfigureIntent(context, widgetId))

    private fun settingsTap(widgetId: Int) =
        intents.forAppScreen(widgetId, "settings", MainActivity.settingsIntent(context))

    private fun permissionTap(widgetId: Int, templateId: String) = intents.forAppScreen(
        widgetId,
        "permission",
        MainActivity.editorIntent(context, templateId, context.getString(R.string.permission_needed_message), widgetId),
    )

    private fun errorTap(widgetId: Int, templateId: String?, message: String, homeAssistant: Boolean) =
        intents.forAppScreen(
            widgetId,
            "error",
            WidgetErrorActivity.intent(context, widgetId, templateId, message, homeAssistant),
        )

    private fun webViewVersion(): String =
        WebViewCompat.getCurrentWebViewPackage(context)?.longVersionCode?.toString().orEmpty()

    private fun themeKey(night: Boolean?): String = night?.let { "night=$it;" }.orEmpty() +
        SystemColors.cssVariables(context, dark = false) + SystemColors.cssVariables(context, dark = true)

    private fun gridOf(features: TemplateFeatures, sizes: List<WidgetSize>): String {
        if (!features.usesGrid) return ""
        val grid = WidgetSizes.grid(context)
        return sizes.joinToString { "${grid.cells(it)}" }
    }

    private fun sizes(widgetId: Int): List<WidgetSize> =
        WidgetSizes.from(manager.getAppWidgetOptions(widgetId)).ifEmpty { listOfNotNull(defaultSize(widgetId)) }

    /** For launchers that report no size yet: the size a new widget gets. */
    private fun defaultSize(widgetId: Int): WidgetSize? {
        manager.getAppWidgetInfo(widgetId) ?: return null
        return WidgetSizes.newWidget(WidgetSizes.grid(context), context.resources.configuration)
    }

    private companion object {
        const val MIN_INTERVAL_MILLIS = 5_000L
        const val FORCED_INTERVAL_MILLIS = 500L
        const val STORE_INTERVAL_MILLIS = 15 * 60 * 1000L
        const val BACKOFF_START_MILLIS = 60 * 1000L
        const val BACKOFF_MAX_MILLIS = 15 * 60 * 1000L
        const val MAX_BACKOFF_STEPS = 4
        const val UNREACHABLE = "unreachable"
    }
}
