package io.github.hazymorning.ginko.widget

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import io.github.hazymorning.ginko.update.RenderWorker

/**
 * Asks for calendar access after a tap on a calendar widget that has none yet
 * (`ginko://permission/calendar`); with access, the widgets show the events. Android no
 * longer shows the question after the user declined twice: then the app's system settings open,
 * where access can be granted. Started only by the app's own PendingIntents; not exported, so no
 * other app can bring up the question.
 */
class CalendarAccessActivity : ComponentActivity() {
    private val askCalendar =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                RenderWorker.enqueue(this, widgetIds = null, force = false)
            } else if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)) {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()),
                )
            }
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // After a configuration change the question is still open; its answer arrives as usual.
        if (savedInstanceState == null) askCalendar.launch(Manifest.permission.READ_CALENDAR)
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, CalendarAccessActivity::class.java)
    }
}
