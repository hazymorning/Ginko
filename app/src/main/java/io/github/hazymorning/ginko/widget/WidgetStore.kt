package io.github.hazymorning.ginko.widget

import android.content.Context
import io.github.hazymorning.ginko.data.jsonDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable
data class WidgetRecord(val templateId: String, val renderedHash: String? = null, val periodic: Boolean = false)

@Serializable
internal data class WidgetCatalog(val widgets: Map<Int, WidgetRecord> = emptyMap())

class WidgetStore(context: Context) {
    private val store = jsonDataStore(context, "widgets.json", WidgetCatalog.serializer(), WidgetCatalog())
    private val snapshots = SnapshotStore(context)

    val all: Flow<Map<Int, WidgetRecord>> = store.data.map { it.widgets }

    suspend fun records(): Map<Int, WidgetRecord> = all.first()

    suspend fun record(widgetId: Int): WidgetRecord? = records()[widgetId]

    suspend fun idsUsing(templateIds: Collection<String>): IntArray =
        records().filterValues { it.templateId in templateIds }.keys.toIntArray()

    suspend fun bind(widgetId: Int, templateId: String, periodic: Boolean) =
        edit { it + (widgetId to WidgetRecord(templateId, periodic = periodic)) }

    suspend fun setPeriodic(templateId: String, periodic: Boolean) = edit { widgets ->
        widgets.mapValues { (_, record) ->
            record.takeUnless { it.templateId == templateId } ?: record.copy(periodic = periodic)
        }
    }

    suspend fun rendered(widgetId: Int, frames: List<WidgetFrame>, hash: String, periodic: Boolean) {
        snapshots.save(widgetId, frames)
        edit { widgets ->
            val record = widgets[widgetId] ?: return@edit widgets
            widgets + (widgetId to record.copy(renderedHash = hash, periodic = periodic))
        }
        val removedMeanwhile = record(widgetId) == null
        if (removedMeanwhile) forgetPicture(widgetId)
    }

    suspend fun lastFrames(widgetId: Int): List<WidgetFrame>? = snapshots.load(widgetId)

    suspend fun forgetPicture(widgetId: Int) = snapshots.delete(listOf(widgetId))

    suspend fun invalidate(widgetId: Int) = edit { widgets ->
        val record = widgets[widgetId] ?: return@edit widgets
        widgets + (widgetId to record.copy(renderedHash = null))
    }

    suspend fun remove(widgetIds: Collection<Int>) {
        edit { it - widgetIds.toSet() }
        snapshots.delete(widgetIds)
    }

    suspend fun restore(oldIds: IntArray, newIds: IntArray) = edit { widgets ->
        val moved =
            oldIds.zip(newIds).mapNotNull { (old, new) -> widgets[old]?.let { new to it.copy(renderedHash = null) } }
        widgets - oldIds.toSet() + moved
    }

    private suspend fun edit(change: (Map<Int, WidgetRecord>) -> Map<Int, WidgetRecord>) {
        store.updateData { it.copy(widgets = change(it.widgets)) }
    }
}
