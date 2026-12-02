package io.github.hazymorning.ginko.template

import android.content.Context
import androidx.annotation.StringRes
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.data.jsonDataStore
import java.io.File
import java.security.MessageDigest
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

    suspend fun create(name: String, source: String, sourceUrl: String? = null): TemplateInfo {
        val shown = TemplateNames.clean(name).ifEmpty { context.getString(R.string.template_imported_name) }
        val info = TemplateInfo(UUID.randomUUID().toString(), shown, sourceUrl, System.currentTimeMillis())
        writeSource(info.id, source)
        store.updateData { it.copy(templates = it.templates + info) }
        return info
    }

    suspend fun save(id: String, source: String) {
        writeSource(id, source)
        update(id) { it.copy(updatedAt = System.currentTimeMillis()) }
    }

    suspend fun rename(id: String, name: String) {
        val shown = TemplateNames.clean(name)
        if (shown.isNotEmpty()) update(id) { it.copy(name = shown) }
    }

    suspend fun duplicate(id: String): TemplateInfo? {
        val original = info(id) ?: return null
        val source = source(id) ?: return null
        val copy = create(context.getString(R.string.template_copy_name, original.name), source)
        val inherit: (TemplateInfo) -> TemplateInfo = {
            it.copy(permissions = original.permissions, builtIn = original.builtIn, builtInHash = original.builtInHash)
        }
        update(copy.id, inherit)
        return inherit(copy)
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

    /** Grants requested permissions; built-in code ships with the app. */
    suspend fun createFromBuiltIn(builtIn: BuiltInTemplate): TemplateInfo {
        val source = asset(builtIn.assetPath)
        val info = create(uniqueName(context.getString(builtIn.nameRes)), source)
        val permissions = TemplatePermissions.requestedBy(source)
        val origin: (TemplateInfo) -> TemplateInfo = {
            it.copy(permissions = permissions, builtIn = builtIn.assetPath, builtInHash = sha256(source))
        }
        update(info.id, origin)
        return origin(info)
    }

    /** The built-in a template comes from, when the app has a newer version of it. */
    suspend fun newerBuiltIn(info: TemplateInfo): BuiltInTemplate? {
        val source = source(info.id) ?: return null
        val origin =
            BuiltInTemplate.entries.firstOrNull { it.assetPath == info.builtIn }
                ?: BuiltInTemplate.recognize(source)
                ?: return null
        val current = assetHash(origin)
        return origin.takeIf { current != sha256(source) && current != info.builtInHash }
    }

    /** Replaces a template with the current version of [builtIn]; returns the new source. */
    suspend fun updateToBuiltIn(id: String, builtIn: BuiltInTemplate): String {
        val current = asset(builtIn.assetPath)
        writeSource(id, current)
        val permissions = TemplatePermissions.requestedBy(current)
        update(id) {
            it.copy(
                updatedAt = System.currentTimeMillis(),
                builtIn = builtIn.assetPath,
                builtInHash = sha256(current),
                permissions = it.permissions + permissions,
            )
        }
        return current
    }

    private suspend fun uniqueName(baseName: String): String {
        val existing =
            store.data
                .first()
                .templates
                .map { it.name }
                .toSet()
        val numbered = generateSequence(2) { it + 1 }.map { "$baseName $it" }
        return (sequenceOf(baseName) + numbered).first { it !in existing }
    }

    /** Installs each built-in once; deleted ones do not come back. */
    suspend fun installBuiltIns() {
        val installed = store.data.first().installedBuiltIns
        val missing = BuiltInTemplate.entries.filter { it.assetPath !in installed }
        if (missing.isEmpty()) return
        for (builtIn in missing) {
            val source = asset(builtIn.assetPath)
            val info = create(uniqueName(context.getString(builtIn.nameRes)), source)
            val permissions = TemplatePermissions.requestedBy(source)
            update(info.id) {
                it.copy(builtIn = builtIn.assetPath, builtInHash = sha256(source), permissions = permissions)
            }
        }
        store.updateData { catalog ->
            catalog.copy(
                installedBuiltIns =
                    catalog.installedBuiltIns + missing.map { it.assetPath },
            )
        }
    }

    /** Updates unedited built-in copies; run before any widget renders. */
    suspend fun prepare(): List<String> = prepare(earlierVersions())

    internal suspend fun prepare(earlier: Map<String, BuiltInTemplate>): List<String> {
        val upgraded = mutableListOf<String>()
        for (info in store.data.first().templates) {
            val source = source(info.id) ?: continue
            val hash = sha256(source)
            val builtIn =
                BuiltInTemplate.entries.firstOrNull { info.builtIn == it.assetPath && info.builtInHash == hash }
                    ?: earlier[hash]?.takeIf { info.builtIn == null || info.builtIn == it.assetPath }
                    ?: continue
            val current = asset(builtIn.assetPath)
            val currentHash = sha256(current)
            if (currentHash == hash && info.builtIn == builtIn.assetPath && info.builtInHash == hash) continue
            if (currentHash != hash) {
                writeSource(info.id, current)
                upgraded += info.id
            }
            val permissions = TemplatePermissions.requestedBy(current)
            update(info.id) {
                it.copy(
                    updatedAt = if (currentHash != hash) System.currentTimeMillis() else it.updatedAt,
                    builtIn = builtIn.assetPath,
                    builtInHash = currentHash,
                    permissions = it.permissions + permissions,
                )
            }
        }
        return upgraded
    }

    /** Earlier versions of the built-ins, for copies made before templates kept their origin. */
    private suspend fun earlierVersions(): Map<String, BuiltInTemplate> = asset(EARLIER_ASSET)
        .lineSequence()
        .mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            val builtIn = BuiltInTemplate.entries.firstOrNull { it.assetPath == "templates/" + parts.getOrNull(1) }
            if (parts.size == 2 && builtIn != null) parts[0] to builtIn else null
        }.toMap()

    private suspend fun assetHash(builtIn: BuiltInTemplate): String =
        assetHashes.getOrPut(builtIn) { sha256(asset(builtIn.assetPath)) }

    private suspend fun update(id: String, change: (TemplateInfo) -> TemplateInfo) {
        store.updateData { catalog ->
            catalog.copy(templates = catalog.templates.map { if (it.id == id) change(it) else it })
        }
    }

    private suspend fun writeSource(id: String, source: String) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val temporary = File(directory, "$id.tmp")
        temporary.writeText(source)
        check(temporary.renameTo(file(id))) { "Could not store template $id" }
        sources[id] = source
    }

    private fun file(id: String) = File(directory, "$id.html")

    private suspend fun asset(path: String): String = withContext(Dispatchers.IO) {
        context.assets.open(path).use { it.readBytes().decodeToString() }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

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
    CLOCK("templates/clock.html", R.string.template_clock, listOf("id=\"apps\"", "id=\"time\"", "id=\"battery\"")),
    WEATHER("templates/weather.html", R.string.template_weather, listOf("id=\"now-icon\"", "id=\"condition\"")),
    NEXT("templates/next.html", R.string.template_next, listOf("function compactCountdown")),
    HOME("templates/home.html", R.string.template_home, listOf("id=\"status\"", "<template id=\"ha\">")),
    TILES("templates/tiles.html", R.string.template_tiles, listOf("id=\"calendar\"", "id=\"notes\"", "id=\"sky\"")),
    ;

    companion object {
        /** By elements every version of a built-in has, for copies that kept no origin. */
        fun recognize(source: String): BuiltInTemplate? = entries.firstOrNull { builtIn ->
            builtIn.markers.all {
                it in
                    source
            }
        }
    }
}
