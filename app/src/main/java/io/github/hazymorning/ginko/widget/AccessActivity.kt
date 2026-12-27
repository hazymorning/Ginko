package io.github.hazymorning.ginko.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import io.github.hazymorning.ginko.update.RenderWorker

/** Asks for a permission of Android from a widget. */
class AccessActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permission = intent.getStringExtra(EXTRA_PERMISSION) ?: return finish()
        val ask =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) {
                    RenderWorker.enqueue(this, widgetIds = null, force = false)
                } else if (!shouldShowRequestPermissionRationale(permission)) {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()),
                    )
                }
                finish()
            }
        if (savedInstanceState == null) ask.launch(permission)
    }

    companion object {
        private const val EXTRA_PERMISSION = "permission"

        fun intent(context: Context, permission: String): Intent =
            Intent(context, AccessActivity::class.java).putExtra(EXTRA_PERMISSION, permission)
    }
}
