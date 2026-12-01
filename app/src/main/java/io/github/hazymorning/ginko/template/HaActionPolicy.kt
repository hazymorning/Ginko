package io.github.hazymorning.ginko.template

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Which Home Assistant calls a widget tap may run without asking.
 *
 * A template can be allowed a call only if its service acts on entities of its own domain, named
 * one by one (lights and the like also all of them), and the call is not [secure][isSecure]. The
 * approval holds the exact call, its data included, so a template cannot turn an allowed tap into
 * another one; only the number a stepper sets may change ([AnyValue]). All other calls ask on every
 * tap: services that act across domains (`homeassistant.toggle`), those of integrations
 * (`mqtt.publish`), and calls on devices, areas, floors or labels, whose members can be anything
 * and change.
 */
object HaActionPolicy {
    /** Entities that unlock the house, disarm it or let water in. */
    private val SECURE_DOMAINS = setOf("lock", "alarm_control_panel", "valve")
    private const val COVER = "cover"
    private const val SCENE = "scene"
    private const val SCRIPT = "script"
    private const val GROUP = "group"

    /** Covers that open no way into the house; any other device class, or none, counts as secure. */
    val SAFE_COVER_CLASSES = setOf("awning", "blind", "curtain", "damper", "shade", "shutter")

    /** Domains whose services act only on entities of the domain itself. */
    private val OWN_DOMAIN_SERVICES =
        setOf(
            "automation", "button", "climate", "counter", "cover", "fan", "humidifier", "input_boolean",
            "input_button", "input_datetime", "input_number", "input_select", "input_text", "lawn_mower",
            "light", "media_player", "number", "remote", "scene", "script", "select", "siren", "switch",
            "timer", "vacuum", "water_heater",
        )

    /**
     * Domains whose entities act on nothing but themselves and open nothing, so that a call may reach
     * all of them, or those of an area, without a warning. Not switches or buttons, which may drive a
     * gate, nor scenes, scripts and automations, which run other entities.
     */
    private val CONTAINED_DOMAINS =
        setOf("climate", "fan", "humidifier", "lawn_mower", "light", "media_player", "vacuum", "water_heater")

    /** Services of scripts that act on script entities; any other one runs the script of its name. */
    private val SCRIPT_ENTITY_SERVICES = setOf("turn_on", "turn_off", "toggle")

    /** Covers are secure by their device class, scenes and cover groups by their members. */
    private val INSPECTED_DOMAINS = setOf(COVER, SCENE)

    /** With more entities to look up, a call counts as secure without asking Home Assistant. */
    private const val MAX_INSPECTED = 12

    private const val PREFIX = "ha-action:"
    private const val TARGETS = '@'
    private const val DATA = '#'
    private val ENTITY_ID = Regex("""[a-z0-9_]+\.[a-z0-9_]+""")

    /** What a key holds in place of a stepper's number, so that every number gives the same key. */
    private val ANY = JsonPrimitive("*")
    private val JSON_NUMBER = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

    /**
     * Calls of steppers, which send another number with each tap (21.5, 22, …): their approval holds
     * for every number in [fields], or the stepper would ask again on every step. Anything but a
     * number there is not approved; the call's other data stays exact.
     */
    enum class AnyValue(val service: String, val fields: Set<String>) {
        TEMPERATURE("climate.set_temperature", setOf("temperature", "target_temp_low", "target_temp_high")),
        POSITION("cover.set_cover_position", setOf("position")),
    }

    /**
     * An allowed call as its key holds it: [service] ("light.turn_on") on [entities], with [data] as
     * JSON, and with any number in the fields of [anyValue].
     */
    data class Approval(
        val service: String,
        val entities: List<String>,
        val data: String?,
        val anyValue: AnyValue? = null,
    )

    /** What Home Assistant says about an entity: its device class ("" for none), and a scene's or group's members. */
    data class Inspected(val deviceClass: String, val members: List<String>)

    /** What [inspect] found out about the covers and scenes of a call. */
    sealed interface Inspection {
        data class Found(val entities: Map<String, Inspected>) : Inspection

        /** More than [MAX_INSPECTED] entities to look up: the call counts as secure. */
        data object TooMany : Inspection

        /** Home Assistant could not answer: the call cannot be checked now. */
        data object Unavailable : Inspection
    }

    /** What Home Assistant gets for an element's call: its `data-data`, with its `data-entity` as `entity_id`. */
    fun callData(entityId: String?, data: JsonObject): JsonObject =
        entityId?.let { JsonObject(data + ("entity_id" to JsonPrimitive(it))) } ?: data

