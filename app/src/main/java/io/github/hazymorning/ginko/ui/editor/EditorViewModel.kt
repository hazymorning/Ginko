package io.github.hazymorning.ginko.ui.editor

import android.app.Application
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.serialization.saved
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
import io.github.hazymorning.ginko.render.Side
import io.github.hazymorning.ginko.render.SourceNode
import io.github.hazymorning.ginko.render.SystemColors
import io.github.hazymorning.ginko.render.TemplatePreview
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.sources.SampleData
import io.github.hazymorning.ginko.sources.WidgetData
import io.github.hazymorning.ginko.template.DataKind
import io.github.hazymorning.ginko.template.SourceElements
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateVersion
import io.github.hazymorning.ginko.template.WidgetValue
import io.github.hazymorning.ginko.widget.ActionProblem
import io.github.hazymorning.ginko.widget.Hotspot
import io.github.hazymorning.ginko.widget.ParsedAction
import io.github.hazymorning.ginko.widget.WidgetSizes
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull

sealed interface PreviewState {
    data object Waiting : PreviewState

    data class Rendered(
        val bitmap: Bitmap,
        val size: WidgetSize,
        val areas: List<TapArea>,
        val notices: List<EditorNotice>,
        val source: String,
        val tags: List<SourceElements.Tag>,
        val nodes: List<SourceNode>,
        val styles: ShownStyles,
    ) : PreviewState

    data class Failed(val notices: List<EditorNotice>) : PreviewState

    data object NeedsHomeAssistant : PreviewState

    data object NeedsPermission : PreviewState
}

/** A tap area as the editor lists it: [effect] is what a tap does. */
data class TapArea(val hotspot: Hotspot, val effect: String) {
    val works: Boolean get() = hotspot.action is ParsedAction.Valid
}

/** Something to know about the template, at [line] of the code or at no particular one. */
data class EditorNotice(val level: PageMessage.Level, val text: String, val line: Int? = null)

enum class EditorView { DESIGN, CODE }

sealed interface EditorEvent {
    data class Saved(val widgetCount: Int) : EditorEvent

    data object Inserted : EditorEvent

    data class Replaced(val count: Int) : EditorEvent

    /** The whole code is another one now; [message] says which. */
    data class Loaded(val message: Int) : EditorEvent

    data object PinUnsupported : EditorEvent

    /** [shownEntity] names an entity that is only shown: a tap on it does nothing. */
    data class Assigned(val shownEntity: String?) : EditorEvent

    /** The action just picked does nothing, as a script sets another one. The element is at [start] in the code. */
    data class SetByScript(val start: Int) : EditorEvent

    data object PreviewOutdated : EditorEvent
}

enum class TargetStatus {
    EDITABLE,
    COMPUTED,
    OUTDATED,
}

