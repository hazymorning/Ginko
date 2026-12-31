package io.github.hazymorning.ginko.template

import kotlin.math.roundToInt

data class TemplateFeatures(
    val refreshMinutes: Int?,
    val async: Boolean,
    val themed: Boolean,
    val homeAssistant: Boolean,
    val homeAssistantImages: Boolean,
    val invalidRefresh: String?,
    val data: Set<DataKind> = emptySet(),
    val usesGrid: Boolean = false,
    val homeAssistantOptional: Boolean = false,
    val values: Set<WidgetValue> = emptySet(),
    val unknownValues: List<String> = emptyList(),
    /** The names of the values from other apps that elements show. */
    val receivedValues: Set<String> = emptySet(),
    /** Whether a script can read every value from other apps. */
    val readsReceivedValues: Boolean = false,
) {
    /** Values from other apps need none: each one that comes updates the widgets that show it. */
    val needsPeriodicUpdates: Boolean
        get() = refreshMinutes != null || homeAssistant || data.any { it != DataKind.VALUES } || values.isNotEmpty()

    fun showsReceived(name: String): Boolean = readsReceivedValues || name in receivedValues

    companion object {
        private const val MIN_REFRESH_SECONDS = 60
        private const val SECONDS_PER_MINUTE = 60.0
        private const val OPTIONAL = "optional"
        private val metaStart = Regex("""<meta\b""", RegexOption.IGNORE_CASE)

        private val entityAttribute = attribute("data-entity")
        private val valueAttribute = attribute(WidgetValue.ATTRIBUTE)

        private val themeMarkers = listOf("color-scheme", "--sys-", "widget.dark")

        fun of(source: String): TemplateFeatures {
            var refresh: String? = null
            var async = false
            var homeAssistantOptional = false
            for (tag in metaTags(source)) {
                val attributes = SourceElements.attributesOf(tag.removeSuffix("/"))
                when (attributes["name"]?.lowercase()) {
                    "widget-refresh" -> refresh = attributes["content"].orEmpty().trim()
                    "widget-async" -> async = true
                    "widget-home-assistant" -> homeAssistantOptional = isOptional(attributes["content"])
                }
            }
            val refreshMinutes = refresh?.let(::refreshMinutes)
            val keys = valueAttribute.valuesIn(source).filterNot { "{{" in it }.map(SourceElements::unescape)
            val values = keys.mapNotNull(WidgetValue::of).toSet()
            val receivedValues = keys.mapNotNull(ValueName::inKey).toSet()
            return TemplateFeatures(
                refreshMinutes = refreshMinutes,
                async = async,
                themed = themeMarkers.any { source.contains(it) },
                homeAssistant = source.contains("{{") || source.contains("{%"),
                homeAssistantImages = source.contains("/ha/"),
                invalidRefresh = refresh?.takeIf { refreshMinutes == null },
                data =
                    DataKind.entries.filterTo(mutableSetOf()) { it.isIn(source) } + values.mapNotNull { it.data } +
                        setOfNotNull(DataKind.VALUES.takeIf { receivedValues.isNotEmpty() }),
                usesGrid = source.contains("widget.grid"),
                homeAssistantOptional = homeAssistantOptional,
                values = values,
                unknownValues = keys.filter { WidgetValue.of(it) == null && ValueName.inKey(it) == null },
                receivedValues = receivedValues,
                readsReceivedValues = DataKind.VALUES.isIn(source),
            )
        }

        /** Without their ">". Where there is none any more, the search ends instead of starting over at every tag. */
        private fun metaTags(source: String): Sequence<String> = sequence {
            var index = 0
            while (true) {
                val start = metaStart.find(source, index)?.range?.first ?: break
                val end = source.indexOf('>', start)
                if (end < 0) break
                yield(source.substring(start, end))
                index = end + 1
            }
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
