package io.github.hazymorning.ginko.update

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.webkit.WebViewCompat
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaError
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaRender
import io.github.hazymorning.ginko.ha.HomeAssistant
import io.github.hazymorning.ginko.render.SystemColors
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.sources.WidgetDataSource
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateRepository
import io.github.hazymorning.ginko.ui.MainActivity
import io.github.hazymorning.ginko.widget.ActionIntents
import io.github.hazymorning.ginko.widget.ConfigureActivity
import io.github.hazymorning.ginko.widget.SnapshotStore
import io.github.hazymorning.ginko.widget.TapContext
import io.github.hazymorning.ginko.widget.WidgetErrorActivity
import io.github.hazymorning.ginko.widget.WidgetFrame
import io.github.hazymorning.ginko.widget.WidgetProvider
import io.github.hazymorning.ginko.widget.WidgetSizes
import io.github.hazymorning.ginko.widget.WidgetStore
import io.github.hazymorning.ginko.widget.WidgetViews
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Renders placed widgets and pushes the result to the launcher. */
class WidgetUpdater(
    private val context: Context,
    private val frameRenderer: FrameRenderer,
    private val templates: TemplateRepository,
    /** Template changes of an app update; nothing renders before they are done. */
    private val templatesPrepared: Deferred<*>,
    private val widgets: WidgetStore,
    private val snapshots: SnapshotStore,
    private val views: WidgetViews,
    private val intents: ActionIntents,
    private val scheduler: UpdateScheduler,
    private val homeAssistant: HomeAssistant,
    private val widgetData: WidgetDataSource,
    scope: CoroutineScope,
) {
    private val manager = AppWidgetManager.getInstance(context)
    private val throttle =
        UpdateThrottle<Int>(scope, MIN_INTERVAL_MILLIS, FORCED_INTERVAL_MILLIS, SystemClock::elapsedRealtime) {
                widgetId,
                force,
            ->
            // Reading, packing bitmaps and pushing them stay off the main thread; the renderer
            // moves only the WebView work there.
            withContext(Dispatchers.Default) {
                try {
                    updateNow(widgetId, force)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (unexpected: RuntimeException) {
                    // A fault of the app itself: the widget says so and the editor shows what failed,
                    // instead of the widget waiting forever or the live service ending with the process.
                    showFault(widgetId, unexpected)
                }
            }
        }

    /** What each widget shows, kept in memory so that not every update writes to storage. */
    private val shown = ConcurrentHashMap<Int, Shown>()

    private class Shown(
        val hash: String,
        /** Hash of the inputs except the time: a snapshot with another key is outdated. */
        val storedKey: String,
        val storedAt: Long,
        /** Whether the stored hash is this one; otherwise it was cleared, so a new process renders. */
        val storedHashCurrent: Boolean,
    )

    /** The last error per widget, until the next successful render. */
    private val failures = ConcurrentHashMap<Int, Failure>()

    private class Failure(
        /** What failed, without details that differ between attempts (ports, durations). */
        val kind: String,
        val at: Long,
        val count: Int,
    )

    fun placedWidgetIds(): List<Int> = WidgetProvider.placedWidgetIds(context)

    /**
     * Updates the widgets; with [force] they are rendered even if nothing changed, [urgent] ones
     * soon after a previous render (someone waits for the result). A [tick] (the live service's
     * minute) skips widgets whose last updates failed for a while, so an unreachable server is not
     * asked every minute.
     */
    suspend fun update(widgetIds: Collection<Int>, force: Boolean, tick: Boolean = false, urgent: Boolean = force) =
        coroutineScope {
            widgetIds
                .filterNot { tick && backingOff(it) }
                .forEach { widgetId -> launch { throttle.request(widgetId, force, urgent) } }
        }

    private suspend fun updateNow(widgetId: Int, force: Boolean) {
        templatesPrepared.await()
        val record = widgets.record(widgetId)
        val info = record?.let { templates.info(it.templateId) }
        val source = info?.let { templates.source(it.id) }
        if (record == null || info == null || source == null) {
            showMessage(widgetId, context.getString(R.string.widget_tap_to_set_up), setupTap(widgetId))
            return
        }
        val features = TemplateFeatures.of(source)
        val permissions = TemplatePermissions.forRender(info.permissions)
        if (TemplatePermissions.lacksDataPermission(features, permissions)) {
            showMessage(widgetId, context.getString(R.string.widget_needs_permission), permissionTap(widgetId, info.id))
            return
        }
        // A template that uses Home Assistant only optionally shows without it: no message, no badge.
        val rendered = homeAssistant.document(source, features, permissions.homeAssistant, retryNow = force)
        val document =
            when (rendered) {
                is HaRender.Ready -> rendered.document

                HaRender.NotConfigured -> {
                    showMessage(widgetId, context.getString(R.string.needs_home_assistant), settingsTap(widgetId))
                    return
                }

                is HaRender.Failed -> {
                    val message = HaErrorText.of(context, rendered.error)
                    showError(widgetId, info, message, errorKind(rendered.error), homeAssistant = true)
                    return
                }
            }
        val data = widgetData.forTemplate(features, permissions, userAsked = force)
        val options = manager.getAppWidgetOptions(widgetId)
        val sizes = WidgetSizes.from(options).ifEmpty { listOfNotNull(defaultSize(widgetId)) }
        // No sizes and no provider info: the widget was removed while this update waited.
        if (sizes.isEmpty()) return
        val night = isNight()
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
        val previous = shown[widgetId]?.hash ?: record.renderedHash
        if (!force && inputs.hash == previous) return
        when (val rendered = frameRenderer.render(document, sizes, features, night, bothThemes, permissions, data)) {
            is FrameRenderer.Result.Rendered -> {
                // The page tried something it may not: it shows what it could render, and a badge
                // that leads to the permission in the editor.
                val unpermitted = rendered.blocked - info.permissions
                val errorTap = if (unpermitted.isEmpty()) null else permissionTap(widgetId, info.id)
                val pushed = pushFrames(widgetId, rendered.frames, night, tapContext(info), errorTap)
                if (pushed == null) {
                    showError(widgetId, info, context.getString(R.string.render_error_too_large))
                } else {
                    failures.remove(widgetId)
                    remember(widgetId, inputs, pushed, features)
                    // A template that gained or lost periodic updates changes what has to keep running.
                    if (record.periodic != features.needsPeriodicUpdates) scheduler.reconcile()
                }
            }

            is FrameRenderer.Result.Failed -> showError(widgetId, info, rendered.message)
        }
    }

    /**
     * Keeps the render's hash in memory. Storage (the hash, and the snapshot shown with an error
     * after a restart) is written when anything but the time changed, and otherwise at most every
     * [STORE_INTERVAL_MILLIS], not for every clock minute. In between, the stored hash is cleared
     * once, because it no longer describes what the widget shows.
     */
    private suspend fun remember(
        widgetId: Int,
        inputs: RenderInputs,
        frames: List<WidgetFrame>,
        features: TemplateFeatures,
    ) {
        val storedKey = inputs.copy(refreshInterval = null).hash
        val now = SystemClock.elapsedRealtime()
        val last = shown[widgetId]
        if (last == null || last.storedKey != storedKey || now - last.storedAt >= STORE_INTERVAL_MILLIS) {
            snapshots.save(widgetId, frames)
            widgets.rendered(widgetId, inputs.hash, features.needsPeriodicUpdates)
            shown[widgetId] = Shown(inputs.hash, storedKey, now, storedHashCurrent = true)
        } else {
            if (last.storedHashCurrent) widgets.invalidate(widgetId)
            shown[widgetId] = Shown(inputs.hash, storedKey, last.storedAt, storedHashCurrent = false)
        }
    }

    /** What the widget shows now, to tell whether an update changed it. */
    suspend fun shownHash(widgetId: Int): String? = shown[widgetId]?.hash ?: widgets.record(widgetId)?.renderedHash

    /**
     * An unreachable server is one failure however the attempt ended: the operating system's
     * message names a new local port every time, which would make every attempt look new.
     */
    private fun errorKind(error: HaError): String =
        if (error is HaError.Unreachable) UNREACHABLE else HaErrorText.of(context, error)

    private suspend fun showFault(widgetId: Int, fault: RuntimeException) {
        val message = context.getString(R.string.widget_fault, fault.toString())
        val templateId = widgets.record(widgetId)?.templateId
        val tap =
            intents.forAppScreen(
                widgetId,
                "error",
                WidgetErrorActivity.intent(context, widgetId, templateId, message, homeAssistant = false),
            )
        showMessage(widgetId, context.getString(R.string.widget_error_tap), tap)
    }

    /** A native message instead of the image; the next render pushes the image even with unchanged inputs. */
    private suspend fun showMessage(widgetId: Int, text: String, tap: PendingIntent) {
        failures.remove(widgetId)
        shown.remove(widgetId)
        widgets.invalidate(widgetId)
        push(widgetId, views.message(text, tap))
    }

    /** After failures, ticks wait 1, 2, 4 and 8 minutes, then 15 minutes, before trying again. */
    private fun backingOff(widgetId: Int): Boolean {
        val failure = failures[widgetId] ?: return false
        val steps = (failure.count - 1).coerceIn(0, MAX_BACKOFF_STEPS)
        val wait = (BACKOFF_START_MILLIS shl steps).coerceAtMost(BACKOFF_MAX_MILLIS)
        return SystemClock.elapsedRealtime() - failure.at < wait
    }

    private suspend fun tapContext(info: TemplateInfo) = TapContext(info.id, homeAssistantReady(), info.permissions)

    private fun webViewVersion(): String = WebViewCompat
        .getCurrentWebViewPackage(context)
        ?.longVersionCode
        ?.toString()
        .orEmpty()

    /**
     * Pushes the frames; if the system rejects them for exceeding its bitmap budget (its screen
     * size can differ from our estimate), retries with only the first size in the current theme.
     * Returns the frames actually shown, or null if even that was rejected.
     */
    private fun pushFrames(
        widgetId: Int,
        frames: List<WidgetFrame>,
        night: Boolean,
        taps: TapContext,
        errorTap: PendingIntent?,
    ): List<WidgetFrame>? {
        val candidates = listOf(frames, listOf(frames.first().onlyTheme(night)))
        return candidates.firstOrNull { candidate ->
            try {
                push(widgetId, views.content(widgetId, candidate, errorTap, taps))
                true
            } catch (_: IllegalArgumentException) {
                // Rejected for exceeding the bitmap budget.
                false
            }
        }
    }

    private fun WidgetFrame.onlyTheme(night: Boolean): WidgetFrame = when {
        light == null || dark == null -> this
        night -> copy(light = null)
        else -> copy(dark = null)
    }

    /**
     * Keeps the last good image and adds an error badge that opens the template in the editor.
     * The same error again changes nothing on the widget, so it is not pushed again.
     */
    private suspend fun showError(
        widgetId: Int,
        info: TemplateInfo,
        message: String,
        kind: String = message,
        homeAssistant: Boolean = false,
    ) {
        val last = failures[widgetId]
        val repeated = last?.kind == kind
        failures[widgetId] = Failure(kind, SystemClock.elapsedRealtime(), if (repeated) last.count + 1 else 1)
        // The next update renders again even if the inputs did not change.
        if (shown.remove(widgetId) != null || !repeated) widgets.invalidate(widgetId)
        if (repeated) return
        val tap =
            intents.forAppScreen(
                widgetId,
                "error",
                WidgetErrorActivity.intent(context, widgetId, info.id, message, homeAssistant),
            )
        val frames = snapshots.load(widgetId)
        val content =
            if (frames == null) {
                // Never shown successfully: no image to keep, so the error itself is the content.
                views.message(context.getString(R.string.widget_error_tap), tap)
            } else {
                views.content(widgetId, frames, errorTap = tap, tapContext(info))
            }
        push(widgetId, content)
    }

    /** Read from storage, not from a flow that may not have loaded yet right after process start. */
    private suspend fun homeAssistantReady(): Boolean = homeAssistant.connection() != null

    private fun push(widgetId: Int, content: RemoteViews) {
        manager.updateAppWidget(widgetId, content)
    }

    private fun setupTap(widgetId: Int) =
        intents.forAppScreen(widgetId, "setup", ConfigureActivity.reconfigureIntent(context, widgetId))

    private fun settingsTap(widgetId: Int) =
        intents.forAppScreen(widgetId, "settings", MainActivity.settingsIntent(context))

    private fun permissionTap(widgetId: Int, templateId: String) = intents.forAppScreen(
        widgetId,
        "permission",
        MainActivity.editorIntent(context, templateId, context.getString(R.string.permission_needed_message)),
    )

    private fun isNight(): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The system colors, and [night] for images rendered in one theme only: what the image depends on. */
    private fun themeKey(night: Boolean?): String = night?.let { "night=$it;" }.orEmpty() +
        SystemColors.cssVariables(context, dark = false) + SystemColors.cssVariables(context, dark = true)

    /** The cells of each size, for templates that line up with the home screen grid. */
    private fun gridOf(features: TemplateFeatures, sizes: List<WidgetSize>): String {
        if (!features.usesGrid) return ""
        val grid = WidgetSizes.grid(context)
        return sizes.joinToString { "${grid.cells(it)}" }
    }

    /** Size of a freshly placed widget whose launcher has not reported sizes yet. */
    private fun defaultSize(widgetId: Int): WidgetSize? {
        val density = context.resources.displayMetrics.density
        // Null when the widget was removed meanwhile.
        val info = manager.getAppWidgetInfo(widgetId) ?: return null
        return WidgetSize(info.minWidth / density, info.minHeight / density)
    }

    private companion object {
        /** At most one render per widget in this interval; requests in between are merged. */
        const val MIN_INTERVAL_MILLIS = 5_000L

        /** The same for forced updates (a tap, a saved template), which someone waits for. */
        const val FORCED_INTERVAL_MILLIS = 500L
        const val STORE_INTERVAL_MILLIS = 15 * 60 * 1000L
        const val BACKOFF_START_MILLIS = 60 * 1000L
        const val BACKOFF_MAX_MILLIS = 15 * 60 * 1000L
        const val MAX_BACKOFF_STEPS = 4
        const val UNREACHABLE = "unreachable"
    }
}
