package io.github.hazymorning.ginko.template

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Which Home Assistant calls a widget tap may run without asking. */
object HaActionPolicy {
    private val SECURE_DOMAINS = setOf("lock", "alarm_control_panel", "valve")
    private const val COVER = "cover"
    private const val SCENE = "scene"
    private const val SCRIPT = "script"
    private const val GROUP = "group"

    val SAFE_COVER_CLASSES = setOf("awning", "blind", "curtain", "damper", "shade", "shutter")

    private val OWN_DOMAIN_SERVICES =
        setOf(
            "automation", "button", "climate", "counter", "cover", "fan", "humidifier", "input_boolean",
            "input_button", "input_datetime", "input_number", "input_select", "input_text", "lawn_mower",
            "light", "media_player", "number", "remote", "scene", "script", "select", "siren", "switch",
            "timer", "vacuum", "water_heater",
        )

    /** Safe to target in bulk; switches and buttons may drive a gate. */
    private val CONTAINED_DOMAINS =
        setOf("climate", "fan", "humidifier", "lawn_mower", "light", "media_player", "vacuum", "water_heater")

    private val SCRIPT_ENTITY_SERVICES = setOf("turn_on", "turn_off", "toggle")

    private val INSPECTED_DOMAINS = setOf(COVER, SCENE)

    private const val MAX_INSPECTED = 12

    private const val PREFIX = "ha-action:"
    private const val TARGETS = '@'
    private const val DATA = '#'
    private val ENTITY_ID = Regex("""[a-z0-9_]+\.[a-z0-9_]+""")

    private val ANY = JsonPrimitive("*")
    private val JSON_NUMBER = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

    /** Stepper calls, approved for any number in [fields]. */
    enum class AnyValue(val service: String, val fields: Set<String>) {
        TEMPERATURE("climate.set_temperature", setOf("temperature", "target_temp_low", "target_temp_high")),
        POSITION("cover.set_cover_position", setOf("position")),
    }

    data class Approval(
        val service: String,
        val entities: List<String>,
        val data: String?,
        val anyValue: AnyValue? = null,
    )

    data class Inspected(val deviceClass: String, val members: List<String>)

    sealed interface Inspection {
        data class Found(val entities: Map<String, Inspected>) : Inspection

        data object TooMany : Inspection

        data object Unavailable : Inspection
    }

    fun callData(entityId: String?, data: JsonObject): JsonObject =
        entityId?.let { JsonObject(data + ("entity_id" to JsonPrimitive(it))) } ?: data

    /** `ha-action:<service>@<entities>[#<data>]`; null means always ask. */
    fun approvalKey(domain: String, service: String, data: JsonObject): String? {
        val targets = HaTargets.of(data) ?: return null
        val entities = targets.entities
        if (domain !in OWN_DOMAIN_SERVICES || targets.others.isNotEmpty() || entities.isEmpty()) return null
        if (entities.any { it != HaTargets.ALL && domainOf(it) != domain }) return null
        if (HaTargets.ALL in entities && domain !in CONTAINED_DOMAINS) return null
        // script.<name> runs that script; an entity_id is only a variable.
        if (domain == SCRIPT && service !in SCRIPT_ENTITY_SERVICES) return null
        val named = mentioned(data)
        if (named.any(::isSecureOrGroup)) return null
        if (named.any { domainOf(it) in INSPECTED_DOMAINS && domainOf(it) != domain }) return null
        val stepped = anyValueOf("$domain.$service")?.fields.orEmpty()
        val rest =
            JsonObject(
                (data - HaTargets.FIELDS).mapValues { (name, value) ->
                    when {
                        name !in stepped -> value

                        // ANY too, so stored keys round-trip; HA rejects a literal "*".
                        isNumber(value) || value == ANY -> ANY

                        else -> return null
                    }
                },
            )
        return "$PREFIX$domain.$service$TARGETS${entities.joinToString(",")}" +
            if (rest.isEmpty()) "" else DATA + canonical(rest).toString()
    }

