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
        if (savedInstanceState == null) askCalendar.launch(Manifest.permission.READ_CALENDAR)
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, CalendarAccessActivity::class.java)
    }
}
