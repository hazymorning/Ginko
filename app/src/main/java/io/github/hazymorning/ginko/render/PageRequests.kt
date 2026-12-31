package io.github.hazymorning.ginko.render

import android.net.Uri
import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import io.github.hazymorning.ginko.ha.HaImage
import io.github.hazymorning.ginko.ha.HaImages
import io.github.hazymorning.ginko.template.TemplatePermissions
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection.HTTP_BAD_METHOD
import java.net.HttpURLConnection.HTTP_BAD_REQUEST
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_NO_CONTENT
import java.net.HttpURLConnection.HTTP_OK

internal class PageRequests(
    private val appIcons: AppIcons,
    assets: WebViewAssetLoader.AssetsPathHandler,
    private val homeAssistantImages: HaImages,
    private val page: () -> Page,
    private val onBlocked: (permission: String) -> Unit,
) {
    class Page(
        val document: String = "",
        val permissions: RenderPermissions = RenderPermissions(),
        val appIconTargets: Set<String> = emptySet(),
        val readyByUptimeMillis: Long = 0,
    )

    private val loader =
        WebViewAssetLoader
            .Builder()
            .addPathHandler(DOCUMENT_PREFIX) { document(page()) }
            .addPathHandler(ASSETS_PREFIX, assets)
            .build()

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.host != WebViewAssetLoader.DEFAULT_DOMAIN) {
            val host = TemplatePermissions.hostOf(url)
            if (host != null && host in page().permissions.internetHosts) return null
            host?.let { onBlocked(TemplatePermissions.internet(it)) }
            return status(HTTP_FORBIDDEN, "Forbidden")
        }
        val path = url.encodedPath.orEmpty()
        if (path.startsWith(HOME_ASSISTANT_PREFIX)) {
            val current = page()
            if (!current.permissions.homeAssistant) {
                onBlocked(TemplatePermissions.HOME_ASSISTANT)
                return status(HTTP_FORBIDDEN, "Forbidden")
            }
            if (request.method != "GET") return status(HTTP_BAD_METHOD, "Method Not Allowed")
            val query = url.encodedQuery?.let { "?$it" }.orEmpty()
            val timeoutMillis = current.readyByUptimeMillis - SystemClock.uptimeMillis() - DECODE_AND_REPORT_MILLIS
            val image = homeAssistantImages.fetch(path.removePrefix(HOME_ASSISTANT_PREFIX) + query, timeoutMillis)
            return when (image) {
                is HaImage.Image -> response(image.mimeType, image.bytes)
                is HaImage.Unavailable -> status(image.code, image.reason)
            }
        }
        if (path.startsWith(APP_ICON_PREFIX)) return appIcon(url)
        if (path == FAVICON_PATH) return status(HTTP_NO_CONTENT, "No Content")
        return loader.shouldInterceptRequest(url) ?: notFound()
    }

    private fun appIcon(url: Uri): WebResourceResponse {
        val target = url.path.orEmpty().removePrefix(APP_ICON_PREFIX)
        val tint =
            url.getQueryParameter(TINT_PARAMETER)?.let { value ->
                IconTint.parse(value) ?: return status(HTTP_BAD_REQUEST, "Bad Request")
            }
        if (target !in page().appIconTargets) return notFound()
        return appIcons.png(target, tint)?.let { response("image/png", it) } ?: notFound()
    }

    companion object {
        const val ORIGIN = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}"
        const val DOCUMENT_URL = "$ORIGIN/widget/index.html"
        private const val DOCUMENT_PREFIX = "/widget/"
        private const val APP_ICON_PREFIX = "/app-icon/"
        private const val TINT_PARAMETER = "tint"
        private const val ASSETS_PREFIX = "/assets/"

        private const val HOME_ASSISTANT_PREFIX = "/ha/"
        private const val FAVICON_PATH = "/favicon.ico"

        private const val DECODE_AND_REPORT_MILLIS = 1_000L

        /** Keeps fetch, WebSocket and beacons to the permitted hosts, too, which [intercept] never sees. */
        fun contentSecurityPolicy(permissions: RenderPermissions): String {
            val hosts = permissions.internetHosts.joinToString("") { " https://$it" }
            val sockets = permissions.internetHosts.joinToString("") { " wss://$it" }
            return listOf(
                "default-src 'none'",
                "script-src 'self' 'unsafe-inline' 'unsafe-eval'$hosts",
                "style-src 'self' 'unsafe-inline'$hosts",
                "img-src 'self' data: blob:$hosts",
                "font-src 'self' data:$hosts",
                "media-src 'self' data: blob:$hosts",
                "connect-src 'self'$hosts$sockets",
                // [intercept] never sees what a service worker loads, not even its own script.
                "worker-src 'none'",
                "form-action 'none'",
                "base-uri 'none'",
                // HTML that scripts insert must pass page-guard.js.
                "require-trusted-types-for 'script'",
                "trusted-types default",
            ).joinToString("; ")
        }

        private fun document(page: Page) = response(
            "text/html",
            page.document.toByteArray(),
            mapOf(
                "Content-Security-Policy" to contentSecurityPolicy(page.permissions),
                "X-DNS-Prefetch-Control" to "off",
                "Referrer-Policy" to "no-referrer",
            ),
        )

        private fun response(mimeType: String, body: ByteArray, headers: Map<String, String> = emptyMap()) =
            WebResourceResponse(
                mimeType,
                "utf-8",
                HTTP_OK,
                "OK",
                headers + ("Cache-Control" to "no-store"),
                ByteArrayInputStream(body),
            )

        private fun notFound() = status(HTTP_NOT_FOUND, "Not Found")

        private fun status(code: Int, reason: String) =
            WebResourceResponse("text/plain", "utf-8", code, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
}
