package io.github.hazymorning.ginko.render

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaErrorText
import io.github.hazymorning.ginko.ha.HaRender
import io.github.hazymorning.ginko.ha.HomeAssistant
import io.github.hazymorning.ginko.sources.WidgetDataSource
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.template.TemplatePermissions
import io.github.hazymorning.ginko.template.TemplateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred

/** How a template looks, as cards in lists show it. */
sealed interface TemplatePreview {
    data class Image(val bitmap: Bitmap) : TemplatePreview

    data object NeedsHomeAssistant : TemplatePreview

    /** The template needs a permission the user has not given (the editor asks for it). */
    data object NeedsPermission : TemplatePreview

    data class Failed(val message: String) : TemplatePreview
}

/**
 * Renders previews of templates on demand, through the same renderer as the widgets, and keeps
 * recent ones in memory. A changed source, size or theme renders anew, and so do templates with
 * changing content (clock, Home Assistant) after a minute.
 */
class TemplatePreviews(
    private val context: Context,
    private val templates: TemplateRepository,
    private val templatesPrepared: Deferred<*>,
    private val homeAssistant: HomeAssistant,
    private val renderer: WidgetRenderer,
    private val widgetData: WidgetDataSource,
) {
    private val cache =
        object : LruCache<String, TemplatePreview>(CACHE_BYTES) {
            override fun sizeOf(key: String, value: TemplatePreview): Int =
                (value as? TemplatePreview.Image)?.bitmap?.allocationByteCount ?: 1
        }

    /** Null if the template no longer exists. */
    suspend fun preview(templateId: String, size: WidgetSize, dark: Boolean): TemplatePreview? = try {
        render(templateId, size, dark)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unexpected: RuntimeException) {
        // A fault of the app itself: the card shows it instead of loading forever.
        TemplatePreview.Failed(context.getString(R.string.widget_fault, unexpected.toString()))
    }

    private suspend fun render(templateId: String, size: WidgetSize, dark: Boolean): TemplatePreview? {
        templatesPrepared.await()
        val info = templates.info(templateId) ?: return null
        val source = templates.source(templateId) ?: return null
        val features = TemplateFeatures.of(source)
        val permissions = TemplatePermissions.forRender(info.permissions)
        if (TemplatePermissions.lacksDataPermission(features, permissions)) return TemplatePreview.NeedsPermission
        val data = widgetData.forTemplate(features, permissions)
        val themedDark = dark && features.themed
        val minute = if (features.needsPeriodicUpdates) System.currentTimeMillis() / MINUTE_MILLIS else 0
        val key =
            "$templateId/${source.hashCode()}/${info.permissions.hashCode()}/" +
                "${size.widthDp}x${size.heightDp}/$themedDark/$minute/${data.version}"
        cache.get(key)?.let { return it }
        val document =
            when (val rendered = homeAssistant.document(source, features, permissions.homeAssistant)) {
                is HaRender.Ready -> rendered.document
                HaRender.NotConfigured -> return TemplatePreview.NeedsHomeAssistant
                is HaRender.Failed -> return TemplatePreview.Failed(HaErrorText.of(context, rendered.error))
            }
        val request =
            RenderRequest(
                document.html,
                size,
                themedDark,
                features.async,
                permissions,
                data = data,
                homeAssistant = document.homeAssistant,
            )
        return when (val result = renderer.render(request)) {
            is RenderResult.Success -> TemplatePreview.Image(result.bitmap).also { cache.put(key, it) }
            is RenderResult.Failure -> TemplatePreview.Failed(RenderErrorText.of(context, result.error))
        }
    }

    private companion object {
        /** A dozen previews of a wide widget at a typical density. */
        const val CACHE_BYTES = 16 * 1024 * 1024
        const val MINUTE_MILLIS = 60_000L
    }
}
