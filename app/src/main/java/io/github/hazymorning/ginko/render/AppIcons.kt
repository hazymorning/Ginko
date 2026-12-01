package io.github.hazymorning.ginko.render

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.hazymorning.ginko.widget.AppRole
import io.github.hazymorning.ginko.widget.DefaultApps
import java.io.ByteArrayOutputStream

/**
 * App icons as PNG for `/app-icon/<package>` and `/app-icon/@<role>` (the default app, see
 * [AppRole]), optionally as a single-color themed icon; cached for the lifetime of the process.
 */
class AppIcons(private val packageManager: PackageManager, private val defaultApps: DefaultApps) {
    private val cache =
        object : LruCache<String, ByteArray>(CACHE_BYTES) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size
        }

    /**
     * The PNG bytes of the icon of [target], a package name or "@" and a role; with [tint] (opaque
     * ARGB) the themed icon in that color. Null if the app is not installed or no app fills the role.
     */
    fun png(target: String, tint: Int? = null): ByteArray? {
        val packageName =
            if (target.startsWith(AppRole.PREFIX)) {
                AppRole.of(target.removePrefix(AppRole.PREFIX))?.let(defaultApps::packageFor) ?: return null
            } else {
                target
            }
        // The resolved package, not the role: a new default app gets its own entry.
        val key = if (tint == null) packageName else "$packageName?tint=${Integer.toHexString(tint)}"
        cache.get(key)?.let { return it }
        val drawable =
            try {
                packageManager.getApplicationIcon(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                return null
            }
        val bitmap =
            tint?.let { themed(drawable, it) } ?: drawable.toBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val png =
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        cache.put(key, png)
        return png
    }

    /**
     * The icon in one color, like the system's themed icons: the monochrome layer of an adaptive
     * icon (from API 33; otherwise, or without one, its foreground layer), filled with [tint]. Null
     * for icons that are not adaptive; they are shown unchanged.
     */
    private fun themed(drawable: Drawable, tint: Int): Bitmap? {
        val adaptive = drawable as? AdaptiveIconDrawable ?: return null
        val monochrome = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) adaptive.monochrome else null
        val layer = monochrome ?: adaptive.foreground ?: return null
        val bitmap = createBitmap(ICON_SIZE_PX, ICON_SIZE_PX)
        val canvas = Canvas(bitmap)
        // A layer is 108 units wide, of which the middle 72 are visible: those fill the bitmap.
        val overhang = ICON_SIZE_PX / 4
        layer.setBounds(-overhang, -overhang, ICON_SIZE_PX + overhang, ICON_SIZE_PX + overhang)
        layer.draw(canvas)
        // Keeps only the layer's shape (its alpha), in the tint.
        canvas.drawColor(tint, PorterDuff.Mode.SRC_IN)
        return bitmap
    }

    private companion object {
        /** Large enough to stay sharp at 64 dp on high-density screens. */
        const val ICON_SIZE_PX = 192
        const val CACHE_BYTES = 4 * 1024 * 1024
    }
}
