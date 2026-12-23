package io.github.hazymorning.ginko.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost

@Composable
fun SlidingNavHost(navController: NavHostController, startDestination: Any, builder: NavGraphBuilder.() -> Unit) {
    NavHost(
        navController,
        startDestination,
        enterTransition = {
            fadeIn(tween(MILLIS / 2)) + slideInHorizontally(tween(MILLIS, easing = Decelerate)) { it / OFFSET_PARTS }
        },
        exitTransition = { fadeOut(tween(MILLIS / 2, delayMillis = MILLIS)) },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = {
            fadeOut(tween(MILLIS, easing = Decelerate)) +
                slideOutHorizontally(tween(MILLIS, easing = Decelerate)) { it / OFFSET_PARTS }
        },
        builder = builder,
    )
}

private const val MILLIS = 300
private const val OFFSET_PARTS = 10
private val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
