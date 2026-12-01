package io.github.hazymorning.ginko.widget

import android.content.Context
import io.github.hazymorning.ginko.data.jsonDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable
data class WidgetRecord(
    val templateId: String,
    /** Hash of the inputs of the last successful render; equal inputs are not rendered again. */
    val renderedHash: String? = null,
    /** Whether the template needs periodic updates (`widget-refresh` or Home Assistant content). */
    val periodic: Boolean = false,
)

@Serializable
internal data class WidgetCatalog(val widgets: Map<Int, WidgetRecord> = emptyMap())

/** Which template each placed widget shows. */
class WidgetStore(context: Context) {
    private val store = jsonDataStore(context, "widgets.json", WidgetCatalog.serializer(), WidgetCatalog())

    /** All bindings, updated on every change. */
    val all: Flow<Map<Int, WidgetRecord>> = store.data.map { it.widgets }

    suspend fun record(widgetId: Int): WidgetRecord? = store.data.first().widgets[widgetId]

    suspend fun records(): Map<Int, WidgetRecord> = store.data.first().widgets

    suspend fun idsUsing(templateId: String): List<Int> = store.data
        .first()
        .widgets
        .filterValues { it.templateId == templateId }
        .keys
        .toList()

    suspend fun bind(widgetId: Int, templateId: String, periodic: Boolean) =
        edit { it + (widgetId to WidgetRecord(templateId, periodic = periodic)) }

    /** Updates whether the widgets showing [templateId] need periodic updates, after the template changed. */
    suspend fun setPeriodic(templateId: String, periodic: Boolean) = edit { widgets ->
        widgets.mapValues { (_, record) ->
            record.takeUnless { it.templateId == templateId } ?: record.copy(periodic = periodic)
        }
    }

    suspend fun rendered(widgetId: Int, hash: String, periodic: Boolean) = edit { widgets ->
        val record = widgets[widgetId] ?: return@edit widgets
        widgets + (widgetId to record.copy(renderedHash = hash, periodic = periodic))
    }

    /** Forgets the last render so the next update renders even with unchanged inputs. */
    suspend fun invalidate(widgetId: Int) = edit { widgets ->
        val record = widgets[widgetId] ?: return@edit widgets
        widgets + (widgetId to record.copy(renderedHash = null))
    }

    suspend fun remove(widgetIds: Collection<Int>) = edit { it - widgetIds.toSet() }

    private suspend fun edit(change: (Map<Int, WidgetRecord>) -> Map<Int, WidgetRecord>) {
        store.updateData { it.copy(widgets = change(it.widgets)) }
    }
}
