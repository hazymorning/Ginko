package io.github.hazymorning.ginko

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.hazymorning.ginko.appupdate.ApkInstaller
import io.github.hazymorning.ginko.appupdate.UpdateController
import io.github.hazymorning.ginko.ha.HaDiscovery
import io.github.hazymorning.ginko.ha.HaHttp
import io.github.hazymorning.ginko.ha.HomeAssistant
import io.github.hazymorning.ginko.ha.LocalNetwork
import io.github.hazymorning.ginko.render.AppIcons
import io.github.hazymorning.ginko.render.SystemColors
import io.github.hazymorning.ginko.render.TemplatePreviews
import io.github.hazymorning.ginko.render.WidgetRenderer
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.sources.CalendarEvents
import io.github.hazymorning.ginko.sources.PlaceSearch
import io.github.hazymorning.ginko.sources.WeatherRepository
import io.github.hazymorning.ginko.sources.WidgetDataSource
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplateImporter
import io.github.hazymorning.ginko.template.TemplateRepository
import io.github.hazymorning.ginko.update.FrameRenderer
import io.github.hazymorning.ginko.update.PendingWorkKeeper
import io.github.hazymorning.ginko.update.RenderWorker
import io.github.hazymorning.ginko.update.UpdateScheduler
import io.github.hazymorning.ginko.update.WidgetUpdater
import io.github.hazymorning.ginko.widget.ActionIntents
import io.github.hazymorning.ginko.widget.DefaultApps
import io.github.hazymorning.ginko.widget.PinRequests
import io.github.hazymorning.ginko.widget.SnapshotStore
import io.github.hazymorning.ginko.widget.WidgetProvider
import io.github.hazymorning.ginko.widget.WidgetStore
import io.github.hazymorning.ginko.widget.WidgetViews
import java.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

open class GinkoApp : Application() {
    lateinit var graph: AppGraph
        private set

    /** Night mode and system colors the widgets were last rendered with; a change re-renders them. */
    private var theme = ""

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        // Before anything else enqueues work: see PendingWorkKeeper for the loop it prevents.
        PendingWorkKeeper.schedule(this)
        theme = themeFingerprint()
        val graph = graph
        // Widgets of templates an app update changed render again, even without another trigger.
        graph.scope.launch { graph.renderWidgetsUsing(graph.templatesPrepared.await()) }
        // In front while any of the app's activities is started; widget renders and the live service
        // never count, so updates are not looked for in the background.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    graph.updates.setInFront(true)
                    // Acts on the first call only: the app's start, not a return to it.
                    graph.updates.checkAtStart { graph.settings.current().lookForUpdates }
                }

                override fun onStop(owner: LifecycleOwner) = graph.updates.setInFront(false)
            },
        )
    }

    // A new wallpaper or theme brings new system colors, and night mode changes widgets drawn in one
    // theme only; widgets follow right away while the process runs (otherwise at their next render).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val current = themeFingerprint()
        if (current != theme) {
            theme = current
            RenderWorker.enqueue(this, widgetIds = null, force = false)
        }
    }

    private fun themeFingerprint(): String =
        "night=${resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK};" +
            SystemColors.cssVariables(this, dark = false) + SystemColors.cssVariables(this, dark = true)
}

/** The app's long-lived objects, created once per process, and the steps that change several of them. */
class AppGraph(private val context: Context) {
    /** Work that must outlive the caller, such as a render other callers wait for. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_TIMEOUT)
            .readTimeout(READ_TIMEOUT)
            .callTimeout(CALL_TIMEOUT)
            .build()
    val localNetwork =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            LocalNetwork(enforced = true) {
                context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) ==
                    PackageManager.PERMISSION_GRANTED
            }
        } else {
            LocalNetwork(enforced = false) { true }
        }
    val settings = SettingsStore(context)

    /**
     * No redirects, so the token never follows a redirect to another server; over plain http only
     * addresses in the local network (see HaHttp).
     */
    private val homeAssistantHttp = HaHttp(http.newBuilder().followRedirects(false).build())
    val homeAssistant = HomeAssistant(settings, homeAssistantHttp, localNetwork, scope)
    val homeAssistantDiscovery = HaDiscovery(context)
    private val defaultApps = DefaultApps(context)
    val appIcons = AppIcons(context.packageManager, defaultApps)
    val renderer = WidgetRenderer(context, appIcons, homeAssistant.images)
    val templates = TemplateRepository(context)
    val weather = WeatherRepository(context, http)
    val calendar = CalendarEvents(context)
    val widgetData = WidgetDataSource(context, settings, weather, calendar)
    val placeSearch = PlaceSearch(http)

