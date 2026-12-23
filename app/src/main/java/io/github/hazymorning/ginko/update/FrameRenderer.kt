package io.github.hazymorning.ginko.update

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.render.PageMessage
import io.github.hazymorning.ginko.render.PixelMapping
import io.github.hazymorning.ginko.render.RenderError
import io.github.hazymorning.ginko.render.RenderErrorText
import io.github.hazymorning.ginko.render.RenderPermissions
import io.github.hazymorning.ginko.render.RenderRequest
import io.github.hazymorning.ginko.render.RenderResult
import io.github.hazymorning.ginko.render.WidgetRenderer
import io.github.hazymorning.ginko.render.WidgetSize
import io.github.hazymorning.ginko.sources.WidgetData
import io.github.hazymorning.ginko.template.TemplateFeatures
import io.github.hazymorning.ginko.widget.BitmapBudget
import io.github.hazymorning.ginko.widget.WidgetFrame

class FrameRenderer(private val context: Context, private val renderer: WidgetRenderer) {
    sealed interface Result {
        data class Rendered(val frames: List<WidgetFrame>, val blocked: Set<String>) : Result

        data class Failed(val message: String) : Result
    }

    suspend fun render(
        document: HaDocument,
        sizes: List<WidgetSize>,
        features: TemplateFeatures,
        night: Boolean,
        bothThemes: Boolean,
        permissions: RenderPermissions,
        data: WidgetData,
    ): Result {
        val shownDark = features.themed && night
        val blocked = mutableSetOf<String>()
        val frames =
            BitmapBudget.plan(sizes.map(::imageBytes), bothThemes, screenBudget()).map { plan ->
                val size = sizes[plan.sizeIndex]
                val themes = if (plan.withOtherTheme) listOf(shownDark, !shownDark) else listOf(shownDark)
                val byTheme =
                    themes.associateWith { dark ->
                        val request = RenderRequest(document, size, dark, features.async, permissions, data)
                        when (val result = renderer.render(request)) {
                            is RenderResult.Success -> result
                            is RenderResult.Failure -> return Result.Failed(errorMessage(result))
                        }
                    }
                val shown = byTheme.getValue(shownDark)
                blocked += shown.blocked
                WidgetFrame(size, byTheme[false]?.bitmap, byTheme[true]?.bitmap, shown.elements)
            }
        return Result.Rendered(frames, blocked)
    }

    private fun errorMessage(failure: RenderResult.Failure): String {
        val error = RenderErrorText.of(context, failure.error)
        // Page errors can only explain a page that never got ready.
        if (failure.error !is RenderError.Timeout) return error
        val pageError = failure.messages.firstOrNull { it.level == PageMessage.Level.ERROR } ?: return error
        val hasLine = pageError.line > 0
        val detail =
            if (hasLine) {
                context.getString(R.string.render_error_script, pageError.text, pageError.line)
            } else {
                pageError.text
            }
        return error + "\n" + detail
    }

    private fun imageBytes(size: WidgetSize): Long {
        val density = context.resources.displayMetrics.density
        return BitmapBudget.imageBytes(
            PixelMapping.dpToPx(size.widthDp, density),
            PixelMapping.dpToPx(size.heightDp, density),
        )
    }

    private fun screenBudget(): Long {
        val mode = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).mode
        return BitmapBudget.limitBytes(mode.physicalWidth, mode.physicalHeight)
    }
}
