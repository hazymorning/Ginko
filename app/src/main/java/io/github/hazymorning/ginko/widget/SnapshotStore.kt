package io.github.hazymorning.ginko.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.hazymorning.ginko.data.ForwardCompatibleJson
import io.github.hazymorning.ginko.render.ActionElement
import io.github.hazymorning.ginko.render.PxRect
import io.github.hazymorning.ginko.render.WidgetSize
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

class SnapshotStore(context: Context) {
    private val root = File(context.noBackupFilesDir, "snapshots")

    suspend fun save(widgetId: Int, frames: List<WidgetFrame>) = withContext(Dispatchers.IO) {
        val target = directory(widgetId)
        val staging = stagingDirectory(widgetId).apply { deleteRecursively() }
        staging.mkdirs()
        val stored =
            frames.mapIndexed { index, frame ->
                frame.light?.let { write(it, lightImage(staging, index)) }
                frame.dark?.let { write(it, darkImage(staging, index)) }
                StoredFrame(
                    widthDp = frame.size.widthDp,
                    heightDp = frame.size.heightDp,
                    light = frame.light != null,
                    dark = frame.dark != null,
                    elements = frame.elements.map(StoredElement::of),
                )
            }
        File(staging, INDEX).writeText(ForwardCompatibleJson.encodeToString(StoredSnapshot(stored)))
        target.deleteRecursively()
        check(staging.renameTo(target)) { "Could not store snapshot of widget $widgetId" }
    }

    suspend fun load(widgetId: Int): List<WidgetFrame>? = withContext(Dispatchers.IO) {
        val directory = directory(widgetId)
        val index = File(directory, INDEX).takeIf(File::isFile) ?: return@withContext null
        val snapshot =
            try {
                ForwardCompatibleJson.decodeFromString<StoredSnapshot>(index.readText())
            } catch (_: SerializationException) {
                return@withContext null
            }
        snapshot.frames.mapIndexed { position, frame ->
            WidgetFrame(
                size = WidgetSize(frame.widthDp, frame.heightDp),
                light = if (frame.light) read(lightImage(directory, position)) ?: return@withContext null else null,
                dark = if (frame.dark) read(darkImage(directory, position)) ?: return@withContext null else null,
                elements = frame.elements.map(StoredElement::toElement),
            )
        }
    }

    suspend fun delete(widgetIds: Collection<Int>) = withContext(Dispatchers.IO) {
        for (widgetId in widgetIds) {
            directory(widgetId).deleteRecursively()
            // Where saving stopped halfway, on a full disk for example.
            stagingDirectory(widgetId).deleteRecursively()
        }
    }

    private fun directory(widgetId: Int) = File(root, widgetId.toString())

    private fun stagingDirectory(widgetId: Int) = File(root, "$widgetId.staging")

    private fun lightImage(directory: File, frame: Int) = File(directory, "$frame-light.png")

    private fun darkImage(directory: File, frame: Int) = File(directory, "$frame-dark.png")

    private fun write(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun read(file: File): Bitmap? = BitmapFactory.decodeFile(file.path)

    @Serializable
    private data class StoredSnapshot(val frames: List<StoredFrame>)

    @Serializable
    private data class StoredFrame(
        val widthDp: Float,
        val heightDp: Float,
        val light: Boolean,
        val dark: Boolean,
        val elements: List<StoredElement>,
    )

    @Serializable
    private data class StoredElement(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val label: String?,
        val data: Map<String, String>,
    ) {
        fun toElement() = ActionElement(PxRect(left, top, right, bottom), label, data)

        companion object {
            fun of(element: ActionElement) = StoredElement(
                element.bounds.left,
                element.bounds.top,
                element.bounds.right,
                element.bounds.bottom,
                element.label,
                element.data,
            )
        }
    }

    private companion object {
        const val INDEX = "snapshot.json"
    }
}
