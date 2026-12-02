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
    val entities: List<String> = emptyList(),
) {
    val needsPeriodicUpdates: Boolean get() = refreshMinutes != null || homeAssistant || usesLocation || usesCalendar

    companion object {
        private const val MIN_REFRESH_SECONDS = 60
        private const val SECONDS_PER_MINUTE = 60.0
        private const val OPTIONAL = "optional"
        private val metaTag = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val attribute = Regex("""([^\s=/>]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?""")

        private val entityAttribute =
            Regex("""(?<![\w-])data-entity\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""", RegexOption.IGNORE_CASE)
        private val entityId = Regex("""[a-z0-9_]+\.[a-z0-9_]+""")

        private val themeMarkers = listOf("color-scheme", "--sys-", "widget.dark")

        fun of(source: String): TemplateFeatures {
            var refresh: String? = null
            var async = false
            var homeAssistantOptional = false
            for (tag in metaTag.findAll(source)) {
                val attributes =
                    attributes(
                        tag.value
                            .removePrefix("<meta")
                            .removeSuffix(">")
                            .removeSuffix("/"),
                    )
                when (attributes["name"]?.lowercase()) {
                    "widget-refresh" -> refresh = attributes["content"].orEmpty().trim()
                    "widget-async" -> async = true
                    "widget-home-assistant" -> homeAssistantOptional = isOptional(attributes["content"])
                }
            }
            val refreshMinutes = refresh?.let(::refreshMinutes)
            return TemplateFeatures(
                refreshMinutes = refreshMinutes,
                async = async,
                themed = themeMarkers.any { source.contains(it) },
                homeAssistant = source.contains("{{") || source.contains("{%"),
                homeAssistantImages = source.contains("/ha/"),
                invalidRefresh = refresh?.takeIf { refreshMinutes == null },
                usesLocation = source.contains("widget.location") || source.contains("widget.weather"),
                usesCalendar = source.contains("widget.events"),
                usesGrid = source.contains("widget.grid"),
                homeAssistantOptional = homeAssistantOptional,
                entities = entities(source),
            )
        }

        fun entities(source: String): List<String> = entityAttribute
            .findAll(source)
            .map { match ->
                val (doubleQuoted, singleQuoted, bare) = match.destructured
                doubleQuoted.ifEmpty { singleQuoted.ifEmpty { bare } }.trim()
            }.filter(entityId::matches)
            .distinct()
            .toList()

        private fun isOptional(content: String?): Boolean = content.orEmpty().trim().equals(OPTIONAL, ignoreCase = true)

        fun refreshMinutes(seconds: String): Int? {
            val value = seconds.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
            return (value.coerceAtLeast(MIN_REFRESH_SECONDS.toDouble()) / SECONDS_PER_MINUTE).roundToInt()
        }

        private fun attributes(tagBody: String): Map<String, String> = attribute.findAll(tagBody).associate { match ->
            val (name, doubleQuoted, singleQuoted, bare) = match.destructured
            name.lowercase() to doubleQuoted.ifEmpty { singleQuoted.ifEmpty { bare } }
        }
    }
}
