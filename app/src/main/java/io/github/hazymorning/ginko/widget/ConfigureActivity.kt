package io.github.hazymorning.ginko.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ui.SlidingNavHost
import io.github.hazymorning.ginko.ui.configure.ConfigureScreen
import io.github.hazymorning.ginko.ui.configure.ConfigureViewModel
import io.github.hazymorning.ginko.ui.editor.EditorScreen
import io.github.hazymorning.ginko.ui.editor.EditorViewModel
import io.github.hazymorning.ginko.ui.settings.ValuesScreen
import io.github.hazymorning.ginko.ui.theme.GinkoTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

class ConfigureActivity : ComponentActivity() {
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            setResult(RESULT_OK, result(widgetId()))
            finish()
        }

    private fun widgetId(): Int =
        intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val widgetId = widgetId()
        // Exported for the launcher: accept only this app's widgets.
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            widgetId !in WidgetProvider.placedWidgetIds(this)
        ) {
            finish()
            return
        }
        setResult(RESULT_CANCELED, result(widgetId))
        lifecycleScope.launch { graph.templates.installBuiltIns() }
        setContent {
            GinkoTheme {
                ConfigureNavigation(
                    widgetId = widgetId,
                    onApplied = { liveUpdates -> applied(widgetId, liveUpdates) },
                    onClose = ::finish,
                )
            }
        }
    }

    private fun applied(widgetId: Int, liveUpdates: Boolean) {
        setResult(RESULT_OK, result(widgetId))
        if (liveUpdates &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            finish()
        }
    }

    private fun result(widgetId: Int) = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)

    companion object {
        fun reconfigureIntent(context: Context, widgetId: Int): Intent = Intent(context, ConfigureActivity::class.java)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
    }
}

@Serializable
private data object ConfigureRoute

@Serializable
private data class EditorRoute(val templateId: String)

@Serializable
private data object ValuesRoute

@Composable
private fun ConfigureNavigation(widgetId: Int, onApplied: (liveUpdates: Boolean) -> Unit, onClose: () -> Unit) {
    val navController = rememberNavController()
    // The choice survives a visit to the editor.
    val viewModel: ConfigureViewModel = viewModel(factory = ConfigureViewModel.factory(widgetId))
    SlidingNavHost(navController, startDestination = ConfigureRoute) {
        composable<ConfigureRoute> {
            ConfigureScreen(
                viewModel = viewModel,
                onOpenEditor = { navController.navigate(EditorRoute(it)) },
                onApplied = onApplied,
                onClose = onClose,
            )
        }
        composable<EditorRoute> { entry ->
            val templateId = entry.toRoute<EditorRoute>().templateId
            EditorScreen(
                viewModel(factory = EditorViewModel.factory(templateId, widgetError = null, widgetId)),
                onBack = { navController.popBackStack() },
                onOpenValues = { navController.navigate(ValuesRoute) },
            )
        }
        composable<ValuesRoute> {
            ValuesScreen(onBack = { navController.popBackStack() })
        }
    }
}
