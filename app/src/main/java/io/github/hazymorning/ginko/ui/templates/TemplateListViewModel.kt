package io.github.hazymorning.ginko.ui.templates

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.template.BuiltInTemplate
import io.github.hazymorning.ginko.template.ImportError
import io.github.hazymorning.ginko.template.ImportResult
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateSharing
import io.github.hazymorning.ginko.widget.WidgetProvider
import io.github.hazymorning.ginko.widget.WidgetSizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface TemplateListEvent {
    data class OpenEditor(val templateId: String) : TemplateListEvent

    data class Share(val intent: Intent) : TemplateListEvent

    data class Message(val text: String) : TemplateListEvent

    /** A template was deleted; [restore] with these values brings it back. */
    data class Deleted(val info: TemplateInfo, val source: String) : TemplateListEvent
}

/** A template as the list shows it. */
data class TemplateItem(
    val info: TemplateInfo,
    /** How many widgets on the home screen show it. */
    val widgetCount: Int,
    /** The size of one of those widgets, or a typical widget size. */
    val previewSize: WidgetSize,
)

/** What the template list shows. */
data class TemplateListState(
    val items: List<TemplateItem>,
    /** Whether any widget of the app is on the home screen. */
    val hasWidgets: Boolean,
)

class TemplateListViewModel(private val application: Application) : ViewModel() {
    private val graph = application.graph
    private val events = Channel<TemplateListEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    /** Null until the first values are read. */
    val state: StateFlow<TemplateListState?> =
        combine(graph.templates.templates, graph.widgets.all) { templates, records ->
            val manager = AppWidgetManager.getInstance(application)
            // Only widgets that are still on the home screen count.
            val placed = WidgetProvider.placedWidgetIds(application).toSet()
            val widgetsByTemplate =
                records.entries
                    .filter { it.key in placed }
                    .groupBy({ it.value.templateId }, { it.key })
            val items =
                templates.map { info ->
                    val widgetIds = widgetsByTemplate[info.id].orEmpty()
                    val size =
                        widgetIds.firstNotNullOfOrNull {
                            WidgetSizes
                                .from(
                                    manager.getAppWidgetOptions(it),
                                ).firstOrNull()
                        }
                    TemplateItem(info, widgetIds.size, size ?: DEFAULT_PREVIEW_SIZE)
                }
            TemplateListState(items, hasWidgets = widgetsByTemplate.isNotEmpty())
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    val canAddToHomeScreen: Boolean = graph.pinRequests.supported

    /** True while a file or URL import is running. */
    var importing by mutableStateOf(false)
        private set

    /** A new template from [start], or from the skeleton without one, opened in the editor. */
    fun create(start: BuiltInTemplate?) {
        viewModelScope.launch {
            val template =
                if (start == null) {
                    graph.templates.createFromSkeleton(application.getString(R.string.template_new_name))
                } else {
                    graph.templates.createFromBuiltIn(start)
                }
            events.send(TemplateListEvent.OpenEditor(template.id))
        }
    }

    fun addToHomeScreen(template: TemplateInfo) {
        if (!graph.pinRequests.request(template.id)) {
            events.trySend(TemplateListEvent.Message(application.getString(R.string.pin_unsupported)))
        }
    }

    fun importDocument(uri: Uri) =
        runImport { graph.importer.fromDocument(uri, application.getString(R.string.template_imported_name)) }

    fun importUrl(url: String) = runImport { graph.importer.fromUrl(url) }

    /** Downloads a URL-imported template again and replaces its source. */
    fun reload(template: TemplateInfo) {
        val url = template.sourceUrl ?: return
        viewModelScope.launch {
            importing = true
            when (val result = graph.importer.fromUrl(url)) {
                is ImportResult.Imported -> {
                    // New code from the URL gets no internet access or actions it did not ask for
                    // anew. Permissions change first, so it never runs with the old ones, and in
                    // the app scope, so leaving the list cannot stop the change half-way.
                    graph.scope
                        .launch {
                            val permissions =
                                graph.templates
                                    .info(template.id)
                                    ?.permissions
                                    .orEmpty()
                            graph.templates.setPermissions(template.id, TemplatePermissions.keptOnReload(permissions))
                            graph.templates.save(template.id, result.template.source)
                            graph.templateChanged(template.id, result.template.source)
                        }.join()
                    events.send(
                        TemplateListEvent.Message(application.getString(R.string.template_reloaded, template.name)),
                    )
                }

                is ImportResult.Failed -> events.send(TemplateListEvent.Message(importErrorText(result.error)))
            }
            importing = false
        }
    }

    fun rename(template: TemplateInfo, name: String) {
        viewModelScope.launch { graph.templates.rename(template.id, name.trim()) }
    }

    fun duplicate(template: TemplateInfo) {
        viewModelScope.launch { graph.templates.duplicate(template.id) }
    }

    // In the app scope: leaving the list right after deleting must not cancel the change half-way.
    fun delete(template: TemplateInfo) {
        graph.scope.launch {
            val info = graph.templates.info(template.id) ?: return@launch
            val source = graph.templates.source(template.id) ?: return@launch
            graph.templates.delete(template.id)
            // Widgets showing it fall back to "tap to set up" and need no periodic updates any more.
            graph.templateChanged(template.id, source = null)
            events.send(TemplateListEvent.Deleted(info, source))
        }
    }

    /** Undoes [delete]: the template returns under its id, and its widgets show it again. */
    fun restore(info: TemplateInfo, source: String) {
        graph.scope.launch {
            graph.templates.restore(info, source)
            graph.templateChanged(info.id, source)
        }
    }

    /** Takes back what [template] was allowed; its widgets render again without it. */
    fun revoke(template: TemplateInfo, permission: String) {
        graph.scope.launch { graph.revoke(template.id, setOf(permission)) }
    }

    fun share(template: TemplateInfo) {
        viewModelScope.launch {
            val source = graph.templates.source(template.id) ?: return@launch
            val chooserTitle = application.getString(R.string.template_share_title)
            events.send(
                TemplateListEvent.Share(TemplateSharing.shareIntent(application, template.name, source, chooserTitle)),
            )
        }
    }

    private fun runImport(load: suspend () -> ImportResult) {
        viewModelScope.launch {
            importing = true
            when (val result = load()) {
                is ImportResult.Imported -> {
                    val imported = result.template
                    val template = graph.templates.create(imported.name, imported.source, imported.sourceUrl)
                    events.send(TemplateListEvent.OpenEditor(template.id))
                }

                is ImportResult.Failed -> events.send(TemplateListEvent.Message(importErrorText(result.error)))
            }
            importing = false
        }
    }

    private fun importErrorText(error: ImportError): String = when (error) {
        ImportError.InvalidUrl -> application.getString(R.string.import_error_url)
        is ImportError.HttpStatus -> application.getString(R.string.import_error_http, error.code)
        ImportError.TooLarge -> application.getString(R.string.import_error_size)
        ImportError.NotText -> application.getString(R.string.import_error_type)
        is ImportError.Network -> application.getString(R.string.import_error_network, error.detail)
        ImportError.Unreadable -> application.getString(R.string.import_error_file)
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** About four by two cells on a phone, for templates that are not on the home screen. */
        private val DEFAULT_PREVIEW_SIZE = WidgetSize(300f, 150f)

        val Factory = viewModelFactory { initializer { TemplateListViewModel(checkNotNull(this[APPLICATION_KEY])) } }
    }
}
