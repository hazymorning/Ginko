package io.github.hazymorning.ginko.widget

import io.github.hazymorning.ginko.data.jsonObjectOrNull
import io.github.hazymorning.ginko.template.HA_NAME
import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.HaTargets
import java.io.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

sealed interface WidgetAction {
    data class OpenApp(val packageName: String) : WidgetAction

    data class OpenDefaultApp(val role: AppRole) : WidgetAction

    data class OpenUri(val uri: String) : WidgetAction

    data class SendIntent(
        val action: String,
        val data: String?,
        val packageName: String?,
        val className: String?,
        val extras: Map<String, Serializable>,
    ) : WidgetAction

    data object Refresh : WidgetAction

    data class CallHomeAssistant(
        val domain: String,
        val service: String,
        val entityId: String?,
        val data: JsonObject,
    ) : WidgetAction {
        val callData: JsonObject get() = HaActionPolicy.callData(entityId, data)

        val targets: HaTargets? get() = HaTargets.of(callData)

        val approvalKey: String? get() = HaActionPolicy.approvalKey(domain, service, callData)

        fun isAllowedBy(permissions: Set<String>): Boolean = approvalKey?.let(permissions::contains) == true

        /** The form in intents and work requests, also of widgets placed by older versions; see [of]. */
        val fields: Map<String, String?>
            get() = mapOf(DOMAIN to domain, SERVICE to service, ENTITY to entityId, DATA to data.toString())

        companion object {
            private const val DOMAIN = "domain"
            private const val SERVICE = "service"
            private const val ENTITY = "entity"
            private const val DATA = "data"

            fun of(field: (String) -> String?): CallHomeAssistant? {
                val domain = field(DOMAIN) ?: return null
                val service = field(SERVICE) ?: return null
                val data = field(DATA)?.let(::jsonObjectOrNull) ?: return null
                return CallHomeAssistant(domain, service, field(ENTITY), data).takeIf { it.targets != null }
            }
        }
    }
}

sealed interface ParsedAction {
    data class Valid(val action: WidgetAction) : ParsedAction

    data class Invalid(val raw: String, val problem: ActionProblem) : ParsedAction
}

sealed interface ActionProblem {
    data class UnknownType(val raw: String) : ActionProblem

    data object MissingTarget : ActionProblem

    data class UnknownAppRole(val name: String) : ActionProblem

    data object UriWithoutScheme : ActionProblem

    data object FileUri : ActionProblem

    data object MissingIntentAction : ActionProblem

    data object ClassWithoutPackage : ActionProblem

    data class InvalidJson(val attribute: String) : ActionProblem

    data object InvalidHomeAssistantService : ActionProblem

    data object InvalidHomeAssistantTarget : ActionProblem

    data class TooLarge(val limitBytes: Int) : ActionProblem
}

object ActionParser {
    private val uriWithScheme = Regex("""^[A-Za-z][A-Za-z0-9+.\-]*:.*""")

    const val MAX_ACTION_BYTES = 4096

    private const val MAX_SHOWN_CHARS = 80

    private val ACTION_KEYS =
        listOf("action", "intentAction", "intentData", "intentPackage", "intentClass", "intentExtras", "entity", "data")

    private class Rejected(val problem: ActionProblem) : Exception()

    fun parse(data: Map<String, String>): ParsedAction {
        val raw = data["action"].orEmpty().trim()
        val size = ACTION_KEYS.sumOf { key -> data[key]?.encodeToByteArray()?.size ?: 0 }
        if (size > MAX_ACTION_BYTES) return ParsedAction.Invalid(shown(raw), ActionProblem.TooLarge(MAX_ACTION_BYTES))
        return try {
            ParsedAction.Valid(action(raw, data))
        } catch (rejected: Rejected) {
            ParsedAction.Invalid(shown(raw), rejected.problem)
        }
    }

