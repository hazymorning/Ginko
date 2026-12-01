package io.github.hazymorning.ginko.ha

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

// Answers come from whatever server the user configured, so a field of an unexpected type reads as
// missing instead of throwing like JsonElement.jsonPrimitive would.

/** The field's content if it is a string, number or boolean. */
internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

internal fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
