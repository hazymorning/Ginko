package io.github.hazymorning.ginko.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.ui.editor.EditorScreen
import io.github.hazymorning.ginko.ui.settings.HaLoginScreen
import io.github.hazymorning.ginko.ui.settings.PrivacyScreen
import io.github.hazymorning.ginko.ui.settings.SettingsScreen
import io.github.hazymorning.ginko.ui.templates.TemplateListScreen
import io.github.hazymorning.ginko.ui.theme.GinkoTheme
import io.github.hazymorning.ginko.update.RenderWorker
import io.github.hazymorning.ginko.widget.AppLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

class MainActivity : ComponentActivity() {
    /** A screen a widget asked to open; the navigation consumes it. */
    private val requested = MutableStateFlow<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = graph
        graph.trackScreen(lifecycle)
        if (savedInstanceState == null) {
            graph.scope.launch {
                graph.templates.installBuiltIns()
                // Starts the live service if needed; allowed now because the app is in the foreground.
                graph.scheduler.reconcile()
            }
            // Opening the app updates all widgets whose inputs changed (a WebView update counts).
            RenderWorker.enqueue(this, widgetIds = null, force = false)
            requested.value = routeOf(intent)
        }
        setContent {
            GinkoTheme {
                val route by requested.collectAsStateWithLifecycle()
                AppNavigation(route) { requested.value = null }
            }
        }
    }

    // With CLEAR_TOP and SINGLE_TOP, a tap on a widget while the app is open arrives here and adds
    // the screen on top instead of replacing the task, so an editor with unsaved changes stays.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requested.value = routeOf(intent)
    }

    // The activity is exported (launcher), so extras and data may come from any app and have any type.
    private fun routeOf(intent: Intent): Route? {
        val templateId = intent.getStringExtra(EXTRA_TEMPLATE_ID)
        // Widget taps on url:ginko://settings and …/settings/location, as explicit intents.
        val link = intent.dataString?.let(AppLink::of)
        return when {
            templateId != null -> EditorRoute(templateId, intent.getStringExtra(EXTRA_MESSAGE))
            link == AppLink.SETTINGS || link == AppLink.PLACE -> SettingsRoute(place = link == AppLink.PLACE)
            intent.getBooleanExtra(EXTRA_SETTINGS, false) -> SettingsRoute()
            else -> null
        }
    }

    companion object {
        private const val EXTRA_TEMPLATE_ID = "templateId"
        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_SETTINGS = "settings"

        /** Opens a template in the editor, with an error message from the widget. */
        fun editorIntent(context: Context, templateId: String, message: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_TEMPLATE_ID, templateId)
                .putExtra(EXTRA_MESSAGE, message)
                .addFlags(REUSE_FLAGS)

        /** Opens the settings, for example from a widget that needs Home Assistant. */
        fun settingsIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_SETTINGS, true).addFlags(REUSE_FLAGS)

        private const val REUSE_FLAGS = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
}

private sealed interface Route

@Serializable
private data object TemplateListRoute : Route

@Serializable
private data class EditorRoute(val templateId: String, val widgetError: String? = null) : Route

/** Saved-state key for a widget error that arrives while the template's editor is already open. */
private const val LATER_WIDGET_ERROR = "laterWidgetError"

/** With [place], the dialog to choose the weather's place opens right away. */
@Serializable
private data class SettingsRoute(val place: Boolean = false) : Route

@Serializable
private data class HaLoginRoute(val url: String)

@Serializable
private data object PrivacyRoute

@Composable
private fun AppNavigation(requested: Route?, onConsumed: () -> Unit) {
    val navController = rememberNavController()
    NavHost(
        navController,
        startDestination = TemplateListRoute,
        enterTransition = ScreenTransitions.enter,
        exitTransition = ScreenTransitions.exit,
        popEnterTransition = ScreenTransitions.popEnter,
        popExitTransition = ScreenTransitions.popExit,
    ) {
        composable<TemplateListRoute> {
            TemplateListScreen(
                onOpenEditor = { navController.navigate(EditorRoute(it)) },
                onOpenSettings = { navController.navigate(SettingsRoute()) },
            )
        }
        composable<EditorRoute> { entry ->
            val route = entry.toRoute<EditorRoute>()
            val laterError by entry.savedStateHandle
                .getStateFlow<String?>(LATER_WIDGET_ERROR, null)
                .collectAsStateWithLifecycle()
            EditorScreen(
                templateId = route.templateId,
                widgetError = route.widgetError,
                laterWidgetError = laterError,
                onLaterWidgetErrorShown = { entry.savedStateHandle[LATER_WIDGET_ERROR] = null },
                onBack = { navController.popBackStack() },
                canAddToHomeScreen = true,
            )
        }
        composable<SettingsRoute> { entry ->
            SettingsScreen(
                openPlace = entry.toRoute<SettingsRoute>().place,
                onBack = { navController.popBackStack() },
                onSignIn = { url -> navController.navigate(HaLoginRoute(url)) },
                onOpenPrivacy = { navController.navigate(PrivacyRoute) },
            )
        }
        composable<PrivacyRoute> {
            PrivacyScreen(onBack = { navController.popBackStack() })
        }
        composable<HaLoginRoute> { entry ->
            HaLoginScreen(
                url = entry.toRoute<HaLoginRoute>().url,
                // Only this screen: if the user already went back, nothing else is closed.
                onDone = { navController.popBackStack<HaLoginRoute>(inclusive = true) },
                onBack = { navController.popBackStack() },
            )
        }
    }
    LaunchedEffect(requested) {
        if (requested == null) return@LaunchedEffect
        val editorRoute = requested as? EditorRoute
        val openEditor =
            navController.currentBackStackEntry?.takeIf { entry ->
                editorRoute != null &&
                    entry.destination.hasRoute<EditorRoute>() &&
                    entry.toRoute<EditorRoute>().templateId == editorRoute.templateId
            }
        if (editorRoute != null && openEditor != null) {
            // The editor of this template is open, maybe with unsaved changes: show the message
            // there instead of a second editor on top whose saving would hide or undo them.
            openEditor.savedStateHandle[LATER_WIDGET_ERROR] = editorRoute.widgetError
        } else {
            navController.navigate(requested) { launchSingleTop = requested is SettingsRoute }
        }
        onConsumed()
    }
}
