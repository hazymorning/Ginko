package io.github.hazymorning.ginko.template

import android.content.Context
import android.util.AtomicFile
import androidx.annotation.StringRes
import androidx.core.util.writeText
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.data.jsonDataStore
import io.github.hazymorning.ginko.data.sha256
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class TemplateInfo(
    val id: String,
    val name: String,
    val sourceUrl: String? = null,
    val updatedAt: Long,
    val builtIn: String? = null,
    val builtInHash: String? = null,
    val permissions: Set<String> = emptySet(),
)

@Serializable
internal data class TemplateCatalog(
    val templates: List<TemplateInfo> = emptyList(),
    val installedBuiltIns: Set<String> = emptySet(),
)

class TemplateRepository(private val context: Context) {
    private val store = jsonDataStore(context, "templates.json", TemplateCatalog.serializer(), TemplateCatalog())
    private val directory = File(context.filesDir, "templates")
    private val history = TemplateVersions(File(context.filesDir, "versions"))

    private val sources = ConcurrentHashMap<String, String>()
    private val assetHashes = ConcurrentHashMap<BuiltInTemplate, String>()

    val templates: Flow<List<TemplateInfo>> =
        store.data.map { catalog -> catalog.templates.sortedBy { it.name.lowercase() } }

    suspend fun info(id: String): TemplateInfo? = store.data
        .first()
        .templates
        .firstOrNull { it.id == id }

    suspend fun source(id: String): String? = sources[id] ?: withContext(Dispatchers.IO) {
        file(id).takeIf(File::isFile)?.readText()?.also { sources[id] = it }
    }

    suspend fun create(name: String, source: String, sourceUrl: String? = null): TemplateInfo =
        add(name, source) { it.copy(sourceUrl = sourceUrl) }

    private suspend fun add(name: String, source: String, origin: (TemplateInfo) -> TemplateInfo): TemplateInfo {
        val shown = TemplateNames.clean(name).ifEmpty { context.getString(R.string.template_imported_name) }
        val info =
            origin(TemplateInfo(UUID.randomUUID().toString(), shown, updatedAt = System.currentTimeMillis()))
        writeSource(info.id, source)
        store.updateData { it.copy(templates = it.templates + info) }
        return info
    }

    /** What replaces the code keeps the code there was as an earlier version. */
    private suspend fun replaceSource(id: String, source: String, change: (TemplateInfo) -> TemplateInfo) {
        val replaced = source(id)
        if (replaced != null && replaced != source) {
            info(id)?.let { info ->
                withContext(Dispatchers.IO) { history.keep(id, TemplateVersion(info.updatedAt, replaced)) }
            }
        }
        writeSource(id, source)
        update(id) { change(it).copy(updatedAt = System.currentTimeMillis()) }
    }

    suspend fun save(id: String, source: String) {
        val original = info(id)?.let { origin(it, source) }?.takeIf { assetHash(it) == sha256(source) }
        // Code that is the built-in one again gets its updates again.
        replaceSource(id, source) { info ->
            if (original == null) info else info.copy(builtIn = original.assetPath, builtInHash = sha256(source))
        }
    }

    /** Everything that was saved of a template and is still there, the newest first. */
    suspend fun versions(id: String): List<TemplateVersion> {
        val current = TemplateVersion(info(id)?.updatedAt ?: return emptyList(), source(id) ?: return emptyList())
        return listOf(current) + withContext(Dispatchers.IO) { history.of(id) }
    }

    /** The code the app ships for the built-in template that [id] started from, null if it did not. */
    suspend fun original(id: String): String? {
        val info = info(id) ?: return null
        val source = source(id) ?: return null
        return origin(info, source)?.let { asset(it.assetPath) }
    }

    private fun origin(info: TemplateInfo, source: String): BuiltInTemplate? =
        BuiltInTemplate.entries.firstOrNull { it.assetPath == info.builtIn } ?: BuiltInTemplate.recognize(source)

    suspend fun rename(id: String, name: String) {
        val shown = TemplateNames.clean(name)
        if (shown.isNotEmpty()) update(id) { it.copy(name = shown) }
    }

    suspend fun duplicate(id: String): TemplateInfo? {
        val original = info(id) ?: return null
        val source = source(id) ?: return null
        return add(context.getString(R.string.template_copy_name, original.name), source) {
            it.copy(permissions = original.permissions, builtIn = original.builtIn, builtInHash = original.builtInHash)
        }
    }

    suspend fun grant(id: String, permissions: Set<String>) =
        update(id) { it.copy(permissions = it.permissions + permissions) }

    suspend fun revoke(id: String, permissions: Set<String>) =
        update(id) { it.copy(permissions = it.permissions - permissions) }

    suspend fun setPermissions(id: String, permissions: Set<String>) = update(id) { it.copy(permissions = permissions) }

    suspend fun delete(id: String) {
        store.updateData { catalog -> catalog.copy(templates = catalog.templates.filterNot { it.id == id }) }
        withContext(Dispatchers.IO) { file(id).delete() }
        sources.remove(id)
    }

    suspend fun restore(info: TemplateInfo, source: String) {
        writeSource(info.id, source)
        store.updateData { catalog ->
            catalog.copy(templates = catalog.templates.filterNot { it.id == info.id } + info)
        }
    }

    suspend fun createFromSkeleton(baseName: String): TemplateInfo = create(uniqueName(baseName), asset(SKELETON_ASSET))

