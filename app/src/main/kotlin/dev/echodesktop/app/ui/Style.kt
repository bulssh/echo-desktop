package dev.echodesktop.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import dev.echodesktop.app.platform.IS_DESKTOP
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CornerBasedShape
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
import androidx.compose.ui.unit.TextUnit

/** The only text sizes of the interface. */
object TextSize {
    /** Title of a page. */
    val Page: TextUnit get() = 45.sp

    /** Title of a section, of a dialog. */
    val Section: TextUnit get() = 22.sp

    /** Titles, buttons and running text. */
    val Body: TextUnit get() = 15.sp

    /** Artist, duration, explanations. */
    val Detail = 13.sp

    /** Small mentions. */
    val Small = 12.sp
}

/** Space at the left and right of a page. */
val PageMargin: Dp get() = if (!IS_DESKTOP) 16.dp else 24.dp

/** The same, for the pages made of forms. */
val FormMargin: Dp get() = if (IS_DESKTOP) 32.dp else 16.dp

/** Space beside the rows of a list, whose text is then in line with the titles. */
val RowMargin: Dp get() = 16.dp

/** Height of the bars that cover the top and the bottom of a page, which scrolls under them: a phone only. */
data class PageRoom(val top: Dp = 0.dp, val bottom: Dp = 0.dp)

val LocalPageRoom = compositionLocalOf { PageRoom() }

/** What a phone shows first in a list of the library, and that scrolls away with it. */
val LocalPageHeader = compositionLocalOf<(@Composable () -> Unit)?> { null }

/** Room of the bars around what scrolls as a whole; to put after the scroll. */
@Composable
fun Modifier.pageRoom(): Modifier = LocalPageRoom.current.let { padding(top = it.top, bottom = it.bottom) }

/** Room of the bars around the entries of a list. */
@Composable
fun listRoom(bottom: Dp = 0.dp): PaddingValues = LocalPageRoom.current.let { PaddingValues(top = it.top, bottom = it.bottom + bottom) }

/** A page whose top stays in place: it starts under the bar, and only the bottom is left to what scrolls in it. */
@Composable
fun BelowBar(content: @Composable () -> Unit) {
    val room = LocalPageRoom.current
    if (room.top == 0.dp) return content()
    Box(Modifier.fillMaxSize().padding(top = room.top)) { CompositionLocalProvider(LocalPageRoom provides room.copy(top = 0.dp), content = content) }
}

/** The only three shapes of the interface. */
object Corners {
    /** Covers, rows, tiles. */
    val Item: Shape get() = Rounded16

    /** Cards: covers in rows and grids. */
    val Card: Shape get() = Rounded24

    /** Panes, dialogs, menus. */
    val Pane: CornerBasedShape get() = Rounded28

    /** Buttons, fields, tabs, chips. */
    val Pill = RoundedCornerShape(50)

    private val Rounded16 = RoundedCornerShape(16.dp)
    private val Rounded24 = RoundedCornerShape(24.dp)
    private val Rounded28 = RoundedCornerShape(28.dp)
}

/** Row of a list: rows nearly touch, only the ends of the list are round. */
fun rowShape(first: Boolean, last: Boolean): Shape {
    val top = if (first) 24.dp else 6.dp
    val bottom = if (last) 24.dp else 6.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** Accent colour chosen in the settings: switches, brand mark and waveform only. */
val LocalAccent = staticCompositionLocalOf { ThemeSettings.DEFAULT_ACCENT }

/** Light text, hence a dark background. */
val ColorScheme.isDark: Boolean get() = onSurface.luminance() > 0.5f

/** Boxes, tiles, player bar: a light wash over the coloured background, without border. */
val ColorScheme.pane: Color get() = surfaceContainer

/** Under the pointer; also the resting colour of secondary buttons and fields. */
val ColorScheme.hover: Color get() = surfaceContainerHighest

/** Current page, tab, row or choice. */
val ColorScheme.selected: Color get() = secondaryContainer

/** Unfilled part of sliders and switches. */
val ColorScheme.rail: Color get() = secondaryContainer

/** This light colour, chosen for a dark background, darkened in the light theme to stay readable. */
@Composable
fun Color.onTheme(): Color = if (MaterialTheme.colorScheme.isDark) this else lerp(this, Color.Black, 0.45f)
