package io.github.hazymorning.ginko.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.minus

fun PaddingValues.withoutBottom(): PaddingValues = this - PaddingValues(bottom = calculateBottomPadding())
