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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ui.ScreenTransitions
import io.github.hazymorning.ginko.ui.configure.ConfigureScreen
import io.github.hazymorning.ginko.ui.configure.ConfigureViewModel
import io.github.hazymorning.ginko.ui.editor.EditorScreen
import io.github.hazymorning.ginko.ui.theme.GinkoTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * The widget's settings: opened by the launcher when a widget is placed, and later from the
 * widget's "configure" entry or its "tap to set up" placeholder. Chooses, creates and edits the
 * widget's template.
 */
class ConfigureActivity : ComponentActivity() {
    // Asked for once the widget is set up, for the live-update notification; the placement succeeds
    // whatever the answer, as the service also runs without a visible notification. The result is
    // set again here because a recreation during the question (rotation, dark mode, process death)
    // ran onCreate, which resets it to cancelled, and the launcher would remove the widget.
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
        // The activity is exported for the launcher; only widgets of this app are configured here.
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            widgetId !in WidgetProvider.placedWidgetIds(this)
        ) {
            finish()
            return
        }
        // Leaving without a choice cancels the placement (AppWidgetManager configuration contract).
        setResult(RESULT_CANCELED, result(widgetId))
        val graph = graph
        graph.trackScreen(lifecycle)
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
        // Below Android 13 notifications need no runtime permission.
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
        /** Opens the configuration for an existing widget, for example from its placeholder. */
        fun reconfigureIntent(context: Context, widgetId: Int): Intent = Intent(context, ConfigureActivity::class.java)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
    }
}

@Serializable
private data object ConfigureRoute

@Serializable
private data class EditorRoute(val templateId: String)

@Composable
private fun ConfigureNavigation(widgetId: Int, onApplied: (liveUpdates: Boolean) -> Unit, onClose: () -> Unit) {
    val navController = rememberNavController()
    // Scoped to the activity, so the choice survives a visit to the editor.
    val viewModel: ConfigureViewModel = viewModel(factory = ConfigureViewModel.factory(widgetId))
    NavHost(
        navController,
        startDestination = ConfigureRoute,
        enterTransition = ScreenTransitions.enter,
        exitTransition = ScreenTransitions.exit,
        popEnterTransition = ScreenTransitions.popEnter,
        popExitTransition = ScreenTransitions.popExit,
    ) {
        composable<ConfigureRoute> {
            ConfigureScreen(
                viewModel = viewModel,
                onOpenEditor = { navController.navigate(EditorRoute(it)) },
                onApplied = onApplied,
                onClose = onClose,
            )
        }
        composable<EditorRoute> { entry ->
            EditorScreen(
                templateId = entry.toRoute<EditorRoute>().templateId,
                widgetError = null,
                laterWidgetError = null,
                onLaterWidgetErrorShown = {},
                onBack = { navController.popBackStack() },
            )
        }
    }
}
