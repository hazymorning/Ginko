package io.github.hazymorning.ginko.template

import android.net.Uri
import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.render.RenderPermissions
import kotlinx.serialization.json.JsonObject

object TemplatePermissions {
    const val HOME_ASSISTANT = "home-assistant"
    const val LOCATION = "location"
    const val CALENDAR = "calendar"
    const val BLUETOOTH = "bluetooth"
    const val VALUES = "values"
    private const val INTERNET = "internet:"
    private const val HA_CALL = "ha:"
    private const val HTTPS_PORT = 443

    /** Strict so no entry can inject into the CSP. */
    private val hostEntry = Regex("""[a-z0-9.-]+(?::[0-9]{1,5})?""")

    fun internet(hostAndPort: String): String = INTERNET + hostAndPort.lowercase()

    fun hostOf(uri: Uri): String? {
        val host = uri.host?.lowercase()?.takeIf(String::isNotEmpty) ?: return null
        if (uri.scheme != "https" && uri.scheme != "wss") return null
        val port = uri.port
        return (if (port == -1 || port == HTTPS_PORT) host else "$host:$port").takeIf(hostEntry::matches)
    }

    fun requestedBy(source: String, features: TemplateFeatures = TemplateFeatures.of(source)): Set<String> = buildSet {
        if (features.homeAssistant || features.homeAssistantImages) add(HOME_ASSISTANT)
        for ((domain, service, data) in literalCalls(source)) {
            // Covers and scenes are checked when a tap asks.
            if (HaActionPolicy.toInspect(data).isNotEmpty()) continue
            HaActionPolicy.approvalKey(domain, service, data)?.let(::add)
        }
        addAll(features.data.mapNotNull(DataKind::permission))
    }

    private fun literalCalls(source: String): List<Triple<String, String, JsonObject>> =
        SourceElements.tags(source).filterNot(SourceElements.Tag::dynamic).mapNotNull { tag ->
            val attributes = SourceElements.attributesOf(tag.text)
            val action = attributes["data-action"]?.trim()?.takeIf { it.startsWith(HA_CALL) }
            val (domain, service) =
                action?.removePrefix(HA_CALL)?.let(HA_NAME::matchEntire)?.destructured ?: return@mapNotNull null
            val data = jsonObjectOrNull(attributes["data-data"].orEmpty().ifBlank { "{}" }) ?: return@mapNotNull null
            val entity = attributes["data-entity"]?.trim()?.takeIf(String::isNotEmpty)
            Triple(domain, service, HaActionPolicy.callData(entity, data))
        }

    fun forRender(granted: Set<String>): RenderPermissions = RenderPermissions(
        internetHosts =
            granted
                .filter { it.startsWith(INTERNET) }
                .map { it.removePrefix(INTERNET) }
                .filter(hostEntry::matches)
                .toSet(),
        homeAssistant = HOME_ASSISTANT in granted,
        data = DataKind.entries.filterTo(mutableSetOf()) { it.permission == null || it.permission in granted },
    )

    fun lacksDataPermission(features: TemplateFeatures, permissions: RenderPermissions): Boolean =
        (features.homeAssistant && !features.homeAssistantOptional && !permissions.homeAssistant) ||
            !permissions.data.containsAll(features.data)

    /** Without the permission, the template's Jinja must not even reach Home Assistant. */
    fun rendersWithHomeAssistant(features: TemplateFeatures, permissions: RenderPermissions): Boolean =
        features.homeAssistant && permissions.homeAssistant

    fun keptOnReload(granted: Set<String>): Set<String> = granted.filterTo(mutableSetOf()) { it == HOME_ASSISTANT }

    fun ordered(permissions: Collection<String>): List<String> =
        permissions.sortedWith(compareBy({ kindOf(it)?.let(::kindOrder) ?: Int.MAX_VALUE }, { it }))

    private fun kindOrder(kind: Kind): Int = when (kind) {
        Kind.HomeAssistant -> 0
        Kind.Location -> 1
        Kind.Calendar -> 2
        Kind.Bluetooth -> 3
        Kind.Values -> 4
        is Kind.Internet -> 5
        is HaActionPolicy.Approval -> 6
    }

    sealed interface Kind {
        data object HomeAssistant : Kind

        data class Internet(val host: String) : Kind

        data object Location : Kind

        data object Calendar : Kind

        data object Bluetooth : Kind

        data object Values : Kind
    }

    fun kindOf(permission: String): Kind? = when {
        permission == HOME_ASSISTANT -> Kind.HomeAssistant
        permission == LOCATION -> Kind.Location
        permission == CALENDAR -> Kind.Calendar
        permission == BLUETOOTH -> Kind.Bluetooth
        permission == VALUES -> Kind.Values
        permission.startsWith(INTERNET) -> Kind.Internet(permission.removePrefix(INTERNET))
        else -> HaActionPolicy.approvalOf(permission)
    }
}
