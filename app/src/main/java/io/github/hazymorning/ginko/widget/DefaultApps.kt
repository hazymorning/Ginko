package io.github.hazymorning.ginko.widget

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.net.toUri

class DefaultApps(private val context: Context) {
    private val packageManager: PackageManager = context.packageManager

    fun packageFor(role: AppRole): String? = when (role) {
        AppRole.PHONE -> defaultDialer() ?: resolve(Intent(Intent.ACTION_DIAL))

        AppRole.MESSAGES -> {
            Telephony.Sms.getDefaultSmsPackage(context)
                ?: resolve(Intent(Intent.ACTION_SENDTO, "smsto:".toUri()))
        }

        AppRole.CAMERA -> resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

        AppRole.BROWSER -> resolve(
            Intent(Intent.ACTION_VIEW, BROWSER_PROBE.toUri()).addCategory(Intent.CATEGORY_BROWSABLE),
        )
    }

    private fun defaultDialer(): String? {
        val telecom =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM)
        return if (telecom) context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage else null
    }

    private fun resolve(intent: Intent): String? {
        val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        val candidates = packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return choose(resolved?.activityInfo?.packageName, candidates.map { it.activityInfo.packageName })
    }

    companion object {
        /** No app can verify links for example.com, so only browsers take it. */
        private const val BROWSER_PROBE = "https://example.com/"

        /** With no default, Android resolves to its chooser, not a candidate. */
        fun choose(resolved: String?, candidates: List<String>): String? =
            resolved?.takeIf { it in candidates } ?: candidates.firstOrNull()
    }
}
