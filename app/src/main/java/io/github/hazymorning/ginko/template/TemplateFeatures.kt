package io.github.hazymorning.ginko.template

import kotlin.math.roundToInt

/** What a template needs from the app, read statically from its source. */
data class TemplateFeatures(
    /** Re-render interval from `<meta name="widget-refresh">`, in whole minutes, or null. */
    val refreshMinutes: Int?,
    /** `<meta name="widget-async">`: the page calls `widget.done()` itself. */
    val async: Boolean,
    /** Uses the system theme, so light and dark variants are rendered. */
    val themed: Boolean,
    /** Contains Jinja syntax and is rendered by Home Assistant first. */
    val homeAssistant: Boolean,
    /** Mentions `/ha/`, the path of Home Assistant images. */
    val homeAssistantImages: Boolean,
    /** The `widget-refresh` value could not be read; it is ignored. */
    val invalidRefresh: String?,
    /** Reads `widget.location` or `widget.weather`. */
    val usesLocation: Boolean = false,
    /** Reads `widget.events`. */
    val usesCalendar: Boolean = false,
    /** Reads `widget.grid`, which changes with the widgets around it. */
    val usesGrid: Boolean = false,
    /**
     * `<meta name="widget-home-assistant" content="optional">`: without Home Assistant (or its
     * permission) the template shows its source as it is, instead of asking for Home Assistant.
     */
    val homeAssistantOptional: Boolean = false,
    /** Entity ids of the literal `data-entity` attributes; Home Assistant gets them as the variable `entities`. */
    val entities: List<String> = emptyList(),
) {
    /** Clocks, Home Assistant, weather and calendar change without the template changing. */
    val needsPeriodicUpdates: Boolean get() = refreshMinutes != null || homeAssistant || usesLocation || usesCalendar

    companion object {
        private const val MIN_REFRESH_SECONDS = 60
        private const val SECONDS_PER_MINUTE = 60.0
        private const val OPTIONAL = "optional"
        private val metaTag = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val attribute = Regex("""([^\s=/>]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?""")

        /** A `data-entity` attribute and its value as written. */
        private val entityAttribute =
            Regex("""(?<![\w-])data-entity\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""", RegexOption.IGNORE_CASE)
        private val entityId = Regex("""[a-z0-9_]+\.[a-z0-9_]+""")

        /** "color-scheme" covers both the prefers-color-scheme media query and the color-scheme property. */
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

        /**
         * The entity ids of the literal `data-entity` attributes in [source], each once, in the
         * order they appear; values that are no entity id (for example Jinja) are left out.
         */
        fun entities(source: String): List<String> = entityAttribute
            .findAll(source)
            .map { match ->
                val (doubleQuoted, singleQuoted, bare) = match.destructured
                doubleQuoted.ifEmpty { singleQuoted.ifEmpty { bare } }.trim()
            }.filter(entityId::matches)
            .distinct()
            .toList()

        private fun isOptional(content: String?): Boolean = content.orEmpty().trim().equals(OPTIONAL, ignoreCase = true)

        /** Seconds to whole minutes: at least one minute, rounded half up. */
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
