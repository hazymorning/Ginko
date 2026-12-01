package io.github.hazymorning.ginko.ui.configure

import android.app.Application
import android.appwidget.AppWidgetManager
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
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplateInfo
import io.github.hazymorning.ginko.update.RenderWorker
import io.github.hazymorning.ginko.widget.WidgetSizes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ConfigureEvent {
    data class OpenEditor(val templateId: String) : ConfigureEvent

    /** The widget shows the chosen template; [liveUpdates] if it is updated by the live service. */
    data class Applied(val liveUpdates: Boolean) : ConfigureEvent
}

/** Choosing, creating and editing the template of one widget. */
class ConfigureViewModel(private val application: Application, private val widgetId: Int) : ViewModel() {
    private val graph = application.graph
    private val events = Channel<ConfigureEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    /** The widget's size on the home screen (portrait), so previews look like the widget. */
    val size: WidgetSize =
        WidgetSizes.from(AppWidgetManager.getInstance(application).getAppWidgetOptions(widgetId)).firstOrNull()
            ?: DEFAULT_SIZE

    val templates: StateFlow<List<TemplateInfo>> =
        graph.templates.templates.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            emptyList(),
        )

    /** For each template, how many other widgets show it (and would change with it). */
    val otherUses: StateFlow<Map<String, Int>> =
        graph.widgets.all
            .map { records ->
                records
                    .filterKeys { it != widgetId }
                    .values
                    .groupingBy { it.templateId }
                    .eachCount()
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    /** False for a widget being placed, true for one that already shows a template. */
    var configured by mutableStateOf(false)
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var applying by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            val current = graph.widgets.record(widgetId)?.templateId
            configured = current != null
            // A widget placed from the app's "add to home screen" starts with that template.
            selected = current ?: graph.pinRequests.recentRequest()
        }
    }

    fun select(templateId: String) {
        selected = templateId
    }

    fun edit() {
        val templateId = selected ?: return
        events.trySend(ConfigureEvent.OpenEditor(templateId))
    }

    /** Edits a copy of the selected template, so the other widgets that show it stay as they are. */
    fun editCopy() {
        val templateId = selected ?: return
        viewModelScope.launch {
            val copy = graph.templates.duplicate(templateId) ?: return@launch
            selected = copy.id
            events.send(ConfigureEvent.OpenEditor(copy.id))
        }
    }

    fun createTemplate() {
        viewModelScope.launch {
            val template = graph.templates.createFromSkeleton(application.getString(R.string.template_new_name))
            selected = template.id
            events.send(ConfigureEvent.OpenEditor(template.id))
        }
    }

    fun apply() {
        val templateId = selected ?: return
        if (applying) return
        applying = true
        viewModelScope.launch {
            val source = graph.templates.source(templateId)
            if (source == null) {
                // Deleted in the meantime (the selection then shows nothing).
                selected = null
                applying = false
                return@launch
            }
            val periodic = TemplateFeatures.of(source).needsPeriodicUpdates
            graph.widgets.bind(widgetId, templateId, periodic)
            RenderWorker.enqueue(application, intArrayOf(widgetId), force = true)
            // Started here, while an activity is visible, Android allows the live service to start.
            graph.scheduler.reconcile()
            events.send(ConfigureEvent.Applied(periodic && graph.settings.current().liveUpdates))
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** Two by two cells, for launchers that report no size before the widget is placed. */
        private val DEFAULT_SIZE = WidgetSize(180f, 180f)

        fun factory(widgetId: Int) =
            viewModelFactory { initializer { ConfigureViewModel(checkNotNull(this[APPLICATION_KEY]), widgetId) } }
    }
}