    /** True for calls that may unlock, open or disarm something. */
    fun isSecure(domain: String, data: JsonObject, inspection: Inspection): Boolean {
        val targets = HaTargets.of(data) ?: return true
        val found = (inspection as? Inspection.Found)?.entities ?: return true
        if (domain in SECURE_DOMAINS) return true
        val named = mentioned(data) + found.values.flatMap(Inspected::members)
        if (named.any(::isSecureOrGroup)) return true
        for (entity in named.filter { domainOf(it) in INSPECTED_DOMAINS }) {
            val state = found[entity] ?: return true
            // A cover group's members are checked themselves.
            if (domainOf(entity) == COVER && state.members.isEmpty() && state.deviceClass !in SAFE_COVER_CLASSES) {
                return true
            }
        }
        val unseen = targets.others.isNotEmpty() || HaTargets.ALL in targets.entities
        return unseen && domain !in CONTAINED_DOMAINS
    }

    fun toInspect(data: JsonObject): Set<String> =
        mentioned(data).filterTo(mutableSetOf()) { domainOf(it) in INSPECTED_DOMAINS }

    suspend fun inspect(data: JsonObject, state: suspend (String) -> Inspected?): Inspection {
        val found = mutableMapOf<String, Inspected>()
        var next = toInspect(data)
        while (next.isNotEmpty()) {
            if (found.size + next.size > MAX_INSPECTED) return Inspection.TooMany
            for (entity in next) found[entity] = state(entity) ?: return Inspection.Unavailable
            next = found.values.flatMap(Inspected::members).filterTo(mutableSetOf()) {
                domainOf(it) in INSPECTED_DOMAINS && it !in found
            }
        }
        return Inspection.Found(found)
    }

    fun approvalOf(key: String): Approval? {
        if (!key.startsWith(PREFIX)) return null
        val call = key.removePrefix(PREFIX).substringBefore(DATA)
        val restText = key.substringAfter(DATA, "").ifEmpty { null }
        val rest =
            try {
                restText?.let { Json.parseToJsonElement(it) as? JsonObject ?: return null } ?: JsonObject(emptyMap())
            } catch (_: SerializationException) {
                return null
            }
        val service = call.substringBefore(TARGETS)
        val entities = call.substringAfter(TARGETS, "")
        val data = JsonObject(rest + ("entity_id" to JsonPrimitive(entities)))
        val domain = service.substringBefore('.')
        if (approvalKey(domain, service.substringAfter('.', ""), data) != key) return null
        val anyValue = anyValueOf(service)?.takeIf { stepper -> stepper.fields.any { rest[it] == ANY } }
        val exact = JsonObject(rest - anyValue?.fields.orEmpty()).takeIf { it.isNotEmpty() }
        return Approval(service, entities.split(','), exact?.toString(), anyValue)
    }

    private fun anyValueOf(service: String): AnyValue? = AnyValue.entries.firstOrNull { it.service == service }

    fun hasNonNumberValue(domain: String, service: String, data: JsonObject): Boolean {
        val fields = anyValueOf("$domain.$service")?.fields ?: return false
        return fields.any { field -> data[field]?.let { !isNumber(it) && it != ANY } == true }
    }

    /** Strict JSON number; a lenient parser lets NaN through. */
    private fun isNumber(value: JsonElement): Boolean =
        value is JsonPrimitive && !value.isString && JSON_NUMBER.matches(value.content)

    /** Also ids in keys and inside text; HA strips what surrounds an id. */
    private fun mentioned(data: JsonObject): Set<String> = buildSet {
        fun addIds(text: String) = ENTITY_ID.findAll(text.lowercase()).mapTo(this) { it.value }
        fun visit(element: JsonElement) {
            when (element) {
                is JsonObject -> element.forEach { (name, value) ->
                    addIds(name)
                    visit(value)
                }

                is JsonArray -> element.forEach(::visit)

                is JsonPrimitive -> if (element.isString) addIds(element.content)
            }
        }
        visit(data)
    }

    private fun domainOf(entityId: String): String = entityId.substringBefore('.')

    private fun isSecureOrGroup(entityId: String): Boolean = domainOf(entityId) in SECURE_DOMAINS + GROUP

    private fun canonical(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to canonical(it.value) })
        is JsonArray -> JsonArray(element.map(::canonical))
        else -> element
    }
}
