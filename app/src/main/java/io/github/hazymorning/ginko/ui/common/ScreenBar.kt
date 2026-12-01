package io.github.hazymorning.ginko.ui.common

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.hazymorning.ginko.R

/** A top bar in the screen's [background], also while content scrolls under it. */
@Composable
fun screenBarColors(background: Color): TopAppBarColors =
    TopAppBarDefaults.topAppBarColors(containerColor = background, scrolledContainerColor = background)

/** The back arrow of a screen's top bar. */
@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
    }
}
