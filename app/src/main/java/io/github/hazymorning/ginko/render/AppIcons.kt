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

class AppIcons(private val packageManager: PackageManager, private val defaultApps: DefaultApps) {
    private val cache =
        object : LruCache<String, ByteArray>(CACHE_BYTES) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size
        }

    fun png(target: String, tint: Int? = null): ByteArray? {
        val packageName =
            if (target.startsWith(AppRole.PREFIX)) {
                AppRole.of(target.removePrefix(AppRole.PREFIX))?.let(defaultApps::packageFor) ?: return null
            } else {
                target
            }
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

    private fun themed(drawable: Drawable, tint: Int): Bitmap? {
        val adaptive = drawable as? AdaptiveIconDrawable ?: return null
        val monochrome = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) adaptive.monochrome else null
        val layer = monochrome ?: adaptive.foreground ?: return null
        val bitmap = createBitmap(ICON_SIZE_PX, ICON_SIZE_PX)
        val canvas = Canvas(bitmap)
        // Layers are 108 units with the middle 72 visible.
        val overhang = ICON_SIZE_PX / 4
        layer.setBounds(-overhang, -overhang, ICON_SIZE_PX + overhang, ICON_SIZE_PX + overhang)
        layer.draw(canvas)
        canvas.drawColor(tint, PorterDuff.Mode.SRC_IN)
        return bitmap
    }

    private companion object {
        /** 64 dp at xxhdpi. */
        const val ICON_SIZE_PX = 192
        const val CACHE_BYTES = 4 * 1024 * 1024
    }
}
