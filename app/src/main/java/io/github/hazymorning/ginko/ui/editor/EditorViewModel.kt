package io.github.hazymorning.ginko.ui.editor

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.ha.HaEntity
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaRender
import io.github.hazymorning.ginko.ha.HaResult
import io.github.hazymorning.ginko.render.PageMessage
import io.github.hazymorning.ginko.render.RenderErrorText
import io.github.hazymorning.ginko.render.RenderRequest
import io.github.hazymorning.ginko.render.RenderResult
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.template.SourceElements
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.widget.ActionProblem
import io.github.hazymorning.ginko.widget.Hotspot
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetSizes
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface PreviewState {
    data object Waiting : PreviewState

    data class Rendered(
        val bitmap: Bitmap,
        val hotspots: List<Hotspot>,
        val warnings: List<String>,
        val messages: List<PageMessage>,
        /** The source this preview shows, with its tags, to change what a tapped element does. */
        val source: String,
        val tags: List<SourceElements.Tag>,
        /** The tag of each tap area, or null if the page created the element. */
        val hotspotSources: List<Int?>,
        val nodes: List<SourceNode>,
    ) : PreviewState

    data class Failed(val error: String, val messages: List<PageMessage>) : PreviewState

    data object NeedsHomeAssistant : PreviewState

    /** Rendering needs a permission the user has not given yet. */
    data object NeedsPermission : PreviewState
}

sealed interface EditorEvent {
    /** The template was stored; [widgetCount] widgets that show it are being updated. */
    data class Saved(val widgetCount: Int) : EditorEvent

    data object PinUnsupported : EditorEvent

    /** A tapped element got a new action; the change is not saved yet. */
    data object ActionAssigned : EditorEvent

    /** A tapped element now names a Home Assistant entity to show, without a tap action; not saved yet. */
    data class EntityAssigned(val name: String) : EditorEvent

    /** The preview does not show the current code yet, so a tap cannot be matched. */
    data object PreviewOutdated : EditorEvent
}

/** Whether a tapped element can get another action here. */
enum class TargetStatus {
    EDITABLE,

    /** Made by Jinja or a script: it changes in the code. */
    COMPUTED,

    /** The preview shows older code than the editor. */
    OUTDATED,
}

