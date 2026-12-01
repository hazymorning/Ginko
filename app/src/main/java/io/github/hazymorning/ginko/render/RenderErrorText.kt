package io.github.hazymorning.ginko.render

import android.content.Context
import io.github.hazymorning.ginko.R

/** User-facing description of a render error. */
object RenderErrorText {
    fun of(context: Context, error: RenderError): String = when (error) {
        is RenderError.Timeout -> context.getString(R.string.render_error_timeout, error.seconds)
        RenderError.CaptureFailed -> context.getString(R.string.render_error_capture)
        RenderError.RendererCrashed -> context.getString(R.string.render_error_crashed)
        is RenderError.WebViewUnavailable -> context.getString(R.string.render_error_webview, error.detail)
    }
}
