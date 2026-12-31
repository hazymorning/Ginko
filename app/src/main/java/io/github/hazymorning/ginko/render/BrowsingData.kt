package io.github.hazymorning.ginko.render

import android.content.Context
import android.util.AndroidRuntimeException
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature

/** Deletes all that pages left in the app's WebViews, such as the cookies of a login page. The app needs none of it. */
fun forgetBrowsingData(context: Context) {
    val storage =
        try {
            WebStorage.getInstance()
        } catch (_: AndroidRuntimeException) {
            // Without a WebView, there is nothing to delete.
            return
        }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
        WebStorageCompat.deleteBrowsingData(storage) {}
    } else {
        storage.deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
        WebView(context).run {
            clearCache(true)
            destroy()
        }
    }
}