class EditorViewModel(
    private val application: Application,
    private val savedState: SavedStateHandle,
    private val templateId: String,
    widgetError: String?,
    openedFor: Int,
) : ViewModel() {
    private val graph = application.graph
    private val events = Channel<EditorEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    val text = TextFieldState()
    val search = CodeSearch(text)

    var view by mutableStateOf(EditorView.DESIGN)
        private set

    /** Where the code view goes next. */
    var place by mutableStateOf<CodePlace?>(null)
        private set

    /** A new editor has the cursor at the start of the file, where it says nothing about where to insert. */
    private var cursorPlaced = false

    private val actionText = ActionText(application)
    var name by mutableStateOf("")
        private set
    var loaded by mutableStateOf(false)
        private set
    var missing by mutableStateOf(false)
        private set
    private var savedSource by mutableStateOf("")

    /** The code the app ships for this template, null if it is not one of the app's. */
    private var original by mutableStateOf<String?>(null)

    var widgetError by mutableStateOf(widgetError)
        private set

    var conflict by mutableStateOf<PendingSave?>(null)
        private set

    var closeRequested by mutableStateOf(false)
        private set

    private var lastWrite: Job? = null

    var sizes by mutableStateOf<List<PreviewSize>>(emptyList())
        private set
    var size by mutableStateOf<PreviewSize?>(null)
        private set

    /** Whether the sizes are those of a home screen turned sideways, null where that grid is unknown. */
    var landscape by mutableStateOf<Boolean?>(null)
        private set
    private val sizeUpdates = Mutex()

    private var widgetId: Int by savedState.saved { openedFor }
    private var pickedCells: Pair<Int, Int>? by savedState.saved { null }
    private var pickedLandscape: Boolean? by savedState.saved { null }

    private var seenSizes: Map<Int, List<WidgetSize>>? by savedState.saved { null }

    var preview by mutableStateOf<PreviewState>(PreviewState.Waiting)
        private set
    var rendering by mutableStateOf(false)
        private set

    var previewDark by mutableStateOf(application.resources.configuration.isNightModeActive)
    var themed by mutableStateOf(false)
        private set

    var granted by mutableStateOf<Set<String>>(emptySet())
        private set

    /** The last action picked, until the preview shows whether it counts. */
    private var picked: PickedAction? = null

    private var askedBySource by mutableStateOf<Set<String>>(emptySet())
    private var blockedInPreview by mutableStateOf<Set<String>>(emptySet())

    val missingPermissions: List<String>
        get() = TemplatePermissions.ordered(askedBySource + blockedInPreview - granted)

    /** The most important first. */
    val notices: List<EditorNotice>
        get() =
            when (val state = preview) {
                is PreviewState.Rendered -> state.notices
                is PreviewState.Failed -> state.notices
                PreviewState.Waiting, PreviewState.NeedsHomeAssistant, PreviewState.NeedsPermission -> emptyList()
            }

    val hasChanges by derivedStateOf { loaded && !text.text.contentEquals(savedSource) }

    val homeAssistantReady: StateFlow<Boolean> =
        graph.settings.settings
            .map { it.homeAssistant != null }
            .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = false)

    suspend fun entities(): HaResult<List<HaEntity>> = graph.homeAssistant.entities()

    val received: Flow<ReceivedValues> = graph.receivedValues.values

    /** Whether the editor is on the screen. Only then does the preview follow what other apps send. */
    val shown = MutableStateFlow(false)

    /** What values show in this template, or an example where they show nothing yet. */
    suspend fun values(): Map<WidgetValue, ValueShown> {
        val now = ZonedDateTime.now()
        val known = graph.widgetData.knownTexts(TemplatePermissions.forRender(granted), now)
        return SampleData(application).texts(now).mapValues { ValueShown(it.value, example = true) } +
            known.mapValues { ValueShown(it.value, example = false) }
    }

    init {
        viewModelScope.launch {
            graph.templatesPrepared.await()
            val info = graph.templates.info(templateId)
            name = info?.name.orEmpty()
            granted = info?.permissions.orEmpty()
            val source = graph.templates.source(templateId)
            if (source == null) {
                missing = true
                return@launch
            }
            val unsaved = savedState.get<Bundle>(KEY_UNSAVED)?.getString(KEY_UNSAVED)
            open(unsaved ?: source)
            savedSource = source
            original = graph.templates.original(templateId)
            if (graph.settings.current().editorShowsCode) view = EditorView.CODE
            loaded = true
            savedState.setSavedStateProvider(KEY_UNSAVED) {
                val current = text.text.toString()
                val keep = hasChanges && current.length <= MAX_UNSAVED_CHARS
                Bundle().apply { if (keep) putString(KEY_UNSAVED, current) }
            }
            refreshSizes()
            launch {
                graph.widgets.all
                    .map { records -> records.mapValues { it.value.templateId } }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { refreshSizes() }
            }
            val inputs =
                snapshotFlow {
                    size?.let { PreviewInputs(text.text.toString(), it, landscape == true, previewDark, granted) }
                }
            var last: PreviewInputs? = null
            inputs.filterNotNull().collectLatest { current ->
                val typing = view == EditorView.CODE && last != null && last?.source != current.source
                last = current
                if (typing) delay(PREVIEW_DELAY_MILLIS)
                val features = withContext(Dispatchers.Default) { TemplateFeatures.of(current.source) }
                receivedBy(features).conflate().collect {
                    renderPreview(current, features)
                    delay(RECEIVED_INTERVAL_MILLIS)
                }
            }
        }
    }

    /** What other apps have sent, as far as a template with [features] shows it: a new preview is due with each change. */
    private fun receivedBy(features: TemplateFeatures): Flow<Any> {
        if (DataKind.VALUES !in features.data) return flowOf(Unit)
        return combine(shown, received) { shown, received -> received.takeIf { shown } }
            .filterNotNull()
            .map { (on, all) -> on to all.filterKeys(features::showsReceived).mapValues { it.value.text } }
            .distinctUntilChanged()
    }

    private fun open(source: String) {
        text.edit {
            replace(0, length, source)
            placeCursorBeforeCharAt(0)
        }
        text.undoState.clearHistory()
        cursorPlaced = false
    }

    fun show(selected: EditorView) {
        if (view == selected) return
        view = selected
        search.close()
        graph.scope.launch { graph.settings.setEditorShowsCode(selected == EditorView.CODE) }
    }

    fun onCodeFocused() {
        cursorPlaced = true
    }

    fun goToLine(line: Int) {
        val starts = LineNumbering.starts(text.text)
        val start = starts[(line - 1).coerceIn(starts.indices)]
        val indent = text.text.subSequence(start, text.text.length).takeWhile { it == ' ' || it == '\t' }.length
        goTo(start + indent)
    }

    fun goTo(offset: Int) {
        show(EditorView.CODE)
        search.close()
        text.edit { placeCursorBeforeCharAt(offset) }
        cursorPlaced = true
        place = CodePlace(offset)
    }

    fun placeShown() {
        place = null
    }

    /** Leads from a spot in the preview to the code of the element there. */
    fun showCodeAt(x: Int, y: Int) {
        val shown = rendered ?: return
        val tag = PreviewTargets.innermost(x, y, shown.nodes)?.let { shown.tags.getOrNull(it.tagIndex) } ?: return
        if (shown.source == text.text.toString()) goTo(tag.start) else events.trySend(EditorEvent.PreviewOutdated)
    }

    fun selectSize(selected: PreviewSize) {
        size = selected
        pickedCells = selected.cells
    }

    fun selectLandscape(turned: Boolean) {
        pickedLandscape = turned
        viewModelScope.launch { refreshSizes() }
    }

    /** Like opening a new editor for the widget [id], but unsaved changes stay. */
    fun openFor(id: Int, error: String?) {
        widgetError = error
        widgetId = id
        pickedCells = null
        pickedLandscape = null
        if (loaded) viewModelScope.launch { refreshSizes() }
    }

    fun allowRequested() {
        val missing = missingPermissions.toSet()
        if (missing.isEmpty()) return
        granted = granted + missing
        afterWrites { graph.grant(templateId, missing) }
    }

    fun revoke(permission: String) {
        granted = granted - permission
        afterWrites { graph.revoke(templateId, setOf(permission)) }
    }

    fun addToHomeScreen() {
        if (hasChanges) save()
        if (!graph.pinRequests.request(templateId)) events.trySend(EditorEvent.PinUnsupported)
    }

    fun dismissWidgetError() {
        widgetError = null
    }

    val lineCount: Int get() = LineNumbering.starts(text.text).size

    /** Goes where the cursor is, which can be in the search bar too. */
    fun type(symbols: String) {
        (search.focused ?: text).edit { replace(selection.min, selection.max, symbols) }
    }

    fun undo() {
        text.undoState.undo()
    }

    fun reportReplaced(count: Int) {
        events.trySend(EditorEvent.Replaced(count))
    }

    /** Returns whether the template now needs something allowed that it did not need before. */
    fun insert(element: String): Boolean {
        val missingBefore = missingPermissions
        val source = text.text.toString()
        val cursor = text.selection.takeIf { view == EditorView.CODE && cursorPlaced }
        val insertion = InsertPlace.of(source, element, cursor, containerIn(source))
        text.edit {
            replace(insertion.range.min, insertion.range.max, insertion.text)
            placeCursorBeforeCharAt(insertion.cursor)
        }
        place = CodePlace(insertion.cursor)
        if (view == EditorView.DESIGN) events.trySend(EditorEvent.Inserted)
        askedBySource = TemplatePermissions.requestedBy(text.text.toString())
        return !missingBefore.containsAll(missingPermissions)
    }

    private fun containerIn(source: String): SourceElements.Tag? {
        val shown = rendered ?: return null
        val tag =
            InsertPlace.container(shown.nodes, shown.tags, shown.bitmap.width, shown.bitmap.height) ?: return null
        val start = TextChange(shown.source, source).moved(tag.start) ?: return null
        return tag.copy(start = start, end = start + tag.text.length).takeIf { source.startsWith(tag.text, start) }
    }

    /** Puts [code] in place of all there is, to be saved or undone; [message] says what it is. */
    fun load(code: String, message: Int) {
        text.edit {
            replace(0, length, code)
            placeCursorBeforeCharAt(0)
        }
        events.trySend(EditorEvent.Loaded(message))
    }

    /** Everything saved that differs from what is in the editor, the newest first. */
    suspend fun versions(): List<TemplateVersion> {
        lastWrite?.join()
        val current = text.text.toString()
        return graph.templates.versions(templateId).filter { it.source != current }
    }

    /** Whether [version] is the one the widgets show. */
    fun isSaved(version: TemplateVersion): Boolean = version.source == savedSource

    suspend fun picture(version: TemplateVersion): Bitmap? {
        val shown = size ?: return null
        val preview = graph.previews.preview(templateId, shown.size, previewDark, version.source)
        return (preview as? TemplatePreview.Image)?.bitmap
    }

    val canReset: Boolean get() = original?.contentEquals(text.text) == false

    fun reset() {
        original?.let { load(it, R.string.editor_was_reset) }
    }

    private val rendered get() = preview as? PreviewState.Rendered

    /** The variable whose color is being chosen. */
    var openColor by mutableStateOf<String?>(null)

    /** The colors and sizes that can be changed without code, null as long as the preview has not shown them. */
    val styles: TemplateStyles? by derivedStateOf {
        rendered?.let { shown -> TemplateStyles(text.text.toString(), shown.source, shown.styles) }
    }

    fun setColor(name: String, choice: ColorChoice) {
        styles?.withColor(name, choice)?.let(::changeTo)
    }

    fun setSize(name: String, dp: Int) {
        styles?.withSize(name, dp)?.let(::changeTo)
    }

    private fun changeTo(source: String) {
        val change = TextChange(text.text, source)
        if (!change.nothing) {
            text.edit { replace(change.start, change.endBefore, source.substring(change.start, change.endAfter)) }
        }
    }

    fun targetAt(x: Int, y: Int): PreviewTarget? =
        rendered?.let { shown -> PreviewTargets.at(x, y, shown.areas.map { it.hotspot }, shown.nodes) }

    /** What a tap on [target] does now, null if it does nothing. */
    fun effectOf(target: PreviewTarget): String? = target.hotspot?.let { actionText.of(it.action) }

    private fun tagOf(target: PreviewTarget): SourceElements.Tag? = target.tagIndex?.let {
        rendered?.tags?.getOrNull(it)
    }

    fun shownEntityOf(target: PreviewTarget): String? = if (target.hotspot == null) {
        tagOf(target)?.let { TemplateFeatures.entities(it.text).firstOrNull() }
    } else {
        null
    }

    fun statusOf(target: PreviewTarget): TargetStatus {
        val tag = tagOf(target)
        return when {
            rendered?.source != text.text.toString() -> TargetStatus.OUTDATED
            tag == null || tag.dynamic -> TargetStatus.COMPUTED
            else -> TargetStatus.EDITABLE
        }
    }

    fun assignAction(target: PreviewTarget, choice: ActionChoice?) {
        val tag = tagOf(target)
        if (tag == null || statusOf(target) != TargetStatus.EDITABLE) {
            events.trySend(EditorEvent.PreviewOutdated)
            return
        }
        val label = choice?.label?.takeIf(String::isNotBlank)
        val retagged = SourceElements.retag(tag, choice?.attributes.orEmpty(), label)
        text.edit { replace(tag.start, tag.end, retagged) }
        picked =
            target.hotspot?.takeUnless { SourceElements.sameAction(tag.text, retagged) }?.let {
                PickedAction(text.text.toString(), tag.start, before = it)
            }
        val shown = (choice as? ActionChoice.HomeAssistant)?.takeIf { it.service == null }
        events.trySend(EditorEvent.Assigned(shown?.entity?.name))
    }

    fun save(close: Boolean = false) {
        val source = text.text.toString()
        viewModelScope.launch {
            lastWrite?.join()
            val stored = graph.templates.source(templateId)
            when {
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

    /** Picks up what changed while the editor was away: the saved template, if not edited here, and the widgets. */
    fun refresh() {
        if (!loaded) return
        viewModelScope.launch { refreshSizes() }
        viewModelScope.launch {
            lastWrite?.join()
            graph.templates.info(templateId)?.let { granted = it.permissions }
            val stored = graph.templates.source(templateId) ?: return@launch
            if (!hasChanges && stored != savedSource) {
                open(stored)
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

    private fun afterWrites(change: suspend () -> Unit) {
        val previous = lastWrite
        lastWrite =
            graph.scope.launch {
                previous?.join()
                change()
            }
    }

    class PendingSave(val source: String, val close: Boolean)

    private class PickedAction(val source: String, val start: Int, val before: Hotspot)

    private data class PreviewInputs(
        val source: String,
        val size: PreviewSize,
        val landscape: Boolean,
        val dark: Boolean,
        val granted: Set<String>,
    )

    /**
     * Follows the widgets on the home screen: a widget with this template that is new or resized gets shown, else the
     * size picked here stays, else the default.
     */
    private suspend fun refreshSizes() = sizeUpdates.withLock {
        val configuration = application.resources.configuration
        val (reported, grid) =
            withContext(Dispatchers.IO) {
                val reported = WidgetSizes.placed(application)
                reported to WidgetSizes.grid(application, reported)
            }
        val records = graph.widgets.records()
        val turned = grid.knowsLandscape && (pickedLandscape ?: WidgetSizes.turned(configuration))
        val widgets =
            reported.mapNotNull { (id, sizes) ->
                WidgetSizes.onScreen(sizes, configuration)?.let { onScreen ->
                    PlacedWidget(id, records[id]?.templateId, if (turned) onScreen.turned else onScreen.upright)
                }
            }
        // Sizes as the launcher reports them, so that only a widget placed or resized counts, not a new estimate.
        val mine =
            reported
                .filterKeys { id -> id == widgetId || records[id]?.templateId == templateId }
                .mapValues { (_, sizes) -> sizes.sortedWith(compareBy(WidgetSize::widthDp, WidgetSize::heightDp)) }
        val before = seenSizes
        seenSizes = mine
        val changed = before?.let { mine.keys.firstOrNull { id -> !sameSizes(before[id], mine.getValue(id)) } }
        widgets.firstOrNull { it.id == changed }?.let { widget ->
            pickedCells = grid.cells(widget.size).let { it.columns to it.rows }
        }
        sizes = PreviewSizes.of(grid, turned, widgets, templateId, widgetId)
        landscape = turned.takeIf { grid.knowsLandscape }
        val picked = sizes.firstOrNull { it.cells == pickedCells }
        if (picked == null) pickedCells = null
        size =
            picked ?: PreviewSizes.default(sizes, openedForWidget = widgetId != AppWidgetManager.INVALID_APPWIDGET_ID)
    }

    private suspend fun renderPreview(inputs: PreviewInputs, features: TemplateFeatures) {
        themed = features.themed
        askedBySource =
            withContext(Dispatchers.Default) { TemplatePermissions.requestedBy(inputs.source, features) }
        rendering = true
        try {
            preview = previewOf(inputs, features)
        } finally {
            rendering = false
        }
        checkPicked(inputs.source)
    }

    private fun checkPicked(source: String) {
        val change = picked?.takeIf { it.source == source } ?: return
        picked = null
        val areas = rendered?.areas.orEmpty().map { it.hotspot }
        if (PreviewTargets.actsAsBefore(change.before, areas)) events.trySend(EditorEvent.SetByScript(change.start))
    }

    private suspend fun previewOf(inputs: PreviewInputs, features: TemplateFeatures): PreviewState {
        val permissions = TemplatePermissions.forRender(inputs.granted)
        if (TemplatePermissions.lacksDataPermission(features, permissions)) return PreviewState.NeedsPermission
        val data = graph.widgetData.forTemplate(features, permissions)
        val annotated = withContext(Dispatchers.Default) { SourceElements.annotate(inputs.source) }
        val document =
            when (val ready = graph.homeAssistant.document(annotated.html, features, permissions.homeAssistant)) {
                is HaRender.Ready -> ready.document
                HaRender.NotConfigured -> return PreviewState.NeedsHomeAssistant
                is HaRender.Failed -> return failed(HaErrorText.of(application, ready.error))
            }
        val dark = features.themed && inputs.dark
        val request =
            RenderRequest(document, inputs.size.size, dark, features.async, permissions, data, inspect = true)
        val result = graph.renderer.render(request)
        blockedInPreview = result.blocked
        return when (result) {
            is RenderResult.Failure -> failed(RenderErrorText.of(application, result.error), result.messages)

            is RenderResult.Success -> {
                val hotspots = Hotspot.from(result.elements)
                val warnings =
                    listOfNotNull(cutOff(inputs, result.cut)) +
                        warnings(features, result.elements.size, hotspots, document) +
                        warnings(features, data)
                PreviewState.Rendered(
                    bitmap = result.bitmap,
                    size = inputs.size.size,
                    areas = withContext(Dispatchers.IO) { hotspots.map(::areaOf) },
                    notices =
                        mostImportantFirst(
                            warnings.map { EditorNotice(PageMessage.Level.WARNING, it) } + noticesOf(result.messages),
                        ),
                    source = inputs.source,
                    tags = annotated.tags,
                    nodes = result.nodes,
                    styles =
                        ShownStyles(
                            result.styles,
                            dark,
                            features.themed,
                            withContext(Dispatchers.Default) { SystemColors.byName(application, dark) },
                        ),
                )
            }
        }
    }

    private fun areaOf(hotspot: Hotspot) = TapArea(hotspot, actionText.of(hotspot.action))

    private fun failed(error: String, messages: List<PageMessage> = emptyList()) = PreviewState.Failed(
        mostImportantFirst(listOf(EditorNotice(PageMessage.Level.ERROR, error)) + noticesOf(messages)),
    )

    private fun noticesOf(messages: List<PageMessage>): List<EditorNotice> =
        messages.map { message -> EditorNotice(message.level, message.text, message.line.takeIf { it > 0 }) }

    private fun mostImportantFirst(notices: List<EditorNotice>): List<EditorNotice> =
        notices.sortedByDescending { it.level }

    private fun warnings(
        features: TemplateFeatures,
        elementCount: Int,
        hotspots: List<Hotspot>,
        document: HaDocument,
    ): List<String> = buildList {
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

    private suspend fun warnings(features: TemplateFeatures, data: WidgetData): List<String> = buildList {
        features.unknownValues.forEach { add(application.getString(R.string.warning_unknown_value, it)) }
        val needed = features.values.mapNotNull { it.data }
        if (DataKind.LOCATION in needed && data.location == JsonNull) {
            add(application.getString(R.string.warning_no_place))
        }
        if (DataKind.CALENDAR in needed && data.events == JsonNull) {
            add(application.getString(R.string.warning_no_calendar))
        }
        if (DataKind.BLUETOOTH in needed && data.bluetooth == JsonNull) {
            add(application.getString(R.string.warning_no_bluetooth))
        }
        if (DataKind.VALUES in features.data) {
            val (on, all) = received.first()
            if (!on) add(application.getString(R.string.warning_values_off))
            (features.receivedValues - all.keys).takeIf { on }?.forEach {
                add(application.getString(R.string.warning_value_not_sent, it))
            }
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

    private fun cutOff(inputs: PreviewInputs, cut: Set<Side>): String? {
        if (cut.isEmpty()) return null
        val sides = SIDES.filter { (side) -> side in cut }.map { (_, name) -> application.getString(name) }
        val listed =
            sides.reduceIndexed { index, list, side ->
                val joined = if (index == sides.lastIndex) R.string.side_list_last else R.string.side_list
                application.getString(joined, list, side)
            }
        val cells = if (inputs.landscape) R.string.preview_cells_landscape else R.string.preview_cells
        val size = application.getString(cells, inputs.size.columns, inputs.size.rows)
        return application.getString(R.string.warning_cut_off, size, listed)
    }

    companion object {
        private const val PREVIEW_DELAY_MILLIS = 500L
        private const val RECEIVED_INTERVAL_MILLIS = 500L
        private const val KEY_UNSAVED = "unsaved"

        private const val PIXEL_ROUNDING_DP = 1.5f

        private fun sameSizes(before: List<WidgetSize>?, now: List<WidgetSize>): Boolean =
            before != null && before.size == now.size &&
                before.zip(now).all { (a, b) ->
                    abs(a.widthDp - b.widthDp) <= PIXEL_ROUNDING_DP && abs(a.heightDp - b.heightDp) <= PIXEL_ROUNDING_DP
                }

        private val SIDES =
            listOf(
                Side.LEFT to R.string.side_left,
                Side.RIGHT to R.string.side_right,
                Side.TOP to R.string.side_top,
                Side.BOTTOM to R.string.side_bottom,
            )

        private const val MAX_UNSAVED_CHARS = 100_000

        fun factory(templateId: String, widgetError: String?, widgetId: Int) = viewModelFactory {
            initializer {
                EditorViewModel(
                    checkNotNull(this[APPLICATION_KEY]),
                    createSavedStateHandle(),
                    templateId,
                    widgetError,
                    widgetId,
                )
            }
        }
    }
}
