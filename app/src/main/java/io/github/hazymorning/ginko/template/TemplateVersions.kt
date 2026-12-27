package io.github.hazymorning.ginko.template

import android.util.AtomicFile
import androidx.core.util.writeText
import java.io.File

/** The code of a template as it was saved at [savedAt], in milliseconds. */
data class TemplateVersion(val savedAt: Long, val source: String)

/** Keeps what saving a template replaces, in a folder for each template with files named after the time. */
internal class TemplateVersions(private val directory: File) {
    /** The newest first. */
    fun of(templateId: String): List<TemplateVersion> =
        times(templateId).asReversed().map { TemplateVersion(it, file(templateId, it).readText()) }

    fun keep(templateId: String, version: TemplateVersion) {
        // Back to an earlier version and away from it again: the later time counts.
        of(templateId).filter { it.source == version.source }.forEach { file(templateId, it.savedAt).delete() }
        AtomicFile(file(templateId, version.savedAt)).writeText(version.source)
        val times = times(templateId)
        if (times.size > MAX_PER_TEMPLATE) file(templateId, leastMissed(times)).delete()
    }

    fun removeAllBut(templateIds: Set<String>) {
        directory.listFiles().orEmpty().filter { it.name !in templateIds }.forEach { it.deleteRecursively() }
    }

    private fun times(templateId: String): List<Long> = File(directory, templateId)
        .list()
        .orEmpty()
        .mapNotNull { it.removeSuffix(SUFFIX).toLongOrNull() }
        .sorted()

    private fun file(templateId: String, time: Long) = File(directory, "$templateId/$time$SUFFIX")

    companion object {
        const val MAX_PER_TEMPLATE = 10
        private const val SUFFIX = ".html"

        /**
         * Of several versions saved in a row, one is enough after a while. So that goes whose neighbors are nearest for
         * its age, never the oldest or the newest.
         */
        private fun leastMissed(times: List<Long>): Long = times
            .windowed(3)
            .minBy { (before, time, after) -> (after - before).toDouble() / (times.last() - time) }[1]
    }
}