    private fun shown(raw: String): String =
        if (raw.length > MAX_SHOWN_CHARS) raw.take(MAX_SHOWN_CHARS - 1) + "…" else raw

    private fun action(raw: String, data: Map<String, String>): WidgetAction {
        if (raw == "refresh") return WidgetAction.Refresh
        if (raw == "intent") return intent(data)
        val type = raw.substringBefore(':', missingDelimiterValue = "")
        val target = raw.substringAfter(':').trim()
        return when (type) {
            "app" -> {
                if (target.isEmpty() || target.any(Char::isWhitespace)) throw Rejected(ActionProblem.MissingTarget)
                if (target.startsWith(AppRole.PREFIX)) {
                    val name = target.removePrefix(AppRole.PREFIX)
                    val role = AppRole.of(name) ?: throw Rejected(ActionProblem.UnknownAppRole(shown(name)))
                    WidgetAction.OpenDefaultApp(role)
                } else {
                    WidgetAction.OpenApp(target)
                }
            }

            "url" -> {
                if (target.isEmpty()) throw Rejected(ActionProblem.MissingTarget)
                if (!uriWithScheme.matches(target)) throw Rejected(ActionProblem.UriWithoutScheme)
                if (isFileUri(target)) throw Rejected(ActionProblem.FileUri)
                WidgetAction.OpenUri(target)
            }

            "ha" -> homeAssistant(target, data)

            else -> throw Rejected(ActionProblem.UnknownType(shown(raw)))
        }
    }

    private fun intent(data: Map<String, String>): WidgetAction.SendIntent {
        val action = data.value("intentAction") ?: throw Rejected(ActionProblem.MissingIntentAction)
        val packageName = data.value("intentPackage")
        val className = data.value("intentClass")
        if (className != null && packageName == null) throw Rejected(ActionProblem.ClassWithoutPackage)
        val intentData = data.value("intentData")
        if (intentData != null && isFileUri(intentData)) throw Rejected(ActionProblem.FileUri)
        return WidgetAction.SendIntent(
            action = action,
            data = intentData,
            packageName = packageName,
            className = className?.let { if (it.startsWith('.')) packageName + it else it },
            extras = jsonObject(data["intentExtras"], "data-intent-extras").mapValues { (_, value) -> extra(value) },
        )
    }

    private fun extra(value: JsonElement): Serializable = when {
        value !is JsonPrimitive || value is JsonNull -> null
        value.isString -> value.content
        else -> value.booleanOrNull ?: value.intOrNull ?: value.longOrNull ?: value.doubleOrNull
    } ?: throw Rejected(ActionProblem.InvalidJson("data-intent-extras"))

    private fun homeAssistant(target: String, data: Map<String, String>): WidgetAction.CallHomeAssistant {
        val (domain, service) =
            HA_NAME.matchEntire(target)?.destructured ?: throw Rejected(ActionProblem.InvalidHomeAssistantService)
        val action =
            WidgetAction.CallHomeAssistant(
                domain,
                service,
                entityId = data.value("entity"),
                data = jsonObject(data["data"], "data-data"),
            )
        if (action.targets == null) throw Rejected(ActionProblem.InvalidHomeAssistantTarget)
        val transported = action.fields.values.sumOf { it?.encodeToByteArray()?.size ?: 0 }
        if (transported > MAX_ACTION_BYTES) throw Rejected(ActionProblem.TooLarge(MAX_ACTION_BYTES))
        return action
    }

    private fun jsonObject(source: String?, attribute: String): JsonObject =
        jsonObjectOrNull(source.orEmpty().ifBlank { "{}" }) ?: throw Rejected(ActionProblem.InvalidJson(attribute))

    private fun Map<String, String>.value(key: String): String? = get(key)?.trim()?.takeIf(String::isNotEmpty)

    private fun isFileUri(uri: String): Boolean = uri.trimStart().startsWith("file:", ignoreCase = true)
}
