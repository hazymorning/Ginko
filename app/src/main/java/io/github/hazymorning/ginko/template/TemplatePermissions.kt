package io.github.hazymorning.ginko.template

import android.net.Uri
import io.github.hazymorning.ginko.render.RenderPermissions
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * What a template may do beyond drawing itself. Each permission is granted per template by the
 * user and stored as a key in [TemplateInfo.permissions]:
 * - [HOME_ASSISTANT]: Home Assistant templates (`{{ }}`) and `/ha/` images,
 * - `internet:<host>` (or `<host>:<port>`): loading from and connecting to that host over https,
 * - `ha-action:<domain>.<service>@<entities>#<data>`: running that call on a tap without asking
 *   first, a stepper's with any number as its value ([HaActionPolicy.approvalKey]),
 * - [LOCATION]: the chosen place and its weather (`widget.location`, `widget.weather`),
 * - [CALENDAR]: upcoming events from the phone's calendars (`widget.events`).
 */
object TemplatePermissions {
    const val HOME_ASSISTANT = "home-assistant"
    const val LOCATION = "location"
    const val CALENDAR = "calendar"
    private const val INTERNET = "internet:"
    private const val HA_ACTION = "ha-action:"
    private const val HTTPS_PORT = 443

    /** A tap's Home Assistant action in a template, `data-action="ha:light.toggle"`, with domain and service. */
    private val haAction = Regex("""^ha:([a-z0-9_]+)\.([a-z0-9_]+)$""")

    /** What a host entry may look like; anything else never reaches the content security policy. */
    private val hostEntry = Regex("""^[a-z0-9.-]+(?::[0-9]{1,5})?$""")

    fun internet(hostAndPort: String): String = INTERNET + hostAndPort.lowercase()

    /**
     * "host" or "host:port" of an https or wss request, as [RenderPermissions.internetHosts] holds
     * them; null for other requests, which the page can never make.
     */
    fun hostOf(uri: Uri): String? {
        val host = uri.host?.lowercase()?.takeIf(String::isNotEmpty) ?: return null
        if (uri.scheme != "https" && uri.scheme != "wss") return null
        val port = uri.port
        return (if (port == -1 || port == HTTPS_PORT) host else "$host:$port").takeIf(hostEntry::matches)
    }

    /**
     * What the source itself shows it needs: Home Assistant data, place and weather, events, and
     * the approvals of the Home Assistant calls written on its elements. Only calls the policy
     * allows to approve are among them ([HaActionPolicy]), and no covers or scenes.
     */
    fun requestedBy(source: String): Set<String> {
        val features = TemplateFeatures.of(source)
        return buildSet {
            if (features.homeAssistant || features.homeAssistantImages) add(HOME_ASSISTANT)
            for ((domain, service, data) in literalCalls(source)) {
                // Covers and scenes are only looked up when a tap asks.
                if (HaActionPolicy.toInspect(data).isNotEmpty()) continue
                HaActionPolicy.approvalKey(domain, service, data)?.let(::add)
            }
            if (features.usesLocation) add(LOCATION)
            if (features.usesCalendar) add(CALENDAR)
        }
    }

    /**
     * The `ha:` calls written on elements: domain, service and the data Home Assistant gets, the
     * element's `data-entity` included. Calls a script sets, or that Jinja computes, are left out:
     * what they do is only known at the tap.
     */
    private fun literalCalls(source: String): List<Triple<String, String, JsonObject>> =
        SourceElements.tags(source).filterNot(SourceElements.Tag::dynamic).mapNotNull { tag ->
            val attributes = SourceElements.attributesOf(tag)
            val action = attributes["data-action"]?.trim().orEmpty()
            val (domain, service) = haAction.matchEntire(action)?.destructured ?: return@mapNotNull null
            val data = jsonObject(attributes["data-data"]) ?: return@mapNotNull null
            val entity = attributes["data-entity"]?.trim()?.takeIf(String::isNotEmpty)
            Triple(domain, service, HaActionPolicy.callData(entity, data))
        }

    /** The object in an action's `data-data`; empty without one, null if it is not a JSON object. */
    private fun jsonObject(text: String?): JsonObject? {
        if (text.isNullOrBlank()) return JsonObject(emptyMap())
        return try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: SerializationException) {
            null
        }
    }

    fun forRender(granted: Set<String>): RenderPermissions = RenderPermissions(
        internetHosts =
            granted
                .filter { it.startsWith(INTERNET) }
                .map { it.removePrefix(INTERNET) }
                .filter(hostEntry::matches)
                .toSet(),
        homeAssistant = HOME_ASSISTANT in granted,
        location = LOCATION in granted,
        calendar = CALENDAR in granted,
    )

    /**
     * Whether the template uses data it may not see yet; it then shows a request for the permission.
     * Templates that use Home Assistant only optionally show their source without it instead.
     */
    fun lacksDataPermission(features: TemplateFeatures, permissions: RenderPermissions): Boolean =
        (features.homeAssistant && !features.homeAssistantOptional && !permissions.homeAssistant) ||
            (features.usesLocation && !permissions.location) ||
            (features.usesCalendar && !permissions.calendar)

    /**
     * Whether Home Assistant is asked to render the template: it has Jinja, and an optional one also
     * the permission (without it, it shows its source). Required ones ask for the permission first.
     */
    fun rendersWithHomeAssistant(features: TemplateFeatures, permissions: RenderPermissions): Boolean =
        features.homeAssistant && (!features.homeAssistantOptional || permissions.homeAssistant)

    /** Kept when a template is replaced by a new version from its URL: nothing that reaches the internet or acts. */
    fun keptOnReload(granted: Set<String>): Set<String> = granted.filterTo(mutableSetOf()) { it == HOME_ASSISTANT }

    /**
     * [permissions] in the order the app lists them: Home Assistant, place and weather, events,
     * internet hosts, then actions, each kind alphabetically; unknown keys last.
     */
    fun ordered(permissions: Collection<String>): List<String> =
        permissions.sortedWith(compareBy({ kindOf(it)?.let(::kindOrder) ?: Int.MAX_VALUE }, { it }))

    private fun kindOrder(kind: Kind): Int = when (kind) {
        Kind.HomeAssistant -> 0
        Kind.Location -> 1
        Kind.Calendar -> 2
        is Kind.Internet -> 3
        is Kind.Action -> 4
    }

    sealed interface Kind {
        data object HomeAssistant : Kind

        data class Internet(val host: String) : Kind

        /**
         * [service] runs on a tap without asking, on [entities] ([HaTargets.ALL] for all), with [data]
         * as JSON and, for a stepper, any number it sets ([anyValue]).
         */
        data class Action(
            val service: String,
            val entities: List<String>,
            val data: String?,
            val anyValue: HaActionPolicy.AnyValue? = null,
        ) : Kind

        data object Location : Kind

        data object Calendar : Kind
    }

    fun kindOf(permission: String): Kind? = when {
        permission == HOME_ASSISTANT -> Kind.HomeAssistant

        permission == LOCATION -> Kind.Location

        permission == CALENDAR -> Kind.Calendar

        permission.startsWith(INTERNET) -> Kind.Internet(permission.removePrefix(INTERNET))

        permission.startsWith(HA_ACTION) ->
            HaActionPolicy.approvalOf(permission)?.let { Kind.Action(it.service, it.entities, it.data, it.anyValue) }

        else -> null
    }
}
