package io.github.hazymorning.ginko.ui.common

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Day and time of something that has happened, such as "Yesterday, 2:05 PM". */
@Composable
fun pastTime(millis: Long): String = DateUtils
    .getRelativeDateTimeString(LocalContext.current, millis, DateUtils.DAY_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0)
    .toString()
