package dev.echodesktop.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The only text sizes of the interface. */
object TextSize {
    /** Title of a page. */
    val Page = 30.sp

    /** Title of a section, of a dialog. */
    val Section = 20.sp

    /** Titles, buttons and running text. */
    val Body = 14.sp

    /** Artist, duration, explanations. */
    val Detail = 13.sp

    /** Small mentions. */
    val Small = 12.sp
}

/** The only three shapes of the interface. */
object Corners {
    /** Covers, rows, tiles. */
    val Item: Shape = RoundedCornerShape(10.dp)

    /** Panes, dialogs, menus. */
    val Pane = RoundedCornerShape(16.dp)

    /** Buttons, fields, tabs, chips. */
    val Pill = RoundedCornerShape(50)
}

/** Accent colour chosen in the settings: switches, brand mark and waveform only. */
val LocalAccent = staticCompositionLocalOf { ThemeSettings.DEFAULT_ACCENT }

/** Light text, hence a dark background. */
val ColorScheme.isDark: Boolean get() = onSurface.luminance() > 0.5f

private fun ColorScheme.wash(onDark: Float, onLight: Float): Color = onSurface.copy(alpha = if (isDark) onDark else onLight)

/** Boxes, tiles, player bar: a light wash over the coloured background, without border. */
val ColorScheme.pane: Color get() = wash(0.08f, 0.06f)

/** Under the pointer; also the resting colour of secondary buttons and fields. */
val ColorScheme.hover: Color get() = wash(0.12f, 0.09f)

/** Current page, tab, row or choice. */
val ColorScheme.selected: Color get() = wash(0.16f, 0.12f)

/** Unfilled part of sliders and switches. */
val ColorScheme.rail: Color get() = wash(0.3f, 0.25f)

/** This light colour, chosen for a dark background, darkened in the light theme to stay readable. */
@Composable
fun Color.onTheme(): Color = if (MaterialTheme.colorScheme.isDark) this else lerp(this, Color.Black, 0.45f)
