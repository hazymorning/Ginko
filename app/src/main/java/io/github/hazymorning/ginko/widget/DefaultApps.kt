package io.github.hazymorning.ginko.widget

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.net.toUri

/**
 * The package of the device's default app for each [AppRole]: the app the user chose, otherwise
 * the first app that handles the role's intent. Relies on the app's visibility of all packages
 * (QUERY_ALL_PACKAGES). Asks the package manager each time, so a new default counts at once.
 */
class DefaultApps(private val context: Context) {
    private val packageManager: PackageManager = context.packageManager

    /** Null if no app on the device fills [role]. */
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
        // Since API 33 telecom is a device feature of its own; without it there is no dialer to ask.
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
        /** Browsers handle every https address; no app can be verified for example.com. */
        private const val BROWSER_PROBE = "https://example.com/"

        /**
         * The intent's default handler, or the first candidate if the user chose none: Android then
         * resolves to its chooser, whose package is not among the candidates.
         */
        fun choose(resolved: String?, candidates: List<String>): String? =
            resolved?.takeIf { it in candidates } ?: candidates.firstOrNull()
    }
}
