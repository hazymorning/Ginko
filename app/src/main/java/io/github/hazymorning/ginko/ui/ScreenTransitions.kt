package io.github.hazymorning.ginko.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry

/**
 * Screen changes. The app's window shows the wallpaper, so a screen must never fade over nothing:
 * a new screen slides in over the old one, which stays until it is covered; going back, the top
 * screen slides away over the one below.
 */
object ScreenTransitions {
    private const val MILLIS = 300

    /** Material's emphasized decelerate curve. */
    private val easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        fadeIn(tween(MILLIS / 2)) + slideInHorizontally(tween(MILLIS, easing = easing)) { it / OFFSET_PARTS }
    }

    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        fadeOut(tween(MILLIS / 2, delayMillis = MILLIS))
    }

    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { EnterTransition.None }

    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        fadeOut(tween(MILLIS, easing = easing)) +
            slideOutHorizontally(tween(MILLIS, easing = easing)) { it / OFFSET_PARTS }
    }

    /** The slide covers a tenth of the width; the rest of the change is the fade. */
    private const val OFFSET_PARTS = 10
}
