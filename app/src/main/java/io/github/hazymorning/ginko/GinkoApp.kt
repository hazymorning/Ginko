package io.github.hazymorning.ginko

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.webkit.ProcessGlobalConfig
import androidx.webkit.WebViewFeature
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
import io.github.hazymorning.ginko.render.forgetBrowsingData
import io.github.hazymorning.ginko.settings.SettingsStore
import io.github.hazymorning.ginko.sources.PlaceSearch
import io.github.hazymorning.ginko.sources.ReceivedValueStore
import io.github.hazymorning.ginko.sources.WeatherRepository
import io.github.hazymorning.ginko.sources.WidgetDataSource
import io.github.hazymorning.ginko.template.DataKind
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplateImporter
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateRepository
import io.github.hazymorning.ginko.update.PendingWorkKeeper
import io.github.hazymorning.ginko.update.RenderWorker
import io.github.hazymorning.ginko.update.UpdateScheduler
import io.github.hazymorning.ginko.update.ValueUpdates
import io.github.hazymorning.ginko.update.WidgetUpdater
import io.github.hazymorning.ginko.widget.DefaultApps
import io.github.hazymorning.ginko.widget.PinRequests
import io.github.hazymorning.ginko.widget.WidgetStore
import java.io.IOException
import java.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

open class GinkoApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        keepHostsFromSettingCookies()
        graph = AppGraph(this)
        PendingWorkKeeper.scheduleBeforeAnyOtherWork(this)
        graph.scope.launch {
            val changedByAppUpdate = graph.templatesPrepared.await()
            graph.renderWidgetsUsing(changedByAppUpdate)
        }
        renderAgainAfterThemeChange()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    setInFront(true)
                    graph.updates.checkAtStart { graph.settings.current().lookForUpdates }
                }

                override fun onStop(owner: LifecycleOwner) = setInFront(false)
            },
        )
    }

    /** Partitioned cookies are the one kind that hosts allowed for a template could set, and they would stay. */
    private fun keepHostsFromSettingCookies() {
        val feature = WebViewFeature.STARTUP_FEATURE_CONFIGURE_PARTITIONED_COOKIES
        if (!WebViewFeature.isStartupFeatureSupported(this, feature)) return
        ProcessGlobalConfig.apply(ProcessGlobalConfig().setPartitionedCookiesEnabled(this, false))
    }

    private fun setInFront(front: Boolean) {
        graph.updates.setInFront(front)
        graph.scope.launch { graph.renderer.setScreensVisible(front) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        renderAgainAfterThemeChange()
    }

    private fun renderAgainAfterThemeChange() {
        graph.scope.launch(Dispatchers.IO) {
            val current = themeFingerprint()
            val state = getSharedPreferences(STATE, MODE_PRIVATE)
            val last = state.getString(KEY_THEME, null)
            if (last == current) return@launch
            state.edit { putString(KEY_THEME, current) }
            if (last != null) RenderWorker.enqueue(this@GinkoApp, widgetIds = null, force = false)
        }
    }

    private fun themeFingerprint(): String {
        val configuration = resources.configuration
        return "night=${configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK};" +
            "font=${configuration.fontScale};weight=${configuration.fontWeightAdjustment};" +
            SystemColors.cssVariables(this, dark = false) + SystemColors.cssVariables(this, dark = true)
    }

    private companion object {
        const val STATE = "state"
        const val KEY_THEME = "theme"
    }
}