    /**
     * The permission that lets a tap run exactly this call, or null for a call that asks on every
     * tap. [data] is what Home Assistant gets, the entity included: "ha-action:light.turn_on@light.a"
     * and, if the call has other data, "#" and that data as canonical JSON, with "*" for a stepper's
     * number ([AnyValue]). A cover or scene may still turn out to be secure: it is looked up before
     * each call ([inspect]).
     */
    fun approvalKey(domain: String, service: String, data: JsonObject): String? {
        val targets = HaTargets.of(data) ?: return null
        val entities = targets.entities
        // Entities of the service's own domain, each named, so that the approval shows what a tap acts on.
        if (domain !in OWN_DOMAIN_SERVICES || targets.others.isNotEmpty() || entities.isEmpty()) return null
        if (entities.any { it != HaTargets.ALL && domainOf(it) != domain }) return null
        if (HaTargets.ALL in entities && domain !in CONTAINED_DOMAINS) return null
        // script.<name> runs that script; an entity beside it would only be a variable.
        if (domain == SCRIPT && service !in SCRIPT_ENTITY_SERVICES) return null
        val named = mentioned(data)
        if (named.any(::isSecureOrGroup)) return null
        // Covers and scenes are looked up before each call, so only as the call's own targets.
        if (named.any { domainOf(it) in INSPECTED_DOMAINS && domainOf(it) != domain }) return null
        val stepped = anyValueOf("$domain.$service")?.fields.orEmpty()
        val rest =
            JsonObject(
                (data - HaTargets.FIELDS).mapValues { (name, value) ->
                    when {
                        name !in stepped -> value

                        // ANY itself too: a stored key reads back to itself (approvalOf). A tap that sends it
                        // gets the stepper's approval, and Home Assistant refuses the value.
                        isNumber(value) || value == ANY -> ANY

                        else -> return null
                    }
                },
            )
        return "$PREFIX$domain.$service$TARGETS${entities.joinToString(",")}" +
            if (rest.isEmpty()) "" else DATA + canonical(rest).toString()
    }

    /**
     * Whether the call may unlock, open or disarm something, so that it asks on every tap with a
     * warning: a lock, alarm panel, valve or group is its domain, is named in its data or is a member
     * of a scene or cover group it names; a cover it names is not of a [safe class][SAFE_COVER_CLASSES];
     * or it reaches anything but lights and the like through devices, areas, floors, labels or
     * "all". A call that could not be [inspected][inspect] counts as secure.
     */
    fun isSecure(domain: String, data: JsonObject, inspection: Inspection): Boolean {
        val targets = HaTargets.of(data) ?: return true
        val found = (inspection as? Inspection.Found)?.entities ?: return true
        if (domain in SECURE_DOMAINS) return true
        val named = mentioned(data) + found.values.flatMap(Inspected::members)
        if (named.any(::isSecureOrGroup)) return true
        for (entity in named.filter { domainOf(it) in INSPECTED_DOMAINS }) {
            val state = found[entity] ?: return true
            // A cover group stands for its members, which are among the named entities themselves.
            if (domainOf(entity) == COVER && state.members.isEmpty() && state.deviceClass !in SAFE_COVER_CLASSES) {
                return true
            }
        }
        val unseen = targets.others.isNotEmpty() || HaTargets.ALL in targets.entities
        return unseen && domain !in CONTAINED_DOMAINS
    }

    /** The covers and scenes the call names; what they are decides [isSecure], so a tap looks them up. */
    fun toInspect(data: JsonObject): Set<String> =
        mentioned(data).filterTo(mutableSetOf()) { domainOf(it) in INSPECTED_DOMAINS }

    /**
     * Looks up, through [state], what [isSecure] needs: each cover and scene the call names, and the
     * covers and scenes among their members. [state] is null when Home Assistant cannot answer.
     */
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

    /** The approval a permission key holds; null for keys this policy would not hand out now. */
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

    /** Whether a stepper's value is not a number, which is why the call cannot be allowed. */
    fun hasNonNumberValue(domain: String, service: String, data: JsonObject): Boolean {
        val fields = anyValueOf("$domain.$service")?.fields ?: return false
        return fields.any { field -> data[field]?.let { !isNumber(it) && it != ANY } == true }
    }

    /** A plain JSON number; not a string, bool or null, nor what a lenient parser lets through (NaN). */
    private fun isNumber(value: JsonElement): Boolean =
        value is JsonPrimitive && !value.isString && JSON_NUMBER.matches(value.content)

    /**
     * Every entity id in the call's data, in values and in keys (as in `scene.apply`'s `entities`),
     * also within other text: Home Assistant strips characters around an id that the app would keep.
     */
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

    /** A group can hold a lock or a garage door. */
    private fun isSecureOrGroup(entityId: String): Boolean = domainOf(entityId) in SECURE_DOMAINS + GROUP

    /** Keys sorted at every level, so equal data always gives the same approval. */
    private fun canonical(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to canonical(it.value) })
        is JsonArray -> JsonArray(element.map(::canonical))
        else -> element
    }
}
