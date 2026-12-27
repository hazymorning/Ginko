package io.github.hazymorning.ginko.template

import kotlin.math.roundToInt

data class TemplateFeatures(
    val refreshMinutes: Int?,
    val async: Boolean,
    val themed: Boolean,
    val homeAssistant: Boolean,
    val homeAssistantImages: Boolean,
    val invalidRefresh: String?,
    val usesLocation: Boolean = false,
    val usesCalendar: Boolean = false,
    val usesGrid: Boolean = false,
    val homeAssistantOptional: Boolean = false,
    val values: Set<WidgetValue> = emptySet(),
    val unknownValues: List<String> = emptyList(),
) {
    val needsPeriodicUpdates: Boolean
        get() = refreshMinutes != null || homeAssistant || usesLocation || usesCalendar || values.isNotEmpty()

    companion object {
        private const val MIN_REFRESH_SECONDS = 60
        private const val SECONDS_PER_MINUTE = 60.0
        private const val OPTIONAL = "optional"
        private val metaTag = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)

        private val entityAttribute = attribute("data-entity")
        private val valueAttribute = attribute(WidgetValue.ATTRIBUTE)

        private val themeMarkers = listOf("color-scheme", "--sys-", "widget.dark")

        fun of(source: String): TemplateFeatures {
            var refresh: String? = null
            var async = false
            var homeAssistantOptional = false
            for (tag in metaTag.findAll(source)) {
                val attributes = SourceElements.attributesOf(tag.value.removeSuffix(">").removeSuffix("/"))
                when (attributes["name"]?.lowercase()) {
                    "widget-refresh" -> refresh = attributes["content"].orEmpty().trim()
                    "widget-async" -> async = true
                    "widget-home-assistant" -> homeAssistantOptional = isOptional(attributes["content"])
                }
            }
            val refreshMinutes = refresh?.let(::refreshMinutes)
            val (known, unknown) = valueAttribute.valuesIn(source).partition { WidgetValue.of(it) != null }
            val values = known.mapNotNull(WidgetValue::of).toSet()
            return TemplateFeatures(
                refreshMinutes = refreshMinutes,
                async = async,
                themed = themeMarkers.any { source.contains(it) },
                homeAssistant = source.contains("{{") || source.contains("{%"),
                homeAssistantImages = source.contains("/ha/"),
                invalidRefresh = refresh?.takeIf { refreshMinutes == null },
                usesLocation =
                    source.contains("widget.location") || source.contains("widget.weather") ||
                        values.any { it.usesLocation },
                usesCalendar = source.contains("widget.events") || values.any { it.usesCalendar },
                usesGrid = source.contains("widget.grid"),
                homeAssistantOptional = homeAssistantOptional,
                values = values,
                unknownValues = unknown.filterNot { it.startsWith("{{") },
            )
        }

        fun entities(source: String): List<String> = entityAttribute.valuesIn(source).filter(HA_NAME::matches)

        private fun attribute(name: String) =
            Regex("""(?<![\w-])$name\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""", RegexOption.IGNORE_CASE)

        private fun Regex.valuesIn(source: String): List<String> = findAll(source)
            .map { match ->
                val (doubleQuoted, singleQuoted, bare) = match.destructured
                doubleQuoted.ifEmpty { singleQuoted.ifEmpty { bare } }.trim()
            }.distinct()
            .toList()

        private fun isOptional(content: String?): Boolean = content.orEmpty().trim().equals(OPTIONAL, ignoreCase = true)

        fun refreshMinutes(seconds: String): Int? {
            val value = seconds.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
            return (value.coerceAtLeast(MIN_REFRESH_SECONDS.toDouble()) / SECONDS_PER_MINUTE).roundToInt()
        }
    }
}