class AppGraph(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_TIMEOUT)
            .readTimeout(READ_TIMEOUT)
            .callTimeout(CALL_TIMEOUT)
            .build()
    val localNetwork =
        LocalNetwork {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
                context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) ==
                PackageManager.PERMISSION_GRANTED
        }
    val settings = SettingsStore(context)

    /** No redirects: the token must not follow one to another server. */
    private val homeAssistantHttp =
        HaHttp(http.newBuilder().followRedirects(false).addInterceptor(localNetwork).build())
    val homeAssistant = HomeAssistant(settings, homeAssistantHttp)
    val homeAssistantDiscovery = HaDiscovery(context)
    private val defaultApps = DefaultApps(context)
    val appIcons = AppIcons(context.packageManager, defaultApps)
    val renderer = WidgetRenderer(context, appIcons, homeAssistant.images)
    val templates = TemplateRepository(context)
    val weather = WeatherRepository(context, http)
    val receivedValues = ReceivedValueStore(context)
    val widgetData = WidgetDataSource(context, settings, weather, receivedValues)
    val placeSearch = PlaceSearch(http)

    val templatesPrepared: Deferred<List<String>> =
        scope.async {
            try {
                templates.prepare()
            } catch (_: IOException) {
                // A full disk keeps the old copies until a later start.
                emptyList()
            }
        }
    val previews = TemplatePreviews(context, templates, templatesPrepared, homeAssistant, renderer, widgetData)
    val importer = TemplateImporter(context.contentResolver, http.newBuilder().followSslRedirects(false).build())
    val widgets = WidgetStore(context)
    val scheduler = UpdateScheduler(context, widgets, settings)
    val pinRequests = PinRequests(context, templates, widgets, scheduler)
    val updater =
        WidgetUpdater(
            context,
            renderer,
            defaultApps,
            templates,
            templatesPrepared,
            widgets,
            scheduler,
            homeAssistant,
            widgetData,
            scope,
        )
    private val valueUpdates = ValueUpdates(context, updater::hasJustFailed)
    private val apkInstaller = ApkInstaller(context)

    /** An update may take as long as it needs, but never comes over plain http. */
    val updates =
        UpdateController(
            http.newBuilder().callTimeout(Duration.ZERO).followSslRedirects(false).build(),
            context.getString(R.string.app_version),
            scope,
            context.cacheDir.resolve("update"),
            apkInstaller::isOurs,
            apkInstaller::install,
        )

    suspend fun grant(templateId: String, permissions: Set<String>) {
        // A template that may show values from other apps is of no use while they are turned off.
        if (TemplatePermissions.VALUES in permissions) receivedValues.turnOn()
        templates.grant(templateId, permissions)
        renderWidgetsUsing(setOf(templateId))
    }

    suspend fun revoke(templateId: String, permissions: Set<String>) {
        templates.revoke(templateId, permissions)
        renderWidgetsUsing(setOf(templateId))
    }

    /** Earlier versions of the app left more behind than this one does. */
    suspend fun forgetLeftovers() {
        forgetBrowsingData(context)
        weather.forgetAllBut(settings.current().place)
    }

    suspend fun homeAssistantConfigured() {
        previews.clear()
        RenderWorker.enqueue(context, widgetIds = null, force = true)
        scheduler.reconcile()
    }

    suspend fun templateChanged(templateId: String, source: String?): Int {
        val widgetIds = widgets.idsUsing(setOf(templateId))
        if (widgetIds.isEmpty()) return 0
        widgets.setPeriodic(templateId, source != null && TemplateFeatures.of(source).needsPeriodicUpdates)
        RenderWorker.enqueue(context, widgetIds, force = true)
        scheduler.reconcile()
        return widgetIds.size
    }

    suspend fun renderWidgetsUsing(templateIds: Collection<String>) {
        val widgetIds = widgets.idsUsing(templateIds)
        if (widgetIds.isNotEmpty()) RenderWorker.enqueue(context, widgetIds, force = true)
    }

    suspend fun bluetoothChanged(connected: Boolean) {
        val widgetIds = widgetsWith { _, source -> DataKind.BLUETOOTH in TemplateFeatures.of(source).data }
        if (widgetIds.isEmpty()) return
        RenderWorker.enqueue(context, widgetIds, force = false)
        if (connected) RenderWorker.enqueue(context, widgetIds, force = false, delay = UNTIL_BATTERY_LEVEL)
    }

    /** Updates the widgets that show a value from another app with one of these [names]. */
    suspend fun valuesChanged(names: Set<String>) {
        if (names.isEmpty()) return
        val widgetIds =
            widgetsWith { info, source ->
                TemplatePermissions.VALUES in info.permissions &&
                    TemplateFeatures.of(source).let { names.any(it::showsReceived) }
            }
        valueUpdates.enqueue(widgetIds)
    }

    private suspend fun widgetsWith(template: (TemplateInfo, source: String) -> Boolean): IntArray =
        withContext(Dispatchers.Default) {
            val matching =
                widgets.records().values.map { it.templateId }.distinct().filter { templateId ->
                    val info = templates.info(templateId)
                    val source = templates.source(templateId)
                    info != null && source != null && template(info, source)
                }
            widgets.idsUsing(matching)
        }

    private companion object {
        val CONNECT_TIMEOUT = 10.seconds.toJavaDuration()
        val READ_TIMEOUT = 15.seconds.toJavaDuration()
        val CALL_TIMEOUT = 30.seconds.toJavaDuration()

        /** A device tells its battery level only some time after it has connected. */
        val UNTIL_BATTERY_LEVEL = 10.seconds.toJavaDuration()
    }
}

val Context.graph: AppGraph get() = (applicationContext as GinkoApp).graph