    suspend fun createFromBuiltIn(builtIn: BuiltInTemplate): TemplateInfo {
        val source = asset(builtIn.assetPath)
        return add(uniqueName(context.getString(builtIn.nameRes)), source) { it.comingFrom(builtIn, source) }
    }

    /** Grants what [source] asks for: built-in code ships with the app. */
    private fun TemplateInfo.comingFrom(builtIn: BuiltInTemplate, source: String): TemplateInfo = copy(
        builtIn = builtIn.assetPath,
        builtInHash = sha256(source),
        permissions = permissions + TemplatePermissions.requestedBy(source),
    )

    suspend fun newerBuiltIn(info: TemplateInfo): BuiltInTemplate? {
        val source = source(info.id) ?: return null
        val origin = origin(info, source) ?: return null
        val current = assetHash(origin)
        return origin.takeIf { current != sha256(source) && current != info.builtInHash }
    }

    suspend fun updateToBuiltIn(id: String, builtIn: BuiltInTemplate): String {
        val current = asset(builtIn.assetPath)
        replaceSource(id, current) { it.comingFrom(builtIn, current) }
        return current
    }

    private suspend fun uniqueName(baseName: String): String {
        val existing = store.data.first().templates.map { it.name }.toSet()
        val numbered = generateSequence(2) { it + 1 }.map { "$baseName $it" }
        return (sequenceOf(baseName) + numbered).first { it !in existing }
    }

    /** Installs each built-in once; deleted ones do not come back. */
    suspend fun installBuiltIns() {
        val installed = store.data.first().installedBuiltIns
        val missing = BuiltInTemplate.entries.filter { it.assetPath !in installed }
        if (missing.isEmpty()) return
        missing.forEach { createFromBuiltIn(it) }
        store.updateData { it.copy(installedBuiltIns = it.installedBuiltIns + missing.map(BuiltInTemplate::assetPath)) }
    }

    /** Updates unedited built-in copies and forgets versions of deleted templates; run before any widget renders. */
    suspend fun prepare(): List<String> = prepare(earlierVersions())

    internal suspend fun prepare(earlier: Map<String, BuiltInTemplate>): List<String> {
        val upgraded = mutableListOf<String>()
        val templates = store.data.first().templates
        withContext(Dispatchers.IO) { history.removeAllBut(templates.mapTo(mutableSetOf(), TemplateInfo::id)) }
        for (info in templates) {
            val source = source(info.id) ?: continue
            val hash = sha256(source)
            val builtIn =
                BuiltInTemplate.entries.firstOrNull { info.builtIn == it.assetPath && info.builtInHash == hash }
                    ?: earlier[hash]?.takeIf { info.builtIn == null || info.builtIn == it.assetPath }
                    ?: continue
            if (assetHash(builtIn) != hash) {
                updateToBuiltIn(info.id, builtIn)
                upgraded += info.id
            } else if (info.builtInHash != hash) {
                update(info.id) { it.comingFrom(builtIn, source) }
            }
        }
        return upgraded
    }

    /** Earlier versions of the built-ins, for copies made before templates kept their origin. */
    private suspend fun earlierVersions(): Map<String, BuiltInTemplate> {
        val byFile = BuiltInTemplate.entries.associateBy { it.assetPath.substringAfterLast('/') }
        return asset(EARLIER_ASSET)
            .lines()
            .mapNotNull { line -> byFile[line.substringAfter("  ")]?.let { line.substringBefore("  ") to it } }
            .toMap()
    }

    private suspend fun assetHash(builtIn: BuiltInTemplate): String =
        assetHashes.getOrPut(builtIn) { sha256(asset(builtIn.assetPath)) }

    private suspend fun update(id: String, change: (TemplateInfo) -> TemplateInfo) {
        store.updateData { catalog ->
            catalog.copy(templates = catalog.templates.map { if (it.id == id) change(it) else it })
        }
    }

    private suspend fun writeSource(id: String, source: String) = withContext(Dispatchers.IO) {
        AtomicFile(file(id)).writeText(source)
        sources[id] = source
    }

    private fun file(id: String) = File(directory, "$id.html")

    private suspend fun asset(path: String): String = withContext(Dispatchers.IO) {
        context.assets.open(path).use { it.readBytes().decodeToString() }
    }

    private companion object {
        const val SKELETON_ASSET = "templates/skeleton.html"
        const val EARLIER_ASSET = "templates/earlier.sha256"
    }
}

enum class BuiltInTemplate(
    val assetPath: String,
    @param:StringRes val nameRes: Int,
    private val markers: List<String>,
) {
    WEATHER(
        "templates/weather.html",
        R.string.template_weather,
        listOf("degrees(current.temperature)", "hourly.findIndex(wet)"),
    ),
    NEXT("templates/next.html", R.string.template_next, listOf("startOf(event)", "endOf(event)")),
    HOME(
        "templates/home.html",
        R.string.template_home,
        listOf("scene.ginko_lights_before", "<template id=\"ha\">"),
    ),
    TILES(
        "templates/tiles.html",
        R.string.template_tiles,
        listOf("id=\"calendar\"", "id=\"notes\"", "notes_list"),
    ),
    ;

    companion object {
        /**
         * By what every version of a built-in has, for copies that kept no origin. Tiles show the weather as well, so
         * the last one that fits counts.
         */
        fun recognize(source: String): BuiltInTemplate? =
            entries.lastOrNull { builtIn -> builtIn.markers.all(source::contains) }
    }
}
