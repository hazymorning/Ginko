package io.github.hazymorning.ginko.ui.templates

import android.app.Application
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
import io.github.hazymorning.ginko.template.ImportedTemplate
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateSharing
import io.github.hazymorning.ginko.ui.common.whileShown
import io.github.hazymorning.ginko.widget.WidgetSizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TemplateListEvent {
    data class OpenEditor(val templateId: String) : TemplateListEvent

    data class Share(val intent: Intent) : TemplateListEvent

    data class Message(val text: String) : TemplateListEvent

    data class Deleted(val info: TemplateInfo, val source: String) : TemplateListEvent
}

data class TemplateItem(
    val info: TemplateInfo,
    val widgetCount: Int,
    val previewSize: WidgetSize,
    val newer: BuiltInTemplate? = null,
)

data class TemplateListState(val items: List<TemplateItem>, val hasWidgets: Boolean)

class TemplateListViewModel(private val application: Application) : ViewModel() {
    private val graph = application.graph
    private val events = Channel<TemplateListEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    val state: StateFlow<TemplateListState?> =
        combine(graph.templates.templates, graph.widgets.all) { templates, records ->
            val configuration = application.resources.configuration
            val placed = WidgetSizes.placed(application)
            val widgetsByTemplate =
                records.entries
                    .filter { it.key in placed }
                    .groupBy({ it.value.templateId }, { it.key })
            val newWidget = WidgetSizes.newWidget(WidgetSizes.grid(application, placed), configuration)
            val items =
                templates.map { info ->
                    val widgetIds = widgetsByTemplate[info.id].orEmpty()
                    // As in the editor: the smallest of the template's widgets, where text is cut off first.
                    val size =
                        widgetIds
                            .mapNotNull { WidgetSizes.shown(placed.getValue(it), configuration) }
                            .minByOrNull(WidgetSize::area)
                    TemplateItem(info, widgetIds.size, size ?: newWidget, graph.templates.newerBuiltIn(info))
                }
            TemplateListState(items, hasWidgets = widgetsByTemplate.isNotEmpty())
        }.flowOn(Dispatchers.Default)
            .whileShown(viewModelScope, null)

    val canAddToHomeScreen: Boolean = graph.pinRequests.supported

    var importing by mutableStateOf(false)
        private set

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

    fun importDocument(uri: Uri) = load(::addToGallery) {
        graph.importer.fromDocument(uri, application.getString(R.string.template_imported_name))
    }

    fun importUrl(url: String) = load(::addToGallery) { graph.importer.fromUrl(url) }

    fun reload(template: TemplateInfo) {
        val url = template.sourceUrl ?: return
        load({ replaceSource(template, it.source) }) { graph.importer.fromUrl(url) }
    }

    private fun load(use: suspend (ImportedTemplate) -> TemplateListEvent, import: suspend () -> ImportResult) {
        viewModelScope.launch {
            importing = true
            val event =
                when (val result = import()) {
                    is ImportResult.Imported -> use(result.template)
                    is ImportResult.Failed -> TemplateListEvent.Message(importErrorText(result.error))
                }
            events.send(event)
            importing = false
        }
    }

    private suspend fun addToGallery(imported: ImportedTemplate): TemplateListEvent {
        val template = graph.templates.create(imported.name, imported.source, imported.sourceUrl)
        return TemplateListEvent.OpenEditor(template.id)
    }

    private suspend fun replaceSource(template: TemplateInfo, source: String): TemplateListEvent {
        withContext(NonCancellable) {
            // Permissions first: new code must never run with the old ones.
            val permissions = graph.templates.info(template.id)?.permissions.orEmpty()
            graph.templates.setPermissions(template.id, TemplatePermissions.keptOnReload(permissions))
            graph.templates.save(template.id, source)
            graph.templateChanged(template.id, source)
        }
        return TemplateListEvent.Message(application.getString(R.string.template_reloaded, template.name))
    }

    fun update(template: TemplateInfo, builtIn: BuiltInTemplate) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                graph.templateChanged(template.id, graph.templates.updateToBuiltIn(template.id, builtIn))
            }
            events.send(TemplateListEvent.Message(application.getString(R.string.template_updated, template.name)))
        }
    }

    fun rename(template: TemplateInfo, name: String) {
        viewModelScope.launch { graph.templates.rename(template.id, name.trim()) }
    }

    fun duplicate(template: TemplateInfo) {
        viewModelScope.launch { graph.templates.duplicate(template.id) }
    }

    fun delete(template: TemplateInfo) {
        graph.scope.launch {
            val info = graph.templates.info(template.id) ?: return@launch
            val source = graph.templates.source(template.id) ?: return@launch
            graph.templates.delete(template.id)
            graph.templateChanged(template.id, source = null)
            events.send(TemplateListEvent.Deleted(info, source))
        }
    }

    fun restore(info: TemplateInfo, source: String) {
        graph.scope.launch {
            graph.templates.restore(info, source)
            graph.templateChanged(info.id, source)
        }
    }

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

    private fun importErrorText(error: ImportError): String = when (error) {
        ImportError.InvalidUrl -> application.getString(R.string.import_error_url)
        is ImportError.HttpStatus -> application.getString(R.string.import_error_http, error.code)
        ImportError.TooLarge -> application.getString(R.string.import_error_size)
        ImportError.NotText -> application.getString(R.string.import_error_type)
        is ImportError.Network -> application.getString(R.string.import_error_network, error.detail)
        ImportError.Unreadable -> application.getString(R.string.import_error_file)
    }

    companion object {
        val Factory = viewModelFactory { initializer { TemplateListViewModel(checkNotNull(this[APPLICATION_KEY])) } }
    }
}
