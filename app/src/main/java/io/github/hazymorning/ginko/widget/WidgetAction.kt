package io.github.hazymorning.ginko.widget

import io.github.hazymorning.ginko.template.HaActionPolicy
import io.github.hazymorning.ginko.template.HaTargets
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** What a tap on an element with `data-action` does. */
sealed interface WidgetAction {
    data class OpenApp(val packageName: String) : WidgetAction

    /** `app:@phone` and the other roles: the device's default app, see [DefaultApps]. */
    data class OpenDefaultApp(val role: AppRole) : WidgetAction

    data class OpenUri(val uri: String) : WidgetAction

    data class SendIntent(
        val action: String,
        val data: String?,
        val packageName: String?,
        val className: String?,
        val extras: Map<String, IntentExtra>,
    ) : WidgetAction

    data object Refresh : WidgetAction

    data class CallHomeAssistant(
        val domain: String,
        val service: String,
        val entityId: String?,
        val data: JsonObject,
    ) : WidgetAction {
        /** What Home Assistant gets: [data], with [entityId] as its `entity_id`. */
        val callData: JsonObject get() = HaActionPolicy.callData(entityId, data)

        /** Null if Home Assistant could read them differently from the app; the parser rejects such actions. */
        val targets: HaTargets? get() = HaTargets.of(callData)

        /** The permission that lets a tap run this call (a stepper's with any value); null if it asks on every tap. */
        val approvalKey: String? get() = HaActionPolicy.approvalKey(domain, service, callData)

        companion object {
            /**
             * The action as [ActionReceiver], [HaActionActivity] and the worker carry it, its parts as
             * strings; null unless it is one the parser accepts.
             */
            fun of(domain: String, service: String, entityId: String?, data: String): CallHomeAssistant? = try {
                (Json.parseToJsonElement(data) as? JsonObject)
                    ?.let { CallHomeAssistant(domain, service, entityId, it) }
                    ?.takeIf { it.targets != null }
            } catch (_: SerializationException) {
                null
            }
        }
    }
}

/** Extras from `data-intent-extras`: only JSON strings, numbers and booleans are allowed. */
sealed interface IntentExtra {
    data class Text(val value: String) : IntentExtra

    data class Whole(val value: Long) : IntentExtra

    data class Decimal(val value: Double) : IntentExtra

    data class Flag(val value: Boolean) : IntentExtra
}

sealed interface ParsedAction {
    data class Valid(val action: WidgetAction) : ParsedAction

    data class Invalid(val raw: String, val problem: ActionProblem) : ParsedAction
}

sealed interface ActionProblem {
    data class UnknownType(val raw: String) : ActionProblem

    data object MissingTarget : ActionProblem

    /** `app:@<name>` with a [name] that is not one of the [AppRole]s. */
    data class UnknownAppRole(val name: String) : ActionProblem

    data object UriWithoutScheme : ActionProblem

    /** `file:` URIs: Android refuses to hand them to other apps. */
    data object FileUri : ActionProblem

    data object MissingIntentAction : ActionProblem

    data object ClassWithoutPackage : ActionProblem

    /** [attribute] is not a JSON object of the allowed value types. */
    data class InvalidJson(val attribute: String) : ActionProblem

    data object InvalidHomeAssistantService : ActionProblem

    /** Targets other than ids ([HaTargets.of]), which Home Assistant could read differently from the app. */
    data object InvalidHomeAssistantTarget : ActionProblem

    /** The action's attributes together exceed [limitBytes] (UTF-8). */
    data class TooLarge(val limitBytes: Int) : ActionProblem
}

/** Parses the `data-*` attributes of one element (keys as in `element.dataset`). */
object ActionParser {
    /** A scheme is enough: "sms:" opens the messaging app without a recipient. */
    private val uriWithScheme = Regex("""^[A-Za-z][A-Za-z0-9+.\-]*:.*""")
    private val haService = Regex("""^([a-z0-9_]+)\.([a-z0-9_]+)$""")

    /**
     * Upper limit for the attributes one action uses. They travel in intents, PendingIntents and
     * WorkManager data (at most 10 KiB, where a character can take up to 6 bytes).
     */
    const val MAX_ACTION_BYTES = 4096

    /** Longer actions are shortened in hints and warnings. */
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
            // Relative class names (".MainActivity") are resolved against the package.
            className = className?.let { if (it.startsWith('.')) packageName + it else it },
            extras = jsonObject(data["intentExtras"], "data-intent-extras").mapValues { (_, value) -> extra(value) },
        )
    }

    private fun extra(value: JsonElement): IntentExtra {
        val primitive = value as? JsonPrimitive
        return when {
            primitive == null || primitive is JsonNull -> null

            primitive.isString -> IntentExtra.Text(primitive.content)

            else -> {
                primitive.booleanOrNull?.let(IntentExtra::Flag)
                    ?: primitive.longOrNull?.let(IntentExtra::Whole)
                    ?: primitive.doubleOrNull?.let(IntentExtra::Decimal)
            }
        } ?: throw Rejected(ActionProblem.InvalidJson("data-intent-extras"))
    }

    private fun homeAssistant(target: String, data: Map<String, String>): WidgetAction.CallHomeAssistant {
        val match = haService.matchEntire(target) ?: throw Rejected(ActionProblem.InvalidHomeAssistantService)
        val action =
            WidgetAction.CallHomeAssistant(
                domain = match.groupValues[1],
                service = match.groupValues[2],
                entityId = data.value("entity"),
                data = jsonObject(data["data"], "data-data"),
            )
        if (action.targets == null) throw Rejected(ActionProblem.InvalidHomeAssistantTarget)
        // The tap hands the action to WorkManager with the data serialized again, where control
        // characters grow to six bytes each ("\u0001"); the limit applies to that form.
        val transported =
            listOf(action.domain, action.service, action.entityId.orEmpty(), action.data.toString())
                .sumOf { it.encodeToByteArray().size }
        if (transported > MAX_ACTION_BYTES) throw Rejected(ActionProblem.TooLarge(MAX_ACTION_BYTES))
        return action
    }

    private fun jsonObject(source: String?, attribute: String): JsonObject {
        if (source.isNullOrBlank()) return JsonObject(emptyMap())
        val element =
            try {
                Json.parseToJsonElement(source)
            } catch (_: SerializationException) {
                throw Rejected(ActionProblem.InvalidJson(attribute))
            }
        return element as? JsonObject ?: throw Rejected(ActionProblem.InvalidJson(attribute))
    }

    private fun Map<String, String>.value(key: String): String? = get(key)?.trim()?.takeIf(String::isNotEmpty)

    private fun isFileUri(uri: String): Boolean = uri.trimStart().startsWith("file:", ignoreCase = true)
}
