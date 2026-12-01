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
    /** Set for templates imported from a URL, which can then be reloaded. */
    val sourceUrl: String? = null,
    val updatedAt: Long,
    /** The built-in template this one was installed from, with the SHA-256 of that version. */
    val builtIn: String? = null,
    val builtInHash: String? = null,
    /** What the user allowed this template, see [TemplatePermissions]. */
    val permissions: Set<String> = emptySet(),
)

@Serializable
internal data class TemplateCatalog(
    val templates: List<TemplateInfo> = emptyList(),
    /** Asset paths of the built-in templates installed so far; each is installed once. */
    val installedBuiltIns: Set<String> = emptySet(),
)

/** Templates as HTML files in the app's storage; names and other metadata in a DataStore. */
class TemplateRepository(private val context: Context) {
    private val store = jsonDataStore(context, "templates.json", TemplateCatalog.serializer(), TemplateCatalog())
    private val directory = File(context.filesDir, "templates")

    /** Sources read since the process started; every write goes through this class and updates it. */
    private val sources = ConcurrentHashMap<String, String>()

    val templates: Flow<List<TemplateInfo>> =
        store.data.map { catalog -> catalog.templates.sortedBy { it.name.lowercase() } }

    suspend fun info(id: String): TemplateInfo? = store.data
        .first()
        .templates
        .firstOrNull { it.id == id }

    /** The template's HTML, or null if the template does not exist (any more). */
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

    /** A copy has the same code, so it keeps the original's permissions. */
    suspend fun duplicate(id: String): TemplateInfo? {
        val original = info(id) ?: return null
        val source = source(id) ?: return null
        val copy = create(context.getString(R.string.template_copy_name, original.name), source)
        update(copy.id) { it.copy(permissions = original.permissions) }
        return copy.copy(permissions = original.permissions)
    }

    suspend fun grant(id: String, permissions: Set<String>) =
        update(id) { it.copy(permissions = it.permissions + permissions) }

    /** Takes [permissions] back; where the template still needs one, it asks for it again. */
    suspend fun revoke(id: String, permissions: Set<String>) =
        update(id) { it.copy(permissions = it.permissions - permissions) }

    suspend fun setPermissions(id: String, permissions: Set<String>) = update(id) { it.copy(permissions = permissions) }

    suspend fun delete(id: String) {
        store.updateData { catalog -> catalog.copy(templates = catalog.templates.filterNot { it.id == id }) }
        withContext(Dispatchers.IO) { file(id).delete() }
        sources.remove(id)
    }

    /** Puts a deleted template back under its id, so widgets that showed it show it again. */
    suspend fun restore(info: TemplateInfo, source: String) {
        writeSource(info.id, source)
        store.updateData { catalog ->
            catalog.copy(templates = catalog.templates.filterNot { it.id == info.id } + info)
        }
    }

    /**
     * A new template from the skeleton (an example button and the basic layout), named
     * "[baseName]", or "[baseName] 2" and so on if that name is taken.
     */
    suspend fun createFromSkeleton(baseName: String): TemplateInfo = create(uniqueName(baseName), asset(SKELETON_ASSET))

    /**
     * A new template of the user's own, starting from a built-in one, with the permissions that
     * one needs (its code comes with the app).
     */
    suspend fun createFromBuiltIn(builtIn: BuiltInTemplate): TemplateInfo {
        val source = asset(builtIn.assetPath)
        val info = create(uniqueName(context.getString(builtIn.nameRes)), source)
        val permissions = TemplatePermissions.requestedBy(source)
        update(info.id) { it.copy(permissions = permissions) }
        return info.copy(permissions = permissions)
    }

    /** [baseName], or "[baseName] 2" and so on if that name is taken. */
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

    /**
     * Copies each built-in template into the user's templates once, so it can be edited, with the
     * permissions it needs (its code comes with the app). Built-ins added by an app update arrive
     * the same way; one the user deleted does not come back.
     */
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

    /**
     * Brings copies of built-in templates that the user never changed to the current version, so
     * placed widgets get design updates of the app; runs at process start, before any widget
     * renders. Edited copies stay as they are. Returns the ids of the changed templates.
     */
    suspend fun prepare(): List<String> {
        val upgraded = mutableListOf<String>()
        for (info in store.data.first().templates) {
            val source = source(info.id) ?: continue
            val hash = sha256(source)
            val builtIn =
                BuiltInTemplate.entries.firstOrNull { builtIn ->
                    info.builtIn == builtIn.assetPath && info.builtInHash == hash
                } ?: continue
            val current = asset(builtIn.assetPath)
            val currentHash = sha256(current)
            if (currentHash == hash) continue
            writeSource(info.id, current)
            val permissions = TemplatePermissions.requestedBy(current)
            update(info.id) {
                it.copy(
                    updatedAt = System.currentTimeMillis(),
                    builtIn = builtIn.assetPath,
                    builtInHash = currentHash,
                    permissions = it.permissions + permissions,
                )
            }
            upgraded += info.id
        }
        return upgraded
    }

    private suspend fun update(id: String, change: (TemplateInfo) -> TemplateInfo) {
        store.updateData { catalog ->
            catalog.copy(templates = catalog.templates.map { if (it.id == id) change(it) else it })
        }
    }

    private suspend fun writeSource(id: String, source: String) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        // Write and rename so a crash never leaves a half-written template behind.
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
    }
}

/** The default templates that come with the app, as installed into the user's templates. */
enum class BuiltInTemplate(val assetPath: String, @param:StringRes val nameRes: Int) {
    CLOCK("templates/clock.html", R.string.template_clock),
    WEATHER("templates/weather.html", R.string.template_weather),
    NEXT("templates/next.html", R.string.template_next),
    HOME("templates/home.html", R.string.template_home),
    TILES("templates/tiles.html", R.string.template_tiles),
}
