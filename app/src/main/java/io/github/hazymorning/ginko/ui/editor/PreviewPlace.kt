package io.github.hazymorning.ginko.ui.editor

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where the preview stands: wherever there is room, it stays in view, so that a change can be seen at once. */
internal enum class PreviewPlace {
    /** Beside the settings. */
    BESIDE,

    /** Above the settings, which scroll below it. */
    ABOVE,

    /** Among the settings, scrolling with them. */
    LISTED,

    /** Nowhere, as the keyboard needs the room. */
    HIDDEN,
    ;

    companion object {
        /**
         * For the [height] that the [keyboard] leaves. The keyboard never moves the preview to another place: that would
         * move the settings too, and the field typed in out of view.
         */
        fun of(width: Dp, height: Dp, keyboard: Dp): PreviewPlace {
            val whole = height + keyboard
            return when {
                width >= BESIDE_FROM && width > whole -> BESIDE
                whole < ABOVE_FROM -> LISTED
                height < ABOVE_FROM -> HIDDEN
                else -> ABOVE
            }
        }

        private val BESIDE_FROM = 600.dp
        private val ABOVE_FROM = 320.dp
    }
}