class EditorViewModel(
    private val application: Application,
    private val savedState: SavedStateHandle,
    private val templateId: String,
    widgetError: String?,
) : ViewModel() {
    private val graph = application.graph
    private val events = Channel<EditorEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    val text = TextFieldState()
    var name by mutableStateOf("")
        private set
    var loaded by mutableStateOf(false)
        private set
    var missing by mutableStateOf(false)
        private set
    private var savedSource by mutableStateOf("")

    /** The error a widget reported for this template, shown until dismissed. */
    var widgetError by mutableStateOf(widgetError)
        private set

    /** A save that would overwrite a version stored elsewhere in the meantime; the screen asks first. */
    var conflict by mutableStateOf<PendingSave?>(null)
        private set

    /** Set once a save that should close the editor has started; the screen then leaves. */
    var closeRequested by mutableStateOf(false)
        private set

    /** The last write of this editor; later writes and conflict checks wait for it. */
    private var lastWrite: Job? = null

    val sizes: List<WidgetSize> = (DEFAULT_SIZES + placedWidgetSizes()).distinct()
    var size by mutableStateOf(DEFAULT_SIZES[1])
        private set
    var preview by mutableStateOf<PreviewState>(PreviewState.Waiting)
        private set
    var rendering by mutableStateOf(false)
        private set

    /** Whether the preview shows the dark variant; only templates that follow the theme have one. */
    var previewDark by mutableStateOf(isNight())
        private set
    var themed by mutableStateOf(false)
        private set

    /** What the user allowed this template. */
    var granted by mutableStateOf<Set<String>>(emptySet())
        private set

    /** What the template asks for: by its source, and by what its last preview tried. */
    private var requested by mutableStateOf<Set<String>>(emptySet())

    /** What the page tried without permission in the last preview render. */
    private var lastBlocked = emptySet<String>()

    /** Requested but not allowed: Home Assistant first, then hosts, then actions. */
    val missingPermissions: List<String>
        get() = TemplatePermissions.ordered(requested - granted)

    val hasChanges by derivedStateOf { loaded && !text.text.contentEquals(savedSource) }

    /** The "HA action" insert button is only offered with a configured Home Assistant. */
    val homeAssistantReady: StateFlow<Boolean> = graph.homeAssistant.configured

    suspend fun entities(): HaResult<List<HaEntity>> = graph.homeAssistant.entities()

    init {
        viewModelScope.launch {
            // Unchanged built-in copies are upgraded at process start; the editor shows the result.
            graph.templatesPrepared.await()
            val info = graph.templates.info(templateId)
            name = info?.name.orEmpty()
            granted = info?.permissions.orEmpty()
            val source = graph.templates.source(templateId)
            if (source == null) {
                missing = true
                return@launch
            }
            // Unsaved text from before Android ended the process in the background.
            val unsaved = savedState.get<Bundle>(KEY_UNSAVED)?.getString(KEY_UNSAVED)
            text.setTextAndPlaceCursorAtEnd(unsaved ?: source)
            text.undoState.clearHistory()
            savedSource = source
            loaded = true
            savedState.setSavedStateProvider(KEY_UNSAVED) {
                val current = text.text.toString()
                val keep = hasChanges && current.length <= MAX_UNSAVED_CHARS
                Bundle().apply { if (keep) putString(KEY_UNSAVED, current) }
            }
            val inputs = snapshotFlow { PreviewInputs(text.text.toString(), size, previewDark, granted) }
            inputs.collectLatest { current ->
                // collectLatest cancels the wait (and a running render) on the next keystroke.
                delay(PREVIEW_DELAY_MILLIS)
                renderPreview(current)
            }
        }
    }

    fun selectSize(newSize: WidgetSize) {
        size = newSize
    }

    fun togglePreviewDark() {
        previewDark = !previewDark
    }

    /** Allows what the template asks for; the preview and its widgets render again with it. */
    fun allowRequested() {
        val missing = requested - granted
        if (missing.isEmpty()) return
        granted = granted + missing
        afterWrites { graph.grant(templateId, missing) }
    }

    /** Takes back an allowed [permission]; the preview and the template's widgets render without it. */
    fun revoke(permission: String) {
        granted = granted - permission
        afterWrites { graph.revoke(templateId, setOf(permission)) }
    }

    /** Asks the launcher to place a widget with this template; unsaved changes are saved first. */
    fun addToHomeScreen() {
        if (hasChanges) save()
        if (!graph.pinRequests.request(templateId)) events.trySend(EditorEvent.PinUnsupported)
    }

    fun dismissWidgetError() {
        widgetError = null
    }

    fun showWidgetError(message: String) {
        widgetError = message
    }

    fun insert(snippet: String) {
        text.edit {
            replace(selection.min, selection.max, snippet)
        }
    }

    /** All of the code at once, as one edit that undo takes back. */
    fun replaceAll(code: String) {
        text.edit {
            replace(0, length, code)
            placeCursorBeforeCharAt(0)
        }
    }

    /** What a tap at [x], [y] (bitmap pixels) in the preview refers to, if anything. */
    fun targetAt(x: Int, y: Int): PreviewTarget? {
        val rendered = preview as? PreviewState.Rendered ?: return null
        return PreviewTargets.at(x, y, rendered.hotspots, rendered.hotspotSources, rendered.nodes)
    }

    fun targetOfHotspot(index: Int): PreviewTarget? {
        val rendered = preview as? PreviewState.Rendered ?: return null
        return PreviewTargets.ofHotspot(index, rendered.hotspots, rendered.hotspotSources)
    }

    /** The Home Assistant entity an element without a tap action names (`data-entity`), if any. */
    fun shownEntityOf(target: PreviewTarget): String? {
        if (target.hotspot != null) return null
        val rendered = preview as? PreviewState.Rendered ?: return null
        val tag = target.source?.let(rendered.tags::getOrNull) ?: return null
        return TemplateFeatures.entities(tag.text).firstOrNull()
    }

    fun statusOf(target: PreviewTarget): TargetStatus {
        val rendered = preview as? PreviewState.Rendered
        if (rendered == null || rendered.source != text.text.toString()) return TargetStatus.OUTDATED
        val tag = target.source?.let(rendered.tags::getOrNull)
        return if (tag == null || tag.dynamic) TargetStatus.COMPUTED else TargetStatus.EDITABLE
    }

    /**
     * Writes [choice] into the element's tag, or removes its action for null; a Home Assistant
     * entity without a tap action only names the entity. It is an edit like typing: undo takes it
     * back, and saving stores it.
     */
    fun assignAction(target: PreviewTarget, choice: ActionChoice?) {
        val rendered = preview as? PreviewState.Rendered
        val tag = target.source?.let { rendered?.tags?.getOrNull(it) }
        if (statusOf(target) != TargetStatus.EDITABLE || tag == null) {
            events.trySend(EditorEvent.PreviewOutdated)
            return
        }
        val retagged =
            SourceElements.retag(
                tag,
                choice?.attributes.orEmpty(),
                choice?.label?.takeIf(String::isNotBlank),
            )
        text.edit { replace(tag.start, tag.end, retagged) }
        val event =
            if (choice is ActionChoice.HomeAssistant && choice.effect == ActionChoice.HomeAssistant.Effect.SHOW) {
                EditorEvent.EntityAssigned(choice.entity.name)
            } else {
                EditorEvent.ActionAssigned
            }
        events.trySend(event)
    }

    /**
     * Stores the source and re-renders every widget that shows this template; with [close] the
     * editor closes once the write has started. If another editor or a reload from the URL stored a
     * different version since this editor loaded or saved the template, [conflict] asks first.
     */
    fun save(close: Boolean = false) {
        val source = text.text.toString()
        viewModelScope.launch {
            lastWrite?.join()
            val stored = graph.templates.source(templateId)
            when {
                // Deleted meanwhile; writing would leave a file without an entry in the list.
                stored == null -> missing = true

                stored != savedSource && stored != source -> conflict = PendingSave(source, close)

                else -> write(source, close)
            }
        }
    }

    fun overwrite() {
        val pending = conflict ?: return
        conflict = null
        write(pending.source, pending.close)
    }

    fun keepEditing() {
        conflict = null
    }

    /** Takes over a version stored elsewhere while this editor was in the background, unless it has own changes. */
    fun reloadIfUnchanged() {
        if (!loaded) return
        viewModelScope.launch {
            lastWrite?.join()
            // Permissions may have been given elsewhere, for example when a widget tap asked.
            graph.templates.info(templateId)?.let { granted = it.permissions }
            val stored = graph.templates.source(templateId) ?: return@launch
            if (!hasChanges && stored != savedSource) {
                text.setTextAndPlaceCursorAtEnd(stored)
                text.undoState.clearHistory()
                savedSource = stored
            }
        }
    }

    private fun write(source: String, close: Boolean) {
        if (close) closeRequested = true
        afterWrites {
            graph.templates.save(templateId, source)
            savedSource = source
            events.trySend(EditorEvent.Saved(graph.templateChanged(templateId, source)))
        }
    }

    /**
     * Runs [change] after the earlier writes, in the app scope, so leaving the editor right after a
     * change does not cancel it; [reloadIfUnchanged] waits for it before reading the template again.
     */
    private fun afterWrites(change: suspend () -> Unit) {
        val previous = lastWrite
        lastWrite =
            graph.scope.launch {
                previous?.join()
                change()
            }
    }

    /** The source to write and whether to close afterwards, kept while the overwrite question is open. */
    class PendingSave(val source: String, val close: Boolean)

    private data class PreviewInputs(
        val source: String,
        val size: WidgetSize,
        val dark: Boolean,
        val granted: Set<String>,
    )

    private suspend fun renderPreview(inputs: PreviewInputs) {
        val source = inputs.source
        val features = TemplateFeatures.of(source)
        themed = features.themed
        val permissions = TemplatePermissions.forRender(inputs.granted)
        val askedBySource = TemplatePermissions.requestedBy(source)
        // Until this render reports what the page tried, what the last one found stays: no flicker.
        requested = askedBySource + lastBlocked
        rendering = true
        try {
            if (TemplatePermissions.lacksDataPermission(features, permissions)) {
                preview = PreviewState.NeedsPermission
                return
            }
            val data = graph.widgetData.forTemplate(features, permissions)
            // Marked, so a tap in the preview leads back to the element's tag.
            val annotated = SourceElements.annotate(source)
            val rendered = graph.homeAssistant.document(annotated.html, features, permissions.homeAssistant)
            val document =
                when (rendered) {
                    is HaRender.Ready -> rendered.document

                    HaRender.NotConfigured -> {
                        preview = PreviewState.NeedsHomeAssistant
                        return
                    }

                    is HaRender.Failed -> {
                        preview = PreviewState.Failed(HaErrorText.of(application, rendered.error), emptyList())
                        return
                    }
                }
            val dark = features.themed && inputs.dark
            val result =
                graph.renderer.render(
                    RenderRequest(
                        document.html,
                        inputs.size,
                        dark,
                        features.async,
                        permissions,
                        inspect = true,
                        data = data,
                        homeAssistant = document.homeAssistant,
                    ),
                )
            lastBlocked = result.blocked
            requested = askedBySource + result.blocked
            preview =
                when (result) {
                    is RenderResult.Success -> {
                        val hotspots = Hotspot.from(result.elements)
                        PreviewState.Rendered(
                            bitmap = result.bitmap,
                            hotspots = hotspots,
                            warnings = warnings(features, result.elements.size, hotspots, document),
                            messages = result.messages,
                            source = source,
                            tags = annotated.tags,
                            hotspotSources =
                                result.elements.take(hotspots.size).map {
                                    it.data[SourceElements.MARKER_KEY]?.toIntOrNull()
                                },
                            nodes = result.nodes,
                        )
                    }

                    is RenderResult.Failure -> PreviewState.Failed(
                        RenderErrorText.of(application, result.error),
                        result.messages,
                    )
                }
        } finally {
            rendering = false
        }
    }

    private fun warnings(
        features: TemplateFeatures,
        elementCount: Int,
        hotspots: List<Hotspot>,
        document: HaDocument,
    ): List<String> = buildList {
        // An optional template's widget shows no error, so the editor says why Home Assistant data is missing.
        document.problem?.let { problem ->
            val shown = if (document.homeAssistant) R.string.warning_ha_last_render else R.string.warning_ha_source
            add(application.getString(shown, HaErrorText.of(application, problem)))
        }
        features.invalidRefresh?.let { add(application.getString(R.string.warning_refresh_invalid, it)) }
        if (elementCount > Hotspot.MAX_PER_WIDGET) {
            add(application.getString(R.string.warning_too_many_actions, elementCount, Hotspot.MAX_PER_WIDGET))
        }
        hotspots.forEachIndexed { index, hotspot ->
            val action = hotspot.action as? ParsedAction.Invalid ?: return@forEachIndexed
            add(application.getString(R.string.warning_invalid_action, index + 1, problemText(action.problem)))
        }
    }

    private fun problemText(problem: ActionProblem): String = when (problem) {
        is ActionProblem.UnknownType -> application.getString(R.string.problem_unknown_type, problem.raw)
        ActionProblem.MissingTarget -> application.getString(R.string.problem_missing_target)
        is ActionProblem.UnknownAppRole -> application.getString(R.string.problem_unknown_app_role, problem.name)
        ActionProblem.UriWithoutScheme -> application.getString(R.string.problem_uri_without_scheme)
        ActionProblem.FileUri -> application.getString(R.string.problem_file_uri)
        ActionProblem.MissingIntentAction -> application.getString(R.string.problem_missing_intent_action)
        ActionProblem.ClassWithoutPackage -> application.getString(R.string.problem_class_without_package)
        is ActionProblem.InvalidJson -> application.getString(R.string.problem_invalid_json, problem.attribute)
        ActionProblem.InvalidHomeAssistantService -> application.getString(R.string.problem_ha_service)
        ActionProblem.InvalidHomeAssistantTarget -> application.getString(R.string.problem_ha_target)
        is ActionProblem.TooLarge -> application.getString(R.string.problem_too_large, problem.limitBytes)
    }

    private fun isNight(): Boolean = application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    private fun placedWidgetSizes(): List<WidgetSize> {
        val manager = AppWidgetManager.getInstance(application)
        return graph.updater.placedWidgetIds().flatMap { WidgetSizes.from(manager.getAppWidgetOptions(it)) }
    }

    companion object {
        private const val PREVIEW_DELAY_MILLIS = 500L
        private const val KEY_UNSAVED = "unsaved"

        /** Saved state goes through one transaction of about 1 MB; longer text is not kept. */
        private const val MAX_UNSAVED_CHARS = 100_000
        private val DEFAULT_SIZES = listOf(WidgetSize(110f, 110f), WidgetSize(250f, 110f), WidgetSize(250f, 250f))

        fun factory(templateId: String, widgetError: String?) = viewModelFactory {
            initializer {
                EditorViewModel(checkNotNull(this[APPLICATION_KEY]), createSavedStateHandle(), templateId, widgetError)
            }
        }
    }
}