    /** [TemplateRepository.prepare] at process start; renders wait for it. */
    val templatesPrepared: Deferred<List<String>> = scope.async { templates.prepare() }
    val previews = TemplatePreviews(context, templates, templatesPrepared, homeAssistant, renderer, widgetData)
    val importer = TemplateImporter(context.contentResolver, http.newBuilder().followSslRedirects(false).build())
    val widgets = WidgetStore(context)
    val scheduler = UpdateScheduler(context, widgets, settings) { WidgetProvider.placedWidgetIds(context) }
    val pinRequests = PinRequests(context, templates, widgets, scheduler)
    val snapshots = SnapshotStore(context)
    val actionIntents = ActionIntents(context, defaultApps)
    val widgetViews = WidgetViews(context, actionIntents)
    val updater =
        WidgetUpdater(
            context,
            FrameRenderer(context, renderer),
            templates,
            templatesPrepared,
            widgets,
            snapshots,
            widgetViews,
            actionIntents,
            scheduler,
            homeAssistant,
            widgetData,
            scope,
        )
    private val apkInstaller = ApkInstaller(context)

    /**
     * Without the call timeout: an APK takes longer than a forecast on a slow connection, and the read
     * timeout still ends a stalled download. No redirect from https to http on the way to the APK.
     */
    val updates =
        UpdateController(
            http.newBuilder().callTimeout(Duration.ZERO).followSslRedirects(false).build(),
            context.getString(R.string.app_version),
            scope,
            context.cacheDir.resolve("update"),
            apkInstaller::isOurs,
            apkInstaller::install,
        )

    /** Allows [permissions] for a template; its widgets render with them right away. */
    suspend fun grant(templateId: String, permissions: Set<String>) {
        templates.grant(templateId, permissions)
        renderWidgetsUsing(setOf(templateId))
    }

    /** Takes [permissions] back from a template; its widgets render without them right away. */
    suspend fun revoke(templateId: String, permissions: Set<String>) {
        templates.revoke(templateId, permissions)
        renderWidgetsUsing(setOf(templateId))
    }

    /**
     * Renders the widgets showing a template again after its [source] changed, or after it was deleted
     * (null), and returns how many there are. Called from a visible screen, so the live service may
     * start right away if one of them now needs it, which Android does not allow from the background.
     */
    suspend fun templateChanged(templateId: String, source: String?): Int {
        val widgetIds = widgets.idsUsing(templateId)
        if (widgetIds.isEmpty()) return 0
        widgets.setPeriodic(templateId, source != null && TemplateFeatures.of(source).needsPeriodicUpdates)
        RenderWorker.enqueue(context, widgetIds.toIntArray(), force = true)
        scheduler.reconcile()
        return widgetIds.size
    }

    /** Renders the widgets showing one of [templateIds] again, even if nothing else changed. */
    suspend fun renderWidgetsUsing(templateIds: Collection<String>) {
        val widgetIds = widgets.records().filterValues { it.templateId in templateIds }.keys
        if (widgetIds.isNotEmpty()) RenderWorker.enqueue(context, widgetIds.toIntArray(), force = true)
    }

    private var startedScreens = 0

    /** Render sessions are kept while one of the app's screens is in the foreground, where previews render. */
    fun trackScreen(lifecycle: Lifecycle) {
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = screensStarted(1)

                override fun onStop(owner: LifecycleOwner) = screensStarted(-1)
            },
        )
    }

    private fun screensStarted(change: Int) {
        val wasVisible = startedScreens > 0
        startedScreens += change
        val visible = startedScreens > 0
        if (visible != wasVisible) scope.launch { renderer.setScreensVisible(visible) }
    }

    private companion object {
        val CONNECT_TIMEOUT = 10.seconds.toJavaDuration()
        val READ_TIMEOUT = 15.seconds.toJavaDuration()
        val CALL_TIMEOUT = 30.seconds.toJavaDuration()
    }
}

val Context.graph: AppGraph get() = (applicationContext as GinkoApp).graph
